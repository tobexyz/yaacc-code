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

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.ImageButton;

import androidx.preference.PreferenceManager;

import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.Map;

import de.yaacc.R;
import de.yaacc.snapcast.SnapcastPower;
import de.yaacc.settings.SettingsActivity;

/**
 * The row of Snapcast at the bottom of the first page (issue #330), like the one of Sendspin: label, switch and gear. The switch is the
 * Snapcast services switch of the settings; the row is shown only while the Snapcast support is on. The server and the client of this phone
 * follow the setting by themselves ({@code SnapcastServices}); the client is connected with the power button of its card. The gear opens
 * the Snapcast section of the settings. Thin Android glue: the rules are in {@link SnapcastPower}.
 */
final class SnapcastSwitchBar {

    private final Context context;
    private final View row;
    private final SwitchMaterial toggle;
    private final CompoundButton.OnCheckedChangeListener onToggled = (button, checked) -> toggled(checked);

    /** @return the bar, or null when the layout has no row (a layout of the first page without the row) */
    static SnapcastSwitchBar of(Context context, View root) {
        View row = root.findViewById(R.id.serverListSnapcastClientRow);
        return row == null ? null : new SnapcastSwitchBar(context.getApplicationContext(), row);
    }

    private SnapcastSwitchBar(Context context, View row) {
        this.context = context;
        this.row = row;
        this.toggle = row.findViewById(R.id.serverListSnapcastClientEnabled);
        ImageButton gear = row.findViewById(R.id.serverListSnapcastClientSettings);
        gear.setOnClickListener(v -> v.getContext().startActivity(SettingsActivity.snapcastIntent(v.getContext())));
        toggle.setOnCheckedChangeListener(onToggled);
    }

    /** Shows or hides the row and sets the switch from the settings. */
    void bind() {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        boolean offered = SnapcastPower.offered(preferences::getBoolean);
        row.setVisibility(offered ? View.VISIBLE : View.GONE);
        if (!offered) {
            return;
        }
        toggle.setOnCheckedChangeListener(null); // setting it from the code must not change a setting
        toggle.setChecked(SnapcastPower.isOn(preferences::getBoolean));
        toggle.setOnCheckedChangeListener(onToggled);
    }

    private void toggled(boolean checked) {
        SharedPreferences.Editor editor = PreferenceManager.getDefaultSharedPreferences(context).edit();
        for (Map.Entry<String, Boolean> change : SnapcastPower.changesFor(checked).entrySet()) {
            editor.putBoolean(change.getKey(), change.getValue()); // the listener of SnapcastServices starts or ends the server and the client
        }
        editor.apply();
    }
}
