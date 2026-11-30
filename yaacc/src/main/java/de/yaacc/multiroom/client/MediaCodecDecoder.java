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

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaCodecList;
import android.media.MediaFormat;

import java.io.IOException;
import java.nio.ByteBuffer;

import de.yaacc.multiroom.protocol.CodecHeaderMessage;
import de.yaacc.multiroom.protocol.OpusHeader;

/**
 * FLAC, Opus and Vorbis through the platform's decoders ({@link MediaCodec}, synchronous mode, no new dependency). The
 * codec-specific data of FLAC is the header of the stream as the server sent it ("fLaC" and the STREAMINFO block, optionally
 * more metadata blocks), which is what the platform documents for this codec. Opus: the OpusHead, the pre-skip and the
 * seek pre-roll (three buffers, as the platform documents); Vorbis: the identification and the setup header. For Vorbis one
 * call takes one packet of audio ({@link OggFrameDecoder} cuts the Ogg pages), for the other codecs one chunk. Every call is bounded by short timeouts
 * so the engine thread can not wait for ever; the number of bytes taken out per chunk is limited from the validated
 * rate and channels (not from the FLAC block sizes). Thin glue, not unit tested.
 *
 * <p><b>Guesses that need a device:</b> that a chunk of the server holds whole FLAC frames (the encoder's write callback
 * delivers whole frames), that the decoder gives 16 bit PCM (a float output is converted; anything else is refused), that
 * it does not hold samples back for long, and that a decoder made from the header works the same on every device.
 */
final class MediaCodecDecoder implements FrameDecoder {

    private static final String MIME_FLAC = "audio/flac";
    private static final String MIME_OPUS = "audio/opus";
    private static final String MIME_VORBIS = "audio/vorbis";
    /** The seek pre-roll that the platform documents for Opus: 80 ms. */
    private static final long OPUS_PRE_ROLL_NANOS = 80_000_000L;
    private static final long INPUT_TIMEOUT_US = 20_000L;
    private static final long OUTPUT_TIMEOUT_US = 5_000L;
    /** A FLAC chunk of the server is a few KB (20 ms); 128 KiB is far above a real chunk and far below what a flood needs. */
    private static final int MAX_INPUT_BYTES = 128 * 1024;
    private static final int MAX_OUTPUT_BUFFERS = 64;
    private static final long DRAIN_DEADLINE_MS = 150L;

    private final String mime;
    private final String name;
    private final byte[][] specificData;
    private final int sampleRate;
    private final int channels;
    private final int maxFrames;
    private MediaCodec codec;
    private boolean floatOutput;

    private MediaCodecDecoder(String mime, String name, byte[][] specificData, int sampleRate, int channels, int maxFrames) {
        this.mime = mime;
        this.name = name;
        this.specificData = specificData;
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.maxFrames = maxFrames;
    }

    /** The decoder for the header of a stream of the codec flac, opus or ogg. */
    static MediaCodecDecoder create(CodecHeaderMessage message, int maxFrames) throws DecoderException {
        MediaCodecDecoder decoder;
        switch (message.getCodec()) {
            case FLAC:
                decoder = new MediaCodecDecoder(MIME_FLAC, "flac", new byte[][]{message.getPayload()},
                        message.getSampleRate(), message.getChannels(), maxFrames);
                break;
            case OPUS:
                decoder = new MediaCodecDecoder(MIME_OPUS, "opus", new byte[][]{message.getOpusHeader().toOpusHead(),
                        OpusHeader.nanosLittleEndian(0), OpusHeader.nanosLittleEndian(OPUS_PRE_ROLL_NANOS)},
                        message.getSampleRate(), message.getChannels(), maxFrames);
                break;
            case OGG:
                decoder = new MediaCodecDecoder(MIME_VORBIS, "vorbis", new byte[][]{message.getVorbisHeaders().getIdentification(),
                        message.getVorbisHeaders().getSetup()}, message.getSampleRate(), message.getChannels(), maxFrames);
                break;
            default:
                throw new DecoderException(DecoderException.Reason.UNAVAILABLE, "no platform decoder for this codec");
        }
        decoder.start();
        return decoder;
    }

    private MediaFormat format() {
        MediaFormat format = MediaFormat.createAudioFormat(mime, sampleRate, channels);
        for (int i = 0; i < specificData.length; i++) {
            format.setByteBuffer("csd-" + i, ByteBuffer.wrap(specificData[i]));
        }
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_INPUT_BYTES);
        return format;
    }

    private void start() throws DecoderException {
        MediaFormat format = format();
        String name = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format);
        if (name == null) {
            throw new DecoderException(DecoderException.Reason.UNAVAILABLE, "no " + name + " decoder on this device");
        }
        try {
            codec = MediaCodec.createByCodecName(name);
            codec.configure(format, null, null, 0);
            codec.start();
        } catch (IOException | RuntimeException e) {
            closeQuietly();
            throw new DecoderException(DecoderException.Reason.BAD_HEADER, "the " + name + " decoder could not be started");
        }
        floatOutput = false;
    }

    @Override
    public byte[] decode(byte[] payload) throws DecoderException {
        if (codec == null) {
            throw new DecoderException(DecoderException.Reason.DECODE_FAILED, "decoder is closed");
        }
        if (payload.length > MAX_INPUT_BYTES) {
            throw new DecoderException(DecoderException.Reason.OVERSIZED, "chunk larger than the decoder takes");
        }
        try {
            int index = codec.dequeueInputBuffer(INPUT_TIMEOUT_US);
            if (index < 0) {
                throw new DecoderException(DecoderException.Reason.DECODE_FAILED, "decoder busy");
            }
            ByteBuffer input = codec.getInputBuffer(index);
            if (input == null || input.capacity() < payload.length) {
                codec.queueInputBuffer(index, 0, 0, 0, 0); // give the buffer back
                throw new DecoderException(DecoderException.Reason.OVERSIZED, "chunk larger than the decoder buffer");
            }
            input.clear();
            input.put(payload);
            codec.queueInputBuffer(index, 0, payload.length, 0, 0);
            return drain();
        } catch (IllegalStateException e) { // MediaCodec.CodecException is one
            throw new DecoderException(DecoderException.Reason.DECODE_FAILED, "the " + name + " decoder failed");
        }
    }

    /**
     * Takes the decoded audio out of the codec through {@link CodecDrain}, which bounds it: the bytes (from the validated rate
     * and channels, never from the FLAC block sizes), 64 buffers, and 150 ms for the chunk. At the first limit that is
     * hit the codec is made anew (it holds more output we do not want) and the chunk fails.
     */
    private byte[] drain() throws DecoderException {
        final MediaCodec current = codec;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long limit = (long) maxFrames * channels * 4; // the most a chunk may give (float samples)
        CodecDrain.Result result = new CodecDrain(limit, MAX_OUTPUT_BUFFERS, DRAIN_DEADLINE_MS, OUTPUT_TIMEOUT_US, System::nanoTime)
                .run(new CodecDrain.Source() {
                    @Override
                    public CodecDrain.Step next(long timeoutMicros) {
                        int index = current.dequeueOutputBuffer(info, timeoutMicros);
                        if (index >= 0) {
                            return new CodecDrain.Step(CodecDrain.Kind.BUFFER, info.size, index, info.offset);
                        }
                        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            return new CodecDrain.Step(CodecDrain.Kind.FORMAT_CHANGED, 0, -1, null);
                        }
                        if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                            return new CodecDrain.Step(CodecDrain.Kind.TRY_AGAIN, 0, -1, null);
                        }
                        return new CodecDrain.Step(CodecDrain.Kind.AGAIN, 0, -1, null); // INFO_OUTPUT_BUFFERS_CHANGED and others
                    }

                    @Override
                    public byte[] copy(CodecDrain.Step step) {
                        ByteBuffer buffer = current.getOutputBuffer(step.getIndex());
                        byte[] piece = new byte[step.getSize()];
                        if (buffer != null) {
                            buffer.position((Integer) step.getHandle());
                            buffer.get(piece);
                        }
                        return piece;
                    }

                    @Override
                    public void release(CodecDrain.Step step) {
                        current.releaseOutputBuffer(step.getIndex(), false);
                    }
                }, () -> checkOutputFormat(current.getOutputFormat()));
        if (result.outcome != CodecDrain.Outcome.OK) {
            reset(); // the codec may hold a flood of output; a new one starts clean
            throw new DecoderException(result.outcome == CodecDrain.Outcome.OVER_LIMIT ? DecoderException.Reason.OVERSIZED
                    : DecoderException.Reason.DECODE_FAILED, "the decoder gave more than a chunk may hold or took too long");
        }
        byte[] pcm = result.pcm;
        if (floatOutput) {
            return PcmConverter.toPcm16(pcm, 0, pcm.length / 4, PcmConverter.Encoding.FLOAT32);
        }
        return pcm;
    }

    private void checkOutputFormat(MediaFormat format) throws DecoderException {
        int encoding = format.containsKey(MediaFormat.KEY_PCM_ENCODING) ? format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                : AudioFormat.ENCODING_PCM_16BIT;
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            floatOutput = true;
        } else if (encoding == AudioFormat.ENCODING_PCM_16BIT) {
            floatOutput = false;
        } else {
            throw new DecoderException(DecoderException.Reason.UNSUPPORTED_OUTPUT, "the decoder gives an unknown sample format");
        }
        int rate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : sampleRate;
        int ch = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : channels;
        if (rate != sampleRate || ch != channels) {
            throw new DecoderException(DecoderException.Reason.UNSUPPORTED_OUTPUT, "the decoder output differs from the header");
        }
    }

    @Override
    public void reset() {
        // flush() would leave the state of a synchronous codec to the platform's version; a fresh decoder is certain
        closeQuietly();
        try {
            start();
        } catch (DecoderException e) {
            codec = null; // the next decode() reports it
        }
    }

    @Override
    public long droppedPartialBytes() {
        return 0;
    }

    @Override
    public void close() {
        closeQuietly();
    }

    private void closeQuietly() {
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
