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

import de.yaacc.sendspin.session.VisualizerMessages;

/**
 * The audio analysis of the visualizer role of the server (Sendspin specification, "Visualizer messages"): what the clients of the role are told
 * about the audio of a group, computed from its 16 bit stereo PCM. One analyzer is for one stream at one sample rate; the stream's chunks are
 * {@link #feed fed} in order and the values of the audio heard so far are asked for.
 * <ul>
 *   <li>{@link #loudnessDb}: the mean over the channels of the power after the K-weighting filter of ITU-R BS.1770 (no gating) with its
 *   -0.691 dB offset, over the last window. A full-scale sine of 1 kHz is about -3 dB (the mean square 0.5), as the specification says.</li>
 *   <li>{@link #fPeak}: the dominant frequency after A-weighting (IEC 61672-1) with the power of the peak, over the last window of the transform.</li>
 *   <li>{@link #spectrum}: the power in display bins of one of the three scales, unweighted. The transform is of a Hann window of about 40 ms, its
 *   power normalised so that the bins sum to the mean square of the audio; the power of each transform bin (it spans half the bin spacing on both
 *   sides) is split between the display bins in proportion to the overlap in Hz, and a display bin entirely above half the sample rate reads 0.</li>
 *   <li>{@link #peakStrength}: the onsets: the energy of 40 ms against its average over the 300 ms before, checked every 20 ms; a rise of about 2 dB
 *   is an onset, not within 80 ms of the previous one; the strength 1 at a ratio of 1.6 growing linearly to 255 at 7.6.</li>
 * </ul>
 * The power of the channels is averaged, never their samples, and values are not smoothed across windows. Not thread safe: the thread of the
 * stream feeds and reads it.
 */
public final class VisualizerAnalyzer {

    /** The dominant frequency of {@link #fPeak}: 0 and level 0 when there is none. */
    public static final class FPeak {
        public final int frequency;
        /** The level of the power of the peak on the scale of the specification (-60 dB is 0, 0 dB is 65535). */
        public final int level;

        FPeak(int frequency, int level) {
            this.frequency = frequency;
            this.level = level;
        }
    }

    /** The onset ratio of the energy of the last 40 ms to its average over the 300 ms before, from which on there is an onset (2 dB). */
    private static final double ONSET_RATIO = 1.585;
    private static final double STRENGTH_ONE_AT = 1.6;
    private static final double STRENGTH_MAX_AT = 7.6;
    /** The energy of 40 ms below which there is no onset (silence): -60 dB. */
    private static final double ONSET_FLOOR = 1.0e-6;
    private static final long ONSET_SPACING_MICROS = 80_000L;
    private static final int BLOCK_MILLIS = 20;
    /** The blocks of the onset test: the two of the window and the fifteen of the average before it. */
    private static final int BLOCKS = 17;
    private static final double K_OFFSET_DB = -0.691;
    /** The longest window of the loudness; it is the longest one asked for, 1 / rate_max of the slowest rate. */
    private static final double MAX_WINDOW_SECONDS = 1.0;

    private final int rate;
    private final int fftSize;
    private final double[] hann;
    private final double sumWindowSquares;
    private final double[] twiddleCos;
    private final double[] twiddleSin;
    private final int[] bitReversal;
    private final double[] re;
    private final double[] im;
    private final double[] power; // the one-sided mean power of the transform bins, 0 .. fftSize / 2
    private final double[] aGainPower; // the power gain of the A-weighting at each bin

    private final int capacity;
    private final double[] left;
    private final double[] right;
    private final double[] kPower; // per sample: the mean over the channels of the K-weighted power
    private long total; // the samples fed
    private long endMicros;
    private boolean spectrumValid;

    // the K-weighting: two biquads per channel (transposed direct form II)
    private final double[] shelf = new double[5];
    private final double[] highPass = new double[5];
    private final double[][] state = new double[2][4];

    // the onsets
    private final int blockSamples;
    private final double[] blocks = new double[BLOCKS]; // blocks[0] is the newest
    private double blockSum;
    private int blockFill;
    private long lastPeakTotal = Long.MIN_VALUE / 2;
    private int peakOfFeed;

    /** @param sampleRate the rate of the PCM in Hz (from 8000) */
    public VisualizerAnalyzer(int sampleRate) {
        this.rate = Math.max(8000, sampleRate);
        this.fftSize = 1 << Math.max(6, (int) Math.round(Math.log(0.04 * rate) / Math.log(2.0)));
        this.hann = new double[fftSize];
        double squares = 0;
        for (int i = 0; i < fftSize; i++) {
            hann[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / fftSize);
            squares += hann[i] * hann[i];
        }
        this.sumWindowSquares = squares;
        this.twiddleCos = new double[fftSize / 2];
        this.twiddleSin = new double[fftSize / 2];
        for (int i = 0; i < fftSize / 2; i++) {
            twiddleCos[i] = Math.cos(2 * Math.PI * i / fftSize);
            twiddleSin[i] = -Math.sin(2 * Math.PI * i / fftSize);
        }
        this.bitReversal = new int[fftSize];
        int bits = Integer.numberOfTrailingZeros(fftSize);
        for (int i = 0; i < fftSize; i++) {
            bitReversal[i] = Integer.reverse(i) >>> (32 - bits);
        }
        this.re = new double[fftSize];
        this.im = new double[fftSize];
        this.power = new double[fftSize / 2 + 1];
        this.aGainPower = new double[fftSize / 2 + 1];
        for (int k = 0; k <= fftSize / 2; k++) {
            aGainPower[k] = aWeightingPower((double) k * rate / fftSize);
        }
        this.capacity = Math.max(fftSize, (int) Math.ceil(MAX_WINDOW_SECONDS * rate));
        this.left = new double[capacity];
        this.right = new double[capacity];
        this.kPower = new double[capacity];
        this.blockSamples = Math.max(1, rate * BLOCK_MILLIS / 1000);
        kWeightingCoefficients();
    }

    // ------------------------------------------------------------------ the filters

    /** The K-weighting of BS.1770 for any sample rate: a high shelf and a high pass (the published 48 kHz values are the case at 48000 Hz). */
    private void kWeightingCoefficients() {
        double f0 = 1681.974450955533;
        double gain = 3.999843853973347;
        double q = 0.7071752369554196;
        double k = Math.tan(Math.PI * f0 / rate);
        double vh = Math.pow(10.0, gain / 20.0);
        double vb = Math.pow(vh, 0.4996667741545416);
        double a0 = 1.0 + k / q + k * k;
        shelf[0] = (vh + vb * k / q + k * k) / a0;
        shelf[1] = 2.0 * (k * k - vh) / a0;
        shelf[2] = (vh - vb * k / q + k * k) / a0;
        shelf[3] = 2.0 * (k * k - 1.0) / a0;
        shelf[4] = (1.0 - k / q + k * k) / a0;

        f0 = 38.13547087602444;
        q = 0.5003270373238773;
        k = Math.tan(Math.PI * f0 / rate);
        a0 = 1.0 + k / q + k * k;
        highPass[0] = 1.0;
        highPass[1] = -2.0;
        highPass[2] = 1.0;
        highPass[3] = 2.0 * (k * k - 1.0) / a0;
        highPass[4] = (1.0 - k / q + k * k) / a0;
    }

    /** One sample through the shelf and the high pass of a channel. */
    private double kFilter(int channel, double x) {
        double[] s = state[channel];
        double y = shelf[0] * x + s[0];
        s[0] = shelf[1] * x - shelf[3] * y + s[1];
        s[1] = shelf[2] * x - shelf[4] * y;
        double z = highPass[0] * y + s[2];
        s[2] = highPass[1] * y - highPass[3] * z + s[3];
        s[3] = highPass[2] * y - highPass[4] * z;
        return z;
    }

    /** The power gain of the A-weighting (IEC 61672-1) at {@code f} Hz: 1.0 at 1 kHz. */
    static double aWeightingPower(double f) {
        if (f <= 0.0) {
            return 0.0;
        }
        double f2 = f * f;
        double c1 = 20.6 * 20.6;
        double c2 = 107.7 * 107.7;
        double c3 = 737.9 * 737.9;
        double c4 = 12194.0 * 12194.0;
        double ra = c4 * f2 * f2 / ((f2 + c1) * Math.sqrt((f2 + c2) * (f2 + c3)) * (f2 + c4));
        double gain = ra * Math.pow(10.0, 2.0 / 20.0); // +2.00 dB makes 0 dB at 1 kHz
        return gain * gain;
    }

    // ------------------------------------------------------------------ feeding

    /**
     * One chunk of the stream.
     *
     * @param timestampMicros the time (server clock) at which the first sample of the chunk is heard
     * @param pcm             16 bit signed little endian samples, two channels interleaved; bytes that do not make a whole frame are ignored
     */
    public void feed(long timestampMicros, byte[] pcm, int offset, int length) {
        peakOfFeed = 0;
        if (pcm == null || offset < 0 || length < 4 || offset > pcm.length) {
            return;
        }
        int frames = Math.min(length, pcm.length - offset) / 4;
        for (int i = 0; i < frames; i++) {
            int p = offset + i * 4;
            double l = ((short) ((pcm[p] & 0xFF) | (pcm[p + 1] << 8))) / 32768.0;
            double r = ((short) ((pcm[p + 2] & 0xFF) | (pcm[p + 3] << 8))) / 32768.0;
            int at = (int) (total % capacity);
            left[at] = l;
            right[at] = r;
            double kl = kFilter(0, l);
            double kr = kFilter(1, r);
            kPower[at] = 0.5 * (kl * kl + kr * kr);
            total++;
            blockSum += 0.5 * (l * l + r * r);
            if (++blockFill >= blockSamples) {
                blockDone(blockSum / blockFill);
                blockSum = 0;
                blockFill = 0;
            }
        }
        endMicros = timestampMicros + frames * 1_000_000L / rate;
        spectrumValid = false;
    }

    /** Forgets the audio and the history (the stream was cleared by a seek or a skip). */
    public void reset() {
        total = 0;
        spectrumValid = false;
        blockSum = 0;
        blockFill = 0;
        java.util.Arrays.fill(blocks, 0.0);
        java.util.Arrays.fill(left, 0.0);
        java.util.Arrays.fill(right, 0.0);
        java.util.Arrays.fill(kPower, 0.0);
        for (double[] s : state) {
            java.util.Arrays.fill(s, 0.0);
        }
        lastPeakTotal = Long.MIN_VALUE / 2;
        peakOfFeed = 0;
    }

    /** The time (server clock) at which the end of the audio fed so far is heard. */
    public long endMicros() {
        return endMicros;
    }

    /** The time of the middle of a window of {@code windowMicros} that ends with the audio fed so far: the time of a value measured over it. */
    public long centerMicros(long windowMicros) {
        return endMicros - windowMicros / 2;
    }

    /** The duration of the window of the transform ({@link #fPeak} and {@link #spectrum}), about 40 ms. */
    public long spectrumWindowMicros() {
        return fftSize * 1_000_000L / rate;
    }

    // ------------------------------------------------------------------ loudness

    /**
     * The K-weighted loudness over the last {@code windowMicros} (at most one second) in dB, as the specification scales: 0 dB is the RMS of a full
     * scale square wave. Very low (-200 dB at most) for silence.
     */
    public double loudnessDb(long windowMicros) {
        int window = (int) Math.max(1L, Math.min(capacity, windowMicros * rate / 1_000_000L));
        long available = Math.min(total, window);
        if (available <= 0) {
            return -200.0;
        }
        double sum = 0;
        for (long i = 1; i <= available; i++) {
            sum += kPower[(int) ((total - i) % capacity)];
        }
        double meanSquare = sum / window; // audio before the start of the stream counts as silence
        return Math.max(-200.0, 10.0 * Math.log10(meanSquare + 1.0e-20) + K_OFFSET_DB);
    }

    // ------------------------------------------------------------------ the transform

    private void transform() {
        if (spectrumValid) {
            return;
        }
        // the last fftSize samples, windowed; the left channel in the real part and the right one in the imaginary part: one transform for both
        for (int i = 0; i < fftSize; i++) {
            long n = total - fftSize + i;
            int at = n < 0 ? -1 : (int) (n % capacity);
            double w = hann[i];
            double l = at < 0 ? 0.0 : left[at];
            double r = at < 0 ? 0.0 : right[at];
            int j = bitReversal[i];
            re[j] = l * w;
            im[j] = r * w;
        }
        for (int size = 2; size <= fftSize; size <<= 1) {
            int half = size >> 1;
            int step = fftSize / size;
            for (int start = 0; start < fftSize; start += size) {
                for (int k = 0; k < half; k++) {
                    double wr = twiddleCos[k * step];
                    double wi = twiddleSin[k * step];
                    int a = start + k;
                    int b = a + half;
                    double tr = re[b] * wr - im[b] * wi;
                    double ti = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - tr;
                    im[b] = im[a] - ti;
                    re[a] += tr;
                    im[a] += ti;
                }
            }
        }
        double norm = 1.0 / ((double) fftSize * sumWindowSquares);
        int half = fftSize / 2;
        for (int k = 0; k <= half; k++) {
            int m = (fftSize - k) % fftSize;
            // the spectra of the two channels from the transform of left + j * right
            double lr = 0.5 * (re[k] + re[m]);
            double li = 0.5 * (im[k] - im[m]);
            double rr = 0.5 * (im[k] + im[m]);
            double ri = -0.5 * (re[k] - re[m]);
            double mean = 0.5 * (lr * lr + li * li + rr * rr + ri * ri);
            power[k] = mean * norm * (k == 0 || k == half ? 1.0 : 2.0);
        }
        spectrumValid = true;
    }

    // ------------------------------------------------------------------ f_peak

    /** The dominant frequency after A-weighting over the last window of the transform, with the A-weighted power around it. */
    public FPeak fPeak() {
        transform();
        int half = fftSize / 2;
        int best = -1;
        double bestPower = 0;
        for (int k = 1; k < half; k++) {
            double weighted = power[k] * aGainPower[k];
            if (weighted > bestPower) {
                bestPower = weighted;
                best = k;
            }
        }
        if (best < 0) {
            return new FPeak(0, 0);
        }
        double around = bestPower;
        if (best - 1 >= 1) {
            around += power[best - 1] * aGainPower[best - 1];
        }
        around += power[best + 1] * aGainPower[best + 1];
        int level = VisualizerMessages.level(10.0 * Math.log10(around));
        if (level == 0) {
            return new FPeak(0, 0);
        }
        double delta = 0;
        if (best - 1 >= 1) {
            double a = Math.log(power[best - 1] * aGainPower[best - 1] + 1.0e-30);
            double b = Math.log(bestPower + 1.0e-30);
            double c = Math.log(power[best + 1] * aGainPower[best + 1] + 1.0e-30);
            double denominator = a - 2.0 * b + c;
            if (denominator < 0) {
                delta = Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / denominator));
            }
        }
        int frequency = (int) Math.round((best + delta) * rate / fftSize);
        return new FPeak(Math.max(1, Math.min(65535, frequency)), level);
    }

    /** The decibels of a level of the scale of the specification. */
    public static double dbOfLevel(int level) {
        return level / 65535.0 * 60.0 - 60.0;
    }

    // ------------------------------------------------------------------ spectrum

    private static double scaleOf(String scale, double f) {
        switch (scale) {
            case "mel":
                return 2595.0 * Math.log10(1.0 + f / 700.0);
            case "log":
                return Math.log10(Math.max(f, 1.0));
            default:
                return f;
        }
    }

    private static double inverseScaleOf(String scale, double s) {
        switch (scale) {
            case "mel":
                return 700.0 * (Math.pow(10.0, s / 2595.0) - 1.0);
            case "log":
                return Math.pow(10.0, s);
            default:
                return s;
        }
    }

    /**
     * The levels of the display bins of a spectrum configuration, from low to high frequency, on the scale of the specification. The bins are
     * {@code spectrum.bins} long, a bin that has no audio below the sample rate's half reads 0.
     */
    public int[] spectrum(VisualizerMessages.Spectrum spectrum) {
        transform();
        int bins = spectrum.bins;
        int[] levels = new int[bins];
        double nyquist = rate / 2.0;
        double fMin = "log".equals(spectrum.scale) ? Math.max(spectrum.fMin, 1) : spectrum.fMin;
        double lo = scaleOf(spectrum.scale, fMin);
        double hi = scaleOf(spectrum.scale, spectrum.fMax);
        if (!(hi > lo)) {
            return levels;
        }
        double spacing = (double) rate / fftSize;
        int half = fftSize / 2;
        double edge = inverseScaleOf(spectrum.scale, lo);
        for (int i = 0; i < bins; i++) {
            double next = inverseScaleOf(spectrum.scale, lo + (i + 1) * (hi - lo) / bins);
            double from = edge;
            double to = next;
            edge = next;
            if (from >= nyquist) {
                continue; // entirely above what the audio holds
            }
            to = Math.min(to, nyquist);
            double sum = 0;
            int kFrom = Math.max(0, (int) Math.floor(from / spacing - 0.5));
            int kTo = Math.min(half, (int) Math.ceil(to / spacing + 0.5));
            for (int k = kFrom; k <= kTo; k++) {
                double binLo = Math.max(0.0, (k - 0.5) * spacing);
                double binHi = Math.min(nyquist, (k + 0.5) * spacing);
                double width = binHi - binLo;
                if (width <= 0) {
                    continue;
                }
                double overlap = Math.min(binHi, to) - Math.max(binLo, from);
                if (overlap > 0) {
                    sum += power[k] * (overlap / width);
                }
            }
            levels[i] = sum <= 0 ? 0 : VisualizerMessages.level(10.0 * Math.log10(sum));
        }
        return levels;
    }

    // ------------------------------------------------------------------ onsets

    /** The strength of an onset for the ratio of the energy to its average: 0 below the threshold, else 1 at 1.6 growing linearly to 255 at 7.6. */
    public static int strengthOf(double ratio) {
        if (Double.isNaN(ratio) || ratio < ONSET_RATIO) {
            return 0;
        }
        double strength = 1.0 + (ratio - STRENGTH_ONE_AT) / (STRENGTH_MAX_AT - STRENGTH_ONE_AT) * 254.0;
        return (int) Math.max(1, Math.min(255, Math.round(strength)));
    }

    private void blockDone(double energy) {
        System.arraycopy(blocks, 0, blocks, 1, BLOCKS - 1);
        blocks[0] = energy;
        double window = 0.5 * (blocks[0] + blocks[1]); // 40 ms
        if (window < ONSET_FLOOR) {
            return;
        }
        double before = 0;
        for (int i = 2; i < BLOCKS; i++) {
            before += blocks[i];
        }
        before /= BLOCKS - 2; // the average of the 300 ms before
        int strength = strengthOf(window / Math.max(before, 1.0e-12));
        if (strength == 0) {
            return;
        }
        if ((total - lastPeakTotal) * 1_000_000L / rate < ONSET_SPACING_MICROS) {
            return; // within about 80 ms of the previous one
        }
        lastPeakTotal = total;
        peakOfFeed = Math.max(peakOfFeed, strength);
    }

    /** The strength (1 to 255) of the strongest onset found in the chunk fed last, 0 if there was none. */
    public int peakStrength() {
        return peakOfFeed;
    }
}
