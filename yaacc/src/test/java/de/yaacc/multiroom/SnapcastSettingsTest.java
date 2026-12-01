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

/**
 * The structure of the Snapcast settings (issue #330, the owner's decision of 2026-12-01), the same as the one of Sendspin: the support
 * switch, the services switch, and the server and the client below it. The rules, the defaults, and the move of an install that has the
 * older switches. Plain JVM.
 */
public class SnapcastSettingsTest {

    private final Map<String, Boolean> stored = new HashMap<>();
    private final SnapcastSettings.BooleanSource preferences = (key, defaultValue) -> stored.containsKey(key) ? stored.get(key) : defaultValue;

    private void set(String key, boolean value) {
        stored.put(key, value);
    }

    // ---- the support switch: it is on by default (the owner's decisions of 2026-11-14 and 2026-11-16 stand)

    @Test
    public void theKeysAreTheNamesOfTheResourcesOfTheScreen() {
        assertEquals("settings_snapcast_enabled", SnapcastSettings.KEY_SUPPORT);
        assertEquals("settings_snapcast_services", SnapcastSettings.KEY_SERVICES);
        assertEquals("settings_snapcast_server", de.yaacc.multiroom.server.SnapcastServerSettings.KEY_ENABLED);
        assertEquals("settings_snapcast_client", de.yaacc.multiroom.client.SnapcastClient.KEY_ENABLED);
    }

    @Test
    public void supportIsOnByDefaultAndAStoredChoiceIsKept() {
        assertTrue(SnapcastSettings.SUPPORT_DEFAULT);
        assertTrue("never set: on", SnapcastSettings.isSupportEnabled(preferences));
        set(SnapcastSettings.KEY_SUPPORT, false);
        assertFalse(SnapcastSettings.isSupportEnabled(preferences));
        set(SnapcastSettings.KEY_SUPPORT, true);
        assertTrue(SnapcastSettings.isSupportEnabled(preferences));
    }

    @Test
    public void searchingFollowsTheSupportSwitchAndNothingElse() {
        assertTrue(SnapcastSettings.isSearchEnabled(preferences));
        set(SnapcastSettings.KEY_SUPPORT, false);
        set(SnapcastSettings.KEY_SERVICES, true);
        assertFalse(SnapcastSettings.isSearchEnabled(preferences));
        assertTrue(SnapcastSettings.isSearchKey(SnapcastSettings.KEY_SUPPORT));
        assertFalse(SnapcastSettings.isSearchKey(SnapcastSettings.KEY_SERVICES));
        assertFalse(SnapcastSettings.isSearchKey(null));
    }

    @Test
    public void aDamagedOrMissingSourceCountsAsOffEverywhere() {
        SnapcastSettings.BooleanSource damaged = (key, defaultValue) -> {
            throw new ClassCastException("not a boolean");
        };
        for (SnapcastSettings.BooleanSource source : new SnapcastSettings.BooleanSource[]{null, damaged}) {
            assertFalse(SnapcastSettings.isSupportEnabled(source));
            assertFalse(SnapcastSettings.isSearchEnabled(source));
            assertFalse(SnapcastSettings.isServicesOn(source));
            assertFalse(SnapcastSettings.serverRuns(source));
            assertFalse(SnapcastSettings.clientAllowed(source));
        }
    }

    // ---- the rules: support and services and the switch of the service

    @Test
    public void everythingIsOffByDefaultExceptTheSupport() {
        assertFalse(SnapcastSettings.SERVICES_DEFAULT);
        assertFalse(SnapcastSettings.isServicesOn(preferences));
        assertFalse(SnapcastSettings.serverRuns(preferences));
        assertFalse(SnapcastSettings.clientAllowed(preferences));
    }

    @Test
    public void theServerRunsOnlyWithSupportAndServicesAndItsOwnSwitch() {
        for (int bits = 0; bits < 8; bits++) {
            stored.clear();
            set(SnapcastSettings.KEY_SUPPORT, (bits & 1) != 0);
            set(SnapcastSettings.KEY_SERVICES, (bits & 2) != 0);
            set(de.yaacc.multiroom.server.SnapcastServerSettings.KEY_ENABLED, (bits & 4) != 0);
            assertEquals("bits " + bits, bits == 7, SnapcastSettings.serverRuns(preferences));
        }
    }

    @Test
    public void theClientIsAllowedOnlyWithSupportAndServicesAndItsOwnSwitch() {
        for (int bits = 0; bits < 8; bits++) {
            stored.clear();
            set(SnapcastSettings.KEY_SUPPORT, (bits & 1) != 0);
            set(SnapcastSettings.KEY_SERVICES, (bits & 2) != 0);
            set(de.yaacc.multiroom.client.SnapcastClient.KEY_ENABLED, (bits & 4) != 0);
            assertEquals("bits " + bits, bits == 7, SnapcastSettings.clientAllowed(preferences));
        }
    }

    @Test
    public void theServicesAreOnOnlyWithTheSupport() {
        set(SnapcastSettings.KEY_SERVICES, true);
        assertTrue(SnapcastSettings.isServicesOn(preferences));
        set(SnapcastSettings.KEY_SUPPORT, false);
        assertFalse("the support switch is the one switch off", SnapcastSettings.isServicesOn(preferences));
    }

    @Test
    public void theServerAndTheClientAreIndependentOfEachOther() {
        set(SnapcastSettings.KEY_SERVICES, true);
        set(de.yaacc.multiroom.server.SnapcastServerSettings.KEY_ENABLED, true);
        assertTrue(SnapcastSettings.serverRuns(preferences));
        assertFalse(SnapcastSettings.clientAllowed(preferences));
        set(de.yaacc.multiroom.server.SnapcastServerSettings.KEY_ENABLED, false);
        set(de.yaacc.multiroom.client.SnapcastClient.KEY_ENABLED, true);
        assertFalse(SnapcastSettings.serverRuns(preferences));
        assertTrue(SnapcastSettings.clientAllowed(preferences));
    }

    @Test
    public void aChangeOfOneOfTheFourSwitchesIsAChangeOfTheRules() {
        assertTrue(SnapcastSettings.isRuleKey(SnapcastSettings.KEY_SUPPORT));
        assertTrue(SnapcastSettings.isRuleKey(SnapcastSettings.KEY_SERVICES));
        assertTrue(SnapcastSettings.isRuleKey(de.yaacc.multiroom.server.SnapcastServerSettings.KEY_ENABLED));
        assertTrue(SnapcastSettings.isRuleKey(de.yaacc.multiroom.client.SnapcastClient.KEY_ENABLED));
        assertFalse(SnapcastSettings.isRuleKey(de.yaacc.multiroom.client.SnapcastClient.KEY_SWITCHED_ON));
        assertFalse(SnapcastSettings.isRuleKey(null));
    }

    // ---- an install that has the older switches keeps what it had

    @Test
    public void aNewInstallIsLeftAloneAndMarkedAsMoved() {
        Map<String, Boolean> changes = SnapcastSettings.migration(preferences);
        assertEquals(Boolean.TRUE, changes.get(SnapcastSettings.KEY_MIGRATED));
        assertEquals("play was on by default: support is on", Boolean.TRUE, changes.get(SnapcastSettings.KEY_SUPPORT));
        assertEquals("nothing ran: the services are off", Boolean.FALSE, changes.get(SnapcastSettings.KEY_SERVICES));
    }

    @Test
    public void anInstallThatSwitchedPlayingOffKeepsTheSupportOff() {
        set(SnapcastSettings.LEGACY_KEY_PLAY, false);
        assertEquals(Boolean.FALSE, SnapcastSettings.migration(preferences).get(SnapcastSettings.KEY_SUPPORT));
    }

    @Test
    public void anInstallWithTheServerOrTheClientOnKeepsThemRunning() {
        set(de.yaacc.multiroom.server.SnapcastServerSettings.KEY_ENABLED, true);
        assertEquals("the server was running: the services are on", Boolean.TRUE, SnapcastSettings.migration(preferences).get(SnapcastSettings.KEY_SERVICES));
        stored.clear();
        set(de.yaacc.multiroom.client.SnapcastClient.KEY_ENABLED, true);
        assertEquals("the client was allowed: the services are on", Boolean.TRUE, SnapcastSettings.migration(preferences).get(SnapcastSettings.KEY_SERVICES));
    }

    @Test
    public void theMoveHappensOnceAndNeverWithAnUnreadableSource() {
        set(SnapcastSettings.KEY_MIGRATED, true);
        assertTrue("moved already: nothing to write", SnapcastSettings.migration(preferences).isEmpty());
        assertTrue(SnapcastSettings.migration(null).isEmpty());
        assertTrue(SnapcastSettings.migration((key, defaultValue) -> {
            throw new ClassCastException("not a boolean");
        }).isEmpty());
    }
}
