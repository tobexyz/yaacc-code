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
    public void aTypedPositionKeepsItsTextAndItsKinds() {
        for (SearchMediaTypes type : new SearchMediaTypes[]{SearchMediaTypes.ALL, SearchMediaTypes.MUSIC, SearchMediaTypes.VIDEO, SearchMediaTypes.IMAGE, SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.VIDEO)}) {
            String id = SearchPosition.objectId("beatles help", type);
            assertTrue(SearchPosition.isSearch(id));
            assertEquals("beatles help", SearchPosition.text(id));
            assertEquals(type, SearchPosition.types(id));
        }
    }

    @Test
    public void anIdWithoutATypeMeansEverythingAndIsTheOldForm() {
        assertEquals(SearchPosition.PREFIX + "a b", SearchPosition.objectId("a b"));
        assertEquals(SearchPosition.objectId("a b"), SearchPosition.objectId("a b", SearchMediaTypes.ALL));
        assertEquals(SearchMediaTypes.ALL, SearchPosition.types(SearchPosition.objectId("a b")));
        assertEquals("a b", SearchPosition.text(SearchPosition.objectId("a b")));
    }

    @Test
    public void differentKindsAreDifferentPositions() {
        assertFalse(SearchPosition.objectId("x", SearchMediaTypes.MUSIC).equals(SearchPosition.objectId("x", SearchMediaTypes.VIDEO)));
        assertFalse(SearchPosition.objectId("x", SearchMediaTypes.MUSIC).equals(SearchPosition.objectId("x")));
    }

    @Test
    public void typedTextCanNotImitateAKind() {
        // the words never contain a line break, so the text "music\nx" can not be read as the kind music
        String typed = SearchCriteria.normalized("music\nx");
        assertEquals("music x", typed);
        String id = SearchPosition.objectId(typed, SearchMediaTypes.ALL);
        assertEquals(SearchMediaTypes.ALL, SearchPosition.types(id));
        assertEquals("music x", SearchPosition.text(id));
    }

    @Test
    public void anIdThatIsNoSearchHasNoTextAndNoKind() {
        assertFalse(SearchPosition.isSearch("0"));
        assertFalse(SearchPosition.isSearch(null));
        assertNull(SearchPosition.text("42"));
        assertEquals(SearchMediaTypes.ALL, SearchPosition.types("42"));
        assertEquals(SearchMediaTypes.ALL, SearchPosition.types(null));
    }

    @Test
    public void thePositionKeepsTheChosenFields() {
        for (SearchMediaTypes type : new SearchMediaTypes[]{SearchMediaTypes.ALL, SearchMediaTypes.MUSIC, SearchMediaTypes.VIDEO, SearchMediaTypes.IMAGE, SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.VIDEO)}) {
            SearchFields fields = SearchFields.of(SearchField.TITLE, SearchField.ALBUM);
            String id = SearchPosition.objectId("beatles help", type, fields);
            assertTrue(SearchPosition.isSearch(id));
            assertEquals("beatles help", SearchPosition.text(id));
            assertEquals(type, SearchPosition.types(id));
            assertEquals(fields, SearchPosition.fields(id));
        }
    }

    @Test
    public void everyFieldIsTheOldFormAndNeedsNoCode() {
        assertEquals(SearchPosition.objectId("a b"), SearchPosition.objectId("a b", SearchMediaTypes.ALL, SearchFields.ALL));
        assertEquals(SearchPosition.objectId("a b", SearchMediaTypes.MUSIC), SearchPosition.objectId("a b", SearchMediaTypes.MUSIC, SearchFields.ALL));
        assertEquals(SearchPosition.objectId("a b"), SearchPosition.objectId("a b", SearchMediaTypes.ALL, null));
        assertEquals(SearchFields.ALL, SearchPosition.fields(SearchPosition.objectId("a b")));
        assertEquals(SearchFields.ALL, SearchPosition.fields(SearchPosition.objectId("a b", SearchMediaTypes.VIDEO)));
    }

    @Test
    public void differentFieldsAreDifferentPositions() {
        String title = SearchPosition.objectId("x", SearchMediaTypes.ALL, SearchFields.of(SearchField.TITLE));
        String artist = SearchPosition.objectId("x", SearchMediaTypes.ALL, SearchFields.of(SearchField.ARTIST));
        assertFalse(title.equals(artist));
        assertFalse(title.equals(SearchPosition.objectId("x")));
        assertFalse(SearchPosition.objectId("x", SearchMediaTypes.MUSIC, SearchFields.of(SearchField.TITLE)).equals(
                SearchPosition.objectId("x", SearchMediaTypes.MUSIC)));
    }

    @Test
    public void fieldsWithoutAKindAreReadBack() {
        String id = SearchPosition.objectId("a b", SearchMediaTypes.ALL, SearchFields.of(SearchField.ARTIST));
        assertEquals(SearchMediaTypes.ALL, SearchPosition.types(id));
        assertEquals(SearchFields.of(SearchField.ARTIST), SearchPosition.fields(id));
        assertEquals("a b", SearchPosition.text(id));
    }

    @Test
    public void aColonInTheTextIsText() {
        String plain = SearchPosition.objectId("title:artist", SearchMediaTypes.ALL);
        assertEquals("title:artist", SearchPosition.text(plain));
        assertEquals(SearchFields.ALL, SearchPosition.fields(plain));
        String typed = SearchPosition.objectId("music:title", SearchMediaTypes.VIDEO, SearchFields.of(SearchField.ALBUM));
        assertEquals("music:title", SearchPosition.text(typed));
        assertEquals(SearchMediaTypes.VIDEO, SearchPosition.types(typed));
        assertEquals(SearchFields.of(SearchField.ALBUM), SearchPosition.fields(typed));
    }

    @Test
    public void anOldIdOfAKindStillMeansAllFields() {
        // the form that the version before the fields wrote
        assertEquals(SearchFields.ALL, SearchPosition.fields(SearchPosition.PREFIX + "music\nbeatles"));
        assertEquals(SearchMediaTypes.MUSIC, SearchPosition.types(SearchPosition.PREFIX + "music\nbeatles"));
    }

    @Test
    public void anIdThatIsNoSearchHasAllFields() {
        assertEquals(SearchFields.ALL, SearchPosition.fields("42"));
        assertEquals(SearchFields.ALL, SearchPosition.fields(null));
    }

    @Test
    public void severalKindsAreOnePositionAndOtherChoicesAreOtherPositions() {
        SearchMediaTypes two = SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.VIDEO);
        String id = SearchPosition.objectId("x", two);
        assertEquals(SearchPosition.PREFIX + "music,video\nx", id);
        assertEquals(two, SearchPosition.types(id));
        assertEquals("x", SearchPosition.text(id));
        assertFalse(id.equals(SearchPosition.objectId("x", SearchMediaTypes.MUSIC)));
        assertFalse(id.equals(SearchPosition.objectId("x", SearchMediaTypes.VIDEO)));
        assertEquals(two, SearchPosition.types(SearchPosition.objectId("x", two, SearchFields.of(SearchField.TITLE))));
    }

    @Test
    public void everyKindWithFieldsNeedsTheCodeAllAndTheOldIdOfAKindStillMeansThatKind() {
        String id = SearchPosition.objectId("x", SearchMediaTypes.ALL, SearchFields.of(SearchField.TITLE));
        assertEquals(SearchPosition.PREFIX + "all:title\nx", id);
        assertEquals(SearchMediaTypes.ALL, SearchPosition.types(id));
        assertEquals(SearchMediaTypes.VIDEO, SearchPosition.types(SearchPosition.PREFIX + "video\nbeatles"));
    }
}
