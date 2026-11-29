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

import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * The colours of the music, per group (the colour role of the server). The streamer of a group hands every chunk of its stream to
 * {@link #offer}; the chunks are analysed ({@link ColorAnalyzer}) only while {@code wanted} says that a client with the colour role is
 * connected, so that nothing is spent otherwise. {@link #latest} gives the newest colours of a group while its music goes on, and
 * nothing once it has been silent for more than {@value #STALE_MILLIS} ms (paused, stopped, ended).
 */
public final class HubColorFeed {

    static final long STALE_MILLIS = 1500L;
    /** A hub never has many groups; a hostile or buggy caller can not grow the table beyond this. */
    private static final int MAX_GROUPS = 32;

    private static final class Entry {
        ColorAnalyzer analyzer;
        int rate;
        ColorAnalyzer.Frame latest;
        long latestAtMillis;
    }

    private final BooleanSupplier wanted;
    private final LongSupplier nowMillis;
    private final Map<String, Entry> entries = new HashMap<>();

    /**
     * @param wanted    whether a client wants colours now
     * @param nowMillis a monotonic clock in milliseconds
     */
    public HubColorFeed(BooleanSupplier wanted, LongSupplier nowMillis) {
        this.wanted = wanted;
        this.nowMillis = nowMillis;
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
            }
            analyzer = entry.analyzer;
        }
        // the analysis is the streamer thread's alone (one thread feeds a group); only the result is shared
        ColorAnalyzer.Frame frame = analyzer.feed(timestampMicros, pcm, offset, length);
        if (frame != null) {
            synchronized (this) {
                entry.latest = frame;
                entry.latestAtMillis = nowMillis.getAsLong();
            }
        }
    }

    /** The newest colours of the group while its music goes on, else null. */
    public synchronized ColorAnalyzer.Frame latest(String groupId) {
        Entry entry = groupId == null ? null : entries.get(groupId);
        if (entry == null || entry.latest == null || nowMillis.getAsLong() - entry.latestAtMillis > STALE_MILLIS) {
            return null;
        }
        return entry.latest;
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
