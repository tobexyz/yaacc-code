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
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A section of a sheet that opens and closes by its heading (the sheet of this phone's own card has many settings: pairing, display and so on). The
 * heading can be reached with the D-pad. The sections start closed.
 */
final class SendspinSheetSection {

    private SendspinSheetSection() {
    }

    /**
     * Adds the heading to {@code root}, and below it the body that the heading opens and closes.
     *
     * @return the body: add the content of the section to it
     */
    static LinearLayout add(Context context, LinearLayout root, int titleRes, float density) {
        final String title = context.getString(titleRes);
        final TextView heading = new TextView(context);
        heading.setTextAppearance(android.R.style.TextAppearance_Material_Medium);
        heading.setPadding(0, (int) (14 * density), 0, (int) (6 * density));
        heading.setFocusable(true);
        heading.setClickable(true);
        final LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        heading.setText(label(title, false));
        heading.setOnClickListener(v -> {
            boolean open = body.getVisibility() != View.VISIBLE;
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            heading.setText(label(title, open));
        });
        root.addView(heading);
        root.addView(body);
        return body;
    }

    static String label(String title, boolean open) {
        return (open ? "\u25BE " : "\u25B8 ") + title;
    }
}
