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

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * The protobuf wire format of {@link CastMessage}, written by hand (issue 372): no library, about the size the protocol needs. Fields: 1 protocol_version (varint,
 * always 0 = CASTV2_1_0), 2 source_id, 3 destination_id, 4 namespace (strings), 5 payload_type (varint: 0 string, 1 binary), 6 payload_utf8 (string), 7 payload_binary
 * (bytes). A frame on the wire is a 4 byte big-endian length and the message.
 *
 * <p>Decoding is strict about what breaks the format (a length beyond the message, a varint that does not end, text that is not UTF-8, a group, a known field with the
 * wrong wire type) and skips what it does not know (other field numbers of the wire types 0, 1, 2 and 5), as protobuf readers do. Nothing is allocated from a length
 * before it is checked against the bytes that are there.
 */
public final class CastMessageCodec {
    /**
     * The biggest frame that is read or written. Cast itself chunks big messages; the messages YAACC sends and the answers it reads are a few hundred bytes to a few
     * kilobytes. A device that announces more ends the connection.
     */
    public static final int MAX_FRAME = 64 * 1024;

    private static final int WT_VARINT = 0;
    private static final int WT_64 = 1;
    private static final int WT_LEN = 2;
    private static final int WT_32 = 5;

    private CastMessageCodec() {
    }

    /** The protobuf bytes of the message, without the frame length. */
    public static byte[] encode(CastMessage m) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 + (m.payloadUtf8() == null ? 0 : m.payloadUtf8().length()));
        writeVarintField(out, 1, 0);
        writeBytesField(out, 2, m.sourceId().getBytes(StandardCharsets.UTF_8));
        writeBytesField(out, 3, m.destinationId().getBytes(StandardCharsets.UTF_8));
        writeBytesField(out, 4, m.namespace().getBytes(StandardCharsets.UTF_8));
        writeVarintField(out, 5, m.payloadType());
        if (m.payloadType() == CastMessage.PAYLOAD_BINARY) {
            writeBytesField(out, 7, m.payloadBinary() == null ? new byte[0] : m.payloadBinary());
        } else {
            writeBytesField(out, 6, (m.payloadUtf8() == null ? "" : m.payloadUtf8()).getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    /** The bytes to write to the socket: the length (4 bytes, big endian) and the message. */
    public static byte[] frame(CastMessage m) throws CastProtocolException {
        byte[] body = encode(m);
        if (body.length > MAX_FRAME) {
            throw new CastProtocolException(CastProtocolException.Kind.TOO_LARGE, "a message of " + body.length + " bytes does not fit into a frame (" + MAX_FRAME + ")");
        }
        byte[] frame = new byte[4 + body.length];
        frame[0] = (byte) (body.length >>> 24);
        frame[1] = (byte) (body.length >>> 16);
        frame[2] = (byte) (body.length >>> 8);
        frame[3] = (byte) body.length;
        System.arraycopy(body, 0, frame, 4, body.length);
        return frame;
    }

    /** Reads one message; {@link CastProtocolException} of kind BAD_MESSAGE for anything that is not a well formed CastMessage. */
    public static CastMessage decode(byte[] body) throws CastProtocolException {
        Reader in = new Reader(body);
        String source = "";
        String destination = "";
        String namespace = "";
        int payloadType = CastMessage.PAYLOAD_STRING;
        String utf8 = null;
        byte[] binary = null;
        while (in.hasMore()) {
            long tag = in.varint();
            long number = tag >>> 3;
            int wireType = (int) (tag & 7);
            if (number == 0 || number > Integer.MAX_VALUE) {
                throw bad("field number " + number);
            }
            switch ((int) number) {
                case 1:
                    expect(wireType, WT_VARINT, 1);
                    in.varint();
                    break;
                case 2:
                    expect(wireType, WT_LEN, 2);
                    source = in.string();
                    break;
                case 3:
                    expect(wireType, WT_LEN, 3);
                    destination = in.string();
                    break;
                case 4:
                    expect(wireType, WT_LEN, 4);
                    namespace = in.string();
                    break;
                case 5:
                    expect(wireType, WT_VARINT, 5);
                    long type = in.varint();
                    if (type != CastMessage.PAYLOAD_STRING && type != CastMessage.PAYLOAD_BINARY) {
                        throw bad("payload_type " + type);
                    }
                    payloadType = (int) type;
                    break;
                case 6:
                    expect(wireType, WT_LEN, 6);
                    utf8 = in.string();
                    break;
                case 7:
                    expect(wireType, WT_LEN, 7);
                    binary = in.bytes();
                    break;
                default:
                    in.skip(wireType);
                    break;
            }
        }
        if (payloadType == CastMessage.PAYLOAD_BINARY) {
            return new CastMessage(source, destination, namespace, payloadType, null, binary == null ? new byte[0] : binary);
        }
        return new CastMessage(source, destination, namespace, payloadType, utf8 == null ? "" : utf8, null);
    }

    private static void expect(int wireType, int wanted, int field) throws CastProtocolException {
        if (wireType != wanted) {
            throw bad("field " + field + " has the wire type " + wireType);
        }
    }

    private static CastProtocolException bad(String why) {
        return new CastProtocolException(CastProtocolException.Kind.BAD_MESSAGE, "not a CastMessage: " + why);
    }

    private static void writeVarintField(ByteArrayOutputStream out, int field, long value) {
        writeVarint(out, (long) field << 3);
        writeVarint(out, value);
    }

    private static void writeBytesField(ByteArrayOutputStream out, int field, byte[] value) {
        writeVarint(out, ((long) field << 3) | WT_LEN);
        writeVarint(out, value.length);
        out.write(value, 0, value.length);
    }

    private static void writeVarint(ByteArrayOutputStream out, long value) {
        while ((value & ~0x7fL) != 0) {
            out.write((int) ((value & 0x7f) | 0x80));
            value >>>= 7;
        }
        out.write((int) value);
    }

    /** A cursor over the message bytes that never reads past the end. */
    private static final class Reader {
        private final byte[] data;
        private int at;

        Reader(byte[] data) {
            this.data = data;
        }

        boolean hasMore() {
            return at < data.length;
        }

        long varint() throws CastProtocolException {
            long result = 0;
            for (int shift = 0; shift < 70; shift += 7) {
                if (at >= data.length) {
                    throw bad("a number that is cut off");
                }
                int b = data[at++] & 0xff;
                result |= (long) (b & 0x7f) << shift;
                if ((b & 0x80) == 0) {
                    return result;
                }
            }
            throw bad("a number of more than ten bytes");
        }

        /** The length of a length delimited field, checked against what is left. */
        private int length() throws CastProtocolException {
            long n = varint();
            if (n < 0 || n > data.length - at) {
                throw bad("a length of " + n + " with " + (data.length - at) + " bytes left");
            }
            return (int) n;
        }

        byte[] bytes() throws CastProtocolException {
            int n = length();
            byte[] out = new byte[n];
            System.arraycopy(data, at, out, 0, n);
            at += n;
            return out;
        }

        String string() throws CastProtocolException {
            int n = length();
            try {
                CharBuffer chars = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(data, at, n));
                at += n;
                return chars.toString();
            } catch (CharacterCodingException e) {
                throw bad("text that is not UTF-8");
            }
        }

        void skip(int wireType) throws CastProtocolException {
            switch (wireType) {
                case WT_VARINT:
                    varint();
                    break;
                case WT_64:
                    skipFixed(8);
                    break;
                case WT_LEN:
                    int n = length();       // not "at += length()": at is read before length() moves it
                    at += n;
                    break;
                case WT_32:
                    skipFixed(4);
                    break;
                default:
                    throw bad("the wire type " + wireType);
            }
        }

        private void skipFixed(int n) throws CastProtocolException {
            if (data.length - at < n) {
                throw bad("a fixed size field that is cut off");
            }
            at += n;
        }
    }
}
