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
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.List;
import java.util.function.IntConsumer;

import de.yaacc.R;

/**
 * A short list to pick one entry from, as a bottom sheet in the look of the other sheets of the app (the device sheet, the Snapcast group
 * sheet): a title and rows with a text and an optional second line. It replaces the plain {@code AlertDialog#setItems} list, whose rows
 * are one line of stock text. The texts are plain text (a name from the network is cleaned by the caller). Thin Android glue: the words
 * of a row are {@link #describe} and {@link #hasSubtitle}, tested on the JVM.
 */
public final class ChoiceSheet {

    /** One entry: the title and an optional second line. */
    public static final class Choice {
        private final String title;
        private final String subtitle;

        public Choice(String title, String subtitle) {
            this.title = title;
            this.subtitle = subtitle;
        }

        public String title() {
            return title;
        }

        public String subtitle() {
            return subtitle;
        }
    }

    private ChoiceSheet() {
    }

    /** @return the text a screen reader says for a row: the title, and the second line after a comma if there is one */
    static String describe(String title, String subtitle) {
        String first = title == null ? "" : title;
        return hasSubtitle(subtitle) ? (first.isEmpty() ? subtitle : first + ", " + subtitle) : first;
    }

    static boolean hasSubtitle(String subtitle) {
        return subtitle != null && !subtitle.trim().isEmpty();
    }

    /**
     * Shows the sheet. The sheet ends with the choice; swiping it away or the back key chooses nothing.
     *
     * @param onChosen gets the position of the chosen entry in {@code choices}
     * @return the dialog (to dismiss it with the screen)
     */
    public static BottomSheetDialog show(Context context, CharSequence title, List<Choice> choices, final IntConsumer onChosen) {
        final BottomSheetDialog dialog = new BottomSheetDialog(context, R.style.ThemeOverlay_App_DeviceSheet);
        LayoutInflater inflater = LayoutInflater.from(dialog.getContext());
        View root = inflater.inflate(R.layout.choice_sheet, null);
        ((TextView) root.findViewById(R.id.choiceSheetTitle)).setText(title);
        ViewGroup rows = root.findViewById(R.id.choiceSheetRows);
        for (int i = 0; i < choices.size(); i++) {
            final int position = i;
            Choice choice = choices.get(i);
            View row = inflater.inflate(R.layout.choice_sheet_item, rows, false);
            ((TextView) row.findViewById(R.id.choiceSheetItemTitle)).setText(choice.title());
            TextView subtitle = row.findViewById(R.id.choiceSheetItemSubtitle);
            subtitle.setVisibility(hasSubtitle(choice.subtitle()) ? View.VISIBLE : View.GONE);
            subtitle.setText(choice.subtitle());
            row.setContentDescription(describe(choice.title(), choice.subtitle()));
            row.setOnClickListener(v -> {
                dialog.dismiss();
                onChosen.accept(position);
            });
            rows.addView(row);
        }
        dialog.setContentView(root);
        dialog.show();
        return dialog;
    }
}
