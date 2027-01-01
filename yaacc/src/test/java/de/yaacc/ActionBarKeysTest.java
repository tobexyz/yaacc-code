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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.view.ViewGroup;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The arrow keys reach the action bar (issue 350, found by the D-pad test): the container of the action bar blocks the focus on a device with a touchscreen
 * (touchscreenBlocksFocus), so no key from the list below ever got to the timer, exit and menu buttons. {@link ActionBarKeys} switches that off; the
 * application does it for every screen as it starts and resumes. Plain JVM.
 */
public class ActionBarKeysTest {

    @Test
    public void aBarThatBlocksTheFocusIsOpenedForTheKeys() {
        ViewGroup bar = mock(ViewGroup.class);
        when(bar.getTouchscreenBlocksFocus()).thenReturn(true);
        ActionBarKeys.allowKeys(bar);
        verify(bar).setTouchscreenBlocksFocus(false);
    }

    @Test
    public void aBarThatDoesNotBlockIsLeftAlone() {
        ViewGroup bar = mock(ViewGroup.class);
        when(bar.getTouchscreenBlocksFocus()).thenReturn(false);
        ActionBarKeys.allowKeys(bar);
        verify(bar, never()).setTouchscreenBlocksFocus(false);
    }

    @Test
    public void aScreenWithoutAnActionBarIsNoProblem() {
        ActionBarKeys.allowKeys((ViewGroup) null);
    }

    private static String code(String path) throws Exception {
        File file = new File(path);
        assertTrue("missing " + file.getAbsolutePath(), file.isFile());
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    @Test
    public void everyScreenIsOpenedWhenItStartsAndWhenItResumes() throws Exception {
        String app = code("src/main/java/de/yaacc/Yaacc.java");
        assertTrue("registered", app.contains("registerActivityLifecycleCallbacks(new ActionBarKeys())"));
        String keys = code("src/main/java/de/yaacc/ActionBarKeys.java");
        // the container that blocks the focus, not the toolbar inside it (which does not block and would make the call do nothing)
        assertTrue("container id", keys.contains("findViewById(androidx.appcompat.R.id.action_bar_container)"));
        int started = keys.indexOf("public void onActivityStarted");
        int resumed = keys.indexOf("public void onActivityResumed");
        assertTrue(started >= 0 && resumed > started);
        assertTrue("started", keys.substring(started, resumed).contains("allowKeys(activity)"));
        assertTrue("resumed", keys.substring(resumed, keys.indexOf("public void onActivityPaused")).contains("allowKeys(activity)"));
    }
}
