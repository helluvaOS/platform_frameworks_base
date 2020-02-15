/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.connectivity.tethering

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.res.Resources
import android.net.ConnectivityManager.TETHERING_BLUETOOTH
import android.net.ConnectivityManager.TETHERING_USB
import android.net.ConnectivityManager.TETHERING_WIFI
import android.os.UserHandle
import android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID
import androidx.test.InstrumentationRegistry
import androidx.test.filters.SmallTest
import androidx.test.runner.AndroidJUnit4
import com.android.internal.util.test.BroadcastInterceptingContext
import com.android.networkstack.tethering.R
import com.android.server.connectivity.tethering.TetheringNotificationUpdater.DOWNSTREAM_NONE
import com.android.server.connectivity.tethering.TetheringNotificationUpdater.ENABLE_NOTIFICATION_ID
import com.android.server.connectivity.tethering.TetheringNotificationUpdater.RESTRICTED_NOTIFICATION_ID
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.never
import org.mockito.Mockito.reset
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import java.util.MissingFormatArgumentException

const val TEST_SUBID = 0
const val WIFI_ICON_ID = 1
const val USB_ICON_ID = 2
const val BT_ICON_ID = 3
const val GENERAL_ICON_ID = 4
const val WIFI_MASK = 1 shl TETHERING_WIFI
const val USB_MASK = 1 shl TETHERING_USB
const val BT_MASK = 1 shl TETHERING_BLUETOOTH
const val TITTLE = "Tethering active"
const val MESSAGE = "Tap here to set up."
const val TEST_TITTLE = "Hotspot active"
const val TEST_MESSAGE = "Tap to set up hotspot."
const val TEST_MESSAGE_POWER_SAVE = "Tap to set up hotspot. Power saving on"

@RunWith(AndroidJUnit4::class)
@SmallTest
class TetheringNotificationUpdaterTest {
    // lateinit used here for mocks as they need to be reinitialized between each test and the test
    // should crash if they are used before being initialized.
    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var notificationManager: NotificationManager
    @Mock private lateinit var defaultResources: Resources
    @Mock private lateinit var testResources: Resources
    private lateinit var context: Context
    private lateinit var notificationUpdater: TetheringNotificationUpdater

    private fun setupResources() {
        doReturn(arrayOf(
                "USB;android.test:drawable/usb", "WIFI|USB|BT;android.test:drawable/general",
                "WIFI|BT;android.test:drawable/general", "WIFI|USB;android.test:drawable/general",
                "USB|BT;android.test:drawable/general", "BT;android.test:drawable/bluetooth"))
                .`when`(defaultResources)
                .getStringArray(R.array.tethering_notification_icons)
        doReturn(arrayOf("WIFI;android.test:drawable/wifi")).`when`(testResources)
                .getStringArray(R.array.tethering_notification_icons)
        doReturn(arrayOfNulls<String>(0)).`when`(defaultResources)
                .getStringArray(R.array.tethering_downstream_combinations)
        doReturn(arrayOf("WIFI;Hotspot")).`when`(testResources)
                .getStringArray(R.array.tethering_downstream_combinations)
        doReturn(TITTLE).`when`(defaultResources)
                .getString(eq(R.string.tethering_notification_title), any())
        doReturn(MESSAGE).`when`(defaultResources)
                .getString(eq(R.string.tethering_notification_message), any())
        doReturn(MESSAGE).`when`(defaultResources)
                .getString(eq(R.string.tethering_notification_message_power_saving), any())
        doReturn(TEST_TITTLE).`when`(testResources)
                .getString(eq(R.string.tethering_notification_title), any())
        doReturn(TEST_MESSAGE).`when`(testResources)
                .getString(eq(R.string.tethering_notification_message), any())
        doReturn(TEST_MESSAGE_POWER_SAVE).`when`(testResources)
                .getString(eq(R.string.tethering_notification_message_power_saving), any())
        doReturn(USB_ICON_ID).`when`(defaultResources)
                .getIdentifier(eq("android.test:drawable/usb"), any(), any())
        doReturn(BT_ICON_ID).`when`(defaultResources)
                .getIdentifier(eq("android.test:drawable/bluetooth"), any(), any())
        doReturn(GENERAL_ICON_ID).`when`(defaultResources)
                .getIdentifier(eq("android.test:drawable/general"), any(), any())
        doReturn(WIFI_ICON_ID).`when`(testResources)
                .getIdentifier(eq("android.test:drawable/wifi"), any(), any())
    }

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)

        context = spy(BroadcastInterceptingContext(InstrumentationRegistry.getContext())).also {
            doReturn(mockContext).`when`(it).createContextAsUser(eq(UserHandle.ALL), eq(0))
            doReturn(it).`when`(it).createContextAsUser(eq(UserHandle.CURRENT), eq(0))
            doReturn(notificationManager).`when`(mockContext)
                    .getSystemService(Context.NOTIFICATION_SERVICE)
        }

        notificationUpdater = spy(TetheringNotificationUpdater(context)).also {
            doReturn(defaultResources).`when`(it)
                    .getResourcesForSubId(any(), eq(INVALID_SUBSCRIPTION_ID))
            doReturn(testResources).`when`(it).getResourcesForSubId(any(), eq(TEST_SUBID))
        }
        setupResources()
    }

    private fun Notification.title() = this.extras.getString(Notification.EXTRA_TITLE)
    private fun Notification.text() = this.extras.getString(Notification.EXTRA_TEXT)

    private fun expectShowNotification(iconId: Int, title: String, text: String, notifyId: Int) {
        verify(notificationManager, never()).cancel(any(), anyInt())

        val notificationCaptor = ArgumentCaptor.forClass(Notification::class.java)
        verify(notificationManager, times(1))
                .notify(any(), eq(notifyId), notificationCaptor.capture())

        val notification = notificationCaptor.getValue()
        assertEquals(iconId, notification.smallIcon.resId)
        assertEquals(title, notification.title())
        assertEquals(text, notification.text())
    }

    private fun expectClearNotification(notifyId: Int) {
        verify(notificationManager, times(1)).cancel(any(), eq(notifyId))
        verify(notificationManager, never()).notify(any(), anyInt(), any())
    }

    private fun expectNothing() {
        verify(notificationManager, never()).cancel(any(), anyInt())
        verify(notificationManager, never()).notify(any(), anyInt(), any())
    }

    private fun verifyNotification(
        iconId: Int = 0,
        title: String = "",
        message: String = "",
        notifyId: Int = ENABLE_NOTIFICATION_ID
    ) {
        when ("" != title) {
            true -> expectShowNotification(iconId, title, message, notifyId)
            else -> expectClearNotification(notifyId)
        }
        reset(notificationManager)
    }

    @Test
    fun testNotification_DownstreamChanged() {
        // Wifi downstream. No notification.
        notificationUpdater.onDownstreamChanged(WIFI_MASK)
        verifyNotification()

        // Same downstream changed. Nothing happened.
        notificationUpdater.onDownstreamChanged(WIFI_MASK)
        expectNothing()

        // Wifi and usb downstreams. Show enable notification
        notificationUpdater.onDownstreamChanged(WIFI_MASK or USB_MASK)
        verifyNotification(GENERAL_ICON_ID, TITTLE, MESSAGE)

        // Usb downstream. Still show enable notification.
        notificationUpdater.onDownstreamChanged(USB_MASK)
        verifyNotification(USB_ICON_ID, TITTLE, MESSAGE)

        // No downstream. No notification.
        notificationUpdater.onDownstreamChanged(DOWNSTREAM_NONE)
        verifyNotification()
    }

    @Test
    fun testNotification_ActiveDataSubscriptionIdChanged() {
        // Same subId changed. Nothing happened.
        notificationUpdater.onActiveDataSubscriptionIdChanged(INVALID_SUBSCRIPTION_ID)
        expectNothing()

        // Usb downstream. Showed enable notification with default resource.
        notificationUpdater.onDownstreamChanged(USB_MASK)
        verifyNotification(USB_ICON_ID, TITTLE, MESSAGE)

        // Set test sub id. Clear notification with test resource.
        notificationUpdater.onActiveDataSubscriptionIdChanged(TEST_SUBID)
        verifyNotification()

        // Wifi downstream. Show enable notification with test resource.
        notificationUpdater.onDownstreamChanged(WIFI_MASK)
        verifyNotification(WIFI_ICON_ID, TEST_TITTLE, TEST_MESSAGE)

        // No downstream. No notification.
        notificationUpdater.onDownstreamChanged(DOWNSTREAM_NONE)
        verifyNotification()
    }

    private fun assertConfigNumbers(resId: Int, number: Int, configs: Array<String?>) {
        doReturn(configs).`when`(defaultResources).getStringArray(resId)
        assertEquals(number, notificationUpdater.getConfigs(defaultResources, resId).size())
    }

    @Test
    fun testGetConfigs() {
        assertConfigNumbers(R.array.tethering_notification_icons, 0, arrayOfNulls<String>(0))
        assertConfigNumbers(R.array.tethering_notification_icons, 0, arrayOf(null, ""))
        assertConfigNumbers(R.array.tethering_notification_icons, 2,
                arrayOf(";", "WIFI", "1;2", " USB,; ", " BT ; android.test:drawable/xxx "))

        assertConfigNumbers(R.array.tethering_downstream_combinations, 0, arrayOfNulls<String>(0))
        assertConfigNumbers(R.array.tethering_downstream_combinations, 0, arrayOf(null, ""))
        assertConfigNumbers(R.array.tethering_downstream_combinations, 1,
                arrayOf(";", "wifi", "1;2", " Usb,; ", " BT ; Bluetooth"))
    }

    @Test
    fun testGetDownstreamTypesMask() {
        assertEquals(DOWNSTREAM_NONE, notificationUpdater.getDownstreamTypesMask(""))
        assertEquals(DOWNSTREAM_NONE, notificationUpdater.getDownstreamTypesMask("1"))
        assertEquals(DOWNSTREAM_NONE, notificationUpdater.getDownstreamTypesMask("WIFI_P2P"))
        assertEquals(WIFI_MASK, notificationUpdater.getDownstreamTypesMask(" WIFI "))
        assertEquals(USB_MASK, notificationUpdater.getDownstreamTypesMask("USB | B T"))
        assertEquals(BT_MASK, notificationUpdater.getDownstreamTypesMask(" WIFI: | BT"))
        assertEquals(WIFI_MASK or USB_MASK,
                notificationUpdater.getDownstreamTypesMask("1|2|USB|WIFI|BLUETOOTH||"))
    }

    @Test
    fun testNotification_PowerSavingChanged() {
        // Usb downstream. Showed enable notification.
        notificationUpdater.onDownstreamChanged(USB_MASK)
        verifyNotification(USB_ICON_ID, TITTLE, MESSAGE)

        // Power saving on. Still show enable notification with same message.
        notificationUpdater.onPowerSavingChanged(true)
        verifyNotification(USB_ICON_ID, TITTLE, MESSAGE)

        // Same power saving status. Nothing happened.
        notificationUpdater.onPowerSavingChanged(true)
        expectNothing()

        // Set test sub id. Clear notification with test resource.
        notificationUpdater.onActiveDataSubscriptionIdChanged(TEST_SUBID)
        verifyNotification()

        // Wifi downstream. Show enable notification with power saving message.
        notificationUpdater.onDownstreamChanged(WIFI_MASK)
        verifyNotification(WIFI_ICON_ID, TEST_TITTLE, TEST_MESSAGE_POWER_SAVE)

        // Power saving off. Show enable notification with test message.
        notificationUpdater.onPowerSavingChanged(false)
        verifyNotification(WIFI_ICON_ID, TEST_TITTLE, TEST_MESSAGE)

        // No downstream. No notification.
        notificationUpdater.onDownstreamChanged(DOWNSTREAM_NONE)
        verifyNotification()
    }

    @Test
    fun testGetFormatString_WrongFormat() {
        doThrow(MissingFormatArgumentException("%10\$d")).`when`(defaultResources)
                .getString(eq(R.string.tethering_notification_title), any())
        doReturn(TEST_TITTLE).`when`(defaultResources)
                .getString(R.string.tethered_notification_title)

        assertEquals(TEST_TITTLE, notificationUpdater.getFormatString(
                defaultResources,
                R.string.tethering_notification_title,
                "Tethering",
                R.string.tethered_notification_title))
    }

    @Test
    fun testSetupRestrictedNotification() {
        val title = context.resources.getString(R.string.disable_tether_notification_title)
        val message = context.resources.getString(R.string.disable_tether_notification_message)
        val disallowTitle = "Tether function is disallowed"
        val disallowMessage = "Please contact your admin"
        doReturn(title).`when`(defaultResources)
                .getString(R.string.disable_tether_notification_title)
        doReturn(message).`when`(defaultResources)
                .getString(R.string.disable_tether_notification_message)
        doReturn(disallowTitle).`when`(testResources)
                .getString(R.string.disable_tether_notification_title)
        doReturn(disallowMessage).`when`(testResources)
                .getString(R.string.disable_tether_notification_message)

        // User restrictions on. Show restricted notification.
        notificationUpdater.setupRestrictedNotification()
        verifyNotification(R.drawable.stat_sys_tether_general,
                title, message, RESTRICTED_NOTIFICATION_ID)

        // User restrictions off. Cleared notification.
        notificationUpdater.clearNotification(RESTRICTED_NOTIFICATION_ID)
        verifyNotification(notifyId = RESTRICTED_NOTIFICATION_ID)

        // Set test sub id. No notification.
        notificationUpdater.onActiveDataSubscriptionIdChanged(TEST_SUBID)
        verifyNotification()

        // User restrictions on again. Show restricted notification with test resource.
        notificationUpdater.setupRestrictedNotification()
        verifyNotification(R.drawable.stat_sys_tether_general,
                disallowTitle, disallowMessage, RESTRICTED_NOTIFICATION_ID)
    }
}