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

import de.yaacc.multiroom.codec.OggPages;

/** Public door to the Ogg page builder of the protocol tests, for the tests of the client package. */
public final class OggPagesForClientTests {

    private OggPagesForClientTests() {
    }

    /** A page that starts a stream when the sequence is 0 and holds these whole packets. */
    public static byte[] page(int sequence, byte[]... packets) {
        return OggPages.page(sequence == 0 ? OggPages.BOS : 0, 5, sequence, packets);
    }
}
