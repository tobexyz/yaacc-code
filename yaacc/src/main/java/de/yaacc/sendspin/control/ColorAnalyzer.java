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
 * where the weight of the sound sits on a logarithmic frequency axis gives the hue (bass red, treble blue; the middle is orange to
 * yellow).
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
    private static final double HUE_SPAN = 260.0;
    /** More than 1 bends the hues towards red: the middle of the range is orange to yellow, not green. */
    private static final double HUE_CURVE = 1.4;
    private static final double LOW_HZ = 50.0;
    private static final double HIGH_HZ = 10000.0;
    /** The part of the logarithmic frequency axis that music really uses: below it is red, above it is the end of the hues. */
    private static final double CENTROID_FROM = 0.08;
    private static final double CENTROID_TO = 0.85;
    /** The statistics of the centroid follow about the last seven seconds (a frame every 150 ms). */
    private static final double STATS_RATE = 0.02;
    /** A piece that hardly changes does not blow up small changes into large ones. */
    private static final double MIN_DEVIATION = 0.03;
    /** How many deviations from the average reach the ends of the hue range (the middle is 0.5). */
    private static final double RELATIVE_GAIN = 0.35;
    private static final double MAX_RELATIVE_WEIGHT = 0.7;
    /** The relative part grows over about 22 seconds: the first moments are the plain mapping. */
    private static final int RELATIVE_RAMP_FRAMES = 150;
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
    private volatile ColorTuning tuning = ColorTuning.DEFAULT;
    private final double[] ring = new double[WINDOW];
    private int head; // where the next sample goes
    private int filled;
    private long sinceFrame;

    private boolean started;
    private double centroidMean;
    private double centroidVariance = MIN_DEVIATION * MIN_DEVIATION;
    private long frames;
    private double hueCentroid;
    private double level;
    private final double[] re = new double[WINDOW];
    private final double[] im = new double[WINDOW];

    public ColorAnalyzer(int sampleRate) {
        if (sampleRate < 1000) {
            throw new IllegalArgumentException("sample rate");
        }
        this.sampleRate = sampleRate;
        this.samplesPerFrame = Math.max(1L, sampleRate * FRAME_MILLIS / 1000L);
    }

    /** The owner's tuning of the palette; it takes effect with the next frame (the sound and its smoothing are not touched). */
    public void setTuning(ColorTuning tuning) {
        this.tuning = tuning == null ? ColorTuning.DEFAULT : tuning;
    }

    /** Forgets the sound and the smoothing: the next frame starts from what is heard then. */
    public void reset() {
        head = 0;
        filled = 0;
        sinceFrame = 0;
        started = false;
        frames = 0;
        centroidVariance = MIN_DEVIATION * MIN_DEVIATION;
        java.util.Arrays.fill(ring, 0.0);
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
        double targetLevel = Math.max(0.0, Math.min(1.0, (20 * Math.log10(rms + 1e-9) + 55.0) / 55.0));
        double centroid = hueCentroid;
        double weight = 0;
        double weighted = 0;
        double binHz = (double) sampleRate / WINDOW;
        int from = Math.max(1, (int) Math.ceil(LOW_HZ / binHz));
        int to = Math.min(WINDOW / 2 - 1, (int) Math.floor(Math.min(HIGH_HZ, sampleRate / 2.0) / binHz));
        for (int k = from; k <= to; k++) {
            double energy = re[k] * re[k] + im[k] * im[k];
            weight += energy;
            weighted += energy * Math.log(k * binHz / LOW_HZ);
        }
        if (weight > 1e-12 && targetLevel > 0.01) {
            // where the weight of the sound is on a logarithmic frequency axis (an octave is a step): 0 = low, 1 = high
            centroid = Math.max(0.0, Math.min(1.0, weighted / weight / Math.log(HIGH_HZ / LOW_HZ)));
        }
        if (!started) {
            started = true;
            hueCentroid = centroid;
            centroidMean = centroid;
            level = targetLevel;
        } else {
            hueCentroid += (centroid - hueCentroid) * HUE_SMOOTHING;
            level += (targetLevel - level) * (targetLevel > level ? LEVEL_ATTACK : LEVEL_RELEASE);
        }
        // where the weight sits, on the frequency axis: the same sound has the same hue (bass red, treble blue) ...
        double absolute = Math.max(0.0, Math.min(1.0, (hueCentroid - CENTROID_FROM) / (CENTROID_TO - CENTROID_FROM)));
        // ... and, as the piece goes on, how far it is from what this piece sounds like on average: music keeps its weight in a narrow
        // band, so the hue is spread over the whole range by the standard deviation of the last seconds (a piece that changes only a
        // little still uses reds and blues, a steady one stays where it is)
        double deviation = Math.max(Math.sqrt(centroidVariance), MIN_DEVIATION);
        double relative = Math.max(0.0, Math.min(1.0, 0.5 + RELATIVE_GAIN * (hueCentroid - centroidMean) / deviation));
        double d = hueCentroid - centroidMean;
        centroidMean += STATS_RATE * d;
        centroidVariance = (1 - STATS_RATE) * (centroidVariance + STATS_RATE * d * d);
        frames++;
        double blend = Math.min(MAX_RELATIVE_WEIGHT, frames / (double) RELATIVE_RAMP_FRAMES);
        double position = (1 - blend) * absolute + blend * relative;
        return palette(timestampMicros, HUE_SPAN * Math.pow(position, HUE_CURVE), level, tuning);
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

    /**
     * The six colours of the colour role for a hue (degrees) and a loudness (0 to 1). The loudness moves value and saturation of the
     * colours: {@code (1 - level)} is how far the music is below its loudest, and the swing says how much of that is taken off the
     * brightness (the default swing is the palette of the first version). Then the offset of each base colour is added to every colour,
     * and the texts keep a contrast of 7 or more on their backgrounds: if an offset made a background or a text too light, that
     * colour is darkened (its hue stays).
     */
    private static Frame palette(long timestampMicros, double hue, double level, ColorTuning tuning) {
        double drop = tuning.swingGain() * (1 - level);
        double saturation = Math.max(0.0, 0.9 - 0.4 * drop);
        int[] backgroundDark = hsv(hue, 0.55, Math.max(0.0, 0.18 - 0.13 * drop));
        int[] backgroundLight = hsv(hue, 0.10, 0.98 - 0.05 * (1 - level));
        int[] primary = hsv(hue, saturation, Math.max(0.0, 0.95 - 0.70 * drop));
        int[] accent = hsv((hue + 150.0) % 360.0, saturation, Math.max(0.0, 0.95 - 0.60 * drop));
        int[] onDark = hsv(hue, 0.08, 0.97);
        int[] onLight = hsv(hue, 0.35, 0.12);
        backgroundDark = offset(backgroundDark, tuning);
        backgroundLight = offset(backgroundLight, tuning);
        primary = offset(primary, tuning);
        accent = offset(accent, tuning);
        onDark = offset(onDark, tuning);
        onLight = offset(onLight, tuning);
        backgroundDark = darkenUntilReadable(backgroundDark, onDark);
        onLight = darkenUntilReadable(onLight, backgroundLight);
        return new Frame(timestampMicros, backgroundDark, backgroundLight, primary, accent, onDark, onLight);
    }

    private static int[] offset(int[] c, ColorTuning tuning) {
        return new int[]{Math.min(255, c[0] + tuning.offset(0)), Math.min(255, c[1] + tuning.offset(1)),
                Math.min(255, c[2] + tuning.offset(2))};
    }

    /** The darker colour of a pair, scaled towards black (its hue stays) until its contrast with the lighter one is 7 or more. */
    private static int[] darkenUntilReadable(int[] dark, int[] light) {
        int[] c = dark;
        for (int step = 0; step < 40 && contrast(c, light) < 7.0; step++) {
            c = new int[]{(int) (c[0] * 0.9), (int) (c[1] * 0.9), (int) (c[2] * 0.9)};
        }
        return c;
    }

    private static double luminance(int[] rgb) {
        double sum = 0;
        double[] weight = {0.2126, 0.7152, 0.0722};
        for (int i = 0; i < 3; i++) {
            double v = rgb[i] / 255.0;
            sum += weight[i] * (v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
        }
        return sum;
    }

    private static double contrast(int[] a, int[] b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /** The colour (red, green, blue, each 0 to 255) of a hue in degrees, a saturation and a value (both 0 to 1). */
    public static int[] hsv(double hue, double saturation, double value) {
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
