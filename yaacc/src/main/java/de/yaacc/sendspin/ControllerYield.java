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

import java.util.Collection;

/**
 * When the controller session of this phone must not connect to a server (issue #325). The player and the controller session share one
 * identity, so a server sees one client with two connections. YAACC's own server keeps a connection for each address and takes both; a
 * server such as Music Assistant (aiosendspin) keeps <i>one</i> connection for a client id and replaces the older one when a second comes
 * ("Replacing existing connection for the same device"), so a controller session that connects to the server that streams to the player
 * cuts the stream of the player. The controller session yields to the player there. Pure.
 */
public final class ControllerYield {

    private ControllerYield() {
    }

    /**
     * @param serverId       the id the server gave in its {@code server/init}
     * @param keepsBoth      true if the server keeps the controller connection beside the player connection of this phone: the server of another YAACC phone
     *                       (it announces the YAACC id) or any server that announces {@code parallel=1}, such as the ESP multiroom server
     * @param playerServers  the ids of the servers that are connected to this phone's player
     */
    public static boolean shouldYield(String serverId, boolean keepsBoth, Collection<String> playerServers) {
        return !keepsBoth && serverId != null && !serverId.isEmpty() && playerServers.contains(serverId);
    }
}
