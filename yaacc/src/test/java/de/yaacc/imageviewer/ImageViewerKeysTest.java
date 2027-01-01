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
package de.yaacc.imageviewer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The picture viewer has no view that takes the focus, so the keys of a remote control are handled by the screen (issue 350).
 */
public class ImageViewerKeysTest {

    @Test
    public void leftGoesToThePreviousPictureAndRightToTheNext() {
        assertEquals(-1, ImageViewerKeys.pageDelta(KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(1, ImageViewerKeys.pageDelta(KeyEvent.KEYCODE_DPAD_RIGHT));
    }

    @Test
    public void theMediaKeysDoTheSame() {
        assertEquals(-1, ImageViewerKeys.pageDelta(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        assertEquals(1, ImageViewerKeys.pageDelta(KeyEvent.KEYCODE_MEDIA_NEXT));
    }

    @Test
    public void otherKeysDoNotPage() {
        assertEquals(0, ImageViewerKeys.pageDelta(KeyEvent.KEYCODE_DPAD_UP));
        assertEquals(0, ImageViewerKeys.pageDelta(KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(0, ImageViewerKeys.pageDelta(KeyEvent.KEYCODE_DPAD_CENTER));
        assertEquals(0, ImageViewerKeys.pageDelta(KeyEvent.KEYCODE_A));
        assertEquals(0, ImageViewerKeys.pageDelta(KeyEvent.KEYCODE_BACK));
    }

    @Test
    public void everyArrowKeyAndCenterShowTheControls() {
        assertTrue(ImageViewerKeys.showsControls(KeyEvent.KEYCODE_DPAD_UP));
        assertTrue(ImageViewerKeys.showsControls(KeyEvent.KEYCODE_DPAD_DOWN));
        assertTrue(ImageViewerKeys.showsControls(KeyEvent.KEYCODE_DPAD_LEFT));
        assertTrue(ImageViewerKeys.showsControls(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertTrue(ImageViewerKeys.showsControls(KeyEvent.KEYCODE_DPAD_CENTER));
        assertFalse(ImageViewerKeys.showsControls(KeyEvent.KEYCODE_BACK));
        assertFalse(ImageViewerKeys.showsControls(KeyEvent.KEYCODE_VOLUME_UP));
    }

    @Test
    public void aKeyWithSeveralPicturesPagesAndShowsTheControls() {
        ImageViewerKeys.Action right = ImageViewerKeys.of(KeyEvent.KEYCODE_DPAD_RIGHT, true);
        assertTrue(right.handled);
        assertTrue(right.showControls);
        assertEquals(1, right.step);
        assertEquals(-1, ImageViewerKeys.of(KeyEvent.KEYCODE_DPAD_LEFT, true).step);
        assertEquals(1, ImageViewerKeys.of(KeyEvent.KEYCODE_MEDIA_NEXT, true).step);
        assertEquals(-1, ImageViewerKeys.of(KeyEvent.KEYCODE_MEDIA_PREVIOUS, true).step);
    }

    @Test
    public void aSinglePictureHasNothingToPageToButTheKeyIsStillUsed() {
        ImageViewerKeys.Action left = ImageViewerKeys.of(KeyEvent.KEYCODE_DPAD_LEFT, false);
        assertEquals(0, left.step);
        assertTrue(left.handled);
        assertTrue(left.showControls);
        assertEquals(0, ImageViewerKeys.of(KeyEvent.KEYCODE_MEDIA_NEXT, false).step);
    }

    @Test
    public void upDownAndCenterShowTheControlsWithoutPaging() {
        for (int key : new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER}) {
            ImageViewerKeys.Action a = ImageViewerKeys.of(key, true);
            assertTrue(a.handled);
            assertTrue(a.showControls);
            assertEquals(0, a.step);
        }
    }

    @Test
    public void aMediaKeyPagesWithoutShowingTheControls() {
        ImageViewerKeys.Action a = ImageViewerKeys.of(KeyEvent.KEYCODE_MEDIA_NEXT, true);
        assertTrue(a.handled);
        assertFalse(a.showControls);
    }

    @Test
    public void otherKeysAreLeftToTheSystem() {
        for (int key : new int[]{KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_A}) {
            ImageViewerKeys.Action a = ImageViewerKeys.of(key, true);
            assertFalse(a.handled);
            assertFalse(a.showControls);
            assertEquals(0, a.step);
        }
    }

    private static String code(String path) throws Exception {
        File file = new File(path);
        assertTrue("missing " + file.getAbsolutePath(), file.isFile());
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        return text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    @Test
    public void theScreenAppliesWhatTheRulesSay() throws Exception {
        String activity = code("src/main/java/de/yaacc/imageviewer/ImageViewerActivity.java").replaceAll("\\s+", " ");
        assertTrue("key handler", activity.contains("public boolean onKeyDown(int keyCode, KeyEvent event) {"));
        assertTrue("asks the rules with the number of pictures",
                activity.contains("ImageViewerKeys.of(keyCode, state != null && state.hasMultipleImages())"));
        assertTrue("controls", activity.contains("if (action.showControls) { viewModel.showControls(); resetControlHideTimer(); }"));
        assertTrue("paging", activity.contains("if (action.step > 0) { viewModel.next(); } else if (action.step < 0) { viewModel.previous(); }"));
        assertTrue("other keys go on", activity.contains("return action.handled || super.onKeyDown(keyCode, event);"));
    }
}
