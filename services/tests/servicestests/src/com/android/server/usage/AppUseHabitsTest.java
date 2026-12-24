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

import static com.google.common.truth.Truth.assertThat;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class AppUseHabitsTest {
    private static final long DAY = 24;
    private static final long WEEK = 7 * DAY;
    private static final long START = 490_000;

    private final AppUseHabits mHabits = new AppUseHabits();

    @Test
    public void useOnThreeDays_isExpectedFromTwoHoursBefore() {
        for (int day = 0; day < 3; day++) {
            mHabits.add(START + day * DAY);
        }
        final long next = START + 3 * DAY;
        assertThat(mHabits.isUseExpected(next - 3)).isFalse();
        assertThat(mHabits.isUseExpected(next - 2)).isTrue();
        assertThat(mHabits.isUseExpected(next)).isTrue();
        assertThat(mHabits.isUseExpected(next + 1)).isFalse();
    }

    @Test
    public void useOnTwoDays_isNotExpected() {
        mHabits.add(START);
        mHabits.add(START + DAY);
        assertThat(mHabits.isUseExpected(START + 2 * DAY)).isFalse();
    }

    @Test
    public void useInTwoWeeks_isExpected() {
        mHabits.add(START);
        assertThat(mHabits.isUseExpected(START + WEEK)).isFalse();
        mHabits.add(START + WEEK);
        assertThat(mHabits.isUseExpected(START + 2 * WEEK)).isTrue();
    }

    @Test
    public void noUseForTwoWeeks_isNotExpected() {
        for (int day = 0; day < 14; day++) {
            mHabits.add(START + day * DAY);
        }
        final long last = START + 13 * DAY;
        for (long hour = last + 2 * WEEK + 1; hour < last + 5 * WEEK; hour++) {
            assertThat(mHabits.isUseExpected(hour)).isFalse();
        }
    }

    @Test
    public void wrongClock_isForgotten() {
        mHabits.add(START + 100 * WEEK);
        for (int day = 0; day < 3; day++) {
            mHabits.add(START + day * DAY);
        }
        assertThat(mHabits.isUseExpected(START + 3 * DAY)).isTrue();
    }

    @Test
    public void parse_restoresHours() {
        for (int day = 0; day < 3; day++) {
            mHabits.add(START + day * DAY);
        }
        final AppUseHabits copy = AppUseHabits.parse(mHabits.toString());
        assertThat(copy.toString()).isEqualTo(mHabits.toString());
        assertThat(copy.isUseExpected(START + 3 * DAY)).isTrue();
    }

    @Test
    public void parse_invalidText_returnsNull() {
        for (String text : new String[] {null, "", ",", "x", "1,", "1,xyz", "1,0,0,0,0,0,0,1"}) {
            assertThat(AppUseHabits.parse(text)).isNull();
        }
    }
}
