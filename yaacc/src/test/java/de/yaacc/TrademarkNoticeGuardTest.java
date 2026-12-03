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
package de.yaacc;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The About text of the app (in every language) and the About page of the documentation name the trademarks of the protocols YAACC speaks
 * and say that the app is not affiliated with their owners, not only FCast and FUTO (see {@code FCastDocsGuardTest} for that notice).
 */
public class TrademarkNoticeGuardTest {

    private static final String[] LOCALES = {"values", "values-de", "values-es", "values-fr", "values-nl", "values-pt", "values-zh"};
    /** The names of the products and owners the notice must mention, written the same in every language. */
    private static final String[] NAMES = {"Yamaha", "MusicCast", "Sendspin", "Open Home Foundation", "Snapcast", "OpenHome", "UPnP",
            "DLNA", "FCast", "FUTO", "YAACC"};

    private static String read(String path) throws Exception {
        File file = new File(path);
        assertTrue("missing " + file.getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void theAboutTextOfTheAppNamesTheTrademarksInEveryLanguage() throws Exception {
        Pattern pattern = Pattern.compile("<string name=\"app_descrip\">(.*?)</string>", Pattern.DOTALL);
        for (String locale : LOCALES) {
            Matcher matcher = pattern.matcher(read("src/main/res/" + locale + "/strings.xml"));
            assertTrue(locale, matcher.find());
            for (String name : NAMES) {
                assertTrue(locale + " does not name " + name, matcher.group(1).contains(name));
            }
        }
    }

    @Test
    public void theAboutPageOfTheDocumentationNamesTheTrademarks() throws Exception {
        String about = read("../docs/about.md");
        for (String name : NAMES) {
            assertTrue("about.md does not name " + name, about.contains(name));
        }
        assertTrue(about.contains("not affiliated with, authorized or endorsed by any of them"));
    }

    @Test
    public void theAboutLinesOfTheProtocolSettingsSayThatYaaccIsNotAffiliated() throws Exception {
        String settings = read("src/main/res/values/setting_strings.xml");
        for (String key : new String[]{"settings_snapcast_about_summary", "settings_sendspin_about_summary", "settings_fcast_about_summary"}) {
            Matcher matcher = Pattern.compile("<string name=\"" + key + "\">(.*?)</string>", Pattern.DOTALL).matcher(settings);
            assertTrue(key, matcher.find());
            assertTrue(key + " lacks the notice", matcher.group(1).contains("not affiliated with"));
        }
    }
}
