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
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import de.yaacc.sendspin.client.DisplayRoles;
import de.yaacc.sendspin.control.ColorTuning;
import de.yaacc.sendspin.player.VisualizerPalette;

/**
 * The visualizer of the display screen (task 11.17): the bins of the spectrum as bars, the loudness as a bar along the bottom and a flash over
 * everything for a peak. It draws what it is given, nothing else. The colours come from {@link VisualizerPalette} (a hue for every band, the
 * brightness follows the level) and are tuned by the colour settings of this phone ({@link ColorTuning}).
 */
final class VisualizerBarsView extends View {

    private static final float GAP_FRACTION = 0.25f;
    private static final float PEAK_ALPHA = 0.35f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private DisplayRoles.VisualizerView data;
    private ColorTuning tuning = ColorTuning.DEFAULT;

    VisualizerBarsView(Context context) {
        super(context);
    }

    /** Draws this next; null shows nothing. @param colours the colour settings that tune the palette */
    void show(DisplayRoles.VisualizerView shown, ColorTuning colours) {
        data = shown;
        tuning = colours == null ? ColorTuning.DEFAULT : colours;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        DisplayRoles.VisualizerView d = data;
        if (d == null) {
            return;
        }
        float width = getWidth();
        float height = getHeight();
        float loudnessHeight = height * 0.08f;
        float barsHeight = height - loudnessHeight - height * 0.04f;
        if (d.peak > 0f) {
            paint.setColor(VisualizerPalette.flash(tuning));
            paint.setAlpha(Math.round(255 * PEAK_ALPHA * d.peak));
            canvas.drawRect(0, 0, width, height, paint);
        }
        int[] bins = d.spectrum;
        if (bins != null && bins.length > 0) {
            float slot = width / bins.length;
            float gap = slot * GAP_FRACTION;
            for (int i = 0; i < bins.length; i++) {
                float level = DisplayRoles.VisualizerView.level(bins[i]);
                float h = Math.max(2f, barsHeight * level);
                paint.setColor(VisualizerPalette.bar(i, bins.length, level, tuning));
                canvas.drawRect(i * slot + gap / 2, barsHeight - h, (i + 1) * slot - gap / 2, barsHeight, paint);
            }
        }
        if (d.loudness >= 0) {
            float level = DisplayRoles.VisualizerView.level(d.loudness);
            paint.setColor(VisualizerPalette.loudness(level, tuning));
            canvas.drawRect(0, height - loudnessHeight, width * level, height, paint);
        }
    }
}
