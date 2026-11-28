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
package de.yaacc.audio;

/** An Opus encoder that makes no Opus: a packet is a marker byte and the PCM it was given (for the tests of the streams). */
public final class FakeOpusEncoder implements OpusPacketEncoder {

    public int encoded;
    public boolean closed;
    public boolean silent;

    @Override
    public byte[] encode(byte[] pcm) {
        encoded++;
        if (silent) {
            return null;
        }
        byte[] packet = new byte[pcm.length + 1];
        packet[0] = (byte) 0xfc;
        System.arraycopy(pcm, 0, packet, 1, pcm.length);
        return packet;
    }

    @Override
    public void close() {
        closed = true;
    }
}
