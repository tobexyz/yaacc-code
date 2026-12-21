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
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import de.yaacc.R;
import de.yaacc.player.PlayMode;
import de.yaacc.player.PlayModeControls;
import de.yaacc.sendspin.SendspinHub;
import de.yaacc.sendspin.SendspinRepeatCycle;
import de.yaacc.sendspin.SendspinReceiverDevice;
import de.yaacc.sendspin.SendspinRowText;
import de.yaacc.sendspin.client.ControllerSession;
import de.yaacc.sendspin.client.ServerControl;
import de.yaacc.sendspin.session.ControllerMessages;

/**
 * The commands of a Sendspin server's card that do not fit in the card (issue #325, controller): what plays now (title, artist, album,
 * position), shuffle, previous, back, forward, next and repeat (icon buttons, as the player screen has them), and the switch to the next
 * group of the server. Each button is enabled only if the server lists the command. The texts come from the network and are cleaned. Plain views in an {@link AlertDialog}; the commands
 * are the session's.
 */
final class SendspinServerSheet {

    private static final long SEEK_STEP_MS = 30_000L;

    private SendspinServerSheet() {
    }

    static void show(Context context, SendspinReceiverDevice device) {
        if (!(context instanceof Activity) || ((Activity) context).isFinishing()) {
            return;
        }
        final ServerControl session = SendspinHub.getShared(context).serverControl(device.getEndpoint());
        if (session == null || session.phase() != ControllerSession.Phase.ACTIVE) {
            return;
        }
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, (int) (8 * density), pad, 0);

        final String[] shownSignature = {null};
        final TextView[] positionView = {null};
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            // the sheet follows the session: a tap on shuffle or repeat shows its effect, and the title and the position move on
            String signature = signatureOf(session);
            if (!signature.equals(shownSignature[0])) {
                shownSignature[0] = signature;
                root.removeAllViews();
                positionView[0] = fill(context, root, session, device, density);
            } else if (positionView[0] != null) {
                positionView[0].setText(positionText(session));
            }
            main.postDelayed(refresh[0], REFRESH_MILLIS);
        };
        refresh[0].run();

        String name = SendspinRowText.clean(session.serverName());
        AlertDialog dialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(name.isEmpty() ? device.getName() : name)
                .setView(root)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnDismissListener(d -> main.removeCallbacksAndMessages(null));
        dialog.show();
    }

    private static final long REFRESH_MILLIS = 500L;

    /** What the sheet shows except the position: when it changes the sheet is built again. */
    private static String signatureOf(ServerControl session) {
        ControllerMessages.Metadata metadata = session.metadata();
        ControllerMessages.ControllerState controller = session.controller();
        return (metadata == null ? "" : metadata.title + "|" + metadata.artist + "|" + metadata.album + "|"
                + (metadata.progress == null ? 0 : metadata.progress.trackDurationMs))
                + "#" + session.artworkVersion()
                + "#" + (controller == null ? "" : controller.supportedCommands + "|" + controller.shuffle + "|" + controller.repeat)
                + "#" + (session.groupState() != null);
    }

    private static String positionText(ServerControl session) {
        ControllerMessages.Metadata metadata = session.metadata();
        long position = session.positionMs();
        if (metadata == null || position < 0) {
            return "";
        }
        return format(position) + (metadata.progress != null && metadata.progress.trackDurationMs > 0
                ? " / " + format(metadata.progress.trackDurationMs) : "");
    }

    /** Builds the content of the sheet; returns the view of the position (to be updated on its own), or null. */
    private static TextView fill(final Context context, LinearLayout root, final ServerControl session,
                                 final SendspinReceiverDevice device, float density) {
        TextView positionView = null;
        android.graphics.Bitmap image = decode(session.artwork());
        if (image != null) {
            android.widget.ImageView view = new android.widget.ImageView(context);
            view.setImageBitmap(image);
            view.setAdjustViewBounds(true);
            view.setContentDescription(context.getString(R.string.sendspin_server_artwork));
            int side = (int) (200 * density);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(side, side);
            params.gravity = Gravity.CENTER_HORIZONTAL;
            root.addView(view, params);
        }
        ControllerMessages.Metadata metadata = session.metadata();
        if (metadata != null) {
            addText(root, SendspinRowText.nowPlaying(metadata.title, metadata.artist), android.R.style.TextAppearance_Material_Medium);
            String album = SendspinRowText.clean(metadata.album);
            if (!album.isEmpty()) {
                addText(root, album, android.R.style.TextAppearance_Material_Body1);
            }
            positionView = addText(root, positionText(session), android.R.style.TextAppearance_Material_Body1);
        }
        ControllerMessages.ControllerState controller = session.controller();
        // the buttons of the player screen, in its order: shuffle, previous, back, forward, next, repeat
        LinearLayout controls = row(context);
        final boolean shuffle = controller != null && controller.shuffle;
        controls.addView(iconButton(context, PlayModeControls.shuffleIcon(), PlayModeControls.shuffleLabel(shuffle),
                controller != null && controller.supports(shuffle ? "unshuffle" : "shuffle"), PlayModeControls.alpha(shuffle),
                () -> session.setShuffle(!shuffle)));
        controls.addView(iconButton(context, R.drawable.ic_baseline_skip_previous_32, R.string.previous,
                controller != null && controller.supports("previous"), 1f, () -> session.previous()));
        controls.addView(iconButton(context, R.drawable.ic_baseline_fast_rewind_32, R.string.fast_rewind,
                controller != null && controller.supports("seek_relative"), 1f, () -> session.seekRelative(-SEEK_STEP_MS)));
        controls.addView(iconButton(context, R.drawable.ic_baseline_fast_forward_32, R.string.fast_forward,
                controller != null && controller.supports("seek_relative"), 1f, () -> session.seekRelative(SEEK_STEP_MS)));
        controls.addView(iconButton(context, R.drawable.ic_baseline_skip_next_32, R.string.next,
                controller != null && controller.supports("next"), 1f, () -> session.next()));
        final String repeat = controller == null ? "off" : controller.repeat;
        final SendspinRepeatCycle cycle = SendspinRepeatCycle.of(controller == null ? null : controller.supportedCommands);
        PlayMode.RepeatMode mode = cycle.showsOneIcon(repeat) ? PlayMode.RepeatMode.ONE
                : "off".equals(repeat) ? PlayMode.RepeatMode.OFF : PlayMode.RepeatMode.ALL; // a single way to repeat is drawn as repeat all
        controls.addView(iconButton(context, PlayModeControls.repeatIcon(mode), PlayModeControls.repeatLabel(mode), cycle.available(),
                PlayModeControls.alpha(mode != PlayMode.RepeatMode.OFF), () -> {
                    String next = cycle.next(repeat);
                    if (next != null) {
                        session.setRepeat(next);
                    }
                }));
        root.addView(controls);

        LinearLayout group = row(context);
        group.addView(button(context, R.string.sendspin_server_switch, controller != null && controller.supports("switch"),
                () -> session.switchGroup()));
        group.addView(button(context, R.string.sendspin_server_pairing, true, () -> SendspinClientPairDialog.show(context, device)));
        root.addView(group);
        if (session.groupState() != null) { // the server offers the group manager role: its players are managed in a sheet of their own
            LinearLayout players = row(context);
            players.addView(button(context, R.string.sendspin_group_players, true, () -> SendspinGroupSheet.show(context, device)));
            root.addView(players);
        }
        return positionView;
    }

    /** The most pixels of an image that is decoded: the declared size is 512 by 512, a server may send more (untrusted). */
    private static final long MAX_PIXELS = 1024L * 1024L;

    /** Decodes the image of the server if its size is sane; null for none or for an image that does not decode. */
    static android.graphics.Bitmap decode(byte[] data) {
        if (data == null || data.length == 0) {
            return null;
        }
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || (long) bounds.outWidth * bounds.outHeight > MAX_PIXELS * 16) {
                return null; // not an image, or a bomb
            }
            android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
            while ((long) (bounds.outWidth / (options.inSampleSize == 0 ? 1 : options.inSampleSize))
                    * (bounds.outHeight / (options.inSampleSize == 0 ? 1 : options.inSampleSize)) > MAX_PIXELS) {
                options.inSampleSize = options.inSampleSize == 0 ? 2 : options.inSampleSize * 2;
            }
            return android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    private static String format(long millis) {
        long seconds = millis / 1000L;
        return String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static TextView addText(LinearLayout root, String text, int appearance) {
        TextView view = new TextView(root.getContext());
        view.setText(text);
        view.setTextAppearance(appearance);
        root.addView(view);
        return view;
    }

    private static LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        return row;
    }

    /** An icon button as the player screen has them; an inactive mode (shuffle, repeat off) is drawn half transparent. */
    private static android.widget.ImageButton iconButton(Context context, int icon, int description, boolean enabled, float alpha,
                                                         final Runnable action) {
        android.widget.ImageButton button = new android.widget.ImageButton(context);
        button.setImageResource(icon);
        button.setContentDescription(context.getString(description));
        androidx.core.widget.ImageViewCompat.setImageTintList(button, android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(context, androidx.appcompat.R.attr.colorControlNormal,
                        android.graphics.Color.GRAY))); // the colour of the icons of the player screen
        button.setEnabled(enabled);
        button.setAlpha(enabled ? alpha : Math.min(alpha, 0.4f));
        button.setOnClickListener(v -> action.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(0, (int) (48 * context.getResources().getDisplayMetrics().density), 1f));
        return button;
    }

    private static Button button(Context context, int text, boolean enabled, final Runnable action) {
        Button button = new Button(context);
        button.setText(text);
        button.setEnabled(enabled);
        button.setOnClickListener(v -> action.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return button;
    }
}
