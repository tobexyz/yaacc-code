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
package de.yaacc.multiroom.codec;

import de.yaacc.multiroom.engine.DecoderException;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The Ogg decoder around the platform decoder (a fake that turns a packet into a known amount of PCM). */
public class OggFrameDecoderTest {

    /** Gives 4 bytes per packet byte: the first byte of the packet repeated, so the order can be read from the output. */
    private static final class FakePackets implements PacketDecoder {
        final List<byte[]> seen = new ArrayList<>();
        int resets;
        int closes;
        boolean fail;

        @Override
        public byte[] decodePacket(byte[] packet) throws DecoderException {
            if (fail) {
                throw new DecoderException(DecoderException.Reason.DECODE_FAILED, "no");
            }
            seen.add(packet);
            byte[] out = new byte[packet.length * 4];
            Arrays.fill(out, packet[0]);
            return out;
        }

        @Override
        public void reset() {
            resets++;
        }

        @Override
        public void close() {
            closes++;
        }
    }

    private static byte[] audio(int length, int first) {
        byte[] packet = new byte[length];
        Arrays.fill(packet, (byte) first); // an even first byte: not a header
        return packet;
    }

    private static byte[] page(int sequence, byte[]... packets) {
        return de.yaacc.snapcast.protocol.OggPagesForClientTests.page(sequence, packets);
    }

    @Test
    public void thePacketsOfAChunkAreDecodedInOrderAndJoined() throws Exception {
        FakePackets fake = new FakePackets();
        OggFrameDecoder decoder = new OggFrameDecoder(fake, 100_000);

        byte[] pcm = decoder.decode(page(0, audio(10, 2), audio(20, 4)));

        assertEquals(2, fake.seen.size());
        assertEquals(120, pcm.length);
        assertEquals(2, pcm[0]);
        assertEquals(4, pcm[40]);
    }

    @Test
    public void aPageInTwoChunksGivesItsAudioWithTheSecond() throws Exception {
        FakePackets fake = new FakePackets();
        OggFrameDecoder decoder = new OggFrameDecoder(fake, 100_000);
        byte[] bytes = page(0, audio(10, 2));

        assertEquals(0, decoder.decode(Arrays.copyOf(bytes, 20)).length);
        assertEquals(40, decoder.decode(Arrays.copyOfRange(bytes, 20, bytes.length)).length);
    }

    @Test
    public void headersAndEmptyPacketsAreNotAudio() throws Exception {
        FakePackets fake = new FakePackets();
        OggFrameDecoder decoder = new OggFrameDecoder(fake, 100_000);
        byte[] ident = new byte[30];
        ident[0] = 1;

        byte[] pcm = decoder.decode(page(0, ident, new byte[0], audio(5, 6)));

        assertEquals(1, fake.seen.size());
        assertEquals(20, pcm.length);
    }

    @Test
    public void moreThanAChunkMayGiveIsRefused() {
        OggFrameDecoder decoder = new OggFrameDecoder(new FakePackets(), 50);

        try {
            decoder.decode(page(0, audio(10, 2), audio(10, 2)));
            fail();
        } catch (DecoderException e) {
            assertEquals(DecoderException.Reason.OVERSIZED, e.getReason());
        }
    }

    @Test
    public void aFailingPacketFailsTheChunk() {
        FakePackets fake = new FakePackets();
        fake.fail = true;
        OggFrameDecoder decoder = new OggFrameDecoder(fake, 100_000);

        try {
            decoder.decode(page(0, audio(10, 2)));
            fail();
        } catch (DecoderException e) {
            assertEquals(DecoderException.Reason.DECODE_FAILED, e.getReason());
        }
    }

    @Test
    public void resetForgetsAHalfPageAndResetsTheDecoder() throws Exception {
        FakePackets fake = new FakePackets();
        OggFrameDecoder decoder = new OggFrameDecoder(fake, 100_000);
        byte[] bytes = page(0, audio(10, 2));
        decoder.decode(Arrays.copyOf(bytes, 20));

        decoder.reset();

        assertEquals(1, fake.resets);
        // the rest of the old page is garbage now; a whole page after it is read
        assertEquals(0, decoder.decode(Arrays.copyOfRange(bytes, 20, bytes.length)).length);
        assertEquals(40, decoder.decode(page(1, audio(10, 2))).length);
    }

    @Test
    public void garbageIsCountedAsDroppedBytes() throws Exception {
        OggFrameDecoder decoder = new OggFrameDecoder(new FakePackets(), 100_000);

        decoder.decode(new byte[500]);

        assertTrue(decoder.droppedPartialBytes() > 400);
    }

    @Test
    public void closeFreesThePlatformDecoder() {
        FakePackets fake = new FakePackets();
        OggFrameDecoder decoder = new OggFrameDecoder(fake, 1);

        decoder.close();
        decoder.close();

        assertTrue(fake.closes >= 1);
    }

    @Test
    public void theBytesJoinedAreWholeFramesOfWhatTheDecoderGave() throws Exception {
        FakePackets fake = new FakePackets();
        OggFrameDecoder decoder = new OggFrameDecoder(fake, 100_000);
        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        byte[] a = audio(3, 2);
        byte[] b = audio(5, 8);
        expected.write(fake.decodePacket(a), 0, 12);
        expected.write(fake.decodePacket(b), 0, 20);

        assertArrayEquals(expected.toByteArray(), decoder.decode(page(0, a, b)));
    }
}
