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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * The three levels of Sendspin (owner, 2026-11-30): searching and controlling need only the support switch; the player and the listening
 * server need the support switch, the switch of the services <b>and</b> their own setting.
 */
public class SendspinServicesTest {

    private static SendspinSettings.BooleanSource of(boolean support, boolean services, boolean player, boolean server) {
        final Map<String, Boolean> values = new HashMap<>();
        values.put(SendspinSettings.KEY_ENABLED, support);
        values.put(SendspinSettings.KEY_SERVICES, services);
        values.put(SendspinSettings.KEY_PLAYER, player);
        values.put(SendspinSettings.KEY_ADVERTISE, server);
        return (key, defaultValue) -> values.containsKey(key) ? values.get(key) : defaultValue;
    }

    @Test
    public void theServicesNeedTheSupportAndTheirSwitch() {
        assertTrue(SendspinSettings.isServicesEnabled(of(true, true, false, false)));
        assertFalse(SendspinSettings.isServicesEnabled(of(true, false, true, true)));
        assertFalse(SendspinSettings.isServicesEnabled(of(false, true, true, true)));
        assertFalse(SendspinSettings.isServicesEnabled(null));
    }

    @Test
    public void thePlayerNeedsSupportServicesAndItsOwnSetting() {
        assertTrue(SendspinSettings.isPlayerEnabled(of(true, true, true, false)));
        assertFalse("services off", SendspinSettings.isPlayerEnabled(of(true, false, true, false)));
        assertFalse("support off", SendspinSettings.isPlayerEnabled(of(false, true, true, false)));
        assertFalse("its own setting off", SendspinSettings.isPlayerEnabled(of(true, true, false, true)));
        assertFalse(SendspinSettings.isPlayerEnabled(null));
    }

    @Test
    public void theServerNeedsSupportServicesAndItsOwnSetting() {
        assertTrue(SendspinSettings.isAdvertiseEnabled(of(true, true, false, true)));
        assertFalse("services off", SendspinSettings.isAdvertiseEnabled(of(true, false, false, true)));
        assertFalse("support off", SendspinSettings.isAdvertiseEnabled(of(false, true, false, true)));
        assertFalse("its own setting off", SendspinSettings.isAdvertiseEnabled(of(true, true, true, false)));
        assertFalse(SendspinSettings.isAdvertiseEnabled(null));
    }

    @Test
    public void searchingNeedsOnlyTheSupport() {
        assertTrue(SendspinSettings.isDiscoveryEnabled(of(true, false, false, false)));
        assertFalse(SendspinSettings.isDiscoveryEnabled(of(false, true, true, true)));
    }

    @Test
    public void aChangeOfAnyOfTheThreeSwitchesRestartsWhatDependsOnThem() {
        for (String key : new String[]{SendspinSettings.KEY_ENABLED, SendspinSettings.KEY_SERVICES, SendspinSettings.KEY_PLAYER}) {
            assertTrue(key, SendspinSettings.isPlayerRelevantKey(key));
        }
        for (String key : new String[]{SendspinSettings.KEY_ENABLED, SendspinSettings.KEY_SERVICES, SendspinSettings.KEY_ADVERTISE}) {
            assertTrue(key, SendspinSettings.isAdvertiseRelevantKey(key));
        }
        assertFalse(SendspinSettings.isPlayerRelevantKey(SendspinSettings.KEY_ADVERTISE));
        assertFalse(SendspinSettings.isAdvertiseRelevantKey(SendspinSettings.KEY_PLAYER));
    }

    @Test
    public void theAnnouncementNeedsTheServerAndItsOwnSwitchWhichIsOnByDefault() {
        // owner, 2026-11-30: "Sendspin server sends advertisements" is a setting of its own under the server
        assertTrue(SendspinSettings.ANNOUNCE_DEFAULT);
        assertTrue("the server runs and nothing was switched off", SendspinSettings.isAnnounceEnabled(of(true, true, false, true)));
        assertFalse("the server is off", SendspinSettings.isAnnounceEnabled(of(true, true, false, false)));
        assertFalse("the services are off", SendspinSettings.isAnnounceEnabled(of(true, false, false, true)));
        assertFalse("support is off", SendspinSettings.isAnnounceEnabled(of(false, true, false, true)));
        assertFalse(SendspinSettings.isAnnounceEnabled(null));
        final Map<String, Boolean> values = new HashMap<>();
        values.put(SendspinSettings.KEY_ENABLED, true);
        values.put(SendspinSettings.KEY_SERVICES, true);
        values.put(SendspinSettings.KEY_ADVERTISE, true);
        values.put(SendspinSettings.KEY_ANNOUNCE, false);
        assertFalse("its own switch is off", SendspinSettings.isAnnounceEnabled((key, def) -> values.containsKey(key) ? values.get(key) : def));
    }

    @Test
    public void aChangeOfTheAnnouncementSwitchIsRelevantToTheAnnouncement() {
        for (String key : new String[]{SendspinSettings.KEY_ENABLED, SendspinSettings.KEY_SERVICES, SendspinSettings.KEY_ADVERTISE,
                SendspinSettings.KEY_ANNOUNCE}) {
            assertTrue(key, SendspinSettings.isAnnounceRelevantKey(key));
        }
        assertFalse(SendspinSettings.isAnnounceRelevantKey(SendspinSettings.KEY_PLAYER));
        assertFalse("the listener itself does not follow the announcement switch", SendspinSettings.isAdvertiseRelevantKey(SendspinSettings.KEY_ANNOUNCE));
    }
}
