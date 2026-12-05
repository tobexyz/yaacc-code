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
package de.yaacc.sendspin.control;

/**
 * What the owner of a Sendspin server (this phone) can say about the colours that follow the music (the colour role): how much of each
 * base colour is added to every colour of the palette, and how strongly the loudness moves the brightness. The values are percentages;
 * the default (no offset, a swing of {@value #DEFAULT_SWING}) is the palette as it was before the settings existed.
 *
 * <p>Immutable and pure; a damaged value is kept inside its range.
 */
public final class ColorTuning {

    public static final String KEY_RED = "settings_sendspin_color_red";
    public static final String KEY_GREEN = "settings_sendspin_color_green";
    public static final String KEY_BLUE = "settings_sendspin_color_blue";
    public static final String KEY_SWING = "settings_sendspin_color_swing";

    public static final int DEFAULT_OFFSET = 0;
    /** How far the loudness moves the brightness: 70 is the palette of the first version (primary colour from 25 % to 95 %). */
    public static final int DEFAULT_SWING = 70;
    public static final int MAX = 100;

    public static final ColorTuning DEFAULT = new ColorTuning(DEFAULT_OFFSET, DEFAULT_OFFSET, DEFAULT_OFFSET, DEFAULT_SWING);

    /** Reads an integer preference. */
    public interface IntSource {
        int getInt(String key, int defaultValue);
    }

    /** The share of the full channel (0 to 100 percent of 255) that is added to red, green and blue of every colour. */
    public final int red;
    public final int green;
    public final int blue;
    /** 0: the brightness does not follow the loudness; 70: as the first version; 100: from nearly black (quiet) to full (loud). */
    public final int swing;

    public ColorTuning(int red, int green, int blue, int swing) {
        this.red = clamp(red);
        this.green = clamp(green);
        this.blue = clamp(blue);
        this.swing = clamp(swing);
    }

    private static int clamp(int percent) {
        return Math.max(0, Math.min(MAX, percent));
    }

    /** @return the tuning stored in the preferences; the default for a missing source or a damaged value */
    public static ColorTuning from(IntSource source) {
        if (source == null) {
            return DEFAULT;
        }
        try {
            return new ColorTuning(source.getInt(KEY_RED, DEFAULT_OFFSET), source.getInt(KEY_GREEN, DEFAULT_OFFSET),
                    source.getInt(KEY_BLUE, DEFAULT_OFFSET), source.getInt(KEY_SWING, DEFAULT_SWING));
        } catch (RuntimeException damaged) {
            return DEFAULT;
        }
    }

    /** The offset of a channel (0 red, 1 green, 2 blue) as a value of 0 to 255. */
    public int offset(int channel) {
        int percent = channel == 0 ? red : channel == 1 ? green : blue;
        return (int) Math.round(percent * 255 / 100.0);
    }

    /** The factor that the loudness effect of the first version is multiplied with (1 for the default swing). */
    public double swingGain() {
        return swing / (double) DEFAULT_SWING;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof ColorTuning)) {
            return false;
        }
        ColorTuning t = (ColorTuning) other;
        return red == t.red && green == t.green && blue == t.blue && swing == t.swing;
    }

    @Override
    public int hashCode() {
        return ((red * 31 + green) * 31 + blue) * 31 + swing;
    }
}
