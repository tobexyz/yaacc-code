/*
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
package de.yaacc.upnp.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The position of a search result in the navigation, with the kind of content (issue #365). */
public class SearchPositionTest {

    @Test
    public void aTypedPositionKeepsItsTextAndItsType() {
        for (SearchMediaType type : SearchMediaType.values()) {
            String id = SearchPosition.objectId("beatles help", type);
            assertTrue(SearchPosition.isSearch(id));
            assertEquals("beatles help", SearchPosition.text(id));
            assertEquals(type, SearchPosition.type(id));
        }
    }

    @Test
    public void anIdWithoutATypeMeansEverythingAndIsTheOldForm() {
        assertEquals(SearchPosition.PREFIX + "a b", SearchPosition.objectId("a b"));
        assertEquals(SearchPosition.objectId("a b"), SearchPosition.objectId("a b", SearchMediaType.ALL));
        assertEquals(SearchMediaType.ALL, SearchPosition.type(SearchPosition.objectId("a b")));
        assertEquals("a b", SearchPosition.text(SearchPosition.objectId("a b")));
    }

    @Test
    public void differentKindsAreDifferentPositions() {
        assertFalse(SearchPosition.objectId("x", SearchMediaType.MUSIC).equals(SearchPosition.objectId("x", SearchMediaType.VIDEO)));
        assertFalse(SearchPosition.objectId("x", SearchMediaType.MUSIC).equals(SearchPosition.objectId("x")));
    }

    @Test
    public void typedTextCanNotImitateAKind() {
        // the words never contain a line break, so the text "music\nx" can not be read as the kind music
        String typed = SearchCriteria.normalized("music\nx");
        assertEquals("music x", typed);
        String id = SearchPosition.objectId(typed, SearchMediaType.ALL);
        assertEquals(SearchMediaType.ALL, SearchPosition.type(id));
        assertEquals("music x", SearchPosition.text(id));
    }

    @Test
    public void anIdThatIsNoSearchHasNoTextAndNoKind() {
        assertFalse(SearchPosition.isSearch("0"));
        assertFalse(SearchPosition.isSearch(null));
        assertNull(SearchPosition.text("42"));
        assertEquals(SearchMediaType.ALL, SearchPosition.type("42"));
        assertEquals(SearchMediaType.ALL, SearchPosition.type(null));
    }
}
