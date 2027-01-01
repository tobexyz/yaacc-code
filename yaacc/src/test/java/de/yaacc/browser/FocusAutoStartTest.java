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
package de.yaacc.browser;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.view.View;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;

import de.yaacc.R;

/**
 * What the remote control focus does when the system sets a focus before the app does (issue 350, found by the D-pad test on a device):
 * the system focus of a screen that comes up is not the user's choice, a focus the user moved is.
 */
public class FocusAutoStartTest {

    @Test
    public void noFocusInTheListIsNotTheUsersChoice() {
        RecyclerView list = mock(RecyclerView.class);
        when(list.findFocus()).thenReturn(null);
        assertFalse(ServerListFragment.userMovedFocusInto(list));
    }

    @Test
    public void theListHoldingTheFocusItselfIsTheSystemsDefault() {
        RecyclerView list = mock(RecyclerView.class);
        when(list.findFocus()).thenReturn(list); // the screen came up again after back
        assertFalse(ServerListFragment.userMovedFocusInto(list));
    }

    @Test
    public void theRefreshButtonOfTheHeaderIsTheSystemsDefault() {
        RecyclerView list = mock(RecyclerView.class);
        View refresh = mock(View.class);
        when(refresh.getId()).thenReturn(R.id.sectionHeaderRefresh); // the first view that takes a focus when the window comes up
        when(list.findFocus()).thenReturn(refresh);
        assertFalse(ServerListFragment.userMovedFocusInto(list));
    }

    @Test
    public void aRowOrAnotherButtonWasChosenByTheUser() {
        RecyclerView list = mock(RecyclerView.class);
        View other = mock(View.class);
        when(other.getId()).thenReturn(R.id.browsePickFolder);
        when(list.findFocus()).thenReturn(other);
        assertTrue(ServerListFragment.userMovedFocusInto(list));
    }

    @Test
    public void aSecondLoadOfTheSameFolderKeepsTheFocusThatWaitsInTheAdapter() {
        assertTrue(ContentListFragment.keepsAdapterFocus(null, true));
    }

    @Test
    public void aNewRequestOfTheFragmentIsNotReplacedByTheOldOneOfTheAdapter() {
        assertFalse(ContentListFragment.keepsAdapterFocus(FocusTarget.Reason.BACK_TO_FOLDER, true));
    }

    @Test
    public void withNothingWaitingNothingIsKept() {
        assertFalse(ContentListFragment.keepsAdapterFocus(null, false));
        assertFalse(ContentListFragment.keepsAdapterFocus(FocusTarget.Reason.ENTER_FOLDER, false));
    }
}
