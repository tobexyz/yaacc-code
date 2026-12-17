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
 * The kind of content a search is limited to (issue #365), pure Java. It is the UPnP class of the objects
 * ({@code upnp:class derivedfrom "object.item.audioItem"}), which a ContentDirectory can evaluate cheaply, and not the MIME type of the
 * files ({@code res@protocolInfo}), which servers hardly ever list as searchable. The code is what is stored in the preferences and
 * in the id of a search position.
 */
public enum SearchMediaType {
    /** No limit: the search is what it was before the filter existed. */
    ALL("all", null),
    MUSIC("music", "object.item.audioItem"),
    VIDEO("video", "object.item.videoItem"),
    IMAGE("image", "object.item.imageItem");

    private final String code;
    private final String upnpClass;

    SearchMediaType(String code, String upnpClass) {
        this.code = code;
        this.upnpClass = upnpClass;
    }

    /** @return the stable text of this kind, for the preferences and the position id */
    public String code() {
        return code;
    }

    /** @return the class that matches this kind and its subclasses, null for {@link #ALL} */
    public String upnpClass() {
        return upnpClass;
    }

    /**
     * @param filterSupported whether the server lists {@code upnp:class} as searchable; null while that is not known yet
     * @return true if the user can choose this kind: {@link #ALL} always, the others only where the server can limit a search
     */
    public boolean selectableWhen(Boolean filterSupported) {
        return this == ALL || Boolean.TRUE.equals(filterSupported);
    }

    /** @return this kind if the server can limit a search to it, else {@link #ALL}: a limit the server can not apply is never sent or shown */
    public SearchMediaType usedWhen(Boolean filterSupported) {
        return selectableWhen(filterSupported) ? this : ALL;
    }

    /** @return the kind with the code; {@link #ALL} for a missing or unknown code, so that a stale preference can not break a search */
    public static SearchMediaType fromCode(String code) {
        for (SearchMediaType type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return ALL;
    }
}
