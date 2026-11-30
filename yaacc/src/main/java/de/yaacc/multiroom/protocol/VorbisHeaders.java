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

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The three Vorbis headers (identification, comment, setup) in the Ogg pages of the CodecHeader of the codec {@code ogg}. The platform
 * decoder needs the identification and the setup packet. Only a stream of one or two channels in the range of rates of the engine is
 * accepted; the sample size is 16 bit (what the decoder gives).
 */
public final class VorbisHeaders {

    private static final int IDENTIFICATION_LENGTH = 30;

    private final byte[] identification;
    private final byte[] setup;
    private final int sampleRate;
    private final int channels;

    private VorbisHeaders(byte[] identification, byte[] setup, int sampleRate, int channels) {
        this.identification = identification;
        this.setup = setup;
        this.sampleRate = sampleRate;
        this.channels = channels;
    }

    public byte[] getIdentification() {
        return identification.clone();
    }

    public byte[] getSetup() {
        return setup.clone();
    }

    public int getSampleRate() {
        return sampleRate;
    }

    public int getChannels() {
        return channels;
    }

    /**
     * @throws SnapcastProtocolException MALFORMED when the three headers are not there, in this order, and well formed;
     *                                   UNSUPPORTED_FORMAT for a rate or channel count the engine does not support
     */
    public static VorbisHeaders parse(byte[] header) throws SnapcastProtocolException {
        if (header == null || header.length == 0) {
            throw malformed("no Vorbis headers");
        }
        List<byte[]> packets = new OggPacketReader().feed(header);
        if (packets.size() < 3 || !isHeader(packets.get(0), 1) || !isHeader(packets.get(1), 3) || !isHeader(packets.get(2), 5)) {
            throw malformed("the three Vorbis headers are not in the header");
        }
        byte[] identification = packets.get(0);
        if (identification.length != IDENTIFICATION_LENGTH || le32(identification, 7) != 0 || (identification[29] & 1) == 0) {
            throw malformed("bad Vorbis identification header");
        }
        int blocks = identification[28] & 0xff;
        int small = blocks & 0x0f;
        int large = blocks >> 4;
        if (small < 6 || large > 13 || small > large) {
            throw malformed("bad Vorbis block sizes");
        }
        int channels = identification[11] & 0xff;
        long rate = le32(identification, 12) & 0xffffffffL;
        if (channels < 1 || channels > 2 || rate < SnapcastProtocolLimits.MIN_SAMPLE_RATE
                || rate > SnapcastProtocolLimits.MAX_SAMPLE_RATE) {
            throw new SnapcastProtocolException(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, "Vorbis format not supported");
        }
        return new VorbisHeaders(identification, packets.get(2), (int) rate, channels);
    }

    private static boolean isHeader(byte[] packet, int type) {
        return packet.length >= 7 && packet[0] == type
                && new String(packet, 1, 6, StandardCharsets.US_ASCII).equals("vorbis");
    }

    private static int le32(byte[] data, int at) {
        return (data[at] & 0xff) | ((data[at + 1] & 0xff) << 8) | ((data[at + 2] & 0xff) << 16) | ((data[at + 3] & 0xff) << 24);
    }

    private static SnapcastProtocolException malformed(String text) {
        return new SnapcastProtocolException(SnapcastProtocolException.Kind.MALFORMED, text);
    }
}
