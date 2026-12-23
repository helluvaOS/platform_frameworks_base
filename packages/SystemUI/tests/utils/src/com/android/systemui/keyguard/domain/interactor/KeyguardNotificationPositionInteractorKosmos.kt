// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.keyguard.domain.interactor

import android.content.res.mainResources
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.shade.domain.interactor.shadeModeInteractor
import com.android.systemui.shared.settings.data.repository.secureSettingsRepository

val Kosmos.keyguardNotificationPositionInteractor by Fixture {
    KeyguardNotificationPositionInteractor(
        scope = applicationCoroutineScope,
        dispatcher = testDispatcher,
        resources = mainResources,
        secureSettingsRepository = secureSettingsRepository,
        shadeModeInteractor = shadeModeInteractor,
    )
}
