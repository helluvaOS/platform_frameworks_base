/*
 * Copyright 2021 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.*;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Message;
import android.provider.Settings;

import androidx.test.filters.MediumTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

@MediumTest
@RunWith(AndroidJUnit4.class)
public class BluetoothBroadcastReceiverTest {
    private Context mContext;
    private BluetoothHandler mHandler;
    private BluetoothBroadcastReceiver mReceiver;

    private static final String TEST_DEVICE_NAME = "Test Name";
    private static final String TEST_DEVICE_ADDRESS = "99:88:77:66:55:44";

    @Before
    public void setUp() throws Exception {
        initializeReceiver();
    }

    private void initializeReceiver() {
        mContext = mock(Context.class);
        mHandler = mock(BluetoothHandler.class);
        mReceiver = new BluetoothBroadcastReceiver(mContext, mHandler);
    }

    @Test
    public void testConstructor() {
        // Verify that the IntentFilter is accurately constructed.
        String[] expectedActions = {
            BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED,
            BluetoothAdapter.ACTION_BLUETOOTH_ADDRESS_CHANGED,
            Intent.ACTION_SETTING_RESTORED
        };
        ArgumentCaptor<IntentFilter> filterCaptor = ArgumentCaptor.forClass(IntentFilter.class);
        verify(mContext, times(1)).registerReceiver(any(), filterCaptor.capture());
        IntentFilter filter = filterCaptor.getValue();
        assertThat(filter).isNotNull();
        assertThat(filter.countActions()).isEqualTo(expectedActions.length);
        assertThat(filter.getPriority()).isEqualTo(IntentFilter.SYSTEM_HIGH_PRIORITY);
        for (String action: expectedActions) {
            assertThat(filter.hasAction(action)).isTrue();
        }
    }

    @Test
    public void testHandleLocalNameChangedIntent() {
        // Verify that the underlying BluetoothHandler enqueues the message
        // when the name change intent is received.
        Intent intent = new Intent(BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED);
        intent.putExtra(BluetoothAdapter.EXTRA_LOCAL_NAME, TEST_DEVICE_NAME);
        mReceiver.onReceive(mContext, intent);

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(mHandler).sendMessageDelayed(messageCaptor.capture(), anyLong());
        Message message = messageCaptor.getValue();
        assertThat(message).isNotNull();
        assertThat(message.what).isEqualTo(BluetoothHandler.MSG_LOCAL_NAME_CHANGED);
        assertThat((String) message.obj).isEqualTo(TEST_DEVICE_NAME);
    }

    @Test
    public void testHandleAddressChangedIntent() {
        // Verify that the underlying BluetoothHandler enqueues the message
        // when the address change intent is received.
        Intent intent = new Intent(BluetoothAdapter.ACTION_BLUETOOTH_ADDRESS_CHANGED);
        intent.putExtra(BluetoothAdapter.EXTRA_BLUETOOTH_ADDRESS, TEST_DEVICE_ADDRESS);
        mReceiver.onReceive(mContext, intent);

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(mHandler).sendMessageDelayed(messageCaptor.capture(), anyLong());
        Message message = messageCaptor.getValue();
        assertThat(message).isNotNull();
        assertThat(message.what).isEqualTo(BluetoothHandler.MSG_BLUETOOTH_ADDRESS_CHANGED);
        assertThat((String) message.obj).isEqualTo(TEST_DEVICE_ADDRESS);
    }

    @Test
    public void testHandleAddressChangedIntent_NullAddress() {
        // Verify that the underlying BluetoothHandler ignores null addresses.
        Intent intent = new Intent(BluetoothAdapter.ACTION_BLUETOOTH_ADDRESS_CHANGED);
        mReceiver.onReceive(mContext, intent);

        verify(mHandler, times(0)).sendMessageDelayed(any(), anyLong());
    }

    @Test
    public void testHandleSettingsRestoredIntent() {
        // Verify that the underlying BluetoothHandler enqueues the appropriate message
        // for every possible combination of inputs.
        String AimedSetting = Settings.Global.BLUETOOTH_ON;
        // 0 = Off, 1 = On, -1 = Invalid
        String[] states = new String[]{"0", "1", "-1"};
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                int enState = Integer.parseInt(states[j]);
                if (i == j) {
                    enState = -1;
                }
                testHandleSettingsRestoredIntentHelper(AimedSetting, states[i], states[j], enState);
            }
        }
        // Invalid Setting should always be ignored.
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                testHandleSettingsRestoredIntentHelper("-1", states[i], states[j], -1);
            }
        }
    }

    private void testHandleSettingsRestoredIntentHelper(String settingsName, String prevValue,
            String value, int state) {
        initializeReceiver();

        Intent intent = new Intent(Intent.ACTION_SETTING_RESTORED);
        intent.putExtra(Intent.EXTRA_SETTING_NAME, settingsName);
        intent.putExtra(Intent.EXTRA_SETTING_PREVIOUS_VALUE, prevValue);
        intent.putExtra(Intent.EXTRA_SETTING_NEW_VALUE, value);
        mReceiver.onReceive(mContext, intent);

        // Target state < 0 indicates this message should be ignored.
        if (state < 0) {
            verify(mHandler, times(0)).sendMessageDelayed(any(), anyLong());
        } else {
            ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
            verify(mHandler).sendMessageDelayed(messageCaptor.capture(), anyLong());
            Message message = messageCaptor.getValue();
            assertThat(message).isNotNull();
            assertThat(message.what).isEqualTo(BluetoothHandler.MSG_RESTORE_USER_SETTING);
            assertThat(message.arg1).isEqualTo(state);
            assertThat(message.arg2).isEqualTo(0);
        }
    }
}
