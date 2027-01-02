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

import de.yaacc.cast.protocol.CastDeviceState;
import de.yaacc.cast.protocol.CastMediaStatus;
import de.yaacc.cast.protocol.CastMedia;
import de.yaacc.cast.protocol.CastText;

/**
 * The decisions of the Cast player that need no Android (issue 372, design.md section 4). Pure; the player feeds it what the session reports and what the user commands,
 * and does what the answer says.
 *
 * <p><b>The end of an item</b> (once per item, never after a stop of ours, never for an item another sender started, never for the item before ours): the device reports
 * {@code IDLE} with the reason {@code FINISHED}; the session tells it with a call of its own and the state says it again, and the second is no second end.
 * An {@code IDLE} after the item played, without a stop of ours, means the device was stopped (by its user, or another sender took over): the player stops too, it does
 * not advance. An {@code IDLE} before the item played is the device clearing its old item. {@code IDLE} with the reason {@code ERROR} is an item that can not be played.
 *
 * <p>Thread safe: the methods are synchronized. The player calls them from the executor of its session, the timer thread of the base class, the main thread and the
 * screen.
 */
final class CastPlayerLogic {

    /** What the player has to do about a report. */
    enum Action {
        NONE,
        /** The item played to its end: go on with the next one. */
        ITEM_ENDED,
        /** The device can not play the item: skip it or stop (see {@link #onError}). */
        ITEM_FAILED,
        /** The device stopped by itself or by another sender: stop the player, do not advance. */
        STOPPED_BY_RECEIVER,
        /** Another sender (or the device's user) paused the item: show it as paused. */
        EXTERNAL_PAUSE,
        /** Another sender resumed the item that we had paused: show it as playing. */
        EXTERNAL_RESUME
    }

    private final TrackFailurePolicy failures = new TrackFailurePolicy();

    private boolean active;
    private boolean ended;
    private boolean sawPlaying;
    private boolean pausedByUs;
    private long staleSessionId = -1;
    private int serial;

    // ------------------------------------------------------------------ our commands

    /**
     * A new item is started by us.
     *
     * @param previousMediaSessionId the media session of the item that plays now (-1 if none): what it reports is not about the new item
     */
    synchronized void onPlayCommand(long previousMediaSessionId) {
        active = true;
        ended = false;
        sawPlaying = false;
        pausedByUs = false;
        staleSessionId = previousMediaSessionId;
        serial++;
    }

    /**
     * Counts the items started and the stops: a deferred action (an end that waits for the player to be free) is dropped if the number changed, because the user's command
     * made it obsolete.
     */
    synchronized int serial() {
        return serial;
    }

    /** True from the start of an item until its end, an error or a stop. */
    synchronized boolean isActive() {
        return active;
    }

    synchronized void onPauseCommand() {
        pausedByUs = true;
    }

    synchronized void onResumeCommand() {
        pausedByUs = false;
    }

    /** We stop the device: whatever it reports now is our doing. */
    synchronized void onStopCommand() {
        serial++;
        active = false;
        pausedByUs = false;
        failures.reset();
    }

    /** A new run of the player (a new queue). */
    synchronized void reset() {
        onStopCommand();
        staleSessionId = -1;
    }

    // ------------------------------------------------------------------ what the device reports

    synchronized Action onState(CastDeviceState state) {
        if (!active || state == null || state.isItemFromElsewhere()) {
            return Action.NONE;
        }
        CastDeviceState.Pending pending = state.getPending();
        if (state.getLink() != CastDeviceState.Link.CONNECTED) {
            return Action.NONE;                           // the connection is the player's business (a retry, or a failure it reports)
        }
        long id = state.getMediaSessionId();
        if (id >= 0 && id <= staleSessionId) {
            return Action.NONE;                           // the item before ours
        }
        switch (state.getPlayback()) {
            case PLAYING:
                if (!sawPlaying) {
                    sawPlaying = true;
                    failures.onTrackStarted();
                }
                if (pausedByUs && pending != CastDeviceState.Pending.PAUSE && pending != CastDeviceState.Pending.STOP) {
                    pausedByUs = false;                   // we paused, the device plays: somebody resumed it
                    return Action.EXTERNAL_RESUME;
                }
                return Action.NONE;
            case PAUSED:
                if (pausedByUs || pending != CastDeviceState.Pending.NONE) {
                    return Action.NONE;
                }
                if (sawPlaying) {
                    pausedByUs = true;                    // from now on the pause is the item's state
                    return Action.EXTERNAL_PAUSE;
                }
                return Action.NONE;
            case IDLE:
                return idle(state, pending);
            case UNKNOWN:
                if (sawPlaying && !ended && pending != CastDeviceState.Pending.STOP && pending != CastDeviceState.Pending.LOAD) {
                    active = false;                       // the application is gone: nothing plays any more
                    return Action.STOPPED_BY_RECEIVER;
                }
                return Action.NONE;
            default:
                return Action.NONE;
        }
    }

    private Action idle(CastDeviceState state, CastDeviceState.Pending pending) {
        if (pending == CastDeviceState.Pending.STOP || pending == CastDeviceState.Pending.LOAD || pending == CastDeviceState.Pending.PLAY) {
            return Action.NONE;                           // our stop, or the old item going away while ours loads
        }
        if (state.getIdleReason() == CastMediaStatus.IdleReason.FINISHED) {
            return end();
        }
        if (state.getIdleReason() == CastMediaStatus.IdleReason.ERROR) {
            return ended ? Action.NONE : Action.ITEM_FAILED;
        }
        if (sawPlaying && !ended) {
            active = false;
            return Action.STOPPED_BY_RECEIVER;
        }
        return Action.NONE;
    }

    /** The session says the item that it loaded played to its end. */
    synchronized Action onItemEnded() {
        return active ? end() : Action.NONE;
    }

    private Action end() {
        if (ended) {
            return Action.NONE;
        }
        ended = true;
        return Action.ITEM_ENDED;
    }

    /**
     * The device or the file failed for this item.
     *
     * @param hasNext true if an item follows
     */
    synchronized TrackFailurePolicy.Decision onError(boolean hasNext) {
        serial++;
        active = false;
        return failures.onFailure(hasNext);
    }

    // ------------------------------------------------------------------ volume

    /** 0 to 100 (the app) to 0.0 to 1.0 (the protocol). */
    static double toProtocolVolume(int percent) {
        return CastText.clamp(percent / 100.0, 0.0, 1.0);
    }

    /** 0.0 to 1.0 (the protocol) to 0 to 100; NaN is 0. */
    static int toPercent(double volume) {
        if (Double.isNaN(volume)) {
            return 0;
        }
        return (int) Math.round(CastText.clamp(volume, 0.0, 1.0) * 100);
    }

    // ------------------------------------------------------------------ position

    /**
     * The position for the progress bar: the reported one, moved on by the time since it was reported while the item plays; never past the duration.
     *
     * @param pausedLocally true after our own pause command, before the device confirmed it
     */
    static long positionMillis(CastDeviceState state, long nowMillis, boolean pausedLocally) {
        double seconds = pausedLocally ? state.getPosition() : state.positionNow(nowMillis);
        if (Double.isNaN(seconds) || seconds < 0) {
            return 0;
        }
        return Math.round(seconds * 1000.0);
    }

    static long durationMillis(CastDeviceState state) {
        double duration = state.getDuration();
        return Double.isNaN(duration) || duration <= 0 ? 0 : Math.round(duration * 1000.0);
    }

    /** A seek target in seconds: not negative, not past a known duration. */
    static double seekSeconds(long millis, double duration) {
        double seconds = Math.max(0, millis) / 1000.0;
        if (!Double.isNaN(duration) && duration > 0 && seconds > duration) {
            return duration;
        }
        return seconds;
    }

    // ------------------------------------------------------------------ the kind of media

    /** A picture advances by the slide time, not by the device. */
    static boolean isImage(String mimeType) {
        String type = ContentTypes.normalize(mimeType);
        return type != null && type.startsWith("image/");
    }

    /**
     * The item as the device is asked to load it: music with the cover, video, a picture, or a generic item. The type is the normalised one; an item that says none gets
     * {@code application/octet-stream} (the device decides whether it can play it).
     */
    static CastMedia mediaOf(String url, String mimeType, String title, String artist, String album, String artUrl) {
        String type = ContentTypes.normalize(mimeType);
        if (type == null) {
            return CastMedia.generic(url, "application/octet-stream");
        }
        if (type.startsWith("audio/")) {
            return CastMedia.music(url, type, title, artist, album, artUrl);
        }
        if (type.startsWith("video/")) {
            return CastMedia.video(url, type, title);
        }
        if (type.startsWith("image/")) {
            return CastMedia.picture(url, type, title);
        }
        return CastMedia.generic(url, type);
    }
}
