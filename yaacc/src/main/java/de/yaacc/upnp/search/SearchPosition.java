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

    /** Ends the codes of the kind of content and the fields in the id; the words of a search never contain a line break, so no text can imitate a code. */
    private static final char TYPE_END = '\n';

    /** Separates the kind of content from the fields in the codes before the text; the text itself is after {@link #TYPE_END} and may hold it. */
    private static final char FIELDS_START = ':';

    /** @param normalizedText the text, see {@link SearchCriteria#normalized}; the search is not limited to a kind of content */
    public static String objectId(String normalizedText) {
        return objectId(normalizedText, SearchMediaTypes.ALL, SearchFields.ALL);
    }

    /**
     * @param normalizedText the text, see {@link SearchCriteria#normalized}
     * @param types          the kinds of content (issue #365); {@link SearchMediaTypes#ALL} gives the id of the form without a kind
     */
    public static String objectId(String normalizedText, SearchMediaTypes types) {
        return objectId(normalizedText, types, SearchFields.ALL);
    }

    /**
     * @param normalizedText the text, see {@link SearchCriteria#normalized}
     * @param types          the kinds of content; {@link SearchMediaTypes#ALL} (or null) says none
     * @param fields         the fields to look in (issue #365); {@link SearchFields#ALL} (or null) gives the forms that existed before the fields
     */
    public static String objectId(String normalizedText, SearchMediaTypes types, SearchFields fields) {
        boolean noType = types == null || types.isAll();
        boolean noFields = fields == null || fields.isAll();
        if (noType && noFields) {
            return PREFIX + normalizedText;
        }
        String codes = (noType ? SearchMediaTypes.ALL : types).code() + (noFields ? "" : String.valueOf(FIELDS_START) + fields.code());
        return PREFIX + codes + TYPE_END + normalizedText;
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

    /** @return the codes in front of the text (the kind, perhaps with the fields), null for an id without them or one that is no search */
    private static String codes(String objectId) {
        if (!isSearch(objectId)) {
            return null;
        }
        String rest = objectId.substring(PREFIX.length());
        int end = rest.indexOf(TYPE_END);
        return end < 0 ? null : rest.substring(0, end);
    }

    /** @return the kinds of content of a search position; {@link SearchMediaTypes#ALL} for an id without a kind and for any other id */
    public static SearchMediaTypes types(String objectId) {
        String codes = codes(objectId);
        if (codes == null) {
            return SearchMediaTypes.ALL;
        }
        int fields = codes.indexOf(FIELDS_START);
        return SearchMediaTypes.fromCode(fields < 0 ? codes : codes.substring(0, fields));
    }

    /** @return the fields of a search position; {@link SearchFields#ALL} for an id without fields and for any other id */
    public static SearchFields fields(String objectId) {
        String codes = codes(objectId);
        int fields = codes == null ? -1 : codes.indexOf(FIELDS_START);
        return fields < 0 ? SearchFields.ALL : SearchFields.fromCode(codes.substring(fields + 1));
    }
}
