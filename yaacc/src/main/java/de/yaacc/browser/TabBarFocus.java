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
 * The key up of a remote control in the classic layout (issue 350). The focus search of Android takes the views in the column above the focused view first. The tab bar is a
 * short strip in the middle of a wide screen, so from a button at the right edge of a page the search skips it and lands on the Exit button of the action bar: the tabs could not
 * be reached. The key goes to the selected tab instead when the search would leave the page for anything but the tab bar.
 */
final class TabBarFocus {

    private TabBarFocus() {
    }

    /**
     * @param focusInPage  the focus is on a view of the page (the pager)
     * @param nextInPage   the normal focus search for the key up finds a view of the page
     * @param nextInTabs   the normal focus search for the key up finds a tab or the tab bar
     * @return true if the key up is to go to the selected tab
     */
    static boolean redirectUp(boolean focusInPage, boolean nextInPage, boolean nextInTabs) {
        return focusInPage && !nextInPage && !nextInTabs;
    }

    /**
     * The keys left and right inside a page. When the focus search finds no view of the page, the pager (a horizontal list of pages) scrolls to the neighbour page and the focus is
     * lost: the D-pad test found it at the right edge of the server list and the receiver list and at the left edge of the content and player page. Such a key does nothing instead.
     *
     * @param focusInPage the focus is on a view of the page (the pager)
     * @param nextInPage  the focus search for the key finds a view of the same page
     * @return true if the key is to be consumed
     */
    static boolean keepSideKeyInPage(boolean focusInPage, boolean nextInPage) {
        return focusInPage && !nextInPage;
    }

    /** @return the tab that takes the focus: the selected one, kept within the tabs, or -1 if there is none */
    static int tabIndex(int selected, int tabCount) {
        if (tabCount <= 0) {
            return -1;
        }
        return Math.max(0, Math.min(selected, tabCount - 1));
    }
}
