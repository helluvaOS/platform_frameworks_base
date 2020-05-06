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

import android.bluetooth.IBluetooth;
import android.bluetooth.IBluetoothGatt;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.UserHandle;
import android.provider.Settings;

import com.android.internal.annotations.VisibleForTesting;

/**
 * Class for BluetoothHandler to access other services or content resolvers
 */
@VisibleForTesting
public class BluetoothDocker {
    // Bluetooth persisted setting is off
    static final int BLUETOOTH_OFF = 0;
    // Bluetooth persisted setting is on
    static final int BLUETOOTH_ON_BLUETOOTH = 1;

    private static final String SECURE_SETTINGS_ADDR_VALID = "bluetooth_addr_valid";
    private static final String SECURE_SETTINGS_ADDRESS = "bluetooth_address";
    private static final String SECURE_SETTINGS_NAME = "bluetooth_name";

    private final ContentResolver mContentResolver;
    private final Context mContext;

    BluetoothDocker(Context context) {
        mContext = context;
        mContentResolver = mContext.getContentResolver();
    }

    /**
     * Bind and startup the Bluetooth service
     */
    @VisibleForTesting
    public boolean bindAdapter(ServiceConnection conn) {
        Intent intent = new Intent(IBluetooth.class.getName());
        return doBind(intent, conn, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
    }

    /**
     * Bind and startup the BluetoothGatt profile service
     */
    @VisibleForTesting
    public boolean bindGatt(ServiceConnection conn) {
        Intent intent = new Intent(IBluetoothGatt.class.getName());
        return doBind(intent, conn, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
    }

    /**
     * Bind to a specific Bluetooth profile service
     */
    @VisibleForTesting
    public boolean bindProfile(Intent intent, ServiceConnection conn) {
        return doBind(intent, conn, 0);
    }

    private boolean doBind(Intent intent, ServiceConnection conn, int flags) {
        ComponentName comp = intent.resolveSystemService(mContext.getPackageManager(), 0);
        intent.setComponent(comp);
        if (comp == null || !mContext.bindServiceAsUser(intent, conn, flags,
                  UserHandle.CURRENT)) {
            return false;
        }
        return true;
    }

    /**
     * Get a binder interface of the Bluetooth service
     */
    @VisibleForTesting
    public IBluetooth getBluetoothInterface(IBinder service) {
        return IBluetooth.Stub.asInterface(Binder.allowBlocking(service));
    }

    /**
     * Store Bluetooth persist setting
     */
    @VisibleForTesting
    public void persistBluetoothSetting(int value) {
        // waive WRITE_SECURE_SETTINGS permission check
        long callingIdentity = Binder.clearCallingIdentity();
        Settings.Global.putInt(mContentResolver, Settings.Global.BLUETOOTH_ON, value);
        Binder.restoreCallingIdentity(callingIdentity);
    }

    /**
     * Store local Bluetooth device name
     */
    @VisibleForTesting
    public void storeName(String name) {
        Settings.Secure.putString(mContentResolver, SECURE_SETTINGS_NAME, name);
    }

    /**
     * Store local Bluetooth device address
     */
    @VisibleForTesting
    public void storeAddress(String address) {
        Settings.Secure.putString(mContentResolver, SECURE_SETTINGS_ADDRESS, address);
    }

    /**
     * Store the validation of local Bluetooth device address
     */
    @VisibleForTesting
    public void storeAddrValid(int valid) {
        Settings.Secure.putInt(mContentResolver, SECURE_SETTINGS_ADDR_VALID, valid);
    }

    /**
     * Get stored local Bluetooth device name
     */
    @VisibleForTesting
    public String getStoredName() {
        return Settings.Secure.getString(mContentResolver, SECURE_SETTINGS_NAME);
    }

    /**
     * Get stored local Bluetooth device address
     */
    @VisibleForTesting
    public String getStoredAddress() {
        return Settings.Secure.getString(mContentResolver, SECURE_SETTINGS_ADDRESS);
    }

    /**
     * Get stored validation of local Bluetooth device address
     */
    @VisibleForTesting
    public boolean isStoredAddressValid() {
        return Settings.Secure.getInt(mContentResolver, SECURE_SETTINGS_ADDR_VALID, 0) == 0;
    }

    /**
     * Get stored persisted Bluetooth setting
     */
    @VisibleForTesting
    public int getPersistedBluetoothSetting() {
        return Settings.Global.getInt(mContentResolver, Settings.Global.BLUETOOTH_ON,
                BLUETOOTH_ON_BLUETOOTH);
    }
}
