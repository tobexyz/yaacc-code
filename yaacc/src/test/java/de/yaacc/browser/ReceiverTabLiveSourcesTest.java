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
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** The live sources of the classic receivers tab (#355): started and stopped together, once, in order, nothing leaks. Plain JVM. */
public class ReceiverTabLiveSourcesTest {

    private static final class Recorder implements ReceiverTabLiveSources.Source {
        final String name;
        final List<String> log;
        boolean failOnStart;
        boolean failOnStop;

        Recorder(String name, List<String> log) {
            this.name = name;
            this.log = log;
        }

        @Override
        public void start() {
            log.add("start " + name);
            if (failOnStart) {
                throw new IllegalStateException(name);
            }
        }

        @Override
        public void stop() {
            log.add("stop " + name);
            if (failOnStop) {
                throw new IllegalStateException(name);
            }
        }
    }

    private final List<String> log = new ArrayList<>();
    private final Recorder snapcast = new Recorder("snapcast", log);
    private final Recorder fcast = new Recorder("fcast", log);
    private final Recorder sendspin = new Recorder("sendspin", log);

    private ReceiverTabLiveSources sources() {
        return new ReceiverTabLiveSources(Arrays.<ReceiverTabLiveSources.Source>asList(snapcast, fcast, sendspin));
    }

    @Test
    public void startStartsEverySourceOnceInOrder() {
        ReceiverTabLiveSources s = sources();
        s.start();
        assertEquals(Arrays.asList("start snapcast", "start fcast", "start sendspin"), log);
        assertTrue(s.isRunning());
    }

    @Test
    public void aSecondStartDoesNothing() {
        ReceiverTabLiveSources s = sources();
        s.start();
        log.clear();
        s.start(); // the fragment can be resumed twice without a pause in between
        assertEquals(Collections.<String>emptyList(), log);
    }

    @Test
    public void stopStopsEverySourceOnceInOrder() {
        ReceiverTabLiveSources s = sources();
        s.start();
        log.clear();
        s.stop();
        assertEquals(Arrays.asList("stop snapcast", "stop fcast", "stop sendspin"), log);
        assertFalse(s.isRunning());
        log.clear();
        s.stop();
        assertEquals(Collections.<String>emptyList(), log);
    }

    @Test
    public void stopWithoutStartDoesNothing() {
        ReceiverTabLiveSources s = sources();
        s.stop();
        assertEquals(Collections.<String>emptyList(), log);
        assertFalse(s.isRunning());
    }

    @Test
    public void canBeStartedAgainAfterAStop() {
        ReceiverTabLiveSources s = sources();
        s.start();
        s.stop();
        log.clear();
        s.start();
        assertEquals(Arrays.asList("start snapcast", "start fcast", "start sendspin"), log);
        assertTrue(s.isRunning());
    }

    @Test
    public void aSourceThatFailsToStartGivesBackTheOnesThatStartedAndTheFailureIsSeen() {
        fcast.failOnStart = true;
        ReceiverTabLiveSources s = sources();
        try {
            s.start();
            fail("the failure must not be swallowed");
        } catch (IllegalStateException expected) {
            assertEquals("fcast", expected.getMessage());
        }
        // snapcast started and is stopped again (its page is given back); sendspin never started
        assertEquals(Arrays.asList("start snapcast", "start fcast", "stop snapcast"), log);
        assertFalse(s.isRunning());
        // a later start tries again from the beginning
        fcast.failOnStart = false;
        log.clear();
        s.start();
        assertEquals(Arrays.asList("start snapcast", "start fcast", "start sendspin"), log);
    }

    @Test
    public void aSourceThatFailsToStopDoesNotKeepTheOthersRunning() {
        fcast.failOnStop = true;
        ReceiverTabLiveSources s = sources();
        s.start();
        log.clear();
        try {
            s.stop();
            fail("the failure must not be swallowed");
        } catch (IllegalStateException expected) {
            assertEquals("fcast", expected.getMessage());
        }
        assertEquals(Arrays.asList("stop snapcast", "stop fcast", "stop sendspin"), log);
        assertFalse(s.isRunning());
    }

    @Test
    public void noSourcesIsFine() {
        ReceiverTabLiveSources s = new ReceiverTabLiveSources(Collections.<ReceiverTabLiveSources.Source>emptyList());
        s.start();
        assertTrue(s.isRunning());
        s.stop();
        assertFalse(s.isRunning());
    }
}
