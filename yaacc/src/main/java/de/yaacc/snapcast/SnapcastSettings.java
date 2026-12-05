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
package de.yaacc.snapcast;

import de.yaacc.snapcast.client.SnapcastClient;
import de.yaacc.snapcast.server.SnapcastServerSettings;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The structure of the Snapcast settings (issue #330, the owner's decision of 2026-12-01), the same as the one of Sendspin:
 * <ul>
 *   <li><b>Snapcast support</b> ({@link #KEY_SUPPORT}, on by default): the app searches the network for Snapcast servers (mDNS, while a
 *       page that shows Snapcast is open), plays to their groups and controls them. The owner's decisions of 2026-11-14 and 2026-11-16
 *       (search and play on by default) stand; announcements are not authenticated, so the summary of the switch says so. The one switch
 *       off for everything Snapcast.</li>
 *   <li><b>Snapcast services</b> ({@link #KEY_SERVICES}, off by default): the general switch, also the one on the first page (offered
 *       while the support is on). It starts and ends the server and the client that are allowed below it.</li>
 *   <li><b>Snapcast server</b> ({@link SnapcastServerSettings#KEY_ENABLED}) and <b>Snapcast client</b> ({@link SnapcastClient#KEY_ENABLED}):
 *       the services this phone may run. The server runs (listens and announces itself) with support and services and its own switch;
 *       the client may connect with support and services and its own switch ({@link #serverRuns}, {@link #clientAllowed}). Whether the
 *       client is connected is the power button of its card ({@link SnapcastClient#KEY_SWITCHED_ON}).</li>
 * </ul>
 * The keys are the names of the string resources of the preference screen (a test pins them). A value that can not be read at all counts
 * as off: when the choice of the user is unknown nothing is scanned, listened or sent. Pure.
 */
public final class SnapcastSettings {

    /** The key of the support switch in the default preferences. */
    public static final String KEY_SUPPORT = "settings_snapcast_enabled";
    /** The default of the support switch: on. */
    public static final boolean SUPPORT_DEFAULT = true;
    /** The key of the services switch (the general one, also the switch on the first page). */
    public static final String KEY_SERVICES = "settings_snapcast_services";
    /** The default of the services switch: off. */
    public static final boolean SERVICES_DEFAULT = false;

    /** The key of the codec for the stream that the phone makes on a server it feeds (a list: FLAC, PCM, Opus where the device has it). */
    public static final String KEY_FEED_CODEC = "settings_snapcast_feed_codec";
    /** The key of the codec of the streams of the phone's own server (the same list). */
    public static final String KEY_SERVER_CODEC = "settings_snapcast_server_codec";

    /** The older switch "Play to Snapcast groups" (the name is historical: it was an experiment). Read only to move an install. */
    public static final String LEGACY_KEY_PLAY = "settings_snapcast_play_experimental";
    /** The key that says that an install has been moved to this structure. */
    public static final String KEY_MIGRATED = "snapcast_settings_structure";

    /** Reads a text preference; {@code SharedPreferences} in the app. */
    public interface StringSource {
        String getString(String key, String defaultValue);
    }

    /** @return the codec of the stream that the phone makes on a server it feeds: the choice if the device can do it, else FLAC */
    public static String feedCodec(StringSource source, int sdkInt) {
        return codec(source, KEY_FEED_CODEC, sdkInt);
    }

    /** @return the codec of the streams of the phone's own server: the choice if the device can do it, else FLAC */
    public static String serverCodec(StringSource source, int sdkInt) {
        return codec(source, KEY_SERVER_CODEC, sdkInt);
    }

    private static String codec(StringSource source, String key, int sdkInt) {
        if (source == null) {
            return SnapcastCodecs.DEFAULT;
        }
        try {
            return SnapcastCodecs.normalize(source.getString(key, SnapcastCodecs.DEFAULT), sdkInt);
        } catch (RuntimeException damaged) {
            return SnapcastCodecs.DEFAULT;
        }
    }

    /** Reads a boolean preference; {@code SharedPreferences} in the app. */
    public interface BooleanSource {
        boolean getBoolean(String key, boolean defaultValue);
    }

    private SnapcastSettings() {
    }

    /** @return whether the support is on: the stored choice, {@link #SUPPORT_DEFAULT} if none; false for no source or a value that can not be read */
    public static boolean isSupportEnabled(BooleanSource source) {
        return read(source, KEY_SUPPORT, SUPPORT_DEFAULT);
    }

    /** @return whether the app searches the network for servers (and shows and plays to them): the support switch */
    public static boolean isSearchEnabled(BooleanSource source) {
        return isSupportEnabled(source);
    }

    /** @return true if a change of this key changes whether the app searches */
    public static boolean isSearchKey(String key) {
        return KEY_SUPPORT.equals(key);
    }

    /** @return whether the services are on: the support is on and the services switch is on */
    public static boolean isServicesOn(BooleanSource source) {
        return isSupportEnabled(source) && read(source, KEY_SERVICES, SERVICES_DEFAULT);
    }

    /** @return whether the server of this phone runs: support and services and the server switch */
    public static boolean serverRuns(BooleanSource source) {
        return isServicesOn(source) && read(source, SnapcastServerSettings.KEY_ENABLED, SnapcastServerSettings.DEFAULT_ENABLED);
    }

    /** @return whether the client of this phone may connect: support and services and the client switch */
    public static boolean clientAllowed(BooleanSource source) {
        return isServicesOn(source) && read(source, SnapcastClient.KEY_ENABLED, SnapcastClient.ENABLED_DEFAULT);
    }

    /** @return true if a change of this key can start or end the server or the client */
    public static boolean isRuleKey(String key) {
        return KEY_SUPPORT.equals(key) || KEY_SERVICES.equals(key) || SnapcastServerSettings.KEY_ENABLED.equals(key)
                || SnapcastClient.KEY_ENABLED.equals(key);
    }

    /**
     * What to write once for an install that has the older switches: the support is what "Play to Snapcast groups" was (on by default),
     * and the services are on if the server or the client had been switched on (they keep running as they did). Empty if the install was
     * moved before, or if the choices can not be read.
     */
    public static Map<String, Boolean> migration(BooleanSource source) {
        Map<String, Boolean> changes = new LinkedHashMap<>();
        if (source == null) {
            return changes;
        }
        try {
            if (source.getBoolean(KEY_MIGRATED, false)) {
                return changes;
            }
            boolean play = source.getBoolean(LEGACY_KEY_PLAY, true);
            boolean ran = source.getBoolean(SnapcastServerSettings.KEY_ENABLED, SnapcastServerSettings.DEFAULT_ENABLED)
                    || source.getBoolean(SnapcastClient.KEY_ENABLED, SnapcastClient.ENABLED_DEFAULT);
            changes.put(KEY_SUPPORT, play);
            changes.put(KEY_SERVICES, ran);
            changes.put(KEY_MIGRATED, true);
        } catch (RuntimeException damaged) {
            changes.clear();
        }
        return changes;
    }

    private static boolean read(BooleanSource source, String key, boolean defaultValue) {
        if (source == null) {
            return false;
        }
        try {
            return source.getBoolean(key, defaultValue);
        } catch (RuntimeException damaged) {
            return false;
        }
    }
}
