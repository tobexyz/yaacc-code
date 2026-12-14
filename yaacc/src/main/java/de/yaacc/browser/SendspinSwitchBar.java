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
import android.preference.PreferenceManager;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.ImageButton;

import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.Map;

import de.yaacc.R;
import de.yaacc.sendspin.SendspinHub;
import de.yaacc.sendspin.SendspinPower;
import de.yaacc.settings.SettingsActivity;

/**
 * The row of Sendspin at the bottom of the first page, like the one of the Snapcast client: label, switch and gear. It is shown only while
 * Sendspin is on in the settings. The switch is on while this phone is a Sendspin player and/or a server that listens; then the app is
 * not closed by the idle timer. The gear opens the Sendspin section of the settings. Thin Android glue: the rules are in
 * {@link SendspinPower}; the services follow the settings by themselves ({@link SendspinHub}).
 */
final class SendspinSwitchBar {

    private final Context context;
    private final View row;
    private final SwitchMaterial toggle;
    private final CompoundButton.OnCheckedChangeListener onToggled = (button, checked) -> toggled(checked);

    /** @return the bar, or null when the layout has no row (a layout of the first page without the row) */
    static SendspinSwitchBar of(Context context, View root) {
        View row = root.findViewById(R.id.serverListSendspinRow);
        return row == null ? null : new SendspinSwitchBar(context.getApplicationContext(), row);
    }

    private SendspinSwitchBar(Context context, View row) {
        this.context = context;
        this.row = row;
        this.toggle = row.findViewById(R.id.serverListSendspinEnabled);
        ImageButton gear = row.findViewById(R.id.serverListSendspinSettings);
        gear.setOnClickListener(v -> v.getContext().startActivity(SettingsActivity.sendspinIntent(v.getContext())));
        toggle.setOnCheckedChangeListener(onToggled);
    }

    /** Shows or hides the row and sets the switch from the settings. */
    void bind() {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        boolean offered = SendspinPower.offered(preferences::getBoolean);
        row.setVisibility(offered ? View.VISIBLE : View.GONE);
        if (!offered) {
            return;
        }
        toggle.setOnCheckedChangeListener(null); // setting it from the code must not change a setting
        toggle.setChecked(SendspinPower.isOn(preferences::getBoolean));
        toggle.setOnCheckedChangeListener(onToggled);
    }

    private void toggled(boolean checked) {
        SendspinHub.getShared(context); // its listener starts and ends the player service when the setting changes
        SharedPreferences.Editor editor = PreferenceManager.getDefaultSharedPreferences(context).edit();
        for (Map.Entry<String, Boolean> change : SendspinPower.changesFor(checked).entrySet()) {
            editor.putBoolean(change.getKey(), change.getValue());
        }
        editor.apply();
    }
}
