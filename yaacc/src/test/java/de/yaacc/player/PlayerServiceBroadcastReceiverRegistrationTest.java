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
package de.yaacc.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.BroadcastReceiver;
import android.content.IntentFilter;

import org.junit.Test;

/**
 * The receiver of the service is registered once and unregistered once, when the service ends. It used to be unregistered when
 * a client unbound (a second unbind threw, and after the first one the "next item" broadcasts of the timers were lost while the
 * service went on), and not at all when the service ended without an unbind (a leaked receiver).
 */
public class PlayerServiceBroadcastReceiverRegistrationTest {

    private static class FakeRegistrar implements PlayerServiceBroadcastReceiver.Registrar {
        int registered;
        int unregistered;
        boolean unregisterThrows;

        @Override
        public void register(BroadcastReceiver receiver, IntentFilter filter) {
            registered++;
        }

        @Override
        public void unregister(BroadcastReceiver receiver) {
            unregistered++;
            if (unregisterThrows) {
                throw new IllegalArgumentException("Receiver not registered");
            }
        }
    }

    @Test
    public void registeringTwiceRegistersOnce() {
        FakeRegistrar r = new FakeRegistrar();
        PlayerServiceBroadcastReceiver receiver = new PlayerServiceBroadcastReceiver(null, r);
        receiver.registerReceiver();
        receiver.registerReceiver();
        assertEquals(1, r.registered);
        assertTrue(receiver.isRegistered());
    }

    @Test
    public void unregisteringTwiceUnregistersOnce() {
        FakeRegistrar r = new FakeRegistrar();
        PlayerServiceBroadcastReceiver receiver = new PlayerServiceBroadcastReceiver(null, r);
        receiver.registerReceiver();
        receiver.unregisterReceiver();
        receiver.unregisterReceiver();
        assertEquals(1, r.unregistered);
        assertFalse(receiver.isRegistered());
    }

    @Test
    public void unregisteringWithoutRegisteringDoesNothing() {
        FakeRegistrar r = new FakeRegistrar();
        PlayerServiceBroadcastReceiver receiver = new PlayerServiceBroadcastReceiver(null, r);
        receiver.unregisterReceiver();
        assertEquals(0, r.unregistered);
    }

    @Test
    public void aReceiverThatTheSystemAlreadyDroppedDoesNotMakeUnregisteringThrow() {
        FakeRegistrar r = new FakeRegistrar();
        r.unregisterThrows = true;
        PlayerServiceBroadcastReceiver receiver = new PlayerServiceBroadcastReceiver(null, r);
        receiver.registerReceiver();
        receiver.unregisterReceiver();  // must not throw
        assertFalse(receiver.isRegistered());
    }

    @Test
    public void itCanBeRegisteredAgainAfterItWasUnregistered() {
        FakeRegistrar r = new FakeRegistrar();
        PlayerServiceBroadcastReceiver receiver = new PlayerServiceBroadcastReceiver(null, r);
        receiver.registerReceiver();
        receiver.unregisterReceiver();
        receiver.registerReceiver();
        assertEquals(2, r.registered);
        assertTrue(receiver.isRegistered());
    }
}
