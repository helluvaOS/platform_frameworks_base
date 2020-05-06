/*
 * Copyright 2020 The Android Open Source Project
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

import static org.mockito.Mockito.*;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Message;
import android.provider.Settings;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.MediumTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@MediumTest
@RunWith(AndroidJUnit4.class)
public class BluetoothManagerTest {
    private Context mContext;
    private BluetoothManager mBluetoothManager;
    private Message mMessage;
    private IntentFilter mIntentFilter;
    private BluetoothHandler mMockHandler;

    private static final String sTestDeivceName = "Test Name";
    private static final String sTestDeivceAddress = "99:88:77:66:55:44";

    @Before
    public void setUp() throws Exception {
        mContext = InstrumentationRegistry.getTargetContext();
        mBluetoothManager = new BluetoothManager(mContext);
        mockBluetoothHandler();
    }

    private void mockBluetoothHandler() {
        mMockHandler = mock(BluetoothHandler.class);
        mBluetoothManager.mHandler = mMockHandler;
        doAnswer(invocation -> {
            mMessage = (Message) invocation.getArguments()[0];
            return true;
        }).when(mMockHandler).sendMessageDelayed(any(), anyLong());
    }

    @Test
    public void testRegisterIntentFilter() {
        String[] expectActions = {
            BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED,
            BluetoothAdapter.ACTION_BLUETOOTH_ADDRESS_CHANGED,
            Intent.ACTION_SETTING_RESTORED
        };
        int expectPriority = IntentFilter.SYSTEM_HIGH_PRIORITY;

        Context mockContext = mock(Context.class);
        doAnswer(invocation -> {
            mIntentFilter = (IntentFilter) invocation.getArguments()[1];
            return null;
        }).when(mockContext).registerReceiver(any(), any());
        mBluetoothManager.mReceiver.registerIntentFilter(mockContext);

        verify(mockContext).registerReceiver(any(), any());
        Assert.assertNotNull(mIntentFilter);
        Assert.assertEquals(mIntentFilter.countActions(), expectActions.length);
        Assert.assertEquals(mIntentFilter.getPriority(), expectPriority);
        for (String action : expectActions) {
            Assert.assertTrue(mIntentFilter.hasAction(action));
        }
    }

    @Test
    public void testHandleLocalNameChangedIntent() {
        Assert.assertNotNull(mBluetoothManager.mReceiver);

        Intent intent = new Intent(BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED);
        intent.putExtra(BluetoothAdapter.EXTRA_LOCAL_NAME, sTestDeivceName);
        mBluetoothManager.mReceiver.onReceive(mContext, intent);

        verify(mMockHandler).sendMessageDelayed(any(), anyLong());
        Assert.assertNotNull(mMessage);
        Assert.assertTrue(mMessage.what == BluetoothHandler.MSG_LOCAL_NAME_CHANGED);
        Assert.assertTrue((String) mMessage.obj == sTestDeivceName);
    }

    @Test
    public void testHandleAddressChangedIntent() {
        Assert.assertNotNull(mBluetoothManager.mReceiver);

        Intent intent = new Intent(BluetoothAdapter.ACTION_BLUETOOTH_ADDRESS_CHANGED);
        intent.putExtra(BluetoothAdapter.EXTRA_BLUETOOTH_ADDRESS, sTestDeivceAddress);
        mBluetoothManager.mReceiver.onReceive(mContext, intent);

        verify(mMockHandler).sendMessageDelayed(any(), anyLong());
        Assert.assertNotNull(mMessage);
        Assert.assertTrue(mMessage.what == BluetoothHandler.MSG_BLUETOOTH_ADDRESS_CHANGED);
        Assert.assertTrue((String) mMessage.obj == sTestDeivceAddress);
    }

    @Test
    public void testHandleAddressChangedIntent_NullAddress() {
        Assert.assertNotNull(mBluetoothManager.mReceiver);

        Intent intent = new Intent(BluetoothAdapter.ACTION_BLUETOOTH_ADDRESS_CHANGED);
        mBluetoothManager.mReceiver.onReceive(mContext, intent);

        verify(mMockHandler, times(0)).sendMessageDelayed(any(), anyLong());
    }

    private void testHandleSettingsRestoredIntentHelper(String settingsName, String preValue,
            String value, int state) {
        mockBluetoothHandler();
        Assert.assertNotNull(mBluetoothManager.mReceiver);

        Intent intent = new Intent(Intent.ACTION_SETTING_RESTORED);
        intent.putExtra(Intent.EXTRA_SETTING_NAME, settingsName);
        intent.putExtra(Intent.EXTRA_SETTING_PREVIOUS_VALUE, preValue);
        intent.putExtra(Intent.EXTRA_SETTING_NEW_VALUE, value);
        mBluetoothManager.mReceiver.onReceive(mContext, intent);

        // Target state < 0 means ignore
        if (state < 0) {
            verify(mMockHandler, times(0)).sendMessageDelayed(any(), anyLong());
        } else {
            verify(mMockHandler).sendMessageDelayed(any(), anyLong());
            Assert.assertNotNull(mMessage);
            Assert.assertTrue(mMessage.what == BluetoothHandler.MSG_RESTORE_USER_SETTING);
            Assert.assertTrue(mMessage.arg1 == state);
            Assert.assertTrue(mMessage.arg2 == 0);
        }
    }

    @Test
    public void testHandleSettingsRestoredIntent() {
        String AimedSetting = Settings.Global.BLUETOOTH_ON;
        String StoredOff = "0";
        String StoredOn = "1";
        String Invalid = "Invalid";
        int Ignore = -1;
        int Off = 0;
        int On = 1;

        testHandleSettingsRestoredIntentHelper(AimedSetting, StoredOff, StoredOff, Ignore);
        testHandleSettingsRestoredIntentHelper(AimedSetting, StoredOff, StoredOn, On);
        testHandleSettingsRestoredIntentHelper(AimedSetting, StoredOff, Invalid, Ignore);
        testHandleSettingsRestoredIntentHelper(AimedSetting, StoredOn, StoredOff, Off);
        testHandleSettingsRestoredIntentHelper(AimedSetting, StoredOn, StoredOn, Ignore);
        testHandleSettingsRestoredIntentHelper(AimedSetting, StoredOn, Invalid, Ignore);
        testHandleSettingsRestoredIntentHelper(AimedSetting, Invalid, StoredOn, On);
        testHandleSettingsRestoredIntentHelper(AimedSetting, Invalid, StoredOff, Off);
        testHandleSettingsRestoredIntentHelper(AimedSetting, Invalid, Invalid, Ignore);

        testHandleSettingsRestoredIntentHelper(Invalid, StoredOff, StoredOff, Ignore);
        testHandleSettingsRestoredIntentHelper(Invalid, StoredOff, StoredOn, Ignore);
        testHandleSettingsRestoredIntentHelper(Invalid, StoredOff, Invalid, Ignore);
        testHandleSettingsRestoredIntentHelper(Invalid, StoredOn, StoredOff, Ignore);
        testHandleSettingsRestoredIntentHelper(Invalid, StoredOn, StoredOn, Ignore);
        testHandleSettingsRestoredIntentHelper(Invalid, StoredOn, Invalid, Ignore);
        testHandleSettingsRestoredIntentHelper(Invalid, Invalid, StoredOn, Ignore);
        testHandleSettingsRestoredIntentHelper(Invalid, Invalid, StoredOff, Ignore);
        testHandleSettingsRestoredIntentHelper(Invalid, Invalid, Invalid, Ignore);
    }

    @Test
    public void testOnBluetoothStateChange() throws Exception {
        Assert.assertNotNull(mBluetoothManager.mBluetoothCallback);
        mBluetoothManager.mBluetoothCallback.onBluetoothStateChange(0, 1);

        verify(mMockHandler).sendMessageDelayed(any(), anyLong());
        Assert.assertNotNull(mMessage);
        Assert.assertTrue(mMessage.what == BluetoothHandler.MSG_BLUETOOTH_STATE_CHANGE);
        Assert.assertTrue(mMessage.arg1 == 0);
        Assert.assertTrue(mMessage.arg2 == 1);
    }
}
