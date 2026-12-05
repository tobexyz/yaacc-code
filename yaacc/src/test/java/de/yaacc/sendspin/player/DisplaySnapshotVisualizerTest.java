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
package de.yaacc.sendspin.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.yaacc.sendspin.client.DisplayRoles;
import de.yaacc.sendspin.session.VisualizerMessages;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;

/** The visualizer in the snapshot of the display screen: it is something to show, and the screen is no light while it streams. */
public class DisplaySnapshotVisualizerTest {

    private static final long NOW = 9_000_000L;

    private static DisplayRoles streaming() throws Exception {
        DisplayRoles roles = new DisplayRoles();
        String start = VisualizerMessages.streamStart(NOW, Arrays.asList("loudness", "spectrum"), 30,
                new VisualizerMessages.Spectrum(2, "mel", 40, 16000), null);
        roles.startVisualizer(VisualizerMessages.parseStreamStart(new JSONObject(start).getJSONObject("payload")));
        return roles;
    }

    @Test
    public void withoutTheVisualizerThereIsNothingToShow() {
        DisplaySnapshot s = DisplaySnapshot.of(new DisplayRoles(), NOW, "Server");
        assertNull(s.visualizer);
        assertTrue(s.isEmpty());
        assertFalse(s.showsContent());
    }

    @Test
    public void aStreamingVisualizerIsContentEvenBeforeTheFirstFrame() throws Exception {
        DisplaySnapshot s = DisplaySnapshot.of(streaming(), NOW, "Server");
        assertFalse("the screen is not empty: the bars wait for the first frame", s.isEmpty());
        assertTrue("it is no light of colours only", s.showsContent());
        assertEquals(-1, s.visualizer.loudness);
        assertNull(s.visualizer.spectrum);
    }

    @Test
    public void aValueIsTheShareOfABarAndNeverOutsideIt() {
        assertEquals(0f, DisplayRoles.VisualizerView.level(-1), 0f);
        assertEquals(0f, DisplayRoles.VisualizerView.level(0), 0f);
        assertEquals(0.5f, DisplayRoles.VisualizerView.level(32768), 0.001f);
        assertEquals(1f, DisplayRoles.VisualizerView.level(65535), 0f);
        assertEquals(1f, DisplayRoles.VisualizerView.level(70000), 0f);
    }

    @Test
    public void theFramesThatAreDueAreInTheSnapshot() throws Exception {
        DisplayRoles roles = streaming();
        byte[] loudness = VisualizerMessages.loudness(NOW + 10, 30000);
        roles.onVisualizerMessage(VisualizerMessages.TYPE_LOUDNESS, loudness, NOW);
        roles.onVisualizerMessage(VisualizerMessages.TYPE_SPECTRUM, VisualizerMessages.spectrum(NOW + 10, new int[]{100, 65535}), NOW);

        assertEquals(-1, DisplaySnapshot.of(roles, NOW + 9, "S").visualizer.loudness);
        DisplaySnapshot s = DisplaySnapshot.of(roles, NOW + 10, "S");
        assertEquals(30000, s.visualizer.loudness);
        assertEquals(65535, s.visualizer.spectrum[1]);
    }
}
