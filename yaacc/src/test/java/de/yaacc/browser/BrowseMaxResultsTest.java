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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** The old default of the result set size is moved to the new one once; a value the user chose stays (owner, 2026-12-02). */
public class BrowseMaxResultsTest {

    @Test
    public void theOldDefaultIsMovedToTheNewOne() {
        assertEquals("10000", BrowseMaxResults.migration("1000", false));
        assertEquals("10000", BrowseMaxResults.migration(" 1000 ", false));
    }

    @Test
    public void aValueTheUserChoseStays() {
        assertNull(BrowseMaxResults.migration("500", false));
        assertNull(BrowseMaxResults.migration("5000", false));
        assertNull(BrowseMaxResults.migration("10000", false));
    }

    @Test
    public void nothingStoredStaysNothing() {
        assertNull(BrowseMaxResults.migration(null, false));
    }

    @Test
    public void theMoveHappensOnce() {
        assertNull("after the move a 1000 that the user typed again stays", BrowseMaxResults.migration("1000", true));
    }
}
