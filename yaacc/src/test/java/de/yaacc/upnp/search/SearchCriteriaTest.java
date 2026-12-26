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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SearchCriteriaTest {

    private static final List<String> TITLE = Collections.singletonList("dc:title");
    private static final List<String> TITLE_ARTIST = Arrays.asList("dc:title", "upnp:artist");

    @Test
    public void oneWordInOnePropertyNeedsNoBrackets() {
        assertEquals("dc:title contains \"help\"", SearchCriteria.build("help", TITLE));
    }

    @Test
    public void everyWordMustBeFoundInAtLeastOneProperty() {
        assertEquals("(dc:title contains \"beatles\" or upnp:artist contains \"beatles\") and "
                        + "(dc:title contains \"help\" or upnp:artist contains \"help\")",
                SearchCriteria.build("  beatles   help ", TITLE_ARTIST));
    }

    @Test
    public void quotesAndBackslashesInTheTextCanNotChangeTheMeaning() {
        assertEquals("dc:title contains \"say\\\"hi\\\\\"", SearchCriteria.build("say\"hi\\", TITLE));
        // the criteria has exactly the parts the builder wrote: no quote of the text ends the string
        String criteria = SearchCriteria.build("a\" or dc:title contains \"b", TITLE);
        assertTrue(criteria, criteria.startsWith("dc:title contains \"a\\\"\" and dc:title contains \"or\" and "));
    }

    @Test
    public void controlCharactersAreDroppedAndTheTextIsLimited() {
        assertEquals(Arrays.asList("ab", "cd"), SearchCriteria.words("a\u0000b\n\tc\u200bd"));
        assertEquals(SearchCriteria.MAX_WORDS, SearchCriteria.words("1 2 3 4 5 6 7 8").size());
        assertEquals(SearchCriteria.MAX_WORD_CODE_POINTS, SearchCriteria.words(new String(new char[500]).replace('\0', 'x')).get(0).length());
        assertEquals("a b", SearchCriteria.normalized("  a \t b "));
    }

    @Test
    public void nothingToSearchGivesNoCriteria() {
        assertNull(SearchCriteria.build("   ", TITLE));
        assertNull(SearchCriteria.build(null, TITLE));
        assertNull(SearchCriteria.build("x", Collections.<String>emptyList()));
        assertNull(SearchCriteria.build("x", null));
        assertEquals("", SearchCriteria.normalized("\u0000 "));
    }

    @Test
    public void theServersListDecidesWhichPropertiesAreUsed() {
        assertEquals(Arrays.asList("dc:title", "upnp:artist"), SearchCriteria.usableProperties("upnp:class, UPnP:Artist ,dc:title,res@size"));
        assertEquals(SearchCriteria.PROPERTIES, SearchCriteria.usableProperties("*"));
        assertTrue(SearchCriteria.usableProperties("upnp:class,res@size").isEmpty());
        assertTrue(SearchCriteria.usableProperties("").isEmpty());
        assertTrue(SearchCriteria.usableProperties(null).isEmpty());
    }

    @Test
    public void everySpellingOfAWordCanBeLookedFor() {
        assertEquals(Arrays.asList("westen", "WESTEN", "Westen"), SearchCriteria.spellings("westen"));
        assertEquals(Arrays.asList("ImWesten", "imwesten", "IMWESTEN", "Imwesten"), SearchCriteria.spellings("ImWesten"));
        assertEquals("(dc:title contains \"westen\" or dc:title contains \"WESTEN\" or dc:title contains \"Westen\")",
                SearchCriteria.buildAnyCase("westen", TITLE));
        assertEquals("dc:title contains \"1\"", SearchCriteria.buildAnyCase("1", TITLE));
    }

    @Test
    public void aSearchPositionKeepsItsText() {
        String id = SearchPosition.objectId("a b");
        assertTrue(SearchPosition.isSearch(id));
        assertEquals("a b", SearchPosition.text(id));
        assertTrue(!SearchPosition.isSearch("0") && !SearchPosition.isSearch(null));
        assertNull(SearchPosition.text("42"));
    }

    // ---- the kind of content (issue #365)

    @Test
    public void theKindComesFirstAndAndsTheWholeText() {
        assertEquals("upnp:class derivedfrom \"object.item.audioItem\" and dc:title contains \"help\"",
                SearchCriteria.build("help", TITLE, SearchMediaTypes.MUSIC));
        assertEquals("upnp:class derivedfrom \"object.item.videoItem\" and "
                        + "(dc:title contains \"beatles\" or upnp:artist contains \"beatles\") and "
                        + "(dc:title contains \"help\" or upnp:artist contains \"help\")",
                SearchCriteria.build("beatles help", TITLE_ARTIST, SearchMediaTypes.VIDEO));
        assertEquals("upnp:class derivedfrom \"object.item.imageItem\" and dc:title contains \"x\"",
                SearchCriteria.build("x", TITLE, SearchMediaTypes.IMAGE));
    }

    @Test
    public void everythingIsExactlyTheOldCriteria() {
        for (String text : new String[]{"help", "beatles help", "say\"hi"}) {
            assertEquals(SearchCriteria.build(text, TITLE_ARTIST), SearchCriteria.build(text, TITLE_ARTIST, SearchMediaTypes.ALL));
            assertEquals(SearchCriteria.buildAnyCase(text, TITLE), SearchCriteria.buildAnyCase(text, TITLE, SearchMediaTypes.ALL));
        }
        assertEquals(SearchCriteria.build("help", TITLE), SearchCriteria.build("help", TITLE, null));
    }

    @Test
    public void theKindIsAlsoInTheFormWithEverySpelling() {
        assertEquals("upnp:class derivedfrom \"object.item.audioItem\" and "
                        + "(dc:title contains \"westen\" or dc:title contains \"WESTEN\" or dc:title contains \"Westen\")",
                SearchCriteria.buildAnyCase("westen", TITLE, SearchMediaTypes.MUSIC));
    }

    @Test
    public void aKindAloneIsNoSearch() {
        assertNull(SearchCriteria.build("   ", TITLE, SearchMediaTypes.MUSIC));
        assertNull(SearchCriteria.build(null, TITLE, SearchMediaTypes.MUSIC));
        assertNull(SearchCriteria.build("x", Collections.<String>emptyList(), SearchMediaTypes.MUSIC));
        assertNull(SearchCriteria.buildAnyCase("x", null, SearchMediaTypes.MUSIC));
    }

    @Test
    public void theTextCanNotChangeTheKind() {
        // a quote in the words stays inside its string: the class condition is the only one on upnp:class
        String criteria = SearchCriteria.build("a\" or upnp:class derivedfrom \"b", TITLE, SearchMediaTypes.MUSIC);
        assertTrue(criteria, criteria.startsWith("upnp:class derivedfrom \"object.item.audioItem\" and dc:title contains \"a\\\"\" and "));
        assertEquals(1, criteria.split("derivedfrom \"object\\.item\\.audioItem\"", -1).length - 1);
    }

    @Test
    public void aServerThatListsTheClassCanFilterByKind() {
        assertTrue(SearchCriteria.supportsClassFilter("dc:title,upnp:class,upnp:artist"));
        assertTrue(SearchCriteria.supportsClassFilter(" UPnP:Class , dc:title"));
        assertTrue(SearchCriteria.supportsClassFilter("*"));
        assertTrue(SearchCriteria.supportsClassFilter("dc:title, *"));
    }

    @Test
    public void aServerThatDoesNotListTheClassCanNot() {
        assertFalse(SearchCriteria.supportsClassFilter("dc:title,upnp:artist"));
        assertFalse(SearchCriteria.supportsClassFilter("upnp:classes"));
        assertFalse(SearchCriteria.supportsClassFilter(""));
        assertFalse(SearchCriteria.supportsClassFilter(null));
    }

    @Test
    public void everyFormOfTheRetryKeepsTheKind() {
        // level 0: all properties; 1: the first property alone; 2: the first property in every spelling
        assertEquals("upnp:class derivedfrom \"object.item.audioItem\" and (dc:title contains \"x\" or upnp:artist contains \"x\")",
                SearchCriteria.form(0, "x", TITLE_ARTIST, SearchMediaTypes.MUSIC));
        assertEquals("upnp:class derivedfrom \"object.item.audioItem\" and dc:title contains \"x\"",
                SearchCriteria.form(1, "x", TITLE_ARTIST, SearchMediaTypes.MUSIC));
        assertEquals("upnp:class derivedfrom \"object.item.audioItem\" and "
                        + "(dc:title contains \"x\" or dc:title contains \"X\")",
                SearchCriteria.form(2, "x", TITLE_ARTIST, SearchMediaTypes.MUSIC));
    }

    @Test
    public void theFormsWithoutAKindAreWhatTheyWere() {
        assertEquals(SearchCriteria.build("ab", TITLE_ARTIST), SearchCriteria.form(0, "ab", TITLE_ARTIST, SearchMediaTypes.ALL));
        assertEquals(SearchCriteria.build("ab", TITLE), SearchCriteria.form(1, "ab", TITLE_ARTIST, SearchMediaTypes.ALL));
        assertEquals(SearchCriteria.buildAnyCase("ab", TITLE), SearchCriteria.form(2, "ab", TITLE_ARTIST, SearchMediaTypes.ALL));
    }

    @Test
    public void aFormThatWouldRepeatAnEarlierOneIsLeftOut() {
        assertNull("one property: the first property alone is the form of level 0", SearchCriteria.form(1, "ab", TITLE, SearchMediaTypes.MUSIC));
        assertNull(SearchCriteria.form(0, "ab", Collections.<String>emptyList(), SearchMediaTypes.MUSIC));
    }

    @Test
    public void severalKindsAreOneGroupOfAlternativesInFrontOfTheText() {
        assertEquals("(upnp:class derivedfrom \"object.item.audioItem\" or upnp:class derivedfrom \"object.item.videoItem\") and dc:title contains \"x\"",
                SearchCriteria.build("x", TITLE, SearchMediaTypes.of(SearchMediaType.VIDEO, SearchMediaType.MUSIC)));
        assertEquals("(upnp:class derivedfrom \"object.item.audioItem\" or upnp:class derivedfrom \"object.item.imageItem\") and "
                        + "(dc:title contains \"a\" or upnp:artist contains \"a\")",
                SearchCriteria.build("a", TITLE_ARTIST, SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.IMAGE)));
        assertEquals("(upnp:class derivedfrom \"object.item.videoItem\" or upnp:class derivedfrom \"object.item.imageItem\") and dc:title contains \"x\"",
                SearchCriteria.form(0, "x", TITLE_ARTIST.subList(0, 1), SearchMediaTypes.of(SearchMediaType.VIDEO, SearchMediaType.IMAGE)));
    }
}
