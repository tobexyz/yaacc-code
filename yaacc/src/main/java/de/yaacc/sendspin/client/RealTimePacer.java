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

import java.util.function.LongSupplier;

/**
 * Holds the producer of audio at real time (issue #325, the source role): the player of the app hands over audio as fast as it decodes it
 * unless something waits for it, and a source has no player at the other end that does. Each piece says how long it lasts; the writer
 * waits so that the audio handed over is never more than a short head start ahead of the clock. A gap (a pause, a seek) starts the
 * schedule again. Not thread safe: one writer.
 */
public final class RealTimePacer {

    /** How far ahead of the clock the audio may run. */
    static final long HEAD_START_NANOS = 100_000_000L;
    /** A gap longer than this since the schedule was met starts it again. */
    private static final long GAP_NANOS = 250_000_000L;

    /** Waits for some time. */
    public interface Sleeper {
        void sleep(long nanos) throws InterruptedException;
    }

    private final LongSupplier nanos;
    private final Sleeper sleeper;
    private long due = Long.MIN_VALUE;

    public RealTimePacer(LongSupplier nanos, Sleeper sleeper) {
        this.nanos = nanos;
        this.sleeper = sleeper;
    }

    /** The system clock and {@link Thread#sleep}. */
    public static RealTimePacer system() {
        return new RealTimePacer(System::nanoTime, n -> Thread.sleep(n / 1_000_000L, (int) (n % 1_000_000L)));
    }

    /** Starts the schedule again (the next piece is a new start). */
    public void reset() {
        due = Long.MIN_VALUE;
    }

    /** @param durationNanos how long the piece that was just handed over lasts; waits as long as the writer is ahead */
    public void pace(long durationNanos) throws InterruptedException {
        long now = nanos.getAsLong();
        if (due == Long.MIN_VALUE || now - due > GAP_NANOS) {
            due = now; // the first piece, or the producer stood still: the schedule starts at now
        }
        due += durationNanos;
        long wait = due - HEAD_START_NANOS - now;
        if (wait > 0) {
            sleeper.sleep(wait);
        }
    }
}
