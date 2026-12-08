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
import de.yaacc.sendspin.player.PeakHold;
import de.yaacc.sendspin.player.SpectrogramHistory;
import de.yaacc.sendspin.player.VisualizerPalette;
import de.yaacc.sendspin.player.VisualizerStyle;

/**
 * The visualizer of the display screen (task 11.17), drawn in one of the {@link VisualizerStyle}s: bars with caps, mirrored bars, a circle, a waterfall
 * or a pulsing screen. It draws what it is given, nothing else. The colours come from {@link VisualizerPalette} (a hue for every band, the brightness
 * follows the level) and are tuned by the colour settings of this phone ({@link ColorTuning}); a beat lightens the screen.
 */
final class VisualizerCanvasView extends View {

    private static final float GAP_FRACTION = 0.25f;
    private static final float PEAK_ALPHA = 0.35f;
    /** The columns of the waterfall: about three seconds at 30 sets a second. */
    private static final int WATERFALL_COLUMNS = 96;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PeakHold peaks = new PeakHold();
    private final SpectrogramHistory history = new SpectrogramHistory(WATERFALL_COLUMNS);
    private DisplayRoles.VisualizerView data;
    private ColorTuning tuning = ColorTuning.DEFAULT;
    private VisualizerStyle style = VisualizerStyle.DEFAULT;
    private VisualizerPalette.Theme theme;
    private int[] lastSpectrum;
    private long lastDrawNanos;

    VisualizerCanvasView(Context context) {
        super(context);
    }

    /** Draws this next; null shows nothing. */
    void show(DisplayRoles.VisualizerView shown, ColorTuning colours, VisualizerStyle drawingStyle, VisualizerPalette.Theme serverColours) {
        theme = serverColours;
        VisualizerStyle wanted = drawingStyle == null ? VisualizerStyle.DEFAULT : drawingStyle;
        if (wanted != style) {
            style = wanted;
            history.clear();
            lastSpectrum = null;
        }
        data = shown;
        tuning = colours == null ? ColorTuning.DEFAULT : colours;
        if (shown != null && shown.spectrum != null && shown.spectrum != lastSpectrum) {
            lastSpectrum = shown.spectrum;
            history.push(shown.spectrum); // one column for every set of data (the waterfall)
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        DisplayRoles.VisualizerView d = data;
        if (d == null) {
            return;
        }
        long now = System.nanoTime();
        float dt = lastDrawNanos == 0 ? 0f : (now - lastDrawNanos) / 1e9f;
        lastDrawNanos = now;
        float width = getWidth();
        float height = getHeight();
        switch (style) {
            case MIRROR:
                drawBars(canvas, d, width, height, true, dt);
                break;
            case CIRCLE:
                drawCircle(canvas, d, width, height);
                break;
            case WATERFALL:
                drawWaterfall(canvas, width, height);
                break;
            case PULSE:
                canvas.drawColor(VisualizerPalette.pulse(loudnessOf(d), VisualizerPalette.centroid(d.spectrum), tuning, theme));
                break;
            case BARS:
            default:
                drawBars(canvas, d, width, height, false, dt);
                break;
        }
        if (d.peak > 0f) {
            paint.setColor(VisualizerPalette.flash(tuning));
            paint.setAlpha(Math.round(255 * PEAK_ALPHA * d.peak));
            canvas.drawRect(0, 0, width, height, paint);
        }
    }

    private static float loudnessOf(DisplayRoles.VisualizerView d) {
        return DisplayRoles.VisualizerView.level(d.loudness);
    }

    private static float[] levelsOf(int[] bins) {
        float[] levels = new float[bins.length];
        for (int i = 0; i < bins.length; i++) {
            levels[i] = DisplayRoles.VisualizerView.level(bins[i]);
        }
        return levels;
    }

    /** Bars from the bottom with a cap over each; mirrored: the lowest band in the middle, the highest at both ends. */
    private void drawBars(Canvas canvas, DisplayRoles.VisualizerView d, float width, float height, boolean mirrored, float dt) {
        int[] bins = d.spectrum;
        if (bins == null || bins.length == 0) {
            return;
        }
        float[] levels = levelsOf(bins);
        float[] caps = peaks.update(levels, dt);
        int n = bins.length;
        float half = mirrored ? width / 2f : width;
        float slot = half / n;
        float gap = slot * GAP_FRACTION;
        float top = height * 0.04f;
        float usable = height - top;
        float capHeight = Math.max(3f, height * 0.012f);
        for (int i = 0; i < n; i++) {
            float barHeight = Math.max(2f, usable * levels[i]);
            paint.setColor(VisualizerPalette.bar(i, n, levels[i], tuning, theme));
            float capTop = height - usable * caps[i] - capHeight;
            int capColor = VisualizerPalette.bar(i, n, 1f, tuning, theme);
            if (!mirrored) {
                float left = i * slot + gap / 2;
                float right = (i + 1) * slot - gap / 2;
                canvas.drawRect(left, height - barHeight, right, height, paint);
                paint.setColor(capColor);
                canvas.drawRect(left, capTop, right, capTop + capHeight, paint);
            } else {
                float centre = width / 2f;
                float near = i * slot + gap / 2;
                float far = (i + 1) * slot - gap / 2;
                canvas.drawRect(centre + near, height - barHeight, centre + far, height, paint);
                canvas.drawRect(centre - far, height - barHeight, centre - near, height, paint);
                paint.setColor(capColor);
                canvas.drawRect(centre + near, capTop, centre + far, capTop + capHeight, paint);
                canvas.drawRect(centre - far, capTop, centre - near, capTop + capHeight, paint);
            }
        }
    }

    /** The bands on a circle, mirrored left and right (the lowest at the top, the highest at the bottom); the circle breathes with the loudness. */
    private void drawCircle(Canvas canvas, DisplayRoles.VisualizerView d, float width, float height) {
        int[] bins = d.spectrum;
        if (bins == null || bins.length == 0) {
            return;
        }
        float size = Math.min(width, height);
        float cx = width / 2f;
        float cy = height / 2f;
        float radius = size * 0.22f * (1f + 0.15f * loudnessOf(d));
        float longest = size * 0.28f;
        int n = bins.length;
        float barWidth = Math.max(2f, (float) (Math.PI * radius / n) * 0.7f);
        for (int i = 0; i < n; i++) {
            float level = DisplayRoles.VisualizerView.level(bins[i]);
            float length = Math.max(2f, longest * level);
            float angle = n > 1 ? 180f * i / (n - 1) : 0f; // 0 at the top, 180 at the bottom
            paint.setColor(VisualizerPalette.bar(i, n, level, tuning, theme));
            for (int side = 0; side < 2; side++) {
                canvas.save();
                canvas.rotate(side == 0 ? angle : -angle, cx, cy);
                canvas.drawRect(cx - barWidth / 2, cy - radius - length, cx + barWidth / 2, cy - radius, paint);
                canvas.restore();
            }
        }
    }

    /** A spectrogram: the newest column at the right, the lowest band at the bottom, the brightness is the level. */
    private void drawWaterfall(Canvas canvas, float width, float height) {
        int columns = history.size();
        if (columns == 0) {
            return;
        }
        float columnWidth = width / WATERFALL_COLUMNS;
        for (int c = 0; c < columns; c++) {
            int[] bins = history.column(c);
            float x = width - (columns - c) * columnWidth;
            float rowHeight = height / bins.length;
            for (int band = 0; band < bins.length; band++) {
                float level = DisplayRoles.VisualizerView.level(bins[band]);
                if (level < 0.02f) {
                    continue; // black
                }
                paint.setColor(VisualizerPalette.bar(band, bins.length, level, tuning, theme));
                canvas.drawRect(x, height - (band + 1) * rowHeight, x + columnWidth + 1f, height - band * rowHeight, paint);
            }
        }
    }
}
