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

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

/**
 * Lets the arrow keys of a remote control reach the action bar (issue 350). The container of the support action bar blocks the focus on a device with
 * a touchscreen (touchscreenBlocksFocus, which is set for touch use): the focus search of the window skips the timer, exit and menu buttons, and a key up
 * from the first row of a list stays where it is. A phone, a tablet or Waydroid has a touchscreen, only a TV box has none. Registered by {@link Yaacc} for
 * every screen; the bar is looked up as the screen starts and resumes, because it exists only after the screen has set its content.
 */
public final class ActionBarKeys implements Application.ActivityLifecycleCallbacks {

    /** the container of the action bar: it blocks the focus for the keys no more */
    static void allowKeys(ViewGroup actionBarContainer) {
        if (actionBarContainer != null && actionBarContainer.getTouchscreenBlocksFocus()) {
            actionBarContainer.setTouchscreenBlocksFocus(false);
        }
    }

    static void allowKeys(Activity activity) {
        View bar = activity.findViewById(androidx.appcompat.R.id.action_bar_container);
        if (bar instanceof ViewGroup) {
            allowKeys((ViewGroup) bar);
        }
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
    }

    @Override
    public void onActivityStarted(Activity activity) {
        allowKeys(activity);
    }

    @Override
    public void onActivityResumed(Activity activity) {
        allowKeys(activity);
    }

    @Override
    public void onActivityPaused(Activity activity) {
    }

    @Override
    public void onActivityStopped(Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
    }
}
