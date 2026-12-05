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

import org.junit.Test;

/** Unit tests for {@link ListFocusMemory}: the row that had the focus when it left a list (issue 350). Plain JVM. */
public class ListFocusMemoryTest {

    @Test
    public void nothingIsRememberedAtFirst() {
        assertEquals(-1, new ListFocusMemory().target(10));
    }

    @Test
    public void theRowThatHadTheFocusIsTheTarget() {
        ListFocusMemory memory = new ListFocusMemory();
        memory.remember(4);
        assertEquals(4, memory.target(10));
    }

    @Test
    public void theLastRowWinsAndNoPositionIsIgnored() {
        ListFocusMemory memory = new ListFocusMemory();
        memory.remember(4);
        memory.remember(7);
        memory.remember(-1); // a row that is being removed has no position
        assertEquals(7, memory.target(10));
    }

    @Test
    public void aRowThatIsGoneIsReplacedByTheLastOne() {
        ListFocusMemory memory = new ListFocusMemory();
        memory.remember(40);
        assertEquals(9, memory.target(10));
    }

    @Test
    public void anEmptyListHasNoTarget() {
        ListFocusMemory memory = new ListFocusMemory();
        memory.remember(2);
        assertEquals(-1, memory.target(0));
    }

    @Test
    public void forgettingMakesAnotherFolderStartAtItsOwnRow() {
        ListFocusMemory memory = new ListFocusMemory();
        memory.remember(5);
        memory.forget();
        assertEquals(-1, memory.target(10));
    }
}
