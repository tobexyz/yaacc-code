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

/** One media session as a device reports it in a {@code MEDIA_STATUS} (issue 372). Texts went through {@link CastText}, numbers are finite. Immutable. */
public final class CastMediaStatus {
    /** The state of the player of the device. */
    public enum PlayerState {
        IDLE, BUFFERING, PLAYING, PAUSED,
        /** A state this version does not know. */
        UNKNOWN
    }

    /** Why a session is idle. */
    public enum IdleReason {
        /** The item played to its end. */
        FINISHED,
        /** A stop of the sender. */
        CANCELLED,
        /** Another item was loaded. */
        INTERRUPTED,
        ERROR,
        /** No reason given (the session is not idle, or the device says nothing). */
        NONE,
        /** A reason this version does not know. */
        UNKNOWN
    }

    /** Bits of {@code supportedMediaCommands}. */
    public static final int CMD_PAUSE = 1;
    public static final int CMD_SEEK = 2;
    public static final int CMD_STREAM_VOLUME = 4;
    public static final int CMD_STREAM_MUTE = 8;

    private final long mediaSessionId;
    private final PlayerState playerState;
    private final IdleReason idleReason;
    private final double currentTime;
    private final double duration;
    private final double playbackRate;
    private final int supportedMediaCommands;
    private final String contentId;
    private final String contentType;
    private final String title;
    private final String artist;

    CastMediaStatus(long mediaSessionId, PlayerState playerState, IdleReason idleReason, double currentTime, double duration, double playbackRate,
                    int supportedMediaCommands, String contentId, String contentType, String title, String artist) {
        this.mediaSessionId = mediaSessionId;
        this.playerState = playerState;
        this.idleReason = idleReason;
        this.currentTime = currentTime;
        this.duration = duration;
        this.playbackRate = playbackRate;
        this.supportedMediaCommands = supportedMediaCommands;
        this.contentId = contentId == null ? "" : contentId;
        this.contentType = contentType == null ? "" : contentType;
        this.title = title == null ? "" : title;
        this.artist = artist == null ? "" : artist;
    }

    public long mediaSessionId() {
        return mediaSessionId;
    }

    public PlayerState playerState() {
        return playerState;
    }

    public IdleReason idleReason() {
        return idleReason;
    }

    /** Seconds, 0 or more. */
    public double currentTime() {
        return currentTime;
    }

    /** Seconds; NaN when unknown (a stream, or the device did not say). */
    public double duration() {
        return duration;
    }

    public double playbackRate() {
        return playbackRate;
    }

    public int supportedMediaCommands() {
        return supportedMediaCommands;
    }

    public String contentId() {
        return contentId;
    }

    public String contentType() {
        return contentType;
    }

    public String title() {
        return title;
    }

    public String artist() {
        return artist;
    }
}
