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
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import de.yaacc.R;
import de.yaacc.sendspin.SendspinSettings;
import de.yaacc.sendspin.player.VisualizerStyle;

/**
 * The choice of the style of the visualizer screen, for the sheet of the gear of this phone's own player card (shown while its visualizer
 * display is on). A change is stored at once; the display screen reads it again within a second. The display screen itself switches the
 * style with the left and right keys of the D-pad or a long press.
 */
final class SendspinVisualizerSection {

    private SendspinVisualizerSection() {
    }

    static void add(final Context context, LinearLayout root, float density, boolean shown) {
        if (!shown) {
            return;
        }
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        TextView title = new TextView(context);
        title.setText(R.string.settings_sendspin_player_visualizer_style_title);
        title.setTextAppearance(android.R.style.TextAppearance_Material_Medium);
        title.setPadding(0, (int) (12 * density), 0, 0);
        root.addView(title);
        TextView explain = new TextView(context);
        explain.setText(R.string.settings_sendspin_player_visualizer_style_summary);
        root.addView(explain);
        final VisualizerStyle[] styles = VisualizerStyle.values();
        String[] labels = new String[styles.length];
        for (int i = 0; i < styles.length; i++) {
            labels[i] = context.getString(label(styles[i]));
        }
        Spinner spinner = new Spinner(context);
        spinner.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, labels));
        spinner.setSelection(VisualizerStyle.fromStored(preferences.getString(VisualizerStyle.KEY, VisualizerStyle.DEFAULT.stored())).ordinal());
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                preferences.edit().putString(VisualizerStyle.KEY, styles[position].stored()).apply();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        root.addView(spinner);
        android.widget.CheckBox serverColours = new android.widget.CheckBox(context);
        serverColours.setText(R.string.sendspin_visualizer_server_colors_title);
        serverColours.setChecked(SendspinSettings.visualizerFollowsServerColors(preferences::getBoolean));
        serverColours.setOnCheckedChangeListener((button, checked) ->
                preferences.edit().putBoolean(SendspinSettings.KEY_VISUALIZER_SERVER_COLORS, checked).apply());
        root.addView(serverColours);
        TextView explainColours = new TextView(context);
        explainColours.setText(R.string.sendspin_visualizer_server_colors_summary);
        root.addView(explainColours);
    }

    private static int label(VisualizerStyle style) {
        switch (style) {
            case MIRROR:
                return R.string.settings_sendspin_player_visualizer_style_mirror;
            case CIRCLE:
                return R.string.settings_sendspin_player_visualizer_style_circle;
            case WATERFALL:
                return R.string.settings_sendspin_player_visualizer_style_waterfall;
            case PULSE:
                return R.string.settings_sendspin_player_visualizer_style_pulse;
            case BARS:
            default:
                return R.string.settings_sendspin_player_visualizer_style_bars;
        }
    }
}
