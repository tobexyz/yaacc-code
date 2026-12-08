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
package de.yaacc.sendspin.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import de.yaacc.sendspin.control.ColorTuning;

/**
 * The colours of the visualizer screen: the bars of the spectrum take a hue from their place on the frequency axis, their brightness follows their
 * level as the colours of the colour role do, and the red, green and blue offsets and the swing of the colour settings tune them. Plain JVM.
 */
public class VisualizerPaletteTest {

    private static int r(int argb) {
        return (argb >> 16) & 0xFF;
    }

    private static int g(int argb) {
        return (argb >> 8) & 0xFF;
    }

    private static int b(int argb) {
        return argb & 0xFF;
    }

    private static int brightness(int argb) {
        return Math.max(r(argb), Math.max(g(argb), b(argb)));
    }

    private static final ColorTuning DEFAULT = ColorTuning.DEFAULT;

    @Test
    public void everyColourIsOpaque() {
        assertEquals(0xFF, VisualizerPalette.bar(3, 32, 0.5f, DEFAULT) >>> 24);
        assertEquals(0xFF, VisualizerPalette.pulse(0.5f, 0.5f, DEFAULT) >>> 24);
        assertEquals(0xFF, VisualizerPalette.flash(DEFAULT) >>> 24);
    }

    @Test
    public void theLowBandsAreWarmAndTheHighBandsAreCool() {
        int bass = VisualizerPalette.bar(0, 32, 1f, DEFAULT);
        int treble = VisualizerPalette.bar(31, 32, 1f, DEFAULT);
        assertTrue("the lowest band is red: " + Integer.toHexString(bass), r(bass) > g(bass) && r(bass) > b(bass));
        assertTrue("the highest band is blue or violet: " + Integer.toHexString(treble), b(treble) > r(treble) && b(treble) > g(treble));
    }

    @Test
    public void theMiddleOfTheRangeIsGreenToYellowNotBlue() {
        int middle = VisualizerPalette.bar(16, 33, 1f, DEFAULT);
        assertTrue("warm colours are not rare (the hues bend towards red): " + Integer.toHexString(middle), g(middle) > b(middle));
    }

    @Test
    public void neighbouringBandsDifferAndTheHueNeverGoesBack() {
        int previousHue = -1;
        for (int band = 0; band < 16; band++) {
            int c = VisualizerPalette.bar(band, 16, 1f, DEFAULT);
            if (band > 0) {
                assertNotEquals(VisualizerPalette.bar(band - 1, 16, 1f, DEFAULT), c);
            }
            int hue = hueOf(c);
            assertTrue("hue " + hue + " after " + previousHue, hue >= previousHue);
            previousHue = hue;
        }
    }

    /** The hue in degrees of a colour (for the order of the bands). */
    private static int hueOf(int argb) {
        float[] hsv = new float[3];
        int r = r(argb), g = g(argb), b = b(argb);
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        float h;
        if (d == 0) {
            h = 0;
        } else if (max == r) {
            h = 60f * (((g - b) / d) % 6);
        } else if (max == g) {
            h = 60f * ((b - r) / d + 2);
        } else {
            h = 60f * ((r - g) / d + 4);
        }
        return Math.round(h < 0 ? h + 360 : h);
    }

    @Test
    public void aLouderBarIsBrighter() {
        int quiet = VisualizerPalette.bar(5, 32, 0.1f, DEFAULT);
        int loud = VisualizerPalette.bar(5, 32, 1f, DEFAULT);
        assertTrue(brightness(loud) > brightness(quiet));
        assertTrue("a quiet bar is dim, not black", brightness(quiet) > 30);
    }

    @Test
    public void withoutSwingTheBrightnessDoesNotFollowTheLevel() {
        ColorTuning noSwing = new ColorTuning(0, 0, 0, 0);
        assertEquals(VisualizerPalette.bar(5, 32, 1f, noSwing), VisualizerPalette.bar(5, 32, 0.1f, noSwing));
    }

    @Test
    public void aFullSwingGoesFromNearlyBlackToFull() {
        ColorTuning full = new ColorTuning(0, 0, 0, 100);
        assertTrue(brightness(VisualizerPalette.bar(5, 32, 0f, full)) < 10);
        assertTrue(brightness(VisualizerPalette.bar(5, 32, 1f, full)) > 200);
    }

    @Test
    public void theOffsetsOfTheBaseColoursAreAddedAndStopAtFull() {
        int plain = VisualizerPalette.bar(0, 32, 1f, DEFAULT);
        int blue = VisualizerPalette.bar(0, 32, 1f, new ColorTuning(0, 0, 100, 70));
        assertEquals(r(plain), r(blue));
        assertEquals(g(plain), g(blue));
        assertEquals("the blue channel is at full", 255, b(blue));
        int half = VisualizerPalette.bar(0, 32, 1f, new ColorTuning(0, 0, 50, 70));
        assertEquals(Math.min(255, b(plain) + 128), b(half));
    }

    @Test
    public void aQuietBarGetsLighterWithAnOffsetWhichIsTheFixForADarkScreen() {
        int dark = VisualizerPalette.bar(5, 32, 0f, DEFAULT);
        int lifted = VisualizerPalette.bar(5, 32, 0f, new ColorTuning(40, 40, 40, 70));
        assertTrue(brightness(lifted) > brightness(dark));
    }

    @Test
    public void theCentroidIsWhereTheEnergySits() {
        assertEquals(0.0f, VisualizerPalette.centroid(new int[]{60000, 0, 0, 0}), 1e-6f);
        assertEquals(1.0f, VisualizerPalette.centroid(new int[]{0, 0, 0, 60000}), 1e-6f);
        assertEquals(0.5f, VisualizerPalette.centroid(new int[]{0, 30000, 30000, 0}), 1e-6f);
        assertEquals("silence is the middle", 0.5f, VisualizerPalette.centroid(new int[]{0, 0, 0}), 0f);
        assertEquals("no bands is the middle", 0.5f, VisualizerPalette.centroid(null), 0f);
        assertEquals("one band is the start", 0.0f, VisualizerPalette.centroid(new int[]{5}), 0f);
    }

    @Test
    public void thePulseColourFollowsTheCentroidAndTheLevel() {
        int bass = VisualizerPalette.pulse(1f, 0f, DEFAULT);
        int treble = VisualizerPalette.pulse(1f, 1f, DEFAULT);
        assertTrue(r(bass) > b(bass));
        assertTrue(b(treble) > r(treble));
        assertTrue(brightness(VisualizerPalette.pulse(1f, 0.5f, DEFAULT)) > brightness(VisualizerPalette.pulse(0.1f, 0.5f, DEFAULT)));
        assertEquals(0xFF, VisualizerPalette.pulse(0.3f, 0.3f, DEFAULT) >>> 24);
    }

    @Test
    public void aLevelOutsideTheRangeIsKept() {
        assertEquals(VisualizerPalette.bar(2, 8, 1f, DEFAULT), VisualizerPalette.bar(2, 8, 7f, DEFAULT));
        assertEquals(VisualizerPalette.bar(2, 8, 0f, DEFAULT), VisualizerPalette.bar(2, 8, -3f, DEFAULT));
        assertEquals(VisualizerPalette.pulse(1f, 0.4f, DEFAULT), VisualizerPalette.pulse(9f, 0.4f, DEFAULT));
    }

    @Test
    public void oneBandOrNoneIsSafe() {
        VisualizerPalette.bar(0, 1, 0.5f, DEFAULT);
        VisualizerPalette.bar(0, 0, 0.5f, DEFAULT);
        VisualizerPalette.bar(5, 3, 0.5f, DEFAULT); // a band beyond the count: the end of the range
        assertEquals(VisualizerPalette.bar(2, 3, 1f, DEFAULT), VisualizerPalette.bar(5, 3, 1f, DEFAULT));
    }

    @Test
    public void theFlashIsLightAndFollowsTheOffsets() {
        int flash = VisualizerPalette.flash(DEFAULT);
        assertTrue(brightness(flash) > 230);
        int tinted = VisualizerPalette.flash(new ColorTuning(0, 0, 100, 70));
        assertEquals(255, b(tinted));
    }

    private static final VisualizerPalette.Theme RED_TO_BLUE = new VisualizerPalette.Theme(new int[]{255, 20, 20}, new int[]{20, 20, 255});

    @Test
    public void withoutAThemeTheBarsKeepTheSpectrumColours() {
        assertEquals(VisualizerPalette.bar(5, 32, 0.7f, DEFAULT), VisualizerPalette.bar(5, 32, 0.7f, DEFAULT, null));
        assertEquals(VisualizerPalette.pulse(0.7f, 0.3f, DEFAULT), VisualizerPalette.pulse(0.7f, 0.3f, DEFAULT, null));
    }

    @Test
    public void withAThemeTheBarsRunFromThePrimaryToTheAccentColour() {
        int low = VisualizerPalette.bar(0, 32, 1f, DEFAULT, RED_TO_BLUE);
        int high = VisualizerPalette.bar(31, 32, 1f, DEFAULT, RED_TO_BLUE);
        int middle = VisualizerPalette.bar(16, 32, 1f, DEFAULT, RED_TO_BLUE);
        assertTrue("the lowest band has the primary colour", r(low) > b(low) + 100);
        assertTrue("the highest band has the accent", b(high) > r(high) + 100);
        assertTrue("between them both colours are in it", r(middle) > 60 && b(middle) > 60);
    }

    @Test
    public void aThemedBarIsBrighterTheLouderItIs() {
        assertTrue(brightness(VisualizerPalette.bar(8, 32, 1f, DEFAULT, RED_TO_BLUE)) > brightness(VisualizerPalette.bar(8, 32, 0.1f, DEFAULT, RED_TO_BLUE)));
        assertEquals(0xFF, VisualizerPalette.bar(8, 32, 0.5f, DEFAULT, RED_TO_BLUE) >>> 24);
    }

    @Test
    public void theThemedPulseFollowsTheCentroidAndTheOffsetsStillApply() {
        int low = VisualizerPalette.pulse(1f, 0f, DEFAULT, RED_TO_BLUE);
        int high = VisualizerPalette.pulse(1f, 1f, DEFAULT, RED_TO_BLUE);
        assertTrue(r(low) > b(low));
        assertTrue(b(high) > r(high));
        assertEquals(255, g(VisualizerPalette.bar(8, 32, 1f, new ColorTuning(0, 100, 0, 70), RED_TO_BLUE)));
    }

    @Test
    public void aThemeThatIsNotUsableIsNoTheme() {
        assertEquals(null, VisualizerPalette.Theme.of(null, new int[]{1, 2, 3}));
        assertEquals(null, VisualizerPalette.Theme.of(new int[]{1, 2}, new int[]{1, 2, 3}));
        assertTrue(VisualizerPalette.Theme.of(new int[]{1, 2, 3}, new int[]{4, 5, 6}) != null);
    }
}
