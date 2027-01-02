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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.net.InetAddress;
import java.util.Collections;
import java.util.List;

/** Task 3.2 (the pure parts): the setting, the discovery log and the report text. */
public class CastDiscoveryTextTest {

    // ---- setting

    @Test
    public void castIsOnByDefaultAndTheStoredChoiceWins() {
        assertTrue(CastSettings.isSupportEnabled((key, def) -> def));
        assertFalse(CastSettings.isSupportEnabled((key, def) -> false));
        assertTrue(CastSettings.isSupportEnabled((key, def) -> true));
        assertEquals(CastSettings.KEY_SUPPORT, "settings_cast_enabled");
    }

    @Test
    public void theSearchRunsWhileCastIsOn() {
        assertTrue(CastSettings.isSearchEnabled((key, def) -> def));
        assertFalse(CastSettings.isSearchEnabled((key, def) -> !CastSettings.KEY_SUPPORT.equals(key) && def));
    }

    @Test
    public void aDamagedValueOrNoSourceMeansOff() {
        assertFalse(CastSettings.isSupportEnabled(null));
        assertFalse(CastSettings.isSupportEnabled((key, def) -> {
            throw new ClassCastException("not a boolean");
        }));
    }

    @Test
    public void onlyTheSupportKeyIsTheSwitch() {
        assertTrue(CastSettings.isSupportKey("settings_cast_enabled"));
        assertFalse(CastSettings.isSupportKey("settings_fcast_enabled"));
        assertFalse(CastSettings.isSupportKey(null));
    }

    // ---- log

    @Test
    public void theLogKeepsTheLastHundredEventsAndCountsAll() {
        CastDiscoveryLog log = new CastDiscoveryLog();
        log.scanStarted();
        for (int i = 0; i < 250; i++) {
            log.record(log.scanId(), CastDiscoveryLog.Kind.FOUND, "n" + i, 0, "");
        }
        CastDiscoveryLog.Snapshot snapshot = log.snapshot();
        assertEquals(100, snapshot.getEvents().size());
        assertEquals("oldest first", "n150", snapshot.getEvents().get(0).getName());
        assertEquals("n249", snapshot.getEvents().get(99).getName());
        assertEquals(250, snapshot.count(CastDiscoveryLog.Kind.FOUND));
        assertEquals(0, snapshot.count(CastDiscoveryLog.Kind.LOST));
        assertEquals(1, snapshot.getScans());
    }

    @Test
    public void namesFromTheNetworkAreCleanedInTheLog() {
        CastDiscoveryLog log = new CastDiscoveryLog();
        char[] chars = new char[500];
        java.util.Arrays.fill(chars, 'x');
        log.record(1, CastDiscoveryLog.Kind.FOUND, "TV\u0000\n‮", 0, "");
        log.record(1, CastDiscoveryLog.Kind.FOUND, new String(chars), 0, new String(chars));
        log.record(1, CastDiscoveryLog.Kind.LOST, null, 0, null);
        List<CastDiscoveryLog.Event> events = log.snapshot().getEvents();
        assertEquals("TV", events.get(0).getName());
        assertEquals(64, events.get(1).getName().length());
        assertEquals(80, events.get(1).getDetail().length());
        assertEquals("", events.get(2).getName());
    }

    @Test
    public void anEmptyLogHasASnapshot() {
        CastDiscoveryLog.Snapshot snapshot = new CastDiscoveryLog().snapshot();
        assertEquals(0, snapshot.getEvents().size());
        assertEquals(0, snapshot.count(CastDiscoveryLog.Kind.RESOLVED));
    }

    // ---- report

    private static List<CastDirectory.Entry> oneReceiver() throws Exception {
        CastDirectory directory = new CastDirectory(() -> 0L, 30_000);
        directory.serviceFound("_googlecast._tcp|Cast-pc", "Cast-pc", InetAddress.getByAddress(new byte[]{(byte) 192, (byte) 168, 0, (byte) 239}), 8009,
                CastServiceTxt.parse(Collections.singletonMap("md", "Chromecast".getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        return directory.snapshot();
    }

    @Test
    public void theReportNamesTheStateTheReceiversAndTheEvents() throws Exception {
        CastDiscoveryLog log = new CastDiscoveryLog();
        log.scanStarted();
        log.record(1, CastDiscoveryLog.Kind.BROWSE_REQUESTED, "_googlecast._tcp", 0, "");
        log.record(1, CastDiscoveryLog.Kind.FOUND, "Cast-pc", 0, "");
        log.record(1, CastDiscoveryLog.Kind.RESOLVE_FAILED, "Cast-pc", 3, "");
        log.record(1, CastDiscoveryLog.Kind.RESOLVED, "Cast-pc", 0, "192.168.0.239:8009");
        String report = CastDiscoveryReport.build(new CastDiscoveryReport.Facts(true, true, true, CastDiscoveryReport.LockState.HELD, "Pixel 7"),
                oneReceiver(), log.snapshot());
        assertTrue(report, report.contains("device: Pixel 7"));
        assertTrue(report.contains("Cast support (the switch; the search runs while it is on): on"));
        assertTrue(report.contains("searching now: yes"));
        assertTrue(report.contains("Wi-Fi: connected"));
        assertTrue(report.contains("multicast lock: held"));
        assertTrue(report.contains("service type browsed: _googlecast._tcp"));
        assertTrue(report.contains("Cast-pc  192.168.0.239:8009  [found by the network]  Chromecast"));
        assertTrue(report.contains("FAILURE_ALREADY_ACTIVE (3)"));
        assertTrue(report.contains("resolved \"Cast-pc\" 192.168.0.239:8009"));
        assertFalse("something was found: no hint about an empty network", report.contains("Nothing was announced"));
    }

    @Test
    public void theReportExplainsAnEmptyScan() {
        CastDiscoveryLog log = new CastDiscoveryLog();
        log.scanStarted();
        log.record(1, CastDiscoveryLog.Kind.BROWSE_STARTED, "_googlecast._tcp", 0, "");
        String report = CastDiscoveryReport.build(new CastDiscoveryReport.Facts(true, false, false, CastDiscoveryReport.LockState.FAILED, null),
                Collections.<CastDirectory.Entry>emptyList(), log.snapshot());
        assertTrue(report, report.contains("Nothing was announced"));
        assertTrue(report.contains("UDP 5353"));
        assertTrue(report.contains("Wi-Fi: not connected"));
        assertTrue(report.contains("multicast lock: failed"));
        assertTrue(report.contains("device: ?"));
        assertTrue(report.contains("receivers known: 0"));
    }

    @Test
    public void aSwitchedOffDiscoveryGetsNoHintAboutTheNetwork() {
        String report = CastDiscoveryReport.build(new CastDiscoveryReport.Facts(false, false, null, CastDiscoveryReport.LockState.NOT_HELD, "x"),
                Collections.<CastDirectory.Entry>emptyList(), new CastDiscoveryLog().snapshot());
        assertTrue(report.contains("Cast support (the switch; the search runs while it is on): off"));
        assertTrue(report.contains("Wi-Fi: unknown"));
        assertFalse(report.contains("Nothing was announced"));
    }
}
