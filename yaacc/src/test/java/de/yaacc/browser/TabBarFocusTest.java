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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The key up in the classic layout (issue 350): the focus search of Android takes the views in the column above the focused view first, so from a button at the right edge
 * of a page it skips the short tab bar and lands on the Exit button of the action bar (found by the D-pad test on Waydroid). The rule: the key goes to the selected tab when it
 * starts in the page and the normal search would leave the page for anything but the tab bar.
 */
public class TabBarFocusTest {

    @Test
    public void upFromThePageThatWouldJumpOverTheTabBarGoesToTheTabBar() {
        assertTrue(TabBarFocus.redirectUp(true, false, false));
    }

    @Test
    public void upInsideThePageStaysInThePage() {
        assertFalse(TabBarFocus.redirectUp(true, true, false));
    }

    @Test
    public void upThatFindsTheTabBarItselfIsLeftAlone() {
        assertFalse(TabBarFocus.redirectUp(true, false, true));
    }

    @Test
    public void upFromOutsideThePageIsLeftAlone() {
        // the tab bar, the action bar: the normal search decides
        assertFalse(TabBarFocus.redirectUp(false, false, false));
        assertFalse(TabBarFocus.redirectUp(false, true, false));
        assertFalse(TabBarFocus.redirectUp(false, false, true));
    }

    @Test
    public void upFromThePageThatFindsNothingStillGoesToTheTabBar() {
        // no view above at all: the key would do nothing, the tab bar is better (the same call: neither in the page nor in the tab bar)
        assertTrue(TabBarFocus.redirectUp(true, false, false));
    }

    @Test
    public void theSelectedTabIsChosenWithinTheTabs() {
        assertTrue(TabBarFocus.tabIndex(0, 4) == 0);
        assertTrue(TabBarFocus.tabIndex(3, 4) == 3);
        assertTrue(TabBarFocus.tabIndex(-1, 4) == 0);   // nothing selected yet
        assertTrue(TabBarFocus.tabIndex(9, 4) == 3);    // out of range: the last tab
        assertTrue(TabBarFocus.tabIndex(0, 0) == -1);   // no tabs
    }

    @Test
    public void aSideKeyThatFindsNothingInThePageIsKeptInThePage() {
        // the pager would scroll to the next page and the focus would be lost (found by the D-pad test on Waydroid): the key does nothing instead
        assertTrue(TabBarFocus.keepSideKeyInPage(true, false));
    }

    @Test
    public void aSideKeyThatFindsAViewInThePageGoesOnNormally() {
        assertFalse(TabBarFocus.keepSideKeyInPage(true, true));
    }

    @Test
    public void aSideKeyFromOutsideThePageIsLeftAlone() {
        // the tab bar: left and right move between the tabs
        assertFalse(TabBarFocus.keepSideKeyInPage(false, false));
        assertFalse(TabBarFocus.keepSideKeyInPage(false, true));
    }
}
