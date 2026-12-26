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

import java.util.Arrays;
import java.util.Collections;

import de.yaacc.browser.FocusTarget.Reason;

/**
 * Unit tests for {@link FocusTarget}: which row of a folder or which server gets the focus for a remote control (issue 350). Plain JVM.
 */
public class FocusTargetTest {

    // ------------------------------------------------------------------ rows of a folder

    @Test
    public void enteringAFolderFocusesItsFirstRow() {
        assertEquals(0, FocusTarget.inFolder(Reason.ENTER_FOLDER, -1, 50));
        assertEquals(0, FocusTarget.inFolder(Reason.ENTER_FOLDER, 17, 50)); // a stale position is no business of a first visit
    }

    @Test
    public void goingBackFocusesTheFolderThatWasLeft() {
        assertEquals(7, FocusTarget.inFolder(Reason.BACK_TO_FOLDER, 7, 50));
        assertEquals(0, FocusTarget.inFolder(Reason.BACK_TO_FOLDER, 0, 50));
    }

    @Test
    public void aFolderThatIsNoLongerThereIsReplacedByTheLastRow() {
        // the parent has fewer rows now (the server changed, a filter): stay in the list, at its end
        assertEquals(9, FocusTarget.inFolder(Reason.BACK_TO_FOLDER, 40, 10));
    }

    @Test
    public void aMissingPositionFallsBackToTheFirstRow() {
        assertEquals(0, FocusTarget.inFolder(Reason.BACK_TO_FOLDER, -1, 10));
    }

    @Test
    public void anEmptyFolderHasNothingToFocus() {
        assertEquals(-1, FocusTarget.inFolder(Reason.ENTER_FOLDER, -1, 0));
        assertEquals(-1, FocusTarget.inFolder(Reason.BACK_TO_FOLDER, 3, 0));
    }

    @Test
    public void noReasonNoFocus() {
        assertEquals(-1, FocusTarget.inFolder(null, 3, 10));
    }

    // ------------------------------------------------------------------ servers

    @Test
    public void theServerThatWasOpenGetsTheFocus() {
        assertEquals(1, FocusTarget.server(Arrays.asList("a", "b", "c"), "b"));
    }

    @Test
    public void withoutAServerThatWasOpenTheFirstOneGetsIt() {
        assertEquals(0, FocusTarget.server(Arrays.asList("a", "b", "c"), null));
    }

    @Test
    public void aServerThatIsGoneIsReplacedByTheFirstOne() {
        assertEquals(0, FocusTarget.server(Arrays.asList("a", "b"), "gone"));
    }

    @Test
    public void withoutServersThereIsNothingToFocus() {
        assertEquals(-1, FocusTarget.server(Collections.<String>emptyList(), "a"));
        assertEquals(-1, FocusTarget.server(null, "a"));
    }

    @Test
    public void serversWithoutAnIdAreStillFocusedByPosition() {
        assertEquals(0, FocusTarget.server(Arrays.asList(null, "b"), "x"));
        assertEquals(1, FocusTarget.server(Arrays.asList(null, "b"), "b"));
    }
}
