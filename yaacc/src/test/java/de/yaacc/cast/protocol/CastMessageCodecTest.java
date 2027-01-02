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
package de.yaacc.cast.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Cast 2.1 (issue 372): the protobuf CastMessage and the framing of a Cast connection. The golden bytes were written by the protobuf library of pychromecast (the
 * generated cast_channel_pb2), an independent implementation: {@code SerializeToString()} of the same messages.
 */
public class CastMessageCodecTest {

    private static final String NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection";
    private static final String NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat";
    private static final String NS_DEVICEAUTH = "urn:x-cast:com.google.cast.tp.deviceauth";
    private static final String NS_MEDIA = "urn:x-cast:com.google.cast.media";

    private static final String CONNECT_HEX = "0800120873656e6465722d301a0a72656365697665722d30222875726e3a782d636173743a636f6d2e676f6f676c652e636173742e74702e636f6e6e656374696f6e280032127b2274797065223a22434f4e4e454354227d";
    private static final String PING_HEX = "0800120873656e6465722d301a0a72656365697665722d30222775726e3a782d636173743a636f6d2e676f6f676c652e636173742e74702e6865617274626561742800320f7b2274797065223a2250494e47227d";
    private static final String BINARY_HEX = "0800120873656e6465722d301a0a72656365697665722d30222875726e3a782d636173743a636f6d2e676f6f676c652e636173742e74702e6465766963656175746828013a0408011200";
    private static final String UMLAUT_HEX = "0800120873656e6465722d301a0a72656365697665722d30222075726e3a782d636173743a636f6d2e676f6f676c652e636173742e6d65646961280032177b227469746c65223a224772c3bcc39f6520e299aa227d";

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    private static void assertBad(CastProtocolException.Kind kind, byte[] body) {
        try {
            CastMessageCodec.decode(body);
            fail("expected " + kind);
        } catch (CastProtocolException e) {
            assertEquals(e.getMessage(), kind, e.getKind());
        }
    }

    // ---- encode: byte for byte what the protobuf library writes

    @Test
    public void connectIsTheBytesOfTheReferenceLibrary() throws Exception {
        CastMessage m = CastMessage.text("sender-0", "receiver-0", NS_CONNECTION, "{\"type\":\"CONNECT\"}");
        assertArrayEquals(hex(CONNECT_HEX), CastMessageCodec.encode(m));
    }

    @Test
    public void pingIsTheBytesOfTheReferenceLibrary() throws Exception {
        CastMessage m = CastMessage.text("sender-0", "receiver-0", NS_HEARTBEAT, "{\"type\":\"PING\"}");
        assertArrayEquals(hex(PING_HEX), CastMessageCodec.encode(m));
    }

    @Test
    public void aBinaryPayloadUsesFieldsFiveAndSeven() throws Exception {
        CastMessage m = CastMessage.binary("sender-0", "receiver-0", NS_DEVICEAUTH, new byte[]{0x08, 0x01, 0x12, 0x00});
        assertArrayEquals(hex(BINARY_HEX), CastMessageCodec.encode(m));
    }

    @Test
    public void textIsWrittenAsUtf8() throws Exception {
        CastMessage m = CastMessage.text("sender-0", "receiver-0", NS_MEDIA, "{\"title\":\"Gr\u00fc\u00dfe \u266a\"}");
        assertArrayEquals(hex(UMLAUT_HEX), CastMessageCodec.encode(m));
    }

    @Test
    public void aLengthOverOneHundredTwentySevenUsesTwoVarintBytes() throws Exception {
        StringBuilder json = new StringBuilder("{\"x\":\"");
        for (int i = 0; i < 200; i++) {
            json.append('a');
        }
        json.append("\"}");
        byte[] body = CastMessageCodec.encode(CastMessage.text("sender-0", "receiver-0", NS_MEDIA, json.toString()));
        // tag 0x32, then 208 = 0xd0 0x01
        int at = 2 + 10 + 12 + 34 + 2; // version, source, destination, namespace, payload type
        assertEquals(0x32, body[at] & 0xff);
        assertEquals(0xd0, body[at + 1] & 0xff);
        assertEquals(0x01, body[at + 2] & 0xff);
        assertEquals(json.toString(), CastMessageCodec.decode(body).payloadUtf8());
    }

    // ---- decode

    @Test
    public void connectIsDecoded() throws Exception {
        CastMessage m = CastMessageCodec.decode(hex(CONNECT_HEX));
        assertEquals("sender-0", m.sourceId());
        assertEquals("receiver-0", m.destinationId());
        assertEquals(NS_CONNECTION, m.namespace());
        assertEquals(CastMessage.PAYLOAD_STRING, m.payloadType());
        assertEquals("{\"type\":\"CONNECT\"}", m.payloadUtf8());
        assertNull(m.payloadBinary());
    }

    @Test
    public void aBinaryMessageIsDecoded() throws Exception {
        CastMessage m = CastMessageCodec.decode(hex(BINARY_HEX));
        assertEquals(CastMessage.PAYLOAD_BINARY, m.payloadType());
        assertArrayEquals(new byte[]{0x08, 0x01, 0x12, 0x00}, m.payloadBinary());
        assertNull(m.payloadUtf8());
    }

    @Test
    public void utf8IsDecoded() throws Exception {
        assertEquals("{\"title\":\"Gr\u00fc\u00dfe \u266a\"}", CastMessageCodec.decode(hex(UMLAUT_HEX)).payloadUtf8());
    }

    @Test
    public void everythingRoundTrips() throws Exception {
        CastMessage in = CastMessage.text("receiver-0", "sender-0", NS_MEDIA, "{\"requestId\":7}");
        CastMessage out = CastMessageCodec.decode(CastMessageCodec.encode(in));
        assertEquals(in, out);
    }

    @Test
    public void anEmptyMessageHasDefaults() throws Exception {
        CastMessage m = CastMessageCodec.decode(new byte[0]);
        assertEquals("", m.sourceId());
        assertEquals("", m.destinationId());
        assertEquals("", m.namespace());
        assertEquals(CastMessage.PAYLOAD_STRING, m.payloadType());
    }

    @Test
    public void unknownFieldsOfEveryWireTypeAreSkipped() throws Exception {
        byte[] known = hex(PING_HEX);
        byte[] unknown = concat(
                new byte[]{(byte) 0x40, (byte) 0xac, 0x02},                  // field 8, varint 300
                new byte[]{(byte) 0x49, 1, 2, 3, 4, 5, 6, 7, 8},             // field 9, 64 bit
                new byte[]{(byte) 0x52, 3, 'a', 'b', 'c'},                   // field 10, length delimited
                new byte[]{(byte) 0x5d, 1, 2, 3, 4});                        // field 11, 32 bit
        CastMessage m = CastMessageCodec.decode(concat(unknown, known, unknown));
        assertEquals("{\"type\":\"PING\"}", m.payloadUtf8());
        assertEquals(NS_HEARTBEAT, m.namespace());
    }

    @Test
    public void theLastValueOfARepeatedFieldWins() throws Exception {
        byte[] twice = concat(new byte[]{0x12, 1, 'a'}, new byte[]{0x12, 1, 'b'});
        assertEquals("b", CastMessageCodec.decode(twice).sourceId());
    }

    // ---- decode: malformed input is refused, never a crash or a wrong read

    @Test
    public void aLengthBeyondTheMessageIsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x12, 9, 'a', 'b'});
    }

    @Test
    public void aLengthOfTwoGigabytesIsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x12, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, 0x07, 'a'});
    }

    @Test
    public void aNegativeLengthIsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x12, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, 0x0f, 'a'});
    }

    @Test
    public void aVarintThatDoesNotEndIsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x08, (byte) 0x80});
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x08, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80,
                (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0x01});   // eleven bytes
    }

    @Test
    public void aTagThatIsCutOffIsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{(byte) 0x80});
    }

    @Test
    public void fieldNumberZeroIsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x00, 0x01});
    }

    @Test
    public void groupsAreRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x0b, 0x0c});      // field 1 start group, end group
    }

    @Test
    public void aFixedFieldThatIsCutOffIsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{(byte) 0x49, 1, 2, 3});
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{(byte) 0x5d, 1, 2});
    }

    @Test
    public void textThatIsNotUtf8IsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x32, 2, (byte) 0xc3, 0x28});
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x12, 2, (byte) 0xc3, 0x28});
    }

    @Test
    public void aWrongWireTypeForAKnownFieldIsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x10, 0x01});      // field 2 (a string) as a varint
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x0a, 0x01, 'a'}); // field 1 (a varint) as a length delimited field
    }

    @Test
    public void aPayloadTypeThatDoesNotExistIsRefused() {
        assertBad(CastProtocolException.Kind.BAD_MESSAGE, new byte[]{0x28, 0x02});
    }

    @Test
    public void everyCutOfAValidMessageIsRefusedOrDecodedNeverACrash() {
        byte[] full = hex(UMLAUT_HEX);
        for (int n = 0; n < full.length; n++) {
            byte[] cut = java.util.Arrays.copyOf(full, n);
            try {
                CastMessageCodec.decode(cut);
            } catch (CastProtocolException expected) {
                // fine
            }
        }
    }

    // ---- encode: limits

    @Test
    public void aMessageOverTheLimitIsNotWritten() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < CastMessageCodec.MAX_FRAME; i++) {
            sb.append('a');
        }
        try {
            CastMessageCodec.frame(CastMessage.text("sender-0", "receiver-0", NS_MEDIA, sb.toString()));
            fail();
        } catch (CastProtocolException e) {
            assertEquals(CastProtocolException.Kind.TOO_LARGE, e.getKind());
        }
    }

    // ---- framing

    @Test
    public void aFrameIsFourBytesBigEndianAndTheMessage() throws Exception {
        byte[] frame = CastMessageCodec.frame(CastMessageCodec.decode(hex(PING_HEX)));
        byte[] body = hex(PING_HEX);
        assertEquals(body.length + 4, frame.length);
        assertEquals(0, frame[0]);
        assertEquals(0, frame[1]);
        assertEquals(0, frame[2]);
        assertEquals(body.length, frame[3] & 0xff);
        assertArrayEquals(body, java.util.Arrays.copyOfRange(frame, 4, frame.length));
    }

    @Test
    public void framesAreReadOneAfterTheOther() throws Exception {
        byte[] stream = concat(CastMessageCodec.frame(CastMessageCodec.decode(hex(CONNECT_HEX))), CastMessageCodec.frame(CastMessageCodec.decode(hex(PING_HEX))));
        CastFrameReader reader = new CastFrameReader(new ByteArrayInputStream(stream));
        assertEquals(NS_CONNECTION, reader.read().namespace());
        assertEquals(NS_HEARTBEAT, reader.read().namespace());
        assertNull("a clean end of the stream", reader.read());
    }

    @Test
    public void aFrameThatArrivesInPiecesIsRead() throws Exception {
        final byte[] stream = CastMessageCodec.frame(CastMessageCodec.decode(hex(CONNECT_HEX)));
        java.io.InputStream oneByte = new java.io.InputStream() {
            int at;
            @Override
            public int read() {
                return at < stream.length ? stream[at++] & 0xff : -1;
            }
            @Override
            public int read(byte[] b, int off, int len) {
                int c = read();
                if (c < 0) {
                    return -1;
                }
                b[off] = (byte) c;
                return 1;
            }
        };
        assertNotNull(new CastFrameReader(oneByte).read());
    }

    @Test
    public void aFrameOfLengthZeroEndsTheConnection() throws Exception {
        try {
            new CastFrameReader(new ByteArrayInputStream(new byte[]{0, 0, 0, 0})).read();
            fail();
        } catch (CastProtocolException e) {
            assertEquals(CastProtocolException.Kind.EMPTY_FRAME, e.getKind());
            assertTrue(e.endsConnection());
        }
    }

    @Test
    public void aFrameOverTheLimitEndsTheConnectionBeforeTheBodyIsRead() throws Exception {
        // 64 KiB + 1 announced, no body: the reader must not wait for (or allocate) it
        byte[] header = new byte[]{0, 1, 0, 1};
        try {
            new CastFrameReader(new ByteArrayInputStream(header)).read();
            fail();
        } catch (CastProtocolException e) {
            assertEquals(CastProtocolException.Kind.OVERSIZE, e.getKind());
            assertTrue(e.endsConnection());
        }
    }

    @Test
    public void aHugeAnnouncedLengthIsRefused() throws Exception {
        for (byte[] header : new byte[][]{{(byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff}, {(byte) 0x80, 0, 0, 0}, {0x7f, (byte) 0xff, (byte) 0xff, (byte) 0xff}}) {
            try {
                new CastFrameReader(new ByteArrayInputStream(header)).read();
                fail();
            } catch (CastProtocolException e) {
                assertEquals(CastProtocolException.Kind.OVERSIZE, e.getKind());
            }
        }
    }

    @Test
    public void aFrameThatEndsInsideTheHeaderOrTheBodyIsTruncated() throws Exception {
        for (byte[] stream : new byte[][]{{0, 0}, {0, 0, 0, 10, 1, 2, 3}}) {
            try {
                new CastFrameReader(new ByteArrayInputStream(stream)).read();
                fail();
            } catch (EOFException | CastProtocolException e) {
                // the stream ended inside a frame
            }
        }
    }

    @Test
    public void aBrokenMessageInsideAGoodFrameIsReportedAndTheNextFrameCanBeRead() throws Exception {
        byte[] bad = new byte[]{0x12, 9, 'a'};
        byte[] stream = concat(new byte[]{0, 0, 0, (byte) bad.length}, bad, CastMessageCodec.frame(CastMessageCodec.decode(hex(PING_HEX))));
        CastFrameReader reader = new CastFrameReader(new ByteArrayInputStream(stream));
        try {
            reader.read();
            fail();
        } catch (CastProtocolException e) {
            assertEquals(CastProtocolException.Kind.BAD_MESSAGE, e.getKind());
            assertTrue("the framing is not lost, the connection goes on", !e.endsConnection());
        }
        assertEquals(NS_HEARTBEAT, reader.read().namespace());
    }

    @Test
    public void aReaderDoesNotSwallowAnIoError() {
        java.io.InputStream broken = new java.io.InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("reset");
            }
        };
        try {
            new CastFrameReader(broken).read();
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("reset"));
        }
    }
}
