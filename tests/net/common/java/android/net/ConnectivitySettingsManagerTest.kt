/*
 * Copyright (C) 2021 The Android Open Source Project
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

package android.net

import android.net.ConnectivitySettingsManager.CAPTIVE_PORTAL_HTTP_URL
import android.net.ConnectivitySettingsManager.CAPTIVE_PORTAL_MODE
import android.net.ConnectivitySettingsManager.CAPTIVE_PORTAL_MODE_AVOID
import android.net.ConnectivitySettingsManager.CAPTIVE_PORTAL_MODE_PROMPT
import android.net.ConnectivitySettingsManager.CONNECTIVITY_RELEASE_PENDING_INTENT_DELAY_MS
import android.net.ConnectivitySettingsManager.DATA_ACTIVITY_TIMEOUT_MOBILE
import android.net.ConnectivitySettingsManager.DATA_ACTIVITY_TIMEOUT_WIFI
import android.net.ConnectivitySettingsManager.DNS_RESOLVER_MAX_SAMPLES
import android.net.ConnectivitySettingsManager.DNS_RESOLVER_MIN_SAMPLES
import android.net.ConnectivitySettingsManager.DNS_RESOLVER_SAMPLE_VALIDITY_SECONDS
import android.net.ConnectivitySettingsManager.DNS_RESOLVER_SUCCESS_THRESHOLD_PERCENT
import android.net.ConnectivitySettingsManager.GLOBAL_HTTP_PROXY_EXCLUSION_LIST
import android.net.ConnectivitySettingsManager.GLOBAL_HTTP_PROXY_HOST
import android.net.ConnectivitySettingsManager.GLOBAL_HTTP_PROXY_PAC
import android.net.ConnectivitySettingsManager.GLOBAL_HTTP_PROXY_PORT
import android.net.ConnectivitySettingsManager.MOBILE_DATA_ALWAYS_ON
import android.net.ConnectivitySettingsManager.MOBILE_DATA_PREFERRED_APPS
import android.net.ConnectivitySettingsManager.NETWORK_AVOID_BAD_WIFI
import android.net.ConnectivitySettingsManager.NETWORK_AVOID_BAD_WIFI_AVOID
import android.net.ConnectivitySettingsManager.NETWORK_AVOID_BAD_WIFI_PROMPT
import android.net.ConnectivitySettingsManager.NETWORK_METERED_MULTIPATH_PREFERENCE
import android.net.ConnectivitySettingsManager.NETWORK_SWITCH_NOTIFICATION_DAILY_LIMIT
import android.net.ConnectivitySettingsManager.NETWORK_SWITCH_NOTIFICATION_RATE_LIMIT_MILLIS
import android.net.ConnectivitySettingsManager.PRIVATE_DNS_DEFAULT_MODE
import android.net.ConnectivitySettingsManager.PRIVATE_DNS_SPECIFIER
import android.net.ConnectivitySettingsManager.WIFI_ALWAYS_REQUESTED
import android.net.ConnectivitySettingsManager.clearGlobalProxy
import android.net.ConnectivitySettingsManager.getCaptivePortalHttpUrl
import android.net.ConnectivitySettingsManager.getCaptivePortalMode
import android.net.ConnectivitySettingsManager.getConnectivityKeepPendingIntentDuration
import android.net.ConnectivitySettingsManager.getDnsResolverSampleRanges
import android.net.ConnectivitySettingsManager.getDnsResolverSampleValidityDuration
import android.net.ConnectivitySettingsManager.getDnsResolverSuccessThresholdPercent
import android.net.ConnectivitySettingsManager.getGlobalProxy
import android.net.ConnectivitySettingsManager.getMobileDataActivityTimeout
import android.net.ConnectivitySettingsManager.getMobileDataAlwaysOn
import android.net.ConnectivitySettingsManager.getMobileDataPreferredApps
import android.net.ConnectivitySettingsManager.getNetworkAvoidBadWifi
import android.net.ConnectivitySettingsManager.getNetworkMeteredMultipathPreference
import android.net.ConnectivitySettingsManager.getNetworkSwitchNotificationMaximumDailyCount
import android.net.ConnectivitySettingsManager.getNetworkSwitchNotificationRateDuration
import android.net.ConnectivitySettingsManager.getPrivateDnsDefaultMode
import android.net.ConnectivitySettingsManager.getPrivateDnsHostname
import android.net.ConnectivitySettingsManager.getWifiAlwaysRequested
import android.net.ConnectivitySettingsManager.getWifiDataActivityTimeout
import android.net.ConnectivitySettingsManager.setCaptivePortalHttpUrl
import android.net.ConnectivitySettingsManager.setCaptivePortalMode
import android.net.ConnectivitySettingsManager.setConnectivityKeepPendingIntentDuration
import android.net.ConnectivitySettingsManager.setDnsResolverSampleRanges
import android.net.ConnectivitySettingsManager.setDnsResolverSampleValidityDuration
import android.net.ConnectivitySettingsManager.setDnsResolverSuccessThresholdPercent
import android.net.ConnectivitySettingsManager.setGlobalProxy
import android.net.ConnectivitySettingsManager.setMobileDataActivityTimeout
import android.net.ConnectivitySettingsManager.setMobileDataAlwaysOn
import android.net.ConnectivitySettingsManager.setMobileDataPreferredApps
import android.net.ConnectivitySettingsManager.setNetworkAvoidBadWifi
import android.net.ConnectivitySettingsManager.setNetworkMeteredMultipathPreference
import android.net.ConnectivitySettingsManager.setNetworkSwitchNotificationMaximumDailyCount
import android.net.ConnectivitySettingsManager.setNetworkSwitchNotificationRateDuration
import android.net.ConnectivitySettingsManager.setPrivateDnsDefaultMode
import android.net.ConnectivitySettingsManager.setPrivateDnsHostname
import android.net.ConnectivitySettingsManager.setWifiAlwaysRequested
import android.net.ConnectivitySettingsManager.setWifiDataActivityTimeout
import android.os.Build
import android.provider.Settings
import android.util.Range
import androidx.test.InstrumentationRegistry
import androidx.test.filters.SmallTest
import com.android.testutils.DevSdkIgnoreRule.IgnoreUpTo
import com.android.testutils.DevSdkIgnoreRunner
import junit.framework.Assert.assertEquals
import junit.framework.Assert.assertFalse
import junit.framework.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import kotlin.test.assertFailsWith

private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
private val context get() = instrumentation.context
private val resolver get() = context.contentResolver
private val uiAutomation get() = instrumentation.uiAutomation

/**
 * Tests for [ConnectivitySettingsManager].
 *
 * Build, install and run with:
 * atest android.net.ConnectivitySettingsManagerTest
 */
@RunWith(DevSdkIgnoreRunner::class)
@IgnoreUpTo(Build.VERSION_CODES.R)
@SmallTest
class ConnectivitySettingsManagerTest {
    private val defaultDuration = Duration.ofSeconds(0L)
    private val testTime1 = 5L
    private val testTime2 = 10L

    /*** Reset setting value or delete setting if the setting was not existed before testing. */
    private fun Int.resetToOriginal(name: String, type: String = "global") {
        if (this == -1) {
            uiAutomation.executeShellCommand("settings delete $type $name")
        } else {
            if ("secure" == type) {
                Settings.Secure.putInt(resolver, name, this)
            } else {
                Settings.Global.putInt(resolver, name, this)
            }
        }
    }

    /*** Reset setting value or delete setting if the setting was not existed before testing. */
    private fun String?.resetToOriginal(name: String, type: String = "global") {
        if (this == null) {
            uiAutomation.executeShellCommand("settings delete $type $name")
        } else {
            if ("secure" == type) {
                Settings.Secure.putString(resolver, name, this)
            } else {
                Settings.Global.putString(resolver, name, this)
            }
        }
    }

    @Test
    fun testMobileDataActivityTimeout() {
        val original = Settings.Global.getInt(resolver, DATA_ACTIVITY_TIMEOUT_MOBILE, -1 /* def */)

        Settings.Global.putInt(resolver, DATA_ACTIVITY_TIMEOUT_MOBILE, testTime1.toInt())
        assertEquals(testTime1, getMobileDataActivityTimeout(context, defaultDuration).seconds)

        setMobileDataActivityTimeout(context, Duration.ofSeconds(testTime2))
        assertEquals(testTime2, getMobileDataActivityTimeout(context, defaultDuration).seconds)

        original.resetToOriginal(DATA_ACTIVITY_TIMEOUT_MOBILE)
    }

    @Test
    fun testWifiDataActivityTimeout() {
        val original = Settings.Global.getInt(resolver, DATA_ACTIVITY_TIMEOUT_WIFI, -1 /* def */)

        Settings.Global.putInt(resolver, DATA_ACTIVITY_TIMEOUT_WIFI, testTime1.toInt())
        assertEquals(testTime1, getWifiDataActivityTimeout(context, defaultDuration).seconds)

        setWifiDataActivityTimeout(context, Duration.ofSeconds(testTime2))
        assertEquals(testTime2, getWifiDataActivityTimeout(context, defaultDuration).seconds)

        original.resetToOriginal(DATA_ACTIVITY_TIMEOUT_WIFI)
    }

    @Test
    fun testDnsResolverSampleValidityDuration() {
        val original = Settings.Global.getInt(
                resolver, DNS_RESOLVER_SAMPLE_VALIDITY_SECONDS, -1 /* def */)

        Settings.Global.putInt(resolver, DNS_RESOLVER_SAMPLE_VALIDITY_SECONDS, testTime1.toInt())
        assertEquals(testTime1,
                getDnsResolverSampleValidityDuration(context, defaultDuration).seconds)

        setDnsResolverSampleValidityDuration(context, Duration.ofSeconds(testTime2))
        assertEquals(testTime2,
                getDnsResolverSampleValidityDuration(context, defaultDuration).seconds)

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setDnsResolverSampleValidityDuration(context, Duration.ofSeconds(-1L)) }

        original.resetToOriginal(DNS_RESOLVER_SAMPLE_VALIDITY_SECONDS)
    }

    @Test
    fun testDnsResolverSuccessThresholdPercent() {
        val original = Settings.Global.getInt(
                resolver, DNS_RESOLVER_SUCCESS_THRESHOLD_PERCENT, -1 /* def */)

        val percent1 = 5
        Settings.Global.putInt(resolver, DNS_RESOLVER_SUCCESS_THRESHOLD_PERCENT, percent1)
        assertEquals(percent1, getDnsResolverSuccessThresholdPercent(context, 0 /* def */))

        val percent2 = 10
        setDnsResolverSuccessThresholdPercent(context, percent2)
        assertEquals(percent2, getDnsResolverSuccessThresholdPercent(context, 0 /* def */))

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setDnsResolverSuccessThresholdPercent(context, -1) }
        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setDnsResolverSuccessThresholdPercent(context, 120) }

        original.resetToOriginal(DNS_RESOLVER_SUCCESS_THRESHOLD_PERCENT)
    }

    @Test
    fun testDnsResolverSampleRanges() {
        val originalMin = Settings.Global.getInt(resolver, DNS_RESOLVER_MIN_SAMPLES, -1 /* def */)
        val originalMax = Settings.Global.getInt(resolver, DNS_RESOLVER_MAX_SAMPLES, -1 /* def */)

        val min1 = 1
        val max1 = 63
        Settings.Global.putInt(resolver, DNS_RESOLVER_MIN_SAMPLES, min1)
        Settings.Global.putInt(resolver, DNS_RESOLVER_MAX_SAMPLES, max1)

        var range = getDnsResolverSampleRanges(context)
        assertEquals(min1, range.lower)
        assertEquals(max1, range.upper)

        val min2 = 2
        val max2 = 62
        setDnsResolverSampleRanges(context, Range(min2, max2))
        range = getDnsResolverSampleRanges(context)
        assertEquals(min2, range.lower)
        assertEquals(max2, range.upper)

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setDnsResolverSampleRanges(context, Range(-1, 62)) }
        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setDnsResolverSampleRanges(context, Range(2, 65)) }

        originalMin.resetToOriginal(DNS_RESOLVER_MIN_SAMPLES)
        originalMax.resetToOriginal(DNS_RESOLVER_MAX_SAMPLES)
    }

    @Test
    fun testNetworkSwitchNotificationMaximumDailyCount() {
        val original = Settings.Global.getInt(
                resolver, NETWORK_SWITCH_NOTIFICATION_DAILY_LIMIT, -1 /* def */)

        val count1 = 5
        Settings.Global.putInt(resolver, NETWORK_SWITCH_NOTIFICATION_DAILY_LIMIT, count1)
        assertEquals(count1, getNetworkSwitchNotificationMaximumDailyCount(context, 0 /* def */))

        val count2 = 15
        setNetworkSwitchNotificationMaximumDailyCount(context, count2)
        assertEquals(count2, getNetworkSwitchNotificationMaximumDailyCount(context, 0 /* def */))

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setNetworkSwitchNotificationMaximumDailyCount(context, -1) }

        original.resetToOriginal(NETWORK_SWITCH_NOTIFICATION_DAILY_LIMIT)
    }

    @Test
    fun testNetworkSwitchNotificationRateDuration() {
        val original = Settings.Global.getInt(
                resolver, NETWORK_SWITCH_NOTIFICATION_RATE_LIMIT_MILLIS, -1 /* def */)

        Settings.Global.putInt(
                resolver, NETWORK_SWITCH_NOTIFICATION_RATE_LIMIT_MILLIS, testTime1.toInt())
        assertEquals(testTime1,
                getNetworkSwitchNotificationRateDuration(context, defaultDuration).toMillis())

        setNetworkSwitchNotificationRateDuration(context, Duration.ofMillis(testTime2))
        assertEquals(testTime2,
                getNetworkSwitchNotificationRateDuration(context, defaultDuration).toMillis())

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setNetworkSwitchNotificationRateDuration(context, Duration.ofMillis(-1L)) }

        original.resetToOriginal(NETWORK_SWITCH_NOTIFICATION_RATE_LIMIT_MILLIS)
    }

    @Test
    fun testCaptivePortalHttpUrl() {
        val original = Settings.Global.getString(resolver, CAPTIVE_PORTAL_HTTP_URL)

        val httpUrl1 = "http://test.com"
        Settings.Global.putString(resolver, CAPTIVE_PORTAL_HTTP_URL, httpUrl1)
        assertEquals(httpUrl1, getCaptivePortalHttpUrl(context))

        val httpUrl2 = "http://foo.com"
        setCaptivePortalHttpUrl(context, httpUrl2)
        assertEquals(httpUrl2, getCaptivePortalHttpUrl(context))

        original.resetToOriginal(CAPTIVE_PORTAL_HTTP_URL)
    }

    @Test
    fun testCaptivePortalMode() {
        val original = Settings.Global.getInt(resolver, CAPTIVE_PORTAL_MODE, -1 /* def */)

        val mode1 = CAPTIVE_PORTAL_MODE_AVOID
        Settings.Global.putInt(resolver, CAPTIVE_PORTAL_MODE, mode1)
        assertEquals(mode1, getCaptivePortalMode(context, 0 /* def */))

        val mode2 = CAPTIVE_PORTAL_MODE_PROMPT
        setCaptivePortalMode(context, mode2)
        assertEquals(mode2, getCaptivePortalMode(context, 0 /* def */))

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setCaptivePortalMode(context, 5 /* mode */) }

        original.resetToOriginal(CAPTIVE_PORTAL_MODE)
    }

    private fun updateProxySettings(
        host: String,
        port: Int,
        exclusionList: ArrayList<String>,
        pacFileUrl: String
    ) {
        Settings.Global.putString(resolver, GLOBAL_HTTP_PROXY_HOST, host)
        Settings.Global.putInt(resolver, GLOBAL_HTTP_PROXY_PORT, port)
        Settings.Global.putString(resolver, GLOBAL_HTTP_PROXY_EXCLUSION_LIST,
                exclusionList.joinToString(separator = ","))
        Settings.Global.putString(resolver, GLOBAL_HTTP_PROXY_PAC, pacFileUrl)
    }

    @Test
    fun testGlobalProxy() {
        val originalPacFileUrl = Settings.Global.getString(resolver, GLOBAL_HTTP_PROXY_PAC)
        val originalHost = Settings.Global.getString(resolver, GLOBAL_HTTP_PROXY_HOST)
        val originalPort = Settings.Global.getInt(resolver, GLOBAL_HTTP_PROXY_PORT, -1 /* def */)
        val originalExclusionList = Settings.Global.getString(
                resolver, GLOBAL_HTTP_PROXY_EXCLUSION_LIST)

        val pacFileUrl1 = "https://test.example.com"
        Settings.Global.putString(resolver, GLOBAL_HTTP_PROXY_PAC, pacFileUrl1)

        val pacProxyInfo1 = ProxyInfo.buildPacProxy(Uri.parse(pacFileUrl1))
        assertEquals(pacProxyInfo1, getGlobalProxy(context))

        val host1 = "test.example.com"
        val port1 = 5566
        val exclusionList = ArrayList<String>()
        exclusionList.add("localhost")
        exclusionList.add("*.exclusion.com")
        Settings.Global.putString(resolver, GLOBAL_HTTP_PROXY_PAC, "" /* value */)
        Settings.Global.putString(resolver, GLOBAL_HTTP_PROXY_HOST, host1)
        Settings.Global.putInt(resolver, GLOBAL_HTTP_PROXY_PORT, port1)
        Settings.Global.putString(resolver, GLOBAL_HTTP_PROXY_EXCLUSION_LIST,
                exclusionList.joinToString(separator = ","))
        val directProxyInfo1 = ProxyInfo.buildDirectProxy(host1, port1, exclusionList)
        assertEquals(directProxyInfo1, getGlobalProxy(context))

        val host2 = "test.google.com"
        val port2 = 7788
        exclusionList.remove("localhost")
        exclusionList.add("*.test.com")
        val directProxyInfo2 = ProxyInfo.buildDirectProxy(host2, port2, exclusionList)
        setGlobalProxy(context, directProxyInfo2)
        assertEquals(directProxyInfo2, getGlobalProxy(context))

        // No global proxy because both host and pacFileUrl are empty.
        Settings.Global.putString(resolver, GLOBAL_HTTP_PROXY_HOST, "" /* value */)
        assertEquals(null, getGlobalProxy(context))

        val pacFileUrl2 = "https://test.foo.com"
        val pacProxyInfo2 = ProxyInfo.buildPacProxy(Uri.parse(pacFileUrl2))
        setGlobalProxy(context, pacProxyInfo2)
        assertEquals(pacProxyInfo2, getGlobalProxy(context))

        clearGlobalProxy(context)
        assertEquals(null, getGlobalProxy(context))

        originalPacFileUrl.resetToOriginal(GLOBAL_HTTP_PROXY_PAC)
        originalHost.resetToOriginal(GLOBAL_HTTP_PROXY_HOST)
        originalPort.resetToOriginal(GLOBAL_HTTP_PROXY_PORT)
        originalExclusionList.resetToOriginal(GLOBAL_HTTP_PROXY_EXCLUSION_LIST)
    }

    @Test
    fun testPrivateDnsHostname() {
        val original = Settings.Global.getString(resolver, PRIVATE_DNS_SPECIFIER)

        var hostname1 = "private.dns.google.com"
        Settings.Global.putString(resolver, PRIVATE_DNS_SPECIFIER, hostname1)
        assertEquals(hostname1, getPrivateDnsHostname(context))

        var hostname2 = "private.dns.foo.com"
        setPrivateDnsHostname(context, hostname2)
        assertEquals(hostname2, getPrivateDnsHostname(context))

        original.resetToOriginal(PRIVATE_DNS_SPECIFIER)
    }

    @Test
    fun testPrivateDnsDefaultMode() {
        val original = Settings.Global.getString(resolver, PRIVATE_DNS_DEFAULT_MODE)

        val mode1 = ConnectivityManager.PRIVATE_DNS_MODE_OPPORTUNISTIC
        Settings.Global.putString(resolver, PRIVATE_DNS_DEFAULT_MODE, mode1)
        assertEquals(mode1, getPrivateDnsDefaultMode(context))

        val mode2 = ConnectivityManager.PRIVATE_DNS_MODE_OFF
        setPrivateDnsDefaultMode(context, mode2)
        assertEquals(mode2, getPrivateDnsDefaultMode(context))

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setPrivateDnsDefaultMode(context, "abc") }

        original.resetToOriginal(PRIVATE_DNS_DEFAULT_MODE)
    }

    @Test
    fun testConnectivityKeepPendingIntentDuration() {
        val original = Settings.Secure.getInt(
                resolver, CONNECTIVITY_RELEASE_PENDING_INTENT_DELAY_MS, -1 /* def */)

        Settings.Secure.putInt(
                resolver, CONNECTIVITY_RELEASE_PENDING_INTENT_DELAY_MS, testTime1.toInt())
        assertEquals(testTime1,
                getConnectivityKeepPendingIntentDuration(context, defaultDuration).toMillis())

        setConnectivityKeepPendingIntentDuration(context, Duration.ofMillis(testTime2))
        assertEquals(testTime2,
                getConnectivityKeepPendingIntentDuration(context, defaultDuration).toMillis())

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setConnectivityKeepPendingIntentDuration(context, Duration.ofMillis(-1L)) }

        original.resetToOriginal(CONNECTIVITY_RELEASE_PENDING_INTENT_DELAY_MS, "secure")
    }

    @Test
    fun testMobileDataAlwaysOn() {
        val original = Settings.Global.getInt(resolver, MOBILE_DATA_ALWAYS_ON, -1 /* def */)

        Settings.Global.putInt(resolver, MOBILE_DATA_ALWAYS_ON, 0 /* value */)
        assertFalse(getMobileDataAlwaysOn(context, true /* def */))

        setMobileDataAlwaysOn(context, true /* enable */)
        assertTrue(getMobileDataAlwaysOn(context, false /* def */))

        original.resetToOriginal(MOBILE_DATA_ALWAYS_ON)
    }

    @Test
    fun testWifiAlwaysRequested() {
        val original = Settings.Global.getInt(resolver, WIFI_ALWAYS_REQUESTED, -1 /* def */)

        Settings.Global.putInt(resolver, WIFI_ALWAYS_REQUESTED, 0 /* value */)
        assertFalse(getWifiAlwaysRequested(context, true /* def */))

        setWifiAlwaysRequested(context, true /* enable */)
        assertTrue(getWifiAlwaysRequested(context, false /* def */))

        original.resetToOriginal(WIFI_ALWAYS_REQUESTED)
    }

    @Test
    fun testNetworkAvoidBadWifi() {
        val original = Settings.Global.getString(resolver, NETWORK_AVOID_BAD_WIFI)

        Settings.Global.putString(resolver, NETWORK_AVOID_BAD_WIFI, null /* value */)
        assertEquals(NETWORK_AVOID_BAD_WIFI_PROMPT, getNetworkAvoidBadWifi(context))

        setNetworkAvoidBadWifi(context, NETWORK_AVOID_BAD_WIFI_AVOID)
        assertEquals(NETWORK_AVOID_BAD_WIFI_AVOID, getNetworkAvoidBadWifi(context))

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setNetworkAvoidBadWifi(context, 5 /* value */) }

        original.resetToOriginal(NETWORK_AVOID_BAD_WIFI)
    }

    @Test
    fun testNetworkMeteredMultipathPreference() {
        val original = Settings.Global.getString(resolver, NETWORK_METERED_MULTIPATH_PREFERENCE)

        val preference1 = ConnectivityManager.MULTIPATH_PREFERENCE_UNMETERED.toString()
        Settings.Global.putString(resolver, NETWORK_METERED_MULTIPATH_PREFERENCE, preference1)
        assertEquals(preference1, getNetworkMeteredMultipathPreference(context))

        val preference2 = ConnectivityManager.MULTIPATH_PREFERENCE_HANDOVER.toString()
        setNetworkMeteredMultipathPreference(context, preference2)
        assertEquals(preference2, getNetworkMeteredMultipathPreference(context))

        assertFailsWith<IllegalArgumentException>("Expect fail but argument accepted.") {
            setNetworkMeteredMultipathPreference(context, "abc") }

        original.resetToOriginal(NETWORK_METERED_MULTIPATH_PREFERENCE)
    }

    @Test
    fun testMobileDataPreferredApps() {
        val original = Settings.Secure.getString(resolver, MOBILE_DATA_PREFERRED_APPS)

        val app1 = "com.android.test"
        Settings.Secure.putString(resolver, MOBILE_DATA_PREFERRED_APPS, app1)
        assertEquals(app1, getMobileDataPreferredApps(context))

        val app2 = "com.android.foo.bar"
        setMobileDataPreferredApps(context, app2)
        assertEquals(app2, getMobileDataPreferredApps(context))

        original.resetToOriginal(MOBILE_DATA_PREFERRED_APPS, "secure")
    }
}