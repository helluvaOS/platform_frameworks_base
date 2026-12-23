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

package com.android.systemui.wallpapers

import android.content.res.Resources
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.res.R
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which part of a picture is visible on the lock screen if the picture is wider than the screen. The
 * window manager keeps the last offset of the launcher there, and only the wallpaper can read it.
 */
@SysUISingleton
class LockscreenWallpaperOffset @Inject constructor(@Main resources: Resources) {
    /** If false, nothing sets [x]. */
    val isReported = resources.getBoolean(R.bool.config_imageWallpaperReportsOffset)

    private val _x = MutableStateFlow<Float?>(null)

    /** From 0 (the left edge of the picture) to 1, or null if it is not known. */
    val x: StateFlow<Float?> = _x.asStateFlow()

    fun set(x: Float) {
        _x.value = x
    }
}
