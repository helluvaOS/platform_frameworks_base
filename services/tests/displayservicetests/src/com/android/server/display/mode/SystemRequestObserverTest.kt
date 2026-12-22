/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.display.mode

import android.os.IBinder
import android.os.RemoteException
import android.view.Display
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.junit.MockitoJUnit
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

private const val DISPLAY_ID = 1
private const val DISPLAY_ID_OTHER = 2

@SmallTest
@RunWith(TestParameterInjector::class)
class SystemRequestObserverTest {


    @get:Rule
    val mockitoRule = MockitoJUnit.rule()

    private val mockToken = mock<IBinder>()
    private val mockOtherToken = mock<IBinder>()

    private val storage = VotesStorage({}, null)

    @Test
    fun testRequestDisplayModes_voteAdded() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, requestedModes)

        val votes = storage.getVotes(DISPLAY_ID)
        assertThat(votes.size()).isEqualTo(1)
        val vote = votes.get(Vote.PRIORITY_SYSTEM_REQUESTED_MODES)
        assertThat(vote).isInstanceOf(SupportedModesVote::class.java)
        val supportedModesVote = vote as SupportedModesVote
        assertThat(supportedModesVote.mModeIds.size).isEqualTo(requestedModes.size)
        for (mode in requestedModes) {
            assertThat(supportedModesVote.mModeIds).contains(mode)
        }
    }

    @Test
    fun testRequestDisplayModes_voteReplaced() {
        val systemRequestObserver = SystemRequestObserver(storage)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, intArrayOf(1, 2, 3))

        val overrideModes = intArrayOf(10, 20, 30)
        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, overrideModes)

        val votes = storage.getVotes(DISPLAY_ID)
        assertThat(votes.size()).isEqualTo(1)
        val vote = votes.get(Vote.PRIORITY_SYSTEM_REQUESTED_MODES)
        assertThat(vote).isInstanceOf(SupportedModesVote::class.java)
        val supportedModesVote = vote as SupportedModesVote
        assertThat(supportedModesVote.mModeIds.size).isEqualTo(overrideModes.size)
        for (mode in overrideModes) {
            assertThat(supportedModesVote.mModeIds).contains(mode)
        }
    }

    @Test
    fun testRequestDisplayModes_voteRemoved() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, requestedModes)
        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, null)

        val votes = storage.getVotes(DISPLAY_ID)
        assertThat(votes.size()).isEqualTo(0)
    }

    @Test
    fun testTokenLinkToDeath() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, requestedModes)

        verify(mockToken).linkToDeath(any(), eq(0))
    }

    @Test
    fun testBinderDied_voteRemoved() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)

        doThrow(RemoteException()).whenever(mockOtherToken).linkToDeath(any(), eq(0))
        systemRequestObserver.requestDisplayModes(mockOtherToken, DISPLAY_ID, requestedModes)

        val votes = storage.getVotes(DISPLAY_ID)
        assertThat(votes.size()).isEqualTo(0)
    }

    @Test
    fun testBinderDied_allVotesRemoved() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, requestedModes)
        val deathRecipientCaptor = argumentCaptor<IBinder.DeathRecipient>()
        verify(mockToken).linkToDeath(deathRecipientCaptor.capture(), eq(0))

        deathRecipientCaptor.lastValue.binderDied(mockToken)

        val votes = storage.getVotes(DISPLAY_ID)
        assertThat(votes.size()).isEqualTo(0)
    }

    @Test
    fun testTokenUnlinkToDeath_noMoreVotes() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, requestedModes)
        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, null)

        verify(mockToken).unlinkToDeath(any(), eq(0))
    }

    @Test
    fun testTokenUnlinkToDeath_noVotes() {
        val systemRequestObserver = SystemRequestObserver(storage)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, null)

        verify(mockToken, never()).unlinkToDeath(any(), eq(0))
    }

    @Test
    fun testTokenUnlinkToDeath_removedVotes() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, requestedModes)
        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, null)
        clearInvocations(mockToken)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, null)

        verify(mockToken, never()).unlinkToDeath(any(), eq(0))
    }

    @Test
    fun testTokenUnlinkToDeathNotCalled_votesForOtherDisplayInStorage() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, requestedModes)
        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID_OTHER, requestedModes)
        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, null)

        verify(mockToken, never()).unlinkToDeath(any(), eq(0))
    }

    @Test
    fun testRequestDisplayModes_differentToken_voteHasModesSubset() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)
        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, requestedModes)

        val requestedOtherModes = intArrayOf(2, 3, 4)
        systemRequestObserver.requestDisplayModes(mockOtherToken, DISPLAY_ID, requestedOtherModes)

        verify(mockToken).linkToDeath(any(), eq(0))
        verify(mockOtherToken).linkToDeath(any(), eq(0))
        verify(mockToken, never()).unlinkToDeath(any(), eq(0))
        verify(mockOtherToken, never()).unlinkToDeath(any(), eq(0))

        val expectedModes = intArrayOf(2, 3)
        val votes = storage.getVotes(DISPLAY_ID)
        assertThat(votes.size()).isEqualTo(1)
        val vote = votes.get(Vote.PRIORITY_SYSTEM_REQUESTED_MODES)
        assertThat(vote).isInstanceOf(SupportedModesVote::class.java)
        val supportedModesVote = vote as SupportedModesVote
        assertThat(supportedModesVote.mModeIds.size).isEqualTo(expectedModes.size)
        for (mode in expectedModes) {
            assertThat(supportedModesVote.mModeIds).contains(mode)
        }
    }

    @Test
    fun testBinderDies_recalculatesVotes() {
        val systemRequestObserver = SystemRequestObserver(storage)
        val requestedModes = intArrayOf(1, 2, 3)
        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, requestedModes)

        val requestedOtherModes = intArrayOf(2, 3, 4)
        systemRequestObserver.requestDisplayModes(mockOtherToken, DISPLAY_ID, requestedOtherModes)

        val deathRecipientCaptor = argumentCaptor<IBinder.DeathRecipient>()
        verify(mockOtherToken).linkToDeath(deathRecipientCaptor.capture(), eq(0))
        deathRecipientCaptor.lastValue.binderDied(mockOtherToken)

        val votes = storage.getVotes(DISPLAY_ID)
        assertThat(votes.size()).isEqualTo(1)
        val vote = votes.get(Vote.PRIORITY_SYSTEM_REQUESTED_MODES)
        assertThat(vote).isInstanceOf(SupportedModesVote::class.java)
        val supportedModesVote = vote as SupportedModesVote
        assertThat(supportedModesVote.mModeIds.size).isEqualTo(requestedModes.size)
        for (mode in requestedModes) {
            assertThat(supportedModesVote.mModeIds).contains(mode)
        }
    }

    private fun summaryOfSystemVote(displayId: Int = DISPLAY_ID): VoteSummary {
        val summary = createVotesSummary()
        val vote = storage.getVotes(displayId).get(Vote.PRIORITY_SYSTEM_REQUESTED_MODES)
        assertThat(vote).isNotNull()
        vote.updateSummary(summary)
        return summary
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_singleRatePinsTheRate() {
        val systemRequestObserver = SystemRequestObserver(storage)

        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(120f, 120f))

        assertThat(storage.getVotes(DISPLAY_ID).size()).isEqualTo(1)
        val summary = summaryOfSystemVote()
        assertThat(summary.minPhysicalRefreshRate).isEqualTo(120f)
        assertThat(summary.maxPhysicalRefreshRate).isEqualTo(120f)
        assertThat(summary.minRenderFrameRate).isEqualTo(120f)
        assertThat(summary.maxRenderFrameRate).isEqualTo(120f)
        assertThat(summary.disableRefreshRateSwitching).isTrue()
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_rangeKeepsSwitching() {
        val systemRequestObserver = SystemRequestObserver(storage)

        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(60f, 120f))

        val summary = summaryOfSystemVote()
        assertThat(summary.minPhysicalRefreshRate).isEqualTo(60f)
        assertThat(summary.maxPhysicalRefreshRate).isEqualTo(120f)
        assertThat(summary.minRenderFrameRate).isEqualTo(0f)
        assertThat(summary.maxRenderFrameRate).isEqualTo(120f)
        assertThat(summary.disableRefreshRateSwitching).isFalse()
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_pinnedRateConflictsWithLowerPeakVotes() {
        val systemRequestObserver = SystemRequestObserver(storage)
        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(120f, 120f))

        // A user peak of 90 Hz has a lower priority than the system request. The two votes
        // cannot be combined, so the director drops the lower one and keeps the pin.
        val summary = createVotesSummary()
        Vote.forPhysicalRefreshRates(0f, 90f).updateSummary(summary)
        Vote.forRenderFrameRates(0f, 90f).updateSummary(summary)
        val systemVote = storage.getVotes(DISPLAY_ID).get(Vote.PRIORITY_SYSTEM_REQUESTED_MODES)
        systemVote.updateSummary(summary)
        assertThat(summary.minPhysicalRefreshRate).isGreaterThan(summary.maxPhysicalRefreshRate)
        assertThat(summary.minRenderFrameRate).isGreaterThan(summary.maxRenderFrameRate)

        // Without the lower votes, the pin alone is valid.
        val pinned = summaryOfSystemVote()
        assertThat(pinned.minPhysicalRefreshRate).isEqualTo(pinned.maxPhysicalRefreshRate)
        assertThat(pinned.minRenderFrameRate).isEqualTo(pinned.maxRenderFrameRate)
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_voteReplaced() {
        val systemRequestObserver = SystemRequestObserver(storage)

        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(120f, 120f))
        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(60f, 60f))

        val summary = summaryOfSystemVote()
        assertThat(summary.minPhysicalRefreshRate).isEqualTo(60f)
        assertThat(summary.maxPhysicalRefreshRate).isEqualTo(60f)
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_voteRemoved() {
        val systemRequestObserver = SystemRequestObserver(storage)
        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(120f, 120f))

        systemRequestObserver.requestPhysicalRefreshRateSpan(mockToken, DISPLAY_ID, null)

        assertThat(storage.getVotes(DISPLAY_ID).size()).isEqualTo(0)
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_otherDisplayUntouched() {
        val systemRequestObserver = SystemRequestObserver(storage)

        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(120f, 120f))

        assertThat(storage.getVotes(DISPLAY_ID_OTHER).size()).isEqualTo(0)
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_differentTokens_spansNarrowEachOther() {
        val systemRequestObserver = SystemRequestObserver(storage)

        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(60f, 120f))
        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockOtherToken, DISPLAY_ID, floatArrayOf(90f, 144f))

        val summary = summaryOfSystemVote()
        assertThat(summary.minPhysicalRefreshRate).isEqualTo(90f)
        assertThat(summary.maxPhysicalRefreshRate).isEqualTo(120f)

        val deathRecipientCaptor = argumentCaptor<IBinder.DeathRecipient>()
        verify(mockOtherToken).linkToDeath(deathRecipientCaptor.capture(), eq(0))
        deathRecipientCaptor.lastValue.binderDied(mockOtherToken)

        val afterDeath = summaryOfSystemVote()
        assertThat(afterDeath.minPhysicalRefreshRate).isEqualTo(60f)
        assertThat(afterDeath.maxPhysicalRefreshRate).isEqualTo(120f)
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_withSupportedModes_bothApply() {
        val systemRequestObserver = SystemRequestObserver(storage)

        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, intArrayOf(1, 2))
        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(120f, 120f))

        val summary = summaryOfSystemVote()
        assertThat(summary.supportedModeIds).containsExactly(1, 2)
        assertThat(summary.minPhysicalRefreshRate).isEqualTo(120f)
        assertThat(summary.maxPhysicalRefreshRate).isEqualTo(120f)
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_tokenLinkedAndUnlinkedOnce() {
        val systemRequestObserver = SystemRequestObserver(storage)

        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(120f, 120f))
        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(60f, 60f))
        verify(mockToken).linkToDeath(any(), eq(0))
        verify(mockToken, never()).unlinkToDeath(any(), eq(0))

        systemRequestObserver.requestPhysicalRefreshRateSpan(mockToken, DISPLAY_ID, null)

        verify(mockToken).unlinkToDeath(any(), eq(0))
    }

    @Test
    fun testRequestPhysicalRefreshRateSpan_tokenKeptWhileOtherRequestRemains() {
        val systemRequestObserver = SystemRequestObserver(storage)
        systemRequestObserver.requestDisplayModes(mockToken, DISPLAY_ID, intArrayOf(1, 2))
        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(120f, 120f))

        systemRequestObserver.requestPhysicalRefreshRateSpan(mockToken, DISPLAY_ID, null)

        verify(mockToken, never()).unlinkToDeath(any(), eq(0))
        assertThat(summaryOfSystemVote().supportedModeIds).containsExactly(1, 2)
    }

    @Test
    fun testBinderDied_spanVoteRemoved() {
        val systemRequestObserver = SystemRequestObserver(storage)
        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockToken, DISPLAY_ID, floatArrayOf(120f, 120f))
        val deathRecipientCaptor = argumentCaptor<IBinder.DeathRecipient>()
        verify(mockToken).linkToDeath(deathRecipientCaptor.capture(), eq(0))

        deathRecipientCaptor.lastValue.binderDied(mockToken)

        assertThat(storage.getVotes(DISPLAY_ID).size()).isEqualTo(0)
    }

    @Test
    fun testBinderDied_linkFailureRemovesSpanVote() {
        val systemRequestObserver = SystemRequestObserver(storage)
        doThrow(RemoteException()).whenever(mockOtherToken).linkToDeath(any(), eq(0))

        systemRequestObserver.requestPhysicalRefreshRateSpan(
            mockOtherToken, DISPLAY_ID, floatArrayOf(120f, 120f))

        assertThat(storage.getVotes(DISPLAY_ID).size()).isEqualTo(0)
    }

    @Test
    fun testPhysicalRefreshRateSpan_ofModes() {
        val modes = arrayOf(
            Display.Mode(1, 2032, 3048, 120f),
            Display.Mode(2, 2032, 3048, 144f),
            Display.Mode(3, 2032, 3048, 90f),
            Display.Mode(4, 2032, 3048, 60f),
        )

        assertThat(SystemRequestObserver.physicalRefreshRateSpan(modes, intArrayOf(1)))
            .isEqualTo(floatArrayOf(120f, 120f))
        assertThat(SystemRequestObserver.physicalRefreshRateSpan(modes, intArrayOf(4, 1)))
            .isEqualTo(floatArrayOf(60f, 120f))
        assertThat(SystemRequestObserver.physicalRefreshRateSpan(modes, intArrayOf(9, 3)))
            .isEqualTo(floatArrayOf(90f, 90f))
        assertThat(SystemRequestObserver.physicalRefreshRateSpan(modes, intArrayOf(9))).isNull()
        assertThat(SystemRequestObserver.physicalRefreshRateSpan(modes, intArrayOf())).isNull()
        assertThat(SystemRequestObserver.physicalRefreshRateSpan(null, intArrayOf(1))).isNull()
    }
}