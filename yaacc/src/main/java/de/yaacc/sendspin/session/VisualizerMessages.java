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
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The messages of the {@code visualizer@v1} role (Sendspin specification, "Visualizer messages"; see {@code visualizer.md} of the spec folder
 * for the version): the support object of {@code client/hello}, the {@code visualizer} object of {@code client/state}, the role's
 * {@code stream/start}, {@code stream/clear} and {@code stream/end}, and the five binary frames of the types 16 to 20. The server builds the
 * messages and reads the request, the client reads the frames ({@link #decode}). The bodies of the frames are the bytes after the type byte, as
 * {@code SecureChannel.sendMessage} takes them: the big-endian timestamp (server clock, microseconds), then the data. Pure.
 */
public final class VisualizerMessages {

    /** The role as a client lists it and a server activates it. */
    public static final String ROLE = "visualizer@v1";
    private static final String ROLE_NAME = "visualizer";

    public static final String LOUDNESS = "loudness";
    public static final String BEAT = "beat";
    public static final String F_PEAK = "f_peak";
    public static final String SPECTRUM = "spectrum";
    public static final String PEAK = "peak";
    /** The data types of the specification; others are ignored (a server MUST ignore a type it does not recognise). */
    public static final Set<String> KNOWN_TYPES = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(LOUDNESS, BEAT, F_PEAK, SPECTRUM, PEAK)));

    public static final int TYPE_LOUDNESS = 16;
    public static final int TYPE_BEAT = 17;
    public static final int TYPE_F_PEAK = 18;
    public static final int TYPE_SPECTRUM = 19;
    public static final int TYPE_PEAK = 20;

    /** The bytes of a frame that every type has: the timestamp. */
    public static final int TIMESTAMP_BYTES = 8;

    /** The most types a request may list (there are five; a longer list is a flood). */
    private static final int MAX_TYPES = 32;
    private static final int MAX_RATE = 1_000_000;
    private static final int MAX_HZ = 1_000_000;
    private static final double MIN_DB = -60.0;

    private VisualizerMessages() {
    }

    // ------------------------------------------------------------------ numbers

    /** The level of a value in dB as the specification scales it: -60 dB is 0, 0 dB is 65535, linear in between, clamped; NaN is 0. */
    public static int level(double db) {
        if (Double.isNaN(db) || db <= MIN_DB) {
            return 0;
        }
        if (db >= 0.0) {
            return 65535;
        }
        return (int) Math.round((db - MIN_DB) / -MIN_DB * 65535.0);
    }

    /** The size the buffer capacity counts for a frame: its type byte, its timestamp and its data. */
    public static int messageSize(byte[] body) {
        return 1 + body.length;
    }

    // ------------------------------------------------------------------ client/hello

    /**
     * The buffer capacity of the role from a {@code client/hello}.
     *
     * @return the capacity in bytes, or -1 if the client does not list the role
     * @throws ProtocolException the role is listed without its support object or the capacity is no integer of at least 0
     */
    public static long parseBufferCapacity(JSONObject hello) throws ProtocolException {
        JSONArray roles = hello.optJSONArray("supported_roles");
        boolean listed = false;
        for (int i = 0; roles != null && i < roles.length(); i++) {
            if (ROLE.equals(roles.opt(i))) {
                listed = true;
                break;
            }
        }
        if (!listed) {
            return -1L;
        }
        JSONObject support = hello.optJSONObject("visualizer@v1_support");
        if (support == null) {
            throw new ProtocolException("visualizer@v1_support is required");
        }
        return SendspinMessages.longInteger(support, "buffer_capacity", 0, Integer.MAX_VALUE);
    }

    // ------------------------------------------------------------------ client/state

    /** The configuration of the spectrum: what the client asked and what the stream repeats. */
    public static final class Spectrum {
        public final int bins;
        public final String scale;
        public final int fMin;
        public final int fMax;

        public Spectrum(int bins, String scale, int fMin, int fMax) {
            this.bins = bins;
            this.scale = scale;
            this.fMin = fMin;
            this.fMax = fMax;
        }

        public boolean sameAs(Spectrum other) {
            return other != null && bins == other.bins && scale.equals(other.scale) && fMin == other.fMin && fMax == other.fMax;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Spectrum && sameAs((Spectrum) o);
        }

        @Override
        public int hashCode() {
            return ((bins * 31 + scale.hashCode()) * 31 + fMin) * 31 + fMax;
        }
    }

    /** What a client asks for in the {@code visualizer} object of {@code client/state}. */
    public static final class Request {
        /** The data types of the specification that it asked for, each once, in its order. */
        public final List<String> types;
        public final int rateMax;
        /** The spectrum configuration, or null if the object was not sent. */
        public final Spectrum spectrum;

        public Request(List<String> types, int rateMax, Spectrum spectrum) {
            this.types = Collections.unmodifiableList(new ArrayList<>(types));
            this.rateMax = rateMax;
            this.spectrum = spectrum;
        }

        public boolean wants(String type) {
            return types.contains(type);
        }
    }

    /**
     * The {@code visualizer} object of a {@code client/state}.
     *
     * @return the request, or null if the message has none (the state of the role is unchanged then)
     * @throws ProtocolException a rule of the specification is broken: no integer {@code rate_max} of at least 1, types that are no list of strings, the
     *                           {@code spectrum} type without its object, a bin count below 1, an unknown scale, a negative {@code f_min}, an
     *                           {@code f_min} at or above {@code f_max}; or a number far beyond what any client sends
     */
    public static Request parseState(JSONObject state) throws ProtocolException {
        if (!state.has("visualizer")) {
            return null;
        }
        JSONObject object = state.optJSONObject("visualizer");
        if (object == null) {
            throw new ProtocolException("visualizer");
        }
        JSONArray array = object.optJSONArray("types");
        if (array == null || array.length() > MAX_TYPES) {
            throw new ProtocolException("types");
        }
        List<String> types = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            Object type = array.opt(i);
            if (!(type instanceof String)) {
                throw new ProtocolException("types");
            }
            if (KNOWN_TYPES.contains(type) && !types.contains(type)) {
                types.add((String) type);
            }
        }
        int rate = SendspinMessages.integer(object, "rate_max", 1, MAX_RATE, true);
        Spectrum spectrum = null;
        if (object.has("spectrum")) {
            JSONObject s = object.optJSONObject("spectrum");
            if (s == null) {
                throw new ProtocolException("spectrum");
            }
            int bins = SendspinMessages.integer(s, "n_disp_bins", 1, Integer.MAX_VALUE, true);
            String scale = SendspinMessages.text(s, "scale", 8, true);
            if (!"mel".equals(scale) && !"log".equals(scale) && !"lin".equals(scale)) {
                throw new ProtocolException("scale");
            }
            int fMin = SendspinMessages.integer(s, "f_min", 0, MAX_HZ, true);
            int fMax = SendspinMessages.integer(s, "f_max", 0, MAX_HZ, true);
            if (fMin >= fMax) {
                throw new ProtocolException("f_min is not below f_max");
            }
            spectrum = new Spectrum(bins, scale, fMin, fMax);
        } else if (types.contains(SPECTRUM)) {
            throw new ProtocolException("spectrum is required for the spectrum type");
        }
        return new Request(types, rate, spectrum);
    }

    // ------------------------------------------------------------------ the messages of the client

    /** The most bins of a spectrum that a client takes from a server's {@code stream/start} (the specification: a server bounds it at 256 or more). */
    public static final int MAX_CLIENT_BINS = 1024;

    /** The bytes of frames a client of this app holds ahead of their time: a second of every type at the highest rate is a few kilobytes. */
    public static final long CLIENT_BUFFER_CAPACITY = 64 * 1024L;

    /** True if a {@code stream/clear} concerns the visualizer: it names the role or no role at all. */
    public static boolean clearsRole(JSONObject p) throws ProtocolException {
        List<String> roles = ControllerMessages.parseStreamEndRoles(p);
        return roles == null || roles.contains(ROLE);
    }

    /** The {@code visualizer@v1_support} object of {@code client/hello}: the size of the buffer for the frames that are sent ahead. */
    public static JSONObject supportObject(long bufferCapacityBytes) {
        try {
            return new JSONObject().put("buffer_capacity", bufferCapacityBytes);
        } catch (JSONException e) {
            throw new IllegalStateException("a message of plain values is always valid");
        }
    }

    /** The {@code visualizer} object of {@code client/state}: what the client asks for. */
    public static JSONObject stateObject(Request request) {
        try {
            JSONObject o = new JSONObject().put("types", new JSONArray(request.types)).put("rate_max", request.rateMax);
            if (request.spectrum != null) {
                o.put("spectrum", new JSONObject().put("n_disp_bins", request.spectrum.bins).put("scale", request.spectrum.scale)
                        .put("f_min", request.spectrum.fMin).put("f_max", request.spectrum.fMax));
            }
            return o;
        } catch (JSONException e) {
            throw new IllegalStateException("a message of plain values is always valid");
        }
    }

    /** A {@code client/state} with only the {@code visualizer} object (and {@code available}); it leaves the other roles' state as it was. */
    public static String clientState(boolean available, Request request) {
        try {
            return SendspinMessages.message("client/state", new JSONObject().put("available", available).put("visualizer", stateObject(request)));
        } catch (JSONException e) {
            throw new IllegalStateException("a message of plain values is always valid");
        }
    }

    /** The configuration of a running stream as the server announced it. */
    public static final class StreamConfig {
        public final List<String> types;
        public final int rateMax;
        /** Only with the {@code beat} type: whether the beat tracker finds bar starts; false otherwise. */
        public final boolean tracksDownbeats;
        /** The spectrum configuration, null without the {@code spectrum} type. */
        public final Spectrum spectrum;

        StreamConfig(List<String> types, int rateMax, boolean tracksDownbeats, Spectrum spectrum) {
            this.types = Collections.unmodifiableList(types);
            this.rateMax = rateMax;
            this.tracksDownbeats = tracksDownbeats;
            this.spectrum = spectrum;
        }

        public boolean has(String type) {
            return types.contains(type);
        }
    }

    /**
     * The {@code visualizer} object of a {@code stream/start} (the client side).
     *
     * @return the configuration, or null if the message has none
     * @throws ProtocolException the object is no object, {@code types} is no list of strings, {@code rate_max} is no integer of at least 1, or the
     *                           {@code spectrum} type comes without its configuration
     */
    public static StreamConfig parseStreamStart(JSONObject payload) throws ProtocolException {
        if (!payload.has("visualizer")) {
            return null;
        }
        JSONObject o = payload.optJSONObject("visualizer");
        if (o == null) {
            throw new ProtocolException("visualizer");
        }
        JSONArray array = o.optJSONArray("types");
        if (array == null || array.length() > MAX_TYPES) {
            throw new ProtocolException("types");
        }
        List<String> types = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            Object type = array.opt(i);
            if (!(type instanceof String)) {
                throw new ProtocolException("types");
            }
            if (KNOWN_TYPES.contains(type) && !types.contains(type)) {
                types.add((String) type);
            }
        }
        int rate = SendspinMessages.integer(o, "rate_max", 1, MAX_RATE, true);
        Spectrum spectrum = null;
        if (types.contains(SPECTRUM)) {
            JSONObject s = o.optJSONObject("spectrum");
            if (s == null) {
                throw new ProtocolException("spectrum");
            }
            int bins = SendspinMessages.integer(s, "n_disp_bins", 1, MAX_CLIENT_BINS, true);
            String scale = SendspinMessages.text(s, "scale", 8, true);
            if (!"mel".equals(scale) && !"log".equals(scale) && !"lin".equals(scale)) {
                throw new ProtocolException("scale");
            }
            spectrum = new Spectrum(bins, scale, SendspinMessages.integer(s, "f_min", 0, MAX_HZ, true), SendspinMessages.integer(s, "f_max", 0, MAX_HZ, true));
        }
        return new StreamConfig(types, rate, o.optBoolean("tracks_downbeats", false), spectrum);
    }

    // ------------------------------------------------------------------ the messages of the server

    /**
     * {@code stream/start} for the role (starts the stream or updates the one that runs).
     *
     * @param types          the types the server will stream: a subset of what the client asked for
     * @param rateMax        the periodic frames per second per type the server will emit (not above what the client asked for)
     * @param spectrum       the configuration, only with the {@code spectrum} type, else null
     * @param tracksDownbeats only with the {@code beat} type: whether the tracker finds bar starts; else null
     */
    public static String streamStart(long serverTransmittedMicros, List<String> types, int rateMax, Spectrum spectrum, Boolean tracksDownbeats) {
        try {
            JSONObject v = new JSONObject().put("types", new JSONArray(types)).put("rate_max", rateMax);
            if (tracksDownbeats != null) {
                v.put("tracks_downbeats", tracksDownbeats.booleanValue());
            }
            if (spectrum != null) {
                v.put("spectrum", new JSONObject().put("n_disp_bins", spectrum.bins).put("scale", spectrum.scale)
                        .put("f_min", spectrum.fMin).put("f_max", spectrum.fMax));
            }
            return SendspinMessages.message("stream/start", new JSONObject().put("server_transmitted", serverTransmittedMicros).put("visualizer", v));
        } catch (JSONException e) {
            throw new IllegalStateException("a message of plain values is always valid");
        }
    }

    /** {@code stream/end} for the role only. */
    public static String streamEnd() {
        try {
            return SendspinMessages.message("stream/end", new JSONObject().put("roles", new JSONArray(Collections.singletonList(ROLE_NAME))));
        } catch (JSONException e) {
            throw new IllegalStateException("a message of plain values is always valid");
        }
    }

    /** {@code stream/clear} for the role only; {@code fromTimestamp} null clears everything buffered. */
    public static String streamClear(long serverTransmittedMicros, Long fromTimestamp) {
        try {
            JSONObject payload = new JSONObject().put("server_transmitted", serverTransmittedMicros)
                    .put("roles", new JSONArray(Collections.singletonList(ROLE_NAME)));
            if (fromTimestamp != null) {
                payload.put("from_timestamp", fromTimestamp.longValue());
            }
            return SendspinMessages.message("stream/clear", payload);
        } catch (JSONException e) {
            throw new IllegalStateException("a message of plain values is always valid");
        }
    }

    // ------------------------------------------------------------------ the binary frames

    private static ByteBuffer frame(long timestampMicros, int dataBytes) {
        ByteBuffer buffer = ByteBuffer.allocate(TIMESTAMP_BYTES + dataBytes);
        buffer.putLong(timestampMicros);
        return buffer;
    }

    /** {@code loudness} (type 16): one {@code uint16}, see {@link #level}. */
    public static byte[] loudness(long timestampMicros, int value) {
        return frame(timestampMicros, 2).putShort((short) value).array();
    }

    /** {@code beat} (type 17): the flags byte, bit 0 is the downbeat. */
    public static byte[] beat(long timestampMicros, boolean downbeat) {
        return frame(timestampMicros, 1).put((byte) (downbeat ? 1 : 0)).array();
    }

    /** {@code f_peak} (type 18): the dominant frequency in Hz (0: none, then the amplitude is 0 too) and its amplitude, both {@code uint16}. */
    public static byte[] fPeak(long timestampMicros, int frequency, int amplitude) {
        return frame(timestampMicros, 4).putShort((short) frequency).putShort((short) amplitude).array();
    }

    /** {@code spectrum} (type 19): one {@code uint16} per display bin, from low to high frequency. */
    public static byte[] spectrum(long timestampMicros, int[] bins) {
        ByteBuffer buffer = frame(timestampMicros, 2 * bins.length);
        for (int bin : bins) {
            buffer.putShort((short) bin);
        }
        return buffer.array();
    }

    /** {@code peak} (type 20): the strength, 0 to 255. */
    public static byte[] peak(long timestampMicros, int strength) {
        return frame(timestampMicros, 1).put((byte) strength).array();
    }

    /** One decoded frame: the fields that its type has are set. */
    public static final class Frame {
        public final int type;
        public final long timestampMicros;
        /** The loudness, the amplitude of {@code f_peak}, or the strength of a {@code peak}. */
        public final int value;
        /** The dominant frequency of {@code f_peak}. */
        public final int frequency;
        public final boolean downbeat;
        public final int[] bins;

        Frame(int type, long timestampMicros, int value, int frequency, boolean downbeat, int[] bins) {
            this.type = type;
            this.timestampMicros = timestampMicros;
            this.value = value;
            this.frequency = frequency;
            this.downbeat = downbeat;
            this.bins = bins;
        }
    }

    /**
     * Reads a frame (the client side).
     *
     * @param type         the binary message type (16 to 20)
     * @param body         the bytes after the type byte
     * @param spectrumBins {@code n_disp_bins} of the stream that is running (the size of a {@code spectrum} frame), 0 without one
     * @return the frame, or null if it is dropped: a type that is not one of the five (the reserved ones included) or data of another length than the
     * type has (the specification names no error for it)
     * @throws ProtocolException the message is shorter than 9 bytes with its type byte (the client MUST close the connection)
     */
    public static Frame decode(int type, byte[] body, int spectrumBins) throws ProtocolException {
        if (body == null || body.length < TIMESTAMP_BYTES) {
            throw new ProtocolException("a visualization message is shorter than 9 bytes");
        }
        ByteBuffer buffer = ByteBuffer.wrap(body);
        long timestamp = buffer.getLong();
        int data = body.length - TIMESTAMP_BYTES;
        switch (type) {
            case TYPE_LOUDNESS:
                return data == 2 ? new Frame(type, timestamp, buffer.getShort() & 0xFFFF, 0, false, null) : null;
            case TYPE_BEAT:
                return data == 1 ? new Frame(type, timestamp, 0, 0, (buffer.get() & 1) != 0, null) : null;
            case TYPE_F_PEAK: {
                if (data != 4) {
                    return null;
                }
                int frequency = buffer.getShort() & 0xFFFF;
                int amplitude = buffer.getShort() & 0xFFFF;
                return new Frame(type, timestamp, amplitude, frequency, false, null);
            }
            case TYPE_SPECTRUM: {
                if (spectrumBins <= 0 || data != 2 * spectrumBins) {
                    return null;
                }
                int[] bins = new int[spectrumBins];
                for (int i = 0; i < bins.length; i++) {
                    bins[i] = buffer.getShort() & 0xFFFF;
                }
                return new Frame(type, timestamp, 0, 0, false, bins);
            }
            case TYPE_PEAK:
                return data == 1 ? new Frame(type, timestamp, buffer.get() & 0xFF, 0, false, null) : null;
            default:
                return null;
        }
    }
}
