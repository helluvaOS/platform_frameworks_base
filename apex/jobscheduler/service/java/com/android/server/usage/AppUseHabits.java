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

package com.android.server.usage;

import java.util.BitSet;

/**
 * The hours of the last two weeks in which the user opened an app. An hour is the number of full
 * hours since the epoch on the local clock, so the same time of the next day is 24 hours later.
 */
final class AppUseHabits {
    /** The number of hours to keep: two weeks, and some more so that the size is even. */
    private static final int SIZE = 16 * 24;
    private static final int HOURS_PER_DAY = 24;
    private static final int HOURS_PER_WEEK = 7 * HOURS_PER_DAY;
    /** An app is usual in an hour if the user opened it then on so many of the last 7 days. */
    private static final int MIN_DAYS = 3;
    /** This hour and the next two. */
    private static final int LOOK_AHEAD_HOURS = 3;

    /** The bit {@code hour % SIZE} is set if the user opened the app in that hour. */
    private final BitSet mHours = new BitSet(SIZE);
    /** The last hour that {@link #mHours} covers. */
    private long mLastHour;

    void add(long hour) {
        if (hour <= mLastHour - SIZE) {
            // The clock was wrong before.
            mHours.clear();
            mLastHour = hour;
        }
        if (hour - mLastHour >= SIZE) {
            mHours.clear();
        } else {
            for (long h = mLastHour + 1; h <= hour; h++) {
                mHours.clear(index(h));
            }
        }
        mLastHour = Math.max(mLastHour, hour);
        mHours.set(index(hour));
    }

    /** Returns true if the user usually opens the app in this hour or in one of the next two. */
    boolean isUseExpected(long hour) {
        for (int i = 0; i < LOOK_AHEAD_HOURS; i++) {
            if (isUsual(hour + i)) {
                return true;
            }
        }
        return false;
    }

    private boolean isUsual(long hour) {
        int days = 0;
        for (int day = 1; day <= 7; day++) {
            if (wasUsed(hour - day * HOURS_PER_DAY)) {
                days++;
            }
        }
        return days >= MIN_DAYS
                || (wasUsed(hour - HOURS_PER_WEEK) && wasUsed(hour - 2 * HOURS_PER_WEEK));
    }

    private boolean wasUsed(long hour) {
        return hour <= mLastHour && hour > mLastHour - SIZE && mHours.get(index(hour));
    }

    private static int index(long hour) {
        return (int) Math.floorMod(hour, (long) SIZE);
    }

    /** Returns the text for {@link #parse}. */
    @Override
    public String toString() {
        final StringBuilder sb = new StringBuilder().append(mLastHour);
        for (long word : mHours.toLongArray()) {
            sb.append(',').append(Long.toHexString(word));
        }
        return sb.toString();
    }

    /** Returns null if the text is missing or not valid. */
    static AppUseHabits parse(String text) {
        if (text == null) {
            return null;
        }
        final String[] parts = text.split(",", -1);
        final long[] words = new long[parts.length - 1];
        final AppUseHabits habits = new AppUseHabits();
        try {
            habits.mLastHour = Long.parseLong(parts[0]);
            for (int i = 0; i < words.length; i++) {
                words[i] = Long.parseUnsignedLong(parts[i + 1], 16);
            }
        } catch (NumberFormatException e) {
            return null;
        }
        habits.mHours.or(BitSet.valueOf(words));
        return habits.mHours.length() <= SIZE ? habits : null;
    }
}
