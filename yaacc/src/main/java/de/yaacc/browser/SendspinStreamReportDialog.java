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

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import de.yaacc.R;
import de.yaacc.sendspin.SendspinHub;

/** The stream report of the music played to a player (or to the group it leads): what the stream did, to be copied into a bug report. */
final class SendspinStreamReportDialog {

    private SendspinStreamReportDialog() {
    }

    static void show(final Context context, String receiverId) {
        if (!(context instanceof Activity) || ((Activity) context).isFinishing()) {
            return;
        }
        SendspinHub hub = SendspinHub.getShared(context);
        String leader = hub.groups().leaderOf(receiverId); // the music is played to the leader of a group: its stream is the group's
        final String report = hub.streamReport(leader != null ? leader : receiverId);
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, (int) (8 * density), pad, 0);
        TextView text = new TextView(context);
        text.setText(report == null ? context.getString(R.string.sendspin_report_none) : report);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextSize(12f);
        text.setTextIsSelectable(true);
        root.addView(text);
        TextView hint = new TextView(context);
        hint.setText(R.string.sendspin_report_hint);
        hint.setPadding(0, (int) (8 * density), 0, 0);
        root.addView(hint);
        android.widget.ScrollView scroll = new android.widget.ScrollView(context);
        scroll.addView(root);
        com.google.android.material.dialog.MaterialAlertDialogBuilder builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.sendspin_report_title)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null);
        if (report != null) {
            builder.setNeutralButton(R.string.sendspin_report_copy, (d, w) -> {
                ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Sendspin stream report", report));
                    Toast.makeText(context, R.string.sendspin_report_copied, Toast.LENGTH_SHORT).show();
                }
            });
        }
        builder.show();
    }
}
