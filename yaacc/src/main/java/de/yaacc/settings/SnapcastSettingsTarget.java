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


/**
 * Which page of the settings the gear on the first page opens: each feature has its own sub page (#377), and the page is scrolled
 * to the first entry of the feature. The request comes as an extra of the intent; only the keys listed here are
 * accepted, anything else is ignored (the activity is not exported, but the value is checked all the same). Pure.
 */
public final class SnapcastSettingsTarget {

    /**
     * The extra of the intent that opens the settings.
     */
    public static final String EXTRA_SCROLL_TO = "de.yaacc.settings.SCROLL_TO";

    /**
     * The first entry of the Snapcast section (the checkbox that switches the Snapcast support on).
     */
    public static final String SNAPCAST = de.yaacc.snapcast.SnapcastSettings.KEY_SUPPORT;

    /**
     * The first entry of the Sendspin section (the checkbox that switches Sendspin on).
     */
    public static final String SENDSPIN = de.yaacc.sendspin.SendspinSettings.KEY_ENABLED;

    private SnapcastSettingsTarget() {
    }

    /** The sub page of the Snapcast entries (the key of its screen in {@code preference.xml}). */
    public static final String SCREEN_SNAPCAST = "screen_snapcast";

    /** The sub page of the Sendspin entries. */
    public static final String SCREEN_SENDSPIN = "screen_sendspin";

    /**
     * @return the key of the sub page that holds the requested entry (the gear opens that page, #377); null for no request or a key that is not allowed
     */
    public static String screenKey(String requested) {
        if (SNAPCAST.equals(requested)) {
            return SCREEN_SNAPCAST;
        }
        return SENDSPIN.equals(requested) ? SCREEN_SENDSPIN : null;
    }

    /**
     * @return the key of the entry to scroll to; null for no request or a key that is not allowed
     */
    public static String scrollKey(String requested) {
        if (SNAPCAST.equals(requested)) {
            return SNAPCAST;
        }
        return SENDSPIN.equals(requested) ? SENDSPIN : null;
    }
}
