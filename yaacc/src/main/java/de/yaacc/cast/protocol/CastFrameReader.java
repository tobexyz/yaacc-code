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

import java.io.IOException;
import java.io.InputStream;

/**
 * Reads the frames of a Cast connection one by one (issue 372): 4 bytes length (big endian), then that many bytes of {@link CastMessage}. The length is checked
 * before anything is allocated or read: 0 and over {@link CastMessageCodec#MAX_FRAME} end the connection. Not thread safe; one reader thread owns it.
 */
public final class CastFrameReader {
    private final InputStream in;

    public CastFrameReader(InputStream in) {
        this.in = in;
    }

    /**
     * The next message, or null when the stream ended cleanly between two frames.
     *
     * @throws CastProtocolException OVERSIZE / EMPTY_FRAME / TRUNCATED (the connection is lost, see {@link CastProtocolException#endsConnection()}), or BAD_MESSAGE for
     *                               a frame whose content is broken (the next frame can still be read)
     * @throws IOException           the socket failed
     */
    public CastMessage read() throws IOException {
        byte[] header = new byte[4];
        int got = readFully(header, 0, 4);
        if (got == 0) {
            return null;
        }
        if (got < 4) {
            throw new CastProtocolException(CastProtocolException.Kind.TRUNCATED, "the stream ended inside a frame header");
        }
        long length = ((long) (header[0] & 0xff) << 24) | ((header[1] & 0xff) << 16) | ((header[2] & 0xff) << 8) | (header[3] & 0xff);
        if (length == 0) {
            throw new CastProtocolException(CastProtocolException.Kind.EMPTY_FRAME, "a frame of size 0");
        }
        if (length > CastMessageCodec.MAX_FRAME) {
            throw new CastProtocolException(CastProtocolException.Kind.OVERSIZE, "a frame of " + length + " bytes (limit " + CastMessageCodec.MAX_FRAME + ")");
        }
        byte[] body = new byte[(int) length];
        if (readFully(body, 0, body.length) < body.length) {
            throw new CastProtocolException(CastProtocolException.Kind.TRUNCATED, "the stream ended inside a frame of " + length + " bytes");
        }
        return CastMessageCodec.decode(body);
    }

    /** Reads until n bytes are there or the stream ends; returns how many bytes it got. */
    private int readFully(byte[] buffer, int offset, int n) throws IOException {
        int total = 0;
        while (total < n) {
            int r = in.read(buffer, offset + total, n - total);
            if (r < 0) {
                break;
            }
            total += r;
        }
        return total;
    }
}
