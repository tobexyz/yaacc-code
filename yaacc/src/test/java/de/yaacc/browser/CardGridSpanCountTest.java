/*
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
package de.yaacc.browser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Red-phase (TDD) tests for the card grid view's
 * {@link CardGridSpanCount} utility, written before the implementation.
 * <p>
 * {@code CardGridSpanCount} is deliberately pure JDK (no {@code android.*}
 * imports) so it can be unit-tested on the JVM without Robolectric or any
 * Android framework dependency - see
 * {@code de.yaacc.upnp.server.contentdirectory.SortSupport} for the same
 * precedent elsewhere in this project.
 * <p>
 * Pixel values below are derived from a documented dp-&gt;px density
 * assumption rather than unexplained magic numbers: at 2x density,
 * 1dp = 2px, so 160dp = 320px.
 */
public class CardGridSpanCountTest {

    // Target card width used throughout: 160dp at 2x density = 320px.
    private static final int TARGET_CARD_WIDTH_PX = 320;

    @Test
    public void narrowPhonePortraitWidthYieldsExactlyTwo() {
        // A typical phone portrait width at 2x density, e.g. 360dp = 720px.
        // 720 / 320 = 2 (floor), matching the "2 per row on a normal phone
        // in portrait" goal of the card grid view.
        int availableWidthPx = 720;

        int spanCount = CardGridSpanCount.computeSpanCount(availableWidthPx, TARGET_CARD_WIDTH_PX);

        assertEquals(2, spanCount);
    }

    @Test
    public void widthJustUnderThreeCardsStillYieldsTwoFloorNotRound() {
        // Just under 3 * targetCardWidthPx (3 * 320 = 960) should still
        // floor down to 2, not round up to 3.
        int availableWidthPx = 959;

        int spanCount = CardGridSpanCount.computeSpanCount(availableWidthPx, TARGET_CARD_WIDTH_PX);

        assertEquals(2, spanCount);
    }

    @Test
    public void wideTabletWidthYieldsMoreThanTwo() {
        // A 10" tablet landscape width at 2x density, e.g. 1280dp = 2560px.
        // 2560 / 320 = 8, well above the 2-column floor.
        int availableWidthPx = 2560;

        int spanCount = CardGridSpanCount.computeSpanCount(availableWidthPx, TARGET_CARD_WIDTH_PX);

        assertTrue("expected more than 2 columns on a wide/tablet width", spanCount > 2);
        assertEquals(8, spanCount);
    }

    @Test
    public void widthSmallerThanTargetCardWidthStillReturnsTwo() {
        // Multi-window/split-screen can shrink available width below a
        // single target card width (e.g. 100dp = 200px); the span count
        // must never drop below the 2-column floor.
        int availableWidthPx = 200;

        int spanCount = CardGridSpanCount.computeSpanCount(availableWidthPx, TARGET_CARD_WIDTH_PX);

        assertEquals(2, spanCount);
    }

    // ---- the card width that fits the visible height (issue 350: in landscape a 160dp card is taller than the list and its buttons are never in view)

    private static final float DENSITY_2X = 2f;

    @Test
    public void aTallListKeepsTheFullCardWidth() {
        // portrait: 600dp of list, the card is 160 + 118 = 278dp: it fits, the width stays 160dp = 320px
        assertEquals(320, CardGridSpanCount.targetCardWidthPx(1200, DENSITY_2X, 1f));
    }

    @Test
    public void aLandscapePhoneGetsSmallerCardsSoThatTheWholeCardFits() {
        // the owner's phone: about 230dp of list. The chrome (title of two lines, margins, the buttons, the padding) is 118dp at font scale 1:
        // 230 - 118 = 112dp = 224px at 2x
        assertEquals(224, CardGridSpanCount.targetCardWidthPx(460, DENSITY_2X, 1f));
    }

    @Test
    public void theCardWithItsChromeFitsTheListWheneverTheWidthIsNotAtItsLimits() {
        for (float fontScale : new float[]{0.85f, 1f, 1.3f, 1.5f}) {
            for (float density : new float[]{1.5f, 2f, 2.75f, 3.5f}) {
                for (int heightDp = 150; heightDp <= 700; heightDp += 10) {
                    int heightPx = Math.round(heightDp * density);
                    int width = CardGridSpanCount.targetCardWidthPx(heightPx, density, fontScale);
                    float minPx = CardGridSpanCount.MIN_CARD_WIDTH_DP * density;
                    float maxPx = CardGridSpanCount.MAX_CARD_WIDTH_DP * density;
                    assertTrue("not above the maximum", width <= Math.ceil(maxPx));
                    assertTrue("not below the minimum", width >= Math.floor(minPx));
                    if (width > Math.ceil(minPx) && width < Math.floor(maxPx)) {
                        double chrome = (CardGridSpanCount.CHROME_FIXED_DP + CardGridSpanCount.TITLE_LINES_SP * fontScale) * density;
                        assertTrue("card " + (width + chrome) + "px fits " + heightPx + "px (density " + density + ", font " + fontScale + ")",
                                width + chrome <= heightPx + 1);
                    }
                }
            }
        }
    }

    @Test
    public void aVeryShortListStopsAtTheMinimumWidth() {
        // split screen: 100dp of list; the cards stay usable at 96dp = 192px (their buttons may be partly out of view)
        assertEquals(192, CardGridSpanCount.targetCardWidthPx(200, DENSITY_2X, 1f));
    }

    @Test
    public void aLargerFontMakesTheCardsSmallerBecauseTheTitleIsTaller() {
        int normal = CardGridSpanCount.targetCardWidthPx(460, DENSITY_2X, 1f);
        int large = CardGridSpanCount.targetCardWidthPx(460, DENSITY_2X, 1.3f);
        assertTrue(large < normal);
        // 230 - (76 + 42 * 1.3) = 99.4dp = 198.8px
        assertEquals(199, large, 1);
    }

    @Test
    public void theWidthGrowsWithTheHeightAndNeverShrinks() {
        int last = 0;
        for (int heightPx = 100; heightPx <= 2000; heightPx += 25) {
            int width = CardGridSpanCount.targetCardWidthPx(heightPx, DENSITY_2X, 1f);
            assertTrue(width >= last);
            last = width;
        }
    }

    @Test
    public void anUnknownHeightGivesTheFullWidth() {
        // before the first layout the list has no height: the grid starts with the full width and corrects itself at the first layout
        assertEquals(320, CardGridSpanCount.targetCardWidthPx(0, DENSITY_2X, 1f));
        assertEquals(320, CardGridSpanCount.targetCardWidthPx(-5, DENSITY_2X, 1f));
    }

    @Test
    public void theSameDpHeightGivesTheSameDpWidthAtAnyDensity() {
        assertEquals(224 * 3 / 2, CardGridSpanCount.targetCardWidthPx(690, 3f, 1f), 1);
    }

    @Test
    public void smallerCardsMeanMoreColumnsOnTheSameWidth() {
        // 1000px wide list at 2x: 8 columns of 112dp (224px) instead of 3 of 160dp
        int full = CardGridSpanCount.computeSpanCount(1000, 320);
        int fit = CardGridSpanCount.computeSpanCount(1000, CardGridSpanCount.targetCardWidthPx(460, DENSITY_2X, 1f));
        assertTrue(fit > full);
        assertEquals(4, fit);
    }
}
