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
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/** The read of a main-thread-only value from the poll thread of the controller role (the crash "Player is accessed on the wrong thread"). */
public class MainThreadReadTest {

    private static ExecutorService mainLike() {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "fake-main");
            t.setDaemon(true);
            return t;
        });
    }

    @Test
    public void theValueIsReadOnTheMainThreadAndNotOnTheCallersThread() {
        ExecutorService main = mainLike();
        MainThreadRead reader = new MainThreadRead(main, 2000L);
        AtomicReference<String> ranOn = new AtomicReference<>();

        long value = reader.read(false, () -> {
            ranOn.set(Thread.currentThread().getName());
            return 42L;
        }, -1L);

        assertEquals(42L, value);
        assertEquals("fake-main", ranOn.get());
        main.shutdownNow();
    }

    @Test
    public void onTheMainThreadItselfTheValueIsReadAtOnceWithoutPosting() {
        MainThreadRead reader = new MainThreadRead(r -> {
            throw new AssertionError("nothing is posted");
        }, 2000L);
        AtomicReference<String> ranOn = new AtomicReference<>();

        long value = reader.read(true, () -> {
            ranOn.set(Thread.currentThread().getName());
            return 7L;
        }, -1L);

        assertEquals(7L, value);
        assertEquals(Thread.currentThread().getName(), ranOn.get());
    }

    @Test
    public void aBusyMainThreadGivesTheLastValueAfterTheTimeout() {
        ExecutorService main = mainLike();
        MainThreadRead reader = new MainThreadRead(main, 100L);
        main.execute(() -> {
            try {
                Thread.sleep(1500L);
            } catch (InterruptedException ignored) {
                // stopped
            }
        });
        long start = System.nanoTime();

        long value = reader.read(false, () -> 1L, 99L);

        assertEquals(99L, value);
        assertNotEquals("it did not wait for the busy thread", true, (System.nanoTime() - start) > 1_000_000_000L);
        main.shutdownNow();
    }

    @Test
    public void aFailingReadGivesTheLastValue() {
        ExecutorService main = mainLike();
        MainThreadRead reader = new MainThreadRead(main, 2000L);

        assertEquals(5L, (long) reader.read(false, () -> {
            throw new IllegalStateException("player released");
        }, 5L));
        assertEquals(5L, (long) new MainThreadRead(main, 2000L).read(true, () -> {
            throw new IllegalStateException("player released");
        }, 5L));
        main.shutdownNow();
    }

    @Test
    public void aMainThreadThatTakesNoMoreWorkGivesTheLastValue() {
        MainThreadRead reader = new MainThreadRead(r -> {
            throw new java.util.concurrent.RejectedExecutionException();
        }, 100L);

        assertEquals(3L, (long) reader.read(false, () -> 1L, 3L));
    }
}
