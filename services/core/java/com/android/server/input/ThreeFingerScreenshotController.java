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

import static android.view.Display.DEFAULT_DISPLAY;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.hardware.input.KeyGestureEvent;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.InputEventReceiver;
import android.view.InputMonitor;
import android.view.KeyCharacterMap;
import android.view.MotionEvent;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.AccessibilityManagerInternal;

/**
 * Takes a screenshot after a swipe down with three fingers on the default display, if the user
 * switched on {@link Settings.Secure#THREE_FINGER_SCREENSHOT_ENABLED}.
 *
 * <p>The gesture monitor exists only while the setting is on. The screenshot is the key gesture
 * that the screenshot key of a keyboard starts, so all policies for that key apply here too.
 *
 * <p>All methods except the constructor and {@link #dump} run on the thread of the looper.
 */
final class ThreeFingerScreenshotController {
    private static final String TAG = "ThreeFingerScreenshot";

    private final Context mContext;
    private final InputManagerService mService;
    private final KeyGestureController mKeyGestureController;
    private final Looper mLooper;

    private boolean mSystemRunning;
    @UserIdInt
    private int mCurrentUserId = UserHandle.USER_SYSTEM;
    @Nullable
    private Monitor mMonitor;

    ThreeFingerScreenshotController(Context context, InputManagerService service,
            KeyGestureController keyGestureController, Looper looper) {
        mContext = context;
        mService = service;
        mKeyGestureController = keyGestureController;
        mLooper = looper;
    }

    void systemRunning() {
        mSystemRunning = true;
        mContext.getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.THREE_FINGER_SCREENSHOT_ENABLED),
                /* notifyForDescendants= */ false,
                new ContentObserver(new Handler(mLooper)) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update();
                    }
                }, UserHandle.USER_ALL);
        update();
    }

    void setCurrentUserId(@UserIdInt int userId) {
        mCurrentUserId = userId;
        update();
    }

    private void update() {
        if (!mSystemRunning) return;
        final ContentResolver resolver = mContext.getContentResolver();
        final boolean enabled = Settings.Secure.getIntForUser(resolver,
                Settings.Secure.THREE_FINGER_SCREENSHOT_ENABLED, /* def= */ 0,
                mCurrentUserId) != 0;
        if (enabled == (mMonitor != null)) return;
        if (enabled) {
            try {
                mMonitor = new Monitor(mService.monitorGestureInput(new Binder(),
                        "three-finger-screenshot", DEFAULT_DISPLAY));
            } catch (IllegalArgumentException e) {
                // Without the display there is no gesture, but the system must still start.
                Slog.e(TAG, "Cannot monitor the touchscreen", e);
            }
        } else {
            mMonitor.dispose();
            mMonitor = null;
        }
    }

    private boolean isTouchExplorationEnabled() {
        return AccessibilityManagerInternal.get().isTouchExplorationEnabled(mCurrentUserId);
    }

    private void takeScreenshot() {
        mKeyGestureController.handleKeyGesture(KeyCharacterMap.VIRTUAL_KEYBOARD, new int[0],
                /* modifierState= */ 0, KeyGestureEvent.KEY_GESTURE_TYPE_TAKE_SCREENSHOT,
                KeyGestureEvent.ACTION_GESTURE_COMPLETE, DEFAULT_DISPLAY,
                /* focusedToken= */ null, /* flags= */ 0, /* appLaunchData= */ null,
                /* customizationAction= */ null);
    }

    void dump(IndentingPrintWriter pw) {
        final Monitor monitor = mMonitor;
        pw.println("ThreeFingerScreenshotController: "
                + (monitor == null ? "off" : monitor.mEvents.mDetector.getState()));
    }

    private final class Monitor extends InputEventReceiver implements
            ThreeFingerSwipeDetector.Host {
        private final InputMonitor mInputMonitor;
        private final MotionEventAdapter mEvents = new MotionEventAdapter(this);

        Monitor(InputMonitor inputMonitor) {
            super(inputMonitor.getInputChannel(), mLooper);
            mInputMonitor = inputMonitor;
        }

        @Override
        public void onInputEvent(InputEvent event) {
            try {
                if (event instanceof MotionEvent motionEvent) {
                    // The density changes with the display size setting.
                    mEvents.onMotionEvent(motionEvent,
                            mContext.getResources().getDisplayMetrics().density);
                }
            } finally {
                finishInputEvent(event, /* handled= */ false);
            }
        }

        @Override
        public void dispose() {
            super.dispose();
            mInputMonitor.dispose();
        }

        @Override
        public boolean isAllowed() {
            // The screen reader has its own gestures with three fingers.
            return !isTouchExplorationEnabled();
        }

        @Override
        public void pilferPointers() {
            mInputMonitor.pilferPointers();
        }

        @Override
        public void takeScreenshot() {
            ThreeFingerScreenshotController.this.takeScreenshot();
        }
    }

    /** Converts motion events for the detector. */
    @VisibleForTesting
    static final class MotionEventAdapter {
        final ThreeFingerSwipeDetector mDetector;
        private final int[] mIds = new int[ThreeFingerSwipeDetector.FINGERS];
        private final int[] mX = new int[ThreeFingerSwipeDetector.FINGERS];
        private final int[] mY = new int[ThreeFingerSwipeDetector.FINGERS];
        private float mUnitsPerPixel;

        MotionEventAdapter(ThreeFingerSwipeDetector.Host host) {
            mDetector = new ThreeFingerSwipeDetector(host);
        }

        /** @param density the density of the display, used from the first finger of a gesture */
        void onMotionEvent(@NonNull MotionEvent event, float density) {
            final ThreeFingerSwipeDetector.Action action = switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> ThreeFingerSwipeDetector.Action.DOWN;
                case MotionEvent.ACTION_POINTER_DOWN ->
                        ThreeFingerSwipeDetector.Action.POINTER_DOWN;
                case MotionEvent.ACTION_MOVE -> ThreeFingerSwipeDetector.Action.MOVE;
                case MotionEvent.ACTION_POINTER_UP -> ThreeFingerSwipeDetector.Action.POINTER_UP;
                case MotionEvent.ACTION_UP -> ThreeFingerSwipeDetector.Action.UP;
                case MotionEvent.ACTION_CANCEL -> ThreeFingerSwipeDetector.Action.CANCEL;
                default -> null;  // Hover, scroll and buttons.
            };
            if (action == null) return;
            if (action == ThreeFingerSwipeDetector.Action.DOWN) {
                mUnitsPerPixel = ThreeFingerSwipeDetector.UNITS_PER_DP / density;
            }

            final int count = event.getPointerCount();
            // A swipe on a touchpad has the tool type of a finger, but the source of a mouse.
            boolean allFingers = event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN);
            for (int i = 0; i < count; i++) {
                allFingers &= event.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER;
                if (i < ThreeFingerSwipeDetector.FINGERS) {
                    mIds[i] = event.getPointerId(i);
                    mX[i] = Math.round(event.getX(i) * mUnitsPerPixel);
                    mY[i] = Math.round(event.getY(i) * mUnitsPerPixel);
                }
            }
            mDetector.onEvent(action, event.getEventTime(), count, allFingers, mIds, mX, mY);
        }
    }
}
