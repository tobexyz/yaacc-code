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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

/**
 * Cast 2.2 (issue 372): the messages YAACC sends. The expected payloads are the ones pychromecast sent to a receiver (captured with {@code tools/cast-rig/cast_probe.py --trace}
 * against OpenChromecast 1.3.1, 2027-01-02); pychromecast is the sender that real Chromecasts are known to accept. Compared as JSON, not as text.
 */
public class CastMessagesTest {

    private static void assertJson(String expected, CastMessage m) throws Exception {
        assertEquals(CastMessage.PAYLOAD_STRING, m.payloadType());
        JSONObject want = new JSONObject(expected);
        JSONObject got = new JSONObject(m.payloadUtf8());
        assertTrue("expected " + want + " but was " + got, same(want, got));
    }

    /** JSON equality without the order of keys; numbers by value (0 and 0.0 are the same). */
    private static boolean same(Object a, Object b) {
        if (a instanceof JSONObject && b instanceof JSONObject) {
            JSONObject x = (JSONObject) a;
            JSONObject y = (JSONObject) b;
            if (x.length() != y.length()) {
                return false;
            }
            java.util.Iterator<String> keys = x.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (!y.has(key) || !same(x.opt(key), y.opt(key))) {
                    return false;
                }
            }
            return true;
        }
        if (a instanceof org.json.JSONArray && b instanceof org.json.JSONArray) {
            org.json.JSONArray x = (org.json.JSONArray) a;
            org.json.JSONArray y = (org.json.JSONArray) b;
            if (x.length() != y.length()) {
                return false;
            }
            for (int i = 0; i < x.length(); i++) {
                if (!same(x.opt(i), y.opt(i))) {
                    return false;
                }
            }
            return true;
        }
        if (a instanceof Number && b instanceof Number) {
            return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        }
        return a.equals(b);
    }

    private static final CastApplication APP = new CastApplication("CC1AD845", "Default Media Receiver", "session-1", "transport-1", "Ready to cast", java.util.Collections.<String>emptyList());

    // ---- the connection

    @Test
    public void connectToTheReceiver() throws Exception {
        CastMessage m = CastMessages.connect("receiver-0");
        assertEquals("sender-0", m.sourceId());
        assertEquals("receiver-0", m.destinationId());
        assertEquals(CastNamespaces.CONNECTION, m.namespace());
        assertJson("{\"type\":\"CONNECT\",\"origin\":{},\"userAgent\":\"YAACC\"}", m);
    }

    @Test
    public void connectToAnApplication() throws Exception {
        CastMessage m = CastMessages.connect("transport-1");
        assertEquals("transport-1", m.destinationId());
        assertJson("{\"type\":\"CONNECT\",\"origin\":{},\"userAgent\":\"YAACC\"}", m);
    }

    @Test
    public void closeTheConnection() throws Exception {
        CastMessage m = CastMessages.close("transport-1");
        assertEquals(CastNamespaces.CONNECTION, m.namespace());
        assertJson("{\"type\":\"CLOSE\",\"origin\":{}}", m);
    }

    @Test
    public void pingAndPongHaveNoOtherFields() throws Exception {
        assertEquals(CastNamespaces.HEARTBEAT, CastMessages.ping().namespace());
        assertEquals("receiver-0", CastMessages.ping().destinationId());
        assertJson("{\"type\":\"PING\"}", CastMessages.ping());
        assertJson("{\"type\":\"PONG\"}", CastMessages.pong());
    }

    // ---- the receiver

    @Test
    public void receiverStatusIsAskedForOnTheReceiverNamespace() throws Exception {
        CastMessage m = CastMessages.getReceiverStatus(1);
        assertEquals(CastNamespaces.RECEIVER, m.namespace());
        assertEquals("receiver-0", m.destinationId());
        assertJson("{\"type\":\"GET_STATUS\",\"requestId\":1}", m);
    }

    @Test
    public void launchTheDefaultMediaReceiver() throws Exception {
        assertEquals("CC1AD845", CastNamespaces.DEFAULT_MEDIA_RECEIVER);
        assertJson("{\"type\":\"LAUNCH\",\"appId\":\"CC1AD845\",\"requestId\":3}", CastMessages.launch(CastNamespaces.DEFAULT_MEDIA_RECEIVER, 3));
    }

    @Test
    public void volumeAndMuteAreTwoMessages() throws Exception {
        assertJson("{\"type\":\"SET_VOLUME\",\"volume\":{\"level\":0.3},\"requestId\":9}", CastMessages.setVolume(0.3, 9));
        assertJson("{\"type\":\"SET_VOLUME\",\"volume\":{\"muted\":true},\"requestId\":10}", CastMessages.setMuted(true, 10));
        assertJson("{\"type\":\"SET_VOLUME\",\"volume\":{\"muted\":false},\"requestId\":11}", CastMessages.setMuted(false, 11));
    }

    @Test
    public void theVolumeIsKeptInsideZeroToOne() throws Exception {
        assertEquals(1.0, new JSONObject(CastMessages.setVolume(1.7, 1).payloadUtf8()).getJSONObject("volume").getDouble("level"), 0.0);
        assertEquals(0.0, new JSONObject(CastMessages.setVolume(-3, 1).payloadUtf8()).getJSONObject("volume").getDouble("level"), 0.0);
        assertEquals(0.0, new JSONObject(CastMessages.setVolume(Double.NaN, 1).payloadUtf8()).getJSONObject("volume").getDouble("level"), 0.0);
    }

    @Test
    public void stopTheApplicationByItsSessionId() throws Exception {
        CastMessage m = CastMessages.stopApplication("session-1", 12);
        assertEquals(CastNamespaces.RECEIVER, m.namespace());
        assertEquals("receiver-0", m.destinationId());
        assertJson("{\"type\":\"STOP\",\"sessionId\":\"session-1\",\"requestId\":12}", m);
    }

    // ---- the media

    @Test
    public void mediaCommandsGoToTheTransportOfTheApplication() throws Exception {
        CastMessage m = CastMessages.pause(APP, 1, 6);
        assertEquals(CastNamespaces.MEDIA, m.namespace());
        assertEquals("transport-1", m.destinationId());
        assertJson("{\"type\":\"PAUSE\",\"mediaSessionId\":1,\"requestId\":6,\"sessionId\":\"session-1\"}", m);
        assertJson("{\"type\":\"PLAY\",\"mediaSessionId\":1,\"requestId\":7,\"sessionId\":\"session-1\"}", CastMessages.play(APP, 1, 7));
        assertJson("{\"type\":\"STOP\",\"mediaSessionId\":1,\"requestId\":11,\"sessionId\":\"session-1\"}", CastMessages.stopMedia(APP, 1, 11));
    }

    @Test
    public void seekNamesThePositionAndLeavesThePlayStateAlone() throws Exception {
        assertJson("{\"type\":\"SEEK\",\"currentTime\":10.5,\"mediaSessionId\":1,\"requestId\":8,\"sessionId\":\"session-1\"}", CastMessages.seek(APP, 1, 10.5, 8));
    }

    @Test
    public void aPositionBelowZeroOrNotANumberIsZero() throws Exception {
        assertEquals(0.0, new JSONObject(CastMessages.seek(APP, 1, -4, 8).payloadUtf8()).getDouble("currentTime"), 0.0);
        assertEquals(0.0, new JSONObject(CastMessages.seek(APP, 1, Double.NaN, 8).payloadUtf8()).getDouble("currentTime"), 0.0);
    }

    @Test
    public void mediaStatusIsAskedForWithOrWithoutASession() throws Exception {
        assertJson("{\"type\":\"GET_STATUS\",\"requestId\":4}", CastMessages.getMediaStatus(APP, -1, 4));
        assertJson("{\"type\":\"GET_STATUS\",\"requestId\":4,\"mediaSessionId\":2}", CastMessages.getMediaStatus(APP, 2, 4));
        assertEquals("transport-1", CastMessages.getMediaStatus(APP, -1, 4).destinationId());
    }

    @Test
    public void loadAnUrlLikePychromecastDoes() throws Exception {
        CastMedia media = CastMedia.generic("http://127.0.0.1:18000/a.mp3", "audio/mpeg");
        CastMessage m = CastMessages.load(APP, media, true, 0, 5);
        assertEquals(CastNamespaces.MEDIA, m.namespace());
        assertEquals("transport-1", m.destinationId());
        assertJson("{\"type\":\"LOAD\",\"requestId\":5,\"sessionId\":\"session-1\",\"autoplay\":true,\"currentTime\":0,"
                + "\"media\":{\"contentId\":\"http://127.0.0.1:18000/a.mp3\",\"streamType\":\"BUFFERED\",\"contentType\":\"audio/mpeg\",\"metadata\":{\"metadataType\":0}}}", m);
    }

    @Test
    public void aMusicTrackCarriesTitleArtistAlbumAndCover() throws Exception {
        CastMedia media = CastMedia.music("http://phone:8080/a.flac", "audio/flac", "Song", "Artist", "Album", "http://phone:8080/cover.jpg");
        JSONObject json = new JSONObject(CastMessages.load(APP, media, true, 0, 5).payloadUtf8()).getJSONObject("media");
        JSONObject meta = json.getJSONObject("metadata");
        assertEquals(3, meta.getInt("metadataType"));
        assertEquals("Song", meta.getString("title"));
        assertEquals("Artist", meta.getString("artist"));
        assertEquals("Album", meta.getString("albumName"));
        assertEquals("http://phone:8080/cover.jpg", meta.getJSONArray("images").getJSONObject(0).getString("url"));
    }

    @Test
    public void aPictureIsAPhotoAndAVideoAMovie() throws Exception {
        assertEquals(4, new JSONObject(CastMessages.load(APP, CastMedia.picture("http://x/a.jpg", "image/jpeg", "Coast"), true, 0, 1).payloadUtf8())
                .getJSONObject("media").getJSONObject("metadata").getInt("metadataType"));
        assertEquals(1, new JSONObject(CastMessages.load(APP, CastMedia.video("http://x/a.mp4", "video/mp4", "Film"), true, 0, 1).payloadUtf8())
                .getJSONObject("media").getJSONObject("metadata").getInt("metadataType"));
    }

    @Test
    public void textWithQuotesAndUnicodeSurvivesAsJson() throws Exception {
        CastMedia media = CastMedia.music("http://x/a.mp3", "audio/mpeg", "He said \"hi\" \\ \u266a\n", "A", "B", null);
        JSONObject meta = new JSONObject(CastMessages.load(APP, media, true, 0, 1).payloadUtf8()).getJSONObject("media").getJSONObject("metadata");
        assertEquals("He said \"hi\" \\ \u266a", meta.getString("title"));     // the line break is a control character and is dropped
        assertFalse(meta.has("images"));
    }

    @Test
    public void emptyOptionalFieldsAreLeftOut() throws Exception {
        JSONObject meta = new JSONObject(CastMessages.load(APP, CastMedia.music("http://x/a.mp3", "audio/mpeg", "", null, "  ", ""), true, 0, 1).payloadUtf8())
                .getJSONObject("media").getJSONObject("metadata");
        assertFalse(meta.has("title"));
        assertFalse(meta.has("artist"));
        assertFalse(meta.has("albumName"));
        assertFalse(meta.has("images"));
    }

    @Test
    public void longMetadataIsCutSoThatTheMessageStaysSmall() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100000; i++) {
            sb.append('a');
        }
        CastMedia media = CastMedia.music("http://x/a.mp3", "audio/mpeg", sb.toString(), sb.toString(), sb.toString(), null);
        CastMessage m = CastMessages.load(APP, media, true, 0, 1);
        assertTrue(m.payloadUtf8().length() < CastMessageCodec.MAX_FRAME / 2);
    }

    @Test
    public void startAtAPositionAndPaused() throws Exception {
        JSONObject json = new JSONObject(CastMessages.load(APP, CastMedia.generic("http://x/a.mp3", "audio/mpeg"), false, 42.5, 1).payloadUtf8());
        assertFalse(json.getBoolean("autoplay"));
        assertEquals(42.5, json.getDouble("currentTime"), 0.0);
    }

    @Test
    public void everyMessageFitsIntoAFrame() throws Exception {
        CastMessageCodec.frame(CastMessages.load(APP, CastMedia.music("http://x/a.mp3", "audio/mpeg", "t", "a", "b", "http://x/c.jpg"), true, 0, 1));
        CastMessageCodec.frame(CastMessages.connect("receiver-0"));
    }
}
