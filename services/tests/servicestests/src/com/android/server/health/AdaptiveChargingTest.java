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

import static com.android.server.health.AdaptiveCharging.ALL_USERS;
import static com.android.server.health.AdaptiveCharging.MAX_RETRY_SHIFT;
import static com.android.server.health.AdaptiveCharging.MAX_TOP_UP_MS;
import static com.android.server.health.AdaptiveCharging.NONE;
import static com.android.server.health.AdaptiveCharging.RETRY_MS;
import static com.android.server.health.AdaptiveCharging.WINDOW_MS;
import static com.android.server.health.AdaptiveCharging.leadMs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.android.server.health.AdaptiveCharging.Mode;
import com.android.server.health.AdaptiveCharging.Policy;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/** Tests for {@link AdaptiveCharging}. They need no device. */
@RunWith(JUnit4.class)
public class AdaptiveChargingTest {
    private static final long MINUTE = 60_000;
    private static final long HOUR = 60 * MINUTE;
    private static final long TOP_UP = 60 * MINUTE;
    /** 22:00 on some day. The alarm is at 07:00. */
    private static final long EVENING = 1_800_000_000_000L;
    private static final long ALARM = EVENING + 9 * HOUR;
    private static final long RELEASE = ALARM - leadMs(TOP_UP);

    private final FakeHost mHost = new FakeHost();
    private final ChargeHistory mHistory = new ChargeHistory();
    private AdaptiveCharging mCharging = new AdaptiveCharging(mHost, mHistory);

    private static final class FakeHost implements AdaptiveCharging.Host {
        long mWall = EVENING;
        long mElapsed = 5 * HOUR;
        long mWake = NONE;
        long mTopUp = TOP_UP;
        boolean mFullOnce;
        String mSaved;
        boolean mAccept = true;
        final List<Policy> mCalls = new ArrayList<>();
        int mAttempts;

        @Override
        public long wallTimeMs() {
            return mWall;
        }

        @Override
        public long elapsedMs() {
            return mElapsed;
        }

        @Override
        public boolean setPolicy(Policy policy) {
            mAttempts++;
            if (mAccept) mCalls.add(policy);
            return mAccept;
        }

        @Override
        public void setWakeAlarm(long wallTimeMs) {
            mWake = wallTimeMs;
        }

        @Override
        public void saveTopUpMs(long topUpMs) {
            mTopUp = topUpMs;
        }

        @Override
        public ZoneId zone() {
            return ZoneOffset.UTC;
        }

        @Override
        public void saveHistory(String history) {
            mSaved = history;
        }

        @Override
        public void clearFullOnce() {
            mFullOnce = false;
        }

        void advance(long ms) {
            mWall += ms;
            mElapsed += ms;
        }

        /** Moves the time to the wake alarm and removes it, because an alarm fires once. */
        void reachWakeAlarm() {
            assertTrue("no wake alarm", mWake != NONE);
            advance(mWake - mWall);
            mWake = NONE;
        }

        Policy policy() {
            return mCalls.isEmpty() ? null : mCalls.get(mCalls.size() - 1);
        }
    }

    private void user(Mode mode, long alarmMs) {
        mCharging.onUserState(mode, mHost.mFullOnce, mHost.mTopUp, alarmMs);
    }

    private void start(Mode mode, long alarmMs, boolean plugged, int level) {
        user(mode, alarmMs);
        mCharging.onBattery(plugged, level);
        mCharging.onHalRegistered(true);
    }

    private void fireWakeAlarm() {
        mHost.reachWakeAlarm();
        mCharging.onWakeAlarm();
    }

    @Test
    public void modeOfSettings() {
        assertEquals(Mode.OFF, Mode.of(0, 0));
        assertEquals(Mode.ADAPTIVE, Mode.of(1, 0));
        assertEquals(Mode.LIMIT, Mode.of(0, 1));
        assertEquals(Mode.LIMIT, Mode.of(1, 1));
    }

    @Test
    public void nothingIsSentBeforeAllInputsAreKnown() {
        mCharging.onBattery(true, 50);
        mCharging.onHalRegistered(true);
        assertEquals(0, mHost.mAttempts);
        user(Mode.LIMIT, NONE);
        assertEquals(List.of(Policy.LONG_LIFE), mHost.mCalls);
    }

    @Test
    public void offUsesTheDefaultPolicy() {
        start(Mode.OFF, ALARM, true, 50);
        assertEquals(List.of(Policy.DEFAULT), mHost.mCalls);
        assertEquals(NONE, mHost.mWake);
    }

    @Test
    public void limitHoldsAtAllTimesWithoutWakeAlarm() {
        start(Mode.LIMIT, ALARM, false, 50);
        mCharging.onBattery(true, 50);
        mCharging.onBattery(true, 80);
        mCharging.onBattery(false, 80);
        assertEquals(List.of(Policy.LONG_LIFE), mHost.mCalls);
        assertEquals(NONE, mHost.mWake);
    }

    @Test
    public void adaptiveHoldsThenReleasesBeforeTheAlarm() {
        start(Mode.ADAPTIVE, ALARM, true, 40);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        assertEquals(RELEASE, mHost.mWake);
        fireWakeAlarm();
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
        assertTrue(ALARM - mHost.mWall >= TOP_UP + 15 * MINUTE);
    }

    @Test
    public void adaptiveChargesNormallyWithoutAlarm() {
        start(Mode.ADAPTIVE, NONE, true, 40);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
    }

    @Test
    public void alarmInThePastIsNoAlarm() {
        start(Mode.ADAPTIVE, EVENING - 1, true, 40);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
    }

    @Test
    public void alarmTooCloseChargesNormally() {
        start(Mode.ADAPTIVE, EVENING + leadMs(TOP_UP), true, 40);
        assertEquals(Policy.DEFAULT, mHost.policy());
    }

    @Test
    public void farAlarmStartsTheHoldLater() {
        final long alarm = EVENING + WINDOW_MS + 2 * HOUR;
        start(Mode.ADAPTIVE, alarm, true, 40);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(EVENING + 2 * HOUR, mHost.mWake);
        fireWakeAlarm();
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        assertEquals(alarm - leadMs(TOP_UP), mHost.mWake);
    }

    @Test
    public void noWakeAlarmWithoutCharger() {
        start(Mode.ADAPTIVE, ALARM, false, 40);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
        mCharging.onBattery(true, 40);
        assertEquals(RELEASE, mHost.mWake);
        mCharging.onBattery(false, 41);
        assertEquals(NONE, mHost.mWake);
        assertEquals(Policy.DEFAULT, mHost.policy());
    }

    @Test
    public void cancelledAlarmEndsTheHold() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        user(Mode.ADAPTIVE, NONE);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
    }

    @Test
    public void movedAlarmMovesTheRelease() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        user(Mode.ADAPTIVE, ALARM - HOUR);
        assertEquals(RELEASE - HOUR, mHost.mWake);
        assertEquals(List.of(Policy.LONG_LIFE), mHost.mCalls);
    }

    /** The first alarm rings and the second one follows, while the charger stays connected. */
    @Test
    public void secondAlarmDoesNotHoldAFullBattery() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        fireWakeAlarm();
        mHost.advance(TOP_UP);
        mCharging.onBattery(true, 100);
        mHost.advance(ALARM - mHost.mWall);
        user(Mode.ADAPTIVE, ALARM + 5 * HOUR);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);

        // The next charge can get a hold again.
        mCharging.onBattery(false, 90);
        mCharging.onBattery(true, 80);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        assertEquals(RELEASE + 5 * HOUR, mHost.mWake);
    }

    /** The user expects a full battery from the first target on, also with a weak charger. */
    @Test
    public void secondTargetDoesNotHoldABatteryThatIsNotFull() {
        usualNights();
        final long unplug = mHost.mWall + 9 * HOUR;
        mCharging.onBattery(true, 40);
        user(Mode.ADAPTIVE, unplug + 5 * HOUR);
        fireWakeAlarm();
        assertEquals(Policy.DEFAULT, mHost.policy());
        mHost.advance(unplug - mHost.mWall);
        mCharging.onBattery(true, 95);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
    }

    /** Before the target, a later alarm is a new plan and can start the hold again. */
    @Test
    public void alarmMovedDuringTheTopUpHoldsAgain() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        fireWakeAlarm();
        mCharging.onBattery(true, 85);
        user(Mode.ADAPTIVE, ALARM + 5 * HOUR);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        // The first target has no effect now.
        mHost.advance(ALARM - mHost.mWall);
        mCharging.onBattery(true, 84);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        assertEquals(RELEASE + 5 * HOUR, mHost.mWake);
    }

    @Test
    public void settingsChangeAppliesAtOnce() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        user(Mode.OFF, ALARM);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
        user(Mode.LIMIT, ALARM);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        assertEquals(NONE, mHost.mWake);
    }

    @Test
    public void userSwitchAppliesModeAndAlarmTogether() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        // The new user has no alarm but a limit: the policy must not change in between.
        user(Mode.LIMIT, NONE);
        assertEquals(List.of(Policy.LONG_LIFE), mHost.mCalls);
        assertEquals(NONE, mHost.mWake);
        user(Mode.ADAPTIVE, NONE);
        assertEquals(Policy.DEFAULT, mHost.policy());
    }

    @Test
    public void clockChangeMovesTheDecision() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        mHost.mWall = ALARM - 10 * MINUTE;
        user(Mode.ADAPTIVE, ALARM);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
        mHost.mWall = EVENING;
        user(Mode.ADAPTIVE, ALARM);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        assertEquals(RELEASE, mHost.mWake);
    }

    @Test
    public void rebootWhileChargingRestoresTheHold() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        mCharging.onShutdown(ALL_USERS);
        assertEquals(Policy.DEFAULT, mHost.policy());

        mHost.advance(2 * MINUTE);
        mCharging = new AdaptiveCharging(mHost, mHistory);
        start(Mode.ADAPTIVE, NONE, true, 80);
        assertEquals(Policy.DEFAULT, mHost.policy());
        // The clock app sets its alarm again after the boot.
        user(Mode.ADAPTIVE, ALARM);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        assertEquals(RELEASE, mHost.mWake);
    }

    @Test
    public void rebootAfterTheReleaseTimeSendsTheDefault() {
        mHost.advance(RELEASE + MINUTE - EVENING);
        start(Mode.ADAPTIVE, ALARM, true, 80);
        assertEquals(List.of(Policy.DEFAULT), mHost.mCalls);
    }

    @Test
    public void shutdownKeepsTheLimit() {
        start(Mode.LIMIT, NONE, true, 80);
        mCharging.onShutdown(ALL_USERS);
        assertEquals(List.of(Policy.LONG_LIFE), mHost.mCalls);
    }

    /** The system also sends ACTION_SHUTDOWN when a guest or a profile stops. */
    @Test
    public void stopOfOneUserIsNoShutdown() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        mCharging.onShutdown(10);
        assertEquals(List.of(Policy.LONG_LIFE), mHost.mCalls);
        assertEquals(RELEASE, mHost.mWake);
    }

    @Test
    public void halWithoutSupportGetsNoCall() {
        user(Mode.ADAPTIVE, ALARM);
        mCharging.onBattery(true, 80);
        mCharging.onHalRegistered(false);
        user(Mode.LIMIT, ALARM);
        mCharging.onBattery(true, 81);
        assertEquals(0, mHost.mAttempts);
        assertEquals(NONE, mHost.mWake);
    }

    @Test
    public void halRestartSendsThePolicyAgain() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        mCharging.onHalRegistered(true);
        assertEquals(List.of(Policy.LONG_LIFE, Policy.LONG_LIFE), mHost.mCalls);
        assertEquals(RELEASE, mHost.mWake);
    }

    @Test
    public void failedReleaseIsRepeatedWithAWakeAlarm() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        mHost.mAccept = false;
        fireWakeAlarm();
        assertEquals(mHost.mWall + RETRY_MS, mHost.mWake);
        mHost.mAccept = true;
        fireWakeAlarm();
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
    }

    /** No battery update comes during a hold, so only the wake alarm can end a failed release. */
    @Test
    public void retriesContinueWithALimitedDelay() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        mHost.mAccept = false;
        fireWakeAlarm();
        assertEquals(2, mHost.mAttempts);
        // A battery update does not cause an earlier retry.
        mCharging.onBattery(true, 81);
        assertEquals(2, mHost.mAttempts);
        for (int i = 1; i <= 40; i++) {
            assertEquals(RETRY_MS << Math.min(i - 1, MAX_RETRY_SHIFT), mHost.mWake - mHost.mWall);
            fireWakeAlarm();
            assertEquals(2 + i, mHost.mAttempts);
        }
        mHost.mAccept = true;
        fireWakeAlarm();
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
    }

    @Test
    public void failureWithoutChargerSetsNoWakeAlarm() {
        mHost.mAccept = false;
        start(Mode.LIMIT, NONE, false, 50);
        assertEquals(NONE, mHost.mWake);
        mHost.mAccept = true;
        mCharging.onBattery(true, 50);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
    }

    @Test
    public void fullOnceWinsUntilUnplug() {
        for (Mode mode : List.of(Mode.LIMIT, Mode.ADAPTIVE)) {
            mCharging = new AdaptiveCharging(mHost, mHistory);
            start(mode, ALARM, true, 80);
            assertEquals(Policy.LONG_LIFE, mHost.policy());
            mHost.mFullOnce = true;
            user(mode, ALARM);
            assertEquals(Policy.FORCE_FULL_CHARGE, mHost.policy());
            assertEquals(NONE, mHost.mWake);
            mCharging.onBattery(true, 100);
            assertEquals(Policy.FORCE_FULL_CHARGE, mHost.policy());
            mCharging.onBattery(false, 100);
            assertFalse(mHost.mFullOnce);
            mCharging.onBattery(true, 99);
            assertEquals(Policy.LONG_LIFE, mHost.policy());
        }
    }

    /** Charges from 80% to 100% in the given time without a hold, then disconnects. */
    private void session(long durationMs) {
        mCharging.onBattery(true, 79);
        mCharging.onBattery(true, 80);
        mHost.advance(durationMs / 2);
        mCharging.onBattery(true, 90);
        mHost.advance(durationMs - durationMs / 2);
        mCharging.onBattery(true, 100);
        mCharging.onBattery(false, 100);
    }

    @Test
    public void learnsALongerTimeAtOnceAndAShorterTimeSlowly() {
        start(Mode.OFF, NONE, false, 50);
        session(100 * MINUTE);
        assertEquals(100 * MINUTE, mHost.mTopUp);
        session(60 * MINUTE);
        assertEquals(90 * MINUTE, mHost.mTopUp);
        session(24 * HOUR);
        assertEquals(MAX_TOP_UP_MS, mHost.mTopUp);
    }

    @Test
    public void measuresFromTheEndOfTheHold() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        fireWakeAlarm();
        mHost.advance(70 * MINUTE);
        mCharging.onBattery(true, 100);
        // The value must not change before the charger is disconnected.
        assertEquals(TOP_UP, mHost.mTopUp);
        mCharging.onBattery(false, 100);
        assertEquals(70 * MINUTE, mHost.mTopUp);
    }

    @Test
    public void incompleteSessionTeachesNothing() {
        start(Mode.OFF, NONE, true, 85);
        mHost.advance(HOUR);
        mCharging.onBattery(true, 100);
        mCharging.onBattery(false, 100);
        mCharging.onBattery(true, 80);
        mHost.advance(HOUR);
        mCharging.onBattery(true, 95);
        mCharging.onBattery(false, 95);
        assertEquals(TOP_UP, mHost.mTopUp);
    }

    /** Without this, a slow charger never fills the battery before the alarm on any night. */
    @Test
    public void sessionThatIsTooShortRaisesTheTime() {
        start(Mode.ADAPTIVE, ALARM, true, 80);
        fireWakeAlarm();
        mHost.advance(leadMs(TOP_UP));
        mCharging.onBattery(true, 95);
        mCharging.onBattery(false, 95);
        // 75 minutes for 15%.
        assertEquals(100 * MINUTE, mHost.mTopUp);
    }

    @Test
    public void slowChargerIsLearnedInSomeNights() {
        final long needed = 170 * MINUTE;
        int nights = 0;
        while (leadMs(mHost.mTopUp) < needed) {
            mHost.mWall = EVENING;
            mCharging = new AdaptiveCharging(mHost, mHistory);
            start(Mode.ADAPTIVE, ALARM, true, 80);
            fireWakeAlarm();
            final long lead = leadMs(mHost.mTopUp);
            mHost.advance(lead);
            mCharging.onBattery(true, (int) (80 + 20 * lead / needed));
            mCharging.onBattery(false, (int) (80 + 20 * lead / needed));
            assertTrue(++nights <= 4);
        }
    }

    /** Each night with an alarm in the window must be free of a hold for the full lead time. */
    @Test
    public void eachAlarmGetsItsLeadTime() {
        for (long ahead = MINUTE; ahead < 30 * HOUR; ahead += 7 * MINUTE) {
            final FakeHost host = new FakeHost();
            final AdaptiveCharging charging = new AdaptiveCharging(host, new ChargeHistory());
            final long alarm = EVENING + ahead;
            charging.onUserState(Mode.ADAPTIVE, false, TOP_UP, alarm);
            charging.onBattery(true, 30);
            charging.onHalRegistered(true);
            int wakeUps = 0;
            while (host.mWake != NONE) {
                assertTrue(host.mWake > host.mWall);
                host.reachWakeAlarm();
                charging.onWakeAlarm();
                wakeUps++;
            }
            assertEquals(Policy.DEFAULT, host.policy());
            assertTrue(wakeUps <= 2);
            assertTrue(host.mWall == EVENING || host.mWall == alarm - leadMs(TOP_UP));
        }
    }

    /** Three nights of nine hours without an alarm. Ends in the evening, without a charger. */
    private void usualNights() {
        start(Mode.ADAPTIVE, NONE, false, 40);
        for (int i = 0; i < 3; i++) {
            mCharging.onBattery(true, 40);
            assertEquals(Policy.DEFAULT, mHost.policy());
            mHost.advance(9 * HOUR);
            mCharging.onBattery(false, 100);
            mHost.advance(15 * HOUR);
        }
    }

    @Test
    public void usualUnplugTimeEndsTheHoldWithoutAnAlarm() {
        usualNights();
        final long unplug = mHost.mWall + 9 * HOUR;
        mCharging.onBattery(true, 40);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        assertEquals(unplug - leadMs(TOP_UP), mHost.mWake);
        fireWakeAlarm();
        assertEquals(Policy.DEFAULT, mHost.policy());
        mHost.advance(TOP_UP);
        mCharging.onBattery(true, 100);
        // The user sleeps longer: no second hold.
        mHost.advance(6 * HOUR);
        mCharging.onBattery(true, 99);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
    }

    @Test
    public void theEarlierOfAlarmAndUsualTimeWins() {
        usualNights();
        final long unplug = mHost.mWall + 9 * HOUR;
        mCharging.onBattery(true, 40);
        user(Mode.ADAPTIVE, unplug + 2 * HOUR);
        assertEquals(unplug - leadMs(TOP_UP), mHost.mWake);
        user(Mode.ADAPTIVE, unplug - 2 * HOUR);
        assertEquals(unplug - 2 * HOUR - leadMs(TOP_UP), mHost.mWake);
        // An alarm of the next evening is not for this night.
        user(Mode.ADAPTIVE, unplug + 12 * HOUR);
        assertEquals(unplug - leadMs(TOP_UP), mHost.mWake);
    }

    @Test
    public void historyIsOnlyForAdaptiveCharging() {
        start(Mode.OFF, NONE, false, 40);
        mCharging.onBattery(true, 40);
        mHost.advance(9 * HOUR);
        mCharging.onBattery(false, 100);
        assertEquals(null, mHost.mSaved);
        user(Mode.ADAPTIVE, NONE);
        mHost.advance(HOUR);
        mCharging.onBattery(true, 40);
        mHost.advance(9 * HOUR);
        mCharging.onBattery(false, 100);
        assertEquals(mHistory.serialize(), mHost.mSaved);
        assertEquals(1, mHistory.size());
    }

    /** The start of the charge is not known then, so the battery charges normally. */
    @Test
    public void restartDuringTheNightChargesNormally() {
        usualNights();
        mCharging.onBattery(true, 40);
        assertEquals(Policy.LONG_LIFE, mHost.policy());
        final ChargeHistory loaded = new ChargeHistory();
        loaded.load(mHost.mSaved);
        mCharging = new AdaptiveCharging(mHost, loaded);
        start(Mode.ADAPTIVE, NONE, true, 60);
        assertEquals(Policy.DEFAULT, mHost.policy());
        mCharging.onBattery(false, 90);
        assertEquals(3, loaded.size());
    }

    @Test
    public void changedClockEndsTheHoldForTheUsualTime() {
        usualNights();
        mCharging.onBattery(true, 40);
        mHost.mWall -= 3 * HOUR;
        user(Mode.ADAPTIVE, NONE);
        assertEquals(Policy.DEFAULT, mHost.policy());
        assertEquals(NONE, mHost.mWake);
    }
}
