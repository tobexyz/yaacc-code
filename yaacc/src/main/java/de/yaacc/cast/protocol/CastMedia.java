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
package de.yaacc.cast.protocol;

/** One item to load into a media application (issue 372): the URL the device fetches by itself, its MIME type, and what the device may show about it. Immutable. */
public final class CastMedia {
    /** metadataType of the protocol: 0 generic, 1 movie, 3 music track, 4 photo. */
    static final int GENERIC = 0;
    static final int MOVIE = 1;
    static final int MUSIC = 3;
    static final int PHOTO = 4;

    private final String url;
    private final String contentType;
    private final int metadataType;
    private final String title;
    private final String artist;
    private final String album;
    private final String imageUrl;

    private CastMedia(String url, String contentType, int metadataType, String title, String artist, String album, String imageUrl) {
        this.url = url == null ? "" : url;
        this.contentType = contentType == null ? "" : contentType;
        this.metadataType = metadataType;
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.imageUrl = imageUrl;
    }

    public static CastMedia generic(String url, String contentType) {
        return new CastMedia(url, contentType, GENERIC, null, null, null, null);
    }

    public static CastMedia music(String url, String contentType, String title, String artist, String album, String imageUrl) {
        return new CastMedia(url, contentType, MUSIC, title, artist, album, imageUrl);
    }

    public static CastMedia video(String url, String contentType, String title) {
        return new CastMedia(url, contentType, MOVIE, title, null, null, null);
    }

    public static CastMedia picture(String url, String contentType, String title) {
        return new CastMedia(url, contentType, PHOTO, title, null, null, null);
    }

    public String url() {
        return url;
    }

    public String contentType() {
        return contentType;
    }

    int metadataType() {
        return metadataType;
    }

    String title() {
        return title;
    }

    String artist() {
        return artist;
    }

    String album() {
        return album;
    }

    String imageUrl() {
        return imageUrl;
    }
}
