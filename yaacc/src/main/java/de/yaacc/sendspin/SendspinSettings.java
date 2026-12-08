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
package de.yaacc.sendspin;

/**
 * The keys and defaults of the Sendspin settings (the keys that have a preference are the names of string resources). Pure.
 * The switch is <b>off by default</b> until the app part has been tried on a device (decision of 2026-11-24 in the spec).
 */
public final class SendspinSettings {
    /** The key of the switch that makes the app list and use Sendspin players. */
    public static final String KEY_ENABLED = "settings_sendspin_enabled";
    public static final boolean ENABLED_DEFAULT = true;
    /** The key of the switch that allows players of the older, unencrypted wire (a protocol that the specification does not define). */
    public static final String KEY_LEGACY = "settings_sendspin_legacy";
    /** Off: only the encrypted protocol of the specification is spoken. */
    public static final boolean LEGACY_DEFAULT = false;
    /**
     * The key of the switch of the Sendspin services (the switch on the first page): the player and the listening server run only while
     * it is on, and the idle timer does not close the app while it is on. Searching and controlling need only {@link #KEY_ENABLED}.
     */
    public static final String KEY_SERVICES = "settings_sendspin_services";
    public static final boolean SERVICES_DEFAULT = false;
    /** The key of the switch that makes this phone a server that players find and connect to (client-initiated mode). */
    public static final String KEY_ADVERTISE = "settings_sendspin_advertise";
    /**
     * The switch under the server that makes it announce itself on the network (mDNS), so that other devices find it without an address. On by
     * default; the server runs without it for devices that are told its address.
     */
    public static final String KEY_ANNOUNCE = "settings_sendspin_announce";
    public static final boolean ANNOUNCE_DEFAULT = true;
    /** The switch that makes this phone a Sendspin player (a service listens and announces it); default off. */
    public static final String KEY_PLAYER = "settings_sendspin_player";
    public static final boolean PLAYER_DEFAULT = false;
    /** The codecs the phone as a player offers (each on or off, all on by default; see {@link SendspinCodecs}). */
    public static final String KEY_PLAYER_PCM = "settings_sendspin_player_pcm";
    public static final String KEY_PLAYER_FLAC = "settings_sendspin_player_flac";
    public static final String KEY_PLAYER_OPUS = "settings_sendspin_player_opus";
    /** Off: nothing listens on the phone and nothing is announced. */
    public static final boolean ADVERTISE_DEFAULT = false;
    /** The key of the players that were selected in the last run ({@code host:port}); they stay listed until they are seen again. */
    public static final String KEY_REMEMBERED = "sendspin_remembered";
    /** The key of the players that the user added by address ({@code host:port}). */
    public static final String KEY_PLAYERS = "sendspin_players";
    /** The key of the ids of the players the operator approved. */
    public static final String KEY_APPROVED = "sendspin_approved";
    /** The names the players announced, by client id (only to show them in the lists of paired and approved players). */
    public static final String KEY_NAMES = "sendspin_names";
    /** The key of the private key of this server identity (app-private storage; backup is off). */
    public static final String KEY_IDENTITY = "sendspin_identity";
    /** Pairing tokens the operator pasted, not yet used: {@code <client id>:<pairing PSK, base64url>}. A credential. */
    public static final String KEY_TOKENS = "sendspin_pairing_tokens";
    /** The long-term PSKs of paired players: {@code <client id>:<PSK, base64url>}. A credential. */
    public static final String KEY_PAIRINGS = "sendspin_pairings";

    /**
     * The key of "Allow unpaired servers": servers that are not paired with this phone may play on it (the player), and this phone may
     * control servers it is not paired with (the controller). Off by default (owner, 2026-11-30).
     */
    public static final String KEY_UNPAIRED_SERVERS = "settings_sendspin_unpaired_servers";
    public static final boolean UNPAIRED_SERVERS_DEFAULT = false;
    /**
     * The key of "Allow unpaired players": players and other YAACC phones that are not paired with this phone may connect to its server, to
     * play music or to control it. Off by default.
     */
    public static final String KEY_UNPAIRED_PLAYERS = "settings_sendspin_unpaired_players";
    public static final boolean UNPAIRED_PLAYERS_DEFAULT = false;
    /** The key of the servers the user added by address ({@code host:port}). */
    public static final String KEY_SERVERS = "sendspin_servers";
    /** The key of the private key of the identity this app uses as a Sendspin client (app-private storage; backup is off). */
    public static final String KEY_CLIENT_IDENTITY = "sendspin_client_identity";
    /** The Pairing PSK behind the token this app shows as a client (one at most). */
    public static final String KEY_CLIENT_PAIRING_PSK = "sendspin_client_pairing_psk";
    /** The long-term PSKs of the servers this app is paired with as a client. */
    public static final String KEY_CLIENT_PAIRINGS = "sendspin_client_pairings";
    /** The most servers the user can add. */
    public static final int MAX_SERVERS = 8;

    /** The most players the user can add. */
    public static final int MAX_PLAYERS = 16;
    /** The most players the app lists and connects to at all (added, remembered and found together). */
    public static final int MAX_LISTED = 32;
    /** The most approvals the app remembers (the oldest are dropped). */
    public static final int MAX_APPROVALS = 64;
    /** The most paired players kept; a further pairing is refused until one is removed. */
    public static final int MAX_PAIRINGS = 64;
    /** The most pasted tokens kept at a time. */
    public static final int MAX_TOKENS = 16;

    /** Reads a boolean preference (the shape of {@code SharedPreferences.getBoolean}). */
    public interface BooleanSource {
        boolean getBoolean(String key, boolean defaultValue);
    }

    private SendspinSettings() {
    }

    /**
     * @return whether the network is searched for players: Sendspin support is on (owner, 2026-11-30: no switch of its own); false for no
     * source or a value that can not be read
     */
    public static boolean isDiscoveryEnabled(BooleanSource source) {
        return isEnabled(source);
    }

    /** True if a changed preference key is one that decides whether the search runs. */
    public static boolean isDiscoveryRelevantKey(String key) {
        return KEY_ENABLED.equals(key);
    }

    /** @return whether the network is searched for servers: Sendspin support is on */
    public static boolean isServerDiscoveryEnabled(BooleanSource source) {
        return isEnabled(source);
    }

    /** True if a changed preference key is one that decides whether the search of servers runs. */
    public static boolean isServerDiscoveryRelevantKey(String key) {
        return KEY_ENABLED.equals(key);
    }

    /** @return whether a player of the older, unencrypted wire may connect; false for no source or a value that can not be read */
    public static boolean isLegacyAllowed(BooleanSource source) {
        if (source == null) {
            return false;
        }
        try {
            return source.getBoolean(KEY_LEGACY, LEGACY_DEFAULT);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** @return whether the Sendspin services are on: the support is on <b>and</b> their switch is on (default off) */
    public static boolean isServicesEnabled(BooleanSource source) {
        if (!isEnabled(source)) {
            return false;
        }
        try {
            return source.getBoolean(KEY_SERVICES, SERVICES_DEFAULT);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /**
     * @return whether this phone listens for players and announces itself: Sendspin is on, the services are on <b>and</b> the switch of
     * the server is on (default off)
     */
    public static boolean isAdvertiseEnabled(BooleanSource source) {
        if (!isServicesEnabled(source)) {
            return false;
        }
        try {
            return source.getBoolean(KEY_ADVERTISE, ADVERTISE_DEFAULT);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** Roles of this phone as a player beyond the speaker (task 11.5); all off by default. */
    public static final String KEY_PLAYER_SHOW_NOW_PLAYING = "settings_sendspin_player_show_now_playing";
    public static final String KEY_PLAYER_SHOW_COVER = "settings_sendspin_player_show_cover";
    public static final String KEY_PLAYER_SHOW_COLORS = "settings_sendspin_player_show_colors";
    public static final String KEY_PLAYER_SHOW_VISUALIZER = "settings_sendspin_player_show_visualizer";
    /** The bars of the visualizer take the colours that a server sends (the colour role) instead of the spectrum colours; off by default. */
    public static final String KEY_VISUALIZER_SERVER_COLORS = "settings_sendspin_player_visualizer_server_colors";

    /** How bright the colour screen is, in percent (5 to 100; 100 shows the colour as the server sent it). */
    public static final String KEY_PLAYER_COLOR_BRIGHTNESS = "settings_sendspin_player_color_brightness";
    public static final int DEFAULT_COLOR_BRIGHTNESS = 100;

    /** Reads an integer preference. */
    public interface IntSource {
        int getInt(String key, int defaultValue);
    }

    /** The name of the server when "network name for local server" is empty: the default of the UPnP server and of Snapcast. */
    public static final String DEFAULT_SERVER_NAME = "YAACC";
    private static final int MAX_SERVER_NAME = 64;

    /**
     * @return the name of this phone as a Sendspin server: the shared setting <i>network name for local server</i> (as for the UPnP
     * server and Snapcast), without control characters and at most 64 characters long; the default if it is empty
     */
    public static String serverName(String stored) {
        String name = cleanedName(stored);
        return name.isEmpty() ? DEFAULT_SERVER_NAME : name;
    }

    /** The text without control characters and spaces around it, at most 64 characters; empty for none. */
    private static String cleanedName(String stored) {
        if (stored == null) {
            return "";
        }
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < stored.length(); i++) {
            char c = stored.charAt(i);
            if (!Character.isISOControl(c)) {
                clean.append(c);
            }
        }
        String name = clean.toString().trim();
        return name.length() > MAX_SERVER_NAME ? name.substring(0, MAX_SERVER_NAME).trim() : name;
    }

    /** The name of this phone as a Sendspin client when the shared name is not set. */
    public static final String DEFAULT_CLIENT_NAME = "YAACC";

    /**
     * @return the name this phone gives in the hello of a Sendspin client (player, controller, source): the shared setting <i>network name
     * for local server</i> if it is set (cleaned, at most 64 characters), else "YAACC"
     */
    public static String clientName(String stored) {
        String name = cleanedName(stored);
        return name.isEmpty() ? DEFAULT_CLIENT_NAME : name;
    }

    /** @return the brightness of the colour screen in percent, kept between 5 and 100 (a damaged value is the default) */
    public static int colorBrightnessPercent(IntSource source) {
        try {
            int v = source == null ? DEFAULT_COLOR_BRIGHTNESS : source.getInt(KEY_PLAYER_COLOR_BRIGHTNESS, DEFAULT_COLOR_BRIGHTNESS);
            return Math.max(5, Math.min(100, v));
        } catch (RuntimeException damaged) {
            return DEFAULT_COLOR_BRIGHTNESS;
        }
    }

    /**
     * @return whether the sheet of this phone's own card offers the sliders of the colours: while the server that players connect to is on (the sliders
     * tune the colours that this phone <i>makes</i>, a server's task) or while the visualizer display of this phone is on (they tune its colours); the
     * cards of other players always offer them (the hub sends them colours)
     */
    public static boolean offersColorTuningOnOwnCard(BooleanSource source) {
        if (isAdvertiseEnabled(source)) {
            return true;
        }
        if (!isPlayerEnabled(source)) {
            return false;
        }
        try {
            return source.getBoolean(KEY_PLAYER_SHOW_VISUALIZER, false);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** @return whether the bars of the visualizer follow the colours of the server (default: no) */
    public static boolean visualizerFollowsServerColors(BooleanSource source) {
        try {
            return source != null && source.getBoolean(KEY_VISUALIZER_SERVER_COLORS, false);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** @return whether the sheet of this phone's own card offers the style of the visualizer: the player and its visualizer display are on */
    public static boolean offersVisualizerStyle(BooleanSource source) {
        if (!isPlayerEnabled(source)) {
            return false;
        }
        try {
            return source.getBoolean(KEY_PLAYER_SHOW_VISUALIZER, false);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** @return whether the sheet of this phone's own card offers the brightness of its colour screen: the player and its colour display are on */
    public static boolean offersScreenBrightness(BooleanSource source) {
        if (!isPlayerEnabled(source)) {
            return false;
        }
        try {
            return source.getBoolean(KEY_PLAYER_SHOW_COLORS, false);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** @return whether this preference is one of the four switches of the display roles (a change of it changes what the hello lists) */
    public static boolean isDisplayRoleKey(String key) {
        return KEY_PLAYER_SHOW_NOW_PLAYING.equals(key) || KEY_PLAYER_SHOW_COVER.equals(key) || KEY_PLAYER_SHOW_COLORS.equals(key)
                || KEY_PLAYER_SHOW_VISUALIZER.equals(key);
    }

    /** @return the display roles the phone offers a server, from the four switches; empty if none is on */
    public static java.util.List<String> playerDisplayRoles(BooleanSource source) {
        boolean metadata = false;
        boolean cover = false;
        boolean colors = false;
        boolean visualizer = false;
        if (source != null) {
            try {
                metadata = source.getBoolean(KEY_PLAYER_SHOW_NOW_PLAYING, false);
                cover = source.getBoolean(KEY_PLAYER_SHOW_COVER, false);
                colors = source.getBoolean(KEY_PLAYER_SHOW_COLORS, false);
                visualizer = source.getBoolean(KEY_PLAYER_SHOW_VISUALIZER, false);
            } catch (RuntimeException damaged) {
                return java.util.Collections.emptyList();
            }
        }
        return de.yaacc.sendspin.client.DisplayRoles.roles(metadata, cover, colors, visualizer);
    }

    /** The codecs to offer, in the order of the offer (see {@link SendspinCodecs}); all of them when the settings can not be read. */
    public static java.util.List<String> playerCodecs(BooleanSource source) {
        try {
            return source == null ? SendspinCodecs.order(true, true, true)
                    : SendspinCodecs.order(source.getBoolean(KEY_PLAYER_PCM, true), source.getBoolean(KEY_PLAYER_FLAC, true),
                    source.getBoolean(KEY_PLAYER_OPUS, true));
        } catch (RuntimeException damaged) {
            return SendspinCodecs.order(true, true, true);
        }
    }

    /** @return whether this phone is a Sendspin player: Sendspin is on, the services are on <b>and</b> the switch of the player is on (default off) */
    public static boolean isPlayerEnabled(BooleanSource source) {
        if (!isServicesEnabled(source)) {
            return false;
        }
        try {
            return source.getBoolean(KEY_PLAYER, PLAYER_DEFAULT);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** @return whether the server announces itself on the network: the server runs <b>and</b> its announcement switch is on (default on) */
    public static boolean isAnnounceEnabled(BooleanSource source) {
        if (!isAdvertiseEnabled(source)) {
            return false;
        }
        try {
            return source.getBoolean(KEY_ANNOUNCE, ANNOUNCE_DEFAULT);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** True if a changed preference key is one that decides whether the announcement runs. */
    public static boolean isAnnounceRelevantKey(String key) {
        return isAdvertiseRelevantKey(key) || KEY_ANNOUNCE.equals(key);
    }

    /** True if a changed preference key is one that decides whether the listener runs. */
    public static boolean isAdvertiseRelevantKey(String key) {
        return KEY_ENABLED.equals(key) || KEY_SERVICES.equals(key) || KEY_ADVERTISE.equals(key);
    }

    /** True if a changed preference key is one that decides whether the player service runs. */
    public static boolean isPlayerRelevantKey(String key) {
        return KEY_ENABLED.equals(key) || KEY_SERVICES.equals(key) || KEY_PLAYER.equals(key);
    }

    /** @return whether the controller (Sendspin servers as cards, remote control) is on: Sendspin support is on */
    public static boolean isControllerEnabled(BooleanSource source) {
        return isEnabled(source);
    }

    /** @return whether a server that is not paired may play on this phone, and this phone may control one (default off) */
    public static boolean isUnpairedServersAllowed(BooleanSource source) {
        if (source == null) {
            return false;
        }
        try {
            return source.getBoolean(KEY_UNPAIRED_SERVERS, UNPAIRED_SERVERS_DEFAULT);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** @return whether a player or another YAACC phone that is not paired may connect to the server of this phone (default off) */
    public static boolean isUnpairedPlayersAllowed(BooleanSource source) {
        if (source == null) {
            return false;
        }
        try {
            return source.getBoolean(KEY_UNPAIRED_PLAYERS, UNPAIRED_PLAYERS_DEFAULT);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** @return whether Sendspin is switched on; false for no source or a value that can not be read */
    public static boolean isEnabled(BooleanSource source) {
        if (source == null) {
            return false;
        }
        try {
            return source.getBoolean(KEY_ENABLED, ENABLED_DEFAULT);
        } catch (RuntimeException damaged) {
            return false;
        }
    }
}
