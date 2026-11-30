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
package de.yaacc.sendspin.client;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.yaacc.sendspin.session.Envelope;
import de.yaacc.sendspin.session.SourceMessages;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The client side of the source role without the network: what is sent when the server asks, and how the audio is cut into chunks. */
public class SourceUplinkTest {

    private static final class Wire implements SourceUplink.Wire {
        final List<String> json = new ArrayList<>();
        final List<byte[]> chunks = new ArrayList<>();
        boolean failing;

        @Override
        public void json(String message) throws IOException {
            if (failing) {
                throw new IOException("gone");
            }
            json.add(message);
        }

        @Override
        public void chunk(byte[] body) throws IOException {
            if (failing) {
                throw new IOException("gone");
            }
            chunks.add(body);
        }
    }

    private long serverMicros = 1_000_000L;
    private final Wire wire = new Wire();
    private final SourceUplink uplink = new SourceUplink(48000, () -> serverMicros);

    private static String type(String message) throws Exception {
        return Envelope.parse(message.getBytes("UTF-8")).type();
    }

    @Test
    public void theSignalIsToldWhenItChangesAndOnlyThen() throws Exception {
        uplink.attach(wire);
        assertEquals("absent", uplink.signalName()); // the session sends it in the first state
        assertTrue(wire.json.isEmpty());
        uplink.setSignal(true);
        uplink.setSignal(true);
        assertEquals(1, wire.json.size());
        assertEquals("present", SourceMessages.parseState(Envelope.parse(wire.json.get(0).getBytes("UTF-8")).payload()).signal);
        uplink.setSignal(false);
        assertEquals(2, wire.json.size());
        assertEquals("absent", uplink.signalName());
    }

    @Test
    public void audioIsDroppedUntilTheServerAsksForIt() throws Exception {
        uplink.attach(wire);
        assertTrue(uplink.write(new byte[4800], 0, 4800));
        assertTrue(wire.chunks.isEmpty());
        uplink.onServerCommand("start");
        assertEquals("client-stream/start", type(wire.json.get(wire.json.size() - 1)));
        SourceMessages.StreamStart start = SourceMessages.parseClientStreamStart(
                Envelope.parse(wire.json.get(wire.json.size() - 1).getBytes("UTF-8")).payload());
        assertEquals("pcm", start.codec);
        assertEquals(2, start.channels);
        assertEquals(48000, start.sampleRate);
        assertEquals(16, start.bitDepth);
        assertTrue(uplink.write(new byte[4800], 0, 4800));
        assertEquals(1, wire.chunks.size());
    }

    @Test
    public void aLongWriteIsCutIntoChunksOfAtMostTheLimitWithConsecutiveTimestamps() throws Exception {
        uplink.attach(wire);
        uplink.onServerCommand("start");
        int frames = 48000 / 2; // 500 ms
        byte[] audio = new byte[frames * 4];
        for (int i = 0; i < audio.length; i++) {
            audio[i] = (byte) i;
        }
        assertTrue(uplink.write(audio, 0, audio.length));
        assertEquals(4, wire.chunks.size()); // 150 + 150 + 150 + 50 ms
        long expected = 1_000_000L;
        int total = 0;
        java.io.ByteArrayOutputStream joined = new java.io.ByteArrayOutputStream();
        for (byte[] body : wire.chunks) {
            SourceMessages.Chunk chunk = SourceMessages.parseChunk(body);
            assertTrue(chunk.audio.length / 4 * 1000L / 48000 <= SourceMessages.MAX_CHUNK_MILLIS);
            assertEquals(expected, chunk.timestampMicros, 1);
            expected += chunk.audio.length / 4 * 1_000_000L / 48000;
            total += chunk.audio.length;
            joined.write(chunk.audio);
        }
        assertEquals(audio.length, total);
        assertArrayEquals(audio, joined.toByteArray());
    }

    @Test
    public void aGapInTheAudioStartsTheTimestampsAgainFromTheClock() throws Exception {
        uplink.attach(wire);
        uplink.onServerCommand("start");
        uplink.write(new byte[48000 / 10 * 4], 0, 48000 / 10 * 4);
        serverMicros += 5_000_000L; // the audio stood still for five seconds
        uplink.write(new byte[48000 / 10 * 4], 0, 48000 / 10 * 4);
        assertEquals(6_000_000L, SourceMessages.parseChunk(wire.chunks.get(1)).timestampMicros, 1);
    }

    @Test
    public void stopEndsTheStreamAndTheNextStartOpensAnotherOne() throws Exception {
        uplink.attach(wire);
        uplink.onServerCommand("start");
        uplink.onServerCommand("stop");
        assertEquals("client-stream/end", type(wire.json.get(wire.json.size() - 1)));
        int count = wire.json.size();
        uplink.onServerCommand("stop"); // nothing is open: nothing is sent
        assertEquals(count, wire.json.size());
        assertTrue(uplink.write(new byte[480], 0, 480));
        assertTrue(wire.chunks.isEmpty());
        uplink.onServerCommand("start");
        assertEquals("client-stream/start", type(wire.json.get(wire.json.size() - 1)));
    }

    @Test
    public void aBrokenLineEndsTheStreamAndTheWriteReportsIt() throws Exception {
        uplink.attach(wire);
        uplink.onServerCommand("start");
        wire.failing = true;
        assertFalse(uplink.write(new byte[480], 0, 480));
        wire.failing = false;
        assertTrue(uplink.write(new byte[480], 0, 480)); // not streaming any more: dropped, no failure
        assertTrue(wire.chunks.isEmpty());
    }

    @Test
    public void detachingEndsTheStreamWithoutAMessage() throws Exception {
        uplink.attach(wire);
        uplink.onServerCommand("start");
        uplink.detach();
        assertTrue(uplink.write(new byte[480], 0, 480));
        assertTrue(wire.chunks.isEmpty());
    }

    @Test
    public void anOddWriteKeepsWholeFrames() throws Exception {
        uplink.attach(wire);
        uplink.onServerCommand("start");
        assertTrue(uplink.write(new byte[403], 0, 403)); // 100 frames and 3 bytes
        assertEquals(400, SourceMessages.parseChunk(wire.chunks.get(0)).audio.length);
    }
}
