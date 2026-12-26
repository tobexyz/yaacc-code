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

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The fields a search looks in (issue #365): a non-empty choice among {@link SearchField}. Immutable, pure Java. {@link #ALL} is what the
 * search was before the choice existed and is what a missing or unusable stored value means.
 */
public final class SearchFields {

    /** Every field: no limit, the form that needs no code in a position id. */
    public static final SearchFields ALL = new SearchFields(EnumSet.allOf(SearchField.class));

    /** What the dialog offers when the user has not chosen yet: the title alone is the cheapest search for a server. */
    public static final SearchFields DEFAULT = new SearchFields(EnumSet.of(SearchField.TITLE));

    private final Set<SearchField> fields;

    private SearchFields(Set<SearchField> fields) {
        this.fields = Collections.unmodifiableSet(fields);
    }

    /** @return the choice of these fields; every field if there is none */
    public static SearchFields of(SearchField... fields) {
        if (fields == null || fields.length == 0) {
            return ALL;
        }
        EnumSet<SearchField> set = EnumSet.noneOf(SearchField.class);
        Collections.addAll(set, fields);
        return new SearchFields(set);
    }

    /** @return the choice with the code of {@link #code()}; every field for a missing code or one without a known field, an unknown part is left out */
    public static SearchFields fromCode(String code) {
        if (code == null || code.isEmpty()) {
            return ALL;
        }
        EnumSet<SearchField> set = EnumSet.noneOf(SearchField.class);
        for (String part : code.split(",")) {
            for (SearchField field : SearchField.values()) {
                if (field.code().equals(part)) {
                    set.add(field);
                }
            }
        }
        return set.isEmpty() ? ALL : new SearchFields(set);
    }

    /** @return the stored choice of the dialog: {@link #DEFAULT} if nothing usable is stored, else {@link #fromCode} */
    public static SearchFields fromPreference(String code) {
        if (code == null || code.isEmpty()) {
            return DEFAULT;
        }
        for (SearchField field : SearchField.values()) {
            for (String part : code.split(",")) {
                if (field.code().equals(part)) {
                    return fromCode(code);
                }
            }
        }
        return DEFAULT;
    }

    /** @return the fields the server can search; every field if it can search none (nothing to compare with) */
    public static SearchFields searchableOn(List<String> usable) {
        EnumSet<SearchField> set = EnumSet.noneOf(SearchField.class);
        for (SearchField field : SearchField.values()) {
            if (field.searchableOn(usable)) {
                set.add(field);
            }
        }
        return set.isEmpty() ? ALL : new SearchFields(set);
    }

    /** @return the codes of the fields in the fixed order, separated by commas */
    public String code() {
        StringBuilder code = new StringBuilder();
        for (SearchField field : fields) {
            if (code.length() > 0) {
                code.append(',');
            }
            code.append(field.code());
        }
        return code.toString();
    }

    public boolean isAll() {
        return fields.size() == SearchField.values().length;
    }

    public boolean contains(SearchField field) {
        return fields.contains(field);
    }

    /** @return the fields in their fixed order */
    public Set<SearchField> fields() {
        return fields;
    }

    /**
     * @param usable the properties the server can search, in the order of the server's list
     * @return the properties of the chosen fields that the server can search, in the order of {@code usable}; empty if there is none
     */
    public List<String> restrict(List<String> usable) {
        if (usable == null) {
            return Collections.emptyList();
        }
        List<String> chosen = new ArrayList<>();
        for (String property : usable) {
            for (SearchField field : fields) {
                if (field.properties().contains(property)) {
                    chosen.add(property);
                    break;
                }
            }
        }
        return chosen;
    }

    /**
     * The choice as it is really searched on a server: the chosen fields that the server can search; if there is none of them, the fields it
     * can search (a search is never empty because of a choice that the server can not do); and {@link #ALL} if that is everything the server
     * can search, so that the position id of such a search is the short one and the title of the results does not list fields.
     */
    public SearchFields resolve(List<String> usable) {
        SearchFields searchable = searchableOn(usable);
        EnumSet<SearchField> set = EnumSet.noneOf(SearchField.class);
        for (SearchField field : fields) {
            if (searchable.contains(field)) {
                set.add(field);
            }
        }
        SearchFields used = set.isEmpty() ? searchable : new SearchFields(set);
        return used.equals(searchable) ? ALL : used;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof SearchFields && fields.equals(((SearchFields) other).fields);
    }

    @Override
    public int hashCode() {
        return fields.hashCode();
    }

    @Override
    public String toString() {
        return code();
    }
}
