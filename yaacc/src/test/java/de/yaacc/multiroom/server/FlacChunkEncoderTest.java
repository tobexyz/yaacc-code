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
package de.yaacc.multiroom.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import de.yaacc.multiroom.protocol.Codec;
import de.yaacc.multiroom.protocol.CodecHeaderMessage;
import de.yaacc.multiroom.protocol.FlacFrameHeader;

import org.junit.Test;

/** The FLAC chunks of a stream (issue #330, group 5): the header and the frames are what the app's own FLAC client takes. */
public class FlacChunkEncoderTest {

    private static byte[] tone(int frames, int fromFrame) {
        byte[] pcm = new byte[frames * 4];
        for (int i = 0; i < frames; i++) {
            short v = (short) (9000 * Math.sin(2 * Math.PI * 440 * (fromFrame + i) / 48000.0));
            pcm[4 * i] = (byte) v;
            pcm[4 * i + 1] = (byte) (v >> 8);
            pcm[4 * i + 2] = (byte) v;
            pcm[4 * i + 3] = (byte) (v >> 8);
        }
        return pcm;
    }

    @Test
    public void theHeaderIsAFlacStreamHeaderOfTheStreamFormat() {
        CodecHeaderMessage h = new FlacChunkEncoder(48000).header();
        assertEquals(Codec.FLAC, h.getCodec());
        assertEquals(48000, h.getSampleRate());
        assertEquals(2, h.getChannels());
        assertEquals(16, h.getBitsPerSample());
    }

    @Test
    public void everyChunkIsOneCompleteFrameThatTheAppsClientReads() {
        FlacChunkEncoder encoder = new FlacChunkEncoder(48000);
        for (int n = 0; n < 5; n++) {
            byte[] payload = encoder.encode(tone(960, n * 960));
            FlacFrameHeader frame = FlacFrameHeader.parse(payload, 0, payload.length);
            assertTrue("frame " + n + " is valid: " + frame.getRefusal(), frame.isValid());
            assertEquals(960, frame.getBlockSize());
            assertEquals(2, frame.getChannels());
            assertEquals(16, frame.getBitsPerSample());
            assertTrue("a tone is smaller than half of the PCM: " + payload.length, payload.length < 960 * 4 / 2);
        }
    }

    @Test
    public void the441Chunk() {
        FlacChunkEncoder encoder = new FlacChunkEncoder(44100);
        byte[] payload = encoder.encode(tone(882, 0));
        assertEquals(882, FlacFrameHeader.parse(payload, 0, payload.length).getBlockSize());
    }
}
