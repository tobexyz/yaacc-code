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

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import de.yaacc.multiroom.engine.MonotonicClock;
import de.yaacc.util.YaaccLogger;

/**
 * The use of one Cast device by the app (issue 372, design.md section 2). It owns the connection, makes it when a command needs it, launches the Default Media Receiver
 * when an item is to be loaded, and keeps {@link CastDeviceState}: <b>the state is what the device reported</b>. A command never changes the playback fields; it sets a
 * {@link CastDeviceState.Pending} marker that the device's answer, or a time out, clears. What another sender does with the same device shows through the same messages
 * (an item that this session did not load is flagged {@code itemFromElsewhere}); the session never fights it.
 *
 * <p><b>Who uses it.</b> {@link #acquire()} and {@link #release()} count the users (a player, an open sheet). The connection is made on the first command and is closed
 * {@code idleCloseMillis} after the last user left and the last command (an idle card has no connection). While somebody uses the device and the connection is lost for
 * any reason but our own close, the session retries <b>once</b> after {@code reconnectDelayMillis}; a retry that fails, or a second loss before the connection was
 * stable for {@code stableMillis}, ends in {@code FAILED} with the reason as text and no further attempt (the player reports the error and stops). A connection lost
 * with nobody using it just goes {@code IDLE}.
 *
 * <p><b>The device is untrusted.</b> Every text comes through {@link CastReply} (cleaned, cut), the media session ids are only followed upwards (an old session that
 * reports late never replaces a newer one), and no message of the device makes the session do more than update its state.
 *
 * <p><b>Threads.</b> Everything runs on the executor that is passed in (it must be a single thread; also the listener calls, which must not block); the methods may be
 * called from any thread. {@link #getState()} is a volatile read.
 */
public final class CastSession implements AutoCloseable {

    /** Makes a connected {@link CastConnection} that reports to the given listener. Called on the session's thread; blocks while connecting. */
    public interface Connector {
        CastConnection connect(CastConnection.Listener listener) throws IOException;
    }

    /** What happens to the device, in order, on the session's thread. */
    public interface Listener {
        /** Called after every change of the state. */
        void onStateChanged(CastDeviceState state);

        /** A command failed or was refused (the text is cleaned and cut, the same as {@link CastDeviceState#getLastError()}). */
        default void onPlaybackError(String message) {
        }

        /** The item that this session loaded played to its end (once per item). */
        default void onItemEnded(CastDeviceState state) {
        }
    }

    /** Times; injectable so tests do not wait. */
    public static final class Config {
        public long idleCloseMillis = 30_000;
        public long reconnectDelayMillis = 1_000;
        public long stableMillis = 10_000;
        /** The longest the device may take to answer a request (status, controls). */
        public long requestTimeoutMillis = 5_000;
        /** The longest it may take to start the receiver application (a Chromecast needs a few seconds). */
        public long launchTimeoutMillis = 10_000;
        /** The longest it may take to answer a {@code LOAD} (it fetches the start of the item first). */
        public long loadTimeoutMillis = 15_000;
    }

    private enum Kind { STATUS, MEDIA_STATUS, LAUNCH, LOAD, CONTROL, VOLUME, STOP_APP }

    private static final class Request {
        final Kind kind;
        final ScheduledFuture<?> timeout;

        Request(Kind kind, ScheduledFuture<?> timeout) {
            this.kind = kind;
            this.timeout = timeout;
        }
    }

    private static final class Wanted {
        final CastMedia media;
        final boolean autoplay;
        final double startSeconds;

        Wanted(CastMedia media, boolean autoplay, double startSeconds) {
            this.media = media;
            this.autoplay = autoplay;
            this.startSeconds = startSeconds;
        }
    }

    private static final String TAG = CastSession.class.getName();

    /** The connector of the app: one TLS connection to the device with these settings. */
    public static Connector connectorFor(final InetSocketAddress target, final CastConnection.Config config) {
        return listener -> {
            CastConnection connection = new CastConnection(target, listener, config);
            connection.connect();
            return connection;
        };
    }

    private final Connector connector;
    private final Listener listener;
    private final Config config;
    private final MonotonicClock clock;
    private final ScheduledExecutorService executor;

    private volatile CastDeviceState state = CastDeviceState.INITIAL;
    private volatile boolean closed;
    private final AtomicReference<Double> latestVolume = new AtomicReference<>();

    // the following are touched on the executor thread only
    private CastConnection connection;
    private int generation;
    private int users;
    private long lastActivity;
    private long connectedAt;
    private int retriesInRow;
    private ScheduledFuture<?> idleTask;
    private long nextRequestId = 1;
    private final Map<Long, Request> requests = new HashMap<>();
    private CastApplication app;
    private boolean statusKnown;
    private boolean launchSent;
    private Wanted wanted;
    private boolean expectNewSession;
    private long ignoredSessionId = -1;
    private long ourSessionId = -1;
    private long endedReportedFor = -1;

    public CastSession(Connector connector, Listener listener, Config config, MonotonicClock clock, ScheduledExecutorService executor) {
        this.connector = connector;
        this.listener = listener;
        this.config = config;
        this.clock = clock;
        this.executor = executor;
    }

    /** The state as of now. */
    public CastDeviceState getState() {
        return state;
    }

    // ------------------------------------------------------------------ users

    /** Somebody (a player, an open sheet) uses the device: the connection is kept and a lost one is retried once. */
    public void acquire() {
        post(() -> {
            users++;
            touch();
            cancelIdle();
        });
    }

    /** The user is done; the connection closes after the idle time when nobody else is using the device. */
    public void release() {
        post(() -> {
            users = Math.max(0, users - 1);
            touch();
            armIdle();
        });
    }

    // ------------------------------------------------------------------ commands

    /**
     * Makes the connection now (the "check connection" of the settings sheet) without sending a command: the state shows {@code CONNECTING}, then {@code CONNECTED},
     * or {@code FAILED} with the reason.
     */
    public void connect() {
        post(() -> {
            touch();
            ensureConnected();
            armIdle();
        });
    }

    /** Plays the item (launching the receiver application first if it does not run). Sets {@code Pending.LOAD} until the device reports the item. */
    public void load(final CastMedia media, final boolean autoplay, final double startSeconds) {
        post(() -> {
            touch();
            if (!ensureConnected()) {
                return;
            }
            wanted = new Wanted(media, autoplay, startSeconds);
            update(b -> b.pending(CastDeviceState.Pending.LOAD).clearError());
            proceedWanted();
            armIdle();
        });
    }

    public void play() {
        control(CastDeviceState.Pending.PLAY, (a, id, req) -> CastMessages.play(a, id, req));
    }

    public void pause() {
        control(CastDeviceState.Pending.PAUSE, (a, id, req) -> CastMessages.pause(a, id, req));
    }

    public void seek(final double seconds) {
        control(CastDeviceState.Pending.SEEK, (a, id, req) -> CastMessages.seek(a, id, seconds, req));
    }

    /** Stops the item (the receiver application keeps running, idle). */
    public void stopMedia() {
        control(CastDeviceState.Pending.STOP, (a, id, req) -> CastMessages.stopMedia(a, id, req));
    }

    /** Stops the receiver application (the screen goes back to what the device shows when idle). */
    public void stopApplication() {
        post(() -> {
            touch();
            if (app == null || connection == null) {
                return;
            }
            send(CastMessages.stopApplication(app.sessionId(), newRequest(Kind.STOP_APP, config.requestTimeoutMillis)));
            armIdle();
        });
    }

    /**
     * {@code level} 0 to 1, the volume of the device. The volume field of the state changes when the device says so. Volume commands that are still queued are
     * <b>coalesced</b>: only the latest value is sent (a slider that is dragged gives many, and the session's thread can be busy for seconds with a connection that does
     * not come up).
     */
    public void setVolume(final double level) {
        boolean first = latestVolume.getAndSet(level) == null;
        if (first) {
            post(() -> {
                Double latest = latestVolume.getAndSet(null);
                if (latest != null && ensureConnected()) {
                    touch();
                    send(CastMessages.setVolume(latest, newRequest(Kind.VOLUME, config.requestTimeoutMillis)));
                    armIdle();
                }
            });
        }
    }

    public void setMuted(final boolean muted) {
        post(() -> {
            if (ensureConnected()) {
                touch();
                send(CastMessages.setMuted(muted, newRequest(Kind.VOLUME, config.requestTimeoutMillis)));
                armIdle();
            }
        });
    }

    private interface MediaCommand {
        CastMessage make(CastApplication app, long mediaSessionId, long requestId);
    }

    private void control(final CastDeviceState.Pending pending, final MediaCommand command) {
        post(() -> {
            touch();
            if (app == null || connection == null || state.getMediaSessionId() < 0) {
                fail("nothing is loaded on the device");
                return;
            }
            update(b -> b.pending(pending).clearError());
            if (!send(command.make(app, state.getMediaSessionId(), newRequest(Kind.CONTROL, config.requestTimeoutMillis)))) {
                return;
            }
            armIdle();
        });
    }

    /** Ends the session: the connection is closed, nothing is reported any more. Safe to call again. */
    @Override
    public void close() {
        closed = true;
        final CastConnection toClose = connection;
        connection = null;
        if (toClose != null) {
            toClose.close();
        }
        try {
            executor.execute(() -> {
                cancelIdle();
                for (Request r : requests.values()) {
                    r.timeout.cancel(false);
                }
                requests.clear();
            });
        } catch (RejectedExecutionException ignored) {
            // the executor is gone already
        }
    }

    // ------------------------------------------------------------------ internals (executor thread)

    private void post(final Runnable body) {
        if (closed) {
            return;
        }
        try {
            executor.execute(() -> {
                if (closed) {
                    return;
                }
                try {
                    body.run();
                } catch (RuntimeException e) {
                    YaaccLogger.e(TAG, "Cast: a task failed: " + e);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // the executor is gone: the app ends
        }
    }

    private void touch() {
        lastActivity = clock.nowMillis();
    }

    private void update(Consumer<CastDeviceState.Builder> change) {
        if (closed) {
            return;
        }
        CastDeviceState.Builder builder = state.toBuilder();
        change.accept(builder);
        state = builder.build();
        try {
            listener.onStateChanged(state);
        } catch (RuntimeException e) {
            YaaccLogger.e(TAG, "Cast: a listener failed: " + e);
        }
    }

    /** A failure of a command: the state says so, the listener is told, the pending marker is gone. */
    private void fail(final String text) {
        update(b -> b.pending(CastDeviceState.Pending.NONE).error(text));
        try {
            listener.onPlaybackError(text);
        } catch (RuntimeException e) {
            YaaccLogger.e(TAG, "Cast: a listener failed: " + e);
        }
    }

    private boolean ensureConnected() {
        if (connection != null && connection.isOpen()) {
            return true;
        }
        return openConnection(false);
    }

    private boolean openConnection(boolean retry) {
        cancelIdle();
        final int gen = ++generation;
        update(b -> b.link(retry ? CastDeviceState.Link.RECONNECTING : CastDeviceState.Link.CONNECTING));
        CastConnection opened;
        try {
            opened = connector.connect(new CastConnection.Listener() {
                @Override
                public void onMessage(final CastMessage message) {
                    post(() -> {
                        if (gen == generation) {
                            handleMessage(message);
                        }
                    });
                }

                @Override
                public void onClosed(final CastConnection.CloseReason reason, final String detail) {
                    post(() -> {
                        if (gen == generation) {
                            onLost(reason, detail);
                        }
                    });
                }
            });
        } catch (IOException | RuntimeException e) {
            connection = null;
            update(b -> b.link(CastDeviceState.Link.FAILED).receiverReady(false));
            fail("the device can not be reached: " + CastText.clean(String.valueOf(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), CastText.MAX_REASON));
            return false;
        }
        connection = opened;
        resetApplication();
        connectedAt = clock.nowMillis();
        send(CastMessages.connect(CastNamespaces.RECEIVER_ID));
        send(CastMessages.getReceiverStatus(newRequest(Kind.STATUS, config.requestTimeoutMillis)));
        update(b -> b.link(CastDeviceState.Link.CONNECTED).clearError());
        return true;
    }

    private void resetApplication() {
        app = null;
        statusKnown = false;
        launchSent = false;
        expectNewSession = false;
        for (Request r : requests.values()) {
            r.timeout.cancel(false);
        }
        requests.clear();
    }

    private void onLost(CastConnection.CloseReason reason, String detail) {
        if (reason == CastConnection.CloseReason.LOCAL) {
            return;
        }
        connection = null;
        resetApplication();
        wanted = null;
        final String why = "the connection to the device was lost" + (detail == null ? "" : " (" + CastText.clean(detail, CastText.MAX_REASON) + ")");
        update(b -> b.receiverReady(false).noMedia().pending(CastDeviceState.Pending.NONE));
        if (users <= 0) {
            update(b -> b.link(CastDeviceState.Link.IDLE));
            return;
        }
        if (clock.nowMillis() - connectedAt >= config.stableMillis) {
            retriesInRow = 0;
        }
        if (retriesInRow > 0) {
            update(b -> b.link(CastDeviceState.Link.FAILED));
            fail(why);
            return;
        }
        retriesInRow++;
        update(b -> b.link(CastDeviceState.Link.RECONNECTING));
        final int gen = generation;
        try {
            executor.schedule(() -> {
                if (closed || gen != generation || users <= 0 || (connection != null && connection.isOpen())) {
                    return;
                }
                try {
                    openConnection(true);
                } catch (RuntimeException e) {
                    YaaccLogger.e(TAG, "Cast: the retry failed: " + e);
                }
            }, config.reconnectDelayMillis, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // the executor is gone
        }
    }

    private boolean send(CastMessage message) {
        CastConnection c = connection;
        if (c != null && c.send(message)) {
            return true;
        }
        fail(c == null ? "the device is not connected" : "the device does not keep up");
        return false;
    }

    // ---- requests

    private long newRequest(final Kind kind, long timeoutMillis) {
        final long id = nextRequestId++;
        ScheduledFuture<?> timeout = null;
        try {
            timeout = executor.schedule(() -> post(() -> requestTimedOut(id)), timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // the executor is gone
        }
        requests.put(id, new Request(kind, timeout));
        return id;
    }

    private Request answered(long requestId) {
        Request r = requests.remove(requestId);
        if (r != null && r.timeout != null) {
            r.timeout.cancel(false);
        }
        return r;
    }

    private void requestTimedOut(long id) {
        Request r = requests.remove(id);
        if (r == null) {
            return;
        }
        switch (r.kind) {
            case STATUS:
                statusKnown = true;              // the device does not say what runs: start what the player wants
                proceedWanted();
                break;
            case LAUNCH:
                launchSent = false;
                wanted = null;
                fail("the device did not start its player in time");
                break;
            case LOAD:
                expectNewSession = false;
                fail("the device did not answer the load in time");
                break;
            case CONTROL:
                fail("the device did not answer in time");
                break;
            default:
                break;
        }
    }

    private void cancelKind(Kind kind) {
        for (java.util.Iterator<Map.Entry<Long, Request>> it = requests.entrySet().iterator(); it.hasNext(); ) {
            Request r = it.next().getValue();
            if (r.kind == kind) {
                if (r.timeout != null) {
                    r.timeout.cancel(false);
                }
                it.remove();
            }
        }
    }

    // ---- load

    /** Loads what the player wants as soon as the receiver application is ready: at once, or after the launch. */
    private void proceedWanted() {
        if (wanted == null || !statusKnown) {
            return;
        }
        if (app != null) {
            sendLoad();
        } else if (!launchSent) {
            launchSent = true;
            send(CastMessages.launch(CastNamespaces.DEFAULT_MEDIA_RECEIVER, newRequest(Kind.LAUNCH, config.launchTimeoutMillis)));
        }
    }

    private void sendLoad() {
        Wanted w = wanted;
        wanted = null;
        ignoredSessionId = state.getMediaSessionId();
        expectNewSession = true;
        send(CastMessages.load(app, w.media, w.autoplay, w.startSeconds, newRequest(Kind.LOAD, config.loadTimeoutMillis)));
    }

    // ---- what the device says

    private void handleMessage(CastMessage message) {
        CastReply reply = CastReply.parse(message);
        if (reply == null) {
            return;
        }
        if (reply.requestId() >= 0) {
            Request r = requests.get(reply.requestId());
            if (r != null && r.kind != Kind.LOAD) {
                answered(reply.requestId());
            }
        }
        switch (reply.type()) {
            case RECEIVER_STATUS:
                if (reply.receiver() != null) {
                    onReceiverStatus(reply.receiver());
                }
                break;
            case MEDIA_STATUS:
                onMediaStatus(reply);
                break;
            case LOAD_FAILED:
            case INVALID_REQUEST:
            case INVALID_PLAYER_STATE:
            case LAUNCH_ERROR:
                onRefused(reply);
                break;
            case CLOSE:
                if (app != null && app.transportId().equals(message.sourceId())) {
                    applicationGone();
                }
                break;
            default:
                break;
        }
    }

    private void onReceiverStatus(CastReceiverStatus status) {
        statusKnown = true;
        CastApplication dmr = status.application(CastNamespaces.DEFAULT_MEDIA_RECEIVER);
        String name = status.applications().isEmpty() ? "" : status.applications().get(0).displayName();
        final boolean known = !Double.isNaN(status.volumeLevel());
        update(b -> {
            b.deviceApp(name);
            if (known) {
                b.volume(status.volumeLevel(), status.muted());
            }
        });
        if (dmr != null && dmr.usable()) {
            boolean fresh = app == null || !app.sessionId().equals(dmr.sessionId()) || !app.transportId().equals(dmr.transportId());
            app = dmr;
            launchSent = false;
            cancelKind(Kind.LAUNCH);
            if (fresh) {
                send(CastMessages.connect(dmr.transportId()));
                send(CastMessages.getMediaStatus(dmr, -1, newRequest(Kind.MEDIA_STATUS, config.requestTimeoutMillis)));
                update(b -> b.receiverReady(true));
            }
        } else if (app != null) {
            applicationGone();
        }
        proceedWanted();
    }

    private void applicationGone() {
        app = null;
        launchSent = false;
        expectNewSession = false;
        cancelKind(Kind.LOAD);
        update(b -> b.receiverReady(false).noMedia().pending(CastDeviceState.Pending.NONE));
    }

    private void onMediaStatus(CastReply reply) {
        for (CastMediaStatus s : reply.media()) {
            long current = state.getMediaSessionId();
            if (expectNewSession) {
                if (s.mediaSessionId() <= ignoredSessionId) {
                    continue;                            // the item that was replaced says goodbye
                }
            } else if (current >= 0 && s.mediaSessionId() < current) {
                continue;                                // an older session reports late
            }
            boolean ours = false;
            if (expectNewSession) {
                expectNewSession = false;
                ourSessionId = s.mediaSessionId();
                cancelKind(Kind.LOAD);
                ours = true;
            }
            final long at = clock.nowMillis();
            final boolean elsewhere = s.mediaSessionId() != ourSessionId;
            update(b -> b.media(s, at).itemFromElsewhere(elsewhere).pending(CastDeviceState.Pending.NONE));
            if (ours || s.mediaSessionId() == ourSessionId) {
                reportEnd(s);
            }
            return;                                      // one media session is followed
        }
    }

    private void reportEnd(CastMediaStatus s) {
        if (s.playerState() == CastMediaStatus.PlayerState.IDLE && s.idleReason() == CastMediaStatus.IdleReason.FINISHED && endedReportedFor != s.mediaSessionId()) {
            endedReportedFor = s.mediaSessionId();
            try {
                listener.onItemEnded(state);
            } catch (RuntimeException e) {
                YaaccLogger.e(TAG, "Cast: a listener failed: " + e);
            }
        }
    }

    private void onRefused(CastReply reply) {
        Request r = reply.requestId() >= 0 ? answered(reply.requestId()) : null;
        if (r != null && (r.kind == Kind.STATUS || r.kind == Kind.MEDIA_STATUS)) {
            YaaccLogger.d(TAG, "Cast: a status request was refused: " + reply.typeName());
            return;
        }
        if (reply.type() == CastReply.Type.LAUNCH_ERROR) {
            launchSent = false;
            wanted = null;
        } else if (reply.type() == CastReply.Type.LOAD_FAILED || (r != null && r.kind == Kind.LOAD)) {
            expectNewSession = false;
            cancelKind(Kind.LOAD);
        }
        fail(reply.typeName() + (reply.reason().isEmpty() ? "" : ": " + reply.reason()));
    }

    // ---- idleness

    private void cancelIdle() {
        if (idleTask != null) {
            idleTask.cancel(false);
            idleTask = null;
        }
    }

    private void armIdle() {
        cancelIdle();
        if (users > 0 || connection == null) {
            return;
        }
        try {
            idleTask = executor.schedule(() -> post(this::closeWhenIdle), config.idleCloseMillis, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // the executor is gone
        }
    }

    private void closeWhenIdle() {
        if (users > 0 || connection == null || clock.nowMillis() - lastActivity < config.idleCloseMillis) {
            return;
        }
        CastConnection c = connection;
        connection = null;
        generation++;
        resetApplication();
        wanted = null;
        c.close();
        update(b -> b.link(CastDeviceState.Link.IDLE).receiverReady(false).noMedia().pending(CastDeviceState.Pending.NONE));
    }
}
