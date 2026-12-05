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

import java.util.function.BooleanSupplier;

/**
 * Holds one "page" of a discovery gate for as long as a setting wants it, so that what the gate runs (the listener and the announcement of
 * the server) does not depend on a receivers page being open. {@link #sync} is called when the setting may have changed. Pure.
 */
final class GateHold {

    private final BooleanSupplier wanted;
    private final Runnable acquire;
    private final Runnable release;
    private boolean held;

    GateHold(BooleanSupplier wanted, Runnable acquire, Runnable release) {
        this.wanted = wanted;
        this.acquire = acquire;
        this.release = release;
    }

    synchronized void sync() {
        boolean want;
        try {
            want = wanted.getAsBoolean();
        } catch (RuntimeException unreadable) {
            want = false;
        }
        if (want && !held) {
            held = true;
            acquire.run();
        } else if (!want && held) {
            held = false;
            release.run();
        }
    }
}
