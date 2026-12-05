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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * The switch of Sendspin on the first page (like the one of the Snapcast client): offered while Sendspin is on in the settings; on while
 * the services of Sendspin are on (the setting that the switch is); the player and the listening server run only with it.
 */
public class SendspinPowerTest {

    private static SendspinSettings.BooleanSource source(final Map<String, Boolean> values) {
        return (key, defaultValue) -> values.containsKey(key) ? values.get(key) : defaultValue;
    }

    private static Map<String, Boolean> values(Object... pairs) {
        Map<String, Boolean> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], (Boolean) pairs[i + 1]);
        }
        return map;
    }

    @Test
    public void theSwitchIsOfferedOnlyWhileSendspinIsOn() {
        assertTrue("support is on by default", SendspinPower.offered(source(values())));
        assertFalse(SendspinPower.offered(source(values(SendspinSettings.KEY_ENABLED, false))));
        assertTrue(SendspinPower.offered(source(values(SendspinSettings.KEY_ENABLED, true))));
        assertFalse(SendspinPower.offered(null));
    }

    @Test
    public void searchingAndControllingAloneIsNotOn() {
        assertFalse(SendspinPower.isOn(source(values(SendspinSettings.KEY_ENABLED, true,
                SendspinSettings.KEY_PLAYER, true, SendspinSettings.KEY_ADVERTISE, true))));
    }

    @Test
    public void theSwitchIsTheSettingOfTheServices() {
        assertTrue(SendspinPower.isOn(source(values(SendspinSettings.KEY_ENABLED, true, SendspinSettings.KEY_SERVICES, true))));
        assertFalse(SendspinPower.isOn(source(values(SendspinSettings.KEY_ENABLED, true, SendspinSettings.KEY_SERVICES, false))));
        assertFalse("without the support nothing runs", SendspinPower.isOn(source(values(SendspinSettings.KEY_ENABLED, false, SendspinSettings.KEY_SERVICES, true))));
        assertFalse("the services are off by default", SendspinPower.isOn(source(values())));
        assertFalse(SendspinPower.isOn(null));
    }

    @Test
    public void theSwitchWritesOnlyTheSettingOfTheServices() {
        Map<String, Boolean> on = SendspinPower.changesFor(true);
        assertEquals(1, on.size());
        assertEquals(Boolean.TRUE, on.get(SendspinSettings.KEY_SERVICES));
        Map<String, Boolean> off = SendspinPower.changesFor(false);
        assertEquals(1, off.size());
        assertEquals(Boolean.FALSE, off.get(SendspinSettings.KEY_SERVICES));
    }
}
