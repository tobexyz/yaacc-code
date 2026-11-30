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
package de.yaacc.multiroom.server;

import de.yaacc.audio.FlacEncoder;
import de.yaacc.multiroom.protocol.Codec;
import de.yaacc.multiroom.protocol.CodecHeaderMessage;

/**
 * The FLAC codec of a stream (issue #330, group 5): the CodecHeader is the FLAC stream header (the marker and STREAMINFO), every chunk of
 * 20 ms is one complete FLAC frame. 16 bit stereo only (what the encoder writes); the control port refuses a FLAC stream of another format.
 */
public final class FlacChunkEncoder implements ChunkEncoder {

    private final CodecHeaderMessage header;
    private final FlacEncoder encoder;

    public FlacChunkEncoder(int sampleRate) {
        int chunkFrames = sampleRate * Chunker.CHUNK_MILLIS / 1000;
        this.header = CodecHeaderMessage.of(Codec.FLAC, FlacEncoder.streamHeader(sampleRate, chunkFrames));
        this.encoder = new FlacEncoder(sampleRate);
    }

    @Override
    public CodecHeaderMessage header() {
        return header;
    }

    @Override
    public byte[] encode(byte[] pcm) {
        return encoder.encode(pcm, 0, pcm.length);
    }
}
