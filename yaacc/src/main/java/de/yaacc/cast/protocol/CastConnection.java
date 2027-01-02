/*
 *
 * Copyright (C) 2026 Tobias Schoene www.yaacc.de
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 */
package de.yaacc.cast.protocol;

import android.annotation.SuppressLint;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

import de.yaacc.util.YaaccLogger;

/**
 * The TLS connection to one Cast device (issue 372): port 8009, frames of {@link CastMessage}s both ways, the heartbeat, and the guarantee that a device that hangs,
 * stops reading or goes away never blocks the caller.
 *
 * <p><b>Trust.</b> Every Cast device makes a self-signed certificate and changes it within days, so no trust store and no pin can work. The connection accepts any
 * certificate and does not check the host name: the same trust model as every protocol of YAACC ("use YAACC in a network you trust"), stated in the settings text and the
 * documentation, and the reason why nothing secret is ever sent (the protocol has no credential). The device authentication of Cast is not checked (decision D3).
 *
 * <p><b>Threads.</b> One reader (it also answers a {@code PING} at once), one writer (a bounded queue in front of it: {@link #send} never blocks, it says false when the
 * device does not keep up), one watchdog (sends a {@code PING} after {@code pingAfterMillis} of silence, closes after {@code deadAfterMillis}, closes when one write takes
 * longer than {@code writeTimeoutMillis}; closing the socket frees the blocked writer). The {@link Listener} is called on the reader thread and must not block.
 * One instance is one connection: after it ended make a new one.
 */
public final class CastConnection {
    private static final String TAG = CastConnection.class.getName();

    /** Why a connection that was open ended. */
    public enum CloseReason {
        /** {@link #close()} was called. */
        LOCAL,
        /** The device closed the connection (or the network did). */
        REMOTE_CLOSED,
        /** Nothing came from the device for {@code deadAfterMillis}, not even the answer to a {@code PING}. */
        NO_ANSWER,
        /** One write took longer than {@code writeTimeoutMillis}: the device does not read. */
        WRITE_TIMEOUT,
        /** The device broke the framing (a frame of size 0 or over the limit). */
        PROTOCOL,
        /** The socket failed. */
        IO_ERROR
    }

    /** Receives what the connection learns, in order, on one thread. Must not block for long. */
    public interface Listener {
        /** A message of the device (the heartbeat is not reported). */
        void onMessage(CastMessage message);

        /** The connection ended; the last call, once; never called for a connection that did not get open. */
        void onClosed(CloseReason reason, String detail);
    }

    /** The times and sizes, shortened by tests. */
    public static final class Config {
        public long connectTimeoutMillis = 5_000;
        public long pingAfterMillis = 5_000;
        public long deadAfterMillis = 10_000;
        public long writeTimeoutMillis = 10_000;
        public long tickMillis = 250;
        public int writeQueueCapacity = 64;
    }

    private enum State { NEW, CONNECTING, OPEN, CLOSED }

    private final InetSocketAddress target;
    private final Listener listener;
    private final Config config;
    private final LinkedBlockingDeque<byte[]> queue;

    private final Object lock = new Object();
    private State state = State.NEW;
    private Socket plain;
    private SSLSocket tls;
    private Thread readerThread;
    private Thread writerThread;
    private Thread watchdogThread;

    private volatile long lastReceivedNanos;
    private volatile long lastPingNanos;
    private volatile long writeStartedNanos;          // 0 when no write is going on

    public CastConnection(InetSocketAddress target, Listener listener, Config config) {
        this.target = target;
        this.listener = listener;
        this.config = config;
        this.queue = new LinkedBlockingDeque<>(config.writeQueueCapacity);
    }

    /**
     * Connects and runs the TLS handshake, then starts the threads. Blocks (up to the connect timeout twice): call it from a worker thread.
     *
     * @throws IOException          the device is not there, is not a TLS server or did not answer in time
     * @throws IllegalStateException called a second time
     */
    public void connect() throws IOException {
        synchronized (lock) {
            if (state != State.NEW) {
                throw new IllegalStateException("a connection can be opened once");
            }
            state = State.CONNECTING;
        }
        Socket socket = new Socket();
        SSLSocket secure = null;
        try {
            socket.connect(target, (int) config.connectTimeoutMillis);
            socket.setTcpNoDelay(true);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{new AcceptAnyCertificate()}, null);
            secure = (SSLSocket) context.getSocketFactory().createSocket(socket, target.getHostString(), target.getPort(), true);
            secure.setSoTimeout((int) config.connectTimeoutMillis);
            secure.startHandshake();
            secure.setSoTimeout(0);
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException failed) {
            closeQuietly(socket);
            closeQuietly(secure);
            synchronized (lock) {
                state = State.CLOSED;
            }
            if (failed instanceof IOException) {
                throw (IOException) failed;
            }
            throw new IOException("the secure connection could not be set up: " + failed.getClass().getSimpleName(), failed);
        }
        synchronized (lock) {
            plain = socket;
            tls = secure;
            state = State.OPEN;
            lastReceivedNanos = System.nanoTime();
            lastPingNanos = lastReceivedNanos;
            readerThread = start("cast-read", this::readLoop);
            writerThread = start("cast-write", this::writeLoop);
            watchdogThread = start("cast-watch", this::watchLoop);
        }
    }

    private static Thread start(String name, Runnable body) {
        Thread thread = new Thread(body, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    public boolean isOpen() {
        synchronized (lock) {
            return state == State.OPEN;
        }
    }

    /**
     * Queues a message for the device. Never blocks.
     *
     * @return false if the connection is not open, the message does not fit into a frame, or the device does not keep up (the queue is full)
     */
    public boolean send(CastMessage message) {
        if (!isOpen()) {
            return false;
        }
        byte[] frame;
        try {
            frame = CastMessageCodec.frame(message);
        } catch (CastProtocolException e) {
            YaaccLogger.w(TAG, "Cast: a message was not sent: " + e.getMessage());
            return false;
        }
        return queue.offerLast(frame);
    }

    /** Ends the connection; reported to the listener once as {@link CloseReason#LOCAL}. Safe to call again. */
    public void close() {
        close(CloseReason.LOCAL, null);
    }

    private void close(CloseReason reason, String detail) {
        Socket socketToClose;
        SSLSocket secureToClose;
        synchronized (lock) {
            if (state == State.CLOSED || state == State.NEW) {
                state = State.CLOSED;
                return;
            }
            boolean wasOpen = state == State.OPEN;
            state = State.CLOSED;
            socketToClose = plain;
            secureToClose = tls;
            if (!wasOpen) {
                return;
            }
        }
        queue.clear();
        // the plain socket first: closing the TLS layer can wait for a writer that is stuck, closing the socket below it frees that writer
        closeQuietly(socketToClose);
        closeQuietly(secureToClose);
        for (Thread t : new Thread[]{writerThread, watchdogThread}) {
            if (t != null && t != Thread.currentThread()) {
                t.interrupt();
            }
        }
        try {
            listener.onClosed(reason, detail);
        } catch (RuntimeException e) {
            YaaccLogger.e(TAG, "Cast: the listener of the end failed: " + e);
        }
    }

    // ---- the threads

    private void readLoop() {
        try {
            InputStream in = tls.getInputStream();
            CastFrameReader reader = new CastFrameReader(in);
            while (isOpen()) {
                CastMessage message;
                try {
                    message = reader.read();
                } catch (CastProtocolException e) {
                    if (e.getKind() == CastProtocolException.Kind.TRUNCATED) {
                        close(CloseReason.REMOTE_CLOSED, e.getMessage());
                        return;
                    }
                    if (e.endsConnection()) {
                        close(CloseReason.PROTOCOL, e.getMessage());
                        return;
                    }
                    YaaccLogger.w(TAG, "Cast: a message was dropped: " + e.getMessage());
                    lastReceivedNanos = System.nanoTime();     // the device is alive, it only sent something wrong
                    continue;
                }
                if (message == null) {
                    close(CloseReason.REMOTE_CLOSED, "the device closed the connection");
                    return;
                }
                lastReceivedNanos = System.nanoTime();
                if (!handleHeartbeat(message)) {
                    deliver(message);
                }
            }
        } catch (IOException e) {
            close(CloseReason.IO_ERROR, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** @return true if the message was a PING or PONG and is dealt with */
    private boolean handleHeartbeat(CastMessage message) {
        if (!CastNamespaces.HEARTBEAT.equals(message.namespace())) {
            return false;
        }
        CastReply reply = CastReply.parse(message);
        if (reply == null) {
            return false;
        }
        if (reply.type() == CastReply.Type.PING) {
            try {
                queue.offerFirst(CastMessageCodec.frame(CastMessages.pong()));       // before everything that waits
            } catch (CastProtocolException e) {
                throw new IllegalStateException(e);
            }
            return true;
        }
        return reply.type() == CastReply.Type.PONG;
    }

    private void deliver(CastMessage message) {
        try {
            listener.onMessage(message);
        } catch (RuntimeException e) {
            YaaccLogger.e(TAG, "Cast: a listener failed: " + e);
        }
    }

    private void writeLoop() {
        try {
            OutputStream out = tls.getOutputStream();
            while (isOpen()) {
                byte[] frame = queue.pollFirst(1, TimeUnit.SECONDS);
                if (frame == null) {
                    continue;
                }
                writeStartedNanos = System.nanoTime();
                out.write(frame);
                out.flush();
                writeStartedNanos = 0;
            }
        } catch (IOException e) {
            close(CloseReason.IO_ERROR, e.getClass().getSimpleName() + ": " + e.getMessage());
        } catch (InterruptedException ended) {
            Thread.currentThread().interrupt();
        }
    }

    private void watchLoop() {
        try {
            while (isOpen()) {
                Thread.sleep(config.tickMillis);
                long now = System.nanoTime();
                long started = writeStartedNanos;
                if (started != 0 && now - started > TimeUnit.MILLISECONDS.toNanos(config.writeTimeoutMillis)) {
                    close(CloseReason.WRITE_TIMEOUT, "a write took longer than " + config.writeTimeoutMillis + " ms");
                    return;
                }
                long silent = now - lastReceivedNanos;
                if (silent > TimeUnit.MILLISECONDS.toNanos(config.deadAfterMillis)) {
                    close(CloseReason.NO_ANSWER, "nothing from the device for " + TimeUnit.NANOSECONDS.toMillis(silent) + " ms");
                    return;
                }
                if (silent > TimeUnit.MILLISECONDS.toNanos(config.pingAfterMillis) && now - lastPingNanos > TimeUnit.MILLISECONDS.toNanos(config.pingAfterMillis)) {
                    lastPingNanos = now;
                    queue.offerLast(CastMessageCodec.frame(CastMessages.ping()));
                }
            }
        } catch (InterruptedException ended) {
            Thread.currentThread().interrupt();
        } catch (CastProtocolException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void closeQuietly(Socket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // closing
            }
        }
    }

    /**
     * Accepts every certificate and every host name, on purpose (see the class comment). An extended trust manager, so that the platform does not add its own checks of
     * algorithms and names: the certificates of Cast devices are old and self-signed.
     */
    @SuppressLint({"TrustAllX509TrustManager", "CustomX509TrustManager"})
    private static final class AcceptAnyCertificate extends X509ExtendedTrustManager {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("this side does not accept clients");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
            // accepted
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
            throw new CertificateException("this side does not accept clients");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {
            // accepted
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
            throw new CertificateException("this side does not accept clients");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
            // accepted
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
