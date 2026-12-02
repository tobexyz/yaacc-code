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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class ColorTuningTest {

    @Test
    public void theDefaultIsNoOffsetAndTheOriginalSwing() {
        assertEquals(0, ColorTuning.DEFAULT.red);
        assertEquals(0, ColorTuning.DEFAULT.green);
        assertEquals(0, ColorTuning.DEFAULT.blue);
        assertEquals(70, ColorTuning.DEFAULT.swing);
        assertEquals(1.0, ColorTuning.DEFAULT.swingGain(), 1e-9);
    }

    @Test
    public void valuesAreKeptBetweenZeroAndOneHundred() {
        ColorTuning t = new ColorTuning(-5, 250, 40, 1000);

        assertEquals(0, t.red);
        assertEquals(100, t.green);
        assertEquals(40, t.blue);
        assertEquals(100, t.swing);
    }

    @Test
    public void anOffsetIsAShareOfTheFullChannel() {
        ColorTuning t = new ColorTuning(100, 50, 0, 70);

        assertEquals(255, t.offset(0));
        assertEquals(128, t.offset(1));
        assertEquals(0, t.offset(2));
    }

    @Test
    public void itIsReadFromThePreferences() {
        ColorTuning t = ColorTuning.from((key, def) -> {
            switch (key) {
                case ColorTuning.KEY_RED: return 10;
                case ColorTuning.KEY_GREEN: return 20;
                case ColorTuning.KEY_BLUE: return 30;
                case ColorTuning.KEY_SWING: return 90;
                default: return def;
            }
        });

        assertEquals(new ColorTuning(10, 20, 30, 90), t);
        assertEquals(ColorTuning.DEFAULT, ColorTuning.from((key, def) -> def));
    }

    @Test
    public void aMissingSourceOrADamagedValueIsTheDefault() {
        assertSame(ColorTuning.DEFAULT, ColorTuning.from(null));
        assertSame(ColorTuning.DEFAULT, ColorTuning.from((key, def) -> {
            throw new ClassCastException("not an int");
        }));
    }
}
