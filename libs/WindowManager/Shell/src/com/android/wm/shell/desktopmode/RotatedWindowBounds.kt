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

import android.graphics.Rect

/**
 * Returns the bounds of a free window after the display turned.
 *
 * The window keeps its size and its relative position. Only a side that is longer than the free
 * area of the turned display becomes shorter. The result is always in the free area, so the user
 * can reach the header with the close button.
 *
 * @param bounds the window before the turn
 * @param oldDisplay the display before the turn, from 0, 0
 * @param newDisplay the display after the turn, from 0, 0
 * @param newStable the area of the new display without the system bars
 */
fun rotatedWindowBounds(bounds: Rect, oldDisplay: Rect, newDisplay: Rect, newStable: Rect): Rect {
    val width = minOf(bounds.width(), newStable.width())
    val height = minOf(bounds.height(), newStable.height())
    val left =
        relativePosition(
            bounds.left,
            oldDisplay.width() - bounds.width(),
            newDisplay.width() - width,
        )
    val top =
        relativePosition(
            bounds.top,
            oldDisplay.height() - bounds.height(),
            newDisplay.height() - height,
        )
    return Rect(0, 0, width, height).apply {
        offsetTo(
            left.coerceIn(newStable.left, newStable.right - width),
            top.coerceIn(newStable.top, newStable.bottom - height),
        )
    }
}

/** Keeps the ratio between the space before the window and all free space. */
private fun relativePosition(start: Int, oldFree: Int, newFree: Int): Int =
    if (oldFree <= 0) newFree / 2 else (start.toDouble() * newFree / oldFree).toInt()
