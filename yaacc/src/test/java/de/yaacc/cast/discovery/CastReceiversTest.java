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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import de.yaacc.snapcast.discovery.ManualServers;

/** Task 3.4: the device of a receiver, the list source and the memory of the selected receivers. */
public class CastReceiversTest {

    private static final class MemoryStorage implements StringStore {
        String text;
        final AtomicInteger writes = new AtomicInteger();

        @Override
        public String read() {
            return text;
        }

        @Override
        public void write(String value) {
            writes.incrementAndGet();
            text = value;
        }
    }

    private final CastDirectory directory = new CastDirectory(() -> 0L, 30_000);
    private final MemoryStorage storage = new MemoryStorage();
    private final CastReceivers receivers = new CastReceivers(directory, () -> new CastReceiverDevice.Labels("offline"),
            new CastStoredReceivers(storage, 16));

    private static InetAddress ip(int last) {
        try {
            return InetAddress.getByAddress(new byte[]{(byte) 192, (byte) 168, 0, (byte) last});
        } catch (java.net.UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }

    private void found(String name, int last) {
        directory.serviceFound("_googlecast._tcp|" + name, name, ip(last), 8009, null);
    }

    private static CastEndpoint endpoint(String text) {
        return CastEndpoint.parse(text);
    }

    // ---- the device

    @Test
    public void aDiscoveredReceiverIsADeviceWithTheProductNoteInItsName() {
        found("Cast-pc", 239);
        List<CastReceiverDevice> list = receivers.receivers();
        assertEquals(1, list.size());
        CastReceiverDevice device = list.get(0);
        assertEquals("cast:192.168.0.239:8009", device.getIdentity().getUdn().getIdentifierString());
        assertEquals("cast:192.168.0.239:8009", device.getReceiverId());
        assertEquals("Cast-pc (Cast)", device.getDisplayString());
        assertEquals("Cast-pc (Cast)", device.getDetails().getFriendlyName());
        assertEquals("Cast-pc", device.getName());
        assertEquals("192.168.0.239:8009", device.getEndpoint().toString());
        assertFalse(device.isOffline());
        assertFalse(device.isManual());
    }

    @Test
    public void anUnchangedReceiverIsTheSameDeviceObjectEveryTimeBecauseTheListsCompareByObject() {
        found("Cast-pc", 239);
        CastReceiverDevice first = receivers.receivers().get(0);
        assertSame(first, receivers.receivers().get(0));
        assertSame(first, receivers.findReceiver("cast:192.168.0.239:8009"));
        found("Cast-pc", 239); // the same announcement again
        assertSame(first, receivers.receivers().get(0));
    }

    @Test
    public void aChangedReceiverIsANewObjectAndAGoneOneIsForgotten() {
        found("Cast-pc", 239);
        CastReceiverDevice first = receivers.receivers().get(0);
        found("renamed", 239);
        CastReceiverDevice second = receivers.receivers().get(0);
        assertNotSame(first, second);
        assertEquals(first, second);
        assertSame(second, receivers.findReceiver("cast:192.168.0.239:8009"));
        directory.serviceLost("_googlecast._tcp|renamed");
        directory.serviceLost("_googlecast._tcp|Cast-pc");
        assertTrue(receivers.receivers().isEmpty());
        found("renamed", 239);
        assertNotSame("a receiver that came back is made again", second, receivers.receivers().get(0));
    }

    @Test
    public void aRememberedReceiverThatIsAnnouncedAgainUnderTheSameNameIsANewOnlineDevice() {
        directory.setRemembered(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.239"), "Cast-pc")));
        CastReceiverDevice offline = receivers.receivers().get(0);
        assertTrue(offline.isOffline());
        assertEquals("Cast-pc (Cast, offline)", offline.getDisplayString());

        found("Cast-pc", 239);

        CastReceiverDevice online = receivers.receivers().get(0);
        assertNotSame("only the offline flag changed", offline, online);
        assertFalse(online.isOffline());
        assertEquals("Cast-pc (Cast)", online.getDisplayString());
    }

    @Test
    public void aReceiverThatIsAddedByHandAfterwardsIsANewManualDevice() {
        found("Cast-pc", 239);
        CastReceiverDevice discovered = receivers.receivers().get(0);
        assertFalse(discovered.isManual());

        directory.setManual(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.239"), "Cast-pc")));

        CastReceiverDevice manual = receivers.receivers().get(0);
        assertNotSame("only the manual flag changed", discovered, manual);
        assertTrue(manual.isManual());
        assertEquals("Cast-pc", manual.getName());
    }

    @Test
    public void otherTextAttributesOfTheSameAnnouncementMakeANewDeviceWithTheNewHints() {
        found("Cast-pc", 239);
        CastReceiverDevice first = receivers.receivers().get(0);

        java.util.Map<String, byte[]> attributes = new java.util.HashMap<>();
        attributes.put("md", "Chromecast Ultra".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        CastServiceTxt hints = CastServiceTxt.parse(attributes);
        directory.serviceFound("_googlecast._tcp|Cast-pc", "Cast-pc", ip(239), 8009, hints);

        CastReceiverDevice second = receivers.receivers().get(0);
        assertNotSame("only the hints changed", first, second);
        assertEquals(hints, second.getHints());
        assertNotEquals(first.getHints(), second.getHints());
    }

    @Test
    public void aNewLabelMakesANewDeviceObject() {
        directory.setRemembered(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.9"), "x")));
        String[] label = {"offline"};
        CastReceivers localised = new CastReceivers(directory, () -> new CastReceiverDevice.Labels(label[0]), new CastStoredReceivers(storage, 16));
        CastReceiverDevice german = localised.receivers().get(0);
        assertSame(german, localised.receivers().get(0));
        label[0] = "getrennt";
        CastReceiverDevice changed = localised.receivers().get(0);
        assertNotSame(german, changed);
        assertEquals("x (Cast, getrennt)", changed.getDisplayString());
    }

    @Test
    public void theDeviceHasNoServicesAndNoRoot() {
        found("x", 1);
        CastReceiverDevice device = receivers.receivers().get(0);
        assertNull(device.getServices());
        assertNull(device.getRoot());
        assertNull(device.getEmbeddedDevices());
        assertNull(device.findDevice(device.getIdentity().getUdn()));
    }

    @Test
    public void twoSnapshotsOfOneReceiverAreEqualEvenWhenItIsRenamed() {
        found("old name", 5);
        CastReceiverDevice before = receivers.receivers().get(0);
        found("new name", 5);
        CastReceiverDevice after = receivers.receivers().get(0);
        assertEquals(before, after);
        assertEquals(before.hashCode(), after.hashCode());
        assertEquals("new name (Cast)", after.getDisplayString());
        found("other", 6);
        assertNotEquals(before, receivers.findReceiver("cast:192.168.0.6:8009"));
    }

    @Test
    public void aRememberedReceiverIsShownAsOffline() {
        directory.setRemembered(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.9"), "Bedroom")));
        CastReceiverDevice device = receivers.receivers().get(0);
        assertTrue(device.isOffline());
        assertEquals("Bedroom (Cast, offline)", device.getDisplayString());
    }

    @Test
    public void aManualReceiverIsMarkedAndNamedByItsAddressWithoutAName() {
        directory.setManual(Collections.singletonList(new CastDirectory.Known(endpoint("tv.local"), "")));
        CastReceiverDevice device = receivers.receivers().get(0);
        assertTrue(device.isManual());
        assertFalse(device.isOffline());
        assertEquals("tv.local:8009 (Cast)", device.getDisplayString());
    }

    @Test
    public void noDeviceIsMadeFromNothing() {
        assertNull(CastReceiverDevice.of(null, null));
    }

    @Test
    public void aMissingLabelFallsBackToOffline() {
        directory.setRemembered(Collections.singletonList(new CastDirectory.Known(endpoint("192.168.0.9"), "x")));
        CastReceiverDevice device = CastReceiverDevice.of(directory.snapshot().get(0), null);
        assertEquals("x (Cast, offline)", device.getDisplayString());
        assertEquals("a null label text too", "x (Cast, offline)",
                CastReceiverDevice.of(directory.snapshot().get(0), new CastReceiverDevice.Labels(null)).getDisplayString());
    }

    @Test
    public void theTextOfADeviceNamesNeitherTheAddressNorTheId() {
        found("secret-name", 77);
        String text = receivers.receivers().get(0).toString();
        assertFalse(text, text.contains("192.168"));
        assertFalse(text, text.contains("secret-name"));
    }

    // ---- the list source

    @Test
    public void theListIsSortedByNameAndFindFollowsTheId() {
        found("zeta", 3);
        found("Alpha", 1);
        List<String> names = new ArrayList<>();
        for (CastReceiverDevice device : receivers.receivers()) {
            names.add(device.getName());
        }
        assertEquals(Arrays.asList("Alpha", "zeta"), names);
        assertNotNull(receivers.findReceiver("cast:192.168.0.3:8009"));
        assertNull(receivers.findReceiver("cast:192.168.0.99:8009"));
        assertNull(receivers.findReceiver("cast:garbage"));
        assertNull(receivers.findReceiver("snapcast:192.168.0.3:1705:g"));
        assertNull(receivers.findReceiver(null));
    }

    @Test
    public void theNoneSourceHasNoReceivers() {
        assertTrue(CastReceiverSource.NONE.receivers().isEmpty());
        assertNull(CastReceiverSource.NONE.findReceiver("cast:192.168.0.3:8009"));
        CastReceiverSource.NONE.selectionChanged(Collections.singleton("cast:192.168.0.3:8009"));
    }

    // ---- remembering the selection

    @Test
    public void aSelectedReceiverIsRememberedWithItsNameAndComesBackAsOfflineAfterARestart() {
        found("Cast-pc", 239);
        receivers.selectionChanged(new HashSet<>(Arrays.asList("cast:192.168.0.239:8009", "uuid:some-renderer", "local")));
        assertEquals("192.168.0.239:8009\tCast-pc", storage.text);

        // a restart: a new directory, the same storage; nothing was scanned yet
        CastDirectory fresh = new CastDirectory(() -> 0L, 30_000);
        CastReceivers restarted = new CastReceivers(fresh, () -> new CastReceiverDevice.Labels("offline"), new CastStoredReceivers(storage, 16));
        assertTrue(restarted.receivers().isEmpty());
        restarted.restore();
        CastReceiverDevice device = restarted.findReceiver("cast:192.168.0.239:8009");
        assertNotNull("the selected id still matches a device, so the selection is not dropped", device);
        assertTrue(device.isOffline());
        assertEquals("Cast-pc (Cast, offline)", device.getDisplayString());
    }

    @Test
    public void aDeselectedReceiverIsForgotten() {
        found("Cast-pc", 239);
        receivers.selectionChanged(Collections.singleton("cast:192.168.0.239:8009"));
        directory.serviceLost("_googlecast._tcp|Cast-pc");
        assertEquals("remembered, so still listed (offline)", 1, receivers.receivers().size());
        receivers.selectionChanged(Collections.<String>emptySet());
        assertEquals("", storage.text);
        assertTrue(receivers.receivers().isEmpty());
    }

    @Test
    public void theSameSelectionIsNotWrittenAgain() {
        found("Cast-pc", 239);
        receivers.selectionChanged(Collections.singleton("cast:192.168.0.239:8009"));
        int writes = storage.writes.get();
        receivers.selectionChanged(Collections.singleton("cast:192.168.0.239:8009"));
        receivers.selectionChanged(new HashSet<>(Arrays.asList("cast:192.168.0.239:8009", "uuid:other")));
        assertEquals(writes, storage.writes.get());
    }

    @Test
    public void aSelectedReceiverWithoutNameKeepsTheNameItHadBefore() {
        found("Cast-pc", 239);
        receivers.selectionChanged(Collections.singleton("cast:192.168.0.239:8009"));
        directory.serviceLost("_googlecast._tcp|Cast-pc");
        receivers.selectionChanged(Collections.singleton("cast:192.168.0.239:8009"));
        assertEquals("192.168.0.239:8009\tCast-pc", storage.text);
    }

    @Test
    public void aSelectedReceiverThatWasNeverNamedIsRememberedByItsAddress() {
        receivers.selectionChanged(Collections.singleton("cast:192.168.0.50:8009"));
        assertEquals("192.168.0.50:8009", storage.text);
        assertEquals("192.168.0.50:8009 (Cast, offline)", receivers.receivers().get(0).getDisplayString());
    }

    @Test
    public void garbageIdsAndNullAreIgnored() {
        receivers.selectionChanged(null);
        receivers.selectionChanged(new HashSet<>(Arrays.asList("cast:", "cast:not an endpoint", "cast:192.168.0.1:99999", null, "")));
        assertNull(storage.text);
        assertTrue(receivers.receivers().isEmpty());
    }

    @Test
    public void onlySixteenSelectedReceiversAreRemembered() {
        HashSet<String> ids = new HashSet<>();
        for (int i = 1; i <= 30; i++) {
            ids.add("cast:10.0.0." + i + ":8009");
        }
        receivers.selectionChanged(ids);
        assertEquals(16, new CastStoredReceivers(storage, 16).list().size());
    }
}
