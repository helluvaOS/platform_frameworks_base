/*
 * Copyright (C) 2026 The helluvaOS Project and Co.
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

package com.android.server.health;

import java.time.Instant;
import java.time.ZoneId;

/**
 * Decides which charging policy the health HAL gets. This class has no Android dependencies, so
 * its tests run on any Java VM. {@link AdaptiveChargingController} connects it to the system.
 *
 * <p>Rules:
 * <ul>
 *   <li>OFF: default policy.
 *   <li>LIMIT: long-life policy at all times.
 *   <li>ADAPTIVE: long-life policy while a charger is connected and the next alarm clock or the
 *       usual unplug time from {@link ChargeHistory} is not more than {@link #WINDOW_MS} away. The
 *       default policy comes back early enough to be full at the earlier of the two. Without such
 *       a time, the battery charges normally.
 *   <li>When a charge got to its target time or to 100% after its hold, a later alarm does not
 *       start another hold before the charger is disconnected.
 *   <li>A request to charge to full now wins over each mode until the charger is disconnected.
 * </ul>
 *
 * <p>Not thread safe. Call all methods on one thread.
 */
final class AdaptiveCharging {
    static final long NONE = -1;
    /** The same value as UserHandle.USER_ALL. */
    static final int ALL_USERS = -1;

    private static final long MINUTE_MS = 60_000;
    /** An alarm that is farther away does not start a hold: the user can need the device first. */
    static final long WINDOW_MS = 12 * 60 * MINUTE_MS;
    /** The level at which the long-life policy of the HAL stops. Used only to measure. */
    static final int HOLD_LEVEL = 80;
    /** Limits for the time from 80% to 100%, against a bad measurement or setting. */
    static final long MIN_TOP_UP_MS = 10 * MINUTE_MS;
    static final long MAX_TOP_UP_MS = 180 * MINUTE_MS;
    private static final long MIN_MARGIN_MS = 15 * MINUTE_MS;
    /**
     * The first retry comes after one minute. Each subsequent delay is two times longer, up to 32
     * minutes. The retries do not end, because a failed release would keep the hold until unplug.
     */
    static final long RETRY_MS = MINUTE_MS;
    static final int MAX_RETRY_SHIFT = 5;

    enum Mode {
        OFF, ADAPTIVE, LIMIT;

        /** The limit wins, because a restore from another device can set both. */
        static Mode of(int adaptiveChargingEnabled, int chargeOptimizationMode) {
            if (chargeOptimizationMode != 0) return LIMIT;
            return adaptiveChargingEnabled != 0 ? ADAPTIVE : OFF;
        }
    }

    enum Policy { DEFAULT, LONG_LIFE, FORCE_FULL_CHARGE }

    enum Reason {
        NOT_READY, UNSUPPORTED, OFF, LIMIT, FULL_ONCE, UNPLUGGED, SHUTDOWN, NO_ALARM,
        ALARM_TOO_FAR, HOLD, TOP_UP, DONE
    }

    interface Host {
        /** Milliseconds since the epoch. The user can change this clock. */
        long wallTimeMs();

        /** Milliseconds since boot, with sleep. */
        long elapsedMs();

        ZoneId zone();

        /** Sends the policy to the HAL. Returns false if the HAL did not accept it. */
        boolean setPolicy(Policy policy);

        /** Replaces the wake alarm. {@link #NONE} cancels it. */
        void setWakeAlarm(long wallTimeMs);

        /** Stores the learned time from 80% to 100%. */
        void saveTopUpMs(long topUpMs);

        /** Stores the text of {@link ChargeHistory#serialize}. */
        void saveHistory(String history);

        /** Removes the request to charge to full. */
        void clearFullOnce();
    }

    private final Host mHost;
    private final ChargeHistory mHistory;

    private Boolean mSupported;
    private boolean mUserStateKnown;
    private Mode mMode = Mode.OFF;
    private boolean mFullOnce;
    private long mAlarmMs = NONE;
    private long mTopUpMs = MAX_TOP_UP_MS;
    private int mLevel = -1;
    private boolean mPlugged;
    private boolean mShutdown;
    /** This charge got to its target time or to 100% after its hold, so it gets no other hold. */
    private boolean mDone;
    /** The target of the last evaluation if the reason was TOP_UP. */
    private long mTopUpTargetMs = NONE;

    private Reason mReason = Reason.NOT_READY;
    private long mWakeMs = NONE;
    /** The policy that the HAL accepted, or null if its state is not known. */
    private Policy mApplied;
    private Policy mFailed;
    private int mFailures;
    private long mRetryElapsedMs;

    private long mTopUpStartElapsedMs = NONE;
    private long mMeasuredTopUpMs = NONE;

    AdaptiveCharging(Host host, ChargeHistory history) {
        mHost = host;
        mHistory = history;
    }

    /** A health HAL registered, at boot or after a restart. Its state is not known. */
    void onHalRegistered(boolean supported) {
        mSupported = supported;
        mApplied = null;
        resetFailures();
        evaluate();
    }

    /**
     * The settings and the next alarm clock of the user in the foreground. Call it also after a
     * change of the clock.
     */
    void onUserState(Mode mode, boolean fullOnce, long topUpMs, long alarmMs) {
        mUserStateKnown = true;
        mMode = mode;
        mFullOnce = fullOnce;
        mTopUpMs = Math.clamp(topUpMs, MIN_TOP_UP_MS, MAX_TOP_UP_MS);
        mAlarmMs = alarmMs;
        evaluate();
    }

    void onBattery(boolean plugged, int level) {
        if (plugged != mPlugged) {
            resetFailures();
            updateHistory(plugged);
        }
        mPlugged = plugged;
        mLevel = level;
        evaluate();
    }

    private void updateHistory(boolean plugged) {
        final long now = mHost.wallTimeMs();
        final long elapsed = mHost.elapsedMs();
        if (!plugged) {
            final boolean record = mMode == Mode.ADAPTIVE && Boolean.TRUE.equals(mSupported);
            if (mHistory.end(now, elapsed, mHost.zone(), record)) {
                mHost.saveHistory(mHistory.serialize());
            }
        } else if (mLevel >= 0) {
            // The first update after the start of the system does not show when the charge started.
            mHistory.start(now, elapsed, mHost.zone());
        }
    }

    void onWakeAlarm() {
        mWakeMs = NONE;
        evaluate();
    }

    /**
     * The system stops, and nothing can end a hold while the device is off. ACTION_SHUTDOWN also
     * comes with the ID of one user when only that user stops. The device then continues.
     */
    void onShutdown(int userId) {
        if (userId != ALL_USERS) {
            return;
        }
        mShutdown = true;
        evaluate();
    }

    private void evaluate() {
        if (mSupported == null || !mUserStateKnown || mLevel < 0) {
            return;
        }
        if (!mSupported) {
            mReason = Reason.UNSUPPORTED;
            updateWakeAlarm(NONE);
            return;
        }
        if (!mPlugged) {
            endSession();
        }

        final long now = mHost.wallTimeMs();
        if (mTopUpTargetMs != NONE && mTopUpTargetMs <= now) {
            mDone = true;
        }
        mTopUpTargetMs = NONE;
        final long targetMs = targetMs(now);
        final long releaseMs = targetMs - leadMs(mTopUpMs);
        final long holdStartMs = targetMs - WINDOW_MS;
        Policy policy = Policy.DEFAULT;
        long wakeMs = NONE;
        if (mFullOnce) {
            mReason = Reason.FULL_ONCE;
            policy = Policy.FORCE_FULL_CHARGE;
        } else if (mMode == Mode.LIMIT) {
            mReason = Reason.LIMIT;
            policy = Policy.LONG_LIFE;
        } else if (mMode == Mode.OFF) {
            mReason = Reason.OFF;
        } else if (mShutdown) {
            mReason = Reason.SHUTDOWN;
        } else if (!mPlugged) {
            mReason = Reason.UNPLUGGED;
        } else if (targetMs <= now) {
            mReason = Reason.NO_ALARM;
        } else if (now >= releaseMs) {
            mReason = Reason.TOP_UP;
            mDone |= mLevel >= 100;
            mTopUpTargetMs = targetMs;
        } else if (now < holdStartMs) {
            mReason = Reason.ALARM_TOO_FAR;
            wakeMs = holdStartMs;
        } else if (mDone) {
            mReason = Reason.DONE;
        } else {
            mReason = Reason.HOLD;
            policy = Policy.LONG_LIFE;
            wakeMs = releaseMs;
        }

        apply(policy);
        measureTopUp();

        if (mFailures > 0) {
            final long retryMs = now + Math.max(0, mRetryElapsedMs - mHost.elapsedMs());
            wakeMs = wakeMs == NONE ? retryMs : Math.min(wakeMs, retryMs);
        }
        updateWakeAlarm(mPlugged ? wakeMs : NONE);
    }

    /** The time at which the battery must be full: the alarm or the usual unplug time. */
    private long targetMs(long now) {
        final long learnedMs = mHistory.target(now, mHost.elapsedMs(), mHost.zone());
        if (learnedMs <= now) {
            return mAlarmMs;
        }
        final boolean alarmInWindow = mAlarmMs > now && mAlarmMs <= now + WINDOW_MS;
        return alarmInWindow ? Math.min(mAlarmMs, learnedMs) : learnedMs;
    }

    /** The time before the target at which a hold ends. */
    static long leadMs(long topUpMs) {
        return topUpMs + Math.max(topUpMs / 4, MIN_MARGIN_MS);
    }

    private void apply(Policy policy) {
        if (policy == mApplied) {
            return;
        }
        if (policy != mFailed) {
            resetFailures();
        } else if (mHost.elapsedMs() < mRetryElapsedMs) {
            return;
        }
        if (mHost.setPolicy(policy)) {
            mApplied = policy;
            resetFailures();
            return;
        }
        mApplied = null;
        mFailed = policy;
        mRetryElapsedMs =
                mHost.elapsedMs() + (RETRY_MS << Math.min(mFailures, MAX_RETRY_SHIFT));
        mFailures++;
    }

    private void resetFailures() {
        mFailed = null;
        mFailures = 0;
    }

    /** Measures from the first moment at 80% without a hold until 100%. */
    private void measureTopUp() {
        final boolean free = mApplied == Policy.DEFAULT || mApplied == Policy.FORCE_FULL_CHARGE;
        if (!mPlugged || !free || mLevel < HOLD_LEVEL) {
            mTopUpStartElapsedMs = NONE;
        } else if (mLevel == HOLD_LEVEL) {
            if (mTopUpStartElapsedMs == NONE) mTopUpStartElapsedMs = mHost.elapsedMs();
        } else if (mLevel >= 100 && mTopUpStartElapsedMs != NONE) {
            mMeasuredTopUpMs = mHost.elapsedMs() - mTopUpStartElapsedMs;
            mTopUpStartElapsedMs = NONE;
        }
    }

    /**
     * A session that already took longer than the known time and is not at 100% shows that the
     * known time is too short. Estimates the full time from the part. Without this, a slow charger
     * never corrects the value, because no session with it gets to 100% before the alarm.
     */
    private void measureIncompleteTopUp() {
        if (mTopUpStartElapsedMs == NONE || mLevel <= HOLD_LEVEL || mLevel >= 100) {
            return;
        }
        final long elapsedMs = mHost.elapsedMs() - mTopUpStartElapsedMs;
        if (elapsedMs > mTopUpMs) {
            mMeasuredTopUpMs = elapsedMs * (100 - HOLD_LEVEL) / (mLevel - HOLD_LEVEL);
        }
    }

    /**
     * Learns only here, because a new value during a session could start the hold again after its
     * end. A longer time counts at once and a shorter time only by a quarter, because a battery
     * that is full too early is better than one that is not full at the alarm.
     */
    private void endSession() {
        mDone = false;
        mTopUpTargetMs = NONE;
        if (mFullOnce) {
            mFullOnce = false;
            mHost.clearFullOnce();
        }
        measureIncompleteTopUp();
        if (mMeasuredTopUpMs != NONE) {
            final long measured = Math.clamp(mMeasuredTopUpMs, MIN_TOP_UP_MS, MAX_TOP_UP_MS);
            mMeasuredTopUpMs = NONE;
            mTopUpMs = measured >= mTopUpMs ? measured : mTopUpMs - (mTopUpMs - measured) / 4;
            mHost.saveTopUpMs(mTopUpMs);
        }
    }

    private void updateWakeAlarm(long wakeMs) {
        if (wakeMs != mWakeMs) {
            mWakeMs = wakeMs;
            mHost.setWakeAlarm(wakeMs);
        }
    }

    @Override
    public String toString() {
        return "mode=" + mMode + " reason=" + mReason + " policy=" + mApplied
                + " failures=" + mFailures + " plugged=" + mPlugged + " level=" + mLevel
                + " fullOnce=" + mFullOnce + " nextAlarm=" + format(mAlarmMs)
                + " usualUnplug=" + format(mHistory.target(
                        mHost.wallTimeMs(), mHost.elapsedMs(), mHost.zone()))
                + " charges=" + mHistory.size()
                + " wakeAlarm=" + format(mWakeMs) + " topUpMinutes=" + mTopUpMs / MINUTE_MS
                + " leadMinutes=" + leadMs(mTopUpMs) / MINUTE_MS
                + " measuredMinutes="
                + (mMeasuredTopUpMs == NONE ? "none" : mMeasuredTopUpMs / MINUTE_MS);
    }

    private static String format(long wallTimeMs) {
        return wallTimeMs == NONE ? "none"
                : Instant.ofEpochMilli(wallTimeMs).atZone(ZoneId.systemDefault())
                        .toLocalDateTime().toString();
    }
}
