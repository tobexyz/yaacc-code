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

/**
 * What a Cast device is doing <b>as it reported it</b> (issue 372). A command never changes the playback fields; it sets a {@link Pending} marker that the device's
 * answer, or a time out, clears. What another sender does with the same device shows through the same messages (an item that this session did not load is flagged
 * {@link #isItemFromElsewhere()}); the session never fights it. Immutable: the session makes a new one for every change.
 */
public final class CastDeviceState {
    /** The state of the connection. */
    public enum Link {
        /** No connection (none wanted, or closed after the idle time). */
        IDLE,
        CONNECTING,
        CONNECTED,
        /** The connection was lost while somebody uses the device; one retry is under way. */
        RECONNECTING,
        /** The device can not be reached (or the retry failed); the text is in {@link #getLastError()}. */
        FAILED
    }

    /** A command that was sent and not confirmed by the device yet. */
    public enum Pending {
        NONE, LOAD, PLAY, PAUSE, STOP, SEEK
    }

    /** The empty state of a session that has not connected. */
    public static final CastDeviceState INITIAL = new Builder().build();

    private final Link link;
    private final String deviceApp;
    private final boolean receiverReady;
    private final CastMediaStatus.PlayerState playback;
    private final CastMediaStatus.IdleReason idleReason;
    private final long mediaSessionId;
    private final double position;
    private final long positionAt;
    private final double duration;
    private final double playbackRate;
    private final double volume;
    private final Boolean muted;
    private final int supportedCommands;
    private final String contentId;
    private final String title;
    private final boolean itemFromElsewhere;
    private final Pending pending;
    private final String lastError;
    private final int errorSerial;

    private CastDeviceState(Builder b) {
        this.link = b.link;
        this.deviceApp = b.deviceApp;
        this.receiverReady = b.receiverReady;
        this.playback = b.playback;
        this.idleReason = b.idleReason;
        this.mediaSessionId = b.mediaSessionId;
        this.position = b.position;
        this.positionAt = b.positionAt;
        this.duration = b.duration;
        this.playbackRate = b.playbackRate;
        this.volume = b.volume;
        this.muted = b.muted;
        this.supportedCommands = b.supportedCommands;
        this.contentId = b.contentId;
        this.title = b.title;
        this.itemFromElsewhere = b.itemFromElsewhere;
        this.pending = b.pending;
        this.lastError = b.lastError;
        this.errorSerial = b.errorSerial;
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    public Link getLink() {
        return link;
    }

    /** The name of the application that runs on the device, as it says (empty if none or unknown). */
    public String getDeviceApp() {
        return deviceApp;
    }

    /** True if the Default Media Receiver runs and the session is connected to it: a {@code LOAD} can be sent at once. */
    public boolean isReceiverReady() {
        return receiverReady;
    }

    /** {@code UNKNOWN} until the device reports a media session. */
    public CastMediaStatus.PlayerState getPlayback() {
        return playback;
    }

    public CastMediaStatus.IdleReason getIdleReason() {
        return idleReason;
    }

    /** -1 if the device reported none (yet). */
    public long getMediaSessionId() {
        return mediaSessionId;
    }

    /** The position in seconds as of {@link #getPositionAt()}; use {@link #positionNow}. */
    public double getPosition() {
        return position;
    }

    /** The clock time (milliseconds of the session's clock) when the position was reported; 0 if never. */
    public long getPositionAt() {
        return positionAt;
    }

    /** Seconds; NaN if unknown. */
    public double getDuration() {
        return duration;
    }

    public double getPlaybackRate() {
        return playbackRate;
    }

    /** 0.0 to 1.0, the volume of the device; NaN if unknown. */
    public double getVolume() {
        return volume;
    }

    /** Null if unknown. */
    public Boolean getMuted() {
        return muted;
    }

    /** The bits of {@link CastMediaStatus#CMD_PAUSE} and the others; 0 if unknown. */
    public int getSupportedCommands() {
        return supportedCommands;
    }

    /** The url of the item that the device reports (as it says; cleaned). */
    public String getContentId() {
        return contentId;
    }

    public String getTitle() {
        return title;
    }

    /** True if the device reports an item that this session did not load (another sender, or the device itself). */
    public boolean isItemFromElsewhere() {
        return itemFromElsewhere;
    }

    public Pending getPending() {
        return pending;
    }

    /** The last failure as cleaned text; empty if none. */
    public String getLastError() {
        return lastError;
    }

    /** Counts up with every failure, so that a listener can tell a new failure from the same one shown again. */
    public int getErrorSerial() {
        return errorSerial;
    }

    /** True if the device says the item played to its end. */
    public boolean hasEnded() {
        return playback == CastMediaStatus.PlayerState.IDLE && idleReason == CastMediaStatus.IdleReason.FINISHED;
    }

    /** True while the device plays or is about to (so the position moves). */
    public boolean isPlaying() {
        return playback == CastMediaStatus.PlayerState.PLAYING;
    }

    /**
     * The position now, in seconds: the reported one, plus the time since it was reported while playing (at the reported rate), never past the duration. While
     * not playing the reported position.
     */
    public double positionNow(long nowMillis) {
        if (playback != CastMediaStatus.PlayerState.PLAYING || positionAt == 0) {
            return position;
        }
        double p = position + Math.max(0, nowMillis - positionAt) / 1000.0 * (playbackRate > 0 ? playbackRate : 1.0);
        return !Double.isNaN(duration) && p > duration ? duration : p;
    }

    @Override
    public String toString() {
        return "CastDeviceState{" + link + ", " + playback + (idleReason == CastMediaStatus.IdleReason.NONE ? "" : "/" + idleReason) + ", pos " + position + "/" + duration
                + ", pending " + pending + (lastError.isEmpty() ? "" : ", error '" + lastError + "'") + "}";
    }

    /** Makes states. */
    public static final class Builder {
        private Link link = Link.IDLE;
        private String deviceApp = "";
        private boolean receiverReady;
        private CastMediaStatus.PlayerState playback = CastMediaStatus.PlayerState.UNKNOWN;
        private CastMediaStatus.IdleReason idleReason = CastMediaStatus.IdleReason.NONE;
        private long mediaSessionId = -1;
        private double position;
        private long positionAt;
        private double duration = Double.NaN;
        private double playbackRate = 1.0;
        private double volume = Double.NaN;
        private Boolean muted;
        private int supportedCommands;
        private String contentId = "";
        private String title = "";
        private boolean itemFromElsewhere;
        private Pending pending = Pending.NONE;
        private String lastError = "";
        private int errorSerial;

        public Builder() {
        }

        private Builder(CastDeviceState s) {
            link = s.link;
            deviceApp = s.deviceApp;
            receiverReady = s.receiverReady;
            playback = s.playback;
            idleReason = s.idleReason;
            mediaSessionId = s.mediaSessionId;
            position = s.position;
            positionAt = s.positionAt;
            duration = s.duration;
            playbackRate = s.playbackRate;
            volume = s.volume;
            muted = s.muted;
            supportedCommands = s.supportedCommands;
            contentId = s.contentId;
            title = s.title;
            itemFromElsewhere = s.itemFromElsewhere;
            pending = s.pending;
            lastError = s.lastError;
            errorSerial = s.errorSerial;
        }

        public Builder link(Link v) {
            link = v;
            return this;
        }

        public Builder deviceApp(String v) {
            deviceApp = v == null ? "" : v;
            return this;
        }

        public Builder receiverReady(boolean v) {
            receiverReady = v;
            return this;
        }

        public Builder pending(Pending v) {
            pending = v;
            return this;
        }

        public Builder volume(double level, Boolean isMuted) {
            volume = level;
            muted = isMuted;
            return this;
        }

        public Builder itemFromElsewhere(boolean v) {
            itemFromElsewhere = v;
            return this;
        }

        /** A failure: the text and the counter. */
        public Builder error(String text) {
            lastError = text == null ? "" : text;
            errorSerial++;
            return this;
        }

        public Builder clearError() {
            lastError = "";
            return this;
        }

        /** Nothing is known about the media any more (the application is gone, or the connection was lost). */
        public Builder noMedia() {
            playback = CastMediaStatus.PlayerState.UNKNOWN;
            idleReason = CastMediaStatus.IdleReason.NONE;
            mediaSessionId = -1;
            position = 0;
            positionAt = 0;
            duration = Double.NaN;
            supportedCommands = 0;
            contentId = "";
            title = "";
            itemFromElsewhere = false;
            return this;
        }

        /** What the device reported about the media session, received at {@code now}. */
        public Builder media(CastMediaStatus s, long now) {
            playback = s.playerState();
            idleReason = s.idleReason();
            mediaSessionId = s.mediaSessionId();
            position = s.currentTime();
            positionAt = now;
            duration = s.duration();
            playbackRate = s.playbackRate();
            supportedCommands = s.supportedMediaCommands();
            if (!s.contentId().isEmpty()) {
                contentId = s.contentId();
            }
            title = s.title();
            return this;
        }

        public CastDeviceState build() {
            return new CastDeviceState(this);
        }
    }
}
