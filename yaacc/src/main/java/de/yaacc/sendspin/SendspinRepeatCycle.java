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
package de.yaacc.sendspin;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The repeat button of the sheet of a Sendspin server card (issue #325): it goes through the repeat modes that the server offers
 * ({@code repeat_off}, {@code repeat_all}, {@code repeat_one}, in this order), and the icon for repeat one is drawn only when there is
 * another way to repeat to tell it from; a single "on" mode is drawn as repeat all. Pure.
 */
public final class SendspinRepeatCycle {

    private final List<String> modes;

    private SendspinRepeatCycle(List<String> modes) {
        this.modes = modes;
    }

    /** @param supportedCommands the commands the server lists (null: none) */
    public static SendspinRepeatCycle of(Set<String> supportedCommands) {
        List<String> modes = new ArrayList<>();
        if (supportedCommands != null) {
            for (String mode : new String[]{"off", "all", "one"}) {
                if (supportedCommands.contains(commandOf(mode))) {
                    modes.add(mode);
                }
            }
        }
        return new SendspinRepeatCycle(modes);
    }

    /** The command that sets a mode ({@code off}, {@code all} or {@code one}). */
    public static String commandOf(String mode) {
        return "one".equals(mode) ? "repeat_one" : "all".equals(mode) ? "repeat_all" : "repeat_off";
    }

    /** True if there are at least two modes to go through. */
    public boolean available() {
        return modes.size() >= 2;
    }

    /** @return the mode after {@code current} (the first offered mode if the current one is not offered), or null if there is nothing to cycle */
    public String next(String current) {
        if (!available()) {
            return null;
        }
        int at = modes.indexOf(current);
        return modes.get(at < 0 ? 0 : (at + 1) % modes.size());
    }

    /** True if the icon of repeat one is drawn for this mode: it is repeat one, and repeat all is offered too. */
    public boolean showsOneIcon(String current) {
        return "one".equals(current) && modes.contains("all") && modes.contains("one");
    }
}
