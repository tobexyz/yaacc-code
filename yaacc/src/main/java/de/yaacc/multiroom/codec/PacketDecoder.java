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

/** Decodes one packet at a time: the part of a platform decoder that {@link OggFrameDecoder} needs (replaced by a fake in tests). */
interface PacketDecoder {

    /** @return whole frames of 16 bit interleaved PCM (little endian); empty when the decoder holds the packet back */
    byte[] decodePacket(byte[] packet) throws DecoderException;

    /** Forgets partial state: the next packet starts a fresh stream. */
    void reset();

    /** Frees the decoder. Safe to call twice. */
    void close();
}
