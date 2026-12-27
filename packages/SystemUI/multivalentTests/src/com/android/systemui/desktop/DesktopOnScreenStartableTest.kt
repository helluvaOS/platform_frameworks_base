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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.SysuiTestCase
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.wm.shell.desktopmode.api.DesktopMode
import com.android.wm.shell.desktopmode.data.DesktopRepository.Companion.INVALID_DESK_ID
import com.android.wm.shell.desktopmode.data.DesktopRepository.DeskChangeListener
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class DesktopOnScreenStartableTest : SysuiTestCase() {
    private val scope = TestScope(UnconfinedTestDispatcher())
    private val desktopMode = mock<DesktopMode>()
    private val scene = MutableStateFlow<SceneKey>(Scenes.Gone)
    private val sceneInteractor = mock<LegacySceneInteractor> { on { currentScene } doReturn scene }
    private val shadeMode = MutableStateFlow<ShadeMode>(ShadeMode.Dual)
    private val shadeModeInteractor =
        mock<ShadeModeInteractor> { on { shadeModeFlow } doReturn shadeMode }
    private val repository = DesktopOnScreenRepository()

    @Test
    fun deskBecomesActive_andInactive() {
        val listener = start()
        assertThat(repository.isDesktopOnScreen.value).isFalse()

        listener.onActiveDeskChanged(DEFAULT_DISPLAY, DESK, INVALID_DESK_ID)
        assertThat(repository.isDesktopOnScreen.value).isTrue()

        listener.onActiveDeskChanged(DEFAULT_DISPLAY, DESK + 1, DESK)
        assertThat(repository.isDesktopOnScreen.value).isTrue()

        listener.onActiveDeskChanged(DEFAULT_DISPLAY, INVALID_DESK_ID, DESK + 1)
        assertThat(repository.isDesktopOnScreen.value).isFalse()
    }

    @Test
    fun deskIsActiveBeforeStart() {
        desktopMode.stub { on { isDisplayInDesktopMode(DEFAULT_DISPLAY) } doReturn true }

        start()

        assertThat(repository.isDesktopOnScreen.value).isTrue()
    }

    @Test
    fun otherDisplay_isIgnored() {
        val listener = start()

        listener.onActiveDeskChanged(DEFAULT_DISPLAY + 1, DESK, INVALID_DESK_ID)

        assertThat(repository.isDesktopOnScreen.value).isFalse()
    }

    @Test
    fun lockScreen_hidesTheDesktop() {
        val listener = start()
        listener.onActiveDeskChanged(DEFAULT_DISPLAY, DESK, INVALID_DESK_ID)

        scene.value = Scenes.Lockscreen
        assertThat(repository.isDesktopOnScreen.value).isFalse()

        scene.value = Scenes.Gone
        assertThat(repository.isDesktopOnScreen.value).isTrue()
    }

    @Test
    fun combinedPanels_haveNoDesktopStatusBar() {
        val listener = start()
        listener.onActiveDeskChanged(DEFAULT_DISPLAY, DESK, INVALID_DESK_ID)

        shadeMode.value = ShadeMode.Single
        assertThat(repository.isDesktopOnScreen.value).isFalse()

        shadeMode.value = ShadeMode.Dual
        assertThat(repository.isDesktopOnScreen.value).isTrue()
    }

    @Test
    fun noDesktopMode_staysFalse() {
        startable(Optional.empty()).start()

        assertThat(repository.isDesktopOnScreen.value).isFalse()
    }

    private fun start(): DeskChangeListener {
        startable(Optional.of(desktopMode)).start()
        return argumentCaptor<DeskChangeListener>()
            .apply { verify(desktopMode).addDeskChangeListener(capture(), any()) }
            .firstValue
    }

    private fun startable(desktopMode: Optional<DesktopMode>) =
        DesktopOnScreenStartable(
            scope = scope.backgroundScope,
            backgroundExecutor = { it.run() },
            desktopMode = desktopMode,
            sceneInteractor = sceneInteractor,
            shadeModeInteractor = shadeModeInteractor,
            repository = repository,
        )

    private companion object {
        const val DESK = 3
    }
}
