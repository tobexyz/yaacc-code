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
package de.yaacc.snapcast.discovery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import de.yaacc.multiroom.discovery.ServerEndpoint;

import org.junit.Test;

/** The default port of a snapserver on the shared endpoint parser. Plain JVM. */
public class SnapcastEndpointsTest {

    @Test
    public void aTextWithoutAPortGetsTheControlPortOfASnapserver() {
        assertEquals(1705, SnapcastEndpoints.CONTROL_PORT);
        assertEquals(ServerEndpoint.parse("192.168.1.5:1705", 1705), SnapcastEndpoints.parse("192.168.1.5"));
        assertEquals(1705, SnapcastEndpoints.parse("snap.local").getPort());
    }

    @Test
    public void aPortInTheTextIsKept() {
        assertEquals(1706, SnapcastEndpoints.parse("192.168.1.5:1706").getPort());
    }

    @Test
    public void aTextThatIsNoEndpointGivesNull() {
        assertNull(SnapcastEndpoints.parse("http://host"));
        assertNull(SnapcastEndpoints.parse("ho st"));
    }

    @Test
    public void theSharedParserTakesTheDefaultPortOfTheCaller() {
        assertEquals(12345, ServerEndpoint.parse("192.168.1.5", 12345).getPort());
    }
}
