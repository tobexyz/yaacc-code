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
package de.yaacc.multiroom.codec;

import java.util.Arrays;

/**
 * The codec and the header that initialises its decoder, whatever protocol the stream comes from (shared by Snapcast and Sendspin). Only the codecs of the allow-list ({@link Codec}) exist, and
 * the header is validated when the message is made, so a CodecHeader always describes a stream the engine
 * supports: {@link #getSampleRate()}, {@link #getChannels()} and {@link #getBitsPerSample()} are inside the ranges.
 */
public class CodecHeader {

    private final Codec codec;
    private final byte[] payload;
    private final WaveFormat pcmFormat;
    private final FlacStreamInfo flacStreamInfo;
    private final OpusHeader opusHeader;
    private final VorbisHeaders vorbisHeaders;

    protected CodecHeader(Codec codec, byte[] payload, WaveFormat pcmFormat, FlacStreamInfo flacStreamInfo,
                               OpusHeader opusHeader, VorbisHeaders vorbisHeaders) {
        this.codec = codec;
        this.payload = payload;
        this.pcmFormat = pcmFormat;
        this.flacStreamInfo = flacStreamInfo;
        this.opusHeader = opusHeader;
        this.vorbisHeaders = vorbisHeaders;
    }

    /** For a subclass that adds a wire format: the same description. */
    protected CodecHeader(CodecHeader other) {
        this(other.codec, other.payload, other.pcmFormat, other.flacStreamInfo, other.opusHeader, other.vorbisHeaders);
    }

    /**
     * @throws IllegalArgumentException when the header is not a valid header of that codec
     */
    public static CodecHeader of(Codec codec, byte[] header) {
        try {
            return parse(codec, header);
        } catch (StreamFormatException e) {
            throw new IllegalArgumentException("not a valid " + codec.wireName() + " header: " + e.getMessage());
        }
    }

    public static CodecHeader parse(Codec codec, byte[] header) throws StreamFormatException {
        if (header == null || header.length > StreamLimits.MAX_CODEC_HEADER_PAYLOAD) {
            throw new StreamFormatException(StreamFormatException.Kind.TOO_LARGE, "codec header too large");
        }
        byte[] copy = header.clone();
        switch (codec) {
            case PCM:
                return new CodecHeader(codec, copy, WaveFormat.parse(copy), null, null, null);
            case FLAC:
                return new CodecHeader(codec, copy, null, FlacStreamInfo.parse(copy), null, null);
            case OPUS:
                return new CodecHeader(codec, copy, null, null, OpusHeader.parse(copy), null);
            default:
                return new CodecHeader(codec, copy, null, null, null, VorbisHeaders.parse(copy));
        }
    }

    public Codec getCodec() {
        return codec;
    }

    /** A copy of the header, to initialise the decoder with. */
    public byte[] getPayload() {
        return payload.clone();
    }

    /** The parsed WAVE header; null for another codec. */
    public WaveFormat getWaveFormat() {
        return pcmFormat;
    }

    /** The parsed STREAMINFO; null for another codec. */
    public FlacStreamInfo getFlacStreamInfo() {
        return flacStreamInfo;
    }

    /** The parsed Opus header; null for another codec. */
    public OpusHeader getOpusHeader() {
        return opusHeader;
    }

    /** The parsed Vorbis headers; null for another codec. */
    public VorbisHeaders getVorbisHeaders() {
        return vorbisHeaders;
    }

    public int getSampleRate() {
        switch (codec) {
            case PCM:
                return pcmFormat.getSampleRate();
            case FLAC:
                return flacStreamInfo.getSampleRate();
            case OPUS:
                return opusHeader.getSampleRate();
            default:
                return vorbisHeaders.getSampleRate();
        }
    }

    public int getChannels() {
        switch (codec) {
            case PCM:
                return pcmFormat.getChannels();
            case FLAC:
                return flacStreamInfo.getChannels();
            case OPUS:
                return opusHeader.getChannels();
            default:
                return vorbisHeaders.getChannels();
        }
    }

    /** The sample size of the PCM that comes out of the decoder (16 for the codecs opus and ogg). */
    public int getBitsPerSample() {
        switch (codec) {
            case PCM:
                return pcmFormat.getBitsPerSample();
            case FLAC:
                return flacStreamInfo.getBitsPerSample();
            default:
                return 16;
        }
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CodecHeader && codec == ((CodecHeader) other).codec
                && Arrays.equals(payload, ((CodecHeader) other).payload);
    }

    @Override
    public int hashCode() {
        return codec.hashCode() * 31 + Arrays.hashCode(payload);
    }
}
