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

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The switches of Sendspin and Snapcast on the first page switch the <b>services</b> of the protocol (the player and the server of this phone; receiving needs only
 * the support setting), so their labels say so and are the titles of the settings that they are the switch of: "Sendspin services", "Snapcast services" (issue 354: the
 * label "Sendspin" alone read as the switch of the protocol altogether). The same in every locale. Plain JVM: the resources are read from the module directory.
 */
public class ServiceSwitchLabelsTest {

    private static final String[] LOCALES = {"values", "values-de", "values-es", "values-fr", "values-nl", "values-pt", "values-zh"};

    private static String stringOf(String locale, String file, String name) throws Exception {
        File xml = new File("src/main/res/" + locale + "/" + file);
        String text = new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("<string name=\"" + Pattern.quote(name) + "\"[^>]*>(.*?)</string>", Pattern.DOTALL).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    @Test
    public void theLabelOfTheSendspinSwitchIsTheTitleOfTheSettingInEveryLocale() throws Exception {
        for (String locale : LOCALES) {
            String label = stringOf(locale, "strings.xml", "sendspin_switch_label");
            assertNotNull(locale, label);
            assertEquals(locale, stringOf(locale, "setting_strings.xml", "settings_sendspin_services_title"), label);
        }
    }

    @Test
    public void theLabelOfTheSnapcastSwitchIsTheTitleOfTheSettingInEveryLocale() throws Exception {
        for (String locale : LOCALES) {
            String label = stringOf(locale, "strings.xml", "snapcast_switch_label");
            assertNotNull(locale, label);
            assertEquals(locale, stringOf(locale, "setting_strings.xml", "settings_snapcast_services_title"), label);
        }
    }
}
