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

package com.android.systemui.keyguard.ui.composable.elements

import android.content.testableContext
import android.platform.test.annotations.EnableFlags
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.Key
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.TestContentScope
import com.android.compose.theme.PlatformTheme
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.ui.viewmodel.KeyguardClockViewModel
import com.android.systemui.keyguard.ui.viewmodel.KeyguardSmartspaceViewModel
import com.android.systemui.keyguard.ui.viewmodel.keyguardClockViewModelWithImpl
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElement
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementContext
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementFactory
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Clock
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Region
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Smartspace
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenMovableParentKeys.UpperRegion.WideLayout
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_FLEXIGLASS_AOSP_SLICE_VIEW)
class ClockRegionElementProviderTest : SysuiTestCase() {
    private val kosmos = testKosmos()

    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun largeClock_dateFits_dateIsCenteredBelowClock() {
        showLargeClock(isDateBelow = true)

        val clock = bounds(Clock.Large)
        val date = bounds(Smartspace.SliceView)
        assertThat(date.top.value).isAtLeast(clock.bottom.value)
        assertThat((date.left + date.right).value)
            .isWithin(TOLERANCE)
            .of((clock.left + clock.right).value)
    }

    @Test
    fun largeClock_dateDoesNotFit_dateIsAboveClockAtStart() {
        showLargeClock(isDateBelow = false)

        val clock = bounds(Clock.Large)
        val date = bounds(Smartspace.SliceView)
        assertThat(date.bottom.value).isAtMost(clock.top.value)
        assertThat(date.left.value).isWithin(TOLERANCE).of(0f)
    }

    @Test
    fun largeClock_smartspaceEnabled_noSliceView() {
        showLargeClock(isDateBelow = true, isSmartspaceEnabled = true)

        composeTestRule.onNodeWithTag(Smartspace.SliceView.debugName).assertDoesNotExist()
        composeTestRule.onNodeWithTag(Smartspace.DWA.LargeClock.Below.debugName).assertExists()
    }

    @Test
    fun smallClock_centeredScene_dateIsCenteredBelowClock() {
        showSmallClock(WideLayout.CenteredSmallClock)

        val clock = bounds(Clock.Small)
        val date = bounds(Smartspace.SliceView)
        assertThat(date.top.value).isAtLeast(clock.bottom.value)
        // Also without a smartspace beside the clock, which would need room.
        assertThat((date.left + date.right).value)
            .isWithin(TOLERANCE)
            .of((clock.left + clock.right).value)
    }

    @Test
    fun smallClock_twoColumns_dateIsAtStart() {
        showSmallClock(WideLayout.TwoColumn.SmallClock)

        assertThat(bounds(Smartspace.SliceView).left.value).isWithin(TOLERANCE).of(12f)
    }

    private fun bounds(key: Key): DpRect =
        composeTestRule.onNodeWithTag(key.debugName).getUnclippedBoundsInRoot()

    private fun showSmallClock(scene: SceneKey) = showClock(Region.Clock.Small, scene)

    private fun showLargeClock(isDateBelow: Boolean, isSmartspaceEnabled: Boolean = false) =
        showClock(Region.Clock.Large, WideLayout.CenteredClock, isDateBelow, isSmartspaceEnabled)

    private fun showClock(
        regionKey: Key,
        scene: SceneKey,
        isDateBelow: Boolean = false,
        isSmartspaceEnabled: Boolean = false,
    ) {
        val events = kosmos.keyguardClockViewModelWithImpl.clockEventController
        val clockViewModel = mock<KeyguardClockViewModel>()
        whenever(clockViewModel.clockEventController).thenReturn(events)
        whenever(clockViewModel.shouldDateWeatherBeBelowLargeClock)
            .thenReturn(MutableStateFlow(isDateBelow))
        whenever(clockViewModel.shouldDateWeatherBeBelowSmallClock)
            .thenReturn(MutableStateFlow(false))
        val smartspaceViewModel = mock<KeyguardSmartspaceViewModel>()
        whenever(smartspaceViewModel.isSmartspaceEnabled).thenReturn(isSmartspaceEnabled)

        val region =
            ClockRegionElementProvider(
                    context = kosmos.testableContext,
                    keyguardClockViewModel = clockViewModel,
                    keyguardSmartspaceViewModel = smartspaceViewModel,
                    deviceEntryInteractor = { mock() },
                )
                .elements
                .first { it.key == regionKey } as LockscreenElement

        // Draws each child of the region as a box, so that the test sees only the placement.
        val boxes =
            object : LockscreenElementFactory {
                @Composable
                override fun LockscreenElement(
                    scope: LockscreenScope<*>,
                    key: Key,
                    modifier: Modifier,
                ) {
                    val isClock = key == Clock.Large || key == Clock.Small
                    val size = if (isClock) CLOCK_SIZE else DATE_SIZE
                    Box(modifier.testTag(key.debugName).size(size))
                }
            }

        composeTestRule.setContent {
            PlatformTheme {
                TestContentScope(currentScene = scene) {
                    LockscreenScopeImpl(this, boxes, LockscreenElementContext()).ElementWithValues(
                        region.key,
                        Modifier,
                    ) {
                        content { with(region) { LockscreenElement() } }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private companion object {
        val CLOCK_SIZE = 120.dp
        val DATE_SIZE = 20.dp
        const val TOLERANCE = 2f
    }
}
