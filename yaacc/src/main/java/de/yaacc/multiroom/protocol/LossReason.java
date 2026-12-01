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

/** Why a connection was lost. */
public enum LossReason {
    /** The connection could not be opened. */
    CONNECT_FAILED,
    /** The network failed. */
    IO_ERROR,
    /** The server closed the connection. */
    SERVER_CLOSED,
    /** A timeout of the handshake, the idle limit, a read in the middle of a message, or a slow message. */
    TIMEOUT,
    /** The server sent something that is not the protocol (too large, malformed, too many strange frames). */
    PROTOCOL_ERROR,
    /** The server sent an Error message. */
    SERVER_ERROR,
    /** The server wants authorization; this client sends none. Permanent. */
    UNAUTHORIZED,
    /** The server uses a codec that is not on the allow-list. Permanent. */
    UNSUPPORTED_CODEC,
    /** The codec header has values the engine does not support (sample rate, bit depth, channels). Permanent. */
    UNSUPPORTED_FORMAT,
    /** A bug on our side. */
    INTERNAL,
    /** Connected and the header received, but no chunk for a long time: reconnecting once more is a probe (see Config). */
    NO_CHUNKS
}
