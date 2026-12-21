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
package de.yaacc.sendspin.client;

import de.yaacc.sendspin.hub.Connector;
import de.yaacc.sendspin.secure.Base64Url;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.hub.HubClock;
import de.yaacc.sendspin.secure.Identity;
import de.yaacc.sendspin.secure.NoiseException;
import de.yaacc.sendspin.secure.NoiseSuite;
import de.yaacc.sendspin.secure.SendspinPsk;
import de.yaacc.sendspin.session.ClientHandshake;
import de.yaacc.sendspin.session.ControllerMessages;
import de.yaacc.sendspin.session.GroupMessages;
import de.yaacc.sendspin.session.Envelope;
import de.yaacc.sendspin.session.ProtocolException;
import de.yaacc.sendspin.session.CommandThread;
import de.yaacc.sendspin.session.SecureChannel;
import de.yaacc.sendspin.session.SourceMessages;
import de.yaacc.sendspin.session.SendspinMessages;
import de.yaacc.sendspin.session.WsConnection;
import de.yaacc.util.YaaccLogger;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The phone as a Sendspin client with the roles {@code controller@v1} and {@code metadata@v1} (issue #325, use cases C1 to C3): one
 * connection to one server (the phone opens it, client-initiated mode) that shows what the server plays in the group this client is
 * in and sends commands for it. It plays no audio. One thread runs the connection ({@link #start()}); the app reads the state and
 * sends commands from its own threads. The session does not reconnect: it ends and says why ({@link #endReason()}).
 * <p>
 * This first slice has no pairing as a client: it uses the Sentinel PSK (an unpaired session, which the server's operator has to
 * allow, and which the protocol warns is not authenticated), answers a pairing activation with {@code method_not_supported} and
 * ends on a re-handshake request.
 */
public final class ControllerSession implements ServerControl {

    public enum Phase {
        CONNECTING, HANDSHAKING, WAITING_FOR_HELLO, WAITING_FOR_ACTIVATION,
        /** Activated with no role: the server holds this client but has not (yet) let it control or display. */
        WAITING_FOR_SERVER,
        /** The controller role is active: state and commands work. */
        ACTIVE,
        ENDED
    }

    public enum EndReason {
        NONE, CLOSED_BY_APP, FAILED, PROTOCOL_ERROR, PAIRING_REQUIRED, UNAUTHORIZED, UNPAIRED, SERVER_CLOSED,
        /** The player of this phone is connected to this server, which keeps one connection per client: the session did not connect. */
        YIELDED
    }

    public interface Listener {
        /** Something changed; called on the session's thread or the caller's, never with a lock held. */
        void onChanged(ControllerSession session);
    }

    private static final long IDLE_LIMIT_MILLIS = 60_000L;
    private static final String PRODUCT_NAME = "YAACC";
    /** The one artwork channel this client asks for: the album image, JPEG, a square the server scales to fit and pads with black. */
    static final String ARTWORK_FORMAT = "jpeg";
    static final int ARTWORK_SIZE = 512;

    private final Endpoint endpoint;
    private final Identity identity;
    private final boolean unpairedAccess;
    private final Connector connector;
    private final HubClock clock;
    private final SecureRandom random;
    private final String clientName;
    private final Listener listener;
    private final ClientCredentials credentials;
    private final Object lock = new Object();

    private volatile Phase phase = Phase.CONNECTING;
    private volatile EndReason endReason = EndReason.NONE;
    private volatile String serverName;
    private volatile String serverId;
    private volatile ControllerMessages.Group group;
    private volatile ControllerMessages.ControllerState controller;
    /** The state of the group manager role; null while the role is not active or before its first state. */
    private volatile GroupMessages.State groupState;
    private final TrackPosition.Tracker tracker = new TrackPosition.Tracker();
    private final ServerClock serverClock = new ServerClock();
    private final ClientPairing pairing;
    private final ClockBursts bursts;
    private final ArtworkStream artwork = new ArtworkStream();
    private final CodePairingSlot code = new CodePairingSlot();
    private volatile SecureChannel channel;
    private volatile Connector.Link link;
    private volatile boolean closing;
    private Thread thread;
    /** The source role (the phone feeds audio into the server), or null: the role is not listed. Set before {@link #start()}. */
    private volatile SourceUplink uplink;
    /** Asked with the id of the server before this session says hello: true if it must not connect (see {@code ControllerYield}). */
    private volatile java.util.function.Predicate<String> yieldCheck;
    /** The server takes PCM from a source (its hello said so). */
    private boolean serverTakesSource;
    private volatile boolean serverOffersSource;
    private volatile boolean sourceOn;
    private boolean sourceStateSent;

    // the loop thread's
    private SendspinPsk.Category matched = SendspinPsk.Category.SENTINEL;
    private List<String> roles = Collections.emptyList();
    private boolean stateSent;
    private boolean artworkStateSent;

    public ControllerSession(Endpoint endpoint, Identity identity, boolean unpairedAccess, Connector connector, HubClock clock,
                             SecureRandom random, String clientName, Listener listener) {
        this(endpoint, identity, unpairedAccess, connector, clock, random, clientName, listener, null);
    }

    /** @param credentials the pairing records of this client; null: no pairing (the Sentinel only, a pairing activation is declined) */
    public ControllerSession(Endpoint endpoint, Identity identity, boolean unpairedAccess, Connector connector, HubClock clock,
                             SecureRandom random, String clientName, Listener listener, ClientCredentials credentials) {
        this.credentials = credentials;
        this.pairing = new ClientPairing(credentials, random);
        this.bursts = new ClockBursts(clock, new ClockBursts.Sink() {
            @Override
            public void add(long t1, long t2, long t3, long t4) {
                synchronized (lock) {
                    serverClock.add(t1, t2, t3, t4);
                }
            }

            @Override
            public void endBurst() {
                synchronized (lock) {
                    serverClock.endBurst();
                }
            }

            @Override
            public void changed() {
                notifyChanged();
            }
        });
        this.endpoint = endpoint;
        this.identity = identity;
        this.unpairedAccess = unpairedAccess;
        this.connector = connector;
        this.clock = clock;
        this.random = random;
        this.clientName = clientName;
        this.listener = listener;
    }

    /**
     * Lets this client feed audio into the server (call before {@link #start()}): the hello lists the source role when the server takes
     * it. The phone's player writes to the uplink; the server asks for the audio when the uplink has a signal.
     */
    public void setSource(SourceUplink source) {
        this.uplink = source;
    }

    /**
     * Lets the session stay away from a server (call before {@link #start()}): the check gets the id of the server as soon as the handshake
     * shows it, and a session for which it says true ends with {@link EndReason#YIELDED} without a hello.
     */
    public void setYieldCheck(java.util.function.Predicate<String> check) {
        this.yieldCheck = check;
    }

    /** As {@link #setSource(SourceUplink)} with an uplink of this session (16 bit stereo at this rate, the clock of the server). */
    public SourceUplink enableSource(int sampleRate) {
        SourceUplink made = new SourceUplink(sampleRate, this::serverNowMicros);
        this.uplink = made;
        return made;
    }

    /** The uplink of the source role, or null if this session was not given one. */
    public SourceUplink sourceUplink() {
        return uplink;
    }

    /** True if the server said in its hello that it takes audio from a source (known after the hello). */
    public boolean serverOffersSource() {
        return serverOffersSource;
    }

    /** True while the source role is active on this connection: the server can ask for audio. */
    public boolean isSourceActive() {
        return sourceOn;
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

    public String serverName() {
        return serverName;
    }

    public String serverId() {
        return serverId;
    }

    /** The group this client is in, or null before the first {@code group/update}. */
    public ControllerMessages.Group group() {
        return group;
    }

    /** What the group can do and its volume, or null before the first state of the controller role. */
    public ControllerMessages.ControllerState controller() {
        return controller;
    }

    /** The state of the groups of the server while the group manager role is active, or null. */
    @Override
    public GroupMessages.State groupState() {
        return groupState;
    }

    /**
     * Offers the code-based pairing methods (call before {@link #start()}): the hello lists them, and a server that activates one pairs
     * with the code. The window is the gesture gate; the emitter shows the code of a dynamic attempt.
     */
    public void setCodePairing(de.yaacc.sendspin.pairing.CodePairingClient.Offer offer, de.yaacc.sendspin.pairing.PairingWindow window,
                               de.yaacc.sendspin.pairing.CodePairingClient.Emitter emitter) {
        code.configure(offer, window, emitter);
    }

    /** The operator's gesture opened the pairing window: an attempt that waited for it starts now. */
    public void onWindowOpened() {
        code.onWindowOpened();
    }

    /** The metadata to show now (a scheduled update whose time has come is applied), or null. */
    public ControllerMessages.Metadata metadata() {
        synchronized (lock) {
            return tracker.current(serverNowMicros());
        }
    }

    /** The scheduled update that follows (a coming-up display), or null. */
    public ControllerMessages.Metadata pendingMetadata() {
        synchronized (lock) {
            tracker.current(serverNowMicros());
            return tracker.pending();
        }
    }

    /** The position in the current track in milliseconds, or -1 if the server reports none. */
    public long positionMs() {
        return TrackPosition.positionMs(metadata(), serverNowMicros());
    }

    /** The album image the server shows this client now (JPEG or PNG bytes), or null if there is none. */
    public byte[] artwork() {
        synchronized (lock) {
            return artwork.current(0, serverNowMicros());
        }
    }

    /** Increases whenever the image changes, so that a display decodes it again only then. */
    public long artworkVersion() {
        synchronized (lock) {
            artwork.current(0, serverNowMicros()); // a pending image whose time has come is applied first
            return artwork.version();
        }
    }

    public boolean hasClockEstimate() {
        synchronized (lock) {
            return serverClock.hasEstimate();
        }
    }

    private long serverNowMicros() {
        synchronized (lock) {
            return serverClock.serverTimeAt(clock.nowMicros());
        }
    }

    /** The interval between two bursts of {@code client/time}; the specification allows at most 10 seconds. Tests make it short. */
    void setBurstIntervalMillis(long millis) {
        bursts.setIntervalMillis(millis);
    }

    // ------------------------------------------------------------------ lifecycle

    public void start() {
        synchronized (lock) {
            if (thread != null) {
                throw new IllegalStateException("started");
            }
            thread = new Thread(this::run, "sendspin-controller");
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** Ends the session: tells the server the user asked for it and closes. Safe to call more than once. */
    public void close() {
        if (closing) {
            return;
        }
        closing = true;
        final SecureChannel c = channel;
        CommandThread.run(() -> {
            if (c != null) {
                try {
                    c.sendJson(ControllerMessages.clientGoodbye("user_request"));
                } catch (IOException ignored) {
                    // the connection is gone
                }
                c.close(WsConnection.CLOSE_NORMAL);
            }
            closeLink();
        });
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

    // ------------------------------------------------------------------ commands

    private boolean send(String command, String json) {
        SecureChannel c = channel;
        ControllerMessages.ControllerState s = controller;
        if (phase != Phase.ACTIVE || c == null || s == null || !s.supports(command) || !roles.contains("controller@v1")) {
            return false;
        }
        // accepted: the write itself never runs on the main thread (a tap is made there)
        CommandThread.run(() -> {
            try {
                c.sendJson(json);
            } catch (IOException e) {
                // the connection is gone; its thread ends the session
            }
        });
        return true;
    }

    public boolean play() {
        return send("play", ControllerMessages.commandPlain("play"));
    }

    public boolean pause() {
        return send("pause", ControllerMessages.commandPlain("pause"));
    }

    public boolean stop() {
        return send("stop", ControllerMessages.commandPlain("stop"));
    }

    public boolean next() {
        return send("next", ControllerMessages.commandPlain("next"));
    }

    public boolean previous() {
        return send("previous", ControllerMessages.commandPlain("previous"));
    }

    public boolean setVolume(int volume) {
        return send("volume", ControllerMessages.commandVolume(Math.max(0, Math.min(100, volume))));
    }

    public boolean setMuted(boolean muted) {
        return send("mute", ControllerMessages.commandMute(muted));
    }

    /** @param repeat {@code "off"}, {@code "one"} or {@code "all"} */
    public boolean setRepeat(String repeat) {
        String command = "one".equals(repeat) ? "repeat_one" : "all".equals(repeat) ? "repeat_all" : "repeat_off";
        return send(command, ControllerMessages.commandPlain(command));
    }

    public boolean setShuffle(boolean shuffle) {
        String command = shuffle ? "shuffle" : "unshuffle";
        return send(command, ControllerMessages.commandPlain(command));
    }

    /** Moves this client to the next group of the server's cycle. */
    public boolean switchGroup() {
        return send("switch", ControllerMessages.commandPlain("switch"));
    }

    /** @param positionMs clamped to the seek range the server reports */
    public boolean seek(long positionMs) {
        ControllerMessages.ControllerState s = controller;
        long max = s == null || s.seekMaxMs == null ? Long.MAX_VALUE : s.seekMaxMs;
        return send("seek", ControllerMessages.commandSeek(Math.max(0, Math.min(max, positionMs))));
    }

    public boolean seekRelative(long offsetMs) {
        return send("seek_relative", ControllerMessages.commandSeekRelative(offsetMs));
    }

    // ---- the group manager role: a command goes out only if the role is active and the latest state offers it

    private boolean sendGroup(String command, java.util.function.Supplier<String> message) {
        SecureChannel c = channel;
        GroupMessages.State state = groupState;
        if (phase == Phase.ENDED || c == null || state == null || !state.supports(command) || !roles.contains(GroupMessages.ROLE)) {
            return false;
        }
        final String json = message.get(); // built only for a command that is offered; a value the specification does not allow is refused here
        CommandThread.run(() -> {
            try {
                c.sendJson(json);
            } catch (IOException e) {
                // the connection is gone; its thread ends the session
            }
        });
        return true;
    }

    @Override
    public boolean addPlayer(String host, int port, String path, String name, String groupId) {
        return sendGroup(GroupMessages.ADD_PLAYER, () -> GroupMessages.addPlayer(host, port, path, name, groupId));
    }

    @Override
    public boolean removePlayer(String playerId) {
        return sendGroup(GroupMessages.REMOVE_PLAYER, () -> GroupMessages.removePlayer(playerId));
    }

    @Override
    public boolean movePlayer(String playerId, String groupId) {
        return sendGroup(GroupMessages.MOVE_PLAYER, () -> GroupMessages.movePlayer(playerId, groupId));
    }

    @Override
    public boolean renameGroup(String groupId, String groupName) {
        return sendGroup(GroupMessages.RENAME_GROUP, () -> GroupMessages.renameGroup(groupId, groupName));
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
            ClientHandshake.Result result = ClientHandshake.perform(link.ws(), identity, NoiseSuite.CHACHA_POLY,
                    (id, category) -> credentials == null ? null : credentials.find(id, category), random);
            channel = result.channel;
            serverId = result.serverId;
            matched = result.matched;
            setPhase(Phase.WAITING_FOR_HELLO);
            loop(result.channel);
        } catch (SocketTimeoutException e) {
            fail(EndReason.FAILED);
        } catch (WsConnection.ClosedException e) {
            if (endReason == EndReason.NONE) {
                end(closing ? EndReason.CLOSED_BY_APP : EndReason.SERVER_CLOSED);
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
            SourceUplink source = uplink;
            if (source != null) {
                source.detach();
            }
            sourceOn = false;
            closeLink();
            if (phase != Phase.ENDED) {
                end(closing ? EndReason.CLOSED_BY_APP : endReason == EndReason.NONE ? EndReason.FAILED : endReason);
            }
        }
    }

    private void loop(SecureChannel c) throws IOException, ProtocolException, NoiseException {
        long lastRx = System.nanoTime();
        boolean helloSeen = false;
        while (!closing && phase != Phase.ENDED) {
            SecureChannel.Inbound inbound;
            try {
                inbound = c.receive();
                lastRx = System.nanoTime();
            } catch (SocketTimeoutException idle) {
                bursts.serve(c, stateSent);
                if ((System.nanoTime() - lastRx) / 1_000_000L > IDLE_LIMIT_MILLIS) {
                    throw new IOException("no traffic");
                }
                continue;
            }
            bursts.serve(c, stateSent);
            if (!inbound.isJson()) {
                int id = inbound.id();
                if (id >= ArtworkStream.FIRST_TYPE && id < ArtworkStream.FIRST_TYPE + ArtworkStream.MAX_CHANNELS) {
                    long before;
                    long after;
                    synchronized (lock) {
                        before = artwork.version();
                        artwork.onMessage(id, inbound.body(), serverNowMicros()); // a malformed message ends the connection (spec)
                        after = artwork.version();
                    }
                    if (after != before) {
                        notifyChanged();
                    }
                }
                continue; // other binary data belongs to roles this client does not have; ignored as the specification asks
            }
            Envelope envelope = inbound.envelope();
            if (!helloSeen) {
                if (!"server/hello".equals(envelope.type())) {
                    throw new ProtocolException("server/hello expected");
                }
                java.util.function.Predicate<String> yielding = yieldCheck;
                if (yielding != null && yielding.test(serverId)) {
                    c.close(WsConnection.CLOSE_NORMAL); // no hello: the server keeps the connection it has with the player of this phone
                    end(EndReason.YIELDED);
                    return;
                }
                serverName = ControllerMessages.parseServerHello(envelope.payload());
                helloSeen = true;
                serverOffersSource = SourceMessages.parseSupportedCodecs(envelope.payload()).contains("pcm");
                serverTakesSource = uplink != null && serverOffersSource;
                c.sendJson(ControllerMessages.clientHello(clientName, PRODUCT_NAME, null, unpairedAccess, code.offer(), serverTakesSource, true));
                setPhase(Phase.WAITING_FOR_ACTIVATION);
                continue;
            }
            switch (envelope.type()) {
                case "server/activate":
                    handleActivate(c, ControllerMessages.parseActivate(envelope.payload()));
                    break;
                case "group/update":
                    group = ControllerMessages.parseGroupUpdate(envelope.payload());
                    notifyChanged();
                    break;
                case "server/state":
                    handleServerState(ControllerMessages.parseServerState(envelope.payload()));
                    break;
                case "stream/start": {
                    java.util.List<ControllerMessages.ArtworkChannel> channels = ControllerMessages.parseStreamStartArtwork(envelope.payload());
                    if (channels != null && roles.contains("artwork@v1")) {
                        synchronized (lock) {
                            artwork.start(channels);
                        }
                        notifyChanged();
                    }
                    break; // the player and visualizer objects are for roles this client does not have
                }
                case "stream/end": {
                    java.util.List<String> ended = ControllerMessages.parseStreamEndRoles(envelope.payload());
                    if (ended == null || ended.contains("artwork")) {
                        synchronized (lock) {
                            artwork.end();
                        }
                        notifyChanged();
                    }
                    break;
                }
                case "server/command": {
                    String command = SourceMessages.parseServerCommand(envelope.payload());
                    SourceUplink source = uplink;
                    if (command != null && source != null && sourceOn) {
                        source.onServerCommand(command);
                    }
                    break;
                }
                case "server/time":
                    bursts.handleServerTime(c, ControllerMessages.parseServerTime(envelope.payload()));
                    break;
                case "server/pair-init":
                case "server/pair-auth":
                case "server/pair-confirm":
                    code.onMessage(envelope.type(), envelope.payload());
                    break;
                case "server/pair-finalize":
                    if (code.has()) {
                        byte[] longTerm = code.finish(envelope.payload());
                        if (longTerm != null && credentials != null && serverId != null) {
                            credentials.completePairing(serverId, longTerm);
                        }
                        if (longTerm != null) {
                            java.util.Arrays.fill(longTerm, (byte) 0);
                        }
                    } else {
                        pairing.finish(c, serverId);
                    }
                    break;
                case "pair/abort":
                    code.abort(envelope.payload());
                    pairing.clear(); // the server gave the attempt up
                    break;
                case "server/unpair":
                    if (matched == SendspinPsk.Category.LONG_TERM) { // an unpaired session ignores it (spec)
                        if (credentials != null && serverId != null) {
                            credentials.unpair(serverId);
                        }
                        c.sendJson(ControllerMessages.clientGoodbye("unpaired"));
                        c.close(WsConnection.CLOSE_NORMAL);
                        end(EndReason.UNPAIRED);
                        return;
                    }
                    break;
                case "noise/handshake": {
                    // the server moves to the long-term PSK after a pairing: this client is the responder
                    if (credentials == null || serverId == null || c.isPlain()) {
                        throw new IOException("re-handshake is not supported");
                    }
                    byte[] message1 = Base64Url.decode(SendspinMessages.parseNoiseData(envelope.payload()));
                    if (message1 == null) {
                        throw new ProtocolException("bad noise data");
                    }
                    matched = ClientHandshake.rehandshake(c, identity, serverId, NoiseSuite.CHACHA_POLY, credentials, message1, random);
                    pairing.resetCount(); // a new handshake starts the count again
                    break;
                }
                default:
                    break; // unknown types are ignored
            }
        }
    }

    private void handleActivate(SecureChannel c, ControllerMessages.Activate a) throws IOException {
        List<String> effective = a.activeRoles != null ? a.activeRoles : roles;
        // the Pairing PSK flow is the one method this client offers, and only while it holds a Pairing PSK (the user asked for a token)
        boolean canPair = (credentials != null && matched == SendspinPsk.Category.PAIRING && credentials.holdsPairingPsk()
                && "pairing_psk".equals(a.pairingMethod)) || code.offers(a.pairingMethod, matched);
        ControllerMessages.Admission admission = ControllerMessages.admit(matched, unpairedAccess, a.activities, effective, canPair);
        switch (admission) {
            case PAIRING_REQUIRED:
                c.sendJson(ControllerMessages.clientGoodbye("pairing_required"));
                c.close(WsConnection.CLOSE_NORMAL);
                end(EndReason.PAIRING_REQUIRED);
                return;
            case UNAUTHORIZED:
                c.sendJson(ControllerMessages.clientGoodbye("unauthorized"));
                c.close(WsConnection.CLOSE_NORMAL);
                end(EndReason.UNAUTHORIZED);
                return;
            case METHOD_NOT_SUPPORTED:
                c.sendJson(ControllerMessages.pairAbort("method_not_supported"));
                return;
            case OK:
            default:
                break;
        }
        if (a.activities.contains("pairing")) {
            if (code.offers(a.pairingMethod, matched)) {
                code.start(c, random, pairing.nextActivation(), a.pairingMethod, a.pairingFormat);
            } else {
                pairing.start(c);
            }
            return; // a pairing activation carries no roles: the roles come with the activation after the re-handshake
        }
        roles = new ArrayList<>(effective);
        boolean wantsArtwork = roles.contains("artwork@v1");
        final SourceUplink source = uplink;
        boolean wantsSource = serverTakesSource && source != null && roles.contains(SourceMessages.ROLE);
        if (wantsSource) {
            source.attach(new SourceUplink.Wire() {
                @Override
                public void json(String message) throws IOException {
                    channel.sendJson(message);
                }

                @Override
                public void chunk(byte[] body) throws IOException {
                    channel.sendMessage(SourceMessages.CHUNK_ID, body);
                }
            });
        } else if (source != null) {
            source.detach();
        }
        sourceOn = wantsSource;
        boolean wantsGroup = roles.contains(GroupMessages.ROLE);
        if (!wantsGroup) {
            groupState = null; // the role is removed: its state is discarded (specification, server/activate)
        }
        boolean active = roles.contains("controller@v1") || roles.contains("metadata@v1") || wantsArtwork || wantsSource || wantsGroup;
        if (!wantsArtwork) {
            synchronized (lock) {
                artwork.end();
            }
        }
        if (!active) {
            stateSent = false;
            artworkStateSent = false;
            sourceStateSent = false;
            controller = null;
            synchronized (lock) {
                tracker.clear();
            }
            setPhase(Phase.WAITING_FOR_SERVER);
            return;
        }
        if (!stateSent || wantsArtwork != artworkStateSent || wantsSource != sourceStateSent) {
            // a role with a state object (artwork, source) that becomes active needs its object in a client/state before the server streams
            c.sendJson(ControllerMessages.clientState(true, wantsArtwork ? ARTWORK_FORMAT : null, ARTWORK_SIZE, ARTWORK_SIZE,
                    wantsSource ? source.signalName() : null));
            if (!stateSent) {
                bursts.reset();
            }
            stateSent = true;
            artworkStateSent = wantsArtwork;
            sourceStateSent = wantsSource;
        }
        setPhase(roles.contains("controller@v1") ? Phase.ACTIVE : Phase.WAITING_FOR_SERVER);
    }

    private void handleServerState(ControllerMessages.ServerState state) {
        if (state.group != null && roles.contains(GroupMessages.ROLE)) {
            groupState = state.group; // a bad object (null with hasGroupObject) leaves the last good state; an inactive role's object is ignored
        }
        if (state.controller != null) {
            controller = state.controller;
        }
        if (state.metadata != null) {
            synchronized (lock) {
                tracker.accept(state.metadata, serverNowMicros());
            }
        }
        notifyChanged();
    }

    // ------------------------------------------------------------------ the clock bursts

    // ------------------------------------------------------------------ state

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
