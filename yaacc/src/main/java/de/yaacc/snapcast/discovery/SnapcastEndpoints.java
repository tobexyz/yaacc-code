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
package de.yaacc.snapcast.discovery;

import de.yaacc.multiroom.discovery.ServerEndpoint;

/**
 * The endpoint of a snapserver: the {@link ServerEndpoint} of the shared discovery with the default port of the raw TCP control
 * interface of a snapserver. The other protocols pass their own default port to {@link ServerEndpoint#parse(String, int)}.
 */
public final class SnapcastEndpoints {

    /** The port of the raw TCP control interface of a snapserver. */
    public static final int CONTROL_PORT = 1705;

    private SnapcastEndpoints() {
    }

    /**
     * Reads {@code host[:port]} (see {@link ServerEndpoint#parse(String, int)}) with {@link #CONTROL_PORT} as the port when there is none.
     *
     * @return the endpoint, or null when the text is not a valid {@code host[:port]}
     */
    public static ServerEndpoint parse(String text) {
        return ServerEndpoint.parse(text, CONTROL_PORT);
    }
}
