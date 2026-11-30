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
package de.yaacc.sendspin.client;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * A tap is handled on the main thread, which must not write to a socket (Android throws {@code NetworkOnMainThreadException}: the app
 * crashed when the pairing window of the code pairing was opened with the button). The entry points that a tap reaches and that write to
 * the connection go through {@code CommandThread}.
 */
public class NoNetworkOnMainThreadGuardTest {

    private static String body(String relativePath, String signature) throws Exception {
        File file = new File("src/main/java/de/yaacc/" + relativePath);
        if (!file.isFile()) {
            file = new File("yaacc/" + file.getPath());
        }
        String source = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        int at = source.indexOf(signature);
        assertTrue("no method " + signature, at >= 0);
        int open = source.indexOf('{', at);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            if (source.charAt(i) == '{') {
                depth++;
            } else if (source.charAt(i) == '}' && --depth == 0) {
                return source.substring(open, i + 1);
            }
        }
        throw new AssertionError("unbalanced " + signature);
    }

    @Test
    public void openingThePairingWindowWritesOffTheMainThread() throws Exception {
        String body = body("sendspin/client/CodePairingSlot.java", "public void onWindowOpened()");
        assertTrue("the window is opened by a tap: the init message is a write", body.contains("CommandThread.run("));
    }
}
