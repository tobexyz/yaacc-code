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
package de.yaacc.snapcast.protocol;

import de.yaacc.multiroom.codec.StreamFormatException;
import de.yaacc.multiroom.engine.StreamChunk;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * A piece of the audio stream and the server time at which it was recorded. The payload is encoded audio (pcm or
 * flac); it is kept as a private copy.
 */
public final class WireChunkMessage extends StreamChunk implements SnapcastBinaryMessage {

    /** The payload that fits into a message of the largest allowed size (8 bytes of timestamp and 4 of length). */
    public static final int MAX_PAYLOAD = StreamChunk.MAX_PAYLOAD;

    public WireChunkMessage(int timestampSec, int timestampUsec, byte[] payload) {
        super(timestampSec, timestampUsec, payload);
    }

    /** Takes over a payload that nobody else holds (it was just cut out of a message): no second copy. */
    private WireChunkMessage(int timestampSec, int timestampUsec, byte[] ownedPayload, boolean owned) {
        super(timestampSec, timestampUsec, ownedPayload, owned);
    }

    @Override
    public MessageType type() {
        return MessageType.WIRE_CHUNK;
    }

    byte[] encodeBody() {
        byte[] payload = payloadView();
        return ByteBuffer.allocate(12 + payload.length).order(ByteOrder.LITTLE_ENDIAN).putInt(getTimestampSec())
                .putInt(getTimestampUsec()).putInt(payload.length).put(payload).array();
    }

    static WireChunkMessage decode(ByteReader reader) throws StreamFormatException {
        int sec = reader.i32();
        int usec = reader.i32();
        byte[] payload = reader.lengthPrefixed();
        if (payload.length > MAX_PAYLOAD) {
            throw new StreamFormatException(StreamFormatException.Kind.TOO_LARGE, "payload larger than a message may be");
        }
        return new WireChunkMessage(sec, usec, payload, true);
    }
}
