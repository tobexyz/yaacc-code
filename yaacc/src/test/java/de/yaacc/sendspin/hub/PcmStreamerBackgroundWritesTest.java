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
package de.yaacc.sendspin.hub;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Every member of a group is written to by a thread of its own: a player whose socket does not take data (the report of the owner: writes
 * of 6 to 10 seconds to one phone) must not stop the sound of the others. Real time and real threads: the streamer waits for the moment a
 * chunk is due.
 */
public class PcmStreamerBackgroundWritesTest {

    private static final int RATE = 44100;
    private static final int CHUNK_BYTES = RATE / 50 * 4;

    private static final class Player implements PcmStreamer.Output, PcmStreamer.Timing {
        final List<String> kinds = Collections.synchronizedList(new ArrayList<String>());
        final List<Long> timestamps = Collections.synchronizedList(new ArrayList<Long>());
        /** For every chunk: how far past its playing time it was when it was written (negative: ahead). */
        final List<Long> lateness = Collections.synchronizedList(new ArrayList<Long>());
        /** While this is not released, a write to this player does not return. */
        volatile CountDownLatch blocked;
        volatile boolean aborted;
        /** A bug in an output (not an IOException) must not take the app down. */
        volatile RuntimeException bug;

        private void block() throws IOException {
            CountDownLatch latch = blocked;
            if (latch != null) {
                try {
                    latch.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (aborted) {
                    throw new IOException("aborted");
                }
            }
        }

        @Override
        public void streamStart(long t, int sampleRate) throws IOException {
            kinds.add("start");
        }

        @Override
        public void streamClear(long t) throws IOException {
            kinds.add("clear");
        }

        @Override
        public void streamEnd() throws IOException {
            kinds.add("end");
        }

        @Override
        public void audio(long timestampMicros, long sendAheadMicros, byte[] pcm, int offset, int length) throws IOException {
            block();
            if (bug != null) {
                throw bug;
            }
            kinds.add("audio");
            timestamps.add(timestampMicros);
            lateness.add(HubClock.SYSTEM.nowMicros() - timestampMicros);
        }

        @Override
        public void abort() {
            aborted = true;
            CountDownLatch latch = blocked;
            if (latch != null) {
                latch.countDown();
            }
        }

        @Override
        public long leadMicros() {
            return 300_000L;
        }

        @Override
        public long outputDelayMicros() {
            return 0;
        }

        @Override
        public long capacityBytes() {
            return 0;
        }
    }

    private final PcmStreamer group = new PcmStreamer(HubClock.SYSTEM, RATE);

    private void play(int chunks) {
        for (int i = 0; i < chunks; i++) {
            assertTrue(group.write(new byte[CHUNK_BYTES], 0, CHUNK_BYTES));
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean() && System.nanoTime() < end) {
            Thread.sleep(10);
        }
    }

    @Test(timeout = 20_000)
    public void aMemberThatDoesNotTakeDataDoesNotHoldBackTheOthers() throws Exception {
        group.useBackgroundWrites();
        Player fast = new Player();
        Player stuck = new Player();
        stuck.blocked = new CountDownLatch(1);
        group.addMember(fast, fast);
        PcmStreamer.Member member = group.addMember(stuck, stuck);
        long began = System.nanoTime();
        play(60); // 1.2 seconds of sound
        long tookMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began);
        waitFor(() -> fast.timestamps.size() >= 60);
        assertEquals("the sound of the fast player is whole", 60, fast.timestamps.size());
        assertEquals("the producer was never late: no gap in the sound", 0, group.statistics().reanchorsLate);
        assertTrue("the producer is paced by the timeline, not by the stuck player (took " + tookMillis + " ms)", tookMillis < 3_000);
        for (long late : fast.lateness) {
            assertTrue("every chunk was written before it played", late < 0);
        }
        // the stuck player gets going again: what is already past its time is not written to it any more
        stuck.blocked.countDown();
        Thread.sleep(300);
        // (the first chunk is the one that was inside the blocked write; it can not be taken back)
        List<Long> afterwards = new ArrayList<>(stuck.lateness);
        for (long late : afterwards.subList(Math.min(1, afterwards.size()), afterwards.size())) {
            assertTrue("a chunk after its time is not written (" + late + " us late)", late < 50_000L);
        }
        assertFalse("it stays in the group", group.hasFailed(member));
    }

    @Test(timeout = 20_000)
    public void aMemberThatFallsTooFarBehindLeavesTheGroupAndItsWriteIsBroken() throws Exception {
        group.useBackgroundWrites();
        group.setMaxBacklogMillis(400);
        Player fast = new Player();
        Player stuck = new Player();
        stuck.blocked = new CountDownLatch(1);
        group.addMember(fast, fast);
        PcmStreamer.Member member = group.addMember(stuck, stuck);
        play(60);
        assertTrue("its write was broken", stuck.aborted);
        assertTrue("it left the group", group.hasFailed(member));
        assertTrue("and says why: " + group.statsOf(member).failure, group.statsOf(member).failure.contains("waiting"));
        waitFor(() -> fast.timestamps.size() >= 60);
        assertEquals("the others went on", 60, fast.timestamps.size());
        assertFalse("the group goes on", group.hasFailed());
    }

    @Test(timeout = 20_000)
    public void anOutputThatFailsWithABugLeavesTheGroupInsteadOfTakingTheAppDown() throws Exception {
        // the report of the owner: IllegalArgumentException "message too big" on the writer thread killed the process
        final java.util.concurrent.atomic.AtomicReference<Throwable> uncaught = new java.util.concurrent.atomic.AtomicReference<>();
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> uncaught.set(error));
        try {
            group.useBackgroundWrites();
            Player fast = new Player();
            Player broken = new Player();
            broken.bug = new IllegalArgumentException("message too big for one transport message");
            group.addMember(fast, fast);
            PcmStreamer.Member member = group.addMember(broken, broken);
            play(20);
            waitFor(() -> group.hasFailed(member));
            assertTrue("the member left the group", group.hasFailed(member));
            String reason = group.statsOf(member).failure;
            assertTrue("the reason is kept for the stream report: " + reason, reason.contains("IllegalArgumentException")
                    && reason.contains("message too big"));
            assertEquals("no thread died of it", null, uncaught.get());
            assertFalse("the group goes on", group.hasFailed());
            waitFor(() -> fast.timestamps.size() >= 20);
            assertEquals(20, fast.timestamps.size());
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before);
        }
    }

    @Test(timeout = 20_000)
    public void aClearDropsWhatWaitsForAMember() throws Exception {
        group.useBackgroundWrites();
        Player stuck = new Player();
        stuck.blocked = new CountDownLatch(1);
        group.addMember(stuck, stuck);
        play(10);
        waitFor(() -> stuck.kinds.contains("start"));
        group.discard();
        stuck.blocked.countDown();
        waitFor(() -> stuck.kinds.contains("clear"));
        int audioAfterClear = 0;
        boolean cleared = false;
        for (String kind : new ArrayList<>(stuck.kinds)) {
            if (cleared && "audio".equals(kind)) {
                audioAfterClear++;
            }
            cleared |= "clear".equals(kind);
        }
        assertTrue(stuck.kinds.contains("clear"));
        assertEquals("nothing from before the clear arrives after it", 0, audioAfterClear);
    }
}
