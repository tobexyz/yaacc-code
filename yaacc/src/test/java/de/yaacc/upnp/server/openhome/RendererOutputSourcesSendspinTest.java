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
package de.yaacc.upnp.server.openhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.yaacc.multiroom.SnapcastRendererOutput;
import de.yaacc.multiroom.SnapcastRendererSources;
import de.yaacc.multiroom.SnapcastRendererSources.Entry;

/** The Sendspin players and groups of this phone's hub are sources of the renderer's list; choosing one writes the same preferences as the screen. */
public class RendererOutputSourcesSendspinTest {

    private static final SnapcastRendererSources.Labels LABELS = new SnapcastRendererSources.Labels("Snapcast group", "Snapcast group (not available)",
            "Sendspin", "Sendspin (not available)");

    private final Map<String, String> stored = new HashMap<>();
    private final List<SnapcastRendererSources.SendspinRef> targets = new ArrayList<>();
    private final List<Map<String, String>> writes = new ArrayList<>();
    private final List<RendererOutputSources.Refusal> problems = new ArrayList<>();
    private final RendererOutputSources sources = new RendererOutputSources(stored::get, values -> {
        writes.add(new LinkedHashMap<>(values));
        stored.putAll(values);
    }, ArrayList::new, () -> new ArrayList<>(targets), LABELS, problems::add);

    private void known(String id, String name) {
        targets.add(new SnapcastRendererSources.SendspinRef(id, name));
    }

    private Entry sendspinEntry(String name) {
        for (Entry entry : sources.snapshot().entries()) {
            if (entry.kind() == SnapcastRendererSources.Kind.SENDSPIN && entry.name().equals(name)) {
                return entry;
            }
        }
        return null;
    }

    @Test
    public void thePlayersAndGroupsOfTheHubAreSourcesAfterThisDevice() {
        known("sendspin:192.168.0.7:8928", "Kitchen");
        known("sendspin-self:phone", "Living room");
        List<Entry> entries = sources.snapshot().entries();
        assertEquals(3, entries.size());
        assertEquals("This device", entries.get(0).name());
        assertEquals("Sendspin: Kitchen", entries.get(1).name());
        assertEquals("Sendspin: Living room", entries.get(2).name());
        assertTrue(entries.get(1).systemName().startsWith("sendspin-"));
        assertFalse("a token holds no address", entries.get(1).systemName().contains("192"));
        assertEquals(0, sources.snapshot().currentIndex());
    }

    @Test
    public void choosingASendspinSourceWritesTheOutputAndTheTarget() {
        known("sendspin:192.168.0.7:8928", "Kitchen");
        assertTrue(sources.select(sendspinEntry("Sendspin: Kitchen")));
        assertEquals(1, writes.size());
        assertEquals("sendspin", stored.get(SnapcastRendererOutput.KEY_OUTPUT));
        assertEquals("sendspin:192.168.0.7:8928", stored.get(SnapcastRendererOutput.KEY_SENDSPIN));
        assertEquals("the chosen source is the current one", "Sendspin: Kitchen", sources.snapshot().current().name());
    }

    @Test
    public void choosingTheCurrentTargetAgainChangesNothing() {
        known("sendspin:192.168.0.7:8928", "Kitchen");
        sources.select(sendspinEntry("Sendspin: Kitchen"));
        writes.clear();
        assertTrue(sources.select(sendspinEntry("Sendspin: Kitchen")));
        assertTrue(writes.isEmpty());
    }

    @Test
    public void aTargetThatVanishedIsRefusedWithNothingWritten() {
        known("sendspin:192.168.0.7:8928", "Kitchen");
        Entry entry = sendspinEntry("Sendspin: Kitchen");
        assertNotNull(entry);
        targets.clear();
        assertFalse(sources.select(entry));
        assertTrue(writes.isEmpty());
        assertEquals(RendererOutputSources.Refusal.GROUP_GONE, problems.get(0));
    }

    @Test
    public void backToThisDeviceIsWrittenAsTheDeviceOutput() {
        known("sendspin:192.168.0.7:8928", "Kitchen");
        sources.select(sendspinEntry("Sendspin: Kitchen"));
        assertTrue(sources.select(sources.snapshot().entries().get(0)));
        assertEquals("device", stored.get(SnapcastRendererOutput.KEY_OUTPUT));
    }

    @Test
    public void aChosenTargetThatIsNotKnownNowIsAPlaceholderThatIsTheCurrentSourceAndCanNotBeChosen() {
        stored.put(SnapcastRendererOutput.KEY_OUTPUT, "sendspin");
        stored.put(SnapcastRendererOutput.KEY_SENDSPIN, "sendspin:192.168.0.9:8928");
        SnapcastRendererSources.Snapshot snapshot = sources.snapshot();
        assertEquals(2, snapshot.entries().size());
        assertEquals(1, snapshot.currentIndex());
        assertFalse(snapshot.current().selectable());
        assertEquals("Sendspin (not available)", snapshot.current().name());
    }
}
