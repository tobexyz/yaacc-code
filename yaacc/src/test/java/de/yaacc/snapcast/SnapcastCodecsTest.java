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
package de.yaacc.snapcast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

/**
 * The codec of the stream that a Snapcast server sends to its clients, as the settings choose it (owner, 2026-12-01): FLAC is the default,
 * PCM the plain choice, Opus only from Android 10. Two lists: the stream the phone makes on a server it feeds, and the streams of the phone's
 * own server. Plain JVM.
 */
public class SnapcastCodecsTest {

    private static final int ANDROID_9 = 28;
    private static final int ANDROID_10 = 29;

    @Test
    public void flacAndPcmAreChoosableEverywhereAndOpusFromAndroid10() {
        assertEquals(Arrays.asList("flac", "pcm"), SnapcastCodecs.choices(ANDROID_9));
        assertEquals(Arrays.asList("flac", "pcm", "opus"), SnapcastCodecs.choices(ANDROID_10));
    }

    @Test
    public void aChoiceThatCanNotBeUsedIsTheDefault() {
        assertEquals("opus", SnapcastCodecs.normalize("opus", ANDROID_10));
        assertEquals("pcm", SnapcastCodecs.normalize("pcm", ANDROID_9));
        assertEquals("flac", SnapcastCodecs.normalize("opus", ANDROID_9));
        assertEquals("flac", SnapcastCodecs.normalize("vorbis", ANDROID_10));
        assertEquals("flac", SnapcastCodecs.normalize(null, ANDROID_10));
        assertEquals("flac", SnapcastCodecs.normalize("", ANDROID_10));
    }

    @Test
    public void theOwnServerUsesItsListAndAnotherServerTheFeedList() {
        assertEquals("pcm", SnapcastCodecs.forFeed(true, "pcm", "opus", ANDROID_10));
        assertEquals("opus", SnapcastCodecs.forFeed(false, "pcm", "opus", ANDROID_10));
        assertEquals("flac", SnapcastCodecs.forFeed(false, "pcm", "opus", ANDROID_9));
    }

    @Test
    public void aServerIsTheOwnOneOnlyWhileItRunsAtItsControlPortOnAnAddressOfThePhone() {
        assertTrue(SnapcastCodecs.isOwnServer("192.168.0.155", 1705, true, 1705, host -> true));
        assertFalse("not running", SnapcastCodecs.isOwnServer("192.168.0.155", 1705, false, 1705, host -> true));
        assertFalse("another port", SnapcastCodecs.isOwnServer("192.168.0.155", 1706, true, 1705, host -> true));
        assertFalse("another phone", SnapcastCodecs.isOwnServer("192.168.0.51", 1705, true, 1705, host -> false));
        assertFalse("no host", SnapcastCodecs.isOwnServer(null, 1705, true, 1705, host -> true));
        assertFalse("a check that fails", SnapcastCodecs.isOwnServer("x", 1705, true, 1705, host -> {
            throw new IllegalStateException("no interfaces");
        }));
    }

    // ---- the settings

    private final Map<String, String> stored = new HashMap<>();
    private final SnapcastSettings.StringSource preferences = (key, def) -> stored.containsKey(key) ? stored.get(key) : def;

    @Test
    public void bothListsStartWithFlacAndKeepTheirOwnChoice() {
        assertEquals("flac", SnapcastSettings.feedCodec(preferences, ANDROID_10));
        assertEquals("flac", SnapcastSettings.serverCodec(preferences, ANDROID_10));

        stored.put(SnapcastSettings.KEY_FEED_CODEC, "opus");
        stored.put(SnapcastSettings.KEY_SERVER_CODEC, "pcm");

        assertEquals("opus", SnapcastSettings.feedCodec(preferences, ANDROID_10));
        assertEquals("pcm", SnapcastSettings.serverCodec(preferences, ANDROID_10));
        assertEquals("a phone below Android 10 falls back to FLAC", "flac", SnapcastSettings.feedCodec(preferences, ANDROID_9));
    }

    @Test
    public void noSourceOrADamagedValueIsFlac() {
        assertEquals("flac", SnapcastSettings.feedCodec(null, ANDROID_10));
        assertEquals("flac", SnapcastSettings.serverCodec((key, def) -> {
            throw new ClassCastException("damaged");
        }, ANDROID_10));
    }

    // ---- the screen

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/res/" + path).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void theScreenHasBothListsWithFlacAsTheDefaultAndTheirSwitchesAsDependencies() throws Exception {
        String xml = read("xml/preference.xml");
        assertListWith(xml, "settings_snapcast_feed_codec", "settings_snapcast_enabled");
        assertListWith(xml, "settings_snapcast_server_codec", "settings_snapcast_server");
    }

    private static void assertListWith(String xml, String key, String dependency) {
        int at = xml.indexOf("android:key=\"@string/" + key + "\"");
        assertTrue(key, at > 0);
        int start = xml.lastIndexOf("<ListPreference", at);
        int end = xml.indexOf("/>", at);
        String element = xml.substring(start, end);
        assertTrue(element, element.contains("android:defaultValue=\"flac\""));
        assertTrue(element, element.contains("android:dependency=\"@string/" + dependency + "\""));
        assertTrue(element, element.contains("@array/snapcast_codec_values"));
    }

    @Test
    public void theKeysAreStringResourcesAndTheValuesAreTheCodecNames() throws Exception {
        String english = read("values/setting_strings.xml");
        assertTrue(english.contains("<string name=\"" + SnapcastSettings.KEY_FEED_CODEC + "\" translatable=\"false\">"
                + SnapcastSettings.KEY_FEED_CODEC + "</string>"));
        assertTrue(english.contains("<string name=\"" + SnapcastSettings.KEY_SERVER_CODEC + "\" translatable=\"false\">"
                + SnapcastSettings.KEY_SERVER_CODEC + "</string>"));
        assertTrue(english.replaceAll("\\s+", " ").contains("<item>flac</item> <item>pcm</item> <item>opus</item>"));
    }

    @Test
    public void everyLanguageHasTheTextsAndThreeEntries() throws Exception {
        for (String locale : new String[]{"values", "values-de", "values-fr", "values-es", "values-nl", "values-pt", "values-zh"}) {
            String text = read(locale + "/setting_strings.xml");
            for (String name : new String[]{"settings_snapcast_feed_codec_title", "settings_snapcast_feed_codec_summary",
                    "settings_snapcast_server_codec_title", "settings_snapcast_server_codec_summary"}) {
                assertTrue(locale + " lacks " + name, text.contains("<string name=\"" + name + "\">"));
            }
            int at = text.indexOf("<string-array name=\"snapcast_codec_entries\">");
            assertTrue(locale + " lacks the entries", at > 0);
            String array = text.substring(at, text.indexOf("</string-array>", at));
            assertEquals(locale, 3, array.split("<item>", -1).length - 1);
        }
    }
}
