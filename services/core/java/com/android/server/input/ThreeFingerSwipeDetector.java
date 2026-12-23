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

/**
 * Finds a swipe down with three fingers in the events of one touchscreen. This class has no
 * Android dependencies, so its tests run on any Java VM. {@link ThreeFingerScreenshotController}
 * connects it to the system.
 *
 * <p>All positions are in tenths of a dp, so that all calculations are exact.
 *
 * <p>Rules:
 * <ul>
 *   <li>Three fingers land in a short time, near enough for one hand, and not on the status bar.
 *   <li>From the moment the third finger lands, all three move down by almost the same distance.
 *       The distance of the slowest finger counts. In a pinch or a rotation, at least one finger
 *       stays or moves up.
 *   <li>After {@link #PILFER_DISTANCE}, the gesture is taken from the app. After
 *       {@link #SCREENSHOT_DISTANCE}, the screenshot starts.
 *   <li>A fourth finger, a lifted finger or a pointer that is not a finger ends the gesture. The
 *       next gesture can start only after all fingers are up.
 * </ul>
 *
 * <p>Not thread safe. Call all methods on one thread.
 */
final class ThreeFingerSwipeDetector {
    static final int FINGERS = 3;
    /** Units for each dp. */
    static final int UNITS_PER_DP = 10;

    /**
     * Time from the first to the third finger. Fingers of one hand land almost together. Two
     * thumbs that already hold a game controller on the screen are out of this time.
     */
    static final long MAX_LANDING_MS = 200;
    /**
     * Largest distance between the fingers on each axis: 3 inches, one open hand. Fingers of two
     * hands are usually farther apart.
     */
    static final int MAX_SPAN = 480 * UNITS_PER_DP;
    /** A swipe from the status bar opens the notification shade. */
    static final int STATUS_BAR = 40 * UNITS_PER_DP;
    /**
     * Three times the touch slop of 8 dp. The app scrolls for only 16 dp before it gets the
     * cancel, and the direction of each finger is clear.
     */
    static final int PILFER_DISTANCE = 24 * UNITS_PER_DP;
    /** Slower movements stay with the app, for example a careful pan in a drawing app. */
    static final long MAX_PILFER_MS = 400;
    /** Less than half of a usual swipe, but enough to stop after the app lost the gesture. */
    static final int SCREENSHOT_DISTANCE = 72 * UNITS_PER_DP;
    static final long MAX_SCREENSHOT_MS = 1000;

    enum Action { DOWN, POINTER_DOWN, MOVE, POINTER_UP, UP, CANCEL }

    enum State {
        /** No pointer is down. */
        IDLE,
        /** One or two fingers are down. */
        LANDING,
        /** Three fingers are down. The app gets the events. */
        TRACKING,
        /** The app got a cancel. The swipe is not yet long enough. */
        PILFERED,
        /** The screenshot started. Wait until all fingers are up. */
        DONE,
        /** This is a different gesture. Wait until all fingers are up. */
        REJECTED
    }

    interface Host {
        /** Asks if the gesture is permitted now. Called when the third finger lands. */
        boolean isAllowed();

        /** Takes the touch away from the app, which gets a cancel. */
        void pilferPointers();

        void takeScreenshot();
    }

    private final Host mHost;
    private final int[] mIds = new int[FINGERS];
    private final int[] mStartX = new int[FINGERS];
    private final int[] mStartY = new int[FINGERS];
    private State mState = State.IDLE;
    /** The time of the first finger in LANDING, then the time of the third finger. */
    private long mStartMs;

    ThreeFingerSwipeDetector(Host host) {
        mHost = host;
    }

    State getState() {
        return mState;
    }

    /**
     * Handles one event. The arrays can be longer than the count. If more than
     * {@link #FINGERS} pointers are down, only the count is read.
     *
     * @param count the number of pointers in the event, with the one that goes down or up
     * @param allFingers false if one of the pointers is a stylus, a mouse, a palm or a touchpad
     */
    void onEvent(Action action, long timeMs, int count, boolean allFingers, int[] ids, int[] x,
            int[] y) {
        switch (action) {
            case UP, CANCEL -> mState = State.IDLE;
            case DOWN -> {
                mStartMs = timeMs;
                mState = canLand(count, 1, allFingers, y) ? State.LANDING : State.REJECTED;
            }
            case POINTER_DOWN -> onPointerDown(timeMs, count, allFingers, ids, x, y);
            case POINTER_UP -> reject();
            case MOVE -> onMove(timeMs, count, allFingers, ids, x, y);
        }
    }

    private void onPointerDown(long timeMs, int count, boolean allFingers, int[] ids, int[] x,
            int[] y) {
        if (mState != State.LANDING || count > FINGERS || !canLand(count, count, allFingers, y)) {
            reject();
            return;
        }
        if (count < FINGERS) return;
        if (timeMs - mStartMs > MAX_LANDING_MS || range(x) > MAX_SPAN || range(y) > MAX_SPAN
                || !mHost.isAllowed()) {
            reject();
            return;
        }
        for (int i = 0; i < FINGERS; i++) {
            mIds[i] = ids[i];
            mStartX[i] = x[i];
            mStartY[i] = y[i];
        }
        mStartMs = timeMs;
        mState = State.TRACKING;
    }

    private void onMove(long timeMs, int count, boolean allFingers, int[] ids, int[] x, int[] y) {
        if (mState != State.TRACKING && mState != State.PILFERED) return;
        final long limitMs = mState == State.TRACKING ? MAX_PILFER_MS : MAX_SCREENSHOT_MS;
        if (timeMs - mStartMs > limitMs || count != FINGERS || !allFingers || !sameIds(ids)) {
            reject();
            return;
        }
        if (mState == State.TRACKING && isSwipe(x, y, PILFER_DISTANCE)) {
            mState = State.PILFERED;
            mHost.pilferPointers();
        }
        // A fast swipe can reach both distances in one event.
        if (mState == State.PILFERED && isSwipe(x, y, SCREENSHOT_DISTANCE)) {
            mState = State.DONE;
            mHost.takeScreenshot();
        }
    }

    private void reject() {
        if (mState != State.IDLE && mState != State.DONE) mState = State.REJECTED;
    }

    private static boolean canLand(int count, int expected, boolean allFingers, int[] y) {
        if (count != expected || !allFingers) return false;
        for (int i = 0; i < count; i++) {
            if (y[i] < STATUS_BAR) return false;
        }
        return true;
    }

    private boolean sameIds(int[] ids) {
        for (int i = 0; i < FINGERS; i++) {
            if (ids[i] != mIds[i]) return false;
        }
        return true;
    }

    /** All fingers moved down by the distance or more, and stayed almost parallel. */
    private boolean isSwipe(int[] x, int[] y, int distance) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int i = 0; i < FINGERS; i++) {
            final int dx = x[i] - mStartX[i];
            final int dy = y[i] - mStartY[i];
            // The angle to the vertical is 37 degrees or less: a hand moves on an arc.
            if (4 * Math.abs(dx) > 3 * dy) return false;
            minX = Math.min(minX, dx);
            maxX = Math.max(maxX, dx);
            minY = Math.min(minY, dy);
            maxY = Math.max(maxY, dy);
        }
        // The fingers can move at different speeds, but the slowest has half the distance of the
        // fastest. Sideways, they come together or go apart by less than half of the distance.
        return minY >= distance && 2 * minY >= maxY && 2 * (maxX - minX) <= minY;
    }

    private static int range(int[] values) {
        int min = values[0];
        int max = values[0];
        for (int i = 1; i < FINGERS; i++) {
            min = Math.min(min, values[i]);
            max = Math.max(max, values[i]);
        }
        return max - min;
    }
}
