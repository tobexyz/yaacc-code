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
package de.yaacc.imageviewer;

import android.view.KeyEvent;

/**
 * What the keys of a remote control do on the picture viewer. The viewer has no view that takes the focus, so the arrow keys never reach a
 * button or the pager; the screen asks these rules (issue 350).
 */
final class ImageViewerKeys {
    private ImageViewerKeys() {
    }

    /** what the screen does for a key: whether it was used, whether the controls show, and the step of the pager (-1, 0, 1) */
    static final class Action {
        final boolean handled;
        final boolean showControls;
        final int step;

        Action(boolean handled, boolean showControls, int step) {
            this.handled = handled;
            this.showControls = showControls;
            this.step = step;
        }
    }

    /** @param severalPictures a single picture has nothing to page to, the key still shows the controls */
    static Action of(int keyCode, boolean severalPictures) {
        int delta = pageDelta(keyCode);
        boolean controls = showsControls(keyCode);
        return new Action(controls || delta != 0, controls, severalPictures ? delta : 0);
    }

    /** @return -1 for the previous picture, 1 for the next one, 0 when the key does not page */
    static int pageDelta(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                return -1;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                return 1;
            default:
                return 0;
        }
    }

    /** @return true when the key shows the controls (the viewer hides them after a while) */
    static boolean showsControls(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return true;
            default:
                return false;
        }
    }
}
