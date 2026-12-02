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
package de.yaacc.upnp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.fourthline.cling.support.model.DIDLContent;
import org.fourthline.cling.support.model.container.StorageFolder;
import org.fourthline.cling.support.model.item.Photo;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Loading a whole folder page after page, also from a server that gives less than asked (owner, 2026-12-02: 3000 images, 50 were played). */
public class ChildPagerTest {

    private static DIDLContent photos(int from, int count) {
        DIDLContent content = new DIDLContent();
        for (int i = from; i < from + count; i++) {
            content.addItem(new Photo("p" + i, "folder", "photo " + i, "", null));
        }
        return content;
    }

    /** A folder of {@code total} photos on a server that returns at most {@code serverCap} per request. */
    private static ChildPager.PageSource folder(int total, int serverCap, List<long[]> asked) {
        return (first, count) -> {
            asked.add(new long[]{first, count});
            int n = (int) Math.max(0, Math.min(Math.min(count, serverCap), total - first));
            return photos((int) first, n);
        };
    }

    @Test
    public void aFolderOfThreeThousandIsLoadedWholeFromAServerThatGivesAtMostNineHundredNinetyNine() {
        List<long[]> asked = new ArrayList<>();

        ChildPager.Result result = ChildPager.loadAll(folder(3000, 999, asked), 0, 1000, 10_000);

        assertEquals(3000, result.getContent().getItems().size());
        assertFalse(result.isFailed());
        assertFalse(result.isTruncated());
        assertEquals("the pages follow each other without a gap", 999L, asked.get(1)[0]);
        assertEquals("a short page is not the end", 1998L, asked.get(2)[0]);
    }

    @Test
    public void theItemsKeepTheOrderOfTheServer() {
        ChildPager.Result result = ChildPager.loadAll(folder(250, 100, new ArrayList<>()), 0, 100, 10_000);

        assertEquals("p0", result.getContent().getItems().get(0).getId());
        assertEquals("p249", result.getContent().getItems().get(249).getId());
    }

    @Test
    public void theLoadStartsWhereTheScreenStopped() {
        List<long[]> asked = new ArrayList<>();

        ChildPager.Result result = ChildPager.loadAll(folder(120, 50, asked), 50, 50, 10_000);

        assertEquals(70, result.getContent().getItems().size());
        assertEquals("p50", result.getContent().getItems().get(0).getId());
        assertEquals(50L, asked.get(0)[0]);
    }

    @Test
    public void anEmptyFolderAndAFolderAlreadyLoadedGiveNothing() {
        assertEquals(0, ChildPager.loadAll(folder(0, 50, new ArrayList<>()), 0, 50, 100).getContent().getCount());
        assertEquals(0, ChildPager.loadAll(folder(50, 50, new ArrayList<>()), 50, 50, 100).getContent().getCount());
    }

    @Test
    public void theLimitStopsTheLoadAndSaysThatThereIsMore() {
        List<long[]> asked = new ArrayList<>();

        ChildPager.Result result = ChildPager.loadAll(folder(3000, 999, asked), 0, 1000, 1500);

        assertEquals(1500, result.getContent().getItems().size());
        assertTrue(result.isTruncated());
        assertFalse(result.isFailed());
        for (long[] request : asked) {
            assertTrue("no page is asked for beyond the limit", request[0] + request[1] <= 1501);
        }
    }

    @Test
    public void aFolderThatEndsExactlyAtTheLimitIsNotTruncated() {
        ChildPager.Result result = ChildPager.loadAll(folder(1000, 500, new ArrayList<>()), 0, 500, 1000);

        assertEquals(1000, result.getContent().getItems().size());
        assertFalse(result.isTruncated());
    }

    @Test
    public void aFailureInTheMiddleKeepsWhatWasLoadedAndSaysSo() {
        int[] calls = {0};
        ChildPager.PageSource source = (first, count) -> ++calls[0] == 3 ? null : photos((int) first, (int) count);

        ChildPager.Result result = ChildPager.loadAll(source, 0, 100, 10_000);

        assertTrue(result.isFailed());
        assertEquals(200, result.getContent().getItems().size());
    }

    @Test
    public void aFailureOfTheFirstPageIsAFailureWithNothing() {
        ChildPager.Result result = ChildPager.loadAll((first, count) -> null, 0, 100, 10_000);

        assertTrue(result.isFailed());
        assertEquals(0, result.getContent().getCount());
    }

    @Test
    public void aServerThatIgnoresWhereThePageStartsDoesNotLoopForEver() {
        int[] calls = {0};
        ChildPager.PageSource source = (first, count) -> {
            calls[0]++;
            return photos(0, 10); // always the same page
        };

        ChildPager.Result result = ChildPager.loadAll(source, 0, 10, 1_000_000);

        assertEquals(10, result.getContent().getItems().size());
        assertEquals(2, calls[0]);
    }

    @Test
    public void foldersAndItemsAreBothCounted() {
        DIDLContent content = new DIDLContent();
        content.addContainer(new StorageFolder("f1", "0", "folder", "", 0, null));
        content.addItem(new Photo("p1", "0", "photo", "", null));

        assertEquals(2, ChildPager.count(content));
    }

    @Test
    public void oddSizesAreRaisedToOne() {
        List<long[]> asked = new ArrayList<>();

        ChildPager.Result result = ChildPager.loadAll(folder(3, 10, asked), 0, 0, 0);

        assertEquals(1, result.getContent().getItems().size());
        assertTrue(result.isTruncated());
    }
}
