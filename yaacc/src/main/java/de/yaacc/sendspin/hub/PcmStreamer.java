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

import de.yaacc.multiroom.feed.PcmSink;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;

/**
 * Turns the PCM that the player of YAACC produces (16 bit stereo, little endian, at the rate the Sendspin player listed) into the
 * timestamped chunks of a Sendspin stream and sends them with a fixed lead: a chunk goes out when it is {@code lead} ahead of the
 * moment it must play, so the player holds about {@code lead} of audio. That is the pacing the server owes the player: ExoPlayer
 * decodes faster than real time, and {@link #write} therefore waits (back pressure) until the chunk is due.
 * <p>
 * The timeline is continuous across tracks. It restarts at {@code now + lead} when a stream starts, after a {@link #discard()} (a
 * seek or a skip: {@code stream/clear}) and when the producer fell behind and the next chunk would be late (a gap in the sound, no
 * stream message). {@link #end()} sends {@code stream/end} (pause, stop) and refuses audio until {@link #begin()}; the stream starts
 * again with the next write. The audio a player may hold is bounded by its {@code buffer_capacity}: the bytes of the chunks that
 * have not finished playing, as the specification counts them (13 bytes of header and the payload of each chunk).
 * <p>
 * {@code write} is for one thread (the audio thread); {@code discard}, {@code end} and {@code begin} may come from another and
 * interrupt a wait in progress.
 * <p>
 * <b>A group</b> (linking, {@code groups.md}) is the same streamer with several members: one timeline (the same timestamps for every
 * member, which is what keeps them in sync), one chunk cut once, and for every member its own output and its own buffer accounting. The
 * lead of the group is the largest lead of its members, so that no member gets a chunk later than it asks for; a member that comes
 * in while the group plays is started by the audio thread with the next chunk and plays in sync from there (the timestamps are
 * absolute); a member whose output fails leaves the group and the others go on. With one member this is exactly the stream of one player.
 */
public final class PcmStreamer implements PcmSink {

    /** Sees every chunk of the stream once, before it is sent (the analysis of the audio for the colour role). */
    public interface Tap {
        void chunk(long timestampMicros, byte[] pcm, int offset, int length);
    }

    private volatile Tap tap;

    /** Sets or removes ({@code null}) the tap. It runs on the streaming thread and must be quick; its failure changes nothing. */
    public void setTap(Tap tap) {
        this.tap = tap;
    }

    /** What the streamer sends; the connection implements it. */
    public interface Output {
        void streamStart(long serverTransmittedMicros, int sampleRate) throws IOException;

        void streamClear(long serverTransmittedMicros) throws IOException;

        void streamEnd() throws IOException;

        void audio(long timestampMicros, long sendAheadMicros, byte[] pcm, int offset, int length) throws IOException;

        /**
         * Breaks a write that does not end: the streamer calls it when a write has been stuck for a while (the player is gone and the socket
         * can not take more), so that {@code end}, {@code discard} and {@code removeMember} are not held up behind it. Any thread; the stuck
         * write then fails with an {@link IOException}.
         */
        default void abort() {
        }

        /** A short text for the stream report (the codec and what its encoding costs), or null. */
        default String describe() {
            return null;
        }
    }

    /** What the player asked for, read at every chunk (it may change while a stream runs). */
    public interface Timing {
        /** How far ahead of its timestamp a chunk is sent, output delay included. */
        long leadMicros();

        /** The delay beyond the audio port that the player reported; chunks count as in the player's buffer until it has passed. */
        long outputDelayMicros();

        /** The player's {@code buffer_capacity} in bytes. */
        long capacityBytes();
    }

    /** Numbers for a log and the stream report; no content. Times in microseconds. */
    public static final class Statistics {
        public long chunks;
        public long reanchors;
        /** Restarts because the producer fell so far behind that the next chunk was late (a gap in the sound). */
        public long reanchorsLate;
        /** Restarts because a player joined a running stream and needed more lead than the group had. */
        public long reanchorsJoin;
        /** Players that joined, and players that left, the group since the stream object was made. */
        public long memberJoins;
        public long memberLeaves;
        public long clears;
        public long capacityWaits;
        /** Gaps of more than 100 ms between two writes of the producer (the player of the app) while the stream runs. */
        public long producerStalls;
        public long maxProducerGapMicros;
        /** Chunks that were sent more than 40 ms after the moment they were due. */
        public long lateSends;
        public long maxLateMicros;
        /** The smallest time a chunk was sent ahead of the moment it plays (Long.MAX_VALUE before the first chunk). */
        public long minLeadMicros = Long.MAX_VALUE;
        /** Chunks that were sent less than 300 ms ahead of the moment they play. */
        public long lowLeadChunks;
    }

    /** What the writes to one member took (encoding and the socket together). */
    public static final class MemberStats {
        public String label = "";
        public String detail;
        public long audioCalls;
        public long totalAudioMicros;
        public long maxAudioMicros;
        /** Writes that took more than 40 ms. */
        public long slowAudioCalls;
        public boolean failed;
        /** Why the connection failed (no content): the kind of exception and its message, cut to 160 characters; empty if it did not. */
        public String failure = "";
        /** The player left the group (it may have joined again as a new member). */
        public boolean left;

        MemberStats copy() {
            MemberStats c = new MemberStats();
            c.label = label;
            c.detail = detail;
            c.audioCalls = audioCalls;
            c.totalAudioMicros = totalAudioMicros;
            c.maxAudioMicros = maxAudioMicros;
            c.slowAudioCalls = slowAudioCalls;
            c.failed = failed;
            c.failure = failure;
            c.left = left;
            return c;
        }
    }

    /** One call to an output, which may throw. */
    private interface Call {
        void run() throws IOException;
    }

    /** Where the calls to the output of one member run. They run one after the other, in the order they were posted. */
    private interface Lane {
        void post(Runnable task);

        boolean background();
    }

    /** The calling thread: the audio thread writes to the member itself (the behaviour with one player, and in most tests). */
    private static final Lane DIRECT = new Lane() {
        @Override
        public void post(Runnable task) {
            task.run();
        }

        @Override
        public boolean background() {
            return false;
        }
    };

    /** A thread of its own for one member; it ends after a few idle seconds. */
    private static final class ThreadLane implements Lane {
        private final java.util.concurrent.ThreadPoolExecutor executor = new java.util.concurrent.ThreadPoolExecutor(0, 1, 3,
                java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<Runnable>(), r -> {
            Thread t = new Thread(r, "sendspin-writer");
            t.setDaemon(true);
            return t;
        });

        @Override
        public void post(Runnable task) {
            executor.execute(task);
        }

        @Override
        public boolean background() {
            return true;
        }
    }

    public static final int CHUNK_MILLIS = 20;
    private static final int FRAME_BYTES = 4;
    private static final int CHUNK_HEADER_BYTES = 13;
    /** The longest a single sleep of the wait lasts, so that a discard or a lead change is noticed quickly. */
    private static final long SLICE_MICROS = 20_000L;
    /** A chunk that would play less than this ahead of now is late: the timeline restarts. */
    private static final long LATE_MICROS = 30_000L;
    /** A gap between two writes of the producer above this is a stall of the producer. */
    private static final long STALL_MICROS = 100_000L;
    /** A chunk sent later than this after it was due is a late send. */
    private static final long LATE_SEND_MICROS = 40_000L;
    /** A chunk sent with less than this ahead of its playing time leaves the player little to hold. */
    private static final long LOW_LEAD_MICROS = 300_000L;
    /** A write to a member that takes longer than this is slow. */
    private static final long SLOW_WRITE_MICROS = 40_000L;

    /** One player of the group: its output, its timing and the buffer it holds. Handed out by {@link #addMember}. */
    public static final class Member {
        private final Output out;
        private final Timing timing;
        private final ArrayDeque<long[]> inFlight = new ArrayDeque<>(); // {completion time, bytes}
        private long inFlightBytes;
        private boolean started;
        private boolean failed;
        private boolean removed;
        /** When the audio thread began the write to this member (nanoTime), 0 if it is in none. */
        private volatile long writingSinceNanos;
        private final MemberStats stats = new MemberStats();
        /** The thread (or the caller) that writes to this member's output; set at the first use. */
        private Lane lane;
        /** Counts the clears, ends and removals: a chunk made before one of them is not written after it. */
        private long epoch;
        /** The chunks that are queued for the writer and not written yet. */
        private int queued;

        private Member(Output out, Timing timing) {
            this.out = out;
            this.timing = timing;
        }

        private boolean active() {
            return !failed && !removed;
        }

        private void resetBuffer() {
            inFlight.clear();
            inFlightBytes = 0;
        }
    }

    private final HubClock clock;
    private final int sampleRate;
    private final int chunkFrames;
    private final int chunkBytes;
    private final long chunkMicros;
    private final byte[] pending;
    private final Object lock = new Object();
    private final java.util.concurrent.CopyOnWriteArrayList<Member> members = new java.util.concurrent.CopyOnWriteArrayList<>();
    private volatile long stuckNanos = 1_000_000_000L;
    private volatile boolean background;
    /** A member with more audio than this waiting to be written leaves the group (its write is broken). */
    private volatile long maxBacklogMicros = 5_000_000L;
    /** The players that left the group, kept for the report (the newest {@link #MAX_DEPARTED}). */
    private final ArrayDeque<MemberStats> departed = new ArrayDeque<>();
    private static final int MAX_DEPARTED = 16;
    private final Statistics statistics = new Statistics();

    private int pendingLength;
    /** When the last write of the producer returned (0: none, or the stream is not running): to find out how long the producer takes. */
    private long lastWriteReturnMicros;
    private boolean streaming;
    private boolean accepting = true;
    private boolean failed;
    private long nextTimestamp;
    private long generation;

    /** The stream to one player. */
    public PcmStreamer(Output out, HubClock clock, Timing timing, int sampleRate) {
        this(clock, sampleRate);
        addMember(out, timing);
    }

    /** A group without members; {@link #addMember} adds the players. */
    public PcmStreamer(HubClock clock, int sampleRate) {
        if (sampleRate < 8000 || sampleRate > 384000 || sampleRate % 50 != 0) {
            throw new IllegalArgumentException("sample rate");
        }
        this.clock = clock;
        this.sampleRate = sampleRate;
        this.chunkFrames = sampleRate * CHUNK_MILLIS / 1000; // exact: the rate is a multiple of 50
        this.chunkBytes = chunkFrames * FRAME_BYTES;
        this.chunkMicros = CHUNK_MILLIS * 1000L;
        this.pending = new byte[chunkBytes];
    }

    /**
     * Every member gets a thread of its own that writes to it (call this before the first member is added). A player whose socket does
     * not take data then holds back only itself: the audio thread and the other players go on. A chunk that is past its playing time
     * when the player's turn comes is not written, and what waits for a member is dropped by a clear or an end.
     */
    public void useBackgroundWrites() {
        background = true;
    }

    /** For tests: how much audio may wait for one member before it leaves the group. */
    void setMaxBacklogMillis(long millis) {
        maxBacklogMicros = millis * 1000L;
    }

    private Lane laneOf(Member m) {
        if (m.lane == null) {
            m.lane = background ? new ThreadLane() : DIRECT;
        }
        return m.lane;
    }

    /** The member leaves the group; the reason (a kind of exception and its message, never content) is kept for the stream report and the log. */
    private void fail(Member m, Exception cause) {
        String reason = cause.getClass().getSimpleName() + ": " + cause.getMessage();
        if (reason.length() > 160) {
            reason = reason.substring(0, 160);
        }
        de.yaacc.util.YaaccLogger.w(PcmStreamer.class.getName(), "an output failed: " + reason);
        synchronized (lock) {
            m.failed = true;
            if (m.stats.failure.isEmpty()) {
                m.stats.failure = reason;
            }
        }
    }

    /** Runs a call to the member's output on its lane; an exception marks the member as failed (it leaves the group). The lock is held. */
    private void post(final Member m, final Call call) {
        laneOf(m).post(() -> {
            m.writingSinceNanos = System.nanoTime();
            try {
                call.run();
            } catch (IOException e) {
                fail(m, e);
            } catch (RuntimeException bug) {
                // a bug in an output must cost this member its place in the group, never the app (a thread of its own would take the process down)
                fail(m, bug);
            } finally {
                m.writingSinceNanos = 0;
            }
        });
    }

    /**
     * Waits (at most {@code millis}) until what was posted to the members so far has been written. For a caller that sends something
     * else to the same socket right after, such as the close frame after {@code stream/end}. Must not be called with the lock held.
     */
    public void awaitWrites(long millis) {
        java.util.List<java.util.concurrent.CountDownLatch> done = new ArrayList<>();
        synchronized (lock) {
            for (Member m : members) {
                if (m.lane != null && m.lane.background()) {
                    done.add(flushMarker(m));
                }
            }
        }
        waitFor(done, millis);
    }

    private java.util.concurrent.CountDownLatch flushMarker(Member m) {
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        m.lane.post(latch::countDown);
        return latch;
    }

    private static void waitFor(java.util.List<java.util.concurrent.CountDownLatch> latches, long millis) {
        long end = System.nanoTime() + millis * 1_000_000L;
        try {
            for (java.util.concurrent.CountDownLatch latch : latches) {
                long left = end - System.nanoTime();
                if (left <= 0 || !latch.await(left, java.util.concurrent.TimeUnit.NANOSECONDS)) {
                    return;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public Statistics statistics() {
        return statistics;
    }

    /** A name for a member in the stream report. */
    public void setLabel(Member member, String label) {
        synchronized (lock) {
            member.stats.label = label == null ? "" : label;
        }
    }

    /** A name for the member that writes to this output in the stream report (nothing happens if there is none). */
    public void setLabelOfOutput(Output output, String label) {
        synchronized (lock) {
            for (Member m : members) {
                if (m.out == output) {
                    m.stats.label = label == null ? "" : label;
                }
            }
        }
    }

    /** What the writes to this member took so far (a copy). */
    public MemberStats statsOf(Member member) {
        synchronized (lock) {
            MemberStats copy = member.stats.copy();
            copy.failed = member.failed;
            copy.detail = member.out.describe();
            return copy;
        }
    }

    /** What the writes to each member took so far (copies), in the order of the members. */
    public java.util.List<MemberStats> memberStats() {
        java.util.List<MemberStats> all = new ArrayList<>();
        synchronized (lock) {
            for (Member m : members) {
                MemberStats copy = m.stats.copy();
                copy.failed = m.failed;
                copy.detail = m.out.describe();
                all.add(copy);
            }
            all.addAll(departed);
        }
        return all;
    }

    /** For tests: how long a write may last before it counts as stuck. */
    void setStuckMillis(long millis) {
        stuckNanos = millis * 1_000_000L;
    }

    /** The member whose write is stuck is told to break it (only that one: the others go on); the lock is then free for the caller. */
    private void abortIfStuck() {
        for (Member m : members) {
            long since = m.writingSinceNanos;
            if (since != 0 && System.nanoTime() - since > stuckNanos) {
                m.out.abort();
            }
        }
    }

    /**
     * Adds a player to the group. It never writes to the network itself: while a stream runs, the audio thread starts the member with
     * the next chunk (so this may be called from any thread).
     */
    public Member addMember(Output out, Timing timing) {
        Member member = new Member(out, timing);
        synchronized (lock) {
            statistics.memberJoins++;
            members.add(member);
            failed = false;
        }
        return member;
    }

    /**
     * Takes a player out of the group and sends it {@code stream/end} if its stream was started. This writes to the network: call it
     * from a thread that may.
     */
    public void removeMember(Member member) {
        abortIfStuck();
        java.util.concurrent.CountDownLatch ended = null;
        synchronized (lock) {
            if (member.removed) {
                return;
            }
            if (member.started && member.active()) {
                member.epoch++;
                post(member, member.out::streamEnd); // it leaves anyway if this fails
                if (member.lane.background()) {
                    ended = flushMarker(member);
                }
            }
            member.removed = true;
            member.started = false;
            member.resetBuffer();
            members.remove(member);
            statistics.memberLeaves++;
            MemberStats gone = member.stats.copy();
            gone.failed = member.failed;
            gone.left = true;
            gone.detail = member.out.describe();
            departed.addLast(gone);
            while (departed.size() > MAX_DEPARTED) {
                departed.pollFirst();
            }
            if (nobodyToSendTo()) {
                streaming = false;
            }
        }
        if (ended != null) {
            waitFor(java.util.Collections.singletonList(ended), 1000); // the stream/end is out before the caller closes the socket
        }
    }

    /** True if this member's output failed (it has left the group by itself). */
    public boolean hasFailed(Member member) {
        synchronized (lock) {
            return member.failed;
        }
    }

    /** True while a stream is open at the players. */
    public boolean isStreaming() {
        synchronized (lock) {
            return streaming;
        }
    }

    /** True for a group whose members take no audio (displays only): it has no player to send to and goes on, the tap still sees the chunks. */
    private volatile boolean withoutAudio;
    private volatile long minLeadMicros;

    /**
     * Marks this group as one that may have no member that takes audio (displays only: what a device gets depends on its roles, not on the group): the stream
     * is not failed for want of a member, the timeline is paced by the clock with at least this lead (the visualizer of a display gets its data a lead ahead
     * of the time it is heard), and the tap sees every chunk. A player that joins later is served as in every group.
     */
    public void setWithoutAudio(long minimumLeadMicros) {
        this.minLeadMicros = Math.max(0, minimumLeadMicros);
        this.withoutAudio = true;
    }

    private boolean nobodyToSendTo() {
        return activeCount() == 0 && !withoutAudio;
    }

    private int activeCount() {
        int n = 0;
        for (Member m : members) {
            if (m.active()) {
                n++;
            }
        }
        return n;
    }

    /** The largest lead of the members: no member gets a chunk later than it asks for. */
    private long groupLead() {
        long lead = withoutAudio ? minLeadMicros : 0;
        for (Member m : members) {
            if (m.active()) {
                lead = Math.max(lead, m.timing.leadMicros());
            }
        }
        return lead;
    }

    // ------------------------------------------------------------------ PcmSink

    @Override
    public boolean write(byte[] data, int offset, int length) {
        long entered = clock.nowMicros();
        synchronized (lock) {
            if (streaming && accepting && lastWriteReturnMicros != 0) {
                long gap = entered - lastWriteReturnMicros; // the time between two writes: the producer's, not the pacing's
                statistics.maxProducerGapMicros = Math.max(statistics.maxProducerGapMicros, gap);
                if (gap > STALL_MICROS) {
                    statistics.producerStalls++;
                }
            }
        }
        boolean result = writeChunks(data, offset, length);
        synchronized (lock) {
            lastWriteReturnMicros = streaming && accepting ? clock.nowMicros() : 0;
        }
        return result;
    }

    private boolean writeChunks(byte[] data, int offset, int length) {
        int off = offset;
        int remaining = length;
        while (remaining > 0) {
            synchronized (lock) {
                if (failed) {
                    return false;
                }
                if (!accepting) {
                    return true; // the audio of a paused or stopped player: dropped
                }
                int n = Math.min(remaining, chunkBytes - pendingLength);
                System.arraycopy(data, off, pending, pendingLength, n);
                pendingLength += n;
                off += n;
                remaining -= n;
                if (pendingLength < chunkBytes) {
                    return true;
                }
            }
            if (!sendPendingChunk()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void discard() {
        abortIfStuck();
        synchronized (lock) {
            generation++;
            pendingLength = 0;
            lastWriteReturnMicros = 0;
            if (streaming && !failed) {
                long now = clock.nowMicros();
                for (Member m : members) {
                    if (m.active() && m.started) {
                        m.epoch++; // what waits for this member is from before the clear
                        post(m, () -> m.out.streamClear(now));
                        m.resetBuffer();
                    }
                }
                statistics.clears++;
                if (nobodyToSendTo()) {
                    failed = true;
                    return;
                }
                nextTimestamp = clock.nowMicros() + groupLead();
            }
        }
    }

    /** Pause or stop: {@code stream/end} to every member; audio is refused until {@link #begin()}. */
    public void end() {
        abortIfStuck();
        synchronized (lock) {
            generation++;
            pendingLength = 0;
            lastWriteReturnMicros = 0;
            accepting = false;
            if (streaming && !failed) {
                for (Member m : members) {
                    if (m.active() && m.started) {
                        m.epoch++;
                        post(m, m.out::streamEnd);
                    }
                }
                if (nobodyToSendTo()) {
                    failed = true;
                }
            }
            streaming = false;
            for (Member m : members) {
                m.started = false;
                m.resetBuffer();
            }
        }
    }

    /** Play or resume: audio is accepted again; the stream starts with the next write. */
    public void begin() {
        synchronized (lock) {
            accepting = true;
            lastWriteReturnMicros = 0;
        }
    }

    /** True when no member is left that can be sent to (with one member: its output failed). */
    public boolean hasFailed() {
        synchronized (lock) {
            return failed;
        }
    }

    // ------------------------------------------------------------------ one chunk

    private boolean sendPendingChunk() {
        final long myGeneration;
        synchronized (lock) {
            myGeneration = generation;
        }
        while (true) {
            long wait;
            synchronized (lock) {
                if (failed) {
                    return false;
                }
                if (myGeneration != generation || !accepting) {
                    return true; // a discard or an end overtook this chunk: it is stale
                }
                if (nobodyToSendTo()) {
                    failed = true;
                    return false;
                }
                long now = clock.nowMicros();
                long lead = groupLead();
                boolean wasStreaming = streaming;
                boolean joined = false;
                // a member that is not started yet (the first start of the stream, or a player that came in while it runs)
                for (Member m : members) {
                    if (m.active() && !m.started) {
                        final long startedAt = now;
                        m.started = true;
                        m.resetBuffer();
                        joined = joined || wasStreaming;
                        post(m, () -> m.out.streamStart(startedAt, sampleRate));
                    }
                }
                if (nobodyToSendTo()) {
                    failed = true;
                    return false;
                }
                if (!wasStreaming) {
                    streaming = true;
                    nextTimestamp = now + lead;
                } else if (nextTimestamp < now + LATE_MICROS) {
                    nextTimestamp = now + lead; // the producer fell behind: a gap, and the timeline starts again
                    statistics.reanchors++;
                    statistics.reanchorsLate++;
                } else if (joined && nextTimestamp < now + lead - LATE_MICROS / 3) {
                    nextTimestamp = now + lead; // a member that needs more lead than the group had: the timeline moves for everybody
                    statistics.reanchors++;
                    statistics.reanchorsJoin++;
                }
                // what the players have finished with is no longer in their buffers
                for (Member m : members) {
                    while (m.active() && !m.inFlight.isEmpty() && m.inFlight.peekFirst()[0] <= now) {
                        m.inFlightBytes -= m.inFlight.pollFirst()[1];
                    }
                }
                long sendAt = nextTimestamp - lead;
                wait = sendAt - now;
                long dueLate = now - sendAt; // how long after its time this chunk is being sent (if it is sent now)
                long size = CHUNK_HEADER_BYTES + chunkBytes;
                if (wait <= 0) {
                    long capacityWait = 0;
                    for (Member m : members) {
                        long capacity = m.timing.capacityBytes(); // a player that gave none (0) is not limited
                        if (m.active() && capacity > 0 && m.inFlightBytes + size > capacity && !m.inFlight.isEmpty()) {
                            capacityWait = Math.max(capacityWait, Math.max(1000L, m.inFlight.peekFirst()[0] - now));
                        }
                    }
                    if (capacityWait > 0) {
                        wait = capacityWait;
                        statistics.capacityWaits++;
                    }
                }
                if (wait <= 0) {
                    long ahead = nextTimestamp - now;
                    statistics.minLeadMicros = Math.min(statistics.minLeadMicros, ahead);
                    if (ahead < LOW_LEAD_MICROS) {
                        statistics.lowLeadChunks++;
                    }
                    if (dueLate > LATE_SEND_MICROS) {
                        statistics.lateSends++;
                        statistics.maxLateMicros = Math.max(statistics.maxLateMicros, dueLate);
                    }
                    Tap seen = tap;
                    if (seen != null) {
                        try {
                            seen.chunk(nextTimestamp, pending, 0, chunkBytes);
                        } catch (RuntimeException ignored) {
                            // the colours are an extra: the audio goes on
                        }
                    }
                    byte[] shared = null; // one copy of the chunk for the members that are written to by their own thread
                    for (final Member m : members) {
                        if (!m.active()) {
                            continue;
                        }
                        final Lane lane = laneOf(m);
                        final long timestamp = nextTimestamp;
                        final long sendAhead = nextTimestamp - now;
                        if (lane.background() && (long) m.queued * chunkMicros > maxBacklogMicros) {
                            m.failed = true; // too far behind: it leaves the group, and its blocked write is broken
                            m.stats.failure = "more than " + maxBacklogMicros / 1000 + " ms of audio waiting to be written to it";
                            de.yaacc.util.YaaccLogger.w(PcmStreamer.class.getName(), "a player fell too far behind: " + m.stats.failure);
                            m.out.abort();
                            continue;
                        }
                        final byte[] data;
                        if (lane.background()) {
                            if (shared == null) {
                                shared = java.util.Arrays.copyOf(pending, chunkBytes);
                            }
                            data = shared;
                        } else {
                            data = pending;
                        }
                        final long epoch = m.epoch;
                        m.queued++;
                        m.inFlight.addLast(new long[]{nextTimestamp + chunkMicros - m.timing.outputDelayMicros(), size});
                        m.inFlightBytes += size;
                        final boolean later = lane.background();
                        post(m, () -> {
                            long began = clock.nowMicros();
                            boolean skip;
                            synchronized (lock) {
                                m.queued--;
                                // a clear or an end came after this chunk was made, or (with a thread of its own) its playing time
                                // has passed while the member's socket did not take data: the player would throw it away
                                skip = m.epoch != epoch || !m.active() || (later && began > timestamp);
                            }
                            if (skip) {
                                return;
                            }
                            try {
                                m.out.audio(timestamp, sendAhead, data, 0, chunkBytes);
                            } finally {
                                long took = Math.max(0L, clock.nowMicros() - began);
                                synchronized (lock) {
                                    m.stats.audioCalls++;
                                    m.stats.totalAudioMicros += took;
                                    m.stats.maxAudioMicros = Math.max(m.stats.maxAudioMicros, took);
                                    if (took > SLOW_WRITE_MICROS) {
                                        m.stats.slowAudioCalls++;
                                    }
                                }
                            }
                        });
                    }
                    statistics.chunks++;
                    nextTimestamp += chunkMicros;
                    pendingLength = 0;
                    if (nobodyToSendTo()) {
                        failed = true;
                        return false;
                    }
                    return true;
                }
            }
            try {
                clock.sleepMicros(Math.min(wait, SLICE_MICROS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }
}
