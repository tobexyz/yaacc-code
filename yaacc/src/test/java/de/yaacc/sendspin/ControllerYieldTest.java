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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/**
 * This phone's player and its controller session use one identity (one client id). A server such as Music Assistant keeps one connection
 * for a client id and replaces the older one when a second connection arrives, so a controller session that connects to the server that
 * streams to the player cuts the player's connection (no sound). The controller session therefore yields to the player.
 */
public class ControllerYieldTest {

    @Test
    public void aServerThatIsConnectedToThePlayerIsNotConnectedToAsAController() {
        assertTrue(ControllerYield.shouldYield("server-1", false, Arrays.asList("server-1", "server-2")));
    }

    @Test
    public void aServerThatIsNotConnectedToThePlayerIsNotAffected() {
        assertFalse(ControllerYield.shouldYield("server-3", false, Arrays.asList("server-1", "server-2")));
        assertFalse(ControllerYield.shouldYield("server-1", false, Collections.<String>emptyList()));
    }

    @Test
    public void aYaaccServerKeepsTheControllerSessionBesideThePlayer() {
        // the server of another YAACC phone keeps one connection per endpoint: both work together (remote control of the phone behind a card)
        assertFalse(ControllerYield.shouldYield("server-1", true, Collections.singletonList("server-1")));
    }

    @Test
    public void anUnknownServerIdDoesNotYield() {
        assertFalse(ControllerYield.shouldYield(null, false, Collections.singletonList("server-1")));
        assertFalse(ControllerYield.shouldYield("", false, Collections.singletonList("")));
    }

    @Test
    public void aServerThatKeepsBothConnectionsIsNotAvoidedWhateverItIs() {
        // the ESP multiroom server announces parallel=1: its controller connection (the phone dials it) and its player connection (it dials the phone) are two connections
        // of one client id that it does not make one of; the card then keeps the controller, with the link button and the volume
        assertFalse(ControllerYield.shouldYield("esp-server", true, Arrays.asList("esp-server", "other")));
    }
}
