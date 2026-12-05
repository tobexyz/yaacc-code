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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/**
 * The messages of the {@code visualizer@v1} role (Sendspin specification, "Visualizer messages", main of 2026-12-05; see
 * {@code visualizer.md} of the spec folder): the support object of the hello, the {@code visualizer} object of {@code client/state}, the
 * {@code stream/start}, {@code stream/clear} and {@code stream/end} of the role and the five binary frames (types 16 to 20).
 */
public class VisualizerMessagesTest {

    private static JSONObject json(String text) throws Exception {
        return new JSONObject(text);
    }

    private static JSONObject payload(String message) throws Exception {
        return Envelope.parse(message.getBytes("UTF-8")).payload();
    }

    private static String type(String message) throws Exception {
        return Envelope.parse(message.getBytes("UTF-8")).type();
    }

    private static void assertProtocolError(String what, Runnable0 call) {
        try {
            call.run();
            fail(what);
        } catch (ProtocolException expected) {
            // the connection is closed
        } catch (Exception other) {
            throw new AssertionError(what, other);
        }
    }

    private interface Runnable0 {
        void run() throws Exception;
    }

    // ------------------------------------------------------------------ names and numbers

    @Test
    public void theRoleTheTypesAndTheBinaryIdsAreThoseOfTheSpecification() {
        assertEquals("visualizer@v1", VisualizerMessages.ROLE);
        assertEquals(16, VisualizerMessages.TYPE_LOUDNESS);
        assertEquals(17, VisualizerMessages.TYPE_BEAT);
        assertEquals(18, VisualizerMessages.TYPE_F_PEAK);
        assertEquals(19, VisualizerMessages.TYPE_SPECTRUM);
        assertEquals(20, VisualizerMessages.TYPE_PEAK);
        for (String name : new String[]{"beat", "loudness", "f_peak", "peak", "spectrum"}) {
            assertTrue(name, VisualizerMessages.KNOWN_TYPES.contains(name));
        }
    }

    @Test
    public void aLevelIsTheDecibelsMappedLinearlyFromMinus60ToZeroOverTheWholeRange() {
        assertEquals(0, VisualizerMessages.level(-60.0));
        assertEquals(65535, VisualizerMessages.level(0.0));
        assertEquals(32768, VisualizerMessages.level(-30.0)); // 32767.5, rounded up
        assertEquals("below the range is silence", 0, VisualizerMessages.level(-90.0));
        assertEquals("above the range is full scale", 65535, VisualizerMessages.level(6.0));
        assertEquals(0, VisualizerMessages.level(Double.NEGATIVE_INFINITY));
        assertEquals(0, VisualizerMessages.level(Double.NaN));
        assertEquals(65535, VisualizerMessages.level(Double.POSITIVE_INFINITY));
    }

    @Test
    public void theSizeOfAMessageCountsTheTypeTheTimestampAndTheData() {
        assertEquals(1 + 8 + 2, VisualizerMessages.messageSize(VisualizerMessages.loudness(1L, 5)));
        assertEquals(1 + 8 + 2 * 32, VisualizerMessages.messageSize(VisualizerMessages.spectrum(1L, new int[32])));
    }

    // ------------------------------------------------------------------ client/hello

    @Test
    public void theHelloNamesTheBufferCapacityOfTheRole() throws Exception {
        JSONObject hello = json("{\"supported_roles\":[\"visualizer@v1\"],\"visualizer@v1_support\":{\"buffer_capacity\":65536}}");
        assertEquals(65536L, VisualizerMessages.parseBufferCapacity(hello));
    }

    @Test
    public void aHelloWithoutTheRoleOffersNoVisualizer() throws Exception {
        assertEquals(-1L, VisualizerMessages.parseBufferCapacity(json("{\"supported_roles\":[\"player@v1\"]}")));
    }

    @Test
    public void theSupportObjectIsRequiredWhenTheRoleIsListed() {
        assertProtocolError("no support object", () -> VisualizerMessages.parseBufferCapacity(json("{\"supported_roles\":[\"visualizer@v1\"]}")));
        assertProtocolError("no capacity", () -> VisualizerMessages.parseBufferCapacity(
                json("{\"supported_roles\":[\"visualizer@v1\"],\"visualizer@v1_support\":{}}")));
        assertProtocolError("a negative capacity", () -> VisualizerMessages.parseBufferCapacity(
                json("{\"supported_roles\":[\"visualizer@v1\"],\"visualizer@v1_support\":{\"buffer_capacity\":-1}}")));
        assertProtocolError("a capacity that is no integer", () -> VisualizerMessages.parseBufferCapacity(
                json("{\"supported_roles\":[\"visualizer@v1\"],\"visualizer@v1_support\":{\"buffer_capacity\":\"big\"}}")));
    }

    // ------------------------------------------------------------------ client/state

    @Test
    public void aStateWithoutTheVisualizerObjectAsksForNothing() throws Exception {
        assertNull(VisualizerMessages.parseState(json("{\"available\":true}")));
    }

    @Test
    public void theRequestHasTheTypesTheRateAndTheSpectrum() throws Exception {
        VisualizerMessages.Request request = VisualizerMessages.parseState(json("{\"available\":true,\"visualizer\":{"
                + "\"types\":[\"loudness\",\"spectrum\",\"peak\"],\"rate_max\":30,"
                + "\"spectrum\":{\"n_disp_bins\":32,\"scale\":\"mel\",\"f_min\":40,\"f_max\":16000}}}"));
        assertEquals(Arrays.asList("loudness", "spectrum", "peak"), request.types);
        assertEquals(30, request.rateMax);
        assertEquals(32, request.spectrum.bins);
        assertEquals("mel", request.spectrum.scale);
        assertEquals(40, request.spectrum.fMin);
        assertEquals(16000, request.spectrum.fMax);
    }

    @Test
    public void typesThatAreUnknownAreIgnoredAndRepeatedOnesCountOnce() throws Exception {
        VisualizerMessages.Request request = VisualizerMessages.parseState(json("{\"available\":true,\"visualizer\":{"
                + "\"types\":[\"loudness\",\"chroma\",\"loudness\",\"peak\"],\"rate_max\":10}}"));
        assertEquals(Arrays.asList("loudness", "peak"), request.types);
        assertNull(request.spectrum);
    }

    @Test
    public void noTypesAtAllIsARequestForNoData() throws Exception {
        VisualizerMessages.Request request = VisualizerMessages.parseState(json("{\"available\":true,\"visualizer\":{\"types\":[],\"rate_max\":1}}"));
        assertTrue(request.types.isEmpty());
    }

    @Test
    public void theStateIsAProtocolErrorWhenItBreaksARuleOfTheSpecification() {
        // the rate is a positive integer, the types an array of strings
        for (String bad : new String[]{
                "{\"types\":[\"loudness\"]}",
                "{\"types\":[\"loudness\"],\"rate_max\":0}",
                "{\"types\":[\"loudness\"],\"rate_max\":-5}",
                "{\"types\":[\"loudness\"],\"rate_max\":\"fast\"}",
                "{\"types\":\"loudness\",\"rate_max\":10}",
                "{\"types\":[1,2],\"rate_max\":10}",
                "{\"rate_max\":10}",
                // spectrum without its object, and an object that does not make sense
                "{\"types\":[\"spectrum\"],\"rate_max\":10}",
                "{\"types\":[\"spectrum\"],\"rate_max\":10,\"spectrum\":{\"n_disp_bins\":0,\"scale\":\"log\",\"f_min\":20,\"f_max\":20000}}",
                "{\"types\":[\"spectrum\"],\"rate_max\":10,\"spectrum\":{\"n_disp_bins\":8,\"scale\":\"bark\",\"f_min\":20,\"f_max\":20000}}",
                "{\"types\":[\"spectrum\"],\"rate_max\":10,\"spectrum\":{\"n_disp_bins\":8,\"scale\":\"lin\",\"f_min\":-1,\"f_max\":20000}}",
                "{\"types\":[\"spectrum\"],\"rate_max\":10,\"spectrum\":{\"n_disp_bins\":8,\"scale\":\"lin\",\"f_min\":20000,\"f_max\":20000}}",
                "{\"types\":[\"spectrum\"],\"rate_max\":10,\"spectrum\":{\"n_disp_bins\":8,\"scale\":\"lin\",\"f_min\":9000,\"f_max\":100}}",
                "{\"types\":[\"loudness\"],\"rate_max\":10,\"spectrum\":{\"n_disp_bins\":8,\"scale\":\"lin\",\"f_min\":9000,\"f_max\":100}}"}) {
            final String object = bad;
            assertProtocolError(bad, () -> VisualizerMessages.parseState(json("{\"available\":true,\"visualizer\":" + object + "}")));
        }
    }

    @Test
    public void aStateWhoseVisualizerObjectIsNoObjectIsAProtocolError() {
        assertProtocolError("a string", () -> VisualizerMessages.parseState(json("{\"available\":true,\"visualizer\":\"on\"}")));
    }

    @Test
    public void aSpectrumObjectOfAnUnrequestedTypeIsKeptButNotRequired() throws Exception {
        VisualizerMessages.Request request = VisualizerMessages.parseState(json("{\"available\":true,\"visualizer\":{\"types\":[\"loudness\"],"
                + "\"rate_max\":10,\"spectrum\":{\"n_disp_bins\":8,\"scale\":\"log\",\"f_min\":20,\"f_max\":20000}}}"));
        assertNotNull(request.spectrum);
        assertFalse(request.wants(VisualizerMessages.SPECTRUM));
        assertTrue(request.wants(VisualizerMessages.LOUDNESS));
    }

    @Test
    public void theNumbersOfARequestAreBoundedSoThatNothingHostileGetsThrough() {
        assertProtocolError("a huge rate", () -> VisualizerMessages.parseState(json(
                "{\"available\":true,\"visualizer\":{\"types\":[\"loudness\"],\"rate_max\":99999999999}}")));
        assertProtocolError("a huge bin count", () -> VisualizerMessages.parseState(json("{\"available\":true,\"visualizer\":{\"types\":[\"spectrum\"],"
                + "\"rate_max\":10,\"spectrum\":{\"n_disp_bins\":99999999999,\"scale\":\"lin\",\"f_min\":20,\"f_max\":20000}}}")));
        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i < 100; i++) {
            many.append(i == 0 ? "" : ",").append("\"t").append(i).append('"');
        }
        many.append(']');
        assertProtocolError("a flood of types", () -> VisualizerMessages.parseState(json(
                "{\"available\":true,\"visualizer\":{\"types\":" + many + ",\"rate_max\":10}}")));
    }

    // ------------------------------------------------------------------ the messages of the server

    @Test
    public void theStreamStartRepeatsTheTypesTheRateAndTheSpectrumOfTheRequest() throws Exception {
        VisualizerMessages.Spectrum spectrum = new VisualizerMessages.Spectrum(16, "log", 30, 12000);
        String message = VisualizerMessages.streamStart(123456L, Arrays.asList("loudness", "spectrum"), 25, spectrum, null);
        assertEquals("stream/start", type(message));
        JSONObject payload = payload(message);
        assertEquals(123456L, payload.getLong("server_transmitted"));
        JSONObject v = payload.getJSONObject("visualizer");
        assertEquals(new JSONArray(Arrays.asList("loudness", "spectrum")).toString(), v.getJSONArray("types").toString());
        assertEquals(25, v.getInt("rate_max"));
        assertFalse("downbeats are told only with the beat type", v.has("tracks_downbeats"));
        JSONObject s = v.getJSONObject("spectrum");
        assertEquals(16, s.getInt("n_disp_bins"));
        assertEquals("log", s.getString("scale"));
        assertEquals(30, s.getInt("f_min"));
        assertEquals(12000, s.getInt("f_max"));
        assertFalse("only the visualizer role is started", payload.has("player"));
    }

    @Test
    public void theStreamStartHasNoSpectrumObjectWithoutTheSpectrumType() throws Exception {
        JSONObject v = payload(VisualizerMessages.streamStart(1L, Collections.singletonList("loudness"), 10, null, null)).getJSONObject("visualizer");
        assertFalse(v.has("spectrum"));
    }

    @Test
    public void theBeatTypeNeedsTheDownbeatFlagOfTheTracker() throws Exception {
        JSONObject v = payload(VisualizerMessages.streamStart(1L, Collections.singletonList("beat"), 10, null, Boolean.TRUE)).getJSONObject("visualizer");
        assertTrue(v.getBoolean("tracks_downbeats"));
    }

    @Test
    public void theStreamEndAndTheClearNameOnlyTheVisualizerRole() throws Exception {
        String end = VisualizerMessages.streamEnd();
        assertEquals("stream/end", type(end));
        assertEquals("visualizer", payload(end).getJSONArray("roles").getString(0));
        assertEquals(1, payload(end).getJSONArray("roles").length());

        String clear = VisualizerMessages.streamClear(77L, null);
        assertEquals("stream/clear", type(clear));
        assertEquals(77L, payload(clear).getLong("server_transmitted"));
        assertEquals("visualizer", payload(clear).getJSONArray("roles").getString(0));
        assertFalse(payload(clear).has("from_timestamp"));

        String from = VisualizerMessages.streamClear(77L, 90000L);
        assertEquals(90000L, payload(from).getLong("from_timestamp"));
    }

    // ------------------------------------------------------------------ the messages of the client

    @Test
    public void theHelloSupportObjectHasTheBufferCapacity() throws Exception {
        assertEquals(131072L, VisualizerMessages.supportObject(131072L).getLong("buffer_capacity"));
    }

    @Test
    public void theClientStateWithTheRequestIsReadBackByTheServer() throws Exception {
        VisualizerMessages.Request asked = new VisualizerMessages.Request(Arrays.asList("loudness", "spectrum"), 30,
                new VisualizerMessages.Spectrum(32, "mel", 40, 16000));
        String message = VisualizerMessages.clientState(true, asked);
        assertEquals("client/state", type(message));
        assertTrue(payload(message).getBoolean("available"));
        VisualizerMessages.Request read = VisualizerMessages.parseState(payload(message));
        assertEquals(asked.types, read.types);
        assertEquals(30, read.rateMax);
        assertTrue(asked.spectrum.sameAs(read.spectrum));
    }

    @Test
    public void aRequestWithoutSpectrumHasNoSpectrumObject() throws Exception {
        VisualizerMessages.Request asked = new VisualizerMessages.Request(Arrays.asList("peak"), 10, null);
        assertFalse(VisualizerMessages.stateObject(asked).has("spectrum"));
    }

    @Test
    public void theStreamStartOfTheServerIsReadBackByTheClient() throws Exception {
        VisualizerMessages.Spectrum spectrum = new VisualizerMessages.Spectrum(16, "log", 30, 12000);
        VisualizerMessages.StreamConfig config = VisualizerMessages.parseStreamStart(payload(
                VisualizerMessages.streamStart(1L, Arrays.asList("loudness", "spectrum", "beat"), 25, spectrum, Boolean.TRUE)));
        assertEquals(Arrays.asList("loudness", "spectrum", "beat"), config.types);
        assertEquals(25, config.rateMax);
        assertTrue(config.tracksDownbeats);
        assertTrue(spectrum.sameAs(config.spectrum));
        assertTrue(config.has("beat"));
        assertFalse(config.has("peak"));
    }

    @Test
    public void aStreamStartWithoutTheVisualizerObjectIsNotForThisRole() throws Exception {
        assertNull(VisualizerMessages.parseStreamStart(json("{\"server_transmitted\":1,\"player\":{}}")));
    }

    @Test
    public void aMalformedStreamStartObjectIsAProtocolError() {
        for (String bad : new String[]{"\"on\"", "{\"rate_max\":10}", "{\"types\":[\"loudness\"]}", "{\"types\":[\"loudness\"],\"rate_max\":0}",
                "{\"types\":[1],\"rate_max\":10}", "{\"types\":[\"spectrum\"],\"rate_max\":10}",
                "{\"types\":[\"spectrum\"],\"rate_max\":10,\"spectrum\":{\"n_disp_bins\":8,\"scale\":\"bark\",\"f_min\":1,\"f_max\":2}}"}) {
            final String object = bad;
            assertProtocolError(bad, () -> VisualizerMessages.parseStreamStart(json("{\"visualizer\":" + object + "}")));
        }
    }

    // ------------------------------------------------------------------ the binary frames

    private static long timestamp(byte[] body) {
        return java.nio.ByteBuffer.wrap(body, 0, 8).getLong();
    }

    @Test
    public void loudnessIsTheTimestampAndOneUint16() throws Exception {
        byte[] body = VisualizerMessages.loudness(1_000_000L, 0xABCD);
        assertEquals(10, body.length);
        assertEquals(1_000_000L, timestamp(body));
        assertEquals(0xAB, body[8] & 0xFF);
        assertEquals(0xCD, body[9] & 0xFF);
        VisualizerMessages.Frame frame = VisualizerMessages.decode(VisualizerMessages.TYPE_LOUDNESS, body, 0);
        assertEquals(VisualizerMessages.TYPE_LOUDNESS, frame.type);
        assertEquals(1_000_000L, frame.timestampMicros);
        assertEquals(0xABCD, frame.value);
    }

    @Test
    public void aBeatIsTheTimestampAndTheFlags() throws Exception {
        byte[] body = VisualizerMessages.beat(5L, true);
        assertEquals(9, body.length);
        assertEquals(1, body[8]);
        VisualizerMessages.Frame frame = VisualizerMessages.decode(VisualizerMessages.TYPE_BEAT, body, 0);
        assertTrue(frame.downbeat);
        assertEquals(0, VisualizerMessages.beat(5L, false)[8]);
        assertFalse(VisualizerMessages.decode(VisualizerMessages.TYPE_BEAT, VisualizerMessages.beat(5L, false), 0).downbeat);
    }

    @Test
    public void theReservedBitsOfABeatAreIgnoredByAClient() throws Exception {
        byte[] body = VisualizerMessages.beat(5L, false);
        body[8] = (byte) 0xFE; // bit 0 clear, the others (reserved) set
        assertFalse(VisualizerMessages.decode(VisualizerMessages.TYPE_BEAT, body, 0).downbeat);
    }

    @Test
    public void aDominantFrequencyIsTheFrequencyAndTheAmplitude() throws Exception {
        byte[] body = VisualizerMessages.fPeak(9L, 440, 40000);
        assertEquals(12, body.length);
        VisualizerMessages.Frame frame = VisualizerMessages.decode(VisualizerMessages.TYPE_F_PEAK, body, 0);
        assertEquals(440, frame.frequency);
        assertEquals(40000, frame.value);
    }

    @Test
    public void aSpectrumIsOneUint16PerBinFromLowToHigh() throws Exception {
        int[] bins = {0, 1, 255, 256, 65535};
        byte[] body = VisualizerMessages.spectrum(3L, bins);
        assertEquals(8 + 10, body.length);
        assertEquals(1, body[8 + 3] & 0xFF); // the second bin, low byte of 1
        VisualizerMessages.Frame frame = VisualizerMessages.decode(VisualizerMessages.TYPE_SPECTRUM, body, 5);
        assertArrayEquals(bins, frame.bins);
    }

    @Test
    public void aSpectrumOfAnotherSizeThanTheOneOfTheStreamIsDropped() throws Exception {
        assertNull(VisualizerMessages.decode(VisualizerMessages.TYPE_SPECTRUM, VisualizerMessages.spectrum(3L, new int[4]), 5));
        assertNull("without a spectrum stream there is nothing to match", VisualizerMessages.decode(VisualizerMessages.TYPE_SPECTRUM,
                VisualizerMessages.spectrum(3L, new int[4]), 0));
    }

    @Test
    public void aPeakIsTheTimestampAndTheStrength() throws Exception {
        byte[] body = VisualizerMessages.peak(11L, 200);
        assertEquals(9, body.length);
        assertEquals(200, VisualizerMessages.decode(VisualizerMessages.TYPE_PEAK, body, 0).value);
    }

    @Test
    public void aTimestampMayBeNegativeOrLarge() throws Exception {
        assertEquals(Long.MAX_VALUE, VisualizerMessages.decode(VisualizerMessages.TYPE_PEAK, VisualizerMessages.peak(Long.MAX_VALUE, 1), 0).timestampMicros);
        assertEquals(-5L, VisualizerMessages.decode(VisualizerMessages.TYPE_PEAK, VisualizerMessages.peak(-5L, 1), 0).timestampMicros);
    }

    @Test
    public void aMessageShorterThanNineBytesIsAProtocolError() {
        // the type byte is not in the body: 8 bytes of body are 9 bytes of message, the shortest valid one has a timestamp and no data
        assertProtocolError("7 bytes", () -> VisualizerMessages.decode(VisualizerMessages.TYPE_LOUDNESS, new byte[7], 0));
        assertProtocolError("empty", () -> VisualizerMessages.decode(VisualizerMessages.TYPE_PEAK, new byte[0], 0));
    }

    @Test
    public void aFrameOfTheWrongLengthOrOfAnUnusedTypeIsDroppedNotFatal() throws Exception {
        assertNull("a loudness with one byte", VisualizerMessages.decode(VisualizerMessages.TYPE_LOUDNESS, new byte[9], 0));
        assertNull("a peak with two bytes", VisualizerMessages.decode(VisualizerMessages.TYPE_PEAK, new byte[10], 0));
        assertNull("a reserved type", VisualizerMessages.decode(21, new byte[10], 0));
        assertNull("another role's type", VisualizerMessages.decode(8, new byte[10], 0));
    }
}
