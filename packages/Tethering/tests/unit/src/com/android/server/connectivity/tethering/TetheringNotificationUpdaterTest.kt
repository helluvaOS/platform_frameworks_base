/*
 * Copyright (C) 2019 The Android Open Source Project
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
import android.content.res.TypedArray
import android.net.ConnectivityManager.TETHERING_USB
import android.net.ConnectivityManager.TETHERING_WIFI
import androidx.test.InstrumentationRegistry
import androidx.test.filters.SmallTest
import androidx.test.runner.AndroidJUnit4
import com.android.internal.util.test.BroadcastInterceptingContext
import com.android.tethering.R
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
import org.mockito.Mockito.never
import org.mockito.Mockito.reset
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations

const val TEST_SUBID_1 = 0
const val TEST_SUBID_2 = 1
const val NO_ICON_ID = 0
const val WIFI_ICON_ID = 1000
const val USB_ICON_ID = 1001
const val W_AND_U_ICON_ID = 1002
const val NOTIFICATION_TITTLE_NO_CLIENT = "Tethering or hotspot active"
const val NOTIFICATION_TITTLE_WITH_CLIENT = "Mobile hotspot active"
const val NOTIFICATION_TITTLE_PAUSE = "Tethering pause"
const val NOTIFICATION_TEXT_NO_CLIENT = "Tap to set up."
const val NOTIFICATION_TEXT_WITH_CLIENT = "%d device connected."
const val NOTIFICATION_TEXT_PAUSE = "Tap to set up. Tethering is paused during SRLTE call."
const val NOTIFICATION_TEXT_POWER_SAVING = "Tap to set up. Power saving on."
const val NOTIFICATION_TEXT_C_AND_PS = "%d device connected. Power saving on."

@RunWith(AndroidJUnit4::class)
@SmallTest
class TetheringNotificationUpdaterTest {
    // lateinit used here for mocks as they need to be reinitialized between each test and the test
    // should crash if they are used before being initialized.
    @Mock private lateinit var notificationManager: NotificationManager
    @Mock private lateinit var defaultRes: Resources
    @Mock private lateinit var overlayRes: Resources
    @Mock private lateinit var defaultIcon: TypedArray
    @Mock private lateinit var overlayIcon: TypedArray
    @Mock private lateinit var defaultNumIcon: TypedArray
    @Mock private lateinit var overlayNumIcon: TypedArray
    @Mock private lateinit var defaultPauseIcon: TypedArray
    @Mock private lateinit var overlayPauseIcon: TypedArray
    private lateinit var notificationUpdater: TetheringNotificationUpdater

    fun setupDefaultResources() {
        doReturn(defaultIcon).`when`(defaultRes)
                .obtainTypedArray(R.array.tethering_notification_icons)
        doReturn(defaultNumIcon).`when`(defaultRes)
                .obtainTypedArray(R.array.tethering_notification_number_icons)
        doReturn(defaultPauseIcon).`when`(defaultRes)
                .obtainTypedArray(R.array.tethering_notification_pause_icons)
        doReturn(8).`when`(defaultIcon).length()
        doReturn(1).`when`(defaultNumIcon).length()
        doReturn(0).`when`(defaultPauseIcon).length()
        doReturn(emptyArray<String>()).`when`(defaultRes)
                .getStringArray(R.array.tethering_downstream_combinations)
        doReturn(NOTIFICATION_TITTLE_NO_CLIENT).`when`(defaultRes)
                .getString(R.string.tethering_notification_title_noclients)
        doReturn(NOTIFICATION_TEXT_NO_CLIENT).`when`(defaultRes)
                .getString(R.string.tethering_notification_text_noclients)
        doReturn(NOTIFICATION_TEXT_NO_CLIENT).`when`(defaultRes)
                .getString(R.string.tethering_notification_text_power_saving_noclients)
        doReturn(NO_ICON_ID).`when`(defaultIcon).getResourceId(eq(1), eq(NO_ICON_ID))
        doReturn(USB_ICON_ID).`when`(defaultIcon).getResourceId(eq(2), eq(NO_ICON_ID))
        doReturn(W_AND_U_ICON_ID).`when`(defaultIcon).getResourceId(eq(3), eq(NO_ICON_ID))
    }

    fun setupOverlayResources() {
        doReturn(overlayIcon).`when`(overlayRes)
                .obtainTypedArray(R.array.tethering_notification_icons)
        doReturn(overlayNumIcon).`when`(overlayRes)
                .obtainTypedArray(R.array.tethering_notification_number_icons)
        doReturn(overlayPauseIcon).`when`(overlayRes)
                .obtainTypedArray(R.array.tethering_notification_pause_icons)
        doReturn(8).`when`(overlayIcon).length()
        doReturn(5).`when`(overlayNumIcon).length()
        doReturn(1).`when`(overlayPauseIcon).length()
        doReturn(emptyArray<String>()).`when`(overlayRes)
                .getStringArray(R.array.tethering_downstream_combinations)
        doReturn(NOTIFICATION_TITTLE_NO_CLIENT).`when`(overlayRes)
                .getString(R.string.tethering_notification_title_noclients)
        doReturn(NOTIFICATION_TITTLE_PAUSE).`when`(overlayRes)
                .getString(R.string.tethering_notification_pause_title)
        doReturn(NOTIFICATION_TEXT_NO_CLIENT).`when`(overlayRes)
                .getString(R.string.tethering_notification_text_noclients)
        doReturn(NOTIFICATION_TEXT_PAUSE).`when`(overlayRes)
                .getString(R.string.tethering_notification_pause_text)
        doReturn(NOTIFICATION_TEXT_POWER_SAVING).`when`(overlayRes)
                .getString(R.string.tethering_notification_text_power_saving_noclients)
        doReturn(NOTIFICATION_TITTLE_WITH_CLIENT).`when`(overlayRes)
                .getQuantityString(eq(R.plurals.tethering_notification_title), anyInt())
        doReturn(NOTIFICATION_TEXT_WITH_CLIENT).`when`(overlayRes)
                .getQuantityString(eq(R.plurals.tethering_notification_text), anyInt())
        doReturn(NOTIFICATION_TEXT_C_AND_PS).`when`(overlayRes)
                .getQuantityString(eq(R.plurals.tethering_notification_text_power_saving), anyInt())
        doReturn(WIFI_ICON_ID).`when`(overlayIcon).getResourceId(eq(1), eq(NO_ICON_ID))
        doReturn(USB_ICON_ID).`when`(overlayIcon).getResourceId(eq(2), eq(NO_ICON_ID))
        doReturn(W_AND_U_ICON_ID).`when`(overlayIcon).getResourceId(eq(3), eq(NO_ICON_ID))
    }

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)

        val context = spy(BroadcastInterceptingContext(InstrumentationRegistry.getContext())).also {
            doReturn(notificationManager).`when`(it).getSystemService(Context.NOTIFICATION_SERVICE)
            doReturn(defaultRes).`when`(it).getResources()
        }

        notificationUpdater = spy(TetheringNotificationUpdater(context)).also {
            doReturn(defaultRes).`when`(it).getResourcesForSubId(any(), eq(TEST_SUBID_1))
            doReturn(overlayRes).`when`(it).getResourcesForSubId(any(), eq(TEST_SUBID_2))
        }
    }

    private fun getNotificationTitle(n: Notification) = n.extras.getString(Notification.EXTRA_TITLE)
    private fun getNotificationText(n: Notification) = n.extras.getString(Notification.EXTRA_TEXT)

    private fun expectNotification(title: String, text: String) {
        verify(notificationManager, never()).cancel(any(), anyInt())

        val notificationCaptor = ArgumentCaptor.forClass(Notification::class.java)
        verify(notificationManager, times(1))
                .notify(any(), anyInt(), notificationCaptor.capture())

        val notification = notificationCaptor.getValue()
        assertEquals(title, getNotificationTitle(notification))
        assertEquals(text, getNotificationText(notification))

        reset(notificationManager)
    }

    private fun expectClearNotification() {
        verify(notificationManager, times(1)).cancel(any(), anyInt())
        verify(notificationManager, never())
                .notify(any(), anyInt(), any())

        reset(notificationManager)
    }

    private fun expectNoNotification() {
        verify(notificationManager, never()).cancel(any(), anyInt())
        verify(notificationManager, never())
                .notify(any(), anyInt(), any())

        reset(notificationManager)
    }

    @Test
    fun testNoNotificationWithWiFiDownstream() {
        setupDefaultResources()

        notificationUpdater.onActiveSubscriptionIdChanged(TEST_SUBID_1)
        expectClearNotification()

        notificationUpdater.onDownstreamStarted(TETHERING_WIFI)
        expectClearNotification()

        notificationUpdater.onPowerSavingChanged(true)
        expectClearNotification()

        notificationUpdater.onNetworkSuspendChanged(true)
        expectClearNotification()

        notificationUpdater.onConnectedClientsChanged(1)
        expectClearNotification()
    }

    @Test
    fun testNotificationWithDefaultResources() {
        setupDefaultResources()

        notificationUpdater.onActiveSubscriptionIdChanged(TEST_SUBID_1)
        expectClearNotification()

        notificationUpdater.onDownstreamStarted(TETHERING_WIFI)
        expectClearNotification()

        // No client and power saving off, show enable notification
        notificationUpdater.onDownstreamStarted(TETHERING_USB)
        expectNotification(NOTIFICATION_TITTLE_NO_CLIENT, NOTIFICATION_TEXT_NO_CLIENT)

        // Power saving on
        notificationUpdater.onPowerSavingChanged(true)
        expectNotification(NOTIFICATION_TITTLE_NO_CLIENT, NOTIFICATION_TEXT_NO_CLIENT)

        // One client connected and power saving on.
        notificationUpdater.onConnectedClientsChanged(1)
        expectNotification(NOTIFICATION_TITTLE_NO_CLIENT, NOTIFICATION_TEXT_NO_CLIENT)

        // Network suspended
        notificationUpdater.onNetworkSuspendChanged(true)
        expectNoNotification()

        // Network resumed
        notificationUpdater.onNetworkSuspendChanged(false)
        expectNotification(NOTIFICATION_TITTLE_NO_CLIENT, NOTIFICATION_TEXT_NO_CLIENT)

        // One client connected and power saving off
        notificationUpdater.onPowerSavingChanged(false)
        expectNotification(NOTIFICATION_TITTLE_NO_CLIENT, NOTIFICATION_TEXT_NO_CLIENT)

        // Remove downstream, no notification showed.
        notificationUpdater.onDownstreamStopped(TETHERING_WIFI)
        expectNotification(NOTIFICATION_TITTLE_NO_CLIENT, NOTIFICATION_TEXT_NO_CLIENT)

        notificationUpdater.onDownstreamStopped(TETHERING_USB)
        expectClearNotification()
    }

    @Test
    fun testNotificationWithOverlayResources() {
        setupOverlayResources()

        notificationUpdater.onActiveSubscriptionIdChanged(TEST_SUBID_2)
        expectClearNotification()

        // Show enable notification
        notificationUpdater.onDownstreamStarted(TETHERING_WIFI)
        expectNotification(NOTIFICATION_TITTLE_NO_CLIENT, NOTIFICATION_TEXT_NO_CLIENT)

        // NetworkCapabilities doesn't have NET_CAPABILITY_NOT_SUSPENDED, show pause notification
        notificationUpdater.onNetworkSuspendChanged(true)
        expectNotification(NOTIFICATION_TITTLE_PAUSE, NOTIFICATION_TEXT_PAUSE)

        // Power saving on, still show pause notification
        notificationUpdater.onPowerSavingChanged(true)
        expectNotification(NOTIFICATION_TITTLE_PAUSE, NOTIFICATION_TEXT_PAUSE)

        // One client connected, still show pause notification
        val numClient = 2
        notificationUpdater.onConnectedClientsChanged(numClient)
        expectNotification(NOTIFICATION_TITTLE_PAUSE, NOTIFICATION_TEXT_PAUSE)

        // NetworkCapabilities has NET_CAPABILITY_NOT_SUSPENDED, show enable notification with
        // client and power saving info.
        notificationUpdater.onNetworkSuspendChanged(false)
        expectNotification(
                NOTIFICATION_TITTLE_WITH_CLIENT,
                String.format(NOTIFICATION_TEXT_C_AND_PS, numClient))

        // Power saving off, show enable notification with client.
        notificationUpdater.onPowerSavingChanged(false)
        expectNotification(NOTIFICATION_TITTLE_WITH_CLIENT,
                String.format(NOTIFICATION_TEXT_WITH_CLIENT, numClient))

        // Client disconnect, show enable notification.
        notificationUpdater.onConnectedClientsChanged(0)
        expectNotification(NOTIFICATION_TITTLE_NO_CLIENT, NOTIFICATION_TEXT_NO_CLIENT)

        // Remove downstream, no notification showed.
        notificationUpdater.onDownstreamStopped(TETHERING_WIFI)
        expectClearNotification()
    }
}
