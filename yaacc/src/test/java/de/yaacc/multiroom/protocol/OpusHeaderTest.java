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
import static org.junit.Assert.fail;

import org.junit.Test;

/** The 12 byte header of the codec opus (little endian: magic, rate, bits, channels) as the Snapcast server writes it. */
public class OpusHeaderTest {

    private static final byte[] REAL = Bytes.of(0x53, 0x55, 0x50, 0x4f, 0x80, 0xbb, 0, 0, 16, 0, 2, 0);

    private static void assertRejected(SnapcastProtocolException.Kind kind, byte[] header) {
        try {
            OpusHeader.parse(header);
            fail("expected " + kind);
        } catch (SnapcastProtocolException e) {
            assertEquals(kind, e.getKind());
        }
    }

    @Test
    public void readsTheHeaderTheServerWrites() throws Exception {
        OpusHeader header = OpusHeader.parse(REAL);

        assertEquals(48000, header.getSampleRate());
        assertEquals(16, header.getBitsPerSample());
        assertEquals(2, header.getChannels());
    }

    @Test
    public void buildGivesTheSameBytes() throws Exception {
        assertArrayEquals(REAL, OpusHeader.build(48000, 16, 2));
        assertEquals(1, OpusHeader.parse(OpusHeader.build(48000, 16, 1)).getChannels());
    }

    @Test
    public void onlyTheFormatOfTheServersIsSupported() {
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, OpusHeader.build(44100, 16, 2));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, OpusHeader.build(48000, 24, 2));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, OpusHeader.build(48000, 16, 0));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, OpusHeader.build(48000, 16, 3));
    }

    @Test
    public void aWrongMagicOrLengthIsRefused() {
        byte[] bigEndianMagic = REAL.clone();
        bigEndianMagic[0] = 0x4f;
        bigEndianMagic[1] = 0x50;
        bigEndianMagic[2] = 0x55;
        bigEndianMagic[3] = 0x53;

        assertRejected(SnapcastProtocolException.Kind.MALFORMED, bigEndianMagic);
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, Bytes.ascii("OpusHead\u0001\u0002\u0000\u0000"));
        assertRejected(SnapcastProtocolException.Kind.BAD_LENGTH, java.util.Arrays.copyOf(REAL, 11));
        assertRejected(SnapcastProtocolException.Kind.BAD_LENGTH, java.util.Arrays.copyOf(REAL, 13));
        assertRejected(SnapcastProtocolException.Kind.BAD_LENGTH, new byte[0]);
        assertRejected(SnapcastProtocolException.Kind.BAD_LENGTH, null);
    }

    @Test
    public void theNumbersAreUnsignedLikeEverywhereInTheProtocol() {
        // a rate above 2^31 must not turn into a negative number that passes a range check
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT,
                Bytes.of(0x53, 0x55, 0x50, 0x4f, 0xff, 0xff, 0xff, 0xff, 16, 0, 2, 0));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT,
                Bytes.of(0x53, 0x55, 0x50, 0x4f, 0x80, 0xbb, 0, 0, 0xff, 0xff, 0xff, 0xff));
    }
}
