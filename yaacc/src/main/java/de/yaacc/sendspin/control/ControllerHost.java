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
package de.yaacc.sendspin.control;

import de.yaacc.util.YaaccLogger;
import de.yaacc.sendspin.hub.HubClock;
import de.yaacc.sendspin.session.CommandThread;
import de.yaacc.sendspin.session.ControllerServerMessages;
import de.yaacc.sendspin.session.ProtocolException;
import de.yaacc.sendspin.session.SecureChannel;
import de.yaacc.sendspin.session.SendspinMessages;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/**
 * The controller role of the server on the wire (issue #325, K15, spec {@code controller-server.md}): the sessions of the controllers
 * that are connected, the state they are told when the app's playback changes and the commands they send. What a controller sees and
 * what its commands do is {@link ControllerLogic}; the handshake, the pairing and the activation are the connection's
 * ({@code HubConnection}). A change that the app does not announce is found by a poll every two seconds, but only while a controller is
 * connected.
 */
public final class ControllerHost implements AutoCloseable {

    private static final long POLL_MILLIS = 2000L;

    private final ControllerLogic logic;
    private final HubClock clock;
    private final BooleanSupplier unpairedAllowed;
    private final int maxSessions;
    /** How often the colours are looked at; the full state of every session is looked at every {@link #POLL_MILLIS}. */
    private static final long COLOR_TICK_MILLIS = 100L;
    /** A change of the colours below this (in every channel) is not told. */
    private static final int COLOR_TOLERANCE = 3;
    private static final long COLOR_REPEAT_MILLIS = 1000L;

    private static ControllerServerMessages.ColorView colorView(ColorAnalyzer.Frame f) {
        return f == null ? null : new ControllerServerMessages.ColorView(f.timestampMicros, f.backgroundDark, f.backgroundLight, f.primary,
                f.accent, f.onDark, f.onLight);
    }

    private final ArtworkEncoder encoder;
    private final List<Session> sessions = new CopyOnWriteArrayList<>();
    private Thread poller;
    private volatile boolean closed;

    /**
     * @param unpairedAllowed the setting that lets a device that is not paired use the phone (read at each connection)
     * @param maxSessions     how many controllers at most are served at once
     */
    public ControllerHost(ControllerLogic logic, HubClock clock, BooleanSupplier unpairedAllowed, int maxSessions) {
        this(logic, clock, unpairedAllowed, maxSessions, null);
    }

    /** @param encoder makes the images of the artwork role; null: the role is not offered */
    public ControllerHost(ControllerLogic logic, HubClock clock, BooleanSupplier unpairedAllowed, int maxSessions, ArtworkEncoder encoder) {
        this.encoder = encoder;
        this.logic = logic;
        this.clock = clock;
        this.unpairedAllowed = unpairedAllowed;
        this.maxSessions = maxSessions;
    }

    /** Whether a controller that is not paired may be served. */
    public boolean unpairedAllowed() {
        return unpairedAllowed.getAsBoolean();
    }

    /** @return the session of a controller with these roles, or null if there is no room or the host is closed */
    public synchronized Session open(SecureChannel channel, SendspinMessages.ClientHello hello) {
        if (closed || sessions.size() >= maxSessions) {
            return null;
        }
        Session session = new Session(channel, hello.supportsController(), hello.supportsMetadata(), hello.supportsColor(),
                hello.supportsArtwork() && encoder != null ? new ArtworkFeed(channel, encoder, clock) : null, null);
        return added(session);
    }

    /**
     * The display roles of a client that is a player too (metadata, artwork and colour, as far as it lists them): what its own group
     * plays, told on the connection that the hub has with it. The player role and the group of the player are the connection's: this
     * session sends no {@code group/update} and offers no commands.
     *
     * @param groupId the protocol id of the group of the player now (it changes when the player is linked or unlinked)
     * @return the session, or null if there is no room, the host is closed or the client lists none of the roles
     */
    public synchronized Session openDisplay(SecureChannel channel, SendspinMessages.ClientHello hello, java.util.function.Supplier<String> groupId) {
        if (closed || sessions.size() >= maxSessions || !hello.supportsDisplay()) {
            return null;
        }
        ArtworkFeed feed = hello.supportsArtwork() && encoder != null ? new ArtworkFeed(channel, encoder, clock) : null;
        if (!hello.supportsMetadata() && !hello.supportsColor() && feed == null) {
            return null;
        }
        return added(new Session(channel, false, hello.supportsMetadata(), hello.supportsColor(), feed, groupId));
    }

    private Session added(Session session) {
        sessions.add(session);
        if (poller == null) {
            poller = new Thread(this::poll, "sendspin-controller-poll");
            poller.setDaemon(true);
            poller.start();
        }
        return session;
    }

    /** True while a session with the colour role is open: the hub analyses the audio for the colours only then. */
    public boolean hasColorSessions() {
        for (Session s : sessions) {
            if (s.colorRole) {
                return true;
            }
        }
        return false;
    }

    /** The app's playback changed: every controller is told what differs. Safe to call from any thread (not blocking the caller). */
    public void refreshAll() {
        if (sessions.isEmpty()) {
            return;
        }
        CommandThread.run(() -> {
            for (Session s : sessions) {
                s.refresh();
            }
        });
    }

    private void poll() {
        try {
            long sinceFull = 0;
            while (!closed) {
                Thread.sleep(COLOR_TICK_MILLIS);
                sinceFull += COLOR_TICK_MILLIS;
                synchronized (this) {
                    if (sessions.isEmpty()) {
                        poller = null;
                        return;
                    }
                }
                boolean full = sinceFull >= POLL_MILLIS;
                if (full) {
                    sinceFull = 0;
                }
                for (Session s : sessions) {
                    if (full) {
                        s.refresh();
                    } else if (s.colorRole) {
                        s.refreshColor(); // the colours follow the music: they are looked at several times a second
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        sessions.clear();
        if (poller != null) {
            poller.interrupt();
            poller = null;
        }
    }

    /** One controller: its roles, the group it is on and what it was last told. */
    public final class Session {
        private final SecureChannel channel;
        private final boolean controllerRole;
        private final boolean metadataRole;
        private final boolean colorRole;
        /** A session of a player's display roles: no group/update (the connection sends it) and no controller state. */
        private final boolean displayOnly;
        private ColorAnalyzer.Frame toldColor;
        private long toldColorAtMillis;
        private final ControllerLogic.Attachment attachment = new ControllerLogic.Attachment();
        private ControllerLogic.View toldGroup;
        private ControllerLogic.View toldController;
        private ControllerLogic.View toldMetadata;
        private final ArtworkFeed artwork;
        private boolean open = true;

        Session(SecureChannel channel, boolean controllerRole, boolean metadataRole, boolean colorRole, ArtworkFeed artwork,
                java.util.function.Supplier<String> pinnedGroup) {
            this.channel = channel;
            this.controllerRole = controllerRole;
            this.metadataRole = metadataRole;
            this.colorRole = colorRole;
            this.artwork = artwork;
            this.displayOnly = pinnedGroup != null;
            if (pinnedGroup != null) {
                attachment.pinTo(pinnedGroup);
            }
        }

        /** The roles to activate: those of controller, metadata, artwork and colour that the client listed (and the app serves). */
        public List<String> activeRoles() {
            List<String> roles = new ArrayList<>();
            if (controllerRole) {
                roles.add("controller@v1");
            }
            if (metadataRole) {
                roles.add("metadata@v1");
            }
            if (artwork != null) {
                roles.add("artwork@v1");
            }
            if (colorRole) {
                roles.add("color@v1");
            }
            return roles;
        }

        /** After the activation: the group and the full state of each active role (the protocol asks for it promptly). */
        public synchronized void start() throws IOException {
            ControllerLogic.View view = logic.view(attachment, clock.nowMicros());
            if (!displayOnly) {
                channel.sendJson(SendspinMessages.groupUpdate(view.playing, view.groupId, view.groupName));
            }
            ColorAnalyzer.Frame color = colorRole ? view.color : null;
            channel.sendJson(ControllerServerMessages.serverState(controllerRole ? view.controller : null, metadataRole ? view.metadata : null,
                    colorView(color)));
            if (color != null) {
                toldColor = color;
                toldColorAtMillis = System.nanoTime() / 1_000_000L;
            }
            toldGroup = view;
            toldController = view;
            toldMetadata = view;
            if (artwork != null) {
                artwork.imageUrl(view.metadata.artworkUrl());
            }
        }

        /** A {@code client/state} of the controller: the artwork channels it wants (null: it declared none) and whether it is available. */
        public void clientState(java.util.List<de.yaacc.sendspin.session.ControllerMessages.ArtworkChannel> channels, boolean available) {
            if (artwork != null && channels != null) {
                artwork.configure(channels, available);
            }
        }

        /** A {@code client/command}: carried out off the connection's thread; a malformed one is ignored, not fatal. */
        public void command(final JSONObject payload) {
            if (!controllerRole) {
                return; // the controller role is not active: the protocol says such a command is not valid, it is ignored
            }
            CommandThread.run(() -> {
                try {
                    ControllerServerMessages.Command command = ControllerServerMessages.parseCommand(payload);
                    ControllerLogic.Outcome outcome;
                    synchronized (Session.this) {
                        outcome = logic.handle(attachment, command);
                    }
                    if (outcome == ControllerLogic.Outcome.FAILED) {
                        YaaccLogger.d(getClass().getName(), "a controller command failed");
                    }
                    refresh();
                } catch (ProtocolException ignored) {
                    // a malformed command changes nothing
                }
            });
        }

        /** Tells the controller what changed since it was told last. */
        public synchronized void refresh() {
            if (!open) {
                return;
            }
            try {
                ControllerLogic.View view = logic.view(attachment, clock.nowMicros());
                if (artwork != null) {
                    artwork.imageUrl(view.metadata.artworkUrl());
                }
                if (!displayOnly && view.groupChangedSince(toldGroup)) {
                    channel.sendJson(SendspinMessages.groupUpdate(view.playing, view.groupId, view.groupName));
                    toldGroup = view;
                }
                boolean controller = controllerRole && view.controllerChangedSince(toldController);
                boolean metadata = metadataRole && view.metadataChangedSince(toldMetadata);
                ColorAnalyzer.Frame color = colorRole && colorDue(view.color) ? view.color : null;
                if (controller || metadata || color != null) {
                    channel.sendJson(ControllerServerMessages.serverState(controller ? view.controller : null, metadata ? view.metadata : null,
                            colorView(color)));
                    if (color != null) {
                        toldColor = color;
                        toldColorAtMillis = System.nanoTime() / 1_000_000L;
                    }
                    if (controller) {
                        toldController = view;
                    }
                    if (metadata) {
                        toldMetadata = view;
                    }
                }
            } catch (IOException e) {
                open = false; // the connection's own loop ends the session
            }
        }

        /**
         * Tells the colours of the music if they changed enough since they were told (a new frame comes every 150 ms; a change of
         * three steps of 255 is not seen, and a frame at least a second old is told again so that a late client has them).
         */
        public synchronized void refreshColor() {
            if (!open || !colorRole) {
                return;
            }
            try {
                ColorAnalyzer.Frame color = logic.colorOf(attachment);
                if (color != null && colorDue(color)) {
                    channel.sendJson(ControllerServerMessages.serverState(null, null, colorView(color)));
                    toldColor = color;
                    toldColorAtMillis = System.nanoTime() / 1_000_000L;
                }
            } catch (IOException e) {
                open = false; // the connection's own loop ends the session
            }
        }

        private boolean colorDue(ColorAnalyzer.Frame color) {
            if (color == null) {
                return false;
            }
            if (toldColor == null || color.timestampMicros == toldColor.timestampMicros) {
                return toldColor == null;
            }
            return color.differsFrom(toldColor, COLOR_TOLERANCE)
                    || System.nanoTime() / 1_000_000L - toldColorAtMillis >= COLOR_REPEAT_MILLIS;
        }

        public synchronized void close() {
            open = false;
            if (artwork != null) {
                artwork.close();
            }
            sessions.remove(this);
        }
    }
}
