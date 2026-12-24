/*
 * Copyright (C) 2026 Tobias Schoene
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package de.yaacc.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import de.yaacc.upnp.UpnpClient;

/**
 * A player that is made off the main thread binds the PlayerService in its constructor, and the connection is reported on the main
 * thread: it can arrive before the constructor of a subclass has assigned its fields. The Sendspin player builds ExoPlayer from the
 * sample rate it was given, so it read 0 and the app crashed ("sample rate out of range"). A subclass whose factory needs its own
 * fields now starts the service itself, as the last step of its constructor.
 */
public class AbstractPlayerDeferredStartTest {

    private final List<String> events = new ArrayList<>();
    private UpnpClient upnpClient;

    private class Eager extends LocalMediaSessionPlayer {
        Eager() {
            super(upnpClient, "Music", "M");
            events.add("constructed");
        }
    }

    private class Late extends LocalMediaSessionPlayer {
        Late() {
            super(upnpClient, "Music", "M");
            events.add("fields assigned");
            startService();
            events.add("constructed");
        }

        @Override
        protected boolean startsServiceLate() {
            return true;
        }
    }

    @Before
    public void setUp() {
        Context context = mock(Context.class);
        when(context.getString(anyInt())).thenAnswer(call -> "text" + call.getArgument(0));
        when(context.getSystemService(Context.NOTIFICATION_SERVICE)).thenReturn(mock(android.app.NotificationManager.class));
        when(context.getApplicationContext()).thenReturn(mock(de.yaacc.Yaacc.class));
        when(context.bindService(any(Intent.class), any(android.content.ServiceConnection.class), anyInt())).thenAnswer(call -> {
            events.add("bind");
            return true;
        });
        upnpClient = mock(UpnpClient.class);
        when(upnpClient.getContext()).thenReturn(context);
    }

    @Test
    public void aPlayerThatDoesNotAskStartsTheServiceInTheConstructorAsBefore() {
        new Eager();

        assertEquals(java.util.Arrays.asList("bind", "constructed"), events);
    }

    @Test
    public void aPlayerThatStartsLateBindsOnlyWhenItsFieldsAreAssigned() {
        new Late();

        assertEquals(java.util.Arrays.asList("fields assigned", "bind", "constructed"), events);
    }

    @Test
    public void theHookIsProtectedAndFalseByDefault() throws Exception {
        Method hook = AbstractPlayer.class.getDeclaredMethod("startsServiceLate");

        assertTrue(java.lang.reflect.Modifier.isProtected(hook.getModifiers()));
        assertFalse(new Eager().startsServiceLate());
    }

    @Test
    public void theSendspinPlayersWithFieldsInTheirFactoryStartTheServiceLast() throws Exception {
        for (String name : new String[]{"SendspinPlayer", "SendspinSourcePlayer", "SnapcastPlayer"}) {
            String source = new String(Files.readAllBytes(new File("src/main/java/de/yaacc/player/" + name + ".java").toPath()),
                    StandardCharsets.UTF_8);
            assertTrue(name + " overrides the hook", source.contains("protected boolean startsServiceLate() {\n        return true;"));
            // the call is the last statement of the constructor (after the field assignments), not a comment
            int constructor = source.indexOf("    public " + name + "(");
            int end = source.indexOf("\n    }\n", constructor);
            String body = source.substring(constructor, end + "\n    }\n".length());
            assertTrue(name + " starts the service as the last statement of its constructor",
                    body.endsWith("\n        startService();\n    }\n"));
        }
    }
}
