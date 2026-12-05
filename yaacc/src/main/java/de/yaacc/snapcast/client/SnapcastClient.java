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
package de.yaacc.snapcast.client;

import de.yaacc.multiroom.engine.ClientEngineConfig;
import de.yaacc.multiroom.discovery.ServerEndpoint;
import de.yaacc.snapcast.protocol.SnapcastConnection;

/**
 * The settings and the input of the client (a listen test of the phone as a Snapcast client). The
 * option is <b>off by default</b>; with it off nothing of the client is reachable from the UI. Pure.
 */
public final class SnapcastClient {

    /**
     * The key of the switch in the default preferences (also the name of its string resource).
     */
    public static final String KEY_ENABLED = "settings_snapcast_client";
    public static final boolean ENABLED_DEFAULT = false;
    /**
     * Remembered between uses; plain text on the phone like the server list.
     */
    public static final String KEY_LAST_HOST = "snapcast_client_host";
    /**
     * The server the phone's client uses: the one it was last connected to, written when a session first reaches the connected state,
     * when the user chooses a server on the card of the client, and when the listen test starts with a typed address. Plain text on
     * the phone like the server list; read through {@code SnapcastClientServerChoice} (validated, a damaged text is none).
     */
    public static final String KEY_LAST_SERVER = "snapcast_client_last_server";
    public static final String KEY_LAST_LATENCY = "snapcast_client_latency_ms";
    /**
     * The per-installation secret of the Hello id, see {@link SnapcastClientIdentity}.
     */
    public static final String KEY_SECRET = "snapcast_client_secret";

    /**
     * Why and when the last session ended (written by the service, also when the whole app exits); read by the dialog.
     */
    public static final String KEY_LAST_ENDING = "snapcast_client_last_ending";
    public static final String KEY_LAST_ENDING_AT = "snapcast_client_last_ending_at";
    /**
     * Whether the user has seen the last ending (a boolean, true when missing). The service writes false with every ending; the
     * switch, the checkbox or the dialog write true when they show it. An ending that is a failure and unseen keeps the restore at the
     * start of the app from trying again blindly ({@link SnapcastClientRestore}).
     */
    public static final String KEY_LAST_ENDING_SEEN = "snapcast_client_last_ending_seen";
    /**
     * The one persisted state "the Snapcast client is switched on" (task 12C): set by the switch on the first page, the checkbox
     * of the settings and the Start/Stop of the listen test, read by the restore at the start of the app. Also the name of its string
     * resource; a boolean, off by default.
     */
    public static final String KEY_SWITCHED_ON = "settings_snapcast_client_switched_on";
    public static final boolean SWITCHED_ON_DEFAULT = false;
    public static final String KEY_LAST_WRITE_AHEAD = "snapcast_client_write_ahead_ms";
    /**
     * The "FLAC stall guard" check box of the test screen (default on).
     */
    public static final String KEY_LAST_FLAC_GUARD = "snapcast_client_flac_guard";
    /**
     * How far ahead of the playback position the output is kept filled (the deep-buffer output of a phone needs more than its 128 ms queued: 250 by default).
     */
    public static final int MIN_WRITE_AHEAD_MS = 40;
    public static final int MAX_WRITE_AHEAD_MS = 350;
    public static final int DEFAULT_WRITE_AHEAD_MS = 250;

    public static final int MIN_LATENCY_MS = -2000;
    public static final int MAX_LATENCY_MS = 2000;

    /**
     * What the input of the dialog turned out to be.
     */
    public enum Outcome {
        OK, EMPTY_HOST, INVALID_HOST, INVALID_LATENCY
    }

    /**
     * The checked input.
     */
    public static final class Request {
        private final Outcome outcome;
        private final ServerEndpoint endpoint;
        private final int latencyMs;

        Request(Outcome outcome, ServerEndpoint endpoint, int latencyMs) {
            this.outcome = outcome;
            this.endpoint = endpoint;
            this.latencyMs = latencyMs;
        }

        public Outcome getOutcome() {
            return outcome;
        }

        /**
         * The server to connect to (port 1704 when the entry had none); null unless OK.
         */
        public ServerEndpoint getEndpoint() {
            return endpoint;
        }

        /**
         * The manual latency, clamped; 0 when the field was empty.
         */
        public int getLatencyMs() {
            return latencyMs;
        }
    }

    /**
     * Where the typed server is, as far as the text tells.
     */
    public enum Locality {
        /**
         * An IP literal in the local ranges: loopback, private, link-local, unique-local.
         */
        LOCAL,
        /**
         * An IP literal outside them: audio and control are unencrypted and unauthenticated on the way there.
         */
        PUBLIC,
        /**
         * A host name: where it resolves is not looked up here (that would be a lookup on the main thread).
         */
        NAME
    }

    private SnapcastClient() {
    }

    /**
     * @param hostText    {@code host[:port]}, strictly checked by {@link ServerEndpoint#parse(String, int)}; no scheme,
     *                    path or credentials
     * @param latencyText whole milliseconds, may be empty (0) or have a sign; a number outside the range is clamped
     */
    public static Request check(String hostText, String latencyText) {
        String host = hostText == null ? "" : hostText.trim();
        if (host.isEmpty()) {
            return new Request(Outcome.EMPTY_HOST, null, 0);
        }
        ServerEndpoint endpoint = ServerEndpoint.parse(host, SnapcastConnection.DEFAULT_PORT);
        if (endpoint == null) {
            return new Request(Outcome.INVALID_HOST, null, 0);
        }
        Integer latency = parseLatency(latencyText);
        if (latency == null) {
            return new Request(Outcome.INVALID_LATENCY, null, 0);
        }
        return new Request(Outcome.OK, endpoint, latency);
    }

    /**
     * @return the write-ahead clamped to 40..350; the default for empty text; null for text that is no whole number
     */
    public static Integer parseWriteAhead(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) {
            return DEFAULT_WRITE_AHEAD_MS;
        }
        if (t.length() > 6) {
            return null;
        }
        long value = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
            value = value * 10 + (c - '0');
        }
        return clampWriteAhead((int) Math.min(value, Integer.MAX_VALUE));
    }

    /**
     * The configuration of the engine for a session of the test screen (the write-ahead is clamped, the guard as chosen).
     */
    public static ClientEngineConfig engineConfig(int writeAheadMs, boolean flacGuard) {
        return new ClientEngineConfig().maxAheadMs(clampWriteAhead(writeAheadMs)).smoothCorrections(true).flacTimeGuard(flacGuard);
    }

    public static int clampWriteAhead(int value) {
        return Math.max(MIN_WRITE_AHEAD_MS, Math.min(MAX_WRITE_AHEAD_MS, value));
    }

    /**
     * @return the latency clamped to the range; 0 for empty text; null for text that is no whole number
     */
    public static Integer parseLatency(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) {
            return 0;
        }
        if (t.length() > 8) {
            return null;
        }
        int start = t.charAt(0) == '-' || t.charAt(0) == '+' ? 1 : 0;
        if (start == t.length()) {
            return null;
        }
        long value = 0;
        for (int i = start; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
            value = value * 10 + (c - '0');
        }
        if (t.charAt(0) == '-') {
            value = -value;
        }
        return (int) Math.max(MIN_LATENCY_MS, Math.min(MAX_LATENCY_MS, value));
    }

    /**
     * @return whether the option is on; off for no source, a missing value or a value that can not be read
     */
    public static boolean isEnabled(de.yaacc.snapcast.SnapcastSettings.BooleanSource source) {
        if (source == null) {
            return ENABLED_DEFAULT;
        }
        try {
            return source.getBoolean(KEY_ENABLED, ENABLED_DEFAULT);
        } catch (RuntimeException damaged) {
            return ENABLED_DEFAULT;
        }
    }

    /**
     * @return whether the client is switched on (the state that is restored); off for no source, a missing value or a value that can not be read
     */
    public static boolean isSwitchedOn(de.yaacc.snapcast.SnapcastSettings.BooleanSource source) {
        if (source == null) {
            return SWITCHED_ON_DEFAULT;
        }
        try {
            return source.getBoolean(KEY_SWITCHED_ON, SWITCHED_ON_DEFAULT);
        } catch (RuntimeException damaged) {
            return SWITCHED_ON_DEFAULT;
        }
    }

    public static Locality localityOf(ServerEndpoint endpoint) {
        java.net.InetAddress address = endpoint.getAddress();
        if (address == null) {
            return Locality.NAME;
        }
        return de.yaacc.multiroom.discovery.AddressFilter.isAccepted(address) ? Locality.LOCAL : Locality.PUBLIC;
    }

    /**
     * The host name for the Hello: the name of the phone for a local server, a generic one for a public address.
     */
    public static String helloHostName(ServerEndpoint endpoint, String phoneName) {
        return localityOf(endpoint) == Locality.PUBLIC ? "YAACC" : phoneName;
    }

    /**
     * The host name for the Hello decided from the address the connection really uses (the result of the name lookup), not
     * from the text that was typed: a dynamic DNS name or a form like {@code 0x08.0x08.0x08.0x08} is a "name" for the
     * parser and a public address for the platform (review S18 of Group 8).
     */
    public static String helloHostName(java.net.InetAddress resolved, String phoneName) {
        return de.yaacc.multiroom.discovery.AddressFilter.isAccepted(resolved) ? phoneName : "YAACC";
    }

    /**
     * The longest version text of the Hello (the server shows it in its client list).
     */
    static final int HELLO_VERSION_MAX = 40;
    private static final int APP_VERSION_MAX = 20;
    private static final String GENERIC_PROGRAM = "YAACC";

    /**
     * The {@code Version} of the Hello: the name of the YAACC server of this phone and the app version ("Yaacc 6.1.0"), so
     * that an operator sees what the client is. For a public address it is the generic "YAACC" and the app version, the
     * same privacy rule as {@link #helloHostName}: the name the user gave the server stays on the phone. The name is
     * cleaned (letters, digits and printable ASCII only; no control, format or separator characters and none of
     * {@code < > & " ` \}; blanks collapsed), an empty or unusable one becomes "YAACC", and the whole text has at most
     * {@value #HELLO_VERSION_MAX} characters: the name is cut, the app version is kept.
     */
    public static String helloVersion(String serverName, String appVersion, boolean publicAddress) {
        String name = publicAddress ? GENERIC_PROGRAM : cleanHelloName(serverName);
        if (name.isEmpty()) {
            name = GENERIC_PROGRAM;
        }
        String version = cleanAppVersion(appVersion);
        int room = version.isEmpty() ? HELLO_VERSION_MAX : HELLO_VERSION_MAX - 1 - version.length();
        if (name.length() > room) {
            name = name.substring(0, room).trim();
        }
        return version.isEmpty() ? name : name + " " + version;
    }

    private static String cleanHelloName(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        boolean pendingSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') {
                pendingSpace = out.length() > 0;
                continue;
            }
            boolean printableAscii = c > 0x20 && c < 0x7f && "<>&\"`\\".indexOf(c) < 0;
            if (printableAscii || (c > 0x7f && Character.isLetterOrDigit(c))) {
                if (pendingSpace) {
                    out.append(' ');
                    pendingSpace = false;
                }
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String cleanAppVersion(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length() && out.length() < APP_VERSION_MAX; i++) {
            char c = text.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || ".-+_".indexOf(c) >= 0) {
                out.append(c);
            }
        }
        return out.toString();
    }
}
