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
package de.yaacc.sendspin;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The brightness of the colour screen: 5 to 100 percent, a damaged value is the default. */
public class SendspinColorBrightnessTest {

    @Test
    public void theDefaultIsFullBrightness() {
        assertEquals(100, SendspinSettings.colorBrightnessPercent((key, def) -> def));
        assertEquals(100, SendspinSettings.colorBrightnessPercent(null));
    }

    @Test
    public void aValueIsKeptInItsRange() {
        assertEquals(40, SendspinSettings.colorBrightnessPercent((key, def) -> 40));
        assertEquals(5, SendspinSettings.colorBrightnessPercent((key, def) -> 0));
        assertEquals(5, SendspinSettings.colorBrightnessPercent((key, def) -> -9));
        assertEquals(100, SendspinSettings.colorBrightnessPercent((key, def) -> 900));
    }

    @Test
    public void aDamagedValueIsTheDefault() {
        assertEquals(100, SendspinSettings.colorBrightnessPercent((key, def) -> {
            throw new ClassCastException("stored as a string");
        }));
    }
}
