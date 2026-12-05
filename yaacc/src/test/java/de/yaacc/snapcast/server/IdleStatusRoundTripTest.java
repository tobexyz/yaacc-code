/*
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
package de.yaacc.snapcast.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import de.yaacc.snapcast.SnapcastIdleGroup;
import de.yaacc.snapcast.control.SnapcastServerStatus;

/** What the built-in server answers to Server.GetStatus before any client has connected, read as the app reads it. */
public class IdleStatusRoundTripTest {
    @Test
    public void theStatusOfAServerWithoutClientsGivesThePlaceholderCard() throws Exception {
        ServerState state = new ServerState("Phone", "6.1.0", 1000, () -> "g-1", () -> 0L);
        JSONObject result = state.status();
        SnapcastServerStatus status = SnapcastServerStatus.fromResult(result);
        assertTrue(status.getInfo().isYaacc());
        assertTrue(status.getGroups().isEmpty());
        assertNotNull(SnapcastIdleGroup.of(status));
        assertEquals(SnapcastIdleGroup.ID, SnapcastIdleGroup.of(status).getId());
    }
}
