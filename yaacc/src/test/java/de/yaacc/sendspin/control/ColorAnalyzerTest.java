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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The colours that follow the music: made from the PCM that the hub streams (issue #325, the colour role of the server). */
public class ColorAnalyzerTest {

    private static final int RATE = 48000;

    /** 20 ms of a sine of this frequency and amplitude (0 to 1), 16 bit stereo little endian; {@code phase} carries over. */
    private static final class Tone {
        final double hz;
        final double amplitude;
        double phase;

        Tone(double hz, double amplitude) {
            this.hz = hz;
            this.amplitude = amplitude;
        }

        byte[] chunk() {
            int frames = RATE / 50;
            byte[] out = new byte[frames * 4];
            for (int i = 0; i < frames; i++) {
                short v = (short) Math.round(32767 * amplitude * Math.sin(phase));
                phase += 2 * Math.PI * hz / RATE;
                out[4 * i] = (byte) v;
                out[4 * i + 1] = (byte) (v >> 8);
                out[4 * i + 2] = out[4 * i];
                out[4 * i + 3] = out[4 * i + 1];
            }
            return out;
        }
    }

    /** Feeds this much audio and returns the last frame that came out. */
    private static ColorAnalyzer.Frame run(ColorAnalyzer analyzer, Tone tone, int chunks, long startMicros) {
        ColorAnalyzer.Frame last = null;
        for (int i = 0; i < chunks; i++) {
            byte[] pcm = tone.chunk();
            ColorAnalyzer.Frame f = analyzer.feed(startMicros + i * 20_000L, pcm, 0, pcm.length);
            if (f != null) {
                last = f;
            }
        }
        return last;
    }

    private static double hueOf(int[] rgb) {
        double r = rgb[0] / 255.0, g = rgb[1] / 255.0, b = rgb[2] / 255.0;
        double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        double d = max - min;
        if (d == 0) {
            return 0;
        }
        double h = max == r ? ((g - b) / d) % 6 : max == g ? (b - r) / d + 2 : (r - g) / d + 4;
        h *= 60;
        return h < 0 ? h + 360 : h;
    }

    private static double luminance(int[] rgb) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = rgb[i] / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static double contrast(int[] a, int[] b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static void assertRgb(int[] rgb) {
        assertNotNull(rgb);
        assertEquals(3, rgb.length);
        for (int v : rgb) {
            assertTrue("0 to 255: " + v, v >= 0 && v <= 255);
        }
    }

    @Test
    public void aFrameComesAboutEveryHundredAndFiftyMilliseconds() {
        ColorAnalyzer analyzer = new ColorAnalyzer(RATE);
        Tone tone = new Tone(220, 0.5);
        int frames = 0;
        for (int i = 0; i < 100; i++) { // 2 seconds
            byte[] pcm = tone.chunk();
            if (analyzer.feed(i * 20_000L, pcm, 0, pcm.length) != null) {
                frames++;
            }
        }
        assertTrue("about 13 frames in 2 s, got " + frames, frames >= 11 && frames <= 15);
    }

    @Test
    public void aFrameCarriesTheTimeOfTheChunkThatCompletedIt() {
        ColorAnalyzer analyzer = new ColorAnalyzer(RATE);
        Tone tone = new Tone(220, 0.5);
        long first = -1;
        for (int i = 0; i < 20 && first < 0; i++) {
            byte[] pcm = tone.chunk();
            ColorAnalyzer.Frame f = analyzer.feed(5_000_000L + i * 20_000L, pcm, 0, pcm.length);
            if (f != null) {
                first = f.timestampMicros;
                assertTrue(first >= 5_000_000L && first <= 5_000_000L + 20 * 20_000L);
            }
        }
        assertTrue("a frame came", first >= 0);
    }

    @Test
    public void bassIsWarmAndTrebleIsCool() {
        double bass = hueOf(run(new ColorAnalyzer(RATE), new Tone(60, 0.6), 100, 0).primary);
        double treble = hueOf(run(new ColorAnalyzer(RATE), new Tone(6000, 0.6), 100, 0).primary);

        assertTrue("bass is red to orange: " + bass, bass < 50 || bass > 340);
        assertTrue("treble is blue to violet: " + treble, treble > 190 && treble < 290);
    }

    /** A chord of these (frequency, amplitude) pairs, as a steady piece of music would be. */
    private static final class Mix {
        final double[][] parts;
        long n;

        Mix(double[]... parts) {
            this.parts = parts;
        }

        byte[] chunk() {
            int frames = RATE / 50;
            byte[] out = new byte[frames * 4];
            for (int i = 0; i < frames; i++, n++) {
                double v = 0;
                for (double[] p : parts) {
                    v += p[1] * Math.sin(2 * Math.PI * p[0] * n / RATE);
                }
                short s = (short) Math.round(32767 * v);
                out[4 * i] = (byte) s;
                out[4 * i + 1] = (byte) (s >> 8);
                out[4 * i + 2] = out[4 * i];
                out[4 * i + 3] = out[4 * i + 1];
            }
            return out;
        }
    }

    private static ColorAnalyzer.Frame runMix(Mix mix, int chunks) {
        ColorAnalyzer analyzer = new ColorAnalyzer(RATE);
        ColorAnalyzer.Frame last = null;
        for (int i = 0; i < chunks; i++) {
            byte[] pcm = mix.chunk();
            ColorAnalyzer.Frame f = analyzer.feed(i * 20_000L, pcm, 0, pcm.length);
            if (f != null) {
                last = f;
            }
        }
        return last;
    }

    @Test
    public void aSteadyBassLedMixIsRedToYellowNotGreen() {
        // the weight of the sound is low: the colour must stay warm, whatever the loudness
        double hue = hueOf(runMix(new Mix(new double[]{60, 0.4}, new double[]{800, 0.2}, new double[]{4000, 0.08}), 200).primary);

        assertTrue("warm: " + hue, hue < 60 || hue > 340);
    }

    @Test
    public void aMixWithMoreInTheMiddleIsYellowToGreen() {
        double hue = hueOf(runMix(new Mix(new double[]{100, 0.3}, new double[]{1000, 0.3}, new double[]{3000, 0.2}), 200).primary);

        assertTrue("in the middle: " + hue, hue > 40 && hue < 150);
    }

    @Test
    public void aBrightMixIsCool() {
        double hue = hueOf(runMix(new Mix(new double[]{1000, 0.3}, new double[]{4000, 0.3}, new double[]{8000, 0.2}), 200).primary);

        assertTrue("cool: " + hue, hue > 170 && hue < 290);
    }

    /** The hues over a stretch of music that alternates between two sounds every 3 seconds. */
    private static double[] hueRange(Mix a, Mix b, int seconds, int fromSecond) {
        ColorAnalyzer analyzer = new ColorAnalyzer(RATE);
        double min = 360;
        double max = -1;
        long t = 0;
        for (int sec = 0; sec < seconds; sec++) {
            Mix mix = (sec / 3) % 2 == 0 ? a : b;
            for (int i = 0; i < 50; i++, t += 20_000L) {
                byte[] pcm = mix.chunk();
                ColorAnalyzer.Frame f = analyzer.feed(t, pcm, 0, pcm.length);
                if (f != null && sec >= fromSecond) {
                    double h = hueOf(f.primary);
                    min = Math.min(min, h);
                    max = Math.max(max, h);
                }
            }
        }
        return new double[]{min, max};
    }

    @Test
    public void musicThatChangesOnlyALittleStillUsesAWideRangeOfHues() {
        // two sounds that are close on the frequency axis: an absolute mapping gives yellow and yellow-green for both
        Mix a = new Mix(new double[]{500, 0.3}, new double[]{1000, 0.2});
        Mix b = new Mix(new double[]{300, 0.3}, new double[]{600, 0.2});

        double[] range = hueRange(a, b, 120, 60);

        assertTrue("the hues of the last minute: " + range[0] + " to " + range[1], range[1] - range[0] >= 110);
    }

    @Test
    public void aLongSteadySoundDoesNotJitter() {
        Mix steady = new Mix(new double[]{500, 0.3}, new double[]{1000, 0.2});

        double[] range = hueRange(steady, steady, 120, 60);

        assertTrue("the hues of a steady sound: " + range[0] + " to " + range[1], range[1] - range[0] <= 25);
    }

    @Test
    public void aLouderSignalIsBrighterThanAQuietOne() {
        int[] loud = run(new ColorAnalyzer(RATE), new Tone(440, 0.8), 100, 0).primary;
        int[] quiet = run(new ColorAnalyzer(RATE), new Tone(440, 0.02), 100, 0).primary;

        assertTrue(luminance(loud) > luminance(quiet) * 1.5);
    }

    @Test
    public void silenceIsDarkAndNeverBreaks() {
        ColorAnalyzer.Frame f = run(new ColorAnalyzer(RATE), new Tone(440, 0.0), 100, 0);

        assertNotNull(f);
        assertRgb(f.primary);
        assertTrue("dark", luminance(f.primary) < 0.2);
    }

    @Test
    public void everyColourIsAValidRgbAndTheTextIsReadableOnItsBackground() {
        for (double hz : new double[]{40, 90, 200, 440, 1000, 2500, 6000, 12000}) {
            for (double amplitude : new double[]{0.0, 0.01, 0.1, 0.5, 1.0}) {
                ColorAnalyzer.Frame f = run(new ColorAnalyzer(RATE), new Tone(hz, amplitude), 60, 0);
                assertNotNull(f);
                for (int[] c : new int[][]{f.backgroundDark, f.backgroundLight, f.primary, f.accent, f.onDark, f.onLight}) {
                    assertRgb(c);
                }
                assertTrue("on dark " + hz + "/" + amplitude, contrast(f.onDark, f.backgroundDark) >= 7);
                assertTrue("on light " + hz + "/" + amplitude, contrast(f.onLight, f.backgroundLight) >= 7);
            }
        }
    }

    @Test
    public void theColourDoesNotJumpFromOneFrameToTheNext() {
        ColorAnalyzer analyzer = new ColorAnalyzer(RATE);
        Tone bass = new Tone(60, 0.6);
        run(analyzer, bass, 100, 0);
        Tone treble = new Tone(6000, 0.6);
        double before = hueOf(run(analyzer, bass, 10, 2_000_000L).primary);
        ColorAnalyzer.Frame after = null;
        for (int i = 0; i < 8; i++) { // 160 ms: about one frame of the new sound
            byte[] pcm = treble.chunk();
            ColorAnalyzer.Frame f = analyzer.feed(3_000_000L + i * 20_000L, pcm, 0, pcm.length);
            if (f != null) {
                after = f;
                break;
            }
        }
        assertNotNull(after);
        assertTrue("moved but not all the way: " + before + " to " + hueOf(after.primary),
                Math.abs(hueOf(after.primary) - before) < 150);
    }

    @Test
    public void anOddSizedOrTruncatedChunkIsReadAsWholeFramesAndNothingThrows() {
        ColorAnalyzer analyzer = new ColorAnalyzer(RATE);
        byte[] pcm = new byte[3841];
        for (int i = 0; i < 20; i++) {
            analyzer.feed(i * 20_000L, pcm, 0, pcm.length);
            analyzer.feed(i * 20_000L, pcm, 0, 3);
            analyzer.feed(i * 20_000L, pcm, 0, 0);
        }
        assertNull("no input of a size below a frame makes a frame by itself", analyzer.feed(0, new byte[2], 0, 2));
    }

    @Test
    public void otherRatesWork() {
        for (int rate : new int[]{8000, 11025, 44100, 96000}) {
            ColorAnalyzer analyzer = new ColorAnalyzer(rate);
            int frames = rate / 50;
            byte[] pcm = new byte[frames * 4];
            for (int i = 0; i < frames; i++) {
                short v = (short) (9000 * Math.sin(2 * Math.PI * 300.0 * i / rate));
                pcm[4 * i] = (byte) v;
                pcm[4 * i + 1] = (byte) (v >> 8);
                pcm[4 * i + 2] = pcm[4 * i];
                pcm[4 * i + 3] = pcm[4 * i + 1];
            }
            ColorAnalyzer.Frame last = null;
            for (int i = 0; i < 40; i++) {
                ColorAnalyzer.Frame f = analyzer.feed(i * 20_000L, pcm, 0, pcm.length);
                if (f != null) {
                    last = f;
                }
            }
            assertNotNull("rate " + rate, last);
            assertRgb(last.primary);
        }
    }

    @Test
    public void resetForgetsTheSmoothing() {
        ColorAnalyzer analyzer = new ColorAnalyzer(RATE);
        run(analyzer, new Tone(6000, 0.9), 100, 0);
        analyzer.reset();
        ColorAnalyzer.Frame f = run(analyzer, new Tone(60, 0.6), 30, 0);
        assertTrue("warm again at once", hueOf(f.primary) < 60 || hueOf(f.primary) > 330);
    }

    private static int[] tunedPrimary(ColorTuning tuning, double amplitude) {
        ColorAnalyzer analyzer = new ColorAnalyzer(RATE);
        analyzer.setTuning(tuning);
        return run(analyzer, new Tone(440, amplitude), 100, 0).primary;
    }

    @Test
    public void noOffsetAndTheDefaultSwingLeaveThePaletteAsItWas() {
        ColorAnalyzer plain = new ColorAnalyzer(RATE);
        ColorAnalyzer tuned = new ColorAnalyzer(RATE);
        tuned.setTuning(new ColorTuning(0, 0, 0, 70));
        ColorAnalyzer.Frame a = run(plain, new Tone(440, 0.3), 100, 0);
        ColorAnalyzer.Frame b = run(tuned, new Tone(440, 0.3), 100, 0);

        assertArrayEquals(a.primary, b.primary);
        assertArrayEquals(a.accent, b.accent);
        assertArrayEquals(a.backgroundDark, b.backgroundDark);
        assertArrayEquals(a.backgroundLight, b.backgroundLight);
        assertArrayEquals(a.onDark, b.onDark);
        assertArrayEquals(a.onLight, b.onLight);
    }

    @Test
    public void anOffsetAddsItsBaseColourToTheColour() {
        int[] plain = tunedPrimary(ColorTuning.DEFAULT, 0.05);
        int[] red = tunedPrimary(new ColorTuning(100, 0, 0, 70), 0.05);
        int[] blue = tunedPrimary(new ColorTuning(0, 0, 50, 70), 0.05);

        assertEquals(255, red[0]);
        assertEquals(plain[1], red[1]);
        assertEquals(plain[2], red[2]);
        assertEquals(plain[0], blue[0]);
        assertTrue("half of blue is added: " + plain[2] + " to " + blue[2], blue[2] >= Math.min(255, plain[2] + 127));
    }

    @Test
    public void theTextStaysReadableWhateverTheTuning() {
        int[][] tunings = {{100, 100, 100, 100}, {100, 0, 0, 0}, {0, 100, 0, 100}, {0, 0, 100, 30}, {50, 50, 50, 70}};
        for (int[] t : tunings) {
            for (double hz : new double[]{60, 440, 6000}) {
                for (double amplitude : new double[]{0.0, 0.05, 0.8}) {
                    ColorAnalyzer analyzer = new ColorAnalyzer(RATE);
                    analyzer.setTuning(new ColorTuning(t[0], t[1], t[2], t[3]));
                    ColorAnalyzer.Frame f = run(analyzer, new Tone(hz, amplitude), 60, 0);
                    for (int[] c : new int[][]{f.backgroundDark, f.backgroundLight, f.primary, f.accent, f.onDark, f.onLight}) {
                        assertRgb(c);
                    }
                    String where = java.util.Arrays.toString(t) + " " + hz + "/" + amplitude;
                    assertTrue("on dark " + where, contrast(f.onDark, f.backgroundDark) >= 7);
                    assertTrue("on light " + where, contrast(f.onLight, f.backgroundLight) >= 7);
                }
            }
        }
    }

    @Test
    public void withoutSwingTheLoudnessDoesNotMoveTheBrightness() {
        double quiet = luminance(tunedPrimary(new ColorTuning(0, 0, 0, 0), 0.02));
        double loud = luminance(tunedPrimary(new ColorTuning(0, 0, 0, 0), 0.8));

        assertEquals(loud, quiet, loud * 0.15);
    }

    @Test
    public void aLargerSwingMakesQuietMusicDarkerAndLoudMusicStaysBright() {
        double quietOriginal = luminance(tunedPrimary(new ColorTuning(0, 0, 0, 70), 0.02));
        double quietFull = luminance(tunedPrimary(new ColorTuning(0, 0, 0, 100), 0.02));
        double loudOriginal = luminance(tunedPrimary(new ColorTuning(0, 0, 0, 70), 0.8));
        double loudFull = luminance(tunedPrimary(new ColorTuning(0, 0, 0, 100), 0.8));

        assertTrue("quiet is darker: " + quietFull + " < " + quietOriginal, quietFull < quietOriginal);
        assertEquals(loudOriginal, loudFull, loudOriginal * 0.2);
    }
}
