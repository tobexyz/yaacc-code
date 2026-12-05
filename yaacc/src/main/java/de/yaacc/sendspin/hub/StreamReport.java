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

import java.util.Locale;

/**
 * The text of the stream report: what the stream of a group did (chunks, restarts of the timeline, how late the sender was, how long the
 * producer took between its writes, the smallest lead that was left) and what the writes to each member cost. It names no content and no
 * address; it is meant to be copied into a bug report and to tell a slow producer from a slow member from a slow network.
 */
public final class StreamReport {

    private StreamReport() {
    }

    public static String of(PcmStreamer streamer) {
        PcmStreamer.Statistics s = streamer.statistics();
        StringBuilder sb = new StringBuilder();
        sb.append("chunks sent: ").append(s.chunks).append('\n');
        sb.append("restarts of the timeline (a gap in the sound): ").append(s.reanchors).append(" (producer too late: ")
                .append(s.reanchorsLate).append(", a player joined: ").append(s.reanchorsJoin).append(")\n");
        sb.append("players that joined the group: ").append(s.memberJoins).append(", players that left the group: ")
                .append(s.memberLeaves).append('\n');
        sb.append("clears (seek, skip): ").append(s.clears).append('\n');
        sb.append("waits for the buffer of a player: ").append(s.capacityWaits).append('\n');
        sb.append("producer stalls (over 100 ms): ").append(s.producerStalls).append(", longest gap ")
                .append(ms(s.maxProducerGapMicros)).append(" ms\n");
        sb.append("late sends (over 40 ms): ").append(s.lateSends).append(", longest ").append(ms(s.maxLateMicros)).append(" ms\n");
        sb.append("smallest lead: ").append(s.minLeadMicros == Long.MAX_VALUE ? "-" : ms(s.minLeadMicros) + " ms")
                .append(", chunks with less than 300 ms ahead: ").append(s.lowLeadChunks).append('\n');
        int n = 0;
        for (PcmStreamer.MemberStats m : streamer.memberStats()) {
            n++;
            String name = m.label == null || m.label.isEmpty() ? "member " + n : m.label;
            double avg = m.audioCalls == 0 ? 0 : m.totalAudioMicros / (double) m.audioCalls / 1000.0;
            sb.append(name).append(": writes ").append(m.audioCalls).append(", average ")
                    .append(String.format(Locale.ROOT, "%.1f", avg)).append(" ms, longest ").append(ms(m.maxAudioMicros))
                    .append(" ms, slow writes (over 40 ms) ").append(m.slowAudioCalls);
            if (m.left) {
                sb.append(", left the group");
            }
            if (m.failed) {
                sb.append(", its connection FAILED");
                if (m.failure != null && !m.failure.isEmpty()) {
                    sb.append(" (").append(m.failure).append(')');
                }
            }
            if (m.detail != null && !m.detail.isEmpty()) {
                sb.append(", ").append(m.detail);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String ms(long micros) {
        return String.format(Locale.ROOT, "%.0f", micros / 1000.0);
    }
}
