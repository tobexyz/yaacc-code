/*
 *
 * Copyright (C) 2027 www.yaacc.de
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
package de.yaacc.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * The first page of the settings lists the features and each opens a sub page (#377). The file is read as it is, no Android needed: what
 * is checked is the structure the preference library relies on (a nested screen has a key; a dependency is found only inside the shown screen),
 * that no entry was lost on the way, and that the texts of the new rows exist in every language.
 */
public class SettingsScreensTest {

    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String APP = "http://schemas.android.com/apk/res-auto";

    /** The screens of the first page in their order, with the string of the title. */
    private static final String[][] SCREENS = {
            {"screen_appearance", "settings_category_appearance", "settings_screen_appearance_summary"},
            {"screen_browsing", "settings_category_browsing", "settings_screen_browsing_summary"},
            {"screen_playing", "settings_category_playing", "settings_screen_playing_summary"},
            {"screen_fcast", "settings_fcast_category", "settings_screen_fcast_summary"},
            {"screen_sendspin", "settings_sendspin_category", "settings_screen_sendspin_summary"},
            {"screen_snapcast", "settings_snapcast_category", "settings_screen_snapcast_summary"},
            {"screen_upnp_server", "settings_upnp_server_title", "settings_screen_upnp_server_summary"},
            {"renderer_settings_category", "settings_category_renderer_settings", "settings_screen_renderer_summary"},
    };

    /** Every key of an entry of the page before the change (62 entries; the 63rd key was the renderer category, now a page): none may get lost or doubled. */
    private static final String[] KEYS_BEFORE = {
            "@string/settings_browser_layout_key", "@string/settings_theme_key", "@string/settings_log_level_key",
            "@string/settings_autostart_chkbx", "@string/settings_selected_interface_key", "@string/settings_local_server_name_key",
            "@string/settings_swipe_chkbx", "@string/settings_thumbnails_chkbx", "@string/settings_browse_thumbnails_coverlookup_chkbx",
            "@string/settings_browse_load_threads_key", "@string/settings_browse_chunk_size_key", "@string/settings_browse_max_results_key",
            "@string/settings_default_duration_key", "@string/settings_silence_duration_key", "@string/settings_replay_playlist_chkbx",
            "@string/settings_music_player_shuffle_chkbx", "@string/image_viewer_settings_duration_key", "@string/settings_fcast_enabled",
            "@string/settings_fcast_v4", "@string/settings_fcast_receivers", "@string/settings_sendspin_enabled",
            "@string/settings_sendspin_services", "@string/settings_sendspin_advertise", "@string/settings_sendspin_announce",
            "@string/settings_sendspin_player", "@string/settings_sendspin_unpaired_servers", "@string/settings_sendspin_unpaired_players",
            "@string/settings_sendspin_legacy", "@string/settings_sendspin_player_pcm", "@string/settings_sendspin_player_flac",
            "@string/settings_sendspin_player_opus", "@string/settings_sendspin_player_show_cover",
            "@string/settings_sendspin_player_show_now_playing", "@string/settings_sendspin_player_show_colors",
            "@string/settings_sendspin_player_show_visualizer", "@string/settings_sendspin_players", "@string/settings_sendspin_servers",
            "@string/settings_snapcast_enabled", "@string/settings_snapcast_services", "@string/settings_snapcast_server",
            "@string/settings_snapcast_server_codec", "@string/settings_snapcast_client", "@string/settings_snapcast_client_open",
            "@string/settings_snapcast_feed_codec", "@string/settings_snapcast_servers", "@string/settings_local_server_chkbx",
            "@string/settings_local_server_proxy_chkbx", "@string/settings_proxy_restrict_receivers_chkbx",
            "@string/settings_local_server_receiver_chkbx", "@string/settings_renderer_output", "@string/settings_renderer_output_group",
            "@string/settings_renderer_output_sendspin", "@string/settings_local_server_provider_chkbx",
            "@string/settings_local_server_testcontent_chkbx", "@string/settings_local_server_media_filter_chkbx",
            "@string/settings_local_server_serve_images_chkbx", "@string/settings_local_server_serve_video_chkbx",
            "@string/settings_local_server_serve_music_chkbx", "@string/settings_local_server_serve_saf_chkbx",
            "@string/settings_sending_upnp_alive_interval_key", "@string/settings_upnp_if_filter_key", "@string/settings_local_device_uuid_key",
    };

    private static final String[] LOCALES = {"values", "values-de", "values-es", "values-fr", "values-nl", "values-pt", "values-zh"};

    private static Document document() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true); // the attributes are read by their namespace
        return factory.newDocumentBuilder().parse(new File("src/main/res/xml/preference.xml"));
    }

    private static List<Element> children(Element parent) {
        List<Element> result = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                result.add((Element) n);
            }
        }
        return result;
    }

    private static String key(Element e) {
        String k = e.getAttributeNS(ANDROID, "key");
        return k.isEmpty() ? e.getAttributeNS(APP, "key") : k;
    }

    private static boolean isScreen(Element e) {
        return e.getTagName().equals("PreferenceScreen");
    }

    private static void collectKeys(Element parent, List<String> into) {
        for (Element e : children(parent)) {
            if (!isScreen(e) && !e.getTagName().equals("PreferenceCategory") && !key(e).isEmpty()) {
                into.add(key(e));
            }
            collectKeys(e, into);
        }
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void theFirstPageHasOnlyTheRowsOfTheFeaturesInTheirOrder() throws Exception {
        Element root = document().getDocumentElement();
        List<Element> rows = children(root);
        assertEquals("one row for each feature and nothing else", SCREENS.length, rows.size());
        for (int i = 0; i < SCREENS.length; i++) {
            Element row = rows.get(i);
            assertTrue("row " + i + " is a screen: " + row.getTagName(), isScreen(row));
            assertEquals(SCREENS[i][0], key(row));
            assertEquals("@string/" + SCREENS[i][1], row.getAttributeNS(ANDROID, "title"));
            assertEquals("@string/" + SCREENS[i][2], row.getAttributeNS(ANDROID, "summary"));
        }
    }

    @Test
    public void noCategoryIsLeftAndTheRowsCarryNoEntriesOfTheirOwnAtTheTopLevel() throws Exception {
        assertFalse(read("src/main/res/xml/preference.xml").contains("<PreferenceCategory"));
    }

    @Test
    public void everyPageHasEntriesExceptTheRendererPageThatIsFilledWhenItOpens() throws Exception {
        for (Element screen : children(document().getDocumentElement())) {
            if (key(screen).equals("renderer_settings_category")) {
                assertEquals("filled by SettingsFragment", 0, children(screen).size());
            } else {
                assertFalse(key(screen) + " is empty", children(screen).isEmpty());
                for (Element entry : children(screen)) {
                    assertFalse("no page in a page: " + key(entry), isScreen(entry));
                }
            }
        }
    }

    @Test
    public void everyEntryOfTheOldPageIsStillThereExactlyOnce() throws Exception {
        List<String> keys = new ArrayList<>();
        collectKeys(document().getDocumentElement(), keys);
        List<String> expected = Arrays.asList(KEYS_BEFORE);
        assertEquals(62, expected.size());
        assertEquals("no entry doubled", keys.size(), new HashSet<>(keys).size());
        Set<String> lost = new HashSet<>(expected);
        lost.removeAll(keys);
        Set<String> added = new HashSet<>(keys);
        added.removeAll(expected);
        assertTrue("lost: " + lost, lost.isEmpty());
        assertTrue("new: " + added, added.isEmpty());
    }

    @Test
    public void aDependencyNeverLeavesItsPageBecauseTheLibraryResolvesItInTheShownScreenOnly() throws Exception {
        for (Element screen : children(document().getDocumentElement())) {
            List<String> keysOnThePage = new ArrayList<>();
            collectKeys(screen, keysOnThePage);
            for (Element entry : children(screen)) {
                String dependency = entry.getAttributeNS(ANDROID, "dependency");
                if (!dependency.isEmpty()) {
                    assertTrue(key(screen) + ": " + key(entry) + " depends on " + dependency + " which is on another page",
                            keysOnThePage.contains(dependency));
                }
            }
        }
    }

    @Test
    public void everyRowHasItsSummaryInEveryLanguage() throws Exception {
        for (String locale : LOCALES) {
            String xml = read("src/main/res/" + locale + "/setting_strings.xml");
            for (String[] screen : SCREENS) {
                Matcher m = Pattern.compile("<string name=\"" + screen[2] + "\">([^<]+)</string>").matcher(xml);
                assertTrue(locale + " lacks " + screen[2], m.find());
                assertFalse(locale + " has an empty " + screen[2], m.group(1).trim().isEmpty());
            }
        }
    }

    @Test
    public void theSummariesAreShortLinesOfOneSentence() throws Exception {
        Map<String, String> english = new LinkedHashMap<>();
        Matcher m = Pattern.compile("<string name=\"(settings_screen_[a-z_]+_summary)\">([^<]+)</string>")
                .matcher(read("src/main/res/values/setting_strings.xml"));
        while (m.find()) {
            english.put(m.group(1), m.group(2));
        }
        assertEquals(SCREENS.length, english.size());
        for (Map.Entry<String, String> e : english.entrySet()) {
            assertNotNull(e.getKey());
            assertTrue(e.getKey() + " is too long for a row: " + e.getValue(), e.getValue().length() <= 70);
            assertFalse(e.getKey() + " is a sentence with a full stop", e.getValue().endsWith("."));
        }
    }
}
