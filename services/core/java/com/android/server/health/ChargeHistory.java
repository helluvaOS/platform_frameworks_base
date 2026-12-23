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
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Learns when the user usually disconnects the charger. {@link AdaptiveCharging} uses this time as
 * the end of a hold. This class has no Android dependencies.
 *
 * <p>Rules:
 * <ul>
 *   <li>Only charges that started near the same time of day count.
 *   <li>A long charge gives one point. A short charge takes {@link #SHORT_PENALTY} points away,
 *       because the user then needed the device soon.
 *   <li>With {@link #MIN_SCORE} points, the learned time is the earliest time of day at which one
 *       of the long charges ended. Thus the battery is full in time for each of them.
 *   <li>The time is learned once, when the charger is connected. A new calculation during the
 *       charge could start a second hold for the next usual time.
 * </ul>
 *
 * <p>The history has local times, because habits follow the clock on the wall and not UTC.
 */
final class ChargeHistory {
    static final long NONE = AdaptiveCharging.NONE;

    private static final long MINUTE_MS = 60_000;
    private static final long DAY_MS = 24 * 60 * MINUTE_MS;
    static final long NEAR_MS = 90 * MINUTE_MS;
    /** A shorter charge is not a night. */
    static final long LONG_MS = 4 * 60 * MINUTE_MS;
    static final long MAX_AGE_MS = 14 * DAY_MS;
    static final int SHORT_PENALTY = 2;
    static final int MIN_SCORE = 3;
    /** A charger that comes back in this time continues the charge, for example a loose plug. */
    static final long RECONNECT_MS = 5 * MINUTE_MS;
    /** A larger change of the clock makes the times of the present charge useless. */
    static final long CLOCK_TOLERANCE_MS = 5 * MINUTE_MS;
    static final int MAX_CHARGES = 100;

    /** Local times in milliseconds: the date and time on the wall, read as if it were UTC. */
    record Charge(long startMs, long endMs, boolean isLong) {}

    private final List<Charge> mCharges = new ArrayList<>();

    // The present charge, or the last one after its end.
    private long mStartWallMs;
    private long mStartElapsedMs = NONE;
    private long mEndElapsedMs = NONE;
    private ZoneId mZone;
    private boolean mClockOk;
    private boolean mSaved;
    private long mTargetMs = NONE;

    /** The charger was connected. */
    void start(long wallMs, long elapsedMs, ZoneId zone) {
        if (mEndElapsedMs != NONE && elapsedMs - mEndElapsedMs <= RECONNECT_MS) {
            if (mSaved) {
                mCharges.remove(mCharges.size() - 1);
                mSaved = false;
            }
            mEndElapsedMs = NONE;
            return;
        }
        mStartWallMs = wallMs;
        mStartElapsedMs = elapsedMs;
        mEndElapsedMs = NONE;
        mZone = zone;
        mClockOk = true;
        mSaved = false;
        mTargetMs = learn(wallMs, zone);
    }

    /** The charger was disconnected. Returns true if the history has a new charge to store. */
    boolean end(long wallMs, long elapsedMs, ZoneId zone, boolean record) {
        if (mStartElapsedMs == NONE || mEndElapsedMs != NONE) {
            return false;
        }
        checkClock(wallMs, elapsedMs, zone);
        mEndElapsedMs = elapsedMs;
        final long durationMs = elapsedMs - mStartElapsedMs;
        // A device that stays on its dock for days shows no habit.
        if (!record || !mClockOk || durationMs > DAY_MS) {
            return false;
        }
        final long endMs = toLocal(wallMs, zone);
        mCharges.removeIf(charge -> !isRecent(charge, endMs));
        if (mCharges.size() >= MAX_CHARGES) {
            mCharges.remove(0);
        }
        mCharges.add(new Charge(toLocal(mStartWallMs, zone), endMs, durationMs >= LONG_MS));
        mSaved = true;
        return true;
    }

    /** The usual end of the present charge in milliseconds since the epoch, or {@link #NONE}. */
    long target(long wallMs, long elapsedMs, ZoneId zone) {
        if (mStartElapsedMs == NONE) {
            return NONE;
        }
        checkClock(wallMs, elapsedMs, zone);
        return mClockOk ? mTargetMs : NONE;
    }

    private void checkClock(long wallMs, long elapsedMs, ZoneId zone) {
        final long changeMs = (wallMs - mStartWallMs) - (elapsedMs - mStartElapsedMs);
        if (Math.abs(changeMs) > CLOCK_TOLERANCE_MS || !zone.equals(mZone)) {
            mClockOk = false;
        }
    }

    private long learn(long wallMs, ZoneId zone) {
        final long nowMs = toLocal(wallMs, zone);
        int score = 0;
        long aheadMs = DAY_MS;
        for (Charge charge : mCharges) {
            if (!isRecent(charge, nowMs) || !isNear(charge.startMs, nowMs)) {
                continue;
            }
            if (charge.isLong) {
                score++;
                aheadMs = Math.min(aheadMs, Math.floorMod(charge.endMs - nowMs, DAY_MS));
            } else {
                score -= SHORT_PENALTY;
            }
        }
        if (score < MIN_SCORE) {
            return NONE;
        }
        final long targetMs = toInstant(nowMs + aheadMs, zone);
        return targetMs <= wallMs + AdaptiveCharging.WINDOW_MS ? targetMs : NONE;
    }

    private static boolean isRecent(Charge charge, long nowMs) {
        return charge.startMs <= nowMs && nowMs - charge.startMs <= MAX_AGE_MS;
    }

    /** Compares the times of day, also across midnight. */
    static boolean isNear(long aMs, long bMs) {
        return Math.min(Math.floorMod(aMs - bMs, DAY_MS), Math.floorMod(bMs - aMs, DAY_MS))
                <= NEAR_MS;
    }

    private static long toLocal(long wallMs, ZoneId zone) {
        return wallMs
                + zone.getRules().getOffset(Instant.ofEpochMilli(wallMs)).getTotalSeconds() * 1000L;
    }

    /**
     * Uses the offset of the zone at the result. The offset of the present moment would be wrong by
     * one hour in a night in which daylight saving time starts or ends.
     */
    private static long toInstant(long localMs, ZoneId zone) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(localMs), ZoneOffset.UTC)
                .atZone(zone).toInstant().toEpochMilli();
    }

    int size() {
        return mCharges.size();
    }

    /** One line for each charge. */
    String serialize() {
        final StringBuilder text = new StringBuilder();
        for (Charge charge : mCharges) {
            text.append(charge.startMs).append(',').append(charge.endMs).append(',')
                    .append(charge.isLong ? 1 : 0).append('\n');
        }
        return text.toString();
    }

    /** Replaces the history. Ignores each line that is not correct. */
    void load(String text) {
        mCharges.clear();
        mSaved = false;
        for (String line : text.split("\n")) {
            final String[] fields = line.split(",");
            if (fields.length != 3 || mCharges.size() >= MAX_CHARGES) {
                continue;
            }
            try {
                mCharges.add(new Charge(Long.parseLong(fields[0]), Long.parseLong(fields[1]),
                        fields[2].equals("1")));
            } catch (NumberFormatException e) {
                // A damaged line is only one charge less.
            }
        }
    }
}
