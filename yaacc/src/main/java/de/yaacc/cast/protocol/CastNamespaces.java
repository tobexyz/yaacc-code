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

/** The names of Cast V2 (issue 372): the five namespaces YAACC uses, the fixed ids of the two ends, and the Default Media Receiver. */
public final class CastNamespaces {
    /** {@code CONNECT} and {@code CLOSE}: a virtual connection to the receiver or to an application. */
    public static final String CONNECTION = "urn:x-cast:com.google.cast.tp.connection";
    /** {@code PING} and {@code PONG}. */
    public static final String HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat";
    /** The device: status, launch and stop of applications, volume. */
    public static final String RECEIVER = "urn:x-cast:com.google.cast.receiver";
    /** A media application: load, play, pause, seek, status. */
    public static final String MEDIA = "urn:x-cast:com.google.cast.media";
    /** The device authentication (binary payload); YAACC does not take part in it (decision D3). */
    public static final String DEVICEAUTH = "urn:x-cast:com.google.cast.tp.deviceauth";

    /** The id of the sender; pychromecast and the other third party senders use the same one. */
    public static final String SENDER_ID = "sender-0";
    /** The id of the device itself as a party of a conversation. */
    public static final String RECEIVER_ID = "receiver-0";
    /** The application that plays a URL: Google's Default Media Receiver, built into every Cast device. */
    public static final String DEFAULT_MEDIA_RECEIVER = "CC1AD845";

    private CastNamespaces() {
    }
}
