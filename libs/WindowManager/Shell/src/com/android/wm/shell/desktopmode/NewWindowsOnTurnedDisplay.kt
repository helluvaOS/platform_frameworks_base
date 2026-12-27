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

import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.graphics.Rect
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import com.android.wm.shell.shared.TransitionUtil

/**
 * Returns the changes that move new windows onto a display that turned while they opened.
 *
 * If an app starts after the turn was requested and before it is applied, the system gives the
 * window a place for the old rotation and does not ask the shell. The transition of the turn then
 * contains the new window.
 *
 * @param isDesk whether a task ID is the ID of a desk
 * @param stableBounds the area of a display without the system bars, after the turn
 */
fun moveNewWindowsOntoTurnedDisplay(
    info: TransitionInfo,
    isDesk: (Int) -> Boolean,
    stableBounds: (Int) -> Rect?,
): WindowContainerTransaction {
    val wct = WindowContainerTransaction()
    val turn =
        info.changes.find {
            it.hasFlags(TransitionInfo.FLAG_IS_DISPLAY) &&
                it.startRotation % 2 != it.endRotation % 2
        } ?: return wct
    val stable = stableBounds(turn.endDisplayId) ?: return wct
    for (change in info.changes) {
        val task = change.taskInfo ?: continue
        if (
            TransitionUtil.isOpeningMode(change.mode) &&
                change.endDisplayId == turn.endDisplayId &&
                task.windowingMode == WINDOWING_MODE_FREEFORM &&
                task.isResizeable &&
                isDesk(task.parentTaskId) &&
                !stable.contains(change.endAbsBounds)
        ) {
            wct.setBounds(
                task.token,
                rotatedWindowBounds(
                    change.endAbsBounds,
                    turn.startAbsBounds,
                    turn.endAbsBounds,
                    stable,
                ),
            )
        }
    }
    return wct
}
