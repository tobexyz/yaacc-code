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
package de.yaacc.player;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The service registers its broadcast receiver once, when it is started, so it unregisters it when it is destroyed: not when a client unbinds (the
 * service goes on and its players still send the "next item" broadcasts) and not never (the system logged IntentReceiverLeaked).
 */
public class PlayerServiceReceiverGuardTest {

    private static String source() throws IOException {
        return new String(Files.readAllBytes(new File("src/main/java/de/yaacc/player/PlayerService.java").toPath()), StandardCharsets.UTF_8);
    }

    /** The text of the method that starts at {@code signature} up to the next method of the same indentation. */
    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(signature + " is there", start >= 0);
        int end = source.indexOf("\n    }\n", start);
        return source.substring(start, end < 0 ? source.length() : end);
    }

    @Test
    public void onDestroyUnregistersTheReceiver() throws IOException {
        assertTrue(methodBody(source(), "public void onDestroy()").contains("playerServiceBroadcastReceiver.unregisterReceiver()"));
    }

    @Test
    public void unbindingDoesNotTakeTheReceiverAway() throws IOException {
        String source = source();
        if (source.contains("public boolean onUnbind(")) {
            assertFalse(methodBody(source, "public boolean onUnbind(").contains("unregisterReceiver"));
        }
    }
}
