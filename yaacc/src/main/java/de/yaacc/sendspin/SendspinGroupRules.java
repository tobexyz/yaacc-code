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

import de.yaacc.sendspin.discovery.SendspinDirectory;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.session.GroupMessages;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the players sheet of a Sendspin server offers, without the views (the group manager role {@code _yaacc_group@v1}): which of the
 * players this phone found are not on the server yet, which group a new player joins, which commands the buttons have, the address a user
 * typed. Pure.
 */
public final class SendspinGroupRules {

    private SendspinGroupRules() {
    }

    /** A player found on the network that the server does not have. */
    public static final class Candidate {
        public final Endpoint endpoint;
        /** The announced name (as announced: clean it before it is shown), possibly empty. */
        public final String name;

        Candidate(Endpoint endpoint, String name) {
            this.endpoint = endpoint;
            this.name = name == null ? "" : name;
        }
    }

    /**
     * The players this phone found that the server does not list yet (in a group or pending): the server names a player by an id of its own, so a
     * player is taken to be there if its host is an id, or its announced name is the name the server shows. This phone itself (a loopback
     * address) is not offered.
     */
    public static List<Candidate> candidates(List<SendspinDirectory.Entry> found, GroupMessages.State state) {
        List<Candidate> out = new ArrayList<>();
        for (SendspinDirectory.Entry entry : found) {
            Endpoint endpoint = entry.endpoint();
            if (endpoint.isInbound() || endpoint.isLoopbackOrUnspecified() || isThere(entry, state)) {
                continue;
            }
            out.add(new Candidate(endpoint, entry.name()));
        }
        return out;
    }

    private static boolean isThere(SendspinDirectory.Entry entry, GroupMessages.State state) {
        if (state == null) {
            return false;
        }
        String host = entry.endpoint().host().toLowerCase(Locale.ROOT);
        String name = entry.name() == null ? "" : entry.name().trim().toLowerCase(Locale.ROOT);
        for (GroupMessages.Group g : state.groups) {
            for (GroupMessages.Player p : g.players) {
                if (p.playerId.toLowerCase(Locale.ROOT).equals(host) || (!name.isEmpty() && p.name.trim().toLowerCase(Locale.ROOT).equals(name))) {
                    return true;
                }
            }
        }
        for (GroupMessages.Pending p : state.pending) {
            if (p.playerId.toLowerCase(Locale.ROOT).equals(host) || (!name.isEmpty() && p.name != null && p.name.trim().toLowerCase(Locale.ROOT).equals(name))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The group a new player joins: {@code preferred} if the server has it, else the first group, else null (no group yet: the player makes its own).
     * A server that runs one group wants the id of that group in {@code add_player}.
     */
    public static String joinGroupId(GroupMessages.State state, String preferred) {
        if (state == null || state.groups.isEmpty()) {
            return null;
        }
        for (GroupMessages.Group g : state.groups) {
            if (g.groupId.equals(preferred)) {
                return preferred;
            }
        }
        return state.groups.get(0).groupId;
    }

    public static boolean canAdd(GroupMessages.State state) {
        return state != null && state.supports(GroupMessages.ADD_PLAYER);
    }

    public static boolean canRemove(GroupMessages.State state, GroupMessages.Player player) {
        return state != null && state.supports(GroupMessages.REMOVE_PLAYER) && player.removable;
    }

    /** A player that is pending is removed with the same command (the server stops trying). */
    public static boolean canRemovePending(GroupMessages.State state) {
        return state != null && state.supports(GroupMessages.REMOVE_PLAYER);
    }

    public static boolean canMove(GroupMessages.State state) {
        return state != null && state.supports(GroupMessages.MOVE_PLAYER);
    }

    public static boolean canRename(GroupMessages.State state) {
        return state != null && state.supports(GroupMessages.RENAME_GROUP);
    }

    /** The address a user typed ({@code host} or {@code host:port}), or null if it is not one. */
    public static Endpoint parseAddress(String text) {
        return text == null ? null : SendspinAddress.parse(text.trim());
    }

    /** What the sheet shows, as one text: when it changes the sheet is built again. */
    public static String signature(GroupMessages.State state) {
        if (state == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(state.supportedCommands.toString()).append('|').append(state.maxGroups).append('|').append(state.maxPlayers);
        for (GroupMessages.Group g : state.groups) {
            b.append("#").append(g.groupId).append(',').append(g.groupName).append(',').append(g.playing);
            for (GroupMessages.Player p : g.players) {
                b.append(';').append(p.playerId).append(',').append(p.name).append(',').append(p.removable);
            }
        }
        for (GroupMessages.Pending p : state.pending) {
            b.append("!").append(p.playerId).append(',').append(p.name).append(',').append(p.error);
        }
        return b.toString();
    }
}
