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
package de.yaacc.upnp.server.contentdirectory;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** The galleries by date: which date a file has, the years and months with their counts, the ids and the selection (owner, 2026-12-02). */
public class MediaDatesTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static long at(int year, int month, int day, int hour) {
        return ZonedDateTime.of(year, month, day, hour, 0, 0, 0, BERLIN).toInstant().toEpochMilli();
    }

    @Test
    public void theDateTakenWinsThenTheDateModifiedThenTheDateAdded() {
        assertEquals(5_000L, MediaDates.effectiveMillis(5_000L, 7L, 9L));
        assertEquals("a file without a date taken", 7_000L, MediaDates.effectiveMillis(0L, 7L, 9L));
        assertEquals("a date taken that is not set", 7_000L, MediaDates.effectiveMillis(-1L, 7L, 9L));
        assertEquals(9_000L, MediaDates.effectiveMillis(0L, 0L, 9L));
        assertEquals("a file with no date at all", 0L, MediaDates.effectiveMillis(0L, 0L, 0L));
    }

    @Test
    public void theYearsAreCountedNewestFirst() {
        long[] dates = {at(2024, 5, 1, 12), at(2026, 1, 2, 12), at(2026, 11, 3, 12), at(2025, 7, 4, 12), at(2026, 12, 5, 12)};

        List<MediaDates.Period> years = MediaDates.years(dates, BERLIN);

        assertEquals(3, years.size());
        assertEquals("2026", years.get(0).id);
        assertEquals(3, years.get(0).count);
        assertEquals("2025", years.get(1).id);
        assertEquals("2024", years.get(2).id);
        assertEquals("2026", years.get(0).name);
    }

    @Test
    public void theMonthsOfOneYearAreCountedNewestFirstAndOtherYearsAreIgnored() {
        long[] dates = {at(2026, 1, 2, 12), at(2026, 11, 3, 12), at(2026, 11, 20, 12), at(2025, 11, 4, 12), at(2026, 12, 5, 12)};

        List<MediaDates.Period> months = MediaDates.months(dates, 2026, BERLIN, Locale.ENGLISH);

        assertEquals(3, months.size());
        assertEquals("2026-12", months.get(0).id);
        assertEquals("2026-11", months.get(1).id);
        assertEquals(2, months.get(1).count);
        assertEquals("2026-11 November", months.get(1).name);
        assertEquals("2026-01", months.get(2).id);
    }

    @Test
    public void theMonthIsNamedInTheLanguageOfTheLocale() {
        assertEquals("2026-11 November", MediaDates.month(2026, 11, 1, BERLIN, Locale.ENGLISH).name);
        assertEquals("2026-11 November", MediaDates.month(2026, 11, 1, BERLIN, Locale.GERMAN).name);
        assertEquals("2026-03 März", MediaDates.month(2026, 3, 1, BERLIN, Locale.GERMAN).name);
    }

    @Test
    public void sortingTheMonthNamesAsTextKeepsTheOrderOfTheMonths() {
        List<String> names = new java.util.ArrayList<>();
        for (int month = 12; month >= 1; month--) {
            names.add(MediaDates.month(2026, month, 1, BERLIN, Locale.ENGLISH).name);
        }
        names.add(MediaDates.month(2025, 12, 1, BERLIN, Locale.ENGLISH).name);

        java.util.Collections.sort(names, String::compareToIgnoreCase);

        assertEquals("2025-12 December", names.get(0));
        assertEquals("2026-01 January", names.get(1));
        assertEquals("2026-04 April", names.get(4));
        assertEquals("2026-12 December", names.get(12));
    }

    @Test
    public void aFileAtMidnightBelongsToTheMonthOfTheTimeZone() {
        // 2026-11-30 23:30 in Berlin is already 22:30 UTC the same day, 2026-12-01 00:30 in Berlin is 23:30 UTC on 11-30
        long lateNovember = at(2026, 11, 30, 23);
        long earlyDecember = ZonedDateTime.of(2026, 12, 1, 0, 30, 0, 0, BERLIN).toInstant().toEpochMilli();

        List<MediaDates.Period> months = MediaDates.months(new long[]{lateNovember, earlyDecember}, 2026, BERLIN, Locale.ENGLISH);

        assertEquals(2, months.size());
        assertEquals("2026-12", months.get(0).id);
        assertEquals(1, months.get(0).count);
        assertEquals("2026-11", months.get(1).id);
    }

    @Test
    public void theRangeOfAMonthEndsWhereTheNextMonthStarts() {
        MediaDates.Period november = MediaDates.month(2026, 11, 0, BERLIN, Locale.ENGLISH);
        MediaDates.Period december = MediaDates.month(2026, 12, 0, BERLIN, Locale.ENGLISH);
        MediaDates.Period january = MediaDates.month(2027, 1, 0, BERLIN, Locale.ENGLISH);

        assertEquals(november.toMillis, december.fromMillis);
        assertEquals("December ends where the next year starts", december.toMillis, january.fromMillis);
        assertEquals(MediaDates.year(2027, 0, BERLIN).fromMillis, january.fromMillis);
        assertEquals(MediaDates.year(2026, 0, BERLIN).toMillis, january.fromMillis);
        assertTrue(november.fromMillis < november.toMillis);
    }

    @Test
    public void theIdsAreParsedStrictly() {
        assertEquals(2026, MediaDates.parseYear("2026"));
        assertEquals(-1, MediaDates.parseYear("26"));
        assertEquals(-1, MediaDates.parseYear("2026-11"));
        assertEquals(-1, MediaDates.parseYear("20x6"));
        assertEquals(-1, MediaDates.parseYear(null));
        assertArrayEquals(new int[]{2026, 11}, MediaDates.parseMonth("2026-11"));
        assertNull(MediaDates.parseMonth("2026-13"));
        assertNull(MediaDates.parseMonth("2026-00"));
        assertNull(MediaDates.parseMonth("2026"));
        assertNull(MediaDates.parseMonth("2026/11"));
        assertNull(MediaDates.parseMonth("2026-1x"));
        assertEquals("2026-01", MediaDates.monthId(2026, 1));
    }

    @Test
    public void theSelectionTakesTheDateTakenOrTheDateModifiedOfAFileWithoutOne() {
        String selection = MediaDates.selection("datetaken", "date_modified");

        assertEquals("((datetaken >= ? AND datetaken < ?) OR ((datetaken IS NULL OR datetaken <= 0) AND date_modified >= ? AND date_modified < ?))",
                selection);
        assertEquals(selection.length() - selection.replace("?", "").length(), MediaDates.selectionArguments(0, 0).size());
        assertEquals(Arrays.asList("1000000", "2000000", "1000", "2000"), MediaDates.selectionArguments(1_000_000L, 2_000_000L));
    }
}
