/*
 *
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
package de.yaacc.cast.protocol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** An application that runs on a device, as the device reports it (issue 372). Everything in it went through {@link CastText}. Immutable. */
public final class CastApplication {
    private final String appId;
    private final String displayName;
    private final String sessionId;
    private final String transportId;
    private final String statusText;
    private final List<String> namespaces;

    public CastApplication(String appId, String displayName, String sessionId, String transportId, String statusText, List<String> namespaces) {
        this.appId = appId == null ? "" : appId;
        this.displayName = displayName == null ? "" : displayName;
        this.sessionId = sessionId == null ? "" : sessionId;
        this.transportId = transportId == null ? "" : transportId;
        this.statusText = statusText == null ? "" : statusText;
        this.namespaces = namespaces == null ? Collections.<String>emptyList() : Collections.unmodifiableList(new ArrayList<>(namespaces));
    }

    public String appId() {
        return appId;
    }

    public String displayName() {
        return displayName;
    }

    /** The id of this run of the application (for {@code STOP} on the receiver namespace and as {@code sessionId} of media messages). */
    public String sessionId() {
        return sessionId;
    }

    /** The party to address messages to (destination id). */
    public String transportId() {
        return transportId;
    }

    public String statusText() {
        return statusText;
    }

    public List<String> namespaces() {
        return namespaces;
    }

    /** Can messages be sent to it: it has a transport and a session. */
    public boolean usable() {
        return !transportId.isEmpty() && !sessionId.isEmpty();
    }
}
