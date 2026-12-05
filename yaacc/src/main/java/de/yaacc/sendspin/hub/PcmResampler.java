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

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * Converts 16 bit stereo PCM (little endian) from one sample rate to another by linear interpolation, for the audio of a source that
 * has another rate than the group it is played in. The position is kept as an exact fraction (in 1/{@code dst} of an input frame), so that
 * the result does not depend on how the audio is cut into pieces; the last frame and a half frame of a piece are kept for the next. The
 * quality is that of a simple resampler (no filter against aliasing), which is enough for 44100 and 48000 Hz. Not thread safe.
 */
public final class PcmResampler {

    private final int src;
    private final int dst;
    private final boolean identity;
    /** The position of the next output frame in the frames of the next call, in units of 1/dst frame (the carried frame is frame 0). */
    private long position;
    private int carryLeft;
    private int carryRight;
    private boolean haveCarry;
    private final byte[] partial = new byte[4];
    private int partialLength;

    public PcmResampler(int sourceRate, int targetRate) {
        if (sourceRate < 1 || targetRate < 1) {
            throw new IllegalArgumentException("rate");
        }
        this.src = sourceRate;
        this.dst = targetRate;
        this.identity = sourceRate == targetRate;
    }

    /** @return the converted audio of this piece (whole frames); a half frame at the end is kept for the next call */
    public byte[] process(byte[] in, int offset, int length) {
        if (identity) {
            return Arrays.copyOfRange(in, offset, offset + length);
        }
        // the frames of this call: the kept half frame first, then the new bytes
        int total = partialLength + length;
        int frames = total / 4;
        int carry = haveCarry ? 1 : 0;
        int[] left = new int[carry + frames];
        int[] right = new int[carry + frames];
        if (haveCarry) {
            left[0] = carryLeft;
            right[0] = carryRight;
        }
        for (int i = 0; i < frames; i++) {
            int b0 = byteAt(in, offset, i * 4);
            int b1 = byteAt(in, offset, i * 4 + 1);
            int b2 = byteAt(in, offset, i * 4 + 2);
            int b3 = byteAt(in, offset, i * 4 + 3);
            left[carry + i] = (short) ((b0 & 0xFF) | (b1 << 8));
            right[carry + i] = (short) ((b2 & 0xFF) | (b3 << 8));
        }
        int remainder = total - frames * 4;
        byte[] keep = new byte[remainder];
        for (int i = 0; i < remainder; i++) {
            keep[i] = (byte) byteAt(in, offset, frames * 4 + i);
        }
        System.arraycopy(keep, 0, partial, 0, remainder);
        partialLength = remainder;
        int count = left.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(16, (int) ((long) frames * dst / src * 4 + 8)));
        while (count > 0) {
            long index = position / dst;
            if (index + 1 >= count) {
                break;
            }
            int a = (int) index;
            int fraction = (int) (position % dst);
            int l = (int) (((long) left[a] * (dst - fraction) + (long) left[a + 1] * fraction) / dst);
            int r = (int) (((long) right[a] * (dst - fraction) + (long) right[a + 1] * fraction) / dst);
            out.write(l);
            out.write(l >> 8);
            out.write(r);
            out.write(r >> 8);
            position += src;
        }
        if (count > 0) {
            carryLeft = left[count - 1];
            carryRight = right[count - 1];
            haveCarry = true;
            position -= (long) (count - 1) * dst;
        }
        return out.toByteArray();
    }

    /** The byte at {@code at} of the kept half frame followed by the new bytes. */
    private int byteAt(byte[] in, int offset, int at) {
        return at < partialLength ? partial[at] : in[offset + at - partialLength];
    }
}
