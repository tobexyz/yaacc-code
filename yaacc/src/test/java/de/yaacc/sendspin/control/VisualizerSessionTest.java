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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.yaacc.sendspin.hub.HubClock;
import de.yaacc.sendspin.session.Envelope;
import de.yaacc.sendspin.session.VisualizerMessages;

import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The stream of one visualizer client and the feed that gives it its frames (task 11.17): when the stream starts, ends and is updated, the clear
 * on a jump, the buffer capacity, the order of the timestamps, the activity of a display, with a manual clock and a manual pump.
 */
public class VisualizerSessionTest {

    private static final int RATE = 48000;
    private static final String KEY = "group-1";

    private static final class ManualClock implements HubClock {
        long now = 10_000_000L;

        @Override
        public long nowMicros() {
            return now;
        }

        @Override
        public void sleepMicros(long micros) {
            now += micros;
        }
    }

    /** What went out, in order: "json:" + type, "bin:" + type, "action". */
    private static final class Recorder implements VisualizerSession.Out {
        final List<String> events = new ArrayList<>();
        final List<JSONObject> jsons = new ArrayList<>();
        final List<VisualizerMessages.Frame> frames = new ArrayList<>();
        final List<long[]> sizes = new ArrayList<>(); // (timestamp, message size)
        int spectrumBins = 0;

        @Override
        public void json(String message) throws IOException {
            try {
                Envelope e = Envelope.parse(message.getBytes("UTF-8"));
                events.add("json:" + e.type());
                jsons.add(e.payload());
                if ("stream/start".equals(e.type())) {
                    JSONObject v = e.payload().optJSONObject("visualizer");
                    JSONObject s = v == null ? null : v.optJSONObject("spectrum");
                    spectrumBins = s == null ? 0 : s.getInt("n_disp_bins");
                }
            } catch (Exception ex) {
                throw new IOException(ex);
            }
        }

        @Override
        public void binary(int type, byte[] body) throws IOException {
            try {
                events.add("bin:" + type);
                VisualizerMessages.Frame f = VisualizerMessages.decode(type, body, spectrumBins);
                assertNotNull("a frame the client can read: type " + type, f);
                frames.add(f);
                sizes.add(new long[]{f.timestampMicros, 1 + body.length});
            } catch (Exception ex) {
                throw new IOException(ex);
            }
        }

        int count(String event) {
            int n = 0;
            for (String e : events) {
                if (e.equals(event)) {
                    n++;
                }
            }
            return n;
        }

        List<Integer> types() {
            List<Integer> types = new ArrayList<>();
            for (VisualizerMessages.Frame f : frames) {
                types.add(f.type);
            }
            return types;
        }
    }

    private static final class Group implements VisualizerSession.GroupRef {
        String key = KEY;
        boolean playing = true;

        @Override
        public String key() {
            return key;
        }

        @Override
        public boolean playing() {
            return playing;
        }
    }

    /** A session of a display with a feed, a clock, a group and a log of the playback activity. */
    private static final class Rig {
        final ManualClock clock = new ManualClock();
        final Recorder out = new Recorder();
        final Group group = new Group();
        final VisualizerFeed feed = new VisualizerFeed();
        final boolean[] declared = {false};
        final List<Boolean> declarations = new ArrayList<>();
        final VisualizerSession session;
        long chunkMicros;
        long sample;

        Rig(long capacity, boolean display) {
            final Rig self = this;
            VisualizerSession.Out order = new VisualizerSession.Out() {
                @Override
                public void json(String message) throws IOException {
                    out.json(message);
                }

                @Override
                public void binary(int type, byte[] body) throws IOException {
                    out.binary(type, body);
                }
            };
            session = new VisualizerSession(order, clock, capacity, () -> group, () -> declared[0],
                    display ? on -> {
                        declarations.add(on);
                        out.events.add("declare:" + on);
                        self.declared[0] = on; // the connection sets its activity at once
                    } : null, false);
            feed.add(session);
            chunkMicros = clock.now + 600_000L; // the lead of the stream: the audio is heard 600 ms from now
        }

        VisualizerMessages.Request request(String types, int rateMax, String spectrum) throws Exception {
            String object = "{\"available\":true,\"visualizer\":{\"types\":" + types + ",\"rate_max\":" + rateMax
                    + (spectrum == null ? "" : ",\"spectrum\":" + spectrum) + "}}";
            return VisualizerMessages.parseState(new JSONObject(object));
        }

        void ask(String types, int rateMax, String spectrum) throws Exception {
            session.clientState(request(types, rateMax, spectrum), true);
        }

        /** Feeds {@code chunks} chunks of 20 ms of the signal through the feed, as the streamer does, and sends what waits. */
        void audio(java.util.function.DoubleUnaryOperator signal, int chunks) throws IOException {
            for (int c = 0; c < chunks; c++) {
                int frames = RATE / 50;
                byte[] pcm = new byte[frames * 4];
                for (int i = 0; i < frames; i++) {
                    int v = (int) Math.round(Math.max(-1.0, Math.min(1.0, signal.applyAsDouble(sample))) * 32767.0);
                    pcm[i * 4] = (byte) v;
                    pcm[i * 4 + 1] = (byte) (v >> 8);
                    pcm[i * 4 + 2] = (byte) v;
                    pcm[i * 4 + 3] = (byte) (v >> 8);
                    sample++;
                }
                feed.offer(KEY, RATE, chunkMicros, pcm, 0, pcm.length);
                chunkMicros += 20_000L;
            }
        }

        void send() throws IOException {
            session.pump();
        }
    }

    private static final java.util.function.DoubleUnaryOperator TONE = n -> 0.7 * Math.sin(2 * Math.PI * 1000.0 * n / RATE);
    private static final java.util.function.DoubleUnaryOperator SILENCE = n -> 0.0;

    private static Rig player() {
        Rig rig = new Rig(1 << 20, false);
        rig.declared[0] = true; // a player has the activity while the app plays to it
        return rig;
    }

    // ------------------------------------------------------------------ when the stream starts

    @Test
    public void nothingIsSentBeforeTheClientHasToldWhatItWants() throws Exception {
        Rig rig = player();
        rig.session.refresh();
        rig.audio(TONE, 10);
        rig.send();
        assertTrue(rig.out.events.isEmpty());
    }

    @Test
    public void theStreamStartsWithTheConfigurationTheServerMakesOfTheRequest() throws Exception {
        Rig rig = player();
        rig.ask("[\"peak\",\"beat\",\"loudness\",\"spectrum\"]", 30, "{\"n_disp_bins\":8,\"scale\":\"mel\",\"f_min\":40,\"f_max\":16000}");
        rig.send();
        assertEquals(Arrays.asList("json:stream/start"), rig.out.events);
        JSONObject v = rig.out.jsons.get(0).getJSONObject("visualizer");
        assertEquals("[\"loudness\",\"spectrum\",\"peak\"]", v.getJSONArray("types").toString()); // beat is not made, the order is the server's
        assertEquals("30 a second asked, a frame set every second chunk gives 25", 25, v.getInt("rate_max"));
        assertEquals(8, v.getJSONObject("spectrum").getInt("n_disp_bins"));
        assertFalse(v.has("tracks_downbeats"));
    }

    @Test
    public void theRateIsNeverAboveWhatTheClientAskedNorAboveFiftyASecond() throws Exception {
        for (int asked : new int[]{1, 2, 7, 10, 24, 25, 26, 49, 50, 51, 1000}) {
            VisualizerSession.Config config = VisualizerSession.deriveConfig(player().request("[\"loudness\"]", asked, null));
            assertTrue("asked " + asked + " got " + config.rate, config.rate <= asked && config.rate <= 50 && config.rate >= 1);
        }
        assertEquals(50, VisualizerSession.deriveConfig(player().request("[\"loudness\"]", 1000, null)).rate);
        assertEquals(25, VisualizerSession.deriveConfig(player().request("[\"loudness\"]", 49, null)).rate);
    }

    @Test
    public void aSpectrumWithMoreBinsThanTheServerMakesIsLeftOutOfTheTypes() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\",\"spectrum\"]", 25, "{\"n_disp_bins\":300,\"scale\":\"lin\",\"f_min\":0,\"f_max\":20000}");
        rig.send();
        JSONObject v = rig.out.jsons.get(0).getJSONObject("visualizer");
        assertEquals("[\"loudness\"]", v.getJSONArray("types").toString());
        assertFalse(v.has("spectrum"));
    }

    @Test
    public void aRequestForNothingTheServerMakesStartsNoStream() throws Exception {
        Rig rig = player();
        rig.ask("[\"beat\"]", 25, null);
        rig.ask("[]", 25, null);
        rig.ask("[\"spectrum\"]", 25, "{\"n_disp_bins\":300,\"scale\":\"lin\",\"f_min\":0,\"f_max\":20000}");
        rig.send();
        assertTrue(rig.out.events.isEmpty());
    }

    @Test
    public void noStreamStartsWhileTheClientIsUnavailableTheGroupDoesNotPlayOrThereIsNoActivity() throws Exception {
        Rig unavailable = player();
        unavailable.session.clientState(unavailable.request("[\"loudness\"]", 25, null), false);
        unavailable.send();
        assertTrue("not available", unavailable.out.events.isEmpty());

        Rig stopped = player();
        stopped.group.playing = false;
        stopped.ask("[\"loudness\"]", 25, null);
        stopped.send();
        assertTrue("the group does not play", stopped.out.events.isEmpty());

        Rig noActivity = player();
        noActivity.declared[0] = false;
        noActivity.ask("[\"loudness\"]", 25, null);
        noActivity.send();
        assertTrue("no playback activity: a player has it from the app, the session never declares it", noActivity.out.events.isEmpty());
        assertTrue(noActivity.declarations.isEmpty());
    }

    @Test
    public void theStreamStartsAsSoonAsTheLastConditionHolds() throws Exception {
        Rig rig = player();
        rig.group.playing = false;
        rig.ask("[\"loudness\"]", 25, null);
        rig.send();
        assertTrue(rig.out.events.isEmpty());
        rig.group.playing = true;
        rig.session.refresh();
        rig.send();
        assertEquals(Arrays.asList("json:stream/start"), rig.out.events);
    }

    // ------------------------------------------------------------------ the frames

    @Test
    public void theFramesFollowTheRateAndCarryTimestampsInTheFutureThatNeverGoBack() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\",\"f_peak\",\"spectrum\"]", 25, "{\"n_disp_bins\":8,\"scale\":\"lin\",\"f_min\":0,\"f_max\":8000}");
        rig.send();
        rig.audio(TONE, 20);
        rig.send();
        // 25 a second is every second chunk: ten sets of three types in 20 chunks
        int loudness = 0, fPeak = 0, spectrum = 0;
        long last = Long.MIN_VALUE;
        for (VisualizerMessages.Frame f : rig.out.frames) {
            assertTrue("the timestamps never go back", f.timestampMicros >= last);
            assertTrue("in the future of the clock: it is sent ahead", f.timestampMicros > rig.clock.now);
            last = f.timestampMicros;
            if (f.type == VisualizerMessages.TYPE_LOUDNESS) {
                loudness++;
            } else if (f.type == VisualizerMessages.TYPE_F_PEAK) {
                fPeak++;
            } else if (f.type == VisualizerMessages.TYPE_SPECTRUM) {
                spectrum++;
                assertEquals(8, f.bins.length);
            }
        }
        assertEquals(10, loudness);
        assertEquals(10, fPeak);
        assertEquals(10, spectrum);
        // the values are those of a tone of 1 kHz at 0.7: about -6 dB (a mean square of 0.245)
        VisualizerMessages.Frame lastLoudness = null;
        for (VisualizerMessages.Frame f : rig.out.frames) {
            if (f.type == VisualizerMessages.TYPE_LOUDNESS) {
                lastLoudness = f;
            }
        }
        assertEquals(-6.1, VisualizerAnalyzer.dbOfLevel(lastLoudness.value), 0.4);
    }

    @Test
    public void anOnsetIsToldWhenItHappensNotOnlyEveryPeriod() throws Exception {
        Rig rig = player();
        rig.ask("[\"peak\"]", 5, null); // a period of ten chunks for the periodic types, none requested
        rig.send();
        rig.audio(SILENCE, 30);
        rig.send();
        assertEquals("no onset in silence", 0, rig.out.count("bin:" + VisualizerMessages.TYPE_PEAK));
        rig.audio(TONE, 2);
        rig.send();
        assertEquals("the hit is told at once", 1, rig.out.count("bin:" + VisualizerMessages.TYPE_PEAK));
        assertTrue(rig.out.frames.get(rig.out.frames.size() - 1).value > 100);
    }

    @Test
    public void theTimestampsStayInOrderWithALongWindowOfTheLoudnessAndOnsets() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\",\"peak\"]", 2, null); // a window of 500 ms: its middle is far in the past of an onset that comes before the next set
        rig.send();
        for (int i = 0; i < 6; i++) {
            rig.audio(SILENCE, 12);
            rig.audio(TONE, 2);
        }
        rig.send();
        long last = Long.MIN_VALUE;
        for (VisualizerMessages.Frame f : rig.out.frames) {
            assertTrue("never before a frame that went out", f.timestampMicros >= last);
            last = f.timestampMicros;
        }
        assertTrue(rig.out.count("bin:" + VisualizerMessages.TYPE_PEAK) > 0);
        assertTrue(rig.out.count("bin:" + VisualizerMessages.TYPE_LOUDNESS) > 0);
    }

    @Test
    public void aFrameThatIsAlreadyPastIsNotSent() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.clock.now = rig.chunkMicros + 10_000_000L; // the clock is far ahead of the audio: everything is late
        rig.audio(TONE, 10);
        rig.send();
        assertEquals(0, rig.out.frames.size());
    }

    // ------------------------------------------------------------------ ending, clearing, updating

    @Test
    public void whenTheGroupPausesTheStreamEndsAndWhatWaitedIsNotSent() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.audio(TONE, 5);
        rig.group.playing = false;
        rig.session.refresh(); // before the frames were written
        rig.send();
        assertEquals(Arrays.asList("json:stream/start", "json:stream/end"), rig.out.events);
        assertEquals("the end names only the visualizer", "visualizer", rig.out.jsons.get(1).getJSONArray("roles").getString(0));
        assertFalse("no analysis for a group that nobody streams to", rig.session.streaming());
    }

    @Test
    public void whenTheGroupPlaysAgainANewStreamStarts() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.group.playing = false;
        rig.session.refresh();
        rig.group.playing = true;
        rig.session.refresh();
        rig.send();
        assertEquals(Arrays.asList("json:stream/start", "json:stream/end", "json:stream/start"), rig.out.events);
    }

    @Test
    public void aJumpOfTheTimelineIsAClearAndTheOldFramesAreDropped() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.audio(TONE, 5);
        rig.chunkMicros += 5_000_000L; // a skip: the timeline starts again somewhere else
        rig.audio(TONE, 5);
        rig.send();
        List<String> e = rig.out.events;
        assertEquals("json:stream/start", e.get(0));
        assertEquals("one clear for the jump", 1, rig.out.count("json:stream/clear"));
        int clear = e.indexOf("json:stream/clear");
        assertEquals("the frames of the old audio that waited are gone: the clear comes right after the start", 1, clear);
        assertEquals("visualizer", rig.out.jsons.get(1).getJSONArray("roles").getString(0));
        assertFalse("a clear without from_timestamp clears everything", rig.out.jsons.get(1).has("from_timestamp"));
        assertEquals("the frames of the new audio follow", 5, rig.out.count("bin:" + VisualizerMessages.TYPE_LOUDNESS));
    }

    @Test
    public void aChangeOfTheRequestUpdatesTheStreamInPlaceAndKeepsTheFrames() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.audio(TONE, 4);
        rig.ask("[\"loudness\",\"peak\"]", 25, null);
        rig.audio(TONE, 4);
        rig.send();
        assertEquals("two starts, the second one updates the running stream", 2, rig.out.count("json:stream/start"));
        assertEquals("no end and no clear", 0, rig.out.count("json:stream/end") + rig.out.count("json:stream/clear"));
        assertEquals(25, rig.out.jsons.get(1).getJSONObject("visualizer").getInt("rate_max"));
        assertEquals("the frames before the second start went out before it", "json:stream/start", rig.out.events.get(0));
        assertTrue(rig.out.events.indexOf("json:stream/start") < rig.out.events.indexOf("bin:16"));
    }

    @Test
    public void aSameRequestAgainChangesNothing() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.ask("[\"loudness\"]", 50, null);
        rig.session.refresh();
        rig.send();
        assertEquals(1, rig.out.count("json:stream/start"));
    }

    @Test
    public void aRequestForNothingEndsTheStream() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.ask("[]", 50, null);
        rig.send();
        assertEquals(Arrays.asList("json:stream/start", "json:stream/end"), rig.out.events);
    }

    @Test
    public void aClientThatTurnsUnavailableKeepsItsStreamButGetsNoUpdateOfIt() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.session.clientState(rig.request("[\"loudness\",\"peak\"]", 50, null), false);
        rig.send();
        assertEquals("the stream goes on, an update waits for the client to be available again", 1, rig.out.count("json:stream/start"));
        rig.session.clientState(null, true);
        rig.send();
        assertEquals(2, rig.out.count("json:stream/start"));
    }

    @Test
    public void whenTheClientMovesToAnotherGroupTheStreamIsClearedAndFollowsTheNewOne() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.group.key = "group-2";
        rig.session.refresh();
        rig.send();
        assertEquals(Arrays.asList("json:stream/start", "json:stream/clear"), rig.out.events);
        assertEquals("group-2", rig.session.frameKey());
    }

    @Test
    public void endNowWaitsUntilTheEndHasBeenSentSoThatItGoesOutBeforeTheActivityIsDropped() throws Exception {
        final Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        Thread sender = new Thread(() -> {
            try {
                Thread.sleep(80);
                rig.send();
            } catch (Exception ignored) {
                // the test fails by its assertions
            }
        });
        sender.start();
        rig.session.endNow(5000L);
        // when endNow returns the message has been written, not only taken from the queue
        assertEquals(Arrays.asList("json:stream/start", "json:stream/end"), new ArrayList<>(rig.out.events));
        sender.join();
        assertFalse(rig.session.streaming());
    }

    @Test
    public void endNowOfASessionThatDoesNotStreamReturnsAtOnce() throws Exception {
        Rig rig = player();
        long start = System.nanoTime();
        rig.session.endNow(5000L);
        assertTrue((System.nanoTime() - start) / 1_000_000L < 1000L);
        assertTrue(rig.out.events.isEmpty());
    }

    // ------------------------------------------------------------------ the buffer capacity and the queue

    @Test
    public void theBytesOfTheFramesThatAreNotDueNeverExceedTheCapacity() throws Exception {
        long capacity = 300; // a loudness frame has 11 bytes: at most 27 of them
        Rig rig = new Rig(capacity, false);
        rig.declared[0] = true;
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.audio(TONE, 100); // 100 frames of 11 bytes, all in the future
        rig.send();
        long bytes = 0;
        for (long[] size : rig.out.sizes) {
            bytes += size[1];
        }
        assertTrue("sent " + bytes + " of " + capacity, bytes <= capacity);
        assertTrue(rig.session.counts()[1] > 0);
        assertEquals(capacity / 11, rig.out.frames.size());
    }

    @Test
    public void theCapacityIsFreeAgainForTheFramesThatAreDue() throws Exception {
        long capacity = 110; // ten loudness frames
        Rig rig = new Rig(capacity, false);
        rig.declared[0] = true;
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.audio(TONE, 20);
        rig.send();
        assertEquals(10, rig.out.frames.size());
        rig.clock.now = rig.chunkMicros + 1_000_000L; // everything sent is due now
        rig.chunkMicros = rig.clock.now + 600_000L;
        rig.audio(TONE, 20);
        rig.send();
        assertEquals("the capacity was free again", 20, rig.out.frames.size());
    }

    @Test
    public void aClearOrAnEndResetsTheCountOfTheBufferedBytes() throws Exception {
        Rig rig = new Rig(110, false);
        rig.declared[0] = true;
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.audio(TONE, 20);
        rig.send();
        assertEquals(10, rig.out.frames.size());
        rig.chunkMicros += 5_000_000L; // a jump: a clear, and the client has dropped what it buffered
        rig.audio(TONE, 12);
        rig.send();
        assertTrue("room again after the clear", rig.out.frames.size() >= 20);
    }

    @Test
    public void moreFramesThanTheQueueHoldsAreDroppedWhenTheSenderIsSlow() throws Exception {
        Rig rig = player(); // a huge capacity
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.audio(TONE, 200); // not sent meanwhile
        rig.send();
        assertEquals(VisualizerSession.QUEUE_LIMIT, rig.out.frames.size());
    }

    // ------------------------------------------------------------------ the activity of a display

    @Test
    public void aDisplayDeclaresThePlaybackActivityBeforeItsStreamStartsAndDropsItAfterTheEnd() throws Exception {
        Rig rig = new Rig(1 << 20, true);
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        assertEquals("the activity is declared first", Arrays.asList("declare:true"), rig.out.events);
        rig.session.refresh(); // the next look (every 100 ms) finds the activity there and starts the stream
        rig.send();
        assertEquals("then the stream", Arrays.asList("declare:true", "json:stream/start"), rig.out.events);
        rig.session.refresh();
        rig.send();
        assertEquals("not declared twice", 1, rig.out.count("declare:true"));
        rig.group.playing = false;
        rig.session.refresh();
        rig.send();
        assertEquals("the stream ends before the activity is dropped, as the specification asks",
                Arrays.asList("declare:true", "json:stream/start", "json:stream/end", "declare:false"), rig.out.events);
    }

    @Test
    public void aDisplayThatWantsNothingDeclaresNothing() throws Exception {
        Rig rig = new Rig(1 << 20, true);
        rig.ask("[]", 50, null);
        rig.session.refresh();
        rig.send();
        assertTrue(rig.out.events.isEmpty());
    }

    @Test
    public void aDisplayDoesNotDeclareWhileItsGroupDoesNotPlay() throws Exception {
        Rig rig = new Rig(1 << 20, true);
        rig.group.playing = false;
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        assertTrue(rig.out.events.isEmpty());
    }

    // ------------------------------------------------------------------ the feed

    @Test
    public void theFeedAnalysesNothingWhileNoSessionStreamsAndDropsItsStateWhenTheyStop() throws Exception {
        Rig rig = player();
        rig.audio(TONE, 5);
        assertEquals(0, rig.feed.groupCount());
        rig.ask("[\"loudness\"]", 50, null);
        rig.audio(TONE, 3);
        assertEquals(1, rig.feed.groupCount());
        rig.group.playing = false;
        rig.session.refresh();
        rig.audio(TONE, 2);
        assertEquals(0, rig.feed.groupCount());
        assertFalse(rig.feed.wanted());
    }

    @Test
    public void aChunkOfAnotherGroupIsNotAnalysedForTheSession() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        byte[] pcm = new byte[(RATE / 50) * 4];
        rig.feed.offer("another-group", RATE, rig.chunkMicros, pcm, 0, pcm.length);
        rig.send();
        assertEquals(0, rig.out.frames.size());
        assertEquals(0, rig.feed.groupCount());
    }

    @Test
    public void twoSessionsOfOneGroupGetTheirOwnFramesFromOneAnalysis() throws Exception {
        Rig a = player();
        Rig b = new Rig(1 << 20, false);
        b.declared[0] = true;
        // b joins the feed of a
        a.feed.add(b.session);
        a.ask("[\"loudness\"]", 50, null);
        b.ask("[\"peak\",\"loudness\"]", 25, null);
        a.send();
        b.send();
        a.audio(SILENCE, 12);
        a.audio(TONE, 2);
        a.send();
        b.send();
        assertTrue(a.out.count("bin:16") >= 10);
        assertTrue("b has half the rate", b.out.count("bin:16") >= 5 && b.out.count("bin:16") < a.out.count("bin:16"));
        assertEquals("only b asked for onsets", 0, a.out.count("bin:20"));
        assertTrue(b.out.count("bin:20") > 0);
    }

    @Test
    public void aClosedSessionSendsNothingMore() throws Exception {
        Rig rig = player();
        rig.ask("[\"loudness\"]", 50, null);
        rig.send();
        rig.session.close();
        rig.audio(TONE, 5);
        rig.send();
        assertEquals(Arrays.asList("json:stream/start"), rig.out.events);
        assertNull(rig.session.frameKey());
    }

    /** The thread that writes the frames keeps up while the phone is busy (recording a video): it runs with the priority of audio, as the audio thread does. */
    @Test
    public void theSenderThreadRunsWithTheAudioPriority() throws Exception {
        final CountDownLatch raised = new CountDownLatch(1);
        final AtomicInteger priority = new AtomicInteger(Integer.MIN_VALUE);
        final AtomicReference<String> thread = new AtomicReference<>();
        VisualizerSession session = new VisualizerSession(new VisualizerSession.Out() {
            @Override
            public void json(String message) {
            }

            @Override
            public void binary(int type, byte[] body) {
            }
        }, new ManualClock(), 1 << 20, () -> null, () -> false, null, true, p -> {
            priority.set(p);
            thread.set(Thread.currentThread().getName());
            raised.countDown();
        });
        try {
            assertTrue("the priority is raised by the sender thread itself", raised.await(5, TimeUnit.SECONDS));
            assertEquals(android.os.Process.THREAD_PRIORITY_AUDIO, priority.get());
            assertEquals("sendspin-visualizer", thread.get());
        } finally {
            session.close();
        }
    }

    /** Tests pump by hand: no thread, so no priority is touched (the thread that calls the constructor must not be raised). */
    @Test
    public void withoutAThreadNoPriorityIsRaised() {
        final AtomicInteger calls = new AtomicInteger();
        VisualizerSession session = new VisualizerSession(new VisualizerSession.Out() {
            @Override
            public void json(String message) {
            }

            @Override
            public void binary(int type, byte[] body) {
            }
        }, new ManualClock(), 1 << 20, () -> null, () -> false, null, false, p -> calls.incrementAndGet());
        session.close();
        assertEquals(0, calls.get());
    }
}
