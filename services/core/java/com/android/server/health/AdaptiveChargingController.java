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

package com.android.server.health;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.health.BatteryChargingPolicy;
import android.hardware.health.IHealth;
import android.os.Binder;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.IServiceCallback;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.AtomicFile;
import android.util.Slog;

import com.android.internal.os.BackgroundThread;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;

/**
 * Applies the charging mode of the user to the health HAL. {@link AdaptiveCharging} makes the
 * decisions.
 *
 * <p>The mode is a setting of each user, but there is one battery. The user in the foreground
 * decides: the settings and the next alarm clock of that user apply to the device.
 *
 * <p>Listeners: battery updates from BatteryService, the settings, the next alarm clock, the
 * clock, the time zone, the user switch, the shutdown, and the registration of the health HAL.
 * None of them wakes the device. The one wake alarm is set only while a charger is connected, for
 * the start or the end of a hold and to repeat a failed call.
 *
 * <p>All work runs on the background thread, because a HAL call can wait for the charger firmware.
 */
public final class AdaptiveChargingController {
    private static final String TAG = "AdaptiveCharging";
    private static final String HEALTH_SERVICE = IHealth.DESCRIPTOR + "/default";

    /**
     * Global setting: 1 = charge to full now. It stays until the charger is disconnected, also
     * after a restart of the system. helluvaSettings writes it.
     */
    private static final String FULL_ONCE = "adaptive_charging_full_once";
    /**
     * Global setting: the learned time from 80% to 100% in milliseconds. The default is
     * config_adaptiveChargingTopUpMinutes.
     */
    private static final String TOP_UP_MS = "adaptive_charging_top_up_ms";

    private final Context mContext;
    private final Handler mHandler;
    private final ChargeHistory mHistory = new ChargeHistory();
    private final AdaptiveCharging mLogic = new AdaptiveCharging(new SystemHost(), mHistory);
    /**
     * The times of the last charges. Not a setting, because each app can read the global settings
     * and these times show when the user sleeps.
     */
    private final AtomicFile mHistoryFile = new AtomicFile(
            new File(Environment.getDataSystemDirectory(), "adaptive_charging_history"));
    private final AlarmManager.OnAlarmListener mWakeListener =
            () -> run(mLogic::onWakeAlarm);

    // Set on the handler thread before the logic can use them.
    private AlarmManager mAlarmManager;
    private IHealth mHealth;

    // Guarded by the lock of BatteryService.
    private boolean mLastPlugged;
    private int mLastLevel = -1;

    private volatile String mState = "not started";

    public AdaptiveChargingController(@NonNull Context context) {
        mContext = context;
        mHandler = BackgroundThread.getHandler();
    }

    /** Starts the listeners. The alarm manager and the settings must be available. */
    public void systemReady() {
        mHandler.post(this::start);
    }

    /** Called by BatteryService for each battery update, with its lock held. */
    public void onBatteryChanged(boolean plugged, int level) {
        if (plugged == mLastPlugged && level == mLastLevel) {
            return;
        }
        mLastPlugged = plugged;
        mLastLevel = level;
        mHandler.post(() -> run(() -> mLogic.onBattery(plugged, level)));
    }

    /** Prints the state for dumpsys battery. */
    public void dump(@NonNull PrintWriter pw) {
        pw.println("  Adaptive charging: " + mState);
    }

    private void start() {
        mAlarmManager = mContext.getSystemService(AlarmManager.class);
        // Before readUserState: without the mode of the user, the logic does not store a charge.
        loadHistory();

        final ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                readUserState();
            }
        };
        final ContentResolver resolver = mContext.getContentResolver();
        resolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ADAPTIVE_CHARGING_ENABLED),
                false, observer, UserHandle.USER_ALL);
        resolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.CHARGE_OPTIMIZATION_MODE),
                false, observer, UserHandle.USER_ALL);
        resolver.registerContentObserver(Settings.Global.getUriFor(FULL_ONCE), false, observer);
        resolver.registerContentObserver(Settings.Global.getUriFor(TOP_UP_MS), false, observer);

        final IntentFilter filter = new IntentFilter();
        filter.addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        filter.addAction(Intent.ACTION_USER_SWITCHED);
        filter.addAction(Intent.ACTION_SHUTDOWN);
        mContext.registerReceiverForAllUsers(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_SHUTDOWN.equals(intent.getAction())) {
                    final int userId = getSendingUserId();
                    run(() -> mLogic.onShutdown(userId));
                } else {
                    readUserState();
                }
            }
        }, filter, null, mHandler);

        readUserState();
        registerForHealthService();
    }

    /**
     * Uses its own registration and not HealthServiceWrapper. The wrapper does not report a new
     * HAL instance or a failed call, and a change there must be carried over each AOSP update.
     */
    private void registerForHealthService() {
        if (!ServiceManager.isDeclared(HEALTH_SERVICE)) {
            run(() -> mLogic.onHalRegistered(false));
            return;
        }
        try {
            // Reports the current instance immediately, and each subsequent one.
            ServiceManager.registerForNotifications(HEALTH_SERVICE, new IServiceCallback.Stub() {
                @Override
                public void onRegistration(String name, IBinder binder) {
                    mHandler.post(() -> onHealthRegistered(binder));
                }
            });
        } catch (RemoteException e) {
            Slog.e(TAG, "Cannot listen for the health HAL", e);
        }
    }

    private void onHealthRegistered(IBinder binder) {
        mHealth = IHealth.Stub.asInterface(Binder.allowBlocking(binder));
        boolean supported = true;
        try {
            mHealth.getChargingPolicy();
        } catch (RemoteException | RuntimeException e) {
            // If the HAL died, its next instance registers and gets a new check.
            Slog.i(TAG, "The health HAL has no charging policy: " + e);
            supported = false;
        }
        final boolean result = supported;
        run(() -> mLogic.onHalRegistered(result));
    }

    private void loadHistory() {
        try {
            mHistory.load(new String(mHistoryFile.readFully(), StandardCharsets.UTF_8));
        } catch (FileNotFoundException e) {
            // There is no charge yet.
        } catch (IOException e) {
            Slog.w(TAG, "Cannot read the charge history", e);
        }
    }

    private void readUserState() {
        final ContentResolver resolver = mContext.getContentResolver();
        final int user = ActivityManager.getCurrentUser();
        final AdaptiveCharging.Mode mode = AdaptiveCharging.Mode.of(
                Settings.Secure.getIntForUser(
                        resolver, Settings.Secure.ADAPTIVE_CHARGING_ENABLED, 1, user),
                Settings.Secure.getIntForUser(
                        resolver, Settings.Secure.CHARGE_OPTIMIZATION_MODE, 0, user));
        final boolean fullOnce = Settings.Global.getInt(resolver, FULL_ONCE, 0) != 0;
        final long topUpMs = Settings.Global.getLong(resolver, TOP_UP_MS,
                mContext.getResources().getInteger(
                        com.android.internal.R.integer.config_adaptiveChargingTopUpMinutes)
                        * 60_000L);
        final AlarmManager.AlarmClockInfo alarm = mAlarmManager.getNextAlarmClock(user);
        final long alarmMs = alarm == null ? AdaptiveCharging.NONE : alarm.getTriggerTime();
        run(() -> mLogic.onUserState(mode, fullOnce, topUpMs, alarmMs));
    }

    /** Runs one event on the handler thread and publishes the new state for the dump. */
    private void run(Runnable event) {
        event.run();
        mState = mLogic.toString();
    }

    private final class SystemHost implements AdaptiveCharging.Host {
        @Override
        public long wallTimeMs() {
            return System.currentTimeMillis();
        }

        @Override
        public long elapsedMs() {
            return SystemClock.elapsedRealtime();
        }

        @Override
        public ZoneId zone() {
            return ZoneId.systemDefault();
        }

        @Override
        public boolean setPolicy(AdaptiveCharging.Policy policy) {
            try {
                mHealth.setChargingPolicy(switch (policy) {
                    case DEFAULT -> BatteryChargingPolicy.DEFAULT;
                    case LONG_LIFE -> BatteryChargingPolicy.LONG_LIFE;
                    case FORCE_FULL_CHARGE -> BatteryChargingPolicy.FORCE_FULL_CHARGE;
                });
                Slog.i(TAG, "Charging policy " + policy);
                return true;
            } catch (RemoteException | RuntimeException e) {
                // Binder also reports a failed write (INVALID_OPERATION) as
                // UnsupportedOperationException, so this does not show missing support.
                Slog.w(TAG, "The health HAL did not accept the policy " + policy, e);
                return false;
            }
        }

        @Override
        public void setWakeAlarm(long wallTimeMs) {
            if (wallTimeMs == AdaptiveCharging.NONE) {
                mAlarmManager.cancel(mWakeListener);
            } else {
                mAlarmManager.setExact(
                        AlarmManager.RTC_WAKEUP, wallTimeMs, TAG, mWakeListener, mHandler);
            }
        }

        @Override
        public void saveTopUpMs(long topUpMs) {
            Settings.Global.putLong(mContext.getContentResolver(), TOP_UP_MS, topUpMs);
        }

        @Override
        public void saveHistory(String history) {
            FileOutputStream out = null;
            try {
                out = mHistoryFile.startWrite();
                out.write(history.getBytes(StandardCharsets.UTF_8));
                mHistoryFile.finishWrite(out);
            } catch (IOException e) {
                Slog.w(TAG, "Cannot store the charge history", e);
                mHistoryFile.failWrite(out);
            }
        }

        @Override
        public void clearFullOnce() {
            Settings.Global.putInt(mContext.getContentResolver(), FULL_ONCE, 0);
        }
    }
}
