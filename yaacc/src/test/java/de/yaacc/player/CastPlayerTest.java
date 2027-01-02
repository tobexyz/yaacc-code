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
package de.yaacc.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.net.Uri;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;

import de.yaacc.R;
import de.yaacc.cast.FakeCastDevice;
import de.yaacc.cast.FakeCastReceiver;
import de.yaacc.cast.discovery.CastDirectory;
import de.yaacc.cast.discovery.CastEndpoint;
import de.yaacc.cast.discovery.CastReceiverDevice;
import de.yaacc.cast.protocol.CastConnection;
import de.yaacc.cast.protocol.CastMediaStatus;
import de.yaacc.cast.protocol.CastMessage;
import de.yaacc.cast.protocol.CastSession;
import de.yaacc.multiroom.engine.MonotonicClock;
import de.yaacc.upnp.UpnpClient;

/**
 * Issue 372, group 4: the Cast player against {@link FakeCastReceiver} with the scripted {@link FakeCastDevice}: what it sends for an item, how it follows the device (the
 * end of an item, a stop from outside, errors), the transport commands, volume and mute, and that leaving stops the item and closes the connection. Plain JVM, no fixed
 * port.
 */
public class CastPlayerTest {

    private static final long WAIT = 5_000;
    private static final String A = "http://192.168.0.5:8080/proxy/a";
    private static final String B = "http://192.168.0.5:8080/proxy/b";
    private static final String C = "http://192.168.0.5:8080/proxy/c";

    /** The port of the fake device; set before a player is made (the session is made in the constructor). */
    private static volatile int port;

    private final List<Integer> toasts = Collections.synchronizedList(new ArrayList<Integer>());
    private FakeCastReceiver receiver;
    private FakeCastDevice device;
    private CastPlayer player;
    private Context context;

    private final class TestPlayer extends CastPlayer {
        TestPlayer(UpnpClient client, CastReceiverDevice device) {
            super(client, device, "name", "short");
        }

        @Override
        protected CastSession createSession(CastSession.Listener listener, ScheduledExecutorService executor) {
            CastConnection.Config connection = new CastConnection.Config();
            connection.connectTimeoutMillis = 2_000;
            connection.pingAfterMillis = 5_000;
            connection.deadAfterMillis = 10_000;
            connection.tickMillis = 50;
            CastSession.Config config = new CastSession.Config();
            config.idleCloseMillis = 60_000; // only the player's own close can end the connection within a test
            config.reconnectDelayMillis = 50;
            config.requestTimeoutMillis = 1_000;
            config.launchTimeoutMillis = 1_500;
            config.loadTimeoutMillis = 2_000;
            return new CastSession(CastSession.connectorFor(new InetSocketAddress("127.0.0.1", port), connection), listener, config, MonotonicClock.SYSTEM, executor);
        }

        @Override
        protected PlayMode readDefaultPlayMode() {
            return PlayMode.of(PlayMode.RepeatMode.OFF, false);
        }

        @Override
        protected void showNotificationInternal() {
        }

        @Override
        public void startTimer(long duration) {
        }

        @Override
        protected void showToast(int textRes) {
            toasts.add(textRes);
        }
    }

    @Before
    public void setUp() throws Exception {
        context = mock(Context.class);
        // leaving cancels the notification, which asks the system for its manager and the app for its group notification
        when(context.getSystemService("notification")).thenReturn(mock(android.app.NotificationManager.class));
        when(context.getApplicationContext()).thenReturn(mock(de.yaacc.Yaacc.class));
        receiver = FakeCastReceiver.start();
        device = new FakeCastDevice();
        receiver.setHandler(device);
        port = receiver.port();
        player = newPlayer(port);
    }

    private CastPlayer newPlayer(int forPort) {
        port = forPort;
        UpnpClient client = mock(UpnpClient.class);
        when(client.getContext()).thenReturn(context);
        CastDirectory directory = new CastDirectory(() -> 0L, 30_000);
        directory.setManual(Collections.singletonList(new CastDirectory.Known(CastEndpoint.parse("127.0.0.1:" + forPort), "Fake")));
        CastReceiverDevice receiverDevice = CastReceiverDevice.of(directory.snapshot().get(0), null);
        return new TestPlayer(client, receiverDevice);
    }

    @After
    public void tearDown() {
        player.stopWorkers();
        receiver.close();
    }

    private static PlayableItem item(String url, String mime, String title) {
        PlayableItem item = new PlayableItem();
        Uri uri = mock(Uri.class);
        when(uri.toString()).thenReturn(url);
        item.setUri(uri);
        item.setMimeType(mime);
        item.setTitle(title);
        return item;
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long end = System.currentTimeMillis() + WAIT;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < end) {
            Thread.sleep(10);
        }
        assertTrue("condition not reached in time", condition.getAsBoolean());
    }

    /** The JSON of the messages of one type that the device received (LOAD, PAUSE, ...), in order. */
    private List<JSONObject> received(String type) throws Exception {
        List<JSONObject> found = new ArrayList<>();
        for (CastMessage message : receiver.all()) {
            String json = message.payloadUtf8();
            if (json != null && json.startsWith("{")) {
                JSONObject o = new JSONObject(json);
                if (type.equals(o.optString("type"))) {
                    found.add(o);
                }
            }
        }
        return found;
    }

    private void awaitCount(String type, int count) throws Exception {
        long end = System.currentTimeMillis() + WAIT;
        while (received(type).size() < count && System.currentTimeMillis() < end) {
            Thread.sleep(10);
        }
        assertEquals(type + " messages", count, received(type).size());
    }

    private String loadedUrl(int index) throws Exception {
        return received("LOAD").get(index).getJSONObject("media").getString("contentId");
    }

    private void startTwoItems() throws Exception {
        player.setItems(item(A, "audio/mpeg", "First"), item(B, "audio/mpeg", "Second"));
        player.play();
        awaitCount("LOAD", 1);
        await(() -> player.getSession().getState().getPlayback() == CastMediaStatus.PlayerState.PLAYING);
    }

    // ---- what is sent for an item

    @Test
    public void anItemIsLoadedWithItsUrlTypeAndTitleAndTheDevicesVolumeIsLeftAlone() throws Exception {
        player.setItems(item(A, "audio/mpeg", "First"));

        player.play();

        awaitCount("LOAD", 1);
        JSONObject load = received("LOAD").get(0);
        JSONObject media = load.getJSONObject("media");
        assertEquals(A, media.getString("contentId"));
        assertEquals("audio/mpeg", media.getString("contentType"));
        assertEquals("First", media.getJSONObject("metadata").getString("title"));
        assertTrue(load.getBoolean("autoplay"));
        assertEquals(0.0, load.getDouble("currentTime"), 0.0);
        assertEquals(0, received("SET_VOLUME").size());
        assertTrue(player.isPlaying());
    }

    @Test
    public void anItemWithoutAnAddressIsSkippedWithAMessage() throws Exception {
        PlayableItem broken = new PlayableItem();
        broken.setTitle("broken");
        player.setItems(broken, item(B, "audio/mpeg", "Second"));

        player.play();

        awaitCount("LOAD", 1);
        assertEquals(B, loadedUrl(0));
        assertTrue(toasts.contains(R.string.cast_play_failed));
    }

    @Test
    public void anAddressThatIsTooLongIsSkippedAndNeverSent() throws Exception {
        StringBuilder longUrl = new StringBuilder("http://192.168.0.5:8080/");
        while (longUrl.length() < 2100) {
            longUrl.append('x');
        }
        player.setItems(item(longUrl.toString(), "audio/mpeg", "long"), item(B, "audio/mpeg", "Second"));

        player.play();

        awaitCount("LOAD", 1);
        assertEquals(B, loadedUrl(0));
    }

    // ---- the end of an item

    @Test
    public void theEndOfAnItemStartsTheNextOne() throws Exception {
        startTwoItems();

        device.finishItem();

        awaitCount("LOAD", 2);
        assertEquals(B, loadedUrl(1));
    }

    @Test
    public void theEndOfTheLastItemStopsThePlayer() throws Exception {
        player.setItems(item(A, "audio/mpeg", "Only"));
        player.play();
        awaitCount("LOAD", 1);
        await(() -> player.getSession().getState().getPlayback() == CastMediaStatus.PlayerState.PLAYING);

        device.finishItem();

        await(() -> !player.isPlaying());
        Thread.sleep(200);
        assertEquals(1, received("LOAD").size());
    }

    // ---- the device stops, other senders

    @Test
    public void aStopOfTheDeviceStopsThePlayerWithoutAdvancing() throws Exception {
        startTwoItems();

        device.dropApp();

        await(() -> !player.isPlaying());
        Thread.sleep(200);
        assertEquals(1, received("LOAD").size());
    }

    @Test
    public void anItemOfAnotherSenderIsLeftAloneWhenOursStops() throws Exception {
        startTwoItems();
        device.externalLoad("http://other.example/x");
        await(() -> player.getSession().getState().isItemFromElsewhere());

        player.stop();
        Thread.sleep(300);

        assertEquals("nothing is stopped on the device", 0, received("STOP").size());
    }

    // ---- errors

    @Test
    public void aLoadTheDeviceRefusesSkipsTheItem() throws Exception {
        device.loadAnswer = "LOAD_FAILED";
        player.setItems(item(A, "audio/mpeg", "1"), item(B, "audio/mpeg", "2"));

        player.play();
        awaitCount("LOAD", 1);
        await(() -> toasts.contains(R.string.cast_play_failed));
        device.loadAnswer = null;

        awaitCount("LOAD", 2);
        assertEquals(B, loadedUrl(1));
    }

    @Test
    public void threeFailuresInARowStopThePlayer() throws Exception {
        device.loadAnswer = "LOAD_FAILED";
        player.setItems(item(A, "audio/mpeg", "1"), item(B, "audio/mpeg", "2"), item(C, "audio/mpeg", "3"), item(A + "x", "audio/mpeg", "4"));

        player.play();

        await(() -> !player.isPlaying());
        Thread.sleep(300);
        assertEquals(3, received("LOAD").size());
    }

    @Test
    public void aDeviceThatCanNotBeReachedStopsThePlayerWithAMessage() throws Exception {
        int closedPort;
        try (java.net.ServerSocket probe = new java.net.ServerSocket(0)) {
            closedPort = probe.getLocalPort();
        }
        CastPlayer lost = newPlayer(closedPort);
        try {
            lost.setItems(item(A, "audio/mpeg", "First"));

            lost.play();

            await(() -> toasts.contains(R.string.cast_unreachable));
            await(() -> !lost.isPlaying());
        } finally {
            lost.stopWorkers();
        }
    }

    // ---- transport

    @Test
    public void pauseAndResumeGoToTheDevice() throws Exception {
        startTwoItems();

        player.pause();
        awaitCount("PAUSE", 1);
        await(() -> player.getSession().getState().getPlayback() == CastMediaStatus.PlayerState.PAUSED);
        player.play();

        awaitCount("PLAY", 1);
        assertEquals("a resume is no new LOAD", 1, received("LOAD").size());
    }

    @Test
    public void stopGoesToTheDevice() throws Exception {
        startTwoItems();

        player.stop();

        awaitCount("STOP", 1);
        assertFalse(player.isPlaying());
    }

    @Test
    public void aSeekIsSentInSecondsAndStaysInsideTheItem() throws Exception {
        startTwoItems();

        player.seekTo(12_500);
        player.seekTo(999_000);

        awaitCount("SEEK", 2);
        assertEquals(12.5, received("SEEK").get(0).getDouble("currentTime"), 0.0001);
        assertEquals(120.0, received("SEEK").get(1).getDouble("currentTime"), 0.0001);
    }

    @Test
    public void theDurationFollowsTheDevice() throws Exception {
        startTwoItems();

        assertEquals("00:02:00", player.getDuration());
    }

    // ---- volume and mute

    @Test
    public void theVolumeIsSentAsAFractionAndShownAsPercent() throws Exception {
        startTwoItems();

        player.setVolume(40);

        awaitCount("SET_VOLUME", 1);
        assertEquals(0.4, received("SET_VOLUME").get(0).getJSONObject("volume").getDouble("level"), 0.0001);
        await(() -> player.getVolume() == 40);
        assertTrue(player.hasActionGetVolume());
        assertTrue(player.hasActionGetMute());
    }

    @Test
    public void muteAndUnmuteGoToTheDevice() throws Exception {
        startTwoItems();

        player.setMute(true);
        await(() -> player.getMute());
        assertTrue(received("SET_VOLUME").get(0).getJSONObject("volume").getBoolean("muted"));

        player.setMute(false);
        await(() -> !player.getMute());
        assertFalse(received("SET_VOLUME").get(1).getJSONObject("volume").getBoolean("muted"));
    }

    // ---- pictures

    @Test
    public void aPictureIsLoadedAsAPhotoAndNotPausedOnTheDevice() throws Exception {
        player.setItems(item(A, "image/jpeg", "Picture"));
        player.play();
        awaitCount("LOAD", 1);
        await(() -> !player.isProcessingCommand());

        player.pause();
        await(() -> player.isPaused());
        Thread.sleep(300);

        assertEquals(0, received("PAUSE").size());
        JSONObject media = received("LOAD").get(0).getJSONObject("media");
        assertEquals("image/jpeg", media.getString("contentType"));
        assertEquals(4, media.getJSONObject("metadata").getInt("metadataType"));
    }

    // ---- leaving

    @Test
    public void leavingStopsTheItemAndClosesTheConnection() throws Exception {
        startTwoItems();
        assertEquals(1, receiver.connections());
        assertEquals(0, receiver.closedConnections());

        player.onDestroy();

        awaitCount("STOP", 1);
        await(() -> receiver.closedConnections() == 1);
    }

    @Test
    public void leavingLeavesAnotherSendersItemPlaying() throws Exception {
        startTwoItems();
        device.externalLoad("http://other.example/movie.mp4");
        await(() -> player.getSession().getState().isItemFromElsewhere());

        player.onDestroy();
        await(() -> receiver.closedConnections() == 1);

        assertEquals(0, received("STOP").size());
    }

    @Test
    public void anEndThatArrivesWhileACommandRunsIsRetriedUntilThePlayerIsFree() throws Exception {
        startTwoItems();
        await(() -> !player.isProcessingCommand());
        player.setProcessingCommand(true);

        device.finishItem();
        Thread.sleep(500);
        assertEquals("not while busy", 1, received("LOAD").size());
        player.setProcessingCommand(false);

        awaitCount("LOAD", 2);
        assertEquals(B, loadedUrl(1));
    }

    @Test
    public void anEndThatWaitsForAFreePlayerIsDroppedWhenTheUserStoppedInTheMeantime() throws Exception {
        startTwoItems();
        await(() -> !player.isProcessingCommand());
        player.setProcessingCommand(true);

        device.finishItem();
        Thread.sleep(300);
        player.logic().onStopCommand();          // what a stop of the user does first
        player.setProcessingCommand(false);
        Thread.sleep(700);

        assertEquals("the end of the old run starts nothing", 1, received("LOAD").size());
    }

    @Test
    public void anEndThatArrivesTwiceStartsOnlyOneNextItem() throws Exception {
        startTwoItems();

        device.finishItem();
        device.finishItem();
        awaitCount("LOAD", 2);
        Thread.sleep(300);

        assertEquals(2, received("LOAD").size());
    }
}
