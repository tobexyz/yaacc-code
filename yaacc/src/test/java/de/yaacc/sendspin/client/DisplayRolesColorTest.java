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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import de.yaacc.sendspin.session.ControllerMessages;
import de.yaacc.sendspin.session.ControllerServerMessages;

import org.json.JSONObject;
import org.junit.Test;

/** The colours of the colour role are scheduled: each takes effect at its time, and a newer one must not wipe out the ones that wait. */
public class DisplayRolesColorTest {

    private static ControllerMessages.ServerState color(long timestamp, int red) throws Exception {
        ControllerServerMessages.ColorView view = new ControllerServerMessages.ColorView(timestamp, new int[]{1, 2, 3}, new int[]{4, 5, 6},
                new int[]{red, 0, 0}, new int[]{7, 8, 9}, new int[]{10, 11, 12}, new int[]{13, 14, 15});
        return ControllerMessages.parseServerState(new JSONObject(ControllerServerMessages.serverState(null, null, view)).getJSONObject("payload"));
    }

    @Test
    public void aColourThatIsDueIsShownAtOnce() throws Exception {
        DisplayRoles roles = new DisplayRoles();

        roles.accept(color(1_000_000L, 100), 2_000_000L, true, true);

        assertEquals(100, roles.color(2_000_000L).primary[0]);
    }

    @Test
    public void colourSentFarAheadEachTakeEffectAtTheirOwnTime() throws Exception {
        DisplayRoles roles = new DisplayRoles();
        // a server that sends the colours of the next 1.25 s as they are made: every 150 ms a new one, each for a later time
        long now = 10_000_000L;
        for (int i = 0; i < 9; i++) {
            roles.accept(color(now + 1_250_000L + i * 150_000L, 10 + i * 10), now + i * 150_000L, true, true);
        }

        assertNull("nothing is due yet", roles.color(now + 1_000_000L));
        assertEquals("the first becomes due", 10, roles.color(now + 1_260_000L).primary[0]);
        assertEquals("then the third (the one in between are passed)", 30, roles.color(now + 1_560_000L).primary[0]);
        assertEquals("then the last", 90, roles.color(now + 3_000_000L).primary[0]);
    }

    @Test
    public void theColourThatWasShownStaysUntilTheNextIsDue() throws Exception {
        DisplayRoles roles = new DisplayRoles();
        roles.accept(color(1_000_000L, 50), 2_000_000L, true, true);
        roles.accept(color(9_000_000L, 200), 2_100_000L, true, true);

        assertEquals(50, roles.color(5_000_000L).primary[0]);
        assertEquals(200, roles.color(9_000_001L).primary[0]);
    }

    @Test
    public void aFloodOfScheduledColoursIsBounded() throws Exception {
        DisplayRoles roles = new DisplayRoles();
        for (int i = 0; i < 10_000; i++) {
            roles.accept(color(100_000_000L + i, 7), 1L, true, true);
        }

        assertNotNull(roles.color(100_000_000L + 20_000L));
    }
}
