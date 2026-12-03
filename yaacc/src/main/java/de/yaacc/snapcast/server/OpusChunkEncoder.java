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
package de.yaacc.snapcast.server;

import de.yaacc.audio.OpusPacketEncoder;
import de.yaacc.audio.OpusSupport;
import de.yaacc.multiroom.codec.Codec;
import de.yaacc.snapcast.protocol.CodecHeaderMessage;
import de.yaacc.multiroom.codec.OpusHeader;

/**
 * The opus codec of a stream: the CodecHeader of the Snapcast server (48000 Hz, 16 bit, stereo), every chunk of 20 ms is one Opus
 * packet. The platform's encoder exists from API 29 (Android 10); on an older device the stream is refused when it is added.
 */
public final class OpusChunkEncoder implements ChunkEncoder {

    /** 20 ms at 48000 Hz, 16 bit stereo: the chunk of {@link Chunker}. */
    private static final int CHUNK_BYTES = 960 * 4;

    private final CodecHeaderMessage header = CodecHeaderMessage.of(Codec.OPUS, OpusHeader.build(48000, 16, 2));
    private final OpusPacketEncoder platform;

    public OpusChunkEncoder(OpusPacketEncoder platform) {
        this.platform = platform;
    }

    /** True when the platform of this API level has an Opus encoder (the device may still lack it: the factory says). */
    @androidx.annotation.ChecksSdkIntAtLeast(api = 29, parameter = 0)
    public static boolean platformHasEncoder(int sdkInt) {
        return OpusSupport.platformHasEncoder(sdkInt);
    }

    @Override
    public CodecHeaderMessage header() {
        return header;
    }

    @Override
    public byte[] encode(byte[] pcm) {
        if (pcm.length != CHUNK_BYTES) {
            throw new IllegalArgumentException("an opus chunk is 960 frames");
        }
        return platform.encode(pcm);
    }

    @Override
    public void close() {
        platform.close();
    }
}
