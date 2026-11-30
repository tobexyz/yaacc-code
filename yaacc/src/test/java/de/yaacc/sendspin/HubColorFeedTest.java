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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.yaacc.sendspin.control.ColorAnalyzer;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** The colours of the music per group: analysed only while someone wants them, fresh only while the music goes on. */
public class HubColorFeedTest {

    private static final int RATE = 48000;

    private static byte[] tone(double hz, int chunks, int fromChunk) {
        int frames = RATE / 50 * chunks;
        byte[] out = new byte[frames * 4];
        for (int i = 0; i < frames; i++) {
            short v = (short) (20000 * Math.sin(2 * Math.PI * hz * (i + fromChunk * RATE / 50) / RATE));
            out[4 * i] = (byte) v;
            out[4 * i + 1] = (byte) (v >> 8);
            out[4 * i + 2] = out[4 * i];
            out[4 * i + 3] = out[4 * i + 1];
        }
        return out;
    }

    private final AtomicBoolean wanted = new AtomicBoolean(true);
    private final AtomicLong nowMillis = new AtomicLong(1_000L);
    /** The server clock: the chunks of the tests are stamped from 10 s on, as if heard that much later. */
    private final AtomicLong serverMicros = new AtomicLong(10_000_000L);
    private final HubColorFeed feed = new HubColorFeed(wanted::get, nowMillis::get, serverMicros::get);

    private void play(String group, double hz, int chunks) {
        for (int i = 0; i < chunks; i++) {
            byte[] pcm = tone(hz, 1, i);
            feed.offer(group, RATE, 10_000_000L + i * 20_000L, pcm, 0, pcm.length);
        }
        serverMicros.set(10_000_000L + chunks * 20_000L);
    }

    @Test
    public void whileSomeoneWantsColoursAGroupGetsThem() {
        play("leader", 440, 60);

        ColorAnalyzer.Frame frame = feed.latest("leader");
        assertNotNull(frame);
        assertTrue(frame.timestampMicros >= 10_000_000L);
    }

    @Test
    public void aColourIsHandedOutOnlyShortBeforeItTakesEffect() {
        // the chunks are heard 1.25 s after they are made: the colours made from them are told to a client only just before that time,
        // so that a client that keeps one scheduled colour does not wipe out the ones that wait
        serverMicros.set(0L);
        for (int i = 0; i < 100; i++) {
            byte[] pcm = tone(440, 1, i);
            feed.offer("leader", RATE, 1_250_000L + i * 20_000L, pcm, 0, pcm.length);
        }
        assertNull("nothing is near its time yet", feed.latest("leader"));

        serverMicros.set(1_250_000L + 500_000L);
        ColorAnalyzer.Frame near = feed.latest("leader");

        assertNotNull(near);
        assertTrue("not further ahead than the look-ahead: " + near.timestampMicros, near.timestampMicros <= 1_750_000L + 250_000L);
        assertTrue("the newest one that is near", near.timestampMicros > 1_750_000L - 300_000L);
    }

    @Test
    public void nothingIsAnalysedWhenNobodyWantsColours() {
        wanted.set(false);

        play("leader", 440, 60);

        assertNull(feed.latest("leader"));
    }

    @Test
    public void everyGroupHasItsOwnColours() {
        play("a", 60, 60);
        play("b", 6000, 60);

        assertNotNull(feed.latest("a"));
        assertNotNull(feed.latest("b"));
        assertFalse("different music, different colours", java.util.Arrays.equals(feed.latest("a").primary, feed.latest("b").primary));
        assertNull(feed.latest("c"));
    }

    @Test
    public void theColoursGoStaleWhenTheMusicStops() {
        play("leader", 440, 60);
        assertNotNull(feed.latest("leader"));

        nowMillis.addAndGet(2_000L);

        assertNull("a paused or stopped group has no colours", feed.latest("leader"));
    }

    @Test
    public void aGroupThatEndsIsForgotten() {
        play("leader", 440, 60);

        feed.forget("leader");

        assertNull(feed.latest("leader"));
    }

    @Test
    public void aChangeOfRateStartsTheAnalysisAnew() {
        play("leader", 440, 60);
        byte[] pcm = new byte[441 * 4];
        for (int i = 0; i < 100; i++) {
            feed.offer("leader", 22050, 20_000_000L + i * 20_000L, pcm, 0, pcm.length);
        }
        serverMicros.set(20_000_000L + 100 * 20_000L);

        assertNotNull(feed.latest("leader"));
        assertEquals(1, feed.groups());
    }

    @Test
    public void aBrokenChunkNeverThrows() {
        feed.offer("leader", RATE, 0, new byte[3], 0, 3);
        feed.offer("leader", RATE, 0, new byte[10], 8, 100);
        feed.offer(null, RATE, 0, new byte[10], 0, 10);
        feed.offer("leader", 0, 0, new byte[10], 0, 10);
    }
}
