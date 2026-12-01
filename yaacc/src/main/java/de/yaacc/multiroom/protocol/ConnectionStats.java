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
package de.yaacc.multiroom.protocol;

/** What this connection has seen since it was last connected, for the status and the trace. Plain numbers. */
public final class ConnectionStats {
    public final int attempts;
    public final int noChunkProbes;
    public final boolean connected;
    public final long connectedForMs;
    public final boolean helloSent;
    public final long framesTime;
    public final long framesSettings;
    public final long framesHeader;
    public final long framesChunk;
    public final long framesError;
    public final long framesOther;
    public final long bytesIn;
    /** Milliseconds since the last chunk, -1 when none arrived on this connection. */
    public final long lastChunkAgoMs;
    /** Milliseconds from the connect to the first chunk, -1 when none. */
    public final long firstChunkAfterMs;
    public final int settingsBufferMs;
    public final int settingsLatencyMs;
    public final int settingsVolume;
    public final boolean settingsMuted;

    public ConnectionStats(int attempts, int noChunkProbes, boolean connected, long connectedForMs, boolean helloSent, long framesTime,
          long framesSettings, long framesHeader, long framesChunk, long framesError, long framesOther, long bytesIn,
          long lastChunkAgoMs, long firstChunkAfterMs, int settingsBufferMs, int settingsLatencyMs, int settingsVolume,
          boolean settingsMuted) {
        this.attempts = attempts;
        this.noChunkProbes = noChunkProbes;
        this.connected = connected;
        this.connectedForMs = connectedForMs;
        this.helloSent = helloSent;
        this.framesTime = framesTime;
        this.framesSettings = framesSettings;
        this.framesHeader = framesHeader;
        this.framesChunk = framesChunk;
        this.framesError = framesError;
        this.framesOther = framesOther;
        this.bytesIn = bytesIn;
        this.lastChunkAgoMs = lastChunkAgoMs;
        this.firstChunkAfterMs = firstChunkAfterMs;
        this.settingsBufferMs = settingsBufferMs;
        this.settingsLatencyMs = settingsLatencyMs;
        this.settingsVolume = settingsVolume;
        this.settingsMuted = settingsMuted;
    }
}
