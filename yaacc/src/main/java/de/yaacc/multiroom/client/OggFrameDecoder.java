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
package de.yaacc.multiroom.client;

import de.yaacc.multiroom.protocol.OggPacketReader;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * The decoder of the codec ogg (Vorbis): the chunks are Ogg pages, in any slicing. They are cut into packets
 * ({@link OggPacketReader}), the packets of audio go to the platform decoder one by one and the PCM that comes out is joined.
 * A packet that is a header (the lowest bit of the first byte is set: the servers repeat them at no point of a stream, but a
 * client that starts in the middle may see one) and an empty packet are not audio and are skipped.
 */
final class OggFrameDecoder implements FrameDecoder {

    private final PacketDecoder packets;
    private final OggPacketReader reader = new OggPacketReader();
    private final int maxBytes;

    /** @param maxBytes the most PCM bytes one chunk may give (the decoder is not asked for more once it is reached) */
    OggFrameDecoder(PacketDecoder packets, int maxBytes) {
        this.packets = packets;
        this.maxBytes = maxBytes;
    }

    @Override
    public byte[] decode(byte[] payload) throws DecoderException {
        List<byte[]> found = reader.feed(payload);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] packet : found) {
            if (packet.length == 0 || (packet[0] & 1) != 0) {
                continue;
            }
            byte[] pcm = packets.decodePacket(packet);
            out.write(pcm, 0, pcm.length);
            if (out.size() > maxBytes) {
                throw new DecoderException(DecoderException.Reason.OVERSIZED, "chunk longer than allowed");
            }
        }
        return out.toByteArray();
    }

    @Override
    public void reset() {
        reader.reset();
        packets.reset();
    }

    @Override
    public long droppedPartialBytes() {
        return reader.droppedBytes();
    }

    @Override
    public void close() {
        packets.close();
    }
}
