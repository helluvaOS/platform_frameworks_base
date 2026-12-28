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

import android.graphics.PointF
import android.graphics.Rect
import android.view.Surface.ROTATION_0
import android.view.Surface.ROTATION_180
import android.view.Surface.ROTATION_270
import android.view.Surface.ROTATION_90
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.PhysicalPowerButton.Edge
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class PhysicalPowerButtonTest : SysuiTestCase() {

    @Test
    fun defaultLocation_isOnTheRightEdgeOfAPortraitDisplay() {
        val button = PhysicalPowerButton(naturalX = null, naturalY = 620f)

        button.check(ROTATION_0, PORTRAIT, PointF(1080f, 620f), Edge.RIGHT)
        button.check(ROTATION_90, LANDSCAPE, PointF(620f, 0f), Edge.TOP)
        button.check(ROTATION_180, PORTRAIT, PointF(0f, 1780f), Edge.LEFT)
        button.check(ROTATION_270, LANDSCAPE, PointF(1780f, 1080f), Edge.BOTTOM)
    }

    @Test
    fun leftEdge_followsTheRotation() {
        val button = PhysicalPowerButton(naturalX = 0f, naturalY = 620f)

        button.check(ROTATION_0, PORTRAIT, PointF(0f, 620f), Edge.LEFT)
        button.check(ROTATION_90, LANDSCAPE, PointF(620f, 1080f), Edge.BOTTOM)
        button.check(ROTATION_180, PORTRAIT, PointF(1080f, 1780f), Edge.RIGHT)
        button.check(ROTATION_270, LANDSCAPE, PointF(1780f, 0f), Edge.TOP)
    }

    @Test
    fun topEdge_followsTheRotation() {
        val button = PhysicalPowerButton(naturalX = 900f, naturalY = 0f)

        button.check(ROTATION_0, PORTRAIT, PointF(900f, 0f), Edge.TOP)
        button.check(ROTATION_90, LANDSCAPE, PointF(0f, 180f), Edge.LEFT)
        button.check(ROTATION_180, PORTRAIT, PointF(180f, 2400f), Edge.BOTTOM)
        button.check(ROTATION_270, LANDSCAPE, PointF(2400f, 900f), Edge.RIGHT)
    }

    @Test
    fun location_scalesWithTheResolution() {
        val top = PhysicalPowerButton(naturalX = 1800f, naturalY = 0f, panelWidth = 2160)
        val right = PhysicalPowerButton(naturalX = null, naturalY = 1240f, panelWidth = 2160)

        top.check(ROTATION_0, PORTRAIT, PointF(900f, 0f), Edge.TOP)
        top.check(ROTATION_270, LANDSCAPE, PointF(2400f, 900f), Edge.RIGHT)
        right.check(ROTATION_0, PORTRAIT, PointF(1080f, 620f), Edge.RIGHT)
    }

    @Test
    fun corner_prefersASideEdge() {
        assertThat(PhysicalPowerButton(null, 0f).getEdge(ROTATION_0, 1080, 2400))
            .isEqualTo(Edge.RIGHT)
        assertThat(PhysicalPowerButton(0f, 0f).getEdge(ROTATION_0, 1080, 2400))
            .isEqualTo(Edge.LEFT)
    }

    @Test
    fun launchBounds_touchTheEdgeOfTheButton() {
        val right = PhysicalPowerButton(null, 620f)
        assertThat(right.getLaunchBounds(ROTATION_0, 1080, 2400))
            .isEqualTo(Rect(720, 220, 1080, 1020))
        assertThat(right.getLaunchBounds(ROTATION_270, 2400, 1080))
            .isEqualTo(Rect(1380, 720, 2180, 1080))

        val top = PhysicalPowerButton(900f, 0f)
        assertThat(top.getLaunchBounds(ROTATION_0, 1080, 2400))
            .isEqualTo(Rect(720, 0, 1080, 800))
        assertThat(top.getLaunchBounds(ROTATION_90, 2400, 1080))
            .isEqualTo(Rect(0, 0, 800, 360))
    }

    private fun PhysicalPowerButton.check(
        rotation: Int,
        size: Pair<Int, Int>,
        position: PointF,
        edge: Edge,
    ) {
        val (width, height) = size
        assertThat(getPosition(rotation, width, height)).isEqualTo(position)
        assertThat(getEdge(rotation, width, height)).isEqualTo(edge)
    }

    private companion object {
        val PORTRAIT = 1080 to 2400
        val LANDSCAPE = 2400 to 1080
    }
}
