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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.webkit.MimeTypeMap;

import androidx.preference.PreferenceManager;

import org.fourthline.cling.support.model.DIDLObject;
import org.fourthline.cling.support.model.SortCriterion;
import org.fourthline.cling.support.model.container.Container;
import org.fourthline.cling.support.model.item.Item;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import de.yaacc.R;

/**
 * The galleries by date of the images and the videos against a fake media store (owner, 2026-12-02): the years, the months of a year,
 * the files of a month, what is asked of the media store, and the ids that are not ours.
 */
public class MediaByDateBrowserTest {

    private static final SortCriterion[] NO_SORT = new SortCriterion[0];
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final String[] DATE_COLUMNS = {"datetaken", "date_modified"};
    private static final String[] IMAGE_COLUMNS = {"_id", "_display_name", "mime_type", "_size", "datetaken"};
    private static final String[] VIDEO_COLUMNS = {"_id", "_display_name", "mime_type", "_size", "duration", "date_added"};

    private Context context;
    private YaaccContentDirectory directory;
    private MockedStatic<PreferenceManager> preferences;
    private MockedStatic<MimeTypeMap> mimeTypes;
    private Supplier<Cursor> answer;
    private final List<String> selections = new ArrayList<>();
    private final List<List<String>> selectionArgs = new ArrayList<>();
    private final List<String> sortOrders = new ArrayList<>();

    @Before
    public void setUp() {
        context = mock(Context.class);
        when(context.getString(anyInt())).thenAnswer(invocation -> {
            int id = invocation.getArgument(0);
            if (id == R.string.by_date) return "By date";
            return "text " + id;
        });
        ContentResolver resolver = mock(ContentResolver.class);
        when(context.getContentResolver()).thenReturn(resolver);
        doAnswer(invocation -> {
            selections.add(invocation.getArgument(2));
            String[] args = invocation.getArgument(3);
            selectionArgs.add(args == null ? new ArrayList<>() : Arrays.asList(args));
            sortOrders.add(invocation.getArgument(4));
            return answer.get();
        }).when(resolver).query(any(), any(), nullable(String.class), any(), nullable(String.class));
        answer = () -> MediaCursors.of(DATE_COLUMNS, new Object[0][]);
        directory = mock(YaaccContentDirectory.class);
        when(directory.getContext()).thenReturn(context);
        when(directory.getIpAddress()).thenReturn("10.0.0.1");
        when(directory.formatDuration(any())).thenReturn("0:00:10");
        SharedPreferences sharedPreferences = mock(SharedPreferences.class); // the media path filter is off: every path
        when(sharedPreferences.getBoolean(any(), anyBoolean())).thenReturn(false);
        preferences = Mockito.mockStatic(PreferenceManager.class);
        preferences.when(() -> PreferenceManager.getDefaultSharedPreferences(any())).thenReturn(sharedPreferences);
        MimeTypeMap map = mock(MimeTypeMap.class);
        when(map.getExtensionFromMimeType(any())).thenReturn("jpg");
        mimeTypes = Mockito.mockStatic(MimeTypeMap.class);
        mimeTypes.when(MimeTypeMap::getSingleton).thenReturn(map);
    }

    @After
    public void tearDown() {
        preferences.close();
        mimeTypes.close();
    }

    private MediaByDateBrowser images() {
        return new MediaByDateBrowser(context, MediaByDateBrowser.Kind.IMAGES, BERLIN, Locale.ENGLISH);
    }

    private MediaByDateBrowser videos() {
        return new MediaByDateBrowser(context, MediaByDateBrowser.Kind.VIDEOS, BERLIN, Locale.ENGLISH);
    }

    private static long at(int year, int month, int day) {
        return ZonedDateTime.of(year, month, day, 12, 0, 0, 0, BERLIN).toInstant().toEpochMilli();
    }

    /** The dates of files, as the years and months are read: {date taken in ms, date modified in s}. */
    private void dates(long... taken) {
        Object[][] rows = new Object[taken.length][];
        for (int i = 0; i < taken.length; i++) {
            rows[i] = new Object[]{taken[i], taken[i] / 1000L};
        }
        answer = () -> MediaCursors.of(DATE_COLUMNS, rows);
    }

    private static List<String> ids(List<? extends DIDLObject> objects) {
        List<String> ids = new ArrayList<>();
        for (DIDLObject object : objects) {
            ids.add(object.getId());
        }
        return ids;
    }

    private static List<String> titles(List<? extends DIDLObject> objects) {
        List<String> titles = new ArrayList<>();
        for (DIDLObject object : objects) {
            titles.add(object.getTitle());
        }
        return titles;
    }

    // ---- the folder By date

    @Test
    public void theFolderByDateListsTheYearsNewestFirstWithTheirCounts() {
        dates(at(2024, 5, 1), at(2026, 1, 2), at(2026, 11, 3), at(2025, 7, 4));

        List<Container> years = images().browseContainer(directory, "1300999", 0, Long.MAX_VALUE, NO_SORT);

        assertEquals(Arrays.asList("13109992026", "13109992025", "13109992024"), ids(years));
        assertEquals(Arrays.asList("2026", "2025", "2024"), titles(years));
        assertEquals(2, years.get(0).getChildCount().intValue());
        assertEquals("1300999", years.get(0).getParentID());
        assertEquals(3, (int) images().getSize(directory, "1300999"));
    }

    @Test
    public void theFolderIsNamedAndSitsInTheFolderOfTheMedia() {
        dates(at(2026, 1, 2));

        DIDLObject images = images().browseMeta(directory, "1300999", 0, 1, NO_SORT);
        DIDLObject videos = videos().browseMeta(directory, "1400999", 0, 1, NO_SORT);

        assertEquals("By date", images.getTitle());
        assertEquals("100999", images.getParentID());
        assertEquals("400999", videos.getParentID());
    }

    @Test
    public void theYearsCanBePagedAndSortedByName() {
        dates(at(2024, 5, 1), at(2025, 7, 4), at(2026, 1, 2));

        assertEquals(Arrays.asList("2025"), titles(images().browseContainer(directory, "1300999", 1, 1, NO_SORT)));
        assertEquals(Arrays.asList("2024", "2025", "2026"),
                titles(images().browseContainer(directory, "1300999", 0, Long.MAX_VALUE, new SortCriterion[]{new SortCriterion(true, "dc:title")})));
    }

    // ---- a year

    @Test
    public void aYearListsItsMonthsNewestFirstWithTheirNames() {
        dates(at(2026, 1, 2), at(2026, 11, 3), at(2026, 11, 20), at(2026, 12, 5));

        List<Container> months = images().browseContainer(directory, "13109992026", 0, Long.MAX_VALUE, NO_SORT);

        assertEquals(Arrays.asList("13209992026-12", "13209992026-11", "13209992026-01"), ids(months));
        assertEquals(Arrays.asList("2026-12 December", "2026-11 November", "2026-01 January"), titles(months));
        assertEquals(2, months.get(1).getChildCount().intValue());
        assertEquals("13109992026", months.get(0).getParentID());
    }

    @Test
    public void aYearAsksOnlyForItsOwnTimeRange() {
        dates(at(2026, 1, 2));

        images().browseContainer(directory, "13109992026", 0, Long.MAX_VALUE, NO_SORT);

        String selection = selections.get(selections.size() - 1);
        assertTrue(selection, selection.contains("datetaken >= ?") && selection.contains("date_modified < ?"));
        MediaDates.Period year = MediaDates.year(2026, 0, BERLIN);
        assertEquals(MediaDates.selectionArguments(year.fromMillis, year.toMillis), lastArguments(4));
    }

    /** The last {@code n} arguments of the last query: after the arguments of the media paths, the time range. */
    private List<String> lastArguments(int n) {
        List<String> args = selectionArgs.get(selectionArgs.size() - 1);
        return args.subList(args.size() - n, args.size());
    }

    @Test
    public void aYearAndAMonthKnowTheirNameAndParent() {
        dates(at(2026, 11, 3));

        DIDLObject year = images().browseMeta(directory, "13109992026", 0, 1, NO_SORT);
        DIDLObject month = images().browseMeta(directory, "13209992026-11", 0, 1, NO_SORT);

        assertEquals("2026", year.getTitle());
        assertEquals("1300999", year.getParentID());
        assertEquals("2026-11 November", month.getTitle());
        assertEquals("13109992026", month.getParentID());
    }

    // ---- a month

    private static Object[] image(long id, String name, long taken) {
        return new Object[]{id, name, "image/jpeg", 1000L, taken};
    }

    @Test
    public void aMonthListsItsImagesWithTheIdOfAllImagesAndItselfAsParent() {
        answer = () -> MediaCursors.of(IMAGE_COLUMNS, new Object[][]{image(11, "a.jpg", at(2026, 11, 3)), image(12, "b.jpg", at(2026, 11, 4))});

        List<? extends Item> items = images().browseItem(directory, "13209992026-11", 0, Long.MAX_VALUE, NO_SORT);

        assertEquals(Arrays.asList("31099911", "31099912"), ids(items));
        assertEquals("13209992026-11", items.get(0).getParentID());
        assertEquals(Arrays.asList("a.jpg", "b.jpg"), titles(items));
    }

    @Test
    public void aMonthAsksForItsRangeInTheOrderOfTheDateAndALaterPageStartsWhereTheFirstEnded() {
        answer = () -> MediaCursors.of(IMAGE_COLUMNS, new Object[][]{image(11, "a.jpg", 1), image(12, "b.jpg", 2), image(13, "c.jpg", 3)});

        List<? extends Item> second = images().browseItem(directory, "13209992026-11", 1, 1, NO_SORT);

        assertEquals(Arrays.asList("31099912"), ids(second));
        String selection = selections.get(selections.size() - 1);
        assertTrue(selection, selection.contains(MediaDates.selection("datetaken", "date_modified")));
        MediaDates.Period november = MediaDates.month(2026, 11, 0, BERLIN, Locale.ENGLISH);
        assertEquals(MediaDates.selectionArguments(november.fromMillis, november.toMillis), lastArguments(4));
        assertEquals("datetaken ASC, _display_name ASC", sortOrders.get(sortOrders.size() - 1));
    }

    @Test
    public void aMonthOfVideosHasTheVideoItemIds() {
        answer = () -> MediaCursors.of(VIDEO_COLUMNS, new Object[][]{{21L, "v.mp4", "video/mp4", 5000L, 10000L, 1700000000L}});

        List<? extends Item> items = videos().browseItem(directory, "14209992026-11", 0, Long.MAX_VALUE, NO_SORT);

        assertEquals(Arrays.asList("41099921"), ids(items));
        assertEquals("14209992026-11", items.get(0).getParentID());
    }

    @Test
    public void aYearHoldsNoFilesAndAMonthNoFolders() {
        dates(at(2026, 11, 3));

        assertTrue(images().browseItem(directory, "13109992026", 0, Long.MAX_VALUE, NO_SORT).isEmpty());
        assertTrue(images().browseContainer(directory, "13209992026-11", 0, Long.MAX_VALUE, NO_SORT).isEmpty());
        assertTrue(images().browseItem(directory, "13209992026-11", 0, 0, NO_SORT).isEmpty());
    }

    // ---- ids that are not ours or have no files

    @Test
    public void aYearOrMonthWithoutFilesAndAMalformedIdAreNoSuchObjects() {
        dates(at(2026, 11, 3));

        assertNull(images().browseMeta(directory, "13109992020", 0, 1, NO_SORT));
        assertNull(images().browseMeta(directory, "13209992026-10", 0, 1, NO_SORT));
        assertNull(images().browseMeta(directory, "1310999abcd", 0, 1, NO_SORT));
        assertNull(images().browseMeta(directory, "13209992026-13", 0, 1, NO_SORT));
        assertNull(images().browseMeta(directory, "1999", 0, 1, NO_SORT));
        assertEquals(0, (int) images().getSize(directory, "1310999abcd"));
    }
}
