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

/**
 * The place "search results" in the navigation of the folder list (issue #336): a position whose object id is not an id of the
 * server but the search text behind a prefix that the browse code recognises; it is loaded with a search from the root of the
 * server instead of a browse of a folder. Pure Java.
 */
public final class SearchPosition {

    /** Starts the object id of a search position; a server id does not start with it in practice. */
    public static final String PREFIX = "yaacc-search:";

    private SearchPosition() {
    }

    /** Ends the code of the kind of content in the id; the words of a search never contain a line break, so no text can imitate a kind. */
    private static final char TYPE_END = '\n';

    /** @param normalizedText the text, see {@link SearchCriteria#normalized}; the search is not limited to a kind of content */
    public static String objectId(String normalizedText) {
        return objectId(normalizedText, SearchMediaType.ALL);
    }

    /**
     * @param normalizedText the text, see {@link SearchCriteria#normalized}
     * @param type           the kind of content (issue #365); {@link SearchMediaType#ALL} gives the id of the form without a kind
     */
    public static String objectId(String normalizedText, SearchMediaType type) {
        if (type == null || type == SearchMediaType.ALL) {
            return PREFIX + normalizedText;
        }
        return PREFIX + type.code() + TYPE_END + normalizedText;
    }

    public static boolean isSearch(String objectId) {
        return objectId != null && objectId.startsWith(PREFIX);
    }

    /** @return the search text of a search position, null for any other object id */
    public static String text(String objectId) {
        if (!isSearch(objectId)) {
            return null;
        }
        String rest = objectId.substring(PREFIX.length());
        int end = rest.indexOf(TYPE_END);
        return end < 0 ? rest : rest.substring(end + 1);
    }

    /** @return the kind of content of a search position; {@link SearchMediaType#ALL} for an id without a kind and for any other id */
    public static SearchMediaType type(String objectId) {
        if (!isSearch(objectId)) {
            return SearchMediaType.ALL;
        }
        String rest = objectId.substring(PREFIX.length());
        int end = rest.indexOf(TYPE_END);
        return end < 0 ? SearchMediaType.ALL : SearchMediaType.fromCode(rest.substring(0, end));
    }
}
