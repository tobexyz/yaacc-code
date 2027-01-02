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
package de.yaacc.cast;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

import de.yaacc.cast.protocol.CastFrameReader;
import de.yaacc.cast.protocol.CastMessage;
import de.yaacc.cast.protocol.CastMessageCodec;
import de.yaacc.cast.protocol.CastMessages;
import de.yaacc.cast.protocol.CastNamespaces;

/**
 * A Cast device for the tests (issue 372): a TLS server on a free port with a throwaway self-signed certificate (made by keytool, Java has no public API for it), which
 * reads the frames of one sender at a time, keeps them for the test, answers {@code PING} with {@code PONG} (unless told not to), and lets the test say things, and
 * misbehave: send bytes that are not a frame, stop reading, close. What it says in answer to requests is the business of a {@link Handler}.
 */
public final class FakeCastReceiver implements Closeable {
    private static final String PASSWORD = "test-only";
    private static KeyStore keyStore;

    /** Reacts to a message of the sender; runs on the reading thread of the fake. */
    public interface Handler {
        void onMessage(CastMessage message, FakeCastReceiver receiver) throws Exception;
    }

    private final ServerSocket server;
    private final Thread acceptThread;
    private final BlockingQueue<CastMessage> received = new LinkedBlockingQueue<>();
    private final CopyOnWriteArrayList<CastMessage> all = new CopyOnWriteArrayList<>();
    private final AtomicBoolean autoPong = new AtomicBoolean(true);
    private final AtomicBoolean reading = new AtomicBoolean(true);
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Handler handler;
    private volatile Socket client;
    private volatile int connections;
    private final java.util.concurrent.atomic.AtomicInteger hungUp = new java.util.concurrent.atomic.AtomicInteger();

    private FakeCastReceiver(ServerSocket server) {
        this.server = server;
        this.acceptThread = new Thread(this::acceptLoop, "fake-cast-accept");
        this.acceptThread.setDaemon(true);
    }

    public static FakeCastReceiver start() throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keys(), PASSWORD.toCharArray());
        context.init(factory.getKeyManagers(), null, null);
        SSLServerSocket socket = (SSLServerSocket) context.getServerSocketFactory().createServerSocket(0, 8, InetAddress.getLoopbackAddress());
        socket.setEnabledProtocols(new String[]{"TLSv1.2"});      // what Cast devices speak
        FakeCastReceiver receiver = new FakeCastReceiver(socket);
        receiver.acceptThread.start();
        return receiver;
    }

    private static synchronized KeyStore keys() throws Exception {
        if (keyStore == null) {
            File dir = Files.createTempDirectory("cast-test-keys").toFile();
            File file = new File(dir, "keys.p12");
            String keytool = new File(new File(System.getProperty("java.home"), "bin"), "keytool").getPath();
            Process process = new ProcessBuilder(keytool, "-genkeypair", "-alias", "receiver", "-keyalg", "RSA", "-keysize", "2048", "-sigalg", "SHA256withRSA",
                    "-dname", "CN=cast-test", "-validity", "3650", "-storetype", "PKCS12", "-keystore", file.getPath(), "-storepass", PASSWORD, "-keypass", PASSWORD)
                    .redirectErrorStream(true).start();
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int n;
            while ((n = process.getInputStream().read(buffer)) >= 0) {
                output.write(buffer, 0, n);
            }
            if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IllegalStateException("keytool failed: " + new String(output.toByteArray(), StandardCharsets.UTF_8));
            }
            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream in = new FileInputStream(file)) {
                store.load(in, PASSWORD.toCharArray());
            }
            file.delete();
            dir.delete();
            keyStore = store;
        }
        return keyStore;
    }

    public int port() {
        return server.getLocalPort();
    }

    /** What the sender sent, in order, for the test to take (PINGs it answered included). */
    public BlockingQueue<CastMessage> received() {
        return received;
    }

    /** Everything the sender sent so far, for counting. */
    public java.util.List<CastMessage> all() {
        return all;
    }

    /** How many connections the sender has closed (or that ended by an error) so far. */
    public int closedConnections() {
        return hungUp.get();
    }

    public int connections() {
        return connections;
    }

    public void setHandler(Handler handler) {
        this.handler = handler;
    }

    /** False: a PING of the sender is not answered (a device that hangs). */
    public void setAutoPong(boolean on) {
        autoPong.set(on);
    }

    /** False: the fake stops reading (its receive buffers fill up and the sender's writes block). */
    public void setReading(boolean on) {
        reading.set(on);
    }

    /** Says something to the sender. */
    public void send(CastMessage message) throws IOException {
        writeRaw(CastMessageCodec.frame(message));
    }

    /** Writes bytes as they are: a frame that is broken on purpose. */
    public synchronized void writeRaw(byte[] bytes) throws IOException {
        Socket socket = client;
        if (socket == null) {
            throw new IOException("no sender is connected");
        }
        OutputStream out = socket.getOutputStream();
        out.write(bytes);
        out.flush();
    }

    /** Waits for the sender to connect. */
    public boolean awaitClient(long millis) throws InterruptedException {
        long end = System.currentTimeMillis() + millis;
        while (client == null && System.currentTimeMillis() < end) {
            Thread.sleep(5);
        }
        return client != null;
    }

    /** Closes the connection of the sender (the device goes away). */
    public void closeClient() {
        Socket socket = client;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // closing
            }
        }
    }

    private void acceptLoop() {
        while (!closed.get()) {
            try {
                Socket socket = server.accept();
                client = socket;
                connections++;
                Thread reader = new Thread(() -> readLoop(socket), "fake-cast-read");
                reader.setDaemon(true);
                reader.start();
            } catch (IOException e) {
                return;
            }
        }
    }

    private void readLoop(Socket socket) {
        try {
            CastFrameReader reader = new CastFrameReader(socket.getInputStream());
            while (!closed.get()) {
                while (!reading.get() && !closed.get()) {
                    Thread.sleep(10);
                }
                CastMessage message;
                try {
                    message = reader.read();
                } catch (de.yaacc.cast.protocol.CastProtocolException bad) {
                    if (bad.endsConnection()) {
                        return;
                    }
                    continue;
                }
                if (message == null) {
                    return;
                }
                all.add(message);
                received.add(message);
                if (autoPong.get() && CastNamespaces.HEARTBEAT.equals(message.namespace()) && message.payloadUtf8() != null && message.payloadUtf8().contains("\"PING\"")) {
                    send(CastMessage.text(CastNamespaces.RECEIVER_ID, CastNamespaces.SENDER_ID, CastNamespaces.HEARTBEAT, CastMessages.pong().payloadUtf8()));
                }
                Handler h = handler;
                if (h != null) {
                    try {
                        h.onMessage(message, this);
                    } catch (IOException | RuntimeException e) {
                        throw new IOException(e);
                    } catch (Exception e) {
                        throw new IOException(e);
                    }
                }
            }
        } catch (IOException | InterruptedException ignored) {
            // the sender went away
        } finally {
            hungUp.incrementAndGet();
            try {
                socket.close();
            } catch (IOException ignored) {
                // closing
            }
        }
    }

    @Override
    public void close() {
        closed.set(true);
        closeClient();
        try {
            server.close();
        } catch (IOException ignored) {
            // closing
        }
    }
}
