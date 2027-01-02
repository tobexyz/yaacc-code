/*
 * Copyright (C) 2013 Tobias Schoene www.yaacc.de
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
package de.yaacc.settings;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.preference.CheckBoxPreference;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import org.fourthline.cling.model.meta.Device;
import org.fourthline.cling.model.meta.RemoteDevice;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import de.yaacc.R;
import de.yaacc.snapcast.SnapcastHub;
import de.yaacc.snapcast.SnapcastRendererOutput;
import de.yaacc.snapcast.client.SnapcastClientPower;
import de.yaacc.snapcast.client.SnapcastClientPowerTexts;
import de.yaacc.snapcast.client.SnapcastClientPowers;
import de.yaacc.snapcast.client.SnapcastClientRuntime;
import de.yaacc.snapcast.client.SnapcastClientService;
import de.yaacc.upnp.UpnpClient;
import de.yaacc.upnp.server.ServerAutostart;
import de.yaacc.util.NetworkInterfaceManager;
import de.yaacc.util.YaaccLogger;

/**
 * @author Christoph Hähnel (eyeless)
 */
public class SettingsFragment extends PreferenceFragmentCompat {
    public static final String MANAGE_EXTERNAL_SEEKING = "manage_external_seeking_";

    /** The fragment that shows one page of the settings: the key is that of a screen of {@code preference.xml} (#377). */
    public static SettingsFragment forPage(String screenKey) {
        SettingsFragment fragment = new SettingsFragment();
        Bundle arguments = new Bundle();
        arguments.putString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT, screenKey);
        fragment.setArguments(arguments);
        return fragment;
    }

    /** The key of the page this fragment shows, null for the list of the features. */
    private String pageKey() {
        return getArguments() == null ? null : getArguments().getString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT);
    }

    @Override
    public void onResume() {
        super.onResume();
        // the title bar names the page; it is set again when the list is shown after back
        CharSequence pageTitle = getPreferenceScreen() == null ? null : getPreferenceScreen().getTitle();
        requireActivity().setTitle(SettingsTitles.forPage(pageKey(), pageTitle == null ? null : pageTitle.toString(),
                getString(R.string.title_activity_settings)));
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.preference, rootKey);
        EditTextPreference numberPreference = findPreference(getString(R.string.settings_browse_load_threads_key));
        if (numberPreference != null) {
            numberPreference.setOnBindEditTextListener(
                    editText -> editText.setInputType(InputType.TYPE_CLASS_NUMBER));
        }
        numberPreference = findPreference(getString(R.string.settings_browse_chunk_size_key));
        if (numberPreference != null) {
            numberPreference.setOnBindEditTextListener(
                    editText -> editText.setInputType(InputType.TYPE_CLASS_NUMBER));
        }

        androidx.preference.ListPreference themePreference = findPreference(getString(R.string.settings_theme_key));
        if (themePreference != null) {
            themePreference.setOnPreferenceChangeListener((preference, newValue) -> {
                AppCompatDelegate.setDefaultNightMode(
                        ThemeChoice.nightMode(newValue instanceof String ? (String) newValue : null));
                return true;
            });
        }

        androidx.preference.ListPreference logLevelPreference = findPreference(getString(R.string.settings_log_level_key));
        if (logLevelPreference != null) {
            logLevelPreference.setOnPreferenceChangeListener((preference, newValue) -> {
                if (newValue instanceof String) {
                    YaaccLogger.setLogLevel((String) newValue);
                }
                return true;
            });
        }

        // The boot receiver follows this setting (also applied at every start of the app, see Yaacc.onCreate). The listener runs
        // before the value is stored, so the new value is used.
        androidx.preference.CheckBoxPreference autostart = findPreference(getString(R.string.settings_autostart_chkbx));
        if (autostart != null) {
            autostart.setOnPreferenceChangeListener((preference, newValue) -> {
                ServerAutostart.applySetting(requireContext().getApplicationContext(), Boolean.TRUE.equals(newValue));
                return true;
            });
        }

        androidx.preference.Preference snapcastServers = findPreference(getString(R.string.settings_snapcast_servers));
        if (snapcastServers != null) {
            snapcastServers.setOnPreferenceClickListener(preference -> {
                SnapcastServersDialog.show(requireContext());
                return true;
            });
        }

        androidx.preference.Preference fcastReceivers = findPreference(getString(R.string.settings_fcast_receivers));
        if (fcastReceivers != null) {
            fcastReceivers.setOnPreferenceClickListener(preference -> {
                FCastReceiversDialog.show(requireContext());
                return true;
            });
        }

        androidx.preference.Preference sendspinPlayers = findPreference(getString(R.string.settings_sendspin_players));
        if (sendspinPlayers != null) {
            sendspinPlayers.setOnPreferenceClickListener(preference -> {
                SendspinPlayersDialog.show(requireContext());
                return true;
            });
        }

        androidx.preference.Preference sendspinServers = findPreference(getString(R.string.settings_sendspin_servers));
        if (sendspinServers != null) {
            sendspinServers.setOnPreferenceClickListener(preference -> {
                SendspinPlayersDialog.showServers(requireContext());
                return true;
            });
        }

        setUpSnapcastClient();
        setUpSnapcastCodecs();
        setUpRendererOutput();
        scrollToRequestedSection();

        // Populate renderer settings dynamically
        populateRendererSettings();

        // Populate network interface list
        populateNetworkInterfaceList();
    }

    /**
     * The output of the media renderer (task 9.1): "This device" or "Snapcast group". The chooser of the group is visible only
     * with the second; choosing the second without a group opens it at once. The summary of the group says which one is
     * stored (its name when the server is known, else the server), or that the stored value is damaged.
     */
    private void setUpRendererOutput() {
        final ListPreference output = findPreference(getString(R.string.settings_renderer_output));
        final androidx.preference.Preference group = findPreference(getString(R.string.settings_renderer_output_group));
        if (output == null || group == null) {
            return;
        }
        final ListPreference sendspin = findPreference(getString(R.string.settings_renderer_output_sendspin));
        // Sendspin is offered while its support is on (and while it is the stored output, so that the list shows it)
        boolean sendspinOffered = sendspin != null && (de.yaacc.sendspin.SendspinSettings.isEnabled(
                PreferenceManager.getDefaultSharedPreferences(requireContext())::getBoolean)
                || SnapcastRendererOutput.VALUE_SENDSPIN.equals(output.getValue()));
        if (sendspinOffered) {
            output.setEntries(new CharSequence[]{getString(R.string.settings_renderer_output_device),
                    getString(R.string.settings_renderer_output_group_option), getString(R.string.settings_renderer_output_sendspin_option)});
            output.setEntryValues(new CharSequence[]{SnapcastRendererOutput.VALUE_DEVICE, SnapcastRendererOutput.VALUE_GROUP,
                    SnapcastRendererOutput.VALUE_SENDSPIN});
        } else {
            output.setEntries(new CharSequence[]{getString(R.string.settings_renderer_output_device),
                    getString(R.string.settings_renderer_output_group_option)});
            output.setEntryValues(new CharSequence[]{SnapcastRendererOutput.VALUE_DEVICE, SnapcastRendererOutput.VALUE_GROUP});
        }
        group.setVisible(SnapcastRendererOutput.VALUE_GROUP.equals(output.getValue()));
        showRendererOutputSummary(output, output.getValue());
        updateRendererGroupSummary(group);
        if (sendspin != null) {
            fillSendspinTargets(sendspin);
            sendspin.setVisible(SnapcastRendererOutput.VALUE_SENDSPIN.equals(output.getValue()));
        }
        output.setOnPreferenceChangeListener((preference, newValue) -> {
            boolean isGroup = SnapcastRendererOutput.VALUE_GROUP.equals(newValue);
            group.setVisible(isGroup);
            if (sendspin != null) {
                boolean isSendspin = SnapcastRendererOutput.VALUE_SENDSPIN.equals(newValue);
                sendspin.setVisible(isSendspin);
                if (isSendspin) {
                    fillSendspinTargets(sendspin);
                }
            }
            showRendererOutputSummary(output, (String) newValue);
            if (isGroup && !SnapcastRendererOutput.isCanonicalGroupId(
                    PreferenceManager.getDefaultSharedPreferences(requireContext())
                            .getString(SnapcastRendererOutput.KEY_GROUP, null))) {
                SnapcastRendererGroupDialog.show(requireContext(), () -> updateRendererGroupSummary(group));
            }
            return true;
        });
        group.setOnPreferenceClickListener(preference -> {
            SnapcastRendererGroupDialog.show(requireContext(), () -> updateRendererGroupSummary(group));
            return true;
        });
    }

    /** The players and group leaders of this phone's hub for the Sendspin output; the stored one is shown even when it is not known now. */
    private void fillSendspinTargets(ListPreference sendspin) {
        if (!isAdded() || getContext() == null) {
            return;
        }
        List<CharSequence> names = new ArrayList<>();
        List<CharSequence> ids = new ArrayList<>();
        if (de.yaacc.sendspin.SendspinSettings.isEnabled(PreferenceManager.getDefaultSharedPreferences(requireContext())::getBoolean)) {
            for (de.yaacc.sendspin.SendspinHub.OutputTarget target : de.yaacc.sendspin.SendspinHub.getShared(requireContext()).outputTargets()) {
                names.add(de.yaacc.sendspin.SendspinRowText.clean(target.name));
                ids.add(target.receiverId);
            }
        }
        String stored = sendspin.getValue();
        boolean known = stored != null && ids.contains(stored);
        sendspin.setEntries(names.toArray(new CharSequence[0]));
        sendspin.setEntryValues(ids.toArray(new CharSequence[0]));
        if (names.isEmpty()) {
            sendspin.setSummary(R.string.settings_renderer_output_sendspin_none);
        } else if (stored == null || stored.isEmpty() || known) {
            sendspin.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        } else {
            sendspin.setSummaryProvider(null);
            sendspin.setSummary(R.string.settings_renderer_output_sendspin_not_available);
        }
    }

    // The output can also be chosen as a source of the OpenHome renderer (task 12.5): while this screen is shown it follows such a
    // change, so that both always show the same state. Kept in a field: the preferences hold their listeners weakly.
    private final SharedPreferences.OnSharedPreferenceChangeListener rendererOutputListener = (preferences, key) -> {
        if (SnapcastRendererOutput.KEY_OUTPUT.equals(key) || SnapcastRendererOutput.KEY_GROUP.equals(key)
                || SnapcastRendererOutput.KEY_SENDSPIN.equals(key)) {
            android.app.Activity activity = getActivity();
            if (activity != null) {
                activity.runOnUiThread(this::showRendererOutputAsStored);
            }
        }
    };

    @Override
    public void onStart() {
        super.onStart();
        PreferenceManager.getDefaultSharedPreferences(requireContext()).registerOnSharedPreferenceChangeListener(rendererOutputListener);
    }

    @Override
    public void onStop() {
        PreferenceManager.getDefaultSharedPreferences(requireContext()).unregisterOnSharedPreferenceChangeListener(rendererOutputListener);
        super.onStop();
    }

    /**
     * Makes the list, the chooser's visibility and its summary show what is stored now (somebody else changed it).
     */
    private void showRendererOutputAsStored() {
        if (!isAdded() || getContext() == null) {
            return;
        }
        final ListPreference output = findPreference(getString(R.string.settings_renderer_output));
        final androidx.preference.Preference group = findPreference(getString(R.string.settings_renderer_output_group));
        if (output == null || group == null) {
            return;
        }
        String stored = PreferenceManager.getDefaultSharedPreferences(requireContext())
                .getString(SnapcastRendererOutput.KEY_OUTPUT, SnapcastRendererOutput.VALUE_DEVICE);
        output.setValue(SnapcastRendererOutput.VALUE_GROUP.equals(stored) ? SnapcastRendererOutput.VALUE_GROUP
                : SnapcastRendererOutput.VALUE_SENDSPIN.equals(stored) ? SnapcastRendererOutput.VALUE_SENDSPIN
                : SnapcastRendererOutput.VALUE_DEVICE); // an unknown value shows as this device, as the renderer reads it (damaged)
        group.setVisible(SnapcastRendererOutput.VALUE_GROUP.equals(output.getValue()));
        showRendererOutputSummary(output, output.getValue());
        updateRendererGroupSummary(group);
        ListPreference sendspin = findPreference(getString(R.string.settings_renderer_output_sendspin));
        if (sendspin != null) {
            sendspin.setVisible(SnapcastRendererOutput.VALUE_SENDSPIN.equals(output.getValue()));
            fillSendspinTargets(sendspin);
        }
    }

    /** The text under the output: what the group does (with its disclosures) only while the group is chosen, else what this device plays. */
    private void showRendererOutputSummary(ListPreference output, String value) {
        output.setSummary(SnapcastRendererOutput.VALUE_GROUP.equals(value) ? R.string.settings_renderer_output_summary
                : SnapcastRendererOutput.VALUE_SENDSPIN.equals(value) ? R.string.settings_renderer_output_summary_sendspin
                : R.string.settings_renderer_output_summary_device);
    }

    private void updateRendererGroupSummary(androidx.preference.Preference group) {
        if (!isAdded() || getContext() == null) {
            return; // the chooser answers after the fragment was detached (a rotation, the screen was left): nothing to show
        }
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(requireContext());
        String stored;
        try {
            stored = preferences.getString(SnapcastRendererOutput.KEY_GROUP, null);
        } catch (RuntimeException damaged) {
            stored = "damaged"; // another type is stored: not a group id
        }
        if (stored == null || stored.isEmpty()) {
            group.setSummary(R.string.settings_renderer_output_group_none);
        } else if (!SnapcastRendererOutput.isCanonicalGroupId(stored)) {
            group.setSummary(R.string.settings_renderer_output_group_damaged);
        } else {
            // the name is display text of the server (already cleaned), the server is shown by its address; never the id
            de.yaacc.snapcast.SnapcastGroupDevice known = SnapcastHub.getShared(requireContext()).findGroup(stored);
            String endpoint = de.yaacc.snapcast.ui.SnapcastRowText.endpointOf(stored);
            group.setSummary(known == null
                    ? getString(R.string.settings_renderer_output_group_server, endpoint)
                    : getString(R.string.settings_renderer_output_group_named, known.getDisplayString(), endpoint));
        }
    }

    /**
     * The gear on the first page opens the page of its feature, scrolled to the entry: the intent names the entry, only the keys of
     * {@link SnapcastSettingsTarget} are accepted. The list is not laid out yet, the library scrolls when it is.
     */
    private void scrollToRequestedSection() {
        if (pageKey() == null || getActivity() == null || getActivity().getIntent() == null) {
            return; // the list of the features has nothing to scroll to: the entry is on its page
        }
        String key = SnapcastSettingsTarget.scrollKey(getActivity().getIntent().getStringExtra(SnapcastSettingsTarget.EXTRA_SCROLL_TO));
        if (key != null && findPreference(key) != null) {
            scrollToPreference(key);
        }
    }

    /**
     * The "Snapcast client details" entry opens the test screen. The services follow the switches by themselves
     * ({@link de.yaacc.snapcast.SnapcastServices}): the server and the client start and end by the rules of
     * {@link de.yaacc.snapcast.SnapcastSettings}, and the dependencies of the screen grey out what the switches above do not allow.
     * The client is connected and disconnected with the power button of its card.
     */
    private void setUpSnapcastClient() {
        androidx.preference.Preference open = findPreference(getString(R.string.settings_snapcast_client_open));
        if (open == null) {
            return;
        }
        open.setOnPreferenceClickListener(preference -> {
            SnapcastClientDialog.show(requireContext());
            return true;
        });
    }

    /**
     * The two lists of the codec of a Snapcast stream (the feed to a server and the server of this phone): FLAC and PCM everywhere, Opus
     * only where the platform has an encoder (Android 10 or later; {@link de.yaacc.snapcast.SnapcastCodecs#choices}).
     */
    private void setUpSnapcastCodecs() {
        java.util.List<String> allowed = de.yaacc.snapcast.SnapcastCodecs.choices(android.os.Build.VERSION.SDK_INT);
        for (String key : new String[]{getString(R.string.settings_snapcast_feed_codec), getString(R.string.settings_snapcast_server_codec)}) {
            ListPreference list = findPreference(key);
            if (list == null || list.getEntries() == null || list.getEntryValues() == null) {
                continue;
            }
            java.util.List<CharSequence> entries = new java.util.ArrayList<>();
            java.util.List<CharSequence> values = new java.util.ArrayList<>();
            for (int i = 0; i < list.getEntryValues().length; i++) {
                if (allowed.contains(list.getEntryValues()[i].toString())) {
                    entries.add(list.getEntries()[i]);
                    values.add(list.getEntryValues()[i]);
                }
            }
            list.setEntries(entries.toArray(new CharSequence[0]));
            list.setEntryValues(values.toArray(new CharSequence[0]));
        }
    }

    private void populateNetworkInterfaceList() {
        ListPreference interfacePreference =
                findPreference(getString(R.string.settings_selected_interface_key));
        if (interfacePreference == null) return;

        List<NetworkInterfaceManager.NetworkInterfaceInfo> interfaces =
                NetworkInterfaceManager.getAvailableInterfaces(requireContext());

        // Get blacklist
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
        String blacklistStr = prefs.getString(getString(R.string.settings_upnp_if_filter_key),
                getString(R.string.settings_upnp_if_filter_default));
        List<String> blacklist = new ArrayList<>(List.of(blacklistStr.split(",")));

        List<String> entries = new ArrayList<>();
        List<String> values = new ArrayList<>();

        entries.add(getString(R.string.settings_selected_interface_none));
        values.add("");

        for (NetworkInterfaceManager.NetworkInterfaceInfo info : interfaces) {
            boolean isBlacklisted = blacklist.stream().anyMatch(b -> info.name.startsWith(b.trim()));
            String displayName = isBlacklisted ? info.displayName + " ⚠️" : info.displayName;
            entries.add(displayName);
            values.add(info.name);
        }

        interfacePreference.setEntries(entries.toArray(new String[0]));
        interfacePreference.setEntryValues(values.toArray(new String[0]));

        // Update warning when selection changes
        interfacePreference.setOnPreferenceChangeListener((preference, newValue) -> {
            String selectedInterface = (String) newValue;
            if (!selectedInterface.isEmpty() && blacklist.stream().anyMatch(b -> selectedInterface.startsWith(b.trim()))) {
                interfacePreference.setSummary(getString(R.string.settings_selected_interface_blacklisted_warning));
            } else {
                interfacePreference.setSummary(getString(R.string.settings_selected_interface_summary));
            }
            return true;
        });

        // Set initial warning summary if selected interface is blacklisted
        String selectedInterface = prefs.getString(getString(R.string.settings_selected_interface_key), "");
        if (!selectedInterface.isEmpty() && blacklist.stream().anyMatch(b -> selectedInterface.startsWith(b.trim()))) {
            interfacePreference.setSummary(getString(R.string.settings_selected_interface_blacklisted_warning));
        }
    }

    private void populateRendererSettings() {
        PreferenceGroup rendererCategory = findPreference("renderer_settings_category");
        if (rendererCategory == null) return;

        // Clear existing preferences
        rendererCategory.removeAll();

        // Get UPnP client and discovered devices
        UpnpClient upnpClient = ((de.yaacc.Yaacc) requireActivity().getApplicationContext()).getUpnpClient();
        if (upnpClient != null) {
            Collection<Device<?, ?, ?>> devices = upnpClient.getDevices();

            for (Device<?, ?, ?> device : devices) {
                if (device instanceof RemoteDevice && device.hasServices()) {
                    // Check if device has AVTransport service (is a renderer)
                    if (device.findService(org.fourthline.cling.model.types.ServiceType.valueOf("urn:schemas-upnp-org:service:AVTransport:1")) != null) {
                        addRendererPreference(rendererCategory, device);
                    }
                }
            }
        }

        if (rendererCategory.getPreferenceCount() == 0) {
            // Add info message if no renderers found
            androidx.preference.Preference infoPreference = new androidx.preference.Preference(getContext());
            infoPreference.setTitle("No UPnP renderers discovered");
            infoPreference.setSummary("Renderers will appear here when discovered on the network");
            infoPreference.setEnabled(false);
            rendererCategory.addPreference(infoPreference);
        }
    }

    private void addRendererPreference(PreferenceGroup category, Device<?, ?, ?> device) {
        String deviceId = device.getIdentity().getUdn().getIdentifierString();
        String deviceName = device.getDetails().getFriendlyName();

        CheckBoxPreference preference = new CheckBoxPreference(getContext());
        preference.setKey(MANAGE_EXTERNAL_SEEKING + deviceId);
        preference.setTitle(deviceName);
        preference.setSummary(getString(R.string.enable_server_side_seeking_for_external_urls));
        preference.setDefaultValue(false);

        category.addPreference(preference);
    }

}
