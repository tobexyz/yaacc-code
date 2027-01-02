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
package de.yaacc.cast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import de.yaacc.cast.protocol.CastMessage;
import de.yaacc.cast.protocol.CastNamespaces;

/**
 * A Default Media Receiver as far as a sender sees it (issue 372), for {@link FakeCastReceiver}: it answers {@code GET_STATUS}, {@code LAUNCH}, receiver {@code STOP} and
 * {@code SET_VOLUME} on the receiver channel and {@code GET_STATUS}, {@code LOAD}, {@code PLAY}, {@code PAUSE}, {@code SEEK} and {@code STOP} on the media channel, in the
 * shapes of the conversation that was captured between pychromecast and OpenChromecast. The test can make it refuse, stay silent, or do things by itself (finish the
 * item, start another one as if another sender did, drop the application).
 */
public final class FakeCastDevice implements FakeCastReceiver.Handler {
    public static final String SESSION = "sess-1";
    public static final String TRANSPORT = "transport-1";

    /** What it did not like: the type of the answer to a LOAD (for example {@code LOAD_FAILED}); null for a normal load. */
    public volatile String loadAnswer;
    /** The reason text that comes with an error answer. */
    public volatile String errorReason = "the device said no";
    /** The answer to a LAUNCH: null for a normal one, else an error type ({@code LAUNCH_ERROR}). */
    public volatile String launchAnswer;
    public volatile boolean silentLaunch;
    public volatile boolean silentLoad;
    public volatile boolean silentMediaCommands;
    public volatile double duration = 120.0;
    public volatile boolean appRunning;

    private volatile double volume = 0.5;
    private volatile boolean muted;
    private volatile long mediaSessionId;
    private volatile String state = "IDLE";           // IDLE, BUFFERING, PLAYING, PAUSED
    private volatile String idleReason;
    private volatile String url = "";
    private volatile double position;
    /** The destinations of the CONNECT messages, in order. */
    public final List<String> connectedTo = new CopyOnWriteArrayList<>();
    private volatile FakeCastReceiver device;

    public long mediaSessionId() {
        return mediaSessionId;
    }

    public String playerState() {
        return state;
    }

    public double position() {
        return position;
    }

    public double volume() {
        return volume;
    }

    @Override
    public void onMessage(CastMessage message, FakeCastReceiver receiver) throws Exception {
        device = receiver;
        String json = message.payloadUtf8();
        if (json == null || !json.startsWith("{")) {
            return;
        }
        JSONObject o;
        try {
            o = new JSONObject(json);
        } catch (Exception e) {
            return;
        }
        String type = o.optString("type");
        long id = o.optLong("requestId", -1);
        String ns = message.namespace();
        if (CastNamespaces.CONNECTION.equals(ns)) {
            if ("CONNECT".equals(type)) {
                connectedTo.add(message.destinationId());
            }
        } else if (CastNamespaces.RECEIVER.equals(ns)) {
            receiverCommand(type, o, id);
        } else if (CastNamespaces.MEDIA.equals(ns)) {
            mediaCommand(type, o, id);
        }
    }

    private void receiverCommand(String type, JSONObject o, long id) throws Exception {
        switch (type) {
            case "GET_STATUS":
                sendReceiverStatus(id);
                break;
            case "LAUNCH":
                if (silentLaunch) {
                    return;
                }
                if (launchAnswer != null) {
                    sendError(CastNamespaces.RECEIVER_ID, CastNamespaces.RECEIVER, launchAnswer, id);
                    return;
                }
                appRunning = true;
                sendReceiverStatus(id);
                break;
            case "STOP":
                appRunning = false;
                state = "IDLE";
                sendReceiverStatus(id);
                break;
            case "SET_VOLUME":
                JSONObject v = o.optJSONObject("volume");
                if (v != null) {
                    if (v.has("level")) {
                        volume = v.optDouble("level");
                    }
                    if (v.has("muted")) {
                        muted = v.optBoolean("muted");
                    }
                }
                sendReceiverStatus(id);
                break;
            default:
                break;
        }
    }

    private void mediaCommand(String type, JSONObject o, long id) throws Exception {
        if (!appRunning || silentMediaCommands) {
            return;
        }
        switch (type) {
            case "GET_STATUS":
                sendMediaStatus(id);
                break;
            case "LOAD":
                if (silentLoad) {
                    return;
                }
                if (loadAnswer != null) {
                    sendError(TRANSPORT, CastNamespaces.MEDIA, loadAnswer, id);
                    return;
                }
                if (mediaSessionId > 0 && !"IDLE".equals(state)) {
                    idleReason = "INTERRUPTED";
                    state = "IDLE";
                    sendMediaStatus(-1);
                }
                mediaSessionId++;
                idleReason = null;
                url = o.optJSONObject("media").optString("contentId");
                position = o.optDouble("currentTime", 0);
                state = o.optBoolean("autoplay", true) ? "BUFFERING" : "PAUSED";
                sendMediaStatus(id);
                if ("BUFFERING".equals(state)) {
                    state = "PLAYING";
                    sendMediaStatus(-1);
                }
                break;
            case "PLAY":
            case "PAUSE":
            case "SEEK":
            case "STOP":
                if (o.optLong("mediaSessionId", -2) != mediaSessionId) {
                    sendError(TRANSPORT, CastNamespaces.MEDIA, "INVALID_REQUEST", id);
                    return;
                }
                if ("PLAY".equals(type)) {
                    state = "PLAYING";
                } else if ("PAUSE".equals(type)) {
                    state = "PAUSED";
                } else if ("SEEK".equals(type)) {
                    position = o.optDouble("currentTime", 0);
                } else {
                    state = "IDLE";
                    idleReason = "CANCELLED";
                }
                sendMediaStatus(id);
                break;
            default:
                break;
        }
    }

    // ---- things the test makes the device do by itself

    /** The item played to its end. */
    public void finishItem() throws Exception {
        state = "IDLE";
        idleReason = "FINISHED";
        position = duration;
        sendMediaStatus(-1);
    }

    /** Another sender starts an item. */
    public void externalLoad(String otherUrl) throws Exception {
        appRunning = true;
        mediaSessionId++;
        url = otherUrl;
        idleReason = null;
        state = "PLAYING";
        position = 5;
        sendMediaStatus(-1);
    }

    /** Somebody stopped the application (another sender, or the user with the remote). */
    public void dropApp() throws Exception {
        appRunning = false;
        state = "IDLE";
        sendReceiverStatus(-1);
    }

    /** Says a message of any kind as the device (unknown types, garbage). */
    public void say(String namespace, String from, String json) throws Exception {
        device.send(CastMessage.text(from, CastNamespaces.SENDER_ID, namespace, json));
    }

    // ---- answers

    private void sendReceiverStatus(long id) throws Exception {
        JSONObject status = new JSONObject();
        JSONArray apps = new JSONArray();
        if (appRunning) {
            apps.put(new JSONObject().put("appId", CastNamespaces.DEFAULT_MEDIA_RECEIVER).put("displayName", "Default Media Receiver").put("isIdleScreen", false)
                    .put("namespaces", new JSONArray().put(new JSONObject().put("name", CastNamespaces.MEDIA))).put("sessionId", SESSION).put("statusText", "Ready To Cast")
                    .put("transportId", TRANSPORT));
        }
        status.put("applications", apps);
        status.put("volume", new JSONObject().put("controlType", "attenuation").put("level", volume).put("muted", muted).put("stepInterval", 0.05));
        JSONObject reply = new JSONObject().put("type", "RECEIVER_STATUS").put("status", status);
        if (id >= 0) {
            reply.put("requestId", id);
        }
        device.send(CastMessage.text(CastNamespaces.RECEIVER_ID, CastNamespaces.SENDER_ID, CastNamespaces.RECEIVER, reply.toString()));
    }

    private void sendMediaStatus(long id) throws Exception {
        JSONArray list = new JSONArray();
        if (mediaSessionId > 0) {
            JSONObject item = new JSONObject().put("mediaSessionId", mediaSessionId).put("playerState", state).put("currentTime", position).put("playbackRate", 1)
                    .put("supportedMediaCommands", 15).put("media", new JSONObject().put("contentId", url).put("contentType", "audio/mpeg").put("duration", duration));
            if (idleReason != null && "IDLE".equals(state)) {
                item.put("idleReason", idleReason);
            }
            list.put(item);
        }
        JSONObject reply = new JSONObject().put("type", "MEDIA_STATUS").put("status", list);
        if (id >= 0) {
            reply.put("requestId", id);
        }
        device.send(CastMessage.text(TRANSPORT, CastNamespaces.SENDER_ID, CastNamespaces.MEDIA, reply.toString()));
    }

    private void sendError(String from, String namespace, String type, long id) throws Exception {
        JSONObject reply = new JSONObject().put("type", type).put("reason", errorReason);
        if (id >= 0) {
            reply.put("requestId", id);
        }
        device.send(CastMessage.text(from, CastNamespaces.SENDER_ID, namespace, reply.toString()));
    }
}
