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
package de.yaacc.browser;

import android.content.SharedPreferences;

/**
 * The setting "result set size": the most items loaded from a server when a folder is played. Its default was 1000, which cut a folder of
 * 3000 pictures; it is 10000 now. The app writes the defaults of the settings screen to the stored settings on its first start, so an
 * installation that was made before already stores 1000: that value is moved to the new default once. A value that is anything else
 * (the user chose it) stays.
 */
public final class BrowseMaxResults {
    public static final String OLD_DEFAULT = "1000";
    public static final String DEFAULT = "10000";
    /** Set once the stored value was looked at. */
    public static final String KEY_MIGRATED = "browse_max_results_migrated";

    private BrowseMaxResults() {
    }

    /**
     * @param stored   the stored value, null if none
     * @param migrated whether the move was done before
     * @return the value to store now, or null if the stored value stays
     */
    public static String migration(String stored, boolean migrated) {
        return !migrated && OLD_DEFAULT.equals(stored == null ? null : stored.trim()) ? DEFAULT : null;
    }

    /** Moves an old stored default once; call at the start of the app, after the defaults were set. Never throws. */
    public static void migrate(SharedPreferences preferences, String key) {
        try {
            boolean migrated = preferences.getBoolean(KEY_MIGRATED, false);
            String change = migration(preferences.getString(key, null), migrated);
            SharedPreferences.Editor editor = preferences.edit();
            if (change != null) {
                editor.putString(key, change);
            }
            if (!migrated) {
                editor.putBoolean(KEY_MIGRATED, true);
            }
            editor.apply();
        } catch (RuntimeException damaged) {
            // the setting keeps what it has
        }
    }
}
