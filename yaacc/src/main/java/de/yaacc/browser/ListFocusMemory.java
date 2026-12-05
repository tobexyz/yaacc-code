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

/**
 * The row of a list that had the focus when the focus left the list (issue 350): when the focus comes back from the left panel or the bottom bar with the
 * remote control, it goes to that row and not to whichever row the focus search finds. Plain Java; {@link FocusMemoryRecyclerView} uses it.
 */
final class ListFocusMemory {

    private int position = -1;

    /** A row got the focus; a position below 0 (a row that is being removed) is ignored. */
    void remember(int adapterPosition) {
        if (adapterPosition >= 0) {
            position = adapterPosition;
        }
    }

    /** @return the row to give the focus back to, kept inside the rows there are now, or -1 */
    int target(int itemCount) {
        if (position < 0 || itemCount <= 0) {
            return -1;
        }
        return Math.min(position, itemCount - 1);
    }

    /** The list shows other content now (another folder): the row means nothing any more. */
    void forget() {
        position = -1;
    }
}
