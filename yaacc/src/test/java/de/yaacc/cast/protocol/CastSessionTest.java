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
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

import de.yaacc.cast.FakeCastDevice;
import de.yaacc.cast.FakeCastReceiver;
import de.yaacc.multiroom.engine.MonotonicClock;

/**
 * Cast 2.4 (issue 372): the use of one device, against a scripted device: launch, load, the controls, what the device reports, what goes wrong. Times are short through
 * the config; the clock is the test's own where the position is checked.
 */
public class CastSessionTest {
    private static final String URL = "http://192.168.1.10:8080/a.mp3";

    private FakeCastReceiver receiver;
    private FakeCastDevice device;
    private ScheduledExecutorService executor;
    private CastSession session;
    private final long started = System.nanoTime();
    private final AtomicLong now = new AtomicLong(1000);     // added to the real time: the time of the session moves, and the test can jump ahead
    private final List<CastDeviceState> states = new CopyOnWriteArrayList<>();
    private final List<String> errors = new CopyOnWriteArrayList<>();
    private final List<CastDeviceState> ended = new CopyOnWriteArrayList<>();

    private final CastSession.Listener listener = new CastSession.Listener() {
        @Override
        public void onStateChanged(CastDeviceState state) {
            states.add(state);
        }

        @Override
        public void onPlaybackError(String message) {
            errors.add(message);
        }

        @Override
        public void onItemEnded(CastDeviceState state) {
            ended.add(state);
        }
    };

    private static CastSession.Config fast() {
        CastSession.Config c = new CastSession.Config();
        c.idleCloseMillis = 400;
        c.reconnectDelayMillis = 50;
        c.stableMillis = 1000;
        c.requestTimeoutMillis = 400;
        c.launchTimeoutMillis = 500;
        c.loadTimeoutMillis = 600;
        return c;
    }

    @Before
    public void setUp() throws Exception {
        receiver = FakeCastReceiver.start();
        device = new FakeCastDevice();
        receiver.setHandler(device);
        executor = Executors.newSingleThreadScheduledExecutor();
        session = newSession(fast());
    }

    private CastSession newSession(CastSession.Config config) {
        CastConnection.Config connection = new CastConnection.Config();
        connection.connectTimeoutMillis = 2000;
        connection.pingAfterMillis = 2000;
        connection.deadAfterMillis = 5000;
        connection.tickMillis = 50;
        return new CastSession(CastSession.connectorFor(new InetSocketAddress("127.0.0.1", receiver.port()), connection), listener, config, () -> now.get() + (System.nanoTime() - started) / 1_000_000L, executor);
    }

    @After
    public void tearDown() {
        session.close();
        executor.shutdownNow();
        receiver.close();
    }

    private void await(String what, Predicate<CastDeviceState> condition) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            if (condition.test(session.getState())) {
                return;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("timed out waiting for " + what + "; the state is " + session.getState());
    }

    private void awaitReceived(String what, Predicate<JSONObject> condition) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            if (!sent(condition).isEmpty()) {
                return;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("the device did not get " + what);
    }

    /** What the device got, parsed, that fits. */
    private List<JSONObject> sent(Predicate<JSONObject> condition) {
        List<JSONObject> out = new ArrayList<>();
        for (CastMessage m : receiver.all()) {
            try {
                if (m.payloadUtf8() != null && m.payloadUtf8().startsWith("{")) {
                    JSONObject o = new JSONObject(m.payloadUtf8());
                    o.put("_ns", m.namespace());
                    o.put("_to", m.destinationId());
                    if (condition.test(o)) {
                        out.add(o);
                    }
                }
            } catch (Exception ignored) {
                // not JSON
            }
        }
        return out;
    }

    private static Predicate<JSONObject> type(String type) {
        return o -> type.equals(o.optString("type"));
    }

    private void loadAndPlay() throws Exception {
        session.acquire();
        session.load(CastMedia.music(URL, "audio/mpeg", "Song", "Artist", "Album", null), true, 0);
        await("playing", s -> s.getPlayback() == CastMediaStatus.PlayerState.PLAYING);
    }

    // ---- launch and load

    @Test
    public void loadLaunchesTheDefaultMediaReceiverConnectsToItAndLoads() throws Exception {
        loadAndPlay();
        List<JSONObject> launches = sent(type("LAUNCH"));
        assertEquals(1, launches.size());
        assertEquals(CastNamespaces.DEFAULT_MEDIA_RECEIVER, launches.get(0).getString("appId"));
        assertEquals("the connect to the receiver comes first, then the one to the application", "receiver-0", device.connectedTo.get(0));
        assertTrue(device.connectedTo.contains(FakeCastDevice.TRANSPORT));
        List<JSONObject> loads = sent(type("LOAD"));
        assertEquals(1, loads.size());
        assertEquals(FakeCastDevice.SESSION, loads.get(0).getString("sessionId"));
        assertEquals(FakeCastDevice.TRANSPORT, loads.get(0).getString("_to"));
        assertEquals(URL, loads.get(0).getJSONObject("media").getString("contentId"));
        assertTrue(loads.get(0).getBoolean("autoplay"));
        assertTrue(session.getState().isReceiverReady());
        assertEquals(CastDeviceState.Link.CONNECTED, session.getState().getLink());
        assertEquals(CastDeviceState.Pending.NONE, session.getState().getPending());
        assertEquals(URL, session.getState().getContentId());
        assertEquals(120.0, session.getState().getDuration(), 0.0);
        assertFalse(session.getState().isItemFromElsewhere());
    }

    @Test
    public void aRunningApplicationIsReusedWithoutLaunch() throws Exception {
        device.appRunning = true;
        loadAndPlay();
        assertTrue("no LAUNCH for a running application", sent(type("LAUNCH")).isEmpty());
        assertEquals(1, sent(type("LOAD")).size());
    }

    @Test
    public void aSecondLoadReplacesTheItemAndTheOldOneEndingDoesNotEndTheNew() throws Exception {
        loadAndPlay();
        long first = session.getState().getMediaSessionId();
        session.load(CastMedia.music("http://192.168.1.10:8080/b.mp3", "audio/mpeg", "B", "", "", null), true, 0);
        await("the second item", s -> s.getMediaSessionId() != first && s.getPlayback() == CastMediaStatus.PlayerState.PLAYING);
        assertEquals("http://192.168.1.10:8080/b.mp3", session.getState().getContentId());
        assertTrue("the old item being interrupted is not the end of the new one", ended.isEmpty());
        assertFalse(session.getState().hasEnded());
        assertFalse("the replacing item is ours", session.getState().isItemFromElsewhere());
        assertEquals(1, sent(type("LAUNCH")).size());
        device.finishItem();
        await("its end", CastDeviceState::hasEnded);
        Thread.sleep(100);
        assertEquals("the end of the second item is ours", 1, ended.size());
    }

    @Test
    public void anOlderSessionThatReportsLateChangesNothing() throws Exception {
        loadAndPlay();
        long first = session.getState().getMediaSessionId();
        session.load(CastMedia.generic("http://192.168.1.10:8080/b.mp3", "audio/mpeg"), true, 0);
        await("the second item", s -> s.getMediaSessionId() != first && s.getPlayback() == CastMediaStatus.PlayerState.PLAYING);
        long second = session.getState().getMediaSessionId();
        device.say(CastNamespaces.MEDIA, FakeCastDevice.TRANSPORT, "{\"type\":\"MEDIA_STATUS\",\"status\":[{\"mediaSessionId\":" + first
                + ",\"playerState\":\"IDLE\",\"idleReason\":\"FINISHED\",\"currentTime\":9,\"media\":{\"contentId\":\"old\"}}]}");
        session.pause();
        await("a round trip after it", s -> s.getPlayback() == CastMediaStatus.PlayerState.PAUSED);
        assertEquals(second, session.getState().getMediaSessionId());
        assertFalse(session.getState().hasEnded());
        assertTrue(ended.isEmpty());
        boolean sawSecond = false;
        for (CastDeviceState seen : states) {
            sawSecond |= seen.getMediaSessionId() == second;
            assertFalse("the old session must never show again, not even for a moment", sawSecond && seen.getMediaSessionId() == first);
        }
    }

    @Test
    public void loadWithoutAutoplayStartsPaused() throws Exception {
        session.acquire();
        session.load(CastMedia.generic(URL, "audio/mpeg"), false, 12.5);
        await("paused", s -> s.getPlayback() == CastMediaStatus.PlayerState.PAUSED);
        JSONObject load = sent(type("LOAD")).get(0);
        assertFalse(load.getBoolean("autoplay"));
        assertEquals(12.5, load.getDouble("currentTime"), 0.0);
    }

    @Test
    public void theEndOfAnItemIsReportedOnce() throws Exception {
        loadAndPlay();
        device.finishItem();
        await("the end", CastDeviceState::hasEnded);
        device.finishItem();                  // the same report twice
        Thread.sleep(150);
        assertEquals(1, ended.size());
        assertEquals(URL, ended.get(0).getContentId());
    }

    @Test
    public void anItemOfAnotherSenderIsFlaggedAndItsEndIsNotOurs() throws Exception {
        loadAndPlay();
        device.externalLoad("http://other/x.mp3");
        await("the other item", CastDeviceState::isItemFromElsewhere);
        device.finishItem();
        await("its end", CastDeviceState::hasEnded);
        Thread.sleep(100);
        assertTrue("the end of an item that this session did not load is not reported to the player", ended.isEmpty());
    }

    // ---- the controls

    @Test
    public void pauseAndPlayAndSeekAndStopUseTheMediaSession() throws Exception {
        loadAndPlay();
        long id = session.getState().getMediaSessionId();
        session.pause();
        await("paused", s -> s.getPlayback() == CastMediaStatus.PlayerState.PAUSED);
        session.play();
        await("playing again", s -> s.getPlayback() == CastMediaStatus.PlayerState.PLAYING);
        session.seek(33.5);
        await("seek", s -> s.getPosition() == 33.5);
        session.stopMedia();
        await("idle", s -> s.getPlayback() == CastMediaStatus.PlayerState.IDLE);
        for (String t : new String[]{"PAUSE", "PLAY", "SEEK", "STOP"}) {
            List<JSONObject> got = sent(o -> t.equals(o.optString("type")) && CastNamespaces.MEDIA.equals(o.optString("_ns")));
            assertEquals(t, 1, got.size());
            assertEquals(id, got.get(0).getLong("mediaSessionId"));
            assertEquals(FakeCastDevice.SESSION, got.get(0).getString("sessionId"));
        }
        assertEquals(CastMediaStatus.IdleReason.CANCELLED, session.getState().getIdleReason());
        assertFalse("a stop of ours is not the end of the item", session.getState().hasEnded());
        assertTrue(ended.isEmpty());
    }

    @Test
    public void aCommandWithoutAMediaSessionIsNotSentAndSaysSo() throws Exception {
        session.acquire();
        session.pause();
        await("the error", s -> !s.getLastError().isEmpty());
        assertTrue(sent(type("PAUSE")).isEmpty());
        assertEquals(1, errors.size());
    }

    @Test
    public void thePositionMovesWhilePlayingAndStopsWhilePaused() throws Exception {
        loadAndPlay();
        CastDeviceState s = session.getState();
        long at = s.getPositionAt();
        assertEquals(s.getPosition() + 10, s.positionNow(at + 10_000), 0.001);
        assertEquals("never past the end", 120.0, s.positionNow(at + 1_000_000), 0.0);
        session.pause();
        await("paused", x -> x.getPlayback() == CastMediaStatus.PlayerState.PAUSED);
        CastDeviceState paused = session.getState();
        assertEquals(paused.getPosition(), paused.positionNow(paused.getPositionAt() + 50_000), 0.0);
    }

    @Test
    public void theVolumeAndMuteGoToTheReceiverAndAreReadBack() throws Exception {
        loadAndPlay();
        session.setVolume(0.3);
        await("volume", s -> Math.abs(s.getVolume() - 0.3) < 1e-9);
        session.setMuted(true);
        await("mute", s -> Boolean.TRUE.equals(s.getMuted()));
        assertEquals(0.3, device.volume(), 1e-9);
        assertEquals("receiver-0", sent(type("SET_VOLUME")).get(0).getString("_to"));
    }

    @Test
    public void volumeChangesThatWaitForABusySessionAreSentAsTheLastOne() throws Exception {
        loadAndPlay();
        int before = sent(type("SET_VOLUME")).size();
        java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(1);
        executor.execute(() -> {
            try {
                busy.await();
            } catch (InterruptedException ignored) {
                // the test ends
            }
        });
        for (int i = 1; i <= 49; i++) {
            session.setVolume(i / 100.0);
        }
        busy.countDown();
        await("the last volume", s -> Math.abs(s.getVolume() - 0.49) < 1e-9);
        assertEquals("only the last value is sent", before + 1, sent(type("SET_VOLUME")).size());
        session.setVolume(0.2);
        await("a later volume still goes out", s -> Math.abs(s.getVolume() - 0.2) < 1e-9);
    }

    @Test
    public void stopApplicationStopsItByItsSession() throws Exception {
        loadAndPlay();
        session.stopApplication();
        await("the application is gone", s -> !s.isReceiverReady());
        List<JSONObject> stops = sent(o -> "STOP".equals(o.optString("type")) && CastNamespaces.RECEIVER.equals(o.optString("_ns")));
        assertEquals(1, stops.size());
        assertEquals(FakeCastDevice.SESSION, stops.get(0).getString("sessionId"));
        assertEquals(CastMediaStatus.PlayerState.UNKNOWN, session.getState().getPlayback());
    }

    @Test
    public void whenTheApplicationIsStoppedByAnotherSenderTheMediaIsGone() throws Exception {
        loadAndPlay();
        device.dropApp();
        await("gone", s -> !s.isReceiverReady());
        assertEquals(CastMediaStatus.PlayerState.UNKNOWN, session.getState().getPlayback());
        assertEquals(-1, session.getState().getMediaSessionId());
        // and the next load launches again
        session.load(CastMedia.generic(URL, "audio/mpeg"), true, 0);
        await("playing again", s -> s.getPlayback() == CastMediaStatus.PlayerState.PLAYING);
        assertEquals(2, sent(type("LAUNCH")).size());
    }

    // ---- what goes wrong

    @Test
    public void aRefusedLoadIsAVisibleFailureWithTheDevicesReason() throws Exception {
        device.loadAnswer = "LOAD_FAILED";
        device.errorReason = "Media format is not supported";
        session.acquire();
        session.load(CastMedia.generic(URL, "audio/flac"), true, 0);
        await("the error", s -> !s.getLastError().isEmpty());
        assertTrue(session.getState().getLastError(), session.getState().getLastError().contains("Media format is not supported"));
        assertEquals(CastDeviceState.Pending.NONE, session.getState().getPending());
        assertEquals(1, errors.size());
        assertEquals(1, session.getState().getErrorSerial());
    }

    @Test
    public void aLaunchError() throws Exception {
        device.launchAnswer = "LAUNCH_ERROR";
        device.errorReason = "NOT_FOUND";
        session.acquire();
        session.load(CastMedia.generic(URL, "audio/mpeg"), true, 0);
        await("the error", s -> !s.getLastError().isEmpty());
        assertTrue(session.getState().getLastError().contains("NOT_FOUND"));
        assertTrue(sent(type("LOAD")).isEmpty());
        assertEquals(CastDeviceState.Pending.NONE, session.getState().getPending());
    }

    @Test
    public void aLaunchThatIsNeverAnsweredTimesOut() throws Exception {
        device.silentLaunch = true;
        session.acquire();
        session.load(CastMedia.generic(URL, "audio/mpeg"), true, 0);
        await("the time out", s -> !s.getLastError().isEmpty());
        assertTrue(sent(type("LOAD")).isEmpty());
        assertEquals(CastDeviceState.Pending.NONE, session.getState().getPending());
        assertEquals(1, errors.size());
    }

    @Test
    public void aLoadThatIsNeverAnsweredTimesOut() throws Exception {
        device.silentLoad = true;
        session.acquire();
        session.load(CastMedia.generic(URL, "audio/mpeg"), true, 0);
        await("pending", s -> s.getPending() == CastDeviceState.Pending.LOAD);
        await("the time out", s -> !s.getLastError().isEmpty());
        assertEquals(CastDeviceState.Pending.NONE, session.getState().getPending());
    }

    @Test
    public void textsOfADeviceAreCleanedAndCut() throws Exception {
        StringBuilder reason = new StringBuilder("bad\u0007\n");
        for (int i = 0; i < 500; i++) {
            reason.append('x');
        }
        device.loadAnswer = "LOAD_FAILED";
        device.errorReason = reason.toString();
        session.acquire();
        session.load(CastMedia.generic(URL, "audio/mpeg"), true, 0);
        await("the error", s -> !s.getLastError().isEmpty());
        String text = session.getState().getLastError();
        assertTrue(text.length() < 300);
        assertFalse(text.contains("\u0007"));
        assertFalse(text.contains("\n"));
    }

    @Test
    public void unknownAndBrokenMessagesAreIgnored() throws Exception {
        loadAndPlay();
        device.say(CastNamespaces.MEDIA, FakeCastDevice.TRANSPORT, "{\"type\":\"SOMETHING_NEW\",\"x\":[1,2,{\"y\":null}]}");
        device.say(CastNamespaces.MEDIA, FakeCastDevice.TRANSPORT, "not json at all");
        device.say(CastNamespaces.RECEIVER, "receiver-0", "{\"type\":\"RECEIVER_STATUS\",\"status\":\"wrong type\"}");
        device.say("urn:x-cast:com.example.custom", FakeCastDevice.TRANSPORT, "{\"type\":\"PLAY\"}");
        session.pause();
        await("still working", s -> s.getPlayback() == CastMediaStatus.PlayerState.PAUSED);
        assertTrue(session.getState().isReceiverReady());
    }

    @Test
    public void aDeviceThatIsNotThereIsAFailureWithAReason() throws Exception {
        receiver.close();
        session.acquire();
        session.load(CastMedia.generic(URL, "audio/mpeg"), true, 0);
        await("failed", s -> s.getLink() == CastDeviceState.Link.FAILED);
        assertFalse(session.getState().getLastError().isEmpty());
        assertEquals(1, errors.size());
    }

    // ---- the connection comes and goes

    @Test
    public void aLostConnectionIsRetriedOnceAndTheStateIsAskedAgain() throws Exception {
        loadAndPlay();
        int connections = receiver.connections();
        receiver.closeClient();
        await("a second connection", s -> receiver.connections() > connections && s.getLink() == CastDeviceState.Link.CONNECTED);
        await("the state again", s -> s.isReceiverReady() && s.getPlayback() == CastMediaStatus.PlayerState.PLAYING);
    }

    @Test
    public void aSecondLossBeforeTheConnectionWasStableIsAFailure() throws Exception {
        CastSession.Config config = fast();
        config.stableMillis = 60_000;
        session.close();
        session = newSession(config);
        loadAndPlay();
        int connections = receiver.connections();
        receiver.closeClient();
        await("the retry", s -> receiver.connections() > connections && s.getLink() == CastDeviceState.Link.CONNECTED);
        receiver.closeClient();
        await("failed", s -> s.getLink() == CastDeviceState.Link.FAILED);
        assertFalse(session.getState().getLastError().isEmpty());
    }

    @Test
    public void aLossWithNobodyUsingTheDeviceJustGoesIdle() throws Exception {
        session.connect();
        await("connected", s -> s.getLink() == CastDeviceState.Link.CONNECTED);
        session.acquire();
        session.release();
        receiver.closeClient();
        await("idle", s -> s.getLink() == CastDeviceState.Link.IDLE);
        assertEquals(1, receiver.connections());
    }

    @Test
    public void theConnectionClosesAfterTheIdleTimeWhenNobodyUsesTheDevice() throws Exception {
        session.acquire();
        session.connect();
        await("connected", s -> s.getLink() == CastDeviceState.Link.CONNECTED);
        session.release();
        await("closed by idleness", s -> s.getLink() == CastDeviceState.Link.IDLE);
    }

    @Test
    public void aUsedDeviceKeepsItsConnection() throws Exception {
        session.acquire();
        session.connect();
        await("connected", s -> s.getLink() == CastDeviceState.Link.CONNECTED);
        Thread.sleep(fast().idleCloseMillis * 3);
        assertEquals(CastDeviceState.Link.CONNECTED, session.getState().getLink());
    }

    @Test
    public void closeEndsEverythingAndLaterCommandsDoNothing() throws Exception {
        loadAndPlay();
        session.close();
        int sentBefore = receiver.all().size();
        session.pause();
        session.load(CastMedia.generic(URL, "audio/mpeg"), true, 0);
        Thread.sleep(200);
        assertEquals(sentBefore, receiver.all().size());
        assertNotNull(session.getState());
        session.close();
    }

    @Test
    public void theStateIsReportedToTheListenerInOrderAndNeverWithAnOlderMediaSession() throws Exception {
        loadAndPlay();
        long last = -1;
        for (CastDeviceState s : states) {
            assertTrue("media session ids only grow: " + s.getMediaSessionId() + " after " + last, s.getMediaSessionId() >= last || s.getMediaSessionId() == -1);
            last = Math.max(last, s.getMediaSessionId());
        }
        assertFalse(states.isEmpty());
        AtomicInteger n = new AtomicInteger(states.size());
        assertTrue(n.get() > 1);
    }
}
