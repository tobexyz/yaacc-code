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

import java.util.Arrays;

/** The three Vorbis headers inside the Ogg pages of the CodecHeader of the codec ogg. */
public class VorbisHeadersTest {

    /** The identification header: 0x01, "vorbis", version, channels, rate, three bitrates, block sizes, framing. */
    static byte[] identification(int version, int channels, long rate, int blocks, int framing) {
        return Bytes.concat(Bytes.of(1), Bytes.ascii("vorbis"), le32(version), Bytes.of(channels), le32(rate), le32(0), le32(64000),
                le32(0), Bytes.of(blocks, framing));
    }

    private static byte[] le32(long v) {
        return Bytes.of((int) (v & 0xff), (int) ((v >> 8) & 0xff), (int) ((v >> 16) & 0xff), (int) ((v >> 24) & 0xff));
    }

    static byte[] comment() {
        return Bytes.concat(Bytes.of(3), Bytes.ascii("vorbis"), le32(3), Bytes.ascii("yac"), le32(0), Bytes.of(1));
    }

    static byte[] setup() {
        return Bytes.concat(Bytes.of(5), Bytes.ascii("vorbis"), new byte[40]);
    }

    private static byte[] header(byte[]... packets) {
        byte[] first = OggPages.page(OggPages.BOS, 3, 0, packets[0]);
        byte[][] rest = Arrays.copyOfRange(packets, 1, packets.length);
        return rest.length == 0 ? first : Bytes.concat(first, OggPages.page(0, 3, 1, rest));
    }

    private static void assertRejected(SnapcastProtocolException.Kind kind, byte[] header) {
        try {
            VorbisHeaders.parse(header);
            fail("expected " + kind);
        } catch (SnapcastProtocolException e) {
            assertEquals(kind, e.getKind());
        }
    }

    @Test
    public void readsTheHeadersOfARealFile() throws Exception {
        byte[] file = OggPages.resource("vorbis-sample.ogg");
        int[] offsets = OggPages.offsets(file);
        byte[] headerPages = Arrays.copyOf(file, offsets[2]); // what the server sends as the CodecHeader: the first two pages

        VorbisHeaders headers = VorbisHeaders.parse(headerPages);

        assertEquals(48000, headers.getSampleRate());
        assertEquals(2, headers.getChannels());
        assertEquals(30, headers.getIdentification().length);
        assertEquals(5, headers.getSetup()[0]);
    }

    @Test
    public void theHeadersMayShareOnePageOrHaveOneEach() throws Exception {
        byte[] ident = identification(0, 2, 44100, 0xb8, 1);
        VorbisHeaders together = VorbisHeaders.parse(header(ident, comment(), setup()));
        VorbisHeaders apart = VorbisHeaders.parse(Bytes.concat(OggPages.page(OggPages.BOS, 3, 0, ident),
                OggPages.page(0, 3, 1, comment()), OggPages.page(0, 3, 2, setup())));

        assertEquals(44100, together.getSampleRate());
        assertArrayEquals(together.getIdentification(), apart.getIdentification());
        assertArrayEquals(together.getSetup(), apart.getSetup());
    }

    @Test
    public void monoIsSupported() throws Exception {
        assertEquals(1, VorbisHeaders.parse(header(identification(0, 1, 48000, 0xb8, 1), comment(), setup())).getChannels());
    }

    @Test
    public void aMissingOrMisplacedHeaderIsRefused() {
        byte[] ident = identification(0, 2, 48000, 0xb8, 1);

        assertRejected(SnapcastProtocolException.Kind.MALFORMED, new byte[0]);
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, null);
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, header(ident));
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, header(ident, comment()));
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, header(ident, setup(), comment()));
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, header(comment(), ident, setup()));
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, header(Bytes.ascii("not vorbis at all, no"), comment(), setup()));
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, Bytes.ascii("this is no Ogg stream"));
    }

    @Test
    public void theIdentificationHeaderIsChecked() {
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, header(identification(1, 2, 48000, 0xb8, 1), comment(), setup()));
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, header(identification(0, 2, 48000, 0xb8, 0), comment(), setup()));
        assertRejected(SnapcastProtocolException.Kind.MALFORMED, header(Arrays.copyOf(identification(0, 2, 48000, 0xb8, 1), 29), comment(), setup()));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, header(identification(0, 0, 48000, 0xb8, 1), comment(), setup()));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, header(identification(0, 3, 48000, 0xb8, 1), comment(), setup()));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, header(identification(0, 2, 0, 0xb8, 1), comment(), setup()));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, header(identification(0, 2, 7999, 0xb8, 1), comment(), setup()));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, header(identification(0, 2, 0xffffffffL, 0xb8, 1), comment(), setup()));
        assertRejected(SnapcastProtocolException.Kind.UNSUPPORTED_FORMAT, header(identification(0, 2, 192001, 0xb8, 1), comment(), setup()));
    }

    @Test
    public void audioAfterTheHeadersIsNotPartOfThem() throws Exception {
        byte[] headerPages = header(identification(0, 2, 48000, 0xb8, 1), comment(), setup());
        byte[] withAudio = Bytes.concat(headerPages, OggPages.page(0, 3, 2, new byte[]{0x08, 1, 2, 3}));

        assertEquals(48000, VorbisHeaders.parse(withAudio).getSampleRate());
    }
}
