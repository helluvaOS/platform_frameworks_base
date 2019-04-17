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

package android.net.util

import android.content.Context
import android.content.res.Resources
import android.net.NetworkCapabilities
import androidx.test.filters.SmallTest

import com.android.internal.R

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock

/**
 * Tests for [KeepaliveUtils].
 *
 * Build, install and run with:
 * atest android.net.util.KeepaliveUtilsTest
 */
@RunWith(JUnit4::class)
@SmallTest
class KeepaliveUtilsTest {

    // Prepare mocked context with given resource strings.
    private fun getMockedContextWithStringArrayRes(id: Int, res: Array<String>): Context {
        val mockRes = mock(Resources::class.java).apply {
            doReturn(res).`when`(this).getStringArray(
                    ArgumentMatchers.eq(id))
        }
        return mock(Context::class.java).apply {
            doReturn(mockRes).`when`(this).getResources()
        }
    }

    @Test
    fun testGetSupportedKeepalives() {
        val emptyRes = arrayOf("")
        val invalidSlotsRes = arrayOf("2,2", "3,-1")
        val invalidTransportRes = arrayOf("-1,3", "10,3")
        val invalidFormatRes = arrayOf("0,3", "1,0", "6,3,3", "5")
        val validRes = arrayOf("0,3", "1,0", "4,4")
        val expectedValidRes = intArrayOf(3, 0, 0, 0, 4, 0, 0, 0)

        val assertRunWithException = {res: Array<String> ->
            try {
                val mockContext = getMockedContextWithStringArrayRes(
                        R.array.config_networkSupportedKeepaliveCount, res)
                KeepaliveUtils.getSupportedKeepalives(mockContext)
                fail("Expected KeepaliveDeviceConfigurationException")
            } catch (expected: KeepaliveUtils.KeepaliveDeviceConfigurationException) {}
        }

        assertRunWithException(emptyRes)
        assertRunWithException(invalidSlotsRes)
        assertRunWithException(invalidTransportRes)
        assertRunWithException(invalidFormatRes)
        val mockContext = getMockedContextWithStringArrayRes(
                R.array.config_networkSupportedKeepaliveCount, validRes)
        val actual = KeepaliveUtils.getSupportedKeepalives(mockContext)
        assertArrayEquals(expectedValidRes, actual)
    }

    @Test
    fun testGetSupportedKeepalivesForNetworkCapabilities() {
        // Mock customized supported keepalives for each transport type, and assuming:
        //   3 for cellular,
        //   6 for wifi,
        //   0 for others.
        val cust = IntArray(NetworkCapabilities.MAX_TRANSPORT + 1).apply {
            set(NetworkCapabilities.TRANSPORT_CELLULAR, 3)
            set(NetworkCapabilities.TRANSPORT_WIFI, 6)
        }

        with(NetworkCapabilities()) {
            // Check supported keepalives with single transport type.
            transportTypes = intArrayOf(NetworkCapabilities.TRANSPORT_CELLULAR)
            assertEquals(3, KeepaliveUtils.getSupportedKeepalivesForNetworkCapabilities(cust, this))

            // Check supported keepalives with multiple transport types.
            transportTypes = intArrayOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_VPN)
            assertEquals(6, KeepaliveUtils.getSupportedKeepalivesForNetworkCapabilities(cust, this))

            // Check supported keepalives with non-customized transport type.
            transportTypes = intArrayOf(NetworkCapabilities.TRANSPORT_ETHERNET)
            assertEquals(0, KeepaliveUtils.getSupportedKeepalivesForNetworkCapabilities(cust, this))

            // Check supported keepalives with undefined transport type.
            transportTypes = intArrayOf(NetworkCapabilities.MAX_TRANSPORT + 1)
            try {
                KeepaliveUtils.getSupportedKeepalivesForNetworkCapabilities(cust, this)
                fail("Expected ArrayIndexOutOfBoundsException")
            } catch (expected: ArrayIndexOutOfBoundsException){}
        }
    }
}
