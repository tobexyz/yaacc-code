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
package de.yaacc.sendspin;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The line of the card of this phone as a Sendspin player (issue #325) that names its servers: the player takes several servers at once
 * (the specification's "Multiple servers"; at most three here) and only the one that holds the playback plays, so the line names the one
 * that plays and then the others that are connected. Names are display text, cleaned by the caller; the templates are the app's strings.
 * Pure.
 */
public final class SendspinSelfServers {

    private SendspinSelfServers() {
    }

    /**
     * @param playing   the name of the server that plays, or null
     * @param idle      the names of the other connected servers
     * @param waiting   the text when there is no server
     * @param playingFormat   one argument: the server that plays
     * @param connectedFormat one argument: the servers when none plays
     * @param alsoFormat      one argument: the other servers when one plays
     */
    public static String text(String playing, List<String> idle, String waiting, String playingFormat, String connectedFormat, String alsoFormat) {
        String main = playing == null || playing.trim().isEmpty() ? null : playing.trim();
        Set<String> others = new LinkedHashSet<>();
        for (String name : idle) {
            String trimmed = name == null ? "" : name.trim();
            if (!trimmed.isEmpty() && !trimmed.equals(main)) {
                others.add(trimmed);
            }
        }
        String list = join(new ArrayList<>(others));
        if (main != null) {
            return String.format(playingFormat, main) + (others.isEmpty() ? "" : ", " + String.format(alsoFormat, list));
        }
        return others.isEmpty() ? waiting : String.format(connectedFormat, list);
    }

    private static String join(List<String> names) {
        StringBuilder text = new StringBuilder();
        for (String name : names) {
            if (text.length() > 0) {
                text.append(", ");
            }
            text.append(name);
        }
        return text.toString();
    }
}
