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
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** The columns of the waterfall: the newest at the right, the oldest dropped when the history is full. Plain JVM. */
public class SpectrogramHistoryTest {

    @Test
    public void itStartsEmpty() {
        SpectrogramHistory history = new SpectrogramHistory(4);
        assertEquals(0, history.size());
        assertNull(history.column(0));
    }

    @Test
    public void columnsAreCountedFromTheOldest() {
        SpectrogramHistory history = new SpectrogramHistory(4);
        history.push(new int[]{1, 1});
        history.push(new int[]{2, 2});
        assertEquals(2, history.size());
        assertArrayEquals(new int[]{1, 1}, history.column(0));
        assertArrayEquals(new int[]{2, 2}, history.column(1));
        assertNull(history.column(2));
    }

    @Test
    public void theOldestIsDroppedWhenFull() {
        SpectrogramHistory history = new SpectrogramHistory(3);
        for (int i = 1; i <= 5; i++) {
            history.push(new int[]{i});
        }
        assertEquals(3, history.size());
        assertArrayEquals(new int[]{3}, history.column(0));
        assertArrayEquals(new int[]{5}, history.column(2));
    }

    @Test
    public void aPushedColumnIsACopy() {
        SpectrogramHistory history = new SpectrogramHistory(3);
        int[] bins = {7, 7};
        history.push(bins);
        bins[0] = 0;
        assertArrayEquals(new int[]{7, 7}, history.column(0));
    }

    @Test
    public void clearForgetsEverything() {
        SpectrogramHistory history = new SpectrogramHistory(3);
        history.push(new int[]{1});
        history.clear();
        assertEquals(0, history.size());
    }

    @Test
    public void theCapacityIsAtLeastOne() {
        SpectrogramHistory history = new SpectrogramHistory(0);
        history.push(new int[]{1});
        history.push(new int[]{2});
        assertEquals(1, history.size());
        assertArrayEquals(new int[]{2}, history.column(0));
    }
}
