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

/** The name this phone gives in the hello of a Sendspin client (player, controller, source): "YAACC", or the shared network name if it is set. */
public class SendspinClientNameTest {

    @Test
    public void theNameIsYaaccUnlessTheNetworkNameIsSet() {
        assertEquals("YAACC", SendspinSettings.clientName(null));
        assertEquals("YAACC", SendspinSettings.clientName(""));
        assertEquals("YAACC", SendspinSettings.clientName("   \t"));
        assertEquals("Living room", SendspinSettings.clientName("Living room"));
    }

    @Test
    public void theSetNameIsCleanedAndCut() {
        assertEquals("Kitchen", SendspinSettings.clientName("  Kitchen \n"));
        assertEquals("AB", SendspinSettings.clientName("A\u0000B"));
        StringBuilder long80 = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            long80.append('x');
        }
        assertEquals(64, SendspinSettings.clientName(long80.toString()).length());
    }

    @Test
    public void theNameOfTheServerKeepsItsDefault() {
        assertEquals("YAACC", SendspinSettings.serverName(""));
    }
}
