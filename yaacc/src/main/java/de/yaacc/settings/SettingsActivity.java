/*
 * Copyright (C) 2013 Tobias Schoene www.yaacc.de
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

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;

/**
 * @author Christoph Hähnel (eyeless)
 */
public class SettingsActivity extends AppCompatActivity implements PreferenceFragmentCompat.OnPreferenceStartScreenCallback {

    // Set when the user leaves the settings, read once by the browser that resumes next, so that
    // changed server settings take effect. Lifecycle callbacks only, i.e. main thread.
    private static boolean leftSettings = false;

    /**
     * Tells whether the settings were left since the last call, and resets that. Called by the
     * browser activities in {@code onResume}.
     *
     * @return true if the settings were left since the last call
     */
    public static boolean consumeLeftSettings() {
        boolean result = leftSettings;
        leftSettings = false;
        return result;
    }

    /**
     * The intent that opens the settings at the page of the Snapcast entries (the gear on the first page), scrolled to the switch. The extra
     * only names an entry; the keys of {@link SnapcastSettingsTarget} are accepted and nothing else.
     */
    public static Intent snapcastIntent(Context context) {
        return new Intent(context, SettingsActivity.class).putExtra(SnapcastSettingsTarget.EXTRA_SCROLL_TO, SnapcastSettingsTarget.SNAPCAST);
    }

    /** The intent that opens the settings at the page of the Sendspin entries (the gear of its row on the first page). */
    public static Intent sendspinIntent(Context context) {
        return new Intent(context, SettingsActivity.class).putExtra(SnapcastSettingsTarget.EXTRA_SCROLL_TO, SnapcastSettingsTarget.SENDSPIN);
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (savedInstanceState == null) {
            // a gear opens the page of its feature (back leaves the settings), else the list of the features; after a rotation the
            // fragment manager brings back what was shown, with its back stack
            String page = SnapcastSettingsTarget.screenKey(getIntent() == null ? null
                    : getIntent().getStringExtra(SnapcastSettingsTarget.EXTRA_SCROLL_TO));
            getSupportFragmentManager().beginTransaction()
                    .replace(android.R.id.content, page == null ? new SettingsFragment() : SettingsFragment.forPage(page)).commit();
        }
    }

    /** A row of the list was tapped: its page opens on top of the list, back returns to the list (#377). */
    @Override
    public boolean onPreferenceStartScreen(PreferenceFragmentCompat caller, PreferenceScreen screen) {
        getSupportFragmentManager().beginTransaction()
                .replace(android.R.id.content, SettingsFragment.forPage(screen.getKey()))
                .addToBackStack(screen.getKey()).commit();
        return true;
    }

    @Override
    protected void onPause() {
        super.onPause();
        leftSettings = true;
    }
}
