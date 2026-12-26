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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A place a free text is looked for (issue #365): the user chooses among title, artist, album and the rest, so that the server scans fewer
 * properties. Pure Java. The properties of all fields together are exactly {@link SearchCriteria#PROPERTIES}; the code is what is stored in
 * the preferences and in the id of a search position.
 */
public enum SearchField {
    TITLE("title", "dc:title"),
    ARTIST("artist", "upnp:artist"),
    ALBUM("album", "upnp:album"),
    /** The creator, the genre and the description: rarely what is meant, and the most expensive to ask for on a large server. */
    OTHER("other", "dc:creator", "upnp:genre", "dc:description");

    private final String code;
    private final List<String> properties;

    SearchField(String code, String... properties) {
        this.code = code;
        this.properties = Collections.unmodifiableList(Arrays.asList(properties));
    }

    /** @return the stable text of this field, for the preferences and the position id */
    public String code() {
        return code;
    }

    /** @return the ContentDirectory properties this field stands for, in the order of {@link SearchCriteria} */
    public List<String> properties() {
        return properties;
    }

    /**
     * @param usable the properties the server can search, see {@link SearchCriteria#usableProperties}
     * @return true if the server can search at least one property of this field: only then the field can be chosen
     */
    public boolean searchableOn(List<String> usable) {
        if (usable == null) {
            return false;
        }
        for (String property : properties) {
            if (usable.contains(property)) {
                return true;
            }
        }
        return false;
    }
}
