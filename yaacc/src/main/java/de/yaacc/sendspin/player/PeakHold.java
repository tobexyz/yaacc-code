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
package de.yaacc.sendspin.player;

/**
 * The caps over the bars of the visualizer (style {@link VisualizerStyle#BARS}): a cap jumps up with its bar, stays for {@link #HOLD_SECONDS}, then falls
 * at {@link #FALL_PER_SECOND} of the height a second and rests on the bar. Plain Java; one instance per screen, used from the main thread.
 */
public final class PeakHold {

    public static final float HOLD_SECONDS = 0.35f;
    public static final float FALL_PER_SECOND = 0.9f;

    private float[] caps = new float[0];
    private float[] held = new float[0];

    /**
     * @param levels the levels of the bars now, 0 to 1
     * @param dt     the seconds since the last call (a long pause is cut to a second)
     * @return the caps (the array is the instance's own: draw it, do not keep it)
     */
    public float[] update(float[] levels, float dt) {
        if (caps.length != levels.length) {
            caps = new float[levels.length];
            held = new float[levels.length];
            System.arraycopy(levels, 0, caps, 0, levels.length);
            return caps;
        }
        float seconds = Math.max(0f, Math.min(1f, dt));
        for (int i = 0; i < levels.length; i++) {
            if (levels[i] >= caps[i]) {
                caps[i] = levels[i];
                held[i] = 0f;
            } else if (held[i] < HOLD_SECONDS) {
                held[i] += seconds;
            } else {
                caps[i] = Math.max(levels[i], caps[i] - FALL_PER_SECOND * seconds);
            }
        }
        return caps;
    }
}
