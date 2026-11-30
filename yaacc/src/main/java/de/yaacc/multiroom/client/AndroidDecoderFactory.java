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

import de.yaacc.multiroom.protocol.CodecHeaderMessage;

/** The decoders of the platform for {@link DefaultDecoderFactory}: flac, opus and ogg (Vorbis), all through {@code MediaCodec}. */
public final class AndroidDecoderFactory implements DecoderFactory {

    @Override
    public FrameDecoder create(CodecHeaderMessage header, int maxFramesPerChunk) throws DecoderException {
        final MediaCodecDecoder decoder = MediaCodecDecoder.create(header, maxFramesPerChunk);
        switch (header.getCodec()) {
            case OGG:
                // the chunks are Ogg pages; the platform decoder takes the packets
                return new OggFrameDecoder(new PacketDecoder() {
                    @Override
                    public byte[] decodePacket(byte[] packet) throws DecoderException {
                        return decoder.decode(packet);
                    }

                    @Override
                    public void reset() {
                        decoder.reset();
                    }

                    @Override
                    public void close() {
                        decoder.close();
                    }
                }, maxFramesPerChunk * header.getChannels() * 2);
            default:
                return decoder;
        }
    }
}
