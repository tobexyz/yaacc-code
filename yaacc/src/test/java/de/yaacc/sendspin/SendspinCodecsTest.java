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

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** The codecs the phone as a player offers a server (PCM, FLAC, Opus, each on or off): the order is fixed, the server takes the first it can send. */
public class SendspinCodecsTest {

    @Test
    public void everythingOnOffersPcmFirstThenFlacThenOpus() {
        assertEquals(Arrays.asList("pcm", "flac", "opus"), SendspinCodecs.order(true, true, true));
    }

    @Test
    public void aCodecThatIsOffIsNotOffered() {
        assertEquals(Arrays.asList("flac", "opus"), SendspinCodecs.order(false, true, true));
        assertEquals(Arrays.asList("pcm", "opus"), SendspinCodecs.order(true, false, true));
        assertEquals(Arrays.asList("pcm", "flac"), SendspinCodecs.order(true, true, false));
    }

    @Test
    public void oneCodecAloneForcesIt() {
        assertEquals(Collections.singletonList("flac"), SendspinCodecs.order(false, true, false));
        assertEquals(Collections.singletonList("opus"), SendspinCodecs.order(false, false, true));
        assertEquals(Collections.singletonList("pcm"), SendspinCodecs.order(true, false, false));
    }

    @Test
    public void allOffIsPcmBecauseAPlayerThatOffersNothingCanNotBePlayedTo() {
        assertEquals(Collections.singletonList("pcm"), SendspinCodecs.order(false, false, false));
    }

    @Test
    public void theSettingsDefaultToEverythingOn() {
        assertEquals(Arrays.asList("pcm", "flac", "opus"), SendspinSettings.playerCodecs((key, def) -> def));
        assertEquals(Collections.singletonList("flac"), SendspinSettings.playerCodecs((key, def) ->
                SendspinSettings.KEY_PLAYER_FLAC.equals(key)));
    }
}
