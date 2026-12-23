// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.notifications.ui.composable

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.android.systemui.statusbar.notification.stack.shared.NotificationStartLine
import com.android.systemui.statusbar.notification.stack.ui.view.NotificationScrollView

/**
 * Moves the list of notifications down to the line of [NotificationStartLine]. The stack itself
 * animates the change when a notification comes or goes.
 */
internal fun Modifier.centeredNotificationStartLine(view: NotificationScrollView): Modifier =
    this then StartLineElement(view)

private data class StartLineElement(val view: NotificationScrollView) :
    ModifierNodeElement<StartLineNode>() {
    override fun create() = StartLineNode(view)

    override fun update(node: StartLineNode) {
        node.view = view
    }
}

private class StartLineNode(var view: NotificationScrollView) :
    Modifier.Node(), LayoutModifierNode {
    private var lastLine: Int? = null

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val list = measurable.measure(constraints.copy(minHeight = 0))
        val line =
            NotificationStartLine.find(
                listHeight = list.height,
                availableHeight = constraints.maxHeight,
                centeredHeight = CENTERED_HEIGHT.roundToPx(),
                maxDisplayed = view.maxDisplayedNotifications,
                lastLine = lastLine,
            )
        lastLine = line
        return layout(list.width, constraints.maxHeight) { list.place(0, line) }
    }
}

/** Two notifications with one line of text. */
private val CENTERED_HEIGHT = 156.dp
