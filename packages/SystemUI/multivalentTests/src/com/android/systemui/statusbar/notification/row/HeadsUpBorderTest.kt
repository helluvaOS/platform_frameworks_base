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

package com.android.systemui.statusbar.notification.row

import android.graphics.Color
import android.testing.TestableLooper.RunWithLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.KosmosJavaAdapter
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
class HeadsUpBorderTest : SysuiTestCase() {
    @Test
    fun border_onlyWhilePinnedOrAnimatingAway() {
        mContext.getOrCreateTestableResources().addOverride(R.color.heads_up_border, Color.RED)
        val row = KosmosJavaAdapter(this).createRow()
        val background = row.requireViewById<NotificationBackgroundView>(R.id.backgroundNormal)
        assertThat(background.borderColor).isEqualTo(Color.TRANSPARENT)

        row.pinnedStatus = PinnedStatus.PinnedBySystem
        assertThat(background.borderColor).isEqualTo(Color.RED)

        row.isHeadsUpAnimatingAway = true
        row.pinnedStatus = PinnedStatus.NotPinned
        assertThat(background.borderColor).isEqualTo(Color.RED)

        row.isHeadsUpAnimatingAway = false
        assertThat(background.borderColor).isEqualTo(Color.TRANSPARENT)
    }
}
