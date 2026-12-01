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
package de.yaacc.snapcast.protocol;

import de.yaacc.multiroom.codec.StreamFormatException;
import de.yaacc.multiroom.engine.StreamSettings;
import de.yaacc.snapcast.control.SnapcastJson;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * The settings the server pushes to this client. The values are clamped on the way in (the server is not trusted):
 * {@code bufferMs} 0 to 10 000, {@code latency} -10 000 to 10 000, {@code volume} 0 to 100.
 */
public final class ServerSettingsMessage extends StreamSettings implements SnapcastBinaryMessage {

    public ServerSettingsMessage(int bufferMs, int latencyMs, boolean muted, int volume) {
        super(bufferMs, latencyMs, muted, volume);
    }

    @Override
    public MessageType type() {
        return MessageType.SERVER_SETTINGS;
    }

    byte[] encodeBody() {
        try {
            JSONObject json = new JSONObject();
            json.put("bufferMs", getBufferMs());
            json.put("latency", getLatencyMs());
            json.put("muted", isMuted());
            json.put("volume", getVolume());
            return JsonBodies.write(json.toString());
        } catch (JSONException e) {
            throw new IllegalStateException("could not write the settings", e);
        }
    }

    static ServerSettingsMessage decode(ByteReader reader) throws StreamFormatException {
        JSONObject json = JsonBodies.read(reader);
        return new ServerSettingsMessage(
                SnapcastJson.integer(json, "bufferMs", SnapcastProtocolLimits.MIN_BUFFER_MS,
                        SnapcastProtocolLimits.MAX_BUFFER_MS, SnapcastProtocolLimits.DEFAULT_BUFFER_MS),
                SnapcastJson.integer(json, "latency", SnapcastProtocolLimits.MIN_LATENCY_MS,
                        SnapcastProtocolLimits.MAX_LATENCY_MS, 0),
                SnapcastJson.bool(json, "muted", false),
                SnapcastJson.integer(json, "volume", SnapcastProtocolLimits.MIN_VOLUME, SnapcastProtocolLimits.MAX_VOLUME,
                        SnapcastProtocolLimits.MAX_VOLUME));
    }
}
