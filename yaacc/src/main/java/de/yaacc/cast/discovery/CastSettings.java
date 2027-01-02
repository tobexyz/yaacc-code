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
package de.yaacc.cast.discovery;

/**
 * The keys and defaults of the Cast settings (the keys are the names of the string resources of the preference screen). One switch, <b>Cast support</b>, says whether
 * Cast is used at all: it starts the search and lists the devices. The lists of the devices the user added and of the ones that were selected last time are stored
 * under their own keys. Pure.
 */
public final class CastSettings {
    /** The key of the support switch in the default preferences. */
    public static final String KEY_SUPPORT = "settings_cast_enabled";
    /** The default of the support switch: on (like the other protocols; the search only runs while the list of the receivers is shown). */
    public static final boolean SUPPORT_DEFAULT = true;
    /** What a value that can not be read counts as: off (never search because of a damaged value). */
    public static final boolean SUPPORT_UNREADABLE = false;
    /** The key of the list of devices that the user added by hand. */
    public static final String KEY_MANUAL_DEVICES = "cast_manual_receivers";
    /** The key of the list of the devices that were selected in the last run (shown as offline until they are seen). */
    public static final String KEY_REMEMBERED_DEVICES = "cast_remembered_receivers";

    /** Reads a boolean preference (the shape of {@code SharedPreferences.getBoolean}). */
    public interface BooleanSource {
        boolean getBoolean(String key, boolean defaultValue);
    }

    private CastSettings() {
    }

    /** @return whether Cast is switched on: the stored choice, {@link #SUPPORT_DEFAULT} if none; false for no source or an unreadable value */
    public static boolean isSupportEnabled(BooleanSource source) {
        if (source == null) {
            return SUPPORT_UNREADABLE;
        }
        try {
            return source.getBoolean(KEY_SUPPORT, SUPPORT_DEFAULT);
        } catch (RuntimeException damaged) {
            return SUPPORT_UNREADABLE;
        }
    }

    /** @return whether the app searches for devices: while Cast is on (there is no switch of its own) */
    public static boolean isSearchEnabled(BooleanSource source) {
        return isSupportEnabled(source);
    }

    /** True if a changed preference key is the support switch. */
    public static boolean isSupportKey(String key) {
        return KEY_SUPPORT.equals(key);
    }
}
