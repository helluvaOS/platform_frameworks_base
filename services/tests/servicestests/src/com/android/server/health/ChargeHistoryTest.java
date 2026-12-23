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

import static com.android.server.health.ChargeHistory.CLOCK_TOLERANCE_MS;
import static com.android.server.health.ChargeHistory.LONG_MS;
import static com.android.server.health.ChargeHistory.MAX_CHARGES;
import static com.android.server.health.ChargeHistory.NEAR_MS;
import static com.android.server.health.ChargeHistory.NONE;
import static com.android.server.health.ChargeHistory.RECONNECT_MS;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.time.LocalDateTime;
import java.time.ZoneId;

/** Tests for {@link ChargeHistory}. They need no device. */
@RunWith(JUnit4.class)
public class ChargeHistoryTest {
    private static final long MINUTE = 60_000;
    private static final long HOUR = 60 * MINUTE;
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** Time since boot is wall time minus this value, so the clock is correct in most tests. */
    private static final long BOOT = 1_700_000_000_000L;

    private ChargeHistory mHistory = new ChargeHistory();

    private static long at(int month, int day, int hour, int minute) {
        return LocalDateTime.of(2027, month, day, hour, minute).atZone(BERLIN).toInstant()
                .toEpochMilli();
    }

    private void start(long wallMs) {
        mHistory.start(wallMs, wallMs - BOOT, BERLIN);
    }

    private boolean end(long wallMs) {
        return mHistory.end(wallMs, wallMs - BOOT, BERLIN, true);
    }

    private long target(long wallMs) {
        return mHistory.target(wallMs, wallMs - BOOT, BERLIN);
    }

    /** Connects at 22:00 of the day and disconnects at the given time of the next day. */
    private void night(int month, int day, int hour, int minute) {
        start(at(month, day, 22, 0));
        assertTrue(end(at(month, day + 1, hour, minute)));
    }

    private void threeNights() {
        night(6, 1, 7, 30);
        night(6, 2, 7, 0);
        night(6, 3, 8, 15);
    }

    /** Starts a charge and returns its learned time. */
    private long learnedAt(long wallMs) {
        start(wallMs);
        return target(wallMs);
    }

    @Test
    public void emptyHistoryHasNoTarget() {
        assertEquals(NONE, target(at(6, 1, 22, 0)));
        assertEquals(NONE, learnedAt(at(6, 1, 22, 0)));
    }

    @Test
    public void learnsTheEarliestUnplugTimeAfterThreeNights() {
        night(6, 1, 7, 30);
        night(6, 2, 7, 0);
        assertEquals(NONE, learnedAt(at(6, 3, 22, 0)));
        assertTrue(end(at(6, 4, 8, 15)));
        assertEquals(at(6, 5, 7, 0), learnedAt(at(6, 4, 22, 0)));
        assertTrue(end(at(6, 5, 7, 0)));
        // A start at 23:15 is also near 22:00.
        assertEquals(at(6, 6, 7, 0), learnedAt(at(6, 5, 23, 15)));
    }

    @Test
    public void anotherTimeOfDayDoesNotCount() {
        threeNights();
        final long evening = at(6, 4, 22, 0);
        assertEquals(NONE, learnedAt(evening - NEAR_MS - 1));
        mHistory = copy(mHistory);
        assertEquals(at(6, 5, 7, 0), learnedAt(evening - NEAR_MS));
        mHistory = copy(mHistory);
        assertEquals(at(6, 5, 7, 0), learnedAt(evening + NEAR_MS));
        mHistory = copy(mHistory);
        assertEquals(NONE, learnedAt(evening + NEAR_MS + 1));
    }

    @Test
    public void nearWorksAcrossMidnight() {
        final long day = 24 * HOUR;
        assertTrue(ChargeHistory.isNear(day - 30 * MINUTE, 30 * MINUTE));
        assertTrue(ChargeHistory.isNear(30 * MINUTE, 5 * day - 30 * MINUTE));
        assertFalse(ChargeHistory.isNear(0, 12 * HOUR));
        assertFalse(ChargeHistory.isNear(day - HOUR, HOUR));
    }

    @Test
    public void shortChargeTakesPointsAway() {
        threeNights();
        start(at(6, 4, 22, 0));
        assertTrue(end(at(6, 4, 22, 0) + LONG_MS - 1));
        assertEquals(NONE, learnedAt(at(6, 5, 22, 0)));
        assertTrue(end(at(6, 6, 7, 0)));
        assertEquals(NONE, learnedAt(at(6, 6, 22, 0)));
        assertTrue(end(at(6, 7, 7, 0)));
        assertEquals(at(6, 8, 7, 0), learnedAt(at(6, 7, 22, 0)));
    }

    @Test
    public void oldChargesDoNotCount() {
        threeNights();
        assertEquals(at(6, 16, 7, 0), learnedAt(at(6, 15, 22, 0)));
        mHistory = copy(mHistory);
        assertEquals(NONE, learnedAt(at(6, 15, 22, 1)));
    }

    @Test
    public void targetStaysTheSameDuringTheCharge() {
        threeNights();
        final long target = learnedAt(at(6, 4, 22, 0));
        // 07:30 would be the next usual time, but this charge keeps its time.
        assertEquals(target, target(at(6, 5, 7, 1)));
    }

    @Test
    public void usualTimeOutsideTheWindowIsNotUsed() {
        for (int day = 1; day <= 3; day++) {
            night(6, day, 10, 1);
        }
        assertEquals(NONE, learnedAt(at(6, 4, 22, 0)));
        mHistory = copy(mHistory);
        assertEquals(at(6, 5, 10, 1), learnedAt(at(6, 4, 22, 1)));
    }

    /** The clocks go forward on 2027-03-28 and back on 2027-10-31. */
    @Test
    public void keepsTheLocalTimeWhenTheClocksChange() {
        for (int month : new int[] {3, 10}) {
            final int sunday = month == 3 ? 28 : 31;
            mHistory = new ChargeHistory();
            for (int day = sunday - 4; day < sunday - 1; day++) {
                night(month, day, 7, 0);
            }
            // The night of the change, then the nights after it.
            assertEquals(at(month, sunday, 7, 0), learnedAt(at(month, sunday - 1, 22, 0)));
            assertTrue(end(at(month, sunday, 7, 0)));
            assertEquals(LocalDateTime.of(2027, month, sunday, 7, 0).plusDays(1).atZone(BERLIN)
                    .toInstant().toEpochMilli(), learnedAt(at(month, sunday, 22, 0)));
        }
    }

    @Test
    public void looseConnectorContinuesTheCharge() {
        threeNights();
        final long evening = at(6, 4, 22, 0);
        final long target = learnedAt(evening);
        assertTrue(end(evening + MINUTE));
        assertEquals(4, mHistory.size());
        start(evening + MINUTE + RECONNECT_MS);
        assertEquals(3, mHistory.size());
        assertEquals(target, target(evening + MINUTE + RECONNECT_MS));
        assertTrue(end(at(6, 5, 7, 0)));
        assertEquals(at(6, 6, 7, 0), learnedAt(at(6, 5, 22, 0)));
    }

    @Test
    public void laterConnectionIsANewCharge() {
        threeNights();
        start(at(6, 4, 22, 0));
        assertTrue(end(at(6, 4, 22, 1)));
        start(at(6, 4, 22, 1) + RECONNECT_MS + 1);
        assertEquals(4, mHistory.size());
        assertEquals(NONE, target(at(6, 4, 22, 10)));
    }

    @Test
    public void changedClockEndsTheUseOfTheCharge() {
        threeNights();
        final long evening = at(6, 4, 22, 0);
        final long elapsed = evening - BOOT;
        final long target = learnedAt(evening);
        assertEquals(target, mHistory.target(evening + CLOCK_TOLERANCE_MS, elapsed, BERLIN));
        assertEquals(NONE, mHistory.target(evening - CLOCK_TOLERANCE_MS - 1, elapsed, BERLIN));
        // It stays unused, also when the clock is correct again.
        assertEquals(NONE, target(evening));
        assertFalse(end(at(6, 5, 7, 0)));
        assertEquals(3, mHistory.size());
    }

    @Test
    public void changedTimeZoneEndsTheUseOfTheCharge() {
        threeNights();
        final long evening = at(6, 4, 22, 0);
        learnedAt(evening);
        assertEquals(NONE, mHistory.target(evening, evening - BOOT, ZoneId.of("Asia/Tokyo")));
        assertFalse(end(at(6, 5, 7, 0)));
    }

    @Test
    public void onlyRealChargesAreStored() {
        // No start, for example after a restart of the system with a charger.
        assertFalse(end(at(6, 1, 7, 0)));
        // Another charging mode.
        start(at(6, 1, 22, 0));
        assertFalse(mHistory.end(at(6, 2, 7, 0), at(6, 2, 7, 0) - BOOT, BERLIN, false));
        // A dock.
        start(at(6, 2, 22, 0));
        assertFalse(end(at(6, 5, 7, 0)));
        assertEquals(0, mHistory.size());
    }

    @Test
    public void sizeIsLimited() {
        for (int i = 0; i < 3 * MAX_CHARGES; i++) {
            final long start = at(6, 1, 0, 0) + i * 20 * MINUTE;
            start(start);
            assertTrue(end(start + MINUTE));
        }
        assertEquals(MAX_CHARGES, mHistory.size());
    }

    private static ChargeHistory copy(ChargeHistory history) {
        final ChargeHistory copy = new ChargeHistory();
        copy.load(history.serialize());
        assertEquals(history.serialize(), copy.serialize());
        return copy;
    }

    @Test
    public void damagedTextIsIgnored() {
        threeNights();
        final String good = mHistory.serialize();
        for (String bad : new String[] {"", "\n\n", "x", "1,2", "1,2,3,4", "a,b,1", "1,,1",
                "99999999999999999999,1,1"}) {
            mHistory.load(bad + "\n" + good + bad);
            assertEquals(good, mHistory.serialize());
        }
        mHistory.load("");
        assertEquals(0, mHistory.size());
        // Extreme numbers must not cause an exception.
        mHistory.load(Long.MIN_VALUE + "," + Long.MAX_VALUE + ",1\n0,0,1\n");
        assertEquals(NONE, learnedAt(at(6, 1, 22, 0)));
    }
}
