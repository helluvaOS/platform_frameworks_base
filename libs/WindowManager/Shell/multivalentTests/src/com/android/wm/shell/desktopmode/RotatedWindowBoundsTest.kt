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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [rotatedWindowBounds]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class RotatedWindowBoundsTest {
    private val landscape = Rect(0, 0, 3000, 2000)
    private val portrait = Rect(0, 0, 2000, 3000)
    private val landscapeStable = Rect(0, 80, 3000, 1900)
    private val portraitStable = Rect(0, 80, 2000, 2900)

    @Test
    fun windowThatFits_keepsSizeAndRelativePosition() {
        val bounds =
            rotatedWindowBounds(Rect(1000, 500, 2000, 1500), landscape, portrait, portraitStable)

        assertThat(bounds).isEqualTo(Rect(500, 1000, 1500, 2000))
    }

    @Test
    fun windowThatIsTooWide_losesOnlyWidth() {
        val bounds =
            rotatedWindowBounds(Rect(400, 200, 2600, 1600), landscape, portrait, portraitStable)

        assertThat(bounds.width()).isEqualTo(2000)
        assertThat(bounds.height()).isEqualTo(1400)
    }

    @Test
    fun windowAtTheTop_staysBelowTheStatusBar() {
        val bounds =
            rotatedWindowBounds(Rect(0, 80, 1000, 1080), portrait, landscape, landscapeStable)

        assertThat(bounds.top).isEqualTo(80)
    }

    @Test
    fun eachWindow_endsInTheStableArea() {
        for (left in -900..2900 step 380) for (top in 80..1900 step 260)
            for (width in 300..3000 step 450) for (height in 300..1820 step 380) {
                val window = Rect(left, top, left + width, top + height)
                val bounds = rotatedWindowBounds(window, landscape, portrait, portraitStable)
                val back = rotatedWindowBounds(bounds, portrait, landscape, landscapeStable)

                assertThat(portraitStable.contains(bounds)).isTrue()
                assertThat(landscapeStable.contains(back)).isTrue()
                assertThat(bounds.width()).isEqualTo(minOf(width, 2000))
                assertThat(back.height()).isEqualTo(height)
            }
    }
}
