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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import de.yaacc.multiroom.protocol.Codec;
import de.yaacc.multiroom.protocol.CodecHeaderMessage;

import org.junit.Test;

/** The opus codec of a stream: the header of the Snapcast server, one packet per chunk of 20 ms, and the API level it needs. */
public class OpusChunkEncoderTest {

    private static final int CHUNK_BYTES = 960 * 4;

    @Test
    public void theHeaderIsTheOpusHeaderOfTheSnapcastServer() {
        CodecHeaderMessage header = new OpusChunkEncoder(new de.yaacc.audio.FakeOpusEncoder()).header();

        assertEquals(Codec.OPUS, header.getCodec());
        assertArrayEquals(new byte[]{0x53, 0x55, 0x50, 0x4f, (byte) 0x80, (byte) 0xbb, 0, 0, 16, 0, 2, 0}, header.getPayload());
    }

    @Test
    public void aChunkOfTwentyMillisecondsIsOnePacket() {
        de.yaacc.audio.FakeOpusEncoder platform = new de.yaacc.audio.FakeOpusEncoder();
        OpusChunkEncoder encoder = new OpusChunkEncoder(platform);
        byte[] pcm = new byte[CHUNK_BYTES];
        pcm[5] = 9;

        byte[] packet = encoder.encode(pcm);

        assertEquals(CHUNK_BYTES + 1, packet.length);
        assertEquals(9, packet[6]);
        assertEquals(1, platform.encoded);
    }

    @Test
    public void aChunkOfAnotherSizeIsRefused() {
        OpusChunkEncoder encoder = new OpusChunkEncoder(new de.yaacc.audio.FakeOpusEncoder());

        try {
            encoder.encode(new byte[CHUNK_BYTES - 4]);
            fail();
        } catch (IllegalArgumentException expected) {
            // the pipeline makes chunks of 960 frames only
        }
    }

    @Test
    public void whenThePlatformGivesNoPacketThereIsNoChunk() {
        de.yaacc.audio.FakeOpusEncoder platform = new de.yaacc.audio.FakeOpusEncoder();
        platform.silent = true;

        assertNull(new OpusChunkEncoder(platform).encode(new byte[CHUNK_BYTES]));
    }

    @Test
    public void closeFreesThePlatformEncoder() {
        de.yaacc.audio.FakeOpusEncoder platform = new de.yaacc.audio.FakeOpusEncoder();
        OpusChunkEncoder encoder = new OpusChunkEncoder(platform);

        encoder.close();

        assertTrue(platform.closed);
    }

    @Test
    public void theEncoderOfThePlatformExistsFromApi29() {
        assertFalse(OpusChunkEncoder.platformHasEncoder(27));
        assertFalse(OpusChunkEncoder.platformHasEncoder(28));
        assertTrue(OpusChunkEncoder.platformHasEncoder(29));
        assertTrue(OpusChunkEncoder.platformHasEncoder(36));
    }
}
