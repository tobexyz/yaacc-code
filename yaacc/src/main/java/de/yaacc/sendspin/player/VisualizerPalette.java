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
package de.yaacc.sendspin.player;

import de.yaacc.sendspin.control.ColorAnalyzer;
import de.yaacc.sendspin.control.ColorTuning;

/**
 * The colours of the visualizer screen (task 11.17). The bars of the spectrum take a hue from their place on the frequency axis (the low bands warm, the
 * high ones cool; the hues bend towards red like those of the colour role, so warm colours are not rare), and the brightness and the saturation of a
 * bar follow its level as the palette of the colour role does: the louder, the brighter. The colour settings of the colour role tune it: the share of
 * red, green and blue that is added to every colour, and the swing, which says how strongly the level moves the brightness. Plain Java.
 */
public final class VisualizerPalette {

    /** The hues of the bands run from red (0) to this (blue to violet). */
    private static final double HUE_SPAN = 260.0;
    /** More than 1 bends the hues towards red: the middle of the range is yellow to green, not blue. */
    private static final double HUE_CURVE = 1.4;

    private VisualizerPalette() {
    }

    /**
     * @param band  the index of the band, from the lowest (0)
     * @param bands the number of bands; a band beyond it is the last
     * @param level the level of the bar, 0 to 1 (outside is kept in)
     */
    public static int bar(int band, int bands, float level, ColorTuning tuning) {
        double position = bands > 1 ? Math.max(0, Math.min(1.0, band / (double) (bands - 1))) : 0.0;
        double hue = HUE_SPAN * Math.pow(position, HUE_CURVE);
        double drop = tuning.swingGain() * (1.0 - clamp(level));
        double saturation = Math.max(0.0, 0.9 - 0.4 * drop);
        double value = Math.max(0.0, 0.95 - 0.70 * drop);
        return argb(ColorAnalyzer.hsv(hue, saturation, value), tuning);
    }

    /** The bar of the loudness: green when it is quiet, yellow, red when it is loud. */
    public static int loudness(float level, ColorTuning tuning) {
        return argb(ColorAnalyzer.hsv(120.0 * (1.0 - clamp(level)), 0.9, 0.95), tuning);
    }

    /** The colour that a peak (a beat) lightens the screen with: a warm white. */
    public static int flash(ColorTuning tuning) {
        return argb(ColorAnalyzer.hsv(50.0, 0.15, 1.0), tuning);
    }

    private static double clamp(float level) {
        return Math.max(0.0, Math.min(1.0, level));
    }

    private static int argb(int[] rgb, ColorTuning tuning) {
        int red = Math.min(255, rgb[0] + tuning.offset(0));
        int green = Math.min(255, rgb[1] + tuning.offset(1));
        int blue = Math.min(255, rgb[2] + tuning.offset(2));
        return 0xFF000000 | (red << 16) | (green << 8) | blue;
    }
}
