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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import de.yaacc.sendspin.session.ProtocolException;
import de.yaacc.sendspin.session.VisualizerMessages;
import de.yaacc.sendspin.session.VisualizerMessages.StreamConfig;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;

/** The visualizer role of a client: frames that are due, stale, cleared, ended; the one malformed case. */
public class VisualizerStreamTest {

    private static final long NOW = 5_000_000L;

    private static StreamConfig config(String... types) throws Exception {
        VisualizerMessages.Spectrum spectrum = new VisualizerMessages.Spectrum(4, "mel", 40, 16000);
        String message = VisualizerMessages.streamStart(NOW, Arrays.asList(types), 30, Arrays.asList(types).contains("spectrum") ? spectrum : null, null);
        return VisualizerMessages.parseStreamStart(new JSONObject(message).getJSONObject("payload"));
    }

    private static VisualizerStream started(String... types) throws Exception {
        VisualizerStream stream = new VisualizerStream();
        stream.start(config(types));
        return stream;
    }

    private static void give(VisualizerStream stream, byte[] message, long now) throws Exception {
        stream.receive(message[0] & 0xFF, Arrays.copyOfRange(message, 1, message.length), now);
    }

    private static byte[] withType(int type, byte[] body) {
        byte[] message = new byte[1 + body.length];
        message[0] = (byte) type;
        System.arraycopy(body, 0, message, 1, body.length);
        return message;
    }

    private static byte[] loudness(long ts, int value) {
        return withType(VisualizerMessages.TYPE_LOUDNESS, VisualizerMessages.loudness(ts, value));
    }

    private static byte[] spectrum(long ts, int... bins) {
        return withType(VisualizerMessages.TYPE_SPECTRUM, VisualizerMessages.spectrum(ts, bins));
    }

    private static byte[] peak(long ts, int strength) {
        return withType(VisualizerMessages.TYPE_PEAK, VisualizerMessages.peak(ts, strength));
    }

    @Test
    public void nothingIsShownBeforeTheStreamStarts() throws Exception {
        VisualizerStream stream = new VisualizerStream();
        assertFalse(stream.isActive());
        give(stream, loudness(NOW + 10, 100), NOW);
        assertFalse(stream.advance(NOW + 20));
        assertEquals(-1, stream.loudness());
        assertEquals(0, stream.buffered());
    }

    @Test
    public void aFrameIsShownWhenItsTimeHasCome() throws Exception {
        VisualizerStream stream = started("loudness");
        give(stream, loudness(NOW + 1_000, 40000), NOW);
        assertEquals(1, stream.buffered());
        assertFalse(stream.advance(NOW + 999));
        assertEquals(-1, stream.loudness());
        assertTrue(stream.advance(NOW + 1_000));
        assertEquals(40000, stream.loudness());
        assertEquals(0, stream.buffered());
    }

    @Test
    public void theLatestDueFrameWins() throws Exception {
        VisualizerStream stream = started("loudness");
        give(stream, loudness(NOW + 100, 1), NOW);
        give(stream, loudness(NOW + 200, 2), NOW);
        give(stream, loudness(NOW + 300, 3), NOW);
        stream.advance(NOW + 250);
        assertEquals(2, stream.loudness());
        assertEquals(1, stream.buffered());
    }

    @Test
    public void framesThatArriveOutOfOrderAreShownInTheOrderOfTheirTimestamps() throws Exception {
        VisualizerStream stream = started("loudness");
        give(stream, loudness(NOW + 300, 3), NOW);
        give(stream, loudness(NOW + 100, 1), NOW);
        give(stream, loudness(NOW + 200, 2), NOW);
        stream.advance(NOW + 150);
        assertEquals(1, stream.loudness());
        stream.advance(NOW + 1_000);
        assertEquals(3, stream.loudness());
    }

    @Test
    public void aFrameWhoseTimeHasPassedIsDroppedOnArrival() throws Exception {
        VisualizerStream stream = started("loudness");
        give(stream, loudness(NOW - 1, 7), NOW);
        assertEquals(0, stream.buffered());
        give(stream, loudness(NOW, 8), NOW);
        assertEquals(1, stream.buffered());
    }

    @Test
    public void aTypeThatWasNotGrantedIsIgnored() throws Exception {
        VisualizerStream stream = started("loudness");
        give(stream, peak(NOW + 10, 200), NOW);
        give(stream, spectrum(NOW + 10, 1, 2, 3, 4), NOW);
        assertEquals(0, stream.buffered());
    }

    @Test
    public void theSpectrumHasTheBinsOfTheStream() throws Exception {
        VisualizerStream stream = started("spectrum");
        give(stream, spectrum(NOW + 10, 1, 2, 3, 65535), NOW);
        stream.advance(NOW + 10);
        assertArrayEquals(new int[]{1, 2, 3, 65535}, stream.spectrum());
    }

    @Test
    public void aSpectrumOfTheWrongSizeIsDropped() throws Exception {
        VisualizerStream stream = started("spectrum");
        give(stream, spectrum(NOW + 10, 1, 2, 3), NOW);
        assertEquals(0, stream.buffered());
    }

    @Test
    public void aPeakFlashesAndFadesOut() throws Exception {
        VisualizerStream stream = started("peak");
        give(stream, peak(NOW + 100, 255), NOW);
        assertEquals(0f, stream.peakLevel(NOW + 99), 0f);
        stream.advance(NOW + 100);
        assertEquals(1f, stream.peakLevel(NOW + 100), 1e-6f);
        float half = stream.peakLevel(NOW + 100 + VisualizerStream.PEAK_FADE_MICROS / 2);
        assertTrue(half > 0.4f && half < 0.6f);
        assertEquals(0f, stream.peakLevel(NOW + 100 + VisualizerStream.PEAK_FADE_MICROS), 0f);
        assertEquals(0f, stream.peakLevel(NOW + 100 + 10 * VisualizerStream.PEAK_FADE_MICROS), 0f);
    }

    @Test
    public void theDominantFrequencyIsKept() throws Exception {
        VisualizerStream stream = started("f_peak");
        give(stream, withType(VisualizerMessages.TYPE_F_PEAK, VisualizerMessages.fPeak(NOW + 5, 440, 30000)), NOW);
        stream.advance(NOW + 5);
        assertEquals(440, stream.fPeakFrequency());
        assertEquals(30000, stream.fPeakAmplitude());
    }

    @Test
    public void aClearWithoutTimestampDropsEverythingAndTheShownValues() throws Exception {
        VisualizerStream stream = started("loudness", "spectrum");
        give(stream, loudness(NOW + 10, 9), NOW);
        stream.advance(NOW + 10);
        give(stream, loudness(NOW + 500, 10), NOW + 10);
        long before = stream.version();
        stream.clear(null);
        assertEquals(0, stream.buffered());
        assertEquals(-1, stream.loudness());
        assertNull(stream.spectrum());
        assertNotEquals(before, stream.version());
        assertTrue(stream.isActive());
    }

    @Test
    public void aClearFromATimestampKeepsTheEarlierFramesAndTheShownValues() throws Exception {
        VisualizerStream stream = started("loudness");
        give(stream, loudness(NOW + 10, 1), NOW);
        give(stream, loudness(NOW + 20, 2), NOW);
        give(stream, loudness(NOW + 30, 3), NOW);
        stream.advance(NOW + 10);
        stream.clear(NOW + 20);
        assertEquals(0, stream.buffered());
        assertEquals(1, stream.loudness());
    }

    @Test
    public void aClearFromATimestampKeepsTheFramesBefore() throws Exception {
        VisualizerStream stream = started("loudness");
        give(stream, loudness(NOW + 10, 1), NOW);
        give(stream, loudness(NOW + 20, 2), NOW);
        give(stream, loudness(NOW + 30, 3), NOW);
        stream.clear(NOW + 30);
        assertEquals(2, stream.buffered());
    }

    @Test
    public void theEndStopsTheRoleAndShowsNothing() throws Exception {
        VisualizerStream stream = started("loudness");
        give(stream, loudness(NOW + 10, 9), NOW);
        stream.advance(NOW + 10);
        stream.end();
        assertFalse(stream.isActive());
        assertEquals(-1, stream.loudness());
        give(stream, loudness(NOW + 20, 5), NOW);
        assertEquals(0, stream.buffered());
    }

    @Test
    public void aNewStartReplacesTheConfigurationAndDropsWhatWasBuffered() throws Exception {
        VisualizerStream stream = started("loudness");
        give(stream, loudness(NOW + 10, 9), NOW);
        stream.start(config("peak"));
        assertEquals(0, stream.buffered());
        give(stream, loudness(NOW + 20, 5), NOW);
        assertEquals(0, stream.buffered());
        give(stream, peak(NOW + 20, 5), NOW);
        assertEquals(1, stream.buffered());
    }

    @Test
    public void aMessageShorterThanNineBytesIsAProtocolError() throws Exception {
        VisualizerStream stream = started("loudness");
        try {
            stream.receive(VisualizerMessages.TYPE_LOUDNESS, new byte[7], NOW);
            fail("the client closes the connection");
        } catch (ProtocolException expected) {
            // closed
        }
    }

    @Test
    public void aFrameOfAnUnknownTypeIsIgnored() throws Exception {
        VisualizerStream stream = started("loudness");
        stream.receive(23, new byte[12], NOW);
        stream.receive(21, new byte[9], NOW);
        assertEquals(0, stream.buffered());
    }

    @Test
    public void theBufferIsBounded() throws Exception {
        VisualizerStream stream = started("loudness");
        for (int i = 0; i < VisualizerStream.MAX_BUFFERED + 100; i++) {
            give(stream, loudness(NOW + 1_000 + i, i % 65536), NOW);
        }
        assertEquals(VisualizerStream.MAX_BUFFERED, stream.buffered());
        // the soonest are kept: the server's frames beyond what the client can hold are the far ones
        stream.advance(NOW + 1_000);
        assertEquals(0, stream.loudness());
    }

    @Test
    public void theMemoryOfTheBufferIsBoundedAlsoForALargeSpectrum() throws Exception {
        VisualizerStream stream = new VisualizerStream();
        String start = VisualizerMessages.streamStart(NOW, Arrays.asList("spectrum"), 30,
                new VisualizerMessages.Spectrum(VisualizerMessages.MAX_CLIENT_BINS, "lin", 0, 20000), null);
        stream.start(VisualizerMessages.parseStreamStart(new JSONObject(start).getJSONObject("payload")));
        int[] bins = new int[VisualizerMessages.MAX_CLIENT_BINS];
        for (int i = 0; i < VisualizerStream.MAX_BUFFERED; i++) {
            give(stream, spectrum(NOW + 1_000 + i, bins), NOW);
        }
        assertTrue("at most " + VisualizerStream.MAX_BUFFERED_VALUES + " values are kept: " + stream.buffered(),
                (long) stream.buffered() * VisualizerMessages.MAX_CLIENT_BINS <= VisualizerStream.MAX_BUFFERED_VALUES);
        assertTrue(stream.buffered() > 0);
    }

    @Test
    public void aServerThatAnnouncesMoreBinsThanTheClientTakesIsAProtocolError() throws Exception {
        String start = VisualizerMessages.streamStart(NOW, Arrays.asList("spectrum"), 30,
                new VisualizerMessages.Spectrum(VisualizerMessages.MAX_CLIENT_BINS + 1, "lin", 0, 20000), null);
        try {
            VisualizerMessages.parseStreamStart(new JSONObject(start).getJSONObject("payload"));
            fail("the object is refused");
        } catch (ProtocolException expected) {
            // closed
        }
    }

    @Test
    public void theVersionChangesOnlyWhenWhatIsShownChanges() throws Exception {
        VisualizerStream stream = started("loudness");
        long v0 = stream.version();
        stream.advance(NOW + 1);
        assertEquals(v0, stream.version());
        give(stream, loudness(NOW + 10, 3), NOW);
        assertEquals(v0, stream.version());
        stream.advance(NOW + 10);
        assertNotEquals(v0, stream.version());
    }
}
