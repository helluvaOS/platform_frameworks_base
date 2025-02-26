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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.fail;

import android.os.FileUtils;
import android.platform.test.annotations.Presubmit;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.widget.LockPatternUtils;
import com.android.internal.widget.LockscreenCredential;
import com.android.server.locksettings.SoftwareRateLimiterResult.Code;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * atest FrameworksServicesTests:SoftwareRateLimiterTest
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class SoftwareRateLimiterTest {

    private TestInjector mInjector;
    private SoftwareRateLimiter mRateLimiter;

    @Before
    public void setup() {
        File storageDir = new File(InstrumentationRegistry.getContext().getFilesDir(),
                getClass().getName());
        FileUtils.deleteContentsAndDir(storageDir);
        storageDir.mkdir();
        mInjector = new TestInjector(storageDir);
        mRateLimiter = new SoftwareRateLimiter(mInjector);
    }

    private static final int[] DELAYS_IN_MINUTES =
            new int[] { 0, 0, 0, 0, 1, 3, 10, 30, 90, 12 * 60 };

    @Test
    public void testRateLimitSchedule() {
        final long protectorId = 1000;
        final int userId = 10;

        for (int i = 0; i < DELAYS_IN_MINUTES.length; i++) {
            final LockscreenCredential guess = newPassword("password" + i);
            long expectedDelay = (long) DELAYS_IN_MINUTES[i] * Duration.ofMinutes(1).toMillis();
            if (expectedDelay != 0) {
                verifyRateLimited(guess, protectorId, userId, expectedDelay);
                mInjector.advanceTime(Duration.ofSeconds(1));
                verifyRateLimited(guess, protectorId, userId, expectedDelay - 1000);
                mInjector.advanceTime(Duration.ofMillis(expectedDelay - 1001));
                verifyRateLimited(guess, protectorId, userId, 1);
                mInjector.advanceTime(Duration.ofMillis(1));
            }
            verifyUniqueWrongGuess(guess, protectorId, userId);
        }
        verifyNoMoreGuesses(newPassword("password"), protectorId, userId);
    }

    // This test simulates a reboot after there have already been a certain number of failures.  It
    // verifies that the delay for the current number of failures is reset to its original value and
    // starts counting down from the new bootTime.
    @Test
    public void testExistingDelayResetsOnReboot() {
        final LockscreenCredential guess = newPassword("password");
        final long bootTime = 10000;
        final long protectorId = 1000;
        final int userId = 10;
        final int numFailures = DELAYS_IN_MINUTES.length - 1;
        final long expectedDelay = (long) DELAYS_IN_MINUTES[numFailures] * 60000;

        mInjector.setTime(bootTime);
        mInjector.writeFailureCounter(numFailures, protectorId, userId);
        mRateLimiter = new SoftwareRateLimiter(mInjector);

        mInjector.advanceTime(Duration.ofSeconds(1));
        verifyRateLimited(guess, protectorId, userId, expectedDelay - 1000);
    }

    @Test
    public void testSuccessResetsFailureCounter() {
        final long protectorId = 1000;
        final int userId = 10;
        makeGuessesUntilRateLimited(protectorId, userId);
        mRateLimiter.reportSuccess(protectorId, userId);
        verifyUniqueWrongGuess(newPassword("password"), protectorId, userId);
    }

    @Test
    public void testRateLimitingIsPerProtector() {
        final long protectorId1 = 1000;
        final long protectorId2 = 2000;
        final int userId = 10;
        // This must be distinct from the guesses used by makeGuessesUntilRateLimited().
        final LockscreenCredential guess = newPassword("password");

        makeGuessesUntilRateLimited(protectorId1, userId);

        verifyRateLimited(guess, protectorId1, userId);
        verifyUniqueWrongGuess(guess, protectorId2, userId);

        makeGuessesUntilRateLimited(protectorId2, userId);

        verifyRateLimited(guess, protectorId1, userId);
        verifyRateLimited(guess, protectorId2, userId);

        mRateLimiter.reportSuccess(protectorId1, userId);

        verifyUniqueWrongGuess(guess, protectorId1, userId);
        verifyRateLimited(guess, protectorId2, userId);

        mRateLimiter.reportSuccess(protectorId2, userId);

        verifyDuplicateWrongGuess(guess, protectorId1, userId);
        verifyUniqueWrongGuess(guess, protectorId2, userId);
    }

    // When a protector is rate-limited, the returned status should always be RATE_LIMITED, even if
    // the given guess is one of the saved wrong guesses.  I.e., the rate-limit check should occur
    // *before* the check for a duplicate wrong guess.
    @Test
    public void testDuplicateWrongGuessesNotDetectedWhenRateLimited() {
        LockscreenCredential prevGuess = null, nextGuess;
        final long protectorId = 1000;
        final int userId = 10;
        for (int i = 0; i < 100; i++, prevGuess = nextGuess) {
            nextGuess = newPassword("rate_limit_me" + i);
            SoftwareRateLimiterResult result = mRateLimiter.apply(nextGuess, protectorId, userId);
            if (result.code != Code.CONTINUE_TO_HARDWARE) {
                assertThat(result.code).isEqualTo(Code.RATE_LIMITED);
                assertThat(prevGuess).isNotNull();
                verifyRateLimited(prevGuess, protectorId, userId);
                return;
            }
            mRateLimiter.reportFailure(nextGuess, protectorId, userId);
        }
        fail("Rate-limiter never kicked in");
    }

    @Test
    public void testDuplicateWrongGuessIsDetected() {
        final LockscreenCredential guess = newPassword("password");
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId, userId);
        for (int i = 0; i < 100; i++) {
            verifyDuplicateWrongGuess(guess, protectorId, userId);
        }
    }

    @Test
    public void testOldestSavedWrongGuess() {
        // Test a wrong guess that is just recent enough to still be saved.
        testNthLastWrongGuess(SoftwareRateLimiter.MAX_SAVED_WRONG_GUESSES,
                Code.DUPLICATE_WRONG_GUESS);
    }

    @Test
    public void testNewestNotSavedWrongGuess() {
        // Test a wrong guess that is just old enough to have been forgotten.
        testNthLastWrongGuess(SoftwareRateLimiter.MAX_SAVED_WRONG_GUESSES + 1,
                Code.CONTINUE_TO_HARDWARE);
    }

    private void testNthLastWrongGuess(int n, Code expectedResultCode) {
        final long protectorId = 1000;
        final int userId = 10;

        for (int i = 0; i < n; i++) {
            verifyUniqueWrongGuess(newPassword("password" + i), protectorId, userId);
            mInjector.advanceTime(Duration.ofDays(1)); // Advance past any delay
        }
        SoftwareRateLimiterResult result =
                mRateLimiter.apply(newPassword("password0"), protectorId, userId);
        assertThat(result.code).isEqualTo(expectedResultCode);
    }

    @Test
    public void testSavedWrongGuessEvictionPolicyIsLru() {
        final long protectorId = 1000;
        final int userId = 10;

        for (int i = 0; i < SoftwareRateLimiter.MAX_SAVED_WRONG_GUESSES; i++) {
            verifyUniqueWrongGuess(newPassword("password" + i), protectorId, userId);
            mInjector.advanceTime(Duration.ofDays(1)); // Advance past any delay
        }
        // The list of saved guesses should now be full.  Try the oldest one, which should cause it
        // to be moved to the front of the list.
        verifyDuplicateWrongGuess(newPassword("password0"), protectorId, userId);

        // Try a new guess.  Then verify that it caused the eviction of password1, not password0.
        verifyUniqueWrongGuess(newPassword("passwordN"), protectorId, userId);
        mInjector.advanceTime(Duration.ofDays(1)); // Advance past any delay
        verifyDuplicateWrongGuess(newPassword("password0"), protectorId, userId);
        verifyUniqueWrongGuess(newPassword("password1"), protectorId, userId);
    }

    @Test
    public void testSavedWrongGuessesArePerProtector() {
        final LockscreenCredential guess = newPassword("password");
        final long protectorId1 = 1000;
        final long protectorId2 = 2000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId1, userId);
        verifyDuplicateWrongGuess(guess, protectorId1, userId);
        verifyUniqueWrongGuess(guess, protectorId2, userId);
        verifyDuplicateWrongGuess(guess, protectorId2, userId);
    }

    @Test
    public void testSavedWrongGuessIsForgottenOnSuccessReported() {
        final LockscreenCredential guess = newPassword("password");
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId, userId);
        verifyDuplicateWrongGuess(guess, protectorId, userId);

        mRateLimiter.reportSuccess(protectorId, userId);

        verifyUniqueWrongGuess(guess, protectorId, userId);
    }

    @Test
    public void testSavedWrongGuessIsForgottenOnProtectorRemoved() {
        final LockscreenCredential guess = newPassword("password");
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId, userId);
        verifyDuplicateWrongGuess(guess, protectorId, userId);

        mRateLimiter.onProtectorRemoved(protectorId);

        verifyUniqueWrongGuess(guess, protectorId, userId);
    }

    @Test
    public void testSavedWrongGuessIsForgottenOnUserRemoved() {
        final LockscreenCredential guess = newPassword("password");
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId, userId);
        verifyDuplicateWrongGuess(guess, protectorId, userId);

        mRateLimiter.onUserRemoved(userId);

        verifyUniqueWrongGuess(guess, protectorId, userId);
    }

    @Test
    public void testSavedWrongGuessesAreForgottenAfterTimeout() {
        final LockscreenCredential guess = newPassword("password");
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId, userId);

        assertThat(mInjector.getWorkList()).hasSize(1);
        WorkItem work = mInjector.getWorkList().get(0);
        assertThat(work.delayMillis).isEqualTo(
                SoftwareRateLimiter.SAVED_WRONG_GUESS_TIMEOUT_MILLIS);

        verifyDuplicateWrongGuess(guess, protectorId, userId);
        work.runnable.run();
        verifyUniqueWrongGuess(guess, protectorId, userId);
    }

    @Test
    public void testSuccessCancelsEvictionWork() {
        final LockscreenCredential guess = newPassword("password");
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId, userId);
        assertThat(mInjector.getWorkList()).hasSize(1);

        mRateLimiter.reportSuccess(protectorId, userId);
        assertThat(mInjector.getWorkList()).isEmpty();
    }

    @Test
    public void testRateLimiterKeepsOwnCopyOfGuess() {
        final LockscreenCredential guess = newPassword("password");
        final LockscreenCredential guessCopy = guess.duplicate();
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId, userId);
        verifyDuplicateWrongGuess(guess, protectorId, userId);

        // The SoftwareRateLimiter should have created a copy of guess, so calling zeroize() here
        // should not affect the SoftwareRateLimiter's state.
        guess.zeroize();

        verifyDuplicateWrongGuess(guessCopy, protectorId, userId);
    }

    @Test
    public void testPin() {
        final LockscreenCredential guess = newPin("1234");
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId, userId);
        verifyDuplicateWrongGuess(guess, protectorId, userId);

        mRateLimiter.reportSuccess(protectorId, userId);

        verifyUniqueWrongGuess(guess, protectorId, userId);
    }

    @Test
    public void testPattern() {
        final LockscreenCredential guess = newPattern("1234");
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(guess, protectorId, userId);
        verifyDuplicateWrongGuess(guess, protectorId, userId);

        mRateLimiter.reportSuccess(protectorId, userId);

        verifyUniqueWrongGuess(guess, protectorId, userId);
    }

    @Test
    public void testDifferentCredentialTypesAreConsideredDifferent() {
        final LockscreenCredential pin = newPin("1234");
        final LockscreenCredential pattern = newPattern("1234");
        final LockscreenCredential password = newPassword("1234");
        final long protectorId = 1000;
        final int userId = 10;

        verifyUniqueWrongGuess(pin, protectorId, userId);
        verifyUniqueWrongGuess(pattern, protectorId, userId);
        verifyUniqueWrongGuess(password, protectorId, userId);
    }

    @Test
    public void testTooShortCredentialIsRejected() {
        final long protectorId = 1000;
        final int userId = 10;

        // All credential types currently have a minimum length of 4.
        verifyTooShort(newPassword("123"), protectorId, userId);
        verifyTooShort(newPin("123"), protectorId, userId);
        verifyTooShort(newPattern("123"), protectorId, userId);
        verifyUniqueWrongGuess(newPassword("1234"), protectorId, userId);
        verifyUniqueWrongGuess(newPin("1234"), protectorId, userId);
        verifyUniqueWrongGuess(newPattern("1234"), protectorId, userId);
    }

    private void makeGuessesUntilRateLimited(long protectorId, int userId) {
        for (int i = 0; i < 100; i++) {
            final LockscreenCredential guess = newPassword("rate_limit_me" + i);
            SoftwareRateLimiterResult result = mRateLimiter.apply(guess, protectorId, userId);
            if (result.code != Code.CONTINUE_TO_HARDWARE) {
                assertThat(result.code).isEqualTo(Code.RATE_LIMITED);
                return;
            }
            mRateLimiter.reportFailure(guess, protectorId, userId);
        }
        fail("Rate-limiter never kicked in");
    }

    private LockscreenCredential newPin(String pin) {
        return LockscreenCredential.createPinOrNone(pin);
    }

    private LockscreenCredential newPattern(String pattern) {
        return LockscreenCredential.createPattern(LockPatternUtils.byteArrayToPattern(
                pattern.getBytes()));
    }

    private LockscreenCredential newPassword(String password) {
        return LockscreenCredential.createPasswordOrNone(password);
    }

    private void verifyNoMoreGuesses(LockscreenCredential guess, long protectorId, int userId) {
        SoftwareRateLimiterResult result = mRateLimiter.apply(guess, protectorId, userId);
        assertThat(result.code).isEqualTo(Code.NO_MORE_GUESSES);
    }

    private void verifyRateLimited(LockscreenCredential guess, long protectorId, int userId) {
        SoftwareRateLimiterResult result = mRateLimiter.apply(guess, protectorId, userId);
        assertThat(result.code).isEqualTo(Code.RATE_LIMITED);
    }

    private void verifyRateLimited(LockscreenCredential guess, long protectorId, int userId,
            long expectedRemainingMillis) {
        SoftwareRateLimiterResult result = mRateLimiter.apply(guess, protectorId, userId);
        assertThat(result.code).isEqualTo(Code.RATE_LIMITED);
        assertThat(result.remainingMillis).isEqualTo(expectedRemainingMillis);
    }

    private void verifyTooShort(LockscreenCredential guess, long protectorId, int userId) {
        SoftwareRateLimiterResult result = mRateLimiter.apply(guess, protectorId, userId);
        assertThat(result.code).isEqualTo(Code.TOO_SHORT);
    }

    // Verifies that the rate-limiter returns a status of DUPLICATE_WRONG_GUESS for the given guess.
    private void verifyDuplicateWrongGuess(LockscreenCredential guess, long protectorId,
            int userId) {
        SoftwareRateLimiterResult result = mRateLimiter.apply(guess, protectorId, userId);
        assertThat(result.code).isEqualTo(Code.DUPLICATE_WRONG_GUESS);
    }

    // Verifies that the rate-limiter returns a status of CONTINUE_TO_HARDWARE for the given guess.
    // Then reports a failure to the rate-limiter for the given guess.
    private void verifyUniqueWrongGuess(LockscreenCredential guess, long protectorId, int userId) {
        SoftwareRateLimiterResult result = mRateLimiter.apply(guess, protectorId, userId);
        assertThat(result.code).isEqualTo(Code.CONTINUE_TO_HARDWARE);
        mRateLimiter.reportFailure(guess, protectorId, userId);
    }

    private static class TestInjector implements SoftwareRateLimiter.Injector {

        private final File mStorageDir;
        private final List<WorkItem> mWorkList = new ArrayList<>();
        private long mTimeInMonotonicMillis;

        private TestInjector(File storageDir) {
            mStorageDir = storageDir;
        }

        List<WorkItem> getWorkList() {
            return mWorkList;
        }

        void advanceTime(Duration duration) {
            mTimeInMonotonicMillis += duration.toMillis();
        }

        void setTime(long timeInMonotonicMillis) {
            mTimeInMonotonicMillis = timeInMonotonicMillis;
        }

        @Override
        public int readFailureCounter(long protectorId, int userId) {
            File file = new File(mStorageDir, userId + "_" + protectorId);
            try {
                return Integer.valueOf(new String(Files.readAllBytes(file.toPath())));
            } catch (NoSuchFileException e) {
                return 0;
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public void writeFailureCounter(int counter, long protectorId, int userId) {
            File file = new File(mStorageDir, userId + "_" + protectorId);
            try {
                Files.write(file.toPath(), String.valueOf(counter).getBytes());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public long getTimeInMonotonicMillis() {
            return mTimeInMonotonicMillis;
        }

        @Override
        public void removeCallbacksAndMessages(Object token) {
            mWorkList.removeIf(work -> work.token == token);
        }

        @Override
        public void postDelayed(Runnable runnable, Object token, long delayMillis) {
            mWorkList.add(new WorkItem(runnable, token, delayMillis));
        }
    }

    private static class WorkItem {
        public final Runnable runnable;
        public final Object token;
        public final long delayMillis;

        WorkItem(Runnable runnable, Object token, long delayMillis) {
            this.runnable = runnable;
            this.token = token;
            this.delayMillis = delayMillis;
        }
    }
}
