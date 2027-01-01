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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** The gears of the first page open the sub page of their feature (#377), and the title bar follows the page. */
public class SettingsScreenTargetTest {

    @Test
    public void theGearOfSnapcastAndSendspinNamesThePageOfTheFeature() {
        assertEquals("screen_snapcast", SnapcastSettingsTarget.screenKey(SnapcastSettingsTarget.SNAPCAST));
        assertEquals("screen_sendspin", SnapcastSettingsTarget.screenKey(SnapcastSettingsTarget.SENDSPIN));
    }

    @Test
    public void anythingElseOpensNoPage() {
        assertNull(SnapcastSettingsTarget.screenKey(null));
        assertNull(SnapcastSettingsTarget.screenKey(""));
        assertNull(SnapcastSettingsTarget.screenKey("settings_theme_key"));
        assertNull(SnapcastSettingsTarget.screenKey("screen_upnp_server")); // a page cannot be asked for by its own key from outside
    }

    @Test
    public void theEntryThatTheGearScrollsToIsOnTheNamedPage() throws Exception {
        String xml = new String(Files.readAllBytes(new File("src/main/res/xml/preference.xml").toPath()), StandardCharsets.UTF_8);
        for (String entry : new String[]{SnapcastSettingsTarget.SNAPCAST, SnapcastSettingsTarget.SENDSPIN}) {
            String screen = SnapcastSettingsTarget.screenKey(entry);
            int start = xml.indexOf("android:key=\"" + screen + "\"");
            int end = xml.indexOf("</PreferenceScreen>", start);
            assertTrue(screen + " missing", start > 0);
            String block = xml.substring(start, end);
            assertTrue(entry + " is not on " + screen, block.contains("android:key=\"@string/" + stringNameOf(entry) + "\""));
        }
    }

    /** The key in the XML is the name of a string whose value is the key that is stored. */
    private static String stringNameOf(String storedKey) throws Exception {
        String strings = new String(Files.readAllBytes(new File("src/main/res/values/setting_strings.xml").toPath()), StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<string name=\"([^\"]+)\"[^>]*>" + java.util.regex.Pattern.quote(storedKey)
                + "</string>").matcher(strings);
        assertTrue("no string for " + storedKey, m.find());
        return m.group(1);
    }

    @Test
    public void theTitleIsThatOfThePageAndSettingsOnTheList() {
        assertEquals("Settings", SettingsTitles.forPage(null, "Sendspin", "Settings"));
        assertEquals("Sendspin", SettingsTitles.forPage("screen_sendspin", "Sendspin", "Settings"));
        assertEquals("a page without a title", "Settings", SettingsTitles.forPage("screen_sendspin", null, "Settings"));
        assertEquals("a blank title", "Settings", SettingsTitles.forPage("screen_sendspin", "  ", "Settings"));
    }
}
