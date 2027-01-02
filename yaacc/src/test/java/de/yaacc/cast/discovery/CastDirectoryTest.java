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
package de.yaacc.cast.discovery;

import de.yaacc.util.StringStore;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Task 3.2: the directory (merge, caps, staleness, flood) and the stored lists. */
public class CastDirectoryTest {
    private final AtomicLong now = new AtomicLong(1_000);
    private final CastDirectory directory = new CastDirectory(now::get, 30_000);

    private static InetAddress ip(int a, int b, int c, int d) {
        try {
            return InetAddress.getByAddress(new byte[]{(byte) a, (byte) b, (byte) c, (byte) d});
        } catch (java.net.UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String id(String name) {
        return CastServiceType.serviceId("_googlecast._tcp.", name);
    }

    private boolean found(String name, int lastOctet) {
        return directory.serviceFound(id(name), name, ip(192, 168, 0, lastOctet), 8009, CastServiceTxt.EMPTY);
    }

    private static CastEndpoint endpoint(String text) {
        return CastEndpoint.parse(text);
    }

    // ---- discovered

    @Test
    public void theNameTheOwnerGaveWinsOverTheInstanceName() {
        Map<String, byte[]> txt = new HashMap<>();
        txt.put("fn", "Living room".getBytes(StandardCharsets.UTF_8));
        assertTrue(directory.serviceFound(id("Chromecast-0123456789abcdef0123456789abcdef"), "Chromecast-0123456789abcdef0123456789abcdef", ip(192, 168, 0, 7), 8009,
                CastServiceTxt.parse(txt)));
        assertEquals("Living room", directory.snapshot().get(0).getDisplayName());
        assertTrue(directory.serviceFound(id("other"), "Chromecast-ffff", ip(192, 168, 0, 8), 8009, CastServiceTxt.EMPTY));
        assertEquals("a device without a name of its own is shown by its instance name", "Chromecast-ffff", directory.find(CastEndpoint.parse("192.168.0.8")).getDisplayName());
    }

    @Test
    public void aFoundReceiverIsListedWithItsNameAddressAndHints() {
        Map<String, byte[]> txt = new HashMap<>();
        txt.put("md", "Chromecast".getBytes(StandardCharsets.UTF_8));
        assertTrue(directory.serviceFound(id("Cast-pc"), "Cast-pc", ip(192, 168, 0, 239), 8009, CastServiceTxt.parse(txt)));
        List<CastDirectory.Entry> entries = directory.snapshot();
        assertEquals(1, entries.size());
        CastDirectory.Entry entry = entries.get(0);
        assertEquals("Cast-pc", entry.getDisplayName());
        assertEquals("192.168.0.239:8009", entry.getEndpoint().toString());
        assertEquals("cast:192.168.0.239:8009", entry.getId());
        assertEquals("Chromecast", entry.getHints().getModel());
        assertTrue(entry.isDiscovered());
        assertFalse(entry.isManual());
        assertFalse(entry.isOffline());
        assertEquals(entry.getEndpoint(), directory.findById("cast:192.168.0.239:8009").getEndpoint());
    }

    @Test
    public void entriesAreSortedByNameIgnoringCase() {
        found("zebra", 3);
        found("Apple", 1);
        found("banana", 2);
        List<String> names = new ArrayList<>();
        for (CastDirectory.Entry entry : directory.snapshot()) {
            names.add(entry.getDisplayName());
        }
        assertEquals(Arrays.asList("Apple", "banana", "zebra"), names);
    }

    @Test
    public void announcementsThatAreNotOnTheLocalNetworkOrAimAtLowPortsAreRefused() {
        assertFalse(directory.serviceFound(id("a"), "a", ip(8, 8, 8, 8), 8009, null));
        assertFalse(directory.serviceFound(id("b"), "b", ip(127, 0, 0, 1), 8009, null));
        assertFalse(directory.serviceFound(id("c"), "c", ip(100, 64, 0, 1), 8009, null));
        assertFalse(directory.serviceFound(id("d"), "d", ip(192, 168, 0, 5), 22, null));
        assertFalse(directory.serviceFound(id("e"), "e", ip(192, 168, 0, 5), 1023, null));
        assertFalse(directory.serviceFound(id("f"), "f", ip(192, 168, 0, 5), 70000, null));
        assertFalse(directory.serviceFound(id("g"), "g", null, 8009, null));
        assertFalse(directory.serviceFound(null, "h", ip(192, 168, 0, 5), 8009, null));
        assertFalse(directory.serviceFound("", "i", ip(192, 168, 0, 5), 8009, null));
        assertTrue(directory.snapshot().isEmpty());
        assertTrue(directory.serviceFound(id("ok"), "ok", ip(10, 1, 2, 3), 1024, null));
        assertTrue(directory.serviceFound(id("ok2"), "ok2", ip(172, 16, 5, 5), 8009, null));
    }

    @Test
    public void theSameServiceFoundTwiceIsOneReceiverAndTheLatestNameWins() {
        found("Cast-pc", 10);
        directory.serviceFound(id("Cast-pc"), "Cast-pc renamed", ip(192, 168, 0, 10), 8009, null);
        assertEquals(1, directory.snapshot().size());
        assertEquals("Cast-pc renamed", directory.snapshot().get(0).getDisplayName());
    }

    @Test
    public void oneReceiverUnderTwoServiceNamesIsOneEntryUntilBothAreGone() {
        found("name-a", 10);
        found("name-b", 10);
        assertEquals(1, directory.snapshot().size());
        directory.serviceLost(id("name-b"));
        assertEquals(1, directory.snapshot().size());
        directory.serviceLost(id("name-a"));
        assertTrue(directory.snapshot().isEmpty());
    }

    @Test
    public void aReceiverThatComesBackAtAnotherAddressIsOneEntryAtTheNewAddress() {
        found("Cast-pc", 10);
        found("Cast-pc", 77);
        List<CastDirectory.Entry> entries = directory.snapshot();
        assertEquals(1, entries.size());
        assertEquals("192.168.0.77:8009", entries.get(0).getEndpoint().toString());
        assertNull("the old address is gone", directory.find(endpoint("192.168.0.10")));
    }

    @Test
    public void aLostServiceIsRemovedAndALostUnknownOneIsIgnored() {
        found("Cast-pc", 10);
        directory.serviceLost(id("nobody"));
        assertEquals(1, directory.snapshot().size());
        directory.serviceLost(id("Cast-pc"));
        assertTrue(directory.snapshot().isEmpty());
    }

    @Test
    public void namesAreCleanedCutAndAnEmptyNameShowsTheAddress() {
        directory.serviceFound(id("x"), "My\u0000 TV\n‮", ip(192, 168, 0, 1), 8009, null);
        directory.serviceFound(id("y"), "   ", ip(192, 168, 0, 2), 8009, null);
        char[] chars = new char[300];
        Arrays.fill(chars, 'n');
        directory.serviceFound(id("z"), new String(chars), ip(192, 168, 0, 3), 8009, null);
        Map<String, String> byAddress = new HashMap<>();
        for (CastDirectory.Entry entry : directory.snapshot()) {
            byAddress.put(entry.getEndpoint().toString(), entry.getDisplayName());
        }
        assertEquals("My TV", byAddress.get("192.168.0.1:8009"));
        assertEquals("192.168.0.2:8009", byAddress.get("192.168.0.2:8009"));
        assertEquals(64, byAddress.get("192.168.0.3:8009").length());
    }

    // ---- caps (a hostile network)

    @Test
    public void aFloodOfAnnouncementsDoesNotPushOutTheKnownReceivers() {
        for (int i = 0; i < CastDirectory.MAX_DISCOVERED; i++) {
            assertTrue(directory.serviceFound(id("r" + i), "r" + i, ip(10, 0, i / 250, i % 250 + 1), 8009, null));
        }
        assertFalse("the 65th is refused", directory.serviceFound(id("extra"), "extra", ip(10, 9, 9, 9), 8009, null));
        assertEquals(CastDirectory.MAX_DISCOVERED, directory.snapshot().size());
        assertNotNull("the first receiver is still there", directory.find(endpoint("10.0.0.1")));
        directory.serviceLost(id("r3"));
        assertTrue("a place is free again", directory.serviceFound(id("extra"), "extra", ip(10, 9, 9, 9), 8009, null));
    }

    @Test
    public void movingNamesToNewAddressesDoesNotGetRoundTheCap() {
        // 64 receivers, each announced under two names; moving one name of each to a new address would make 128 receivers if it were not counted
        for (int i = 0; i < CastDirectory.MAX_DISCOVERED; i++) {
            assertTrue(directory.serviceFound(id("a" + i), "a" + i, ip(10, 0, i / 250, i % 250 + 1), 8009, null));
            assertTrue(directory.serviceFound(id("b" + i), "b" + i, ip(10, 0, i / 250, i % 250 + 1), 8009, null));
        }
        int moved = 0;
        for (int i = 0; i < CastDirectory.MAX_DISCOVERED; i++) {
            if (directory.serviceFound(id("b" + i), "b" + i, ip(10, 1, i / 250, i % 250 + 1), 8009, null)) {
                moved++;
            }
        }
        assertEquals("a move that makes a new receiver is refused while the directory is full", 0, moved);
        assertEquals(CastDirectory.MAX_DISCOVERED, directory.snapshot().size());
    }

    @Test
    public void aMoveThatFreesTheOldReceiverIsAllowedWhenFull() {
        for (int i = 0; i < CastDirectory.MAX_DISCOVERED; i++) {
            assertTrue(directory.serviceFound(id("r" + i), "r" + i, ip(10, 0, 0, i + 1), 8009, null));
        }
        assertTrue("one name, new address: the old one goes, the count stays", directory.serviceFound(id("r0"), "r0", ip(10, 5, 5, 5), 8009, null));
        assertEquals(CastDirectory.MAX_DISCOVERED, directory.snapshot().size());
        assertNull(directory.find(endpoint("10.0.0.1")));
        assertNotNull(directory.find(endpoint("10.5.5.5")));
    }

    @Test
    public void theUsersReceiversAreIndependentOfTheDiscoveredOnes() {
        for (int i = 0; i < CastDirectory.MAX_DISCOVERED; i++) {
            assertTrue(directory.serviceFound(id("r" + i), "r" + i, ip(10, 0, 0, i + 1), 8009, null));
        }
        List<CastDirectory.Known> manual = new ArrayList<>();
        List<CastDirectory.Known> remembered = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            manual.add(new CastDirectory.Known(endpoint("172.16.0." + (i + 1)), "m" + i));
            remembered.add(new CastDirectory.Known(endpoint("172.17.0." + (i + 1)), "r" + i));
        }
        assertEquals(16, directory.setManual(manual));
        assertEquals(16, directory.setRemembered(remembered));
        assertEquals(CastDirectory.MAX_ENTRIES, directory.snapshot().size());
        manual.add(new CastDirectory.Known(endpoint("172.16.0.200"), "one too many"));
        assertEquals("a longer list than the cap is cut, not rejected as a whole", 16, directory.setManual(manual));
    }

    @Test
    public void anIpv6LinkLocalAnnouncementIsRefusedBecauseItNeedsTheInterface() throws Exception {
        InetAddress linkLocal = InetAddress.getByName("fe80:0:0:0:0:0:0:1");
        InetAddress uniqueLocal = InetAddress.getByName("fd00:0:0:0:0:0:0:1");
        assertFalse(directory.serviceFound(id("ll"), "ll", linkLocal, 8009, null));
        assertTrue(directory.serviceFound(id("ul"), "ul", uniqueLocal, 8009, null));
    }

    @Test
    public void anAnnouncementWithTheSameHintsChangesNothing() {
        final AtomicInteger calls = new AtomicInteger();
        directory.serviceFound(id("a"), "a", ip(192, 168, 0, 1), 8009, CastServiceTxt.parse(txt("md", "Chromecast")));
        directory.addListener(calls::incrementAndGet);
        directory.serviceFound(id("a"), "a", ip(192, 168, 0, 1), 8009, CastServiceTxt.parse(txt("md", "Chromecast"))); // an equal but new object
        assertEquals(0, calls.get());
        directory.serviceFound(id("a"), "a", ip(192, 168, 0, 1), 8009, CastServiceTxt.parse(txt("md", "Chromecast Ultra")));
        assertEquals(1, calls.get());
    }

    private static Map<String, byte[]> txt(String key, String value) {
        Map<String, byte[]> map = new HashMap<>();
        map.put(key, value.getBytes(StandardCharsets.UTF_8));
        return map;
    }

    @Test
    public void whatExpiresIsToldToTheListenersAlsoWhenOnlyOneReceiverIsLookedUp() {
        found("a", 1);
        directory.discoveryRestarted();
        now.addAndGet(60_000);
        final AtomicInteger calls = new AtomicInteger();
        directory.addListener(calls::incrementAndGet);
        assertNull(directory.find(endpoint("192.168.0.1")));
        assertEquals(1, calls.get());
    }

    @Test
    public void aKnownReceiverCanStillRenameItselfWhenTheDirectoryIsFull() {
        for (int i = 0; i < CastDirectory.MAX_DISCOVERED; i++) {
            directory.serviceFound(id("r" + i), "r" + i, ip(10, 0, 0, i + 1), 8009, null);
        }
        assertTrue(directory.serviceFound(id("r0"), "renamed", ip(10, 0, 0, 1), 8009, null));
        assertEquals("renamed", directory.find(endpoint("10.0.0.1")).getDisplayName());
    }

    @Test
    public void theNumberOfRememberedServiceNamesIsCapped() {
        // many names for a few addresses: the name table must not grow without limit
        int accepted = 0;
        for (int i = 0; i < 500; i++) {
            if (directory.serviceFound(id("n" + i), "n" + i, ip(10, 0, 0, i % 8 + 1), 8009, null)) {
                accepted++;
            }
        }
        assertEquals(CastDirectory.MAX_SERVICE_IDS, accepted);
        assertTrue(directory.snapshot().size() <= 8);
    }

    // ---- manual and remembered

    @Test
    public void aManualReceiverIsListedAndMergesWithTheSameDiscoveredOne() {
        directory.setManual(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.239"), "Living room")));
        CastDirectory.Entry manual = directory.snapshot().get(0);
        assertTrue(manual.isManual());
        assertFalse(manual.isDiscovered());
        assertFalse("a manual receiver is not shown as offline", manual.isOffline());
        assertEquals("Living room", manual.getDisplayName());

        found("Cast-pc", 239);
        assertEquals(1, directory.snapshot().size());
        CastDirectory.Entry merged = directory.snapshot().get(0);
        assertTrue(merged.isManual() && merged.isDiscovered());
        assertEquals("the announced name wins", "Cast-pc", merged.getDisplayName());

        directory.serviceLost(id("Cast-pc"));
        assertEquals("the typed name is back", "Living room", directory.snapshot().get(0).getDisplayName());
        directory.setManual(Collections.<CastDirectory.Known>emptyList());
        assertTrue(directory.snapshot().isEmpty());
    }

    @Test
    public void aManualReceiverWithoutNameShowsItsAddress() {
        directory.setManual(Collections.singletonList(new CastDirectory.Known(endpoint("tv.local"), "")));
        assertEquals("tv.local:8009", directory.snapshot().get(0).getDisplayName());
    }

    @Test
    public void aRememberedReceiverIsOfflineUntilItIsSeen() {
        directory.setRemembered(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.239"), "Bedroom")));
        CastDirectory.Entry remembered = directory.snapshot().get(0);
        assertTrue(remembered.isOffline());
        assertEquals("Bedroom", remembered.getDisplayName());
        found("Cast-bedroom", 239);
        assertFalse(directory.snapshot().get(0).isOffline());
        directory.serviceLost(id("Cast-bedroom"));
        assertTrue("remembered again, not gone", directory.snapshot().get(0).isOffline());
        directory.setRemembered(Collections.<CastDirectory.Known>emptyList());
        assertTrue(directory.snapshot().isEmpty());
    }

    @Test
    public void manualAndRememberedSetsAreIndependent() {
        CastDirectory.Known known = new CastDirectory.Known(endpoint("192.168.0.5"), "x");
        directory.setManual(Collections.singletonList(known));
        directory.setRemembered(Collections.singletonList(known));
        directory.setManual(Collections.<CastDirectory.Known>emptyList());
        assertEquals("still remembered", 1, directory.snapshot().size());
        assertTrue(directory.snapshot().get(0).isOffline());
    }

    // ---- staleness

    @Test
    public void whatARestartedScanDoesNotAnnounceAgainIsDroppedAfterTheGraceTime() {
        found("kept", 1);
        found("gone", 2);
        directory.discoveryRestarted();
        now.addAndGet(10_000);
        found("kept", 1);                  // announced again: confirmed
        assertEquals(2, directory.snapshot().size());
        now.addAndGet(25_000);             // 35 s after the restart
        List<CastDirectory.Entry> entries = directory.snapshot();
        assertEquals(1, entries.size());
        assertEquals("kept", entries.get(0).getDisplayName());
    }

    @Test
    public void nothingIsDroppedForStalenessWhileNoScanRuns() {
        found("a", 1);
        now.addAndGet(10_000_000);
        assertEquals(1, directory.snapshot().size());
        directory.discoveryRestarted();
        directory.discoveryStopped();      // the scan ended again before anything could confirm
        now.addAndGet(10_000_000);
        assertEquals(1, directory.snapshot().size());
    }

    @Test
    public void staleDiscoveryDoesNotTouchManualOrRememberedReceivers() {
        directory.setManual(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.5"), "m")));
        found("x", 5);
        directory.discoveryRestarted();
        now.addAndGet(60_000);
        List<CastDirectory.Entry> entries = directory.snapshot();
        assertEquals(1, entries.size());
        assertTrue(entries.get(0).isManual());
        assertFalse(entries.get(0).isDiscovered());
        assertEquals("m", entries.get(0).getDisplayName());
    }

    @Test
    public void switchingTheDiscoveryOffForgetsOnlyWhatItFound() {
        directory.setManual(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.5"), "m")));
        found("x", 6);
        found("y", 5);
        directory.clearDiscovered();
        List<CastDirectory.Entry> entries = directory.snapshot();
        assertEquals(1, entries.size());
        assertEquals("m", entries.get(0).getDisplayName());
    }

    @Test
    public void switchingTheDiscoveryOffEmptiesTheTableOfServiceNamesToo() {
        for (int i = 0; i < CastDirectory.MAX_SERVICE_IDS; i++) {
            assertTrue(directory.serviceFound(id("n" + i), "n" + i, ip(10, 0, 0, i % 8 + 1), 8009, null));
        }
        assertFalse("the name table is full", directory.serviceFound(id("one more"), "one more", ip(10, 0, 0, 9), 8009, null));
        directory.clearDiscovered();
        assertTrue("with the table emptied a new name is accepted", directory.serviceFound(id("one more"), "one more", ip(10, 0, 0, 9), 8009, null));
    }

    // ---- listeners

    @Test
    public void listenersAreToldAboutChangesAndMayReadTheDirectory() {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicInteger seen = new AtomicInteger();
        final java.util.concurrent.ExecutorService other = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            directory.addListener(() -> {
                calls.incrementAndGet();
                try {
                    // another thread reads the directory while this listener waits for it: if the directory called the listener under its
                    // own lock, the other thread could not get in and this would time out (a monitor does not stop its own thread)
                    seen.set(other.submit(() -> directory.snapshot().size()).get(3, java.util.concurrent.TimeUnit.SECONDS));
                } catch (Exception e) {
                    seen.set(-1);
                }
            });
            found("a", 1);
        } finally {
            other.shutdown();
        }
        assertEquals(1, calls.get());
        assertEquals("the listener could read the directory from another thread", 1, seen.get());
        found("a", 1);
        assertEquals("an announcement that changes nothing is silent", 1, calls.get());
        directory.serviceLost(id("a"));
        assertEquals(2, calls.get());
        directory.setManual(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.9"), "m")));
        assertEquals(3, calls.get());
    }

    @Test
    public void aListenerThatThrowsDoesNotStopTheOthers() {
        final AtomicInteger second = new AtomicInteger();
        directory.addListener(() -> {
            throw new IllegalStateException("bug");
        });
        CastDirectory.Listener counting = second::incrementAndGet;
        directory.addListener(counting);
        found("a", 1);
        assertEquals(1, second.get());
        directory.removeListener(counting);
        found("b", 2);
        assertEquals(1, second.get());
    }

    // ---- stored lists

    private static final class MemoryStorage implements StringStore {
        String text;
        boolean failReading;

        @Override
        public String read() {
            if (failReading) {
                throw new IllegalStateException("unreadable");
            }
            return text;
        }

        @Override
        public void write(String value) {
            text = value;
        }
    }

    @Test
    public void storedReceiversRoundTripWithNames() {
        MemoryStorage storage = new MemoryStorage();
        CastStoredReceivers list = new CastStoredReceivers(storage, 16);
        assertEquals(CastStoredReceivers.AddResult.ADDED, list.add("192.168.0.239", "Living\troom\n"));
        assertEquals(CastStoredReceivers.AddResult.ADDED, list.add(endpoint("[fe80::1]:5000"), ""));
        List<CastDirectory.Known> items = new CastStoredReceivers(storage, 16).list();
        assertEquals(2, items.size());
        assertEquals("192.168.0.239:8009", items.get(0).getEndpoint().toString());
        assertEquals("Livingroom", items.get(0).getName());
        assertEquals("", items.get(1).getName());
    }

    @Test
    public void storedReceiversRefuseBadDuplicateAndTooMany() {
        CastStoredReceivers list = new CastStoredReceivers(new MemoryStorage(), 3);
        assertEquals(CastStoredReceivers.AddResult.INVALID, list.add("http://x", "n"));
        assertEquals(CastStoredReceivers.AddResult.INVALID, list.add((CastEndpoint) null, "n"));
        assertEquals(CastStoredReceivers.AddResult.ADDED, list.add("10.0.0.1", "a"));
        assertEquals(CastStoredReceivers.AddResult.DUPLICATE, list.add("10.0.0.1:8009", "again"));
        assertEquals(CastStoredReceivers.AddResult.ADDED, list.add("10.0.0.2", "b"));
        assertEquals(CastStoredReceivers.AddResult.ADDED, list.add("10.0.0.3", "c"));
        assertEquals(CastStoredReceivers.AddResult.FULL, list.add("10.0.0.4", "d"));
        assertEquals(3, list.list().size());
    }

    @Test
    public void storedReceiversCanBeRemoved() {
        CastStoredReceivers list = new CastStoredReceivers(new MemoryStorage(), 16);
        list.add("10.0.0.1", "a");
        list.add("10.0.0.2", "b");
        assertTrue(list.remove(endpoint("10.0.0.1")));
        assertFalse(list.remove(endpoint("10.0.0.1")));
        assertEquals(1, list.list().size());
        assertEquals("10.0.0.2:8009", list.list().get(0).getEndpoint().toString());
    }

    @Test
    public void aDamagedStoredTextIsReadAsFarAsItGoes() {
        MemoryStorage storage = new MemoryStorage();
        storage.text = "10.0.0.1:8009\tgood\n" + "garbage line\n" + "10.0.0.2\n" + "\n" + "10.0.0.1:8009\tdouble\n" + endpoint("[fe80::1]") + "\tv6\n" + "[fe80::1]:8009\tnot canonical\n"
                + "10.0.0.3:8009\t\u0000bad‮name\n";
        List<CastDirectory.Known> items = new CastStoredReceivers(storage, 16).list();
        assertEquals("only canonical, first occurrence, readable lines", 3, items.size());
        assertEquals("good", items.get(0).getName());
        assertEquals("v6", items.get(1).getName());
        assertEquals("badname", items.get(2).getName());
    }

    @Test
    public void anUnreadableStorageIsAnEmptyList() {
        MemoryStorage storage = new MemoryStorage();
        storage.failReading = true;
        assertTrue(new CastStoredReceivers(storage, 16).list().isEmpty());
    }

    @Test
    public void aStoredTextLongerThanTheCapIsReadOnlyUpToTheCap() {
        MemoryStorage storage = new MemoryStorage();
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= 100; i++) {
            text.append("10.0.1.").append(i).append(":8009\n");
        }
        storage.text = text.toString();
        assertEquals(16, new CastStoredReceivers(storage, 16).list().size());
    }

    @Test
    public void replaceAllDropsDuplicatesAndWhatDoesNotFit() {
        MemoryStorage storage = new MemoryStorage();
        CastStoredReceivers list = new CastStoredReceivers(storage, 2);
        list.replaceAll(Arrays.asList(new CastDirectory.Known(endpoint("10.0.0.1"), "a"), null, new CastDirectory.Known(null, "x"),
                new CastDirectory.Known(endpoint("10.0.0.1"), "dup"), new CastDirectory.Known(endpoint("10.0.0.2"), "b"),
                new CastDirectory.Known(endpoint("10.0.0.3"), "c")));
        assertEquals(2, list.list().size());
        list.replaceAll(Collections.<CastDirectory.Known>emptyList());
        assertTrue(list.list().isEmpty());
        assertEquals("", storage.text);
    }
}
