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
package de.yaacc.multiroom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The renderer's output can also be a Sendspin player or a group of players that this phone's hub leads (owner, 2026-11-30): the setting
 * {@code settings_renderer_output} gets the value {@code sendspin}, the target is the receiver id in {@code settings_renderer_output_sendspin}.
 */
public class SnapcastRendererOutputSendspinTest {

    private static final String TARGET = "sendspin:192.168.0.7:8928";

    private static SnapcastRendererOutput.StringSource prefs(String... pairs) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            values.put(pairs[i], pairs[i + 1]);
        }
        return values::get;
    }

    @Test
    public void theSendspinOutputIsReadWithItsTarget() {
        SnapcastRendererOutput.Setting setting = SnapcastRendererOutput.read(prefs(SnapcastRendererOutput.KEY_OUTPUT, "sendspin",
                SnapcastRendererOutput.KEY_SENDSPIN, TARGET));
        assertEquals(SnapcastRendererOutput.Mode.SENDSPIN, setting.mode());
        assertEquals(TARGET, setting.receiverId());
        assertFalse(setting.isDamaged());
    }

    @Test
    public void theSendspinOutputWithNoTargetIsNotDamagedButHasNoTarget() {
        SnapcastRendererOutput.Setting setting = SnapcastRendererOutput.read(prefs(SnapcastRendererOutput.KEY_OUTPUT, "sendspin"));
        assertEquals(SnapcastRendererOutput.Mode.SENDSPIN, setting.mode());
        assertNull(setting.receiverId());
        assertFalse(setting.isDamaged());
    }

    @Test
    public void aTargetThatIsNoReceiverIdIsDamagedAndThisDevicePlays() {
        for (String bad : new String[]{"snapcast:x:y", "has\u0000control", "sendspin:" + String.join("", Collections_nCopies(300, "x")), "  "}) {
            SnapcastRendererOutput.Setting setting = SnapcastRendererOutput.read(prefs(SnapcastRendererOutput.KEY_OUTPUT, "sendspin",
                    SnapcastRendererOutput.KEY_SENDSPIN, bad));
            if (bad.trim().isEmpty()) {
                assertEquals("blank is no target", SnapcastRendererOutput.Mode.SENDSPIN, setting.mode());
                continue;
            }
            assertEquals(SnapcastRendererOutput.Mode.THIS_DEVICE, setting.mode());
            assertTrue(setting.isDamaged());
        }
    }

    private static java.util.List<String> Collections_nCopies(int n, String s) {
        return java.util.Collections.nCopies(n, s);
    }

    @Test
    public void theOutputKeyTellsTheSendspinTargetsApart() {
        SnapcastRendererOutput.Setting a = SnapcastRendererOutput.read(prefs(SnapcastRendererOutput.KEY_OUTPUT, "sendspin",
                SnapcastRendererOutput.KEY_SENDSPIN, TARGET));
        SnapcastRendererOutput.Setting b = SnapcastRendererOutput.read(prefs(SnapcastRendererOutput.KEY_OUTPUT, "sendspin",
                SnapcastRendererOutput.KEY_SENDSPIN, "sendspin:192.168.0.8:8928"));
        assertEquals("sendspin:" + TARGET, SnapcastRendererOutput.outputKey(a));
        assertTrue(SnapcastRendererOutput.isStale(SnapcastRendererOutput.outputKey(a), b));
        assertFalse(SnapcastRendererOutput.isStale(SnapcastRendererOutput.outputKey(a), a));
        assertTrue(SnapcastRendererOutput.isStale("device", a));
    }

    @Test
    public void aPlayOfMusicGoesToTheSendspinTargetWithoutAnyWait() {
        SnapcastRendererOutput.Setting setting = SnapcastRendererOutput.read(prefs(SnapcastRendererOutput.KEY_OUTPUT, "sendspin",
                SnapcastRendererOutput.KEY_SENDSPIN, TARGET));
        SnapcastRendererOutput.Probe probe = new SnapcastRendererOutput.Probe() {
            @Override
            public SnapcastRendererOutput.GroupFacts facts(String receiverId) {
                throw new AssertionError("a Snapcast server is not asked for a Sendspin target");
            }

            @Override
            public void wake(String receiverId) {
                throw new AssertionError("nothing is woken");
            }
        };
        SnapcastRendererOutput.Waiter waiter = new SnapcastRendererOutput.Waiter() {
            @Override
            public long nowMillis() {
                return 0;
            }

            @Override
            public void sleep(long millis) {
                throw new AssertionError("no wait");
            }
        };
        SnapcastRendererOutput.Decision decision = SnapcastRendererOutput.resolve(setting,
                SnapcastRendererOutput.contentOf(Arrays.asList("audio/mpeg")), probe, waiter, 4000L, new SnapcastRendererOutput.UnreachableMemory());
        assertEquals(SnapcastRendererOutput.Output.SENDSPIN, decision.output());
        assertEquals(SnapcastRendererOutput.Problem.NONE, decision.problem());
        assertEquals(TARGET, decision.receiverId());
    }

    @Test
    public void sendspinPlaysMusicOnlyAndNeedsATarget() {
        SnapcastRendererOutput.Setting chosen = SnapcastRendererOutput.read(prefs(SnapcastRendererOutput.KEY_OUTPUT, "sendspin",
                SnapcastRendererOutput.KEY_SENDSPIN, TARGET));
        SnapcastRendererOutput.Setting none = SnapcastRendererOutput.read(prefs(SnapcastRendererOutput.KEY_OUTPUT, "sendspin"));
        assertEquals(SnapcastRendererOutput.Problem.NOT_MUSIC,
                SnapcastRendererOutput.decide(chosen, SnapcastRendererOutput.Content.NOT_MUSIC, null).problem());
        assertEquals(SnapcastRendererOutput.Problem.UNKNOWN_TYPE,
                SnapcastRendererOutput.decide(chosen, SnapcastRendererOutput.Content.UNKNOWN_TYPE, null).problem());
        SnapcastRendererOutput.Decision noTarget = SnapcastRendererOutput.decide(none, SnapcastRendererOutput.Content.PLAYABLE, null);
        assertEquals(SnapcastRendererOutput.Output.NONE, noTarget.output());
        assertEquals(SnapcastRendererOutput.Problem.NO_SENDSPIN_CHOSEN, noTarget.problem());
    }

    @Test
    public void theTargetOfTheSendspinOutputIsNotARememberedSnapcastServer() {
        SnapcastRendererOutput.Setting setting = SnapcastRendererOutput.read(prefs(SnapcastRendererOutput.KEY_OUTPUT, "sendspin",
                SnapcastRendererOutput.KEY_SENDSPIN, TARGET));
        assertTrue(SnapcastRendererOutput.withRendererGroup(java.util.Collections.<String>emptyList(), setting).isEmpty());
    }
}
