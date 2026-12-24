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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.LocaleList;
import android.service.notification.Adjustment;
import android.service.notification.StatusBarNotification;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** The clock is on Wednesday, 23 December 2026, 9:00. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class NotificationDateActionsTest {
    private static final int USER = 10;
    private static final String PKG = "com.example.chat";
    private static final String KEY = "key";
    private static final String DINNER = "Dinner on Friday at 7 pm?";
    private static final ZonedDateTime NOW =
            ZonedDateTime.of(2026, 12, 23, 9, 0, 0, 0, ZoneOffset.UTC);
    private static final long TIME = NOW.minusMinutes(5).toInstant().toEpochMilli();
    private static final ComponentName PAGE =
            new ComponentName("com.helluva.summaries", "com.helluva.summaries.AppointmentActivity");

    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final Object mLock = new Object();
    private final FakeHost mHost = new FakeHost();
    private final FakePlatform mPlatform = new FakePlatform();
    private NotificationDateActions mActions;

    @Before
    public void setUp() {
        mActions = new NotificationDateActions(mLock, mHost, mPlatform, PAGE);
    }

    @Test
    public void chatWithDate_getsButton() {
        final NotificationRecord r = post(KEY, DINNER);

        assertThat(mHost.actions.get(r).title.toString()).isEqualTo("event");
        assertThat(mHost.changes).isEqualTo(1);
        assertThat(mPlatform.opened).isEmpty();
    }

    @Test
    public void chatWithOnlyTime_getsAlarm() {
        assertThat(mHost.actions.get(post(KEY, "at 3 pm")).title.toString()).isEqualTo("alarm");
    }

    @Test
    public void otherChats_getNoButton() {
        for (String text : new String[] {"How are you?", "Yesterday at 3 pm", "It costs 12.50",
                "Your code 482913 is valid until tomorrow", "tomorrow, my number is 0170 1234567"}) {
            assertWithMessage(text).that(mHost.actions.get(post(KEY, text))).isNull();
        }
        assertThat(mHost.changes).isEqualTo(0);
    }

    @Test
    public void notAllowedNotifications_getNoButton() {
        final Map<String, Consumer<NotificationRecord>> cases = new LinkedHashMap<>();
        cases.put("no conversation", r -> when(r.isConversation()).thenReturn(false));
        cases.put("sensitive", r -> when(r.hasSensitiveContent()).thenReturn(true));
        cases.put("sensitive answer not applied", r ->
                when(r.hasAdjustment(Adjustment.KEY_SENSITIVE_CONTENT)).thenReturn(true));
        cases.put("hidden", r -> when(r.isHidden()).thenReturn(true));
        cases.put("local only", r -> r.getNotification().flags |= Notification.FLAG_LOCAL_ONLY);
        cases.put("secret", r -> r.getNotification().visibility = Notification.VISIBILITY_SECRET);
        cases.put("secret channel", r ->
                r.getChannel().setLockscreenVisibility(Notification.VISIBILITY_SECRET));
        cases.put("profile or other user", r -> when(r.getUserId()).thenReturn(USER + 1));
        cases.put("other style", r -> {
            final Notification n = new Notification.Builder(mContext, "channel")
                    .setStyle(new Notification.BigTextStyle().bigText(DINNER)).build();
            when(r.getNotification()).thenReturn(n);
        });
        cases.forEach((name, change) -> {
            final NotificationRecord r = record(name, chat(DINNER));
            change.accept(r);
            post(r);
            assertWithMessage(name).that(mHost.actions.get(r)).isNull();
        });
        // The same steps work without the change, and without an answer of the assistant.
        final NotificationRecord r = record("allowed", chat(DINNER));
        when(r.hasAssistantAnswer()).thenReturn(false);
        post(r);
        assertThat(mHost.actions.get(r)).isNotNull();
    }

    @Test
    public void notAllowedApps_getNoButton() {
        mHost.excluded.add(PKG);
        assertThat(mHost.actions.get(post(KEY, DINNER))).isNull();
        mHost.excluded.clear();
        mPlatform.appLocks.add(PKG);
        assertThat(mHost.actions.get(post(KEY, DINNER))).isNull();
        mPlatform.appLocks.clear();
        mPlatform.isFullUser = false;
        assertThat(mHost.actions.get(post(KEY, DINNER))).isNull();
        mPlatform.isFullUser = true;
        assertThat(mHost.actions.get(post(KEY, DINNER))).isNotNull();
    }

    @Test
    public void switchAddsAndRemovesButtons() {
        mPlatform.isEnabled = false;
        final NotificationRecord r = post(KEY, DINNER);
        assertThat(mHost.actions.get(r)).isNull();

        mPlatform.isEnabled = true;
        mActions.onPackagesChanged(new String[] {"other"}, USER);
        assertThat(mHost.actions.get(r)).isNull();
        mActions.onPackagesChanged(new String[] {PAGE.getPackageName()}, USER);
        assertThat(mHost.actions.get(r)).isNotNull();

        mPlatform.isEnabled = false;
        mActions.onPackagesChanged(new String[] {PAGE.getPackageName()}, USER);
        assertThat(mHost.actions.get(r)).isNull();
    }

    @Test
    public void codeFoundLater_removesButton() {
        final NotificationRecord r = post(KEY, DINNER);
        when(r.hasSensitiveContent()).thenReturn(true);
        mActions.onChanged(r);
        assertThat(mHost.actions.get(r)).isNull();
        // The code can still be in the messages of the next version.
        assertThat(mHost.actions.get(post(KEY, DINNER))).isNull();
    }

    @Test
    public void codeInVersionThatWasReplacedAtOnce_removesButton() {
        final NotificationRecord first = record(KEY, chat(DINNER));
        final NotificationRecord second = record(KEY, chat(DINNER));
        when(first.hasSensitiveContent()).thenReturn(true);
        mHost.posted.put(KEY, second);
        mActions.onChanged(first);
        mActions.onChanged(second);
        assertThat(mHost.actions.get(second)).isNull();
    }

    @Test
    public void changeOfRules_removesButton() {
        final NotificationRecord r = post(KEY, DINNER);
        mHost.excluded.add(PKG);
        mActions.onRulesChanged();
        assertThat(mHost.actions.get(r)).isNull();
    }

    @Test
    public void planThatIsOver_losesButton() {
        final NotificationRecord r = post(KEY, "Back in 10 minutes");
        assertThat(mPlatform.delay).isEqualTo(5 * 60_000);
        assertThat(mHost.actions.get(r)).isNotNull();

        mPlatform.now = NOW.plusMinutes(5);
        mPlatform.delayed.run();
        assertThat(mHost.actions.get(r)).isNull();
        assertThat(mPlatform.delayed).isNull();
    }

    @Test
    public void removal_stopsCheck() {
        final NotificationRecord r = post(KEY, DINNER);
        assertThat(mPlatform.delayed).isNotNull();
        mActions.onRemoved(r);
        assertThat(mPlatform.delayed).isNull();
    }

    @Test
    public void longTime_getsEvent() {
        assertThat(mHost.actions.get(post(KEY, "Call me in 30 hours")).title.toString())
                .isEqualTo("event");
    }

    @Test
    public void ownAnswer_endsPlan() {
        final Notification n = build(new Notification.MessagingStyle(person("Me"))
                .addMessage(DINNER, TIME, person("Alice"))
                .addMessage("Yes!", TIME + 1, (Person) null)
                .addMessage("Great", TIME + 2, person("Alice")));
        final NotificationRecord r = record(KEY, n);
        post(r);
        assertThat(mHost.actions.get(r)).isNull();
    }

    @Test
    public void tap_opensPageWithSafeMessage() {
        post(record(KEY, build(new Notification.MessagingStyle(person("Me"))
                .setGroupConversation(true)
                .setConversationTitle("Lake trip")
                .addMessage("My code is 482913", TIME, person("Bob"))
                .addMessage("Din\u200Bner on Friday at 7 pm?", TIME + 1, person("Alice"))
                .addMessage("ok", TIME + 2, person("Bob")))));
        mActions.handleTap("0");

        final Intent page = mPlatform.opened.get(0);
        assertThat(page.getComponent()).isEqualTo(PAGE);
        assertThat(page.getStringExtra(NotificationDateActions.EXTRA_CHAT)).isEqualTo("Lake trip");
        assertThat(page.getStringExtra(NotificationDateActions.EXTRA_SENDER)).isEqualTo("Alice");
        assertThat(page.getStringExtra(NotificationDateActions.EXTRA_TEXT)).isEqualTo(DINNER);
        assertThat(page.getLongExtra(NotificationDateActions.EXTRA_TIME, 0)).isEqualTo(TIME + 1);
        assertThat(page.getBooleanExtra(NotificationDateActions.EXTRA_IS_ALARM, true)).isFalse();
        assertThat(page.getExtras().size()).isEqualTo(7);
        // The code is not in the messages around it.
        assertThat(textsOf(page, NotificationDateActions.EXTRA_BEFORE))
                .containsExactly("Bob: My code is \u2026");
        assertThat(textsOf(page, NotificationDateActions.EXTRA_AFTER))
                .containsExactly("Bob: ok");
        assertThat(mPlatform.goneMessages).isEqualTo(0);
    }

    @Test
    public void tap_givesNearestMessagesOnBothSides() {
        final Notification.MessagingStyle style = new Notification.MessagingStyle(person("Me"));
        for (int i = 0; i < 12; i++) style.addMessage("a" + i, TIME + i, person("Bob"));
        style.addMessage("Where?", TIME + 12, (Person) null);
        style.addMessage(DINNER, TIME + 13, person("Alice"));
        for (int i = 0; i < 12; i++) style.addMessage("b" + i, TIME + 14 + i, person(""));
        post(record(KEY, build(style)));
        mActions.handleTap("0");

        final Intent page = mPlatform.opened.get(0);
        final List<String> before = textsOf(page, NotificationDateActions.EXTRA_BEFORE);
        final List<String> after = textsOf(page, NotificationDateActions.EXTRA_AFTER);
        assertThat(before).hasSize(NotificationDateActions.MAX_AROUND);
        assertThat(before.get(0)).isEqualTo("Bob: a5");
        assertThat(before.get(7)).isEqualTo(": Where?");
        assertThat(after).hasSize(NotificationDateActions.MAX_AROUND);
        assertThat(after.get(0)).isEqualTo("?: b0");
        final Bundle[] bundles = page.getParcelableArrayExtra(
                NotificationDateActions.EXTRA_AFTER, Bundle.class);
        assertThat(bundles[0].getLong(NotificationDateActions.EXTRA_TIME)).isEqualTo(TIME + 14);
    }

    @Test
    public void codesAndNumbersAroundTheDate_areHidden() {
        post(record(KEY, build(new Notification.MessagingStyle(person("Me"))
                .addMessage("Friday at 7 pm, code 482:913", TIME, person("+49 170 1234567"))
                .addMessage("4 8 2 9 pm", TIME + 1, (Person) null)
                .addMessage("See you on Friday at 1 pm", TIME + 2, person("Alice")))));
        mActions.handleTap("0");
        final String all = textsOf(mPlatform.opened.get(0), NotificationDateActions.EXTRA_BEFORE)
                .toString();
        for (String part : new String[] {"482", "913", "170", "123", "8 2"}) {
            assertWithMessage(part).that(all).doesNotContain(part);
        }
    }

    @Test
    public void personWithoutVisibleName_isNotTheUser() {
        post(record(KEY, build(new Notification.MessagingStyle(person("Me"))
                .addMessage("hi", TIME, person("\u200B"))
                .addMessage(DINNER, TIME + 1, person(" ")))));
        mActions.handleTap("0");
        final Intent page = mPlatform.opened.get(0);
        assertThat(textsOf(page, NotificationDateActions.EXTRA_BEFORE)).containsExactly("?: hi");
        assertThat(page.getStringExtra(NotificationDateActions.EXTRA_SENDER)).isEqualTo("?");
        assertThat(page.getStringExtra(NotificationDateActions.EXTRA_CHAT)).isEmpty();
    }

    private static List<String> textsOf(Intent page, String extra) {
        final List<String> result = new ArrayList<>();
        for (Bundle b : page.getParcelableArrayExtra(extra, Bundle.class)) {
            result.add(b.getString(NotificationDateActions.EXTRA_SENDER) + ": "
                    + b.getString(NotificationDateActions.EXTRA_TEXT));
        }
        return result;
    }

    @Test
    public void numberAsName_isHidden() {
        final NotificationRecord r = record(KEY, build(new Notification.MessagingStyle(person("Me"))
                .addMessage(DINNER, TIME, person("+49 170 1234567"))));
        post(r);
        mActions.handleTap("0");
        for (String extra : new String[] {NotificationDateActions.EXTRA_CHAT,
                NotificationDateActions.EXTRA_SENDER}) {
            assertThat(mPlatform.opened.get(0).getStringExtra(extra)).doesNotContain("170");
        }
    }

    @Test
    public void newVersion_keepsButtonOfSameMessage() {
        final NotificationRecord first = post(KEY, DINNER);
        final NotificationRecord second = record(KEY, build(
                new Notification.MessagingStyle(person("Me"))
                        .addMessage(DINNER, TIME, person("Alice"))
                        .addMessage("What do you think?", TIME + 1, person("Alice"))));
        post(second);
        assertThat(mHost.actions.get(second)).isSameInstanceAs(mHost.actions.get(first));
    }

    @Test
    public void tapOnOlderButton_opensItsMessage() {
        post(KEY, DINNER);
        post(record(KEY, build(new Notification.MessagingStyle(person("Me"))
                .addMessage(DINNER, TIME, person("Alice"))
                .addMessage("Or lunch on Sunday at 1 pm?", TIME + 1, person("Alice")))));
        mActions.handleTap("0");
        mActions.handleTap("1");

        assertThat(mPlatform.opened.get(0).getStringExtra(NotificationDateActions.EXTRA_TEXT))
                .isEqualTo(DINNER);
        assertThat(mPlatform.opened.get(1).getStringExtra(NotificationDateActions.EXTRA_TEXT))
                .isEqualTo("Or lunch on Sunday at 1 pm?");
    }

    @Test
    public void manyDates_keepOnlyNewestButtons() {
        for (int i = 0; i <= NotificationDateActions.MAX_BUTTONS; i++) {
            post(record(KEY, build(new Notification.MessagingStyle(person("Me"))
                    .addMessage(DINNER, TIME + i, person("Alice")))));
        }
        mActions.handleTap("0");
        assertThat(mPlatform.goneMessages).isEqualTo(1);
        mActions.handleTap(String.valueOf(NotificationDateActions.MAX_BUTTONS));
        assertThat(mPlatform.opened).hasSize(1);
    }

    @Test
    public void tapChecksRulesAgain() {
        final Map<String, Runnable> cases = new LinkedHashMap<>();
        final NotificationRecord r = post(KEY, DINNER);
        cases.put("App Lock", () -> mPlatform.appLocks.add(PKG));
        cases.put("excluded", () -> {
            mPlatform.appLocks.clear();
            mHost.excluded.add(PKG);
        });
        cases.put("switch", () -> {
            mHost.excluded.clear();
            mPlatform.isEnabled = false;
        });
        cases.put("other user", () -> {
            mPlatform.isEnabled = true;
            mPlatform.currentUser = USER + 1;
        });
        cases.put("sensitive", () -> {
            mPlatform.currentUser = USER;
            when(r.hasSensitiveContent()).thenReturn(true);
        });
        cases.forEach((name, change) -> {
            change.run();
            mActions.handleTap("0");
            assertWithMessage(name).that(mPlatform.opened).isEmpty();
        });
        assertThat(mPlatform.goneMessages).isEqualTo(cases.size());
        when(r.hasSensitiveContent()).thenReturn(false);
        mActions.handleTap("0");
        assertThat(mPlatform.opened).hasSize(1);
    }

    @Test
    public void tapAfterMessageOrChatIsGone_saysIt() {
        final NotificationRecord r = post(KEY, "Hello");
        mActions.handleTap("unknown");
        post(KEY, DINNER);
        final NotificationRecord edited = post(KEY, "Dinner is off");
        mActions.handleTap("0");
        post(KEY, DINNER);
        mHost.posted.remove(KEY);
        mActions.handleTap("1");
        assertThat(mPlatform.goneMessages).isEqualTo(3);
        assertThat(mPlatform.opened).isEmpty();
        assertThat(mHost.actions.get(edited)).isNull();
        assertThat(mHost.actions.get(r)).isNull();
    }

    @Test
    public void removal_forgetsChatButNotNewerVersion() {
        final NotificationRecord old = post(KEY, DINNER);
        post(KEY, DINNER);
        mActions.onRemoved(old);
        assertThat(dump()).contains("chats=1");
        mActions.onRemoved(mHost.posted.get(KEY));
        assertThat(dump()).contains("chats=0");
    }

    @Test
    public void languageChange_changesFinder() {
        assertThat(mHost.actions.get(post(KEY, "Essen am Freitag um 19 Uhr"))).isNull();
        mPlatform.locales = LocaleList.forLanguageTags("de-DE");
        assertThat(mHost.actions.get(post(KEY, "Essen am Freitag um 19 Uhr"))).isNotNull();
    }

    @Test
    public void dump_hasNoText() {
        post(KEY, DINNER);
        mActions.handleTap("0");
        assertThat(dump()).doesNotContain("Dinner");
        assertThat(dump()).doesNotContain("Alice");
        assertThat(dump()).contains("opened=1");
    }

    private String dump() {
        final StringWriter text = new StringWriter();
        final PrintWriter writer = new PrintWriter(text);
        mActions.dump(writer, "");
        writer.flush();
        return text.toString();
    }

    private NotificationRecord post(String key, String text) {
        final NotificationRecord r = record(key, chat(text));
        post(r);
        return r;
    }

    private void post(NotificationRecord r) {
        mHost.posted.put(r.getKey(), r);
        mActions.onChanged(r);
    }

    private Notification chat(String text) {
        return build(new Notification.MessagingStyle(person("Me"))
                .addMessage(text, TIME, person("Alice")));
    }

    private Notification build(Notification.MessagingStyle style) {
        return new Notification.Builder(mContext, "channel").setStyle(style).build();
    }

    private static Person person(String name) {
        return new Person.Builder().setName(name).build();
    }

    /** A record that has passed all checks. */
    private NotificationRecord record(String key, Notification n) {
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
        when(r.getDateAction()).thenAnswer(call -> mHost.actions.get(r));
        doAnswer(call -> mHost.actions.put(r, call.getArgument(0)))
                .when(r).setDateAction(any());
        return r;
    }

    private static final class FakeHost implements NotificationDateActions.Host {
        final Map<String, NotificationRecord> posted = new HashMap<>();
        final Map<NotificationRecord, Notification.Action> actions = new HashMap<>();
        final Set<String> excluded = new HashSet<>();
        int changes;

        @Override
        public NotificationRecord getPostedLocked(String key) {
            return posted.get(key);
        }

        @Override
        public List<NotificationRecord> getAllPostedLocked() {
            return new ArrayList<>(posted.values());
        }

        @Override
        public boolean isAllowedForPackage(int userId, String pkg) {
            return !excluded.contains(pkg);
        }

        @Override
        public void onActionChangedLocked() {
            changes++;
        }
    }

    private static final class FakePlatform implements NotificationDateActions.Platform {
        final Set<String> appLocks = new HashSet<>();
        final List<Intent> opened = new ArrayList<>();
        LocaleList locales = LocaleList.forLanguageTags("en-US");
        boolean isEnabled = true;
        boolean isFullUser = true;
        int currentUser = USER;
        int goneMessages;
        ZonedDateTime now = NOW;
        Runnable delayed;
        long delay;
        private int mNextId;

        @Override
        public void post(Runnable action) {
            action.run();
        }

        @Override
        public void postDelayed(Runnable action, long delay) {
            delayed = action;
            this.delay = delay;
        }

        @Override
        public void removeCallbacks(Runnable action) {
            if (delayed == action) delayed = null;
        }

        @Override
        public void registerEvents(NotificationDateActions actions) {}

        @Override
        public boolean isPageEnabled(int userId) {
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
        public boolean isAppLockEnabled(String pkg, int userId) {
            return appLocks.contains(pkg);
        }

        @Override
        public LocaleList getLocales() {
            return locales;
        }

        @Override
        public ZonedDateTime now() {
            return now;
        }

        @Override
        public String createId() {
            return String.valueOf(mNextId++);
        }

        @Override
        public Notification.Action createAction(String id, boolean isAlarm) {
            return new Notification.Action.Builder(null, isAlarm ? "alarm" : "event",
                    (PendingIntent) null).build();
        }

        @Override
        public void open(Intent page, int userId) {
            assertThat(userId).isEqualTo(USER);
            opened.add(page);
        }

        @Override
        public void showGone() {
            goneMessages++;
        }
    }
}
