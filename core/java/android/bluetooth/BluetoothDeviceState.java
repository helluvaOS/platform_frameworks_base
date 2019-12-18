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

package android.bluetooth;

import android.annotation.Nullable;
import android.annotation.SystemApi;

/**
 * Represents the current state of the BluetoothDevice mDevice
 *
 * @hide
 */
@SystemApi
public class BluetoothDeviceState {

    BluetoothDevice mDevice;
    int mConnectionState;
    int mProfile;
    int mVolume;
    BluetoothCodecConfig mCodecConfig;

    public BluetoothDeviceState(@Nullable BluetoothDevice device, int connectionState, int profile,
            int volume, @Nullable BluetoothCodecConfig codecConfig) {
        mDevice = device;
        mConnectionState = connectionState;
        mProfile = profile;
        mVolume = volume;
        mCodecConfig = codecConfig;
    }

    public @Nullable BluetoothDevice getDevice() {
        return mDevice;
    }

    public void setDevice(@Nullable BluetoothDevice device) {
        mDevice = device;
    }

    public int getConnectionState() {
        return mConnectionState;
    }

    public void setConnectionState(int connectionState) {
        mConnectionState = connectionState;
    }

    public int getProfile() {
        return mProfile;
    }

    public void setProfile(int profile) {
        mProfile = profile;
    }

    public int getVolume() {
        return mVolume;
    }

    public void setVolume(int volume) {
        mVolume = volume;
    }

    public @Nullable BluetoothCodecConfig getCodecConfig() {
        return mCodecConfig;
    }

    public void setCodecConfig(@Nullable BluetoothCodecConfig codecConfig) {
        mCodecConfig = codecConfig;
    }

}
