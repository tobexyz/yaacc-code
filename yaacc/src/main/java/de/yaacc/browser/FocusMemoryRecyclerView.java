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

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

/**
 * A list that gives the focus back to the row that had it (issue 350). The focus search of Android picks the row nearest to the view the focus comes
 * from; with a remote control that is a different row every time the user goes to the left panel or the bottom bar and back. A view that names this list
 * as its next focus ({@code nextFocusDown} and so on) gets the remembered row.
 */
public class FocusMemoryRecyclerView extends RecyclerView {

    private final ListFocusMemory memory = new ListFocusMemory();

    public FocusMemoryRecyclerView(@NonNull Context context) {
        super(context);
    }

    public FocusMemoryRecyclerView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public FocusMemoryRecyclerView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public void requestChildFocus(View child, View focused) {
        super.requestChildFocus(child, focused);
        memory.remember(getChildAdapterPosition(child));
    }

    @Override
    protected boolean onRequestFocusInDescendants(int direction, Rect previouslyFocusedRect) {
        Adapter<?> adapter = getAdapter();
        int target = memory.target(adapter == null ? 0 : adapter.getItemCount());
        if (target >= 0) {
            ViewHolder holder = findViewHolderForAdapterPosition(target);
            if (holder != null && holder.itemView.requestFocus(direction, previouslyFocusedRect)) {
                return true;
            }
        }
        return super.onRequestFocusInDescendants(direction, previouslyFocusedRect);
    }

    /** Another folder is shown: the remembered row does not belong to it. */
    public void forgetFocus() {
        memory.forget();
    }
}
