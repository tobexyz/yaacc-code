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
import java.util.Arrays;

/**
 * A piece of an audio stream and the source time at which it was recorded: what a protocol gives the playback engine. The payload is
 * encoded audio (pcm, flac, opus, ogg); it is kept as a private copy. Shared by every protocol that feeds the engine; the Snapcast wire
 * message ({@code WireChunkMessage}) extends it.
 */
public class StreamChunk {

    /** The largest payload (the Snapcast protocol allows 8 MiB for a message: 8 bytes of timestamp and 4 of length are the rest). */
    public static final int MAX_PAYLOAD = StreamLimits.MAX_CHUNK_PAYLOAD;

    private final int timestampSec;
    private final int timestampUsec;
    private final byte[] payload;

    public StreamChunk(int timestampSec, int timestampUsec, byte[] payload) {
        if (payload == null || payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("payload missing or larger than a message may be");
        }
        this.timestampSec = timestampSec;
        this.timestampUsec = timestampUsec;
        this.payload = payload.clone();
    }

    /** Takes over a payload that nobody else holds (it was just cut out of a message): no second copy. */
    protected StreamChunk(int timestampSec, int timestampUsec, byte[] ownedPayload, boolean owned) {
        this.timestampSec = timestampSec;
        this.timestampUsec = timestampUsec;
        this.payload = ownedPayload;
    }

    public int getTimestampSec() {
        return timestampSec;
    }

    public int getTimestampUsec() {
        return timestampUsec;
    }

    /** The source time of the recording in microseconds. */
    public long timestampMicros() {
        return timestampSec * 1_000_000L + timestampUsec;
    }

    /** A copy of the payload. */
    public byte[] getPayload() {
        return payload.clone();
    }

    public int getPayloadLength() {
        return payload.length;
    }

    /** The payload without a copy, for the wire message that writes it. */
    protected byte[] payloadView() {
        return payload;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof StreamChunk)) {
            return false;
        }
        StreamChunk that = (StreamChunk) other;
        return timestampSec == that.timestampSec && timestampUsec == that.timestampUsec && Arrays.equals(payload, that.payload);
    }

    @Override
    public int hashCode() {
        return (timestampSec * 31 + timestampUsec) * 31 + Arrays.hashCode(payload);
    }
}
