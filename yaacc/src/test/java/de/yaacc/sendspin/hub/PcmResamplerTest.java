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
package de.yaacc.sendspin.hub;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;

/** The resampler of the audio of a source (16 bit stereo, little endian): linear interpolation, with the state carried from one chunk to the next. */
public class PcmResamplerTest {

    private static byte[] stereo(int frames, double hz, int rate) {
        byte[] pcm = new byte[frames * 4];
        for (int i = 0; i < frames; i++) {
            short s = (short) (Math.sin(2 * Math.PI * hz * i / rate) * 12000);
            pcm[4 * i] = (byte) s;
            pcm[4 * i + 1] = (byte) (s >> 8);
            pcm[4 * i + 2] = (byte) (-s);
            pcm[4 * i + 3] = (byte) ((-s) >> 8);
        }
        return pcm;
    }

    private static byte[] all(PcmResampler resampler, byte[] pcm, int piece) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int at = 0; at < pcm.length; at += piece) {
            int length = Math.min(piece, pcm.length - at);
            byte[] part = resampler.process(pcm, at, length);
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    @Test
    public void theSameRateGivesTheSameAudio() {
        byte[] in = stereo(960, 440, 48000);
        assertArrayEquals(in, new PcmResampler(48000, 48000).process(in, 0, in.length));
    }

    @Test
    public void theLengthFollowsTheRatio() {
        byte[] in = stereo(48000, 440, 48000);
        byte[] out = all(new PcmResampler(48000, 44100), in, 3840);
        assertEquals(44100.0, out.length / 4.0, 3.0);
        byte[] up = all(new PcmResampler(44100, 48000), stereo(44100, 440, 44100), 3528);
        assertEquals(48000.0, up.length / 4.0, 3.0);
    }

    @Test
    public void thePiecesGiveTheSameAudioAsTheWhole() {
        byte[] in = stereo(9600, 1000, 48000);
        byte[] whole = new PcmResampler(48000, 44100).process(in, 0, in.length);
        byte[] pieces = all(new PcmResampler(48000, 44100), in, 3840);
        assertArrayEquals(whole, pieces);
    }

    @Test
    public void aToneKeepsItsLoudnessAndItsChannels() {
        byte[] out = all(new PcmResampler(48000, 44100), stereo(48000, 440, 48000), 3840);
        int peak = 0;
        for (int i = 0; i + 3 < out.length; i += 4) {
            short left = (short) ((out[i] & 0xFF) | (out[i + 1] << 8));
            short right = (short) ((out[i + 2] & 0xFF) | (out[i + 3] << 8));
            peak = Math.max(peak, Math.abs(left));
            assertTrue("the right channel stays the opposite of the left", Math.abs(left + right) <= 2);
        }
        assertTrue("peak " + peak, peak > 11500 && peak <= 12000);
    }

    @Test
    public void halfAFrameIsKeptForTheNextCall() {
        PcmResampler resampler = new PcmResampler(48000, 44100);
        byte[] in = stereo(100, 440, 48000);
        byte[] first = resampler.process(in, 0, 6); // a frame and a half
        byte[] second = resampler.process(in, 6, in.length - 6);
        byte[] whole = new PcmResampler(48000, 44100).process(in, 0, in.length);
        assertEquals(whole.length, first.length + second.length);
    }
}
