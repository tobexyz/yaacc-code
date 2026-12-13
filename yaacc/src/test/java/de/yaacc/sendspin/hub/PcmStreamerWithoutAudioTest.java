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
import java.util.List;

/**
 * A group whose members take no audio (displays only): the same streamer, the same timeline and pacing, the tap sees every chunk, and no chunk goes to anybody
 * (what a device gets depends on its roles, not on the group). A player that is linked later is served as in any group.
 */
public class PcmStreamerWithoutAudioTest {

    private static final int RATE = 48000;
    private static final int CHUNK_BYTES = RATE / 50 * 4;

    private static final class FakeClock implements HubClock {
        long now = 1_000_000L;

        @Override
        public long nowMicros() {
            return now;
        }

        @Override
        public void sleepMicros(long micros) {
            now += Math.max(micros, 1);
        }
    }

    private static final class Player implements PcmStreamer.Output, PcmStreamer.Timing {
        final List<String> kinds = new ArrayList<>();
        long lead = 500_000L;

        @Override public void streamStart(long serverTransmittedMicros, int sampleRate) { kinds.add("start"); }
        @Override public void streamClear(long serverTransmittedMicros) { kinds.add("clear"); }
        @Override public void streamEnd() { kinds.add("end"); }
        @Override public void audio(long timestampMicros, long sendAheadMicros, byte[] pcm, int offset, int length) throws IOException { kinds.add("audio"); }
        @Override public long leadMicros() { return lead; }
        @Override public long outputDelayMicros() { return 0; }
        @Override public long capacityBytes() { return 32_000_000L; }
    }

    private final FakeClock clock = new FakeClock();
    private final List<Long> tapTimestamps = new ArrayList<>();
    private final List<Long> tapSeenAt = new ArrayList<>();

    private PcmStreamer streamer(boolean withoutAudio) {
        PcmStreamer streamer = new PcmStreamer(clock, RATE);
        streamer.setTap((timestamp, pcm, offset, length) -> {
            tapTimestamps.add(timestamp);
            tapSeenAt.add(clock.now);
        });
        if (withoutAudio) {
            streamer.setWithoutAudio(200_000L);
        }
        streamer.begin();
        return streamer;
    }

    private static void play(PcmStreamer streamer, int chunks) {
        for (int i = 0; i < chunks; i++) {
            assertTrue("chunk " + i, streamer.write(new byte[CHUNK_BYTES], 0, CHUNK_BYTES));
        }
    }

    @Test
    public void aGroupWithoutAudioMembersKeepsStreamingAndTheTapSeesEveryChunkInRealTime() {
        PcmStreamer streamer = streamer(true);
        long start = clock.now;
        play(streamer, 50);
        assertEquals(50, tapTimestamps.size());
        assertFalse(streamer.hasFailed());
        for (int i = 1; i < 50; i++) {
            assertEquals("a chunk is 20 ms of the timeline", 20_000L, tapTimestamps.get(i) - tapTimestamps.get(i - 1));
        }
        for (int i = 0; i < 50; i++) {
            assertTrue("a lead ahead of the time the chunk is heard", tapTimestamps.get(i) - tapSeenAt.get(i) >= 200_000L);
        }
        assertTrue("paced by the clock, not as fast as the producer writes (50 chunks are a second)", clock.now - start >= 700_000L);
    }

    @Test
    public void aGroupWithoutMembersThatIsNotMarkedFailsAsBefore() {
        PcmStreamer streamer = streamer(false);
        assertFalse(streamer.write(new byte[CHUNK_BYTES], 0, CHUNK_BYTES));
        assertTrue(streamer.hasFailed());
    }

    @Test
    public void thePauseAndTheStopOfAGroupWithoutAudioDoNotFailIt() {
        PcmStreamer streamer = streamer(true);
        play(streamer, 10);
        streamer.end();
        assertFalse(streamer.hasFailed());
        streamer.begin();
        play(streamer, 10);
        assertEquals(20, tapTimestamps.size());
        streamer.discard();
        assertFalse(streamer.hasFailed());
    }

    @Test
    public void aPlayerThatIsLinkedLaterIsServedAndTheLeadIsTheLargerOne() {
        PcmStreamer streamer = streamer(true);
        play(streamer, 10);
        Player player = new Player();
        PcmStreamer.Member member = streamer.addMember(player, player);
        play(streamer, 20);
        assertEquals("start", player.kinds.get(0));
        assertTrue(player.kinds.contains("audio"));
        long lastAhead = tapTimestamps.get(tapTimestamps.size() - 1) - tapSeenAt.get(tapSeenAt.size() - 1);
        assertTrue("the lead of the player (500 ms) is the lead of the group now", lastAhead >= 500_000L);
        streamer.removeMember(member);
        assertEquals("end", player.kinds.get(player.kinds.size() - 1));
        play(streamer, 5); // the displays go on
        assertFalse(streamer.hasFailed());
        assertEquals(35, tapTimestamps.size());
    }
}
