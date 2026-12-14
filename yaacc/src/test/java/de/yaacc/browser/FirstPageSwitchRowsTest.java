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

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Every layout of the first page ({@code fragment_server_root.xml} of the new layout, {@code fragment_server_list.xml} of the classic one; portrait and landscape) must have every view that
 * {@link SendspinSwitchBar} and {@link SnapcastSwitchBar} look up. Until 2026-12-14 the classic layout had none of them and the bars were silently null there; a third layout
 * (or a rename of an id) must not lose the switches again without a failing test. Plain JVM: the Java sources and the layouts are read from the module directory.
 */
public class FirstPageSwitchRowsTest {

    private static final File MAIN = new File("src/main");
    /** Both layouts of the first page, in portrait and in landscape (the landscape files replace the portrait ones, so they need the views too). */
    private static final List<String> LAYOUTS = Arrays.asList("res/layout/fragment_server_root.xml", "res/layout/fragment_server_list.xml",
            "res/layout-land/fragment_server_root.xml", "res/layout-land/fragment_server_list.xml");
    private static final List<String> BARS = Arrays.asList("SendspinSwitchBar", "SnapcastSwitchBar");

    private static String read(String relativePath) throws Exception {
        File file = new File(MAIN, relativePath);
        assertTrue("missing " + file.getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** The ids that a bar looks up: every {@code R.id.name} of its code. */
    private static Set<String> idsOf(String bar) throws Exception {
        String code = read("java/de/yaacc/browser/" + bar + ".java").replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
        Set<String> ids = new LinkedHashSet<>();
        Matcher m = Pattern.compile("\\bR\\.id\\.(\\w+)").matcher(code);
        while (m.find()) {
            ids.add(m.group(1));
        }
        return ids;
    }

    @Test
    public void everyViewTheSwitchBarsLookUpIsInBothLayoutsOfTheFirstPage() throws Exception {
        for (String bar : BARS) {
            Set<String> ids = idsOf(bar);
            assertTrue(bar + " looks up at least the row, the switch and the gear: " + ids, ids.size() >= 3);
            for (String layout : LAYOUTS) {
                String xml = read(layout);
                for (String id : ids) {
                    assertTrue(layout + " has no @+id/" + id + " that " + bar + " looks up", xml.contains("@+id/" + id));
                }
            }
        }
    }
}
