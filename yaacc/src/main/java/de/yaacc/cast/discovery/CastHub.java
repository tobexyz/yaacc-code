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
package de.yaacc.cast.discovery;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;

import androidx.preference.PreferenceManager;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

import de.yaacc.R;
import de.yaacc.multiroom.discovery.DiscoveryGate;
import de.yaacc.multiroom.engine.MonotonicClock;
import de.yaacc.util.PreferencesStringStore;

/**
 * The app-wide Cast part, the counterpart of the FCast hub (issue 372): the directory of devices, the devices added by hand, the remembered selection, the service
 * discovery and the gate that runs it only while a receivers page is visible and the switch is on. It does nothing until a page tells it to ({@link #pageStarted()}): no
 * thread, no socket, no multicast lock. With the switch off no Cast device is in any list.
 */
public final class CastHub implements CastReceiverSource {
    private static final long GRACE_MILLIS = CastDirectory.DEFAULT_GRACE_MILLIS;

    private static CastHub shared;

    private final Context context;
    private final CastDirectory directory = new CastDirectory(MonotonicClock.SYSTEM, GRACE_MILLIS);
    private final CastDiscoveryLog discoveryLog = new CastDiscoveryLog();
    private final CastNsd nsd;
    private final CastStoredReceivers manualDevices;
    private final CastReceivers receivers;
    private final DiscoveryGate gate;
    private final SharedPreferences.OnSharedPreferenceChangeListener settingListener;

    private CastHub(Context context) {
        this.context = context.getApplicationContext();
        this.manualDevices = new CastStoredReceivers(new PreferencesStringStore(this.context, CastSettings.KEY_MANUAL_DEVICES), CastStoredReceivers.MAX_MANUAL);
        CastStoredReceivers remembered = new CastStoredReceivers(new PreferencesStringStore(this.context, CastSettings.KEY_REMEMBERED_DEVICES),
                CastStoredReceivers.MAX_REMEMBERED);
        this.nsd = new CastNsd(this.context, directory, discoveryLog);
        this.receivers = new CastReceivers(directory, () -> new CastReceiverDevice.Labels(this.context.getString(R.string.cast_offline)), remembered);
        directory.setManual(manualDevices.list());
        receivers.restore();
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this.context);
        this.gate = new DiscoveryGate(() -> CastSettings.isSearchEnabled(preferences::getBoolean),
                new DiscoveryGate.Discovery() {
                    @Override
                    public void start() {
                        nsd.start();
                    }

                    @Override
                    public void stop() {
                        nsd.stop();
                        directory.discoveryStopped();
                    }
                }, directory::clearDiscovered);
        this.settingListener = (changed, key) -> {
            if (CastSettings.isSupportKey(key)) {
                gate.settingChanged();
                directory.setManual(manualDevices.list()); // tells the lists: the devices come or go with the switch
            }
        };
        preferences.registerOnSharedPreferenceChangeListener(settingListener);
    }

    /** The one hub of the process. */
    public static synchronized CastHub getShared(Context context) {
        if (shared == null) {
            shared = new CastHub(context);
        }
        return shared;
    }

    /** A receivers page became visible: the scan starts if the switch is on. */
    public void pageStarted() {
        gate.pageStarted();
    }

    /** A receivers page was hidden: the scan stops when no page needs it. */
    public void pageStopped() {
        gate.pageStopped();
    }

    /** For a window that wants the scan while it is open (the devices list of the settings): give the lease back with {@code close()}. */
    public DiscoveryGate.Lease diagnosticsOpened() {
        return gate.pageLease();
    }

    public void addChangeListener(CastDirectory.Listener listener) {
        directory.addListener(listener);
    }

    public void removeChangeListener(CastDirectory.Listener listener) {
        directory.removeListener(listener);
    }

    /** The devices typed in by the user. */
    public List<CastDirectory.Known> manualDevices() {
        return manualDevices.list();
    }

    /** Adds a device by hand; the list of receivers is updated at once. */
    public CastStoredReceivers.AddResult addManual(CastEndpoint endpoint, String name) {
        synchronized (manualDevices) { // the stored list and the directory must see the same order of changes
            CastStoredReceivers.AddResult result = manualDevices.add(endpoint, name);
            if (result == CastStoredReceivers.AddResult.ADDED) {
                directory.setManual(manualDevices.list());
            }
            return result;
        }
    }

    /** Removes a device that was added by hand. @return true if it was in the list */
    public boolean removeManual(CastEndpoint endpoint) {
        synchronized (manualDevices) {
            boolean removed = manualDevices.remove(endpoint);
            if (removed) {
                directory.setManual(manualDevices.list());
            }
            return removed;
        }
    }

    /** The report of the discovery for the user to copy: what was browsed, what the system said, the devices known. */
    public String discoveryReport() {
        boolean enabled = CastSettings.isSupportEnabled(PreferenceManager.getDefaultSharedPreferences(context)::getBoolean);
        CastDiscoveryReport.Facts facts = new CastDiscoveryReport.Facts(enabled, nsd.isStarted(), isWifiConnected(), nsd.lockState(),
                Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE);
        return CastDiscoveryReport.build(facts, directory.snapshot(), discoveryLog.snapshot());
    }

    private Boolean isWifiConnected() {
        try {
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) {
                return null;
            }
            Network network = manager.getActiveNetwork();
            NetworkCapabilities capabilities = network == null ? null : manager.getNetworkCapabilities(network);
            return capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /** The devices as the directory knows them (found, typed in, remembered), for the list of the settings. */
    public List<CastDirectory.Entry> entries() {
        return directory.snapshot();
    }

    private boolean isSupportOn() {
        return CastSettings.isSupportEnabled(PreferenceManager.getDefaultSharedPreferences(context)::getBoolean);
    }

    @Override
    public List<CastReceiverDevice> receivers() {
        if (!isSupportOn()) {
            return Collections.emptyList(); // Cast is switched off: no card in the lists
        }
        return receivers.receivers();
    }

    @Override
    public CastReceiverDevice findReceiver(String receiverId) {
        if (!isSupportOn()) {
            return null;
        }
        return receivers.findReceiver(receiverId);
    }

    @Override
    public void selectionChanged(Collection<String> receiverIds) {
        receivers.selectionChanged(receiverIds);
    }
}
