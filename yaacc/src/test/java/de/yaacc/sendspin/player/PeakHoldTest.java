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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The caps over the bars: they jump up with the bar, stay for a moment, then fall at a steady speed and never below the bar. Plain JVM. */
public class PeakHoldTest {

    private static final float DT = 1f / 30f;

    @Test
    public void aCapIsAtTheBarWhenTheBarRises() {
        PeakHold hold = new PeakHold();
        float[] caps = hold.update(new float[]{0.2f, 0.9f}, DT);
        assertArrayEquals(new float[]{0.2f, 0.9f}, caps, 0f);
    }

    @Test
    public void aCapStaysWhenTheBarFalls() {
        PeakHold hold = new PeakHold();
        hold.update(new float[]{0.9f}, DT);
        float[] caps = hold.update(new float[]{0.1f}, DT);
        assertEquals(0.9f, caps[0], 0f);
    }

    @Test
    public void afterTheHoldTheCapFallsSteadilyAndStopsAtTheBar() {
        PeakHold hold = new PeakHold();
        hold.update(new float[]{0.9f}, DT);
        float last = 0.9f;
        float[] caps = null;
        for (int i = 0; i < 20; i++) { // 0.67 s: the hold (0.35 s) is over
            caps = hold.update(new float[]{0.1f}, DT);
            assertTrue(caps[0] <= last);
            last = caps[0];
        }
        assertTrue("it fell: " + last, last < 0.9f);
        for (int i = 0; i < 200; i++) {
            caps = hold.update(new float[]{0.1f}, DT);
        }
        assertEquals("it rests on the bar", 0.1f, caps[0], 1e-6f);
    }

    @Test
    public void aNewPeakStartsTheHoldAgain() {
        PeakHold hold = new PeakHold();
        hold.update(new float[]{0.9f}, DT);
        for (int i = 0; i < 40; i++) {
            hold.update(new float[]{0.1f}, DT);
        }
        float[] caps = hold.update(new float[]{0.7f}, DT);
        assertEquals(0.7f, caps[0], 0f);
        caps = hold.update(new float[]{0.1f}, DT);
        assertEquals("held again", 0.7f, caps[0], 0f);
    }

    @Test
    public void aDifferentNumberOfBandsStartsOver() {
        PeakHold hold = new PeakHold();
        hold.update(new float[]{0.9f, 0.9f}, DT);
        float[] caps = hold.update(new float[]{0.1f, 0.1f, 0.1f}, DT);
        assertArrayEquals(new float[]{0.1f, 0.1f, 0.1f}, caps, 0f);
    }

    @Test
    public void aLongPauseOfTheScreenDoesNotThrowTheCapsAround() {
        PeakHold hold = new PeakHold();
        hold.update(new float[]{0.9f}, DT);
        float[] caps = hold.update(new float[]{0.1f}, 30f);
        assertTrue(caps[0] >= 0.1f && caps[0] <= 0.9f);
    }
}
