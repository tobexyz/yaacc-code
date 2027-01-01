/*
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The rows of the server list that are one focus stop (a device, and a card of "Play from this device"): the row itself takes the focus and the click, the card inside
 * it must not be a second, nested focus stop. The D-pad test found the cards in the focus order of the screen that no key ever reaches (issue 350).
 * Plain JVM: the layout files are read from the module directory Gradle runs unit tests in.
 */
public class ListRowFocusLayoutTest {

    private static final String[] ROWS = {"browse_device_item", "browse_pick_item"};

    /** the file of the row in every layout directory that has one (layout, layout-land, ...): the landscape variant of a row is the one a TV or a tablet shows */
    private static java.util.List<String> variants(String name) {
        java.util.List<String> out = new java.util.ArrayList<>();
        File[] dirs = new File("src/main/res").listFiles();
        assertTrue("no res directory", dirs != null);
        for (File dir : dirs) {
            if (dir.getName().startsWith("layout") && new File(dir, name + ".xml").isFile()) {
                out.add(dir.getName());
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    private static String layout(String dirName, String name) throws Exception {
        File file = new File("src/main/res/" + dirName + "/" + name + ".xml");
        assertTrue("missing " + file.getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** the start tag of the first element of this name (the attributes between the name and the end of the tag) */
    private static String firstTag(String xml, String element) {
        Matcher m = Pattern.compile("<" + Pattern.quote(element) + "\\s[^<>]*>", Pattern.DOTALL).matcher(xml);
        assertTrue("no element " + element, m.find());
        return m.group();
    }

    @Test
    public void everyRowHasItsLandscapeAndPortraitVariantsChecked() {
        assertTrue(variants("browse_device_item").contains("layout"));
        assertTrue(variants("browse_pick_item").contains("layout"));
        assertTrue("the landscape variant of the pick row must be checked too", variants("browse_pick_item").contains("layout-land"));
    }

    @Test
    public void theRowIsTheFocusStopAndClickTarget() throws Exception {
        for (String name : ROWS) {
            for (String dir : variants(name)) {
                String root = firstTag(layout(dir, name), "LinearLayout");
                assertTrue(dir + "/" + name, root.contains("android:focusable=\"true\""));
                assertTrue(dir + "/" + name, root.contains("android:clickable=\"true\""));
            }
        }
    }

    @Test
    public void theCardInsideTheRowIsNoSecondFocusStop() throws Exception {
        for (String name : ROWS) {
            for (String dir : variants(name)) {
                String card = firstTag(layout(dir, name), "com.google.android.material.card.MaterialCardView");
                assertFalse(dir + "/" + name + ": the card must not take the focus on its own", card.contains("android:focusable=\"true\""));
                assertFalse(dir + "/" + name + ": the card must not take the click on its own", card.contains("android:clickable=\"true\""));
            }
        }
    }

    @Test
    public void thereIsOneCardPerRow() throws Exception {
        for (String name : ROWS) {
            for (String dir : variants(name)) {
                Matcher m = Pattern.compile("<com\\.google\\.android\\.material\\.card\\.MaterialCardView\\s").matcher(layout(dir, name));
                int cards = 0;
                while (m.find()) {
                    cards++;
                }
                assertEquals(dir + "/" + name, 1, cards);
            }
        }
    }
}
