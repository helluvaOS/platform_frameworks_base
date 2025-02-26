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

import android.util.LongSparseArray;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.widget.LockPatternUtils;
import com.android.internal.widget.LockscreenCredential;
import com.android.server.utils.Slogf;

import java.time.Duration;

/**
 * This is the software rate-limiter used by LockSettingsService.  It rate-limits guesses of LSKFs
 * (Lock Screen Knowledge Factors), complementing the "hardware" (TEE or Secure Element)
 * rate-limiter provided by the Gatekeeper or Weaver HAL.
 *
 * <p>This has four purposes:
 * <ol>
 *   <li>Keep track of recent wrong LSKF guesses, and reject duplicate wrong guesses before they
 *   reach the hardware rate-limiter and actually count as a wrong guess.  This is helpful for
 *   legitimate users who may mis-enter their LSKF in the same way multiple times.  It does not help
 *   capable attackers, for whom duplicate wrong guesses provide no additional information.
 *   Overall, this logic makes it feasible to implement a stricter rate-limiting schedule for
 *   (unique) wrong guesses, which increases security.  Implementing duplicate wrong guess detection
 *   in software also eliminates the need to implement it in hardware too.</li>
 *   <li>Implement a new, stricter rate-limiting schedule compared to what the hardware
 *   rate-limiters have historically used, to demonstrate its feasibility before all hardware
 *   rate-limiter implementations adopt the new schedule which will take a bit longer.</li>
 *   <li>Serve as a fallback just in case the hardware rate-limiter (which is a vendor component)
 *   does not work properly.  The software and hardware rate-limiters operate concurrently, so the
 *   stricter of the two is what is normally observed.  Of course, a properly implemented hardware
 *   rate-limiter is more secure and is always supposed to be present too.</li>
 *   <li>Reject guesses of too-short LSKFs before they count as real guesses.</li>
 * </ol>
 *
 * <p>Note that wrong LSKFs can be somewhat sensitive information.  They may be similar to the
 * correct LSKF, or they may be the correct LSKF for another device or user.  Therefore, wrong LSKFs
 * are kept only in system_server memory and are forgotten when the correct LSKF is entered or when
 * no wrong LSKF has been entered recently.  No way to retrieve saved wrong LSKFs is provided, other
 * than compromising system_server memory.  A higher level of protection is not necessary,
 * considering the regular clearing and the fact that all LSKFs go through system_server anyway.
 *
 * <p>The rate-limiting and wrong guess tracking is done independently for each LSKF-based synthetic
 * password protector, matching the hardware rate-limiter.  It's per-protector, not per-user, to be
 * ready for a potential future change that would make users sometimes have multiple valid LSKFs.
 */
class SoftwareRateLimiter {

    private static final String TAG = "SoftwareRateLimiter";

    /**
     * The maximum number of unique wrong guesses saved per protector.
     *
     * <p>5 should be more than enough, considering that the chance of matching on the n-th last
     * wrong guess should (in general) diminish as n increases, and the rate-limiter kicks in after
     * the first 4 unique wrong guesses anyway.
     */
    @VisibleForTesting
    static final int MAX_SAVED_WRONG_GUESSES = 5;

    /**
     * The number of milliseconds from a protector's most recent wrong guess to when that
     * protector's saved wrong guesses are forgotten.
     *
     * <p>5 minutes provides a reasonable balance between user convenience and minimizing the small
     * security risk of potentially-sensitive wrong guesses being kept around in memory.
     */
    @VisibleForTesting
    static final int SAVED_WRONG_GUESS_TIMEOUT_MILLIS = (int) Duration.ofMinutes(5).toMillis();

    /**
     * A table that maps the number of (unique) wrong guesses to the delay in milliseconds that is
     * enforced after that number of (unique) wrong guesses.
     *
     * <p>This is the new rate-limiting schedule.  It is stricter than the original one which
     * allowed a much larger number of guesses.
     */
    private static final int[] DELAY_TABLE = new int[] {
        0, // after 0 failures
        0, // after 1 failures
        0, // after 2 failures
        0, // after 3 failures
        (int) Duration.ofMinutes(1).toMillis(), // after 4 failures
        (int) Duration.ofMinutes(3).toMillis(), // after 5 failures
        (int) Duration.ofMinutes(10).toMillis(), // after 6 failures
        (int) Duration.ofMinutes(30).toMillis(), // after 7 failures
        (int) Duration.ofMinutes(90).toMillis(), // after 8 failures
        (int) Duration.ofHours(12).toMillis(), // after 9 failures
        // Out-of-bounds means no more guesses are allowed.
    };

    private final Injector mInjector;

    /**
     * This maps stores the software rate-limiter state for each protector.
     *
     * <p>It is keyed by protector ID.  Technically it should be keyed by (userId, protectorId), but
     * protector IDs are randomly generated 64-bit values, so it is a bit simpler and more efficient
     * to just use protectorId.
     */
    @GuardedBy("this")
    private final LongSparseArray<RateLimiterState> mState = new LongSparseArray<>();

    /** The software rate-limiter state for a particular LSKF-based protector */
    private static class RateLimiterState {

        /** The ID of the user that owns the protector */
        public int userId;

        /** The number of (unique) wrong guesses so far */
        public int numFailures;

        /**
         * The time of the last (unique) wrong guess, or the boot time if the last wrong guess
         * occurred before the current boot.
         */
        public long timeOfLastFailureInMonotonicMillis;

        /**
         * The list of wrong guesses that were recently tried already in the current boot, ordered
         * from newest to oldest.  The array always has length MAX_SAVED_WRONG_GUESSES, and the used
         * portion is followed by nulls in any unused space.
         */
        public LockscreenCredential[] savedWrongGuesses;
    }

    /** The value of the monotonic timer at boot time, in milliseconds */
    private final long mBootTime;

    SoftwareRateLimiter(Injector injector) {
        mInjector = injector;
        mBootTime = mInjector.getTimeInMonotonicMillis();
    }

    /**
     * Applies the software rate-limiter to the given LSKF guess and protector:
     * <ol>
     *   <li>If the LSKF is shorter than the minimum length, return TOO_SHORT.</li>
     *   <li>If no more guesses are allowed, return NO_MORE_GUESSES.</li>
     *   <li>If a delay is remaining, return RATE_LIMITED with the remaining time.</li>
     *   <li>If it's a duplicate wrong guess, return DUPLICATE_WRONG_GUESS.</li>
     *   <li>Otherwise return CONTINUE_TO_HARDWARE, meaning continue on to the real credential check
     *   which goes through the hardware rate-limiter.</li>
     * </ol>
     *
     * @param guess the LSKF being checked
     * @param protectorId the ID of the corresponding LSKF-based protector
     * @param userId the ID of the user that owns the protector
     * @return a {@link SoftwareRateLimiterResult} as described above
     */
    synchronized SoftwareRateLimiterResult apply(LockscreenCredential guess,
            long protectorId, int userId) {

        // Check for too-short credential that cannot possibly be correct.
        // There's no need to waste any real guesses for such credentials.
        // Should be handled by the UI already, but check here too just in case.
        int minLength = 0;
        switch (guess.getType()) {
            case LockPatternUtils.CREDENTIAL_TYPE_PATTERN:
                minLength = LockPatternUtils.MIN_LOCK_PATTERN_SIZE;
                break;
            case LockPatternUtils.CREDENTIAL_TYPE_PASSWORD:
            case LockPatternUtils.CREDENTIAL_TYPE_PIN:
                minLength = LockPatternUtils.MIN_LOCK_PASSWORD_SIZE;
                break;
        }
        if (guess.size() < minLength) {
            Slogf.e(TAG, "Credential is too short; size=%d", guess.size());
            return SoftwareRateLimiterResult.tooShort();
        }

        RateLimiterState state = mState.get(protectorId);
        if (state == null) {
            // State for the protector isn't cached yet.  Create it.
            //
            // The only persistent state is the number of failures, which is loaded from the failure
            // counter file on-disk.  The time of last failure is just set to the boot time, so
            // effectively the delay resets to its original value (for the current number of
            // failures) upon reboot.  That matches what typical hardware rate-limiter
            // implementations do, as typical hardware rate-limiter implementations do not have
            // access to a trusted real-time clock that runs without the device being powered on.
            //
            // Likewise, rebooting causes any saved wrong guesses to be forgotten.
            state = new RateLimiterState();
            state.userId = userId;
            state.numFailures = mInjector.readFailureCounter(protectorId, userId);
            state.timeOfLastFailureInMonotonicMillis = mBootTime;
            state.savedWrongGuesses = new LockscreenCredential[MAX_SAVED_WRONG_GUESSES];
            mState.put(protectorId, state);
        }

        // Check for no more guesses allowed.
        if (state.numFailures == DELAY_TABLE.length) {
            Slogf.e(TAG, "Reached %d wrong guesses. No more guesses are allowed.",
                    state.numFailures);
            return SoftwareRateLimiterResult.noMoreGuesses();
        }
        if (state.numFailures < 0 || state.numFailures > DELAY_TABLE.length) {
            // There is no code that updates the counter to be outside the range
            // [0, DELAY_TABLE.length], so this case indicates that the file somehow became
            // corrupted.  Fail secure and do not allow any more guesses.
            Slogf.e(TAG, "Failure counter is corrupted (%d). Not allowing any more guesses.",
                    state.numFailures);
            return SoftwareRateLimiterResult.noMoreGuesses();
        }

        // Check for remaining delay.
        final long now = mInjector.getTimeInMonotonicMillis();
        final int delay = DELAY_TABLE[state.numFailures];
        final long remainingMillis = (state.timeOfLastFailureInMonotonicMillis + delay) - now;
        if (remainingMillis > 0) {
            Slogf.e(TAG, "Rate-limited; numFailures=%d, remainingMillis=%d",
                    state.numFailures, remainingMillis);
            return SoftwareRateLimiterResult.rateLimited(
                        (int) Math.min(remainingMillis, (long) Integer.MAX_VALUE));
        }

        // Check for duplicate wrong guess.
        for (int i = 0; i < MAX_SAVED_WRONG_GUESSES && state.savedWrongGuesses[i] != null; i++) {
            LockscreenCredential wrongGuess = state.savedWrongGuesses[i];
            if (wrongGuess.equals(guess)) {
                Slog.i(TAG, "Duplicate wrong guess");
                // The guess is now the most recent wrong guess, so move it to the front of the
                // list.
                for (int j = i; j >= 1; j--) {
                    state.savedWrongGuesses[j] = state.savedWrongGuesses[j - 1];
                }
                state.savedWrongGuesses[0] = wrongGuess;
                return SoftwareRateLimiterResult.duplicateWrongGuess();
            }
        }

        // Ready to make a real guess.  Continue on to the real credential check.
        return SoftwareRateLimiterResult.continueToHardware();
    }

    /**
     * Reports a successful guess to the software rate-limiter.  This causes the failure counter and
     * saved wrong guesses for the corresponding protector to be cleared.
     */
    synchronized void reportSuccess(long protectorId, int userId) {
        RateLimiterState state = getExistingState(protectorId);
        // If the failure counter is still 0, then there is no need to write it.  This optimizes for
        // the common case where the first guess is correct.
        if (state.numFailures != 0) {
            state.numFailures = 0;
            mInjector.writeFailureCounter(state.numFailures, protectorId, userId);
        }
        forgetSavedWrongGuesses(state);
    }

    /**
     * Reports a new wrong guess to the software rate-limiter.
     *
     * <p>This must be called when (and only when) {@link #apply(LockscreenCredential, long, int)}
     * returned CONTINUE_TO_HARDWARE and then the guess also failed the real (hardware) credential
     * check.  Since this is where the failure counter is written, this must be called before the
     * credential check failure is actually made visible in the UI in any way.
     *
     * @param newWrongGuess a new wrong guess for the LSKF
     * @param protectorId the ID of the corresponding LSKF-based protector
     * @param userId the ID of the user that owns the protector
     */
    synchronized void reportFailure(LockscreenCredential newWrongGuess,
            long protectorId, int userId) {
        RateLimiterState state = getExistingState(protectorId);
        state.numFailures++;
        state.timeOfLastFailureInMonotonicMillis = mInjector.getTimeInMonotonicMillis();

        // Update the failure counter on-disk.  It is important that this be done as early as
        // possible, and that it be done synchronously e.g. by fsync()-ing the file and its
        // containing directory.  This minimizes the risk of the counter being rolled back.
        mInjector.writeFailureCounter(state.numFailures, protectorId, userId);

        // Insert the new wrong guess into the list of saved wrong guesses.
        if (state.savedWrongGuesses[MAX_SAVED_WRONG_GUESSES - 1] != null) {
            state.savedWrongGuesses[MAX_SAVED_WRONG_GUESSES - 1].zeroize();
        }
        for (int i = MAX_SAVED_WRONG_GUESSES - 1; i >= 1; i--) {
            state.savedWrongGuesses[i] = state.savedWrongGuesses[i - 1];
        }
        // .duplicate() the credential since it may be held onto for some time.  This class is
        // responsible for zeroizing the duplicated credential once its lifetime expires.
        state.savedWrongGuesses[0] = newWrongGuess.duplicate();

        // Schedule the saved wrong guesses to be forgotten after a few minutes, extending the
        // existing timeout if one was already running.
        mInjector.removeCallbacksAndMessages(/* token= */ state);
        mInjector.postDelayed(() -> {
            Slogf.i(TAG, "Forgetting wrong LSKF guesses for user %d, protector %016x",
                    userId, protectorId);
            synchronized (this) {
                forgetSavedWrongGuessesNoCancel(state);
            }
        }, /* token= */ state, SAVED_WRONG_GUESS_TIMEOUT_MILLIS);
    }

    @GuardedBy("this")
    private RateLimiterState getExistingState(long protectorId) {
        RateLimiterState state = mState.get(protectorId);
        if (state == null) {
            // This should never happen, since reportSuccess() and reportFailure() are always
            // supposed to be paired with a call to apply() that created the state if it did not
            // exist.  Nor is it supported to call onProtectorRemoved() or onUserRemoved() in
            // between; higher-level locking in LockSettingsService guarantees that never happens.
            throw new IllegalStateException("Could not find RateLimiterState");
        }
        return state;
    }

    @GuardedBy("this")
    private void forgetSavedWrongGuesses(RateLimiterState state) {
        mInjector.removeCallbacksAndMessages(/* token= */ state);
        forgetSavedWrongGuessesNoCancel(state);
    }

    @GuardedBy("this")
    private void forgetSavedWrongGuessesNoCancel(RateLimiterState state) {
        for (int i = 0; i < MAX_SAVED_WRONG_GUESSES && state.savedWrongGuesses[i] != null; i++) {
            state.savedWrongGuesses[i].zeroize();
            state.savedWrongGuesses[i] = null;
        }
    }

    /**
     * Clears the software rate-limiter state for a protector that is being removed.
     * @param protectorId the ID of the protector being removed
     */
    synchronized void onProtectorRemoved(long protectorId) {
        int index = mState.indexOfKey(protectorId);
        if (index >= 0) {
            forgetSavedWrongGuesses(mState.valueAt(index));
            mState.removeAt(index);
        }
    }

    /**
     * Clears the software rate-limiter state for a user that is being removed.
     * @param userId the ID of the user being removed
     */
    synchronized void onUserRemoved(int userId) {
        for (int index = mState.size() - 1; index >= 0; index--) {
            RateLimiterState state = mState.valueAt(index);
            if (state.userId == userId) {
                forgetSavedWrongGuesses(state);
                mState.removeAt(index);
            }
        }
    }

    interface Injector {
        int readFailureCounter(long protectorId, int userId);
        void writeFailureCounter(int counter, long protectorId, int userId);
        long getTimeInMonotonicMillis();
        void removeCallbacksAndMessages(Object token);
        void postDelayed(Runnable runnable, Object token, long delayMillis);
    }
}
