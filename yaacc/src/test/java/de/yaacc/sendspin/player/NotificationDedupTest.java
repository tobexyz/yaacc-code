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
package de.yaacc.sendspin.player;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The notification of the player service is posted again only when what it shows changed: a display that gets colours five times a second
 * must not make the system shed the notifications of the app ("Package enqueue rate is 5.x").
 */
public class NotificationDedupTest {

    @Test
    public void theFirstPostIsAlwaysMade() {
        assertTrue(new NotificationDedup().changed("waiting"));
    }

    @Test
    public void theSameContentIsNotPostedAgain() {
        NotificationDedup dedup = new NotificationDedup();
        assertTrue(dedup.changed("waiting"));
        for (int i = 0; i < 20; i++) {
            assertFalse(dedup.changed("waiting"));
        }
    }

    @Test
    public void aNewContentIsPostedAndThenKept() {
        NotificationDedup dedup = new NotificationDedup();
        dedup.changed("waiting");
        assertTrue(dedup.changed("playing|Server"));
        assertFalse(dedup.changed("playing|Server"));
        assertTrue(dedup.changed("waiting"));
    }

    @Test
    public void forgettingAllowsTheSameContentAgain() {
        NotificationDedup dedup = new NotificationDedup();
        dedup.changed("waiting");
        dedup.forget();
        assertTrue(dedup.changed("waiting"));
    }
}
