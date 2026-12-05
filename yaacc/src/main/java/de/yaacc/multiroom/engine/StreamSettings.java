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
package de.yaacc.multiroom.engine;

import de.yaacc.multiroom.codec.StreamLimits;

/**
 * The settings of a stream that a source gives the playback engine: how long the source buffers, the latency setting of this client, the
 * mute state and the volume. Shared by every protocol that feeds the engine. The values are clamped on the way in (a source is not
 * trusted): {@code bufferMs} 0 to 10 000, {@code latency} -10 000 to 10 000, {@code volume} 0 to 100. The Snapcast wire message
 * ({@code ServerSettingsMessage}) extends it.
 */
public class StreamSettings {

    private final int bufferMs;
    private final int latencyMs;
    private final boolean muted;
    private final int volume;

    public StreamSettings(int bufferMs, int latencyMs, boolean muted, int volume) {
        this.bufferMs = clamp(bufferMs, StreamLimits.MIN_BUFFER_MS, StreamLimits.MAX_BUFFER_MS);
        this.latencyMs = clamp(latencyMs, StreamLimits.MIN_LATENCY_MS, StreamLimits.MAX_LATENCY_MS);
        this.muted = muted;
        this.volume = clamp(volume, StreamLimits.MIN_VOLUME, StreamLimits.MAX_VOLUME);
    }

    public static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** How long the source buffers: a chunk is played this long after it was recorded. */
    public int getBufferMs() {
        return bufferMs;
    }

    /** The latency setting of this client in milliseconds: positive values play earlier. */
    public int getLatencyMs() {
        return latencyMs;
    }

    public boolean isMuted() {
        return muted;
    }

    /** 0 to 100. */
    public int getVolume() {
        return volume;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof StreamSettings)) {
            return false;
        }
        StreamSettings that = (StreamSettings) other;
        return bufferMs == that.bufferMs && latencyMs == that.latencyMs && muted == that.muted && volume == that.volume;
    }

    @Override
    public int hashCode() {
        return ((bufferMs * 31 + latencyMs) * 31 + (muted ? 1 : 0)) * 31 + volume;
    }
}
