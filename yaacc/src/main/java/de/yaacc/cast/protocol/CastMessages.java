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

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The messages YAACC sends to a Cast device (issue 372), as {@link CastMessage}s ready for the connection. The shapes are the ones pychromecast sends (it is known to
 * work with real devices; the payloads of a captured conversation are in the tests). Every text that comes from the user's library (title, artist, album) is cleaned and
 * cut, so that a message stays far below the frame limit. Request ids are given by the caller ({@code CastSession}); a device answers a request with the same id.
 */
public final class CastMessages {
    private static final String USER_AGENT = "YAACC";

    private CastMessages() {
    }

    private static CastMessage to(String destination, String namespace, JSONObject json) {
        return CastMessage.text(CastNamespaces.SENDER_ID, destination, namespace, json.toString());
    }

    private static JSONObject object(String type) {
        try {
            return new JSONObject().put("type", type);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONObject request(String type, long requestId) {
        try {
            return object(type).put("requestId", requestId);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- connection and heartbeat

    /** Opens a virtual connection to the receiver ({@code receiver-0}) or to an application (its transport id). */
    public static CastMessage connect(String destination) {
        try {
            return to(destination, CastNamespaces.CONNECTION, object("CONNECT").put("origin", new JSONObject()).put("userAgent", USER_AGENT));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    public static CastMessage close(String destination) {
        try {
            return to(destination, CastNamespaces.CONNECTION, object("CLOSE").put("origin", new JSONObject()));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    public static CastMessage ping() {
        return to(CastNamespaces.RECEIVER_ID, CastNamespaces.HEARTBEAT, object("PING"));
    }

    public static CastMessage pong() {
        return to(CastNamespaces.RECEIVER_ID, CastNamespaces.HEARTBEAT, object("PONG"));
    }

    // ---- the receiver (the device)

    public static CastMessage getReceiverStatus(long requestId) {
        return to(CastNamespaces.RECEIVER_ID, CastNamespaces.RECEIVER, request("GET_STATUS", requestId));
    }

    public static CastMessage launch(String appId, long requestId) {
        try {
            return to(CastNamespaces.RECEIVER_ID, CastNamespaces.RECEIVER, request("LAUNCH", requestId).put("appId", appId));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Ends the application with this session id. */
    public static CastMessage stopApplication(String sessionId, long requestId) {
        try {
            return to(CastNamespaces.RECEIVER_ID, CastNamespaces.RECEIVER, request("STOP", requestId).put("sessionId", sessionId));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The volume of the device, 0.0 to 1.0 (anything else is kept inside; not a number is 0). */
    public static CastMessage setVolume(double level, long requestId) {
        try {
            return to(CastNamespaces.RECEIVER_ID, CastNamespaces.RECEIVER,
                    request("SET_VOLUME", requestId).put("volume", new JSONObject().put("level", CastText.clamp(level, 0.0, 1.0))));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    public static CastMessage setMuted(boolean muted, long requestId) {
        try {
            return to(CastNamespaces.RECEIVER_ID, CastNamespaces.RECEIVER, request("SET_VOLUME", requestId).put("volume", new JSONObject().put("muted", muted)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- the media application

    /** The status of the media session; mediaSessionId below 0 asks for all. */
    public static CastMessage getMediaStatus(CastApplication app, long mediaSessionId, long requestId) {
        try {
            JSONObject json = request("GET_STATUS", requestId);
            if (mediaSessionId >= 0) {
                json.put("mediaSessionId", mediaSessionId);
            }
            return to(app.transportId(), CastNamespaces.MEDIA, json);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    public static CastMessage load(CastApplication app, CastMedia media, boolean autoplay, double startSeconds, long requestId) {
        try {
            JSONObject metadata = new JSONObject().put("metadataType", media.metadataType());
            putText(metadata, "title", media.title());
            putText(metadata, "artist", media.artist());
            putText(metadata, "albumName", media.album());
            if (media.imageUrl() != null && !media.imageUrl().trim().isEmpty()) {
                metadata.put("images", new JSONArray().put(new JSONObject().put("url", media.imageUrl().trim())));
            }
            JSONObject json = request("LOAD", requestId)
                    .put("sessionId", app.sessionId())
                    .put("autoplay", autoplay)
                    .put("currentTime", CastText.clamp(startSeconds, 0.0, 1.0e9))
                    .put("media", new JSONObject()
                            .put("contentId", media.url())
                            .put("streamType", "BUFFERED")
                            .put("contentType", media.contentType())
                            .put("metadata", metadata));
            return to(app.transportId(), CastNamespaces.MEDIA, json);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void putText(JSONObject metadata, String key, String value) throws JSONException {
        String clean = CastText.clean(value, CastText.MAX_METADATA);
        if (clean != null && !clean.isEmpty()) {
            metadata.put(key, clean);
        }
    }

    public static CastMessage play(CastApplication app, long mediaSessionId, long requestId) {
        return mediaCommand("PLAY", app, mediaSessionId, requestId);
    }

    public static CastMessage pause(CastApplication app, long mediaSessionId, long requestId) {
        return mediaCommand("PAUSE", app, mediaSessionId, requestId);
    }

    /** Stops the playing item (the application stays). */
    public static CastMessage stopMedia(CastApplication app, long mediaSessionId, long requestId) {
        return mediaCommand("STOP", app, mediaSessionId, requestId);
    }

    /** Jumps to a position; whether it plays or stays paused is not touched. */
    public static CastMessage seek(CastApplication app, long mediaSessionId, double positionSeconds, long requestId) {
        try {
            return to(app.transportId(), CastNamespaces.MEDIA, mediaCommandJson("SEEK", app, mediaSessionId, requestId).put("currentTime", CastText.clamp(positionSeconds, 0.0, 1.0e9)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static CastMessage mediaCommand(String type, CastApplication app, long mediaSessionId, long requestId) {
        return to(app.transportId(), CastNamespaces.MEDIA, mediaCommandJson(type, app, mediaSessionId, requestId));
    }

    private static JSONObject mediaCommandJson(String type, CastApplication app, long mediaSessionId, long requestId) {
        try {
            return request(type, requestId).put("mediaSessionId", mediaSessionId).put("sessionId", app.sessionId());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
