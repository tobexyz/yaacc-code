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
package de.yaacc.sendspin.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.yaacc.multiroom.codec.CodecHeader;
import de.yaacc.multiroom.engine.MicroClock;
import de.yaacc.multiroom.engine.StreamSettings;
import de.yaacc.multiroom.engine.StreamChunk;
import de.yaacc.sendspin.SendspinClientPairings;
import de.yaacc.sendspin.StringSetStore;
import de.yaacc.sendspin.secure.Identity;
import de.yaacc.sendspin.session.Envelope;
import de.yaacc.sendspin.session.FakePlayer;
import de.yaacc.sendspin.session.SecureChannel;
import de.yaacc.sendspin.session.SendspinMessages;
import de.yaacc.sendspin.session.ServerHandshake;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** The host with two servers on fake connections: one server plays at a time, the one whose stream started last. */
public class SendspinPlayerHostTest {

    private static final class Events implements SendspinPlayerHost.EngineFactory {
        final List<String> log = new CopyOnWriteArrayList<>();
        int opened;
        int closedCount;

        @Override
        public SendspinPlayerHost.Engine open(de.yaacc.multiroom.engine.OffsetSource offsets, MicroClock clock) {
            final int number = ++opened;
            return new SendspinPlayerHost.Engine() {
                @Override
                public SendspinAudioEngine.Target target() {
                    return new SendspinAudioEngine.Target() {
                        @Override
                        public void onServerSettings(StreamSettings s) {
                            log.add("settings" + number + " v" + s.getVolume() + (s.isMuted() ? " muted" : ""));
                        }

                        @Override
                        public void onCodecHeader(CodecHeader h) {
                            log.add("header" + number);
                        }

                        @Override
                        public void onChunk(StreamChunk c) {
                            log.add("chunk" + number);
                        }

                        @Override
                        public void flush() {
                            log.add("flush" + number);
                        }

                        @Override
                        public void setManualLatencyMs(int ms) {
                            log.add("latency" + number + " " + ms);
                        }
                    };
                }

                @Override
                public void close() {
                    closedCount++;
                    log.add("close" + number);
                }
            };
        }
    }

    private static final class MapStore implements StringSetStore, SendspinPlayerHost.Store {
        final Map<String, Set<String>> map = new HashMap<>();
        int volume = 70;
        boolean muted;
        int delay = 15;
        String lastPlayback;

        @Override
        public String lastPlaybackServer() {
            return lastPlayback;
        }

        @Override
        public void setLastPlaybackServer(String serverId) {
            lastPlayback = serverId;
        }

        @Override
        public Set<String> get(String key) {
            Set<String> f = map.get(key);
            return f == null ? new HashSet<String>() : new HashSet<>(f);
        }

        @Override
        public void put(String key, Set<String> values) {
            map.put(key, new HashSet<>(values));
        }

        @Override
        public int volume() {
            return volume;
        }

        @Override
        public boolean muted() {
            return muted;
        }

        @Override
        public int outputDelayMs() {
            return delay;
        }

        @Override
        public void save(int v, boolean m, int d) {
            volume = v;
            muted = m;
            delay = d;
        }
    }

    /** One server of the test: its end of a fake connection. */
    private final class Server {
        final FakePlayer link;
        SecureChannel channel;
        final Identity identity = Identity.generate(new SecureRandom());

        Server() throws Exception {
            link = new FakePlayer().open();
        }

        void connect() throws Exception {
            connect(true);
        }

        /** @param playback true: the activation declares the playback activity; false: the server only holds the connection */
        void connect(boolean playback) throws Exception {
            Future<ServerHandshake.Result> s = link.onHub(
                    () -> ServerHandshake.perform(link.playerWs, identity, id -> ServerHandshake.PskChoice.sentinel(), new SecureRandom()));
            host.accept(link.hubLink());
            channel = s.get(5, TimeUnit.SECONDS).channel;
            channel.sendJson(SendspinMessages.serverHello("Server"));
            assertEquals("client/hello", next().type());
            channel.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":" + (playback ? "[\"playback\"]" : "[]")
                    + ",\"active_roles\":[\"player@v1\"]}}");
            assertEquals("client/state", next().type());
        }

        Envelope next() throws Exception {
            while (true) {
                SecureChannel.Inbound in = channel.receive();
                if (!in.isJson()) {
                    continue;
                }
                Envelope e = in.envelope();
                if ("client/time".equals(e.type())) {
                    continue;
                }
                return e;
            }
        }

        void stream(int rate) throws Exception {
            channel.sendJson(SendspinMessages.streamStartPcm(1L, rate, 2, 16));
        }

        void chunk(long ts) throws Exception {
            channel.sendMessage(4, SendspinMessages.audioChunk(ts, 0L, new byte[3840], 0, 3840));
        }
    }

    private final Events events = new Events();
    private final MapStore store = new MapStore();
    private SendspinPlayerHost host;
    private final List<Server> servers = new ArrayList<>();

    private Server newServer() throws Exception {
        if (host == null) {
            host = new SendspinPlayerHost(Identity.generate(new SecureRandom()), new SendspinClientPairings(store, new SecureRandom()),
                    () -> true, "Phone", events, MicroClock.monotonic(), new SecureRandom(), store, null);
        }
        Server s = new Server();
        servers.add(s);
        return s;
    }

    @After
    public void tearDown() throws IOException {
        if (host != null) {
            host.close();
        }
        for (Server s : servers) {
            s.link.close();
        }
    }

    private void await(String entry) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!events.log.contains(entry) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(entry + " in " + events.log, events.log.contains(entry));
    }

    @Test
    public void aStreamPlaysThroughTheEngineWithTheStoredVolumeAndEndsWithIt() throws Exception {
        Server a = newServer();
        a.connect();
        a.stream(48000);
        await("header1");
        assertTrue(events.log.contains("settings1 v70"));
        assertTrue(events.log.contains("latency1 15"));
        a.chunk(5_000_000L);
        await("chunk1");
        assertEquals("Server", host.playingServerName());
        a.channel.sendJson(SendspinMessages.streamEnd());
        await("close1");
        assertFalse(host.isPlaying());
    }

    @Test
    public void theServerWhoseStreamStartedLastPlaysAndTheOtherIsToldItWasDisplaced() throws Exception {
        Server a = newServer();
        a.connect();
        a.stream(48000);
        await("header1");
        Server b = newServer();
        b.connect(); // its activation declares the playback activity: it ranks equal and wins, as the specification says
        Envelope goodbye = a.next();
        assertEquals("client/goodbye", goodbye.type());
        assertEquals("another_server", goodbye.payload().getString("reason"));
        assertEquals("the server that last held playback is remembered", b.identity.id(), store.lastPlayback);
        b.stream(44100);
        await("header2");
        b.chunk(9_000_000L);
        await("chunk2");
        assertTrue("the first engine was closed", events.log.contains("close1"));
    }

    @Test
    public void aServerThatOnlyConnectsIsAdmittedBesideAPlayingOneWithoutTakingItsPlace() throws Exception {
        Server a = newServer();
        a.connect();
        a.stream(48000);
        await("header1");
        Server idle = newServer();
        idle.link.onHub(() -> null);
        Future<ServerHandshake.Result> s = idle.link.onHub(
                () -> ServerHandshake.perform(idle.link.playerWs, idle.identity, id -> ServerHandshake.PskChoice.sentinel(), new SecureRandom()));
        host.accept(idle.link.hubLink());
        idle.channel = s.get(5, TimeUnit.SECONDS).channel;
        idle.channel.sendJson(SendspinMessages.serverHello("Idle"));
        assertEquals("client/hello", idle.next().type());
        idle.channel.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[],\"active_roles\":[]}}");
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (host.sessionInfos().size() < 2 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        Thread.sleep(300);
        assertEquals("the playing server was not displaced", "Server", host.playingServerName());
        assertEquals(2, host.sessionCount());
    }

    @Test
    public void aVolumeCommandIsKeptForTheNextRun() throws Exception {
        Server a = newServer();
        a.connect();
        a.channel.sendJson(SendspinMessages.commandVolume(25));
        assertEquals("client/state", a.next().type());
        assertEquals(25, store.volume);
        assertEquals(25, host.volume());
    }

    @Test
    public void aSessionKnowsWhetherItCameOverTheLoopbackAddress() throws Exception {
        Server a = newServer();
        a.connect();
        assertFalse("a server of the network", host.sessionInfos().get(0).local);
    }

    @Test
    public void aVolumeSetOnThePhoneIsAnnouncedToTheServersAndTheServersAreListed() throws Exception {
        Server a = newServer();
        a.connect();
        assertEquals(1, host.sessionInfos().size());
        assertEquals("Server", host.sessionInfos().get(0).serverName);
        host.setVolumeOnPhone(35);
        Envelope state = a.next();
        assertEquals("client/state", state.type());
        assertEquals(35, state.payload().getJSONObject("player").getInt("volume"));
        host.setMutedOnPhone(true);
        assertTrue(a.next().payload().getJSONObject("player").getBoolean("muted"));
        assertTrue(host.muted());
    }

    @Test
    public void aChangedDisplayRoleMakesAConnectionRestartSoThatTheNextHelloListsIt() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<List<String>> roles = new java.util.concurrent.atomic.AtomicReference<>(
                java.util.Collections.<String>emptyList());
        Server a = newServer();
        host.setDisplayRoles(roles::get);
        a.connect(); // listed no display role
        host.displayRolesChanged();
        assertEquals("nothing changed: the connection stays", 1, host.sessionCount());

        roles.set(de.yaacc.sendspin.client.DisplayRoles.roles(false, false, false, true));
        host.displayRolesChanged();
        Envelope goodbye = a.next();
        assertEquals("client/goodbye", goodbye.type());
        assertEquals("restart", goodbye.payload().getString("reason"));
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (host.sessionCount() > 0 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(0, host.sessionCount());
    }

    @Test
    public void aConnectionThatAlreadyListsTheRolesIsNotRestarted() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<List<String>> roles = new java.util.concurrent.atomic.AtomicReference<>(
                de.yaacc.sendspin.client.DisplayRoles.roles(true, false, false, false));
        Server a = newServer();
        host.setDisplayRoles(roles::get);
        a.connect();
        host.displayRolesChanged();
        roles.set(de.yaacc.sendspin.client.DisplayRoles.roles(true, false, false, false)); // the same roles again
        host.displayRolesChanged();
        assertEquals(1, host.sessionCount());
        roles.set(java.util.Collections.<String>emptyList()); // a role taken away restarts it too
        host.displayRolesChanged();
        assertEquals("client/goodbye", a.next().type());
    }

    @Test
    public void aServerCanBeDisconnectedFromThePhone() throws Exception {
        Server a = newServer();
        a.connect();
        host.disconnect(0);
        Envelope goodbye = a.next();
        assertEquals("client/goodbye", goodbye.type());
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (host.sessionCount() > 0 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(0, host.sessionCount());
        host.disconnect(5); // no such server: nothing happens
    }

    @Test
    public void connectionsBeyondTheLimitAreClosedAtOnce() throws Exception {
        for (int i = 0; i < SendspinPlayerHost.MAX_SESSIONS; i++) {
            newServer().connect(false); // idle servers do not displace each other
        }
        assertEquals(SendspinPlayerHost.MAX_SESSIONS, host.sessionCount());
        Server extra = newServer();
        host.accept(extra.link.hubLink());
        assertEquals(SendspinPlayerHost.MAX_SESSIONS, host.sessionCount());
    }

    @Test
    public void aStreamWithNoClockEstimateYetStillStartsTheEngine() throws Exception {
        Server a = newServer();
        a.connect();
        assertNull(host.playingServerName());
        a.stream(44100);
        await("header1");
        assertTrue(host.isPlaying());
    }

    @Test
    public void theOfferFollowsTheCodecsInTheirOrderAndOpusIsOnlyAt48000Hz() {
        java.util.List<de.yaacc.sendspin.session.PlayerMessages.Offer> all = SendspinPlayerHost.offers(java.util.Arrays.asList("pcm", "flac", "opus"));
        assertEquals("pcm", all.get(0).codec);
        assertEquals("flac", all.get(2).codec);
        de.yaacc.sendspin.session.PlayerMessages.Offer last = all.get(all.size() - 1);
        assertEquals("opus", last.codec);
        assertEquals(48000, last.sampleRate);
        assertEquals(2, last.channels);
        assertEquals("48000 and 44100 for pcm and flac, one for opus", 5, all.size());
        java.util.List<de.yaacc.sendspin.session.PlayerMessages.Offer> flacOnly = SendspinPlayerHost.offers(java.util.Collections.singletonList("flac"));
        assertEquals(2, flacOnly.size());
        for (de.yaacc.sendspin.session.PlayerMessages.Offer o : flacOnly) {
            assertEquals("flac", o.codec);
        }
        assertEquals("nothing known: pcm", "pcm", SendspinPlayerHost.offers(java.util.Collections.<String>emptyList()).get(0).codec);
        assertEquals("opus", SendspinPlayerHost.offers(java.util.Arrays.asList("opus", "pcm")).get(0).codec);
    }

    /** A server that activates the controller role (and the player) on the connection of the player, as Music Assistant does. */
    private Server connectWithController(boolean playback) throws Exception {
        Server a = newServer();
        Future<ServerHandshake.Result> h = a.link.onHub(
                () -> ServerHandshake.perform(a.link.playerWs, a.identity, id -> ServerHandshake.PskChoice.sentinel(), new SecureRandom()));
        host.accept(a.link.hubLink());
        a.channel = h.get(5, TimeUnit.SECONDS).channel;
        a.channel.sendJson(SendspinMessages.serverHello("Server"));
        assertEquals("client/hello", a.next().type());
        a.channel.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":" + (playback ? "[\"playback\"]" : "[]")
                + ",\"active_roles\":[\"player@v1\",\"controller@v1\"]}}");
        assertEquals("client/state", a.next().type());
        return a;
    }

    @Test(timeout = 30000)
    public void theCardOfThisPhoneFindsTheControllerRoleOfTheServerThatPlaysToIt() throws Exception {
        assertEquals("no session: no control", null, newHostControl());
        Server a = connectWithController(true);
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (host.activeControl() == null && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue("the controller role of the player's connection", host.activeControl() != null);
        a.channel.sendJson(de.yaacc.sendspin.session.ControllerServerMessages.serverState(
                new de.yaacc.sendspin.session.ControllerServerMessages.ControllerView(java.util.Arrays.asList("play", "pause", "stop"),
                        40, false, "off", false, null), null));
        while (host.activeControl().controller() == null && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(host.activeControl().pause());
        assertEquals("client/command", a.next().type());
    }

    @Test(timeout = 30000)
    public void aServerWithoutTheControllerRoleGivesTheCardNoControl() throws Exception {
        Server a = newServer();
        a.connect();
        Thread.sleep(200);
        assertEquals(null, host.activeControl());
    }

    private Object newHostControl() throws Exception {
        newServer(); // makes the host
        return host.activeControl();
    }
}
