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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The messages of the group manager role {@code _yaacc_group@v1} (https://github.com/tobexyz/yaacc-roles-for-sendspin, {@code roles/group/v1.md}).
 * The files in {@code src/test/resources/sendspin/group-role} are the examples of that specification: every valid state must be read and every
 * valid command must be built exactly as the example shows it; every invalid state must be refused.
 */
public class GroupMessagesTest {

    private static final String GROUP_A = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8";
    private static final String GROUP_B = "ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8";

    private static File[] examples(String sub) throws Exception {
        File dir = new File(GroupMessagesTest.class.getResource("/sendspin/group-role/" + (sub.isEmpty() ? "SOURCE.txt" : sub + "/")).toURI());
        File folder = sub.isEmpty() ? dir.getParentFile() : dir;
        File[] files = folder.listFiles((d, name) -> name.endsWith(".json"));
        assertNotNull(files);
        Arrays.sort(files);
        return files;
    }

    private static JSONObject read(File f) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    /** The {@code _yaacc_group} objects of the messages of one type in an example. */
    private static List<JSONObject> objects(JSONObject example, String type) throws Exception {
        List<JSONObject> out = new ArrayList<>();
        JSONArray messages = example.getJSONArray("messages");
        for (int i = 0; i < messages.length(); i++) {
            JSONObject m = messages.getJSONObject(i);
            JSONObject payload = m.getJSONObject("payload");
            if (type.equals(m.getString("type")) && payload.has(GroupMessages.KEY)) {
                out.add(payload.getJSONObject(GroupMessages.KEY));
            }
        }
        return out;
    }

    /** The command of an example, built through the API with the fields it has; null if the API cannot say it (an unknown command or a field the command does not take). */
    private static String build(JSONObject c) throws Exception {
        String command = c.optString("command");
        java.util.Iterator<String> keys = c.keys();
        while (keys.hasNext()) {
            if (!Arrays.asList("command", "host", "port", "path", "name", "player_id", "group_id", "group_name").contains(keys.next())) {
                return null; // a field the role does not define
            }
        }
        switch (command) {
            case "add_player":
                if (c.has("player_id") || c.has("group_name")) {
                    return null;
                }
                return GroupMessages.addPlayer(c.optString("host", null), c.optInt("port", -1), c.has("path") ? c.getString("path") : null,
                        c.has("name") ? c.getString("name") : null, c.has("group_id") ? c.getString("group_id") : null);
            case "remove_player":
                if (c.has("group_id") || c.has("host") || c.has("group_name")) {
                    return null;
                }
                return GroupMessages.removePlayer(c.optString("player_id", null));
            case "move_player":
                if (c.has("host") || c.has("group_name")) {
                    return null;
                }
                return GroupMessages.movePlayer(c.optString("player_id", null), c.has("group_id") ? c.getString("group_id") : null);
            case "rename_group":
                if (c.has("host") || c.has("player_id")) {
                    return null;
                }
                return GroupMessages.renameGroup(c.optString("group_id", null), c.optString("group_name", null));
            default:
                return null;
        }
    }

    private static boolean sameJson(Object a, Object b) throws Exception {
        if (a instanceof JSONObject && b instanceof JSONObject) {
            JSONObject x = (JSONObject) a;
            JSONObject y = (JSONObject) b;
            if (x.length() != y.length()) {
                return false;
            }
            java.util.Iterator<String> keys = x.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (!y.has(k) || !sameJson(x.get(k), y.get(k))) {
                    return false;
                }
            }
            return true;
        }
        if (a instanceof JSONArray && b instanceof JSONArray) {
            JSONArray x = (JSONArray) a;
            JSONArray y = (JSONArray) b;
            if (x.length() != y.length()) {
                return false;
            }
            for (int i = 0; i < x.length(); i++) {
                if (!sameJson(x.get(i), y.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return a.equals(b) || (a instanceof Number && b instanceof Number && ((Number) a).longValue() == ((Number) b).longValue());
    }

    // ------------------------------------------------------------------ the examples of the specification

    @Test
    public void everyValidStateOfTheExamplesIsReadAndItsFieldsAreKept() throws Exception {
        int states = 0;
        for (File f : examples("")) {
            for (JSONObject o : objects(read(f), "server/state")) {
                states++;
                GroupMessages.State s = GroupMessages.parseState(o);
                assertNotNull(f.getName(), s);
                assertEquals(f.getName(), o.getJSONArray("groups").length(), s.groups.size());
                assertEquals(f.getName(), o.getJSONArray("pending_players").length(), s.pending.size());
                assertEquals(f.getName(), o.getInt("max_groups"), s.maxGroups);
                assertEquals(f.getName(), o.getInt("max_players"), s.maxPlayers);
                assertEquals(f.getName(), o.getJSONArray("supported_commands").length(), s.supportedCommands.size());
            }
        }
        assertTrue("there are states in the examples", states >= 3);
    }

    @Test
    public void theMultiGroupExampleGivesGroupsPlayersAndPendingOnes() throws Exception {
        JSONObject o = null;
        for (File f : examples("")) {
            if (f.getName().startsWith("03-")) {
                o = objects(read(f), "server/state").get(0);
            }
        }
        assertNotNull(o);
        GroupMessages.State s = GroupMessages.parseState(o);
        assertTrue(s.supports("move_player"));
        assertTrue(s.groups.size() >= 2);
        assertNotNull(s.groupOf(s.groups.get(0).players.get(0).playerId));
        assertNull(s.groupOf("nobody"));
    }

    @Test
    public void everyValidCommandOfTheExamplesIsBuiltExactlyAsTheExampleShowsIt() throws Exception {
        int commands = 0;
        for (File f : examples("")) {
            for (JSONObject c : objects(read(f), "client/command")) {
                commands++;
                String built = build(c);
                assertNotNull(f.getName(), built);
                JSONObject message = new JSONObject(built);
                assertEquals("client/command", message.getString("type"));
                assertTrue(f.getName() + ": " + built, sameJson(new JSONObject().put(GroupMessages.KEY, c), message.getJSONObject("payload")));
            }
        }
        assertTrue("there are commands in the examples", commands >= 4);
    }

    @Test
    public void everyInvalidStateOfTheExamplesIsRefused() throws Exception {
        int states = 0;
        for (File f : examples("invalid")) {
            for (JSONObject o : objects(read(f), "server/state")) {
                states++;
                assertNull(f.getName(), GroupMessages.parseState(o));
            }
        }
        assertTrue(states >= 8);
    }

    @Test
    public void everyInvalidCommandOfTheExamplesCannotBeBuilt() throws Exception {
        int commands = 0;
        for (File f : examples("invalid")) {
            for (JSONObject c : objects(read(f), "client/command")) {
                commands++;
                try {
                    String built = build(c);
                    // a command that the API cannot express at all (unknown, or with fields the command does not take) is refused as well
                    assertNull(f.getName() + " was built: " + built, built);
                } catch (IllegalArgumentException refused) {
                    // refused for its value
                }
            }
        }
        assertTrue(commands >= 10);
    }

    // ------------------------------------------------------------------ the state

    private static JSONObject state() throws Exception {
        return new JSONObject("{\"supported_commands\":[\"add_player\",\"remove_player\"],\"max_groups\":1,\"max_players\":8,\"groups\":[{\"group_id\":\""
                + GROUP_A + "\",\"group_name\":\"Home\",\"playback_state\":\"playing\",\"players\":[{\"player_id\":\"kitchen\",\"name\":\"Kitchen\","
                + "\"removable\":true}]}],\"pending_players\":[{\"player_id\":\"garage\",\"state\":\"error\",\"error\":\"no route\"},"
                + "{\"player_id\":\"hall\",\"name\":\"Hall\",\"state\":\"connecting\"}]}");
    }

    @Test
    public void aStateIsReadWithEveryField() throws Exception {
        GroupMessages.State s = GroupMessages.parseState(state());
        assertNotNull(s);
        assertTrue(s.supports("add_player"));
        assertFalse(s.supports("move_player"));
        assertEquals(1, s.maxGroups);
        assertEquals(8, s.maxPlayers);
        assertEquals(GROUP_A, s.groups.get(0).groupId);
        assertEquals("Home", s.groups.get(0).groupName);
        assertTrue(s.groups.get(0).playing);
        assertEquals("kitchen", s.groups.get(0).players.get(0).playerId);
        assertEquals("Kitchen", s.groups.get(0).players.get(0).name);
        assertTrue(s.groups.get(0).players.get(0).removable);
        assertEquals("garage", s.pending.get(0).playerId);
        assertNull(s.pending.get(0).name);
        assertEquals("no route", s.pending.get(0).error);
        assertTrue(s.pending.get(0).failed());
        assertEquals("Hall", s.pending.get(1).name);
        assertFalse(s.pending.get(1).failed());
    }

    @Test
    public void aStateWithAnEmptyListOfGroupsIsValid() throws Exception {
        JSONObject o = state();
        o.put("groups", new JSONArray());
        o.put("pending_players", new JSONArray());
        GroupMessages.State s = GroupMessages.parseState(o);
        assertNotNull(s);
        assertTrue(s.groups.isEmpty());
    }

    private static void refused(String what, JSONObject o) {
        assertNull(what, GroupMessages.parseState(o));
    }

    @Test
    public void aStateThatBreaksARuleIsRefused() throws Exception {
        JSONObject o;
        for (String missing : new String[] {"supported_commands", "max_groups", "max_players", "groups", "pending_players"}) {
            o = state();
            o.remove(missing);
            refused("without " + missing, o);
        }
        o = state();
        o.put("max_groups", 0);
        refused("max_groups 0", o);
        o = state();
        o.put("max_players", 0);
        refused("max_players 0", o);
        o = state();
        o.put("max_groups", 1.5);
        refused("max_groups a fraction", o);
        o = state();
        o.put("supported_commands", new JSONArray(Arrays.asList("add_player", "add_player")));
        refused("a command twice", o);
        o = state();
        o.put("supported_commands", new JSONArray(Collections.singletonList("dissolve")));
        refused("an unknown command", o);
        o = state();
        o.put("supported_commands", new JSONArray(Arrays.asList("move_player")));
        refused("move_player with one group", o);
        o = state();
        o.getJSONArray("groups").getJSONObject(0).put("group_id", "short");
        refused("a short group id", o);
        o = state();
        o.getJSONArray("groups").getJSONObject(0).put("group_id", GROUP_A.substring(1) + "+");
        refused("a group id with a character that is not base64url", o);
        o = state();
        o.getJSONArray("groups").getJSONObject(0).put("playback_state", "paused");
        refused("playback_state paused", o);
        o = state();
        o.getJSONArray("groups").getJSONObject(0).put("players", new JSONArray());
        refused("a group without a player", o);
        o = state();
        o.getJSONArray("groups").put(o.getJSONArray("groups").getJSONObject(0));
        refused("two groups of the same id", o);
        o = state();
        o.getJSONArray("groups").getJSONObject(0).getJSONArray("players").getJSONObject(0).put("player_id", "garage");
        refused("a player id that is also pending", o);
        o = state();
        o.getJSONArray("groups").getJSONObject(0).getJSONArray("players").getJSONObject(0).put("player_id", "");
        refused("an empty player id", o);
        o = state();
        o.getJSONArray("groups").getJSONObject(0).put("group_name", repeat("x", 65));
        refused("a group name of 65 bytes", o);
        o = state();
        o.getJSONArray("groups").getJSONObject(0).put("group_name", repeat("\u00e4", 33));
        refused("a group name of 33 two byte characters", o);
        o = state();
        o.getJSONArray("pending_players").getJSONObject(0).remove("error");
        refused("an error without its text", o);
        o = state();
        o.getJSONArray("pending_players").getJSONObject(1).put("error", "x");
        refused("a text without an error", o);
        o = state();
        o.getJSONArray("pending_players").getJSONObject(0).put("error", repeat("e", 256));
        refused("an error of 256 bytes", o);
        o = state();
        o.getJSONArray("pending_players").getJSONObject(0).put("state", "waiting");
        refused("a pending state that does not exist", o);
        o = state();
        o.put("max_players", 2);
        refused("more players than max_players", o);
        o = state();
        o.put("groups", "none");
        refused("groups that is not a list", o);
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append(s);
        }
        return b.toString();
    }

    @Test
    public void moreGroupsThanMaxGroupsIsRefusedAndFieldsOfAnotherRevisionAreIgnored() throws Exception {
        JSONObject o = state();
        o.put("max_groups", 2);
        o.put("supported_commands", new JSONArray(Arrays.asList("move_player")));
        o.getJSONArray("groups").put(new JSONObject(o.getJSONArray("groups").getJSONObject(0).toString()).put("group_id", GROUP_B)
                .put("players", new JSONArray().put(new JSONObject("{\"player_id\":\"bath\",\"name\":\"Bath\",\"removable\":false}"))));
        o.put("max_players", 8);
        GroupMessages.State s = GroupMessages.parseState(o);
        assertNotNull(s);
        assertEquals(2, s.groups.size());
        o.put("max_groups", 1);
        o.put("supported_commands", new JSONArray());
        refused("two groups with max_groups 1", o);
        o = state();
        o.put("a_new_field", 7);
        assertNotNull("a member that this revision does not know is ignored", GroupMessages.parseState(o));
    }

    // ------------------------------------------------------------------ the commands

    @Test
    public void theCommandBuildersRefuseWhatTheSpecificationDoesNotAllow() {
        assertNotNull(GroupMessages.addPlayer("h", 1, null, null, null));
        assertNotNull(GroupMessages.addPlayer(repeat("h", 255), 65535, "/p", "N", GROUP_A));
        String[] refusals = {"empty host", "long host", "port 0", "port 65536", "empty path", "long path", "long name", "bad group id"};
        Runnable[] calls = {
                () -> GroupMessages.addPlayer("", 1, null, null, null),
                () -> GroupMessages.addPlayer(repeat("h", 256), 1, null, null, null),
                () -> GroupMessages.addPlayer("h", 0, null, null, null),
                () -> GroupMessages.addPlayer("h", 65536, null, null, null),
                () -> GroupMessages.addPlayer("h", 1, "", null, null),
                () -> GroupMessages.addPlayer("h", 1, repeat("p", 256), null, null),
                () -> GroupMessages.addPlayer("h", 1, null, repeat("n", 65), null),
                () -> GroupMessages.addPlayer("h", 1, null, null, "short")};
        for (int i = 0; i < calls.length; i++) {
            try {
                calls[i].run();
                fail(refusals[i] + " was accepted");
            } catch (IllegalArgumentException expected) {
                // refused
            }
        }
        try {
            GroupMessages.removePlayer("");
            fail("an empty player id");
        } catch (IllegalArgumentException expected) {
            // refused
        }
        try {
            GroupMessages.removePlayer(repeat("p", 65));
            fail("a long player id");
        } catch (IllegalArgumentException expected) {
            // refused
        }
        try {
            GroupMessages.renameGroup(GROUP_A, "");
            fail("an empty group name");
        } catch (IllegalArgumentException expected) {
            // refused
        }
        try {
            GroupMessages.renameGroup(GROUP_A, repeat("\u00e4", 33));
            fail("a group name of 66 bytes");
        } catch (IllegalArgumentException expected) {
            // refused
        }
        try {
            GroupMessages.movePlayer("p", "short");
            fail("a bad group id");
        } catch (IllegalArgumentException expected) {
            // refused
        }
        assertNotNull(GroupMessages.renameGroup(GROUP_A, repeat("\u00e4", 32)));
    }

    @Test
    public void theHelloListsTheRoleOnlyWhenAskedAndTheSessionAsksForIt() throws Exception {
        JSONObject without = Envelope.parse(ControllerMessages.clientHello("n", "YAACC", null, false, null, false)
                .getBytes(StandardCharsets.UTF_8)).payload();
        assertEquals(3, without.getJSONArray("supported_roles").length());
        JSONObject with = Envelope.parse(ControllerMessages.clientHello("n", "YAACC", null, false, null, false, true)
                .getBytes(StandardCharsets.UTF_8)).payload();
        assertEquals(4, with.getJSONArray("supported_roles").length());
        assertEquals("_yaacc_group@v1", with.getJSONArray("supported_roles").getString(3));
    }

    @Test
    public void theServerStateParserKeepsTheGroupObjectAndIgnoresABadOne() throws Exception {
        JSONObject good = new JSONObject().put(GroupMessages.KEY, state());
        ControllerMessages.ServerState s = ControllerMessages.parseServerState(good);
        assertNotNull(s.group);
        assertNull(s.controller);
        JSONObject bad = new JSONObject().put(GroupMessages.KEY, state().put("max_groups", 0));
        ControllerMessages.ServerState b = ControllerMessages.parseServerState(bad); // no exception: the connection stays
        assertNull(b.group);
        assertTrue(b.hasGroupObject);
    }
}
