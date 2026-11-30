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
package de.yaacc.multiroom.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * An Opus stream in the engine: the chunks are compressed, so the engine places the decoded frames by counting them (an Opus
 * packet has no frame header with a position, and the FLAC guard must not look for one); the rest is the engine of every codec.
 */
public class SnapcastClientEngineOpusTest {

    @Test
    public void anOpusStreamIsPlayedInTimeAndPlacedByCounting() {
        EngineRig rig = EngineRig.opus48();
        rig.connect();

        rig.run(8000);

        EngineStatus s = rig.engine.status();
        ClientFixtures.Trace trace = rig.trace();
        assertTrue("audio was written", trace.size() > 100);
        assertEquals("no frame header is looked for", 2, s.flacPositionSource);
        assertEquals("the flac guard is off", 2, s.flacGuardState);
        assertEquals(0, s.flacPositionRefusals);
        assertEquals(0, s.decodeFailures);
        long last = trace.size() - 1;
        long drift = rig.sink.presentationTimeOf(trace.sinkFrame((int) last)) - rig.targetOf(trace.mediaFrame((int) last));
        assertTrue("the last frame is " + drift + " us from its time", Math.abs(drift) <= 1500);
    }

    @Test
    public void aLostOpusChunkIsFoundAndTheStreamStaysInTime() {
        EngineRig rig = EngineRig.opus48();
        rig.connect();
        rig.lose(300);

        rig.run(12_000);
        rig.sending = false;
        rig.run(5000);

        assertEquals(1, rig.engine.status().streamHolesRecovered);
        ClientFixtures.Trace trace = rig.trace();
        int last = trace.size() - 1;
        long drift = rig.sink.presentationTimeOf(trace.sinkFrame(last)) - rig.targetOf(trace.mediaFrame(last));
        assertTrue("the last frame is " + drift + " us from its time", Math.abs(drift) <= 1500);
    }
}
