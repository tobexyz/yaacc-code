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
 * The CodecHeader of the codec {@code opus} as the Snapcast server writes it: 12 bytes, little endian: the magic 0x4F505553, the
 * sample rate, the bits per sample and the channels. A chunk is one Opus packet. The encoder of Snapcast always writes 48000, 16 and 2;
 * the platform decoder outputs 48000 Hz 16 bit, so this is the format that is accepted (mono too: a packet may hold one channel).
 */
public final class OpusHeader {

    public static final int LENGTH = 12;
    private static final long MAGIC = 0x4F505553L;
    private static final int RATE = 48000;
    private static final int BITS = 16;

    private final int sampleRate;
    private final int bitsPerSample;
    private final int channels;

    private OpusHeader(int sampleRate, int bitsPerSample, int channels) {
        this.sampleRate = sampleRate;
        this.bitsPerSample = bitsPerSample;
        this.channels = channels;
    }

    public int getSampleRate() {
        return sampleRate;
    }

    public int getBitsPerSample() {
        return bitsPerSample;
    }

    public int getChannels() {
        return channels;
    }

    /**
     * @throws SnapcastProtocolException BAD_LENGTH for another length than 12, MALFORMED for another magic number,
     *                                   UNSUPPORTED_FORMAT for a format other than 48000 Hz, 16 bit, one or two channels
     */
    public static OpusHeader parse(byte[] header) throws SnapcastProtocolException {
        if (header == null || header.length != LENGTH) {
            throw new SnapcastProtocolException(SnapcastProtocolException.Kind.BAD_LENGTH, "an opus header has 12 bytes");
        }
        if (unsigned32(header, 0) != MAGIC) {
            throw new SnapcastProtocolException(SnapcastProtocolException.Kind.MALFORMED, "not an opus header");
        }
        long rate = unsigned32(header, 4);
        int bits = (header[8] & 0xff) | ((header[9] & 0xff) << 8);
        int channels = (header[10] & 0xff) | ((header[11] & 0xff) << 8);
        if (rate != RATE || bits != BITS || channels < 1 || channels > 2) {
            throw new SnapcastProtocolException(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, "opus format not supported");
        }
        return new OpusHeader((int) rate, bits, channels);
    }

    /** The 12 bytes for these values (no check: the reader decides what it accepts). */
    public static byte[] build(long sampleRate, int bitsPerSample, int channels) {
        byte[] out = new byte[LENGTH];
        put32(out, 0, MAGIC);
        put32(out, 4, sampleRate);
        out[8] = (byte) bitsPerSample;
        out[9] = (byte) (bitsPerSample >> 8);
        out[10] = (byte) channels;
        out[11] = (byte) (channels >> 8);
        return out;
    }

    /**
     * The OpusHead of RFC 7845 for the platform decoder ({@code csd-0}): version 1, the channels, pre-skip 0 (the packets are played
     * as they come, as the Snapcast client does), the input rate, no gain, channel mapping family 0.
     */
    public byte[] toOpusHead() {
        byte[] out = new byte[19];
        byte[] magic = {'O', 'p', 'u', 's', 'H', 'e', 'a', 'd'};
        System.arraycopy(magic, 0, out, 0, 8);
        out[8] = 1;
        out[9] = (byte) channels;
        put32(out, 12, sampleRate);
        return out;
    }

    /** A number of nanoseconds as 8 bytes little endian, the form of {@code csd-1} (pre-skip) and {@code csd-2} (pre-roll). */
    public static byte[] nanosLittleEndian(long nanos) {
        byte[] out = new byte[8];
        for (int i = 0; i < 8; i++) {
            out[i] = (byte) (nanos >>> (8 * i));
        }
        return out;
    }

    private static long unsigned32(byte[] data, int at) {
        return (data[at] & 0xffL) | ((data[at + 1] & 0xffL) << 8) | ((data[at + 2] & 0xffL) << 16) | ((data[at + 3] & 0xffL) << 24);
    }

    private static void put32(byte[] out, int at, long value) {
        for (int i = 0; i < 4; i++) {
            out[at + i] = (byte) (value >>> (8 * i));
        }
    }
}
