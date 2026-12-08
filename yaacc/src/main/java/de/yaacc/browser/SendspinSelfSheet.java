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
import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import java.util.List;

import de.yaacc.R;
import de.yaacc.sendspin.SendspinReceiverDevice;
import de.yaacc.sendspin.SendspinRowText;
import de.yaacc.sendspin.SendspinSettings;
import de.yaacc.sendspin.player.SendspinPlayerHost;
import de.yaacc.sendspin.player.SendspinPlayerRuntime;
import de.yaacc.sendspin.player.SendspinPlayerService;

/** The sheet of the gear on the card of this phone as a player: the servers that are connected (each can be disconnected), the pairing and the switch-off (the display has a button on the card). */
final class SendspinSelfSheet {

    private SendspinSelfSheet() {
    }

    static void show(final Context context, SendspinReceiverDevice device) {
        if (!(context instanceof Activity) || ((Activity) context).isFinishing()) {
            return;
        }
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, (int) (8 * density), pad, 0);
        final SendspinPlayerHost host = SendspinPlayerRuntime.host();
        final AlertDialog[] dialog = new AlertDialog[1];
        List<SendspinPlayerHost.SessionInfo> servers = host == null ? java.util.Collections.<SendspinPlayerHost.SessionInfo>emptyList()
                : host.sessionInfos();
        boolean anyServer = false;
        for (SendspinPlayerHost.SessionInfo info : servers) {
            anyServer |= !info.local; // the app's own hub (a loopback connection) is not a server of the network
        }
        if (!anyServer) {
            TextView none = new TextView(context);
            none.setText(R.string.sendspin_self_sheet_none);
            root.addView(none);
        }
        for (int i = 0; i < servers.size(); i++) {
            final int index = i; // the position in the list of the host, the app's own hub included
            if (servers.get(i).local) {
                continue;
            }
            String name = SendspinRowText.clean(servers.get(i).serverName);
            Button disconnect = new Button(context);
            disconnect.setText(context.getString(R.string.sendspin_self_disconnect, name.isEmpty() ? "?" : name));
            disconnect.setOnClickListener(v -> {
                host.disconnect(index);
                if (dialog[0] != null) {
                    dialog[0].dismiss();
                }
            });
            root.addView(disconnect);
        }
        SharedPreferences settings = PreferenceManager.getDefaultSharedPreferences(context);
        final Handler main = new Handler(Looper.getMainLooper());
        // pairing: the token and the code belong together
        LinearLayout pairing = SendspinSheetSection.add(context, root, R.string.sendspin_self_section_pairing, density);
        Button token = new Button(context);
        token.setText(R.string.sendspin_self_pairing);
        token.setOnClickListener(v -> {
            if (dialog[0] != null) {
                dialog[0].dismiss();
            }
            SendspinClientPairDialog.showToken(context);
        });
        pairing.addView(token);
        SendspinCodeSection.add(context, pairing, main, density);
        // display: what the screen of this phone shows and in which colours
        boolean tuning = SendspinSettings.offersColorTuningOnOwnCard(settings::getBoolean);
        boolean brightness = SendspinSettings.offersScreenBrightness(settings::getBoolean);
        boolean style = SendspinSettings.offersVisualizerStyle(settings::getBoolean);
        if (tuning || brightness || style) {
            LinearLayout display = SendspinSheetSection.add(context, root, R.string.sendspin_self_section_display, density);
            SendspinVisualizerSection.add(context, display, density, style);
            SendspinColorSection.add(context, display, density, tuning, brightness);
        }
        Button report = new Button(context);
        report.setText(R.string.sendspin_report_button);
        report.setOnClickListener(v -> {
            if (dialog[0] != null) {
                dialog[0].dismiss();
            }
            SendspinStreamReportDialog.show(context, device.getReceiverId());
        });
        root.addView(report);
        Button off = new Button(context);
        off.setText(R.string.sendspin_self_switch_off);
        off.setOnClickListener(v -> {
            SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
            preferences.edit().putBoolean(SendspinSettings.KEY_PLAYER, false).apply();
            SendspinPlayerService.sync(context);
            if (dialog[0] != null) {
                dialog[0].dismiss();
            }
        });
        root.addView(off);
        android.widget.ScrollView scroll = new android.widget.ScrollView(context);
        scroll.addView(root);
        dialog[0] = new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(device.getName())
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog[0].setOnDismissListener(d -> main.removeCallbacksAndMessages(null));
        dialog[0].show();
    }
}
