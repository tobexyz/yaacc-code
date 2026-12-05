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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import de.yaacc.sendspin.session.VisualizerMessages;

import org.junit.Test;

/**
 * The audio analysis of the visualizer role (Sendspin specification, "Visualizer messages"): K-weighted loudness, the A-weighted dominant
 * frequency, the spectrum bins and the onsets, on synthetic signals whose values are known.
 */
public class VisualizerAnalyzerTest {

    private static final int RATE = 48000;
    private static final int CHUNK = RATE / 50; // 20 ms, as the streamer makes them

    /** A signal: its value at the sample {@code n} for the channel 0 (left) or 1 (right), in the range -1 to 1. */
    private interface Signal {
        double at(long n, int channel);
    }

    private static Signal sine(final double hz, final double amplitude, final boolean left, final boolean right) {
        return (n, ch) -> ((ch == 0 && left) || (ch == 1 && right)) ? amplitude * Math.sin(2 * Math.PI * hz * n / RATE) : 0.0;
    }

    private static Signal sine(double hz, double amplitude) {
        return sine(hz, amplitude, true, true);
    }

    private static Signal sum(final Signal a, final Signal b) {
        return (n, ch) -> a.at(n, ch) + b.at(n, ch);
    }

    private static final Signal SILENCE = (n, ch) -> 0.0;

    /** Feeds {@code millis} of the signal in chunks of 20 ms; the sample counter and the clock go on from one call to the next. */
    private static final class Rig {
        final VisualizerAnalyzer analyzer;
        final int rate;
        long sample;
        long clockMicros = 5_000_000L;

        Rig(int rate) {
            this.rate = rate;
            this.analyzer = new VisualizerAnalyzer(rate);
        }

        void feed(Signal signal, int millis) {
            int chunk = rate / 50;
            for (int c = 0; c < millis / 20; c++) {
                byte[] pcm = new byte[chunk * 4];
                for (int i = 0; i < chunk; i++) {
                    for (int ch = 0; ch < 2; ch++) {
                        int v = (int) Math.round(Math.max(-1.0, Math.min(1.0, signal.at(sample, ch))) * 32767.0);
                        pcm[i * 4 + ch * 2] = (byte) v; // little endian, as the PCM of the streamer
                        pcm[i * 4 + ch * 2 + 1] = (byte) (v >> 8);
                    }
                    sample++;
                }
                analyzer.feed(clockMicros, pcm, 0, pcm.length);
                clockMicros += 20_000L;
            }
        }
    }

    private static Rig rigOf(Signal signal, int millis) {
        Rig rig = new Rig(RATE);
        rig.feed(signal, millis);
        return rig;
    }

    private static double db(double power) {
        return 10.0 * Math.log10(power);
    }

    private static double powerOf(int level) {
        return Math.pow(10.0, (level / 65535.0 * 60.0 - 60.0) / 10.0);
    }

    // ------------------------------------------------------------------ loudness

    @Test
    public void aFullScaleSineOfOneKilohertzIsAboutMinus3Decibel() {
        Rig rig = rigOf(sine(1000, 1.0), 1000);
        // the K-weighting gains 0.69 dB at 1 kHz and the offset of BS.1770 takes the same away: the mean square of a full-scale sine is 0.5
        assertEquals(-3.01, rig.analyzer.loudnessDb(40_000L), 0.12);
    }

    @Test
    public void halfTheAmplitudeIsSixDecibelLess() {
        double full = rigOf(sine(1000, 0.8), 600).analyzer.loudnessDb(40_000L);
        double half = rigOf(sine(1000, 0.4), 600).analyzer.loudnessDb(40_000L);
        assertEquals(6.02, full - half, 0.05);
    }

    @Test
    public void silenceIsFarBelowTheRangeOfTheScale() {
        Rig rig = rigOf(SILENCE, 400);
        assertTrue(rig.analyzer.loudnessDb(40_000L) < -90.0);
        assertEquals(0, VisualizerMessages.level(rig.analyzer.loudnessDb(40_000L)));
    }

    @Test
    public void thePowerOfTheChannelsIsAveragedNotTheirSamples() {
        // a sine in the left channel only: the mean of the powers is 0.25, a mean of the samples would give a quarter of the amplitude's power less
        double both = rigOf(sine(1000, 1.0, true, true), 600).analyzer.loudnessDb(40_000L);
        double left = rigOf(sine(1000, 1.0, true, false), 600).analyzer.loudnessDb(40_000L);
        assertEquals("half the power", 3.01, both - left, 0.08);
    }

    @Test
    public void theKWeightingCutsTheBassAndBoostsTheTreble() {
        double mid = rigOf(sine(1000, 0.25), 600).analyzer.loudnessDb(40_000L);
        double bass = rigOf(sine(30, 0.25), 600).analyzer.loudnessDb(40_000L);
        double treble = rigOf(sine(8000, 0.25), 600).analyzer.loudnessDb(40_000L);
        assertTrue("the bass of 30 Hz is cut by more than 5 dB: " + (mid - bass), mid - bass > 5.0);
        assertTrue("the treble of 8 kHz is boosted by about 4 dB: " + (treble - mid), treble - mid > 2.5 && treble - mid < 5.0);
    }

    @Test
    public void aLongerWindowAveragesOverMoreAudio() {
        Rig rig = rigOf(SILENCE, 400);
        rig.feed(sine(1000, 1.0), 40); // the last 40 ms are a full-scale sine
        double short40 = rig.analyzer.loudnessDb(40_000L);
        double long200 = rig.analyzer.loudnessDb(200_000L);
        assertEquals(-3.0, short40, 0.5);
        assertEquals("a fifth of the audio is loud: 7 dB less", 7.0, short40 - long200, 0.6);
    }

    @Test
    public void theFilterWorksAtOtherSampleRatesToo() {
        for (int rate : new int[]{44100, 96000, 22050}) {
            Rig rig = new Rig(rate);
            final int r = rate;
            rig.feed((n, ch) -> Math.sin(2 * Math.PI * 1000.0 * n / r), 800);
            assertEquals("at " + rate + " Hz", -3.01, rig.analyzer.loudnessDb(40_000L), 0.15);
        }
    }

    // ------------------------------------------------------------------ f_peak

    @Test
    public void theDominantFrequencyOfASineIsFoundCloseToItsFrequency() {
        for (double hz : new double[]{440.0, 1000.0, 3000.0, 6000.0}) {
            Rig rig = rigOf(sine(hz, 0.7), 400);
            VisualizerAnalyzer.FPeak peak = rig.analyzer.fPeak();
            assertEquals("the dominant frequency of " + hz + " Hz", hz, peak.frequency, 6.0);
            assertTrue(peak.level > 0);
        }
    }

    @Test
    public void theAmplitudeOfAnAWeightedSineAtOneKilohertzIsItsLevel() {
        VisualizerAnalyzer.FPeak peak = rigOf(sine(1000, 1.0), 400).analyzer.fPeak();
        // A-weighting is 0 dB at 1 kHz: the power of the peak is the mean square of the sine, 0.5, which is -3 dB
        assertEquals(-3.0, VisualizerAnalyzer.dbOfLevel(peak.level), 1.2);
    }

    @Test
    public void theAWeightingMakesAMidrangeToneBeatLouderBass() {
        // 100 Hz at 0.5 is 19 dB down after A-weighting, 3 kHz at 0.1 is 1.2 dB up: the weaker tone of the middle wins
        Rig rig = rigOf(sum(sine(100, 0.5), sine(3000, 0.1)), 400);
        assertEquals(3000.0, rig.analyzer.fPeak().frequency, 8.0);
    }

    @Test
    public void ofTwoTonesTheLouderOneIsTheDominantFrequency() {
        Rig rig = rigOf(sum(sine(500, 0.2), sine(1500, 0.6)), 400);
        assertEquals(1500.0, rig.analyzer.fPeak().frequency, 8.0);
    }

    @Test
    public void silenceHasNoDominantFrequencyAndNoAmplitude() {
        VisualizerAnalyzer.FPeak peak = rigOf(SILENCE, 400).analyzer.fPeak();
        assertEquals(0, peak.frequency);
        assertEquals(0, peak.level);
    }

    // ------------------------------------------------------------------ spectrum

    private static double edgeScale(String scale, double f) {
        switch (scale) {
            case "mel":
                return 2595.0 * Math.log10(1.0 + f / 700.0);
            case "log":
                return Math.log10(Math.max(f, 1.0));
            default:
                return f;
        }
    }

    private static int expectedBin(VisualizerMessages.Spectrum s, double hz) {
        double lo = edgeScale(s.scale, s.fMin);
        double hi = edgeScale(s.scale, s.fMax);
        return (int) Math.floor((edgeScale(s.scale, hz) - lo) / (hi - lo) * s.bins);
    }

    private static int argmax(int[] levels) {
        int best = 0;
        for (int i = 1; i < levels.length; i++) {
            if (levels[i] > levels[best]) {
                best = i;
            }
        }
        return best;
    }

    @Test
    public void aSineIsInTheBinThatItsFrequencyFallsIntoOnEveryScale() {
        Rig rig = rigOf(sine(1000, 0.9), 400);
        for (String scale : new String[]{"lin", "log", "mel"}) {
            VisualizerMessages.Spectrum spectrum = new VisualizerMessages.Spectrum(32, scale, 40, 16000);
            int[] levels = rig.analyzer.spectrum(spectrum);
            assertEquals(32, levels.length);
            assertEquals("the scale " + scale, expectedBin(spectrum, 1000.0), argmax(levels));
        }
    }

    @Test
    public void theBinsOfALinearSpectrumShowTheSineAndNothingFarFromIt() {
        Rig rig = rigOf(sine(1000, 1.0), 400);
        VisualizerMessages.Spectrum spectrum = new VisualizerMessages.Spectrum(24, "lin", 0, 24000); // 1 kHz bins: 1000 Hz is the first of bin 1
        int[] levels = rig.analyzer.spectrum(spectrum);
        int top = argmax(levels);
        // the power of a full-scale sine is 0.5 (-3 dB) and in a bin of 1 kHz at most half of it is split with the neighbour at the edge
        assertTrue("the peak bin is within 3.5 dB of -3 dB: " + VisualizerAnalyzer.dbOfLevel(levels[top]),
                Math.abs(VisualizerAnalyzer.dbOfLevel(levels[top]) + 3.0) < 3.5);
        for (int i = 4; i < levels.length; i++) {
            assertTrue("bin " + i + " is far below the peak", VisualizerAnalyzer.dbOfLevel(levels[i]) < -35.0);
        }
    }

    @Test
    public void theSumOfThePowerOfAllBinsIsTheMeanSquareOfTheSignal() {
        Rig rig = rigOf(sum(sine(700, 0.5), sine(5200, 0.3)), 400);
        VisualizerMessages.Spectrum all = new VisualizerMessages.Spectrum(60, "lin", 0, 24000);
        double total = 0;
        for (int level : rig.analyzer.spectrum(all)) {
            total += powerOf(level);
        }
        double expected = 0.5 * (0.5 * 0.5) + 0.5 * (0.3 * 0.3); // the powers of two sines add
        assertEquals(expected, total, 0.04 * expected + 0.003);
    }

    @Test
    public void aBinOfASpectrumFinerThanTheTransformSplitsThePowerByTheOverlap() {
        Rig rig = rigOf(sine(1000, 1.0), 400);
        double coarse = powerOf(rig.analyzer.spectrum(new VisualizerMessages.Spectrum(1, "lin", 800, 1200))[0]);
        double fine = 0;
        for (int level : rig.analyzer.spectrum(new VisualizerMessages.Spectrum(64, "lin", 800, 1200))) {
            fine += powerOf(level);
        }
        assertEquals("the same power in the same range, split in 64 bins of 6 Hz", coarse, fine, 0.03 * coarse);
    }

    @Test
    public void aBinEntirelyAboveHalfTheSampleRateReadsZero() {
        Rig rig = new Rig(16000);
        rig.feed((n, ch) -> 0.8 * Math.sin(2 * Math.PI * 3000.0 * n / 16000.0), 400);
        // 13 bins of 1 kHz from 7 kHz to 20 kHz; the half sample rate is 8 kHz
        int[] levels = rig.analyzer.spectrum(new VisualizerMessages.Spectrum(13, "lin", 7000, 20000));
        for (int i = 1; i < levels.length; i++) {
            assertEquals("bin " + i + " starts at " + (7000 + i * 1000) + " Hz", 0, levels[i]);
        }
    }

    @Test
    public void aLogScaleStartingBelowOneHertzCountsFromOneHertz() {
        Rig rig = rigOf(sine(2000, 0.8), 400);
        int[] levels = rig.analyzer.spectrum(new VisualizerMessages.Spectrum(16, "log", 0, 20000));
        assertEquals(16, levels.length);
        assertEquals(expectedBin(new VisualizerMessages.Spectrum(16, "log", 0, 20000), 2000.0), argmax(levels));
    }

    @Test
    public void theLevelsAreInTheRangeOfTheScaleAndSilenceIsZero() {
        int[] silent = rigOf(SILENCE, 400).analyzer.spectrum(new VisualizerMessages.Spectrum(8, "mel", 40, 16000));
        for (int level : silent) {
            assertEquals(0, level);
        }
        int[] loud = rigOf(sine(1000, 1.0), 400).analyzer.spectrum(new VisualizerMessages.Spectrum(8, "mel", 40, 16000));
        for (int level : loud) {
            assertTrue(level >= 0 && level <= 65535);
        }
    }

    // ------------------------------------------------------------------ peak (onsets)

    @Test
    public void theStrengthRunsFromOneAtARatioOf1Point6To255AtSevenPointSix() {
        assertEquals(0, VisualizerAnalyzer.strengthOf(1.0));
        assertEquals("below the threshold of about 2 dB there is no onset", 0, VisualizerAnalyzer.strengthOf(1.4));
        assertEquals(1, VisualizerAnalyzer.strengthOf(1.6));
        assertEquals(128, VisualizerAnalyzer.strengthOf(4.6));
        assertEquals(255, VisualizerAnalyzer.strengthOf(7.6));
        assertEquals(255, VisualizerAnalyzer.strengthOf(1000.0));
        assertEquals(255, VisualizerAnalyzer.strengthOf(Double.POSITIVE_INFINITY));
    }

    private static int peakStrengthOfFeed(Rig rig, Signal signal, int millis) {
        int best = 0;
        for (int i = 0; i < millis / 20; i++) {
            rig.feed(signal, 20);
            best = Math.max(best, rig.analyzer.peakStrength());
        }
        return best;
    }

    @Test
    public void aHitAfterSilenceIsAStrongOnset() {
        Rig rig = rigOf(SILENCE, 600);
        assertEquals("nothing happens in silence", 0, peakStrengthOfFeed(rig, SILENCE, 200));
        assertTrue("the hit", peakStrengthOfFeed(rig, sine(200, 0.9), 40) >= 200);
    }

    @Test
    public void aSteadyToneHasNoOnsetsOnceTheHistoryIsThere() {
        Rig rig = rigOf(sine(440, 0.5), 800);
        assertEquals(0, peakStrengthOfFeed(rig, sine(440, 0.5), 1000));
    }

    @Test
    public void aSecondHitWithinEightyMillisecondsIsNotAnotherPeak() {
        Rig rig = rigOf(SILENCE, 600);
        int first = peakStrengthOfFeed(rig, sine(200, 0.9), 20);
        assertTrue(first > 0);
        // 40 ms of silence and the next hit: that is 60 ms after the first one
        peakStrengthOfFeed(rig, SILENCE, 40);
        assertEquals("within about 80 ms of the previous one", 0, peakStrengthOfFeed(rig, sine(200, 0.9), 20));
    }

    @Test
    public void aHitAfterTheQuietTimeIsAPeakAgain() {
        Rig rig = rigOf(SILENCE, 600);
        assertTrue(peakStrengthOfFeed(rig, sine(200, 0.9), 20) > 0);
        peakStrengthOfFeed(rig, SILENCE, 400);
        assertTrue(peakStrengthOfFeed(rig, sine(200, 0.9), 20) > 0);
    }

    @Test
    public void aSoftRiseBelowTwoDecibelIsNoOnset() {
        Rig rig = rigOf(sine(440, 0.5), 800);
        // 10 percent more amplitude is 21 percent more power: under 1.6 against the average of the 300 ms before it
        assertEquals(0, peakStrengthOfFeed(rig, sine(440, 0.55), 20));
    }

    // ------------------------------------------------------------------ the time of a frame

    @Test
    public void theFrameIsAtTheMiddleOfItsWindow() {
        Rig rig = rigOf(sine(1000, 0.5), 400);
        long end = rig.clockMicros; // the end of the last chunk
        // the window of 40 ms ends there: its middle is 20 ms before the end
        assertEquals(end - 20_000L, rig.analyzer.centerMicros(40_000L));
        // a longer window of 100 ms: 50 ms before the end
        assertEquals(end - 50_000L, rig.analyzer.centerMicros(100_000L));
        assertEquals(end, rig.analyzer.endMicros());
    }

    @Test
    public void aChunkThatIsNotAMultipleOfAFrameOrIsTooShortDoesNoHarm() {
        VisualizerAnalyzer analyzer = new VisualizerAnalyzer(RATE);
        analyzer.feed(1_000_000L, new byte[0], 0, 0);
        analyzer.feed(1_000_000L, new byte[3], 0, 3);
        analyzer.feed(1_000_000L, new byte[7], 0, 7); // one frame of two samples, 3 bytes over
        assertTrue(analyzer.loudnessDb(40_000L) < -90.0);
    }
}
