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

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import java.util.Map;

import de.yaacc.multiroom.client.SnapcastClientPowers;
import de.yaacc.multiroom.server.SnapcastServerService;
import de.yaacc.util.YaaccLogger;

/**
 * The services of Snapcast follow the settings by themselves (issue #330): when the support, the services, the server or the client
 * switch changes, the server of this phone starts or ends and the client connects or ends, by the rules of {@link SnapcastSettings}. It
 * also moves an install that has the older switches to the structure, once. Thin Android glue: the rules are pure and tested.
 */
public final class SnapcastServices {

    /** Kept: the preferences hold their listeners weakly. */
    private static SharedPreferences.OnSharedPreferenceChangeListener listener;

    private SnapcastServices() {
    }

    /** Moves an older install and starts to follow the settings. Call once at the start of the process, before the services are restored. */
    public static synchronized void install(Context context) {
        final Context app = context.getApplicationContext();
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(app);
        Map<String, Boolean> changes = SnapcastSettings.migration(preferences::getBoolean);
        if (!changes.isEmpty()) {
            SharedPreferences.Editor editor = preferences.edit();
            for (Map.Entry<String, Boolean> change : changes.entrySet()) {
                editor.putBoolean(change.getKey(), change.getValue());
            }
            editor.commit(); // before the services are restored from it
        }
        if (listener != null) {
            return;
        }
        listener = (changed, key) -> {
            if (!SnapcastSettings.isRuleKey(key)) {
                return;
            }
            try {
                if (!SnapcastSettings.KEY_SUPPORT.equals(key) && !SnapcastSettings.KEY_SERVICES.equals(key)
                        && !de.yaacc.multiroom.server.SnapcastServerSettings.KEY_ENABLED.equals(key)) {
                    SnapcastClientPowers.of(app).applyOption(); // only the client switch changed
                } else {
                    SnapcastServerService.sync(app);
                    if (!de.yaacc.multiroom.server.SnapcastServerSettings.KEY_ENABLED.equals(key)) {
                        SnapcastClientPowers.of(app).applyOption();
                    }
                }
            } catch (RuntimeException e) {
                YaaccLogger.w(SnapcastServices.class.getName(), "Snapcast services not updated: " + e.getClass().getSimpleName());
            }
        };
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }
}
