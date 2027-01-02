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

import java.util.Arrays;

/**
 * One message of a Cast connection (issue 372): the protobuf {@code CastMessage} of the Cast V2 protocol, seven fields. The namespace says which conversation it
 * belongs to, the source and destination ids which two parties talk ({@code sender-0}, {@code receiver-0}, the transport id of an application). The payload is
 * JSON text for every namespace YAACC uses; the device authentication uses a binary payload. Immutable.
 */
public final class CastMessage {
    /** {@code payload_type} STRING: the payload is in {@code payload_utf8}. */
    public static final int PAYLOAD_STRING = 0;
    /** {@code payload_type} BINARY: the payload is in {@code payload_binary}. */
    public static final int PAYLOAD_BINARY = 1;

    private final String sourceId;
    private final String destinationId;
    private final String namespace;
    private final int payloadType;
    private final String payloadUtf8;
    private final byte[] payloadBinary;

    CastMessage(String sourceId, String destinationId, String namespace, int payloadType, String payloadUtf8, byte[] payloadBinary) {
        this.sourceId = sourceId == null ? "" : sourceId;
        this.destinationId = destinationId == null ? "" : destinationId;
        this.namespace = namespace == null ? "" : namespace;
        this.payloadType = payloadType;
        this.payloadUtf8 = payloadUtf8;
        this.payloadBinary = payloadBinary == null ? null : payloadBinary.clone();
    }

    /** A message with a text (JSON) payload. */
    public static CastMessage text(String sourceId, String destinationId, String namespace, String json) {
        return new CastMessage(sourceId, destinationId, namespace, PAYLOAD_STRING, json == null ? "" : json, null);
    }

    /** A message with a binary payload. */
    public static CastMessage binary(String sourceId, String destinationId, String namespace, byte[] payload) {
        return new CastMessage(sourceId, destinationId, namespace, PAYLOAD_BINARY, null, payload == null ? new byte[0] : payload);
    }

    public String sourceId() {
        return sourceId;
    }

    public String destinationId() {
        return destinationId;
    }

    public String namespace() {
        return namespace;
    }

    public int payloadType() {
        return payloadType;
    }

    /** The text payload; null for a binary message. */
    public String payloadUtf8() {
        return payloadUtf8;
    }

    /** A copy of the binary payload; null for a text message. */
    public byte[] payloadBinary() {
        return payloadBinary == null ? null : payloadBinary.clone();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CastMessage)) {
            return false;
        }
        CastMessage m = (CastMessage) o;
        return payloadType == m.payloadType && sourceId.equals(m.sourceId) && destinationId.equals(m.destinationId) && namespace.equals(m.namespace)
                && (payloadUtf8 == null ? m.payloadUtf8 == null : payloadUtf8.equals(m.payloadUtf8)) && Arrays.equals(payloadBinary, m.payloadBinary);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(new Object[]{sourceId, destinationId, namespace, payloadType, payloadUtf8, Arrays.hashCode(payloadBinary)});
    }

    /** For the log only: the payload is cut, it can be long and it comes from a device. */
    @Override
    public String toString() {
        String p = payloadUtf8 != null ? payloadUtf8 : "<" + (payloadBinary == null ? 0 : payloadBinary.length) + " bytes>";
        if (p.length() > 200) {
            p = p.substring(0, 200) + "...";
        }
        return sourceId + " -> " + destinationId + " [" + namespace + "] " + p;
    }
}
