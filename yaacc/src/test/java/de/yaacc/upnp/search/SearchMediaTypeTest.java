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
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** The kinds of content a search can be limited to (issue #365). */
public class SearchMediaTypeTest {

    @Test
    public void everyKindHasItsUpnpClass() {
        assertNull(SearchMediaType.ALL.upnpClass());
        assertEquals("object.item.audioItem", SearchMediaType.MUSIC.upnpClass());
        assertEquals("object.item.videoItem", SearchMediaType.VIDEO.upnpClass());
        assertEquals("object.item.imageItem", SearchMediaType.IMAGE.upnpClass());
    }

    @Test
    public void theCodeComesBackAsTheSameKind() {
        for (SearchMediaType type : SearchMediaType.values()) {
            assertEquals(type, SearchMediaType.fromCode(type.code()));
        }
    }

    @Test
    public void anUnknownOrMissingCodeMeansEverything() {
        assertEquals(SearchMediaType.ALL, SearchMediaType.fromCode(null));
        assertEquals(SearchMediaType.ALL, SearchMediaType.fromCode(""));
        assertEquals(SearchMediaType.ALL, SearchMediaType.fromCode("podcast"));
        assertEquals(SearchMediaType.ALL, SearchMediaType.fromCode("MUSIC "));
    }

    @Test
    public void theCodesAreStableBecauseTheyAreStored() {
        assertEquals("all", SearchMediaType.ALL.code());
        assertEquals("music", SearchMediaType.MUSIC.code());
        assertEquals("video", SearchMediaType.VIDEO.code());
        assertEquals("image", SearchMediaType.IMAGE.code());
    }

    @Test
    public void everythingCanAlwaysBeChosenTheOthersOnlyWhereTheServerFilters() {
        for (SearchMediaType type : SearchMediaType.values()) {
            boolean limited = type != SearchMediaType.ALL;
            assertEquals(type.name(), true, type.selectableWhen(Boolean.TRUE));
            assertEquals(type.name(), !limited, type.selectableWhen(Boolean.FALSE));
            assertEquals(type.name() + " while the server is still asked", !limited, type.selectableWhen(null));
        }
    }

    @Test
    public void aKindThatTheServerCanNotFilterIsNotUsed() {
        assertEquals(SearchMediaType.MUSIC, SearchMediaType.MUSIC.usedWhen(Boolean.TRUE));
        assertEquals(SearchMediaType.ALL, SearchMediaType.MUSIC.usedWhen(Boolean.FALSE));
        assertEquals(SearchMediaType.ALL, SearchMediaType.VIDEO.usedWhen(null));
        assertEquals(SearchMediaType.ALL, SearchMediaType.ALL.usedWhen(Boolean.TRUE));
    }
}
