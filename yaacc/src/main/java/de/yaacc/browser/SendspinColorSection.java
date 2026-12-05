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
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import de.yaacc.R;
import de.yaacc.sendspin.SendspinSettings;
import de.yaacc.sendspin.control.ColorTuning;
import de.yaacc.sendspin.player.DisplayLook;

/**
 * The sliders of the colours that follow the music, for the sheet of the gear of a Sendspin player card: how much of red, green and
 * blue is added to every colour and how strongly the loudness moves the brightness (they are used where the colours are made, by the
 * Sendspin server of this phone, for every display it plays to), and, on the card of this phone as a display, how bright the screen is
 * while it only shows colours. A change is stored at once and heard with the next frame of colours.
 */
final class SendspinColorSection {

    private SendspinColorSection() {
    }

    /**
     * @param withTuning whether the sliders of the colours are shown (a server's task; the sheet of this phone's own card shows them only
     *                   while its server is on)
     * @param withScreen whether the brightness of the screen of this phone is shown (the own card, with the colour display on)
     */
    static void add(final Context context, LinearLayout root, float density, boolean withTuning, boolean withScreen) {
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        if (withTuning) {
            addTuning(context, root, preferences, density);
        }
        if (withScreen) {
            slider(context, root, preferences, R.string.sendspin_color_screen, SendspinSettings.KEY_PLAYER_COLOR_BRIGHTNESS,
                    SendspinSettings.colorBrightnessPercent(preferences::getInt), DisplayLook.MIN_BRIGHTNESS_PERCENT,
                    DisplayLook.MAX_BRIGHTNESS_PERCENT);
        }
    }

    private static void addTuning(final Context context, LinearLayout root, SharedPreferences preferences, float density) {
        TextView title = new TextView(context);
        title.setText(R.string.sendspin_color_title);
        title.setTextAppearance(android.R.style.TextAppearance_Material_Medium);
        title.setPadding(0, (int) (12 * density), 0, 0);
        root.addView(title);
        TextView explain = new TextView(context);
        explain.setText(R.string.sendspin_color_explain);
        root.addView(explain);
        final ColorTuning tuning = ColorTuning.from(preferences::getInt);
        final SeekBar[] bars = new SeekBar[4];
        bars[0] = slider(context, root, preferences, R.string.sendspin_color_red, ColorTuning.KEY_RED, tuning.red, 0, ColorTuning.MAX);
        bars[1] = slider(context, root, preferences, R.string.sendspin_color_green, ColorTuning.KEY_GREEN, tuning.green, 0, ColorTuning.MAX);
        bars[2] = slider(context, root, preferences, R.string.sendspin_color_blue, ColorTuning.KEY_BLUE, tuning.blue, 0, ColorTuning.MAX);
        bars[3] = slider(context, root, preferences, R.string.sendspin_color_swing, ColorTuning.KEY_SWING, tuning.swing, 0, ColorTuning.MAX);
        Button reset = new Button(context);
        reset.setText(R.string.sendspin_color_reset);
        reset.setOnClickListener(v -> {
            bars[0].setProgress(ColorTuning.DEFAULT_OFFSET);
            bars[1].setProgress(ColorTuning.DEFAULT_OFFSET);
            bars[2].setProgress(ColorTuning.DEFAULT_OFFSET);
            bars[3].setProgress(ColorTuning.DEFAULT_SWING);
        });
        root.addView(reset);
    }

    /** A labelled slider that stores its value under {@code key} (the label is a format with the value in percent). */
    private static SeekBar slider(final Context context, LinearLayout root, final SharedPreferences preferences, final int label,
                                  final String key, int value, final int min, int max) {
        final TextView text = new TextView(context);
        text.setText(context.getString(label, value));
        root.addView(text);
        SeekBar bar = new SeekBar(context);
        bar.setMax(max - min);
        bar.setProgress(value - min);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int percent = progress + min;
                text.setText(context.getString(label, percent));
                preferences.edit().putInt(key, percent).apply();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        root.addView(bar);
        return bar;
    }
}
