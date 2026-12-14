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

/**
 * Shared, Android-framework-free helper for computing a
 * {@code GridLayoutManager} span count from an available width and a
 * target card width, both in pixels.
 * <p>
 * Deliberately has no {@code android.*} imports - same testability
 * precedent as
 * {@code de.yaacc.upnp.server.contentdirectory.SortSupport} - so it can be
 * unit-tested on the plain JVM without Robolectric.
 */
public class CardGridSpanCount {

    private CardGridSpanCount() {
        // utility class
    }

    /**
     * Computes how many card columns fit in the given available width,
     * never fewer than 2 (so a very narrow or multi-window width still
     * gets a usable 2-column grid instead of collapsing to 1).
     *
     * @param availableWidthPx  the available width, in pixels (e.g. the
     *                          {@code RecyclerView}'s current width)
     * @param targetCardWidthPx the target width of a single card, in
     *                          pixels
     * @return the span count to pass to
     * {@code GridLayoutManager#setSpanCount(int)}, always &gt;= 2
     */
    public static int computeSpanCount(int availableWidthPx, int targetCardWidthPx) {
        return Math.max(2, availableWidthPx / targetCardWidthPx);
    }

    /** The widest card (dp): the target on a normal phone in portrait. */
    public static final int MAX_CARD_WIDTH_DP = 160;

    /** The narrowest card (dp): below this the album art and the title are too small to be of use. */
    public static final int MIN_CARD_WIDTH_DP = 96;

    /**
     * The height of a card that does not depend on the font (dp): the title's margins (10 + 10), the row of buttons (48), the padding of the card (2 + 2)
     * and 4 for the rounding and the lines of the grid.
     */
    public static final int CHROME_FIXED_DP = 76;

    /** The two lines of the title (sp: they grow with the font scale): a line of the Material medium text is about 21sp. */
    public static final int TITLE_LINES_SP = 42;

    /**
     * The target width of a card so that a whole card, with its title and its row of buttons, fits the height of the visible list (issue 350: in landscape a
     * card of 160dp is about 280dp tall, the list about 230dp, and the buttons were never in view). The card is a square image of this width plus a part that
     * does not depend on the width ({@link #CHROME_FIXED_DP} and the two lines of the title, which grow with the font), so the width is the height of the list
     * minus that part, between {@link #MIN_CARD_WIDTH_DP} and {@link #MAX_CARD_WIDTH_DP}. A tall list (portrait, a tablet) keeps the full width.
     *
     * @param visibleHeightPx the height of the list, in pixels; zero or less when it is not known yet (the full width then)
     * @param density         pixels per dp
     * @param fontScale       the scale of the font (the title is two lines of sp)
     * @return the target card width in pixels, for {@link #computeSpanCount(int, int)}
     */
    public static int targetCardWidthPx(int visibleHeightPx, float density, float fontScale) {
        double max = MAX_CARD_WIDTH_DP * (double) density;
        double min = MIN_CARD_WIDTH_DP * (double) density;
        if (visibleHeightPx <= 0) {
            return (int) Math.round(max);
        }
        double chrome = (CHROME_FIXED_DP + TITLE_LINES_SP * (double) fontScale) * density;
        double width = visibleHeightPx - chrome;
        return (int) Math.round(Math.max(min, Math.min(max, width)));
    }
}
