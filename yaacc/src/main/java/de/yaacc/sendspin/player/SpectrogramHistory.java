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

/** The columns of the waterfall (style {@link VisualizerStyle#WATERFALL}): the last columns of the spectrum, the oldest dropped when it is full. Plain Java. */
public final class SpectrogramHistory {

    private final int[][] columns;
    private int start;
    private int size;

    public SpectrogramHistory(int capacity) {
        columns = new int[Math.max(1, capacity)][];
    }

    /** Adds the newest column (a copy is kept). */
    public void push(int[] bins) {
        int[] copy = bins.clone();
        if (size < columns.length) {
            columns[(start + size) % columns.length] = copy;
            size++;
        } else {
            columns[start] = copy;
            start = (start + 1) % columns.length;
        }
    }

    public int size() {
        return size;
    }

    /** @param fromOldest 0 is the oldest column, {@code size() - 1} the newest; null outside */
    public int[] column(int fromOldest) {
        if (fromOldest < 0 || fromOldest >= size) {
            return null;
        }
        return columns[(start + fromOldest) % columns.length];
    }

    public void clear() {
        for (int i = 0; i < columns.length; i++) {
            columns[i] = null;
        }
        start = 0;
        size = 0;
    }
}
