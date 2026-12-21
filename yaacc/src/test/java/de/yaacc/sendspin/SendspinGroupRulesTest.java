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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import de.yaacc.sendspin.discovery.SendspinDirectory;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.session.GroupMessages;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** What the players sheet of a Sendspin server offers (the rules without the views). */
public class SendspinGroupRulesTest {

    private static final String GROUP_A = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8";
    private static final String GROUP_B = "ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8";

    private static GroupMessages.State state(String commands, int maxGroups, String groups, String pending) throws Exception {
        return GroupMessages.parseState(new JSONObject("{\"supported_commands\":" + commands + ",\"max_groups\":" + maxGroups
                + ",\"max_players\":8,\"groups\":" + groups + ",\"pending_players\":" + pending + "}"));
    }

    private static String group(String id, String name, String... players) {
        return "{\"group_id\":\"" + id + "\",\"group_name\":\"" + name + "\",\"playback_state\":\"stopped\",\"players\":[" + String.join(",", players) + "]}";
    }

    private static String player(String id, String name, boolean removable) {
        return "{\"player_id\":\"" + id + "\",\"name\":\"" + name + "\",\"removable\":" + removable + "}";
    }

    private static SendspinDirectory.Entry found(String host, String name) {
        return new SendspinDirectory.Entry(new Endpoint(host, 8928, null), name);
    }

    @Test
    public void foundPlayersThatTheServerHasAlreadyAreNotOffered() throws Exception {
        GroupMessages.State s = state("[\"add_player\"]", 1, "[" + group(GROUP_A, "Home", player("kitchen", "Kitchen speaker", true)) + "]",
                "[{\"player_id\":\"192.168.1.9\",\"state\":\"connecting\"}]");
        List<SendspinDirectory.Entry> all = Arrays.asList(found("192.168.1.5", "Hall"), found("kitchen", "Whatever"), found("192.168.1.7", "kitchen speaker"),
                found("192.168.1.9", "Garage"), found("127.0.0.1", "This phone"));
        List<SendspinGroupRules.Candidate> offered = SendspinGroupRules.candidates(all, s);
        assertEquals(1, offered.size());
        assertEquals("192.168.1.5", offered.get(0).endpoint.host());
        assertEquals("Hall", offered.get(0).name);
    }

    @Test
    public void everyFoundPlayerIsOfferedToAServerWithoutPlayers() throws Exception {
        GroupMessages.State s = state("[\"add_player\"]", 1, "[]", "[]");
        assertEquals(2, SendspinGroupRules.candidates(Arrays.asList(found("10.0.0.2", "A"), found("10.0.0.3", "")), s).size());
        assertEquals(0, SendspinGroupRules.candidates(new ArrayList<SendspinDirectory.Entry>(), s).size());
    }

    @Test
    public void theGroupANewPlayerJoinsIsTheOneTheUserLooksAtOrTheFirst() throws Exception {
        GroupMessages.State s = state("[\"add_player\",\"move_player\"]", 4, "[" + group(GROUP_A, "A", player("a", "A", true)) + ","
                + group(GROUP_B, "B", player("b", "B", true)) + "]", "[]");
        assertEquals(GROUP_A, SendspinGroupRules.joinGroupId(s, null));
        assertEquals(GROUP_B, SendspinGroupRules.joinGroupId(s, GROUP_B));
        assertEquals("a group that is not there any more is not named", GROUP_A, SendspinGroupRules.joinGroupId(s, "x"));
        assertNull("no group yet: the player makes its own", SendspinGroupRules.joinGroupId(state("[\"add_player\"]", 1, "[]", "[]"), null));
    }

    @Test
    public void whatIsOfferedFollowsTheCommandsOfTheServerAndTheRemovableFlag() throws Exception {
        GroupMessages.State s = state("[\"add_player\",\"remove_player\"]", 1,
                "[" + group(GROUP_A, "Home", player("kitchen", "K", true), player("hall", "H", false)) + "]", "[]");
        assertTrue(SendspinGroupRules.canAdd(s));
        assertFalse(SendspinGroupRules.canMove(s));
        assertFalse(SendspinGroupRules.canRename(s));
        assertTrue(SendspinGroupRules.canRemove(s, s.groups.get(0).players.get(0)));
        assertFalse("a player that dialled the server itself cannot be removed", SendspinGroupRules.canRemove(s, s.groups.get(0).players.get(1)));
        GroupMessages.State none = state("[]", 1, "[]", "[]");
        assertFalse(SendspinGroupRules.canAdd(none));
        assertFalse(SendspinGroupRules.canAdd(null));
    }

    @Test
    public void aPendingPlayerCanBeRemovedWhenTheServerOffersIt() throws Exception {
        GroupMessages.State s = state("[\"remove_player\"]", 1, "[]", "[{\"player_id\":\"x\",\"state\":\"error\",\"error\":\"no route\"}]");
        assertTrue(SendspinGroupRules.canRemovePending(s));
        assertFalse(SendspinGroupRules.canRemovePending(state("[\"add_player\"]", 1, "[]", "[]")));
    }

    @Test
    public void anAddressIsReadLikeTheOtherAddressesOfTheApp() {
        assertEquals("10.0.0.5", SendspinGroupRules.parseAddress(" 10.0.0.5 ").host());
        assertEquals(8928, SendspinGroupRules.parseAddress("10.0.0.5").port());
        assertEquals(9000, SendspinGroupRules.parseAddress("garage.local:9000").port());
        assertNull(SendspinGroupRules.parseAddress("http://10.0.0.5"));
        assertNull(SendspinGroupRules.parseAddress(""));
        assertNull(SendspinGroupRules.parseAddress(null));
    }

    // ------------------------------------------------------------------ the link sheet of a server card: ticks like the link sheet of a player

    private static SendspinGroupRules.LinkRow rowOf(List<SendspinGroupRules.LinkRow> rows, String key) {
        for (SendspinGroupRules.LinkRow r : rows) {
            if (key.equals(r.playerId) || (r.endpoint != null && key.equals(r.endpoint.host()))) {
                return r;
            }
        }
        return null;
    }

    @Test
    public void theRowsAreThePlayersOfTheServerAndTheOnesFoundOnTheNetwork() throws Exception {
        GroupMessages.State s = state("[\"add_player\",\"remove_player\",\"move_player\"]", 4,
                "[" + group(GROUP_A, "Home", player("kitchen", "Kitchen speaker", true), player("hall", "Hall", false)) + ","
                        + group(GROUP_B, "Bed", player("bedroom", "Bedroom", true)) + "]",
                "[{\"player_id\":\"garage\",\"state\":\"error\",\"error\":\"no route\"},{\"player_id\":\"attic\",\"state\":\"connecting\"}]");
        List<SendspinDirectory.Entry> found = Arrays.asList(found("kitchen", "Kitchen speaker"), found("192.168.1.9", "Cellar"),
                found("127.0.0.1", "This phone"));
        List<SendspinGroupRules.LinkRow> rows = SendspinGroupRules.linkRows(found, s, GROUP_A);
        assertEquals(6, rows.size()); // kitchen, hall, bedroom, garage, attic and the cellar (this phone is not offered)
        SendspinGroupRules.LinkRow kitchen = rowOf(rows, "kitchen");
        assertEquals(SendspinGroupRules.LinkStatus.IN_GROUP, kitchen.status);
        assertTrue(kitchen.ticked);
        assertTrue("the player the server has and the phone found are one row, with the address", kitchen.endpoint != null);
        SendspinGroupRules.LinkRow hall = rowOf(rows, "hall");
        assertTrue(hall.ticked);
        assertFalse("a player that dialled the server itself cannot be taken out", hall.canChange);
        SendspinGroupRules.LinkRow bed = rowOf(rows, "bedroom");
        assertEquals(SendspinGroupRules.LinkStatus.IN_OTHER_GROUP, bed.status);
        assertEquals("Bed", bed.otherGroupName);
        assertFalse(bed.ticked);
        assertTrue("it can be moved: the server offers move_player", bed.canChange);
        assertEquals(SendspinGroupRules.LinkStatus.FAILED, rowOf(rows, "garage").status);
        assertEquals("no route", rowOf(rows, "garage").error);
        assertTrue(rowOf(rows, "garage").ticked);
        assertEquals(SendspinGroupRules.LinkStatus.CONNECTING, rowOf(rows, "attic").status);
        SendspinGroupRules.LinkRow cellar = rowOf(rows, "192.168.1.9");
        assertEquals(SendspinGroupRules.LinkStatus.AVAILABLE, cellar.status);
        assertFalse(cellar.ticked);
        assertTrue(cellar.canChange);
        assertNull(cellar.playerId);
    }

    @Test
    public void aPlayerInAnotherGroupCannotBeMovedWhenTheServerDoesNotOfferIt() throws Exception {
        GroupMessages.State s = state("[\"add_player\",\"remove_player\"]", 4,
                "[" + group(GROUP_A, "Home", player("a", "A", true)) + "," + group(GROUP_B, "Bed", player("b", "B", true)) + "]", "[]");
        assertFalse(rowOf(SendspinGroupRules.linkRows(new ArrayList<SendspinDirectory.Entry>(), s, GROUP_A), "b").canChange);
    }

    @Test
    public void withoutAddNothingIsOfferedToAdd() throws Exception {
        GroupMessages.State s = state("[\"remove_player\"]", 1, "[" + group(GROUP_A, "Home", player("a", "A", true)) + "]", "[]");
        List<SendspinGroupRules.LinkRow> rows = SendspinGroupRules.linkRows(Arrays.asList(found("192.168.1.9", "Cellar")), s, GROUP_A);
        assertFalse(rowOf(rows, "192.168.1.9").canChange);
        assertTrue(rowOf(rows, "a").canChange);
    }

    @Test
    public void applyingTheTicksAddsRemovesAndMoves() throws Exception {
        GroupMessages.State s = state("[\"add_player\",\"remove_player\",\"move_player\"]", 4,
                "[" + group(GROUP_A, "Home", player("kitchen", "Kitchen", true), player("hall", "Hall", false)) + ","
                        + group(GROUP_B, "Bed", player("bedroom", "Bedroom", true)) + "]",
                "[{\"player_id\":\"garage\",\"state\":\"connecting\"}]");
        List<SendspinGroupRules.LinkRow> rows = SendspinGroupRules.linkRows(Arrays.asList(found("192.168.1.9", "Cellar")), s, GROUP_A);
        java.util.Set<String> ticked = new java.util.HashSet<>(Arrays.asList("hall", "bedroom", "192.168.1.9")); // kitchen and garage unticked
        List<SendspinGroupRules.Change> changes = SendspinGroupRules.changes(rows, ticked, GROUP_A);
        assertEquals(4, changes.size());
        int adds = 0, removes = 0, moves = 0;
        for (SendspinGroupRules.Change c : changes) {
            switch (c.kind) {
                case ADD:
                    adds++;
                    assertEquals("192.168.1.9", c.endpoint.host());
                    assertEquals("Cellar", c.name);
                    assertEquals(GROUP_A, c.groupId);
                    break;
                case REMOVE:
                    removes++;
                    assertTrue(c.playerId.equals("kitchen") || c.playerId.equals("garage"));
                    break;
                case MOVE:
                    moves++;
                    assertEquals("bedroom", c.playerId);
                    assertEquals(GROUP_A, c.groupId);
                    break;
                default:
                    fail();
            }
        }
        assertEquals(1, adds);
        assertEquals(2, removes);
        assertEquals(1, moves);
    }

    @Test
    public void nothingChangesWhenTheTicksAreAsTheyWere() throws Exception {
        GroupMessages.State s = state("[\"add_player\",\"remove_player\"]", 1, "[" + group(GROUP_A, "Home", player("a", "A", true)) + "]", "[]");
        List<SendspinGroupRules.LinkRow> rows = SendspinGroupRules.linkRows(new ArrayList<SendspinDirectory.Entry>(), s, GROUP_A);
        assertTrue(SendspinGroupRules.changes(rows, new java.util.HashSet<>(Arrays.asList("a")), GROUP_A).isEmpty());
    }

    @Test
    public void aPlayerThatCannotBeChangedIsLeftAloneWhateverTheTick() throws Exception {
        GroupMessages.State s = state("[\"add_player\",\"remove_player\"]", 1, "[" + group(GROUP_A, "Home", player("hall", "Hall", false)) + "]", "[]");
        List<SendspinGroupRules.LinkRow> rows = SendspinGroupRules.linkRows(new ArrayList<SendspinDirectory.Entry>(), s, GROUP_A);
        assertTrue(SendspinGroupRules.changes(rows, new java.util.HashSet<String>(), GROUP_A).isEmpty());
    }

    @Test
    public void aNewPlayerOfAServerWithoutAGroupGetsNoGroupId() throws Exception {
        GroupMessages.State s = state("[\"add_player\"]", 1, "[]", "[]");
        List<SendspinGroupRules.LinkRow> rows = SendspinGroupRules.linkRows(Arrays.asList(found("192.168.1.9", "Cellar")), s, null);
        List<SendspinGroupRules.Change> changes = SendspinGroupRules.changes(rows, new java.util.HashSet<>(Arrays.asList("192.168.1.9")), null);
        assertEquals(1, changes.size());
        assertNull(changes.get(0).groupId);
    }

    // ------------------------------------------------------------------ the speaker of the server itself (the player id "local")

    @Test
    public void theServerOffersItsOwnSpeakerWhenItIsSwitchedOff() throws Exception {
        GroupMessages.State s = state("[\"add_player\",\"remove_player\"]", 1, "[" + group(GROUP_A, "Home", player("kitchen", "Kitchen", true)) + "]", "[]");
        List<SendspinGroupRules.LinkRow> rows = SendspinGroupRules.linkRows(new ArrayList<SendspinDirectory.Entry>(), s, GROUP_A,
                new Endpoint("192.168.0.159", 8927, null), "ESP Multiroom Server");
        SendspinGroupRules.LinkRow own = rowOf(rows, "192.168.0.159");
        assertEquals(SendspinGroupRules.LinkStatus.AVAILABLE, own.status);
        assertFalse(own.ticked);
        assertTrue(own.canChange);
        assertEquals("the player port, not the port of the server", 8928, own.endpoint.port());
        // ticking it adds the address of the server itself: the server switches its own speaker on
        List<SendspinGroupRules.Change> changes = SendspinGroupRules.changes(rows, new java.util.HashSet<>(Arrays.asList("kitchen", "192.168.0.159")), GROUP_A);
        assertEquals(1, changes.size());
        assertEquals(SendspinGroupRules.ChangeKind.ADD, changes.get(0).kind);
        assertEquals("192.168.0.159", changes.get(0).endpoint.host());
    }

    @Test
    public void whenTheOwnSpeakerPlaysItIsAPlayerOfTheServerAndNoSecondLineIsOffered() throws Exception {
        GroupMessages.State s = state("[\"add_player\",\"remove_player\"]", 1, "[" + group(GROUP_A, "Home", player("local", "ESP (this device)", true)) + "]", "[]");
        List<SendspinGroupRules.LinkRow> rows = SendspinGroupRules.linkRows(new ArrayList<SendspinDirectory.Entry>(), s, GROUP_A,
                new Endpoint("192.168.0.159", 8927, null), "ESP");
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).ticked);
        assertTrue("it can be taken out", rows.get(0).canChange);
        List<SendspinGroupRules.Change> changes = SendspinGroupRules.changes(rows, new java.util.HashSet<String>(), GROUP_A);
        assertEquals(1, changes.size());
        assertEquals(SendspinGroupRules.ChangeKind.REMOVE, changes.get(0).kind);
        assertEquals("local", changes.get(0).playerId);
    }

    @Test
    public void theOwnSpeakerIsNotOfferedWhenTheServerDoesNotTakeNewPlayers() throws Exception {
        GroupMessages.State s = state("[\"remove_player\"]", 1, "[" + group(GROUP_A, "Home", player("kitchen", "Kitchen", true)) + "]", "[]");
        assertEquals(1, SendspinGroupRules.linkRows(new ArrayList<SendspinDirectory.Entry>(), s, GROUP_A, new Endpoint("192.168.0.159", 8927, null), "ESP").size());
        assertEquals(1, SendspinGroupRules.linkRows(new ArrayList<SendspinDirectory.Entry>(), s, GROUP_A, null, "ESP").size());
    }
}
