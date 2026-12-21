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

    @Test
    public void theSignatureChangesWithWhatTheSheetShows() throws Exception {
        String a = SendspinGroupRules.signature(state("[\"add_player\"]", 1, "[" + group(GROUP_A, "Home", player("k", "K", true)) + "]", "[]"));
        String same = SendspinGroupRules.signature(state("[\"add_player\"]", 1, "[" + group(GROUP_A, "Home", player("k", "K", true)) + "]", "[]"));
        String moreCommands = SendspinGroupRules.signature(state("[\"add_player\",\"remove_player\"]", 1, "[" + group(GROUP_A, "Home", player("k", "K", true)) + "]", "[]"));
        String pending = SendspinGroupRules.signature(state("[\"add_player\"]", 1, "[" + group(GROUP_A, "Home", player("k", "K", true)) + "]",
                "[{\"player_id\":\"x\",\"state\":\"connecting\"}]"));
        assertEquals(a, same);
        assertFalse(a.equals(moreCommands));
        assertFalse(a.equals(pending));
        assertEquals("", SendspinGroupRules.signature(null));
    }
}
