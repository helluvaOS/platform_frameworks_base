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

package com.android.server.input;

import static com.android.server.input.ThreeFingerSwipeDetector.Action.CANCEL;
import static com.android.server.input.ThreeFingerSwipeDetector.Action.DOWN;
import static com.android.server.input.ThreeFingerSwipeDetector.Action.MOVE;
import static com.android.server.input.ThreeFingerSwipeDetector.Action.POINTER_DOWN;
import static com.android.server.input.ThreeFingerSwipeDetector.Action.POINTER_UP;
import static com.android.server.input.ThreeFingerSwipeDetector.Action.UP;
import static com.android.server.input.ThreeFingerSwipeDetector.UNITS_PER_DP;

import static org.junit.Assert.assertEquals;

import com.android.server.input.ThreeFingerSwipeDetector.Action;
import com.android.server.input.ThreeFingerSwipeDetector.State;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * Tests for {@link ThreeFingerSwipeDetector}.
 *
 * <p>Run with {@code atest InputTests:ThreeFingerSwipeDetectorTest}.
 */
@RunWith(JUnit4.class)
public class ThreeFingerSwipeDetectorTest {
    /** Index, middle and ring finger, in dp. */
    private static final int[] X = {400, 480, 560, 700};
    private static final int[] Y = {240, 200, 230, 300};

    private final FakeHost mHost = new FakeHost();
    private final ThreeFingerSwipeDetector mDetector = new ThreeFingerSwipeDetector(mHost);
    private long mNow = 1000;

    @Test
    public void swipeDown_takesOneScreenshot() {
        land(3);
        moveAll(0, 20);
        assertResult(0, 0, State.TRACKING);
        moveAll(0, 25);
        assertResult(1, 0, State.PILFERED);
        moveAll(0, 60);
        assertResult(1, 0, State.PILFERED);
        moveAll(0, 72);
        assertResult(1, 1, State.DONE);
        moveAll(0, 200);
        moveAll(0, 400);
        send(POINTER_UP, 3, X, Y);
        send(POINTER_UP, 2, X, Y);
        assertResult(1, 1, State.DONE);
        send(UP, 1, X, Y);
        assertResult(1, 1, State.IDLE);
    }

    @Test
    public void secondSwipe_afterAllFingersAreUp() {
        land(3);
        moveAll(0, 100);
        send(POINTER_UP, 3, X, Y);
        send(POINTER_DOWN, 3, X, Y);
        moveAll(0, 100);
        assertResult(1, 1, State.DONE);
        send(UP, 1, X, Y);

        land(3);
        moveAll(0, 100);
        assertResult(2, 2, State.DONE);
    }

    @Test
    public void swipeOnAnArc() {
        land(3);
        move(new int[] {40, 50, 60}, new int[] {70, 90, 100});
        assertResult(1, 0, State.PILFERED);
        move(new int[] {45, 55, 65}, new int[] {75, 95, 110});
        assertResult(1, 1, State.DONE);
    }

    @Test
    public void otherDirections_stayWithTheApp() {
        int[][] directions = {{0, -200}, {200, 0}, {-200, 0}, {200, 200}, {-200, 200}};
        for (int[] direction : directions) {
            land(3);
            moveAll(direction[0], direction[1]);
            assertResult(0, 0, State.TRACKING);
            send(UP, 1, X, Y);
        }
    }

    @Test
    public void pinch_staysWithTheApp() {
        land(3);
        // The thumb goes up and two fingers go down.
        move(new int[] {0, 0, 0}, new int[] {-100, 100, 100});
        // The thumb does not move.
        move(new int[] {0, 0, 0}, new int[] {0, 100, 100});
        // The fingers come together while the hand moves down.
        move(new int[] {40, 0, -40}, new int[] {100, 100, 100});
        assertResult(0, 0, State.TRACKING);
    }

    @Test
    public void rotation_staysWithTheApp() {
        land(3);
        move(new int[] {0, 0, 0}, new int[] {-80, 0, 80});
        move(new int[] {0, 0, 0}, new int[] {30, 80, 130});
        assertResult(0, 0, State.TRACKING);
    }

    @Test
    public void otherNumberOfFingers_staysWithTheApp() {
        for (int fingers : new int[] {1, 2, 4}) {
            land(fingers);
            send(MOVE, fingers, X, plus(Y, 100));
            send(UP, 1, X, Y);
        }
        assertResult(0, 0, State.IDLE);
    }

    @Test
    public void fourthFinger_afterPilfer_stopsTheScreenshot() {
        land(3);
        moveAll(0, 30);
        send(POINTER_DOWN, 4, X, Y);
        send(MOVE, 4, X, plus(Y, 100));
        assertResult(1, 0, State.REJECTED);
    }

    @Test
    public void liftedFinger_afterPilfer_stopsTheScreenshot() {
        land(3);
        moveAll(0, 30);
        send(POINTER_UP, 3, X, Y);
        send(POINTER_DOWN, 3, X, Y);
        moveAll(0, 100);
        assertResult(1, 0, State.REJECTED);
    }

    @Test
    public void stylusOrPalm_staysWithTheApp() {
        for (int other = 1; other <= 3; other++) {
            for (int i = 1; i <= 3; i++) {
                mDetector.onEvent(i == 1 ? DOWN : POINTER_DOWN, mNow, i, i < other,
                        new int[] {0, 1, 2}, units(X), units(Y));
            }
            moveAll(0, 100);
            assertResult(0, 0, State.REJECTED);
            send(UP, 1, X, Y);
        }
    }

    @Test
    public void fingerThatBecomesAPalm_staysWithTheApp() {
        land(3);
        mDetector.onEvent(MOVE, mNow, 3, false, new int[] {0, 1, 2}, units(X),
                units(plus(Y, 100)));
        assertResult(0, 0, State.REJECTED);
    }

    @Test
    public void lateThirdFinger_staysWithTheApp() {
        send(DOWN, 1, X, Y);
        send(POINTER_DOWN, 2, X, Y);
        mNow += ThreeFingerSwipeDetector.MAX_LANDING_MS + 1;
        send(POINTER_DOWN, 3, X, Y);
        moveAll(0, 100);
        assertResult(0, 0, State.REJECTED);
    }

    @Test
    public void slowMovement_staysWithTheApp() {
        land(3);
        mNow += ThreeFingerSwipeDetector.MAX_PILFER_MS;
        moveAll(0, 23);
        assertResult(0, 0, State.TRACKING);
        mNow++;
        moveAll(0, 100);
        assertResult(0, 0, State.REJECTED);
    }

    @Test
    public void stopAfterPilfer_takesNoScreenshot() {
        land(3);
        moveAll(0, 30);
        mNow += ThreeFingerSwipeDetector.MAX_SCREENSHOT_MS + 1;
        moveAll(0, 100);
        assertResult(1, 0, State.REJECTED);
    }

    @Test
    public void twoHands_stayWithTheApp() {
        int[] x = {100, 200, 700};
        send(DOWN, 1, x, Y);
        send(POINTER_DOWN, 2, x, Y);
        send(POINTER_DOWN, 3, x, Y);
        send(MOVE, 3, x, plus(Y, 100));
        assertResult(0, 0, State.REJECTED);
    }

    @Test
    public void swipeFromTheStatusBar_opensTheShade() {
        int[] y = {60, 39, 60};
        send(DOWN, 1, X, y);
        send(POINTER_DOWN, 2, X, y);
        send(POINTER_DOWN, 3, X, y);
        send(MOVE, 3, X, plus(y, 100));
        assertResult(0, 0, State.REJECTED);
    }

    @Test
    public void screenReader_keepsItsGestures() {
        mHost.allowed = false;
        land(3);
        moveAll(0, 100);
        assertResult(0, 0, State.REJECTED);
    }

    @Test
    public void cancel_goesBackToIdle() {
        land(3);
        moveAll(0, 30);
        send(CANCEL, 3, X, Y);
        assertResult(1, 0, State.IDLE);
        // The rest of a canceled gesture has no effect.
        moveAll(0, 100);
        send(POINTER_DOWN, 3, X, Y);
        assertResult(1, 0, State.IDLE);
    }

    private void land(int fingers) {
        for (int i = 1; i <= fingers; i++) {
            send(i == 1 ? DOWN : POINTER_DOWN, i, X, Y);
        }
    }

    private void moveAll(int dx, int dy) {
        move(new int[] {dx, dx, dx}, new int[] {dy, dy, dy});
    }

    /** Moves the fingers to these distances from the point where they landed. */
    private void move(int[] dx, int[] dy) {
        int[] x = X.clone();
        int[] y = Y.clone();
        for (int i = 0; i < 3; i++) {
            x[i] += dx[i];
            y[i] += dy[i];
        }
        send(MOVE, 3, x, y);
    }

    private void send(Action action, int count, int[] x, int[] y) {
        mDetector.onEvent(action, mNow, count, true, new int[] {0, 1, 2, 3}, units(x), units(y));
    }

    private void assertResult(int pilfers, int screenshots, State state) {
        assertEquals("pilfers", pilfers, mHost.pilfers);
        assertEquals("screenshots", screenshots, mHost.screenshots);
        assertEquals(state, mDetector.getState());
    }

    private static int[] plus(int[] values, int distance) {
        int[] result = values.clone();
        for (int i = 0; i < result.length; i++) result[i] += distance;
        return result;
    }

    private static int[] units(int[] dp) {
        int[] result = dp.clone();
        for (int i = 0; i < result.length; i++) result[i] *= UNITS_PER_DP;
        return result;
    }

    private static final class FakeHost implements ThreeFingerSwipeDetector.Host {
        public boolean allowed = true;
        public int pilfers;
        public int screenshots;

        @Override
        public boolean isAllowed() {
            return allowed;
        }

        @Override
        public void pilferPointers() {
            pilfers++;
        }

        @Override
        public void takeScreenshot() {
            screenshots++;
        }
    }
}
