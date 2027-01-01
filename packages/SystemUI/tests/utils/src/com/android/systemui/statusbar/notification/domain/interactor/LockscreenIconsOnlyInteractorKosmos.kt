/*
 * Copyright (C) 2027 The helluvaOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.domain.interactor

import com.android.systemui.deviceentry.domain.interactor.deviceEntryBypassInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardTransitionInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.media.controls.domain.pipeline.interactor.mediaCarouselInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository

val Kosmos.lockscreenIconsOnlyInteractor by
    Kosmos.Fixture {
        LockscreenIconsOnlyInteractor(
            scope = applicationCoroutineScope,
            seenNotificationsInteractor = seenNotificationsInteractor,
            activeNotificationsInteractor = activeNotificationsInteractor,
            activeNotificationListRepository = activeNotificationListRepository,
            mediaCarouselInteractor = mediaCarouselInteractor,
            deviceEntryBypassInteractor = deviceEntryBypassInteractor,
            keyguardTransitionInteractor = keyguardTransitionInteractor,
            shadeInteractor = shadeInteractor,
        )
    }
