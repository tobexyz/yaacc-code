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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The switch of Sendspin on the first page, like the one of the Snapcast client. It is offered while Sendspin is on in the settings, and the
 * switch <b>is</b> the setting of the Sendspin services: the player and the listening server run only while it is on (and with their own
 * settings), and while it is on the idle timer does not close the app. Searching and controlling need only the support switch. Pure: the
 * caller writes the changes.
 */
public final class SendspinPower {

    private SendspinPower() {
    }

    /** @return true if the switch is shown: Sendspin is on in the settings */
    public static boolean offered(SendspinSettings.BooleanSource source) {
        return SendspinSettings.isEnabled(source);
    }

    /** @return true while the services are on */
    public static boolean isOn(SendspinSettings.BooleanSource source) {
        return SendspinSettings.isServicesEnabled(source);
    }

    /** @return the settings to write when the switch is set to {@code on} */
    public static Map<String, Boolean> changesFor(boolean on) {
        Map<String, Boolean> changes = new LinkedHashMap<>();
        changes.put(SendspinSettings.KEY_SERVICES, on);
        return changes;
    }
}
