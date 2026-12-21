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

    // ------------------------------------------------------------------ the link sheet of a server card (ticks, as the link sheet of a player)

    public enum LinkStatus {
        /** In the group the sheet shows. */
        IN_GROUP,
        /** In another group of the server. */
        IN_OTHER_GROUP,
        /** The server is connecting to it. */
        CONNECTING,
        /** The server could not connect to it. */
        FAILED,
        /** Found on the network, not on the server. */
        AVAILABLE
    }

    /** One line of the sheet: a player of the server, or one this phone found that the server does not have. */
    public static final class LinkRow {
        /** The id the server gives the player, or null for a player that is not on the server. */
        public final String playerId;
        public final String name;
        /** Where to reach the player (for {@code add_player}); null for a player of the server that this phone did not find. */
        public final Endpoint endpoint;
        public final LinkStatus status;
        public final String otherGroupName;
        public final String error;
        public final boolean ticked;
        /** False if the server offers nothing that changes this line (the tick is shown but not changeable). */
        public final boolean canChange;

        LinkRow(String playerId, String name, Endpoint endpoint, LinkStatus status, String otherGroupName, String error, boolean ticked, boolean canChange) {
            this.playerId = playerId;
            this.name = name == null ? "" : name;
            this.endpoint = endpoint;
            this.status = status;
            this.otherGroupName = otherGroupName;
            this.error = error;
            this.ticked = ticked;
            this.canChange = canChange;
        }

        /** What identifies the line in a set of ticks. */
        public String key() {
            return playerId != null ? playerId : endpoint.host();
        }
    }

    /**
     * The lines of the link sheet of a server for the group {@code groupId} (null: the server has none): the players of the server (the players of
     * that group are ticked, the pending ones too), then the players this phone found that the server does not have. A player the server has that
     * this phone found too is one line, with the address. This phone itself (a loopback address) is not offered.
     */
    public static List<LinkRow> linkRows(List<SendspinDirectory.Entry> found, GroupMessages.State state, String groupId) {
        return linkRows(found, state, groupId, null, null);
    }

    /** The player id with which a server may list its own output (the speaker of the device it runs on): taking it out switches it off. */
    public static final String LOCAL_PLAYER_ID = "local";

    /**
     * As above, and a server whose own speaker is switched off ({@code self} is the address this phone reaches the server at): the server's own address is a line
     * to tick, because adding the address of the server itself is how a controller switches the speaker of the server on (the server lists it as the player
     * {@link #LOCAL_PLAYER_ID} while it plays). Offered only if the server takes new players and does not list the speaker.
     */
    public static List<LinkRow> linkRows(List<SendspinDirectory.Entry> found, GroupMessages.State state, String groupId, Endpoint self, String selfName) {
        List<LinkRow> rows = new ArrayList<>();
        List<SendspinDirectory.Entry> used = new ArrayList<>();
        if (state != null) {
            for (GroupMessages.Group g : state.groups) {
                boolean here = g.groupId.equals(groupId);
                for (GroupMessages.Player p : g.players) {
                    SendspinDirectory.Entry entry = match(found, p.playerId, p.name);
                    if (entry != null) {
                        used.add(entry);
                    }
                    boolean can = here ? canRemove(state, p) : canMove(state) && groupId != null;
                    rows.add(new LinkRow(p.playerId, p.name, entry == null ? null : entry.endpoint(), here ? LinkStatus.IN_GROUP : LinkStatus.IN_OTHER_GROUP,
                            here ? null : g.groupName, null, here, can));
                }
            }
            for (GroupMessages.Pending p : state.pending) {
                SendspinDirectory.Entry entry = match(found, p.playerId, p.name);
                if (entry != null) {
                    used.add(entry);
                }
                rows.add(new LinkRow(p.playerId, p.name, entry == null ? null : entry.endpoint(), p.failed() ? LinkStatus.FAILED : LinkStatus.CONNECTING, null,
                        p.error, true, canRemovePending(state)));
            }
        }
        for (SendspinDirectory.Entry entry : found) {
            Endpoint endpoint = entry.endpoint();
            if (used.contains(entry) || endpoint.isInbound() || endpoint.isLoopbackOrUnspecified()) {
                continue;
            }
            rows.add(new LinkRow(null, entry.name(), endpoint, LinkStatus.AVAILABLE, null, null, false, canAdd(state)));
        }
        if (self != null && canAdd(state) && !listsLocalPlayer(state)) {
            String name = selfName == null || selfName.isEmpty() ? self.host() : selfName;
            rows.add(new LinkRow(null, name, new Endpoint(self.host(), Endpoint.DEFAULT_PORT, null), LinkStatus.AVAILABLE, null, null, false, true));
        }
        return rows;
    }

    private static boolean listsLocalPlayer(GroupMessages.State state) {
        for (GroupMessages.Group g : state.groups) {
            for (GroupMessages.Player p : g.players) {
                if (LOCAL_PLAYER_ID.equals(p.playerId)) {
                    return true;
                }
            }
        }
        for (GroupMessages.Pending p : state.pending) {
            if (LOCAL_PLAYER_ID.equals(p.playerId)) {
                return true;
            }
        }
        return false;
    }

    /** The found player the server's player {@code playerId} named {@code name} is: by host, else by announced name. */
    private static SendspinDirectory.Entry match(List<SendspinDirectory.Entry> found, String playerId, String name) {
        String id = playerId.toLowerCase(Locale.ROOT);
        String n = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        for (SendspinDirectory.Entry entry : found) {
            if (entry.endpoint().host().toLowerCase(Locale.ROOT).equals(id)) {
                return entry;
            }
        }
        for (SendspinDirectory.Entry entry : found) {
            String announced = entry.name() == null ? "" : entry.name().trim().toLowerCase(Locale.ROOT);
            if (!n.isEmpty() && n.equals(announced)) {
                return entry;
            }
        }
        return null;
    }

    public enum ChangeKind {
        ADD, REMOVE, MOVE
    }

    /** One command that the ticks ask for. */
    public static final class Change {
        public final ChangeKind kind;
        public final String playerId;
        public final Endpoint endpoint;
        /** The announced name for {@code add_player}, or null (none, or longer than the role allows). */
        public final String name;
        public final String groupId;

        Change(ChangeKind kind, String playerId, Endpoint endpoint, String name, String groupId) {
            this.kind = kind;
            this.playerId = playerId;
            this.endpoint = endpoint;
            this.name = name;
            this.groupId = groupId;
        }
    }

    /**
     * What the ticks ask for, compared with the lines: a ticked player that is not on the server is added to {@code groupId}, a ticked player of
     * another group is moved to it, an unticked player of the group (or a pending one) is removed. Lines the server offers nothing for are left alone.
     *
     * @param ticked the {@link LinkRow#key()}s of the ticked lines
     */
    public static List<Change> changes(List<LinkRow> rows, java.util.Set<String> ticked, String groupId) {
        List<Change> out = new ArrayList<>();
        for (LinkRow row : rows) {
            if (!row.canChange) {
                continue;
            }
            boolean now = ticked.contains(row.key());
            switch (row.status) {
                case AVAILABLE:
                    if (now) {
                        String name = row.name.isEmpty() || row.name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 64 ? null : row.name;
                        out.add(new Change(ChangeKind.ADD, null, row.endpoint, name, groupId));
                    }
                    break;
                case IN_OTHER_GROUP:
                    if (now && groupId != null) {
                        out.add(new Change(ChangeKind.MOVE, row.playerId, null, null, groupId));
                    }
                    break;
                default: // in the group, connecting or failed: unticking takes it out
                    if (!now) {
                        out.add(new Change(ChangeKind.REMOVE, row.playerId, null, null, null));
                    }
                    break;
            }
        }
        return out;
    }
}
