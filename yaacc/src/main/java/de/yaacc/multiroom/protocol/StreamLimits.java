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

/**
 * The limits of what a stream source may tell the engine (issue #330, package refactor): the ranges of the audio format, of the
 * buffer, the latency and the volume, and the size of a chunk. Shared by every protocol that feeds the playback engine (Snapcast,
 * Sendspin): a value outside of a range is clamped or refused. Pure.
 */
public final class StreamLimits {

    /** Bytes of a codec name; a longer one can not be on the allow-list. */
    public static final int MAX_CODEC_NAME_BYTES = 32;

    /** Bytes of the header payload of an allowed codec (a WAVE header is 44, a FLAC header about 42 bytes). */
    public static final int MAX_CODEC_HEADER_PAYLOAD = 64 * 1024;

    public static final int MIN_SAMPLE_RATE = 8000;

    public static final int MAX_SAMPLE_RATE = 192_000;

    public static final int MIN_CHANNELS = 1;

    public static final int MAX_CHANNELS = 8;

    public static final int MIN_BUFFER_MS = 0;

    public static final int MAX_BUFFER_MS = 10_000;

    public static final int DEFAULT_BUFFER_MS = 1000;

    public static final int MIN_LATENCY_MS = -10_000;

    public static final int MAX_LATENCY_MS = 10_000;

    public static final int MIN_VOLUME = 0;

    public static final int MAX_VOLUME = 100;

    /** The payload of a chunk that fits into a message of the largest size the Snapcast protocol allows (8 bytes of timestamp and 4 of length). */
    public static final int MAX_CHUNK_PAYLOAD = 8 * 1024 * 1024 - 12;

    private StreamLimits() {
    }
}
