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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import de.yaacc.cast.FakeCastReceiver;

/**
 * Cast 2.3 (issue 372): the TLS connection to a device, against a fake device: the framing both ways, the heartbeat, the limits, what happens when the device hangs,
 * goes away or is not a Cast device. Times are short (tens of milliseconds) through the config.
 */
public class CastConnectionTest {
    private FakeCastReceiver device;
    private CastConnection connection;
    private final Recorder recorder = new Recorder();

    /** Takes what the connection reports. */
    private static final class Recorder implements CastConnection.Listener {
        final BlockingQueue<CastMessage> messages = new LinkedBlockingQueue<>();
        final BlockingQueue<CastConnection.CloseReason> closed = new LinkedBlockingQueue<>();
        final CopyOnWriteArrayList<String> closeDetails = new CopyOnWriteArrayList<>();
        volatile boolean throwOnMessage;

        @Override
        public void onMessage(CastMessage message) {
            messages.add(message);
            if (throwOnMessage) {
                throw new IllegalStateException("a listener that fails");
            }
        }

        @Override
        public void onClosed(CastConnection.CloseReason reason, String detail) {
            closed.add(reason);
            closeDetails.add(detail);
        }
    }

    private static CastConnection.Config fast() {
        CastConnection.Config c = new CastConnection.Config();
        c.connectTimeoutMillis = 3000;
        c.pingAfterMillis = 150;
        c.deadAfterMillis = 600;
        c.writeTimeoutMillis = 600;
        c.tickMillis = 20;
        c.writeQueueCapacity = 8;
        return c;
    }

    @Before
    public void startDevice() throws Exception {
        device = FakeCastReceiver.start();
    }

    @After
    public void stopAll() {
        if (connection != null) {
            connection.close();
        }
        device.close();
    }

    private CastConnection open(CastConnection.Config config) throws Exception {
        connection = new CastConnection(new InetSocketAddress("127.0.0.1", device.port()), recorder, config);
        connection.connect();
        return connection;
    }

    private CastMessage text(String namespace, String json) {
        return CastMessage.text(CastNamespaces.RECEIVER_ID, CastNamespaces.SENDER_ID, namespace, json);
    }

    // ---- sending and receiving

    @Test
    public void whatIsSentArrivesAsAFrame() throws Exception {
        open(fast());
        assertTrue(connection.send(CastMessages.connect("receiver-0")));
        CastMessage got = device.received().poll(3, TimeUnit.SECONDS);
        assertNotNull(got);
        assertEquals(CastNamespaces.CONNECTION, got.namespace());
        assertEquals("receiver-0", got.destinationId());
        assertTrue(got.payloadUtf8().contains("CONNECT"));
    }

    @Test
    public void messagesAreSentInTheOrderOfSend() throws Exception {
        open(fast());
        for (int i = 0; i < 6; i++) {
            assertTrue(connection.send(CastMessages.getReceiverStatus(i)));
        }
        for (int i = 0; i < 6; i++) {
            CastMessage got = device.received().poll(3, TimeUnit.SECONDS);
            assertNotNull("message " + i, got);
            assertTrue(got.payloadUtf8(), got.payloadUtf8().contains("\"requestId\":" + i));
        }
    }

    @Test
    public void whatTheDeviceSaysIsReportedInOrder() throws Exception {
        open(fast());
        assertTrue(device.awaitClient(3000));
        device.send(text(CastNamespaces.RECEIVER, "{\"type\":\"RECEIVER_STATUS\",\"requestId\":1}"));
        device.send(text(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"requestId\":2,\"status\":[]}"));
        assertEquals(CastNamespaces.RECEIVER, recorder.messages.poll(3, TimeUnit.SECONDS).namespace());
        assertEquals(CastNamespaces.MEDIA, recorder.messages.poll(3, TimeUnit.SECONDS).namespace());
    }

    @Test
    public void aCertificateOfAnyNameIsAccepted() throws Exception {
        // the fake has a self-signed certificate for CN=cast-test, and the address is 127.0.0.1: every Cast device is like that
        open(fast());
        assertTrue(connection.isOpen());
    }

    // ---- the heartbeat

    @Test
    public void aPingOfTheDeviceIsAnsweredAtOnceAndNotReported() throws Exception {
        open(fast());
        assertTrue(device.awaitClient(3000));
        device.send(text(CastNamespaces.HEARTBEAT, "{\"type\":\"PING\"}"));
        CastMessage pong = device.received().poll(3, TimeUnit.SECONDS);
        assertNotNull(pong);
        assertEquals(CastNamespaces.HEARTBEAT, pong.namespace());
        assertTrue(pong.payloadUtf8(), pong.payloadUtf8().contains("PONG"));
        assertNull("the heartbeat is the connection's business", recorder.messages.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void aPongIsNotReported() throws Exception {
        open(fast());
        assertTrue(device.awaitClient(3000));
        device.send(text(CastNamespaces.HEARTBEAT, "{\"type\":\"PONG\"}"));
        assertNull(recorder.messages.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void silenceIsAnsweredWithAPing() throws Exception {
        open(fast());
        CastMessage ping = device.received().poll(2, TimeUnit.SECONDS);
        assertNotNull("no PING after the silence", ping);
        assertEquals(CastNamespaces.HEARTBEAT, ping.namespace());
        assertTrue(ping.payloadUtf8().contains("PING"));
    }

    @Test
    public void aDeviceThatAnswersThePingsStaysConnected() throws Exception {
        open(fast());
        Thread.sleep(fast().deadAfterMillis * 3);
        assertTrue(connection.isOpen());
        assertTrue(recorder.closed.isEmpty());
        assertTrue("several pings were needed", device.all().size() >= 3);
    }

    @Test
    public void aDeviceThatHangsIsGivenUp() throws Exception {
        device.setAutoPong(false);
        open(fast());
        CastConnection.CloseReason reason = recorder.closed.poll(5, TimeUnit.SECONDS);
        assertEquals(CastConnection.CloseReason.NO_ANSWER, reason);
        assertFalse(connection.isOpen());
    }

    @Test
    public void anyMessageIsASignOfLife() throws Exception {
        device.setAutoPong(false);
        open(fast());
        assertTrue(device.awaitClient(3000));
        long end = System.currentTimeMillis() + fast().deadAfterMillis * 3;
        while (System.currentTimeMillis() < end) {
            device.send(text(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[]}"));
            Thread.sleep(50);
        }
        assertTrue("a device that talks is not dead", connection.isOpen());
    }

    // ---- what goes wrong

    @Test
    public void aDeviceThatClosesIsReported() throws Exception {
        open(fast());
        assertTrue(device.awaitClient(3000));
        device.closeClient();
        assertEquals(CastConnection.CloseReason.REMOTE_CLOSED, recorder.closed.poll(3, TimeUnit.SECONDS));
    }

    @Test
    public void aFrameOverTheLimitEndsTheConnection() throws Exception {
        open(fast());
        assertTrue(device.awaitClient(3000));
        device.writeRaw(new byte[]{0, 1, 0, 1});
        assertEquals(CastConnection.CloseReason.PROTOCOL, recorder.closed.poll(3, TimeUnit.SECONDS));
    }

    @Test
    public void aBrokenMessageIsDroppedAndTheNextOneIsRead() throws Exception {
        open(fast());
        assertTrue(device.awaitClient(3000));
        device.writeRaw(new byte[]{0, 0, 0, 3, 0x12, 9, 'a'});
        device.send(text(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[]}"));
        assertEquals(CastNamespaces.MEDIA, recorder.messages.poll(3, TimeUnit.SECONDS).namespace());
        assertTrue(connection.isOpen());
    }

    @Test
    public void aListenerThatFailsDoesNotEndTheConnection() throws Exception {
        recorder.throwOnMessage = true;
        open(fast());
        assertTrue(device.awaitClient(3000));
        device.send(text(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[]}"));
        assertNotNull(recorder.messages.poll(3, TimeUnit.SECONDS));
        device.send(text(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[]}"));
        assertNotNull(recorder.messages.poll(3, TimeUnit.SECONDS));
        assertTrue(connection.isOpen());
    }

    @Test
    public void aDeviceThatStopsReadingNeverBlocksTheCaller() throws Exception {
        CastConnection.Config config = fast();
        config.pingAfterMillis = 20_000;       // a device that does not read is silent too: the rule under test is the one of the write, not of the silence
        config.deadAfterMillis = 30_000;
        open(config);
        assertTrue(device.awaitClient(3000));
        device.setReading(false);
        StringBuilder big = new StringBuilder("{\"type\":\"LOAD\",\"x\":\"");
        for (int i = 0; i < 60000; i++) {
            big.append('a');
        }
        big.append("\"}");
        CastMessage message = CastMessage.text(CastNamespaces.SENDER_ID, "receiver-0", CastNamespaces.MEDIA, big.toString());
        long slowest = 0;
        boolean refused = false;
        long end = System.currentTimeMillis() + 10_000;
        while (recorder.closed.isEmpty() && System.currentTimeMillis() < end) {
            long start = System.nanoTime();
            if (!connection.send(message)) {
                refused = true;
            }
            slowest = Math.max(slowest, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            Thread.sleep(2);
        }
        assertTrue("the bounded queue says no instead of blocking", refused);
        assertTrue("one send took " + slowest + " ms", slowest < 500);
        assertEquals("a write that does not finish ends the connection", CastConnection.CloseReason.WRITE_TIMEOUT, recorder.closed.poll(3, TimeUnit.SECONDS));
    }

    @Test
    public void sendAfterCloseIsRefused() throws Exception {
        open(fast());
        connection.close();
        assertFalse(connection.send(CastMessages.ping()));
        assertFalse(connection.isOpen());
    }

    @Test
    public void closeIsReportedOnceAsLocal() throws Exception {
        open(fast());
        connection.close();
        connection.close();
        assertEquals(CastConnection.CloseReason.LOCAL, recorder.closed.poll(3, TimeUnit.SECONDS));
        assertNull("only once", recorder.closed.poll(300, TimeUnit.MILLISECONDS));
    }

    @Test
    public void closeTheDeviceSeesTheEnd() throws Exception {
        open(fast());
        assertTrue(device.awaitClient(3000));
        connection.close();
        // the device's reader ends; it takes a new connection afterwards
        CastConnection second = new CastConnection(new InetSocketAddress("127.0.0.1", device.port()), new Recorder(), fast());
        second.connect();
        assertTrue(second.isOpen());
        second.close();
        assertEquals(2, device.connections());
    }

    // ---- connecting

    @Test
    public void aClosedPortIsAnIoException() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        CastConnection c = new CastConnection(new InetSocketAddress("127.0.0.1", port), recorder, fast());
        try {
            c.connect();
            fail();
        } catch (IOException expected) {
            // nobody listens there
        }
        assertFalse(c.isOpen());
        assertTrue("no close report for a connection that never was open", recorder.closed.isEmpty());
    }

    @Test
    public void somethingThatIsNotTlsIsAnIoException() throws Exception {
        final ServerSocket plain = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress());
        Thread t = new Thread(() -> {
            try (java.net.Socket s = plain.accept()) {
                s.getOutputStream().write("HTTP/1.0 200 OK\r\n\r\nhello".getBytes("US-ASCII"));
                s.getOutputStream().flush();
                Thread.sleep(300);
            } catch (Exception ignored) {
                // the test ends
            }
        });
        t.setDaemon(true);
        t.start();
        CastConnection c = new CastConnection(new InetSocketAddress("127.0.0.1", plain.getLocalPort()), recorder, fast());
        try {
            c.connect();
            fail();
        } catch (IOException expected) {
            // not a TLS server
        } finally {
            plain.close();
        }
        assertFalse(c.isOpen());
    }

    @Test
    public void aDeviceThatNeverAnswersTheHandshakeIsGivenUp() throws Exception {
        final ServerSocket silent = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress());
        CastConnection.Config config = fast();
        config.connectTimeoutMillis = 400;
        CastConnection c = new CastConnection(new InetSocketAddress("127.0.0.1", silent.getLocalPort()), recorder, config);
        long start = System.nanoTime();
        try {
            c.connect();
            fail();
        } catch (IOException expected) {
            // the handshake timed out
        } finally {
            silent.close();
        }
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 3000);
    }

    @Test
    public void connectTwiceIsRefused() throws Exception {
        open(fast());
        try {
            connection.connect();
            fail();
        } catch (IllegalStateException expected) {
            // one connection is one use
        }
    }

    @Test
    public void everyThreadEndsWithTheConnection() throws Exception {
        int before = Thread.activeCount();
        AtomicInteger n = new AtomicInteger();
        for (int i = 0; i < 5; i++) {
            CastConnection c = new CastConnection(new InetSocketAddress("127.0.0.1", device.port()), new Recorder(), fast());
            c.connect();
            c.close();
            n.incrementAndGet();
        }
        Thread.sleep(400);
        assertTrue("threads before " + before + ", after " + Thread.activeCount(), Thread.activeCount() <= before + 3);
    }
}
