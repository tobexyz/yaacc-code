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
package de.yaacc.sendspin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The codecs the phone as a Sendspin player offers (issue #325): PCM, FLAC and Opus, each switched on or off in the settings, all on by
 * default. The order is fixed: PCM first (the most reliable), FLAC (half the traffic), Opus last (the least traffic, lossy); a server uses
 * the first format of the list that it can send, so switching codecs off is how one is chosen. If all are off, PCM is offered: a player
 * that offers nothing can not be played to. Pure.
 */
public final class SendspinCodecs {

    private SendspinCodecs() {
    }

    public static List<String> order(boolean pcm, boolean flac, boolean opus) {
        List<String> codecs = new ArrayList<>();
        if (pcm) {
            codecs.add("pcm");
        }
        if (flac) {
            codecs.add("flac");
        }
        if (opus) {
            codecs.add("opus");
        }
        if (codecs.isEmpty()) {
            return Collections.singletonList("pcm");
        }
        return codecs;
    }
}
