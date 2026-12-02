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

import android.annotation.SuppressLint;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import org.fourthline.cling.support.model.DIDLObject;
import org.fourthline.cling.support.model.SortCriterion;
import org.fourthline.cling.support.model.container.Container;
import org.fourthline.cling.support.model.container.StorageFolder;
import org.fourthline.cling.support.model.item.Item;
import org.fourthline.cling.support.model.item.Photo;
import org.seamless.util.MimeType;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import de.yaacc.R;
import de.yaacc.upnp.server.YaaccUpnpServerService;

/**
 * The galleries by date of the images and of the videos (owner, 2026-12-02): a folder <b>By date</b> next to <i>All</i> and <i>Galleries</i>,
 * in it a folder for every year, in it a folder for every month with the files of that month. The date of a file is the date it was taken,
 * else the date it was modified ({@link MediaDates}). The folders are listed newest first; the files of a month in the order of the date.
 * One class for all three levels and for both kinds of media; what differs is in {@link Kind}.
 */
public class MediaByDateBrowser extends ContentBrowser {

    /** What differs between the images and the videos. */
    enum Kind {
        IMAGES(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Images.Media.DATA, MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_MODIFIED, ContentDirectoryIDs.IMAGES_BY_DATE_FOLDER, ContentDirectoryIDs.IMAGES_YEAR_PREFIX,
                ContentDirectoryIDs.IMAGES_MONTH_PREFIX, ContentDirectoryIDs.IMAGES_FOLDER),
        VIDEOS(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.DATA, MediaStore.Video.Media.DATE_TAKEN,
                MediaStore.Video.Media.DATE_MODIFIED, ContentDirectoryIDs.VIDEOS_BY_DATE_FOLDER, ContentDirectoryIDs.VIDEOS_YEAR_PREFIX,
                ContentDirectoryIDs.VIDEOS_MONTH_PREFIX, ContentDirectoryIDs.VIDEOS_FOLDER);

        final Uri uri;
        final String data;
        final String taken;
        final String modified;
        final ContentDirectoryIDs folder;
        final ContentDirectoryIDs yearPrefix;
        final ContentDirectoryIDs monthPrefix;
        final ContentDirectoryIDs parent;

        Kind(Uri uri, String data, String taken, String modified, ContentDirectoryIDs folder, ContentDirectoryIDs yearPrefix,
             ContentDirectoryIDs monthPrefix, ContentDirectoryIDs parent) {
            this.uri = uri;
            this.data = data;
            this.taken = taken;
            this.modified = modified;
            this.folder = folder;
            this.yearPrefix = yearPrefix;
            this.monthPrefix = monthPrefix;
            this.parent = parent;
        }
    }

    private final Kind kind;
    private final ZoneId zone;
    private final Locale locale;
    // a browser lives for one Browse: the count and the page read the media store once
    private List<MediaDates.Period> periods;

    public MediaByDateBrowser(Context context, Kind kind) {
        this(context, kind, ZoneId.systemDefault(), Locale.getDefault());
    }

    MediaByDateBrowser(Context context, Kind kind, ZoneId zone, Locale locale) {
        super(context);
        this.kind = kind;
        this.zone = zone;
        this.locale = locale;
    }

    // ---- which level an id is

    private boolean isFolder(String id) {
        return kind.folder.getId().equals(id);
    }

    private boolean isYear(String id) {
        return id.startsWith(kind.yearPrefix.getId()) && MediaDates.parseYear(id.substring(kind.yearPrefix.getId().length())) >= 0;
    }

    private boolean isMonth(String id) {
        return id.startsWith(kind.monthPrefix.getId()) && MediaDates.parseMonth(id.substring(kind.monthPrefix.getId().length())) != null;
    }

    // ---- the folders

    @Override
    public DIDLObject browseMeta(YaaccContentDirectory contentDirectory, String myId, long firstResult, long maxResults, SortCriterion[] orderby) {
        if (isFolder(myId)) {
            return new StorageFolder(myId, kind.parent.getId(), getContext().getString(R.string.by_date), "yaacc",
                    getSize(contentDirectory, myId), null);
        }
        if (isYear(myId)) {
            int year = MediaDates.parseYear(myId.substring(kind.yearPrefix.getId().length()));
            MediaDates.Period period = find(periodsOfFolder(contentDirectory), MediaDates.yearId(year));
            return period == null ? null : new StorageFolder(myId, kind.folder.getId(), period.name, "yaacc", months(contentDirectory, year).size(), null);
        }
        if (isMonth(myId)) {
            int[] month = MediaDates.parseMonth(myId.substring(kind.monthPrefix.getId().length()));
            MediaDates.Period period = find(months(contentDirectory, month[0]), MediaDates.monthId(month[0], month[1]));
            return period == null ? null : new StorageFolder(myId, kind.yearPrefix.getId() + MediaDates.yearId(month[0]), period.name, "yaacc",
                    period.count, null);
        }
        return null; // an id that is not one of ours
    }

    @Override
    public Integer getSize(YaaccContentDirectory contentDirectory, String myId) {
        if (isFolder(myId)) {
            return periodsOfFolder(contentDirectory).size();
        }
        if (isYear(myId)) {
            return months(contentDirectory, MediaDates.parseYear(myId.substring(kind.yearPrefix.getId().length()))).size();
        }
        if (isMonth(myId)) {
            return count(contentDirectory, monthSelection(myId), monthArguments(myId));
        }
        return 0;
    }

    @Override
    public List<Container> browseContainer(YaaccContentDirectory contentDirectory, String myId, long firstResult, long maxResults,
                                           SortCriterion[] orderby) {
        List<MediaDates.Period> periods;
        String idPrefix;
        String parentId = myId;
        if (isFolder(myId)) {
            periods = periodsOfFolder(contentDirectory);
            idPrefix = kind.yearPrefix.getId();
        } else if (isYear(myId)) {
            periods = months(contentDirectory, MediaDates.parseYear(myId.substring(kind.yearPrefix.getId().length())));
            idPrefix = kind.monthPrefix.getId();
        } else {
            return new ArrayList<>(); // a month holds files, no folders
        }
        List<Container> all = new ArrayList<>();
        for (MediaDates.Period period : periods) {
            all.add(new StorageFolder(idPrefix + period.id, parentId, period.name, "yaacc", period.count, null));
        }
        // newest first (the ids sort by date); a client may ask for the order of the names instead
        Map<String, Function<DIDLObject, String>> accessors = new HashMap<>();
        accessors.put(SortSupport.PROPERTY_TITLE, MediaGalleries::titleKey);
        Comparator<DIDLObject> newestFirst = (a, b) -> b.getId().compareTo(a.getId());
        all.sort(SortSupport.toComparator(orderby, accessors, newestFirst));
        return MediaGalleries.page(all, firstResult, maxResults);
    }

    // ---- the files of a month

    @Override
    public List<? extends Item> browseItem(YaaccContentDirectory contentDirectory, String myId, long firstResult, long maxResults,
                                           SortCriterion[] orderby) {
        List<Item> result = new ArrayList<>();
        if (!isMonth(myId) || maxResults <= 0) {
            return result;
        }
        Map<String, String> columnMap = new HashMap<>();
        columnMap.put(SortSupport.PROPERTY_TITLE, MediaStore.MediaColumns.DISPLAY_NAME);
        columnMap.put(SortSupport.PROPERTY_DATE, kind.taken);
        // the files of a month in the order of their date, the oldest first, unless the client asks for another order
        String sortOrder = SortSupport.toMediaStoreSortOrder(orderby, columnMap, kind.taken + " ASC, " + MediaStore.MediaColumns.DISPLAY_NAME + " ASC");
        try (Cursor cursor = contentDirectory.getContext().getContentResolver().query(kind.uri, itemProjection(), monthSelection(myId),
                monthArguments(myId).toArray(new String[0]), sortOrder)) {
            if (cursor == null || !cursor.moveToPosition((int) Math.min(Math.max(0, firstResult), Integer.MAX_VALUE))) {
                return result;
            }
            do {
                result.add(item(contentDirectory, cursor, myId));
            } while (result.size() < maxResults && cursor.moveToNext());
        }
        return result;
    }

    private String[] itemProjection() {
        return kind == Kind.IMAGES
                ? new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.SIZE, MediaStore.Images.Media.DATE_TAKEN}
                : new String[]{MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATE_ADDED};
    }

    @SuppressLint("Range")
    private Item item(YaaccContentDirectory contentDirectory, Cursor cursor, String parentId) {
        String id = cursor.getString(cursor.getColumnIndex(MediaStore.MediaColumns._ID));
        String name = cursor.getString(cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME));
        long size = cursor.getLong(cursor.getColumnIndex(MediaStore.MediaColumns.SIZE));
        String mimeTypeString = cursor.getString(cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE));
        MimeType mimeType = mimeTypeString == null || mimeTypeString.isEmpty()
                ? MimeType.valueOf("application/octet-stream") : MimeType.valueOf(mimeTypeString);
        // file parameter only needed for media players which decide the ability of playing a file by the file extension
        String uri = getUriString(contentDirectory, id, mimeType, name, null);
        if (kind == Kind.IMAGES) {
            String takenText = cursor.getString(cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN));
            Long taken = takenText != null ? Long.valueOf(takenText) : null;
            String thumbnail = "http://" + contentDirectory.getIpAddress() + ":" + YaaccUpnpServerService.PORT + "/thumb/" + id;
            Photo photo = createPhoto(ContentDirectoryIDs.IMAGE_ALL_PREFIX.getId() + id, parentId, name, "", false, mimeType, uri, size,
                    thumbnail, taken);
            return photo;
        }
        String duration = contentDirectory.formatDuration(cursor.getString(cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)));
        // MediaStore.Video.Media.DATE_ADDED is SECONDS since epoch
        long addedSeconds = cursor.getLong(cursor.getColumnIndex(MediaStore.Video.VideoColumns.DATE_ADDED));
        String date = SortSupport.formatEpochMillisAsDate(addedSeconds * 1000L);
        return createItem(ContentDirectoryIDs.VIDEO_PREFIX.getId() + id, parentId, name, "", false, mimeType, uri, size, duration, date);
    }

    // ---- the media store

    private String mediaPathSelection() {
        return "(" + makeLikeClause(kind.data, getMediaPathes().size()) + ")";
    }

    private List<String> mediaPathArguments() {
        return getMediaPathesForLikeClause();
    }

    private String monthSelection(String monthId) {
        return mediaPathSelection() + " AND " + MediaDates.selection(kind.taken, kind.modified);
    }

    private List<String> monthArguments(String monthId) {
        int[] month = MediaDates.parseMonth(monthId.substring(kind.monthPrefix.getId().length()));
        MediaDates.Period period = MediaDates.month(month[0], month[1], 0, zone, locale);
        List<String> args = new ArrayList<>(mediaPathArguments());
        args.addAll(MediaDates.selectionArguments(period.fromMillis, period.toMillis));
        return args;
    }

    private int count(YaaccContentDirectory contentDirectory, String selection, List<String> selectionArgs) {
        try (Cursor cursor = contentDirectory.getContext().getContentResolver().query(kind.uri, new String[]{MediaStore.MediaColumns._ID},
                selection, selectionArgs.toArray(new String[0]), null)) {
            return cursor == null ? 0 : cursor.getCount();
        }
    }

    /** The years that have files in the media paths, newest first. */
    private List<MediaDates.Period> periodsOfFolder(YaaccContentDirectory contentDirectory) {
        if (periods == null) {
            periods = MediaDates.years(readDates(contentDirectory, mediaPathSelection(), mediaPathArguments()), zone);
        }
        return periods;
    }

    /** The months of a year that have files, newest first. */
    private List<MediaDates.Period> months(YaaccContentDirectory contentDirectory, int year) {
        MediaDates.Period range = MediaDates.year(year, 0, zone);
        List<String> args = new ArrayList<>(mediaPathArguments());
        args.addAll(MediaDates.selectionArguments(range.fromMillis, range.toMillis));
        return MediaDates.months(readDates(contentDirectory, mediaPathSelection() + " AND " + MediaDates.selection(kind.taken, kind.modified), args),
                year, zone, locale);
    }

    private static MediaDates.Period find(List<MediaDates.Period> periods, String id) {
        for (MediaDates.Period period : periods) {
            if (period.id.equals(id)) {
                return period;
            }
        }
        return null;
    }

    /** The dates of the files that match, in milliseconds (see {@link MediaDates#effectiveMillis}). */
    @SuppressLint("Range")
    private long[] readDates(YaaccContentDirectory contentDirectory, String selection, List<String> selectionArgs) {
        String[] projection = {kind.taken, kind.modified};
        try (Cursor cursor = contentDirectory.getContext().getContentResolver().query(kind.uri, projection, selection,
                selectionArgs.toArray(new String[0]), null)) {
            if (cursor == null || !cursor.moveToFirst()) {
                return new long[0];
            }
            long[] dates = new long[cursor.getCount()];
            int n = 0;
            int takenColumn = cursor.getColumnIndex(kind.taken);
            int modifiedColumn = cursor.getColumnIndex(kind.modified);
            do {
                if (n == dates.length) {
                    dates = java.util.Arrays.copyOf(dates, n * 2);
                }
                dates[n++] = MediaDates.effectiveMillis(cursor.getLong(takenColumn), cursor.getLong(modifiedColumn), 0L);
            } while (cursor.moveToNext());
            return java.util.Arrays.copyOf(dates, n);
        }
    }
}
