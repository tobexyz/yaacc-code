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
package de.yaacc.fcast.discovery;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import java.util.Map;

import de.yaacc.util.PreferencesStringStore;
import de.yaacc.util.YaaccLogger;

/** Moves an install with the discovery switch to the FCast support switch, once ({@link FCastSettings#migration}). Thin Android glue. */
public final class FCastSettingsMigration {

    private FCastSettingsMigration() {
    }

    /** Call once at the start of the process, before a screen or the hub reads the settings. Never throws. */
    public static void install(Context context) {
        try {
            Context app = context.getApplicationContext();
            SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(app);
            boolean manual = !new FCastStoredReceivers(new PreferencesStringStore(app, FCastSettings.KEY_MANUAL_RECEIVERS),
                    FCastStoredReceivers.MAX_MANUAL).list().isEmpty();
            Map<String, Boolean> changes = FCastSettings.migration(preferences::getBoolean, manual);
            if (changes.isEmpty()) {
                return;
            }
            SharedPreferences.Editor editor = preferences.edit();
            for (Map.Entry<String, Boolean> change : changes.entrySet()) {
                editor.putBoolean(change.getKey(), change.getValue());
            }
            editor.remove(FCastSettings.LEGACY_KEY_DISCOVERY);
            editor.commit(); // before anything reads it
        } catch (RuntimeException e) {
            YaaccLogger.w(FCastSettingsMigration.class.getName(), "FCast settings not moved: " + e.getClass().getSimpleName());
        }
    }
}
