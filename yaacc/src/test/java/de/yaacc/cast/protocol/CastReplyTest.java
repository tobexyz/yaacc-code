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
package de.yaacc.cast.protocol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Cast 2.2 (issue 372): reading what a device says. The samples are what OpenChromecast 1.3.1 answered to pychromecast (captured with
 * {@code tools/cast-rig/cast_probe.py --trace}, 2027-01-02), with the values of a real device where the protocol documentation gives them.
 * A real Chromecast was not at hand: the fields this reads are the ones both give.
 */
public class CastReplyTest {

    private static CastReply reply(String namespace, String json) {
        return CastReply.parse(CastMessage.text("receiver-0", "sender-0", namespace, json));
    }

    private static final String RECEIVER_IDLE = "{\"requestId\":1,\"status\":{\"activeInput\":\"input1\",\"applications\":[],\"standBy\":\"no\","
            + "\"userEq\":{\"high_shelf\":0.0,\"low_shelf\":0.0},\"volume\":{\"controlType\":\"attenuation\",\"level\":1.0,\"muted\":false,\"stepInterval\":0.05}},"
            + "\"type\":\"RECEIVER_STATUS\"}";
    private static final String RECEIVER_WITH_APP = "{\"requestId\":3,\"status\":{\"activeInput\":\"input1\",\"applications\":[{\"appId\":\"CC1AD845\","
            + "\"displayName\":\"Default Media Receiver\",\"isIdleScreen\":false,\"namespaces\":[{\"name\":\"urn:x-cast:com.google.cast.media\"}],"
            + "\"sessionId\":\"e93235fb497d4974a29052c439855963\",\"statusText\":\"Ready to cast\",\"transportId\":\"e93235fb497d4974a29052c439855963\"}],"
            + "\"volume\":{\"controlType\":\"attenuation\",\"level\":0.30000001192092896,\"muted\":true,\"stepInterval\":0.05}},\"type\":\"RECEIVER_STATUS\"}";
    private static final String MEDIA_BUFFERING = "{\"requestId\":5,\"status\":[{\"currentItemId\":0,\"currentTime\":0.0,\"items\":[{\"itemId\":0,\"media\":"
            + "{\"contentId\":\"http://127.0.0.1:18000/a.mp3\",\"contentType\":\"audio/mpeg\",\"duration\":null,\"metadata\":{},\"streamType\":\"BUFFERED\"}}],"
            + "\"media\":{\"contentId\":\"http://127.0.0.1:18000/a.mp3\",\"contentType\":\"audio/mpeg\",\"duration\":null,\"metadata\":{},\"streamType\":\"BUFFERED\"},"
            + "\"mediaSessionId\":1,\"playbackRate\":1,\"playerState\":\"BUFFERING\",\"repeatMode\":\"REPEAT_OFF\",\"shuffle\":false,\"supportedMediaCommands\":207,"
            + "\"volume\":{\"level\":1.0,\"muted\":false}}],\"type\":\"MEDIA_STATUS\"}";
    private static final String MEDIA_IDLE_CANCELLED = "{\"requestId\":11,\"status\":[{\"idleReason\":\"CANCELLED\",\"media\":{\"contentId\":\"http://127.0.0.1:18000/a.mp3\","
            + "\"contentType\":\"audio/mpeg\",\"metadata\":{},\"streamType\":\"BUFFERED\"},\"mediaSessionId\":1,\"playerState\":\"IDLE\",\"supportedMediaCommands\":207,"
            + "\"volume\":{\"level\":0.3,\"muted\":false}}],\"type\":\"MEDIA_STATUS\"}";

    // ---- the receiver status

    @Test
    public void anIdleReceiverHasNoApplication() {
        CastReply r = reply(CastNamespaces.RECEIVER, RECEIVER_IDLE);
        assertEquals(CastReply.Type.RECEIVER_STATUS, r.type());
        assertEquals(1, r.requestId());
        assertTrue(r.receiver().applications().isEmpty());
        assertEquals(1.0, r.receiver().volumeLevel(), 0.0);
        assertEquals(false, r.receiver().muted());
    }

    @Test
    public void aRunningApplicationHasSessionAndTransport() {
        CastReply r = reply(CastNamespaces.RECEIVER, RECEIVER_WITH_APP);
        assertEquals(3, r.requestId());
        assertEquals(1, r.receiver().applications().size());
        CastApplication app = r.receiver().applications().get(0);
        assertEquals("CC1AD845", app.appId());
        assertEquals("Default Media Receiver", app.displayName());
        assertEquals("e93235fb497d4974a29052c439855963", app.sessionId());
        assertEquals("e93235fb497d4974a29052c439855963", app.transportId());
        assertEquals("Ready to cast", app.statusText());
        assertEquals(java.util.Collections.singletonList("urn:x-cast:com.google.cast.media"), app.namespaces());
        assertEquals(0.3, r.receiver().volumeLevel(), 0.001);
        assertEquals(true, r.receiver().muted());
        assertTrue(r.receiver().application("CC1AD845") == app);
        assertNull(r.receiver().application("other"));
    }

    @Test
    public void aReceiverStatusWhoseStatusIsNotAnObjectHasNoReceiver() {
        // an idle device sends a status without "applications"; a status that is not even an object is broken, and must not look like "the application is gone"
        assertNull(reply(CastNamespaces.RECEIVER, "{\"type\":\"RECEIVER_STATUS\",\"status\":\"wrong type\"}").receiver());
        assertNull(reply(CastNamespaces.RECEIVER, "{\"type\":\"RECEIVER_STATUS\"}").receiver());
        assertNotNull(reply(CastNamespaces.RECEIVER, "{\"type\":\"RECEIVER_STATUS\",\"status\":{}}").receiver());
    }

    @Test
    public void aVolumeThatIsMissingIsUnknown() {
        CastReply r = reply(CastNamespaces.RECEIVER, "{\"type\":\"RECEIVER_STATUS\",\"status\":{\"applications\":[]}}");
        assertTrue(Double.isNaN(r.receiver().volumeLevel()));
        assertNull(r.receiver().muted());
        assertEquals(-1, r.requestId());
    }

    @Test
    public void aVolumeOutsideZeroToOneIsKeptInside() {
        CastReply r = reply(CastNamespaces.RECEIVER, "{\"type\":\"RECEIVER_STATUS\",\"status\":{\"volume\":{\"level\":7.5,\"muted\":false}}}");
        assertEquals(1.0, r.receiver().volumeLevel(), 0.0);
    }

    @Test
    public void anApplicationWithoutATransportIsNotUsable() {
        CastReply r = reply(CastNamespaces.RECEIVER, "{\"type\":\"RECEIVER_STATUS\",\"status\":{\"applications\":[{\"appId\":\"X\",\"sessionId\":\"s\"}]}}");
        assertEquals(1, r.receiver().applications().size());
        assertEquals("", r.receiver().applications().get(0).transportId());
        assertTrue(!r.receiver().applications().get(0).usable());
    }

    @Test
    public void onlyTheFirstEightApplicationsAreRead() {
        StringBuilder sb = new StringBuilder("{\"type\":\"RECEIVER_STATUS\",\"status\":{\"applications\":[");
        for (int i = 0; i < 40; i++) {
            sb.append(i == 0 ? "" : ",").append("{\"appId\":\"A").append(i).append("\",\"transportId\":\"t").append(i).append("\",\"sessionId\":\"s\"}");
        }
        sb.append("]}}");
        assertEquals(8, reply(CastNamespaces.RECEIVER, sb.toString()).receiver().applications().size());
    }

    // ---- the media status

    @Test
    public void aBufferingItemKnowsItsSessionAndItsCommands() {
        CastReply r = reply(CastNamespaces.MEDIA, MEDIA_BUFFERING);
        assertEquals(CastReply.Type.MEDIA_STATUS, r.type());
        assertEquals(5, r.requestId());
        assertEquals(1, r.media().size());
        CastMediaStatus s = r.media().get(0);
        assertEquals(1, s.mediaSessionId());
        assertEquals(CastMediaStatus.PlayerState.BUFFERING, s.playerState());
        assertEquals(0.0, s.currentTime(), 0.0);
        assertTrue("duration null is unknown", Double.isNaN(s.duration()));
        assertEquals(207, s.supportedMediaCommands());
        assertEquals("http://127.0.0.1:18000/a.mp3", s.contentId());
        assertEquals("audio/mpeg", s.contentType());
        assertEquals(CastMediaStatus.IdleReason.NONE, s.idleReason());
        assertEquals(1.0, s.playbackRate(), 0.0);
    }

    @Test
    public void anIdleItemHasAReason() {
        CastMediaStatus s = reply(CastNamespaces.MEDIA, MEDIA_IDLE_CANCELLED).media().get(0);
        assertEquals(CastMediaStatus.PlayerState.IDLE, s.playerState());
        assertEquals(CastMediaStatus.IdleReason.CANCELLED, s.idleReason());
    }

    @Test
    public void everyStateAndReasonOfTheProtocolIsKnown() {
        for (String state : new String[]{"IDLE", "BUFFERING", "PLAYING", "PAUSED"}) {
            CastMediaStatus s = reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[{\"mediaSessionId\":1,\"playerState\":\"" + state + "\"}]}").media().get(0);
            assertEquals(state, s.playerState().name());
        }
        for (String reason : new String[]{"CANCELLED", "INTERRUPTED", "FINISHED", "ERROR"}) {
            CastMediaStatus s = reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[{\"mediaSessionId\":1,\"playerState\":\"IDLE\",\"idleReason\":\"" + reason + "\"}]}").media().get(0);
            assertEquals(reason, s.idleReason().name());
        }
    }

    @Test
    public void aStateThatIsNotKnownIsUnknownNotAnError() {
        CastMediaStatus s = reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[{\"mediaSessionId\":1,\"playerState\":\"LOADING\",\"idleReason\":\"SOMETHING\"}]}").media().get(0);
        assertEquals(CastMediaStatus.PlayerState.UNKNOWN, s.playerState());
        assertEquals(CastMediaStatus.IdleReason.UNKNOWN, s.idleReason());
    }

    @Test
    public void positionAndDurationAreFiniteAndNotNegative() {
        CastMediaStatus s = reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[{\"mediaSessionId\":1,\"playerState\":\"PLAYING\",\"currentTime\":-5,"
                + "\"media\":{\"contentId\":\"x\",\"duration\":-1}}]}").media().get(0);
        assertEquals(0.0, s.currentTime(), 0.0);
        assertTrue(Double.isNaN(s.duration()));
        CastMediaStatus t = reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[{\"mediaSessionId\":1,\"playerState\":\"PLAYING\",\"currentTime\":12.5,"
                + "\"media\":{\"contentId\":\"x\",\"duration\":200.25}}]}").media().get(0);
        assertEquals(12.5, t.currentTime(), 0.0);
        assertEquals(200.25, t.duration(), 0.0);
    }

    @Test
    public void aMediaStatusWithoutItemsIsEmpty() {
        assertTrue(reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"requestId\":2,\"status\":[]}").media().isEmpty());
    }

    @Test
    public void mediaSessionIdIsALong() {
        CastMediaStatus s = reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[{\"mediaSessionId\":4294967296,\"playerState\":\"PAUSED\"}]}").media().get(0);
        assertEquals(4294967296L, s.mediaSessionId());
    }

    @Test
    public void anItemWithoutASessionIdIsSkipped() {
        assertTrue(reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[{\"playerState\":\"PAUSED\"}]}").media().isEmpty());
    }

    @Test
    public void titleAndArtistAreCleaned() {
        CastMediaStatus s = reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[{\"mediaSessionId\":1,\"playerState\":\"PLAYING\","
                + "\"media\":{\"contentId\":\"x\",\"metadata\":{\"title\":\"Song\\n\\u0007name\",\"artist\":\"A\"}}}]}").media().get(0);
        assertEquals("Songname", s.title());
        assertEquals("A", s.artist());
    }

    // ---- failures

    @Test
    public void loadFailedAndItsFriends() {
        assertEquals(CastReply.Type.LOAD_FAILED, reply(CastNamespaces.MEDIA, "{\"type\":\"LOAD_FAILED\",\"requestId\":5,\"detailedErrorCode\":905}").type());
        assertEquals(905, reply(CastNamespaces.MEDIA, "{\"type\":\"LOAD_FAILED\",\"requestId\":5,\"detailedErrorCode\":905}").errorCode());
        assertEquals(CastReply.Type.LOAD_CANCELLED, reply(CastNamespaces.MEDIA, "{\"type\":\"LOAD_CANCELLED\",\"requestId\":5}").type());
        assertEquals(CastReply.Type.INVALID_PLAYER_STATE, reply(CastNamespaces.MEDIA, "{\"type\":\"INVALID_PLAYER_STATE\",\"requestId\":5}").type());
    }

    @Test
    public void invalidRequestAndLaunchErrorCarryAReason() {
        CastReply a = reply(CastNamespaces.MEDIA, "{\"type\":\"INVALID_REQUEST\",\"requestId\":8,\"reason\":\"INVALID_COMMAND\"}");
        assertEquals(CastReply.Type.INVALID_REQUEST, a.type());
        assertEquals("INVALID_COMMAND", a.reason());
        CastReply b = reply(CastNamespaces.RECEIVER, "{\"type\":\"LAUNCH_ERROR\",\"requestId\":3,\"reason\":\"NOT_FOUND\"}");
        assertEquals(CastReply.Type.LAUNCH_ERROR, b.type());
        assertEquals("NOT_FOUND", b.reason());
    }

    @Test
    public void aReasonIsCleanedAndCut() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            sb.append('x');
        }
        CastReply r = reply(CastNamespaces.MEDIA, "{\"type\":\"INVALID_REQUEST\",\"reason\":\"a\\u0000b" + sb + "\"}");
        assertTrue(r.reason().startsWith("ab"));
        assertTrue(r.reason().length() <= 200);
    }

    @Test
    public void closeAndPingAreTold() {
        assertEquals(CastReply.Type.CLOSE, reply(CastNamespaces.CONNECTION, "{\"type\":\"CLOSE\"}").type());
        assertEquals(CastReply.Type.PING, reply(CastNamespaces.HEARTBEAT, "{\"type\":\"PING\"}").type());
        assertEquals(CastReply.Type.PONG, reply(CastNamespaces.HEARTBEAT, "{\"type\":\"PONG\"}").type());
    }

    @Test
    public void aTypeThatIsNotKnownIsOtherNotAnError() {
        CastReply r = reply(CastNamespaces.MEDIA, "{\"type\":\"QUEUE_CHANGE\",\"requestId\":2}");
        assertEquals(CastReply.Type.OTHER, r.type());
        assertEquals("QUEUE_CHANGE", r.typeName());
    }

    // ---- what is not a message

    @Test
    public void textThatIsNotJsonIsNotAReply() {
        assertNull(reply(CastNamespaces.MEDIA, "not json"));
        assertNull(reply(CastNamespaces.MEDIA, ""));
        assertNull(reply(CastNamespaces.MEDIA, "[1,2]"));
        assertNull(reply(CastNamespaces.MEDIA, "{\"type\":"));
    }

    @Test
    public void aBodyWithoutATypeIsNotAReply() {
        assertNull(reply(CastNamespaces.MEDIA, "{\"requestId\":1}"));
        assertNull(reply(CastNamespaces.MEDIA, "{\"type\":5}"));
    }

    @Test
    public void aBodyNestedTooDeepIsRefusedBeforeTheParserSeesIt() {
        StringBuilder sb = new StringBuilder("{\"type\":\"X\",\"a\":");
        for (int i = 0; i < 5000; i++) {
            sb.append('[');
        }
        assertNull(reply(CastNamespaces.MEDIA, sb.toString()));
    }

    @Test
    public void thingsTheLenientParserAcceptsAreRefused() {
        assertNull(reply(CastNamespaces.MEDIA, "{'type':'MEDIA_STATUS'}"));
        assertNull(reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\"} // comment"));
    }

    @Test
    public void aBinaryMessageIsNotAReply() {
        assertNull(CastReply.parse(CastMessage.binary("receiver-0", "sender-0", CastNamespaces.DEVICEAUTH, new byte[]{1, 2})));
    }

    @Test
    public void aWrongTypeInsideAFieldIsNotACrash() {
        assertNotNull(reply(CastNamespaces.RECEIVER, "{\"type\":\"RECEIVER_STATUS\",\"status\":5}"));
        assertNotNull(reply(CastNamespaces.RECEIVER, "{\"type\":\"RECEIVER_STATUS\",\"status\":{\"applications\":5,\"volume\":\"loud\"}}"));
        assertNotNull(reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":{\"mediaSessionId\":1}}"));
        assertNotNull(reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"status\":[5,null,\"x\",{\"mediaSessionId\":\"one\"}]}"));
        assertNotNull(reply(CastNamespaces.MEDIA, "{\"type\":\"MEDIA_STATUS\",\"requestId\":\"seven\",\"status\":[{\"mediaSessionId\":1,\"currentTime\":\"now\"}]}"));
    }

    @Test
    public void onlyTheFirstFewItemsOfAMediaStatusAreRead() {
        StringBuilder sb = new StringBuilder("{\"type\":\"MEDIA_STATUS\",\"status\":[");
        for (int i = 1; i <= 40; i++) {
            sb.append(i == 1 ? "" : ",").append("{\"mediaSessionId\":").append(i).append(",\"playerState\":\"IDLE\"}");
        }
        sb.append("]}");
        assertEquals(4, reply(CastNamespaces.MEDIA, sb.toString()).media().size());
    }
}
