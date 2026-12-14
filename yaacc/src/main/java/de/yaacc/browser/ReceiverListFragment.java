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

import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import de.yaacc.util.YaaccLogger;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.Toast;

import androidx.core.content.res.ResourcesCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.fourthline.cling.model.meta.Device;

import java.util.LinkedList;

import de.yaacc.R;
import de.yaacc.Yaacc;
import de.yaacc.upnp.UpnpClient;
import de.yaacc.upnp.UpnpClientListener;
import de.yaacc.util.ThemeHelper;
import de.yaacc.util.image.IconDownloadCacheHandler;

/**
 * Activity for browsing devices and folders. Represents the entrypoint for the whole application.
 *
 * @author Tobias Schoene (the openbit)
 */
public class ReceiverListFragment extends Fragment implements
        UpnpClientListener, OnBackPressedListener {
    protected RecyclerView contentList;
    private UpnpClient upnpClient = null;
    private BrowseReceiverDeviceAdapter bDeviceAdapter;
    // Shared with the device sheet; this tab subscribes only while resumed.
    private final RendererStatusMonitor.StatusListener statusListener = status -> {
        if (bDeviceAdapter != null) {
            bDeviceAdapter.updateStatus(status);
        }
    };

    // power, input and group of the receivers that support groups
    private final YxcRowFeed groupFeed = new YxcRowFeed(udn -> {
        if (bDeviceAdapter != null) {
            bDeviceAdapter.onGroupStateChanged(udn);
        }
    });

    // the Snapcast groups, the FCast receivers and the Sendspin players follow their hubs while this tab is shown: the searches of the hubs run and
    // the list is rebuilt when they change (connections open and searches run only between onResume and onPause; #355)
    private ReceiverTabLiveSources liveSources;

    @Override
    public void onResume() {
        super.onResume();
        if (liveSources == null && getContext() != null) {
            liveSources = ReceiverTabLiveSources.forApp(getContext().getApplicationContext(), new Handler(Looper.getMainLooper()),
                    this::populateReceiverDeviceList);
        }
        if (liveSources != null) {
            liveSources.start();
        }
        Thread thread = new Thread(new Runnable() {

            @Override
            public void run() {
                populateReceiverDeviceList();
            }
        });
        thread.start();
        
        // Start monitoring when fragment visible
        if (upnpClient != null) {
            RendererStatusMonitor.getShared().subscribe(statusListener, upnpClient.getDevicesProvidingAvTransportService());
            groupFeed.start(upnpClient.getDevicesProvidingAvTransportService());
            // Re-sort after a short delay to allow status updates to arrive
            if (bDeviceAdapter != null) {
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (bDeviceAdapter != null) {
                        bDeviceAdapter.sortAndNotify();
                    }
                }, 500);
            }
        }
        
        // Poll local device status every 2 seconds
        startLocalDevicePolling();
        // Volume and mute of the rows follow the receivers; the adapter may only be created a moment later
        if (bDeviceAdapter != null) {
            bDeviceAdapter.startLiveVolume();
        }
    }
    
    @Override
    public void onPause() {
        super.onPause();
        // Stop monitoring when fragment not visible
        RendererStatusMonitor.getShared().unsubscribe(statusListener);
        groupFeed.stop();
        if (liveSources != null) {
            liveSources.stop();
            liveSources = null;
        }
        stopLocalDevicePolling();
        if (bDeviceAdapter != null) {
            bDeviceAdapter.stopLiveVolume();
        }
    }
    
    private Handler localDeviceHandler = new Handler(Looper.getMainLooper());
    private Runnable localDevicePoller = new Runnable() {
        @Override
        public void run() {
            if (bDeviceAdapter != null) {
                bDeviceAdapter.updateLocalDeviceStatus();
                bDeviceAdapter.tickLiveVolume();
            }
            localDeviceHandler.postDelayed(this, 2000);
        }
    };
    
    private void startLocalDevicePolling() {
        localDeviceHandler.postDelayed(localDevicePoller, 2000);
    }
    
    private void stopLocalDevicePolling() {
        localDeviceHandler.removeCallbacks(localDevicePoller);
    }


    private void init(Bundle savedInstanceState, View view) {

        upnpClient = ((Yaacc) getActivity().getApplicationContext()).getUpnpClient();
        contentList = view.findViewById(R.id.receiverList);
        contentList.setLayoutManager(new LinearLayoutManager(getActivity()));
        contentList.setItemAnimator(null); // Disable animations to prevent flashing
        contentList.setFocusable(true);
        contentList.setFocusableInTouchMode(false); // Good for D-Pad primary interaction
        contentList.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        upnpClient.addUpnpClientListener(this);
        
        ImageButton refresh = view.findViewById(R.id.receiverListRefreshButton);
        Drawable icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_refresh_32, getContext().getTheme()), getContext().getTheme());
        refresh.setImageDrawable(icon);
        refresh.setOnClickListener((v) -> {
            if (getActivity() != null) {
                getActivity().runOnUiThread(() -> {
                    Toast.makeText(getActivity(), R.string.search_devices, Toast.LENGTH_LONG).show();
                });
            }
            upnpClient.searchDevices();
        });
        Thread thread = new Thread(() -> {
            populateReceiverDeviceList();
        });
        thread.start();
    }


    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }

    public boolean onBackPressed() {

        YaaccLogger.d(ReceiverListFragment.class.getName(), "onBackPressed() CurrentPosition");
        return true;
    }

    /**
     * Shows all available devices in the receiver device list.
     */
    private void populateReceiverDeviceList() {
        IconDownloadCacheHandler.getInstance().resetCache();
        if (getActivity() != null) {
            getActivity().runOnUiThread(new Runnable() {
                public void run() {
                    LinkedList<Device<?, ?, ?>> receiverDevices = new LinkedList<>(upnpClient.getDevicesProvidingAvTransportService());
                    if (bDeviceAdapter == null) {
                        bDeviceAdapter = new BrowseReceiverDeviceAdapter(getActivity(), upnpClient, contentList, receiverDevices, upnpClient.getReceiverDevices());
                        contentList.setAdapter(bDeviceAdapter);
                        if (isResumed()) {
                            bDeviceAdapter.startLiveVolume();
                        }
                    } else {
                        bDeviceAdapter.setDevices(receiverDevices);
                    }
                    if (isResumed()) {
                        groupFeed.start(receiverDevices); // a receiver that came while the tab is shown is watched too
                    }
                }
            });
        }
    }


    /**
     * Refreshes the shown devices when device is added.
     */
    @Override
    public void deviceAdded(Device<?, ?, ?> device) {
        populateReceiverDeviceList();
    }


    /**
     * Refreshes the shown devices when device is removed.
     */
    @Override
    public void deviceRemoved(Device<?, ?, ?> device) {
        populateReceiverDeviceList();
    }

    @Override
    public void deviceUpdated(Device<?, ?, ?> device) {

    }

    @Override
    public void receiverDeviceRemoved(Device<?, ?, ?> device) {

    }

    @Override
    public void receiverDeviceAdded(Device<?, ?, ?> device) {

    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {

        return inflater.inflate(R.layout.fragment_receiver_list, container, false);

    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        init(savedInstanceState, view);
    }
}