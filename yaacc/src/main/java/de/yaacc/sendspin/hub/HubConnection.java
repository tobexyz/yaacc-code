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
package de.yaacc.sendspin.hub;

import de.yaacc.audio.FlacEncoder;
import de.yaacc.sendspin.secure.Identity;
import de.yaacc.sendspin.secure.NoiseException;
import de.yaacc.sendspin.secure.SendspinPsk;
import de.yaacc.sendspin.session.CommandThread;
import de.yaacc.sendspin.session.ControllerMessages;
import de.yaacc.sendspin.session.Envelope;
import de.yaacc.sendspin.session.ProtocolException;
import de.yaacc.sendspin.session.SecureChannel;
import de.yaacc.sendspin.session.SendspinMessages;
import de.yaacc.sendspin.session.ServerHandshake;
import de.yaacc.sendspin.session.SourceMessages;
import de.yaacc.sendspin.session.WsConnection;
import de.yaacc.util.YaaccLogger;

import org.json.JSONObject;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The server's side of one connection to one Sendspin player, from the connect to the end: handshake, {@code server/hello}, the
 * player's {@code client/hello}, the decision whether the player may be given the {@code 'playback'} activity, the
 * {@code server/activate}, the answers to {@code client/time}, the player's state, and the commands and the audio that the app sends.
 * <p>
 * The rules it keeps (spec, "Unpaired Access", "Pairing", {@code server/activate}): a player that is neither paired nor approved by
 * the operator is activated with no activities and no roles and waits for {@link #approve()}; a player that does not admit unpaired
 * access, or that could not use the PSK that was referenced, is shown as such and not activated; the server declares
 * {@code 'playback'} only for a player it can stream to (it needs PCM, 16 bit, stereo in the player's list).
 * <p>
 * One thread runs the connection ({@link #start()}); the app calls the other methods from its own threads. The connection does not
 * reconnect: it ends, and says why ({@link #endReason()}); the directory decides what to do (the guidance of {@code client/goodbye}).
 */
public final class HubConnection implements PcmStreamer.Output, PcmStreamer.Timing {

    /** Where the connection is; the rows of the app are made from it. */
    public enum Phase {
        CONNECTING, HANDSHAKING, WAITING_FOR_HELLO,
        /** Admitted unpaired access is on, but the operator has not approved this player: nothing is played to it. */
        NEEDS_APPROVAL,
        /** The player does not admit unpaired access and no pairing is known. */
        PAIRING_REQUIRED,
        /** The player lost the record of this server (it answered with the Sentinel): pairing has to be done again. */
        RE_PAIR_NEEDED,
        /** The player has no {@code player@v1} role, or lists no PCM 16 bit stereo format (FLAC and Opus need an encoder). */
        UNUSABLE,
        /** A pairing with the Pairing PSK is running (a few messages; then the connection goes on with the new long-term PSK). */
        PAIRING,
        /** A code-based pairing is running: the operator is to enter the code (or the player holds back); see {@link #codePairing()}. */
        CODE_PAIRING,
        /** A pairing did not complete; {@link #pairingFailure()} says why. The connection is idle. */
        PAIRING_FAILED,
        /** The player role is active and the player is available, but nothing plays: no {@code 'playback'} activity is declared. */
        AVAILABLE,
        ACTIVATING, READY, ENDED
    }

    /** Why a connection ended, as far as the server knows. */
    public enum EndReason {
        NONE, CLOSED_BY_APP, FAILED, PROTOCOL_ERROR,
        ANOTHER_SERVER, SHUTDOWN, RESTART, USER_REQUEST, UNAUTHORIZED, PAIRING_REQUIRED, CONCURRENT_ATTEMPT, UNPAIRED, OTHER
    }

    /** Why a pairing did not complete. */
    public enum PairingFailure {
        NONE,
        /** The player does not know the Pairing PSK of the pasted token (a wrong token, or the player's was replaced). */
        TOKEN_REJECTED,
        /** The player does not offer the Pairing PSK method (every compliant player does). */
        NOT_OFFERED,
        PLAYER_ABORTED,
        /** The code was not the right one (a wrong entry), or the rounds ran out. */
        CODE_REJECTED,
        /** The PSK the player delivered cannot be kept (the Sentinel, the pairing PSK itself) or there is no room. */
        CANNOT_STORE,
        TIMEOUT
    }

    private enum PairingStep { IDLE, ACTIVATED, INITIATED }

    public interface Listener {
        /** Something changed (phase, player state, name); called on the connection's thread or the caller's, never with a lock held. */
        void onChanged(HubConnection connection);
    }

    /** The format of the stream to this player. */
    public static final class StreamFormat {
        public final int sampleRate;

        StreamFormat(int sampleRate) {
            this.sampleRate = sampleRate;
        }
    }

    private static final long IDLE_LIMIT_MILLIS = 45_000L;
    /** Added to what the player asked for: network and scheduling jitter on the way. */
    private static final long LEAD_MARGIN_MICROS = 250_000L;

    /** Where the group of this player comes from: the hub knows the groups; a connection without a source is a group of its own. */
    public interface GroupSource {
        /** The protocol id of the group the player is in now (43 base64url characters, the same while the group exists). */
        String groupId();

        /** The friendly name of that group (at most 64 bytes). */
        String groupName();
    }

    /** Told when the player stops taking part in its group: {@code client/leave}, or a change to {@code available: false}. */
    public interface LeaveListener {
        void left(HubConnection connection);
    }

    private final Endpoint endpoint;
    private final Identity identity;
    private final ServerPolicy policy;
    private final Connector connector;
    private final HubClock clock;
    private final SecureRandom random;
    private final String serverName;
    private final Listener listener;
    private final java.util.function.BooleanSupplier legacyAllowed;
    private final Object lock = new Object();

    private volatile Phase phase = Phase.CONNECTING;
    private volatile EndReason endReason = EndReason.NONE;
    private volatile String clientId;
    private volatile SendspinMessages.ClientHello hello;
    private volatile SendspinMessages.ClientState state;
    private volatile ServerHandshake.Result handshake;
    /** The category the connection's keys are under now: from the handshake, and after a re-handshake the new one. */
    private volatile SendspinPsk.Category matched;
    private volatile PairingFailure pairingFailure = PairingFailure.NONE;
    /** The loop thread's: where the pairing is, how many pairing activations came since the last handshake, when it must be done. */
    private PairingStep pairingStep = PairingStep.IDLE;
    private int pairingActivations;
    private boolean discardPairing;
    private long pairingDeadlineNanos;
    private volatile long pairingTimeoutMillis = 30_000L;
    private volatile SecureChannel channel;
    private volatile Connector.Link link;
    private volatile boolean closing;
    /** True for a client of the older, unencrypted wire: no activation messages, the roles are in the {@code server/hello}. */
    private volatile boolean legacy;
    private volatile StreamFormat format;
    private volatile GroupSource groupSource;
    private volatile LeaveListener leaveListener;
    /** The id of the group of this connection alone, used while the hub gives no source. */
    private final String ownGroupId = newGroupId();
    /** What the player was last told about its group; guarded by {@code lock}. */
    private String toldGroupId;
    private String toldGroupName;
    private boolean toldPlaying;
    private Boolean lastAvailable;
    /** The encoder of the running stream when it is FLAC (written by the thread that sends audio and the stream messages), else null. */
    private volatile FlacEncoder flac;
    /** The encoder of the running stream when it is Opus (as {@link #flac}), else null. */
    private volatile de.yaacc.audio.OpusPacketEncoder opus;
    /** Makes the Opus encoder of a stream; null where the device has none (Opus is then not produced). */
    private volatile de.yaacc.audio.OpusEncoderFactory opusFactory;
    private PcmStreamer streamer;
    private Thread thread;
    /** The controller role of the server (K15): set before {@link #start()}; null: a client without a player role is not served. */
    private volatile de.yaacc.sendspin.control.ControllerHost controllerHost;
    /** The code-based pairing that is running (K, 11.1), or null. */
    private volatile de.yaacc.sendspin.pairing.CodePairingServer codeServer;
    private de.yaacc.sendspin.control.ControllerHost.Session controllerSession;
    /** Where the audio of a source goes (the group this server feeds), or null: the source role is not offered. Set before {@link #start()}. */
    private volatile SourceIngress.Target sourceTarget;
    /** The source role of this connection once it is active (the loop's and the callers'); null before. */
    private volatile SourceIngress sourceIngress;
    /** The source role's state: what it said (signal, availability), whether the operator holds it back, whether the server asked for audio. Guarded by {@code sourceLock}. */
    private final Object sourceLock = new Object();
    private boolean sourcePresent;
    private boolean sourceAvailable = true;
    private boolean sourceHeld;
    private boolean sourceStarted;
    /** The loop's and the callers': the player role is activated (first activation sent). */
    private boolean rolesActive;
    /** A YAACC player plays to this player: the {@code 'playback'} activity is declared (spec: only while it plays). */
    private boolean playbackActive;
    /** A YAACC player wants to play before the first activation: that activation then declares {@code 'playback'} at once. */
    private boolean playbackWanted;
    /** A display that is no player (a controller or a visualizer client) has the {@code 'playback'} activity declared for its visualizer stream. */
    private volatile boolean displayPlayback;
    /** The roles that were activated on a display connection: a later {@code server/activate} for its activity repeats them. */
    private volatile List<String> displayRoles = Collections.emptyList();

    /** The activity of a display for its visualizer role: it declares and drops {@code 'playback'} itself. */
    private final de.yaacc.sendspin.control.ControllerHost.PlaybackActivity displayActivity = new de.yaacc.sendspin.control.ControllerHost.PlaybackActivity() {
        @Override
        public boolean declared() {
            return displayPlayback || sourceIngress != null; // the source role has the activity for as long as it is there
        }

        @Override
        public void declare(boolean on) {
            declareDisplayPlayback(on);
        }
    };

    /** The activity of a player for its visualizer role: the app's ({@link #startPlayback()}), which this does not touch. */
    private final de.yaacc.sendspin.control.ControllerHost.PlaybackActivity playerActivity = new de.yaacc.sendspin.control.ControllerHost.PlaybackActivity() {
        @Override
        public boolean declared() {
            synchronized (lock) {
                return playbackActive;
            }
        }

        @Override
        public void declare(boolean on) {
            // the activity of a player belongs to the app that plays to it
        }
    };

    public HubConnection(Endpoint endpoint, Identity identity, ServerPolicy policy, Connector connector, HubClock clock,
                         SecureRandom random, String serverName, Listener listener) {
        this(endpoint, identity, policy, connector, clock, random, serverName, listener, () -> false);
    }

    /**
     * @param legacyAllowed whether a client of the older, unencrypted wire is accepted ({@code client/hello} as the first message);
     *                      read at each connection: the user's switch, off by default
     */
    public HubConnection(Endpoint endpoint, Identity identity, ServerPolicy policy, Connector connector, HubClock clock,
                         SecureRandom random, String serverName, Listener listener, java.util.function.BooleanSupplier legacyAllowed) {
        this.legacyAllowed = legacyAllowed;
        this.endpoint = endpoint;
        this.identity = identity;
        this.policy = policy;
        this.connector = connector;
        this.clock = clock;
        this.random = random;
        this.serverName = serverName;
        this.listener = listener;
    }

    /** Lets this connection serve a client that is a controller and no player (call before {@link #start()}). */
    public void setControllerHost(de.yaacc.sendspin.control.ControllerHost host) {
        this.controllerHost = host;
    }

    /** Lets this connection take the audio of a client with the source role into a group (call before {@link #start()}); null: not offered. */
    public void setSourceTarget(SourceIngress.Target target) {
        this.sourceTarget = target;
    }

    // ------------------------------------------------------------------ what the app can read

    public Endpoint endpoint() {
        return endpoint;
    }

    public Phase phase() {
        return phase;
    }

    public EndReason endReason() {
        return endReason;
    }

    /** The player's id once the handshake is done, else null. */
    public String clientId() {
        return clientId;
    }

    public SendspinMessages.ClientHello hello() {
        return hello;
    }

    /** The last {@code client/state}, or null before the first one. */
    public SendspinMessages.ClientState state() {
        return state;
    }

    public boolean isReady() {
        return phase == Phase.READY;
    }

    /** True if this player speaks the older, unencrypted wire (allowed by the user's switch). */
    public boolean isLegacy() {
        return legacy;
    }

    /** True if the server could not use a PSK the player had referenced earlier (spec: credential mismatch). */
    public boolean credentialMismatch() {
        ServerHandshake.Result result = handshake;
        return result != null && result.credentialMismatch;
    }

    public boolean isPaired() {
        return matched == SendspinPsk.Category.LONG_TERM;
    }

    /** Why the last pairing did not complete, else {@link PairingFailure#NONE}. */
    public PairingFailure pairingFailure() {
        return pairingFailure;
    }

    /** The time the server waits for the player to answer a pairing activation (30 s); tests make it short. */
    void setPairingTimeoutMillis(long millis) {
        pairingTimeoutMillis = millis;
    }

    // ------------------------------------------------------------------ lifecycle

    /** Starts the connection on its own thread. */
    public void start() {
        synchronized (lock) {
            if (thread != null) {
                throw new IllegalStateException("started");
            }
            thread = new Thread(this::run, "sendspin-hub");
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** Ends the connection: stops a running stream, tells the player and closes. Safe to call more than once. */
    public void close() {
        closing = true;
        if (CommandThread.onMainThread()) {
            CommandThread.run(this::close); // the close frame is a write
            return;
        }
        PcmStreamer current;
        synchronized (lock) {
            current = streamer;
        }
        if (current != null) {
            current.end();
            current.awaitWrites(1000); // the stream/end goes out before the close frame
        }
        closeOpus();
        SecureChannel c = channel;
        if (c != null) {
            c.close(WsConnection.CLOSE_NORMAL);
        }
        closeLink();
    }

    private void closeLink() {
        Connector.Link l = link;
        if (l != null) {
            try {
                l.close();
            } catch (IOException ignored) {
                // closed
            }
        }
    }

    // ------------------------------------------------------------------ the operator

    /**
     * The operator approves this player (choosing it in "Play on" is the approval the specification allows). Remembered by the
     * policy; if the player waits, it is activated now.
     */
    public void approve() {
        if (CommandThread.onMainThread()) {
            CommandThread.run(this::approve);
            return;
        }
        String id = clientId;
        if (id == null) {
            return;
        }
        policy.approve(id);
        boolean activate;
        synchronized (lock) {
            activate = phase == Phase.NEEDS_APPROVAL;
        }
        if (activate) {
            try {
                activateIdle();
            } catch (IOException e) {
                fail(EndReason.FAILED);
            }
        }
    }

    /**
     * A YAACC player starts to play to this player: declares the {@code 'playback'} activity (and keeps the role). The specification
     * asks a server to declare it only while it plays, so that other servers can take the player at other times; the connection
     * idles with empty activities until this is called. Another server that plays to the player can displace this connection
     * (then the connection ends with {@code ANOTHER_SERVER}).
     *
     * @return false if the connection is not ready for it (not approved or paired, no role, ended)
     */
    public boolean startPlayback() {
        if (CommandThread.onMainThread()) {
            CommandThread.run(this::startPlayback); // it writes to the socket; the answer is not known yet (true: the call was accepted)
            return true;
        }
        SecureChannel c = channel;
        synchronized (lock) {
            if (phase == Phase.ENDED) {
                return false;
            }
            if (!rolesActive) {
                // not activated yet: the first activation declares 'playback' itself. An idle first activation would tie with another
                // server's idle connection and lose (spec, "Multiple servers"); one that declares 'playback' wins against it.
                if (phase == Phase.CONNECTING || phase == Phase.HANDSHAKING || phase == Phase.WAITING_FOR_HELLO
                        || phase == Phase.NEEDS_APPROVAL) {
                    playbackWanted = true;
                    return true;
                }
                return false;
            }
            if (c == null) {
                return false;
            }
            if (playbackActive) {
                return true;
            }
            playbackActive = true;
        }
        try {
            if (!legacy) {
                c.sendJson(SendspinMessages.serverActivate(Collections.singletonList("playback"), playerRoles()));
            }
            sendGroupUpdate(c, true);
        } catch (IOException e) {
            fail(EndReason.FAILED);
            return false;
        }
        SendspinMessages.ClientState s = state;
        if (s != null && s.available && s.player != null) {
            setPhase(Phase.READY);
        } else {
            setPhase(Phase.ACTIVATING);
        }
        return true;
    }

    /** The YAACC player stopped: ends the stream and drops the {@code 'playback'} activity; the connection stays as available. */
    public void stopPlayback() {
        if (CommandThread.onMainThread()) {
            CommandThread.run(this::stopPlayback);
            return;
        }
        PcmStreamer current;
        SecureChannel c = channel;
        synchronized (lock) {
            playbackWanted = false; // also when nothing was declared yet: a start that was given up must not declare playback later
            if (!playbackActive) {
                return;
            }
            playbackActive = false;
            current = streamer;
        }
        if (current != null) {
            current.end();
            current.awaitWrites(1000); // the stream/end goes out before the messages that follow
        }
        if (c == null || phase == Phase.ENDED) {
            return;
        }
        de.yaacc.sendspin.control.ControllerHost.Session display = controllerSession;
        if (display != null) {
            display.endVisualizer(); // the stream/end of the visualizer goes out before the activity is dropped (the specification)
        }
        try {
            if (!legacy) {
                c.sendJson(SendspinMessages.serverActivate(Collections.<String>emptyList(), playerRoles()));
                sendGroupUpdate(c, false); // a stopped group
            }
        } catch (IOException e) {
            return; // the connection is gone; the loop ends it
        }
        SendspinMessages.ClientState s = state;
        if (s != null && s.available && s.player != null) {
            setPhase(Phase.AVAILABLE);
        }
    }

    // ------------------------------------------------------------------ the stream and the commands

    /**
     * Whether the hub can produce this format: PCM or FLAC with 16 bit and two channels at a rate the streamer takes (a rate it would
     * refuse, 11025 Hz, is skipped). FLAC only on the encrypted protocol: the older one carries PCM only. Opus is not produced.
     */
    private static String newGroupId() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** The group of this player comes from the hub (its leader, or itself); call before the connection starts. */
    public void setGroupSource(GroupSource source) {
        this.groupSource = source;
    }

    public void setLeaveListener(LeaveListener listener) {
        this.leaveListener = listener;
    }

    private String currentGroupId() {
        GroupSource source = groupSource;
        return source == null ? ownGroupId : source.groupId();
    }

    private String currentGroupName() {
        GroupSource source = groupSource;
        String name = source == null ? serverName : source.groupName();
        return name == null ? serverName : name;
    }

    /** Sends {@code group/update} with what is true now and remembers it. Not for the legacy wire's idle activation. */
    private void sendGroupUpdate(SecureChannel c, boolean playing) throws IOException {
        String id = currentGroupId();
        String name = currentGroupName();
        synchronized (lock) {
            toldGroupId = id;
            toldGroupName = name;
            toldPlaying = playing;
        }
        c.sendJson(SendspinMessages.groupUpdate(playing, id, name));
    }

    /**
     * The group of this player or the state of its group may have changed (it was linked or unlinked, it left): tells the player if
     * something differs from what it was told last. Any thread.
     */
    public void refreshGroup() {
        if (legacy) {
            return;
        }
        CommandThread.run(() -> {
            SecureChannel c = channel;
            boolean playing;
            synchronized (lock) {
                if (c == null || !rolesActive || phase == Phase.ENDED || toldGroupId == null) {
                    return; // nothing has been told yet: the activation tells it
                }
                playing = playbackActive;
                if (currentGroupId().equals(toldGroupId) && currentGroupName().equals(toldGroupName) && playing == toldPlaying) {
                    return;
                }
            }
            try {
                sendGroupUpdate(c, playing);
            } catch (IOException e) {
                // the connection is gone; its loop ends it
            }
        });
    }

    /** The encoder for Opus streams (API 29 and newer); call before the connection starts. Null (the default): Opus is not produced. */
    public void setOpusEncoderFactory(de.yaacc.audio.OpusEncoderFactory factory) {
        this.opusFactory = factory;
    }

    private boolean producible(SendspinMessages.Format f, boolean legacy) {
        if ("opus".equals(f.codec)) {
            // 48000 Hz stereo (the format of the platform's encoder); the bit depth is ignored for opus; the older protocol carries PCM only
            return !legacy && opusFactory != null && f.channels == 2 && f.sampleRate == de.yaacc.audio.OpusSupport.RATE;
        }
        return f.bitDepth == 16 && f.channels == 2 && GroupFormat.usable(f.sampleRate)
                && ("pcm".equals(f.codec) || (!legacy && "flac".equals(f.codec)));
    }

    /**
     * The first entry the hub can produce, in the player's own order (the specification: the highest priority the server can produce),
     * or null.
     */
    private SendspinMessages.Format chooseFormat(SendspinMessages.ClientHello hello, boolean legacy) {
        for (SendspinMessages.Format f : hello.playerFormats) {
            if (producible(f, legacy)) {
                return f;
            }
        }
        return null;
    }

    /** The codec of the entry the player lists first at this rate (the group chose the rate; the codec follows the player's priority). */
    private String codecAt(int sampleRate) {
        SendspinMessages.ClientHello h = hello;
        if (h != null) {
            for (SendspinMessages.Format f : h.playerFormats) {
                if (f.sampleRate == sampleRate && producible(f, legacy)) {
                    return f.codec;
                }
            }
        }
        return "pcm";
    }

    /** Whether the client lists the player role (a speaker); false before its hello and for a device that has display roles only. */
    public boolean hasPlayerRole() {
        SendspinMessages.ClientHello h = hello;
        return h != null && h.supportsPlayer();
    }

    /**
     * The rates this device takes part in a group with: the rates of a player (empty before its hello), {@code null} for a device that has said
     * that it has no player role (a display: it takes no audio, so it needs no rate; see {@link GroupFormat#groupRate}).
     */
    public java.util.Set<Integer> audioRates() {
        SendspinMessages.ClientHello h = hello;
        return h != null && !h.supportsPlayer() ? null : supportedRates();
    }

    /** The rates (16 bit, stereo, PCM or FLAC) the player lists and the hub can produce, in the player's own order; empty before its hello. */
    public java.util.Set<Integer> supportedRates() {
        SendspinMessages.ClientHello h = hello;
        java.util.Set<Integer> rates = new java.util.LinkedHashSet<>();
        if (h != null && h.supportsPlayer()) {
            for (SendspinMessages.Format f : h.playerFormats) {
                if (producible(f, legacy)) {
                    rates.add(f.sampleRate);
                }
            }
        }
        return rates;
    }

    /** The clock of the hub, for a group's streamer. */
    public HubClock hubClock() {
        return clock;
    }

    /**
     * The format of the stream to this player (PCM, 16 bit, stereo, the first such entry of the player's list) from the moment its
     * hello is read, else null. The audio tap of the app needs the rate before the player is ready.
     */
    public StreamFormat streamFormat() {
        return format;
    }

    /**
     * The streamer that sends audio to this player, or null if the player is not ready. One per connection: the same object every
     * time.
     */
    public PcmStreamer streamer() {
        synchronized (lock) {
            if (phase != Phase.READY || format == null) {
                return null;
            }
            if (streamer == null) {
                streamer = new PcmStreamer(clock, format.sampleRate);
                streamer.useBackgroundWrites(); // the socket of this player is written to by a thread of its own
                streamer.addMember(this, this);
            }
            return streamer;
        }
    }

    /** @return false if the player does not offer the command or the connection is not ready */
    public boolean setVolume(int volume) {
        return command("volume", SendspinMessages.commandVolume(Math.max(0, Math.min(100, volume))));
    }

    public boolean setMuted(boolean muted) {
        return command("mute", SendspinMessages.commandMute(muted));
    }

    private boolean command(String name, String json) {
        SendspinMessages.ClientState s = state;
        SecureChannel c = channel;
        if ((phase != Phase.READY && phase != Phase.AVAILABLE) || s == null || s.player == null || !s.player.supportedCommands.contains(name)
                || c == null) {
            return false;
        }
        CommandThread.run(() -> {
            try {
                c.sendJson(json); // never on the main thread: a slider or a symbol is touched there
            } catch (IOException e) {
                // the connection is gone; its thread ends it
            }
        });
        return true;
    }

    // PcmStreamer.Output ----------------------------------------------------

    /** A write is stuck (the player is gone and the socket is full): the socket is closed, so that the write fails and nothing waits for it. */
    @Override
    public void abort() {
        Connector.Link l = link;
        if (l != null) {
            try {
                l.close();
            } catch (IOException ignored) {
                // closed
            }
        }
    }

    /**
     * The calls of the streamers to this connection (start, clear, end, audio) come from the writer threads of the streamers it is a member
     * of; the group of this phone and the streamer of the connection itself can both have one for a moment. They run one at a time: the FLAC
     * encoder is not safe for two threads.
     */
    private final Object outputLock = new Object();

    @Override
    public void streamStart(long serverTransmittedMicros, int sampleRate) throws IOException {
        synchronized (outputLock) {
            startStream(serverTransmittedMicros, sampleRate);
        }
    }

    private void startStream(long serverTransmittedMicros, int sampleRate) throws IOException {
        closeOpus();
        resetEncodeCost();
        String codec = codecAt(sampleRate);
        if ("opus".equals(codec)) {
            de.yaacc.audio.OpusEncoderFactory factory = opusFactory;
            if (factory == null) {
                throw new IOException("no opus encoder"); // not chosen without one; the connection ends
            }
            opus = factory.create(); // a device that lost its encoder: IOException ends the connection like any failed write
            flac = null;
            channel.sendJson(SendspinMessages.streamStartOpus(serverTransmittedMicros, sampleRate, 2));
            return;
        }
        if ("flac".equals(codec)) {
            // a new encoder at every start: the frame numbers begin again with the stream, as its header does
            flac = new FlacEncoder(sampleRate);
            channel.sendJson(SendspinMessages.streamStartFlac(serverTransmittedMicros, sampleRate, 2, 16,
                    FlacEncoder.streamHeader(sampleRate, sampleRate * PcmStreamer.CHUNK_MILLIS / 1000)));
        } else {
            flac = null;
            channel.sendJson(SendspinMessages.streamStartPcm(serverTransmittedMicros, sampleRate, 2, 16));
        }
    }

    // the cost of the FLAC or Opus encoding, for the stream report (one writer thread: the streamer's)
    private volatile long encodeCalls;
    private volatile long encodeNanos;
    private volatile long encodeMaxNanos;

    private void resetEncodeCost() {
        encodeCalls = 0;
        encodeNanos = 0;
        encodeMaxNanos = 0;
    }

    private void countEncode(long took) {
        encodeCalls++;
        encodeNanos += took;
        encodeMaxNanos = Math.max(encodeMaxNanos, took);
    }

    @Override
    public String describe() {
        String codec = opus != null ? "opus" : flac != null ? "flac" : "pcm";
        long calls = encodeCalls;
        if (calls == 0 || "pcm".equals(codec)) {
            return "codec " + codec;
        }
        return String.format(java.util.Locale.ROOT, "codec %s, encoding average %.1f ms, longest %.0f ms", codec,
                encodeNanos / (double) calls / 1e6, encodeMaxNanos / 1e6);
    }

    @Override
    public void streamClear(long serverTransmittedMicros) throws IOException {
        synchronized (outputLock) {
            channel.sendJson(SendspinMessages.streamClear(serverTransmittedMicros, null));
        }
    }

    @Override
    public void streamEnd() throws IOException {
        synchronized (outputLock) {
            closeOpus();
            channel.sendJson(SendspinMessages.streamEnd());
        }
    }

    private void closeOpus() {
        de.yaacc.audio.OpusPacketEncoder old = opus;
        opus = null;
        if (old != null) {
            old.close();
        }
    }

    @Override
    public void audio(long timestampMicros, long sendAheadMicros, byte[] pcm, int offset, int length) throws IOException {
        synchronized (outputLock) {
            sendAudio(timestampMicros, sendAheadMicros, pcm, offset, length);
        }
    }

    private void sendAudio(long timestampMicros, long sendAheadMicros, byte[] pcm, int offset, int length) throws IOException {
        de.yaacc.audio.OpusPacketEncoder opusEncoder = opus;
        if (opusEncoder != null) {
            // one chunk of 20 ms is one Opus packet (the specification: exactly one packet per chunk, no container)
            byte[] chunk = offset == 0 && length == pcm.length ? pcm : java.util.Arrays.copyOfRange(pcm, offset, offset + length);
            long began = System.nanoTime();
            byte[] packet = length == de.yaacc.audio.OpusSupport.CHUNK_BYTES ? opusEncoder.encode(chunk) : null;
            countEncode(System.nanoTime() - began);
            if (packet != null) { // the encoder holds nothing back for a chunk it gave no packet for: the chunk is left out
                channel.sendMessage(SendspinMessages.AUDIO_CHUNK_ID,
                        SendspinMessages.audioChunk(timestampMicros, sendAheadMicros, packet, 0, packet.length));
            }
            return;
        }
        FlacEncoder encoder = flac;
        if (encoder != null) {
            // one chunk is one complete FLAC frame (the codec framing of the specification)
            long began = System.nanoTime();
            byte[] frame = encoder.encode(pcm, offset, length);
            countEncode(System.nanoTime() - began);
            sendChunk(SendspinMessages.audioChunk(timestampMicros, sendAheadMicros, frame, 0, frame.length), "flac", length);
            return;
        }
        sendChunk(legacy
                ? SendspinMessages.audioChunkLegacy(timestampMicros, pcm, offset, length)
                : SendspinMessages.audioChunk(timestampMicros, sendAheadMicros, pcm, offset, length), "pcm", length);
    }

    /** A chunk that does not fit in one transport message is a failure of this connection (an IOException), not a crash. */
    private void sendChunk(byte[] message, String codec, int pcmLength) throws IOException {
        if (message.length > SecureChannel.MAX_BODY) {
            // the numbers are for the stream report: they say which of the sizes is wrong
            throw new IOException("audio chunk of " + message.length + " bytes (" + codec + ", " + pcmLength + " bytes of pcm, limit "
                    + SecureChannel.MAX_BODY + ") does not fit in one message");
        }
        channel.sendMessage(SendspinMessages.AUDIO_CHUNK_ID, message);
    }

    // PcmStreamer.Timing ----------------------------------------------------

    @Override
    public long leadMicros() {
        SendspinMessages.ClientState s = state;
        long asked = 0;
        long delay = 0;
        if (s != null && s.player != null) {
            asked = Math.max(s.player.minBufferMs, s.player.requiredLeadTimeMs) * 1000L;
            delay = s.player.outputDelayMs * 1000L;
        }
        return asked + delay + LEAD_MARGIN_MICROS;
    }

    @Override
    public long outputDelayMicros() {
        SendspinMessages.ClientState s = state;
        return s == null || s.player == null ? 0 : s.player.outputDelayMs * 1000L;
    }

    @Override
    public long capacityBytes() {
        SendspinMessages.ClientHello h = hello;
        return h == null ? 0 : h.playerBufferCapacity;
    }

    // ------------------------------------------------------------------ the connection thread

    private void run() {
        try {
            setPhase(Phase.CONNECTING);
            link = connector.open(endpoint, random);
            if (closing) {
                return;
            }
            setPhase(Phase.HANDSHAKING);
            ServerHandshake.Result result = ServerHandshake.perform(link.ws(), identity, policy::pskFor, random, legacyAllowed.getAsBoolean());
            handshake = result;
            matched = result.verifiedAs;
            channel = result.channel;
            clientId = result.clientId;
            if (result.legacy) {
                legacy = true;
                setPhase(Phase.WAITING_FOR_HELLO);
                handleHello(SendspinMessages.parseLegacyClientHello(result.legacyHello)); // the hello that opened the session
            } else {
                channel.sendJson(SendspinMessages.serverHello(serverName,
                        sourceTarget != null && controllerHost != null ? SourceIngress.CODECS : Collections.<String>emptyList()));
                setPhase(Phase.WAITING_FOR_HELLO);
            }
            loop(result.channel);
        } catch (SocketTimeoutException e) {
            fail(EndReason.FAILED);
        } catch (WsConnection.ClosedException e) {
            if (endReason == EndReason.NONE) {
                end(closing ? EndReason.CLOSED_BY_APP : EndReason.OTHER);
            }
        } catch (ProtocolException | WsConnection.ViolationException e) {
            YaaccLogger.d(getClass().getName(), "protocol error: " + e.getMessage());
            fail(EndReason.PROTOCOL_ERROR);
        } catch (NoiseException e) {
            fail(EndReason.PROTOCOL_ERROR);
        } catch (IOException e) {
            if (closing) {
                end(EndReason.CLOSED_BY_APP);
            } else {
                YaaccLogger.d(getClass().getName(), "connection failed: " + e.getClass().getSimpleName());
                fail(EndReason.FAILED);
            }
        } catch (RuntimeException e) {
            YaaccLogger.d(getClass().getName(), "unexpected failure: " + e.getClass().getSimpleName());
            fail(EndReason.FAILED);
        } finally {
            PcmStreamer current;
            synchronized (lock) {
                current = streamer;
            }
            if (current != null) {
                current.end();
            }
            de.yaacc.sendspin.control.ControllerHost.Session controller = controllerSession;
            if (controller != null) {
                controller.close();
            }
            SourceIngress source = sourceIngress;
            if (source != null) {
                source.close();
            }
            closeOpus();
            closeLink();
            if (phase != Phase.ENDED) {
                end(endReason == EndReason.NONE ? EndReason.FAILED : endReason);
            }
        }
    }

    private void loop(SecureChannel c) throws IOException, ProtocolException, NoiseException {
        long lastRx = System.nanoTime();
        while (!closing) {
            SecureChannel.Inbound inbound;
            try {
                inbound = c.receive();
                lastRx = System.nanoTime();
            } catch (SocketTimeoutException idle) {
                if (pairingStep != PairingStep.IDLE && System.nanoTime() - pairingDeadlineNanos > 0) {
                    cancelPairing(PairingFailure.TIMEOUT);
                }
                if ((System.nanoTime() - lastRx) / 1_000_000L > IDLE_LIMIT_MILLIS) {
                    throw new IOException("no traffic");
                }
                continue;
            }
            if (pairingStep != PairingStep.IDLE && System.nanoTime() - pairingDeadlineNanos > 0) {
                cancelPairing(PairingFailure.TIMEOUT); // also for a player that keeps the line busy with clock bursts
            }
            if (!inbound.isJson()) {
                SourceIngress source = sourceIngress;
                if (source != null && inbound.id() == SourceMessages.CHUNK_ID) {
                    handleSourceChunk(c, source, SourceMessages.parseChunk(inbound.body()));
                }
                continue; // the player sends no other binary data in the role it has; ignored as the specification asks
            }
            Envelope envelope = inbound.envelope();
            switch (envelope.type()) {
                case "client/hello":
                    if (hello != null) {
                        throw new ProtocolException("second client/hello");
                    }
                    handleHello(SendspinMessages.parseClientHello(envelope.payload()));
                    break;
                case "client/time": {
                    long received = clock.nowMicros();
                    long clientTime = SendspinMessages.parseClientTime(envelope.payload());
                    c.sendJson(SendspinMessages.serverTime(clientTime, received, clock.nowMicros()));
                    break;
                }
                case "client/command": {
                    de.yaacc.sendspin.control.ControllerHost.Session controller = controllerSession;
                    if (controller != null) {
                        controller.command(envelope.payload());
                    }
                    break;
                }
                case "client/leave": {
                    LeaveListener listener = leaveListener;
                    if (listener != null) {
                        listener.left(this); // alone in a group of its own, stopped; a stream goes on as it would for any client there
                    }
                    break;
                }
                case "client/state": {
                    SendspinMessages.ClientState parsed = legacy ? SendspinMessages.parseLegacyClientState(envelope.payload(), hello.playerCommands)
                            : SendspinMessages.parseClientState(envelope.payload());
                    handleState(parsed);
                    handleSourceState(c, envelope.payload());
                    de.yaacc.sendspin.control.ControllerHost.Session controller = controllerSession;
                    if (controller != null) {
                        controller.clientState(ControllerMessages.parseStreamStartArtwork(envelope.payload()), parsed.available);
                        controller.visualizerState(envelope.payload(), parsed.available); // a rule broken here closes the connection
                    }
                    break;
                }
                case "client-stream/start": {
                    SourceIngress source = sourceIngress;
                    if (source != null) {
                        source.onStreamStart(SourceMessages.parseClientStreamStart(envelope.payload()));
                    }
                    break;
                }
                case "client-stream/end": {
                    SourceIngress source = sourceIngress;
                    if (source != null && SourceMessages.endsSource(envelope.payload())) {
                        source.onStreamEnd();
                    }
                    break;
                }
                case "client/pair-pending":
                case "client/pair-auth":
                case "client/pair-retry":
                case "client/pair-confirm":
                    handleCodeMessage(envelope);
                    break;
                case "client/pair-init":
                    if (codeServer != null) {
                        handleCodeMessage(envelope);
                    } else {
                        handlePairInit(SendspinMessages.parsePairingIndex(envelope.payload()));
                    }
                    break;
                case "client/pair-finalize":
                    if (codeServer != null) {
                        handleCodeMessage(envelope);
                    } else {
                        handlePairFinalize(SendspinMessages.parseLongTermPsk(envelope.payload()));
                    }
                    break;
                case "pair/abort":
                    SendspinMessages.parsePairAbortReason(envelope.payload());
                    if (codeServer != null) {
                        handleCodeMessage(envelope);
                    } else if (pairingStep != PairingStep.IDLE) {
                        cancelPairing(PairingFailure.PLAYER_ABORTED);
                    }
                    break;
                case "client/goodbye":
                    end(reasonOf(SendspinMessages.parseGoodbyeReason(envelope.payload())));
                    return;
                default:
                    break; // unknown types are ignored
            }
        }
    }

    private void handleHello(SendspinMessages.ClientHello h) throws IOException {
        hello = h;
        SendspinMessages.Format usable = chooseFormat(h, legacy);
        if (usable != null && h.supportsPlayer()) {
            format = new StreamFormat(usable.sampleRate);
        }
        decide();
    }

    /** What the player may be given, from what the handshake showed and the hello said; runs again after a pairing. */
    private void decide() throws IOException {
        if (legacy) {
            decideLegacy();
            return;
        }
        SendspinMessages.ClientHello h = hello;
        ServerHandshake.Result result = handshake;
        if (!h.supportsPlayer() && (h.supportsController() || h.supportsDisplay() || offersSource(h)) && controllerHost != null) {
            decideController();
            return;
        }
        if (!h.supportsPlayer() || chooseFormat(h, legacy) == null) {
            activateNothing();
            setPhase(Phase.UNUSABLE);
            return;
        }
        if (decideCredentialMismatch(result)) {
            return;
        }
        if (matched == SendspinPsk.Category.PAIRING) {
            startPairing();
            return;
        }
        boolean paired = matched == SendspinPsk.Category.LONG_TERM;
        if (!paired && !h.unpairedAccess) {
            activateNothing();
            setPhase(Phase.PAIRING_REQUIRED);
            return;
        }
        if (!paired && !policy.isApproved(result.clientId)) {
            activateNothing();
            setPhase(Phase.NEEDS_APPROVAL);
            return;
        }
        activateIdle();
    }

    /** A client that referenced a PSK the server does not honour: shown as such and not activated. @return true if that was the case */
    private boolean decideCredentialMismatch(ServerHandshake.Result result) throws IOException {
        if (!result.credentialMismatch) {
            return false;
        }
        activateNothing();
        if (result.referenced == SendspinPsk.Category.PAIRING) {
            pairingFailure = PairingFailure.TOKEN_REJECTED;
            setPhase(Phase.PAIRING_FAILED);
        } else {
            setPhase(Phase.RE_PAIR_NEEDED);
        }
        return true;
    }

    /**
     * A display that is no player declares the {@code 'playback'} activity for its visualizer stream while the group plays, and drops it when the
     * stream has ended (the {@code stream/end} comes first: the specification asks for it before the activity is dropped). Writes to the socket:
     * called by the sender thread of the visualizer session, never the main thread.
     */
    private void declareDisplayPlayback(boolean on) {
        SecureChannel c = channel;
        synchronized (lock) {
            if (displayPlayback == on) {
                return;
            }
            displayPlayback = on;
        }
        if (c == null || phase == Phase.ENDED || legacy) {
            return;
        }
        try {
            c.sendJson(SendspinMessages.serverActivate(on || sourceIngress != null ? Collections.singletonList("playback")
                    : Collections.<String>emptyList(), displayRoles));
        } catch (IOException e) {
            fail(EndReason.FAILED);
        }
    }

    /**
     * A client with the controller role and no player (K15): served when it is paired, or when the setting for devices that are not
     * paired lets it in (one policy for every role of the phone). The pairing is the one of the players.
     */
    private void decideController() throws IOException {
        if (decideCredentialMismatch(handshake)) {
            return;
        }
        if (matched == SendspinPsk.Category.PAIRING) {
            startPairing();
            return;
        }
        boolean paired = matched == SendspinPsk.Category.LONG_TERM;
        if (!paired && !controllerHost.unpairedAllowed()) {
            activateNothing();
            setPhase(Phase.PAIRING_REQUIRED);
            return;
        }
        boolean display = hello.supportsController() || hello.supportsDisplay();
        boolean source = offersSource(hello);
        de.yaacc.sendspin.control.ControllerHost.Session session = null;
        synchronized (lock) {
            if (controllerSession != null || sourceIngress != null) {
                return;
            }
            if (display) {
                // a display without the controller role shows what the group of its link plays (nothing while it is neither linked nor played to);
                // the controller role keeps the choice of the group that plays (it controls)
                session = !hello.supportsController() && groupSource != null
                        ? controllerHost.openPinnedDisplay(channel, hello, this::currentGroupId, displayActivity)
                        : controllerHost.open(channel, hello, displayActivity);
                if (session != null) {
                    controllerSession = session;
                }
            }
            if (source && (session != null || !display)) {
                sourceIngress = new SourceIngress(sourceTarget);
            }
        }
        if (display && session == null) {
            activateNothing();
            setPhase(Phase.UNUSABLE); // no room for another controller
            return;
        }
        List<String> roles = session == null ? new ArrayList<String>() : session.activeRoles();
        if (sourceIngress != null) {
            roles.add(SourceMessages.ROLE); // the source role needs the 'playback' activity (specification)
        }
        displayRoles = new ArrayList<>(roles);
        channel.sendJson(SendspinMessages.serverActivate(sourceIngress != null ? Collections.singletonList("playback")
                : Collections.<String>emptyList(), roles));
        if (session != null) {
            session.start();
        }
        setPhase(Phase.READY);
    }

    /** Whether this client is served as a source: it lists the role, and this server takes audio (the remote control is on, the player runs). */
    private boolean offersSource(SendspinMessages.ClientHello h) {
        return h.supportsSource() && sourceTarget != null;
    }

    /** A {@code client/state} of a source: it has audio to offer ({@code present}) or not; the server asks for the audio or stops it. */
    private void handleSourceState(SecureChannel c, JSONObject payload) throws IOException {
        SourceIngress source = sourceIngress;
        if (source == null) {
            return;
        }
        SourceMessages.State state = SourceMessages.parseState(payload);
        if (state.signal == null) {
            return;
        }
        synchronized (sourceLock) {
            sourcePresent = "present".equals(state.signal);
            sourceAvailable = state.available;
            syncSource(c, source);
        }
    }

    /** Asks for the audio of the source, or stops it, as the signal and the hold say. Called with {@code sourceLock} held. */
    private void syncSource(SecureChannel c, SourceIngress source) throws IOException {
        boolean wanted = sourcePresent && sourceAvailable && !sourceHeld;
        if (wanted && !sourceStarted) {
            sourceStarted = true;
            source.startSent();
            c.sendJson(SourceMessages.serverCommand(true));
        } else if (!wanted && sourceStarted) {
            sourceStarted = false;
            source.stopSent();
            c.sendJson(SourceMessages.serverCommand(false));
        }
    }

    /** True while this connection has the source role (a client that can feed audio). */
    public boolean hasSource() {
        return sourceIngress != null;
    }

    /** True while the source's audio is taken (not held back by the operator, and the source has audio to offer). */
    public boolean isSourceStreaming() {
        synchronized (sourceLock) {
            return sourceStarted;
        }
    }

    /** True while the operator holds the source back (pause or stop of the card of the server). */
    public boolean isSourceHeld() {
        synchronized (sourceLock) {
            return sourceHeld;
        }
    }

    /**
     * Holds the audio of the source back (the operator paused or stopped), or takes it again: the server stops asking for it, or asks again
     * if the source still has audio to offer. The source goes on playing on its own phone. Never on the main thread.
     */
    public void holdSource(final boolean hold) {
        if (CommandThread.onMainThread()) {
            CommandThread.run(() -> holdSource(hold));
            return;
        }
        SourceIngress source = sourceIngress;
        SecureChannel c = channel;
        if (source == null || c == null) {
            return;
        }
        try {
            synchronized (sourceLock) {
                sourceHeld = hold;
                syncSource(c, source);
            }
        } catch (IOException e) {
            // the connection's own thread ends it
        }
    }

    /** One chunk of the source: handed to the group; when the group can not take it the source is told to stop. */
    private void handleSourceChunk(SecureChannel c, SourceIngress source, SourceMessages.Chunk chunk) throws IOException, ProtocolException {
        if (!source.onChunk(chunk)) {
            synchronized (sourceLock) {
                if (sourceStarted) {
                    sourceStarted = false;
                    source.stopSent();
                    c.sendJson(SourceMessages.serverCommand(false));
                }
            }
        }
    }

    /**
     * The older wire has no activation: the roles are named once, in the {@code server/hello}, so a player that the operator has not
     * approved gets nothing at all (not even a hello) until it is approved. It is never paired.
     */
    private void decideLegacy() throws IOException {
        SendspinMessages.ClientHello h = hello;
        if (!h.supportsPlayer() || chooseFormat(h, true) == null) {
            sendLegacyHello(Collections.<String>emptyList());
            setPhase(Phase.UNUSABLE);
            return;
        }
        if (!policy.isApproved(clientId)) {
            setPhase(Phase.NEEDS_APPROVAL);
            return;
        }
        activateIdle();
    }

    private void sendLegacyHello(java.util.List<String> roles) throws IOException {
        String reason;
        synchronized (lock) {
            reason = playbackWanted ? "playback" : "discovery";
        }
        channel.sendJson(SendspinMessages.legacyServerHello(identity.id(), serverName, roles, reason));
    }

    // ------------------------------------------------------------------ pairing with the Pairing PSK

    private void startPairing() throws IOException {
        if (!hello.pairMethods.contains("pairing_psk")) {
            activateNothing();
            pairingFailure = PairingFailure.NOT_OFFERED;
            setPhase(Phase.PAIRING_FAILED);
            return;
        }
        pairingFailure = PairingFailure.NONE;
        pairingActivations++;
        pairingStep = PairingStep.ACTIVATED;
        discardPairing = false;
        pairingDeadlineNanos = System.nanoTime() + pairingTimeoutMillis * 1_000_000L;
        channel.sendJson(SendspinMessages.serverActivatePairing());
        setPhase(Phase.PAIRING);
    }

    private void handlePairInit(int index) throws ProtocolException {
        if (pairingStep == PairingStep.IDLE) {
            if (discardPairing) {
                return; // in flight from before the player saw that the attempt ended
            }
            throw new ProtocolException("client/pair-init without a pairing activation");
        }
        if (index < pairingActivations) {
            return; // a leftover of a superseded pairing
        }
        if (index > pairingActivations || pairingStep != PairingStep.ACTIVATED) {
            throw new ProtocolException("pairing_index");
        }
        pairingStep = PairingStep.INITIATED;
    }

    private void handlePairFinalize(String encodedPsk) throws IOException, ProtocolException {
        if (pairingStep == PairingStep.IDLE && discardPairing) {
            return;
        }
        if (pairingStep != PairingStep.INITIATED) {
            throw new ProtocolException("client/pair-finalize out of sequence");
        }
        byte[] psk = de.yaacc.sendspin.secure.Base64Url.decode32(encodedPsk);
        if (psk == null) {
            throw new ProtocolException("long_term_psk");
        }
        try {
            String id = clientId;
            if (!policy.completePairing(id, psk)) {
                cancelPairing(PairingFailure.CANNOT_STORE);
                return;
            }
            pairingStep = PairingStep.IDLE;
            pairingActivations = 0;
            acknowledgePairingAndRehandshake(id);
        } finally {
            java.util.Arrays.fill(psk, (byte) 0);
        }
    }

    /** The record is stored: tells the player, switches both sides to the new long-term PSK inside the connection and decides again. */
    private void acknowledgePairingAndRehandshake(String id) throws IOException {
        channel.sendJson(SendspinMessages.serverPairFinalize());
        ServerHandshake.PskChoice choice = policy.pskFor(id);
        if (choice.category() != SendspinPsk.Category.LONG_TERM) {
            throw new IOException("no long-term PSK after the pairing"); // a token pasted meanwhile must not start a second pairing here
        }
        ServerHandshake.rehandshake(channel, identity, id, handshake.suite, choice, random);
        matched = choice.category();
        decide();
    }

    // ------------------------------------------------------------------ code-based pairing (task 11.1)

    /**
     * The operator chose a code-based method for this player: the activation is sent and the attempt runs ({@link #codePairing()}).
     * Only for a connection under the Sentinel PSK (the specification: the code-based flows start from an unpaired connection), a
     * method the player offered, and one attempt at a time.
     *
     * @return false if the method is not possible now
     */
    public boolean startCodePairing(de.yaacc.sendspin.pairing.CodePairingServer.Method method) {
        SendspinMessages.ClientHello h = hello;
        if (h == null || channel == null || matched != SendspinPsk.Category.SENTINEL || codeServer != null || legacy) {
            return false;
        }
        boolean offered = method == de.yaacc.sendspin.pairing.CodePairingServer.Method.STATIC ? h.staticCodeOffered
                : h.codeFormats.contains(method == de.yaacc.sendspin.pairing.CodePairingServer.Method.DYNAMIC_QR ? "qr_code" : "digits");
        Phase p = phase;
        if (!offered || (p != Phase.PAIRING_REQUIRED && p != Phase.NEEDS_APPROVAL && p != Phase.RE_PAIR_NEEDED && p != Phase.PAIRING_FAILED)) {
            return false;
        }
        final de.yaacc.sendspin.pairing.CodePairingServer server;
        synchronized (lock) {
            if (codeServer != null) {
                return false;
            }
            pairingActivations++;
            final SecureChannel c = channel;
            server = new de.yaacc.sendspin.pairing.CodePairingServer(handshake.suite, c.transport().handshakeHash(), pairingActivations,
                    method, random, c::sendJson);
            codeServer = server;
            pairingFailure = PairingFailure.NONE;
        }
        setPhase(Phase.CODE_PAIRING);
        CommandThread.run(() -> {
            try {
                server.start();
            } catch (IOException e) {
                fail(EndReason.FAILED);
            }
        });
        return true;
    }

    /** The code-based pairing that is running, for the operator's dialog (its state, the round, the player's sentence); else null. */
    public de.yaacc.sendspin.pairing.CodePairingServer codePairing() {
        return codeServer;
    }

    /**
     * The operator's entry for the running attempt: the typed digits, or the scanned or pasted token of the QR format.
     *
     * @return false if it is not an acceptable entry (the attempt waits for another)
     */
    public boolean submitCode(final String text) {
        final de.yaacc.sendspin.pairing.CodePairingServer server = codeServer;
        if (server == null) {
            return false;
        }
        de.yaacc.sendspin.pairing.CodePairingServer.Method m = server.method();
        boolean wellFormed = m == de.yaacc.sendspin.pairing.CodePairingServer.Method.DYNAMIC_QR
                ? de.yaacc.sendspin.secure.PairingCodes.decodeCodeToken(text) != null
                : de.yaacc.sendspin.secure.PairingCodes.normalizeDigits(text, m == de.yaacc.sendspin.pairing.CodePairingServer.Method.STATIC
                ? de.yaacc.sendspin.secure.PairingCodes.STATIC_DIGITS : de.yaacc.sendspin.secure.PairingCodes.DYNAMIC_DIGITS) != null;
        if (!wellFormed) {
            return false;
        }
        CommandThread.run(() -> {
            try {
                server.provideCode(text);
            } catch (IOException e) {
                fail(EndReason.FAILED);
            }
        });
        return true;
    }

    /** The operator gives the attempt up. */
    public void cancelCodePairing() {
        final de.yaacc.sendspin.pairing.CodePairingServer server = codeServer;
        if (server == null) {
            return;
        }
        CommandThread.run(() -> {
            try {
                server.cancel();
            } catch (IOException ignored) {
                // the connection is gone
            }
            codeServer = null;
            pairingFailure = PairingFailure.NONE;
            setPhase(Phase.PAIRING_REQUIRED);
        });
    }

    private void handleCodeMessage(Envelope envelope) throws IOException, ProtocolException {
        de.yaacc.sendspin.pairing.CodePairingServer server = codeServer;
        if (server == null) {
            throw new ProtocolException(envelope.type() + " without a pairing");
        }
        server.onMessage(envelope.type(), envelope.payload());
        switch (server.state()) {
            case DONE: {
                byte[] psk = server.takePsk();
                String id = clientId;
                try {
                    if (psk == null || id == null || !policy.completePairing(id, psk)) {
                        codeServer = null;
                        pairingFailure = PairingFailure.CANNOT_STORE;
                        activateNothing();
                        setPhase(Phase.PAIRING_FAILED);
                        return;
                    }
                } finally {
                    if (psk != null) {
                        java.util.Arrays.fill(psk, (byte) 0);
                    }
                }
                codeServer = null;
                pairingActivations = 0;
                acknowledgePairingAndRehandshake(id);
                return;
            }
            case FAILED:
                codeServer = null;
                pairingFailure = server.failure() == de.yaacc.sendspin.pairing.CodePairingServer.Failure.CODE_MISMATCH
                        ? PairingFailure.CODE_REJECTED : PairingFailure.PLAYER_ABORTED;
                activateNothing();
                setPhase(Phase.PAIRING_FAILED);
                return;
            default:
                notifyChanged();
        }
    }

    /** Ends the attempt without a pairing: a {@code server/activate} with nothing, as the specification has it. */
    private void cancelPairing(PairingFailure why) throws IOException {
        pairingStep = PairingStep.IDLE;
        discardPairing = true;
        pairingFailure = why;
        activateNothing();
        setPhase(Phase.PAIRING_FAILED);
    }

    /** The roles that are active for a player: the player role and the display roles of its session (metadata, artwork, colour), if any. */
    private List<String> playerRoles() {
        List<String> roles = new ArrayList<>();
        roles.add("player@v1");
        de.yaacc.sendspin.control.ControllerHost.Session display;
        synchronized (lock) {
            display = controllerSession;
        }
        if (display != null) {
            roles.addAll(display.activeRoles());
        }
        return roles;
    }

    private void activateNothing() throws IOException {
        channel.sendJson(SendspinMessages.serverActivate(Collections.<String>emptyList(), Collections.<String>emptyList()));
    }

    /**
     * The first activation of a usable player that may be used (paired or approved): the player role without any activity, so that
     * its state and volume are known and another server is not displaced (spec, "Servers SHOULD declare the minimal set of
     * activities"). The {@code 'playback'} activity follows in {@link #startPlayback()}.
     */
    private void activateIdle() throws IOException {
        boolean withPlayback;
        synchronized (lock) {
            if (rolesActive || hello == null || chooseFormat(hello, legacy) == null) {
                return;
            }
            rolesActive = true;
            withPlayback = playbackWanted;
            playbackActive = withPlayback;
        }
        setPhase(Phase.ACTIVATING);
        // a player that is a display too (metadata, artwork, colour): what its group plays is told on this connection
        de.yaacc.sendspin.control.ControllerHost.Session display = null;
        de.yaacc.sendspin.control.ControllerHost displayHost = controllerHost;
        if (!legacy && displayHost != null && hello.supportsDisplay()) {
            synchronized (lock) {
                if (controllerSession == null) {
                    display = displayHost.openDisplay(channel, hello, this::currentGroupId, playerActivity);
                    controllerSession = display;
                }
            }
        }
        if (legacy) {
            sendLegacyHello(Collections.singletonList("player@v1")); // there is no server/activate on this wire
        } else {
            channel.sendJson(SendspinMessages.serverActivate(
                    withPlayback ? Collections.singletonList("playback") : Collections.<String>emptyList(), playerRoles()));
        }
        if (withPlayback || !legacy) {
            sendGroupUpdate(channel, withPlayback); // the specification: promptly after the first activation, whatever the activity
        }
        if (display != null) {
            display.start(); // the full state of each display role, promptly after the activation
        }
        // the player's own state (the specification forbids role data before it) moves the phase on
        SendspinMessages.ClientState s = state;
        if (s != null && s.available && s.player != null) {
            setPhase(withPlayback ? Phase.READY : Phase.AVAILABLE);
        }
    }

    private void handleState(SendspinMessages.ClientState told) {
        SendspinMessages.ClientState s = told.after(state); // a state about a display role does not wipe the volume of the player
        state = s;
        boolean becameUnavailable;
        synchronized (lock) {
            becameUnavailable = !s.available && (lastAvailable == null || lastAvailable);
            lastAvailable = s.available;
        }
        if (becameUnavailable) {
            // the specification: the player is moved to a group of its own, stopped, and its streams end; it does not rejoin by itself
            LeaveListener listener = leaveListener;
            if (listener != null) {
                listener.left(this);
            }
            stopPlayback();
        }
        boolean becameReady;
        boolean playing;
        synchronized (lock) {
            becameReady = rolesActive && phase == Phase.ACTIVATING && s.available && s.player != null;
            playing = playbackActive;
        }
        if (becameReady) {
            setPhase(playing ? Phase.READY : Phase.AVAILABLE);
        } else {
            notifyChanged();
        }
    }

    private static EndReason reasonOf(String reason) {
        switch (reason) {
            case "another_server":
                return EndReason.ANOTHER_SERVER;
            case "shutdown":
                return EndReason.SHUTDOWN;
            case "restart":
                return EndReason.RESTART;
            case "user_request":
                return EndReason.USER_REQUEST;
            case "unauthorized":
                return EndReason.UNAUTHORIZED;
            case "pairing_required":
                return EndReason.PAIRING_REQUIRED;
            case "concurrent_attempt":
                return EndReason.CONCURRENT_ATTEMPT;
            case "unpaired":
                return EndReason.UNPAIRED;
            default:
                return EndReason.OTHER;
        }
    }

    private void fail(EndReason reason) {
        end(reason);
    }

    private void end(EndReason reason) {
        if (endReason == EndReason.NONE) {
            endReason = reason;
        }
        setPhase(Phase.ENDED);
    }

    private void setPhase(Phase next) {
        phase = next;
        notifyChanged();
    }

    private void notifyChanged() {
        if (listener != null) {
            try {
                listener.onChanged(this);
            } catch (RuntimeException e) {
                YaaccLogger.d(getClass().getName(), "listener failed: " + e.getClass().getSimpleName());
            }
        }
    }
}
