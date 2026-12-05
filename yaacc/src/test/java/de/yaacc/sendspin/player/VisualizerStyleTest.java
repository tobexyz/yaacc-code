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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/** The styles of the visualizer screen: their stored names, the default and the cycle that a key or a long press goes through. Plain JVM. */
public class VisualizerStyleTest {

    @Test
    public void theStoredNamesAreKnownAndDifferent() {
        Set<String> names = new HashSet<>();
        for (VisualizerStyle style : VisualizerStyle.values()) {
            assertEquals(style, VisualizerStyle.fromStored(style.stored()));
            names.add(style.stored());
        }
        assertEquals(VisualizerStyle.values().length, names.size());
    }

    @Test
    public void theDefaultIsTheBarsAndADamagedValueIsTheDefault() {
        assertEquals(VisualizerStyle.BARS, VisualizerStyle.DEFAULT);
        assertEquals(VisualizerStyle.DEFAULT, VisualizerStyle.fromStored(null));
        assertEquals(VisualizerStyle.DEFAULT, VisualizerStyle.fromStored(""));
        assertEquals(VisualizerStyle.DEFAULT, VisualizerStyle.fromStored("disco"));
        assertEquals(VisualizerStyle.DEFAULT, VisualizerStyle.fromStored("BARS")); // the stored form is lower case
    }

    @Test
    public void theCycleVisitsEveryStyleAndComesBack() {
        VisualizerStyle style = VisualizerStyle.DEFAULT;
        Set<VisualizerStyle> seen = new HashSet<>();
        for (int i = 0; i < VisualizerStyle.values().length; i++) {
            seen.add(style);
            style = style.next();
        }
        assertEquals(VisualizerStyle.DEFAULT, style);
        assertEquals(VisualizerStyle.values().length, seen.size());
    }

    @Test
    public void previousUndoesNext() {
        for (VisualizerStyle style : VisualizerStyle.values()) {
            assertEquals(style, style.next().previous());
            assertNotEquals(style, style.next());
        }
    }

    @Test
    public void theSettingIsAKeyOfTheSendspinSettings() {
        assertEquals("settings_sendspin_player_visualizer_style", VisualizerStyle.KEY);
    }
}
