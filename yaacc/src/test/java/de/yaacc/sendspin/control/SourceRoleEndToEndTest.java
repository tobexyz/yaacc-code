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
package de.yaacc.sendspin.control;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.yaacc.multiroom.feed.PcmSink;
import de.yaacc.sendspin.SendspinPolicy;
import de.yaacc.sendspin.StringSetStore;
import de.yaacc.sendspin.client.ControllerSession;
import de.yaacc.sendspin.client.SourceUplink;
import de.yaacc.sendspin.hub.Connector;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.hub.HubClock;
import de.yaacc.sendspin.hub.HubConnection;
import de.yaacc.sendspin.hub.SourceIngress;
import de.yaacc.sendspin.secure.Identity;
import de.yaacc.sendspin.session.FakePlayer;
import de.yaacc.sendspin.session.WsConnection;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The source role end to end on the JVM: the real server connection ({@link HubConnection}) with the source target, against the real client
 * side ({@link ControllerSession} with a {@link SourceUplink}) over a fake line. The server asks for the audio when the phone has a signal,
 * the audio arrives converted to the rate of the group, and it ends when the signal goes.
 */
public class SourceRoleEndToEndTest {

    private static final class MapStore implements StringSetStore {
        final Map<String, Set<String>> map = new HashMap<>();

        @Override
        public Set<String> get(String key) {
            Set<String> f = map.get(key);
            return f == null ? new HashSet<String>() : new HashSet<>(f);
        }

        @Override
        public void put(String key, Set<String> values) {
            map.put(key, new HashSet<>(values));
        }
    }

    /** The group the server feeds: records what it is given and how often it was opened and closed. */
    private static final class Recorder implements SourceIngress.Target {
        final AtomicInteger opened = new AtomicInteger();
        final AtomicInteger closed = new AtomicInteger();
        final ByteArrayOutputStream audio = new ByteArrayOutputStream();

        @Override
        public Output open() {
            opened.incrementAndGet();
            return new Output() {
                @Override
                public int sampleRate() {
                    return 44100;
                }

                @Override
                public PcmSink sink() {
                    return new PcmSink() {
                        @Override
                        public boolean write(byte[] data, int offset, int length) {
                            synchronized (audio) {
                                audio.write(data, offset, length);
                            }
                            return true;
                        }

                        @Override
                        public void discard() {
                        }
                    };
                }

                @Override
                public void close() {
                    closed.incrementAndGet();
                }
            };
        }

        int received() {
            synchronized (audio) {
                return audio.size();
            }
        }
    }

    private final ControllerHost host = new ControllerHost(
            new ControllerLogic(() -> java.util.Collections.<PlaybackBridge.Group>emptyList(), "Phone", new SecureRandom()),
            HubClock.SYSTEM, () -> true, 4, null);
    private final Identity serverKeys = Identity.generate(new SecureRandom());
    private final Identity clientKeys = Identity.generate(new SecureRandom());
    private final List<AutoCloseable> toClose = new ArrayList<>();

    @After
    public void tearDown() throws Exception {
        for (AutoCloseable c : toClose) {
            c.close();
        }
        host.close();
    }

    private HubConnection lastHub;

    private java.util.function.Predicate<String> yieldCheck;

    private ControllerSession connect(SourceIngress.Target target, SourceUplink uplink) throws Exception {
        final FakePlayer fake = new FakePlayer().open();
        toClose.add(fake);
        Connector serverSide = (endpoint, random) -> fake.hubLink();
        HubConnection hub = new HubConnection(new Endpoint("127.0.0.1", 8927, "/sendspin"), serverKeys, new SendspinPolicy(new MapStore()),
                serverSide, HubClock.SYSTEM, new SecureRandom(), "Phone", null);
        hub.setControllerHost(host);
        hub.setSourceTarget(target);
        lastHub = hub;
        toClose.add(hub::close);
        Connector.Link clientEnd = new Connector.Link() {
            @Override
            public WsConnection ws() {
                return fake.playerWs;
            }

            @Override
            public void close() throws IOException {
                fake.close();
            }
        };
        ControllerSession session = new ControllerSession(new Endpoint("127.0.0.1", 8927, "/sendspin"), clientKeys, true,
                (endpoint, random) -> clientEnd, HubClock.SYSTEM, new SecureRandom(), "Remote", null);
        session.setSource(uplink);
        if (yieldCheck != null) {
            session.setYieldCheck(yieldCheck);
        }
        toClose.add(session::close);
        hub.start();
        session.start();
        return session;
    }

    private static void waitFor(String what, java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + 15_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(what, condition.getAsBoolean());
    }

    @Test(timeout = 60000)
    public void theServerAsksForTheAudioWhenThePhoneHasASignalAndGetsItAtTheRateOfTheGroup() throws Exception {
        Recorder target = new Recorder();
        SourceUplink uplink = new SourceUplink(48000, () -> System.nanoTime() / 1000L);
        ControllerSession session = connect(target, uplink);
        waitFor("the source role is active", session::isSourceActive);
        assertEquals(0, target.opened.get()); // no signal: nothing is asked for

        uplink.setSignal(true);
        waitFor("the server asked and the stream is open", () -> uplink.isStreaming() && target.opened.get() == 1);

        byte[] second = new byte[48000 * 4]; // one second of silence with a marker
        java.util.Arrays.fill(second, (byte) 1);
        for (int i = 0; i < 5; i++) {
            assertTrue(uplink.write(second, 0, second.length));
        }
        waitFor("the audio arrived", () -> target.received() >= 5 * 44100 * 4 - 4000);
        assertEquals(5 * 44100 * 4, target.received(), 4000.0); // 48000 Hz became 44100 Hz

        uplink.setSignal(false);
        waitFor("the server stopped the stream and closed the feed", () -> !uplink.isStreaming() && target.closed.get() == 1);

        uplink.setSignal(true); // the next signal opens another stream
        waitFor("a second stream", () -> uplink.isStreaming() && target.opened.get() == 2);
    }

    @Test(timeout = 60000)
    public void aServerWithoutTheRemoteControlOffersNoSourceAndTheSessionDoesNotListIt() throws Exception {
        SourceUplink uplink = new SourceUplink(48000, () -> System.nanoTime() / 1000L);
        ControllerSession session = connect(null, uplink);
        waitFor("the session is up", () -> session.phase() == ControllerSession.Phase.ACTIVE);
        uplink.setSignal(true);
        Thread.sleep(300);
        assertFalse(session.isSourceActive());
        assertFalse(uplink.isStreaming());
        assertEquals(ControllerSession.Phase.ACTIVE, session.phase());
    }

    @Test(timeout = 60000)
    public void theOperatorCanHoldTheSourceBackAndTakeItAgain() throws Exception {
        Recorder target = new Recorder();
        SourceUplink uplink = new SourceUplink(48000, () -> System.nanoTime() / 1000L);
        ControllerSession session = connect(target, uplink);
        waitFor("the source role is active", session::isSourceActive);
        assertTrue(lastHub.hasSource());
        uplink.setSignal(true);
        waitFor("streaming", () -> uplink.isStreaming() && lastHub.isSourceStreaming());

        lastHub.holdSource(true); // pause or stop on the card of the server
        waitFor("held back: the source is told to stop", () -> !uplink.isStreaming());
        assertTrue(lastHub.isSourceHeld());
        assertFalse(lastHub.isSourceStreaming());
        assertTrue("the source still has audio: the signal is kept", uplink.hasSignal());

        lastHub.holdSource(false); // play on the card
        waitFor("asked again", () -> uplink.isStreaming() && lastHub.isSourceStreaming());
        assertFalse(lastHub.isSourceHeld());
        assertEquals("the connection survived the stop that crossed the start", ControllerSession.Phase.ACTIVE, session.phase());
    }

    @Test(timeout = 60000)
    public void aSessionThatYieldsToThePlayerSaysNoHelloAndEndsAsYielded() throws Exception {
        final java.util.List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        yieldCheck = serverId -> {
            asked.add(serverId);
            return true; // the player of this phone is connected to this server
        };
        ControllerSession session = connect(new Recorder(), new SourceUplink(48000, () -> System.nanoTime() / 1000L));
        waitFor("the session ended", () -> session.phase() == ControllerSession.Phase.ENDED);
        assertEquals(ControllerSession.EndReason.YIELDED, session.endReason());
        assertEquals("asked once, with the id of the server", 1, asked.size());
        assertTrue(!asked.get(0).isEmpty());
        assertFalse("no hello reached the server", lastHub.hello() != null);
        assertFalse(lastHub.hasSource());
    }

    @Test(timeout = 60000)
    public void theConnectionEndingClosesTheFeed() throws Exception {
        Recorder target = new Recorder();
        SourceUplink uplink = new SourceUplink(48000, () -> System.nanoTime() / 1000L);
        ControllerSession session = connect(target, uplink);
        waitFor("the source role is active", session::isSourceActive);
        uplink.setSignal(true);
        waitFor("open", () -> target.opened.get() == 1);
        session.close();
        waitFor("the feed is closed", () -> target.closed.get() == 1);
    }
}
