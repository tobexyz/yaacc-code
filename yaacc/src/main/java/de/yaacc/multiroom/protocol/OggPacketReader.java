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
package de.yaacc.multiroom.protocol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Cuts a stream of Ogg pages (RFC 3533) into packets. The input may come in any slices (the chunks of the codec ogg are not
 * required to be whole pages); a page is used only when it is complete and its checksum fits. What the input does to it:
 * <ul>
 * <li>bytes in front of a page, or a page with a wrong checksum, are skipped up to the next capture pattern;</li>
 * <li>a lost page (the sequence number jumps) drops the packet that was in progress, and so does a page that continues a
 * packet nobody started: the part of it up to the end of the packet is dropped, the packets after it are kept;</li>
 * <li>a page with a start flag adopts its serial number and starts over; pages of another serial number are ignored;</li>
 * <li>a packet above {@link #MAX_PACKET_BYTES} is dropped when it ends, never held in memory;</li>
 * <li>the buffer never holds more than one incomplete page and the slice that is being added ({@link #MAX_BUFFER_BYTES}).</li>
 * </ul>
 * One instance is for one stream and one thread.
 */
public final class OggPacketReader {

    /** A Vorbis packet is a few KB at most; the limit is far above any real packet. */
    public static final int MAX_PACKET_BYTES = 64 * 1024;
    private static final int MAX_PAGE_BYTES = 27 + 255 + 255 * 255;
    public static final int MAX_BUFFER_BYTES = 2 * MAX_PAGE_BYTES;

    private static final int[] CRC_TABLE = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            int crc = i << 24;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x80000000) != 0 ? (crc << 1) ^ 0x04c11db7 : crc << 1;
            }
            CRC_TABLE[i] = crc;
        }
    }

    private final byte[] buffer = new byte[MAX_BUFFER_BYTES];
    private int length;
    private boolean haveSerial;
    private int serial;
    private boolean haveSequence;
    private int expectedSequence;
    private byte[] packet = new byte[256];
    private int packetLength;
    private boolean inPacket; // a packet was started and not ended (it goes on in the next page)
    private boolean packetTooBig;
    private boolean skipRest; // the rest of a packet whose start we never saw
    private long droppedPages;
    private long droppedBytes;

    /** Takes the next bytes and gives the packets that are complete now (possibly none). */
    public List<byte[]> feed(byte[] data) {
        List<byte[]> out = new ArrayList<>();
        int offset = 0;
        while (offset < data.length) {
            int take = Math.min(data.length - offset, buffer.length - length);
            System.arraycopy(data, offset, buffer, length, take);
            length += take;
            offset += take;
            parse(out);
        }
        return out;
    }

    /** Forgets everything: the next bytes start a new stream. */
    public void reset() {
        length = 0;
        haveSerial = false;
        haveSequence = false;
        abandonPacket();
    }

    public long droppedPages() {
        return droppedPages;
    }

    public long droppedBytes() {
        return droppedBytes;
    }

    /** The bytes of an incomplete page that are being kept. */
    public int bufferedBytes() {
        return length;
    }

    private void abandonPacket() {
        packetLength = 0;
        inPacket = false;
        packetTooBig = false;
        skipRest = false;
    }

    private void parse(List<byte[]> out) {
        int at = 0;
        while (true) {
            int found = capture(at);
            if (found < 0) {
                // no page start in the rest; the last three bytes may be the start of the capture pattern
                int keep = Math.min(3, length - at);
                droppedBytes += length - at - keep;
                System.arraycopy(buffer, length - keep, buffer, 0, keep);
                length = keep;
                return;
            }
            droppedBytes += found - at;
            at = found;
            if (length - at < 27) {
                break;
            }
            int segments = buffer[at + 26] & 0xff;
            int headerSize = 27 + segments;
            if (length - at < headerSize) {
                break;
            }
            int bodySize = 0;
            for (int i = 0; i < segments; i++) {
                bodySize += buffer[at + 27 + i] & 0xff;
            }
            int size = headerSize + bodySize;
            if (length - at < size) {
                break;
            }
            if (buffer[at + 4] != 0 || !checksumFits(at, size)) {
                droppedPages++;
                droppedBytes++;
                at++;
                continue;
            }
            page(at, segments, headerSize, out);
            at += size;
        }
        System.arraycopy(buffer, at, buffer, 0, length - at);
        length -= at;
    }

    /** The index of the next "OggS" at or after {@code from}, or -1. */
    private int capture(int from) {
        for (int i = from; i + 4 <= length; i++) {
            if (buffer[i] == 'O' && buffer[i + 1] == 'g' && buffer[i + 2] == 'g' && buffer[i + 3] == 'S') {
                return i;
            }
        }
        return -1;
    }

    private boolean checksumFits(int at, int size) {
        int crc = 0;
        for (int i = 0; i < size; i++) {
            int b = (i >= 22 && i < 26) ? 0 : buffer[at + i] & 0xff;
            crc = (crc << 8) ^ CRC_TABLE[((crc >>> 24) ^ b) & 0xff];
        }
        int stored = (buffer[at + 22] & 0xff) | ((buffer[at + 23] & 0xff) << 8) | ((buffer[at + 24] & 0xff) << 16)
                | ((buffer[at + 25] & 0xff) << 24);
        return crc == stored;
    }

    private void page(int at, int segments, int headerSize, List<byte[]> out) {
        int type = buffer[at + 5] & 0xff;
        int pageSerial = le32(at + 14);
        int sequence = le32(at + 18);
        boolean start = (type & 2) != 0;
        if (start) {
            haveSerial = true;
            serial = pageSerial;
            haveSequence = false;
            abandonPacket();
        } else if (!haveSerial) {
            haveSerial = true;
            serial = pageSerial;
        } else if (pageSerial != serial) {
            droppedPages++;
            return;
        }
        if (haveSequence && sequence != expectedSequence) {
            abandonPacket(); // a page is missing: what was in progress is made of the wrong bytes
        }
        haveSequence = true;
        expectedSequence = sequence + 1;
        boolean continued = (type & 1) != 0;
        if (!continued) {
            abandonPacket();
        } else if (!inPacket) {
            skipRest = true; // the start of this packet was in a page we do not have
        }
        int body = at + headerSize;
        int segmentStart = body;
        for (int i = 0; i < segments; i++) {
            int lacing = buffer[at + 27 + i] & 0xff;
            append(buffer, segmentStart, lacing);
            segmentStart += lacing;
            if (lacing < 255) {
                if (!skipRest && !packetTooBig) {
                    out.add(Arrays.copyOf(packet, packetLength));
                }
                abandonPacket();
            } else {
                inPacket = true;
            }
        }
    }

    private void append(byte[] data, int from, int count) {
        if (skipRest || packetTooBig || count == 0) {
            return;
        }
        if (packetLength + count > MAX_PACKET_BYTES) {
            packetTooBig = true;
            packetLength = 0;
            return;
        }
        if (packetLength + count > packet.length) {
            packet = Arrays.copyOf(packet, Math.max(packet.length * 2, packetLength + count));
        }
        System.arraycopy(data, from, packet, packetLength, count);
        packetLength += count;
    }

    private int le32(int at) {
        return (buffer[at] & 0xff) | ((buffer[at + 1] & 0xff) << 8) | ((buffer[at + 2] & 0xff) << 16) | ((buffer[at + 3] & 0xff) << 24);
    }
}
