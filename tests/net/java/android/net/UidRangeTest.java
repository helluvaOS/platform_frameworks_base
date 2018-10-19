/*
 * Copyright (C) 2016 The Android Open Source Project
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

package android.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import android.support.test.runner.AndroidJUnit4;
import android.support.test.filters.SmallTest;

import org.junit.runner.RunWith;
import org.junit.Test;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class UidRangeTest {

  /*
   * UidRange won't be passed to Netd, it is handled by stable aidl now.
   */

    @Test
    public void testToParcelCorrected() {
        UidRange test = new UidRange(30, 47);
        assertEquals(test.start, test.toParcel().mStart);
        assertEquals(test.stop, test.toParcel().mStop);
    }

    @Test
    public void testToParcelArrayCorrected() {
        UidRange[] ranges = new UidRange[] {
                new UidRange(1, 50),
                new UidRange(3, 47),
                new UidRange(6, 999),
            };
        UidRangeParcel[] parcelRanges = UidRange.toParcelArray(ranges);
        assertEquals(ranges.length, parcelRanges.length);
        for (int i = 0; i < ranges.length; i++) {
            assertEquals(ranges[i].start, parcelRanges[i].mStart);
            assertEquals(ranges[i].stop, parcelRanges[i].mStop);
        }
    }

    @Test
    public void testSingleItemUidRangeAllowed() {
        new UidRange(123, 123);
        new UidRange(0, 0);
        new UidRange(Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    @Test
    public void testNegativeUidsDisallowed() {
        try {
            new UidRange(-2, 100);
            fail("Exception not thrown for negative start UID");
        } catch (IllegalArgumentException expected) {
        }

        try {
            new UidRange(-200, -100);
            fail("Exception not thrown for negative stop UID");
        } catch (IllegalArgumentException expected) {
        }
    }

    @Test
    public void testStopLessThanStartDisallowed() {
        final int x = 4195000;
        try {
            new UidRange(x, x - 1);
            fail("Exception not thrown for negative-length UID range");
        } catch (IllegalArgumentException expected) {
        }
    }
}