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
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import de.yaacc.fcast.discovery.FCastDirectory;

/**
 * Issue 355: the classic receivers tab started no search for FCast receivers and Sendspin players and listened to no directory,
 * because only the new layout's page and the device sheet did ({@code ReceiverLiveUpdates}). This guard finds <b>every fragment of the
 * browser package that lists receiver rows</b> and fails when one of them does not follow all three kinds of live sources (Snapcast,
 * FCast, Sendspin), so that a screen can not lose one silently, and a new kind of receiver can not be added to one list only.
 * Plain JVM: the sources are read from the module directory, comments are stripped.
 */
public class ReceiverRowsLiveSourcesGuardTest {

    private static final File BROWSER = new File("src/main/java/de/yaacc/browser");

    /** The classes that start the three kinds of live sources: the new layout and the sheet use the first, the classic tab the second. */
    private static final List<String> HOLDERS = Arrays.asList("ReceiverLiveUpdates", "ReceiverTabLiveSources");

    private static final List<String> KINDS = Arrays.asList("SnapcastLiveSource", "FCastLiveSource", "SendspinLiveSource");

    /** What makes a fragment a screen with receiver rows. */
    private static final List<String> ROW_ADAPTERS = Arrays.asList("BrowseReceiverDeviceAdapter", "DeviceSheetAdapter", "ReceiverRowBinder");

    private static final Pattern FRAGMENT = Pattern.compile("\\bclass\\s+\\w+\\s+extends\\s+\\w*Fragment\\b");

    private static String code(File file) throws Exception {
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    private static boolean refersTo(String code, String name) {
        return Pattern.compile("\\b" + Pattern.quote(name) + "\\b").matcher(code).find();
    }

    @Test
    public void everyFragmentWithReceiverRowsStartsTheLiveSources() throws Exception {
        File[] files = BROWSER.listFiles();
        assertTrue("missing " + BROWSER.getAbsolutePath(), files != null);
        List<String> screens = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        for (File file : files) {
            if (!file.getName().endsWith(".java")) {
                continue;
            }
            String code = code(file);
            if (!FRAGMENT.matcher(code).find()) {
                continue;
            }
            boolean listsReceivers = false;
            for (String adapter : ROW_ADAPTERS) {
                listsReceivers |= refersTo(code, adapter);
            }
            if (!listsReceivers) {
                continue;
            }
            String name = file.getName().replace(".java", "");
            screens.add(name);
            boolean started = false;
            for (String holder : HOLDERS) {
                started |= refersTo(code, holder);
            }
            if (!started) {
                failures.add(name + " lists receivers but starts none of " + HOLDERS);
            }
        }
        // the screens that are known today: a rename or a move must be a decision, not a silent loss of the guard
        assertTrue("the receiver screens were not found: " + screens, screens.containsAll(
                Arrays.asList("ReceiverListFragment", "DeviceSheetFragment")));
        assertEquals(failures.toString(), 0, failures.size());
    }

    @Test
    public void theHoldersStartAllThreeKindsOfSources() throws Exception {
        for (String holder : HOLDERS) {
            String code = code(new File(BROWSER, holder + ".java"));
            for (String kind : KINDS) {
                if (!refersTo(code, kind) && !refersTo(code, kind.replace("LiveSource", "")) ) {
                    throw new AssertionError(holder + " does not start " + kind);
                }
            }
        }
    }

    @Test
    public void theClassicTabStartsItsSourcesThroughTheHolderInOnResumeAndOnPause() throws Exception {
        String code = code(new File(BROWSER, "ReceiverListFragment.java"));
        assertTrue(refersTo(code, "ReceiverTabLiveSources"));
        assertTrue("the tab must not hold one source by itself any more", !refersTo(code, "SnapcastLiveSource"));
        assertTrue(Pattern.compile("(?s)void\\s+onResume\\s*\\(\\)\\s*\\{.*?\\.start\\(\\)").matcher(code).find());
        assertTrue(Pattern.compile("(?s)void\\s+onPause\\s*\\(\\)\\s*\\{.*?\\.stop\\(\\)").matcher(code).find());
    }

    /** The pages of the gate come back to where they were after tabs that start and stop again and again (A5). */
    @Test
    public void startingAndStoppingTheTabManyTimesLeavesNoPageOpen() {
        final int[] pages = {0};
        final int[] listeners = {0};
        FCastLiveSource.Hub hub = new FCastLiveSource.Hub() {
            @Override
            public void pageStarted() {
                pages[0]++;
            }

            @Override
            public void pageStopped() {
                pages[0]--;
            }

            @Override
            public void addChangeListener(FCastDirectory.Listener listener) {
                listeners[0]++;
            }

            @Override
            public void removeChangeListener(FCastDirectory.Listener listener) {
                listeners[0]--;
            }
        };
        final FCastLiveSource live = new FCastLiveSource(hub, new Coalescer.Poster() {
            @Override
            public void postDelayed(Runnable runnable, long delayMillis) {
            }

            @Override
            public void removeCallbacks(Runnable runnable) {
            }
        }, new Runnable() {
            @Override
            public void run() {
            }
        });
        ReceiverTabLiveSources tab = new ReceiverTabLiveSources(Arrays.<ReceiverTabLiveSources.Source>asList(new ReceiverTabLiveSources.Source() {
            @Override
            public void start() {
                live.start();
            }

            @Override
            public void stop() {
                live.stop();
            }
        }));
        for (int i = 0; i < 20; i++) {
            tab.start();
            tab.start();
            assertEquals(1, pages[0]);
            assertEquals(1, listeners[0]);
            tab.stop();
            tab.stop();
            assertEquals(0, pages[0]);
            assertEquals(0, listeners[0]);
        }
    }
}
