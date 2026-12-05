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
package de.yaacc.browser;

import java.util.List;

/**
 * Which row gets the focus when a remote control (D-pad) is used (issue 350). Plain Java so that the rules are testable without a screen.
 * <p>
 * A folder that is shown again empties the list, the row that had the focus is gone, and Android moves the focus to the first focusable view of the
 * window (in landscape the back button of the left panel). The rules here say where the focus belongs instead.
 */
final class FocusTarget {

    /** Why a folder is shown now. */
    enum Reason {
        /** A folder (or the root of a server) was opened: its first row. */
        ENTER_FOLDER,
        /** The user went back: the row of the folder that was left, in the parent folder. */
        BACK_TO_FOLDER
    }

    private FocusTarget() {
    }

    /**
     * @param restorePosition the position of the folder that was left in the folder that is shown now (the Navigator keeps it), or -1
     * @param itemCount       the rows that are loaded
     * @return the row to focus, or -1 if there is none
     */
    static int inFolder(Reason reason, int restorePosition, int itemCount) {
        if (reason == null || itemCount <= 0) {
            return -1;
        }
        if (reason == Reason.ENTER_FOLDER || restorePosition < 0) {
            return 0;
        }
        return Math.min(restorePosition, itemCount - 1);
    }

    /**
     * @param serverIds    the ids of the servers in the order they are shown (an entry may be null)
     * @param lastServerId the server that was opened last, or null
     * @return the index of the server to focus (the one that was open, else the first), or -1 without servers
     */
    static int server(List<String> serverIds, String lastServerId) {
        if (serverIds == null || serverIds.isEmpty()) {
            return -1;
        }
        if (lastServerId != null) {
            int index = serverIds.indexOf(lastServerId);
            if (index >= 0) {
                return index;
            }
        }
        return 0;
    }
}
