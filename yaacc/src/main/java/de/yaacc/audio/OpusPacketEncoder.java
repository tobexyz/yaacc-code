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

/** The Opus encoder of the platform behind the stream codecs of the Snapcast server and the Sendspin hub (a fake in tests). One instance is for one stream and one thread. */
public interface OpusPacketEncoder {

    /**
     * @param pcm one chunk: 960 frames of 16 bit stereo, little endian (20 ms at 48000 Hz)
     * @return the Opus packet for it, or null when the encoder gave none (the chunk is then left out)
     */
    byte[] encode(byte[] pcm);

    /** Frees the encoder. Safe to call twice. */
    void close();
}
