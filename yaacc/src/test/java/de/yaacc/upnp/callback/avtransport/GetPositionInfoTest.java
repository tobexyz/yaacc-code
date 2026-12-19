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
package de.yaacc.upnp.callback.avtransport;

import static org.junit.Assert.assertEquals;

import org.fourthline.cling.model.types.UnsignedIntegerFourBytes;
import org.fourthline.cling.support.model.PositionInfo;
import org.junit.Test;

/**
 * The answer of a renderer to GetPositionInfo is read value by value. Cling's own constructor casts both counters to
 * Integer, but the UPnP specification declares AbsoluteCounterPosition as ui4 (an UnsignedIntegerFourBytes): a renderer that
 * follows the specification crashed the app with a ClassCastException.
 */
public class GetPositionInfoTest {

    @Test
    public void unsignedCountersAreTakenAsNumbers() {
        PositionInfo p = GetPositionInfo.toPositionInfo(new UnsignedIntegerFourBytes(2), "0:04:00", "<DIDL-Lite/>", "http://h/a.mp3", "0:01:15", "0:01:16",
                Integer.valueOf(7), new UnsignedIntegerFourBytes(8));
        assertEquals(2L, p.getTrack().getValue().longValue());
        assertEquals("0:04:00", p.getTrackDuration());
        assertEquals("<DIDL-Lite/>", p.getTrackMetaData());
        assertEquals("http://h/a.mp3", p.getTrackURI());
        assertEquals("0:01:15", p.getRelTime());
        assertEquals("0:01:16", p.getAbsTime());
        assertEquals(7, p.getRelCount());
        assertEquals(8, p.getAbsCount());
    }

    @Test
    public void integerAndLongCountersWork() {
        PositionInfo p = GetPositionInfo.toPositionInfo(Long.valueOf(1), "d", "m", "u", "r", "a", Integer.valueOf(-1), Long.valueOf(2147483647L));
        assertEquals(-1, p.getRelCount());
        assertEquals(2147483647, p.getAbsCount());
        assertEquals(1L, p.getTrack().getValue().longValue());
    }

    @Test
    public void aCounterBeyondTheIntRangeIsCapped() {
        PositionInfo p = GetPositionInfo.toPositionInfo(Long.valueOf(1), "d", "m", "u", "r", "a", new UnsignedIntegerFourBytes(4294967295L), Long.valueOf(-5000000000L));
        assertEquals(Integer.MAX_VALUE, p.getRelCount());
        assertEquals(Integer.MIN_VALUE, p.getAbsCount());
    }

    @Test
    public void missingOrUnusableValuesGiveDefaultsInsteadOfAnException() {
        PositionInfo p = GetPositionInfo.toPositionInfo(null, null, null, null, null, null, null, "NOT_IMPLEMENTED");
        assertEquals(0L, p.getTrack().getValue().longValue());
        assertEquals("00:00:00", p.getTrackDuration());
        assertEquals("", p.getTrackMetaData());
        assertEquals("", p.getTrackURI());
        assertEquals("00:00:00", p.getRelTime());
        assertEquals("00:00:00", p.getAbsTime());
        assertEquals(0, p.getRelCount());
        assertEquals(0, p.getAbsCount());
    }
}
