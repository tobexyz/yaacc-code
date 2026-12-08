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

import java.util.List;

import de.yaacc.sendspin.session.ControllerMessages;
import de.yaacc.sendspin.session.ProtocolException;
import de.yaacc.sendspin.session.VisualizerMessages;

/**
 * What a client with the display roles shows (issue #325, task 11.5): the {@code metadata} (title, artist, album, progress; a scheduled
 * update is applied when its time has come), the {@code artwork} (the album image) and the {@code color} (colours derived from the
 * audio). The state of one server connection, locked by its own monitor: the connection thread writes it, a display reads it.
 * <p>
 * The roles a client offers are chosen by its operator (see {@link #roles}); this class holds the state of the roles that are active.
 */
public final class DisplayRoles {

    public static final String METADATA = "metadata@v1";
    public static final String ARTWORK = "artwork@v1";
    public static final String COLOR = "color@v1";
    public static final String VISUALIZER = VisualizerMessages.ROLE;

    /** What this client asks of the visualizer role: the loudness, 32 spectrum bins on the mel scale from 40 Hz to 16 kHz, the onsets, 30 sets a second. */
    public static final VisualizerMessages.Request VISUALIZER_REQUEST = new VisualizerMessages.Request(
            java.util.Arrays.asList(VisualizerMessages.LOUDNESS, VisualizerMessages.SPECTRUM, VisualizerMessages.PEAK), 30,
            new VisualizerMessages.Spectrum(32, "mel", 40, 16000));

    /** The one artwork channel this client asks for: the album image, JPEG, a square the server scales to fit and pads with black. */
    public static final String ARTWORK_FORMAT = "jpeg";
    public static final int ARTWORK_SIZE = 512;

    private final TrackPosition.Tracker metadata = new TrackPosition.Tracker();
    private final ArtworkStream artwork = new ArtworkStream();
    private final VisualizerStream visualizer = new VisualizerStream();
    private ControllerMessages.Color color;
    /** Colours that take effect later, oldest first: a server may schedule the colours of the next second or more, each for its own time. */
    private final java.util.ArrayList<ControllerMessages.Color> pendingColors = new java.util.ArrayList<>();
    private static final int MAX_PENDING_COLORS = 64;

    /** @return the display roles of the given choices, in the order the roles are listed in {@code client/hello} */
    public static List<String> roles(boolean showMetadata, boolean showArtwork, boolean showColor) {
        return roles(showMetadata, showArtwork, showColor, false);
    }

    /** As above, with the visualizer role. */
    public static List<String> roles(boolean showMetadata, boolean showArtwork, boolean showColor, boolean showVisualizer) {
        List<String> roles = new java.util.ArrayList<>(4);
        if (showMetadata) {
            roles.add(METADATA);
        }
        if (showArtwork) {
            roles.add(ARTWORK);
        }
        if (showColor) {
            roles.add(COLOR);
        }
        if (showVisualizer) {
            roles.add(VISUALIZER);
        }
        return roles;
    }

    /** A {@code server/state} arrived: its metadata and color objects, for the roles that are active. */
    public synchronized void accept(ControllerMessages.ServerState state, long serverNowMicros, boolean metadataActive, boolean colorActive) {
        if (state.metadata != null && metadataActive) {
            metadata.accept(state.metadata, serverNowMicros);
        }
        if (state.color != null && colorActive) {
            if (state.color.timestamp > serverNowMicros) {
                int at = pendingColors.size();
                while (at > 0 && pendingColors.get(at - 1).timestamp > state.color.timestamp) {
                    at--; // kept in the order of their times
                }
                pendingColors.add(at, state.color);
                while (pendingColors.size() > MAX_PENDING_COLORS) {
                    pendingColors.remove(0);
                }
            } else {
                color = state.color;
                while (!pendingColors.isEmpty() && pendingColors.get(0).timestamp <= state.color.timestamp) {
                    pendingColors.remove(0); // older than the one that is due now
                }
            }
        }
    }

    public synchronized ControllerMessages.Metadata metadata(long serverNowMicros) {
        return metadata.current(serverNowMicros);
    }

    public synchronized ControllerMessages.Metadata pendingMetadata(long serverNowMicros) {
        metadata.current(serverNowMicros);
        return metadata.pending();
    }

    /** The position in the current track in milliseconds, or -1 if the server reports none. */
    public synchronized long positionMs(long serverNowMicros) {
        return TrackPosition.positionMs(metadata.current(serverNowMicros), serverNowMicros);
    }

    /** The colours to show at this time: a scheduled update whose time has come is applied first; null if there are none. */
    public synchronized ControllerMessages.Color color(long serverNowMicros) {
        while (!pendingColors.isEmpty() && pendingColors.get(0).timestamp <= serverNowMicros) {
            color = pendingColors.remove(0); // the newest one that is due is the one shown
        }
        return color;
    }

    public synchronized void startArtwork(List<ControllerMessages.ArtworkChannel> channels) {
        artwork.start(channels);
    }

    public synchronized void endArtwork() {
        artwork.end();
    }

    /** @return true if the image changed; a malformed message is a protocol error (the specification: the connection ends) */
    public synchronized boolean onArtworkMessage(int id, byte[] body, long serverNowMicros) throws ProtocolException {
        long before = artwork.version();
        artwork.onMessage(id, body, serverNowMicros);
        return artwork.version() != before;
    }

    /** The album image now (JPEG or PNG bytes), or null. */
    public synchronized byte[] artwork(long serverNowMicros) {
        return artwork.current(0, serverNowMicros);
    }

    /** Increases whenever the image changes, so that a display decodes it again only then. */
    public synchronized long artworkVersion(long serverNowMicros) {
        artwork.current(0, serverNowMicros);
        return artwork.version();
    }

    /** A {@code stream/start} with a {@code visualizer} object: the visualizer is active with this configuration. */
    public synchronized void startVisualizer(VisualizerMessages.StreamConfig config) {
        visualizer.start(config);
    }

    /** A {@code stream/end} for the visualizer, or the end of its activity: nothing is shown. */
    public synchronized void endVisualizer() {
        visualizer.end();
    }

    /** A {@code stream/clear} for the visualizer: the frames from this time on (null: all) are dropped. */
    public synchronized void clearVisualizer(Long fromTimestamp) {
        visualizer.clear(fromTimestamp);
    }

    /** A binary message of the visualizer (types 16 to 20); a message that is too short is a protocol error (the connection ends). */
    public synchronized void onVisualizerMessage(int id, byte[] body, long serverNowMicros) throws ProtocolException {
        visualizer.receive(id, body, serverNowMicros);
    }

    public synchronized boolean visualizerActive() {
        return visualizer.isActive();
    }

    /**
     * What the visualizer shows at this time: the frames that are due are taken over first.
     *
     * @return null while the visualizer is not streaming
     */
    public synchronized VisualizerView visualizer(long serverNowMicros) {
        if (!visualizer.isActive()) {
            return null;
        }
        visualizer.advance(serverNowMicros);
        return new VisualizerView(visualizer.loudness(), visualizer.spectrum(), visualizer.peakLevel(serverNowMicros));
    }

    /** What the visualizer shows: the loudness (0 to 65535, -1 none), the spectrum bins (null none), the flash of a peak (0 to 1). */
    public static final class VisualizerView {
        public final int loudness;
        public final int[] spectrum;
        public final float peak;

        /** A value of a frame (0 at -60 dB or below to 65535 at 0 dB) as the share of a bar: 0 to 1; a value that is not one is 0. */
        public static float level(int value) {
            return value <= 0 ? 0f : value >= 65535 ? 1f : value / 65535f;
        }

        VisualizerView(int loudness, int[] spectrum, float peak) {
            this.loudness = loudness;
            this.spectrum = spectrum;
            this.peak = peak;
        }
    }

    /** Forgets what a role showed when the server takes that role away; the visualizer is kept. */
    public synchronized void clear(boolean keepMetadata, boolean keepArtwork, boolean keepColor) {
        clear(keepMetadata, keepArtwork, keepColor, true);
    }

    /** Forgets what a role showed when the server takes that role away. */
    public synchronized void clear(boolean keepMetadata, boolean keepArtwork, boolean keepColor, boolean keepVisualizer) {
        if (!keepVisualizer) {
            visualizer.end();
        }
        if (!keepMetadata) {
            metadata.clear();
        }
        if (!keepArtwork) {
            artwork.end();
        }
        if (!keepColor) {
            color = null;
            pendingColors.clear();
        }
    }
}
