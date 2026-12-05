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
package de.yaacc.snapcast.protocol;

import de.yaacc.multiroom.codec.Codec;
import de.yaacc.multiroom.codec.CodecHeader;
import de.yaacc.multiroom.codec.StreamFormatException;
import de.yaacc.multiroom.codec.StreamLimits;
import de.yaacc.snapcast.control.SnapcastDisplayText;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * The Snapcast message with the codec and the header that initialises its decoder: a {@link CodecHeader} with its wire format. Only the
 * codecs of the allow-list ({@link Codec}) exist, and the header is validated when the message is made.
 */
public final class CodecHeaderMessage extends CodecHeader implements SnapcastBinaryMessage {

    private CodecHeaderMessage(CodecHeader header) {
        super(header);
    }

    /**
     * @throws IllegalArgumentException when the header is not a valid header of that codec
     */
    public static CodecHeaderMessage of(Codec codec, byte[] header) {
        return new CodecHeaderMessage(CodecHeader.of(codec, header));
    }

    @Override
    public MessageType type() {
        return MessageType.CODEC_HEADER;
    }

    byte[] encodeBody() {
        byte[] name = getCodec().wireName().getBytes(StandardCharsets.US_ASCII);
        byte[] payload = getPayload();
        return ByteBuffer.allocate(8 + name.length + payload.length).order(ByteOrder.LITTLE_ENDIAN).putInt(name.length)
                .put(name).putInt(payload.length).put(payload).array();
    }

    static CodecHeaderMessage decode(ByteReader reader) throws StreamFormatException {
        byte[] name = reader.lengthPrefixed();
        Codec codec = name.length > StreamLimits.MAX_CODEC_NAME_BYTES ? null
                : Codec.fromName(new String(name, StandardCharsets.UTF_8));
        if (codec == null) {
            // the name is the server's text: cleaned and cut, and it only ends up in the message of this error
            throw new StreamFormatException(StreamFormatException.Kind.UNSUPPORTED_CODEC, "codec not supported: "
                    + SnapcastDisplayText.of(new String(name, 0, Math.min(name.length, StreamLimits.MAX_CODEC_NAME_BYTES),
                    StandardCharsets.UTF_8), StreamLimits.MAX_CODEC_NAME_BYTES));
        }
        return new CodecHeaderMessage(CodecHeader.parse(codec, reader.lengthPrefixed()));
    }
}
