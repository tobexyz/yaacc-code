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

import de.yaacc.multiroom.feed.PcmSink;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.hub.HubConnection;
import de.yaacc.sendspin.hub.PcmStreamer;
import de.yaacc.sendspin.hub.SourceIngress;
import de.yaacc.sendspin.session.CommandThread;
import de.yaacc.util.YaaccLogger;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the audio of a source goes (issue #325, source role): the group that this phone's own player leads, or the player alone while
 * it leads none. The feed has no ExoPlayer: it is the streamer of the group, kept by a thread that brings the members in and out as the
 * linking does for a player of the app (see {@code SendspinPlayer}). It can only be opened while the phone's own player runs.
 */
final class SendspinSourceFeed implements SourceIngress.Target {

    private static final long READY_TIMEOUT_MILLIS = 8_000L;
    private static final long POLL_MILLIS = 50L;
    private static final long GROUP_POLL_MILLIS = 1000L;

    private final SendspinHub hub;

    SendspinSourceFeed(SendspinHub hub) {
        this.hub = hub;
    }

    @Override
    public Output open() {
        Endpoint self = hub.selfEndpoint();
        if (self == null) {
            return null; // the own player is not switched on
        }
        HubConnection leader = hub.acquire(self, true);
        if (leader == null) {
            return null;
        }
        leader.startPlayback();
        if (!waitUntilReady(leader)) {
            leader.stopPlayback();
            return null;
        }
        HubConnection.StreamFormat own = leader.streamFormat();
        if (own == null) {
            leader.stopPlayback();
            return null;
        }
        return new Feed(leader, own.sampleRate);
    }

    private static boolean waitUntilReady(HubConnection c) {
        long deadline = System.nanoTime() + READY_TIMEOUT_MILLIS * 1_000_000L;
        boolean approved = false;
        while (System.nanoTime() < deadline) {
            HubConnection.Phase phase = c.phase();
            if (phase == HubConnection.Phase.READY) {
                return true;
            }
            if (phase == HubConnection.Phase.NEEDS_APPROVAL && !approved) {
                approved = true;
                c.approve(); // the own player: feeding it is the operator's wish
            }
            if (phase == HubConnection.Phase.AVAILABLE) {
                c.startPlayback();
            }
            if (phase == HubConnection.Phase.ENDED || phase == HubConnection.Phase.UNUSABLE || phase == HubConnection.Phase.PAIRING_REQUIRED) {
                return false;
            }
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    /** One open feed: the streamer of the group and the thread that keeps its members. */
    private final class Feed implements SourceIngress.Target.Output {
        private final HubConnection leader;
        private final int rate;
        private final PcmStreamer streamer;
        private final java.util.Map<String, PcmStreamer.Member> inGroup = new java.util.concurrent.ConcurrentHashMap<>();
        private final java.util.Map<String, HubConnection> declared = new java.util.concurrent.ConcurrentHashMap<>();
        private volatile boolean closed;

        Feed(HubConnection leader, int rate) {
            this.leader = leader;
            this.rate = rate;
            if (hub.groups().membersOf(SendspinAddress.SELF_ID).isEmpty() && leader.streamer() != null) {
                streamer = leader.streamer(); // alone: the stream of the connection itself
            } else {
                final PcmStreamer group = new PcmStreamer(leader.hubClock(), rate);
                group.useBackgroundWrites(); // every player of the group is written to by a thread of its own
                inGroup.put(SendspinAddress.SELF_ID, group.addMember(leader, leader));
                streamer = group;
                Thread keeper = new Thread(() -> {
                    while (!closed) {
                        keepGroup(group);
                        try {
                            Thread.sleep(GROUP_POLL_MILLIS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }, "sendspin-source-group");
                keeper.setDaemon(true);
                keeper.start();
            }
            final de.yaacc.sendspin.HubColorFeed colors = hub.colors();
            final int colorRate = rate;
            streamer.setTap((timestamp, pcm, offset, length) -> colors.offer(SendspinAddress.SELF_ID, colorRate, timestamp, pcm, offset, length));
            streamer.begin();
        }

        @Override
        public int sampleRate() {
            return rate;
        }

        @Override
        public PcmSink sink() {
            return new PcmSink() {
                @Override
                public boolean write(byte[] data, int offset, int length) {
                    if (closed) {
                        return false;
                    }
                    boolean ok = streamer.write(data, offset, length);
                    return ok || !streamer.hasFailed();
                }

                @Override
                public void discard() {
                    streamer.discard();
                }
            };
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            final PcmStreamer ended = streamer;
            CommandThread.run(ended::end);
            for (String id : new ArrayList<>(declared.keySet())) {
                HubConnection c = declared.remove(id);
                if (c != null) {
                    c.stopPlayback();
                }
            }
            inGroup.clear();
            hub.colors().forget(SendspinAddress.SELF_ID);
            leader.stopPlayback(); // drops the playback activity so that another server can take the player
        }

        /** Brings the members that are ready into the stream, takes out the ones that left the group or lost their connection. */
        private void keepGroup(PcmStreamer group) {
            List<String> wanted = hub.groups().membersOf(SendspinAddress.SELF_ID);
            for (String id : new ArrayList<>(inGroup.keySet())) {
                if (id.equals(SendspinAddress.SELF_ID)) {
                    continue;
                }
                PcmStreamer.Member member = inGroup.get(id);
                HubConnection c = hub.connectionById(id, true);
                boolean gone = !wanted.contains(id) || c == null || c.phase() != HubConnection.Phase.READY || group.hasFailed(member);
                if (gone && member != null) {
                    inGroup.remove(id);
                    group.removeMember(member);
                    if (!wanted.contains(id) && c != null) {
                        declared.remove(id);
                        c.stopPlayback();
                    }
                }
            }
            for (String id : wanted) {
                HubConnection c = hub.connectionById(id, true);
                if (c == null || inGroup.containsKey(id)) {
                    continue;
                }
                if (c.phase() == HubConnection.Phase.NEEDS_APPROVAL) {
                    c.approve();
                }
                if (declared.get(id) != c) {
                    declared.put(id, c);
                    c.startPlayback();
                }
                if (c.phase() == HubConnection.Phase.READY && c.supportedRates().contains(rate)) {
                    inGroup.put(id, group.addMember(c, c));
                }
            }
            if (leader.phase() != HubConnection.Phase.READY) {
                YaaccLogger.d(getClass().getName(), "the own player of the source feed is not ready");
            }
        }
    }
}
