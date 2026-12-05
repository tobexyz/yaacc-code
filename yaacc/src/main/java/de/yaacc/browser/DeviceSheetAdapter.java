/*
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
import android.net.Uri;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import org.fourthline.cling.model.meta.Device;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import de.yaacc.R;
import de.yaacc.browser.DeviceSessionGrouper.PlayerRef;
import de.yaacc.browser.DeviceSessionGrouper.Row;
import de.yaacc.snapcast.SnapcastGroupDevice;
import de.yaacc.snapcast.ui.SnapcastRowText;
import de.yaacc.share.PickContent;
import de.yaacc.player.Player;
import de.yaacc.upnp.UpnpClient;
import de.yaacc.util.ThemeHelper;
import de.yaacc.util.image.IconDownloadTask;

/**
 * List of the device sheet: every receiver row (bound by
 * {@link ReceiverRowBinder}, exactly like the Receiver tab), each followed by
 * the yaacc player sessions running on it, as {@link DeviceSessionGrouper}
 * orders them. Sessions on a device that isn't a receiver follow at the end. The rows have no
 * selection checkbox: the receivers are picked per action, in pick mode.
 * <p>
 * <b>Pick mode</b> ("Play on...", see {@link #DeviceSheetAdapter(Context, UpnpClient, boolean, Collection)}):
 * only the receivers, each one a checkbox row, no controls and no sessions. The ticks live in the
 * adapter's own set, the sheet's selection sink: nothing is written to {@link UpnpClient} until the
 * caller of the picker acts on the confirmed ids, so a cancel leaves everything as it was.
 * <p>
 * Main thread only. Call {@link #release()} when the hosting view goes away.
 */
final class DeviceSheetAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> implements ReceiverLiveUpdates.Target {
    private static final int TYPE_RECEIVER = 0;
    private static final int TYPE_SESSION = 1;
    private static final int TYPE_PICK = 2;

    /** One list entry: a receiver (device set) or a player session (player set). */
    private static final class Entry {
        final Row.Kind kind;
        final String deviceId;
        final Device<?, ?, ?> device;
        final Player player;
        /** Session whose device isn't in the receiver list. */
        final boolean orphan;
        final long stableId;
        /** Receivers: the player id the row shows (0 = none), so a change rebinds the row. */
        int primaryPlayerId;
        /** What the session row showed when last bound; see {@link #refreshLiveState()}. */
        String boundSignature;
        /** A Snapcast group's row as last shown; a different one rebinds the row, see {@link #refreshSnapcastRows()}. */
        SnapcastRowText.Row snapcastRow;

        Entry(Row.Kind kind, String deviceId, Device<?, ?, ?> device, Player player, boolean orphan, long stableId) {
            this.kind = kind;
            this.deviceId = deviceId;
            this.device = device;
            this.player = player;
            this.orphan = orphan;
            this.stableId = stableId;
        }
    }

    private final Context context;
    private final UpnpClient upnpClient;
    private final ReceiverRowBinder rowBinder;
    private final List<Entry> entries = new ArrayList<>();
    // Stable ids keep D-pad focus on the same row across refreshes.
    private final Map<String, Long> stableIds = new HashMap<>();
    private final boolean pickMode;
    // Pick mode: what is about to be played; the receivers that can not play it are not listed (11.2)
    private final PickContent content;
    // false: the receivers only, the player sessions are listed elsewhere (the page's Players section)
    private final boolean showSessions;
    // Pick mode: the ticked receiver ids. Only this adapter writes it; it is never UpnpClient's stored set.
    private final Set<String> picked = new LinkedHashSet<>();
    private final ReceiverVolumeLiveUpdater volumeUpdater;
    private String localStatusSignature;
    private Runnable onRefreshed;
    private boolean focusFirstReceiver;
    // Non-null exactly while the adapter is set on the sheet's list; see onAttachedToRecyclerView.
    private RecyclerView recyclerView;

    /** The normal sheet: receivers with their controls, and their player sessions. */
    DeviceSheetAdapter(Context context, UpnpClient upnpClient) {
        this(context, upnpClient, false, null, true);
    }

    /**
     * The receivers with their controls and no player sessions below them: the Receivers section of the top-level page, whose Players
     * section lists the players.
     */
    static DeviceSheetAdapter receiversOnly(Context context, UpnpClient upnpClient) {
        return new DeviceSheetAdapter(context, upnpClient, false, null, false);
    }

    /**
     * @param pickMode     true for the receiver picker (checkbox rows, no controls, no sessions)
     * @param initiallyPicked the receiver ids that start ticked (pick mode only), may be null
     */
    DeviceSheetAdapter(Context context, UpnpClient upnpClient, boolean pickMode, Collection<String> initiallyPicked) {
        this(context, upnpClient, pickMode, initiallyPicked, true, PickContent.UNKNOWN);
    }

    /**
     * The receiver picker for content that is known (11.2): a receiver that can not play it (a Snapcast group for images and
     * videos) is not listed.
     */
    DeviceSheetAdapter(Context context, UpnpClient upnpClient, Collection<String> initiallyPicked, PickContent content) {
        this(context, upnpClient, true, initiallyPicked, true, content);
    }

    private DeviceSheetAdapter(Context context, UpnpClient upnpClient, boolean pickMode, Collection<String> initiallyPicked,
                               boolean showSessions) {
        this(context, upnpClient, pickMode, initiallyPicked, showSessions, PickContent.UNKNOWN);
    }

    private DeviceSheetAdapter(Context context, UpnpClient upnpClient, boolean pickMode, Collection<String> initiallyPicked,
                               boolean showSessions, PickContent content) {
        this.content = content == null ? PickContent.UNKNOWN : content;
        this.showSessions = showSessions;
        this.context = context;
        this.upnpClient = upnpClient;
        this.pickMode = pickMode;
        if (pickMode && initiallyPicked != null) {
            for (String id : initiallyPicked) {
                if (id != null && !id.isEmpty()) {
                    picked.add(id);
                }
            }
        }
        this.rowBinder = new ReceiverRowBinder(context, upnpClient);
        this.volumeUpdater = new ReceiverVolumeLiveUpdater(rowBinder, upnpClient, this::visibleReceiverRows);
        setHasStableIds(true);
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        this.recyclerView = recyclerView;
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        this.recyclerView = null;
        super.onDetachedFromRecyclerView(recyclerView);
    }

    /**
     * The receiver rows that are laid out right now, for {@link ReceiverVolumeLiveUpdater}. Found through the holders of the list and
     * their position in this adapter: the adapter may be one part of a {@code ConcatAdapter} (the top-level page), where the
     * positions of the list are not the positions in {@link #entries}.
     */
    private Map<Device<?, ?, ?>, ReceiverRowBinder.RowViews> visibleReceiverRows() {
        Map<Device<?, ?, ?>, ReceiverRowBinder.RowViews> result = new LinkedHashMap<>();
        if (recyclerView == null) {
            return result;
        }
        for (Map.Entry<Integer, ReceiverHolder> row : AdapterPositions.laidOutRows(recyclerView, this, ReceiverHolder.class).entrySet()) {
            Entry entry = entryAt(row.getKey());
            if (entry != null && entry.kind == Row.Kind.RECEIVER && entry.device != null) {
                result.put(entry.device, row.getValue().views);
            }
        }
        return result;
    }

    /**
     * From the sheet's onStart: the receiver rows follow the volume and mute of their receivers (and of
     * this phone) until {@link #stopLiveVolume()}. Not for the picker, whose rows have no controls.
     */
    @Override
    public void startLiveVolume() {
        if (!pickMode) {
            volumeUpdater.start();
        }
    }

    /** From the sheet's onStop: drops the system volume listener and the reads of the receivers. */
    @Override
    public void stopLiveVolume() {
        volumeUpdater.stop();
    }

    /**
     * Pick mode: the ticked receivers that are listed right now (an id of a receiver that has
     * disappeared meanwhile is not handed out). In list order.
     */
    Set<String> pickedIds() {
        Set<String> result = new LinkedHashSet<>();
        for (Entry entry : entries) {
            if (entry.kind == Row.Kind.RECEIVER && picked.contains(entry.deviceId)) {
                result.add(entry.deviceId);
            }
        }
        return result;
    }

    /**
     * Whether the picker lists a receiver for this content: a Snapcast group plays music only, so it is not offered for images
     * and videos, and the card of a Sendspin server (the controller) is never offered: nothing is played to a server, its card
     * controls it. Every other receiver is always offered.
     */
    static boolean offersReceiver(Device<?, ?, ?> device, PickContent content) {
        return offersReceiver(device, content, id -> false);
    }

    /**
     * As {@link #offersReceiver(Device, PickContent)}; a Sendspin player that is a member of a group is not offered either (its leader
     * stands for the group, and playing "to" a member plays to its group).
     *
     * @param groupMember tells whether the receiver with this id is a member of a group
     */
    static boolean offersReceiver(Device<?, ?, ?> device, PickContent content, java.util.function.Predicate<String> groupMember) {
        return offersReceiver(device, content, groupMember, id -> false);
    }

    /**
     * As above; a Sendspin server is offered only when it takes audio from this phone (it allows remote control): playing to it plays
     * through the server, in the group of its phone.
     *
     * @param serverTakesSource tells whether the Sendspin server with this receiver id takes audio from a source
     */
    static boolean offersReceiver(Device<?, ?, ?> device, PickContent content, java.util.function.Predicate<String> groupMember,
                                  java.util.function.Predicate<String> serverTakesSource) {
        if (device instanceof de.yaacc.sendspin.SendspinReceiverDevice
                && groupMember.test(((de.yaacc.sendspin.SendspinReceiverDevice) device).getReceiverId())) {
            return false;
        }
        if (device instanceof de.yaacc.sendspin.SendspinReceiverDevice && ((de.yaacc.sendspin.SendspinReceiverDevice) device).isServer()) {
            return content != null && content.offersAudioOnlyReceivers()
                    && serverTakesSource.test(((de.yaacc.sendspin.SendspinReceiverDevice) device).getReceiverId());
        }
        return !(device instanceof SnapcastGroupDevice) || content == null || content.offersAudioOnlyReceivers();
    }

    /**
     * Whether a row of the grouper is listed: the receivers always; the player sessions below them in the sheet only (not in the
     * picker, and not on the page, which has a Players section).
     */
    static boolean listsRow(Row.Kind kind, boolean pickMode, boolean showSessions) {
        return kind == Row.Kind.RECEIVER || (!pickMode && showSessions);
    }

    /** The ids of the receivers listed now, in list order. */
    List<String> receiverIds() {
        List<String> ids = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.kind == Row.Kind.RECEIVER) {
                ids.add(entry.deviceId);
            }
        }
        return ids;
    }

    /**
     * The receivers that are listed (in the picker only the ones that can play the content), by id, in list order: the devices that
     * offer AVTransport, resolved through {@link UpnpClient#getDevice(String)}. The same list the sheet shows and
     * {@link ReceiverPickController} asks whether the picker is needed at all.
     */
    static Map<String, Device<?, ?, ?>> receiversById(Context context, UpnpClient upnpClient, boolean pickMode, PickContent content) {
        Map<String, Device<?, ?, ?>> receiversById = new LinkedHashMap<>();
        de.yaacc.sendspin.SendspinHub hub = de.yaacc.sendspin.SendspinHub.getShared(context);
        for (Device<?, ?, ?> listed : ReceiverLiveUpdates.watched(upnpClient.getDevicesProvidingAvTransportService())) {
            String id = listed.getIdentity().getUdn().getIdentifierString();
            if (pickMode && !offersReceiver(listed, content, receiverId -> hub.groups().leaderOf(receiverId) != null,
                    receiverId -> {
                        de.yaacc.sendspin.hub.Endpoint server = de.yaacc.sendspin.SendspinAddress.serverEndpointOf(receiverId);
                        return server != null && hub.offersSource(server);
                    })) {
                continue;
            }
            if (!receiversById.containsKey(id)) {
                Device<?, ?, ?> device = upnpClient.getDevice(id);
                if (device != null) {
                    receiversById.put(id, device);
                }
            }
        }
        return receiversById;
    }

    /** Called after every {@link #refresh()} (main thread), e.g. to show or hide a hint about the list; may be null. */
    void setOnRefreshed(Runnable onRefreshed) {
        this.onRefreshed = onRefreshed;
    }

    /**
     * Rebuilds the rows from the current receivers and players. Receivers are
     * the devices offering AVTransport, in the same order the Receiver tab's
     * source list has (local device first, then by name), each resolved by id
     * through {@link UpnpClient#getDevice(String)}.
     */
    @Override
    public void refresh() {
        Map<String, Device<?, ?, ?>> receiversById = receiversById(context, upnpClient, pickMode, content);

        List<PlayerRef> refs = new ArrayList<>();
        Map<Integer, Player> playersById = new HashMap<>();
        for (Player player : new ArrayList<>(upnpClient.getCurrentPlayers())) {
            refs.add(new PlayerRef(player.getId(), player.getDeviceId(), player.isPlaying(),
                    upnpClient.getPlayerCreationSequence(player)));
            playersById.put(player.getId(), player);
        }

        List<Entry> newEntries = new ArrayList<>();
        for (Row row : DeviceSessionGrouper.group(new ArrayList<>(receiversById.keySet()), refs)) {
            if (row.kind() == Row.Kind.RECEIVER) {
                Entry receiver = new Entry(Row.Kind.RECEIVER, row.deviceId(), receiversById.get(row.deviceId()),
                        null, false, stableId("R:" + row.deviceId()));
                PlayerRef primary = DeviceSessionGrouper.primarySession(row.deviceId(), refs);
                receiver.primaryPlayerId = primary == null ? 0 : primary.playerId();
                newEntries.add(receiver);
            } else if (listsRow(row.kind(), pickMode, showSessions)) {
                Player player = playersById.get(row.playerId());
                if (player != null) {
                    newEntries.add(new Entry(Row.Kind.PLAYER_SESSION, row.deviceId(), null, player,
                            !receiversById.containsKey(row.deviceId()), stableId("P:" + row.playerId())));
                }
            }
        }
        // Rows whose device/player object is unchanged aren't rebound (which
        // would re-run the volume/mute load tasks); live text changes are
        // handled by refreshLiveState().
        List<Entry> oldEntries = new ArrayList<>(entries);
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return oldEntries.size();
            }

            @Override
            public int getNewListSize() {
                return newEntries.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return oldEntries.get(oldPosition).stableId == newEntries.get(newPosition).stableId;
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                Entry before = oldEntries.get(oldPosition);
                Entry after = newEntries.get(newPosition);
                return before.device == after.device && before.player == after.player
                        && before.orphan == after.orphan && before.primaryPlayerId == after.primaryPlayerId;
            }
        });
        for (int i = 0; i < newEntries.size(); i++) {
            // Keep what an unchanged session row currently shows.
            Entry after = newEntries.get(i);
            for (Entry before : oldEntries) {
                if (before.stableId == after.stableId && before.player == after.player) {
                    after.boundSignature = before.boundSignature;
                    after.snapcastRow = before.snapcastRow;
                    break;
                }
            }
        }
        entries.clear();
        entries.addAll(newEntries);
        diff.dispatchUpdatesTo(this);
        refreshSnapcastRows();
        if (onRefreshed != null) {
            onRefreshed.run();
        }
    }

    /**
     * A Snapcast group's device stays the same object while its name, stream and number of clients stay the same, so a
     * change of its volume, mute or connected clients does not show in the diff. The row text is compared instead (it is
     * built from the model in memory); only a row that looks different is rebound (its status part, the slider is not
     * touched while the user drags it). Nothing is rebound when nothing Snapcast changed.
     */
    private void refreshSnapcastRows() {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.kind == Row.Kind.RECEIVER && entry.device instanceof SnapcastGroupDevice) {
                SnapcastRowText.Row now = rowBinder.snapcastRowOf((SnapcastGroupDevice) entry.device);
                if (!now.equals(entry.snapcastRow)) {
                    entry.snapcastRow = now;
                    notifyItemChanged(i, ReceiverRowBinder.PAYLOAD_STATUS);
                }
            }
        }
    }

    /** Asks for focus on the first receiver's row once it is bound (D-pad start). */
    void requestInitialFocus() {
        focusFirstReceiver = true;
    }

    /** A status from {@link RendererStatusMonitor}: refreshes that receiver's row. */
    @Override
    public void onStatusChanged(RendererStatus status) {
        rowBinder.updateStatus(status);
        String deviceId = status.getDevice().getIdentity().getUdn().getIdentifierString();
        int position = receiverPosition(deviceId);
        if (position != RecyclerView.NO_POSITION) {
            notifyItemChanged(position, ReceiverRowBinder.PAYLOAD_STATUS);
        }
    }

    /** The power, input or group of a device with group support changed: rebinds that row's status part. */
    @Override
    public void onGroupStateChanged(String udn) {
        int position = receiverPosition(udn);
        if (position != RecyclerView.NO_POSITION) {
            notifyItemChanged(position, ReceiverRowBinder.PAYLOAD_STATUS);
        }
    }

    /**
     * Polled while the sheet is open: the local device has no
     * {@code RendererStatusMonitor} feed (same as the Receiver tab's 2 s
     * poll), and session titles change with every track. Only rows whose
     * shown state changed are rebound.
     */
    @Override
    public void refreshLiveState() {
        int localPosition = receiverPosition(UpnpClient.LOCAL_UID);
        if (localPosition != RecyclerView.NO_POSITION) {
            Device<?, ?, ?> localDevice = entries.get(localPosition).device;
            RendererStatus status = rowBinder.localDeviceStatus(localDevice);
            String signature = status == null ? null : status.getState() + "|" + status.getTrackTitle();
            if (!Objects.equals(signature, localStatusSignature)) {
                localStatusSignature = signature;
                if (status == null) {
                    rowBinder.clearStatus(localDevice);
                } else {
                    rowBinder.updateStatus(status);
                }
                notifyItemChanged(localPosition, ReceiverRowBinder.PAYLOAD_STATUS);
            }
        }
        volumeUpdater.tick();
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.kind == Row.Kind.PLAYER_SESSION
                    && !Objects.equals(entry.boundSignature, sessionSignature(entry.player))) {
                notifyItemChanged(i);
            }
        }
    }

    /** Stops the binder's transport-action thread; call when the sheet's view goes away. */
    void release() {
        volumeUpdater.stop();
        rowBinder.shutdown();
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    @Override
    public long getItemId(int position) {
        return entries.get(position).stableId;
    }

    @Override
    public int getItemViewType(int position) {
        if (entries.get(position).kind != Row.Kind.RECEIVER) {
            return TYPE_SESSION;
        }
        return pickMode ? TYPE_PICK : TYPE_RECEIVER;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_PICK) {
            CheckBox box = (CheckBox) inflater.inflate(R.layout.device_sheet_pick_item, parent, false);
            PickHolder holder = new PickHolder(box);
            // the box toggles itself first; the set follows what it shows
            box.setOnClickListener(v -> {
                Entry entry = entryAt(holder.getBindingAdapterPosition());
                if (entry != null && entry.deviceId != null) {
                    if (box.isChecked()) {
                        picked.add(entry.deviceId);
                    } else {
                        picked.remove(entry.deviceId);
                    }
                }
            });
            return holder;
        }
        if (viewType == TYPE_RECEIVER) {
            View view = inflater.inflate(R.layout.browse_receiver_device_item, parent, false);
            ReceiverHolder holder = new ReceiverHolder(view);
            // Same row interaction as the Receiver tab (BrowseReceiverDeviceAdapter).
            view.setOnClickListener(v -> {
                Entry entry = entryAt(holder.getBindingAdapterPosition());
                if (entry != null && entry.device != null) {
                    rowBinder.openPlayerActivity(v.getContext(), entry.device);
                }
            });
            view.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                switch (keyCode) {
                    case KeyEvent.KEYCODE_DPAD_CENTER:
                    case KeyEvent.KEYCODE_ENTER:
                        v.performClick();
                        return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT:
                        // the row has no checkbox: the first control is the play button
                        holder.views.btnPlay.requestFocus();
                        return true;
                    default:
                        return false;
                }
            });
            return holder;
        }
        View view = inflater.inflate(R.layout.device_sheet_player_session_item, parent, false);
        SessionHolder holder = new SessionHolder(view);
        view.setOnClickListener(v -> {
            Entry entry = entryAt(holder.getBindingAdapterPosition());
            if (entry != null && entry.player != null) {
                ReceiverRowBinder.openPlayer(v.getContext(), entry.player);
            }
        });
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (holder instanceof ReceiverHolder && payloads.contains(ReceiverRowBinder.PAYLOAD_STATUS)) {
            // only the status changed: no volume and mute reload, the slider is left alone
            rowBinder.bindStatus(((ReceiverHolder) holder).views, entries.get(position).device);
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Entry entry = entries.get(position);
        if (holder instanceof PickHolder) {
            CheckBox box = ((PickHolder) holder).box;
            // untrusted LAN name: cleaned, plain setText
            String name = MiniPlayerPresenter.cleanText(entry.device == null || entry.device.getDetails() == null
                    ? null : entry.device.getDetails().getFriendlyName());
            String label = name.isEmpty() ? entry.deviceId : name;
            String via = entry.deviceId == null ? null : rowBinder.playsViaServerName(entry.deviceId);
            // a linked client plays what its server plays: the send goes to the server, the picker says so
            String text = via == null ? label : label + "\n" + box.getContext().getString(R.string.yxc_pick_plays_via, via);
            if (entry.device instanceof de.yaacc.sendspin.SendspinReceiverDevice && !((de.yaacc.sendspin.SendspinReceiverDevice) entry.device).isServer()) {
                // the leader of a group says so: the members are not listed of their own
                de.yaacc.sendspin.SendspinHub hub = de.yaacc.sendspin.SendspinHub.getShared(box.getContext());
                if (hub.groups().isLeader(entry.deviceId)) {
                    text += "\n" + box.getContext().getString(R.string.sendspin_row_group_leader,
                            SendspinRowBinder.memberNames(box.getContext(), hub, entry.deviceId));
                }
            }
            box.setText(text);
            box.setChecked(picked.contains(entry.deviceId));
            requestFocusIfFirst(position, box);
        } else if (holder instanceof ReceiverHolder) {
            ReceiverHolder receiverHolder = (ReceiverHolder) holder;
            rowBinder.bind(receiverHolder.views, entry.device);
            if (entry.device instanceof SnapcastGroupDevice) {
                entry.snapcastRow = rowBinder.snapcastRowOf((SnapcastGroupDevice) entry.device);
            }
            requestFocusIfFirst(position, receiverHolder.itemView);
        } else {
            bindSession((SessionHolder) holder, entry);
        }
    }

    private void requestFocusIfFirst(int position, View focusTarget) {
        if (focusFirstReceiver && position == firstReceiverPosition()) {
            focusFirstReceiver = false;
            focusTarget.post(focusTarget::requestFocus);
        }
    }

    private void bindSession(SessionHolder holder, Entry entry) {
        Player player = entry.player;
        entry.boundSignature = sessionSignature(player);
        // Untrusted LAN strings: plain setText only.
        holder.name.setText(player.getName());
        String title = player.getCurrentItemTitle();
        if (title != null && !title.trim().isEmpty()) {
            holder.title.setText(title);
            holder.title.setVisibility(View.VISIBLE);
        } else {
            holder.title.setVisibility(View.GONE);
        }
        if (entry.orphan && entry.deviceId != null) {
            holder.device.setText(entry.deviceId);
            holder.device.setVisibility(View.VISIBLE);
        } else {
            holder.device.setVisibility(View.GONE);
        }

        String artTag = "P:" + player.getId();
        holder.art.setTag(artTag);
        if (player.getIcon() != null) {
            holder.art.setImageBitmap(player.getIcon());
        } else if (player.getIconResourceId() == R.drawable.yaacc48_24_png) {
            holder.art.setImageResource(R.drawable.yaacc48_24_png);
        } else {
            holder.art.setImageDrawable(ThemeHelper.tintDrawable(
                    ResourcesCompat.getDrawable(context.getResources(), player.getIconResourceId(), context.getTheme()),
                    context.getTheme()));
        }
        if (player.getAlbumArt() != null) {
            // The tag makes the task drop its result if this row was recycled meanwhile.
            new IconDownloadTask(holder.art, artTag).execute(Uri.parse(player.getAlbumArt().toString()));
        }
    }

    private static String sessionSignature(Player player) {
        return player.getName() + "|" + player.getCurrentItemTitle() + "|" + player.getAlbumArt();
    }

    private long stableId(String key) {
        Long id = stableIds.get(key);
        if (id == null) {
            id = (long) stableIds.size();
            stableIds.put(key, id);
        }
        return id;
    }

    private Entry entryAt(int position) {
        return position == RecyclerView.NO_POSITION || position >= entries.size() ? null : entries.get(position);
    }

    private int receiverPosition(String deviceId) {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.kind == Row.Kind.RECEIVER && Objects.equals(entry.deviceId, deviceId)) {
                return i;
            }
        }
        return RecyclerView.NO_POSITION;
    }

    private int firstReceiverPosition() {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).kind == Row.Kind.RECEIVER) {
                return i;
            }
        }
        return RecyclerView.NO_POSITION;
    }

    static final class ReceiverHolder extends RecyclerView.ViewHolder {
        final ReceiverRowBinder.RowViews views;

        ReceiverHolder(@NonNull View itemView) {
            super(itemView);
            views = new ReceiverRowBinder.RowViews(itemView);
        }
    }

    static final class PickHolder extends RecyclerView.ViewHolder {
        final CheckBox box;

        PickHolder(@NonNull CheckBox itemView) {
            super(itemView);
            box = itemView;
        }
    }

    static final class SessionHolder extends RecyclerView.ViewHolder {
        final ImageView art;
        final TextView name;
        final TextView title;
        final TextView device;

        SessionHolder(@NonNull View itemView) {
            super(itemView);
            art = itemView.findViewById(R.id.deviceSheetSessionArt);
            name = itemView.findViewById(R.id.deviceSheetSessionName);
            title = itemView.findViewById(R.id.deviceSheetSessionTitle);
            device = itemView.findViewById(R.id.deviceSheetSessionDevice);
        }
    }
}
