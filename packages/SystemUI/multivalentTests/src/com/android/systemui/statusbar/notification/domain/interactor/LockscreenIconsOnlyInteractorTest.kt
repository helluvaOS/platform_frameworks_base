/*
 * Copyright (C) 2027 The helluvaOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.domain.interactor

import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.data.repository.setActiveNotifs
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class LockscreenIconsOnlyInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest by Kosmos.Fixture { lockscreenIconsOnlyInteractor }

    @Test
    fun noNotifications_isFalse() =
        kosmos.runTest {
            val onlyIcons by collectLastValue(underTest.hasOnlyIcons)

            assertThat(onlyIcons).isFalse()
        }

    @Test
    fun compactViewWithoutCard_isTrue() =
        kosmos.runTest {
            val onlyIcons by collectLastValue(underTest.hasOnlyIcons)

            activeNotificationListRepository.setActiveNotifs(2)

            assertThat(onlyIcons).isTrue()
        }

    @Test
    fun cardOfAnUnseenNotification_isFalse() =
        kosmos.runTest {
            val onlyIcons by collectLastValue(underTest.hasOnlyIcons)
            activeNotificationListRepository.setActiveNotifs(2)

            activeNotificationListRepository.topUnseenNotificationKey.value = "0"

            assertThat(onlyIcons).isFalse()
        }

    @Test
    fun cardOfALiveNotification_isFalse() =
        kosmos.runTest {
            val onlyIcons by collectLastValue(underTest.hasOnlyIcons)
            activeNotificationListRepository.setActiveNotifs(2)

            activeNotificationListRepository.topOngoingNotificationKey.value = "0"

            assertThat(onlyIcons).isFalse()
        }

    @Test
    fun fullList_isFalse() =
        kosmos.runTest {
            fakeSettings.putInt(Settings.Secure.LOCK_SCREEN_NOTIFICATION_MINIMALISM, 0)
            val onlyIcons by collectLastValue(underTest.hasOnlyIcons)

            activeNotificationListRepository.setActiveNotifs(2)

            assertThat(onlyIcons).isFalse()
        }

    @Test
    fun rowIsCenteredOnlyOnTheLockScreen() =
        kosmos.runTest {
            val centered by collectLastValue(underTest.isIconRowCentered)
            activeNotificationListRepository.setActiveNotifs(2)

            fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.AOD,
                to = KeyguardState.LOCKSCREEN,
                testScope,
            )
            assertThat(centered).isTrue()

            fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.LOCKSCREEN,
                to = KeyguardState.GONE,
                testScope,
            )
            assertThat(centered).isFalse()
        }
}
