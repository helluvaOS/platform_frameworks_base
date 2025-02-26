/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.locksettings;

/** The result from the {@link SoftwareRateLimiter} */
class SoftwareRateLimiterResult {
    enum Code {
        TOO_SHORT,
        NO_MORE_GUESSES,
        RATE_LIMITED,
        DUPLICATE_WRONG_GUESS,
        CONTINUE_TO_HARDWARE,
    }
    public final Code code;
    public final int remainingMillis;

    // Pre-allocate a CONTINUE_TO_HARDWARE result since it is the most common case.
    private static final SoftwareRateLimiterResult CONTINUE_TO_HARDWARE =
            new SoftwareRateLimiterResult(Code.CONTINUE_TO_HARDWARE, 0);

    private SoftwareRateLimiterResult(Code resultCode, int remainingMillis) {
        this.code = resultCode;
        this.remainingMillis = remainingMillis;
    }

    static SoftwareRateLimiterResult tooShort() {
        return new SoftwareRateLimiterResult(Code.TOO_SHORT, 0);
    }

    static SoftwareRateLimiterResult noMoreGuesses() {
        return new SoftwareRateLimiterResult(Code.NO_MORE_GUESSES, 0);
    }

    static SoftwareRateLimiterResult rateLimited(int remainingMillis) {
        return new SoftwareRateLimiterResult(Code.RATE_LIMITED, remainingMillis);
    }

    static SoftwareRateLimiterResult duplicateWrongGuess() {
        return new SoftwareRateLimiterResult(Code.DUPLICATE_WRONG_GUESS, 0);
    }

    static SoftwareRateLimiterResult continueToHardware() {
        return CONTINUE_TO_HARDWARE;
    }
}
