// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.keyguard.domain.interactor

import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shared.settings.data.repository.fakeSecureSettingsRepository
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
@EnableFlags(FLAG_DUAL_SHADE)
class KeyguardNotificationPositionInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    @Test
    fun isCentered_followsTheSetting() =
        kosmos.runTest {
            enableDualShade(wideLayout = true)
            val isCentered by collectLastValue(keyguardNotificationPositionInteractor.isCentered)
            assertThat(isCentered).isFalse()

            setPosition(Settings.Secure.LOCK_SCREEN_NOTIFICATION_POSITION_CENTER)
            assertThat(isCentered).isTrue()

            setPosition(Settings.Secure.LOCK_SCREEN_NOTIFICATION_POSITION_TOP)
            assertThat(isCentered).isFalse()
        }

    @Test
    fun isCentered_falseWithSeparatePanelsOnSmallScreen() =
        kosmos.runTest {
            enableDualShade(wideLayout = false)
            val isCentered by collectLastValue(keyguardNotificationPositionInteractor.isCentered)

            setPosition(Settings.Secure.LOCK_SCREEN_NOTIFICATION_POSITION_CENTER)
            assertThat(isCentered).isFalse()
        }

    @Test
    fun isCentered_falseWithCombinedPanel() =
        kosmos.runTest {
            enableSingleShade(wideLayout = true)
            val isCentered by collectLastValue(keyguardNotificationPositionInteractor.isCentered)

            setPosition(Settings.Secure.LOCK_SCREEN_NOTIFICATION_POSITION_CENTER)
            assertThat(isCentered).isFalse()
        }

    private suspend fun setPosition(position: Int) =
        kosmos.fakeSecureSettingsRepository.setInt(
            Settings.Secure.LOCK_SCREEN_NOTIFICATION_POSITION,
            position,
        )
}
