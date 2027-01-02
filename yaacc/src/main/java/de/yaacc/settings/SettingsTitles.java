/*
 *
 * Copyright (C) 2027 www.yaacc.de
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
 * The title bar of the settings (#377): the name of the page that is shown, and "Settings" on the list of the features. Pure.
 */
public final class SettingsTitles {

    private SettingsTitles() {
    }

    /**
     * @param pageKey      the key of the page (the root of the fragment), null for the list
     * @param pageTitle    the title of that page (may be missing)
     * @param settingsTitle the title of the list
     */
    public static String forPage(String pageKey, String pageTitle, String settingsTitle) {
        if (pageKey == null || pageTitle == null || pageTitle.trim().isEmpty()) {
            return settingsTitle;
        }
        return pageTitle;
    }
}
