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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** The properties a free text is looked for in, chosen by the user (issue #365): title, artist, album, other. */
public class SearchFieldsTest {

    /** What a server that can search everything lists, in the order of {@link SearchCriteria}. */
    private static final List<String> FULL = Arrays.asList("dc:title", "upnp:artist", "upnp:album", "dc:creator", "upnp:genre", "dc:description");

    @Test
    public void everyFieldHasItsProperties() {
        assertEquals(Collections.singletonList("dc:title"), SearchField.TITLE.properties());
        assertEquals(Collections.singletonList("upnp:artist"), SearchField.ARTIST.properties());
        assertEquals(Collections.singletonList("upnp:album"), SearchField.ALBUM.properties());
        assertEquals(Arrays.asList("dc:creator", "upnp:genre", "dc:description"), SearchField.OTHER.properties());
    }

    @Test
    public void theFieldsTogetherAreExactlyThePropertiesOfASearch() {
        // a property that belongs to no field could never be searched; one in two fields would be asked twice
        java.util.List<String> all = new java.util.ArrayList<>();
        for (SearchField field : SearchField.values()) {
            all.addAll(field.properties());
        }
        assertEquals(FULL, all);
        assertEquals(SearchCriteria.PROPERTIES, all);
    }

    @Test
    public void theCodesAreStableBecauseTheyAreStored() {
        assertEquals("title", SearchField.TITLE.code());
        assertEquals("artist", SearchField.ARTIST.code());
        assertEquals("album", SearchField.ALBUM.code());
        assertEquals("other", SearchField.OTHER.code());
        assertEquals("title,artist,album,other", SearchFields.ALL.code());
    }

    @Test
    public void theCodeComesBackAsTheSameChoice() {
        SearchFields choice = SearchFields.of(SearchField.ALBUM, SearchField.TITLE);
        assertEquals("title,album", choice.code());
        assertEquals(choice, SearchFields.fromCode(choice.code()));
        assertEquals(SearchFields.ALL, SearchFields.fromCode(SearchFields.ALL.code()));
        assertTrue(SearchFields.fromCode("artist").contains(SearchField.ARTIST));
        assertFalse(SearchFields.fromCode("artist").contains(SearchField.TITLE));
    }

    @Test
    public void aMissingOrUnusableCodeMeansEveryField() {
        assertEquals(SearchFields.ALL, SearchFields.fromCode(null));
        assertEquals(SearchFields.ALL, SearchFields.fromCode(""));
        assertEquals(SearchFields.ALL, SearchFields.fromCode("nothing,at,all"));
        assertEquals(SearchFields.ALL, SearchFields.fromCode(","));
    }

    @Test
    public void anUnknownPartOfACodeIsLeftOutAndTheOrderIsTheFixedOne() {
        assertEquals(SearchFields.of(SearchField.TITLE), SearchFields.fromCode("podcast,title"));
        assertEquals("title,artist", SearchFields.fromCode("artist,title,artist").code());
    }

    @Test
    public void aChoiceOfNoFieldIsEveryField() {
        assertEquals(SearchFields.ALL, SearchFields.of());
        assertTrue(SearchFields.ALL.isAll());
        assertFalse(SearchFields.of(SearchField.TITLE).isAll());
        assertTrue(SearchFields.of(SearchField.values()).isAll());
    }

    @Test
    public void onlyTheChosenPropertiesAreUsedInTheOrderOfTheServersList() {
        assertEquals(Collections.singletonList("dc:title"), SearchFields.of(SearchField.TITLE).restrict(FULL));
        assertEquals(Arrays.asList("dc:title", "upnp:album"), SearchFields.of(SearchField.ALBUM, SearchField.TITLE).restrict(FULL));
        assertEquals(Arrays.asList("dc:creator", "upnp:genre", "dc:description"), SearchFields.of(SearchField.OTHER).restrict(FULL));
        assertEquals(FULL, SearchFields.ALL.restrict(FULL));
        assertEquals(Arrays.asList("upnp:album", "dc:title"), SearchFields.of(SearchField.TITLE, SearchField.ALBUM).restrict(Arrays.asList("upnp:album", "dc:title")));
    }

    @Test
    public void aPropertyTheServerCanNotSearchIsNotUsedAndNothingRemainsIfNoneOfTheChoiceIsLeft() {
        List<String> titleOnly = Collections.singletonList("dc:title");
        assertEquals(titleOnly, SearchFields.of(SearchField.TITLE, SearchField.ARTIST).restrict(titleOnly));
        assertTrue(SearchFields.of(SearchField.ARTIST).restrict(titleOnly).isEmpty());
        assertTrue(SearchFields.ALL.restrict(Collections.<String>emptyList()).isEmpty());
        assertTrue(SearchFields.of(SearchField.TITLE).restrict(null).isEmpty());
    }

    @Test
    public void aFieldCanBeChosenWhereTheServerSearchesAtLeastOneOfItsProperties() {
        assertTrue(SearchField.TITLE.searchableOn(FULL));
        assertTrue(SearchField.OTHER.searchableOn(Collections.singletonList("upnp:genre")));
        assertFalse(SearchField.OTHER.searchableOn(Arrays.asList("dc:title", "upnp:artist")));
        assertFalse(SearchField.ALBUM.searchableOn(Collections.<String>emptyList()));
        assertFalse(SearchField.ALBUM.searchableOn(null));
    }

    @Test
    public void theFieldsOfAServerAreThoseItCanSearch() {
        assertEquals(SearchFields.ALL, SearchFields.searchableOn(FULL));
        assertEquals(SearchFields.of(SearchField.TITLE, SearchField.ARTIST), SearchFields.searchableOn(Arrays.asList("dc:title", "upnp:artist")));
        assertEquals(SearchFields.ALL, SearchFields.searchableOn(Collections.<String>emptyList()));
    }

    @Test
    public void theChoiceIsReducedToWhatTheServerCanSearch() {
        // artist and title wanted, the server has no artist: only the title is searched (the server also has the album, so it is not "everything")
        List<String> serverWithoutArtist = Arrays.asList("dc:title", "upnp:album");
        assertEquals(SearchFields.of(SearchField.TITLE), SearchFields.of(SearchField.TITLE, SearchField.ARTIST).resolve(serverWithoutArtist));
    }

    @Test
    public void aChoiceThatIsEverythingTheServerCanSearchIsTheDefaultChoice() {
        // so that the position id of such a search is the short one, and the title of the results does not list fields
        assertEquals(SearchFields.ALL, SearchFields.of(SearchField.TITLE, SearchField.ARTIST).resolve(Arrays.asList("dc:title", "upnp:artist")));
        assertEquals(SearchFields.ALL, SearchFields.ALL.resolve(Collections.singletonList("dc:title")));
        assertEquals(SearchFields.ALL, SearchFields.of(SearchField.TITLE).resolve(Collections.singletonList("dc:title")));
        assertEquals(SearchFields.of(SearchField.TITLE), SearchFields.of(SearchField.TITLE).resolve(FULL));
    }

    @Test
    public void aChoiceTheServerCanNotDoAtAllFallsBackToWhatItCanSearch() {
        // never an empty search for a choice that the dialog should not have offered (a stored choice, another server)
        List<String> titleAndArtist = Arrays.asList("dc:title", "upnp:artist");
        assertEquals(SearchFields.ALL, SearchFields.of(SearchField.OTHER).resolve(titleAndArtist));
        assertEquals(SearchFields.ALL, SearchFields.of(SearchField.ALBUM, SearchField.OTHER).resolve(titleAndArtist));
    }

    @Test
    public void theCriteriaAskOnlyTheChosenProperties() {
        List<String> chosen = SearchFields.of(SearchField.TITLE, SearchField.ARTIST).restrict(FULL);
        assertEquals("(dc:title contains \"westen\" or upnp:artist contains \"westen\")", SearchCriteria.build("westen", chosen));
        assertEquals("dc:title contains \"westen\"", SearchCriteria.build("westen", SearchFields.of(SearchField.TITLE).restrict(FULL)));
        assertEquals("upnp:class derivedfrom \"object.item.audioItem\" and (upnp:artist contains \"a\" or upnp:album contains \"a\")",
                SearchCriteria.build("a", SearchFields.of(SearchField.ARTIST, SearchField.ALBUM).restrict(FULL), SearchMediaTypes.MUSIC));
    }

    @Test
    public void differentChoicesAreDifferent() {
        assertNotEquals(SearchFields.of(SearchField.TITLE), SearchFields.of(SearchField.ARTIST));
        assertNotEquals(SearchFields.of(SearchField.TITLE), SearchFields.ALL);
        assertEquals(SearchFields.of(SearchField.TITLE, SearchField.ARTIST).hashCode(), SearchFields.of(SearchField.ARTIST, SearchField.TITLE).hashCode());
    }

    @Test
    public void theNewSearchStartsWithTheTitleOnly() {
        assertEquals(SearchFields.of(SearchField.TITLE), SearchFields.DEFAULT);
    }

    @Test
    public void nothingStoredOrNothingUsableIsTheDefaultOfTheDialogButAStoredChoiceIsKept() {
        assertEquals(SearchFields.DEFAULT, SearchFields.fromPreference(null));
        assertEquals(SearchFields.DEFAULT, SearchFields.fromPreference(""));
        assertEquals(SearchFields.DEFAULT, SearchFields.fromPreference("nothing,at,all"));
        assertEquals(SearchFields.ALL, SearchFields.fromPreference(SearchFields.ALL.code()));
        assertEquals(SearchFields.of(SearchField.ARTIST, SearchField.ALBUM), SearchFields.fromPreference("album,artist"));
    }
}
