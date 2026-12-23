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

package com.android.server.input

import android.platform.test.annotations.Presubmit
import android.view.InputDevice
import android.view.MotionEvent
import com.android.server.input.ThreeFingerScreenshotController.MotionEventAdapter
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests for the conversion of motion events in {@link ThreeFingerScreenshotController}.
 *
 * Build/Install/Run: atest InputTests:ThreeFingerScreenshotControllerTests
 */
@Presubmit
class ThreeFingerScreenshotControllerTests {
    private var screenshots = 0
    private val adapter =
        MotionEventAdapter(
            object : ThreeFingerSwipeDetector.Host {
                override fun isAllowed() = true

                override fun pilferPointers() {}

                override fun takeScreenshot() {
                    screenshots++
                }
            }
        )

    @Test
    fun touchscreen_takesAScreenshot() {
        swipe(distanceDp = 73f)
        assertEquals(1, screenshots)
    }

    @Test
    fun distance_isInDp() {
        swipe(distanceDp = 71f)
        assertEquals(0, screenshots)
    }

    @Test
    fun touchpad_isIgnored() {
        swipe(distanceDp = 100f, source = InputDevice.SOURCE_MOUSE)
        assertEquals(0, screenshots)
    }

    @Test
    fun stylus_isIgnored() {
        swipe(distanceDp = 100f, lastTool = MotionEvent.TOOL_TYPE_STYLUS)
        assertEquals(0, screenshots)
    }

    private fun swipe(
        distanceDp: Float,
        source: Int = InputDevice.SOURCE_TOUCHSCREEN,
        lastTool: Int = MotionEvent.TOOL_TYPE_FINGER,
    ) {
        send(MotionEvent.ACTION_DOWN, 1, 0f, source, lastTool)
        for (index in 1..2) {
            val action =
                MotionEvent.ACTION_POINTER_DOWN or
                    (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            send(action, index + 1, 0f, source, lastTool)
        }
        send(MotionEvent.ACTION_MOVE, 3, distanceDp, source, lastTool)
        send(MotionEvent.ACTION_CANCEL, 3, distanceDp, source, lastTool)
    }

    private fun send(action: Int, count: Int, distanceDp: Float, source: Int, lastTool: Int) {
        val properties =
            Array(count) {
                MotionEvent.PointerProperties().apply {
                    id = it
                    toolType = if (it == 2) lastTool else MotionEvent.TOOL_TYPE_FINGER
                }
            }
        val coords =
            Array(count) {
                MotionEvent.PointerCoords().apply {
                    x = (200f + 80 * it) * DENSITY
                    y = (200f + distanceDp) * DENSITY
                    pressure = 1f
                }
            }
        val event =
            MotionEvent.obtain(
                /* downTime= */ 0,
                /* eventTime= */ 0,
                action,
                count,
                properties,
                coords,
                /* metaState= */ 0,
                /* buttonState= */ 0,
                /* xPrecision= */ 1f,
                /* yPrecision= */ 1f,
                /* deviceId= */ 0,
                /* edgeFlags= */ 0,
                source,
                /* flags= */ 0,
            )
        adapter.onMotionEvent(event, DENSITY)
        event.recycle()
    }

    private companion object {
        const val DENSITY = 2.5f
    }
}
