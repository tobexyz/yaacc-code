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
package de.yaacc.snapcast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

import de.yaacc.snapcast.server.OpusChunkEncoder;

/**
 * The codecs that YAACC can ask a Snapcast server to send a stream in (the output codec of a stream: the feed is always PCM). Two
 * settings use them: the codec of the stream the phone makes on a server it feeds, and the codec of the streams of the phone's own
 * server. FLAC is the default, PCM the plain choice, Opus only where the platform has an encoder (Android 10, API 29). Pure.
 */
public final class SnapcastCodecs {

    public static final String PCM = "pcm";
    public static final String FLAC = "flac";
    public static final String OPUS = "opus";
    /** What a stream gets when nothing (valid) is chosen. */
    public static final String DEFAULT = FLAC;

    private SnapcastCodecs() {
    }

    /** The codecs that can be chosen on a device of this API level, in the order of the list: FLAC, PCM, and Opus where it exists. */
    public static List<String> choices(int sdkInt) {
        List<String> out = new ArrayList<>(3);
        out.add(FLAC);
        out.add(PCM);
        if (OpusChunkEncoder.platformHasEncoder(sdkInt)) {
            out.add(OPUS);
        }
        return Collections.unmodifiableList(out);
    }

    /** @return the stored choice if it can be chosen on this device, else {@link #DEFAULT} (also for null, an unknown name or Opus on Android 9) */
    public static String normalize(String stored, int sdkInt) {
        return stored != null && choices(sdkInt).contains(stored) ? stored : DEFAULT;
    }

    /**
     * The codec for the stream that the phone asks a server for when it feeds it: the choice for the phone's own server when the
     * server is the phone's own, else the choice for feeding other servers.
     */
    public static String forFeed(boolean ownServer, String ownServerChoice, String feedChoice, int sdkInt) {
        return normalize(ownServer ? ownServerChoice : feedChoice, sdkInt);
    }

    /**
     * Whether a server is this phone's own: the built-in server runs, the port is its control port and the host is an address of this
     * phone (or the loopback).
     */
    public static boolean isOwnServer(String host, int port, boolean ownServerRuns, int ownControlPort, Predicate<String> isLocalAddress) {
        if (!ownServerRuns || port != ownControlPort || host == null || isLocalAddress == null) {
            return false;
        }
        try {
            return isLocalAddress.test(host);
        } catch (RuntimeException unreadable) {
            return false;
        }
    }
}
