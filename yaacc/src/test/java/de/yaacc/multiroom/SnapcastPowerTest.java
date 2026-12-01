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
package de.yaacc.multiroom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/** The switch of the Snapcast services on the first page (issue #330): the rules, no Android. */
public class SnapcastPowerTest {

    private final Map<String, Boolean> stored = new HashMap<>();
    private final SnapcastSettings.BooleanSource preferences = (key, defaultValue) -> stored.containsKey(key) ? stored.get(key) : defaultValue;

    @Test
    public void theSwitchIsOfferedWhileTheSupportIsOn() {
        assertTrue("on by default", SnapcastPower.offered(preferences));
        stored.put(SnapcastSettings.KEY_SUPPORT, false);
        assertFalse(SnapcastPower.offered(preferences));
        assertFalse(SnapcastPower.offered(null));
    }

    @Test
    public void theSwitchIsTheServicesSetting() {
        assertFalse("off by default", SnapcastPower.isOn(preferences));
        stored.put(SnapcastSettings.KEY_SERVICES, true);
        assertTrue(SnapcastPower.isOn(preferences));
        stored.put(SnapcastSettings.KEY_SUPPORT, false);
        assertFalse("without the support the services are off", SnapcastPower.isOn(preferences));
    }

    @Test
    public void switchingWritesOnlyTheServicesSetting() {
        assertEquals(java.util.Collections.singletonMap(SnapcastSettings.KEY_SERVICES, true), SnapcastPower.changesFor(true));
        assertEquals(java.util.Collections.singletonMap(SnapcastSettings.KEY_SERVICES, false), SnapcastPower.changesFor(false));
    }
}
