// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.statusbar.notification.stack.shared

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class NotificationStartLineTest : SysuiTestCase() {
    @Test
    fun shortLists_haveTheSameLine() {
        for (count in 1..5) {
            assertThat(find(listHeight = count * 100)).isEqualTo(CENTER)
        }
    }

    @Test
    fun longList_movesUpOnlyAsFarAsNecessary() {
        assertThat(find(listHeight = AVAILABLE - CENTER)).isEqualTo(CENTER)
        assertThat(find(listHeight = AVAILABLE - CENTER + 1)).isEqualTo(CENTER - 1)
        assertThat(find(listHeight = AVAILABLE)).isEqualTo(0)
    }

    @Test
    fun line_isNeverAboveTheTop() {
        assertThat(find(listHeight = AVAILABLE + 500)).isEqualTo(0)
        assertThat(find(listHeight = 100, availableHeight = 150)).isEqualTo(0)
    }

    @Test
    fun list_alwaysFits() {
        for (height in 0..AVAILABLE) {
            assertThat(find(listHeight = height) + height).isAtMost(AVAILABLE)
        }
    }

    @Test
    fun onlyTheShelf_staysAtTheTop() {
        assertThat(find(listHeight = 60, maxDisplayed = 0, lastLine = CENTER)).isEqualTo(0)
    }

    @Test
    fun openingShade_keepsTheLine() {
        val noLimit = NotificationStartLine.NO_LIMIT
        assertThat(find(AVAILABLE, maxDisplayed = noLimit, lastLine = 42)).isEqualTo(42)
        assertThat(find(AVAILABLE, maxDisplayed = noLimit, lastLine = null)).isEqualTo(CENTER)
    }

    private fun find(
        listHeight: Int,
        availableHeight: Int = AVAILABLE,
        maxDisplayed: Int = 10,
        lastLine: Int? = null,
    ) =
        NotificationStartLine.find(
            listHeight = listHeight,
            availableHeight = availableHeight,
            centeredHeight = 200,
            maxDisplayed = maxDisplayed,
            lastLine = lastLine,
        )

    private companion object {
        const val AVAILABLE = 1000
        const val CENTER = 400
    }
}
