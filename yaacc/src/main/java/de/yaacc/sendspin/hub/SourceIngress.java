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

import de.yaacc.multiroom.feed.PcmSink;
import de.yaacc.sendspin.session.ProtocolException;
import de.yaacc.sendspin.session.SourceMessages;

/**
 * The server side of one {@code source@v1} client: what the specification says a server does with a source, without the network. The server
 * asks for the audio ({@link #startSent}); the source announces its format ({@link #onStreamStart}) and sends chunks
 * ({@link #onChunk}); it ends ({@link #onStreamEnd}) or the server stops it ({@link #stopSent}), after which what is still in flight is
 * tolerated and dropped until the source ends. The audio is handed to the sink of the group as 16 bit stereo PCM at the group's rate. Only PCM
 * of 16 bit, mono or stereo, is taken (the {@code source@v1_support} of the hello says so). A violation the specification names (a stream
 * nobody asked for, audio without an open stream, a chunk longer than a source may send) is a {@link ProtocolException}: the connection is
 * closed. The sink may wait (it paces the audio); this is called from the thread of the connection.
 */
public final class SourceIngress {

    /** Where the audio goes: the group the server feeds. */
    public interface Target {
        /** Opens the feed (the group's streamer); the audio then goes in at {@link Output#sampleRate()}. @return null if there is nothing to feed */
        Output open();

        interface Output {
            /** The rate of the group (16 bit stereo). */
            int sampleRate();

            PcmSink sink();

            /** The source ended: nothing more comes. */
            void close();
        }
    }

    /** The codecs this ingress takes (what the server tells in its hello). */
    public static final java.util.List<String> CODECS = java.util.Collections.singletonList("pcm");
    /** Twice what the specification allows a source to send in one chunk: a bit of slack, then it is an error. */
    private static final long MAX_CHUNK_MILLIS = 2L * SourceMessages.MAX_CHUNK_MILLIS;

    /** More starts than this are never waiting for an answer: the server alternates start and stop, so a few are the most that can cross. */
    private static final int MAX_PENDING_STARTS = 4;

    private final Target target;
    /**
     * The starts of the server that the source has not answered with its {@code client-stream/start} yet. The server alternates start and
     * stop, and a source answers each start with one stream and each stop with one end, in order: so the n-th stream of the source answers the
     * n-th start, however late it arrives. A server that stops and starts again faster than the answers come back has more than one pending.
     */
    private int pendingStarts;
    private boolean stopped;
    private boolean open;
    /** A stream the source opened while the server's stop was on its way: nothing is opened, its audio is dropped until it ends. */
    private boolean late;
    private Target.Output output;
    private PcmResampler resampler;
    private int channels;
    private int sourceRate;

    public SourceIngress(Target target) {
        this.target = target;
    }

    /** The server sent {@code start}: one opening of a stream is authorised. */
    public synchronized void startSent() {
        pendingStarts = Math.min(pendingStarts + 1, MAX_PENDING_STARTS);
        stopped = false;
    }

    /** The server sent {@code stop}: no new stream, and what is in flight is dropped until the source ends its stream. */
    public synchronized void stopSent() {
        stopped = true; // the starts that are still unanswered stay counted: their answers are on the way and are tolerated
    }

    public synchronized boolean isOpen() {
        return open;
    }

    /** @throws ProtocolException a stream nobody asked for, a codec or a format that is not taken */
    public synchronized void onStreamStart(SourceMessages.StreamStart start) throws ProtocolException {
        if (!open) {
            if (stopped) {
                if (pendingStarts > 0) {
                    pendingStarts--; // it answers a start that the server has stopped since
                }
                late = true; // the start of the source crossed the stop of the server: tolerated, as everything in flight after a stop
                return;
            }
            if (pendingStarts == 0) {
                throw new ProtocolException("client-stream/start without a start of the server");
            }
        }
        if (!"pcm".equals(start.codec) || start.bitDepth != 16 || (start.channels != 1 && start.channels != 2)) {
            throw new ProtocolException("source format not taken");
        }
        if (!open) {
            output = target.open();
            if (output == null) {
                throw new ProtocolException("no group to feed");
            }
            open = true;
            pendingStarts--; // a start authorises one opening
        }
        channels = start.channels;
        sourceRate = start.sampleRate;
        resampler = new PcmResampler(start.sampleRate, output.sampleRate());
    }

    /**
     * @return false if the sink failed (the feed can not go on); true otherwise, also when the audio was dropped (after a stop)
     * @throws ProtocolException audio without an open stream, or a chunk much longer than the limit of the specification
     */
    public synchronized boolean onChunk(SourceMessages.Chunk chunk) throws ProtocolException {
        if (!open) {
            if (late) {
                return true;
            }
            throw new ProtocolException("source audio without an open stream");
        }
        int frameBytes = channels * 2;
        long frames = chunk.audio.length / frameBytes;
        if (frames * 1000L / sourceRate > MAX_CHUNK_MILLIS) {
            throw new ProtocolException("source chunk too long");
        }
        if (stopped || frames == 0) {
            return true; // in flight after a stop: tolerated, not played
        }
        byte[] stereo = channels == 2 ? chunk.audio : monoToStereo(chunk.audio, (int) frames);
        int length = (int) frames * 4;
        byte[] converted = resampler.process(stereo, 0, length);
        return converted.length == 0 || output.sink().write(converted, 0, converted.length);
    }

    /** {@code client-stream/end} of the source: the feed is closed; another stream needs another start. */
    public synchronized void onStreamEnd() {
        if (open) {
            close(); // the end of an open stream: a start that the server sent meanwhile stays pending
        } else if (late) {
            late = false; // the end of a stream that crossed the stop: not a decline of the start that the server sent since
        } else if (pendingStarts > 0) {
            pendingStarts--; // an end with no open stream declines a pending start (specification)
        }
    }

    /** The connection ends: an open stream is closed (once). */
    public synchronized void close() {
        if (open) {
            open = false;
            Target.Output closing = output;
            output = null;
            if (closing != null) {
                closing.close();
            }
        }
    }

    private static byte[] monoToStereo(byte[] mono, int frames) {
        byte[] stereo = new byte[frames * 4];
        for (int i = 0; i < frames; i++) {
            stereo[4 * i] = mono[2 * i];
            stereo[4 * i + 1] = mono[2 * i + 1];
            stereo[4 * i + 2] = mono[2 * i];
            stereo[4 * i + 3] = mono[2 * i + 1];
        }
        return stereo;
    }
}
