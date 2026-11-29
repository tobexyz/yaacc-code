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
package de.yaacc.sendspin;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * Reads a value that may only be read on the main thread (ExoPlayer: position and duration) from another thread: the read is
 * posted to the main thread and waited for a short time; when it does not come (the main thread is busy) or fails, the last value is
 * used. On the main thread itself it is read at once. Never blocks the caller for longer than {@code timeoutMillis}.
 */
final class MainThreadRead {

    private final Executor main;
    private final long timeoutMillis;

    /** @param main runs a task on the main thread */
    MainThreadRead(Executor main, long timeoutMillis) {
        this.main = main;
        this.timeoutMillis = timeoutMillis;
    }

    <T> T read(boolean callerIsOnMain, Callable<T> task, T fallback) {
        if (callerIsOnMain) {
            try {
                return task.call();
            } catch (Exception e) {
                return fallback;
            }
        }
        FutureTask<T> future = new FutureTask<>(task);
        try {
            main.execute(future);
            return future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(false);
            return fallback;
        } catch (Exception e) { // timeout, a failed task, a main thread that takes no more work
            future.cancel(false);
            return fallback;
        }
    }
}
