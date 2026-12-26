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

/** The single kinds of content a search can be limited to (issue #365). */
public class SearchMediaTypeTest {

    @Test
    public void everyKindHasItsUpnpClass() {
        assertEquals("object.item.audioItem", SearchMediaType.MUSIC.upnpClass());
        assertEquals("object.item.videoItem", SearchMediaType.VIDEO.upnpClass());
        assertEquals("object.item.imageItem", SearchMediaType.IMAGE.upnpClass());
        assertEquals(3, SearchMediaType.values().length);
    }

    @Test
    public void theCodesAreStableBecauseTheyAreStored() {
        assertEquals("music", SearchMediaType.MUSIC.code());
        assertEquals("video", SearchMediaType.VIDEO.code());
        assertEquals("image", SearchMediaType.IMAGE.code());
    }

    @Test
    public void theCodeComesBackAsTheSameKindAndAnUnknownCodeIsNone() {
        for (SearchMediaType type : SearchMediaType.values()) {
            assertEquals(type, SearchMediaType.fromCode(type.code()));
        }
        assertNull(SearchMediaType.fromCode(null));
        assertNull(SearchMediaType.fromCode(""));
        assertNull(SearchMediaType.fromCode("podcast"));
        assertNull(SearchMediaType.fromCode("MUSIC "));
        assertNull(SearchMediaType.fromCode("all"));
    }
}
