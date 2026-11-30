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

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** The repeat button of the sheet of a server card: it cycles through the repeat modes the server offers, and shows the one icon for a single "on" mode. */
public class SendspinRepeatCycleTest {

    private static Set<String> commands(String... names) {
        return new HashSet<>(Arrays.asList(names));
    }

    @Test
    public void allThreeModesCycleOffAllOneOff() {
        SendspinRepeatCycle cycle = SendspinRepeatCycle.of(commands("repeat_off", "repeat_all", "repeat_one", "play"));
        assertTrue(cycle.available());
        assertEquals("all", cycle.next("off"));
        assertEquals("one", cycle.next("all"));
        assertEquals("off", cycle.next("one"));
        assertTrue("two ways to repeat: the one icon tells them apart", cycle.showsOneIcon("one"));
        assertFalse(cycle.showsOneIcon("all"));
        assertFalse(cycle.showsOneIcon("off"));
    }

    @Test
    public void aSingleOnModeIsAlwaysShownWithTheRepeatAllIcon() {
        SendspinRepeatCycle onlyOne = SendspinRepeatCycle.of(commands("repeat_off", "repeat_one"));
        assertEquals("one", onlyOne.next("off"));
        assertEquals("off", onlyOne.next("one"));
        assertFalse("the only way to repeat is not drawn as repeat one", onlyOne.showsOneIcon("one"));
        SendspinRepeatCycle onlyAll = SendspinRepeatCycle.of(commands("repeat_off", "repeat_all"));
        assertEquals("all", onlyAll.next("off"));
        assertEquals("off", onlyAll.next("all"));
        assertFalse(onlyAll.showsOneIcon("all"));
    }

    @Test
    public void withoutTwoModesThereIsNothingToCycle() {
        assertFalse(SendspinRepeatCycle.of(commands("play", "pause")).available());
        assertNull(SendspinRepeatCycle.of(commands("play")).next("off"));
        assertFalse(SendspinRepeatCycle.of(commands("repeat_off")).available());
        assertFalse(SendspinRepeatCycle.of(null).available());
    }

    @Test
    public void aModeThatIsNotOfferedStartsTheCycleAtTheFirstOtherMode() {
        SendspinRepeatCycle cycle = SendspinRepeatCycle.of(commands("repeat_off", "repeat_all"));
        assertEquals("a state the server is in but does not offer: the next offered one", "off", cycle.next("one"));
        assertEquals("off", cycle.next("bogus"));
    }

    @Test
    public void theCommandOfAModeIsTheOneOfTheProtocol() {
        assertEquals("repeat_off", SendspinRepeatCycle.commandOf("off"));
        assertEquals("repeat_all", SendspinRepeatCycle.commandOf("all"));
        assertEquals("repeat_one", SendspinRepeatCycle.commandOf("one"));
    }
}
