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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.yaacc.sendspin.SendspinPolicy;
import de.yaacc.sendspin.StringSetStore;
import de.yaacc.sendspin.client.DisplayRoles;
import de.yaacc.sendspin.client.PlayerSession;
import de.yaacc.sendspin.hub.Connector;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.hub.HubClock;
import de.yaacc.sendspin.hub.HubConnection;
import de.yaacc.sendspin.secure.Identity;
import de.yaacc.sendspin.session.ControllerMessages;
import de.yaacc.sendspin.session.FakePlayer;
import de.yaacc.sendspin.session.PlayerMessages;
import de.yaacc.sendspin.session.WsConnection;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Metadata, artwork and colour for a player (the display roles of a client that is a player too), end to end on the JVM: the real server
 * connection ({@link HubConnection}) with its controller host, against the real player session that lists the roles. What the app plays
 * and the colours of its audio reach the player's display, and a role the player does not list is not activated.
 */
public class PlayerDisplayRolesTest {

    private static final class Group implements PlaybackBridge.Group {
        volatile String title = "Song one";
        volatile ColorAnalyzer.Frame color;
        volatile String art = "http://192.168.0.2/one.jpg";

        @Override public String id() { return "leader"; }
        @Override public String name() { return "Kitchen"; }
        @Override public boolean isPlaying() { return true; }
        @Override public long activitySerial() { return 1; }
        @Override public int itemCount() { return 3; }
        @Override public long durationMs() { return 180_000L; }
        @Override public long positionMs() { return 5_000L; }
        @Override public int volume() { return 40; }
        @Override public boolean isMuted() { return false; }
        @Override public boolean supportsVolume() { return true; }
        @Override public boolean supportsMute() { return true; }
        @Override public boolean supportsPlayModes() { return true; }
        @Override public String repeat() { return "off"; }
        @Override public boolean isShuffle() { return false; }
        @Override public String title() { return title; }
        @Override public String artist() { return "Artist"; }
        @Override public String album() { return "Album"; }
        @Override public String artworkUrl() { return art; }
        @Override public int year() { return 0; }
        @Override public int track() { return 0; }
        @Override public ColorAnalyzer.Frame color() { return color; }
        @Override public void play() { }
        @Override public void pause() { }
        @Override public void stop() { }
        @Override public void next() { }
        @Override public void previous() { }
        @Override public void setVolume(int p) { }
        @Override public void setMuted(boolean m) { }
        @Override public void setRepeat(String m) { }
        @Override public void setShuffle(boolean on) { }
        @Override public void seekTo(long ms) { }
    }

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

    private static final class Audio implements PlayerSession.Audio {
        @Override public void start(String codec, int sampleRate, int channels, int bitDepth, byte[] codecHeader) { }
        @Override public void chunk(long serverTimestampMicros, byte[] pcm) { }
        @Override public void clear(Long fromTimestamp) { }
        @Override public void end() { }
    }

    private static final class Controls implements PlayerSession.Controls {
        @Override public int volume() { return 50; }
        @Override public boolean muted() { return false; }
        @Override public int outputDelayMs() { return 0; }
        @Override public void setVolume(int v) { }
        @Override public void setMuted(boolean m) { }
        @Override public void setOutputDelayMs(int ms) { }
    }

    private final Group group = new Group();
    private final List<String> encoded = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final ControllerLogic logic = new ControllerLogic(() -> java.util.Collections.<PlaybackBridge.Group>singletonList(group), "Phone",
            new SecureRandom());
    private final ControllerHost host = new ControllerHost(
            logic,
            HubClock.SYSTEM, () -> true, 4, (url, format, width, height) -> {
        encoded.add(url + " " + format + " " + width + "x" + height);
        byte[] image = new byte[3000];
        Arrays.fill(image, (byte) 7);
        return image;
    });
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

    private static ColorAnalyzer.Frame frame(long ts, int r) {
        return new ColorAnalyzer.Frame(ts, new int[]{1, 2, 3}, new int[]{240, 241, 242}, new int[]{r, 10, 20}, new int[]{20, r, 10},
                new int[]{250, 250, 250}, new int[]{5, 5, 5});
    }

    /** The hub with the player behind a fake line; the player lists these display roles. */
    private DisplayRoles connect(boolean metadata, boolean artwork, boolean color, HubConnection[] hubOut) throws Exception {
        final FakePlayer fake = new FakePlayer().open();
        toClose.add(fake);
        Connector serverSide = (endpoint, random) -> fake.hubLink();
        HubConnection hub = new HubConnection(new Endpoint("127.0.0.1", 8928, "/sendspin"), serverKeys, new SendspinPolicy(new MapStore()),
                serverSide, HubClock.SYSTEM, new SecureRandom(), "Phone", null);
        hub.setControllerHost(host);
        // the group of the player is the group of the app's playback: the same id on both sides (the hub shares one table of ids)
        hub.setGroupSource(new HubConnection.GroupSource() {
            @Override
            public String groupId() {
                return logic.groupIdOf("leader");
            }

            @Override
            public String groupName() {
                return "Phone";
            }
        });
        toClose.add(hub::close);
        hubOut[0] = hub;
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
        PlayerSession session = new PlayerSession(clientEnd, clientKeys, true, null, HubClock.SYSTEM, new SecureRandom(), "Nokia",
                Arrays.asList(new PlayerMessages.Offer("pcm", 48000, 2, 16)), 1_000_000L, 500, 800, new Audio(), new Controls(), null);
        DisplayRoles state = new DisplayRoles();
        session.setDisplayRoles(DisplayRoles.roles(metadata, artwork, color), state);
        toClose.add(session::close);
        sessions.add(session);
        hub.start();
        session.start();
        waitFor("the hub asks for the approval", () -> hub.phase() == HubConnection.Phase.NEEDS_APPROVAL);
        hub.approve();
        waitFor("the player is available", () -> hub.phase() == HubConnection.Phase.AVAILABLE || hub.phase() == HubConnection.Phase.READY);
        return state;
    }

    private final List<PlayerSession> sessions = new ArrayList<>();

    private static void waitFor(String what, java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + 15_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(what, condition.getAsBoolean());
    }

    private String report() {
        PlayerSession s = sessions.isEmpty() ? null : sessions.get(0);
        return s == null ? "no session" : "session " + s.phase() + " " + s.endReason();
    }

    private long now() {
        return sessions.get(0).serverNowMicros();
    }

    @Test(timeout = 60000)
    public void aPlayerWithAllThreeDisplayRolesGetsWhatPlaysItsCoverAndTheColours() throws Exception {
        group.color = frame(1L, 200);
        HubConnection[] hubs = new HubConnection[1];
        DisplayRoles state = connect(true, true, true, hubs);

        try {
            waitFor("the title", () -> state.metadata(now()) != null && "Song one".equals(state.metadata(now()).title));
        } catch (AssertionError e) {
            throw new AssertionError(report() + " hub " + hubs[0].phase() + " " + hubs[0].endReason() + " metadata=" + state.metadata(now())
                    + " title=" + (state.metadata(now()) == null ? null : state.metadata(now()).title) + " color=" + state.color(now())
                    + " roles=" + sessions.get(0).display(), e);
        }
        assertEquals("Artist", state.metadata(now()).artist);
        assertEquals("Album", state.metadata(now()).album);
        waitFor("the colours", () -> state.color(now()) != null);
        assertEquals(200, state.color(now()).primary[0]);
        assertEquals(250, state.color(now()).onDark[2]);
        waitFor("the cover", () -> state.artwork(now()) != null);
        assertEquals(3000, state.artwork(now()).length);
        assertTrue(encoded.get(0).startsWith("http://192.168.0.2/one.jpg jpeg"));
    }

    @Test(timeout = 60000)
    public void theColoursFollowTheMusicAndATitleChangeIsToldToo() throws Exception {
        group.color = frame(1L, 200);
        DisplayRoles state = connect(true, false, true, new HubConnection[1]);
        waitFor("the first colours", () -> state.color(now()) != null && state.color(now()).primary[0] == 200);

        group.color = frame(2L, 90);
        waitFor("the new colours", () -> state.color(now()).primary[0] == 90);
        group.title = "Song two";
        host.refreshAll();
        waitFor("the new title", () -> "Song two".equals(state.metadata(now()).title));
    }

    @Test(timeout = 60000)
    public void aRoleThePlayerDoesNotListIsNotActivated() throws Exception {
        group.color = frame(1L, 200);
        DisplayRoles state = connect(true, false, false, new HubConnection[1]);

        waitFor("the title", () -> state.metadata(now()) != null);
        Thread.sleep(600);
        assertNull("no colour role, no colours", state.color(now()));
        assertNull("no artwork role, no cover", state.artwork(now()));
    }

    @Test(timeout = 60000)
    public void aPlayerWithoutDisplayRolesGetsNothingOfIt() throws Exception {
        connect(false, false, false, new HubConnection[1]);

        assertFalse("nothing is open for it", host.hasColorSessions());
    }

    @Test(timeout = 60000)
    public void theHostKnowsWhenSomeoneWantsColours() throws Exception {
        assertFalse(host.hasColorSessions());
        connect(true, false, true, new HubConnection[1]);

        waitFor("a colour session", host::hasColorSessions);
    }
}
