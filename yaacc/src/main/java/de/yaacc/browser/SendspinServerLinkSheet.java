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
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.yaacc.R;
import de.yaacc.sendspin.SendspinGroupRules;
import de.yaacc.sendspin.SendspinHub;
import de.yaacc.sendspin.SendspinReceiverDevice;
import de.yaacc.sendspin.SendspinRowText;
import de.yaacc.sendspin.client.ServerControl;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.session.GroupMessages;

/**
 * The sheet of the link button on the card of a Sendspin server that offers the group manager role {@code _yaacc_group@v1}: the same as the link
 * sheet of a player card, with a tick for each player. The ticked players are the ones the server plays to in the group shown (the players of
 * the server and the ones this phone found on the network); {@code Apply} adds the players that were ticked, takes out those that were not, and
 * moves those of another group when the server offers it. A player that the server is connecting to, or could not connect to, is listed with
 * that. A server that runs several groups has a choice of the group, and may offer to rename it; a player that is not found on the network is
 * added by its address. The texts come from the network and are cleaned. Plain views in an {@link AlertDialog}.
 */
final class SendspinServerLinkSheet {

    private SendspinServerLinkSheet() {
    }

    static void show(final Context context, final SendspinReceiverDevice device) {
        if (!(context instanceof Activity) || ((Activity) context).isFinishing()) {
            return;
        }
        final ServerControl session = SendspinHub.getShared(context).serverControl(device.getEndpoint());
        final GroupMessages.State state = session == null ? null : session.groupState();
        if (state == null) {
            return;
        }
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, (int) (8 * density), pad, 0);
        addText(root, context.getString(R.string.sendspin_group_message));

        final String[] groupId = {SendspinGroupRules.joinGroupId(state, null)};
        final LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        final Map<CheckBox, SendspinGroupRules.LinkRow> boxes = new LinkedHashMap<>();
        if (state.groups.size() > 1) { // a server that runs several groups: the group the ticks apply to
            List<String> names = new ArrayList<>();
            for (GroupMessages.Group g : state.groups) {
                String name = SendspinRowText.clean(g.groupName);
                names.add(name.isEmpty() ? context.getString(R.string.sendspin_group_unnamed) : name);
            }
            Spinner choice = new Spinner(context);
            choice.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, names));
            choice.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, android.view.View view, int position, long id) {
                    groupId[0] = state.groups.get(position).groupId;
                    fillRows(context, list, boxes, session, device, state, groupId[0]);
                }

                @Override
                public void onNothingSelected(AdapterView<?> parent) {
                }
            });
            root.addView(choice);
        }
        root.addView(list);
        if (state.groups.size() <= 1) {
            fillRows(context, list, boxes, session, device, state, groupId[0]);
        }
        LinearLayout buttons = new LinearLayout(context);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        if (SendspinGroupRules.canAdd(state)) {
            buttons.addView(button(context, R.string.sendspin_group_add, () -> askAddress(context, session, groupId[0])));
        }
        if (SendspinGroupRules.canRename(state) && groupId[0] != null) {
            buttons.addView(button(context, R.string.sendspin_group_rename, () -> askName(context, session, state, groupId[0])));
        }
        root.addView(buttons);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(root);
        String name = SendspinRowText.clean(session.serverName());
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.sendspin_group_title, name.isEmpty() ? device.getName() : name))
                .setView(scroll)
                .setPositiveButton(R.string.sendspin_link_apply, (d, w) -> apply(session, boxes, groupId[0]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void fillRows(Context context, LinearLayout list, Map<CheckBox, SendspinGroupRules.LinkRow> boxes, ServerControl session, SendspinReceiverDevice device,
                                 GroupMessages.State state, String groupId) {
        list.removeAllViews();
        boxes.clear();
        List<SendspinGroupRules.LinkRow> rows = SendspinGroupRules.linkRows(SendspinHub.getShared(context).discoveredPlayers(), state, groupId,
                device.getEndpoint(), session.serverName());
        for (SendspinGroupRules.LinkRow row : rows) {
            CheckBox box = new CheckBox(context);
            box.setText(textOf(context, row, device));
            box.setChecked(row.ticked);
            box.setEnabled(row.canChange);
            list.addView(box);
            boxes.put(box, row);
        }
        if (rows.isEmpty()) {
            addText(list, context.getString(R.string.sendspin_link_none));
        }
    }

    private static String textOf(Context context, SendspinGroupRules.LinkRow row, SendspinReceiverDevice device) {
        String name = SendspinRowText.clean(row.name);
        String text = name.isEmpty() ? SendspinRowText.clean(row.playerId != null ? row.playerId : row.endpoint.host()) : name;
        if (row.playerId == null && row.endpoint != null && row.endpoint.host().equals(device.getEndpoint().host())) {
            text += "  (" + context.getString(R.string.sendspin_group_this_device) + ")"; // the speaker of the server itself
        }
        switch (row.status) {
            case IN_OTHER_GROUP:
                return text + "  " + context.getString(R.string.sendspin_link_in_other_group, SendspinRowText.clean(row.otherGroupName));
            case CONNECTING:
                return text + "  (" + context.getString(R.string.sendspin_group_connecting) + ")";
            case FAILED:
                return text + "  (" + context.getString(R.string.sendspin_group_failed, SendspinRowText.clean(row.error)) + ")";
            default:
                return text;
        }
    }

    private static void apply(ServerControl session, Map<CheckBox, SendspinGroupRules.LinkRow> boxes, String groupId) {
        List<SendspinGroupRules.LinkRow> rows = new ArrayList<>();
        Set<String> ticked = new HashSet<>();
        for (Map.Entry<CheckBox, SendspinGroupRules.LinkRow> entry : boxes.entrySet()) {
            rows.add(entry.getValue());
            if (entry.getKey().isChecked()) {
                ticked.add(entry.getValue().key());
            }
        }
        for (SendspinGroupRules.Change change : SendspinGroupRules.changes(rows, ticked, groupId)) {
            switch (change.kind) {
                case ADD: {
                    Endpoint e = change.endpoint;
                    String path = Endpoint.DEFAULT_PATH.equals(e.path()) ? null : e.path();
                    session.addPlayer(e.host(), e.port(), path, change.name, change.groupId);
                    break;
                }
                case MOVE:
                    session.movePlayer(change.playerId, change.groupId);
                    break;
                default:
                    session.removePlayer(change.playerId);
                    break;
            }
        }
    }

    /** A player that this phone did not find: the user types its address. */
    private static void askAddress(final Context context, final ServerControl session, final String groupId) {
        final EditText address = new EditText(context);
        address.setHint(R.string.sendspin_group_address_hint);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setSingleLine(true);
        int pad = (int) (16 * context.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(context);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(address, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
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
                    session.addPlayer(endpoint.host(), endpoint.port(), path, null, groupId);
                })
                .show();
    }

    private static void askName(Context context, final ServerControl session, GroupMessages.State state, final String groupId) {
        String current = "";
        for (GroupMessages.Group g : state.groups) {
            if (g.groupId.equals(groupId)) {
                current = SendspinRowText.clean(g.groupName);
            }
        }
        final EditText name = new EditText(context);
        name.setText(current);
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
                        session.renameGroup(groupId, text);
                    }
                })
                .show();
    }

    private static void addText(LinearLayout root, String text) {
        TextView view = new TextView(root.getContext());
        view.setText(text);
        view.setTextAppearance(android.R.style.TextAppearance_Material_Body1);
        view.setPadding(0, 0, 0, (int) (8 * root.getContext().getResources().getDisplayMetrics().density));
        root.addView(view);
    }

    private static Button button(Context context, int text, final Runnable action) {
        Button button = new Button(context);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(v -> action.run());
        return button;
    }
}
