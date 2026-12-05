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

import de.yaacc.sendspin.control.ColorAnalyzer;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import de.yaacc.sendspin.control.ColorTuning;

/**
 * The colours of the music, per group (the colour role of the server). The streamer of a group hands every chunk of its stream to
 * {@link #offer}; the chunks are analysed ({@link ColorAnalyzer}) only while {@code wanted} says that a client with the colour role is
 * connected, so that nothing is spent otherwise.
 * <p>
 * The chunks are heard about a second after they are made (the lead of the players), and a colour takes effect when its chunk is heard.
 * {@link #latest} hands a colour out only shortly before that time (the look-ahead of {@value #LOOKAHEAD_MICROS} microseconds), so that
 * a client that keeps just one scheduled colour does not lose the ones that wait behind it; it gives the newest colour that is that
 * near, and nothing once the music has stopped (no chunk for more than {@value #STALE_MILLIS} ms: paused, stopped, ended).
 */
public final class HubColorFeed {

    static final long STALE_MILLIS = 1500L;
    static final long LOOKAHEAD_MICROS = 250_000L;
    /** About ten seconds of frames: more than a lead, and a bound for a buggy caller. */
    private static final int MAX_FRAMES = 80;
    /** A hub never has many groups; a hostile or buggy caller can not grow the table beyond this. */
    private static final int MAX_GROUPS = 32;

    private static final class Entry {
        ColorAnalyzer analyzer;
        int rate;
        final ArrayDeque<ColorAnalyzer.Frame> frames = new ArrayDeque<>();
        long lastFrameAtMillis;
    }

    private final BooleanSupplier wanted;
    private final LongSupplier nowMillis;
    private final LongSupplier serverMicros;
    private final Supplier<ColorTuning> tuning;
    private final Map<String, Entry> entries = new HashMap<>();

    /**
     * @param wanted       whether a client wants colours now
     * @param nowMillis    a monotonic clock in milliseconds
     * @param serverMicros the clock of the stream: the time the chunks are stamped with
     */
    public HubColorFeed(BooleanSupplier wanted, LongSupplier nowMillis, LongSupplier serverMicros) {
        this(wanted, nowMillis, serverMicros, () -> ColorTuning.DEFAULT);
    }

    /** @param tuning what the owner set for the colours; read with every chunk, so a change is heard within a frame */
    public HubColorFeed(BooleanSupplier wanted, LongSupplier nowMillis, LongSupplier serverMicros, Supplier<ColorTuning> tuning) {
        this.tuning = tuning;
        this.wanted = wanted;
        this.nowMillis = nowMillis;
        this.serverMicros = serverMicros;
    }

    /** One chunk of the stream of a group: 16 bit stereo PCM at {@code rate}, heard at {@code timestampMicros} (server clock). */
    public void offer(String groupId, int rate, long timestampMicros, byte[] pcm, int offset, int length) {
        if (groupId == null || rate < 1000 || pcm == null || offset < 0 || length < 4 || offset > pcm.length || !wanted.getAsBoolean()) {
            return;
        }
        ColorAnalyzer analyzer;
        Entry entry;
        synchronized (this) {
            entry = entries.get(groupId);
            if (entry == null) {
                if (entries.size() >= MAX_GROUPS) {
                    return;
                }
                entry = new Entry();
                entries.put(groupId, entry);
            }
            if (entry.analyzer == null || entry.rate != rate) {
                entry.analyzer = new ColorAnalyzer(rate);
                entry.rate = rate;
                entry.frames.clear();
            }
            analyzer = entry.analyzer;
        }
        analyzer.setTuning(tuning.get());
        // the analysis is the streamer thread's alone (one thread feeds a group); only the result is shared
        ColorAnalyzer.Frame frame = analyzer.feed(timestampMicros, pcm, offset, length);
        if (frame != null) {
            synchronized (this) {
                entry.frames.addLast(frame);
                while (entry.frames.size() > MAX_FRAMES) {
                    entry.frames.pollFirst();
                }
                entry.lastFrameAtMillis = nowMillis.getAsLong();
            }
        }
    }

    /** The newest colours of the group that are about to take effect (or have), while its music goes on; else null. */
    public synchronized ColorAnalyzer.Frame latest(String groupId) {
        Entry entry = groupId == null ? null : entries.get(groupId);
        if (entry == null || entry.frames.isEmpty() || nowMillis.getAsLong() - entry.lastFrameAtMillis > STALE_MILLIS) {
            return null;
        }
        long horizon = serverMicros.getAsLong() + LOOKAHEAD_MICROS;
        ColorAnalyzer.Frame chosen = null;
        for (ColorAnalyzer.Frame f : entry.frames) {
            if (f.timestampMicros <= horizon) {
                chosen = f;
            } else {
                break;
            }
        }
        while (chosen != null && entry.frames.size() > 1 && entry.frames.peekFirst() != chosen) {
            entry.frames.pollFirst(); // what is older than the chosen one is never handed out again
        }
        return chosen;
    }

    /** The group has ended: its colours and its analysis are dropped. */
    public synchronized void forget(String groupId) {
        entries.remove(groupId);
    }

    /** The number of groups that have an analysis (tests). */
    synchronized int groups() {
        return entries.size();
    }
}
