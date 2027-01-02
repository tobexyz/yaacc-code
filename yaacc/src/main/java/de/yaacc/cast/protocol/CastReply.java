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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What a device said, in a form the session can use (issue 372): the type, the request id it answers, and for the messages YAACC acts on the parsed content. The device
 * is untrusted: the body goes through the strict JSON scan first, wrong types inside a field are ignored (never thrown), lists are cut, texts are cleaned, numbers are
 * finite. {@link #parse} returns null for anything that is not a JSON object with a string {@code type}. An unknown type is {@link Type#OTHER}, not an error: devices
 * send more than YAACC reads. Immutable.
 */
public final class CastReply {
    public enum Type {
        RECEIVER_STATUS, MEDIA_STATUS, LOAD_FAILED, LOAD_CANCELLED, INVALID_PLAYER_STATE, INVALID_REQUEST, LAUNCH_ERROR, CLOSE, PING, PONG, OTHER
    }

    private static final int MAX_APPLICATIONS = 8;
    private static final int MAX_NAMESPACES = 16;
    private static final int MAX_MEDIA = 4;
    private static final int MAX_ITEMS_READ = 16;
    private static final int MAX_TYPE = 40;

    private final Type type;
    private final String typeName;
    private final long requestId;
    private final CastReceiverStatus receiver;
    private final List<CastMediaStatus> media;
    private final String reason;
    private final int errorCode;

    private CastReply(Type type, String typeName, long requestId, CastReceiverStatus receiver, List<CastMediaStatus> media, String reason, int errorCode) {
        this.type = type;
        this.typeName = typeName;
        this.requestId = requestId;
        this.receiver = receiver;
        this.media = Collections.unmodifiableList(media);
        this.reason = reason;
        this.errorCode = errorCode;
    }

    public Type type() {
        return type;
    }

    /** The type as the device wrote it (cleaned and cut). */
    public String typeName() {
        return typeName;
    }

    /** The id of the request this answers; -1 for a message that answers nothing (a status that the device sends by itself). */
    public long requestId() {
        return requestId;
    }

    /** Only for {@link Type#RECEIVER_STATUS} whose {@code status} is an object (an idle device sends one without applications); null otherwise. */
    public CastReceiverStatus receiver() {
        return receiver;
    }

    /** Only for {@link Type#MEDIA_STATUS}; empty otherwise. */
    public List<CastMediaStatus> media() {
        return media;
    }

    /** The {@code reason} of an error message, cleaned; empty if none. */
    public String reason() {
        return reason;
    }

    /** The {@code detailedErrorCode} of a LOAD_FAILED; -1 if none. */
    public int errorCode() {
        return errorCode;
    }

    /** @return the reply, or null if the message is not a JSON text with a type */
    public static CastReply parse(CastMessage message) {
        if (message == null || message.payloadType() != CastMessage.PAYLOAD_STRING || !CastText.isAcceptableJson(message.payloadUtf8())) {
            return null;
        }
        try {
            JSONObject json = new JSONObject(message.payloadUtf8());
            Object typeValue = json.opt("type");
            if (!(typeValue instanceof String)) {
                return null;
            }
            String typeName = CastText.clean((String) typeValue, MAX_TYPE);
            Type type = typeOf(typeName);
            long requestId = number(json.opt("requestId"), -1L);
            CastReceiverStatus receiver = type == Type.RECEIVER_STATUS ? receiverStatus(json.opt("status")) : null;
            List<CastMediaStatus> media = type == Type.MEDIA_STATUS ? mediaStatus(json.opt("status")) : new ArrayList<CastMediaStatus>();
            Object reason = json.opt("reason");
            String reasonText = reason instanceof String ? CastText.clean((String) reason, CastText.MAX_REASON) : "";
            return new CastReply(type, typeName, requestId, receiver, media, reasonText, (int) number(json.opt("detailedErrorCode"), -1L));
        } catch (JSONException | RuntimeException e) {
            return null;
        }
    }

    private static Type typeOf(String name) {
        try {
            return Type.valueOf(name);
        } catch (IllegalArgumentException e) {
            return Type.OTHER;
        }
    }

    private static long number(Object o, long fallback) {
        if (o instanceof Number) {
            double d = ((Number) o).doubleValue();
            if (!Double.isNaN(d) && !Double.isInfinite(d)) {
                return ((Number) o).longValue();
            }
        }
        return fallback;
    }

    /** A finite number, or the fallback when the value is missing, null, not a number or not finite. */
    private static double real(Object o, double fallback) {
        if (o instanceof Number) {
            double d = ((Number) o).doubleValue();
            if (!Double.isNaN(d) && !Double.isInfinite(d)) {
                return d;
            }
        }
        return fallback;
    }

    private static String text(Object o, int max) {
        return o instanceof String ? CastText.clean((String) o, max) : "";
    }

    private static CastReceiverStatus receiverStatus(Object statusValue) {
        if (!(statusValue instanceof JSONObject)) {
            return null;
        }
        List<CastApplication> apps = new ArrayList<>();
        double level = Double.NaN;
        Boolean muted = null;
        if (statusValue instanceof JSONObject) {
            JSONObject status = (JSONObject) statusValue;
            Object list = status.opt("applications");
            if (list instanceof JSONArray) {
                JSONArray array = (JSONArray) list;
                for (int i = 0; i < array.length() && i < MAX_ITEMS_READ && apps.size() < MAX_APPLICATIONS; i++) {
                    Object o = array.opt(i);
                    if (o instanceof JSONObject) {
                        apps.add(application((JSONObject) o));
                    }
                }
            }
            Object volume = status.opt("volume");
            if (volume instanceof JSONObject) {
                JSONObject v = (JSONObject) volume;
                double l = real(v.opt("level"), Double.NaN);
                level = Double.isNaN(l) ? Double.NaN : CastText.clamp(l, 0.0, 1.0);
                Object m = v.opt("muted");
                muted = m instanceof Boolean ? (Boolean) m : null;
            }
        }
        return new CastReceiverStatus(apps, level, muted);
    }

    private static CastApplication application(JSONObject o) {
        List<String> namespaces = new ArrayList<>();
        Object list = o.opt("namespaces");
        if (list instanceof JSONArray) {
            JSONArray array = (JSONArray) list;
            for (int i = 0; i < array.length() && i < MAX_NAMESPACES; i++) {
                Object n = array.opt(i);
                if (n instanceof JSONObject) {
                    String name = text(((JSONObject) n).opt("name"), CastText.MAX_URL);
                    if (!name.isEmpty()) {
                        namespaces.add(name);
                    }
                }
            }
        }
        return new CastApplication(text(o.opt("appId"), CastText.MAX_NAME), text(o.opt("displayName"), CastText.MAX_NAME), text(o.opt("sessionId"), CastText.MAX_URL),
                text(o.opt("transportId"), CastText.MAX_URL), text(o.opt("statusText"), CastText.MAX_NAME), namespaces);
    }

    private static List<CastMediaStatus> mediaStatus(Object statusValue) {
        List<CastMediaStatus> out = new ArrayList<>();
        if (!(statusValue instanceof JSONArray)) {
            return out;
        }
        JSONArray array = (JSONArray) statusValue;
        for (int i = 0; i < array.length() && i < MAX_ITEMS_READ && out.size() < MAX_MEDIA; i++) {
            Object o = array.opt(i);
            if (!(o instanceof JSONObject)) {
                continue;
            }
            JSONObject s = (JSONObject) o;
            if (!(s.opt("mediaSessionId") instanceof Number)) {
                continue;
            }
            JSONObject media = s.opt("media") instanceof JSONObject ? (JSONObject) s.opt("media") : new JSONObject();
            JSONObject metadata = media.opt("metadata") instanceof JSONObject ? (JSONObject) media.opt("metadata") : new JSONObject();
            double duration = real(media.opt("duration"), Double.NaN);
            out.add(new CastMediaStatus(number(s.opt("mediaSessionId"), -1L), playerState(s.opt("playerState")), idleReason(s.opt("idleReason")),
                    Math.max(0.0, real(s.opt("currentTime"), 0.0)), duration > 0 ? duration : Double.NaN, real(s.opt("playbackRate"), 1.0),
                    (int) number(s.opt("supportedMediaCommands"), 0L), text(media.opt("contentId"), CastText.MAX_URL), text(media.opt("contentType"), CastText.MAX_NAME),
                    text(metadata.opt("title"), CastText.MAX_NAME), text(metadata.opt("artist"), CastText.MAX_NAME)));
        }
        return out;
    }

    private static CastMediaStatus.PlayerState playerState(Object o) {
        if (o instanceof String) {
            try {
                return CastMediaStatus.PlayerState.valueOf((String) o);
            } catch (IllegalArgumentException e) {
                return CastMediaStatus.PlayerState.UNKNOWN;
            }
        }
        return CastMediaStatus.PlayerState.UNKNOWN;
    }

    private static CastMediaStatus.IdleReason idleReason(Object o) {
        if (o == null || JSONObject.NULL.equals(o)) {
            return CastMediaStatus.IdleReason.NONE;
        }
        if (o instanceof String) {
            try {
                CastMediaStatus.IdleReason r = CastMediaStatus.IdleReason.valueOf((String) o);
                return r == CastMediaStatus.IdleReason.NONE || r == CastMediaStatus.IdleReason.UNKNOWN ? CastMediaStatus.IdleReason.UNKNOWN : r;
            } catch (IllegalArgumentException e) {
                return CastMediaStatus.IdleReason.UNKNOWN;
            }
        }
        return CastMediaStatus.IdleReason.UNKNOWN;
    }
}
