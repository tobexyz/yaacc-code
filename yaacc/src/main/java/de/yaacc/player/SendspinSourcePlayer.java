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
package de.yaacc.player;

import android.content.Context;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioSink;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import de.yaacc.R;
import de.yaacc.multiroom.feed.FeedTapChain;
import de.yaacc.multiroom.feed.PcmFormat;
import de.yaacc.multiroom.feed.PcmSink;
import de.yaacc.sendspin.SendspinControllers;
import de.yaacc.sendspin.SendspinHub;
import de.yaacc.sendspin.SendspinReceiverDevice;
import de.yaacc.sendspin.client.ControllerSession;
import de.yaacc.sendspin.client.ServerControl;
import de.yaacc.sendspin.client.RealTimePacer;
import de.yaacc.sendspin.client.SourceUplink;
import de.yaacc.sendspin.hub.Endpoint;
import de.yaacc.sendspin.session.CommandThread;
import de.yaacc.upnp.UpnpClient;
import de.yaacc.util.YaaccLogger;

/**
 * The player that plays the queue of the app <b>through the Sendspin server of another phone</b> (issue #325, the source role): ExoPlayer
 * plays as always but its audio does not go to the speaker; the audio is handed to the source uplink of the session with that server,
 * which sends it when the server asks for it. The server plays it in its own group. What the phone offers is told as the signal: present
 * while ExoPlayer plays, absent otherwise (a pause or a stop ends the stream). While the server has not asked for the audio (or the line is
 * not there) the audio is dropped, at real time, so that the queue does not run away. The volume and the buttons of the card are those of
 * the server's group (the session's controller role).
 */
@UnstableApi
public class SendspinSourcePlayer extends LocalMediaSessionPlayer {

    private static final long READY_TIMEOUT_MILLIS = 10_000L;
    private static final long READY_POLL_MILLIS = 50L;

    private final String deviceId;
    private final Endpoint endpoint;
    private final SendspinHub hub;
    private final int playerId = SnapcastPlayerLogic.playerIdFrom(UUID.randomUUID().hashCode());
    private final RealTimePacer pacer = RealTimePacer.system();
    private final AtomicInteger startGeneration = new AtomicInteger();
    private volatile boolean lostNoted;

    private final PcmSink tapSink = new PcmSink() {
        @Override
        public boolean write(byte[] data, int offset, int length) {
            SourceUplink uplink = uplink();
            boolean ok = uplink == null || uplink.write(data, offset, length);
            try {
                pacer.pace(length / 4L * 1_000_000_000L / SendspinControllers.SOURCE_RATE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            if (!ok) {
                connectionLost();
            }
            return ok;
        }

        @Override
        public void discard() {
            pacer.reset();
        }
    };

    public SendspinSourcePlayer(UpnpClient upnpClient, SendspinReceiverDevice device, String name, String shortName) {
        super(upnpClient, name, shortName);
        this.deviceId = device.getReceiverId();
        this.endpoint = device.getEndpoint();
        this.hub = SendspinHub.getShared(upnpClient.getContext());
        startService();
    }

    /** The service is started at the end of the constructor: the factory of ExoPlayer reads fields that are assigned there, see {@link AbstractPlayer#startsServiceLate()}. */
    @Override
    protected boolean startsServiceLate() {
        return true;
    }

    /** The controller session of the server, or, for a server that keeps one connection per client, the connection of this phone's player. */
    private ServerControl session() {
        return hub.serverControl(endpoint);
    }

    private SourceUplink uplink() {
        ServerControl session = session();
        return session == null ? null : session.sourceUplink();
    }

    /** Tells the server whether this phone has audio to offer; a write to the network, never on the main thread. */
    private void signal(final boolean present) {
        CommandThread.run(() -> {
            SourceUplink uplink = uplink();
            if (uplink != null) {
                uplink.setSignal(present);
            }
        });
    }

    // ---- ExoPlayer with the tap

    @Override
    protected ExoPlayer createExoPlayer() {
        Context context = getContext();
        final PcmFormat target = new PcmFormat(SendspinControllers.SOURCE_RATE, 16, 2);
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(context) {
            @Override
            protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput, boolean enableAudioTrackPlaybackParams) {
                AudioProcessor[] chain = FeedTapChain.create(target, tapSink, false);
                return SnapcastPlayer.newSink(context, chain);
            }
        };
        ExoPlayer player = new ExoPlayer.Builder(context, renderers)
                .setWakeMode(C.WAKE_MODE_NETWORK) // the stream needs the CPU and the Wi-Fi while the screen is off
                .build();
        player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                signal(isPlaying);
                if (isPlaying) {
                    pacer.reset();
                }
            }
        });
        return player;
    }

    @Override
    void stopAfterFailures(String errorCodeName) {
        YaaccLogger.d(getClass().getName(), "ExoPlayer error: " + errorCodeName);
        fail(R.string.sendspin_source_lost);
    }

    // ---- transport

    @Override
    protected void startItem(final PlayableItem playableItem, final Object loadedItem, final int index) {
        whenReady(() -> startOnExoPlayer(playableItem, loadedItem, index));
    }

    @Override
    protected void doResume() {
        whenReady(this::resumeOnExoPlayer);
    }

    @Override
    protected void stopItem(PlayableItem playableItem) {
        super.stopItem(playableItem);
        startGeneration.incrementAndGet(); // a start that is still waiting is given up
        signal(false);
    }

    @Override
    public void onDestroy() {
        startGeneration.incrementAndGet();
        signal(false);
        super.onDestroy();
    }

    void startOnExoPlayer(PlayableItem playableItem, Object loadedItem, int index) {
        super.startItem(playableItem, loadedItem, index);
    }

    void resumeOnExoPlayer() {
        super.doResume();
    }

    /** Brings the session with the server up, waits until the server takes audio (the source role is active), then runs {@code then} on the main thread. */
    private void whenReady(final Runnable then) {
        ServerControl live = session();
        if (live == null || live.phase() == ControllerSession.Phase.ENDED) { // the connection of the player carries the roles of a server that has it
            hub.controllers().acquire(endpoint, true);
        }
        lostNoted = false;
        final int generation = startGeneration.incrementAndGet();
        Thread waiter = new Thread(() -> {
            try {
                long deadline = System.nanoTime() + READY_TIMEOUT_MILLIS * 1_000_000L;
                while (startGeneration.get() == generation) {
                    ServerControl current = session();
                    if (current != null && current.isSourceActive()) {
                        postToMain(then);
                        return;
                    }
                    if (current == null || current.phase() == ControllerSession.Phase.ENDED || System.nanoTime() > deadline) {
                        fail(current != null && current.serverOffersSource() ? R.string.sendspin_source_not_ready
                                : R.string.sendspin_source_not_offered);
                        return;
                    }
                    Thread.sleep(READY_POLL_MILLIS);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException unexpected) {
                YaaccLogger.d(getClass().getName(), "start failed: " + unexpected.getClass().getSimpleName());
                fail(R.string.sendspin_source_not_ready);
            }
        }, "sendspin-source-start");
        waiter.setDaemon(true);
        waiter.start();
    }

    private void connectionLost() {
        if (!lostNoted) {
            lostNoted = true;
            fail(R.string.sendspin_source_lost);
        }
    }

    /** Tells the user and stops the player. */
    void fail(final int text) {
        final Context context = getContext();
        YaaccLogger.d(getClass().getName(), "play through the server failed");
        postToMain(() -> {
            showToast(context.getString(text));
            stopWhenFree(0);
        });
    }

    // ---- identity

    @Override
    protected int getNotificationId() {
        return playerId;
    }

    @Override
    public String getDeviceId() {
        return deviceId;
    }

    // ---- the volume is the server's group (the controller role of the session)

    @Override
    public int getVolume() {
        ServerControl session = session();
        return session == null || session.controller() == null ? 0 : session.controller().volume;
    }

    @Override
    public void setVolume(int volume) {
        ServerControl session = session();
        if (session != null) {
            session.setVolume(volume);
        }
    }

    @Override
    public boolean getMute() {
        ServerControl session = session();
        return session != null && session.controller() != null && session.controller().muted;
    }

    @Override
    public void setMute(boolean mute) {
        ServerControl session = session();
        if (session != null) {
            session.setMuted(mute);
        }
    }

    @Override
    public boolean hasActionGetVolume() {
        return true;
    }

    @Override
    public boolean hasActionGetMute() {
        return true;
    }
}
