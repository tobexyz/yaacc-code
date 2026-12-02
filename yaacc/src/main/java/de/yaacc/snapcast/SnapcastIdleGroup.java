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
package de.yaacc.snapcast;

import java.util.Collections;
import java.util.List;

import de.yaacc.snapcast.control.SnapcastGroup;
import de.yaacc.snapcast.control.SnapcastServerStatus;
import de.yaacc.snapcast.control.SnapcastStream;

/**
 * The placeholder group of a YAACC server that shows no group in the lists: no client has connected to it yet, or the groups it keeps
 * from earlier have no member that is listed (offline, or shown on another server). Without it a running server of this phone would
 * have no card in the receiver lists, and the user would not know where it is. The placeholder is made for the lists only (never sent
 * to a server): one group with no member, on the first stream, with a reserved id that a server of YAACC never gives (its group ids
 * are UUIDs). Whether it is needed is the lists' decision ({@link SnapcastReceivers}). Pure.
 */
public final class SnapcastIdleGroup {

    /** The id of the placeholder group. */
    public static final String ID = "idle";

    private SnapcastIdleGroup() {
    }

    /**
     * @return the placeholder for this status: only for a YAACC server; null for any other status
     */
    public static SnapcastGroup of(SnapcastServerStatus status) {
        if (status == null || !status.getInfo().isYaacc()) {
            return null;
        }
        List<SnapcastStream> streams = status.getStreams();
        return new SnapcastGroup(ID, "", false, streams.isEmpty() ? "" : streams.get(0).getId(), Collections.emptyList());
    }

    /** @return true for the placeholder (a group with this id and no member) */
    public static boolean is(SnapcastGroup group) {
        return group != null && ID.equals(group.getId()) && group.getClients().isEmpty();
    }
}
