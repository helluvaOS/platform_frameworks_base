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
import android.app.AlarmManager;
import android.app.AppLockInternal;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.Person;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.media.AudioManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.service.notification.Adjustment;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;

import com.helluva.summaries.ISummaryCallback;
import com.helluva.summaries.ISummaryService;
import com.helluva.summaries.SummaryMessage;
import com.helluva.summaries.SummaryRequest;

import java.io.PrintWriter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Gets summaries of long chats from the app in {@code config_notificationSummaryService}. The app
 * has no access to notifications: it only gets the texts and the names of the senders of one chat.
 *
 * <p>The app enables the component of its service while the user wants summaries. This state is the
 * only switch.
 *
 * <p>All rules are here and not in the app, because the app can send the text to a server. A
 * summary is never worth a risk: in doubt there is none. Do not log or dump texts, names and
 * summaries.
 *
 * <p>Except for {@link #isOn} and the methods that only post, everything runs on the handler.
 */
final class NotificationSummarizer {
    private static final String TAG = "NotificationSummarizer";

    /** A collapsed notification shows about this much of a chat, so a summary would not help. */
    @VisibleForTesting static final int MIN_MESSAGES = 3;
    @VisibleForTesting static final int MIN_CHARACTERS = 200;

    /** Limits for one request. They keep it far below the limit of a binder transaction. */
    @VisibleForTesting static final int MAX_MESSAGES = 100;
    @VisibleForTesting static final int MAX_CHARACTERS = 10_000;
    /** A sender without a name */
    static final String UNKNOWN = "?";
    private static final int MAX_NAME = 100;
    /** The app writes one sentence. A longer answer is an error. */
    @VisibleForTesting static final int MAX_SUMMARY = 500;

    /** People often send several messages in a row, and each one makes the summary old. */
    @VisibleForTesting static final long QUIET_MS = 30_000;
    /** The user often turns the screen on again at once. */
    @VisibleForTesting static final long SCREEN_OFF_MS = 10_000;
    @VisibleForTesting static final long CHAT_INTERVAL_MS = 10 * 60_000;
    @VisibleForTesting static final long HOUR_MS = 60 * 60_000;
    @VisibleForTesting static final int MAX_PER_HOUR = 8;
    /** A bit more than the limit of the app, so usually the app reports the error. */
    @VisibleForTesting static final long TIME_LIMIT_MS = 200_000;
    @VisibleForTesting static final long CHECK_MS = 5_000;

    @VisibleForTesting static final long BACKOFF_MS = 5 * 60_000;
    @VisibleForTesting static final long MAX_BACKOFF_MS = 2 * HOUR_MS;
    /** For errors that stay until the user changes something. A new start of the switch ends it. */
    @VisibleForTesting static final long LONG_BACKOFF_MS = 12 * HOUR_MS;

    /**
     * Texts that can be a one-time code. The assistant can miss a code in the middle of a chat, so no
     * such text leaves the system, also if it is a year or a phone number. This is 4 or more digits,
     * also in groups such as 482-913.
     */
    private static final Pattern NUMBER_CODE =
            Pattern.compile("\\p{Nd}(?:[\\s\\p{Pd}\\p{Cf}._/*']{0,3}\\p{Nd}){3,}");
    /** Digits mixed with letters. */
    private static final Pattern MIXED_CODE = Pattern.compile(
            "(?<![\\p{L}\\p{Nd}])(?=(?:\\p{L}*\\p{Nd}){2})(?=\\p{Nd}*\\p{L})[\\p{L}\\p{Nd}]{6,}"
            + "|(?<![\\p{L}\\p{Nd}])(?!\\p{Nd}{1,2}[AP]M)(?=\\p{Lu}*\\p{Nd})(?=\\p{Nd}*\\p{Lu})"
            + "[\\p{Lu}\\p{Nd}]{4,5}(?![\\p{L}\\p{Nd}])");

    /** The app did not start, or its process ended. The other codes are those of the app. */
    private static final int ERROR_NO_SERVICE = -1;
    private static final int ERROR_TIME_LIMIT = -2;
    private static final int ERROR_BAD_ANSWER = -3;

    private final Object mNotificationLock;
    private final Host mHost;
    private final Platform mPlatform;
    private final ComponentName mService;

    private final ArrayMap<String, Chat> mChats = new ArrayMap<>();
    /** The requests of the last hour, the oldest first. */
    private final ArrayDeque<Start> mStarts = new ArrayDeque<>();
    @Nullable private Job mJob;
    private long mScreenOffAt;
    private long mBackoffUntil;
    private int mFailures;

    // For the dump
    private int mSummaries;
    private int mLastError;

    /** What this class needs from {@link NotificationManagerService}. */
    interface Host {
        @Nullable NotificationRecord getPostedLocked(String key);

        /** False if the user excluded the app. */
        boolean isAllowedForPackage(@UserIdInt int userId, String pkg);

        void applySummaryLocked(NotificationRecord r, String summary);

        void removeSummaries(@UserIdInt int userId);
    }

    private static final class Chat {
        NotificationRecord record;
        long changedAt;
        /** There was a request for this version, or the user could read it. */
        boolean isDone;
        /** An older version had a one-time code, and it can still be in the messages. */
        boolean wasSensitive;
    }

    private record Start(String key, long time) {}

    NotificationSummarizer(Object notificationLock, Host host, Platform platform,
            ComponentName service) {
        mNotificationLock = notificationLock;
        mHost = host;
        mPlatform = platform;
        mService = service;
        mScreenOffAt = platform.now();
        platform.registerEvents(this);
    }

    /** Returns null if this device has no app for summaries. */
    @Nullable
    static NotificationSummarizer create(Context context, IPackageManager pm, Object lock,
            Handler handler, Host host) {
        final ComponentName service = ComponentName.unflattenFromString(context.getString(
                com.android.internal.R.string.config_notificationSummaryService));
        if (service == null) return null;
        final SystemPlatform platform = new SystemPlatform(context, pm, handler, service);
        if (!platform.isSystemApp(service.getPackageName())) {
            Slog.w(TAG, "The app for summaries is not a system app");
            return null;
        }
        return new NotificationSummarizer(lock, host, platform, service);
    }

    /** If the user wants summaries. Any thread can call this. */
    boolean isOn(@UserIdInt int userId) {
        return mPlatform.isFullUser(userId) && mPlatform.isServiceEnabled(userId);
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
            if (chat == null || chat.record != r) return;
            mChats.remove(r.getKey());
            if (mJob != null && mJob.mChat == chat) stopJob();
            schedule();
        });
    }

    void onPackagesChanged(String[] packages, @UserIdInt int userId) {
        if (packages == null) return;
        for (String pkg : packages) {
            if (mService.getPackageName().equals(pkg)) {
                mPlatform.post(() -> handleSwitchChanged(userId));
                return;
            }
        }
    }

    private void handleChanged(NotificationRecord r, boolean wasSensitive) {
        final String key = r.getKey();
        final NotificationRecord posted;
        final boolean isSensitive;
        synchronized (mNotificationLock) {
            posted = mHost.getPostedLocked(key);
            isSensitive = wasSensitive || r.hasSensitiveContent();
        }
        Chat chat = mChats.get(key);
        if (posted != r) {
            // A newer version, or the removal, has its own event.
            if (posted == null || !isSensitive) return;
            if (chat == null) {
                chat = new Chat();
                chat.record = posted;
                chat.changedAt = mPlatform.now();
                mChats.put(key, chat);
            }
            chat.wasSensitive = true;
            if (mJob != null && mJob.mChat == chat) stopJob();
            return;
        }
        if (!r.getNotification().isStyle(Notification.MessagingStyle.class)) {
            if (chat == null) return;
            mChats.remove(key);
        } else {
            if (chat == null) {
                chat = new Chat();
                mChats.put(key, chat);
            }
            chat.wasSensitive |= isSensitive;
        }
        if (chat.record != r) {
            chat.record = r;
            chat.isDone = false;
        }
        // Also after an answer of the assistant: it can send the result for one-time codes later.
        chat.changedAt = mPlatform.now();
        if (mJob != null && mJob.mChat == chat && !mayContinue(mJob)) stopJob();
        schedule();
    }

    private void handleSwitchChanged(int userId) {
        // The user can have corrected the reason of the last error.
        mBackoffUntil = 0;
        mFailures = 0;
        final int user = userId == UserHandle.USER_ALL ? mPlatform.getCurrentUser() : userId;
        if (!isOn(user)) {
            if (mJob != null && mJob.mUserId == user) stopJob();
            mHost.removeSummaries(user);
        }
        schedule();
    }

    void handleScreenOff() {
        mScreenOffAt = mPlatform.now();
        schedule();
    }

    void handleScreenOn() {
        if (mPlatform.isKeyguardLocked()) {
            // A summary that is almost ready can still appear on the lock screen.
            schedule();
        } else {
            handleUnlocked();
        }
    }

    /** The user can read the chats now, so only new messages need a summary. */
    void handleUnlocked() {
        stopJob();
        for (int i = 0; i < mChats.size(); i++) {
            mChats.valueAt(i).isDone = true;
        }
        schedule();
    }

    void handleUserSwitched() {
        stopJob();
        schedule();
    }

    /** Starts the next request, or sets the alarm for it. */
    void schedule() {
        mPlatform.cancelAlarm();
        if (mJob != null || mChats.isEmpty() || mPlatform.isInteractive()) return;
        final int userId = mPlatform.getCurrentUser();
        if (!isDeviceReady(userId)) return;

        final long now = mPlatform.now();
        while (!mStarts.isEmpty() && mStarts.peekFirst().time <= now - HOUR_MS) {
            mStarts.removeFirst();
        }
        Chat next = null;
        long nextTime = Long.MAX_VALUE;
        for (int i = 0; i < mChats.size(); i++) {
            final Chat chat = mChats.valueAt(i);
            if (chat.isDone || createRequest(chat, userId) == null) continue;
            final long time = Math.max(now, getStartTime(chat));
            if (time < nextTime || (time == nextTime && chat.changedAt > next.changedAt)) {
                next = chat;
                nextTime = time;
            }
        }
        if (next == null) return;
        if (nextTime > now) {
            mPlatform.setAlarm(nextTime, this::schedule);
        } else {
            start(next, userId, now);
        }
    }

    private long getStartTime(Chat chat) {
        long time = Math.max(chat.changedAt + QUIET_MS, mScreenOffAt + SCREEN_OFF_MS);
        time = Math.max(time, mBackoffUntil);
        if (mStarts.size() >= MAX_PER_HOUR) {
            time = Math.max(time, mStarts.peekFirst().time + HOUR_MS);
        }
        for (Start start : mStarts) {
            if (start.key.equals(chat.record.getKey())) {
                time = Math.max(time, start.time + CHAT_INTERVAL_MS);
            }
        }
        return time;
    }

    private boolean isDeviceReady(int userId) {
        return isOn(userId)
                && mPlatform.isUserUnlocked(userId)
                && !mPlatform.isPowerSaveMode()
                && !mPlatform.isInCall()
                && !mPlatform.isHot();
    }

    private boolean mayContinue(Job job) {
        return isDeviceReady(job.mUserId) && mayApply(job);
    }

    private boolean mayApply(Job job) {
        return job.mUserId == mPlatform.getCurrentUser()
                && isOn(job.mUserId)
                && job.mRecord == job.mChat.record
                && createRequest(job.mChat, job.mUserId) != null;
    }

    /** Returns null if this chat must not or need not have a summary. */
    @Nullable
    private SummaryRequest createRequest(Chat chat, int userId) {
        final NotificationRecord r = chat.record;
        final String pkg = r.getSbn().getPackageName();
        if (r.getUserId() != userId
                || chat.wasSensitive
                || !mHost.isAllowedForPackage(userId, pkg)
                || mPlatform.isAppLockEnabled(pkg, userId)) {
            return null;
        }
        synchronized (mNotificationLock) {
            if (mHost.getPostedLocked(r.getKey()) != r || !isAllowedLocked(r)) return null;
            return createRequest(r.getNotification());
        }
    }

    @GuardedBy("mNotificationLock")
    private boolean isAllowedLocked(NotificationRecord r) {
        return isAllowedChatLocked(r)
                // The assistant looks for one-time codes. Without its answer, nobody did.
                && r.hasAssistantAnswer()
                // The summary of the assistant or of the app wins.
                && TextUtils.isEmpty(r.getSummarization())
                && !r.getNotification().extras.getBoolean(
                        Notification.EXTRA_CONTAINS_SUMMARIZATION);
    }

    /** If the text of this notification may go to the app at all. */
    static boolean isAllowedChatLocked(NotificationRecord r) {
        final Notification n = r.getNotification();
        return r.isConversation()
                && !n.isGroupSummary()
                && !r.isHidden()
                && !r.hasSensitiveContent()
                && !r.hasAdjustment(Adjustment.KEY_SENSITIVE_CONTENT)
                && (n.flags & Notification.FLAG_LOCAL_ONLY) == 0
                && n.visibility != Notification.VISIBILITY_SECRET
                && r.getChannel().getLockscreenVisibility() != Notification.VISIBILITY_SECRET
                && r.getOriginalChannelVisibility() != Notification.VISIBILITY_SECRET
                && r.getPackageVisibilityOverride() != Notification.VISIBILITY_SECRET;
    }

    /** Returns null if the chat is too short. */
    @Nullable
    private static SummaryRequest createRequest(Notification n) {
        final Bundle extras = n.extras;
        final List<Notification.MessagingStyle.Message> messages =
                Notification.MessagingStyle.Message.getMessagesFromBundleArray(
                        extras.getParcelableArray(Notification.EXTRA_MESSAGES));
        final Person user = extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON, Person.class);

        final ArrayList<SummaryMessage> result = new ArrayList<>();
        int newMessages = 0;
        int newCharacters = 0;
        int characters = 0;
        boolean isNew = true;
        // The newest messages are the last ones, and they matter most.
        for (int i = messages.size() - 1; i >= 0 && result.size() < MAX_MESSAGES; i--) {
            final Notification.MessagingStyle.Message message = messages.get(i);
            if (message == null || TextUtils.isEmpty(message.getText())) continue;
            final String text = hideCodes(message.getText().toString()).trim();
            if (text.isEmpty()) continue;
            characters += text.length();
            if (characters > MAX_CHARACTERS && !result.isEmpty()) break;

            final Person sender = message.getSenderPerson();
            final SummaryMessage item = new SummaryMessage();
            item.text = shorten(text, MAX_CHARACTERS);
            item.timeMs = message.getTimestamp();
            if (isUser(sender, user)) {
                // The user knows everything before the own answer.
                isNew = false;
                item.sender = "";
            } else {
                item.sender = nameOf(sender);
                if (isNew) {
                    newMessages++;
                    newCharacters += text.length();
                }
            }
            result.add(0, item);
        }
        if (newMessages < MIN_MESSAGES || newCharacters < MIN_CHARACTERS) return null;

        final SummaryRequest request = new SummaryRequest();
        request.messages = result;
        request.isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION);
        return request;
    }

    /** Never empty, because an empty name is the user. */
    static String nameOf(Person sender) {
        final CharSequence name = sender.getName();
        final String visible = name == null ? "" : hideCodes(name.toString()).strip();
        return visible.isEmpty() ? UNKNOWN : shorten(visible, MAX_NAME);
    }

    /** Replaces each text that can be a one-time code. */
    @VisibleForTesting
    static String hideCodes(String original) {
        final StringBuilder visible = new StringBuilder(original.length());
        // Characters without a width could split a code.
        original.codePoints()
                .filter(point -> Character.getType(point) != Character.FORMAT
                        || point == 0x200C || point == 0x200D)
                .forEach(visible::appendCodePoint);
        // The numbers first, because a code can follow a word without a space.
        final String text = NUMBER_CODE.matcher(visible).replaceAll("\u2026");
        return MIXED_CODE.matcher(text).replaceAll("\u2026");
    }

    static boolean isUser(@Nullable Person sender, @Nullable Person user) {
        if (sender == null) return true;
        if (user == null) return false;
        return sender.getKey() != null || user.getKey() != null
                ? Objects.equals(sender.getKey(), user.getKey())
                : TextUtils.equals(sender.getName(), user.getName());
    }

    private static String shorten(String text, int limit) {
        return TextUtils.trimToSize(text, limit);
    }

    private void start(Chat chat, int userId, long now) {
        // One request for each version, also after an error.
        chat.isDone = true;
        mStarts.addLast(new Start(chat.record.getKey(), now));
        final Job job = new Job(chat, userId);
        mJob = job;
        mPlatform.acquireWakeLock(TIME_LIMIT_MS + CHECK_MS);
        mPlatform.postDelayed(job.mTimeLimit, TIME_LIMIT_MS);
        mPlatform.postDelayed(job.mCheck, CHECK_MS);
        if (!mPlatform.bind(job, userId)) finishJob(job, null, ERROR_NO_SERVICE);
    }

    /** Ends the work of the app without a result. This is not an error. */
    private void stopJob() {
        final Job job = mJob;
        if (job == null) return;
        mJob = null;
        mPlatform.removeCallbacks(job.mTimeLimit);
        mPlatform.removeCallbacks(job.mCheck);
        mPlatform.unbind(job);
        mPlatform.releaseWakeLock();
    }

    private void finishJob(Job job, @Nullable String answer, int error) {
        if (mJob != job) return;
        final boolean isCurrent = mayApply(job);
        stopJob();
        final String summary = error == 0 ? clean(answer) : null;
        if (summary != null) {
            mFailures = 0;
            mLastError = 0;
            if (isCurrent) apply(job, summary);
        } else {
            mLastError = error == 0 ? ERROR_BAD_ANSWER : error;
            mFailures++;
            mBackoffUntil = mPlatform.now() + getBackoff(mLastError, mFailures);
        }
        schedule();
    }

    private void apply(Job job, String summary) {
        final NotificationRecord r = job.mRecord;
        synchronized (mNotificationLock) {
            if (mHost.getPostedLocked(r.getKey()) != r || !isAllowedLocked(r)) return;
            mHost.applySummaryLocked(r, summary);
        }
        mSummaries++;
    }

    /** One line without characters that can hide or turn text. Null if this is not a summary. */
    @VisibleForTesting
    @Nullable
    static String clean(@Nullable String answer) {
        if (answer == null || answer.length() > MAX_SUMMARY) return null;
        final StringBuilder result = new StringBuilder(answer.length());
        answer.codePoints().forEach(point -> {
            final boolean isJoiner = point == 0x200C || point == 0x200D;
            switch (Character.getType(point)) {
                case Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR,
                        Character.PARAGRAPH_SEPARATOR, Character.SURROGATE ->
                        result.appendCodePoint(isJoiner ? point : ' ');
                default -> result.appendCodePoint(point);
            }
        });
        final String summary = result.toString().replaceAll("\\s+", " ").trim();
        return summary.codePoints().anyMatch(Character::isLetterOrDigit) ? summary : null;
    }

    /** The codes are those of SummaryError in the app. They never change. */
    @VisibleForTesting
    static long getBackoff(int error, int failures) {
        return switch (error) {
            // Wrong key, not allowed, no credit, no such model, not secure, request rejected, off
            // and not ready: only the user can correct them.
            case 1, 2, 3, 4, 8, 12, 16, 17 -> LONG_BACKOFF_MS;
            default -> Math.min(MAX_BACKOFF_MS, BACKOFF_MS << Math.min(failures - 1, 10));
        };
    }

    void dump(PrintWriter pw, String prefix) {
        // Without the lock of the handler, so the numbers can be a bit old.
        pw.println(prefix + "service=" + mService.flattenToShortString());
        pw.println(prefix + "on=" + isOn(mPlatform.getCurrentUser()));
        pw.println(prefix + "chats=" + mChats.size());
        pw.println(prefix + "requestsInLastHour=" + mStarts.size());
        pw.println(prefix + "running=" + (mJob != null));
        pw.println(prefix + "summaries=" + mSummaries);
        pw.println(prefix + "lastError=" + mLastError);
        pw.println(prefix + "failures=" + mFailures);
        pw.println(prefix + "backoffMs=" + Math.max(0, mBackoffUntil - mPlatform.now()));
    }

    /** One request to the app. */
    @VisibleForTesting
    final class Job implements ServiceConnection {
        private final Chat mChat;
        private final NotificationRecord mRecord;
        private final int mUserId;
        private final Runnable mTimeLimit = () -> finishJob(this, null, ERROR_TIME_LIMIT);
        private final Runnable mCheck = this::check;
        private boolean mIsSent;

        private final ISummaryCallback mCallback = new ISummaryCallback.Stub() {
            @Override
            public void onResult(String summary, int error) {
                mPlatform.post(() -> finishJob(Job.this, summary, error));
            }
        };

        private Job(Chat chat, int userId) {
            mChat = chat;
            mRecord = chat.record;
            mUserId = userId;
        }

        /** Battery Saver, calls and the temperature have no events here. */
        private void check() {
            if (mJob != this) return;
            if (mayContinue(this)) {
                mPlatform.postDelayed(mCheck, CHECK_MS);
            } else {
                stopJob();
                schedule();
            }
        }

        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            if (mJob != this || mIsSent) return;
            // The start of the process can take some time.
            final SummaryRequest request = mayContinue(this) ? createRequest(mChat, mUserId) : null;
            if (request == null) {
                stopJob();
                schedule();
                return;
            }
            mIsSent = true;
            try {
                ISummaryService.Stub.asInterface(service).summarize(request, mCallback);
            } catch (RemoteException e) {
                finishJob(this, null, ERROR_NO_SERVICE);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            finishJob(this, null, ERROR_NO_SERVICE);
        }

        @Override
        public void onBindingDied(ComponentName name) {
            finishJob(this, null, ERROR_NO_SERVICE);
        }

        @Override
        public void onNullBinding(ComponentName name) {
            finishJob(this, null, ERROR_NO_SERVICE);
        }
    }

    /** The parts of the system that a test replaces. */
    interface Platform {
        void post(Runnable action);

        void postDelayed(Runnable action, long delay);

        void removeCallbacks(Runnable action);

        void registerEvents(NotificationSummarizer summarizer);

        /** False if the service or the app is disabled. */
        boolean isServiceEnabled(@UserIdInt int userId);

        int getCurrentUser();

        /** Not a work profile, a private space, a clone or a user that is only for the system. */
        boolean isFullUser(@UserIdInt int userId);

        boolean isUserUnlocked(@UserIdInt int userId);

        /** Also true while the user has unlocked the app. */
        boolean isAppLockEnabled(String pkg, @UserIdInt int userId);

        boolean isInteractive();

        boolean isKeyguardLocked();

        boolean isPowerSaveMode();

        /** Also for the calls of apps, and while the device rings. */
        boolean isInCall();

        boolean isHot();

        /** Milliseconds since boot, also while the device sleeps. */
        long now();

        /** Wakes the device, also from Doze. */
        void setAlarm(long time, Runnable action);

        void cancelAlarm();

        void acquireWakeLock(long limit);

        void releaseWakeLock();

        /** After a result of false, {@link #unbind} is also necessary. */
        boolean bind(ServiceConnection connection, @UserIdInt int userId);

        void unbind(ServiceConnection connection);
    }

    private static final class SystemPlatform implements Platform {
        private final Context mContext;
        private final IPackageManager mPackageManager;
        private final Handler mHandler;
        private final ComponentName mService;
        private final PowerManager.WakeLock mWakeLock;
        @Nullable private AlarmManager.OnAlarmListener mAlarm;

        SystemPlatform(Context context, IPackageManager pm, Handler handler,
                ComponentName service) {
            mContext = context;
            mPackageManager = pm;
            mHandler = handler;
            mService = service;
            mWakeLock = context.getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG);
            mWakeLock.setReferenceCounted(false);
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
        public void registerEvents(NotificationSummarizer summarizer) {
            final IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction(Intent.ACTION_USER_SWITCHED);
            mContext.registerReceiverAsUser(new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    switch (intent.getAction()) {
                        case Intent.ACTION_SCREEN_OFF -> summarizer.handleScreenOff();
                        case Intent.ACTION_SCREEN_ON -> summarizer.handleScreenOn();
                        case Intent.ACTION_USER_PRESENT -> summarizer.handleUnlocked();
                        case Intent.ACTION_USER_SWITCHED -> summarizer.handleUserSwitched();
                    }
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
        public boolean isServiceEnabled(int userId) {
            final long identity = Binder.clearCallingIdentity();
            try {
                return mPackageManager.getServiceInfo(mService, PackageManager.MATCH_SYSTEM_ONLY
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
        public boolean isUserUnlocked(int userId) {
            return LocalServices.getService(UserManagerInternal.class)
                    .isUserUnlocked(userId);
        }

        @Override
        public boolean isAppLockEnabled(String pkg, int userId) {
            final AppLockInternal appLock = LocalServices.getService(AppLockInternal.class);
            return appLock != null && appLock.isPackageAppLockEnabled(pkg, userId);
        }

        @Override
        public boolean isInteractive() {
            return mContext.getSystemService(PowerManager.class).isInteractive();
        }

        @Override
        public boolean isKeyguardLocked() {
            return mContext.getSystemService(KeyguardManager.class).isKeyguardLocked();
        }

        @Override
        public boolean isPowerSaveMode() {
            return mContext.getSystemService(PowerManager.class).isPowerSaveMode();
        }

        @Override
        public boolean isInCall() {
            return mContext.getSystemService(AudioManager.class).getMode()
                    != AudioManager.MODE_NORMAL;
        }

        @Override
        public boolean isHot() {
            return mContext.getSystemService(PowerManager.class).getCurrentThermalStatus()
                    >= PowerManager.THERMAL_STATUS_SEVERE;
        }

        @Override
        public long now() {
            return SystemClock.elapsedRealtime();
        }

        @Override
        public void setAlarm(long time, Runnable action) {
            mAlarm = action::run;
            // Doze does not delay it, because the caller has the UID of the system.
            mContext.getSystemService(AlarmManager.class).setExact(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, time, TAG, mAlarm, mHandler);
        }

        @Override
        public void cancelAlarm() {
            if (mAlarm == null) return;
            mContext.getSystemService(AlarmManager.class).cancel(mAlarm);
            mAlarm = null;
        }

        @Override
        public void acquireWakeLock(long limit) {
            mWakeLock.acquire(limit);
        }

        @Override
        public void releaseWakeLock() {
            mWakeLock.release();
        }

        @Override
        public boolean bind(ServiceConnection connection, int userId) {
            try {
                // As a foreground service, because other apps have no network in Doze.
                return mContext.bindServiceAsUser(new Intent().setComponent(mService), connection,
                        Context.BIND_AUTO_CREATE | Context.BIND_FOREGROUND_SERVICE, mHandler,
                        UserHandle.of(userId));
            } catch (SecurityException e) {
                Slog.w(TAG, "Cannot bind to the app for summaries");
                return false;
            }
        }

        @Override
        public void unbind(ServiceConnection connection) {
            mContext.unbindService(connection);
        }
    }
}
