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

import org.fourthline.cling.support.model.DIDLContent;
import org.fourthline.cling.support.model.DIDLObject;
import org.fourthline.cling.support.model.container.Container;
import org.fourthline.cling.support.model.item.Item;

import java.util.HashSet;
import java.util.Set;

/**
 * Loads all the children of a folder page after page (owner, 2026-12-02): a server answers a Browse with a page of at most what it
 * wants, often less than asked for (many cap at a few hundred), so the end of the folder is a page with nothing in it, not a short page.
 * Playing a folder needs every child, not the first batch that the screen showed. Pure logic: the page source is injected.
 */
public final class ChildPager {
    private ChildPager() {
    }

    /** Asks for one page of the children. */
    public interface PageSource {
        /**
         * @param first the number of children to skip
         * @param count how many to ask for at most
         * @return the page, empty at the end of the folder; null if the request failed
         */
        DIDLContent page(long first, long count);
    }

    /** What was loaded and how it ended. */
    public static final class Result {
        private final DIDLContent content;
        private final boolean failed;
        private final boolean truncated;

        Result(DIDLContent content, boolean failed, boolean truncated) {
            this.content = content;
            this.failed = failed;
            this.truncated = truncated;
        }

        /** Everything loaded, in the order of the pages; never null. */
        public DIDLContent getContent() {
            return content;
        }

        /** True if a request failed: the content is what came before. */
        public boolean isFailed() {
            return failed;
        }

        /** True if the folder has more children than the limit allowed to load. */
        public boolean isTruncated() {
            return truncated;
        }
    }

    /**
     * Loads the children from {@code start} on, page after page, until the folder ends, a request fails or {@code limit} children are loaded.
     *
     * @param pageSize how many children one request asks for (at least 1)
     * @param limit    the most children to load in total (at least 1)
     */
    public static Result loadAll(PageSource source, long start, long pageSize, long limit) {
        long size = Math.max(1, pageSize);
        long max = Math.max(1, limit);
        DIDLContent all = new DIDLContent();
        Set<String> known = new HashSet<>();
        long first = Math.max(0, start);
        long loaded = 0;
        while (true) {
            long want = Math.min(size, max - loaded);
            if (want <= 0) {
                // the limit is reached: there is more only if the next page is not empty
                DIDLContent more = source.page(first, 1);
                return new Result(all, more == null, more != null && more.getCount() > 0);
            }
            DIDLContent page = source.page(first, want);
            if (page == null) {
                return new Result(all, true, false);
            }
            long returned = page.getCount();
            if (returned == 0) {
                return new Result(all, false, false);
            }
            long added = 0;
            for (Container container : page.getContainers()) {
                if (known.add(container.getId())) {
                    all.addContainer(container);
                    added++;
                }
            }
            for (Item item : page.getItems()) {
                if (known.add(item.getId())) {
                    all.addItem(item);
                    added++;
                }
            }
            if (added == 0) {
                // a server that ignores where the page starts would answer the same page for ever
                return new Result(all, false, false);
            }
            loaded += returned;
            first += returned;
        }
    }

    /** The number of children of a loaded content: its containers and its items. */
    public static long count(DIDLContent content) {
        long count = 0;
        for (DIDLObject ignored : content.getContainers()) {
            count++;
        }
        return count + content.getItems().size();
    }
}
