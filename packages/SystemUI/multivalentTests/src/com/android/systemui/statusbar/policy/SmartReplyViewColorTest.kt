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

package com.android.systemui.statusbar.policy

import android.content.Context
import android.content.res.Configuration
import android.content.res.Configuration.UI_MODE_NIGHT_MASK
import android.content.res.Configuration.UI_MODE_NIGHT_NO
import android.content.res.Configuration.UI_MODE_NIGHT_YES
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.util.ContrastColorUtil
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class SmartReplyViewColorTest : SysuiTestCase() {

    @Test
    fun seeThroughCard_darkTheme_textIsLight() {
        assertThat(ContrastColorUtil.isColorDark(textColorOnCard(UI_MODE_NIGHT_YES))).isFalse()
    }

    @Test
    fun seeThroughCard_lightTheme_textIsDark() {
        assertThat(ContrastColorUtil.isColorDark(textColorOnCard(UI_MODE_NIGHT_NO))).isTrue()
    }

    private fun textColorOnCard(nightMode: Int): Int {
        val config = Configuration(mContext.resources.configuration)
        config.uiMode = (config.uiMode and UI_MODE_NIGHT_MASK.inv()) or nightMode
        val context: Context = mContext.createConfigurationContext(config)
        val view = SmartReplyView.inflate(context, mock<SmartReplyConstants>())
        val button = Button(context)
        view.addView(button)

        view.setBackgroundTintColor(context.getColor(R.color.notification_card), false)

        return button.currentTextColor
    }
}
