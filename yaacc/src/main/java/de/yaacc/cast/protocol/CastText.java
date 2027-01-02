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

import de.yaacc.fcast.protocol.FCastText;

/**
 * What a Cast device says is untrusted text (issue 372): control characters and invisible marks out, cut by code points, before it reaches a view or the log. The
 * rules are the ones of {@link FCastText}, which are pure and not specific to FCast.
 */
public final class CastText {
    /** Names of devices and applications, titles. */
    public static final int MAX_NAME = 60;
    /** Reasons and error texts. */
    public static final int MAX_REASON = 200;
    /** URLs and MIME types. */
    public static final int MAX_URL = 2048;
    /** Title, artist and album written into a LOAD (a device shows them, and the message must stay small). */
    public static final int MAX_METADATA = 200;

    private CastText() {
    }

    public static String clean(String text, int maxCodePoints) {
        return FCastText.clean(text, maxCodePoints);
    }

    public static double clamp(double value, double min, double max) {
        return FCastText.clamp(value, min, max);
    }

    /** Is the body safe for the platform's lenient JSON parser (strict scan, nesting limit)? */
    public static boolean isAcceptableJson(String body) {
        return body != null && FCastText.isAcceptableJson(body);
    }
}
