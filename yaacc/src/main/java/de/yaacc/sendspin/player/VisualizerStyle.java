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

/**
 * The styles of the visualizer screen (task 11.17). The setting {@link #KEY} stores the name; a key of the remote control or a long press on the
 * screen goes to the next one. All of them are drawn from the same data (the bands of the spectrum, the loudness, the beats).
 */
public enum VisualizerStyle {
    /** Bars from the bottom, the low bands at the left, a cap that falls slowly over every bar. */
    BARS("bars"),
    /** The bars mirrored around the middle: the bass in the middle, the treble at both ends. */
    MIRROR("mirror"),
    /** The bars stand on a circle and point outwards; the circle breathes with the loudness. */
    CIRCLE("circle"),
    /** A spectrogram: time runs to the left, the low bands are at the bottom, the colour is the level. */
    WATERFALL("waterfall"),
    /** The whole screen in one colour that follows where the energy sits and how loud it is. */
    PULSE("pulse");

    public static final String KEY = "settings_sendspin_player_visualizer_style";
    public static final VisualizerStyle DEFAULT = BARS;

    private final String stored;

    VisualizerStyle(String stored) {
        this.stored = stored;
    }

    /** The value that the setting stores. */
    public String stored() {
        return stored;
    }

    /** @return the style of a stored value; the default for none or one that is not a style */
    public static VisualizerStyle fromStored(String value) {
        for (VisualizerStyle style : values()) {
            if (style.stored.equals(value)) {
                return style;
            }
        }
        return DEFAULT;
    }

    public VisualizerStyle next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public VisualizerStyle previous() {
        return values()[(ordinal() + values().length - 1) % values().length];
    }
}
