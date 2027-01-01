/*
 * Copyright (C) 2027 The helluvaOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryBypassInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState.AOD
import com.android.systemui.keyguard.shared.model.KeyguardState.DOZING
import com.android.systemui.keyguard.shared.model.KeyguardState.LOCKSCREEN
import com.android.systemui.media.controls.domain.pipeline.interactor.MediaCarouselInteractor
import com.android.systemui.notifications.data.repository.ActiveNotificationListRepository
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Tells when the lock screen shows notification icons and no notification card. */
@SysUISingleton
class LockscreenIconsOnlyInteractor
@Inject
constructor(
    @Application scope: CoroutineScope,
    seenNotificationsInteractor: SeenNotificationsInteractor,
    activeNotificationsInteractor: ActiveNotificationsInteractor,
    activeNotificationListRepository: ActiveNotificationListRepository,
    mediaCarouselInteractor: MediaCarouselInteractor,
    deviceEntryBypassInteractor: DeviceEntryBypassInteractor,
    keyguardTransitionInteractor: KeyguardTransitionInteractor,
    shadeInteractor: ShadeInteractor,
) {
    private val isMediaVisible =
        combine(
            mediaCarouselInteractor.allowMediaOnLockscreen,
            mediaCarouselInteractor.hasActiveMedia,
            deviceEntryBypassInteractor.isBypassEnabled,
        ) { allowed, active, bypass ->
            allowed && active && !bypass
        }

    /** Whether the compact view of the lock screen has icons only, without cards and media. */
    val hasOnlyIcons: StateFlow<Boolean> =
        combine(
                seenNotificationsInteractor.isLockScreenNotificationMinimalismEnabled(),
                activeNotificationsInteractor.areAnyNotificationsPresent,
                activeNotificationListRepository.topOngoingNotificationKey,
                activeNotificationListRepository.topUnseenNotificationKey,
                isMediaVisible,
            ) { isCompact, isAnyPresent, topOngoing, topUnseen, isMedia ->
                isCompact && isAnyPresent && topOngoing == null && topUnseen == null && !isMedia
            }
            .stateIn(scope, SharingStarted.Eagerly, initialValue = false)

    /** Whether one of the lock screen states is on the screen. */
    private val isOnLockscreen =
        combine(
            listOf(LOCKSCREEN, AOD, DOZING).map { keyguardTransitionInteractor.transitionValue(it) }
        ) { values ->
            values.any { it > 0f }
        }

    /** Whether the row of icons belongs in the center of the screen now. */
    val isIconRowCentered: StateFlow<Boolean> =
        combine(
                hasOnlyIcons,
                isOnLockscreen,
                shadeInteractor.isAnyExpanded,
            ) { onlyIcons, isLockscreen, isExpanded ->
                onlyIcons && isLockscreen && !isExpanded
            }
            .stateIn(scope, SharingStarted.Eagerly, initialValue = false)
}
