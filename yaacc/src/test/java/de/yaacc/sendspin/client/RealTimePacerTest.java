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
package de.yaacc.sendspin.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Keeps the audio of a player at real time when nothing else paces it: sleeps so that the audio handed over is not ahead of the clock. */
public class RealTimePacerTest {

    private long now = 0L;
    private long slept = 0L;
    private final RealTimePacer pacer = new RealTimePacer(() -> now, nanos -> {
        slept += nanos;
        now += nanos;
    });

    private static final long MS = 1_000_000L;

    @Test
    public void audioFasterThanTheClockWaitsForTheClock() throws Exception {
        pacer.pace(100 * MS); // the first piece is not waited for: it is the start
        pacer.pace(100 * MS);
        pacer.pace(100 * MS);
        // 300 ms of audio handed over at 0 ms: the writer is held back until the audio is at most the head start ahead
        assertEquals(300 * MS - RealTimePacer.HEAD_START_NANOS, now, 1);
    }

    @Test
    public void audioAtTheSpeedOfTheClockIsNeverWaitedFor() throws Exception {
        for (int i = 0; i < 20; i++) {
            pacer.pace(20 * MS);
            now += 20 * MS; // the producer itself takes as long as the audio lasts
        }
        assertTrue("waited " + slept, slept <= RealTimePacer.HEAD_START_NANOS);
    }

    @Test
    public void aGapStartsTheScheduleAgain() throws Exception {
        pacer.pace(100 * MS);
        now += 5_000 * MS; // paused for five seconds
        long before = slept;
        pacer.pace(100 * MS);
        assertEquals(before, slept); // not waiting to make up for the pause
        pacer.pace(100 * MS);
        pacer.pace(100 * MS);
        assertTrue(slept > before);
        assertEquals(5_000 * MS + 300 * MS - RealTimePacer.HEAD_START_NANOS, now, 1);
    }
}
