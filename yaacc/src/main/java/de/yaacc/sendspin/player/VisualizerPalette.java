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

    /** The colours that a server sent with the colour role: the bars run from the primary colour (low bands) to the accent (high bands). */
    public static final class Theme {
        private final int[] primary;
        private final int[] accent;

        public Theme(int[] primary, int[] accent) {
            this.primary = primary.clone();
            this.accent = accent.clone();
        }

        /** @return the theme of two colours of three channels each, or null if one is missing or too short */
        public static Theme of(int[] primary, int[] accent) {
            if (primary == null || accent == null || primary.length < 3 || accent.length < 3) {
                return null;
            }
            return new Theme(primary, accent);
        }

        /** The colour at this position of the range, 0 (primary) to 1 (accent), as red, green and blue. */
        double[] at(double position) {
            double[] rgb = new double[3];
            for (int i = 0; i < 3; i++) {
                rgb[i] = primary[i] + (accent[i] - primary[i]) * position;
            }
            return rgb;
        }
    }

    /**
     * @param band  the index of the band, from the lowest (0)
     * @param bands the number of bands; a band beyond it is the last
     * @param level the level of the bar, 0 to 1 (outside is kept in)
     */
    public static int bar(int band, int bands, float level, ColorTuning tuning) {
        return bar(band, bands, level, tuning, null);
    }

    /** As above; with a theme the hue comes from the colours of the server, from its primary colour (low) to its accent (high). */
    public static int bar(int band, int bands, float level, ColorTuning tuning, Theme theme) {
        double position = bands > 1 ? Math.max(0, Math.min(1.0, band / (double) (bands - 1))) : 0.0;
        return colour(position, level, tuning, theme);
    }

    private static int colour(double position, float level, ColorTuning tuning, Theme theme) {
        double drop = tuning.swingGain() * (1.0 - clamp(level));
        double value = Math.max(0.0, 0.95 - 0.70 * drop);
        if (theme != null) {
            double[] base = hueAndSaturation(theme.at(position));
            double saturation = Math.max(0.0, Math.max(0.45, base[1]) - 0.3 * drop);
            return argb(ColorAnalyzer.hsv(base[0], saturation, value), tuning);
        }
        double hue = HUE_SPAN * Math.pow(position, HUE_CURVE);
        double saturation = Math.max(0.0, 0.9 - 0.4 * drop);
        return argb(ColorAnalyzer.hsv(hue, saturation, value), tuning);
    }

    /** @return the hue (0 to 360) and the saturation (0 to 1) of a colour of red, green and blue from 0 to 255 */
    private static double[] hueAndSaturation(double[] rgb) {
        double r = rgb[0] / 255.0;
        double g = rgb[1] / 255.0;
        double b = rgb[2] / 255.0;
        double max = Math.max(r, Math.max(g, b));
        double min = Math.min(r, Math.min(g, b));
        double delta = max - min;
        double hue;
        if (delta == 0) {
            hue = 0;
        } else if (max == r) {
            hue = 60 * (((g - b) / delta) % 6);
        } else if (max == g) {
            hue = 60 * ((b - r) / delta + 2);
        } else {
            hue = 60 * ((r - g) / delta + 4);
        }
        if (hue < 0) {
            hue += 360;
        }
        return new double[]{hue, max == 0 ? 0 : delta / max};
    }

    /**
     * Where the energy of the spectrum sits: the mean position of the bands weighted by their level, 0 (the lowest band) to 1 (the highest). The middle
     * for silence, for no bands and for one band at 0.
     */
    public static float centroid(int[] bins) {
        if (bins == null || bins.length == 0) {
            return 0.5f;
        }
        if (bins.length == 1) {
            return 0f;
        }
        double sum = 0;
        double weighted = 0;
        for (int i = 0; i < bins.length; i++) {
            double v = Math.max(0, bins[i]);
            sum += v;
            weighted += v * i / (bins.length - 1);
        }
        return sum <= 0 ? 0.5f : (float) (weighted / sum);
    }

    /** The colour of the whole screen in the style pulse: the hue of the place where the energy sits, the brightness of the loudness. */
    public static int pulse(float level, float centroid, ColorTuning tuning) {
        return pulse(level, centroid, tuning, null);
    }

    /** As above; with a theme the colour lies between the primary colour and the accent of the server, by the place where the energy sits. */
    public static int pulse(float level, float centroid, ColorTuning tuning, Theme theme) {
        return colour(Math.max(0.0, Math.min(1.0, centroid)), level, tuning, theme);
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
