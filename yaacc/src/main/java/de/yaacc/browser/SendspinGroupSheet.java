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
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.List;

import de.yaacc.R;
import de.yaacc.sendspin.SendspinGroupRules;
import de.yaacc.sendspin.SendspinHub;
import de.yaacc.sendspin.SendspinReceiverDevice;
import de.yaacc.sendspin.SendspinRowText;
import de.yaacc.sendspin.client.ServerControl;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.session.GroupMessages;

/**
 * The players of a Sendspin server that offers the group manager role {@code _yaacc_group@v1}: the groups and their players, the players the
 * server is connecting to (with the reason if one failed), a button to remove a player and one to add a player (a player this phone found, or
 * an address). The server decides which players it plays to; the sheet only asks and shows what the next state says. The texts come from the
 * network and are cleaned. Plain views in an {@link AlertDialog}, rebuilt when the state changes.
 */
final class SendspinGroupSheet {

    private static final long REFRESH_MILLIS = 500L;

    private SendspinGroupSheet() {
    }

    static void show(final Context context, final SendspinReceiverDevice device) {
        if (!(context instanceof Activity) || ((Activity) context).isFinishing()) {
            return;
        }
        final ServerControl session = SendspinHub.getShared(context).serverControl(device.getEndpoint());
        if (session == null || session.groupState() == null) {
            return;
        }
        final float density = context.getResources().getDisplayMetrics().density;
        final int pad = (int) (16 * density);
        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, (int) (8 * density), pad, 0);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(root);

        final String[] shown = {null};
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            GroupMessages.State state = session.groupState();
            String signature = SendspinGroupRules.signature(state);
            if (!signature.equals(shown[0])) { // the sheet follows the state: the result of a command is what the next state shows
                shown[0] = signature;
                root.removeAllViews();
                fill(context, root, session, state, density);
            }
            main.postDelayed(refresh[0], REFRESH_MILLIS);
        };
        refresh[0].run();

        String name = SendspinRowText.clean(session.serverName());
        AlertDialog dialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.sendspin_group_title, name.isEmpty() ? device.getName() : name))
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnDismissListener(d -> main.removeCallbacksAndMessages(null));
        dialog.show();
    }

    private static void fill(final Context context, LinearLayout root, final ServerControl session, final GroupMessages.State state, float density) {
        if (state == null) { // the server took the role back
            addText(root, context.getString(R.string.sendspin_group_gone), android.R.style.TextAppearance_Material_Body1);
            return;
        }
        if (state.groups.isEmpty() && state.pending.isEmpty()) {
            addText(root, context.getString(R.string.sendspin_group_empty), android.R.style.TextAppearance_Material_Body1);
        }
        for (final GroupMessages.Group group : state.groups) {
            String title = SendspinRowText.clean(group.groupName);
            addText(root, title.isEmpty() ? context.getString(R.string.sendspin_group_unnamed) : title, android.R.style.TextAppearance_Material_Medium);
            if (SendspinGroupRules.canRename(state)) {
                root.addView(button(context, R.string.sendspin_group_rename, () -> askName(context, group, session)));
            }
            for (final GroupMessages.Player player : group.players) {
                LinearLayout row = row(context);
                String name = SendspinRowText.clean(player.name);
                row.addView(label(context, name.isEmpty() ? SendspinRowText.clean(player.playerId) : name));
                if (SendspinGroupRules.canMove(state) && state.groups.size() + 1 > 1) {
                    row.addView(button(context, R.string.sendspin_group_move, () -> askGroup(context, state, group, player, session)));
                }
                if (SendspinGroupRules.canRemove(state, player)) {
                    row.addView(button(context, R.string.sendspin_group_remove, () -> session.removePlayer(player.playerId)));
                }
                root.addView(row);
            }
        }
        if (!state.pending.isEmpty()) {
            addText(root, context.getString(R.string.sendspin_group_pending), android.R.style.TextAppearance_Material_Medium);
            for (final GroupMessages.Pending pending : state.pending) {
                LinearLayout row = row(context);
                String name = pending.name == null ? "" : SendspinRowText.clean(pending.name);
                String text = name.isEmpty() ? SendspinRowText.clean(pending.playerId) : name;
                text += pending.failed() ? "\n" + context.getString(R.string.sendspin_group_failed, SendspinRowText.clean(pending.error))
                        : "\n" + context.getString(R.string.sendspin_group_connecting);
                row.addView(label(context, text));
                if (SendspinGroupRules.canRemovePending(state)) {
                    row.addView(button(context, R.string.sendspin_group_remove, () -> session.removePlayer(pending.playerId)));
                }
                root.addView(row);
            }
        }
        if (SendspinGroupRules.canAdd(state)) {
            Button add = button(context, R.string.sendspin_group_add, () -> askPlayer(context, session, state));
            root.addView(add);
        }
    }

    /** Asks for a player to add: the players this phone found that the server does not have, and an address. */
    private static void askPlayer(final Context context, final ServerControl session, final GroupMessages.State state) {
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        final EditText address = new EditText(context);
        address.setHint(R.string.sendspin_group_address_hint);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setSingleLine(true);
        final String[] announcedName = {""};
        List<SendspinGroupRules.Candidate> found = SendspinGroupRules.candidates(SendspinHub.getShared(context).discoveredPlayers(), state);
        if (!found.isEmpty()) {
            addText(box, context.getString(R.string.sendspin_group_found), android.R.style.TextAppearance_Material_Body1);
            for (final SendspinGroupRules.Candidate c : found) {
                String name = SendspinRowText.clean(c.name);
                String label = (name.isEmpty() ? c.endpoint.host() : name + " (" + c.endpoint.host() + ")");
                box.addView(button(context, label, () -> {
                    address.setText(c.endpoint.host() + ":" + c.endpoint.port());
                    announcedName[0] = name;
                }));
            }
        }
        box.addView(address);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.sendspin_group_add_title)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.sendspin_group_add_button, (d, w) -> {
                    Endpoint endpoint = SendspinGroupRules.parseAddress(address.getText().toString());
                    if (endpoint == null) {
                        Toast.makeText(context, R.string.sendspin_group_bad_address, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String path = Endpoint.DEFAULT_PATH.equals(endpoint.path()) ? null : endpoint.path();
                    String name = announcedName[0].isEmpty() || announcedName[0].getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 64 ? null : announcedName[0];
                    String groupId = SendspinGroupRules.joinGroupId(session.groupState(), null);
                    session.addPlayer(endpoint.host(), endpoint.port(), path, name, groupId);
                })
                .show();
    }

    /** Asks for the group a player moves to: another group of the server, or a group of its own. */
    private static void askGroup(Context context, GroupMessages.State state, GroupMessages.Group from, final GroupMessages.Player player,
                                 final ServerControl session) {
        final List<String> ids = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        for (GroupMessages.Group g : state.groups) {
            if (!g.groupId.equals(from.groupId)) {
                ids.add(g.groupId);
                names.add(SendspinRowText.clean(g.groupName));
            }
        }
        if (state.groups.size() < state.maxGroups && from.players.size() > 1) {
            ids.add(null); // a group of its own
            names.add(context.getString(R.string.sendspin_group_new_group));
        }
        if (ids.isEmpty()) {
            return;
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.sendspin_group_move_title, SendspinRowText.clean(player.name)))
                .setItems(names.toArray(new String[0]), (d, which) -> session.movePlayer(player.playerId, ids.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void askName(Context context, final GroupMessages.Group group, final ServerControl session) {
        final EditText name = new EditText(context);
        name.setText(SendspinRowText.clean(group.groupName));
        name.setSingleLine(true);
        int pad = (int) (16 * context.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(context);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.sendspin_group_rename_title)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String text = name.getText().toString().trim();
                    if (!text.isEmpty() && text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 64) {
                        session.renameGroup(group.groupId, text);
                    }
                })
                .show();
    }

    private static TextView addText(LinearLayout root, String text, int appearance) {
        TextView view = new TextView(root.getContext());
        view.setText(text);
        view.setTextAppearance(appearance);
        root.addView(view);
        return view;
    }

    private static TextView label(Context context, String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return view;
    }

    private static LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private static Button button(Context context, int text, final Runnable action) {
        return button(context, context.getString(text), action);
    }

    private static Button button(Context context, String text, final Runnable action) {
        Button button = new Button(context);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(v -> action.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return button;
    }
}
