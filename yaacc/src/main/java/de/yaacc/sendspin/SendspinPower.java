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
 * The switch of Sendspin on the first page, like the one of the Snapcast client. It is offered while Sendspin is on in the settings.
 * It is on while this phone is a Sendspin player and/or a server that listens for players and controllers; only searching for players
 * and servers does not count. While it is on the app is not closed by its idle timer. Switching it on makes the phone a player (the
 * listening server has its own switch in the settings); switching it off ends both. Pure: the caller writes the changes.
 */
public final class SendspinPower {

    private SendspinPower() {
    }

    /** @return true if the switch is shown: Sendspin is on in the settings */
    public static boolean offered(SendspinSettings.BooleanSource source) {
        return SendspinSettings.isEnabled(source);
    }

    /** @return true while the phone is a Sendspin player or a server that listens */
    public static boolean isOn(SendspinSettings.BooleanSource source) {
        return SendspinSettings.isPlayerEnabled(source) || SendspinSettings.isAdvertiseEnabled(source);
    }

    /** @return the settings to write when the switch is set to {@code on}, in order */
    public static Map<String, Boolean> changesFor(boolean on) {
        Map<String, Boolean> changes = new LinkedHashMap<>();
        changes.put(SendspinSettings.KEY_PLAYER, on);
        if (!on) {
            changes.put(SendspinSettings.KEY_ADVERTISE, false);
        }
        return changes;
    }
}
