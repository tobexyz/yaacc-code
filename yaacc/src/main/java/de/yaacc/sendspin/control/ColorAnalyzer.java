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
package de.yaacc.sendspin.control;

/**
 * Colours that follow the music, made from the PCM the hub streams (issue #325, the colour role of the server). Every 150 ms of audio
 * (counted in samples, so the pace is that of the stream) it looks at the last 2048 samples: the loudness gives the brightness, and
 * where the energy sits in the spectrum gives the hue (bass warm, treble cool). The energy of each of three bands is taken relative
 * to its own slow average, so that the hue moves with changes in the sound and not with the tilt that every piece of music has.
 * The hue and the brightness are smoothed (the brightness rises fast and falls slowly), and the six colours of the colour role are
 * made from them with fixed rules that keep the text readable on its background (contrast of 7 or more).
 *
 * <p>Pure and not thread safe: one instance for one stream, fed by one thread.
 */
public final class ColorAnalyzer {

    /** The colours of one moment, each {@code [R, G, B]} of 0 to 255, for the time {@code timestampMicros} (server clock). */
    public static final class Frame {
        public final long timestampMicros;
        public final int[] backgroundDark;
        public final int[] backgroundLight;
        public final int[] primary;
        public final int[] accent;
        public final int[] onDark;
        public final int[] onLight;

        Frame(long timestampMicros, int[] backgroundDark, int[] backgroundLight, int[] primary, int[] accent, int[] onDark, int[] onLight) {
            this.timestampMicros = timestampMicros;
            this.backgroundDark = backgroundDark;
            this.backgroundLight = backgroundLight;
            this.primary = primary;
            this.accent = accent;
            this.onDark = onDark;
            this.onLight = onLight;
        }

        /** True if the colours (not the time) differ from those of {@code other} by more than {@code tolerance} in any channel. */
        public boolean differsFrom(Frame other, int tolerance) {
            if (other == null) {
                return true;
            }
            return differs(primary, other.primary, tolerance) || differs(accent, other.accent, tolerance)
                    || differs(backgroundDark, other.backgroundDark, tolerance) || differs(backgroundLight, other.backgroundLight, tolerance);
        }

        private static boolean differs(int[] a, int[] b, int tolerance) {
            for (int i = 0; i < 3; i++) {
                if (Math.abs(a[i] - b[i]) > tolerance) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final int WINDOW = 2048;
    private static final long FRAME_MILLIS = 150L;
    private static final double HUE_FROM = 10.0;
    private static final double HUE_SPAN = 250.0;
    private static final double MAX_RELATIVE = 8.0;
    private static final double EPS = 1e-12;
    private static final double AVERAGE_RATE = 0.03;
    private static final double HUE_SMOOTHING = 0.35;
    private static final double LEVEL_ATTACK = 0.7;
    private static final double LEVEL_RELEASE = 0.25;

    private static final double[] HANN = new double[WINDOW];
    private static final double[] COS = new double[WINDOW / 2];
    private static final double[] SIN = new double[WINDOW / 2];

    static {
        for (int i = 0; i < WINDOW; i++) {
            HANN[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (WINDOW - 1));
        }
        for (int i = 0; i < WINDOW / 2; i++) {
            COS[i] = Math.cos(2 * Math.PI * i / WINDOW);
            SIN[i] = -Math.sin(2 * Math.PI * i / WINDOW);
        }
    }

    private final int sampleRate;
    private final long samplesPerFrame;
    private final double[] ring = new double[WINDOW];
    private int head; // where the next sample goes
    private int filled;
    private long sinceFrame;

    private boolean started;
    private double hueCentroid;
    private double level;
    private final double[] averages = new double[3];
    private final double[] re = new double[WINDOW];
    private final double[] im = new double[WINDOW];

    public ColorAnalyzer(int sampleRate) {
        if (sampleRate < 1000) {
            throw new IllegalArgumentException("sample rate");
        }
        this.sampleRate = sampleRate;
        this.samplesPerFrame = Math.max(1L, sampleRate * FRAME_MILLIS / 1000L);
    }

    /** Forgets the sound and the smoothing: the next frame starts from what is heard then. */
    public void reset() {
        head = 0;
        filled = 0;
        sinceFrame = 0;
        started = false;
        java.util.Arrays.fill(ring, 0.0);
        java.util.Arrays.fill(averages, 0.0);
    }

    /**
     * Takes a chunk of 16 bit stereo PCM (little endian; whole frames only, a rest is ignored).
     *
     * @param timestampMicros the time this chunk is heard, on the server clock
     * @return the colours when a frame is due (about every 150 ms of audio), else null
     */
    public Frame feed(long timestampMicros, byte[] pcm, int offset, int length) {
        int frames = Math.max(0, Math.min(length, pcm.length - offset)) / 4;
        for (int i = 0; i < frames; i++) {
            int at = offset + 4 * i;
            int left = (short) ((pcm[at] & 0xff) | (pcm[at + 1] << 8));
            int right = (short) ((pcm[at + 2] & 0xff) | (pcm[at + 3] << 8));
            ring[head] = (left + right) / 65536.0;
            head = (head + 1) % WINDOW;
            if (filled < WINDOW) {
                filled++;
            }
        }
        sinceFrame += frames;
        if (frames > 0 && sinceFrame >= samplesPerFrame && filled >= WINDOW) {
            sinceFrame = 0;
            return analyze(timestampMicros);
        }
        return null;
    }

    private Frame analyze(long timestampMicros) {
        double sumSquares = 0;
        for (int i = 0; i < WINDOW; i++) {
            double v = ring[(head + i) % WINDOW]; // the oldest first
            sumSquares += v * v;
            re[i] = v * HANN[i];
            im[i] = 0;
        }
        double rms = Math.sqrt(sumSquares / WINDOW);
        fft();
        double nyquist = sampleRate / 2.0;
        double[] energy = {
                band(30, 250), band(250, 2000), band(2000, Math.min(10000, nyquist))
        };
        double targetLevel = Math.max(0.0, Math.min(1.0, (20 * Math.log10(rms + 1e-9) + 55.0) / 55.0));
        double centroid = hueCentroid;
        double[] relative = new double[3];
        double total = 0;
        // a band that holds almost nothing of the whole stays at almost nothing, whatever its own average (a pure tone is one colour)
        double floor = 1e-4 * (energy[0] + energy[1] + energy[2]) + EPS;
        for (int b = 0; b < 3; b++) {
            if (!started) {
                averages[b] = energy[b];
            }
            relative[b] = Math.min(MAX_RELATIVE, energy[b] / (averages[b] + floor));
            total += relative[b];
            averages[b] += (energy[b] - averages[b]) * AVERAGE_RATE;
        }
        if (total > 1e-9 && targetLevel > 0.01) {
            centroid = (0.5 * relative[1] + relative[2]) / total; // 0 = all bass, 1 = all treble
        }
        if (!started) {
            started = true;
            hueCentroid = centroid;
            level = targetLevel;
        } else {
            hueCentroid += (centroid - hueCentroid) * HUE_SMOOTHING;
            level += (targetLevel - level) * (targetLevel > level ? LEVEL_ATTACK : LEVEL_RELEASE);
        }
        return palette(timestampMicros, HUE_FROM + hueCentroid * HUE_SPAN, level);
    }

    private double band(double fromHz, double toHz) {
        double binHz = (double) sampleRate / WINDOW;
        int from = Math.max(1, (int) Math.ceil(fromHz / binHz));
        int to = Math.min(WINDOW / 2 - 1, (int) Math.floor(toHz / binHz));
        double sum = 0;
        for (int k = from; k <= to; k++) {
            sum += re[k] * re[k] + im[k] * im[k];
        }
        return sum;
    }

    /** An in-place radix-2 FFT of {@link #re} and {@link #im}. */
    private void fft() {
        for (int i = 1, j = 0; i < WINDOW; i++) {
            int bit = WINDOW >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                double t = re[i];
                re[i] = re[j];
                re[j] = t;
                t = im[i];
                im[i] = im[j];
                im[j] = t;
            }
        }
        for (int len = 2; len <= WINDOW; len <<= 1) {
            int half = len >> 1;
            int step = WINDOW / len;
            for (int start = 0; start < WINDOW; start += len) {
                for (int k = 0; k < half; k++) {
                    double wr = COS[k * step];
                    double wi = SIN[k * step];
                    int a = start + k;
                    int b = a + half;
                    double xr = re[b] * wr - im[b] * wi;
                    double xi = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - xr;
                    im[b] = im[a] - xi;
                    re[a] += xr;
                    im[a] += xi;
                }
            }
        }
    }

    /** The six colours of the colour role for a hue (degrees) and a brightness (0 to 1); the text colours keep a contrast of 7 or more. */
    private static Frame palette(long timestampMicros, double hue, double level) {
        double saturation = 0.5 + 0.4 * level;
        return new Frame(timestampMicros,
                hsv(hue, 0.55, 0.05 + 0.13 * level),
                hsv(hue, 0.10, 0.93 + 0.05 * level),
                hsv(hue, saturation, 0.25 + 0.70 * level),
                hsv((hue + 150.0) % 360.0, saturation, 0.35 + 0.60 * level),
                hsv(hue, 0.08, 0.97),
                hsv(hue, 0.35, 0.12));
    }

    private static int[] hsv(double hue, double saturation, double value) {
        double h = ((hue % 360.0) + 360.0) % 360.0 / 60.0;
        double c = value * saturation;
        double x = c * (1 - Math.abs(h % 2 - 1));
        double m = value - c;
        double r, g, b;
        switch ((int) h) {
            case 0: r = c; g = x; b = 0; break;
            case 1: r = x; g = c; b = 0; break;
            case 2: r = 0; g = c; b = x; break;
            case 3: r = 0; g = x; b = c; break;
            case 4: r = x; g = 0; b = c; break;
            default: r = c; g = 0; b = x; break;
        }
        return new int[]{channel(r + m), channel(g + m), channel(b + m)};
    }

    private static int channel(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v * 255.0)));
    }
}
