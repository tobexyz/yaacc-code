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

import java.util.Arrays;
import java.util.Collections;

/** The line of the card of this phone as a player that names the servers it is connected to: the one that plays and the others. */
public class SendspinSelfServersTest {

    private static final String WAITING = "waiting";
    private static final String PLAYING = "playing from %1$s";
    private static final String CONNECTED = "connected to %1$s";
    private static final String ALSO = "also connected to %1$s";

    private static String line(String playing, String... idle) {
        return SendspinSelfServers.text(playing, Arrays.asList(idle), WAITING, PLAYING, CONNECTED, ALSO);
    }

    @Test
    public void noServerWaits() {
        assertEquals("waiting", SendspinSelfServers.text(null, Collections.<String>emptyList(), WAITING, PLAYING, CONNECTED, ALSO));
    }

    @Test
    public void oneServerThatPlaysOrIsConnected() {
        assertEquals("playing from Music Assistant", line("Music Assistant"));
        assertEquals("connected to Music Assistant", line(null, "Music Assistant"));
    }

    @Test
    public void everyServerIsNamedTheOnePlayingFirst() {
        assertEquals("connected to A, B, C", line(null, "A", "B", "C"));
        assertEquals("playing from A, also connected to B, C", line("A", "B", "C"));
    }

    @Test
    public void aNameThatIsThereTwiceIsNamedOnce() {
        assertEquals("connected to YAACC", line(null, "YAACC", "YAACC"));
        assertEquals("playing from YAACC", line("YAACC", "YAACC"));
    }

    @Test
    public void aServerWithoutNameIsNotListedAsAnEmptyName() {
        assertEquals("waiting", line(null, "", "  "));
        assertEquals("playing from A", line("A", ""));
    }
}
