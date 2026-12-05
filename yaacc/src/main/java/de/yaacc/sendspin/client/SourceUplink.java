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

import de.yaacc.sendspin.session.SourceMessages;

import java.io.IOException;
import java.util.function.LongSupplier;

/**
 * The client side of the {@code source@v1} role without the network (issue #325): the phone has audio to offer ({@link #setSignal}), the
 * server asks for it ({@link #onServerCommand}), then the audio of the phone's player is sent in chunks of at most 150 ms that carry the
 * server's clock ({@link #write}). The audio is 16 bit stereo PCM at the rate given. Audio that arrives while the server has not asked
 * for it is dropped. A write may wait for the line (it paces the player that produces the audio).
 */
public final class SourceUplink {

    /** Where the messages go: the secure channel of the session. */
    public interface Wire {
        void json(String message) throws IOException;

        /** A binary message of the source role (id {@link SourceMessages#CHUNK_ID}). */
        void chunk(byte[] body) throws IOException;
    }

    private static final long RESYNC_MICROS = 100_000L;

    private final int sampleRate;
    private final LongSupplier serverMicros;
    private Wire wire;
    private boolean signal;
    private boolean streaming;
    private long nextMicros;
    private boolean timed;

    public SourceUplink(int sampleRate, LongSupplier serverMicros) {
        this.sampleRate = sampleRate;
        this.serverMicros = serverMicros;
    }

    /** The role is active on this connection (the session tells the state, see {@link #signalName()}). */
    public synchronized void attach(Wire wire) {
        this.wire = wire;
        this.streaming = false;
        this.timed = false;
    }

    /** {@code present} or {@code absent}: the signal for the {@code client/state}. */
    public synchronized String signalName() {
        return signal ? "present" : "absent";
    }

    /** The connection is gone or the role is not active any more: nothing is sent; the audio is dropped. */
    public synchronized void detach() {
        wire = null;
        streaming = false;
    }

    /** Whether the phone has audio to offer now (its player plays). Told to the server when it changes. */
    public synchronized void setSignal(boolean present) {
        if (signal == present) {
            return;
        }
        signal = present;
        if (wire != null) {
            try {
                wire.json(SourceMessages.clientState(true, present ? "present" : "absent"));
            } catch (IOException e) {
                wire = null; // the connection's own thread ends the session
                streaming = false;
            }
        }
    }

    public synchronized boolean hasSignal() {
        return signal;
    }

    public synchronized boolean isStreaming() {
        return streaming;
    }

    /** A {@code server/command} of the source role: {@code start} opens the stream, {@code stop} ends it. */
    public synchronized void onServerCommand(String command) {
        if (wire == null) {
            return;
        }
        try {
            if ("start".equals(command) && !streaming) {
                wire.json(SourceMessages.clientStreamStart("pcm", 2, sampleRate, 16, null));
                streaming = true;
                timed = false;
            } else if ("stop".equals(command) && streaming) {
                streaming = false;
                wire.json(SourceMessages.clientStreamEnd());
            }
        } catch (IOException e) {
            wire = null;
            streaming = false;
        }
    }

    /**
     * Audio of the player (16 bit stereo at the rate of this uplink). @return false if the line failed (the stream ended); true otherwise,
     * also when the audio was dropped because the server has not asked for it
     */
    public synchronized boolean write(byte[] data, int offset, int length) {
        if (!streaming || wire == null) {
            return true;
        }
        int maxFrames = (int) ((long) sampleRate * SourceMessages.MAX_CHUNK_MILLIS / 1000L);
        int frames = length / 4;
        int done = 0;
        long now = serverMicros.getAsLong();
        if (!timed || Math.abs(now - nextMicros) > RESYNC_MICROS) {
            nextMicros = now; // the first audio, or the audio stood still (or ran ahead): the clock decides again
            timed = true;
        }
        try {
            while (done < frames) {
                int n = Math.min(maxFrames, frames - done);
                wire.chunk(SourceMessages.chunk(nextMicros, data, offset + done * 4, n * 4));
                nextMicros += n * 1_000_000L / sampleRate;
                done += n;
            }
            return true;
        } catch (IOException e) {
            streaming = false;
            wire = null;
            return false;
        }
    }
}
