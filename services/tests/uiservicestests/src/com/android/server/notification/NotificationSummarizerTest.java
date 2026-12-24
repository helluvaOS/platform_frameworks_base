/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.server.notification;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Person;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcelable;
import android.os.RemoteException;
import android.service.notification.Adjustment;
import android.service.notification.StatusBarNotification;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.helluva.summaries.ISummaryCallback;
import com.helluva.summaries.ISummaryService;
import com.helluva.summaries.SummaryMessage;
import com.helluva.summaries.SummaryRequest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** All times are those of the clock in {@link FakePlatform}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class NotificationSummarizerTest {
    private static final int USER = 10;
    private static final String PKG = "com.example.chat";
    private static final String KEY = "key";
    private static final String SUMMARY = "Alice wants to meet at 8.";
    private static final String TEXT = "x".repeat(NotificationSummarizer.MIN_CHARACTERS / 2);
    private static final ComponentName SERVICE =
            new ComponentName("com.helluva.summaries", "com.helluva.summaries.SummaryService");

    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final Object mLock = new Object();
    private final FakeHost mHost = new FakeHost();
    private final FakePlatform mPlatform = new FakePlatform();
    private final FakeService mService = new FakeService();
    private NotificationSummarizer mSummarizer;

    @Before
    public void setUp() {
        mSummarizer = new NotificationSummarizer(mLock, mHost, mPlatform, SERVICE);
        mPlatform.isInteractive = false;
        mSummarizer.handleScreenOff();
    }

    // What is never sent

    @Test
    public void longChat_getsSummary() {
        final NotificationRecord r = post(KEY);
        waitQuiet();

        assertThat(mService.requests).hasSize(1);
        mService.answer(SUMMARY, 0);

        assertThat(mHost.summaries).containsExactly(r, SUMMARY);
        assertThat(mPlatform.connection).isNull();
        assertThat(mPlatform.hasWakeLock).isFalse();
    }

    @Test
    public void notAllowedNotifications_areNotSent() {
        final Map<String, Consumer<NotificationRecord>> cases = new LinkedHashMap<>();
        cases.put("no conversation", r -> when(r.isConversation()).thenReturn(false));
        cases.put("sensitive", r -> when(r.hasSensitiveContent()).thenReturn(true));
        cases.put("sensitive answer not applied", r ->
                when(r.hasAdjustment(Adjustment.KEY_SENSITIVE_CONTENT)).thenReturn(true));
        cases.put("no answer of the assistant", r ->
                when(r.hasAssistantAnswer()).thenReturn(false));
        cases.put("hidden", r -> when(r.isHidden()).thenReturn(true));
        cases.put("local only", r -> r.getNotification().flags |= Notification.FLAG_LOCAL_ONLY);
        cases.put("group summary", r -> {
            final Notification n = new Notification.Builder(mContext, r.getNotification())
                    .setGroup("group").setGroupSummary(true).build();
            when(r.getNotification()).thenReturn(n);
        });
        cases.put("secret", r -> r.getNotification().visibility = Notification.VISIBILITY_SECRET);
        cases.put("secret channel", r ->
                r.getChannel().setLockscreenVisibility(Notification.VISIBILITY_SECRET));
        cases.put("secret channel before a bundle", r -> when(r.getOriginalChannelVisibility())
                .thenReturn(Notification.VISIBILITY_SECRET));
        cases.put("secret package", r -> when(r.getPackageVisibilityOverride())
                .thenReturn(Notification.VISIBILITY_SECRET));
        cases.put("summary of the assistant", r -> when(r.getSummarization()).thenReturn("a"));
        cases.put("summary of the app", r -> r.getNotification().extras.putBoolean(
                Notification.EXTRA_CONTAINS_SUMMARIZATION, true));
        cases.put("all users", r -> when(r.getUserId()).thenReturn(-1));
        cases.put("profile or other user", r -> when(r.getUserId()).thenReturn(USER + 1));

        cases.forEach((name, change) -> {
            final NotificationRecord r = record(name, chat(3, TEXT));
            change.accept(r);
            post(r);
            waitQuiet();
            assertWithMessage(name).that(mPlatform.binds).isEqualTo(0);
            remove(r);
        });
        // The same steps work without the change.
        post("allowed");
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(1);
    }

    @Test
    public void otherStyles_areNotSent() {
        post(record(KEY, new Notification.Builder(mContext, "channel")
                .setStyle(new Notification.BigTextStyle().bigText(TEXT + TEXT + TEXT)).build()));
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(0);
    }

    @Test
    public void notAllowedApps_areNotSent() {
        mHost.excluded.add(PKG);
        post(KEY);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(0);

        mHost.excluded.clear();
        mPlatform.appLocks.add(PKG);
        post(KEY);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(0);

        mPlatform.appLocks.clear();
        post(KEY);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(1);
    }

    @Test
    public void hideCodes_removesEachPossibleCode() {
        final String[] codes = {"482913", "482 913", "482-913", "48-29-13", "4 8 2 9", "1234",
                "4\u200B8\u200B2\u200B9", "4\u200D8\u200D2\u200D9", "482\u2013913", "G-482913",
                "\u0664\u0668\u0662\u0669", "\uFF14\uFF18\uFF12\uFF19", "a1b2c3", "X7K2", "7F3K9Q",
                "482/913", "4111 1111 1111 1111"};
        final String[] texts = {"%s", "Your code is %s.", "kode%s", "\u9A8C\u8BC1\u7801\u662F%s\uFF0C"};
        for (String code : codes) {
            for (String text : texts) {
                final String result = NotificationSummarizer.hideCodes(String.format(text, code));
                assertWithMessage(code + " in " + text).that(
                        result.codePoints().filter(Character::isDigit).count()).isAtMost(1);
            }
        }
    }

    @Test
    public void hideCodes_keepsOtherTexts() {
        for (String text : new String[] {"See you at 12:30", "at 1 pm, not 10", "10AM or 11PM",
                "3 people, 20 euros", "the 21st at 9", "from 10:15 to 11:45", "Zo\u00EB \uD83D\uDE42"}) {
            assertThat(NotificationSummarizer.hideCodes(text)).isEqualTo(text);
        }
    }

    @Test
    public void codeThatTheAssistantMissed_isNotSent() {
        post(record(KEY, chat(3, TEXT + " My code is 482913.")));
        waitQuiet();

        assertThat(mService.requests).hasSize(1);
        for (SummaryMessage message : mService.requests.get(0).messages) {
            assertThat(message.text).doesNotContain("482913");
            assertThat(message.text).contains("My code is \u2026.");
        }
    }

    @Test
    public void codeInOlderVersion_isNotSent() {
        final NotificationRecord r = record(KEY, chat(3, TEXT));
        when(r.hasSensitiveContent()).thenReturn(true);
        post(r);
        post(KEY);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(0);
    }

    @Test
    public void codeInVersionThatWasReplacedAtOnce_isNotSent() {
        final NotificationRecord first = record(KEY, chat(3, TEXT));
        final NotificationRecord second = record(KEY, chat(4, TEXT));
        when(first.hasSensitiveContent()).thenReturn(true);
        mHost.posted.put(KEY, second);
        mSummarizer.onChanged(first);
        mSummarizer.onChanged(second);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(0);
    }

    @Test
    public void changesWithoutEvent_areNotSent() {
        // The adjustment with the code is applied after its event.
        final NotificationRecord r = post(KEY);
        when(r.hasSensitiveContent()).thenReturn(true);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(0);

        // The event of the new version is still on its way.
        post("second");
        mHost.posted.put("second", record("second", chat(4, TEXT)));
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(0);
    }

    @Test
    public void lateAnswerOfAssistant_startsNewQuietTime() {
        final NotificationRecord r = record(KEY, chat(3, TEXT));
        when(r.hasAssistantAnswer()).thenReturn(false);
        post(r);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(0);

        when(r.hasAssistantAnswer()).thenReturn(true);
        mSummarizer.onChanged(r);
        assertThat(mPlatform.binds).isEqualTo(0);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(1);
    }

    @Test
    public void codeFoundWhileRunning_stopsRequest() {
        final NotificationRecord r = post(KEY);
        waitQuiet();
        final ISummaryCallback callback = mService.callback;

        when(r.hasSensitiveContent()).thenReturn(true);
        mSummarizer.onChanged(r);

        assertThat(mPlatform.connection).isNull();
        answer(callback, SUMMARY, 0);
        assertThat(mHost.summaries).isEmpty();
    }

    @Test
    public void request_hasOnlyTextsAndNames() {
        final Person user = new Person.Builder().setName("Me").setKey("me").build();
        final Notification.MessagingStyle style = new Notification.MessagingStyle(user)
                .setGroupConversation(true)
                .addMessage("old", 1, person("Bob"))
                .addMessage("mine", 2, user)
                .addMessage("also mine", 3, (Person) null)
                .addMessage(TEXT, 4, person("Alice"))
                .addMessage(" ", 5, person("Alice"))
                .addMessage(TEXT, 6, new Person.Builder().setKey("k").build())
                .addMessage(TEXT, 7, person("Bob"))
                .addMessage(TEXT, 8, person("\u200B"));
        post(record(KEY, build(style)));
        waitQuiet();

        final SummaryRequest request = mService.requests.get(0);
        assertThat(request.isGroup).isTrue();
        final List<String> lines = new ArrayList<>();
        for (SummaryMessage message : request.messages) {
            lines.add(message.sender + ":" + message.text + ":" + message.timeMs);
        }
        assertThat(lines).containsExactly("Bob:old:1", ":mine:2", ":also mine:3",
                "Alice:" + TEXT + ":4", "?:" + TEXT + ":6", "Bob:" + TEXT + ":7", "?:" + TEXT + ":8")
                .inOrder();
    }

    @Test
    public void request_hasLimits() {
        post(record("many", chat(NotificationSummarizer.MAX_MESSAGES + 5, "word word")));
        waitQuiet();
        assertThat(mService.requests.get(0).messages)
                .hasSize(NotificationSummarizer.MAX_MESSAGES);
        mService.answer(SUMMARY, 0);

        post(record("long", chat(20, "y".repeat(1500))));
        waitQuiet();
        int characters = 0;
        for (SummaryMessage message : mService.requests.get(1).messages) {
            characters += message.text.length();
        }
        assertThat(characters).isAtMost(NotificationSummarizer.MAX_CHARACTERS);
        assertThat(characters).isAtLeast(NotificationSummarizer.MAX_CHARACTERS - 1500);
    }

    // When

    @Test
    public void shortChats_areNotSent() {
        final String part = "z".repeat(NotificationSummarizer.MIN_CHARACTERS / 5);
        final Map<String, Notification> cases = new LinkedHashMap<>();
        cases.put("two messages", chat(NotificationSummarizer.MIN_MESSAGES - 1, TEXT + TEXT));
        cases.put("few characters", chat(4, part));
        cases.put("own answer", build(new Notification.MessagingStyle(person("Me"))
                .addMessage(TEXT, 1, person("Alice"))
                .addMessage(TEXT, 2, person("Alice"))
                .addMessage(TEXT, 3, person("Alice"))
                .addMessage("ok", 4, (Person) null)
                .addMessage(TEXT, 5, person("Alice"))));
        cases.forEach((name, notification) -> {
            post(record(name, notification));
            waitQuiet();
            assertWithMessage(name).that(mPlatform.binds).isEqualTo(0);
        });
        post(record("long enough", chat(5, part)));
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(1);
    }

    @Test
    public void deviceState_blocksStartAndStopsRequest() {
        final Map<String, Consumer<Boolean>> cases = new LinkedHashMap<>();
        cases.put("off", on -> mPlatform.isEnabled = !on);
        cases.put("no full user", on -> mPlatform.isFullUser = !on);
        cases.put("locked storage", on -> mPlatform.isUserUnlocked = !on);
        cases.put("Battery Saver", on -> mPlatform.isPowerSaveMode = on);
        cases.put("call", on -> mPlatform.isInCall = on);
        cases.put("hot", on -> mPlatform.isHot = on);
        cases.put("other user", on -> mPlatform.currentUser = on ? USER + 1 : USER);

        cases.forEach((name, set) -> {
            final int binds = mPlatform.binds;
            set.accept(true);
            final NotificationRecord r = post(name);
            waitQuiet();
            assertWithMessage(name).that(mPlatform.binds).isEqualTo(binds);

            set.accept(false);
            mSummarizer.handleScreenOff();
            waitQuiet();
            assertWithMessage(name).that(mPlatform.binds).isEqualTo(binds + 1);

            set.accept(true);
            mPlatform.advance(NotificationSummarizer.CHECK_MS);
            assertWithMessage(name).that(mPlatform.connection).isNull();
            set.accept(false);
            remove(r);
            mPlatform.advance(NotificationSummarizer.HOUR_MS);
        });
    }

    @Test
    public void screenOn_doesNotStart() {
        mPlatform.isInteractive = true;
        post(KEY);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(0);

        mPlatform.isInteractive = false;
        mSummarizer.handleScreenOff();
        mPlatform.advance(NotificationSummarizer.SCREEN_OFF_MS - 1);
        assertThat(mPlatform.binds).isEqualTo(0);
        mPlatform.advance(1);
        assertThat(mPlatform.binds).isEqualTo(1);
    }

    @Test
    public void screenOn_stopsOnlyWithoutLockScreen() {
        post(KEY);
        waitQuiet();
        mPlatform.isInteractive = true;
        mPlatform.isKeyguardLocked = true;
        mSummarizer.handleScreenOn();
        assertThat(mPlatform.connection).isNotNull();

        mPlatform.isKeyguardLocked = false;
        mSummarizer.handleScreenOn();
        assertThat(mPlatform.connection).isNull();
    }

    @Test
    public void unlock_stopsAndForgetsReadableChats() {
        post(KEY);
        post("second");
        waitQuiet();
        mSummarizer.handleUnlocked();
        assertThat(mPlatform.connection).isNull();

        mSummarizer.handleScreenOff();
        mPlatform.advance(NotificationSummarizer.HOUR_MS);
        assertThat(mPlatform.binds).isEqualTo(1);

        post("second");
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(2);
    }

    @Test
    public void userSwitch_stops() {
        post(KEY);
        waitQuiet();
        mPlatform.currentUser = USER + 1;
        mSummarizer.handleUserSwitched();
        assertThat(mPlatform.connection).isNull();
        assertThat(mPlatform.hasWakeLock).isFalse();
    }

    @Test
    public void newMessage_startsNewQuietTime() {
        post(KEY);
        mPlatform.advance(NotificationSummarizer.QUIET_MS - 1);
        post(KEY);
        mPlatform.advance(NotificationSummarizer.QUIET_MS - 1);
        assertThat(mPlatform.binds).isEqualTo(0);
        mPlatform.advance(1);
        assertThat(mPlatform.binds).isEqualTo(1);
    }

    @Test
    public void requests_runOneAtATime() {
        post(KEY);
        post("second");
        waitQuiet();
        post("third");
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(1);
        mService.answer(SUMMARY, 0);
        assertThat(mPlatform.binds).isEqualTo(2);
    }

    @Test
    public void chatLimit() {
        post(KEY);
        waitQuiet();
        mService.answer(SUMMARY, 0);
        post(KEY);
        mPlatform.advance(NotificationSummarizer.CHAT_INTERVAL_MS - 1);
        assertThat(mPlatform.binds).isEqualTo(1);
        mPlatform.advance(1);
        assertThat(mPlatform.binds).isEqualTo(2);
    }

    @Test
    public void chatLimit_staysAfterRemoval() {
        remove(post(KEY));
        final NotificationRecord r = post(KEY);
        waitQuiet();
        mService.answer(SUMMARY, 0);
        remove(r);
        post(KEY);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(1);
    }

    @Test
    public void hourLimit() {
        for (int i = 0; i <= NotificationSummarizer.MAX_PER_HOUR; i++) {
            post("chat" + i);
        }
        waitQuiet();
        for (int i = 0; i < NotificationSummarizer.MAX_PER_HOUR; i++) {
            mService.answer(SUMMARY, 0);
        }
        assertThat(mPlatform.binds).isEqualTo(NotificationSummarizer.MAX_PER_HOUR);
        mPlatform.advance(NotificationSummarizer.HOUR_MS);
        assertThat(mPlatform.binds).isEqualTo(NotificationSummarizer.MAX_PER_HOUR + 1);
    }

    // Results

    @Test
    public void newMessageWhileRunning_dropsSummary() {
        post(KEY);
        waitQuiet();
        final ISummaryCallback callback = mService.callback;
        post(KEY);
        assertThat(mPlatform.connection).isNull();
        answer(callback, SUMMARY, 0);
        assertThat(mHost.summaries).isEmpty();
    }

    @Test
    public void newMessageWithoutEvent_dropsSummary() {
        post(KEY);
        waitQuiet();
        // The event of the new version is still on its way.
        mHost.posted.put(KEY, record(KEY, chat(4, TEXT)));
        mService.answer(SUMMARY, 0);
        assertThat(mHost.summaries).isEmpty();
    }

    @Test
    public void removal_stops() {
        final NotificationRecord r = post(KEY);
        waitQuiet();
        remove(r);
        assertThat(mPlatform.connection).isNull();
        assertThat(mPlatform.hasWakeLock).isFalse();
    }

    @Test
    public void changesWhileRunning_dropSummary() {
        final Map<String, Consumer<NotificationRecord>> cases = new LinkedHashMap<>();
        cases.put("excluded", r -> mHost.excluded.add(PKG));
        cases.put("App Lock", r -> mPlatform.appLocks.add(PKG));
        cases.put("off", r -> mPlatform.isEnabled = false);
        cases.put("other user", r -> mPlatform.currentUser = USER + 1);
        cases.put("summary of the assistant", r -> when(r.getSummarization()).thenReturn("a"));
        cases.forEach((name, change) -> {
            final NotificationRecord r = post(name);
            mSummarizer.handleScreenOff();
            waitQuiet();
            assertWithMessage(name).that(mPlatform.connection).isNotNull();
            change.accept(r);
            mService.answer(SUMMARY, 0);
            assertWithMessage(name).that(mHost.summaries).isEmpty();
            mHost.excluded.clear();
            mPlatform.appLocks.clear();
            mPlatform.isEnabled = true;
            mPlatform.currentUser = USER;
            remove(r);
        });
    }

    @Test
    public void changeWhileServiceStarts_sendsNothing() {
        mPlatform.connectsAtOnce = false;
        post(KEY);
        waitQuiet();
        assertThat(mPlatform.binds).isEqualTo(1);
        mPlatform.appLocks.add(PKG);
        mPlatform.connection.onServiceConnected(SERVICE, mService);
        assertThat(mService.requests).isEmpty();
        assertThat(mPlatform.connection).isNull();
    }

    @Test
    public void error_isNotTriedAgain() {
        post(KEY);
        waitQuiet();
        mService.answer(null, 7);
        mPlatform.advance(24 * NotificationSummarizer.HOUR_MS);
        mSummarizer.handleScreenOff();
        mPlatform.advance(NotificationSummarizer.HOUR_MS);
        assertThat(mPlatform.binds).isEqualTo(1);
    }

    @Test
    public void error_delaysOtherChats() {
        post(KEY);
        waitQuiet();
        mService.answer(null, 7);
        post("second");
        mPlatform.advance(NotificationSummarizer.BACKOFF_MS - 1);
        assertThat(mPlatform.binds).isEqualTo(1);
        mPlatform.advance(1);
        assertThat(mPlatform.binds).isEqualTo(2);
    }

    @Test
    public void wrongKey_waitsForTheUser() {
        post(KEY);
        waitQuiet();
        mService.answer(null, 1);
        post("second");
        mPlatform.advance(NotificationSummarizer.LONG_BACKOFF_MS - 1);
        assertThat(mPlatform.binds).isEqualTo(1);

        mSummarizer.onPackagesChanged(new String[] {SERVICE.getPackageName()}, USER);
        assertThat(mPlatform.binds).isEqualTo(2);
    }

    @Test
    public void backoff() {
        final long minute = 60_000;
        final long[][] cases = {
                // error, failures, minutes
                {7, 1, 5}, {7, 2, 10}, {7, 3, 20}, {7, 5, 80}, {7, 6, 120}, {7, 99, 120},
                {-1, 1, 5}, {19, 1, 5},
                {1, 1, 720}, {2, 1, 720}, {3, 1, 720}, {4, 1, 720}, {8, 1, 720}, {12, 1, 720},
                {16, 1, 720}, {17, 1, 720},
        };
        for (long[] c : cases) {
            assertWithMessage("error " + c[0] + ", failures " + c[1])
                    .that(NotificationSummarizer.getBackoff((int) c[0], (int) c[1]))
                    .isEqualTo(c[2] * minute);
        }
    }

    @Test
    public void deathOfService_isAnError() {
        final List<Consumer<ServiceConnection>> deaths = List.of(
                c -> c.onServiceDisconnected(SERVICE),
                c -> c.onBindingDied(SERVICE),
                c -> c.onNullBinding(SERVICE));
        for (int i = 0; i < deaths.size(); i++) {
            // This also ends the wait after the last error.
            mSummarizer.onPackagesChanged(new String[] {SERVICE.getPackageName()}, USER);
            post("chat" + i);
            waitQuiet();
            assertThat(mPlatform.connection).isNotNull();

            deaths.get(i).accept(mPlatform.connection);
            assertThat(mPlatform.connection).isNull();
            assertThat(mPlatform.hasWakeLock).isFalse();
            assertThat(dump()).contains("lastError=-1");
            assertThat(dump()).contains("failures=1");
        }
    }

    @Test
    public void bindFails_isAnError() {
        mPlatform.canBind = false;
        post(KEY);
        waitQuiet();
        assertThat(mPlatform.connection).isNull();
        assertThat(mPlatform.hasWakeLock).isFalse();
        assertThat(dump()).contains("lastError=-1");
    }

    @Test
    public void timeLimit() {
        post(KEY);
        waitQuiet();
        mPlatform.advance(NotificationSummarizer.TIME_LIMIT_MS - 1);
        assertThat(mPlatform.connection).isNotNull();
        mPlatform.advance(1);
        assertThat(mPlatform.connection).isNull();
        assertThat(dump()).contains("lastError=-2");
    }

    @Test
    public void switchOff_removesSummaries() {
        post(KEY);
        waitQuiet();
        mPlatform.isEnabled = false;
        mSummarizer.onPackagesChanged(new String[] {"other", SERVICE.getPackageName()}, USER);
        assertThat(mPlatform.connection).isNull();
        assertThat(mHost.removedFor).containsExactly(USER);
    }

    @Test
    public void otherPackageChange_doesNothing() {
        mPlatform.isEnabled = false;
        mSummarizer.onPackagesChanged(new String[] {"other"}, USER);
        mSummarizer.onPackagesChanged(null, USER);
        assertThat(mHost.removedFor).isEmpty();
    }

    @Test
    public void clean() {
        final String[][] cases = {
                {SUMMARY, SUMMARY},
                {"  a\nb\t c ", "a b c"},
                {"safe\u202Eevil\u0000", "safe evil"},
                // The joiners are part of some scripts and emoji.
                {"a\u200Db", "a\u200Db"},
                {"", null}, {null, null}, {"...", null},
                {"a".repeat(NotificationSummarizer.MAX_SUMMARY + 1), null},
        };
        for (String[] c : cases) {
            assertThat(NotificationSummarizer.clean(c[0])).isEqualTo(c[1]);
        }
    }

    @Test
    public void dump_hasNoContent() {
        final Notification.MessagingStyle style = new Notification.MessagingStyle(person("Me"))
                .addMessage("Secret1 " + TEXT, 1, person("SecretName"))
                .addMessage("Secret2 " + TEXT, 2, person("SecretName"))
                .addMessage("Secret3 " + TEXT, 3, person("SecretName"));
        post(record("SecretKey", build(style)));
        assertThat(dump()).doesNotContain("Secret");
        waitQuiet();
        assertThat(dump()).doesNotContain("Secret");
        mService.answer("Secret summary", 0);
        assertThat(dump()).doesNotContain("Secret");
        assertThat(dump()).contains("summaries=1");
    }

    private String dump() {
        final StringWriter text = new StringWriter();
        final PrintWriter writer = new PrintWriter(text);
        mSummarizer.dump(writer, "");
        writer.flush();
        return text.toString();
    }

    private void waitQuiet() {
        mPlatform.advance(NotificationSummarizer.QUIET_MS);
    }

    private NotificationRecord post(String key) {
        final NotificationRecord r = record(key, chat(3, TEXT));
        post(r);
        return r;
    }

    private void post(NotificationRecord r) {
        mHost.posted.put(r.getKey(), r);
        mSummarizer.onChanged(r);
    }

    private void remove(NotificationRecord r) {
        mHost.posted.remove(r.getKey());
        mSummarizer.onRemoved(r);
    }

    private static Person person(String name) {
        return new Person.Builder().setName(name).build();
    }

    private Notification chat(int messages, String text) {
        final Notification.MessagingStyle style = new Notification.MessagingStyle(person("Me"));
        for (int i = 0; i < messages; i++) {
            style.addMessage(text, i, person("Alice"));
        }
        return build(style, messages);
    }

    private Notification build(Notification.MessagingStyle style) {
        return build(style, 0);
    }

    private Notification build(Notification.MessagingStyle style, int messages) {
        final Notification n =
                new Notification.Builder(mContext, "channel").setStyle(style).build();
        if (messages > Notification.MessagingStyle.MAXIMUM_RETAINED_MESSAGES) {
            // The builder keeps only some of them, but an app can write the bundle itself.
            final Parcelable[] all = new Parcelable[messages];
            final Parcelable first =
                    n.extras.getParcelableArray(Notification.EXTRA_MESSAGES)[0];
            Arrays.fill(all, first);
            n.extras.putParcelableArray(Notification.EXTRA_MESSAGES, all);
        }
        return n;
    }

    /** A record that has passed all checks. */
    private static NotificationRecord record(String key, Notification n) {
        final StatusBarNotification sbn = mock(StatusBarNotification.class);
        when(sbn.getPackageName()).thenReturn(PKG);
        final NotificationRecord r = mock(NotificationRecord.class);
        when(r.getKey()).thenReturn(key);
        when(r.getSbn()).thenReturn(sbn);
        when(r.getNotification()).thenReturn(n);
        when(r.getUserId()).thenReturn(USER);
        when(r.getChannel()).thenReturn(new NotificationChannel("channel", "name",
                NotificationManager.IMPORTANCE_DEFAULT));
        when(r.isConversation()).thenReturn(true);
        when(r.hasAssistantAnswer()).thenReturn(true);
        when(r.hasAdjustment(anyString())).thenReturn(false);
        when(r.getOriginalChannelVisibility())
                .thenReturn(NotificationManager.VISIBILITY_NO_OVERRIDE);
        when(r.getPackageVisibilityOverride())
                .thenReturn(NotificationManager.VISIBILITY_NO_OVERRIDE);
        return r;
    }

    private static void answer(ISummaryCallback callback, String summary, int error) {
        try {
            callback.onResult(summary, error);
        } catch (RemoteException e) {
            throw new AssertionError(e);
        }
    }

    private static final class FakeHost implements NotificationSummarizer.Host {
        final Map<String, NotificationRecord> posted = new HashMap<>();
        final Map<NotificationRecord, String> summaries = new HashMap<>();
        final Set<String> excluded = new HashSet<>();
        final List<Integer> removedFor = new ArrayList<>();

        @Override
        public NotificationRecord getPostedLocked(String key) {
            return posted.get(key);
        }

        @Override
        public boolean isAllowedForPackage(int userId, String pkg) {
            return !excluded.contains(pkg);
        }

        @Override
        public void applySummaryLocked(NotificationRecord r, String summary) {
            summaries.put(r, summary);
        }

        @Override
        public void removeSummaries(int userId) {
            removedFor.add(userId);
        }
    }

    private static final class FakeService extends ISummaryService.Stub {
        final List<SummaryRequest> requests = new ArrayList<>();
        ISummaryCallback callback;

        @Override
        public void summarize(SummaryRequest request, ISummaryCallback callback) {
            requests.add(request);
            this.callback = callback;
        }

        void answer(String summary, int error) {
            NotificationSummarizerTest.answer(callback, summary, error);
        }
    }

    private final class FakePlatform implements NotificationSummarizer.Platform {
        private record Task(Runnable action, long time) {}

        final Set<String> appLocks = new HashSet<>();
        private final List<Task> mTasks = new ArrayList<>();
        private Task mAlarm;
        private long mNow = 1_000_000;

        boolean isEnabled = true;
        boolean isFullUser = true;
        boolean isUserUnlocked = true;
        boolean isInteractive = true;
        boolean isKeyguardLocked = true;
        boolean isPowerSaveMode;
        boolean isInCall;
        boolean isHot;
        boolean canBind = true;
        boolean connectsAtOnce = true;
        boolean hasWakeLock;
        int currentUser = USER;
        int binds;
        ServiceConnection connection;

        @Override
        public void post(Runnable action) {
            action.run();
        }

        @Override
        public void postDelayed(Runnable action, long delay) {
            mTasks.add(new Task(action, mNow + delay));
        }

        @Override
        public void removeCallbacks(Runnable action) {
            mTasks.removeIf(task -> task.action == action);
        }

        /** Runs everything that is due, in the order of time. */
        void advance(long millis) {
            final long end = mNow + millis;
            while (true) {
                Task next = mAlarm;
                for (Task task : mTasks) {
                    if (next == null || task.time < next.time) next = task;
                }
                if (next == null || next.time > end) break;
                mNow = Math.max(mNow, next.time);
                if (next == mAlarm) mAlarm = null;
                mTasks.remove(next);
                next.action.run();
            }
            mNow = end;
        }

        @Override
        public void registerEvents(NotificationSummarizer summarizer) {}

        @Override
        public boolean isServiceEnabled(int userId) {
            return isEnabled;
        }

        @Override
        public int getCurrentUser() {
            return currentUser;
        }

        @Override
        public boolean isFullUser(int userId) {
            return isFullUser;
        }

        @Override
        public boolean isUserUnlocked(int userId) {
            return isUserUnlocked;
        }

        @Override
        public boolean isAppLockEnabled(String pkg, int userId) {
            return appLocks.contains(pkg);
        }

        @Override
        public boolean isInteractive() {
            return isInteractive;
        }

        @Override
        public boolean isKeyguardLocked() {
            return isKeyguardLocked;
        }

        @Override
        public boolean isPowerSaveMode() {
            return isPowerSaveMode;
        }

        @Override
        public boolean isInCall() {
            return isInCall;
        }

        @Override
        public boolean isHot() {
            return isHot;
        }

        @Override
        public long now() {
            return mNow;
        }

        @Override
        public void setAlarm(long time, Runnable action) {
            mAlarm = new Task(action, time);
        }

        @Override
        public void cancelAlarm() {
            mAlarm = null;
        }

        @Override
        public void acquireWakeLock(long limit) {
            hasWakeLock = true;
        }

        @Override
        public void releaseWakeLock() {
            hasWakeLock = false;
        }

        @Override
        public boolean bind(ServiceConnection connection, int userId) {
            binds++;
            this.connection = connection;
            if (canBind && connectsAtOnce) {
                connection.onServiceConnected(SERVICE, (IBinder) mService);
            }
            return canBind;
        }

        @Override
        public void unbind(ServiceConnection connection) {
            assertThat(connection).isSameInstanceAs(this.connection);
            this.connection = null;
        }
    }
}
