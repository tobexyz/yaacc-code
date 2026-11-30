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
package de.yaacc.sendspin.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import de.yaacc.multiroom.protocol.Codec;
import de.yaacc.multiroom.protocol.CodecHeaderMessage;
import de.yaacc.multiroom.protocol.ServerSettingsMessage;
import de.yaacc.multiroom.protocol.WireChunkMessage;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** An Opus stream in the audio engine of the player: the engine's header is made from the negotiated format (the stream has none). */
public class SendspinAudioEngineOpusTest {

    private final List<CodecHeaderMessage> headers = new ArrayList<>();
    private final List<WireChunkMessage> chunks = new ArrayList<>();
    private final SendspinAudioEngine engine = new SendspinAudioEngine(new SendspinAudioEngine.Target() {
        @Override
        public void onServerSettings(ServerSettingsMessage settings) {
        }

        @Override
        public void onCodecHeader(CodecHeaderMessage header) {
            headers.add(header);
        }

        @Override
        public void onChunk(WireChunkMessage chunk) {
            chunks.add(chunk);
        }

        @Override
        public void flush() {
        }

        @Override
        public void setManualLatencyMs(int milliseconds) {
        }
    });

    @Test
    public void anOpusStreamGivesTheEngineAnOpusHeaderOfTheNegotiatedFormat() {
        engine.start("opus", 48000, 2, 0, null);

        assertEquals(1, headers.size());
        assertEquals(Codec.OPUS, headers.get(0).getCodec());
        assertEquals(48000, headers.get(0).getSampleRate());
        assertEquals(2, headers.get(0).getChannels());
    }

    @Test
    public void theChunksAreHandedOverAsTheyAre() {
        engine.start("opus", 48000, 2, 0, null);

        engine.chunk(1_500_000L, new byte[]{1, 2, 3});

        assertEquals(1, chunks.size());
        assertEquals(3, chunks.get(0).getPayloadLength());
    }

    @Test
    public void aFormatThePlatformDecoderDoesNotTakeIsRefused() {
        try {
            engine.start("opus", 44100, 2, 0, null);
            fail();
        } catch (IllegalArgumentException expected) {
            // the session ends the stream with a protocol error
        }
    }
}
