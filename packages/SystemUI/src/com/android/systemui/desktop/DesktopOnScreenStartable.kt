/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.desktop

import android.view.Display.DEFAULT_DISPLAY
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.wm.shell.desktopmode.api.DesktopMode
import com.android.wm.shell.desktopmode.data.DesktopRepository.Companion.INVALID_DESK_ID
import com.android.wm.shell.desktopmode.data.DesktopRepository.DeskChangeListener
import java.util.Optional
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * Updates [DesktopOnScreenRepository]. A desktop is on the screen while a desk is active and the
 * device is unlocked. The lock screen, and apps on top of it, are not a part of the desktop.
 *
 * Only for dual shade: the desktop status bar has one button for each of the two panels.
 */
@SysUISingleton
class DesktopOnScreenStartable
@Inject
constructor(
    @Application private val scope: CoroutineScope,
    @Background private val backgroundExecutor: Executor,
    private val desktopMode: Optional<DesktopMode>,
    private val sceneInteractor: LegacySceneInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    private val repository: DesktopOnScreenRepository,
) : CoreStartable {
    override fun start() {
        val desktopMode = desktopMode.orElse(null) ?: return
        scope.launch {
            combine(
                    isDeskActive(desktopMode),
                    sceneInteractor.currentScene,
                    shadeModeInteractor.shadeModeFlow,
                ) { isDeskActive, scene, shadeMode ->
                    isDeskActive && scene == Scenes.Gone && shadeMode == ShadeMode.Dual
                }
                .collect { repository.isDesktopOnScreen.value = it }
        }
    }

    private fun isDeskActive(desktopMode: DesktopMode): Flow<Boolean> =
        callbackFlow {
                val listener =
                    object : DeskChangeListener {
                        override fun onDeskAdded(displayId: Int, deskId: Int) {}

                        override fun onDeskRemoved(displayId: Int, deskId: Int) {}

                        override fun onActiveDeskChanged(
                            displayId: Int,
                            newActiveDeskId: Int,
                            oldActiveDeskId: Int,
                        ) {
                            if (displayId == DEFAULT_DISPLAY) {
                                trySend(newActiveDeskId != INVALID_DESK_ID)
                            }
                        }

                        override fun onCanCreateDesksChanged(canCreateDesks: Boolean) {}

                        override fun onTaskAppearingInDesk(
                            taskId: Int,
                            displayId: Int,
                            deskId: Int,
                        ) {}
                    }
                desktopMode.addDeskChangeListener(listener, backgroundExecutor)
                trySend(desktopMode.isDisplayInDesktopMode(DEFAULT_DISPLAY))
                awaitClose { desktopMode.removeDeskChangeListener(listener) }
            }
            .conflate()
}
