// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.statusbar.notification.stack.shared

/**
 * Finds the line where a centered list of notifications starts on the lock screen.
 *
 * The line does not depend on the number of notifications, so a new one does not move the others. It
 * moves up only if the list does not fit below it.
 */
object NotificationStartLine {
    /** The value of `maxDisplayedNotifications` without a limit. The lock screen is not at rest. */
    const val NO_LIMIT = -1

    /**
     * All sizes are in pixels.
     *
     * @param listHeight the height of the list, with the shelf
     * @param availableHeight the height from the highest possible line to the lock icon
     * @param centeredHeight the height of a list that is exactly in the center
     * @param maxDisplayed the number of notifications that the lock screen can show
     * @param lastLine the last result, or null
     * @return the distance from the highest possible line
     */
    fun find(
        listHeight: Int,
        availableHeight: Int,
        centeredHeight: Int,
        maxDisplayed: Int,
        lastLine: Int?,
    ): Int {
        val center = (availableHeight - centeredHeight) / 2
        val line =
            when (maxDisplayed) {
                // Only the round icon of the shelf. It stays where the always-on display has icons.
                0 -> 0
                // The height is that of the open shade. Do not move while the shade opens.
                NO_LIMIT -> lastLine ?: center
                else -> minOf(center, availableHeight - listHeight)
            }
        return line.coerceAtLeast(0)
    }
}
