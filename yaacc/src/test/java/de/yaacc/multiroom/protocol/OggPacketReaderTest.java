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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Cuts Ogg pages into packets: any slicing of the input, packets across pages, and what a lost or damaged page does. */
public class OggPacketReaderTest {

    private static final String FILE = "vorbis-sample.ogg";

    private static List<byte[]> feedAll(OggPacketReader reader, byte[] data, int slice) {
        List<byte[]> out = new ArrayList<>();
        for (int at = 0; at < data.length; at += slice) {
            out.addAll(reader.feed(Arrays.copyOfRange(data, at, Math.min(data.length, at + slice))));
        }
        return out;
    }

    private static void assertSame(List<byte[]> expected, List<byte[]> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            assertArrayEquals("packet " + i, expected.get(i), actual.get(i));
        }
    }

    @Test
    public void aRealVorbisFileGivesTheThreeHeadersAndThenAudio() throws Exception {
        byte[] file = OggPages.resource(FILE);

        List<byte[]> packets = new OggPacketReader().feed(file);

        assertTrue(packets.size() > 5);
        assertEquals(1, packets.get(0)[0]);
        assertEquals(3, packets.get(1)[0]);
        assertEquals(5, packets.get(2)[0]);
        assertEquals("vorbis", new String(packets.get(0), 1, 6, java.nio.charset.StandardCharsets.US_ASCII));
        assertEquals(30, packets.get(0).length);
        assertEquals(0, packets.get(3)[0] & 1); // an audio packet: the lowest bit of the first byte is 0
    }

    @Test
    public void anySlicingOfTheInputGivesTheSamePackets() throws Exception {
        byte[] file = OggPages.resource(FILE);
        List<byte[]> whole = new OggPacketReader().feed(file);

        for (int slice : new int[]{1, 2, 7, 26, 27, 28, 255, 1000, file.length}) {
            assertSame(whole, feedAll(new OggPacketReader(), file, slice));
        }
    }

    @Test
    public void aPacketMayRunOverSeveralPages() {
        byte[] big = OggPages.packet(600, 7);
        byte[] first = OggPages.page(OggPages.BOS, 0, 1, 0, true, OggPages.packet(10, 1), Arrays.copyOf(big, 255));
        byte[] second = OggPages.page(OggPages.CONTINUED, 0, 1, 1, true, Arrays.copyOfRange(big, 255, 510));
        byte[] third = OggPages.page(OggPages.CONTINUED, 0, 1, 2, false, Arrays.copyOfRange(big, 510, 600), OggPages.packet(5, 2));

        List<byte[]> packets = feedAll(new OggPacketReader(), Bytes.concat(first, second, third), 13);

        assertEquals(3, packets.size());
        assertArrayEquals(OggPages.packet(10, 1), packets.get(0));
        assertArrayEquals(big, packets.get(1));
        assertArrayEquals(OggPages.packet(5, 2), packets.get(2));
    }

    @Test
    public void aPacketOfExactlyAMultipleOf255BytesEndsWithAZeroSegment() {
        byte[] page = OggPages.page(OggPages.BOS, 1, 0, OggPages.packet(255, 1), OggPages.packet(510, 2), OggPages.packet(0, 3));

        List<byte[]> packets = new OggPacketReader().feed(page);

        assertEquals(3, packets.size());
        assertEquals(255, packets.get(0).length);
        assertEquals(510, packets.get(1).length);
        assertEquals(0, packets.get(2).length);
    }

    @Test
    public void aDamagedPageIsDroppedAndTheNextOneIsRead() {
        byte[] a = OggPages.page(OggPages.BOS, 1, 0, OggPages.packet(20, 1));
        byte[] b = OggPages.page(0, 1, 1, OggPages.packet(20, 2));
        byte[] c = OggPages.page(0, 1, 2, OggPages.packet(20, 3));
        b[40] ^= 0x55; // the checksum no longer fits

        OggPacketReader reader = new OggPacketReader();
        List<byte[]> packets = reader.feed(Bytes.concat(a, b, c));

        assertEquals(2, packets.size());
        assertArrayEquals(OggPages.packet(20, 1), packets.get(0));
        assertArrayEquals(OggPages.packet(20, 3), packets.get(1));
        assertTrue(reader.droppedPages() >= 1);
    }

    @Test
    public void bytesInFrontOfAPageAreSkipped() {
        byte[] a = OggPages.page(OggPages.BOS, 1, 0, OggPages.packet(20, 1));

        List<byte[]> packets = new OggPacketReader().feed(Bytes.concat(Bytes.of(1, 2, 3, 'O', 'g', 'g', 9, 9), a));

        assertEquals(1, packets.size());
    }

    @Test
    public void aLostPageDropsThePacketInProgress() {
        byte[] big = OggPages.packet(600, 7);
        byte[] first = OggPages.page(OggPages.BOS, 0, 1, 0, true, Arrays.copyOf(big, 255));
        byte[] lost = OggPages.page(OggPages.CONTINUED, 0, 1, 1, true, Arrays.copyOfRange(big, 255, 510));
        byte[] third = OggPages.page(OggPages.CONTINUED, 0, 1, 2, false, Arrays.copyOfRange(big, 510, 600), OggPages.packet(5, 2));
        byte[] after = OggPages.page(0, 0, 1, 3, false, OggPages.packet(6, 3));

        OggPacketReader reader = new OggPacketReader();
        List<byte[]> packets = reader.feed(Bytes.concat(first, third, after)); // the middle page never arrives

        assertEquals(2, packets.size()); // not the 600 byte packet, which would be made of the wrong bytes
        assertArrayEquals(OggPages.packet(5, 2), packets.get(0));
        assertArrayEquals(OggPages.packet(6, 3), packets.get(1));
        assertTrue(lost.length > 0);
    }

    @Test
    public void aContinuationWithNothingBeforeItLosesItsFirstPartOnly() {
        byte[] page = OggPages.page(OggPages.CONTINUED, 0, 1, 7, false, OggPages.packet(50, 1), OggPages.packet(8, 2));

        List<byte[]> packets = new OggPacketReader().feed(page);

        assertEquals(1, packets.size());
        assertArrayEquals(OggPages.packet(8, 2), packets.get(0));
    }

    @Test
    public void aStartPageWithAnotherSerialNumberStartsOver() {
        byte[] old = OggPages.page(OggPages.BOS, 1, 0, OggPages.packet(20, 1));
        byte[] other = OggPages.page(0, 2, 5, OggPages.packet(20, 2)); // another stream's page, not announced
        byte[] fresh = OggPages.page(OggPages.BOS, 9, 0, OggPages.packet(20, 3));
        byte[] next = OggPages.page(0, 9, 1, OggPages.packet(20, 4));

        List<byte[]> packets = new OggPacketReader().feed(Bytes.concat(old, other, fresh, next));

        assertEquals(3, packets.size());
        assertArrayEquals(OggPages.packet(20, 1), packets.get(0));
        assertArrayEquals(OggPages.packet(20, 3), packets.get(1));
        assertArrayEquals(OggPages.packet(20, 4), packets.get(2));
    }

    @Test
    public void resetForgetsWhatWasInProgress() {
        byte[] big = OggPages.packet(600, 7);
        OggPacketReader reader = new OggPacketReader();
        reader.feed(OggPages.page(OggPages.BOS, 0, 1, 0, true, Arrays.copyOf(big, 255)));
        reader.reset();

        List<byte[]> packets = reader.feed(OggPages.page(OggPages.BOS, 1, 0, OggPages.packet(4, 9)));

        assertEquals(1, packets.size());
        assertArrayEquals(OggPages.packet(4, 9), packets.get(0));
    }

    @Test
    public void aHalfPageStaysUntilTheRestComes() {
        byte[] page = OggPages.page(OggPages.BOS, 1, 0, OggPages.packet(100, 1));
        OggPacketReader reader = new OggPacketReader();

        assertTrue(reader.feed(Arrays.copyOf(page, 60)).isEmpty());
        assertEquals(1, reader.feed(Arrays.copyOfRange(page, 60, page.length)).size());
    }

    @Test
    public void aPacketAboveTheLimitIsDroppedAndTheReaderGoesOn() {
        List<byte[]> pages = new ArrayList<>();
        int sequence = 0;
        pages.add(OggPages.page(OggPages.BOS, 0, 1, sequence++, true, OggPages.packet(255, 1)));
        int size = 255;
        while (size < OggPacketReader.MAX_PACKET_BYTES + 5000) {
            pages.add(OggPages.page(OggPages.CONTINUED, 0, 1, sequence++, true, OggPages.packet(255 * 100, 1)));
            size += 255 * 100;
        }
        pages.add(OggPages.page(OggPages.CONTINUED, 0, 1, sequence++, false, OggPages.packet(3, 1), OggPages.packet(4, 2)));

        OggPacketReader reader = new OggPacketReader();
        List<byte[]> packets = new ArrayList<>();
        for (byte[] page : pages) {
            packets.addAll(reader.feed(page));
        }

        assertEquals(1, packets.size()); // the huge packet is gone with its end; the packet after it comes
        assertArrayEquals(OggPages.packet(4, 2), packets.get(0));
        assertTrue(reader.bufferedBytes() < OggPacketReader.MAX_BUFFER_BYTES);
    }

    @Test
    public void garbageDoesNotGrowTheBufferWithoutLimit() {
        OggPacketReader reader = new OggPacketReader();
        byte[] garbage = new byte[100_000];
        Arrays.fill(garbage, (byte) 'x');
        for (int i = 0; i < 50; i++) {
            assertTrue(reader.feed(garbage).isEmpty());
            assertTrue(reader.bufferedBytes() <= OggPacketReader.MAX_BUFFER_BYTES);
        }
    }

    @Test
    public void aPageThatPromisesMoreThanAPageCanBeIsNotWaitedFor() {
        // "OggS" and a segment table of 255 times 255 bytes is the largest page, 65307 bytes; anything is read as it comes
        byte[] header = new byte[27 + 255];
        header[0] = 'O';
        header[1] = 'g';
        header[2] = 'g';
        header[3] = 'S';
        header[26] = (byte) 255;
        Arrays.fill(header, 27, header.length, (byte) 255);
        byte[] valid = OggPages.page(OggPages.BOS, 1, 0, OggPages.packet(10, 5));

        OggPacketReader reader = new OggPacketReader();
        reader.feed(header);
        // the promised 65 KB never arrive; a real page right behind is still found once the damaged one is passed
        reader.feed(new byte[70_000]);
        List<byte[]> packets = reader.feed(valid);

        assertEquals(1, packets.size());
    }

    @Test
    public void everyByteOfAHostileInputIsHandled() {
        java.util.Random random = new java.util.Random(7);
        byte[] seed = OggPages.page(OggPages.BOS, 1, 0, OggPages.packet(300, 1), OggPages.packet(20, 2));
        for (int run = 0; run < 2000; run++) {
            byte[] data = seed.clone();
            int flips = 1 + random.nextInt(4);
            for (int i = 0; i < flips; i++) {
                data[random.nextInt(data.length)] = (byte) random.nextInt(256);
            }
            OggPacketReader reader = new OggPacketReader();
            reader.feed(data);
            reader.feed(random.nextInt(2) == 0 ? seed : new byte[random.nextInt(60)]);
            assertTrue(reader.bufferedBytes() <= OggPacketReader.MAX_BUFFER_BYTES);
        }
    }
}
