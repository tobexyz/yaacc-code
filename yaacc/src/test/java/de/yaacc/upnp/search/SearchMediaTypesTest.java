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

/** The kinds of content a search is limited to, as a choice of several (issue #365): music, videos, pictures; all three is no limit. */
public class SearchMediaTypesTest {

    @Test
    public void theConstantsAreTheChoicesOfOneKindAndOfAll() {
        assertEquals(SearchMediaTypes.of(SearchMediaType.MUSIC), SearchMediaTypes.MUSIC);
        assertEquals(SearchMediaTypes.of(SearchMediaType.VIDEO), SearchMediaTypes.VIDEO);
        assertEquals(SearchMediaTypes.of(SearchMediaType.IMAGE), SearchMediaTypes.IMAGE);
        assertEquals(SearchMediaTypes.of(SearchMediaType.values()), SearchMediaTypes.ALL);
        assertTrue(SearchMediaTypes.ALL.isAll());
        assertFalse(SearchMediaTypes.MUSIC.isAll());
        assertFalse(SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.VIDEO).isAll());
    }

    @Test
    public void aChoiceOfNoKindIsEveryKind() {
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.of());
    }

    @Test
    public void theNewSearchStartsWithMusic() {
        assertEquals(SearchMediaTypes.MUSIC, SearchMediaTypes.DEFAULT);
    }

    @Test
    public void theCodesAreStableBecauseTheyAreStored() {
        assertEquals("music", SearchMediaTypes.MUSIC.code());
        assertEquals("video", SearchMediaTypes.VIDEO.code());
        assertEquals("image", SearchMediaTypes.IMAGE.code());
        assertEquals("music,video", SearchMediaTypes.of(SearchMediaType.VIDEO, SearchMediaType.MUSIC).code());
        assertEquals("all", SearchMediaTypes.ALL.code());
    }

    @Test
    public void theCodeComesBackAsTheSameChoice() {
        for (SearchMediaTypes choice : new SearchMediaTypes[]{SearchMediaTypes.ALL, SearchMediaTypes.MUSIC, SearchMediaTypes.VIDEO,
                SearchMediaTypes.IMAGE, SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.IMAGE),
                SearchMediaTypes.of(SearchMediaType.VIDEO, SearchMediaType.IMAGE)}) {
            assertEquals(choice.code(), choice, SearchMediaTypes.fromCode(choice.code()));
        }
    }

    @Test
    public void aMissingOrUnusableCodeMeansEveryKindAndAnUnknownPartIsLeftOut() {
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.fromCode(null));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.fromCode(""));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.fromCode("podcast"));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.fromCode(","));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.fromCode("all"));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.fromCode("all,music"));
        assertEquals(SearchMediaTypes.VIDEO, SearchMediaTypes.fromCode("podcast,video"));
        assertEquals("music,image", SearchMediaTypes.fromCode("image,music,image").code());
    }

    @Test
    public void aStoredChoiceOfTheOldVersionStillMeansWhatItMeant() {
        // the version before the choice of several wrote one code
        assertEquals(SearchMediaTypes.MUSIC, SearchMediaTypes.fromCode("music"));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.fromCode("all"));
    }

    @Test
    public void nothingStoredOrNothingUsableIsTheDefaultOfTheDialogButAStoredEverythingIsKept() {
        assertEquals(SearchMediaTypes.MUSIC, SearchMediaTypes.fromPreference(null));
        assertEquals(SearchMediaTypes.MUSIC, SearchMediaTypes.fromPreference(""));
        assertEquals(SearchMediaTypes.MUSIC, SearchMediaTypes.fromPreference("podcast"));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.fromPreference("all"));
        assertEquals(SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.VIDEO), SearchMediaTypes.fromPreference("video,music"));
        assertEquals(SearchMediaTypes.IMAGE, SearchMediaTypes.fromPreference("image"));
    }

    @Test
    public void theClassesAreThoseOfTheChosenKindsInTheFixedOrder() {
        assertEquals(Arrays.asList("object.item.audioItem"), SearchMediaTypes.MUSIC.classes());
        assertEquals(Arrays.asList("object.item.audioItem", "object.item.videoItem"),
                SearchMediaTypes.of(SearchMediaType.VIDEO, SearchMediaType.MUSIC).classes());
        assertEquals(Arrays.asList("object.item.audioItem", "object.item.videoItem", "object.item.imageItem"), SearchMediaTypes.ALL.classes());
    }

    @Test
    public void aChoiceTheServerCanNotApplyIsNotUsed() {
        assertEquals(SearchMediaTypes.MUSIC, SearchMediaTypes.MUSIC.usedWhen(Boolean.TRUE));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.MUSIC.usedWhen(Boolean.FALSE));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.VIDEO.usedWhen(null));
        assertEquals(SearchMediaTypes.ALL, SearchMediaTypes.ALL.usedWhen(Boolean.TRUE));
        SearchMediaTypes two = SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.IMAGE);
        assertEquals(two, two.usedWhen(Boolean.TRUE));
    }

    @Test
    public void differentChoicesAreDifferent() {
        assertNotEquals(SearchMediaTypes.MUSIC, SearchMediaTypes.VIDEO);
        assertNotEquals(SearchMediaTypes.MUSIC, SearchMediaTypes.ALL);
        assertEquals(SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.VIDEO).hashCode(),
                SearchMediaTypes.of(SearchMediaType.VIDEO, SearchMediaType.MUSIC).hashCode());
        assertTrue(SearchMediaTypes.of(SearchMediaType.MUSIC, SearchMediaType.VIDEO).contains(SearchMediaType.VIDEO));
        assertFalse(SearchMediaTypes.MUSIC.contains(SearchMediaType.VIDEO));
    }
}
