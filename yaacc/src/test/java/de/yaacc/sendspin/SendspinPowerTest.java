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
 * this phone is a player and/or a server that listens; switching it on makes the phone a player, switching it off ends both.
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
        assertFalse(SendspinPower.offered(source(values())));
        assertFalse(SendspinPower.offered(source(values(SendspinSettings.KEY_ENABLED, false))));
        assertTrue(SendspinPower.offered(source(values(SendspinSettings.KEY_ENABLED, true))));
        assertFalse(SendspinPower.offered(null));
    }

    @Test
    public void searchingForPlayersAndServersAloneIsNotOn() {
        assertFalse(SendspinPower.isOn(source(values(SendspinSettings.KEY_ENABLED, true, SendspinSettings.KEY_DISCOVERY, true,
                SendspinSettings.KEY_CONTROLLER_ENABLED, true, SendspinSettings.KEY_SERVER_DISCOVERY, true))));
    }

    @Test
    public void thePlayerOrTheListeningServerIsOn() {
        assertTrue(SendspinPower.isOn(source(values(SendspinSettings.KEY_ENABLED, true, SendspinSettings.KEY_PLAYER, true))));
        assertTrue(SendspinPower.isOn(source(values(SendspinSettings.KEY_ENABLED, true, SendspinSettings.KEY_ADVERTISE, true))));
        assertTrue(SendspinPower.isOn(source(values(SendspinSettings.KEY_ENABLED, true, SendspinSettings.KEY_PLAYER, true,
                SendspinSettings.KEY_ADVERTISE, true))));
        assertFalse(SendspinPower.isOn(null));
    }

    @Test
    public void switchingOnMakesThePhoneAPlayerAndTouchesNothingElse() {
        Map<String, Boolean> changes = SendspinPower.changesFor(true);
        assertEquals(1, changes.size());
        assertEquals(Boolean.TRUE, changes.get(SendspinSettings.KEY_PLAYER));
    }

    @Test
    public void switchingOffEndsThePlayerAndTheListeningServer() {
        Map<String, Boolean> changes = SendspinPower.changesFor(false);
        assertEquals(2, changes.size());
        assertEquals(Boolean.FALSE, changes.get(SendspinSettings.KEY_PLAYER));
        assertEquals(Boolean.FALSE, changes.get(SendspinSettings.KEY_ADVERTISE));
    }
}
