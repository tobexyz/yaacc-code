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
package de.yaacc.multiroom.server;

import android.media.MediaCodec;
import android.media.MediaCodecList;
import android.media.MediaFormat;

import androidx.annotation.RequiresApi;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Opus through the platform's {@code audio/opus} encoder ({@link MediaCodec}, synchronous mode, API 29 and newer, no new
 * dependency). One call takes one chunk of 20 ms and gives the first packet the encoder has ready; the packet of the first call
 * may come later (the encoder has a look-ahead), which shifts the packets by one chunk at most and is no problem: the stamp of a
 * chunk is the production time, and a missing packet is a hole that the clients fill. Thin glue, not unit tested.
 *
 * <p><b>Guesses that need a device:</b> that the first output buffer is the configuration (flagged as such) and is skipped, that
 * one input buffer of 20 ms gives one packet of 20 ms, and that 128 kbit/s stereo is what the encoder accepts.
 */
@RequiresApi(29)
final class MediaCodecOpusEncoder implements OpusPacketEncoder {

    private static final String MIME = "audio/opus";
    private static final int BIT_RATE = 128_000;
    private static final long INPUT_TIMEOUT_US = 20_000L;
    private static final long OUTPUT_TIMEOUT_US = 20_000L;
    private static final long CHUNK_US = 20_000L;
    private static final int MAX_OUTPUT_BUFFERS = 8;

    private MediaCodec codec;
    private long presentationUs;

    /** The factory for {@link SnapcastServer#setOpusEncoderFactory}: it checks that the device has an Opus encoder. */
    static OpusEncoderFactory factory() {
        return MediaCodecOpusEncoder::open;
    }

    private static OpusPacketEncoder open() throws IOException {
        MediaFormat format = MediaFormat.createAudioFormat(MIME, 48000, 2);
        format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE);
        String name = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format);
        if (name == null) {
            throw new IOException("no opus encoder on this device");
        }
        MediaCodecOpusEncoder encoder = new MediaCodecOpusEncoder();
        try {
            encoder.codec = MediaCodec.createByCodecName(name);
            encoder.codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.codec.start();
        } catch (IOException | RuntimeException e) {
            encoder.close();
            throw new IOException("the opus encoder could not be started");
        }
        return encoder;
    }

    @Override
    public synchronized byte[] encode(byte[] pcm) {
        if (codec == null) {
            return null;
        }
        try {
            int index = codec.dequeueInputBuffer(INPUT_TIMEOUT_US);
            if (index >= 0) {
                ByteBuffer input = codec.getInputBuffer(index);
                if (input == null || input.capacity() < pcm.length) {
                    codec.queueInputBuffer(index, 0, 0, presentationUs, 0);
                } else {
                    input.clear();
                    input.put(pcm);
                    codec.queueInputBuffer(index, 0, pcm.length, presentationUs, 0);
                }
                presentationUs += CHUNK_US;
            }
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (int i = 0; i < MAX_OUTPUT_BUFFERS; i++) {
                int out = codec.dequeueOutputBuffer(info, OUTPUT_TIMEOUT_US);
                if (out == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    return null;
                }
                if (out < 0) {
                    continue; // a changed format or buffers: look again
                }
                try {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0 || info.size <= 0) {
                        continue;
                    }
                    ByteBuffer buffer = codec.getOutputBuffer(out);
                    if (buffer == null) {
                        continue;
                    }
                    byte[] packet = new byte[info.size];
                    buffer.position(info.offset);
                    buffer.get(packet);
                    return packet;
                } finally {
                    codec.releaseOutputBuffer(out, false);
                }
            }
            return null;
        } catch (IllegalStateException failed) { // MediaCodec.CodecException is one
            return null;
        }
    }

    @Override
    public synchronized void close() {
        MediaCodec old = codec;
        codec = null;
        if (old != null) {
            try {
                old.stop();
            } catch (RuntimeException ignored) {
                // released next
            }
            try {
                old.release();
            } catch (RuntimeException ignored) {
                // nothing more to do
            }
        }
    }
}
