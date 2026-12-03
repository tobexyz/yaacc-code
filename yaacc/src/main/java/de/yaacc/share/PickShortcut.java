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
package de.yaacc.share;

import java.util.Collection;

/**
 * When the receiver picker ("Play on...") is not needed: with exactly one receiver on offer the sink is clear, so the action starts
 * at once on it. Pure: the ids of the receivers the picker would list go in, the id to play on (or null) comes out.
 */
public final class PickShortcut {

    private PickShortcut() {
    }

    /**
     * @param offeredIds the ids of the receivers the picker would list for this content (duplicates are one receiver)
     * @return the one receiver's id, or null when there are none or several (the picker is shown)
     */
    public static String soleReceiver(Collection<String> offeredIds) {
        String sole = null;
        if (offeredIds == null) {
            return null;
        }
        for (String id : offeredIds) {
            if (id == null || id.isEmpty()) {
                continue;
            }
            if (sole != null && !sole.equals(id)) {
                return null;
            }
            sole = id;
        }
        return sole;
    }
}
