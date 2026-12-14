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

import android.content.Context;
import android.os.Handler;

import java.util.ArrayList;
import java.util.List;

/**
 * The live sources that the receivers tab of the classic layout follows (#355): the Snapcast groups, the FCast receivers and the Sendspin
 * players. Each source adds the change listener of its hub and tells the hub that a receivers page is visible (which starts the search of
 * the hub when its switch is on); the tab was only following the Snapcast groups, so an FCast receiver or a Sendspin player that announced
 * itself was never found there, and one that came while the tab was open was not listed.
 *
 * <p>One class holds the three so that the wiring is the same in every start and stop of the tab, is tested on the JVM, and a new kind of
 * receiver is one line. {@link #start()} when the tab comes to the front, {@link #stop()} when it goes; both do nothing when called twice.
 * Main thread only.
 */
final class ReceiverTabLiveSources {

    /** One thing to follow; the three live sources are adapted to it by {@link #forApp}. */
    interface Source {
        void start();

        void stop();
    }

    private final List<Source> sources;
    private boolean running;

    ReceiverTabLiveSources(List<Source> sources) {
        this.sources = new ArrayList<>(sources);
    }

    boolean isRunning() {
        return running;
    }

    /**
     * Starts every source, in order; does nothing when they run already. A source that fails to start gives back the ones that did, so no
     * page of a hub stays counted, and the failure is passed on.
     */
    void start() {
        if (running) {
            return;
        }
        List<Source> started = new ArrayList<>();
        try {
            for (Source source : sources) {
                source.start();
                started.add(source);
            }
        } catch (RuntimeException failed) {
            for (Source source : started) {
                try {
                    source.stop();
                } catch (RuntimeException ignored) {
                    // the first failure is the one that is told
                }
            }
            throw failed;
        }
        running = true;
    }

    /**
     * Stops every source, in order, also when one of them fails (the first failure is passed on afterwards); does nothing when they do not run.
     */
    void stop() {
        if (!running) {
            return;
        }
        running = false;
        RuntimeException first = null;
        for (Source source : sources) {
            try {
                source.stop();
            } catch (RuntimeException failed) {
                if (first == null) {
                    first = failed;
                }
            }
        }
        if (first != null) {
            throw first;
        }
    }

    /**
     * The real sources of the app: the hubs are the process-wide ones, so the discovery gate of each counts the tab as one page. All three
     * tell {@code onChanged} (on the main thread, coalesced) when their receivers changed.
     */
    static ReceiverTabLiveSources forApp(Context context, Handler handler, Runnable onChanged) {
        final SnapcastLiveSource snapcast = SnapcastLiveSource.forApp(context, handler, onChanged);
        final FCastLiveSource fcast = FCastLiveSource.forApp(context, handler, onChanged);
        final SendspinLiveSource sendspin = SendspinLiveSource.forApp(context, handler, onChanged);
        List<Source> all = new ArrayList<>();
        all.add(new Source() {
            @Override
            public void start() {
                snapcast.start();
            }

            @Override
            public void stop() {
                snapcast.stop();
            }
        });
        all.add(new Source() {
            @Override
            public void start() {
                fcast.start();
            }

            @Override
            public void stop() {
                fcast.stop();
            }
        });
        all.add(new Source() {
            @Override
            public void start() {
                sendspin.start();
            }

            @Override
            public void stop() {
                sendspin.stop();
            }
        });
        return new ReceiverTabLiveSources(all);
    }
}
