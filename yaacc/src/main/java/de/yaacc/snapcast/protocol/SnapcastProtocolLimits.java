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

import de.yaacc.multiroom.codec.StreamLimits;

/**
 * The limits of the binary protocol client: the numbers of "Security rules for Phase B" in the design. Every parser and
 * the connection read them from here.
 */
public final class SnapcastProtocolLimits {

    /** Bytes of the base header. */
    public static final int HEADER_SIZE = 26;
    /** The largest typed message of a WireChunk or a CodecHeader. */
    public static final int MAX_BULK_BODY = 8 * 1024 * 1024;
    /** The largest typed message of every other type, known or not. */
    public static final int MAX_SMALL_BODY = 64 * 1024;
    /** Bytes of a codec name; a longer one can not be on the allow-list. */
    public static final int MAX_CODEC_NAME_BYTES = StreamLimits.MAX_CODEC_NAME_BYTES;
    /** Bytes of the header payload of an allowed codec (a WAVE header is 44, a FLAC header about 42 bytes). */
    public static final int MAX_CODEC_HEADER_PAYLOAD = StreamLimits.MAX_CODEC_HEADER_PAYLOAD;
    /** Characters of any text of the server that is kept (error text); longer text is cut. */
    public static final int MAX_TEXT_LENGTH = 1024;

    public static final int MIN_SAMPLE_RATE = StreamLimits.MIN_SAMPLE_RATE;
    public static final int MAX_SAMPLE_RATE = StreamLimits.MAX_SAMPLE_RATE;
    public static final int MIN_CHANNELS = StreamLimits.MIN_CHANNELS;
    public static final int MAX_CHANNELS = StreamLimits.MAX_CHANNELS;

    public static final int MIN_BUFFER_MS = StreamLimits.MIN_BUFFER_MS;
    public static final int MAX_BUFFER_MS = StreamLimits.MAX_BUFFER_MS;
    public static final int DEFAULT_BUFFER_MS = StreamLimits.DEFAULT_BUFFER_MS;
    public static final int MIN_LATENCY_MS = StreamLimits.MIN_LATENCY_MS;
    public static final int MAX_LATENCY_MS = StreamLimits.MAX_LATENCY_MS;
    public static final int MIN_VOLUME = StreamLimits.MIN_VOLUME;
    public static final int MAX_VOLUME = StreamLimits.MAX_VOLUME;

    /** The largest typed message of a CodecHeader: a name of at most 32 bytes, the header, and two lengths. */
    public static final int MAX_CODEC_HEADER_BODY = MAX_CODEC_HEADER_PAYLOAD + 64;

    /** The largest typed message size for a message type id (known or not). */
    static int maxBody(int type) {
        return maxBody(type, MAX_BULK_BODY);
    }

    /** As above with a lower cap for a WireChunk (the client's own budget for chunks that wait). */
    static int maxBody(int type, int maxChunkBody) {
        if (type == MessageType.WIRE_CHUNK.id()) {
            return maxChunkBody;
        }
        return type == MessageType.CODEC_HEADER.id() ? MAX_CODEC_HEADER_BODY : MAX_SMALL_BODY;
    }

    private SnapcastProtocolLimits() {
    }
}
