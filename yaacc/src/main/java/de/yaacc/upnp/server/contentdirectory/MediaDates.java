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

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The galleries by date of the images and the videos: one folder per year, and in it one folder per month. Pure logic, so that it can be
 * tested without a device.
 *
 * <p>The date of a file is the date it was taken; a file without one (a screenshot, a download) has the date it was modified, else the
 * date it was added. The ids are {@code 2026} for a year and {@code 2026-11} for a month; the folders are listed newest first, a month is
 * named "2026-11 November" so that sorting by name keeps the order of the months.
 */
final class MediaDates {
    private MediaDates() {
    }

    /** One year or one month: the id, the name to show, how many files and the time range [from, to) in milliseconds. */
    static final class Period {
        final String id;
        final String name;
        final int count;
        final long fromMillis;
        final long toMillis;

        Period(String id, String name, int count, long fromMillis, long toMillis) {
            this.id = id;
            this.name = name;
            this.count = count;
            this.fromMillis = fromMillis;
            this.toMillis = toMillis;
        }
    }

    /**
     * The date of a file in milliseconds.
     *
     * @param takenMillis     the date it was taken, 0 or less if unknown
     * @param modifiedSeconds the date it was modified in seconds, 0 or less if unknown
     * @param addedSeconds    the date it was added in seconds, 0 or less if unknown
     * @return the date, 0 if the file has none at all
     */
    static long effectiveMillis(long takenMillis, long modifiedSeconds, long addedSeconds) {
        if (takenMillis > 0) {
            return takenMillis;
        }
        if (modifiedSeconds > 0) {
            return modifiedSeconds * 1000L;
        }
        return addedSeconds > 0 ? addedSeconds * 1000L : 0L;
    }

    static String yearId(int year) {
        return Integer.toString(year);
    }

    static String monthId(int year, int month) {
        return String.format(Locale.ROOT, "%04d-%02d", year, month);
    }

    /** @return the year of an id like {@code 2026}, or -1 if it is not one */
    static int parseYear(String id) {
        if (id == null || id.length() != 4 || !allDigits(id)) {
            return -1;
        }
        return Integer.parseInt(id);
    }

    /** @return {year, month} of an id like {@code 2026-11}, or null if it is not one */
    static int[] parseMonth(String id) {
        if (id == null || id.length() != 7 || id.charAt(4) != '-' || !allDigits(id.substring(0, 4)) || !allDigits(id.substring(5))) {
            return null;
        }
        int month = Integer.parseInt(id.substring(5));
        return month < 1 || month > 12 ? null : new int[]{Integer.parseInt(id.substring(0, 4)), month};
    }

    private static boolean allDigits(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) < '0' || text.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    /** The time range of a year: [from, to) in milliseconds. */
    static Period year(int year, int count, ZoneId zone) {
        return new Period(yearId(year), Integer.toString(year), count, startOf(year, 1, zone), startOf(year + 1, 1, zone));
    }

    /**
     * The time range of a month, named like "2026-11 November" (the month in the language of the locale): the number first, so that the
     * order of the names, which a client may sort by, is the order of the months.
     */
    static Period month(int year, int month, int count, ZoneId zone, Locale locale) {
        long from = startOf(year, month, zone);
        long to = month == 12 ? startOf(year + 1, 1, zone) : startOf(year, month + 1, zone);
        String name = DateTimeFormatter.ofPattern("yyyy-MM LLLL", locale).format(ZonedDateTime.of(year, month, 1, 0, 0, 0, 0, zone));
        return new Period(monthId(year, month), name, count, from, to);
    }

    private static long startOf(int year, int month, ZoneId zone) {
        return ZonedDateTime.of(year, month, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli();
    }

    /** The years that have files, newest first. {@code dates} are the dates of the files in milliseconds. */
    static List<Period> years(long[] dates, ZoneId zone) {
        Map<Integer, Integer> counts = new TreeMap<>(Collections.reverseOrder());
        for (long date : dates) {
            counts.merge(ZonedDateTime.ofInstant(Instant.ofEpochMilli(date), zone).getYear(), 1, Integer::sum);
        }
        List<Period> result = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
            result.add(year(entry.getKey(), entry.getValue(), zone));
        }
        return result;
    }

    /** The months of one year that have files, newest first; files of other years are ignored. */
    static List<Period> months(long[] dates, int year, ZoneId zone, Locale locale) {
        Map<Integer, Integer> counts = new TreeMap<>(Collections.reverseOrder());
        for (long date : dates) {
            ZonedDateTime time = ZonedDateTime.ofInstant(Instant.ofEpochMilli(date), zone);
            if (time.getYear() == year) {
                counts.merge(time.getMonthValue(), 1, Integer::sum);
            }
        }
        List<Period> result = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
            result.add(month(year, entry.getKey(), entry.getValue(), zone, locale));
        }
        return result;
    }

    /**
     * The WHERE part that selects the files of a time range: the date taken is in it, or the file has none and the date modified is.
     * The arguments are {@link #selectionArguments}.
     */
    static String selection(String takenColumn, String modifiedColumn) {
        return "((" + takenColumn + " >= ? AND " + takenColumn + " < ?) OR ((" + takenColumn + " IS NULL OR " + takenColumn + " <= 0) AND "
                + modifiedColumn + " >= ? AND " + modifiedColumn + " < ?))";
    }

    /** The arguments of {@link #selection}: the range in milliseconds for the date taken, in seconds for the date modified. */
    static List<String> selectionArguments(long fromMillis, long toMillis) {
        List<String> args = new ArrayList<>(4);
        args.add(Long.toString(fromMillis));
        args.add(Long.toString(toMillis));
        args.add(Long.toString(Math.floorDiv(fromMillis, 1000L)));
        args.add(Long.toString(Math.floorDiv(toMillis, 1000L)));
        return args;
    }
}
