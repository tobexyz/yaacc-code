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

/**
 * Where the play, pause and stop buttons of the card of a Sendspin player go: to the player of this app that plays to it, else to the
 * server of the YAACC phone behind the card (the remote control of that phone, merged into the card), else nowhere. Pure.
 */
public enum SendspinTransportRoute {
    OWN_PLAYER, REMOTE_SERVER, NOTHING;

    public static SendspinTransportRoute of(boolean ownPlayer, boolean remoteServerActive) {
        if (ownPlayer) {
            return OWN_PLAYER;
        }
        return remoteServerActive ? REMOTE_SERVER : NOTHING;
    }
}
