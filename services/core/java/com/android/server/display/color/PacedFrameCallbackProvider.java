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

package com.android.server.display.color;

import android.animation.AnimationHandler;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Choreographer;

/**
 * Runs an animation with a fixed delay between its steps. A slow change of the screen color does not
 * need a step for each frame of the display, and each step makes the display draw a new frame.
 */
class PacedFrameCallbackProvider implements AnimationHandler.AnimationFrameCallbackProvider {

    private static final int STEPS = 100;
    private static final long MAX_DELAY_MILLIS = 100;

    private final Handler mHandler;
    private long mDelayMillis;

    /** @param handler of the thread that starts the animation */
    PacedFrameCallbackProvider(Handler handler, long durationMillis) {
        mHandler = handler;
        mDelayMillis = delayFor(durationMillis);
    }

    /** At least 100 steps, so that no step is large enough to see. */
    static long delayFor(long durationMillis) {
        return Math.min(MAX_DELAY_MILLIS, durationMillis / STEPS);
    }

    @Override
    public void postVsyncCallback(Choreographer.VsyncCallback callback) {
        mHandler.postDelayed(
                () -> callback.onVsync(new Choreographer.FrameData(SystemClock.uptimeNanos())),
                mDelayMillis);
    }

    @Override
    public long getFrameDelay() {
        return mDelayMillis;
    }

    @Override
    public void setFrameDelay(long delay) {
        mDelayMillis = delay;
    }
}
