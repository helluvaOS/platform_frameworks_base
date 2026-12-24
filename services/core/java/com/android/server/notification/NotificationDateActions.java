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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.ActivityManagerInternal;
import android.app.AppLockInternal;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Person;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.graphics.drawable.Icon;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.LocaleList;
import android.os.RemoteException;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Slog;
import android.widget.Toast;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.UiThread;
import com.android.server.pm.UserManagerInternal;

import com.helluva.summaries.dates.ChatDate;
import com.helluva.summaries.dates.ChatDates;
import com.helluva.summaries.dates.SystemDateFinder;

import java.io.PrintWriter;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Adds a button to the notification of a chat with a date or a time. A tap opens the page in
 * {@code config_notificationDateActivity}, where the user can make an event or an alarm.
 *
 * <p>The app of the page enables this component while the user wants the buttons. This state is the
 * only switch.
 *
 * <p>The finder runs here, so no text leaves the system before the tap. The button has only a
 * random number. After the tap, the rules are checked again, and the page gets the message and
 * those around it, without texts that can be a one-time code. Do not log or dump texts and names.
 *
 * <p>Except for the methods that only post, everything runs on the handler.
 */
final class NotificationDateActions {
    private static final String TAG = "NotificationDateActions";
    private static final String ACTION_OPEN = "com.android.server.notification.OPEN_DATE";

    // The names are those of AppointmentActivity in the app.
    @VisibleForTesting static final String EXTRA_CHAT = "com.helluva.summaries.extra.CHAT";
    @VisibleForTesting static final String EXTRA_SENDER = "com.helluva.summaries.extra.SENDER";
    @VisibleForTesting static final String EXTRA_TEXT = "com.helluva.summaries.extra.TEXT";
    @VisibleForTesting static final String EXTRA_TIME = "com.helluva.summaries.extra.TIME";
    @VisibleForTesting static final String EXTRA_IS_ALARM = "com.helluva.summaries.extra.IS_ALARM";

    /** Bundles with a sender, a text and a time, the oldest first. The user has no name. */
    @VisibleForTesting static final String EXTRA_BEFORE = "com.helluva.summaries.extra.BEFORE";
    @VisibleForTesting static final String EXTRA_AFTER = "com.helluva.summaries.extra.AFTER";

    /** Only in our buttons. SystemUI sends the button back after a tap. */
    private static final String EXTRA_IS_DATE_ACTION =
            "com.android.server.notification.extra.IS_DATE_ACTION";

    /** The newest messages of a chat. An older plan is rarely open. */
    @VisibleForTesting static final int MAX_MESSAGES = 25;
    /** The messages on each side of the one with the date. A model of the user can read them. */
    @VisibleForTesting static final int MAX_AROUND = 8;
    private static final int MAX_NAME = 100;
    @VisibleForTesting static final long MIN_CHECK_MS = 1_000;
    /** A tap can still come for the button of an older version, because it waits for the unlock. */
    @VisibleForTesting static final int MAX_BUTTONS = 3;

    private final Object mNotificationLock;
    private final Host mHost;
    private final Platform mPlatform;
    private final ComponentName mPage;

    private final ArrayMap<String, Chat> mChats = new ArrayMap<>();
    @Nullable private LocaleList mLocales;
    @Nullable private ZoneId mZone;
    @Nullable private ChatDates mDates;

    // For the dump
    private int mButtons;
    private int mOpened;
    private int mGone;

    /** What this class needs from {@link NotificationManagerService}. */
    interface Host {
        @Nullable NotificationRecord getPostedLocked(String key);

        List<NotificationRecord> getAllPostedLocked();

        /** False if the user excluded the app. */
        boolean isAllowedForPackage(@UserIdInt int userId, String pkg);

        void onActionChangedLocked();
    }

    private static final class Chat {
        NotificationRecord record;
        /** An older version had a one-time code, and it can still be in the messages. */
        boolean wasSensitive;
        /** The newest is the last one. */
        final ArrayDeque<Button> buttons = new ArrayDeque<>();
        /**
         * The results for the messages of the last check. An app often posts the same messages
         * again, and a long chat is much work.
         */
        Map<Message, Optional<ChatDate>> dates = new HashMap<>();
        /** The languages and the zone of these results */
        @Nullable ChatDates finder;
        /** Checks the chat again when the plan is over. */
        @Nullable Runnable check;
    }

    /** The message has no ID, but its time and its sender find it again in a newer version. */
    private record Button(String id, long time, String sender, boolean isAlarm,
            Notification.Action action) {
        boolean isFor(Message message) {
            return time == message.time && sender.equals(message.sender);
        }
    }

    private record Message(String text, long time, String sender, boolean isFromUser) {}

    /** A message with a date. */
    private record Match(Message message, ChatDate date) {}

    NotificationDateActions(Object notificationLock, Host host, Platform platform,
            ComponentName page) {
        mNotificationLock = notificationLock;
        mHost = host;
        mPlatform = platform;
        mPage = page;
        platform.registerEvents(this);
    }

    /** Returns null if this device has no page for dates. */
    @Nullable
    static NotificationDateActions create(Context context, IPackageManager pm, Object lock,
            Handler handler, Host host) {
        final ComponentName page = ComponentName.unflattenFromString(
                context.getString(R.string.config_notificationDateActivity));
        if (page == null) return null;
        final SystemPlatform platform = new SystemPlatform(context, pm, handler, page);
        if (!platform.isSystemApp(page.getPackageName())) {
            Slog.w(TAG, "The app for dates is not a system app");
            return null;
        }
        return new NotificationDateActions(lock, host, platform, page);
    }

    /** If SystemUI got this action from here. Nobody else may have its PendingIntent. */
    static boolean isDateAction(@Nullable Notification.Action action) {
        return action != null && action.getExtras().getBoolean(EXTRA_IS_DATE_ACTION);
    }

    /**
     * A new version of the notification, or a new answer of the assistant for this version. The
     * caller has the lock.
     */
    void onChanged(@NonNull NotificationRecord r) {
        // Now, because a newer version can come before the handler runs.
        final boolean isSensitive = r.hasSensitiveContent();
        mPlatform.post(() -> handleChanged(r, isSensitive));
    }

    void onRemoved(@NonNull NotificationRecord r) {
        mPlatform.post(() -> {
            final Chat chat = mChats.get(r.getKey());
            if (chat != null && chat.record == r) forget(r.getKey());
        });
    }

    /** The user changed the list of apps or App Lock. */
    void onRulesChanged() {
        mPlatform.post(this::checkAll);
    }

    void onPackagesChanged(String[] packages, @UserIdInt int userId) {
        if (packages == null) return;
        for (String pkg : packages) {
            if (mPage.getPackageName().equals(pkg)) {
                mPlatform.post(this::checkAll);
                return;
            }
        }
    }

    /** After a change of a rule or of the user, and when the screen turns on: plans can be over. */
    void checkAll() {
        final List<NotificationRecord> records;
        synchronized (mNotificationLock) {
            records = mHost.getAllPostedLocked();
        }
        records.forEach(r -> handleChanged(r, false));
    }

    private void handleChanged(NotificationRecord r, boolean wasSensitive) {
        final String key = r.getKey();
        final NotificationRecord posted;
        final boolean isSensitive;
        synchronized (mNotificationLock) {
            posted = mHost.getPostedLocked(key);
            isSensitive = wasSensitive || r.hasSensitiveContent();
        }
        if (posted == null) return;
        if (!posted.getNotification().isStyle(Notification.MessagingStyle.class)) {
            forget(key);
            setAction(posted, null);
            return;
        }
        final Chat chat = mChats.computeIfAbsent(key, unused -> new Chat());
        chat.wasSensitive |= isSensitive;
        // A newer version has its own event.
        if (posted == r) {
            chat.record = r;
            check(chat);
        }
    }

    private void check(Chat chat) {
        cancelCheck(chat);
        final Match match = findNewest(chat, getMessages(chat));
        setAction(chat.record, match == null ? null : getButton(chat, match).action);
        if (match == null) return;
        chat.check = () -> check(chat);
        final ZonedDateTime now = mPlatform.now();
        final long delay = Duration.between(
                now, match.date.getOver().atZone(now.getZone())).toMillis();
        mPlatform.postDelayed(chat.check, Math.max(MIN_CHECK_MS, delay));
    }

    private void cancelCheck(Chat chat) {
        if (chat.check != null) mPlatform.removeCallbacks(chat.check);
        chat.check = null;
    }

    private void forget(String key) {
        final Chat chat = mChats.remove(key);
        if (chat != null) cancelCheck(chat);
    }

    private void setAction(NotificationRecord r, @Nullable Notification.Action action) {
        synchronized (mNotificationLock) {
            if (mHost.getPostedLocked(r.getKey()) != r || r.getDateAction() == action) return;
            r.setDateAction(action);
            mHost.onActionChangedLocked();
        }
    }

    /** The same message keeps its button, so that SystemUI does not draw it again. */
    private Button getButton(Chat chat, Match match) {
        final Message message = match.message;
        final boolean isAlarm = match.date.isAlarm(mPlatform.now().toLocalDateTime());
        final Button last = chat.buttons.peekLast();
        if (last != null && last.isFor(message) && last.isAlarm == isAlarm) return last;
        final String id = mPlatform.createId();
        final Button button = new Button(id, message.time, message.sender, isAlarm,
                mPlatform.createAction(id, isAlarm));
        chat.buttons.addLast(button);
        if (chat.buttons.size() > MAX_BUTTONS) chat.buttons.removeFirst();
        mButtons++;
        return button;
    }

    @VisibleForTesting
    void handleTap(String id) {
        for (int i = 0; i < mChats.size(); i++) {
            final Chat chat = mChats.valueAt(i);
            for (Button button : chat.buttons) {
                if (!button.id.equals(id)) continue;
                final List<Message> messages = getMessages(chat);
                messages.removeIf(message -> !button.isFor(message));
                final Match match = findNewest(chat, messages);
                if (match != null) {
                    open(chat, match, button.isAlarm);
                    return;
                }
            }
        }
        mGone++;
        mPlatform.showGone();
    }

    private void open(Chat chat, Match match, boolean isAlarm) {
        final NotificationRecord r = chat.record;
        final List<Message> all = getAll(r);
        final int index = all.indexOf(match.message);
        final Bundle extras = r.getNotification().extras;
        final CharSequence title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        final String sender = match.message.sender;
        // The first title of the event. The user writes one if the chat has no name.
        final String name = sender.equals(NotificationSummarizer.UNKNOWN) ? "" : sender;
        mOpened++;
        mPlatform.open(new Intent()
                .setComponent(mPage)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_CHAT, TextUtils.isEmpty(title)
                        ? name : hideCodes(TextUtils.trimToSize(title, MAX_NAME).toString()))
                .putExtra(EXTRA_SENDER, sender)
                .putExtra(EXTRA_TEXT, match.date.getText())
                .putExtra(EXTRA_TIME, match.message.time)
                .putExtra(EXTRA_IS_ALARM, isAlarm)
                .putExtra(EXTRA_BEFORE,
                        toBundles(chat, all.subList(Math.max(0, index - MAX_AROUND), index)))
                .putExtra(EXTRA_AFTER, toBundles(chat, all.subList(index + 1,
                        Math.min(all.size(), index + 1 + MAX_AROUND)))), r.getUserId());
    }

    private Bundle[] toBundles(Chat chat, List<Message> messages) {
        final ZoneId zone = mPlatform.now().getZone();
        final Bundle[] result = new Bundle[messages.size()];
        for (int i = 0; i < result.length; i++) {
            final Message message = messages.get(i);
            result[i] = new Bundle();
            result[i].putString(EXTRA_SENDER, message.sender);
            result[i].putString(EXTRA_TEXT, chat.finder.safe(
                    message.text, Instant.ofEpochMilli(message.time).atZone(zone)));
            result[i].putLong(EXTRA_TIME, message.time);
        }
        return result;
    }

    private static String hideCodes(String text) {
        return NotificationSummarizer.hideCodes(text);
    }

    /**
     * The messages after the last answer of the user, the newest first. Empty if this chat must not
     * have a button.
     */
    private List<Message> getMessages(Chat chat) {
        final NotificationRecord r = chat.record;
        final String pkg = r.getSbn().getPackageName();
        final int userId = r.getUserId();
        final List<Message> result = new ArrayList<>();
        if (chat.wasSensitive
                || userId != mPlatform.getCurrentUser()
                || !mPlatform.isFullUser(userId)
                || !mPlatform.isPageEnabled(userId)
                || !mHost.isAllowedForPackage(userId, pkg)
                || mPlatform.isAppLockEnabled(pkg, userId)) {
            return result;
        }
        synchronized (mNotificationLock) {
            if (mHost.getPostedLocked(r.getKey()) != r
                    || !NotificationSummarizer.isAllowedChatLocked(r)) {
                return result;
            }
        }
        final List<Message> all = getAll(r);
        for (int i = all.size() - 1; i >= 0 && result.size() < MAX_MESSAGES; i--) {
            if (all.get(i).isFromUser) break;
            result.add(all.get(i));
        }
        return result;
    }

    /** Each message with a text, the oldest first */
    private static List<Message> getAll(NotificationRecord r) {
        final Bundle extras = r.getNotification().extras;
        final Person user = extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON, Person.class);
        final List<Notification.MessagingStyle.Message> messages =
                Notification.MessagingStyle.Message.getMessagesFromBundleArray(
                        extras.getParcelableArray(Notification.EXTRA_MESSAGES));
        final List<Message> result = new ArrayList<>();
        for (Notification.MessagingStyle.Message message : messages) {
            if (message == null || TextUtils.isEmpty(message.getText())) continue;
            final Person sender = message.getSenderPerson();
            final boolean isFromUser = NotificationSummarizer.isUser(sender, user);
            // An empty name is the user.
            final String name = isFromUser ? "" : NotificationSummarizer.nameOf(sender);
            result.add(new Message(message.getText().toString(), message.getTimestamp(), name,
                    isFromUser));
        }
        return result;
    }

    /** The newest message with a plan that is still open. */
    @Nullable
    private Match findNewest(Chat chat, List<Message> messages) {
        if (messages.isEmpty()) return null;
        final ZonedDateTime now = mPlatform.now();
        final ChatDates dates = getDates(now.getZone());
        final Map<Message, Optional<ChatDate>> results = new HashMap<>();
        Match newest = null;
        for (Message message : messages) {
            Optional<ChatDate> date = chat.dates.get(message);
            if (date == null || chat.finder != dates) {
                date = Optional.ofNullable(dates.find(message.text,
                        Instant.ofEpochMilli(message.time).atZone(now.getZone())));
            }
            results.put(message, date);
            if (date.isPresent() && date.get().getOver().isAfter(now.toLocalDateTime())) {
                newest = new Match(message, date.get());
                break;
            }
        }
        chat.dates = results;
        chat.finder = dates;
        return newest;
    }

    private ChatDates getDates(ZoneId zone) {
        final LocaleList locales = mPlatform.getLocales();
        if (mDates == null || !locales.equals(mLocales) || !zone.equals(mZone)) {
            mLocales = locales;
            mZone = zone;
            mDates = new ChatDates(SystemDateFinder.create(locales),
                    NotificationSummarizer::hideCodes);
        }
        return mDates;
    }

    void dump(PrintWriter pw, String prefix) {
        // Without the lock of the handler, so the numbers can be a bit old.
        pw.println(prefix + "page=" + mPage.flattenToShortString());
        pw.println(prefix + "on=" + mPlatform.isPageEnabled(mPlatform.getCurrentUser()));
        pw.println(prefix + "chats=" + mChats.size());
        pw.println(prefix + "buttons=" + mButtons);
        pw.println(prefix + "opened=" + mOpened);
        pw.println(prefix + "gone=" + mGone);
    }

    /** The parts of the system that a test replaces. */
    interface Platform {
        void post(Runnable action);

        /** The delay does not count while the device sleeps. */
        void postDelayed(Runnable action, long delay);

        void removeCallbacks(Runnable action);

        void registerEvents(NotificationDateActions actions);

        /** False if the page or its app is disabled. */
        boolean isPageEnabled(@UserIdInt int userId);

        int getCurrentUser();

        /** Not a work profile, a private space, a clone or a user that is only for the system. */
        boolean isFullUser(@UserIdInt int userId);

        /** Also true while the user has unlocked the app. */
        boolean isAppLockEnabled(String pkg, @UserIdInt int userId);

        LocaleList getLocales();

        /** The time and the zone of the user. */
        ZonedDateTime now();

        /** Nobody can guess it. */
        String createId();

        Notification.Action createAction(String id, boolean isAlarm);

        void open(Intent page, @UserIdInt int userId);

        void showGone();
    }

    private static final class SystemPlatform implements Platform {
        private final Context mContext;
        private final IPackageManager mPackageManager;
        private final Handler mHandler;
        private final ComponentName mPage;
        private final SecureRandom mRandom = new SecureRandom();

        SystemPlatform(Context context, IPackageManager pm, Handler handler, ComponentName page) {
            mContext = context;
            mPackageManager = pm;
            mHandler = handler;
            mPage = page;
        }

        @Override
        public void post(Runnable action) {
            mHandler.post(action);
        }

        @Override
        public void postDelayed(Runnable action, long delay) {
            mHandler.postDelayed(action, delay);
        }

        @Override
        public void removeCallbacks(Runnable action) {
            mHandler.removeCallbacks(action);
        }

        @Override
        public void registerEvents(NotificationDateActions actions) {
            mContext.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    final String id = intent.getIdentifier();
                    if (id != null) actions.handleTap(id);
                }
            }, new IntentFilter(ACTION_OPEN), null, mHandler, Context.RECEIVER_NOT_EXPORTED);
            final IntentFilter filter = new IntentFilter(Intent.ACTION_USER_SWITCHED);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            mContext.registerReceiverAsUser(new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    actions.checkAll();
                }
            }, UserHandle.ALL, filter, null, mHandler);
        }

        boolean isSystemApp(String pkg) {
            try {
                return mPackageManager.getPackageInfo(pkg,
                        PackageManager.MATCH_FACTORY_ONLY | PackageManager.MATCH_ANY_USER,
                        UserHandle.USER_SYSTEM) != null;
            } catch (RemoteException e) {
                return false;
            }
        }

        @Override
        public boolean isPageEnabled(int userId) {
            final long identity = Binder.clearCallingIdentity();
            try {
                return mPackageManager.getActivityInfo(mPage, PackageManager.MATCH_SYSTEM_ONLY
                        | PackageManager.MATCH_DIRECT_BOOT_AWARE
                        | PackageManager.MATCH_DIRECT_BOOT_UNAWARE, userId) != null;
            } catch (RemoteException e) {
                return false;
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        public int getCurrentUser() {
            return LocalServices.getService(ActivityManagerInternal.class).getCurrentUserId();
        }

        @Override
        public boolean isFullUser(int userId) {
            final UserInfo user =
                    LocalServices.getService(UserManagerInternal.class).getUserInfo(userId);
            return user != null && user.isFull();
        }

        @Override
        public boolean isAppLockEnabled(String pkg, int userId) {
            final AppLockInternal appLock = LocalServices.getService(AppLockInternal.class);
            return appLock != null && appLock.isPackageAppLockEnabled(pkg, userId);
        }

        @Override
        public LocaleList getLocales() {
            return mContext.getResources().getConfiguration().getLocales();
        }

        @Override
        public ZonedDateTime now() {
            return ZonedDateTime.now(ZoneId.systemDefault());
        }

        @Override
        public String createId() {
            return Long.toHexString(mRandom.nextLong()) + Long.toHexString(mRandom.nextLong());
        }

        @Override
        public Notification.Action createAction(String id, boolean isAlarm) {
            final long identity = Binder.clearCallingIdentity();
            try {
                // The identifier makes each PendingIntent different.
                final Bundle extras = new Bundle();
                extras.putBoolean(EXTRA_IS_DATE_ACTION, true);
                final PendingIntent tap = PendingIntent.getBroadcastAsUser(mContext, 0,
                        new Intent(ACTION_OPEN)
                                .setPackage(mContext.getPackageName())
                                .setIdentifier(id)
                                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
                        PendingIntent.FLAG_IMMUTABLE, UserHandle.SYSTEM);
                return new Notification.Action.Builder(
                        Icon.createWithResource(mContext, isAlarm ? R.drawable.ic_audio_alarm
                                : R.drawable.ic_zen_mode_type_schedule_calendar),
                        mContext.getString(isAlarm ? R.string.notification_date_alarm
                                : R.string.notification_date_event), tap)
                        .setContextual(true)
                        .addExtras(extras)
                        .build();
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        public void open(Intent page, int userId) {
            try {
                mContext.startActivityAsUser(page, UserHandle.of(userId));
            } catch (ActivityNotFoundException e) {
                Slog.w(TAG, "The page for dates is not there");
            }
        }

        @Override
        public void showGone() {
            UiThread.getHandler().post(() -> Toast.makeText(mContext,
                    R.string.notification_date_gone, Toast.LENGTH_LONG).show());
        }
    }
}
