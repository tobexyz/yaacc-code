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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.ProgressBar;

import androidx.recyclerview.widget.RecyclerView;

import org.fourthline.cling.support.model.DIDLObject;
import org.fourthline.cling.support.model.container.Container;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.yaacc.upnp.UpnpClient;

/**
 * The remote control focus of a folder that was loaded (issue 350): {@link BrowseContentItemAdapter#applyPendingFocus()} takes the focus to the
 * row that {@link FocusTarget} names, only in the non-touch mode, once per request.
 */
public class BrowseContentItemAdapterFocusTest {

    private RecyclerView recyclerView;
    private BrowseContentItemAdapter adapter;

    @Before
    public void setUp() {
        Context context = mock(Context.class);
        SharedPreferences preferences = mock(SharedPreferences.class);
        when(context.getSharedPreferences(anyString(), anyInt())).thenReturn(preferences);
        when(preferences.getBoolean(any(), anyBoolean())).thenAnswer(i -> i.getArgument(1));
        when(preferences.getString(any(), any())).thenAnswer(i -> i.getArgument(1));
        SharedPreferences.Editor editor = mock(SharedPreferences.Editor.class);
        when(preferences.edit()).thenReturn(editor);
        when(editor.putBoolean(any(), anyBoolean())).thenReturn(editor);
        ContentListFragment fragment = mock(ContentListFragment.class);
        when(fragment.getContext()).thenReturn(context);
        when(fragment.getActivity()).thenReturn(null);
        recyclerView = mock(RecyclerView.class);
        when(recyclerView.getContext()).thenReturn(context);
        when(recyclerView.isAttachedToWindow()).thenReturn(true);
        when(recyclerView.isInTouchMode()).thenReturn(false);
        adapter = BrowseContentItemAdapterSortTest.newAdapter(fragment, recyclerView, mock(UpnpClient.class), mock(ProgressBar.class));
    }

    private void rows(int count) {
        List<DIDLObject> folders = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            folders.add(new Container("c" + i, "0", "Folder " + i, "creator", (DIDLObject.Class) null, 0));
        }
        adapter.addAll(folders);
    }

    /** A row of the list: the view that would get the focus. */
    private View laidOutRow(int position) {
        View itemView = mock(View.class);
        RecyclerView.ViewHolder holder = new RecyclerView.ViewHolder(itemView) {
        };
        when(recyclerView.findViewHolderForAdapterPosition(position)).thenReturn(holder);
        return itemView;
    }

    @Test
    public void enteringAFolderFocusesItsFirstRow() {
        rows(5);
        View first = laidOutRow(0);
        adapter.requestFocusAfterLoad(FocusTarget.Reason.ENTER_FOLDER, -1);
        adapter.applyPendingFocus();
        verify(first).requestFocus();
    }

    @Test
    public void goingBackFocusesTheFolderThatWasLeft() {
        rows(10);
        View left = laidOutRow(6);
        View first = laidOutRow(0);
        adapter.requestFocusAfterLoad(FocusTarget.Reason.BACK_TO_FOLDER, 6);
        adapter.applyPendingFocus();
        verify(left).requestFocus();
        verify(first, never()).requestFocus();
    }

    @Test
    public void aTouchScreenUserSeesNoFocus() {
        rows(5);
        when(recyclerView.isInTouchMode()).thenReturn(true);
        View first = laidOutRow(0);
        adapter.requestFocusAfterLoad(FocusTarget.Reason.ENTER_FOLDER, -1);
        adapter.applyPendingFocus();
        verify(first, never()).requestFocus();
        assertFalse(adapter.hasPendingFocus()); // and it is used up
    }

    @Test
    public void theRequestIsUsedUpByTheFirstLoad() {
        rows(5);
        View first = laidOutRow(0);
        adapter.requestFocusAfterLoad(FocusTarget.Reason.ENTER_FOLDER, -1);
        adapter.applyPendingFocus();
        adapter.applyPendingFocus(); // a later chunk, a sort, the network coming back: nothing moves
        verify(first, times(1)).requestFocus();
    }

    @Test
    public void withoutARequestTheFocusStaysWhereItIs() {
        rows(5);
        View first = laidOutRow(0);
        adapter.applyPendingFocus();
        verify(first, never()).requestFocus();
    }

    @Test
    public void aLoadThatIsCancelledTakesItsRequestWithIt() {
        rows(5);
        adapter.requestFocusAfterLoad(FocusTarget.Reason.ENTER_FOLDER, -1);
        assertTrue(adapter.hasPendingFocus());
        adapter.cancelRunningTasks();
        assertFalse(adapter.hasPendingFocus());
    }

    @Test
    public void anEmptyFolderGetsNoFocus() {
        View first = laidOutRow(0);
        adapter.requestFocusAfterLoad(FocusTarget.Reason.ENTER_FOLDER, -1);
        adapter.applyPendingFocus();
        verify(first, never()).requestFocus();
    }

    @Test
    public void aRowThatIsNotLaidOutYetIsScrolledToAndWaitedFor() {
        rows(30);
        when(recyclerView.findViewHolderForAdapterPosition(20)).thenReturn(null);
        adapter.requestFocusAfterLoad(FocusTarget.Reason.BACK_TO_FOLDER, 20);
        adapter.applyPendingFocus();
        verify(recyclerView).scrollToPosition(20);
        verify(recyclerView).post(any(Runnable.class));
    }

    @Test
    public void theWaitingRequestCanBeReadToAskForItAgain() {
        rows(5);
        adapter.requestFocusAfterLoad(FocusTarget.Reason.BACK_TO_FOLDER, 3);
        org.junit.Assert.assertEquals(FocusTarget.Reason.BACK_TO_FOLDER, adapter.pendingFocusReason());
        org.junit.Assert.assertEquals(3, adapter.pendingFocusRestorePosition());
    }
}
