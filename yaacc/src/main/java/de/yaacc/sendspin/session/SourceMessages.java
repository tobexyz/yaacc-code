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
package de.yaacc.sendspin.session;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The messages of the {@code source@v1} role of the Sendspin specification (commit 2cfe197, {@code roles/source/v1.md}): a client that
 * feeds audio into a server. The server decides: it starts the source with {@code server/command} ({@code source.command} = start or
 * stop); the source announces its format in {@code client-stream/start}, sends binary chunks of type 12 (an int64 timestamp in the
 * <b>server</b> clock, big endian, then the encoded audio) and ends with {@code client-stream/end}. The source reports
 * {@code source.signal} (present or absent) in {@code client/state}. The server lists the codecs it takes in
 * {@code source@v1_support.supported_codecs} of its {@code server/hello}. The client is untrusted: every number is range checked, a
 * violation is a {@link ProtocolException}. Pure.
 */
public final class SourceMessages {

    /** The role as a client lists it and a server activates it. */
    public static final String ROLE = "source@v1";
    /** The type of the binary message with a chunk of audio from a source to the server. */
    public static final int CHUNK_ID = 12;
    /** A source may not send a chunk longer than this (the specification), and the server does not take one. */
    public static final int MAX_CHUNK_MILLIS = 150;

    private static final int MIN_RATE = 8000;
    private static final int MAX_RATE = 384000;
    private static final int MAX_CHANNELS = 8;
    private static final int MAX_CODEC_HEADER_BASE64 = 4096;
    private static final List<String> CODECS = Collections.unmodifiableList(Arrays.asList("opus", "flac", "pcm"));

    private SourceMessages() {
    }

    // ------------------------------------------------------------------ the server

    /** The codecs the server takes, read by a source from the {@code server/hello}; empty if the server takes no source. */
    public static List<String> parseSupportedCodecs(JSONObject serverHello) {
        List<String> result = new ArrayList<>();
        JSONObject support = serverHello == null ? null : serverHello.optJSONObject("source@v1_support");
        JSONArray codecs = support == null ? null : support.optJSONArray("supported_codecs");
        if (codecs != null) {
            for (int i = 0; i < codecs.length() && i < CODECS.size(); i++) {
                String codec = codecs.optString(i, "");
                if (CODECS.contains(codec) && !result.contains(codec)) {
                    result.add(codec);
                }
            }
        }
        return result;
    }

    /** {@code server/command} that starts or stops the source. */
    public static String serverCommand(boolean start) {
        return SendspinMessages.message("server/command", SendspinMessages.json("source", SendspinMessages.json("command", start ? "start" : "stop")));
    }

    /** @return {@code start} or {@code stop}; null if the command is not one of the source role (or not a known one) */
    public static String parseServerCommand(JSONObject payload) {
        JSONObject source = payload == null ? null : payload.optJSONObject("source");
        String command = source == null ? null : source.optString("command", null);
        return "start".equals(command) || "stop".equals(command) ? command : null;
    }

    // ------------------------------------------------------------------ the source's state

    /** {@code client/state} of a source: whether it is available and whether it has audio to offer ({@code present} or {@code absent}). */
    public static String clientState(boolean available, String signal) {
        return ControllerMessages.clientState(available, null, 0, 0, signal);
    }

    /** What the source said of itself in a {@code client/state}. */
    public static final class State {
        public final boolean available;
        /** {@code present} or {@code absent}; null if the message has no source object. */
        public final String signal;

        State(boolean available, String signal) {
            this.available = available;
            this.signal = signal;
        }
    }

    /** The availability and the signal of a {@code client/state} (an unknown signal counts as none). */
    public static State parseState(JSONObject payload) {
        boolean available = payload == null || payload.optBoolean("available", true);
        JSONObject source = payload == null ? null : payload.optJSONObject("source");
        String signal = source == null ? null : source.optString("signal", null);
        if (!"present".equals(signal) && !"absent".equals(signal)) {
            signal = null;
        }
        return new State(available, signal);
    }

    // ------------------------------------------------------------------ the stream of the source

    /** {@code client-stream/start}: the format of the stream the source opens ({@code codecHeader}: Base64, for FLAC; else null). */
    public static String clientStreamStart(String codec, int channels, int sampleRate, int bitDepth, String codecHeader) {
        JSONObject source = SendspinMessages.json("codec", codec, "channels", channels, "sample_rate", sampleRate, "bit_depth", bitDepth);
        if (codecHeader != null) {
            SendspinMessages.put(source, "codec_header", codecHeader);
        }
        return SendspinMessages.message("client-stream/start", SendspinMessages.json("source", source));
    }

    /** The format of a source stream, range checked. */
    public static final class StreamStart {
        public final String codec;
        public final int channels;
        public final int sampleRate;
        public final int bitDepth;
        /** Standard Base64 with padding, or null. */
        public final String codecHeader;

        StreamStart(String codec, int channels, int sampleRate, int bitDepth, String codecHeader) {
            this.codec = codec;
            this.channels = channels;
            this.sampleRate = sampleRate;
            this.bitDepth = bitDepth;
            this.codecHeader = codecHeader;
        }
    }

    /** @throws ProtocolException if there is no source object, the codec is not one of the specification or a number is out of range */
    public static StreamStart parseClientStreamStart(JSONObject payload) throws ProtocolException {
        JSONObject source = payload == null ? null : payload.optJSONObject("source");
        if (source == null) {
            throw new ProtocolException("client-stream/start without a source object");
        }
        String codec = source.optString("codec", "");
        if (!CODECS.contains(codec)) {
            throw new ProtocolException("unknown source codec");
        }
        int channels = source.optInt("channels", 0);
        int sampleRate = source.optInt("sample_rate", 0);
        int bitDepth = source.optInt("bit_depth", 0);
        if (channels < 1 || channels > MAX_CHANNELS || sampleRate < MIN_RATE || sampleRate > MAX_RATE) {
            throw new ProtocolException("source format out of range");
        }
        if (!"opus".equals(codec) && (bitDepth < 8 || bitDepth > 32)) {
            throw new ProtocolException("source bit depth out of range");
        }
        String header = source.has("codec_header") ? source.optString("codec_header", null) : null;
        if (header != null && header.length() > MAX_CODEC_HEADER_BASE64) {
            throw new ProtocolException("codec header too long");
        }
        return new StreamStart(codec, channels, sampleRate, bitDepth, header);
    }

    /** {@code client-stream/end} for the source stream. */
    public static String clientStreamEnd() {
        return SendspinMessages.message("client-stream/end", SendspinMessages.json("roles", new JSONArray(Collections.singletonList("source"))));
    }

    /** True if a {@code client-stream/end} ends the source stream: it names {@code source}, or names no roles (all streams of the client). */
    public static boolean endsSource(JSONObject payload) {
        JSONArray roles = payload == null ? null : payload.optJSONArray("roles");
        if (roles == null) {
            return true;
        }
        for (int i = 0; i < roles.length(); i++) {
            if ("source".equals(roles.optString(i, ""))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ the chunks (binary, type 12)

    /** The body of a chunk (the type is added by the channel): the capture time in the server clock, big endian, then the audio. */
    public static byte[] chunk(long serverMicros, byte[] audio, int offset, int length) {
        ByteBuffer buffer = ByteBuffer.allocate(8 + length);
        buffer.putLong(serverMicros).put(audio, offset, length);
        return buffer.array();
    }

    /** A chunk of a source. */
    public static final class Chunk {
        public final long timestampMicros;
        public final byte[] audio;

        Chunk(long timestampMicros, byte[] audio) {
            this.timestampMicros = timestampMicros;
            this.audio = audio;
        }
    }

    /** @throws ProtocolException if the body is shorter than the timestamp (a message shorter than 9 bytes with the type is a violation) */
    public static Chunk parseChunk(byte[] body) throws ProtocolException {
        if (body == null || body.length < 8) {
            throw new ProtocolException("source chunk shorter than its timestamp");
        }
        ByteBuffer buffer = ByteBuffer.wrap(body);
        long timestamp = buffer.getLong();
        byte[] audio = new byte[body.length - 8];
        buffer.get(audio);
        return new Chunk(timestamp, audio);
    }
}
