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
package de.yaacc.sendspin.control;

import de.yaacc.sendspin.hub.HubClock;
import de.yaacc.sendspin.session.VisualizerMessages;
import de.yaacc.util.YaaccLogger;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * The visualizer role of one connection (task 11.17, {@code visualizer.md} of the spec folder): the stream of analysis frames that one client with
 * the role is sent. It follows the rules of the specification:
 * <ul>
 *   <li>The stream starts only when the client has told what it wants (the {@code visualizer} object of {@code client/state}), is available, the
 *   connection has the {@code 'playback'} activity and the group of the client plays; it is ended when the group stops or pauses (then
 *   {@code stream/end}, and a new {@code stream/start} when it plays again), when the client wants nothing, and is updated in place
 *   ({@code stream/start} again) when what the client asks changes.</li>
 *   <li>A jump in the audio (seek, skip, a restarted timeline) is a {@code stream/clear}; frames already sent for the old audio are dropped by it.</li>
 *   <li>The bytes of the frames that are sent but not yet due never exceed the {@code buffer_capacity} of the client; a frame that would is dropped.</li>
 *   <li>The frames go out in non-decreasing timestamp order.</li>
 * </ul>
 * A connection that is a display only (no player) declares {@code 'playback'} itself, only while it streams ({@code declarePlayback}); a player
 * uses the activity of the player. Everything is written by one sender thread through a bounded queue: the thread of the audio never writes to a
 * socket, and a frame is expendable (it is dropped when the queue is full). Thread safe.
 */
final class VisualizerSession {

    /** Where the messages go: the connection. */
    interface Out {
        void json(String message) throws IOException;

        void binary(int type, byte[] body) throws IOException;
    }

    /** The group of the client now: its key (the id the audio feed uses) and whether it plays. */
    interface GroupRef {
        String key();

        boolean playing();
    }

    /** What the server streams to the client: the requested types it can make, the rate, the spectrum. */
    static final class Config {
        final List<String> types;
        final int rate;
        final VisualizerMessages.Spectrum spectrum;

        Config(List<String> types, int rate, VisualizerMessages.Spectrum spectrum) {
            this.types = Collections.unmodifiableList(types);
            this.rate = rate;
            this.spectrum = spectrum;
        }

        boolean same(Config other) {
            return other != null && types.equals(other.types) && rate == other.rate
                    && (spectrum == null ? other.spectrum == null : spectrum.sameAs(other.spectrum));
        }
    }

    /** The most frames a second of a periodic type: one frame set a chunk of 20 ms at most. */
    static final int MAX_RATE = 50;
    /** The most display bins of the spectrum that the server makes (the specification lets a server bound it, at least 256). */
    static final int MAX_BINS = 256;
    /** The most frames waiting to be sent: more are dropped. */
    static final int QUEUE_LIMIT = 64;
    private static final long LOUDNESS_MIN_WINDOW_MICROS = 40_000L;

    private enum Kind { JSON, FRAME, ACTION }

    private static final class Item {
        final Kind kind;
        final String json;
        final int type;
        final byte[] body;
        final Runnable action;

        Item(Kind kind, String json, int type, byte[] body, Runnable action) {
            this.kind = kind;
            this.json = json;
            this.type = type;
            this.body = body;
            this.action = action;
        }
    }

    private final Out out;
    private final HubClock clock;
    private final long capacity;
    private final Supplier<GroupRef> group;
    private final BooleanSupplier playbackDeclared;
    private final Consumer<Boolean> declarePlayback;

    private final Object queueLock = new Object();
    private final ArrayDeque<Item> queue = new ArrayDeque<>();
    private final ArrayDeque<long[]> inFlight = new ArrayDeque<>(); // (timestamp, size) of the frames sent but not yet due
    private boolean sending; // an item was taken from the queue and is being written
    private long inFlightBytes;
    private boolean closed;
    private Thread sender;

    // the state machine (guarded by this)
    private VisualizerMessages.Request request;
    private boolean available;
    private Config config;
    private String streamingKey;
    private boolean declaredByUs;
    private volatile String frameKey; // the group whose audio is analysed for this session, null when there is no stream
    private volatile Config frameConfig;
    /** Guards what the thread of the audio and the state machine both touch: the count of chunks, the period, the last timestamp. */
    private final Object frameLock = new Object();
    private long lastTimestamp = Long.MIN_VALUE;
    private int chunkCount;
    private int periodChunks = 1;
    private long streamedFrames;
    private long droppedFrames;

    /**
     * @param capacity         the {@code buffer_capacity} of the client in bytes
     * @param group            the group of the client now (null: none)
     * @param playbackDeclared whether the connection has the {@code 'playback'} activity now
     * @param declarePlayback  declares or drops the activity on the connection (a display only), null for a player, which has its own
     * @param startThread      false in tests: they call {@link #pump} themselves
     */
    VisualizerSession(Out out, HubClock clock, long capacity, Supplier<GroupRef> group, BooleanSupplier playbackDeclared,
                      Consumer<Boolean> declarePlayback, boolean startThread) {
        this(out, clock, capacity, group, playbackDeclared, declarePlayback, startThread, VisualizerSession::raiseThreadPriority);
    }

    /**
     * @param threadPriority called by the sender thread when it starts, with the priority it should run with ({@code android.os.Process} scale); a test
     *                       gives its own
     */
    VisualizerSession(Out out, HubClock clock, long capacity, Supplier<GroupRef> group, BooleanSupplier playbackDeclared,
                      Consumer<Boolean> declarePlayback, boolean startThread, IntConsumer threadPriority) {
        this.out = out;
        this.clock = clock;
        this.capacity = capacity;
        this.group = group;
        this.playbackDeclared = playbackDeclared;
        this.declarePlayback = declarePlayback;
        if (startThread) {
            sender = new Thread(() -> {
                // the frames are due at the time the audio is heard: when the phone is busy (a video is recorded) a thread with the default priority
                // sends them late and the display drops them
                threadPriority.accept(android.os.Process.THREAD_PRIORITY_AUDIO);
                run();
            }, "sendspin-visualizer");
            sender.setDaemon(true);
            sender.start();
        }
    }

    /** Sets the priority of the calling thread; a failure (the thread cannot be raised) leaves it as it is, the frames then go as before. */
    private static void raiseThreadPriority(int priority) {
        try {
            android.os.Process.setThreadPriority(priority);
        } catch (RuntimeException e) {
            YaaccLogger.d(VisualizerSession.class.getName(), "the visualizer thread keeps its priority: " + e);
        }
    }

    // ------------------------------------------------------------------ what the client asks

    /** A {@code client/state} of the client: the {@code visualizer} object (null: it has none in this message) and whether it is available. */
    synchronized void clientState(VisualizerMessages.Request asked, boolean isAvailable) {
        if (asked != null) {
            request = asked;
        }
        available = isAvailable;
        evaluate();
    }

    /** Looks again at everything the stream depends on (the group plays, the activity is there); called several times a second. */
    void refresh() {
        synchronized (this) {
            evaluate();
        }
    }

    /** The configuration the server makes of a request: the types it can stream, at most {@value #MAX_RATE} frames a second, the spectrum. */
    static Config deriveConfig(VisualizerMessages.Request asked) {
        List<String> types = new ArrayList<>();
        VisualizerMessages.Spectrum spectrum = null;
        for (String type : new String[]{VisualizerMessages.LOUDNESS, VisualizerMessages.F_PEAK, VisualizerMessages.SPECTRUM, VisualizerMessages.PEAK}) {
            if (!asked.wants(type)) {
                continue;
            }
            if (VisualizerMessages.SPECTRUM.equals(type)) {
                if (asked.spectrum == null || asked.spectrum.bins > MAX_BINS) {
                    continue; // left out of the types the server echoes, as the specification says
                }
                spectrum = asked.spectrum;
            }
            types.add(type);
        }
        // a tempo tracker is not built: 'beat' is omitted silently
        if (types.isEmpty()) {
            return null;
        }
        int period = (MAX_RATE + Math.max(1, asked.rateMax) - 1) / Math.max(1, asked.rateMax);
        return new Config(types, MAX_RATE / Math.max(1, period), spectrum);
    }

    // ------------------------------------------------------------------ the state machine

    private void evaluate() {
        if (closed) {
            return;
        }
        GroupRef g = group.get();
        boolean playing = g != null && g.playing() && g.key() != null;
        Config wanted = request == null ? null : deriveConfig(request);
        if (streamingKey != null) {
            if (!playing || wanted == null) {
                end();
                return;
            }
            if (!streamingKey.equals(g.key())) {
                streamingKey = g.key();
                frameKey = streamingKey;
                clearStream(); // the client is on another group now: its audio is another timeline
                return;
            }
            if (available && !wanted.same(config)) {
                update(wanted);
            }
            return;
        }
        if (!playing || wanted == null || request == null) {
            releasePlayback();
            return;
        }
        if (!playbackDeclared.getAsBoolean()) {
            if (declarePlayback != null && !declaredByUs && available) {
                declaredByUs = true;
                enqueueAction(() -> declarePlayback.accept(Boolean.TRUE));
            }
            return; // the stream starts when the activity is there
        }
        if (available) {
            start(wanted, g.key());
        }
    }

    private void start(Config wanted, String key) {
        config = wanted;
        streamingKey = key;
        synchronized (frameLock) {
            periodChunks = Math.max(1, MAX_RATE / Math.max(1, wanted.rate));
            chunkCount = 0;
            lastTimestamp = Long.MIN_VALUE;
        }
        enqueueControl(VisualizerMessages.streamStart(clock.nowMicros(), wanted.types, wanted.rate, wanted.spectrum, null), true);
        frameConfig = wanted;
        frameKey = key;
    }

    private void update(Config wanted) {
        config = wanted;
        synchronized (frameLock) {
            periodChunks = Math.max(1, MAX_RATE / Math.max(1, wanted.rate));
        }
        enqueueControl(VisualizerMessages.streamStart(clock.nowMicros(), wanted.types, wanted.rate, wanted.spectrum, null), false);
        frameConfig = wanted; // the frames after the message follow the new configuration
    }

    private void end() {
        streamingKey = null;
        frameKey = null;
        config = null;
        enqueueControl(VisualizerMessages.streamEnd(), true);
        releasePlayback();
    }

    private void clearStream() {
        synchronized (frameLock) {
            lastTimestamp = Long.MIN_VALUE;
        }
        enqueueControl(VisualizerMessages.streamClear(clock.nowMicros(), null), true);
    }

    /** Drops the activity this session declared (after the {@code stream/end} that precedes it in the queue). */
    private void releasePlayback() {
        if (declaredByUs && declarePlayback != null) {
            declaredByUs = false;
            enqueueAction(() -> declarePlayback.accept(Boolean.FALSE));
        }
    }

    /**
     * Ends the stream now, for a connection that drops the {@code 'playback'} activity: the {@code stream/end} must go out before the activation
     * does (the specification). Waits until the queue is sent, at most {@code timeoutMillis}; the stream does not start again while the activity is gone.
     */
    void endNow(long timeoutMillis) {
        synchronized (this) {
            if (streamingKey != null && !closed) {
                end();
            }
        }
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        synchronized (queueLock) {
            try {
                while (!closed && (!queue.isEmpty() || sending)) {
                    long left = (deadline - System.nanoTime()) / 1_000_000L;
                    if (left <= 0) {
                        return;
                    }
                    queueLock.wait(left);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** The audio of the group jumped (a seek, a skip, a restarted timeline): what was sent for the old audio is cleared. */
    void audioJumped() {
        synchronized (this) {
            if (streamingKey != null && !closed) {
                clearStream();
            }
        }
    }

    // ------------------------------------------------------------------ the frames

    /** The group whose audio this session is sent now, or null while there is no stream. */
    String frameKey() {
        return frameKey;
    }

    /**
     * One chunk of the audio was analysed: the frames of this session for it. Called by the thread of the stream. A periodic type is made every
     * {@code ceil(50 / rate)} chunks, an onset ({@code peak}) whenever one was found.
     */
    void frames(VisualizerAnalyzer analyzer) {
        synchronized (frameLock) {
            framesLocked(analyzer);
        }
    }

    private void framesLocked(VisualizerAnalyzer analyzer) {
        Config c = frameConfig;
        if (c == null || frameKey == null) {
            return;
        }
        boolean due = (++chunkCount % periodChunks) == 0;
        List<long[]> order = new ArrayList<>(4); // (timestamp, kind)
        long windowMicros = Math.max(LOUDNESS_MIN_WINDOW_MICROS, 1_000_000L / Math.max(1, c.rate));
        long spectrumTimestamp = analyzer.centerMicros(analyzer.spectrumWindowMicros());
        if (due && c.types.contains(VisualizerMessages.LOUDNESS)) {
            order.add(new long[]{analyzer.centerMicros(windowMicros), 0});
        }
        if (due && c.types.contains(VisualizerMessages.F_PEAK)) {
            order.add(new long[]{spectrumTimestamp, 1});
        }
        if (due && c.types.contains(VisualizerMessages.SPECTRUM) && c.spectrum != null) {
            order.add(new long[]{spectrumTimestamp, 2});
        }
        int strength = c.types.contains(VisualizerMessages.PEAK) ? analyzer.peakStrength() : 0;
        if (strength > 0) {
            order.add(new long[]{analyzer.centerMicros(LOUDNESS_MIN_WINDOW_MICROS), 3});
        }
        Collections.sort(order, (a, b) -> Long.compare(a[0], b[0])); // in the order of their time: the specification asks for it
        for (long[] entry : order) {
            long timestamp = Math.max(entry[0], lastTimestamp); // never before a frame that went out (a long window of the loudness)
            byte[] body;
            int type;
            switch ((int) entry[1]) {
                case 0:
                    type = VisualizerMessages.TYPE_LOUDNESS;
                    body = VisualizerMessages.loudness(timestamp, VisualizerMessages.level(analyzer.loudnessDb(windowMicros)));
                    break;
                case 1: {
                    VisualizerAnalyzer.FPeak peak = analyzer.fPeak();
                    type = VisualizerMessages.TYPE_F_PEAK;
                    body = VisualizerMessages.fPeak(timestamp, peak.frequency, peak.level);
                    break;
                }
                case 2:
                    type = VisualizerMessages.TYPE_SPECTRUM;
                    body = VisualizerMessages.spectrum(timestamp, analyzer.spectrum(c.spectrum));
                    break;
                default:
                    type = VisualizerMessages.TYPE_PEAK;
                    body = VisualizerMessages.peak(timestamp, strength);
                    break;
            }
            if (enqueueFrame(type, body, timestamp)) {
                lastTimestamp = timestamp;
            }
        }
    }

    private boolean enqueueFrame(int type, byte[] body, long timestamp) {
        long now = clock.nowMicros();
        int size = VisualizerMessages.messageSize(body);
        synchronized (queueLock) {
            if (closed) {
                return false;
            }
            while (!inFlight.isEmpty() && inFlight.peekFirst()[0] <= now) {
                inFlightBytes -= inFlight.pollFirst()[1]; // what is due is no longer buffered at the client
            }
            if (timestamp <= now) {
                return false; // already past: the client would drop it
            }
            int pending = 0;
            for (Item item : queue) {
                if (item.kind == Kind.FRAME) {
                    pending++;
                }
            }
            if (pending >= QUEUE_LIMIT || inFlightBytes + size > capacity) {
                droppedFrames++;
                return false;
            }
            inFlight.addLast(new long[]{timestamp, size});
            inFlightBytes += size;
            queue.addLast(new Item(Kind.FRAME, null, type, body, null));
            streamedFrames++;
            queueLock.notifyAll();
            return true;
        }
    }

    /**
     * A message of the stream. {@code supersedes}: it makes the frames that wait obsolete ({@code stream/clear}, {@code stream/end}, the start of a new
     * stream), and the count of the buffered bytes starts again.
     */
    private void enqueueControl(String message, boolean supersedes) {
        synchronized (queueLock) {
            if (closed) {
                return;
            }
            if (supersedes) {
                for (java.util.Iterator<Item> it = queue.iterator(); it.hasNext(); ) {
                    if (it.next().kind == Kind.FRAME) {
                        it.remove();
                    }
                }
                inFlight.clear();
                inFlightBytes = 0;
            }
            queue.addLast(new Item(Kind.JSON, message, 0, null, null));
            queueLock.notifyAll();
        }
    }

    private void enqueueAction(Runnable action) {
        synchronized (queueLock) {
            if (closed) {
                return;
            }
            queue.addLast(new Item(Kind.ACTION, null, 0, null, action));
            queueLock.notifyAll();
        }
    }

    // ------------------------------------------------------------------ the sender

    /** Sends what waits, in order. @return the number of messages sent (also for tests) */
    int pump() throws IOException {
        int sent = 0;
        while (true) {
            Item item;
            synchronized (queueLock) {
                item = queue.pollFirst();
                if (item == null) {
                    sending = false;
                    queueLock.notifyAll(); // somebody may be waiting for the queue to be sent (endNow)
                    return sent;
                }
                sending = true;
            }
            try {
                switch (item.kind) {
                    case JSON:
                        out.json(item.json);
                        break;
                    case FRAME:
                        out.binary(item.type, item.body);
                        break;
                    default:
                        item.action.run();
                        break;
                }
            } finally {
                synchronized (queueLock) {
                    sending = false;
                    queueLock.notifyAll();
                }
            }
            sent++;
        }
    }

    private void run() {
        try {
            while (true) {
                synchronized (queueLock) {
                    while (!closed && queue.isEmpty()) {
                        queueLock.wait();
                    }
                    if (closed) {
                        return;
                    }
                }
                pump();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            YaaccLogger.d(getClass().getName(), "visualizer: the connection failed");
            close();
        } catch (RuntimeException e) {
            YaaccLogger.d(getClass().getName(), "visualizer failed: " + e.getClass().getSimpleName());
            close();
        }
    }

    // ------------------------------------------------------------------ the end

    /** The connection or the role ends: nothing more is sent. */
    void close() {
        synchronized (queueLock) {
            closed = true;
            queue.clear();
            inFlight.clear();
            inFlightBytes = 0;
            queueLock.notifyAll();
        }
        frameKey = null;
        frameConfig = null;
    }

    /** True while a stream is running or one is wanted, so that the audio is analysed (the state is read without a lock by the audio thread). */
    boolean streaming() {
        return frameKey != null;
    }

    /** How many frames were queued and how many were dropped (the stream report, tests). */
    synchronized long[] counts() {
        synchronized (queueLock) {
            return new long[]{streamedFrames, droppedFrames};
        }
    }

    /** Whether the role wants something now (the client asked for types): the connection then declares the playback activity itself. */
    synchronized boolean wantsPlayback() {
        return declaredByUs;
    }
}
