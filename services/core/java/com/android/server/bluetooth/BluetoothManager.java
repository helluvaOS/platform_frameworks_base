/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.bluetooth;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.IBluetooth;
import android.bluetooth.IBluetoothCallback;
import android.bluetooth.IBluetoothGatt;
import android.bluetooth.IBluetoothManager;
import android.bluetooth.IBluetoothManagerCallback;
import android.bluetooth.IBluetoothProfileServiceConnection;
import android.bluetooth.IBluetoothStateChangeCallback;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.RemoteException;
import android.provider.Settings;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.IoThread;

class BluetoothManager extends IBluetoothManager.Stub {
    private static final String TAG = "BluetoothManager";

    private final Context mContext;

    @VisibleForTesting BluetoothHandler mHandler;
    @VisibleForTesting final BluetoothBroadcastReceiver mReceiver;
    @VisibleForTesting final Looper mLooper;

    // Resource properties
    private final boolean mWirelessConsentRequired;
    private final boolean mIsHearingAidProfileSupported;
    private final boolean mNoHomeScreen;
    private final boolean mIsPersistedStateSupported;
    private final boolean mAddressValidation;

    final IBluetoothCallback mBluetoothCallback = new IBluetoothCallback.Stub() {
        @Override
        public void onBluetoothStateChange(int prevState, int newState) throws RemoteException {
            Message msg = mHandler.obtainMessage(
                    BluetoothHandler.MSG_BLUETOOTH_STATE_CHANGE, prevState, newState);
            mHandler.sendMessage(msg);
        }
    };

    BluetoothManager(Context context) {
        mLooper = IoThread.get().getLooper();
        mContext = context;

        // Collect reources
        mWirelessConsentRequired = mContext.getResources()
                .getBoolean(R.bool.config_wirelessConsentRequired);
        mIsHearingAidProfileSupported = mContext.getResources()
                .getBoolean(com.android.internal.R.bool.config_hearing_aid_profile_supported);
        mNoHomeScreen = mContext.getResources().getBoolean(R.bool.config_noHomeScreen);
        mIsPersistedStateSupported = mContext.getResources()
                .getBoolean(R.bool.config_supportBluetoothPersistedState);
        mAddressValidation = mContext.getResources()
                .getBoolean(com.android.internal.R.bool.config_bluetooth_address_validation);

        // Initialize helper instances
        mHandler = new BluetoothHandler(mLooper, mContext);
        mReceiver = new BluetoothBroadcastReceiver(mContext);
    }

    @VisibleForTesting
    class BluetoothBroadcastReceiver extends BroadcastReceiver {
        BluetoothBroadcastReceiver(Context context) {
            registerIntentFilter(context);
        }

        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            switch (action) {
                case BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED:
                    handleLocalNameChangedIntent(intent);
                    break;
                case BluetoothAdapter.ACTION_BLUETOOTH_ADDRESS_CHANGED:
                    handleAddressChangedIntent(intent);
                    break;
                case Intent.ACTION_SETTING_RESTORED:
                    handleSettingsRestoredIntent(intent);
                    break;
                default:
                    break;
            }
        }

        @VisibleForTesting
        public void registerIntentFilter(Context context) {
            BluetoothLog.e("registerIntentFilter: " + context);
            IntentFilter filter = new IntentFilter();
            filter.addAction(BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED);
            filter.addAction(BluetoothAdapter.ACTION_BLUETOOTH_ADDRESS_CHANGED);
            filter.addAction(Intent.ACTION_SETTING_RESTORED);
            filter.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
            context.registerReceiver(this, filter);
        }

        private void handleLocalNameChangedIntent(Intent intent) {
            String newName = intent.getStringExtra(BluetoothAdapter.EXTRA_LOCAL_NAME);
            BluetoothLog.d("Bluetooth Adapter name changed to " + newName);
            Message msg = mHandler.obtainMessage(
                    BluetoothHandler.MSG_LOCAL_NAME_CHANGED, newName);
            mHandler.sendMessage(msg);
        }

        private void handleAddressChangedIntent(Intent intent) {
            String newAddress = intent.getStringExtra(BluetoothAdapter.EXTRA_BLUETOOTH_ADDRESS);
            BluetoothLog.d("Bluetooth Adapter address changed to " + newAddress);
            if (newAddress == null) return;
            Message msg = mHandler.obtainMessage(
                    BluetoothHandler.MSG_BLUETOOTH_ADDRESS_CHANGED, newAddress);
            mHandler.sendMessage(msg);
        }

        private void handleSettingsRestoredIntent(Intent intent) {
            final String name = intent.getStringExtra(Intent.EXTRA_SETTING_NAME);
            if (name == Settings.Global.BLUETOOTH_ON) {
                final String prevValue =
                        intent.getStringExtra(Intent.EXTRA_SETTING_PREVIOUS_VALUE);
                final String newValue = intent.getStringExtra(Intent.EXTRA_SETTING_NEW_VALUE);
                BluetoothLog.d("ACTION_SETTING_RESTORED with BLUETOOTH_ON, prevValue=" + prevValue
                        + ", newValue=" + newValue);

                if (!prevValue.equals(newValue) && (newValue.equals("0") || newValue.equals("1"))) {
                    Message msg = mHandler.obtainMessage(
                            BluetoothHandler.MSG_RESTORE_USER_SETTING,
                            Integer.valueOf(newValue), 0);
                    mHandler.sendMessage(msg);
                }
            }
        }
    }

    /**
     * Send enable message and set adapter name and address. Called when the boot phase becomes
     * PHASE_SYSTEM_SERVICES_READY.
     */
    public void handleOnBootPhase() {
        // TODO WIP
    }

    /**
     * Called when switching to a different foreground user.
     */
    public void handleOnSwitchUser(int userHandle) {
        // TODO WIP
    }

    /**
     * Called when user is unlocked.
     */
    public void handleOnUnlockUser(int userHandle) {
        // TODO WIP
    }

    @Override
    public IBluetooth registerAdapter(IBluetoothManagerCallback callback) {
        // TODO WIP
        return null;
    }

    @Override
    public void unregisterAdapter(IBluetoothManagerCallback callback) {
        // TODO WIP
    }

    @Override
    public void registerStateChangeCallback(IBluetoothStateChangeCallback callback) {
        // TODO WIP
    }

    @Override
    public void unregisterStateChangeCallback(IBluetoothStateChangeCallback callback) {
        // TODO WIP
    }

    @Override
    public boolean isEnabled() {
        // TODO WIP
        return false;
    }

    @Override
    public boolean enable(String packageName) {
        // TODO WIP
        return false;
    }

    @Override
    public boolean enableNoAutoConnect(String packageName) {
        // TODO WIP
        return false;
    }

    @Override
    public boolean disable(String packageName, boolean persist) {
        // TODO WIP
        return false;
    }

    @Override
    public int getState() {
        // TODO WIP
        return BluetoothAdapter.STATE_OFF;
    }

    @Override
    public IBluetoothGatt getBluetoothGatt() {
        // TODO WIP
        return null;
    }

    @Override
    public boolean bindBluetoothProfileService(int bluetoothProfile,
            IBluetoothProfileServiceConnection proxy) {
        // TODO WIP
        return false;
    }

    @Override
    public void unbindBluetoothProfileService(int bluetoothProfile,
            IBluetoothProfileServiceConnection proxy) {
        // TODO WIP
    }

    @Override
    public String getAddress() {
        // TODO WIP
        return null;
    }

    @Override
    public String getName() {
        // TODO WIP
        return null;
    }

    @Override
    public boolean onFactoryReset() {
        // TODO WIP
        return false;
    }

    @Override
    public boolean isBleScanAlwaysAvailable() {
        // TODO WIP
        return false;
    }

    @Override
    public boolean enableBle(String packageName, IBinder token) {
        // TODO WIP
        return false;
    }

    @Override
    public boolean disableBle(String packageName, IBinder token) {
        // TODO WIP
        return false;
    }

    @Override
    public boolean isBleAppPresent() {
        // TODO WIP
        return false;
    }

    @Override
    public boolean isHearingAidProfileSupported() {
        // TODO WIP
        return false;
    }

    @Override
    /** @hide */
    public java.util.List<String> getSystemConfigEnabledProfilesForPackage(String packageName) {
        // TODO WIP
        return null;
    }
}
