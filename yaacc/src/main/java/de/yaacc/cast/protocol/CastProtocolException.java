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

/**
 * Something a device (or the code that builds a message) got wrong at the protocol level of Cast (issue 372). The {@link Kind} says which, so that the caller
 * decides: a broken frame ends the connection, a bad message is dropped and the connection goes on.
 */
public final class CastProtocolException extends IOException {
    /** What went wrong. */
    public enum Kind {
        /** The announced frame size is over the limit; the stream can not be trusted any more. */
        OVERSIZE,
        /** A frame of size 0; the stream can not be trusted any more. */
        EMPTY_FRAME,
        /** The stream ended inside a frame. */
        TRUNCATED,
        /** A message to send does not fit into a frame. */
        TOO_LARGE,
        /** The frame is whole but the protobuf message in it is broken, or a JSON payload is not what the protocol says. */
        BAD_MESSAGE
    }

    private final Kind kind;

    public CastProtocolException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public CastProtocolException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind getKind() {
        return kind;
    }

    /** True if the connection can not go on after this error (the framing is lost). */
    public boolean endsConnection() {
        return kind == Kind.OVERSIZE || kind == Kind.EMPTY_FRAME || kind == Kind.TRUNCATED;
    }
}
