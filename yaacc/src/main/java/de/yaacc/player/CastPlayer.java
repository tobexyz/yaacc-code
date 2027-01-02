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

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import de.yaacc.R;
import de.yaacc.Yaacc;
import de.yaacc.cast.discovery.CastEndpoint;
import de.yaacc.cast.discovery.CastReceiverDevice;
import de.yaacc.cast.protocol.CastConnection;
import de.yaacc.cast.protocol.CastDeviceState;
import de.yaacc.cast.protocol.CastMedia;
import de.yaacc.cast.protocol.CastSession;
import de.yaacc.cast.protocol.CastText;
import de.yaacc.multiroom.engine.MonotonicClock;
import de.yaacc.upnp.UpnpClient;
import de.yaacc.util.YaaccLogger;
import de.yaacc.util.image.IconDownloadCacheHandler;
import de.yaacc.util.image.ImageDownloader;

/**
 * Plays on a Cast device (a Chromecast, a Google TV, a Nest speaker, an OpenChromecast receiver), issue 372, design.md section 4. The device fetches the URL of an item
 * itself; this player sends one {@code LOAD} per item and drives the queue (next, previous, repeat, shuffle, play list) like the players of the other receivers. What the
 * device reports (state, position, volume, the end of an item) comes from the {@link CastSession}; the decisions are in {@link CastPlayerLogic}.
 *
 * <ul>
 *   <li><b>End of an item:</b> audio and video advance when the device reports the end. A picture advances by the slide time like for other receivers; the timer of the
 *   base class is used for pictures only, a timer for audio or video would race with the end the device reports.</li>
 *   <li><b>The device's volume is left alone</b> when an item starts.</li>
 *   <li><b>Leaving:</b> destroying the player stops the item on the device (another sender's item is left playing), waits briefly for the answer and then closes the
 *   session, so no connection is left.</li>
 *   <li>Nothing here logs a URL, a title or an address.</li>
 * </ul>
 *
 * <p>The ids: {@link #getId()} (the notification id) is random, {@link #getDeviceId()} is the receiver id {@code cast:host:port}.
 */
public class CastPlayer extends AbstractPlayer {

    private static final String TAG = CastPlayer.class.getName();
    /** How long a command of the user may keep the player busy before an event of the device is retried (15 times). */
    private static final long BUSY_RETRY_MILLIS = 200;
    private static final int BUSY_RETRIES = 15;
    private static final long CLOSE_WAIT_MILLIS = 2_000;

    private final String deviceId;
    private final CastEndpoint endpoint;
    private final MonotonicClock clock = MonotonicClock.SYSTEM;
    private final int notificationId = Math.abs(UUID.randomUUID().hashCode());
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "cast-player");
        thread.setDaemon(true);
        return thread;
    });
    private final CastPlayerLogic logic = new CastPlayerLogic();
    private final CastSession session;

    private volatile boolean destroyed;
    private volatile boolean pausedLocally;
    /** True from the LOAD of an item until our stop: something of ours is on the device. */
    private volatile boolean itemOnReceiver;
    private volatile long resumeAtMillis;

    // executor thread only
    private int handledErrorSerial;

    // the art of the notification: one attempt per address and minute
    private String artAttemptAddress;
    private long artAttemptAt;

    public CastPlayer(UpnpClient upnpClient, CastReceiverDevice receiver, String name, String shortName) {
        super(upnpClient);
        setName(name);
        setShortName(shortName);
        this.deviceId = receiver.getReceiverId();
        this.endpoint = receiver.getEndpoint();
        this.session = createSession(new SessionListener(), executor);
        this.session.acquire();
    }

    /** The session of this player; tests replace the way to the device. */
    protected CastSession createSession(CastSession.Listener listener, ScheduledExecutorService executor) {
        CastSession.Connector connector = CastSession.connectorFor(new InetSocketAddress(endpoint.getHost(), endpoint.getPort()), new CastConnection.Config());
        return new CastSession(connector, listener, new CastSession.Config(), clock, executor);
    }

    /** For tests: the decisions of this player. */
    CastPlayerLogic logic() {
        return logic;
    }

    /** The session of this player, for the settings sheet and the tests. */
    public CastSession getSession() {
        return session;
    }

    // ------------------------------------------------------------------ what the session reports

    private final class SessionListener implements CastSession.Listener {
        @Override
        public void onStateChanged(CastDeviceState state) {
            handleState(state);
        }

        @Override
        public void onPlaybackError(String message) {
            // an error of an item that is not ours (another sender's), or one that comes after our stop, is none of our business
            if (logic.isActive() && !session.getState().isItemFromElsewhere()) {
                itemFailed(R.string.cast_play_failed);
            }
        }

        @Override
        public void onItemEnded(CastDeviceState state) {
            int serial = logic.serial();
            act(logic.onItemEnded(), serial);
        }
    }

    private void handleState(CastDeviceState state) {
        if (destroyed) {
            return;
        }
        if (state.getLink() == CastDeviceState.Link.FAILED && state.getErrorSerial() != handledErrorSerial) {
            handledErrorSerial = state.getErrorSerial();
            YaaccLogger.d(TAG, "Cast device not reachable");
            toast(R.string.cast_unreachable);
            logic.onStopCommand();
            itemOnReceiver = false;
            whenFree(this::stop, 0);
            return;
        }
        int serial = logic.serial();
        act(logic.onState(state), serial);
    }

    /** @param serial the play serial read before the logic decided: a start or stop in between makes the action obsolete */
    private void act(CastPlayerLogic.Action action, int serial) {
        switch (action) {
            case ITEM_ENDED:
                whenFree(this::onItemEnded, 0, serial);
                break;
            case ITEM_FAILED:
                itemFailed(R.string.cast_play_failed);
                break;
            case STOPPED_BY_RECEIVER:
                itemOnReceiver = false;
                whenFree(this::stop, 0, serial);
                break;
            case EXTERNAL_PAUSE:
                pausedLocally = true;
                adoptExternalPause();
                break;
            case EXTERNAL_RESUME:
                pausedLocally = false;
                adoptExternalResume();
                break;
            default:
                break;
        }
    }

    /**
     * Runs the work when no command of the user is running: the base class ignores a skip or a stop while it is busy, and an end that the device reports only once must
     * not be lost.
     */
    private void whenFree(final Runnable work, final int attempt) {
        whenFree(work, attempt, logic.serial());
    }

    /** The work was decided for the item of {@code serial}; a start or a stop since then makes it obsolete and it is dropped. */
    private void whenFree(final Runnable work, final int attempt, final int serial) {
        if (destroyed || logic.serial() != serial) {
            return;
        }
        if (!isProcessingCommand()) {
            try {
                work.run();
            } catch (RuntimeException e) {
                YaaccLogger.w(TAG, "Cast player action failed (" + e.getClass().getSimpleName() + ")");
            }
            return;
        }
        if (attempt >= BUSY_RETRIES) {
            YaaccLogger.d(TAG, "Cast player stayed busy, an action was dropped");
            return;
        }
        try {
            executor.schedule(() -> whenFree(work, attempt + 1, serial), BUSY_RETRY_MILLIS, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            // the player is gone
        }
    }

    /** The current item can not be played (the device says so, or the request does not fit): skip it or stop. */
    private void itemFailed(final int textRes) {
        try {
            executor.execute(() -> {
                boolean hasNext = getNextItemIndex() != PlayOrder.NONE;
                itemOnReceiver = false;
                toast(textRes);
                TrackFailurePolicy.Decision decision = logic.onError(hasNext);
                if (decision == TrackFailurePolicy.Decision.SKIP) {
                    whenFree(this::next, 0);
                } else {
                    whenFree(this::stop, 0);
                }
            });
        } catch (RejectedExecutionException e) {
            // the player is gone
        }
    }

    // ------------------------------------------------------------------ transport

    @Override
    protected Object loadItem(PlayableItem playableItem) {
        return playableItem;
    }

    @Override
    protected void startItem(PlayableItem playableItem, Object loadedItem, int index) {
        if (playableItem == null || destroyed) {
            return;
        }
        Uri uri = playableItem.getUri();
        String url = uri == null ? null : uri.toString();
        if (url == null || url.isEmpty() || url.codePointCount(0, url.length()) > CastText.MAX_URL) {
            YaaccLogger.d(TAG, "Cast item refused: no usable address");
            itemFailed(R.string.cast_play_failed);
            return;
        }
        CastMedia media = CastPlayerLogic.mediaOf(url, playableItem.getMimeType(), playableItem.getTitle(), artistOf(playableItem), albumOf(playableItem),
                artAddress(playableItem));
        double start = resumeAtMillis / 1000.0;
        resumeAtMillis = 0;
        pausedLocally = false;
        itemOnReceiver = true;
        logic.onPlayCommand(session.getState().getMediaSessionId());
        session.load(media, true, start);
    }

    @Override
    protected void stopItem(PlayableItem playableItem) {
        logic.onStopCommand();
        pausedLocally = false;
        resumeAtMillis = 0;
        stopReceiverItem();
    }

    /** Stops the device, but only for an item that is ours: another sender's item is left playing. */
    private void stopReceiverItem() {
        if (itemOnReceiver) {
            itemOnReceiver = false;
            if (!session.getState().isItemFromElsewhere()) {
                session.stopMedia();
            }
        }
    }

    @Override
    protected void doPause() {
        if (isImage(currentItem())) {
            return; // a picture has nothing to pause on the device; the slide timer is stopped by the base class
        }
        logic.onPauseCommand();
        pausedLocally = true;
        session.pause();
    }

    @Override
    protected void doResume() {
        pausedLocally = false;
        PlayableItem item = currentItem();
        if (!isImage(item) && session.getState().getPlayback() == de.yaacc.cast.protocol.CastMediaStatus.PlayerState.PAUSED) {
            logic.onResumeCommand();
            session.play();
            return;
        }
        // a picture, or an item the device does not hold any more: show it again (audio and video from where it was)
        if (!isImage(item)) {
            resumeAtMillis = getCurrentPosition();
        }
        super.doResume();
    }

    @Override
    protected void doPostLoadItem(PlayableItem playableItem) {
        // only a picture advances by a timer; the end of audio and video is reported by the device
        if (isImage(playableItem)) {
            super.doPostLoadItem(playableItem);
        }
    }

    @Override
    protected void updateTimer() {
        // the base class derives an alarm from the device's duration; audio and video end by what the device reports
        if (isImage(currentItem())) {
            super.updateTimer();
        }
    }

    @Override
    public void seekTo(long millisecondsFromStart) {
        if (isImage(currentItem())) {
            return;
        }
        session.seek(CastPlayerLogic.seekSeconds(millisecondsFromStart, session.getState().getDuration()));
    }

    private PlayableItem currentItem() {
        List<PlayableItem> list = getItems();
        int index = getCurrentItemIndex();
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    private static boolean isImage(PlayableItem item) {
        return item != null && CastPlayerLogic.isImage(item.getMimeType());
    }

    private static String artAddress(PlayableItem item) {
        URI art = item.getItem() == null ? null : AlbumArt.of(item.getItem());
        return art == null ? null : art.toString();
    }

    private static String artistOf(PlayableItem item) {
        return item.getItem() instanceof org.fourthline.cling.support.model.item.MusicTrack ? firstArtist((org.fourthline.cling.support.model.item.MusicTrack) item.getItem()) : null;
    }

    private static String firstArtist(org.fourthline.cling.support.model.item.MusicTrack track) {
        return track.getFirstArtist() == null ? null : track.getFirstArtist().getName();
    }

    private static String albumOf(PlayableItem item) {
        return item.getItem() instanceof org.fourthline.cling.support.model.item.MusicTrack ? ((org.fourthline.cling.support.model.item.MusicTrack) item.getItem()).getAlbum() : null;
    }

    // ------------------------------------------------------------------ position, volume

    @Override
    public long getCurrentPosition() {
        return CastPlayerLogic.positionMillis(session.getState(), clock.nowMillis(), pausedLocally);
    }

    @Override
    public String getDuration() {
        long millis = CastPlayerLogic.durationMillis(session.getState());
        return format(millis > 0 ? millis / 1000 : 0);
    }

    @Override
    public String getElapsedTime() {
        return format(getCurrentPosition() / 1000);
    }

    private static String format(long seconds) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60);
    }

    @Override
    public int getVolume() {
        return CastPlayerLogic.toPercent(session.getState().getVolume());
    }

    @Override
    public void setVolume(int volume) {
        session.setVolume(CastPlayerLogic.toProtocolVolume(volume));
    }

    @Override
    public boolean getMute() {
        return Boolean.TRUE.equals(session.getState().getMuted());
    }

    @Override
    public void setMute(boolean mute) {
        session.setMuted(mute);
    }

    @Override
    public boolean hasActionGetVolume() {
        return true;
    }

    @Override
    public boolean hasActionGetMute() {
        return true;
    }

    // ------------------------------------------------------------------ identity, notification

    @Override
    protected int getNotificationId() {
        return notificationId;
    }

    @Override
    public String getDeviceId() {
        return deviceId;
    }

    @Override
    public int getIconResourceId() {
        return R.drawable.ic_baseline_devices_32;
    }

    @Override
    public PendingIntent getNotificationIntent() {
        Intent notificationIntent = new Intent(getContext(), AVTransportPlayerActivity.class);
        // makes the intents of different players differ, so each keeps its own player id
        notificationIntent.setData(Uri.parse("http://0.0.0.0/" + getId() + ""));
        notificationIntent.putExtra(PLAYER_ID, getId());
        return PendingIntent.getActivity(getContext(), 0, notificationIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_CANCEL_CURRENT);
    }

    @Override
    public URI getAlbumArt() {
        PlayableItem item = currentItem();
        return item == null || item.getItem() == null ? null : AlbumArt.of(item.getItem());
    }

    /** The notification shows the art when it is in the cache; it is fetched once a minute at most per address when it is not. */
    @Override
    public Bitmap getIcon() {
        URI albumArt = getAlbumArt();
        if (albumArt != null) {
            final Uri artUri = Uri.parse(albumArt.toString());
            IconDownloadCacheHandler cache = IconDownloadCacheHandler.getInstance();
            Bitmap bitmap = cache.getBitmap(artUri, 512, 512);
            if (bitmap != null) {
                return bitmap;
            }
            if (artMayBeFetched(artUri.toString())) {
                ((Yaacc) getContext().getApplicationContext()).getContentLoadExecutor().execute(() -> {
                    try {
                        Bitmap loaded = new ImageDownloader().retrieveImageWithCertainSize(artUri, 512, 512);
                        if (loaded != null) {
                            cache.addBitmap(artUri, 512, 512, loaded);
                            updateMetadataInternal();
                        }
                    } catch (RuntimeException e) {
                        YaaccLogger.w(TAG, "Cast album art not loaded (" + e.getClass().getSimpleName() + ")");
                    }
                });
            }
        }
        return super.getIcon();
    }

    private synchronized boolean artMayBeFetched(String address) {
        long now = System.currentTimeMillis();
        if (address.equals(artAttemptAddress) && now - artAttemptAt < 60_000) {
            return false;
        }
        artAttemptAddress = address;
        artAttemptAt = now;
        return true;
    }

    // ------------------------------------------------------------------ leaving

    @Override
    public void onDestroy() {
        destroyed = true;
        logic.onStopCommand();
        stopReceiverItem();
        super.onDestroy();
        session.release();
        closeSessionSoon(clock.nowMillis() + CLOSE_WAIT_MILLIS);
    }

    /** Closes the session once the device answered our stop (or after two seconds): no connection is left behind. */
    private void closeSessionSoon(final long deadline) {
        try {
            executor.schedule(() -> {
                CastDeviceState state = session.getState();
                boolean waiting = state.getLink() == CastDeviceState.Link.CONNECTED
                        && state.getPending() == CastDeviceState.Pending.STOP && clock.nowMillis() < deadline;
                if (waiting) {
                    closeSessionSoon(deadline);
                    return;
                }
                session.close();
                executor.shutdown();
            }, 100, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            session.close();
        }
    }

    /** For tests: stops the threads of the player. */
    void stopWorkers() {
        destroyed = true;
        session.close();
        executor.shutdownNow();
    }

    // ------------------------------------------------------------------ messages

    /** Shows a short text; tests replace it. */
    protected void showToast(final int textRes) {
        final android.content.Context context = getContext();
        if (context == null) {
            return;
        }
        new Handler(Looper.getMainLooper()).post(() ->
                Toast.makeText(context.getApplicationContext(), textRes, Toast.LENGTH_LONG).show());
    }

    private void toast(int textRes) {
        try {
            showToast(textRes);
        } catch (RuntimeException e) {
            YaaccLogger.w(TAG, "Cast message not shown (" + e.getClass().getSimpleName() + ")");
        }
    }
}
