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
 * limitations under the License
 */

package com.android.server.net.integrationtests

import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.collections.ArrayList
import kotlin.test.fail

/**
 * An instrumentation interface for the NetworkStack that allows controlling behavior to
 * facilitate integration tests.
 */
class NetworkStackInstrumentationConnector : INetworkStackInstrumentation.Stub() {
    private val httpResponses = Collections.synchronizedMap(
            HashMap<String, ConcurrentLinkedQueue<HttpResponse>>())
    private val dnsResponses = Collections.synchronizedMap(
            HashMap<String, ConcurrentLinkedQueue<DnsResponse>>())
    private val httpRequestUrls = Collections.synchronizedList(ArrayList<String>())
    private val dnsRequestUrls = Collections.synchronizedList(ArrayList<String>())
    @Volatile
    private var captivePortalAppStarted = false

    /**
     * Called when an HTTP request is being processed by NetworkMonitor. Returns the response that
     * should be simulated.
     */
    fun processRequest(url: URL): HttpResponse {
        val strUrl = url.toString()
        httpRequestUrls.add(strUrl)
        return httpResponses[strUrl]?.poll()
                ?: fail("No mocked response for request: $strUrl. Responses are: $httpResponses")
    }

    /**
     * Called when an DNS request is being processed by NetworkMonitor. Returns the response that
     * should be simulated.
     */
    fun processDnsRequest(host: String): DnsResponse {
        dnsRequestUrls.add(host)
        return dnsResponses[host]?.poll()
                ?: fail("No mocked dns response for request: $host. Responses are: $dnsResponses")
    }

    /**
     * Clear all state of this connector. This is intended for use between two tests, so all state
     * should be reset as if the connector was just created.
     */
    override fun clearAllState() {
        httpResponses.clear()
        httpRequestUrls.clear()
        dnsResponses.clear()
        dnsRequestUrls.clear()
    }

    /**
     * Add a response to a future HTTP request.
     *
     * <p>For any subsequent HTTP/HTTPS query, the first response with a matching URL will be used
     * to mock the query response.
     */
    override fun addHttpResponse(response: HttpResponse) {
        httpResponses.computeIfAbsent(response.requestUrl) { ConcurrentLinkedQueue() }.add(response)
    }

    /**
     * Add a response to a future DNS request.
     *
     * <p>For any subsequent DNS query, the first response with a matching URL will be used
     * to mock the query response.
     */
    override fun addDnsResponse(response: DnsResponse) {
        dnsResponses.computeIfAbsent(response.host) { ConcurrentLinkedQueue() }.add(response)
    }

    /**
     * Get the ordered list of request URLs that have been sent by NetworkMonitor, and were answered
     * based on mock responses.
     */
    override fun getRequestUrls(): List<String> {
        return ArrayList(httpRequestUrls)
    }

    /**
     * Set that ConnectivityManager#startCaptivePortalApp(Network, Bundle) has been called.
     */
    fun setCaptivePortalAppStarted() {
        captivePortalAppStarted = true
    }

    /**
     * Get that ConnectivityManager#startCaptivePortalApp(Network, Bundle) has been called from
     * NetworkMonitor or not.
     */
    override fun getCaptivePortalAppStarted(): Boolean {
        if (captivePortalAppStarted) {
            captivePortalAppStarted = false
            return true
        } else {
            return false
        }
    }
}