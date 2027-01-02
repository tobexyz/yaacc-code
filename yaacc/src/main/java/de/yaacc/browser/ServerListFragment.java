/*
 * Copyright (C) 2014 Tobias Schoene www.yaacc.de
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA 02111-1307, USA.
 */
package de.yaacc.browser;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.res.ResourcesCompat;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.google.android.material.switchmaterial.SwitchMaterial;

import org.fourthline.cling.model.meta.Device;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

import de.yaacc.R;
import de.yaacc.Yaacc;
import de.yaacc.upnp.UpnpClient;
import de.yaacc.upnp.UpnpClientListener;
import de.yaacc.upnp.server.configuration.YaaccUpnpServerControlActivity;
import de.yaacc.util.FormatHelper;
import de.yaacc.util.ThemeHelper;
import de.yaacc.util.YaaccLogger;

/**
 * Activity for browsing devices and folders. Represents the entrypoint for the whole application.
 *
 * @author @author Tobias Schoene (the openbit)
 */
public class ServerListFragment extends Fragment implements
        UpnpClientListener, OnBackPressedListener {
    private UpnpClient upnpClient = null;
    private RecyclerView contentList;
    /**
     * The remote control (D-pad) focus belongs on a server when the list is shown (issue 350): the first one at the start of the app, the one that was
     * open after back. Set when the view is created and used up the first time the servers have rows, so a server that is found later does not
     * pull the focus away from where the user is.
     */
    private boolean pendingInitialFocus;
    /** The adapters behind the list in order (to know how many rows come before the servers). */
    private List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> listParts;
    private BrowseDeviceAdapter bDeviceAdapter;
    private StreamingPermissionHelper streamingPermissionHelper;
    private LocalPickController localPick;
    private ShutdownTimerController shutdownTimerController;
    private ShutdownTimerController.Display shutdownTimerDisplay;
    // true when the host shows the timer in its toolbar: top-level layout, no timer rows
    private boolean hostProvidesShutdownTimer;
    private static final long RECEIVER_REFRESH_DELAY_MS = 300;
    // Top-level layout only: the receivers section (the rows of the device sheet), its hint and its live subscriptions.
    private DeviceSheetAdapter receiverAdapter;
    private SectionHintAdapter receiversHint;
    private ReceiverLiveUpdates receiverLive;
    // device events come in floods: the rows are rebuilt once after a burst
    private Coalescer receiverRefresh;
    // the running players as the third section (the mini-player rows); the header shows while a player exists
    private MiniPlayerBar playersBar;
    private SectionHeaderAdapter playersHeader;
    // top-level layout only: the switch of the phone's own Snapcast client (task 12.17), null in the classic layout
    private SnapcastSwitchBar snapcastBar;
    private SendspinSwitchBar sendspinBar;


    /**
     * load app preferences
     *
     * @return app preferences
     */
    private SharedPreferences getPreferences() {
        return PreferenceManager
                .getDefaultSharedPreferences(requireActivity().getApplicationContext());

    }

    @Override
    // Permission change affects the status of every row, so all rows must rebind.
    @SuppressLint("NotifyDataSetChanged")
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        localPick = new LocalPickController(this);
        streamingPermissionHelper = new StreamingPermissionHelper(requireContext(), () -> {
            if (bDeviceAdapter != null) {
                bDeviceAdapter.notifyDataSetChanged();
            }
            // a live stream that the card "Play from this device" waited for goes on to the receivers
            localPick.onLiveStreamingChanged();
        });
        localPick.setLivePermissionRequest(() -> {
            // the audio capture needs RECORD_AUDIO on top of the screen capture permission (as on the server card)
            if (!streamingPermissionHelper.hasRecordAudioPermission()) {
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},
                        StreamingPermissionHelper.REQUEST_CODE_RECORD_AUDIO);
                return;
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                requestScreenCapturePermission(); // the live streams of this phone need Android 10
            }
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        // MediaProjection stop events refresh the server row only while this screen is started
        streamingPermissionHelper.registerStopCallback();
        if (shutdownTimerController != null) {
            shutdownTimerController.attach(shutdownTimerDisplay);
        }
        if (receiverLive != null) {
            // receivers and players may have come or gone while the page was not shown
            receiverLive.start(true);
        }
        if (playersBar != null) {
            playersBar.bind();
        }
        if (snapcastBar != null) {
            snapcastBar.bind();
        }
    }

    @Override
    public void onStop() {
        if (playersBar != null) {
            playersBar.unbind();
        }
        if (receiverLive != null) {
            receiverLive.stop();
        }
        streamingPermissionHelper.unregisterStopCallback();
        if (shutdownTimerController != null) {
            shutdownTimerController.detach();
        }
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        // the display lambda holds this view hierarchy; the fragment instance can outlive it
        shutdownTimerDisplay = null;
        snapcastBar = null;
        sendspinBar = null;
        if (playersBar != null) {
            playersBar.unbind();
            playersBar = null;
        }
        playersHeader = null;
        if (receiverLive != null) {
            receiverLive.stop();
            receiverLive = null;
        }
        if (receiverAdapter != null) {
            receiverAdapter.release(); // stops the binder's executor thread
            receiverAdapter = null;
        }
        if (receiverRefresh != null) {
            receiverRefresh.cancel();
            receiverRefresh = null;
        }
        receiversHint = null;
        // the client lives as long as the application and has no other way to forget us
        if (upnpClient != null) {
            upnpClient.removeUpnpClientListener(this);
        }
        super.onDestroyView();
    }

    /**
     * The server list is the top of the app: back is not handled here, the activity puts the app in the background (task 12.1). The
     * app is not closed by back; the exit button and the idle timer close it.
     *
     * @return false: not consumed
     */
    public boolean onBackPressed() {
        YaaccLogger.d(ServerListFragment.class.getName(), "onBackPressed()");
        return false;
    }

    /**
     * Shows all available devices in the main device list.
     */
    private void populateDeviceList() {
        //FIXME: Cache should be able to decide whether it is used for browsing or for devices lists
        //IconDownloadCacheHandler.getInstance().resetCache();
        //https://www.digitalocean.com/community/tutorials/android-recyclerview-android-cardview-example-tutorial
        if (getActivity() != null) {
            getActivity().runOnUiThread(() -> {
                RecyclerView deviceList = contentList;
                if (deviceList.getAdapter() == null) {
                    bDeviceAdapter = new BrowseDeviceAdapter(getActivity(), deviceList, upnpClient, new ArrayList<>(upnpClient.getDevicesProvidingContentDirectoryService()));
                    // Set permission callback for streaming buttons
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        bDeviceAdapter.setPermissionCallback(() -> {
                            // the audio capture needs RECORD_AUDIO on top of the screen capture permission
                            if (!streamingPermissionHelper.hasRecordAudioPermission()) {
                                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},
                                        StreamingPermissionHelper.REQUEST_CODE_RECORD_AUDIO);
                                return;
                            }
                            requestScreenCapturePermission();
                        });
                    }
                    // the card "Play from this device" comes directly after the last server
                    List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts = new ArrayList<>();
                    if (receiverAdapter != null) {
                        // the sections: servers (with the one refresh button), receivers, players; a line above each but the first
                        parts.add(new SectionHeaderAdapter(R.string.browser_servers_header, R.drawable.ic_baseline_sensors_32,
                                this::searchDevices, false));
                    }
                    parts.add(bDeviceAdapter);
                    parts.add(new PickCardAdapter(localPick::pickFiles, localPick::pickFolder,
                            () -> localPick.playLiveStream(true), () -> localPick.playLiveStream(false)));
                    if (receiverAdapter != null) {
                        parts.add(new SectionHeaderAdapter(R.string.browser_receivers_header, R.drawable.ic_baseline_devices_32,
                                null, true));
                        parts.add(receiverAdapter);
                        parts.add(receiversHint);
                        parts.add(playersHeader);
                        parts.add(playersBar.adapter());
                    }
                    listParts = parts;
                    deviceList.setAdapter(new androidx.recyclerview.widget.ConcatAdapter(parts));
                    refreshReceivers();
                } else {
                    bDeviceAdapter.setDevices(new LinkedList<>(upnpClient.getDevicesProvidingContentDirectoryService()));
                    if (receiverRefresh != null) {
                        receiverRefresh.trigger();
                    }
                }
                focusServerOnce();
            });

        }
    }

    /**
     * Puts the focus of a remote control on the server that was open, else the first one (issue 350). Once per creation of the view, when the
     * servers have rows; never in the touch mode and never when the focus is in the list already.
     */
    private void focusServerOnce() {
        if (!pendingInitialFocus || contentList == null || bDeviceAdapter == null || !isAdded()) {
            return;
        }
        if (contentList.isInTouchMode() || userMovedFocusInto(contentList, keyWasPressed())) {
            pendingInitialFocus = false;
            return;
        }
        int servers = bDeviceAdapter.getItemCount();
        if (servers == 0) {
            return; // wait for the first server
        }
        List<String> ids = new ArrayList<>(servers);
        for (int i = 0; i < servers; i++) {
            Device<?, ?, ?> device = bDeviceAdapter.getItem(i);
            ids.add(device == null || device.getIdentity() == null ? null : device.getIdentity().getUdn().getIdentifierString());
        }
        int server = FocusTarget.server(ids, ServerFocusMemory.get());
        int before = 0; // the rows that come before the servers (the header of the top-level page)
        if (listParts != null) {
            for (RecyclerView.Adapter<? extends RecyclerView.ViewHolder> part : listParts) {
                if (part == bDeviceAdapter) {
                    break;
                }
                before += part.getItemCount();
            }
        }
        pendingInitialFocus = false;
        if (server >= 0) {
            focusRow(before + server, 10);
        }
    }

    /**
     * Whether the focus is in the list because the user put it there. The system puts it there itself when a screen comes up: on the list as a whole,
     * or on the refresh button of the servers header (the first view that can take it), before the servers are in, or on any other view it finds first. That is not the user's choice:
     * only a focus in the list after a key of the user is.
     */
    static boolean userMovedFocusInto(RecyclerView list, boolean keyPressed) {
        View focused = list.findFocus();
        return keyPressed && focused != null && focused != list && focused.getId() != R.id.sectionHeaderRefresh;
    }

    /**
     * Whether the user pressed a key in the list. The system puts a focus somewhere in a list that comes up, on any view it finds first (a view of a receiver row, as the D-pad test found
     * after back from a server), and that focus must not keep the focus from the server. A list that does not tell counts as a yes: the focus in it is the user's.
     */
    private boolean keyWasPressed() {
        return !(contentList instanceof FocusMemoryRecyclerView) || ((FocusMemoryRecyclerView) contentList).wasKeyPressed();
    }

    private void focusRow(final int position, final int attemptsLeft) {
        RecyclerView list = contentList;
        if (list == null || !isAdded() || userMovedFocusInto(list, keyWasPressed())) {
            return; // the user moved the focus into the list meanwhile, or the screen is gone
        }
        if (!list.isAttachedToWindow()) {
            // the servers can be in before the window has the list (a slow start): wait for it like for the rows
            if (attemptsLeft > 0) {
                list.postDelayed(() -> focusRow(position, attemptsLeft - 1), 60);
            }
            return;
        }
        RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        if (holder != null) {
            holder.itemView.requestFocus();
            return;
        }
        if (attemptsLeft > 0) {
            list.postDelayed(() -> focusRow(position, attemptsLeft - 1), 60); // the rows are laid out a frame or more later
        }
    }

    /**
     * The receivers section (top-level layout): rebuilds the rows from the receivers and players known now and tells the live
     * subscriptions about receivers that came after the page started. Main thread.
     */
    private void refreshReceivers() {
        if (receiverAdapter == null) {
            return;
        }
        receiverAdapter.refresh(); // shows or hides the hint, see init
        if (receiverLive != null) {
            receiverLive.devicesChanged();
        }
    }

    /** The refresh buttons of the section headers: one search finds servers and receivers. */
    private void searchDevices() {
        FragmentActivity activity = getActivity();
        if (activity != null) {
            activity.runOnUiThread(() -> Toast.makeText(activity, R.string.search_devices, Toast.LENGTH_LONG).show());
        }
        upnpClient.searchDevices();
    }

    @androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.Q)
    private void requestScreenCapturePermission() {
        android.content.Intent intent = streamingPermissionHelper.createRequestIntent();
        if (intent != null) {
            startActivityForResult(intent, de.yaacc.upnp.server.media.MediaProjectionHelper.REQUEST_CODE_MEDIA_PROJECTION);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @androidx.annotation.NonNull String[] permissions,
                                           @androidx.annotation.NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != StreamingPermissionHelper.REQUEST_CODE_RECORD_AUDIO) {
            return;
        }
        boolean granted = grantResults.length > 0
                && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        streamingPermissionHelper.onRecordAudioResult(granted);
        if (granted && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            requestScreenCapturePermission();
        }
    }

    /**
     * Refreshes the shown devices when device is added.
     */
    @Override
    public void deviceAdded(Device<?, ?, ?> device) {
        populateDeviceList();
    }

    /**
     * Refreshes the shown devices when device is removed.
     */
    @Override
    public void deviceRemoved(Device<?, ?, ?> device) {
        YaaccLogger.d(this.getClass().toString(), "device removal called");

        populateDeviceList();

    }

    @Override
    public void deviceUpdated(Device<?, ?, ?> device) {
        populateDeviceList();
    }

    @Override
    public void receiverDeviceRemoved(Device<?, ?, ?> device) {

    }

    @Override
    public void receiverDeviceAdded(Device<?, ?, ?> device) {

    }

    @Override
    public void onResume() {
        super.onResume();
        // Trigger UPnP discovery to find new devices
        if (upnpClient != null && upnpClient.isInitialized()) {
            upnpClient.searchDevices();
        }
        //refresh device list
        Thread thread = new Thread(this::populateDeviceList);
        thread.start();
        setLocalServerState(getView());
        if (snapcastBar != null) {
            snapcastBar.bind(); // the settings may have switched Snapcast or its services on or off
        }
        if (sendspinBar != null) {
            sendspinBar.bind(); // the settings may have switched Sendspin or the player on or off
        }
    }

    private void init(Bundle savedInstanceState, View view) {
        // local server startup
        upnpClient = ((Yaacc) requireActivity().getApplicationContext()).getUpnpClient();

        // Define where to show the folder contents for media
        contentList = view.findViewById(R.id.serverList);
        contentList.setLayoutManager(new LinearLayoutManager(getActivity()));
        contentList.setFocusable(true);
        contentList.setFocusableInTouchMode(false); // Good for D-Pad primary interaction
        contentList.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        pendingInitialFocus = true;
        ImageButton refresh = view.findViewById(R.id.serverListRefreshButton); // classic layout; the top-level layout has it in its headers
        if (refresh != null) {
            Drawable refreshIcon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_refresh_32, getContext().getTheme()), getContext().getTheme());
            refresh.setImageDrawable(refreshIcon);
            refresh.setOnClickListener((v) -> searchDevices());
        }
        Drawable icon;
        if (hostProvidesShutdownTimer) {
            // servers and receivers in one list: the receivers are the rows of the device sheet
            RecyclerView.ItemAnimator animator = contentList.getItemAnimator();
            if (animator instanceof SimpleItemAnimator) {
                // no cross-fade of a row that is updated live (the sheet has no animator at all; here rows still move smoothly)
                ((SimpleItemAnimator) animator).setSupportsChangeAnimations(false);
            }
            receiverAdapter = DeviceSheetAdapter.receiversOnly(requireContext(), upnpClient);
            receiversHint = new SectionHintAdapter();
            // after every rebuild of the rows (also those of player events): "none found" while only this phone is listed
            receiverAdapter.setOnRefreshed(() -> {
                if (receiversHint != null && receiverAdapter != null) {
                    receiversHint.setVisible(SectionHintAdapter.noRemoteReceiver(receiverAdapter.receiverIds()));
                }
            });
            Handler mainHandler = new Handler(Looper.getMainLooper());
            receiverLive = new ReceiverLiveUpdates(ReceiverLiveUpdates.forApp(upnpClient, mainHandler), receiverAdapter);
            receiverRefresh = new Coalescer(Coalescer.forHandler(mainHandler), this::refreshReceivers, RECEIVER_REFRESH_DELAY_MS);
            // the third section: the running players, hidden with its header while there is none (bound between onStart and onStop)
            playersHeader = new SectionHeaderAdapter(R.string.browser_players_header, R.drawable.ic_baseline_playlist_play_32, null, true);
            playersHeader.setVisible(false);
            playersBar = new MiniPlayerBar(requireContext(), upnpClient, visible -> {
                if (playersHeader != null) {
                    playersHeader.setVisible(visible);
                }
            });
            // started by onStart, which always follows the creation of the view
        }
        snapcastBar = SnapcastSwitchBar.of(requireContext(), view);
        sendspinBar = SendspinSwitchBar.of(requireContext(), view);
        if (sendspinBar != null) {
            sendspinBar.bind();
        }
        setLocalServerState(view);
        SwitchMaterial localServerEnabledSwitch = view.findViewById(R.id.serverListLocalServerEnabled);
        localServerEnabledSwitch.setOnClickListener((v -> {
            getPreferences().edit().putBoolean(v.getContext().getString(R.string.settings_local_server_chkbx), localServerEnabledSwitch.isChecked()).apply();
            if (v.getContext() instanceof BrowserHost) {
                setLocalServerState(view);
            }
        }));
        ImageButton localServerSettings = view.findViewById(R.id.serverListLocalServerSettings);
        icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_settings_32, getContext().getTheme()), getContext().getTheme());
        localServerSettings.setImageDrawable(icon);
        localServerSettings.setOnClickListener(v -> {
            Intent intent = new Intent(getContext(), YaaccUpnpServerControlActivity.class);
            startActivity(intent);
        });
        if (!hostProvidesShutdownTimer) {
            TextView shutdowwnRemainingTextView = view.findViewById(R.id.serverListShutdownTimerRemaining);
            SwitchMaterial shutdownTimerSwitch = (SwitchMaterial) view.findViewById(R.id.serverListShutdownTimerEnabled);
            shutdownTimerController = new ShutdownTimerController((Yaacc) requireActivity().getApplicationContext(),
                    getPreferences(), getString(R.string.settings_shutdown_timer));
            // The display holds views, so the controller only keeps it between onStart and onStop
            shutdownTimerDisplay = (millis, running) -> {
                shutdowwnRemainingTextView.setText(FormatHelper.parseMillisToTimeStringTo(millis));
                shutdownTimerSwitch.setChecked(running);
            };

            shutdownTimerSwitch.setOnClickListener(v -> {
                if (shutdownTimerSwitch.isChecked()) {
                    shutdownTimerController.start();
                } else {
                    shutdownTimerController.stop();
                }
            });
            ImageButton shutdowwnSettingsImageView = view.findViewById(R.id.serverListSetShutdownTimer);
            icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_settings_32, getContext().getTheme()), getContext().getTheme());
            shutdowwnSettingsImageView.setImageDrawable(icon);
            shutdowwnSettingsImageView.setOnClickListener(v ->
                    shutdownTimerController.showPicker(requireActivity().getSupportFragmentManager(), getString(R.string.shutdown_timer)));
        }

        // add ourself as listener
        upnpClient.addUpnpClientListener(this);
        Thread thread = new Thread(this::populateDeviceList);
        thread.start();
    }

    private void setLocalServerState(View view) {
        SwitchMaterial localServerEnabledSwitch = view.findViewById(R.id.serverListLocalServerEnabled);
        localServerEnabledSwitch.setChecked(PreferenceManager.getDefaultSharedPreferences(getContext()).getBoolean(getContext().getString(R.string.settings_local_server_chkbx), false));
        ImageView providerImageView = view.findViewById(R.id.serverListProviderEnabled);
        if (getPreferences().getBoolean(getContext().getString(R.string.settings_local_server_provider_chkbx), false)) {
            Drawable icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_sensors_32, getContext().getTheme()), getContext().getTheme());
            providerImageView.setImageDrawable(icon);
            describeStatusIcon(providerImageView, R.string.settings_local_server_provider_on);
        } else {
            Drawable icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_sensors_off_32, getContext().getTheme()), getContext().getTheme());
            providerImageView.setImageDrawable(icon);
            describeStatusIcon(providerImageView, R.string.settings_local_server_provider_off);
        }
        ImageView receiverImageView = view.findViewById(R.id.serverListReceiverEnabled);
        if (getPreferences().getBoolean(getContext().getString(R.string.settings_local_server_receiver_chkbx), false)) {
            Drawable icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_devices_24, getContext().getTheme()), getContext().getTheme());
            receiverImageView.setImageDrawable(icon);
            describeStatusIcon(receiverImageView, R.string.settings_local_server_receiver_on);
        } else {
            Drawable icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_desktop_access_disabled_32, getContext().getTheme()), getContext().getTheme());
            receiverImageView.setImageDrawable(icon);
            describeStatusIcon(receiverImageView, R.string.settings_local_server_receiver_off);
        }
        ImageView proxyImageView = view.findViewById(R.id.serverListProxyEnabled);
        if (getPreferences().getBoolean(getContext().getString(R.string.settings_local_server_proxy_chkbx), false)) {
            Drawable icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_import_export_24, getContext().getTheme()), getContext().getTheme());
            proxyImageView.setImageDrawable(icon);
            describeStatusIcon(proxyImageView, R.string.settings_local_server_proxy_on);
        } else {
            Drawable icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_mobiledata_off_24, getContext().getTheme()), getContext().getTheme());
            proxyImageView.setImageDrawable(icon);
            describeStatusIcon(proxyImageView, R.string.settings_local_server_proxy_off);
        }
    }

    /**
     * The status icons carry a description only in the top-level layout (fragment_server_root.xml,
     * where the footer owns them); the classic layout keeps them hidden from accessibility as before.
     */
    private void describeStatusIcon(ImageView icon, int descriptionRes) {
        if (hostProvidesShutdownTimer) {
            icon.setContentDescription(getString(descriptionRes));
        }
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {

        // The top-level layout of the new browser leaves the timer rows out: its toolbar has the timer.
        hostProvidesShutdownTimer = getActivity() instanceof BrowserHost
                && ((BrowserHost) getActivity()).providesShutdownTimer();
        return inflater.inflate(hostProvidesShutdownTimer
                ? R.layout.fragment_server_root : R.layout.fragment_server_list, container, false);
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        init(savedInstanceState, view);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        streamingPermissionHelper.onPermissionResult(requestCode, resultCode, data);
    }
}
