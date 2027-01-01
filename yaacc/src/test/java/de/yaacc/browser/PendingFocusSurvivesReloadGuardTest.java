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
 * A second load of the same folder (the page is shown, then resumed) must not drop the remote control focus that waits in the adapter (issue 350, found by
 * the D-pad test): {@code populateItemList} takes the waiting request, reason and position, back from the adapter before it cancels the load, and hands it over
 * again. The fragment is not created on the JVM, so the wiring is read from the source (comments stripped); the decision itself is tested in
 * {@link FocusAutoStartTest}.
 */
public class PendingFocusSurvivesReloadGuardTest {

    private static String populateItemList() throws Exception {
        File file = new File("src/main/java/de/yaacc/browser/ContentListFragment.java");
        assertTrue("missing " + file.getAbsolutePath(), file.isFile());
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        String code = text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
        int start = code.indexOf("public void populateItemList(boolean clear)");
        assertTrue("populateItemList not found", start >= 0);
        return code.substring(start, code.indexOf("public void showLoading", start));
    }

    @Test
    public void theWaitingReasonAndPositionAreTakenBackBeforeTheLoadIsCancelled() throws Exception {
        String code = populateItemList();
        int keep = code.indexOf("keepsAdapterFocus(pendingFocusReason, bItemAdapter.hasPendingFocus())");
        int cancel = code.indexOf("bItemAdapter.cancelRunningTasks()");
        assertTrue("the decision", keep >= 0);
        assertTrue("before the cancel (which wipes the adapter's request)", cancel > keep);
        assertTrue("reason", code.contains("pendingFocusReason = bItemAdapter.pendingFocusReason();"));
        assertTrue("position", code.contains("pendingFocusPosition = bItemAdapter.pendingFocusRestorePosition();"));
    }

    @Test
    public void theRequestIsHandedOverAgainBeforeTheLoadStarts() throws Exception {
        String code = populateItemList();
        int handOver = code.indexOf("handOverPendingFocus();");
        assertTrue(handOver > code.indexOf("pendingFocusReason = bItemAdapter.pendingFocusReason();"));
        assertTrue(handOver < code.indexOf("bItemAdapter.loadMore();"));
    }
}
