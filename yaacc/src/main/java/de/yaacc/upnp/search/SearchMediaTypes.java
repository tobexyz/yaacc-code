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
 * The kinds of content a search is limited to (issue #365): a non-empty choice among {@link SearchMediaType}. Immutable, pure Java.
 * {@link #ALL} (every kind ticked) is no limit at all: no class condition is sent, so the search is what it was before the choice existed
 * (and also finds folders and other objects).
 */
public final class SearchMediaTypes {

    public static final SearchMediaTypes MUSIC = new SearchMediaTypes(EnumSet.of(SearchMediaType.MUSIC));
    public static final SearchMediaTypes VIDEO = new SearchMediaTypes(EnumSet.of(SearchMediaType.VIDEO));
    public static final SearchMediaTypes IMAGE = new SearchMediaTypes(EnumSet.of(SearchMediaType.IMAGE));
    /** Every kind: no limit, the form that needs no class condition. */
    public static final SearchMediaTypes ALL = new SearchMediaTypes(EnumSet.allOf(SearchMediaType.class));
    /** What the dialog offers when the user has not chosen yet. */
    public static final SearchMediaTypes DEFAULT = MUSIC;

    /** The code of {@link #ALL}; also what the versions before the choice of several wrote for "everything". */
    private static final String ALL_CODE = "all";

    private final Set<SearchMediaType> types;

    private SearchMediaTypes(Set<SearchMediaType> types) {
        this.types = Collections.unmodifiableSet(types);
    }

    /** @return the choice of these kinds; every kind if there is none */
    public static SearchMediaTypes of(SearchMediaType... types) {
        if (types == null || types.length == 0) {
            return ALL;
        }
        EnumSet<SearchMediaType> set = EnumSet.noneOf(SearchMediaType.class);
        Collections.addAll(set, types);
        return new SearchMediaTypes(set);
    }

    /**
     * @return the choice with the code of {@link #code()}; every kind for a missing code or one without a known kind, {@code all} in a code means every
     * kind, an unknown part is left out
     */
    public static SearchMediaTypes fromCode(String code) {
        SearchMediaTypes parsed = parse(code);
        return parsed == null ? ALL : parsed;
    }

    /** @return the stored choice of the dialog: {@link #DEFAULT} if nothing usable is stored, else {@link #fromCode} */
    public static SearchMediaTypes fromPreference(String code) {
        SearchMediaTypes parsed = parse(code);
        return parsed == null ? DEFAULT : parsed;
    }

    private static SearchMediaTypes parse(String code) {
        if (code == null || code.isEmpty()) {
            return null;
        }
        EnumSet<SearchMediaType> set = EnumSet.noneOf(SearchMediaType.class);
        for (String part : code.split(",")) {
            if (ALL_CODE.equals(part)) {
                return ALL;
            }
            SearchMediaType type = SearchMediaType.fromCode(part);
            if (type != null) {
                set.add(type);
            }
        }
        return set.isEmpty() ? null : new SearchMediaTypes(set);
    }

    /** @return the codes of the kinds in the fixed order, separated by commas; {@code all} for every kind */
    public String code() {
        if (isAll()) {
            return ALL_CODE;
        }
        StringBuilder code = new StringBuilder();
        for (SearchMediaType type : types) {
            if (code.length() > 0) {
                code.append(',');
            }
            code.append(type.code());
        }
        return code.toString();
    }

    public boolean isAll() {
        return types.size() == SearchMediaType.values().length;
    }

    public boolean contains(SearchMediaType type) {
        return types.contains(type);
    }

    /** @return the kinds in their fixed order */
    public Set<SearchMediaType> types() {
        return types;
    }

    /** @return the UPnP classes of the kinds in the fixed order */
    public List<String> classes() {
        List<String> classes = new ArrayList<>();
        for (SearchMediaType type : types) {
            classes.add(type.upnpClass());
        }
        return classes;
    }

    /**
     * @param filterSupported whether the server lists {@code upnp:class} as searchable; null while that is not known yet
     * @return this choice if the server can limit a search to kinds, else {@link #ALL}: a limit the server can not apply is never sent or shown
     */
    public SearchMediaTypes usedWhen(Boolean filterSupported) {
        return Boolean.TRUE.equals(filterSupported) ? this : ALL;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof SearchMediaTypes && types.equals(((SearchMediaTypes) other).types);
    }

    @Override
    public int hashCode() {
        return types.hashCode();
    }

    @Override
    public String toString() {
        return code();
    }
}
