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
package de.yaacc.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import de.yaacc.sendspin.SendspinSettings;

/** The gears on the first page open the settings scrolled to their section; nothing else is accepted from the intent. */
public class SnapcastSettingsTargetTest {

    @Test
    public void theSnapcastClientSectionIsAccepted() {
        assertEquals(SnapcastSettingsTarget.SNAPCAST_CLIENT, SnapcastSettingsTarget.scrollKey(SnapcastSettingsTarget.SNAPCAST_CLIENT));
    }

    @Test
    public void theSendspinSectionIsAccepted() {
        assertEquals(SendspinSettings.KEY_ENABLED, SnapcastSettingsTarget.SENDSPIN);
        assertEquals(SnapcastSettingsTarget.SENDSPIN, SnapcastSettingsTarget.scrollKey(SnapcastSettingsTarget.SENDSPIN));
    }

    @Test
    public void anythingElseIsIgnored() {
        assertNull(SnapcastSettingsTarget.scrollKey(null));
        assertNull(SnapcastSettingsTarget.scrollKey(""));
        assertNull(SnapcastSettingsTarget.scrollKey("settings_sendspin_player"));
    }
}
