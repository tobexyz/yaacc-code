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
package de.yaacc.sendspin.client;

import de.yaacc.sendspin.session.ControllerMessages;
import de.yaacc.sendspin.session.GroupMessages;

/**
 * What the card of a Sendspin server needs to show it and to control it (issue #325): the state of the group and of the controller role, what
 * plays, and the commands. Two sessions give it: the controller session of this phone (its own connection to the server) and the
 * connection of this phone's player when the server uses it for the controller role too (a server such as Music Assistant keeps one
 * connection per client, so the controller role has to ride on the connection of the player).
 */
public interface ServerControl {

    /** {@link ControllerSession.Phase#ACTIVE} while the controller role is active, the other values as far as they apply. */
    ControllerSession.Phase phase();

    ControllerSession.EndReason endReason();

    String serverName();

    String serverId();

    /** The group of this client, or null before the first {@code group/update}. */
    ControllerMessages.Group group();

    /** What the group can do and its volume, or null before the first state of the controller role. */
    ControllerMessages.ControllerState controller();

    ControllerMessages.Metadata metadata();

    long positionMs();

    byte[] artwork();

    long artworkVersion();

    boolean play();

    boolean pause();

    boolean stop();

    boolean next();

    boolean previous();

    boolean setVolume(int volume);

    boolean setMuted(boolean muted);

    boolean setRepeat(String repeat);

    boolean setShuffle(boolean shuffle);

    boolean switchGroup();

    boolean seek(long positionMs);

    boolean seekRelative(long offsetMs);

    /** True if the server said in its hello that it takes audio from a source (known after the hello). */
    boolean serverOffersSource();

    /** True while the source role is active on this connection: the server can ask for audio. */
    boolean isSourceActive();

    /** The uplink of the source role of this connection, or null if the connection was not given one. */
    SourceUplink sourceUplink();

    // ---- the group manager role (_yaacc_group@v1); a control that does not have it keeps the defaults

    /** The state of the groups of the server while the group manager role is active, or null. */
    default GroupMessages.State groupState() {
        return null;
    }

    /** Tells the server to play to a player; false (nothing sent) if the role is not active or the server does not offer {@code add_player}. */
    default boolean addPlayer(String host, int port, String path, String name, String groupId) {
        return false;
    }

    default boolean removePlayer(String playerId) {
        return false;
    }

    /** @param groupId the group to move to, null for a group of its own */
    default boolean movePlayer(String playerId, String groupId) {
        return false;
    }

    default boolean renameGroup(String groupId, String groupName) {
        return false;
    }
}
