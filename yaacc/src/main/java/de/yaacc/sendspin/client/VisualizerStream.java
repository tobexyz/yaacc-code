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

import de.yaacc.sendspin.session.ProtocolException;
import de.yaacc.sendspin.session.VisualizerMessages;
import de.yaacc.sendspin.session.VisualizerMessages.Frame;
import de.yaacc.sendspin.session.VisualizerMessages.StreamConfig;

import java.util.ArrayList;
import java.util.List;

/**
 * The visualizer role of a client (spec, "Visualizer messages"): frames of the binary types 16 to 20 that arrive up to a buffer ahead of the audio.
 * A frame is kept until its time (server clock) has come and then becomes what is shown; a frame whose time has passed on arrival is dropped; the
 * soonest frames are kept when more arrive than {@link #MAX_BUFFERED} (the server is untrusted). Only the types the server granted are kept.
 * A message shorter than 9 bytes (type byte and timestamp) is a {@link ProtocolException}: the client closes. While the role is not active
 * everything is ignored. Pure; used from one thread or locked by the caller.
 */
public final class VisualizerStream {

    /** The most frames kept: at 50 frame sets a second with four types this is several seconds, more than a server may send ahead. */
    public static final int MAX_BUFFERED = 1024;
    /** The most values of spectrum bins kept: a server that announces many bins can not fill the memory of the phone. */
    public static final long MAX_BUFFERED_VALUES = 64 * 1024L;
    /** A peak is shown at its strength at once and fades out over this time. */
    public static final long PEAK_FADE_MICROS = 250_000L;

    private StreamConfig config;
    private final List<Frame> buffer = new ArrayList<>();

    private int loudness = -1;
    private int[] spectrum;
    private int fPeakFrequency = -1;
    private int fPeakAmplitude;
    private int peakStrength;
    private long peakTimestamp;
    private boolean beat;
    private long version;
    private long bufferedValues;

    /** A {@code stream/start} with a {@code visualizer} object: the role is active with this configuration; what was shown and buffered is dropped. */
    public void start(StreamConfig configuration) {
        config = configuration;
        buffer.clear();
        bufferedValues = 0;
        reset();
    }

    /** A {@code stream/end} for the role: nothing is shown or kept. */
    public void end() {
        config = null;
        buffer.clear();
        bufferedValues = 0;
        reset();
    }

    /**
     * A {@code stream/clear} for the role.
     *
     * @param fromTimestamp the frames from this time on are dropped (server clock); null drops all of them and what is shown
     */
    public void clear(Long fromTimestamp) {
        if (fromTimestamp == null) {
            buffer.clear();
            bufferedValues = 0;
            reset();
            return;
        }
        for (int i = buffer.size() - 1; i >= 0 && buffer.get(i).timestampMicros >= fromTimestamp; i--) {
            forget(buffer.remove(i));
        }
    }

    private void reset() {
        boolean shown = loudness >= 0 || spectrum != null || fPeakFrequency >= 0 || peakStrength > 0 || beat;
        loudness = -1;
        spectrum = null;
        fPeakFrequency = -1;
        fPeakAmplitude = 0;
        peakStrength = 0;
        beat = false;
        if (shown || config == null) {
            version++;
        }
    }

    public boolean isActive() {
        return config != null;
    }

    public StreamConfig config() {
        return config;
    }

    /**
     * One binary message of the role.
     *
     * @param type      the message type (16 to 20 are the role's; others are ignored)
     * @param body      the bytes after the type byte
     * @param serverNow the current time on the server clock (microseconds)
     * @throws ProtocolException the message is shorter than 9 bytes with its type byte
     */
    public void receive(int type, byte[] body, long serverNow) throws ProtocolException {
        if (config == null || type < VisualizerMessages.TYPE_LOUDNESS || type > VisualizerMessages.TYPE_PEAK) {
            return;
        }
        Frame frame = VisualizerMessages.decode(type, body, config.spectrum == null ? 0 : config.spectrum.bins);
        if (frame == null || frame.timestampMicros < serverNow || !config.has(nameOf(type))) {
            return;
        }
        int at = buffer.size();
        while (at > 0 && buffer.get(at - 1).timestampMicros > frame.timestampMicros) {
            at--;
        }
        buffer.add(at, frame);
        bufferedValues += frame.bins == null ? 0 : frame.bins.length;
        while (buffer.size() > MAX_BUFFERED || bufferedValues > MAX_BUFFERED_VALUES) {
            forget(buffer.remove(buffer.size() - 1)); // the far ones go: the server sends ahead of what the client can hold
        }
    }

    private void forget(Frame frame) {
        bufferedValues -= frame.bins == null ? 0 : frame.bins.length;
    }

    private static String nameOf(int type) {
        switch (type) {
            case VisualizerMessages.TYPE_LOUDNESS:
                return VisualizerMessages.LOUDNESS;
            case VisualizerMessages.TYPE_BEAT:
                return VisualizerMessages.BEAT;
            case VisualizerMessages.TYPE_F_PEAK:
                return VisualizerMessages.F_PEAK;
            case VisualizerMessages.TYPE_SPECTRUM:
                return VisualizerMessages.SPECTRUM;
            default:
                return VisualizerMessages.PEAK;
        }
    }

    /** Shows the frames that are due at {@code serverNow}; returns whether something changed. */
    public boolean advance(long serverNow) {
        boolean changed = false;
        while (!buffer.isEmpty() && buffer.get(0).timestampMicros <= serverNow) {
            Frame f = buffer.remove(0);
            forget(f);
            changed = true;
            switch (f.type) {
                case VisualizerMessages.TYPE_LOUDNESS:
                    loudness = f.value;
                    break;
                case VisualizerMessages.TYPE_BEAT:
                    beat = true;
                    break;
                case VisualizerMessages.TYPE_F_PEAK:
                    fPeakFrequency = f.frequency;
                    fPeakAmplitude = f.value;
                    break;
                case VisualizerMessages.TYPE_SPECTRUM:
                    spectrum = f.bins;
                    break;
                default:
                    peakStrength = f.value;
                    peakTimestamp = f.timestampMicros;
                    break;
            }
        }
        if (changed) {
            version++;
        }
        return changed;
    }

    /** The number of frames waiting for their time. */
    public int buffered() {
        return buffer.size();
    }

    /** Increases whenever what is shown changes (not with the fade of a peak, see {@link #peakLevel}). */
    public long version() {
        return version;
    }

    /** The loudness, 0 (at or below -60 dB) to 65535 (0 dB); -1 while there is none. */
    public int loudness() {
        return loudness;
    }

    /** The bins of the spectrum (0 to 65535 each), null while there is none. The array is not changed afterwards. */
    public int[] spectrum() {
        return spectrum;
    }

    /** The dominant frequency in Hz, -1 while there is none. */
    public int fPeakFrequency() {
        return fPeakFrequency;
    }

    public int fPeakAmplitude() {
        return fPeakAmplitude;
    }

    /** The flash of the last peak at {@code serverNow}: 0 to 1, fading linearly to 0 over {@link #PEAK_FADE_MICROS}. */
    public float peakLevel(long serverNow) {
        if (peakStrength <= 0 || serverNow < peakTimestamp) {
            return 0f;
        }
        long age = serverNow - peakTimestamp;
        if (age >= PEAK_FADE_MICROS) {
            return 0f;
        }
        return peakStrength / 255f * (1f - (float) age / PEAK_FADE_MICROS);
    }
}
