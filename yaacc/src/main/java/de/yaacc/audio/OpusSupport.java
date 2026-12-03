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

/** What the platform offers for Opus (no Android classes: testable on the JVM). */
public final class OpusSupport {

    private static final int FIRST_API_WITH_ENCODER = 29;
    /** The one format of the Opus streams of this app: 48000 Hz, 16 bit, stereo, chunks of 20 ms. */
    public static final int RATE = 48000;
    public static final int CHANNELS = 2;
    public static final int CHUNK_FRAMES = 960;
    public static final int CHUNK_BYTES = CHUNK_FRAMES * CHANNELS * 2;

    private OpusSupport() {
    }

    /** True when the platform of this API level has an Opus encoder (the device may still lack it: the factory says). */
    @androidx.annotation.ChecksSdkIntAtLeast(api = 29, parameter = 0)
    public static boolean platformHasEncoder(int sdkInt) {
        return sdkInt >= FIRST_API_WITH_ENCODER;
    }
}
