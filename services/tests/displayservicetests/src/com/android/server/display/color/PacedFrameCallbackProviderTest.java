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

import static com.google.common.truth.Truth.assertThat;

import android.animation.AnimationHandler;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.os.Handler;
import android.os.HandlerThread;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class PacedFrameCallbackProviderTest {
    private final HandlerThread mThread = new HandlerThread("PacedFrameCallbackProviderTest");
    private Handler mHandler;

    @Before
    public void setUp() {
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
    }

    @After
    public void tearDown() {
        mThread.quitSafely();
    }

    @Test
    public void delay_isShortForShortAnimationsAndHasALimit() {
        assertThat(PacedFrameCallbackProvider.delayFor(1_000)).isEqualTo(10);
        assertThat(PacedFrameCallbackProvider.delayFor(3_000)).isEqualTo(30);
        assertThat(PacedFrameCallbackProvider.delayFor(40_000)).isEqualTo(100);
    }

    @Test
    public void animation_reachesItsEndWithFewSteps() throws Exception {
        final AtomicInteger steps = new AtomicInteger();
        final AtomicInteger last = new AtomicInteger();
        final CountDownLatch end = new CountDownLatch(1);
        mHandler.post(() -> {
            final ValueAnimator animator = ValueAnimator.ofInt(6500, 5779).setDuration(2_000);
            final AnimationHandler handler = new AnimationHandler();
            handler.setProvider(new PacedFrameCallbackProvider(mHandler, 40_000));
            animator.setAnimationHandler(handler);
            animator.overrideDurationScale(1f);
            animator.addUpdateListener(a -> {
                steps.incrementAndGet();
                last.set((int) a.getAnimatedValue());
            });
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator a) {
                    end.countDown();
                }
            });
            animator.start();
        });

        assertThat(end.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(last.get()).isEqualTo(5779);
        // 2 s with a step each 100 ms. The display would give 120 steps or more.
        assertThat(steps.get()).isAtLeast(10);
        assertThat(steps.get()).isAtMost(25);
    }
}
