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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.yaacc.sendspin.hub.HubClock;
import de.yaacc.sendspin.secure.Identity;
import de.yaacc.sendspin.session.Envelope;
import de.yaacc.sendspin.session.FakePlayer;
import de.yaacc.sendspin.session.SecureChannel;
import de.yaacc.sendspin.session.SendspinMessages;
import de.yaacc.sendspin.session.ServerHandshake;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** The player session against a fake server (the server side of the real handshake over a loopback connection). */
public class PlayerSessionTest {

    private static final class Recorder implements PlayerSession.Audio {
        final List<String> events = new CopyOnWriteArrayList<>();
        final List<Long> timestamps = new CopyOnWriteArrayList<>();

        @Override
        public void start(String codec, int sampleRate, int channels, int bitDepth, byte[] codecHeader) {
            events.add("start " + codec + " " + sampleRate + "/" + channels + "/" + bitDepth + (codecHeader == null ? "" : " header" + codecHeader.length));
        }

        @Override
        public void chunk(long serverTimestampMicros, byte[] pcm) {
            events.add("chunk " + pcm.length);
            timestamps.add(serverTimestampMicros);
        }

        @Override
        public void clear(Long fromTimestamp) {
            events.add("clear " + fromTimestamp);
        }

        @Override
        public void end() {
            events.add("end");
        }
    }

    private static final class FakeControls implements PlayerSession.Controls {
        volatile int volume = 50;
        volatile boolean muted;
        volatile int delay;

        @Override
        public int volume() {
            return volume;
        }

        @Override
        public boolean muted() {
            return muted;
        }

        @Override
        public int outputDelayMs() {
            return delay;
        }

        @Override
        public void setVolume(int v) {
            volume = v;
        }

        @Override
        public void setMuted(boolean m) {
            muted = m;
        }

        @Override
        public void setOutputDelayMs(int ms) {
            delay = ms;
        }
    }

    private FakePlayer link;
    private PlayerSession session;
    private SecureChannel server;
    private final Identity serverIdentity = Identity.generate(new SecureRandom());
    private final Identity clientIdentity = Identity.generate(new SecureRandom());
    private final Recorder audio = new Recorder();
    private final FakeControls controls = new FakeControls();

    @After
    public void tearDown() throws IOException {
        if (session != null) {
            session.close();
        }
        if (link != null) {
            link.close();
        }
    }

    private void connect(boolean unpairedAccess) throws Exception {
        link = new FakePlayer().open();
        List<de.yaacc.sendspin.session.PlayerMessages.Offer> formats = Arrays.asList(new de.yaacc.sendspin.session.PlayerMessages.Offer("pcm", 48000, 2, 16),
                new de.yaacc.sendspin.session.PlayerMessages.Offer("pcm", 44100, 2, 16), new de.yaacc.sendspin.session.PlayerMessages.Offer("flac", 48000, 2, 16),
                new de.yaacc.sendspin.session.PlayerMessages.Offer("opus", 48000, 2, 16));
        session = new PlayerSession(link.hubLink(), clientIdentity, unpairedAccess, null, HubClock.SYSTEM, new SecureRandom(), "Phone", formats,
                1_000_000L, 500, 800, audio, controls, null);
        session.setBurstIntervalMillis(100);
        Future<ServerHandshake.Result> s = link.onHub(
                () -> ServerHandshake.perform(link.playerWs, serverIdentity, id -> ServerHandshake.PskChoice.sentinel(), new SecureRandom()));
        session.start();
        server = s.get(5, TimeUnit.SECONDS).channel;
        server.sendJson(SendspinMessages.serverHello("Music Assistant"));
    }

    private Envelope next() throws Exception {
        while (true) {
            while (true) {
                SecureChannel.Inbound inbound = server.receive();
                if (inbound.isJson()) {
                    Envelope e = inbound.envelope();
                    if ("client/time".equals(e.type())) {
                        long t1 = e.payload().getLong("client_transmitted");
                        server.sendJson(SendspinMessages.serverTime(t1, t1 + 5_000_000L, t1 + 5_000_020L));
                        continue;
                    }
                    return e;
                }
            }
        }
    }

    private void activatePlayer() throws Exception {
        connect(true);
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[\"playback\"],\"active_roles\":[\"player@v1\"]}}");
        assertEquals("client/state", next().type());
        awaitPhase(PlayerSession.Phase.ACTIVE);
    }

    private void awaitPhase(PlayerSession.Phase expected) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (session.phase() != expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(expected, session.phase());
    }

    private void awaitEvents(int count) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (audio.events.size() < count && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(audio.events.toString(), audio.events.size() >= count);
    }

    /** As {@link #connect(boolean)} with the display roles of task 11.5 offered. */
    private de.yaacc.sendspin.client.DisplayRoles connectWithDisplay(boolean metadata, boolean artwork, boolean color) throws Exception {
        link = new FakePlayer().open();
        List<de.yaacc.sendspin.session.PlayerMessages.Offer> formats = Arrays.asList(new de.yaacc.sendspin.session.PlayerMessages.Offer("pcm", 48000, 2, 16));
        session = new PlayerSession(link.hubLink(), clientIdentity, true, null, HubClock.SYSTEM, new SecureRandom(), "Phone", formats,
                1_000_000L, 500, 800, audio, controls, null);
        de.yaacc.sendspin.client.DisplayRoles state = new de.yaacc.sendspin.client.DisplayRoles();
        session.setDisplayRoles(de.yaacc.sendspin.client.DisplayRoles.roles(metadata, artwork, color), state);
        session.setBurstIntervalMillis(100);
        Future<ServerHandshake.Result> s = link.onHub(
                () -> ServerHandshake.perform(link.playerWs, serverIdentity, id -> ServerHandshake.PskChoice.sentinel(), new SecureRandom()));
        session.start();
        server = s.get(5, TimeUnit.SECONDS).channel;
        server.sendJson(SendspinMessages.serverHello("Music Assistant"));
        return state;
    }

    private void awaitTrue(java.util.function.BooleanSupplier condition, String what) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(what, condition.getAsBoolean());
    }

    @Test
    public void theHelloListsTheDisplayRolesThatAreOfferedAndOnlyThose() throws Exception {
        connectWithDisplay(true, false, true);
        Envelope hello = next();
        String roles = hello.payload().getJSONArray("supported_roles").toString();
        assertTrue(roles, roles.contains("player@v1") && roles.contains("metadata@v1") && roles.contains("color@v1"));
        assertFalse(roles, roles.contains("artwork@v1"));
    }

    @Test
    public void noDisplayRolesMeansTheHelloOfThePlayerAndTheController() throws Exception {
        connect(true);
        assertEquals("[\"player@v1\",\"controller@v1\"]", next().payload().getJSONArray("supported_roles").toString());
    }

    @Test
    public void metadataAndColorOfAServerStateAreKeptAndAScheduledOneWaits() throws Exception {
        de.yaacc.sendspin.client.DisplayRoles state = connectWithDisplay(true, false, true);
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[],\"active_roles\":[\"metadata@v1\",\"color@v1\"]}}");
        assertEquals("a display without the player role gets a plain state", "client/state", next().type());
        server.sendJson("{\"type\":\"server/state\",\"payload\":{\"metadata\":{\"timestamp\":1,\"title\":\"Song\",\"artist\":\"Band\"},"
                + "\"color\":{\"timestamp\":1,\"primary\":[9,8,7]}}}");
        awaitTrue(() -> state.metadata(Long.MAX_VALUE / 8) != null, "the metadata arrives");
        assertEquals("Song", state.metadata(Long.MAX_VALUE / 8).title);
        assertArrayEquals(new int[]{9, 8, 7}, state.color(Long.MAX_VALUE / 8).primary);
        // a scheduled colour (a time far ahead) is held, not shown yet
        server.sendJson("{\"type\":\"server/state\",\"payload\":{\"color\":{\"timestamp\":9000000000000,\"primary\":[1,1,1]}}}");
        Thread.sleep(200);
        assertArrayEquals(new int[]{9, 8, 7}, state.color(1_000L).primary);
        assertArrayEquals(new int[]{1, 1, 1}, state.color(9_000_000_000_001L).primary);
    }

    @Test
    public void anInactiveRoleShowsNothingEvenIfTheServerSendsItsState() throws Exception {
        de.yaacc.sendspin.client.DisplayRoles state = connectWithDisplay(true, false, true);
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[],\"active_roles\":[\"metadata@v1\"]}}");
        assertEquals("client/state", next().type());
        server.sendJson("{\"type\":\"server/state\",\"payload\":{\"color\":{\"timestamp\":1,\"primary\":[9,8,7]},"
                + "\"metadata\":{\"timestamp\":1,\"title\":\"T\"}}}");
        awaitTrue(() -> state.metadata(Long.MAX_VALUE / 8) != null, "the metadata arrives");
        assertNull("the colour role is not active", state.color(Long.MAX_VALUE / 8));
    }

    @Test
    public void theArtworkRoleAsksForAChannelInTheStateAndTheImageArrives() throws Exception {
        de.yaacc.sendspin.client.DisplayRoles state = connectWithDisplay(true, true, false);
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[],\"active_roles\":[\"metadata@v1\",\"artwork@v1\"]}}");
        Envelope st = next();
        assertEquals("client/state", st.type());
        org.json.JSONObject channel = st.payload().getJSONObject("artwork").getJSONArray("channels").getJSONObject(0);
        assertEquals("album", channel.getString("source"));
        assertEquals("jpeg", channel.getString("format"));
        assertEquals(512, channel.getInt("width"));
        server.sendJson(de.yaacc.sendspin.session.ArtworkWire.streamStart(5L, Arrays.asList(
                de.yaacc.sendspin.session.ControllerMessages.ArtworkChannel.album("jpeg", 512, 512))));
        byte[] image = {1, 2, 3, 4, 5};
        server.sendMessage(8, de.yaacc.sendspin.session.ArtworkWire.announce(image.length, 1L));
        server.sendMessage(8, de.yaacc.sendspin.session.ArtworkWire.part(image, 0, image.length));
        awaitTrue(() -> state.artwork(Long.MAX_VALUE / 8) != null, "the image arrives");
        assertArrayEquals(image, state.artwork(Long.MAX_VALUE / 8));
        server.sendJson(de.yaacc.sendspin.session.ArtworkWire.streamEnd());
        awaitTrue(() -> state.artwork(Long.MAX_VALUE / 8) == null, "the image goes when the artwork stream ends");
    }

    @Test
    public void thePlayerAndTheDisplayRolesCanBeActiveTogether() throws Exception {
        de.yaacc.sendspin.client.DisplayRoles state = connectWithDisplay(true, true, true);
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[\"playback\"],"
                + "\"active_roles\":[\"player@v1\",\"metadata@v1\",\"artwork@v1\",\"color@v1\"]}}");
        Envelope playerState = next();
        assertEquals(50, playerState.payload().getJSONObject("player").getInt("volume"));
        Envelope displayState = next();
        assertTrue("the artwork object follows in its own state", displayState.payload().has("artwork"));
        awaitPhase(PlayerSession.Phase.ACTIVE);
    }

    @Test
    public void theHelloOfThePlayerAndItsFormatsStayWhenDisplayRolesAreAdded() throws Exception {
        connectWithDisplay(true, true, true);
        Envelope hello = next();
        assertEquals(1, hello.payload().getJSONObject("player@v1_support").getJSONArray("supported_formats").length());
    }

    @Test
    public void theHelloOffersThePlayerRoleAndTheStateTellsTheVolumeAfterTheActivation() throws Exception {
        connect(true);
        Envelope hello = next();
        assertEquals("client/hello", hello.type());
        assertTrue(hello.payload().getJSONArray("supported_roles").toString().contains("player@v1"));
        assertEquals(4, hello.payload().getJSONObject("player@v1_support").getJSONArray("supported_formats").length());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[\"playback\"],\"active_roles\":[\"player@v1\"]}}");
        Envelope state = next();
        assertEquals("client/state", state.type());
        assertEquals(50, state.payload().getJSONObject("player").getInt("volume"));
        assertEquals(500, state.payload().getJSONObject("player").getInt("required_lead_time_ms"));
        awaitPhase(PlayerSession.Phase.ACTIVE);
    }

    @Test
    public void aStreamIsHandedToTheAudioInOrderAndAClearAndAnEndAreToo() throws Exception {
        activatePlayer();
        server.sendJson(SendspinMessages.streamStartPcm(1_000L, 48000, 2, 16));
        awaitEvents(1);
        assertEquals("start pcm 48000/2/16", audio.events.get(0));
        assertEquals("the codec of the running stream, to show which one a server chose", "pcm", session.streamCodec());
        server.sendMessage(4, SendspinMessages.audioChunk(7_000_000L, 500_000L, new byte[3840], 0, 3840));
        server.sendMessage(4, SendspinMessages.audioChunk(7_020_000L, 500_000L, new byte[3840], 0, 3840));
        awaitEvents(3);
        assertEquals(Arrays.asList(7_000_000L, 7_020_000L), audio.timestamps);
        server.sendJson(SendspinMessages.streamClear(2_000L, null));
        awaitEvents(4);
        assertEquals("clear null", audio.events.get(3));
        server.sendJson(SendspinMessages.streamEnd());
        awaitEvents(5);
        assertEquals("end", audio.events.get(4));
        assertFalse(session.isStreaming());
        assertNull(session.streamCodec());
    }

    @Test
    public void audioWithoutAStreamOrWithoutTheRoleIsIgnored() throws Exception {
        connect(true);
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[],\"active_roles\":[]}}");
        awaitPhase(PlayerSession.Phase.WAITING_FOR_SERVER);
        server.sendJson(SendspinMessages.streamStartPcm(1_000L, 48000, 2, 16));
        server.sendMessage(4, SendspinMessages.audioChunk(1L, 0L, new byte[3840], 0, 3840));
        Thread.sleep(200);
        assertTrue("no player role, no audio", audio.events.isEmpty());
    }

    @Test
    public void aVolumeAMuteAndAnOutputDelayCommandAreAppliedAndAnswered() throws Exception {
        activatePlayer();
        server.sendJson(SendspinMessages.commandVolume(30));
        Envelope state = next();
        assertEquals(30, state.payload().getJSONObject("player").getInt("volume"));
        assertEquals(30, controls.volume);
        server.sendJson(SendspinMessages.commandMute(true));
        assertTrue(next().payload().getJSONObject("player").getBoolean("muted"));
        server.sendJson(SendspinMessages.commandOutputDelay(120));
        assertEquals(120, next().payload().getJSONObject("player").getInt("output_delay_ms"));
        assertEquals(120, controls.delay);
    }

    @Test
    public void aFlacStreamWithItsHeaderIsHandedToTheAudioAndOneWithoutAHeaderEndsTheSession() throws Exception {
        activatePlayer();
        byte[] header = new byte[42];
        String text = java.util.Base64.getEncoder().encodeToString(header);
        server.sendJson("{\"type\":\"stream/start\",\"payload\":{\"server_transmitted\":1,\"player\":{\"codec\":\"flac\",\"sample_rate\":48000,"
                + "\"channels\":2,\"bit_depth\":16,\"codec_header\":\"" + text + "\"}}}");
        awaitEvents(1);
        assertEquals("start flac 48000/2/16 header42", audio.events.get(0));
        server.sendJson("{\"type\":\"stream/start\",\"payload\":{\"server_transmitted\":2,\"player\":{\"codec\":\"flac\",\"sample_rate\":48000,"
                + "\"channels\":2,\"bit_depth\":16}}}");
        awaitPhase(PlayerSession.Phase.ENDED);
        assertEquals(PlayerSession.EndReason.PROTOCOL_ERROR, session.endReason());
    }

    @Test
    public void anOpusStreamNeedsNoHeaderAndItsBitDepthIsIgnored() throws Exception {
        activatePlayer();
        // the specification: bit_depth is "ignored for opus", and the stream has no codec header
        server.sendJson("{\"type\":\"stream/start\",\"payload\":{\"server_transmitted\":1,\"player\":{\"codec\":\"opus\",\"sample_rate\":48000,"
                + "\"channels\":2,\"bit_depth\":24}}}");
        awaitEvents(1);
        assertTrue(audio.events.get(0), audio.events.get(0).startsWith("start opus 48000/2/"));
        assertEquals("opus", session.streamCodec());
        server.sendJson("{\"type\":\"stream/end\",\"payload\":{}}");
        server.sendJson("{\"type\":\"stream/start\",\"payload\":{\"server_transmitted\":2,\"player\":{\"codec\":\"opus\",\"sample_rate\":48000,"
                + "\"channels\":2}}}");
        awaitEvents(3);
        assertTrue(audio.events.get(2), audio.events.get(2).startsWith("start opus 48000/2/"));
    }

    @Test
    public void anOpusStreamAtARateThatWasNotOfferedEndsTheSession() throws Exception {
        activatePlayer();
        server.sendJson("{\"type\":\"stream/start\",\"payload\":{\"server_transmitted\":1,\"player\":{\"codec\":\"opus\",\"sample_rate\":24000,"
                + "\"channels\":2}}}");
        awaitPhase(PlayerSession.Phase.ENDED);
        assertEquals(PlayerSession.EndReason.PROTOCOL_ERROR, session.endReason());
    }

    @Test
    public void aRejectedActivationGetsConcurrentAttemptAndEndsTheSession() throws Exception {
        link = new FakePlayer().open();
        List<de.yaacc.sendspin.session.PlayerMessages.Offer> formats = Arrays.asList(new de.yaacc.sendspin.session.PlayerMessages.Offer("pcm", 48000, 2, 16));
        session = new PlayerSession(link.hubLink(), clientIdentity, true, null, HubClock.SYSTEM, new SecureRandom(), "Phone", formats, 1_000_000L, 500,
                800, audio, controls, null, (s, activities) -> false);
        Future<ServerHandshake.Result> s = link.onHub(
                () -> ServerHandshake.perform(link.playerWs, serverIdentity, id -> ServerHandshake.PskChoice.sentinel(), new SecureRandom()));
        session.start();
        server = s.get(5, TimeUnit.SECONDS).channel;
        server.sendJson(SendspinMessages.serverHello("Music Assistant"));
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[\"playback\"],\"active_roles\":[\"player@v1\"]}}");
        Envelope goodbye = next();
        assertEquals("client/goodbye", goodbye.type());
        assertEquals("concurrent_attempt", goodbye.payload().getString("reason"));
        awaitPhase(PlayerSession.Phase.ENDED);
        assertEquals(PlayerSession.EndReason.REJECTED, session.endReason());
    }

    @Test
    public void aConnectionThatDoesNotActivateInTimeIsDropped() throws Exception {
        link = new FakePlayer().open();
        List<de.yaacc.sendspin.session.PlayerMessages.Offer> formats = Arrays.asList(new de.yaacc.sendspin.session.PlayerMessages.Offer("pcm", 48000, 2, 16));
        session = new PlayerSession(link.hubLink(), clientIdentity, true, null, HubClock.SYSTEM, new SecureRandom(), "Phone", formats, 1_000_000L, 500,
                800, audio, controls, null);
        session.setProvisionalLimitMillis(300);
        Future<ServerHandshake.Result> s = link.onHub(
                () -> ServerHandshake.perform(link.playerWs, serverIdentity, id -> ServerHandshake.PskChoice.sentinel(), new SecureRandom()));
        session.start();
        server = s.get(5, TimeUnit.SECONDS).channel;
        server.sendJson(SendspinMessages.serverHello("Silent"));
        assertEquals("client/hello", next().type());
        awaitPhase(PlayerSession.Phase.ENDED); // no activation: the read timeout of the fake link fires and the limit is checked
        assertEquals(PlayerSession.EndReason.FAILED, session.endReason());
    }

    @Test
    public void aStreamInAFormatThatWasNotOfferedEndsTheSession() throws Exception {
        activatePlayer();
        server.sendJson(SendspinMessages.streamStartPcm(1_000L, 22050, 2, 16));
        awaitPhase(PlayerSession.Phase.ENDED);
        assertEquals(PlayerSession.EndReason.PROTOCOL_ERROR, session.endReason());
        assertTrue(audio.events.isEmpty());
    }

    @Test
    public void theClockBurstsGiveAnEstimateOfTheServersClock() throws Exception {
        activatePlayer();
        long deadline = System.nanoTime() + 15_000_000_000L;
        while (!session.hasClockEstimate() && System.nanoTime() < deadline) {
            Envelope e;
            try {
                e = server.receive().envelope();
            } catch (java.net.SocketTimeoutException idle) {
                continue; // the session starts its first burst when its own line has been idle
            }
            if ("client/time".equals(e.type())) {
                long t1 = e.payload().getLong("client_transmitted");
                server.sendJson(SendspinMessages.serverTime(t1, t1 + 5_000_000L, t1 + 5_000_020L));
            }
        }
        assertTrue(session.hasClockEstimate());
        long clientTime = 1_000_000_000L;
        long mapped = session.serverToClientMicros(clientTime + 5_000_000L);
        assertTrue("about five seconds of offset: " + (mapped - clientTime), Math.abs(mapped - clientTime) < 50_000L);
    }

    @Test
    public void aServerThatPlaysUnpairedWhileThePhoneDemandsPairingIsRefused() throws Exception {
        connect(false);
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[\"playback\"],\"active_roles\":[\"player@v1\"]}}");
        Envelope goodbye = next();
        assertEquals("client/goodbye", goodbye.type());
        assertEquals("pairing_required", goodbye.payload().getString("reason"));
        awaitPhase(PlayerSession.Phase.ENDED);
        assertEquals(PlayerSession.EndReason.PAIRING_REQUIRED, session.endReason());
    }

    @Test
    public void theEndOfTheSessionEndsTheStreamOfTheAudio() throws Exception {
        activatePlayer();
        server.sendJson(SendspinMessages.streamStartPcm(1_000L, 44100, 2, 16));
        awaitEvents(1);
        session.close();
        awaitPhase(PlayerSession.Phase.ENDED);
        awaitEvents(2);
        assertEquals("end", audio.events.get(audio.events.size() - 1));
    }

    // ------------------------------------------------------------------ the controller role on the connection of the player

    @Test(timeout = 30000)
    public void theHelloOfThePlayerListsTheControllerRoleToo() throws Exception {
        connect(true);
        Envelope hello = next();
        assertEquals("client/hello", hello.type());
        String roles = hello.payload().getJSONArray("supported_roles").toString();
        assertTrue(roles, roles.contains("player@v1"));
        assertTrue("one connection with every role: a server such as Music Assistant keeps one connection per client", roles.contains("controller@v1"));
    }

    private void activateWithController() throws Exception {
        connect(true);
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[\"playback\"],"
                + "\"active_roles\":[\"player@v1\",\"controller@v1\"]}}");
        assertEquals("client/state", next().type());
        awaitPhase(PlayerSession.Phase.ACTIVE);
        server.sendJson(SendspinMessages.groupUpdate(true, "g1", "Kitchen"));
        server.sendJson(de.yaacc.sendspin.session.ControllerServerMessages.serverState(
                new de.yaacc.sendspin.session.ControllerServerMessages.ControllerView(Arrays.asList("play", "pause", "stop", "next", "volume", "mute"),
                        40, false, "off", false, null), null));
        long deadline = System.nanoTime() + 5_000_000_000L;
        while ((session.control().controller() == null || session.control().group() == null) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
    }

    @Test(timeout = 30000)
    public void theStateOfTheServerIsKeptAndTheCommandsReachTheServer() throws Exception {
        activateWithController();
        assertEquals("Kitchen", session.control().group().groupName);
        assertTrue(session.control().group().playing);
        assertEquals(40, session.control().controller().volume);
        assertTrue(session.control().controller().supports("pause"));

        assertTrue(session.control().pause());
        Envelope command = next();
        assertEquals("client/command", command.type());
        assertEquals("pause", command.payload().getJSONObject("controller").getString("command"));
        assertTrue(session.control().setVolume(65));
        Envelope volume = next();
        assertEquals(65, volume.payload().getJSONObject("controller").getInt("volume"));
    }

    @Test(timeout = 30000)
    public void aCommandTheServerDoesNotOfferIsNotSent() throws Exception {
        activateWithController();
        assertFalse("previous is not in the list of the server", session.control().previous());
        assertFalse(session.control().setShuffle(true));
    }

    @Test(timeout = 30000)
    public void withoutTheControllerRoleThereIsNothingToControl() throws Exception {
        activatePlayer(); // the server activates the player role only
        assertNull(session.control().controller());
        assertFalse(session.control().pause());
        assertEquals(de.yaacc.sendspin.client.ControllerSession.Phase.WAITING_FOR_SERVER, session.control().phase());
    }

    // ---- the source role on the connection of the player (a server such as Music Assistant keeps one connection per client)

    private SourceUplink connectWithSource(List<String> serverCodecs) throws Exception {
        link = new FakePlayer().open();
        List<de.yaacc.sendspin.session.PlayerMessages.Offer> formats = Arrays.asList(new de.yaacc.sendspin.session.PlayerMessages.Offer("pcm", 48000, 2, 16));
        session = new PlayerSession(link.hubLink(), clientIdentity, true, null, HubClock.SYSTEM, new SecureRandom(), "Phone", formats,
                1_000_000L, 500, 800, audio, controls, null);
        SourceUplink uplink = session.enableSource(48000);
        session.setBurstIntervalMillis(100);
        Future<ServerHandshake.Result> s = link.onHub(
                () -> ServerHandshake.perform(link.playerWs, serverIdentity, id -> ServerHandshake.PskChoice.sentinel(), new SecureRandom()));
        session.start();
        server = s.get(5, TimeUnit.SECONDS).channel;
        server.sendJson(SendspinMessages.serverHello("Music Assistant", serverCodecs));
        return uplink;
    }

    @Test(timeout = 30000)
    public void theHelloListsTheSourceRoleWhenTheServerTakesAudioFromASource() throws Exception {
        connectWithSource(Arrays.asList("pcm"));
        Envelope hello = next();
        String roles = hello.payload().getJSONArray("supported_roles").toString();
        assertTrue(roles, roles.contains("player@v1") && roles.contains("controller@v1") && roles.contains("source@v1"));
        assertTrue("older servers want the support object", hello.payload().has("source@v1_support"));
        assertTrue(session.control().serverOffersSource());
        assertTrue(session.control().sourceUplink() != null);
    }

    @Test(timeout = 30000)
    public void aServerThatTakesNoSourceDoesNotGetTheRoleInTheHello() throws Exception {
        connectWithSource(Collections.<String>emptyList());
        Envelope hello = next();
        assertFalse(hello.payload().getJSONArray("supported_roles").toString().contains("source@v1"));
        assertFalse(hello.payload().has("source@v1_support"));
        assertFalse(session.control().serverOffersSource());
    }

    @Test(timeout = 30000)
    public void theServerAsksForTheAudioOfTheSourceOnTheConnectionOfThePlayer() throws Exception {
        SourceUplink uplink = connectWithSource(Arrays.asList("pcm"));
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[\"playback\"],"
                + "\"active_roles\":[\"player@v1\",\"controller@v1\",\"source@v1\"]}}");
        assertEquals("the player's state", "client/state", next().type());
        Envelope sourceState = next();
        assertEquals("client/state", sourceState.type());
        assertEquals("absent", sourceState.payload().getJSONObject("source").getString("signal"));
        awaitPhase(PlayerSession.Phase.ACTIVE);

        uplink.setSignal(true);
        assertEquals("present", next().payload().getJSONObject("source").getString("signal"));
        server.sendJson(de.yaacc.sendspin.session.SourceMessages.serverCommand(true));
        Envelope start = next();
        assertEquals("client-stream/start", start.type());
        assertEquals("pcm", start.payload().getJSONObject("source").getString("codec"));
        assertEquals(48000, start.payload().getJSONObject("source").getInt("sample_rate"));
        assertTrue(session.control().sourceUplink().isStreaming());

        assertTrue(uplink.write(new byte[48000 * 4 / 10], 0, 48000 * 4 / 10));
        SecureChannel.Inbound chunk = server.receive();
        while (chunk.isJson()) {
            chunk = server.receive();
        }
        assertEquals(de.yaacc.sendspin.session.SourceMessages.CHUNK_ID, chunk.id());

        server.sendJson(de.yaacc.sendspin.session.SourceMessages.serverCommand(false));
        awaitTrue(() -> !uplink.isStreaming(), "the stop ends the stream");
    }

    @Test(timeout = 30000)
    public void theSourceIsNotAttachedWhenTheServerDoesNotActivateIt() throws Exception {
        SourceUplink uplink = connectWithSource(Arrays.asList("pcm"));
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[\"playback\"],\"active_roles\":[\"player@v1\"]}}");
        assertEquals("client/state", next().type());
        awaitPhase(PlayerSession.Phase.ACTIVE);
        server.sendJson(de.yaacc.sendspin.session.SourceMessages.serverCommand(true));
        Thread.sleep(200);
        assertFalse("a command for a role that is not active is ignored", uplink.isStreaming());
    }

    @Test(timeout = 30000)
    public void theSourceIsDetachedWhenTheConnectionEnds() throws Exception {
        SourceUplink uplink = connectWithSource(Arrays.asList("pcm"));
        assertEquals("client/hello", next().type());
        server.sendJson("{\"type\":\"server/activate\",\"payload\":{\"activities\":[\"playback\"],"
                + "\"active_roles\":[\"player@v1\",\"source@v1\"]}}");
        assertEquals("client/state", next().type());
        assertEquals("client/state", next().type());
        uplink.setSignal(true);
        assertEquals("client/state", next().type());
        server.sendJson(de.yaacc.sendspin.session.SourceMessages.serverCommand(true));
        assertEquals("client-stream/start", next().type());
        session.close();
        awaitTrue(() -> !uplink.isStreaming(), "no audio goes to a connection that is gone");
    }
}
