/*
 * Copyright (C) 2026 The helluvaOS Project and Co.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.wm.shell.desktopmode

import android.app.ActivityManager.RunningTaskInfo
import android.os.IBinder
import android.view.SurfaceControl
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import com.android.wm.shell.transition.Transitions

/**
 * The windows that got a place on a desktop, but did not appear yet.
 *
 * The desktop repository adds a window when its transition is ready. If the display turns before
 * that, the repository does not know the window, and its place is still for the old rotation.
 */
class LaunchingDesktopTasks : Transitions.TransitionObserver {
    private val tasks = mutableMapOf<IBinder, RunningTaskInfo>()

    /** Remembers [task] until [transition] is ready, if [wct] gives bounds to it. */
    fun add(transition: IBinder, task: RunningTaskInfo, wct: WindowContainerTransaction?) {
        val change = wct?.changes?.get(task.token.asBinder()) ?: return
        if (change.configuration.windowConfiguration.bounds.isEmpty) return
        tasks[transition] = task
    }

    /** Returns the windows that will appear on this display. */
    fun onDisplay(displayId: Int): List<RunningTaskInfo> =
        tasks.values.filter { it.displayId == displayId }

    override fun onTransitionReady(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
    ) {
        tasks.remove(transition)
    }

    override fun onTransitionMerged(merged: IBinder, playing: IBinder) {
        tasks.remove(merged)
    }

    override fun onTransitionFinished(transition: IBinder, aborted: Boolean) {
        tasks.remove(transition)
    }
}
