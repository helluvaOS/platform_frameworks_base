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
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.graphics.Rect
import android.os.Binder
import android.view.Surface.ROTATION_0
import android.view.Surface.ROTATION_180
import android.view.Surface.ROTATION_90
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_OPEN
import android.window.TransitionInfo
import android.window.TransitionInfo.Change
import android.window.WindowContainerToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

/** Tests for [moveNewWindowsOntoTurnedDisplay]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class NewWindowsOnTurnedDisplayTest {
    private val offScreen = Rect(427, 214, 2621, 1677)

    @Test
    fun newWindowOffScreen_getsRotatedBounds() {
        val window = window(offScreen)

        assertThat(boundsAfterTurn(window)).isEqualTo(Rect(0, 596, 2032, 2059))
    }

    @Test
    fun newWindowOnScreen_staysThere() {
        assertThat(boundsAfterTurn(window(Rect(284, 321, 1747, 2515)))).isNull()
    }

    @Test
    fun windowsThatAreNotNewResizeableDesktopWindows_stayThere() {
        assertThat(boundsAfterTurn(window(offScreen, mode = TRANSIT_CHANGE))).isNull()
        assertThat(boundsAfterTurn(window(offScreen, parent = -1))).isNull()
        assertThat(boundsAfterTurn(window(offScreen, resizeable = false))).isNull()
        assertThat(boundsAfterTurn(window(offScreen, windowing = WINDOWING_MODE_FULLSCREEN)))
            .isNull()
    }

    @Test
    fun noTurnBetweenPortraitAndLandscape_doesNothing() {
        assertThat(boundsAfterTurn(window(offScreen), turn = null)).isNull()
        assertThat(boundsAfterTurn(window(offScreen), turn = turn(ROTATION_180, ROTATION_0)))
            .isNull()
    }

    private fun boundsAfterTurn(
        window: Change,
        turn: Change? = turn(ROTATION_90, ROTATION_0),
    ): Rect? {
        val info = TransitionInfo(TRANSIT_CHANGE, 0)
        info.addChange(window)
        turn?.let { info.addChange(it) }
        val wct =
            moveNewWindowsOntoTurnedDisplay(info, { it == DESK }, { Rect(0, 86, 2032, 2908) })
        return wct.changes[window.taskInfo!!.token.asBinder()]
            ?.configuration
            ?.windowConfiguration
            ?.bounds
    }

    private fun turn(from: Int, to: Int) =
        Change(null, mock()).apply {
            mode = TRANSIT_CHANGE
            flags = TransitionInfo.FLAG_IS_DISPLAY
            setStartAbsBounds(Rect(0, 0, 3048, 2032))
            setEndAbsBounds(Rect(0, 0, 2032, 3048))
            setRotation(from, to)
        }

    private fun window(
        bounds: Rect,
        mode: Int = TRANSIT_OPEN,
        parent: Int = DESK,
        resizeable: Boolean = true,
        windowing: Int = WINDOWING_MODE_FREEFORM,
    ): Change {
        val binder = Binder()
        val windowToken = mock<WindowContainerToken> { on { asBinder() } doReturn binder }
        val task =
            RunningTaskInfo().apply {
                token = windowToken
                parentTaskId = parent
                isResizeable = resizeable
                configuration.windowConfiguration.windowingMode = windowing
            }
        return Change(windowToken, mock()).apply {
            this.mode = mode
            taskInfo = task
            setStartAbsBounds(bounds)
            setEndAbsBounds(bounds)
        }
    }

    private companion object {
        const val DESK = 6
    }
}
