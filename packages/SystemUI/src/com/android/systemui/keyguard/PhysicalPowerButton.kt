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

package com.android.systemui.keyguard

import android.content.Context
import android.content.res.Resources
import android.graphics.PointF
import android.graphics.Rect
import android.hardware.display.DisplayManagerGlobal
import android.util.DisplayUtils
import android.util.RotationUtils
import android.view.Display
import android.view.Surface
import com.android.systemui.res.R

/**
 * Location of the center of the physical power button, in pixels of the natural orientation of the
 * display. The button is on the right edge if [naturalX] is null. The location is for a display
 * that is [panelWidth] pixels wide, and scales with the resolution. Without [panelWidth], the
 * location does not scale.
 */
data class PhysicalPowerButton(
    val naturalX: Float?,
    val naturalY: Float,
    val panelWidth: Int? = null,
) {

    /** An edge of the display in its current rotation. */
    enum class Edge {
        LEFT,
        TOP,
        RIGHT,
        BOTTOM,
    }

    /** The button in a display of [width] x [height] pixels that is in [rotation]. */
    fun getPosition(rotation: Int, width: Int, height: Int): PointF {
        val sideways = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        val naturalWidth = (if (sideways) height else width).toFloat()
        val naturalHeight = (if (sideways) width else height).toFloat()
        val scale = if (panelWidth == null) 1f else naturalWidth / panelWidth
        return PointF(naturalX?.times(scale) ?: naturalWidth, naturalY * scale).also {
            RotationUtils.rotatePointF(it, rotation, naturalWidth, naturalHeight)
        }
    }

    /** The edge that is nearest to the button in a display that is in [rotation]. */
    fun getEdge(rotation: Int, width: Int, height: Int): Edge {
        val position = getPosition(rotation, width, height)
        // Compare in this order so that a button in a corner stays on a side edge.
        return listOf(
                Edge.RIGHT to width - position.x,
                Edge.LEFT to position.x,
                Edge.TOP to position.y,
                Edge.BOTTOM to height - position.y,
            )
            .minBy { it.second }
            .first
    }

    /** Bounds of a third of the display size, against the edge of the button. */
    fun getLaunchBounds(rotation: Int, width: Int, height: Int): Rect {
        val position = getPosition(rotation, width, height)
        val launchWidth = width / 3f
        val launchHeight = height / 3f
        val bounds =
            Rect(
                (position.x - launchWidth / 2f).toInt(),
                (position.y - launchHeight / 2f).toInt(),
                (position.x + launchWidth / 2f).toInt(),
                (position.y + launchHeight / 2f).toInt(),
            )
        when (getEdge(rotation, width, height)) {
            Edge.LEFT -> {
                bounds.left = 0
                bounds.right = launchWidth.toInt()
            }
            Edge.TOP -> {
                bounds.top = 0
                bounds.bottom = launchHeight.toInt()
            }
            Edge.RIGHT -> {
                bounds.left = (width - launchWidth).toInt()
                bounds.right = width
            }
            Edge.BOTTOM -> {
                bounds.top = (height - launchHeight).toInt()
                bounds.bottom = height
            }
        }
        return bounds
    }

    companion object {
        /** Reads the location from the device configuration. */
        @JvmStatic
        fun fromResources(resources: Resources): PhysicalPowerButton {
            val x =
                try {
                    resources
                        .getDimensionPixelSize(
                            R.dimen.physical_power_button_center_screen_location_x
                        )
                        .toFloat()
                } catch (e: Resources.NotFoundException) {
                    // @null: the button is on the right edge.
                    null
                }
            val y =
                resources
                    .getDimensionPixelSize(R.dimen.physical_power_button_center_screen_location_y)
                    .toFloat()
            val modes =
                DisplayManagerGlobal.getInstance()
                    .getDisplayInfo(Display.DEFAULT_DISPLAY)
                    ?.supportedModes
            val panelWidth = DisplayUtils.getMaximumResolutionDisplayMode(modes)?.physicalWidth
            return PhysicalPowerButton(x, y, panelWidth)
        }

        /** The rotation of the display that [context] is on. */
        @JvmStatic
        fun getDisplayRotation(context: Context): Int =
            context.resources.configuration.windowConfiguration.displayRotation.coerceAtLeast(
                Surface.ROTATION_0
            )
    }
}
