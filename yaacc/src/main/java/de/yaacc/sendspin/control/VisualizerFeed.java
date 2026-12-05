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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The audio of the groups for the visualizer role (task 11.17): the streamer of a group hands every chunk of its stream to {@link #offer} (the tap,
 * next to {@link de.yaacc.sendspin.HubColorFeed} for the colours). The chunk is analysed only while a session of a client with the role streams
 * for that group ({@link VisualizerSession#frameKey}), so that nothing is spent otherwise; then every such session is given its frames.
 * <p>
 * The timeline of a group is continuous: each chunk starts where the one before it ended. A chunk that does not is a jump (a seek, a skip, a
 * timeline that was restarted for a player that joined): the analysis starts again and the sessions clear what they sent for the old audio.
 * One analyzer per group and rate serves all its sessions; it is the streaming thread's alone.
 */
public final class VisualizerFeed {

    /** A chunk this far from where the last one ended (microseconds) is a jump; the chunks of a stream are exact. */
    static final long JUMP_TOLERANCE_MICROS = 2_000L;
    /** A hub never has many groups; a buggy caller can not grow the table beyond this. */
    private static final int MAX_GROUPS = 32;

    private static final class GroupState {
        VisualizerAnalyzer analyzer;
        int rate;
        long expectedMicros;
        boolean hasLast;
    }

    private final List<VisualizerSession> sessions = new CopyOnWriteArrayList<>();
    private final Map<String, GroupState> groups = new HashMap<>();

    void add(VisualizerSession session) {
        sessions.add(session);
    }

    void remove(VisualizerSession session) {
        sessions.remove(session);
    }

    /** True while any session streams: the cheap test of the tap before anything else. */
    public boolean wanted() {
        for (VisualizerSession s : sessions) {
            if (s.streaming()) {
                return true;
            }
        }
        return false;
    }

    /** One chunk of the stream of a group: 16 bit stereo PCM at {@code rate}, heard at {@code timestampMicros} (server clock). */
    public void offer(String groupKey, int rate, long timestampMicros, byte[] pcm, int offset, int length) {
        if (groupKey == null || rate < 8000 || pcm == null || offset < 0 || length < 4 || offset > pcm.length || sessions.isEmpty()) {
            return;
        }
        List<VisualizerSession> mine = null;
        for (VisualizerSession s : sessions) {
            if (groupKey.equals(s.frameKey())) {
                if (mine == null) {
                    mine = new ArrayList<>(2);
                }
                mine.add(s);
            }
        }
        GroupState state;
        synchronized (groups) {
            if (mine == null) {
                groups.remove(groupKey); // nobody streams for this group: its analysis is not kept
                return;
            }
            state = groups.get(groupKey);
            if (state == null) {
                if (groups.size() >= MAX_GROUPS) {
                    return;
                }
                state = new GroupState();
                groups.put(groupKey, state);
            }
        }
        synchronized (state) { // the streamer of a group is one thread; this is for the moment one streamer follows another of the same group
            if (state.analyzer == null || state.rate != rate) {
                state.analyzer = new VisualizerAnalyzer(rate);
                state.rate = rate;
                state.hasLast = false;
            }
            if (state.hasLast && Math.abs(timestampMicros - state.expectedMicros) > JUMP_TOLERANCE_MICROS) {
                state.analyzer.reset();
                for (VisualizerSession s : mine) {
                    s.audioJumped();
                }
            }
            int frames = Math.min(length, pcm.length - offset) / 4;
            state.expectedMicros = timestampMicros + frames * 1_000_000L / rate;
            state.hasLast = true;
            state.analyzer.feed(timestampMicros, pcm, offset, length);
            for (VisualizerSession s : mine) {
                s.frames(state.analyzer);
            }
        }
    }

    /** The group has ended: its analysis is dropped. */
    public void forget(String groupKey) {
        synchronized (groups) {
            groups.remove(groupKey);
        }
    }

    /** The number of groups that have an analysis (tests). */
    int groupCount() {
        synchronized (groups) {
            return groups.size();
        }
    }
}
