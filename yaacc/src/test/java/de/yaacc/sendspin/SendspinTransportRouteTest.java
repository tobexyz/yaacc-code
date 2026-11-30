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

import org.junit.Test;

/**
 * Where the play, pause and stop buttons of the card of a Sendspin player go (owner, 2026-11-30: on the second phone the card of the
 * first one had buttons that did nothing, because this app played nothing to it and the first phone's own server was not asked).
 */
public class SendspinTransportRouteTest {

    @Test
    public void whatThisAppPlaysToThePlayerIsControlledFirst() {
        assertEquals(SendspinTransportRoute.OWN_PLAYER, SendspinTransportRoute.of(true, true));
        assertEquals(SendspinTransportRoute.OWN_PLAYER, SendspinTransportRoute.of(true, false));
    }

    @Test
    public void withoutAPlayerOfThisAppTheServerOfThePhoneBehindTheCardIsControlled() {
        assertEquals(SendspinTransportRoute.REMOTE_SERVER, SendspinTransportRoute.of(false, true));
    }

    @Test
    public void withNeitherTheButtonsDoNothing() {
        assertEquals(SendspinTransportRoute.NOTHING, SendspinTransportRoute.of(false, false));
    }
}
