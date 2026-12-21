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
package de.yaacc.sendspin.session;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The messages of the group manager role {@code _yaacc_group@v1} (https://github.com/tobexyz/yaacc-roles-for-sendspin, {@code roles/group/v1.md}):
 * a controller manages the groups of a server and the players that belong to them. The server tells the state in {@code server/state}; the
 * controller sends {@code add_player}, {@code remove_player}, {@code move_player} and {@code rename_group} in {@code client/command} and gets no
 * answer: the next state shows the result. The state comes from the network: a state that breaks a rule of the role is refused as a whole
 * ({@link #parseState} gives null), and never ends the connection. Pure.
 */
public final class GroupMessages {

    /** The role as a client lists it and a server activates it. */
    public static final String ROLE = "_yaacc_group@v1";
    /** The key of the object in {@code server/state} and {@code client/command}. */
    public static final String KEY = "_yaacc_group";

    public static final String ADD_PLAYER = "add_player";
    public static final String REMOVE_PLAYER = "remove_player";
    public static final String MOVE_PLAYER = "move_player";
    public static final String RENAME_GROUP = "rename_group";

    private static final List<String> COMMANDS = Collections.unmodifiableList(Arrays.asList(ADD_PLAYER, REMOVE_PLAYER, MOVE_PLAYER, RENAME_GROUP));
    private static final int MAX_LIST = 256;
    private static final int GROUP_ID_LENGTH = 43;

    private GroupMessages() {
    }

    // ------------------------------------------------------------------ the state

    public static final class Player {
        public final String playerId;
        public final String name;
        /** True if {@code remove_player} ends the connection of this player to the server. */
        public final boolean removable;

        Player(String playerId, String name, boolean removable) {
            this.playerId = playerId;
            this.name = name;
            this.removable = removable;
        }
    }

    public static final class Group {
        public final String groupId;
        public final String groupName;
        public final boolean playing;
        public final List<Player> players;

        Group(String groupId, String groupName, boolean playing, List<Player> players) {
            this.groupId = groupId;
            this.groupName = groupName;
            this.playing = playing;
            this.players = Collections.unmodifiableList(players);
        }
    }

    /** A player the server is connecting to or has failed to connect to. */
    public static final class Pending {
        public final String playerId;
        /** Null if the server knows none. */
        public final String name;
        /** Why the server gave up, or null while it connects. */
        public final String error;

        Pending(String playerId, String name, String error) {
            this.playerId = playerId;
            this.name = name;
            this.error = error;
        }

        public boolean failed() {
            return error != null;
        }
    }

    public static final class State {
        public final Set<String> supportedCommands;
        public final int maxGroups;
        public final int maxPlayers;
        public final List<Group> groups;
        public final List<Pending> pending;

        State(Set<String> supportedCommands, int maxGroups, int maxPlayers, List<Group> groups, List<Pending> pending) {
            this.supportedCommands = Collections.unmodifiableSet(supportedCommands);
            this.maxGroups = maxGroups;
            this.maxPlayers = maxPlayers;
            this.groups = Collections.unmodifiableList(groups);
            this.pending = Collections.unmodifiableList(pending);
        }

        public boolean supports(String command) {
            return supportedCommands.contains(command);
        }

        /** The group the player is in, or null (a player that is pending is in none). */
        public Group groupOf(String playerId) {
            for (Group g : groups) {
                for (Player p : g.players) {
                    if (p.playerId.equals(playerId)) {
                        return g;
                    }
                }
            }
            return null;
        }
    }

    /** The state of an object of {@code server/state}, or null if a rule of the role is broken. Members this revision does not define are ignored. */
    public static State parseState(JSONObject o) {
        if (o == null) {
            return null;
        }
        try {
            JSONArray commandArray = array(o, "supported_commands");
            Integer maxGroups = integer(o, "max_groups");
            Integer maxPlayers = integer(o, "max_players");
            JSONArray groupArray = array(o, "groups");
            JSONArray pendingArray = array(o, "pending_players");
            if (commandArray == null || maxGroups == null || maxPlayers == null || groupArray == null || pendingArray == null || maxGroups < 1
                    || maxPlayers < 1 || groupArray.length() > maxGroups || groupArray.length() > MAX_LIST || pendingArray.length() > MAX_LIST) {
                return null;
            }
            Set<String> commands = new HashSet<>();
            for (int i = 0; i < commandArray.length(); i++) {
                Object c = commandArray.opt(i);
                if (!(c instanceof String) || !COMMANDS.contains(c) || !commands.add((String) c)) {
                    return null;
                }
            }
            if (maxGroups == 1 && commands.contains(MOVE_PLAYER)) {
                return null;
            }
            Set<String> groupIds = new HashSet<>();
            Set<String> playerIds = new HashSet<>();
            List<Group> groups = new ArrayList<>();
            for (int i = 0; i < groupArray.length(); i++) {
                JSONObject g = groupArray.optJSONObject(i);
                String id = text(g, "group_id", 0, GROUP_ID_LENGTH);
                String name = text(g, "group_name", 0, 64);
                String playback = text(g, "playback_state", 1, 16);
                JSONArray playerArray = g == null ? null : array(g, "players");
                if (!isGroupId(id) || name == null || (!"playing".equals(playback) && !"stopped".equals(playback)) || playerArray == null
                        || playerArray.length() < 1 || playerArray.length() > MAX_LIST || !groupIds.add(id)) {
                    return null;
                }
                List<Player> players = new ArrayList<>();
                for (int k = 0; k < playerArray.length(); k++) {
                    JSONObject p = playerArray.optJSONObject(k);
                    String playerId = text(p, "player_id", 1, 64);
                    String playerName = text(p, "name", 0, 64);
                    Object removable = p == null ? null : p.opt("removable");
                    if (playerId == null || playerName == null || !(removable instanceof Boolean) || !playerIds.add(playerId)) {
                        return null;
                    }
                    players.add(new Player(playerId, playerName, (Boolean) removable));
                }
                groups.add(new Group(id, name, "playing".equals(playback), players));
            }
            List<Pending> pending = new ArrayList<>();
            for (int i = 0; i < pendingArray.length(); i++) {
                JSONObject p = pendingArray.optJSONObject(i);
                String playerId = text(p, "player_id", 1, 64);
                String state = text(p, "state", 1, 16);
                boolean hasName = p != null && p.has("name");
                String name = hasName ? text(p, "name", 0, 64) : null;
                boolean hasError = p != null && p.has("error");
                String error = hasError ? text(p, "error", 0, 255) : null;
                if (playerId == null || state == null || (hasName && name == null) || (hasError && error == null) || !playerIds.add(playerId)) {
                    return null;
                }
                boolean failed = "error".equals(state);
                if (!failed && !"connecting".equals(state) || failed != hasError) {
                    return null;
                }
                pending.add(new Pending(playerId, name, error));
            }
            if (playerIds.size() > maxPlayers) {
                return null;
            }
            return new State(commands, maxGroups, maxPlayers, groups, pending);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static JSONArray array(JSONObject o, String key) {
        Object v = o.opt(key);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }

    /** An integer member; a fraction or a text is not one. */
    private static Integer integer(JSONObject o, String key) {
        Object v = o.opt(key);
        if (v instanceof Integer) {
            return (Integer) v;
        }
        if (v instanceof Long && (Long) v >= Integer.MIN_VALUE && (Long) v <= Integer.MAX_VALUE) {
            return ((Long) v).intValue();
        }
        return null;
    }

    /** A text member of {@code min} to {@code max} bytes in UTF-8, or null. */
    private static String text(JSONObject o, String key, int min, int max) {
        Object v = o == null ? null : o.opt(key);
        if (!(v instanceof String)) {
            return null;
        }
        int bytes = ((String) v).getBytes(StandardCharsets.UTF_8).length;
        return bytes < min || bytes > max ? null : (String) v;
    }

    /** True for 43 characters of base64url. */
    public static boolean isGroupId(String id) {
        if (id == null || id.length() != GROUP_ID_LENGTH) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-' || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ the commands

    /**
     * Tells the server to play to a player.
     *
     * @param path    the WebSocket path, or null for {@code /sendspin}
     * @param name    a name for the player until it tells its own, or null
     * @param groupId the group the player is to join, or null for a group of its own (a server that runs one group needs the id of that group)
     * @throws IllegalArgumentException if a value is outside what the specification allows
     */
    public static String addPlayer(String host, int port, String path, String name, String groupId) {
        require(host != null && fits(host, 1, 255), "host");
        require(port >= 1 && port <= 65535, "port");
        require(path == null || fits(path, 1, 255), "path");
        require(name == null || fits(name, 0, 64), "name");
        require(groupId == null || isGroupId(groupId), "group_id");
        JSONObject o = SendspinMessages.json("command", ADD_PLAYER, "host", host, "port", port);
        if (path != null) {
            SendspinMessages.put(o, "path", path);
        }
        if (name != null) {
            SendspinMessages.put(o, "name", name);
        }
        if (groupId != null) {
            SendspinMessages.put(o, "group_id", groupId);
        }
        return command(o);
    }

    public static String removePlayer(String playerId) {
        require(playerId != null && fits(playerId, 1, 64), "player_id");
        return command(SendspinMessages.json("command", REMOVE_PLAYER, "player_id", playerId));
    }

    /** @param groupId the group to move to, or null for a group of its own */
    public static String movePlayer(String playerId, String groupId) {
        require(playerId != null && fits(playerId, 1, 64), "player_id");
        require(groupId == null || isGroupId(groupId), "group_id");
        JSONObject o = SendspinMessages.json("command", MOVE_PLAYER, "player_id", playerId);
        if (groupId != null) {
            SendspinMessages.put(o, "group_id", groupId);
        }
        return command(o);
    }

    public static String renameGroup(String groupId, String groupName) {
        require(isGroupId(groupId), "group_id");
        require(groupName != null && fits(groupName, 1, 64), "group_name");
        return command(SendspinMessages.json("command", RENAME_GROUP, "group_id", groupId, "group_name", groupName));
    }

    private static String command(JSONObject o) {
        return SendspinMessages.message("client/command", SendspinMessages.json(KEY, o));
    }

    private static boolean fits(String s, int min, int max) {
        int bytes = s.getBytes(StandardCharsets.UTF_8).length;
        return bytes >= min && bytes <= max;
    }

    private static void require(boolean ok, String what) {
        if (!ok) {
            throw new IllegalArgumentException(what);
        }
    }
}
