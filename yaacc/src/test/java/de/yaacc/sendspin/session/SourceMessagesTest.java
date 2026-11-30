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
package de.yaacc.sendspin.session;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;

/**
 * The messages of the {@code source@v1} role (Sendspin specification at 2cfe197, {@code roles/source/v1.md}): a client that feeds audio into
 * a server. The server starts it with {@code server/command}, the source announces its format in {@code client-stream/start}, sends
 * binary chunks of type 12 (big-endian int64 server-clock capture time, then the audio) and ends with {@code client-stream/end}.
 */
public class SourceMessagesTest {

    private static JSONObject payload(String message) throws Exception {
        return Envelope.parse(message.getBytes("UTF-8")).payload();
    }

    private static String type(String message) throws Exception {
        return Envelope.parse(message.getBytes("UTF-8")).type();
    }

    @Test
    public void theRoleAndTheChunkTypeAreTheOnesOfTheSpecification() {
        assertEquals("source@v1", SourceMessages.ROLE);
        assertEquals(12, SourceMessages.CHUNK_ID);
    }

    @Test
    public void theServerHelloListsTheCodecsItTakesFromASource() throws Exception {
        String hello = SendspinMessages.serverHello("YAACC", Arrays.asList("pcm"));
        assertEquals("server/hello", type(hello));
        assertEquals("YAACC", payload(hello).getString("name"));
        assertEquals("pcm", payload(hello).getJSONObject("source@v1_support").getJSONArray("supported_codecs").getString(0));
    }

    @Test
    public void aServerHelloWithoutASourceHasNoSupportObject() throws Exception {
        assertFalse(payload(SendspinMessages.serverHello("YAACC")).has("source@v1_support"));
        assertFalse(payload(SendspinMessages.serverHello("YAACC", null)).has("source@v1_support"));
    }

    @Test
    public void theCodecsOfTheServerHelloAreReadByTheSource() throws Exception {
        String hello = SendspinMessages.serverHello("YAACC", Arrays.asList("pcm", "flac"));
        assertEquals(Arrays.asList("pcm", "flac"), SourceMessages.parseSupportedCodecs(payload(hello)));
        assertTrue(SourceMessages.parseSupportedCodecs(payload(SendspinMessages.serverHello("YAACC"))).isEmpty());
    }

    @Test
    public void theStateOfASourceHasTheSignalAndMayCarryTheArtworkObject() throws Exception {
        JSONObject state = payload(SourceMessages.clientState(true, "present"));
        assertTrue(state.getBoolean("available"));
        assertEquals("present", state.getJSONObject("source").getString("signal"));
        assertEquals("absent", payload(SourceMessages.clientState(false, "absent")).getJSONObject("source").getString("signal"));
        try {
            SourceMessages.clientState(true, "loud");
            fail("only present or absent");
        } catch (IllegalArgumentException expected) {
            // fine
        }
    }

    @Test
    public void theStateOfASourceIsReadByTheServer() throws Exception {
        SourceMessages.State state = SourceMessages.parseState(payload(SourceMessages.clientState(true, "present")));
        assertTrue(state.available);
        assertEquals("present", state.signal);
        assertNull("no source object, no state", SourceMessages.parseState(payload(ControllerMessages.clientState(true))).signal);
    }

    @Test
    public void theServerStartsAndStopsTheSource() throws Exception {
        assertEquals("server/command", type(SourceMessages.serverCommand(true)));
        assertEquals("start", payload(SourceMessages.serverCommand(true)).getJSONObject("source").getString("command"));
        assertEquals("stop", payload(SourceMessages.serverCommand(false)).getJSONObject("source").getString("command"));
        assertEquals("start", SourceMessages.parseServerCommand(payload(SourceMessages.serverCommand(true))));
        assertEquals("stop", SourceMessages.parseServerCommand(payload(SourceMessages.serverCommand(false))));
        assertNull("a command of another role", SourceMessages.parseServerCommand(new JSONObject("{\"player\":{\"command\":\"volume\"}}")));
        assertNull("an unknown command is not one", SourceMessages.parseServerCommand(new JSONObject("{\"source\":{\"command\":\"jump\"}}")));
    }

    @Test
    public void theSourceAnnouncesItsFormat() throws Exception {
        String message = SourceMessages.clientStreamStart("pcm", 2, 48000, 16, null);
        assertEquals("client-stream/start", type(message));
        SourceMessages.StreamStart start = SourceMessages.parseClientStreamStart(payload(message));
        assertEquals("pcm", start.codec);
        assertEquals(2, start.channels);
        assertEquals(48000, start.sampleRate);
        assertEquals(16, start.bitDepth);
        assertNull(start.codecHeader);
    }

    @Test
    public void aFormatThatIsNotSaneIsAProtocolError() throws Exception {
        String[][] bad = {
                {"{}"},
                {"{\"source\":{}}"},
                {"{\"source\":{\"codec\":\"mp3\",\"channels\":2,\"sample_rate\":48000,\"bit_depth\":16}}"},
                {"{\"source\":{\"codec\":\"pcm\",\"channels\":0,\"sample_rate\":48000,\"bit_depth\":16}}"},
                {"{\"source\":{\"codec\":\"pcm\",\"channels\":2,\"sample_rate\":10,\"bit_depth\":16}}"},
                {"{\"source\":{\"codec\":\"pcm\",\"channels\":2,\"sample_rate\":48000,\"bit_depth\":0}}"},
                {"{\"source\":{\"codec\":\"pcm\",\"channels\":99,\"sample_rate\":48000,\"bit_depth\":16}}"},
        };
        for (String[] json : bad) {
            try {
                SourceMessages.parseClientStreamStart(new JSONObject(json[0]));
                fail("accepted " + json[0]);
            } catch (ProtocolException expected) {
                // fine
            }
        }
    }

    @Test
    public void theEndOfASourceStreamNamesTheRoleOrNone() throws Exception {
        String end = SourceMessages.clientStreamEnd();
        assertEquals("client-stream/end", type(end));
        assertTrue(SourceMessages.endsSource(payload(end)));
        assertTrue("no roles: all streams of the client", SourceMessages.endsSource(new JSONObject("{}")));
        assertFalse("another role", SourceMessages.endsSource(new JSONObject("{\"roles\":[\"visualizer\"]}")));
    }

    @Test
    public void aChunkIsTheTimestampThenTheAudio() throws Exception {
        byte[] audio = {1, 2, 3, 4, 5, 6, 7, 8};
        byte[] body = SourceMessages.chunk(0x0102030405060708L, audio, 0, audio.length);
        assertEquals(16, body.length);
        assertArrayEquals(new byte[]{1, 2, 3, 4, 5, 6, 7, 8}, Arrays.copyOfRange(body, 0, 8)); // big endian
        SourceMessages.Chunk chunk = SourceMessages.parseChunk(body);
        assertEquals(0x0102030405060708L, chunk.timestampMicros);
        assertArrayEquals(audio, chunk.audio);
    }

    @Test
    public void aChunkShorterThanItsTimestampIsAProtocolError() {
        try {
            SourceMessages.parseChunk(new byte[7]);
            fail("too short");
        } catch (ProtocolException expected) {
            // fine
        }
    }

    @Test
    public void aChunkWithoutAudioIsAllowedButEmpty() throws Exception {
        assertEquals(0, SourceMessages.parseChunk(SourceMessages.chunk(5L, new byte[0], 0, 0)).audio.length);
    }
}
