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

    private static final String[] KEYS = {"search_types_label", "search_type_music", "search_type_video", "search_type_image",
            "search_type_not_supported", "search_results_title_typed",
            "search_fields_label", "search_field_title", "search_field_artist", "search_field_album", "search_field_other", "search_field_other_detail"};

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
    public void theDialogOffersTheKindsOfContentAsBoxesThatAreNeverAllCleared() throws Exception {
        String code = code();
        assertTrue("a box for each kind", code.contains("typeBoxes"));
        for (String key : new String[]{"search_types_label", "search_type_music", "search_type_video", "search_type_image"}) {
            assertTrue(key, code.contains("R.string." + key));
        }
        assertTrue("the explanation for a server that can not filter", code.contains("R.string.search_type_not_supported"));
        int listener = code.indexOf("box.setOnClickListener(", code.indexOf("SearchMediaType.values()"));
        int end = code.indexOf("typeBoxes.put(", listener);
        assertTrue(listener > 0 && end > listener);
        assertTrue("the last kind stays checked (in the tap of a box)", code.substring(listener, end).contains("noneChecked(typeBoxes)"));
        assertTrue("and what is remembered is the tap", code.substring(listener, end).contains("PREF_SEARCH_MEDIA_TYPE"));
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
        assertTrue("nothing stored means music", code.contains("SearchMediaTypes.fromPreference("));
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

    @Test
    public void theDialogOffersTheFieldsToLookInAsBoxesThatAreNeverAllCleared() throws Exception {
        String code = code();
        assertTrue("a box for each field", code.contains("android.widget.CheckBox"));
        assertTrue(code.contains("SearchField.values()"));
        for (String key : new String[]{"search_fields_label", "search_field_title", "search_field_artist", "search_field_album", "search_field_other",
                "search_field_other_detail"}) {
            assertTrue(key, code.contains("R.string." + key));
        }
        int listener = code.indexOf("box.setOnClickListener(", code.indexOf("SearchField.values()"));
        int end = code.indexOf("fieldBoxes.put(", listener);
        assertTrue(listener > 0 && end > listener);
        assertTrue("the last field stays checked (in the tap of a box)", code.substring(listener, end).contains("noneChecked(fieldBoxes)"));
        assertTrue("and what is remembered is the tap", code.substring(listener, end).contains("PREF_SEARCH_FIELDS"));
        assertTrue("remembered only when the user taps", code.contains("PREF_SEARCH_FIELDS"));
        assertTrue("nothing stored means the title", code.contains("SearchFields.fromPreference("));
    }

    @Test
    public void theServerIsAskedOffTheMainThreadWhichFieldsItCanSearchAndTheChoiceGoesIntoThePosition() throws Exception {
        String code = code();
        int dialog = code.indexOf("private void showSearchDialog()");
        int ask = code.indexOf("searchableProperties(", dialog);
        assertTrue(ask > dialog);
        assertTrue("on a worker thread (the capabilities are read from the network)",
                code.substring(Math.max(dialog, ask - 600), ask).contains("new Thread("));
        assertTrue("a field the server can not search can not be chosen", code.contains(".searchableOn("));
        assertTrue("the choice is reduced to what the server can search (asked of the server, not guessed)",
                code.contains("selectedFields.resolve(supported ? client.searchableProperties(device)"));
        assertTrue("the position carries the fields", code.contains("SearchPosition.objectId(text, types, fields)"));
        assertTrue("the dialog scrolls on a small screen", code.contains("android.widget.ScrollView"));
    }

    @Test
    public void everyLocaleHasTheFieldStringsAndTheOtherFieldIsAShortWordForTheTitle() throws Exception {
        for (String locale : LOCALES) {
            String shortWord = stringOf(locale, "search_field_other");
            String detail = stringOf(locale, "search_field_other_detail");
            assertNotNull(locale, shortWord);
            assertNotNull(locale, detail);
            assertTrue(locale + " the box says more than the title", detail.length() > shortWord.length());
        }
    }

    private static String upnpClientCode() throws Exception {
        File file = new File("src/main/java/de/yaacc/upnp/UpnpClient.java");
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    @Test
    public void theSearchOfTheClientUsesOnlyTheChosenPropertiesInEveryFormAndKeepsThemInTheKeyAndThePosition() throws Exception {
        String code = upnpClientCode();
        assertTrue("the fields are resolved against the server's properties", code.contains(".resolve(properties)"));
        assertTrue("the chosen properties", code.contains("fields.restrict(properties)"));
        assertTrue("in every form of the search", code.contains("SearchCriteria.form(level, freeText, chosen, types)"));
        assertTrue("a remembered form of one choice is not taken for another", code.contains("types.code() + \"\\n\" + fields.code()"));
        assertTrue("the fields of a position reach the search", code.contains("SearchPosition.fields(pos.getObjectId())"));
    }
}
