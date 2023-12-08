/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.vcn.routeselection;

import static com.android.server.vcn.util.PersistableBundleUtils.PersistableBundleWrapper;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.net.IpSecTransformState;
import android.net.Network;
import android.net.vcn.VcnManager;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.OutcomeReceiver;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.annotations.VisibleForTesting.Visibility;
import com.android.server.vcn.VcnContext;

import java.util.concurrent.TimeUnit;

/**
 * IpSecPacketLossDetector is responsible for continuously monitoring IPsec packet loss
 *
 * <p>When the packet loss rate surpass the threshold, IpSecPacketLossDetector will report it to the
 * caller
 *
 * <p>IpSecPacketLossDetector will start monitoring when the network being monitored is selected AND
 * an inbound IpSecTransform has been applied to this network.
 *
 * <p>This class is flag gated by "network_metric_monitor" and "ipsec_tramsform_state"
 */
public class IpSecPacketLossDetector extends NetworkMetricMonitor {
    private static final String TAG = IpSecPacketLossDetector.class.getSimpleName();

    @VisibleForTesting(visibility = Visibility.PRIVATE)
    static final int PACKET_LOSS_UNAVALAIBLE = -1;

    // A conservative bar to declare validation fail
    private static final int IPSEC_PACKET_LOSS_PERCENT_THRESHOLD_DEFAULT = 10;
    private static final int POLL_IPSEC_STATE_INTERVAL_SECONDS_DEFAULT = 20;

    private final long mPollIpSecStateIntervalMs;
    private final int mPacketLossRatePercentThreshold;

    @NonNull private final Handler mHandler;
    @NonNull private final Object mPollIpSecStateToken;
    @NonNull private final PacketLossCalculator mPacketLossCalculator;

    @Nullable private IpSecTransformState mLastIpSecTransformState;

    @VisibleForTesting
    public IpSecPacketLossDetector(
            @NonNull VcnContext vcnContext,
            @NonNull Network network,
            @Nullable PersistableBundleWrapper carrierConfig,
            @NonNull NetworkMetricMonitorCallback callback,
            @NonNull Dependencies deps) {
        super(vcnContext, network, carrierConfig, callback);

        if (!vcnContext.isFlagIpSecTransformStateEnabled()) {
            logWtf(TAG, "ipsecTransformState flag disabled");
        }

        mHandler = new Handler(getVcnContext().getLooper());
        mPollIpSecStateToken = new Object();
        mPacketLossCalculator = deps.getPacketLossCalculator();

        mPollIpSecStateIntervalMs = getPollIpSecStateIntervalMs(carrierConfig);
        mPacketLossRatePercentThreshold = getPacketLossRatePercentThreshold(carrierConfig);
    }

    public IpSecPacketLossDetector(
            @NonNull VcnContext vcnContext,
            @NonNull Network network,
            @Nullable PersistableBundleWrapper carrierConfig,
            @NonNull NetworkMetricMonitorCallback callback) {
        this(vcnContext, network, carrierConfig, callback, new Dependencies());
    }

    @VisibleForTesting
    public static class Dependencies {
        public PacketLossCalculator getPacketLossCalculator() {
            return new PacketLossCalculator();
        }
    }

    private static long getPollIpSecStateIntervalMs(
            @Nullable PersistableBundleWrapper carrierConfig) {
        final int seconds;
        if (carrierConfig != null) {
            seconds =
                    carrierConfig.getInt(
                            VcnManager.VCN_NETWORK_SELECTION_POLL_IPSEC_STATE_INTERVAL_SECONDS_KEY,
                            POLL_IPSEC_STATE_INTERVAL_SECONDS_DEFAULT);
        } else {
            seconds = POLL_IPSEC_STATE_INTERVAL_SECONDS_DEFAULT;
        }

        return TimeUnit.SECONDS.toMillis(seconds);
    }

    private static int getPacketLossRatePercentThreshold(
            @Nullable PersistableBundleWrapper carrierConfig) {
        if (carrierConfig != null) {
            return carrierConfig.getInt(
                    VcnManager.VCN_NETWORK_SELECTION_IPSEC_PACKET_LOSS_PERCENT_THRESHOLD_KEY,
                    IPSEC_PACKET_LOSS_PERCENT_THRESHOLD_DEFAULT);
        }
        return IPSEC_PACKET_LOSS_PERCENT_THRESHOLD_DEFAULT;
    }

    @Override
    protected String getClassName() {
        return TAG;
    }

    @Override
    protected void startOrStop() {
        if (getTransformInInternal() != null) {
            reset();
            start();

            mHandler.postDelayed(new PollIpSecStateRunnable(), mPollIpSecStateToken, 0L);
        } else {
            stop();
        }
    }

    @Override
    public void stop() {
        super.stop();
        reset();
    }

    private void reset() {
        mHandler.removeCallbacksAndEqualMessages(mPollIpSecStateToken);
        mLastIpSecTransformState = null;
    }

    @VisibleForTesting(visibility = Visibility.PRIVATE)
    @Nullable
    public IpSecTransformState getLastTransformState() {
        return mLastIpSecTransformState;
    }

    private class PollIpSecStateRunnable implements Runnable {
        @Override
        public void run() {
            logV("PollIpSecStateRunnable#run");

            if (!isStarted()) {
                logWtf("Monitor stopped but PollIpSecStateRunnable not removed from Handler");
                return;
            }

            getTransformInInternal()
                    .getIpSecTransformState(
                            new HandlerExecutor(mHandler), new IpSecTransformStateReceiver());

            // Schedule for next poll
            mHandler.postDelayed(
                    new PollIpSecStateRunnable(), mPollIpSecStateToken, mPollIpSecStateIntervalMs);
        }
    }

    private class IpSecTransformStateReceiver
            implements OutcomeReceiver<IpSecTransformState, RuntimeException> {
        @Override
        public void onResult(@NonNull IpSecTransformState state) {
            getVcnContext().ensureRunningOnLooperThread();
            logV("TransformStateReceiver#onResult");

            if (!isStarted()) {
                logV("Monitor is stopped. Ignore the result");
                return;
            }

            onIpSecTransformStateReceived(state);
        }

        @Override
        public void onError(@NonNull RuntimeException error) {
            getVcnContext().ensureRunningOnLooperThread();

            // Nothing we can do here
            logV("TransformStateReceiver#onError " + error.toString());
        }
    }

    private void onIpSecTransformStateReceived(@NonNull IpSecTransformState state) {
        if (mLastIpSecTransformState == null) {
            // This is first time to poll the state
            mLastIpSecTransformState = state;
            return;
        }

        final int packetLossRate =
                mPacketLossCalculator.getPacketLossRatePercentage(
                        mLastIpSecTransformState, state, getLogPrefix());

        if (packetLossRate == PACKET_LOSS_UNAVALAIBLE) {
            return;
        }

        final String logMsg =
                String.format(
                        "packetLossRate: %d %% in the past %d ms",
                        packetLossRate,
                        state.getTimestamp() - mLastIpSecTransformState.getTimestamp());

        mLastIpSecTransformState = state;
        if (packetLossRate < mPacketLossRatePercentThreshold) {
            logV(logMsg);
            onValidationResultReceivedInternal(false /* isFailed */);
        } else {
            logInfo(logMsg);
            onValidationResultReceivedInternal(true /* isFailed */);
        }
    }

    @VisibleForTesting(visibility = Visibility.PRIVATE)
    public static class PacketLossCalculator {
        /** Calculate the packet loss rate between two timestamps */
        public int getPacketLossRatePercentage(
                @NonNull IpSecTransformState oldState,
                @NonNull IpSecTransformState newState,
                String logPrefix) {
            logIpSecTransform("oldState", oldState, logPrefix);
            logIpSecTransform("newState", newState, logPrefix);

            final long replayWindowSize = oldState.getReplayBitmap().length * 8;
            final long oldSeqHi = oldState.getRxHighestSequenceNumber();
            final long oldSeqLow = Math.max(0L, oldSeqHi - replayWindowSize + 1);
            final long newSeqHi = newState.getRxHighestSequenceNumber();
            final long newSeqLow = Math.max(0L, newSeqHi - replayWindowSize + 1);

            if (oldSeqHi == newSeqHi) {
                logV(TAG, logPrefix + "Estimation unsupported: replay window did not proceed");
                return PACKET_LOSS_UNAVALAIBLE;
            }

            // Get the expected packet count by assuming there is no packet loss. In this case, SA
            // should receive all packets whose sequence numbers are smaller than the lower bound of
            // the replay window AND the packets received within the window
            final long newExpectedPktCnt =
                    newSeqLow + getRxPacketInWindow(newState.getReplayBitmap());
            final long oldExpectedPktCnt =
                    oldSeqLow + getRxPacketInWindow(oldState.getReplayBitmap());

            final long expectedPktCntDiff = newExpectedPktCnt - oldExpectedPktCnt;
            final long actualPktCntDiff = newState.getPacketCount() - oldState.getPacketCount();

            logV(
                    TAG,
                    String.format(
                            logPrefix + " expectedPktCntDiff: %d;" + " actualPktCntDiff %d",
                            expectedPktCntDiff,
                            actualPktCntDiff));

            if (expectedPktCntDiff < 0 || expectedPktCntDiff == 0 || actualPktCntDiff < 0) {
                logWtf(TAG, "Impossible data expectedPktCntDiff or" + " actualPktCntDiff");
                return PACKET_LOSS_UNAVALAIBLE;
            }

            return (int) (100 - (actualPktCntDiff * 100) / expectedPktCntDiff);
        }
    }

    private static void logIpSecTransform(
            String transformTag, IpSecTransformState state, String logPrefix) {
        final String stateString =
                String.format(
                        " seqNo: %d | pktCnt: %d | pktCntInWindow: %d ",
                        state.getRxHighestSequenceNumber(),
                        state.getPacketCount(),
                        getRxPacketInWindow(state.getReplayBitmap()));
        logV(TAG, logPrefix + " " + transformTag + stateString);
    }

    /** Get the number of received packets within the replay window */
    private static long getRxPacketInWindow(byte[] replayBitmap) {
        long pktCntInWindow = 0;

        for (byte b : replayBitmap) {
            // Convert the byte to int to perform bit shift correctly
            int bInt = b & 0xff;
            for (int i = 0; i < 8; i++) {
                if ((bInt & 1) == 1) {
                    pktCntInWindow++;
                }
                bInt = bInt >>> 1;
            }
        }

        return pktCntInWindow;
    }
}
