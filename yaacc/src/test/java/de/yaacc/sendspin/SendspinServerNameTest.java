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

/** The name of the Sendspin server is the shared "network name for local server" of the app, like for UPnP and Snapcast. */
public class SendspinServerNameTest {

    @Test
    public void theNameOfTheSettingIsUsed() {
        assertEquals("Living room", SendspinSettings.serverName("Living room"));
    }

    @Test
    public void noNameOrABlankOneIsTheDefaultOfTheOtherProtocols() {
        assertEquals("YAACC", SendspinSettings.serverName(null));
        assertEquals("YAACC", SendspinSettings.serverName(""));
        assertEquals("YAACC", SendspinSettings.serverName("  \t "));
    }

    @Test
    public void spacesAroundAreDroppedAndControlCharactersAreNot_part_of_a_name() {
        assertEquals("Kitchen", SendspinSettings.serverName("  Kitchen \n"));
        assertEquals("AB", SendspinSettings.serverName("A\u0000B"));
    }

    @Test
    public void aVeryLongNameIsCutToWhatARowCanShow() {
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            many.append('x');
        }
        assertEquals(64, SendspinSettings.serverName(many.toString()).length());
    }
}
