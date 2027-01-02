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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Task 3.1: endpoints, ids, the service type and the TXT hints. */
public class CastAddressingTest {

    // ---- endpoint

    @Test
    public void aHostWithoutPortGetsTheCastPort() {
        CastEndpoint endpoint = CastEndpoint.parse("192.168.0.239");
        assertEquals(8009, endpoint.getPort());
        assertEquals("192.168.0.239:8009", endpoint.toString());
        assertEquals("192.168.0.239", endpoint.getHost());
        assertNotNull(endpoint.getAddress());
    }

    @Test
    public void aPortIsKeptAndTheHostNameIsNotResolved() {
        CastEndpoint endpoint = CastEndpoint.parse("ntbktobe-t14:5000");
        assertEquals("ntbktobe-t14:5000", endpoint.toString());
        assertEquals(5000, endpoint.getPort());
        assertNull("a host name is not looked up while parsing", endpoint.getAddress());
    }

    @Test
    public void anIpv6LiteralIsBracketedAndCanonical() {
        CastEndpoint a = CastEndpoint.parse("[fe80::1]:8009");
        CastEndpoint b = CastEndpoint.parse("[FE80:0:0:0:0:0:0:1]");
        assertEquals(a, b);
        assertTrue(a.toString().startsWith("[") && a.toString().endsWith("]:8009"));
    }

    @Test
    public void badTextIsRefused() {
        String[] bad = {null, "", " ", "http://192.168.0.1", "192.168.0.1:0", "192.168.0.1:70000", "192.168.0.1:abc", "a b", "host\n", "ünï.example",
                "[1.2.3.4]", "0.0.0.0", "224.0.0.1", "255.255.255.255", "host:1:2", "fe80::1%eth0", "a/b", "user@host"};
        for (String text : bad) {
            assertNull("accepted: " + text, CastEndpoint.parse(text));
        }
    }

    @Test
    public void theSameReceiverWrittenTwoWaysIsOneEndpoint() {
        assertEquals(CastEndpoint.parse("192.168.0.239"), CastEndpoint.parse("192.168.0.239:8009"));
        assertEquals(CastEndpoint.parse("192.168.0.239").hashCode(), CastEndpoint.parse("192.168.0.239:8009").hashCode());
        assertNotEquals(CastEndpoint.parse("192.168.0.239"), CastEndpoint.parse("192.168.0.239:46898"));
    }

    @Test
    public void canonicalParsingAcceptsOnlyTheCanonicalForm() {
        assertNotNull(CastEndpoint.parseCanonical("192.168.0.239:8009"));
        assertNull("no port is not canonical", CastEndpoint.parseCanonical("192.168.0.239"));
        assertNull(CastEndpoint.parseCanonical("[FE80:0:0:0:0:0:0:1]:8009"));
    }

    @Test
    public void anEndpointFromAResolvedAddress() throws Exception {
        CastEndpoint endpoint = CastEndpoint.fromAddress(InetAddress.getByAddress(new byte[]{(byte) 192, (byte) 168, 0, (byte) 239}), 8009);
        assertEquals("192.168.0.239:8009", endpoint.toString());
        assertNull(CastEndpoint.fromAddress(null, 8009));
        assertNull(CastEndpoint.fromAddress(InetAddress.getByAddress(new byte[]{1, 2, 3, 4}), 0));
        assertNull(CastEndpoint.fromAddress(InetAddress.getByAddress(new byte[]{1, 2, 3, 4}), 65536));
        assertNull(CastEndpoint.fromAddress(InetAddress.getByAddress(new byte[]{0, 0, 0, 0}), 8009));
    }

    // ---- id

    @Test
    public void theIdIsThePrefixAndTheCanonicalEndpoint() {
        CastEndpoint endpoint = CastEndpoint.parse("192.168.0.239");
        String id = CastReceiverId.of(endpoint);
        assertEquals("cast:192.168.0.239:8009", id);
        assertTrue(CastReceiverId.isCastId(id));
        assertEquals(endpoint, CastReceiverId.parse(id));
    }

    @Test
    public void anIpv6IdIsParsedFromTheRight() {
        CastEndpoint endpoint = CastEndpoint.parse("[fe80::1]:5000");
        assertEquals(endpoint, CastReceiverId.parse(CastReceiverId.of(endpoint)));
    }

    @Test
    public void aMalformedIdIsRefused() {
        char[] longHost = new char[400];
        Arrays.fill(longHost, 'a');
        String[] bad = {null, "", "cast:", "cast:192.168.0.239", "cast:192.168.0.239:70000", "snapcast:192.168.0.239:1705", "FCAST:192.168.0.239:8009",
                "cast:192.168.0.239:8009 ", "cast:" + new String(longHost) + ":8009", "uuid:1234", "cast:[FE80:0:0:0:0:0:0:1]:8009"};
        for (String id : bad) {
            assertNull("accepted: " + id, CastReceiverId.parse(id));
        }
        assertFalse(CastReceiverId.isCastId("snapcast:1:2"));
        assertFalse(CastReceiverId.isCastId(null));
    }

    // ---- service type

    @Test
    public void thePlatformsWritingsOfTheTypeAreRecognised() {
        for (String reported : new String[]{"_googlecast._tcp", "_googlecast._tcp.", "_GoogleCast._TCP.", " _googlecast._tcp.local.", "_googlecast._tcp.local"}) {
            assertTrue(reported, CastServiceType.isCast(reported));
            assertEquals("_googlecast._tcp", CastServiceType.canonical(reported));
        }
        for (String other : new String[]{null, "", "_snapcast._tcp.", "_fcast._udp.", "_fcastx._tcp.", "fcast"}) {
            assertFalse(String.valueOf(other), CastServiceType.isCast(other));
        }
    }

    @Test
    public void theServiceIdIsTypeAndName() {
        assertEquals("_googlecast._tcp|Cast-pc", CastServiceType.serviceId("_googlecast._tcp.", "Cast-pc"));
        assertEquals("_googlecast._tcp|", CastServiceType.serviceId("_googlecast._tcp.", null));
    }

    // ---- TXT hints

    private static Map<String, byte[]> txt(String... keyValue) {
        Map<String, byte[]> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValue.length; i += 2) {
            map.put(keyValue[i], keyValue[i + 1] == null ? null : keyValue[i + 1].getBytes(StandardCharsets.UTF_8));
        }
        return map;
    }

    private static final String ID = "0123456789ABCDEF0123456789abcdef";

    @Test
    public void aChromecastsRecords() {
        // what a Chromecast announces (id, cd, rm, ve, md, ic, fn, ca, st, bs, nf, rs)
        CastServiceTxt hints = CastServiceTxt.parse(txt("id", ID, "cd", ID, "rm", "", "ve", "05", "md", "Chromecast", "ic", "/setup/icon.png", "fn", "Living room",
                "ca", "4101", "st", "0", "bs", "FA8FCA8D0F8B", "nf", "1", "rs", ""));
        assertEquals(ID.toLowerCase(java.util.Locale.ROOT), hints.getDeviceId());
        assertEquals("Living room", hints.getFriendlyName());
        assertEquals("Chromecast", hints.getModel());
        assertEquals(Long.valueOf(4101), hints.getCapabilities());
        assertEquals(Integer.valueOf(0), hints.getStatus());
        assertTrue(hints.canPlayAudio());
        assertTrue(hints.canPlayVideo());
        assertFalse(hints.isGroup());
        assertFalse(hints.mayNotPlay());
    }

    @Test
    public void aSpeakerGroupIsRecognisedByItsModelOnly() {
        assertTrue(CastServiceTxt.parse(txt("md", "Google Cast Group")).isGroup());
        assertTrue(CastServiceTxt.parse(txt("md", "google cast group")).isGroup());
        assertFalse("bit 32 is set on single speakers too", CastServiceTxt.parse(txt("ca", "32")).isGroup());
        assertFalse(CastServiceTxt.parse(txt("md", "Google Home", "ca", "199204")).isGroup());
    }

    @Test
    public void aSpeakerPlaysAudioOnly() {
        CastServiceTxt speaker = CastServiceTxt.parse(txt("ca", "4"));
        assertTrue(speaker.canPlayAudio());
        assertFalse(speaker.canPlayVideo());
        assertFalse("audio is enough to be a media target", speaker.mayNotPlay());
    }

    @Test
    public void aDeviceThatSaysItHasNoOutputMayNotPlay() {
        CastServiceTxt nothing = CastServiceTxt.parse(txt("ca", "2"));
        assertFalse(nothing.canPlayAudio());
        assertFalse(nothing.canPlayVideo());
        assertTrue(nothing.mayNotPlay());
    }

    @Test
    public void aDeviceThatSaysNothingCountsAsAbleToPlay() {
        CastServiceTxt silent = CastServiceTxt.parse(txt("md", "Something"));
        assertTrue(silent.canPlayAudio());
        assertTrue(silent.canPlayVideo());
        assertFalse(silent.mayNotPlay());
    }

    @Test
    public void keysAreCaseInsensitive() {
        CastServiceTxt hints = CastServiceTxt.parse(txt("ID", ID, "FN", "x", "MD", "y", "CA", "4", "ST", "1", "RS", "Spotify"));
        assertEquals("x", hints.getFriendlyName());
        assertEquals("y", hints.getModel());
        assertEquals(Long.valueOf(4), hints.getCapabilities());
        assertEquals(Integer.valueOf(1), hints.getStatus());
        assertEquals("Spotify", hints.getStatusText());
        assertNotNull(hints.getDeviceId());
    }

    @Test
    public void valuesOfTheWrongShapeAreIgnored() {
        String[][] bad = {{"id", "short"}, {"id", ID + "0"}, {"id", "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"}, {"id", ""}, {"ca", "four"}, {"ca", "-1"}, {"ca", "99999999999"}, {"ca", "5000000000"},
                {"ca", "4.5"}, {"ca", ""}, {"st", "x"}, {"st", "100"}, {"st", "-1"}};
        for (String[] pair : bad) {
            CastServiceTxt hints = CastServiceTxt.parse(txt(pair[0], pair[1]));
            assertNull(pair[0] + "=" + pair[1], hints.getDeviceId());
            assertNull(pair[0] + "=" + pair[1], hints.getCapabilities());
            assertNull(pair[0] + "=" + pair[1], hints.getStatus());
        }
    }

    @Test
    public void textHintsAreCleanedAndCut() {
        char[] chars = new char[1000];
        Arrays.fill(chars, 'x');
        CastServiceTxt hints = CastServiceTxt.parse(txt("fn", "Li\u0000ving\n\u202e", "md", "Chrome\u200bcast"));
        assertEquals("Living", hints.getFriendlyName());
        assertEquals("Chromecast", hints.getModel());
        assertSame("a value of 1000 bytes is dropped, not cut", CastServiceTxt.EMPTY, CastServiceTxt.parse(txt("fn", new String(chars))));
        assertEquals(60, CastServiceTxt.parse(txt("fn", new String(chars, 0, 200))).getFriendlyName().length());
    }

    @Test
    public void nothingUsefulIsTheEmptyHints() {
        assertSame(CastServiceTxt.EMPTY, CastServiceTxt.parse(null));
        assertSame(CastServiceTxt.EMPTY, CastServiceTxt.parse(new HashMap<String, byte[]>()));
        assertSame(CastServiceTxt.EMPTY, CastServiceTxt.parse(txt("flag", null, "other", "x")));
        assertSame("a flag without value", CastServiceTxt.EMPTY, CastServiceTxt.parse(txt("fn", null)));
        assertSame("an empty name is no name", CastServiceTxt.EMPTY, CastServiceTxt.parse(txt("fn", "")));
    }

    @Test
    public void onlyThirtyTwoAttributesAreRead() {
        Map<String, byte[]> many = new LinkedHashMap<>();
        for (int i = 0; i < 40; i++) {
            many.put("k" + i, "x".getBytes(StandardCharsets.UTF_8));
        }
        many.put("fn", "late".getBytes(StandardCharsets.UTF_8)); // the 41st
        assertNull(CastServiceTxt.parse(many).getFriendlyName());
    }

    @Test
    public void equalHintsAreEqual() {
        assertEquals(CastServiceTxt.parse(txt("fn", "a", "ca", "4")), CastServiceTxt.parse(txt("ca", "4", "fn", "a")));
        assertNotEquals(CastServiceTxt.parse(txt("fn", "a")), CastServiceTxt.parse(txt("fn", "b")));
        assertEquals(CastServiceTxt.parse(txt("fn", "a")).hashCode(), CastServiceTxt.parse(txt("fn", "a")).hashCode());
    }
}
