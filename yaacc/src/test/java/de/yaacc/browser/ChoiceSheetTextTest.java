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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The words of a row of the choice sheet (a title and an optional second line). Plain JVM. */
public class ChoiceSheetTextTest {

    @Test
    public void aRowWithASecondLineIsReadAsTheTwoLines() {
        assertEquals("192.168.0.51 (Snapcast), found in the network", ChoiceSheet.describe("192.168.0.51 (Snapcast)", "found in the network"));
    }

    @Test
    public void aRowWithoutASecondLineIsReadAsItsTitle() {
        assertEquals("Living room", ChoiceSheet.describe("Living room", null));
        assertEquals("Living room", ChoiceSheet.describe("Living room", ""));
        assertEquals("Living room", ChoiceSheet.describe("Living room", "   "));
    }

    @Test
    public void aMissingTitleIsAnEmptyText() {
        assertEquals("", ChoiceSheet.describe(null, null));
        assertEquals("only", ChoiceSheet.describe(null, "only"));
    }

    @Test
    public void theSecondLineIsShownOnlyWhenThereIsText() {
        assertTrue(ChoiceSheet.hasSubtitle("x"));
        assertFalse(ChoiceSheet.hasSubtitle(null));
        assertFalse(ChoiceSheet.hasSubtitle(""));
        assertFalse(ChoiceSheet.hasSubtitle("  "));
    }

    @Test
    public void aChoiceKeepsItsTexts() {
        ChoiceSheet.Choice choice = new ChoiceSheet.Choice("title", "subtitle");
        assertEquals("title", choice.title());
        assertEquals("subtitle", choice.subtitle());
    }
}
