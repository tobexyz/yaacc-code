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

/**
 * The card grid of the content list takes the height of the list into account (issue 350): the fragment asks {@link CardGridSpanCount#targetCardWidthPx} with the
 * height of the list and the font scale, and recomputes the span count when the height changes, not only the width (a rotation, the split screen or a footer that
 * comes and goes change the height). The fragment is not created on the JVM, so the wiring is read from the source (comments stripped).
 */
public class CardGridFitsHeightGuardTest {

    private static String code() throws Exception {
        File file = new File("src/main/java/de/yaacc/browser/ContentListFragment.java");
        assertTrue("missing " + file.getAbsolutePath(), file.isFile());
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    @Test
    public void theTargetCardWidthComesFromTheHeightOfTheListAndTheFontScale() throws Exception {
        String code = code();
        assertTrue(code.contains("CardGridSpanCount.targetCardWidthPx("));
        assertTrue("the height of the list", code.contains("contentList.getHeight()"));
        assertTrue("the font scale", code.contains("getConfiguration().fontScale"));
        assertTrue("no fixed 160dp any more", !code.contains("TARGET_CARD_WIDTH_DP"));
    }

    @Test
    public void theSpanCountIsComputedAgainWhenOnlyTheHeightChanges() throws Exception {
        String code = code();
        assertTrue(code.contains("newHeight == oldHeight"));
        assertTrue(code.contains("oldBottom - oldTop"));
    }
}
