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
package de.yaacc.cast.discovery;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import de.yaacc.cast.protocol.CastText;

/**
 * What a Cast device announces in the TXT record of its {@code _googlecast._tcp} service, as <b>hints</b> (nothing here is authenticated): {@code id} (the device id, 32
 * hex digits), {@code fn} (the name the owner gave), {@code md} (the model), {@code ca} (capability bits: 1 video out, 2 video in, 4 audio out, 8 audio in), {@code st} (0 idle, 1 in use) and {@code rs} (the text of what runs). Keys are case insensitive, every value is cut and cleaned, a value of the wrong shape is
 * ignored, at most 32 attributes are read. Immutable.
 */
public final class CastServiceTxt {
    /** No hints. */
    public static final CastServiceTxt EMPTY = new CastServiceTxt(null, null, null, null, null, null);

    public static final int CAP_VIDEO_OUT = 1;
    public static final int CAP_AUDIO_OUT = 4;

    private static final int MAX_ATTRIBUTES = 32;
    private static final int MAX_VALUE_BYTES = 256;
    private static final Pattern DIGITS = Pattern.compile("[0-9]{1,10}");
    private static final Pattern DEVICE_ID = Pattern.compile("[0-9a-fA-F]{32}");

    private final String deviceId;
    private final String friendlyName;
    private final String model;
    private final Long capabilities;
    private final Integer status;
    private final String statusText;

    private CastServiceTxt(String deviceId, String friendlyName, String model, Long capabilities, Integer status, String statusText) {
        this.deviceId = deviceId;
        this.friendlyName = friendlyName;
        this.model = model;
        this.capabilities = capabilities;
        this.status = status;
        this.statusText = statusText;
    }

    /** @param attributes the TXT attributes as the platform gives them ({@code NsdServiceInfo.getAttributes()}); may be null; a value may be null (a flag) */
    public static CastServiceTxt parse(Map<String, byte[]> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return EMPTY;
        }
        String id = null;
        String name = null;
        String model = null;
        Long caps = null;
        Integer status = null;
        String statusText = null;
        int seen = 0;
        for (Map.Entry<String, byte[]> entry : attributes.entrySet()) {
            if (++seen > MAX_ATTRIBUTES) {
                break;
            }
            String key = entry.getKey() == null ? "" : entry.getKey().toLowerCase(Locale.ROOT);
            String value = text(entry.getValue());
            if (value == null) {
                continue;
            }
            switch (key) {
                case "id":
                    if (DEVICE_ID.matcher(value).matches()) {
                        id = value.toLowerCase(Locale.ROOT);
                    }
                    break;
                case "fn":
                    name = CastText.clean(value, CastText.MAX_NAME);
                    break;
                case "md":
                    model = CastText.clean(value, CastText.MAX_NAME);
                    break;
                case "ca":
                    if (DIGITS.matcher(value).matches()) {
                        long n = Long.parseLong(value);
                        if (n <= 0xFFFFFFFFL) {
                            caps = n;
                        }
                    }
                    break;
                case "st":
                    if (DIGITS.matcher(value).matches()) {
                        long n = Long.parseLong(value);
                        if (n <= 99) {
                            status = (int) n;
                        }
                    }
                    break;
                case "rs":
                    statusText = CastText.clean(value, CastText.MAX_NAME);
                    break;
                default:
                    break;
            }
        }
        name = name == null || name.isEmpty() ? null : name;
        model = model == null || model.isEmpty() ? null : model;
        statusText = statusText == null || statusText.isEmpty() ? null : statusText;
        if (id == null && name == null && model == null && caps == null && status == null && statusText == null) {
            return EMPTY;
        }
        return new CastServiceTxt(id, name, model, caps, status, statusText);
    }

    private static String text(byte[] value) {
        if (value == null || value.length > MAX_VALUE_BYTES) {
            return null;
        }
        return new String(value, StandardCharsets.UTF_8);
    }

    /** The device id (32 lower case hex digits), or null. It stays the same when the address changes; it is a hint, not an identity that is checked. */
    public String getDeviceId() {
        return deviceId;
    }

    /** The name the owner gave the device, or null. Display text. */
    public String getFriendlyName() {
        return friendlyName;
    }

    /** The model ({@code Chromecast}, {@code Google Home}, {@code Google Cast Group} ...), or null. Display text. */
    public String getModel() {
        return model;
    }

    /** The capability bits, or null if the device did not say. */
    public Long getCapabilities() {
        return capabilities;
    }

    /** 0 idle, 1 in use; null if the device did not say. */
    public Integer getStatus() {
        return status;
    }

    /** What runs on the device, as it says; null if nothing. Display text. */
    public String getStatusText() {
        return statusText;
    }

    /**
     * True if the device is a group of speakers (the model is {@code Google Cast Group}); playing to the group plays to all of its members. Only the model says so: the
     * capability bit 32 is set on single speakers too (a Google Home announces {@code ca=199204}).
     */
    public boolean isGroup() {
        return model != null && model.equalsIgnoreCase("Google Cast Group");
    }

    /** False only if the device says it has no audio output; a device that says nothing counts as able (Q4: shown anyway, the hint is text). */
    public boolean canPlayAudio() {
        return capabilities == null || (capabilities & CAP_AUDIO_OUT) != 0;
    }

    /** False only if the device says it has no video output. */
    public boolean canPlayVideo() {
        return capabilities == null || (capabilities & CAP_VIDEO_OUT) != 0;
    }

    /** True if the device says it can neither play audio nor show video: it is a Cast device, but not a media target. The list shows it with a hint (Q4). */
    public boolean mayNotPlay() {
        return !canPlayAudio() && !canPlayVideo();
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof CastServiceTxt)) {
            return false;
        }
        CastServiceTxt o = (CastServiceTxt) other;
        return Objects.equals(deviceId, o.deviceId) && Objects.equals(friendlyName, o.friendlyName) && Objects.equals(model, o.model)
                && Objects.equals(capabilities, o.capabilities) && Objects.equals(status, o.status) && Objects.equals(statusText, o.statusText);
    }

    @Override
    public int hashCode() {
        return Objects.hash(deviceId, friendlyName, model, capabilities, status, statusText);
    }
}
