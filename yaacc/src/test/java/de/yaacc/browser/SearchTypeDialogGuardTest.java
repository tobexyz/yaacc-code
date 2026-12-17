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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Issue 365: the search dialog lets the user limit the search to a kind of content (music, videos, pictures), so that the server
 * narrows its query. These guards pin the wiring of the dialog (it cannot be run on the JVM) and the strings of all locales.
 * Plain JVM: the sources and resources are read from the module directory, comments are stripped.
 */
public class SearchTypeDialogGuardTest {

    private static final String[] LOCALES = {"values", "values-de", "values-es", "values-fr", "values-nl", "values-pt", "values-zh"};

    private static final String[] KEYS = {"search_type_all", "search_type_music", "search_type_video", "search_type_image",
            "search_type_not_supported", "search_results_title_typed"};

    private static String code() throws Exception {
        File file = new File("src/main/java/de/yaacc/browser/ContentListFragment.java");
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    private static String stringOf(String locale, String name) throws Exception {
        File xml = new File("src/main/res/" + locale + "/strings.xml");
        String text = new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("<string name=\"" + Pattern.quote(name) + "\"[^>]*>(.*?)</string>", Pattern.DOTALL).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    @Test
    public void theDialogOffersTheKindsOfContentAsASingleChoice() throws Exception {
        String code = code();
        assertTrue("a single choice group in the dialog", code.contains("RadioGroup"));
        for (String key : new String[]{"search_type_all", "search_type_music", "search_type_video", "search_type_image"}) {
            assertTrue(key, code.contains("R.string." + key));
        }
        assertTrue("the explanation for a server that can not filter", code.contains("R.string.search_type_not_supported"));
    }

    @Test
    public void theServerIsAskedOffTheMainThreadWhetherItCanFilter() throws Exception {
        String code = code();
        assertTrue(code.contains("supportsMediaTypeFilter("));
        int dialog = code.indexOf("private void showSearchDialog()");
        int ask = code.indexOf("supportsMediaTypeFilter(", dialog);
        assertTrue(ask > dialog);
        String around = code.substring(Math.max(dialog, ask - 400), ask);
        assertTrue("on a worker thread (the capabilities are read from the network)", around.contains("new Thread("));
    }

    @Test
    public void theChoiceIsRememberedOnlyWhenTheUserTapsAndTheKindGoesIntoThePosition() throws Exception {
        String code = code();
        assertTrue(code.contains("SearchMediaType.fromCode("));
        assertTrue("the position carries the kind", code.contains("SearchPosition.objectId(text, "));
        assertTrue("the title says what was searched", code.contains("R.string.search_results_title_typed"));
        assertTrue("a kind the server can not filter is not used", code.contains(".usedWhen("));
    }

    @Test
    public void everyLocaleHasTheStrings() throws Exception {
        for (String locale : LOCALES) {
            for (String key : KEYS) {
                String value = stringOf(locale, key);
                assertNotNull(locale + " " + key, value);
                assertTrue(locale + " " + key, !value.trim().isEmpty());
            }
            assertEquals(locale, 2, stringOf(locale, "search_results_title_typed").split("%\\d\\$s", -1).length - 1);
        }
    }
}
