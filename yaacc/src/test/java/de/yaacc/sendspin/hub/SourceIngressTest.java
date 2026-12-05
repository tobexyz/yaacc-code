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
import static org.junit.Assert.fail;

import de.yaacc.multiroom.feed.PcmSink;
import de.yaacc.sendspin.session.ProtocolException;
import de.yaacc.sendspin.session.SourceMessages;

import org.junit.Test;

import java.io.ByteArrayOutputStream;

/**
 * What the server does with a source (server side of {@code source@v1}): it takes audio only after it asked for it, in the format the
 * source announced, and hands 16 bit stereo PCM at the rate of its own group to the sink. What the specification calls a protocol error
 * (a stream nobody asked for, audio without an open stream, a chunk that is too long) is a {@link ProtocolException}.
 */
public class SourceIngressTest {

    private static final class Recorder implements SourceIngress.Target, PcmSink {
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        int opened;
        int closed;
        int discarded;
        int rate = 48000;
        boolean failWrites;

        @Override
        public Output open() {
            opened++;
            return new Output() {
                @Override
                public int sampleRate() {
                    return rate;
                }

                @Override
                public PcmSink sink() {
                    return Recorder.this;
                }

                @Override
                public void close() {
                    closed++;
                }
            };
        }

        @Override
        public boolean write(byte[] data, int offset, int length) {
            if (failWrites) {
                return false;
            }
            written.write(data, offset, length);
            return true;
        }

        @Override
        public void discard() {
            discarded++;
        }
    }

    private final Recorder recorder = new Recorder();
    private final SourceIngress ingress = new SourceIngress(recorder);

    private static SourceMessages.StreamStart start(String codec, int channels, int rate, int bits) throws Exception {
        return SourceMessages.parseClientStreamStart(new org.json.JSONObject(
                new org.json.JSONObject().put("source", new org.json.JSONObject().put("codec", codec).put("channels", channels)
                        .put("sample_rate", rate).put("bit_depth", bits)).toString()));
    }

    private static SourceMessages.Chunk chunk(int frames, int channels) throws Exception {
        return SourceMessages.parseChunk(SourceMessages.chunk(1L, new byte[frames * channels * 2], 0, frames * channels * 2));
    }

    @Test
    public void aStartAndItsAudioThatCrossTheStopOfTheServerAreToleratedAndDropped() throws Exception {
        ingress.startSent();
        ingress.stopSent(); // the server changed its mind while the start of the source was on its way
        ingress.onStreamStart(start("pcm", 2, 48000, 16)); // not a violation: nothing is opened
        assertEquals(0, recorder.opened);
        assertTrue(ingress.onChunk(chunk(480, 2))); // in flight: dropped
        assertEquals(0, recorder.written.size());
        ingress.onStreamEnd();
        try {
            ingress.onChunk(chunk(480, 2)); // after the end it is a violation again
            fail("audio without a stream");
        } catch (ProtocolException expected) {
            // closed
        }
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        assertEquals("a later start opens the feed", 1, recorder.opened);
    }

    @Test
    public void theEndOfTheOldStreamThatCrossesANewStartDoesNotCancelTheNewStart() throws Exception {
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        ingress.stopSent();
        ingress.startSent(); // the operator held the source back and took it again at once
        ingress.onStreamEnd(); // the end of the old stream, sent before the source saw the new start
        assertEquals(1, recorder.closed);
        ingress.onStreamStart(start("pcm", 2, 48000, 16)); // the answer to the new start
        assertEquals("the new start was authorised", 2, recorder.opened);
    }

    @Test
    public void theEndOfAStreamThatCrossedTheStopIsNotADeclineOfTheNextStart() throws Exception {
        ingress.startSent();
        ingress.stopSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16)); // crossed the stop: tolerated, nothing opened
        ingress.startSent(); // the operator took the source again
        ingress.onStreamEnd(); // the end of that crossed stream
        ingress.onStreamStart(start("pcm", 2, 48000, 16)); // the answer to the new start
        assertEquals(1, recorder.opened);
    }

    /**
     * The operator pauses and plays again faster than the answers of the source come back (found as a rare failure of the end to end test
     * under load): start, stop and start are sent, and the source answers with a stream, an end and a stream, in this order.
     */
    @Test
    public void aStopAndANewStartSentBeforeTheAnswersOfTheSourceAreAnsweredInOrder() throws Exception {
        ingress.startSent();
        ingress.stopSent();
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16)); // the answer to the first start
        ingress.onStreamEnd(); // the answer to the stop
        ingress.onStreamStart(start("pcm", 2, 48000, 16)); // the answer to the second start: not "a stream nobody asked for"
        assertEquals(2, recorder.opened);
        assertEquals(1, recorder.closed);
        assertTrue(ingress.onChunk(chunk(480, 2)));
        assertTrue("the audio of the second stream is played", recorder.written.size() > 0);
    }

    @Test
    public void aStartAndTwoStopsAndStartsThatAllCrossAreToleratedAndNothingIsOpened() throws Exception {
        ingress.startSent();
        ingress.stopSent();
        ingress.startSent();
        ingress.stopSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        ingress.onStreamEnd();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        ingress.onStreamEnd();
        assertEquals(0, recorder.opened);
        ingress.startSent(); // the operator takes the source again after all the answers came
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        assertEquals("a later start opens the feed", 1, recorder.opened);
    }

    @Test
    public void anEndWhileNoStreamIsOpenDeclinesTheStart() throws Exception {
        ingress.startSent();
        ingress.onStreamEnd(); // the specification: an end with no open stream declines the pending start
        try {
            ingress.onStreamStart(start("pcm", 2, 48000, 16));
            fail("the start was declined");
        } catch (ProtocolException expected) {
            // a stream nobody asked for
        }
    }

    @Test
    public void aStreamNobodyAskedForIsAProtocolError() throws Exception {
        try {
            ingress.onStreamStart(start("pcm", 2, 48000, 16));
            fail("no start was sent");
        } catch (ProtocolException expected) {
            assertEquals(0, recorder.opened);
        }
    }

    @Test
    public void afterTheStartTheStreamIsOpenedAndItsAudioReachesTheSink() throws Exception {
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        assertEquals(1, recorder.opened);
        assertTrue(ingress.onChunk(chunk(960, 2)));
        assertEquals(960 * 4, recorder.written.size());
    }

    @Test
    public void monoIsMadeStereoAndTheRateIsTheOneOfTheGroup() throws Exception {
        recorder.rate = 44100;
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 1, 48000, 16));
        ingress.onChunk(chunk(4800, 1));
        ingress.onChunk(chunk(4800, 1));
        assertEquals("9600 frames at 48000 Hz are 8820 frames at 44100 Hz, in stereo", 8820.0, recorder.written.size() / 4.0, 6.0);
    }

    @Test
    public void audioWithoutAnOpenStreamIsAProtocolError() throws Exception {
        ingress.startSent();
        try {
            ingress.onChunk(chunk(960, 2));
            fail("no stream is open");
        } catch (ProtocolException expected) {
            // fine
        }
    }

    @Test
    public void aSecondStartOfTheStreamReplacesTheFormatInPlace() throws Exception {
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        ingress.onStreamStart(start("pcm", 2, 44100, 16));
        assertEquals("the stream stays open", 1, recorder.opened);
        assertEquals(0, recorder.closed);
        assertTrue(ingress.onChunk(chunk(441, 2)));
    }

    @Test
    public void theEndClosesTheSinkAndAnotherStreamNeedsANewStart() throws Exception {
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        ingress.onStreamEnd();
        assertEquals(1, recorder.closed);
        try {
            ingress.onStreamStart(start("pcm", 2, 48000, 16));
            fail("the start was used up");
        } catch (ProtocolException expected) {
            // fine
        }
    }

    @Test
    public void afterAStopWhatIsInFlightIsDroppedUntilTheEnd() throws Exception {
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        ingress.onChunk(chunk(960, 2));
        ingress.stopSent();
        int before = recorder.written.size();
        assertTrue("tolerated", ingress.onChunk(chunk(960, 2)));
        assertEquals("but not played", before, recorder.written.size());
        ingress.onStreamEnd();
        assertEquals(1, recorder.closed);
    }

    @Test
    public void aCodecTheServerDoesNotTakeIsAProtocolError() throws Exception {
        ingress.startSent();
        for (String codec : new String[]{"flac", "opus"}) {
            try {
                ingress.onStreamStart(start(codec, 2, 48000, 16));
                fail(codec + " is not offered");
            } catch (ProtocolException expected) {
                // fine
            }
        }
        try {
            ingress.onStreamStart(start("pcm", 2, 48000, 24));
            fail("only 16 bit");
        } catch (ProtocolException expected) {
            // fine
        }
    }

    @Test
    public void aChunkMuchLongerThanTheSpecificationAllowsIsAProtocolError() throws Exception {
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        try {
            ingress.onChunk(chunk(48000, 2)); // a second
            fail("limit is 150 ms");
        } catch (ProtocolException expected) {
            // fine
        }
    }

    @Test
    public void aSinkThatFailsEndsTheFeed() throws Exception {
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        recorder.failWrites = true;
        assertFalse(ingress.onChunk(chunk(960, 2)));
    }

    @Test
    public void closingEndsAnOpenStream() throws Exception {
        ingress.startSent();
        ingress.onStreamStart(start("pcm", 2, 48000, 16));
        ingress.close();
        assertEquals(1, recorder.closed);
        ingress.close();
        assertEquals("once", 1, recorder.closed);
    }
}
