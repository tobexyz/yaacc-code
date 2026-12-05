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
 * The landscape layout of the content page (issue 350): the same header row as portrait (back, path, buttons), the list in the full width, and the
 * footer (classic layout) in one row. Plain JVM: the resource files are read from the module directory Gradle runs unit tests in.
 */
public class ContentListLandscapeLayoutTest {

    private static String read(String relativePath) throws Exception {
        File file = new File(relativePath);
        assertTrue("missing " + file.getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static final String LAND = "src/main/res/layout-land/fragment_content_list.xml";
    private static final String PORTRAIT = "src/main/res/layout/fragment_content_list.xml";
    private static final String[] BUTTONS = {"contentListBackButton", "contentListServersButton", "contentListSearchButton",
            "contentListSortByNameButton", "contentListSortByDateButton", "contentListViewModeToggle"};

    /** The start tag of the view with this id. */
    private static String tag(String xml, String id) {
        Matcher m = Pattern.compile("<[\\w.]+\\s[^<>]*@\\+id/" + id + "\"[^<>]*>", Pattern.DOTALL).matcher(xml);
        assertTrue(id + " is in the layout", m.find());
        return m.group();
    }

    @Test
    public void theListHasTheFullWidthAndNoSidePanelIsLeft() throws Exception {
        String xml = read(LAND);
        assertTrue(tag(xml, "contentList").contains("android:layout_width=\"match_parent\""));
        assertFalse("no weighted columns: the list is not squeezed into two thirds", xml.contains("android:layout_weight=\"2\""));
        assertFalse(xml.contains("android:orientation=\"horizontal\"\n    android:baselineAligned=\"false\""));
    }

    @Test
    public void everyButtonIsInTheHeaderRowAtLeast48dpAndLeadsDownToTheList() throws Exception {
        String xml = read(LAND);
        assertTrue(xml.contains("android:id=\"@+id/contentListHeaderRow\""));
        for (String id : BUTTONS) {
            String tag = tag(xml, id);
            assertTrue(id + " is 48dp wide", tag.contains("android:layout_width=\"48dp\""));
            assertTrue(id + " is 48dp high", tag.contains("android:layout_height=\"48dp\""));
            assertTrue(id + " leads down to the list", tag.contains("android:nextFocusDown=\"@id/contentList\""));
            assertTrue(id + " shows the focus ring", tag.contains("@drawable/focus_ring"));
        }
    }

    @Test
    public void thePathStandsBesideTheBackButtonAndEndsBeforeTheButtons() throws Exception {
        String path = tag(read(LAND), "contentListCurrentFolderName");
        assertTrue(path.contains("android:layout_toStartOf=\"@id/contentListSortToggle\""));
        assertTrue(path.contains("android:maxLines=\"1\""));
        assertTrue(path.contains("android:ellipsize=\"start\""));
    }

    @Test
    public void landscapeNeedsTheSameMarginForThePathAsPortrait() throws Exception {
        String land = read("src/main/res/values-land/dimens.xml");
        assertFalse("the path clears the back button in landscape as well", land.contains("folder_name_margin_start_with_back"));
    }

    @Test
    public void theFooterOfTheClassicLayoutIsOneRowAndTheContainerStillCollapses() throws Exception {
        String xml = read(LAND);
        assertTrue(tag(xml, "contentListBottomBar").contains("android:layout_alignParentBottom=\"true\""));
        String row = tag(xml, "contentListCurrentRow");
        assertTrue(row.contains("android:orientation=\"horizontal\""));
        // the provider and the receivers share the row, each half of the width
        for (String id : new String[]{"contentListCurrentProvider", "contentListCurrentReceivers"}) {
            String t = tag(xml, id);
            assertTrue(id, t.contains("android:layout_width=\"0dp\"") && t.contains("android:layout_weight=\"1\""));
        }
        assertEquals("every view the fragment looks up by id is declared once", 1, count(xml, "@+id/contentListBottomSeperator\""));
    }

    @Test
    public void landscapeAndPortraitDeclareTheSameViews() throws Exception {
        String land = read(LAND);
        String portrait = read(PORTRAIT);
        for (String id : new String[]{"contentList", "contentListProgressBar", "contentListCurrentFolderName", "contentListCurrentProvider",
                "contentListCurrentReceivers", "contentListBottomSeperator", "contentListTopSeperator", "contentListSortToggle",
                "contentListHeaderRow"}) {
            assertEquals(id, count(portrait, "@+id/" + id + "\""), count(land, "@+id/" + id + "\""));
        }
    }

    private static int count(String text, String what) {
        int n = 0;
        for (int i = text.indexOf(what); i >= 0; i = text.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }
}
