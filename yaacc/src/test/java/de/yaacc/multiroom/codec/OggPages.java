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
package de.yaacc.multiroom.codec;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Makes Ogg pages for the tests, with their checksum computed independently of the reader, and reads the real file. */
public final class OggPages {

    private OggPages() {
    }

    public static final int BOS = 2;
    static final int CONTINUED = 1;
    static final int EOS = 4;

    /** The bytes of a test resource. */
    public static byte[] resource(String name) throws IOException {
        try (InputStream in = OggPages.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException("missing resource " + name);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    /** Page boundaries of a stream of whole pages: the offset of every page and one past the last. */
    public static int[] offsets(byte[] data) {
        java.util.ArrayList<Integer> list = new java.util.ArrayList<>();
        int at = 0;
        while (at < data.length) {
            list.add(at);
            int segments = data[at + 26] & 0xff;
            int size = 27 + segments;
            for (int i = 0; i < segments; i++) {
                size += data[at + 27 + i] & 0xff;
            }
            at += size;
        }
        list.add(at);
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    /**
     * One page whose body is the given pieces one after the other. Every piece ends a packet, except the last when
     * {@code lastContinues} is set (the packet goes on in the next page).
     */
    public static byte[] page(int type, long granule, int serial, int sequence, boolean lastContinues, byte[]... pieces) {
        ByteArrayOutputStream lacing = new ByteArrayOutputStream();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int p = 0; p < pieces.length; p++) {
            byte[] piece = pieces[p];
            body.write(piece, 0, piece.length);
            int full = piece.length / 255;
            for (int i = 0; i < full; i++) {
                lacing.write(255);
            }
            boolean open = lastContinues && p == pieces.length - 1;
            if (open && (piece.length == 0 || piece.length % 255 != 0)) {
                throw new IllegalArgumentException("a page can only end inside a packet at a multiple of 255 bytes");
            }
            if (!open) {
                lacing.write(piece.length % 255);
            }
        }
        byte[] table = lacing.toByteArray();
        byte[] data = body.toByteArray();
        byte[] page = new byte[27 + table.length + data.length];
        page[0] = 'O';
        page[1] = 'g';
        page[2] = 'g';
        page[3] = 'S';
        page[5] = (byte) type;
        for (int i = 0; i < 8; i++) {
            page[6 + i] = (byte) (granule >>> (8 * i));
        }
        for (int i = 0; i < 4; i++) {
            page[14 + i] = (byte) (serial >>> (8 * i));
            page[18 + i] = (byte) (sequence >>> (8 * i));
        }
        page[26] = (byte) table.length;
        System.arraycopy(table, 0, page, 27, table.length);
        System.arraycopy(data, 0, page, 27 + table.length, data.length);
        int crc = crc(page);
        for (int i = 0; i < 4; i++) {
            page[22 + i] = (byte) (crc >>> (8 * i));
        }
        return page;
    }

    public static byte[] page(int type, int serial, int sequence, byte[]... packets) {
        return page(type, 0, serial, sequence, false, packets);
    }

    /** The checksum of the Ogg specification: CRC-32, polynomial 0x04c11db7, not reflected, start 0, checksum field as 0. */
    static int crc(byte[] page) {
        int crc = 0;
        for (int i = 0; i < page.length; i++) {
            int b = (i >= 22 && i < 26) ? 0 : page[i] & 0xff;
            crc ^= b << 24;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x80000000) != 0 ? (crc << 1) ^ 0x04c11db7 : crc << 1;
            }
        }
        return crc;
    }

    static byte[] packet(int length, int fill) {
        byte[] out = new byte[length];
        java.util.Arrays.fill(out, (byte) fill);
        return out;
    }
}
