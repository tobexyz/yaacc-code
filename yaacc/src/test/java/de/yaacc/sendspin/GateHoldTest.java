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

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The server of this phone listens and announces itself while the Sendspin services are on, also with no receivers page open (owner,
 * 2026-11-30: the other phone found no server because the page of this one was closed): the hub holds one page of the gate for as long as
 * the setting wants it.
 */
public class GateHoldTest {

    private final AtomicBoolean wanted = new AtomicBoolean();
    private final AtomicInteger held = new AtomicInteger();
    private final AtomicInteger acquired = new AtomicInteger();
    private final GateHold hold = new GateHold(wanted::get, () -> {
        held.incrementAndGet();
        acquired.incrementAndGet();
    }, held::decrementAndGet);

    @Test
    public void nothingIsHeldWhileItIsNotWanted() {
        hold.sync();
        assertEquals(0, held.get());
        assertEquals(0, acquired.get());
    }

    @Test
    public void onePageIsHeldWhileItIsWantedHoweverOftenItIsChecked() {
        wanted.set(true);
        hold.sync();
        hold.sync();
        hold.sync();
        assertEquals(1, held.get());
        assertEquals(1, acquired.get());
    }

    @Test
    public void thePageIsGivenBackOnceWhenItIsNotWantedAnyMore() {
        wanted.set(true);
        hold.sync();
        wanted.set(false);
        hold.sync();
        hold.sync();
        assertEquals(0, held.get());
    }

    @Test
    public void itCanBeHeldAgain() {
        wanted.set(true);
        hold.sync();
        wanted.set(false);
        hold.sync();
        wanted.set(true);
        hold.sync();
        assertEquals(1, held.get());
        assertEquals(2, acquired.get());
    }

    @Test
    public void aSettingThatCanNotBeReadIsNotWanted() {
        GateHold broken = new GateHold(() -> {
            throw new ClassCastException();
        }, held::incrementAndGet, held::decrementAndGet);
        broken.sync();
        assertEquals(0, held.get());
    }
}
