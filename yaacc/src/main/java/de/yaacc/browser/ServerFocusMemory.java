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
package de.yaacc.browser;

/**
 * The server that the user opened last, kept in memory only (null at the start of the process): when the user comes back from a server with the back
 * button the server list puts the focus on it (issue 350). The provider device of the UpnpClient is not used for this: it may be one of an earlier run,
 * and the app should start with the focus on the first server.
 */
final class ServerFocusMemory {

    private static volatile String lastServerId;

    private ServerFocusMemory() {
    }

    static void set(String serverId) {
        lastServerId = serverId == null || serverId.isEmpty() ? null : serverId;
    }

    static String get() {
        return lastServerId;
    }
}
