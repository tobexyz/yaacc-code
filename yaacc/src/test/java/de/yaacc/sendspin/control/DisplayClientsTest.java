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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.yaacc.sendspin.SendspinPolicy;
import de.yaacc.sendspin.StringSetStore;
import de.yaacc.sendspin.hub.Connector;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.hub.HubClock;
import de.yaacc.sendspin.hub.HubConnection;
import de.yaacc.sendspin.secure.Identity;
import de.yaacc.sendspin.session.Envelope;
import de.yaacc.sendspin.session.FakePlayer;
import de.yaacc.sendspin.session.SecureChannel;
import de.yaacc.sendspin.session.VisualizerMessages;

import org.junit.After;
import org.junit.Test;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A device that has display roles and no player role (an ESP32 with a visualizer, a picture frame with the cover, a lamp with the colours), seen from the
 * server connection ({@link HubConnection} with its controller host): it is served, whatever its roles are; it shows what the group of its link plays and
 * nothing while it is neither linked nor played to (the app's playback goes on in another group, perhaps in another room); a link starts it and an unlink
 * ends it.
 */
public class DisplayClientsTest {

    private static final class Group implements PlaybackBridge.Group {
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
        @Override public String title() { return "Song one"; }
        @Override public String artist() { return "Artist"; }
        @Override public String album() { return "Album"; }
        @Override public String artworkUrl() { return null; }
        @Override public int year() { return 0; }
        @Override public int track() { return 0; }
        @Override public ColorAnalyzer.Frame color() { return null; }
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

    private final Group group = new Group();
    private final ControllerLogic logic = new ControllerLogic(() -> java.util.Collections.<PlaybackBridge.Group>singletonList(group), "Phone",
            new SecureRandom());
    private final VisualizerFeed feed = new VisualizerFeed();
    private final ControllerHost host = new ControllerHost(logic, HubClock.SYSTEM, () -> true, 4,
            (url, format, width, height) -> new byte[100]);
    private final Identity serverKeys = Identity.generate(new SecureRandom());
    private final List<AutoCloseable> toClose = new ArrayList<>();
    private final LinkedBlockingQueue<Envelope> received = new LinkedBlockingQueue<>();
    /** The protocol id of the group of the device: its link (the app's group "leader") or its own id while it is alone. */
    private final AtomicReference<String> groupOfDevice = new AtomicReference<>("alone");
    private HubConnection hub;
    private SecureChannel peer;

    @After
    public void tearDown() throws Exception {
        for (AutoCloseable c : toClose) {
            c.close();
        }
        host.close();
    }

    /** The server side dials a device that says this in its hello; the first {@code server/activate} has arrived when this returns. */
    private Envelope connect(String roles, String supportObjects) throws Exception {
        final FakePlayer fake = new FakePlayer().open();
        toClose.add(fake);
        Connector serverSide = (endpoint, random) -> fake.hubLink();
        hub = new HubConnection(new Endpoint("127.0.0.1", 8928, "/sendspin"), serverKeys, new SendspinPolicy(new MapStore()), serverSide, HubClock.SYSTEM,
                new SecureRandom(), "Phone", null);
        host.setVisualizerFeed(feed);
        hub.setControllerHost(host);
        hub.setGroupSource(new HubConnection.GroupSource() {
            @Override
            public String groupId() {
                return groupOfDevice.get();
            }

            @Override
            public String groupName() {
                return "Phone";
            }
        });
        toClose.add(hub::close);
        hub.start();
        peer = fake.handshake();
        assertNotNull(peer);
        assertEquals("server/hello", peer.receive().envelope().type());
        peer.sendJson("{\"type\":\"client/hello\",\"payload\":{\"name\":\"Strip\",\"supported_roles\":" + roles + supportObjects
                + ",\"supported_pair_methods\":{\"pairing_psk\":{}},\"unpaired_access\":{\"enabled\":true}}}");
        Thread reader = new Thread(() -> {
            try {
                while (true) {
                    SecureChannel.Inbound in = peer.receive();
                    if (in.isJson()) {
                        received.add(in.envelope());
                    }
                }
            } catch (Exception ended) {
                // the connection is closed
            }
        }, "display-test-reader");
        reader.setDaemon(true);
        reader.start();
        return next("server/activate", 5000);
    }

    /** The next message of this type within the time (others are skipped), null if none came. */
    private Envelope next(String type, long millis) throws Exception {
        long deadline = System.nanoTime() + millis * 1_000_000L;
        while (true) {
            long left = (deadline - System.nanoTime()) / 1_000_000L;
            if (left <= 0) {
                return null;
            }
            Envelope e = received.poll(left, TimeUnit.MILLISECONDS);
            if (e == null) {
                return null;
            }
            if (e.type().equals(type)) {
                return e;
            }
        }
    }

    private static boolean lists(org.json.JSONArray array, String value) throws Exception {
        for (int i = 0; i < array.length(); i++) {
            if (value.equals(array.getString(i))) {
                return true;
            }
        }
        return false;
    }

    private void askForTheLoudness() throws Exception {
        peer.sendJson(VisualizerMessages.clientState(true, new VisualizerMessages.Request(Arrays.asList("loudness"), 30, null)));
    }

    @Test(timeout = 60000)
    public void aDeviceWithOnlyTheColourRoleIsServedAndNotRefusedAsUnusable() throws Exception {
        Envelope activation = connect("[\"color@v1\"]", "");
        assertNotNull("the device is activated", activation);
        assertTrue(lists(activation.payload().getJSONArray("active_roles"), "color@v1"));
        assertEquals(HubConnection.Phase.READY, hub.phase());
        assertFalse("it takes no audio", hub.hasPlayerRole());
        assertNull("so it offers no rate to a group", hub.audioRates());
    }

    @Test(timeout = 60000)
    public void aDeviceWithOnlyTheVisualizerRoleIsServedToo() throws Exception {
        Envelope activation = connect("[\"visualizer@v1\"]", ",\"visualizer@v1_support\":{\"buffer_capacity\":65536}");
        assertTrue(lists(activation.payload().getJSONArray("active_roles"), "visualizer@v1"));
        assertEquals(HubConnection.Phase.READY, hub.phase());
    }

    @Test(timeout = 60000)
    public void aDisplayThatIsNeitherLinkedNorPlayedToShowsNothingWhileAnotherGroupPlays() throws Exception {
        connect("[\"visualizer@v1\"]", ",\"visualizer@v1_support\":{\"buffer_capacity\":65536}");
        askForTheLoudness();
        host.refreshAll();
        assertNull("the group \"leader\" plays, the display is not in it: no stream", next("stream/start", 1500));
    }

    @Test(timeout = 60000)
    public void aLinkStartsTheDisplayWithTheStreamOfThatGroupAndAnUnlinkEndsIt() throws Exception {
        connect("[\"visualizer@v1\"]", ",\"visualizer@v1_support\":{\"buffer_capacity\":65536}");
        askForTheLoudness();
        assertNull(next("stream/start", 800));
        groupOfDevice.set(logic.groupIdOf("leader")); // linked to the leader of the group that plays
        host.refreshAll();
        Envelope activity = next("server/activate", 5000);
        assertNotNull("the display declares the playback activity for its stream", activity);
        assertTrue(lists(activity.payload().getJSONArray("activities"), "playback"));
        assertNotNull("and gets the stream of that group", next("stream/start", 5000));
        groupOfDevice.set("alone"); // unlinked
        host.refreshAll();
        assertNotNull("the stream ends", next("stream/end", 5000));
    }
}
