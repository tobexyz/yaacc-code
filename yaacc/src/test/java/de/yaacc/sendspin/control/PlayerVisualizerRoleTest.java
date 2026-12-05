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
import de.yaacc.sendspin.session.VisualizerMessages;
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
 * The visualizer role of a player (a client that is a player too), end to end on the JVM: the real server connection ({@link HubConnection})
 * with its controller host and the {@link VisualizerFeed}, against the real player session that lists the role. The tone of a group that plays
 * reaches the display of the player as loudness, spectrum and peaks once the app plays to it; without the {@code playback} activity or without the
 * role nothing is streamed, and a stop ends what is shown.
 */
public class PlayerVisualizerRoleTest {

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
    private final VisualizerFeed feed = new VisualizerFeed();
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

    private volatile boolean feeding;
    private Thread feeder;

    @After
    public void tearDown() throws Exception {
        feeding = false;
        if (feeder != null) {
            feeder.join(2000);
        }
        for (AutoCloseable c : toClose) {
            c.close();
        }
        host.close();
    }

    /** The hub with the player behind a fake line; the player lists these display roles. */
    private DisplayRoles connect(boolean visualizer, HubConnection[] hubOut) throws Exception {
        final FakePlayer fake = new FakePlayer().open();
        toClose.add(fake);
        Connector serverSide = (endpoint, random) -> fake.hubLink();
        HubConnection hub = new HubConnection(new Endpoint("127.0.0.1", 8928, "/sendspin"), serverKeys, new SendspinPolicy(new MapStore()),
                serverSide, HubClock.SYSTEM, new SecureRandom(), "Phone", null);
        host.setVisualizerFeed(feed);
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
        if (visualizer) {
            session.setDisplayRoles(DisplayRoles.roles(false, false, false, true), state);
        }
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

    private long now() {
        return sessions.get(0).serverNowMicros();
    }

    /** Feeds the group a 1 kHz tone in 20 ms chunks, in real time and 400 ms ahead of the time they are heard, like the streamer does. */
    private void feedTone() {
        feeding = true;
        feeder = new Thread(() -> {
            final int rate = 48000;
            final int frames = rate / 50;
            long next = HubClock.SYSTEM.nowMicros() + 400_000L;
            long n = 0;
            while (feeding) {
                byte[] pcm = new byte[frames * 4];
                for (int i = 0; i < frames; i++) {
                    short v = (short) Math.round(20000 * Math.sin(2 * Math.PI * 1000.0 * (n + i) / rate));
                    pcm[4 * i] = (byte) v;
                    pcm[4 * i + 1] = (byte) (v >> 8);
                    pcm[4 * i + 2] = (byte) v;
                    pcm[4 * i + 3] = (byte) (v >> 8);
                }
                feed.offer("leader", rate, next, pcm, 0, pcm.length);
                n += frames;
                next += 20_000L;
                long wait = (next - 400_000L - HubClock.SYSTEM.nowMicros()) / 1000L;
                if (wait > 0) {
                    try {
                        Thread.sleep(wait);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }, "tone");
        feeder.setDaemon(true);
        feeder.start();
    }

    @Test(timeout = 60000)
    public void theToneOfTheGroupReachesTheDisplayOfThePlayerWhileThePhonePlaysToIt() throws Exception {
        HubConnection[] hubs = new HubConnection[1];
        DisplayRoles state = connect(true, hubs);
        assertTrue(hubs[0].startPlayback());
        feedTone();

        waitFor("a spectrum", () -> {
            DisplayRoles.VisualizerView v = state.visualizer(now());
            return v != null && v.spectrum != null && v.loudness >= 0;
        });
        DisplayRoles.VisualizerView view = state.visualizer(now());
        assertEquals(32, view.spectrum.length);
        int loudest = 0;
        for (int i = 1; i < view.spectrum.length; i++) {
            if (view.spectrum[i] > view.spectrum[loudest]) {
                loudest = i;
            }
        }
        // 1 kHz on 32 mel bins from 40 Hz to 16 kHz: the HTK mel of 1 kHz is about 1000 of 2840, i.e. around bin 11
        assertTrue("the tone is in the lower middle of the bins, not at the ends: " + loudest, loudest >= 8 && loudest <= 14);
        assertTrue("a full scale tone of 20000 of 32768 is well above -60 dB: " + view.loudness, view.loudness > 40000);
    }

    @Test(timeout = 60000)
    public void withoutThePlaybackActivityNothingIsStreamed() throws Exception {
        DisplayRoles state = connect(true, new HubConnection[1]);
        feedTone();

        Thread.sleep(800);
        assertNull(state.visualizer(now()));
        assertFalse("no analysis is spent", feed.wanted());
    }

    @Test(timeout = 60000)
    public void aPlayerThatDoesNotListTheRoleGetsNothing() throws Exception {
        HubConnection[] hubs = new HubConnection[1];
        DisplayRoles state = connect(false, hubs);
        assertTrue(hubs[0].startPlayback());
        feedTone();

        Thread.sleep(800);
        assertNull(state.visualizer(now()));
        assertFalse(feed.wanted());
    }

    @Test(timeout = 60000)
    public void whenThePhoneStopsPlayingTheDisplayShowsNothingAgain() throws Exception {
        HubConnection[] hubs = new HubConnection[1];
        DisplayRoles state = connect(true, hubs);
        assertTrue(hubs[0].startPlayback());
        feedTone();
        waitFor("a loudness", () -> {
            DisplayRoles.VisualizerView v = state.visualizer(now());
            return v != null && v.loudness >= 0;
        });

        hubs[0].stopPlayback();

        waitFor("the role ends", () -> state.visualizer(now()) == null);
        Thread.sleep(500);
        assertNull("no frame comes back after the end", state.visualizer(now()));
        assertFalse(feed.wanted());
    }
}
