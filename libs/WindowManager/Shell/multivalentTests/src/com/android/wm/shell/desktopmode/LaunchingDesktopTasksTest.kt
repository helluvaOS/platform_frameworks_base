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
import android.graphics.Rect
import android.os.Binder
import android.view.WindowManager.TRANSIT_OPEN
import android.window.TransitionInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

/** Tests for [LaunchingDesktopTasks]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class LaunchingDesktopTasksTest {
    private val launching = LaunchingDesktopTasks()
    private val transition = Binder()
    private val task = task(display = 0)

    @Test
    fun windowWithBounds_isKnownOnItsDisplayUntilReady() {
        launching.add(transition, task, bounds(task, Rect(0, 0, 500, 400)))
        assertThat(launching.onDisplay(0)).containsExactly(task)
        assertThat(launching.onDisplay(1)).isEmpty()

        launching.onTransitionReady(transition, TransitionInfo(TRANSIT_OPEN, 0), mock(), mock())
        assertThat(launching.onDisplay(0)).isEmpty()
    }

    @Test
    fun windowOfOtherTransition_staysKnown() {
        launching.add(transition, task, bounds(task, Rect(0, 0, 500, 400)))

        launching.onTransitionReady(Binder(), TransitionInfo(TRANSIT_OPEN, 0), mock(), mock())
        launching.onTransitionMerged(Binder(), transition)
        launching.onTransitionFinished(Binder(), aborted = false)

        assertThat(launching.onDisplay(0)).containsExactly(task)
    }

    @Test
    fun abortedOrMergedTransition_isForgotten() {
        val merged = Binder()
        launching.add(transition, task, bounds(task, Rect(0, 0, 500, 400)))
        launching.add(merged, task, bounds(task, Rect(0, 0, 500, 400)))

        launching.onTransitionFinished(transition, aborted = true)
        launching.onTransitionMerged(merged, Binder())

        assertThat(launching.onDisplay(0)).isEmpty()
    }

    @Test
    fun windowWithoutBounds_isNotKnown() {
        launching.add(Binder(), task, null)
        launching.add(Binder(), task, WindowContainerTransaction())
        launching.add(Binder(), task, bounds(task, Rect()))
        launching.add(Binder(), task, bounds(task(display = 0), Rect(0, 0, 500, 400)))

        assertThat(launching.onDisplay(0)).isEmpty()
    }

    private fun bounds(task: RunningTaskInfo, bounds: Rect) =
        WindowContainerTransaction().setBounds(task.token, bounds)

    private fun task(display: Int): RunningTaskInfo {
        val binder = Binder()
        val windowToken = mock<WindowContainerToken> { on { asBinder() } doReturn binder }
        return RunningTaskInfo().apply {
            displayId = display
            token = windowToken
        }
    }
}
