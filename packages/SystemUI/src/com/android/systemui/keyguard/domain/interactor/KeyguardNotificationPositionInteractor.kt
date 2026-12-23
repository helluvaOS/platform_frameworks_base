// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.keyguard.domain.interactor

import android.content.res.Resources
import android.provider.Settings
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/** The position that the user selected for the notifications on a lock screen with two columns. */
@SysUISingleton
class KeyguardNotificationPositionInteractor
@Inject
constructor(
    @Application scope: CoroutineScope,
    @Background dispatcher: CoroutineDispatcher,
    @Main resources: Resources,
    secureSettingsRepository: SecureSettingsRepository,
    shadeModeInteractor: ShadeModeInteractor,
) {
    /** Whether a short list is in the center of its column. False with only one column. */
    val isCentered: StateFlow<Boolean> =
        combine(
                secureSettingsRepository
                    .intSetting(
                        name = Settings.Secure.LOCK_SCREEN_NOTIFICATION_POSITION,
                        defaultValue =
                            resources.getInteger(
                                com.android.internal.R.integer
                                    .config_defaultLockScreenNotificationPosition
                            ),
                    )
                    .flowOn(dispatcher),
                shadeModeInteractor.isFullWidthShadeFlow,
            ) { position, isFullWidth ->
                !isFullWidth &&
                    position == Settings.Secure.LOCK_SCREEN_NOTIFICATION_POSITION_CENTER
            }
            .stateIn(scope, SharingStarted.Eagerly, initialValue = false)
}
