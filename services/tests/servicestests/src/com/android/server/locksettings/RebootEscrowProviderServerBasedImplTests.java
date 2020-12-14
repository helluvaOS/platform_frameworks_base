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

package com.android.server.locksettings;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.is;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.ContextWrapper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.stubbing.Answer;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class RebootEscrowProviderServerBasedImplTests {
    private SecretKey mKeyStoreEncryptionKey;
    private RebootEscrowKey mRebootEscrowKey;
    private ResumeOnRebootServiceProvider.ResumeOnRebootServiceConnection mServiceConnection;
    private LockSettingsStorageTestable mStorage;
    private RebootEscrowProviderServerBasedImpl mRebootEscrowProvider;

    private SecretKey generateNewRebootEscrowEncryptionKey() throws GeneralSecurityException {
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES);
        generator.init(new KeyGenParameterSpec.Builder(
                "reboot_escrow_data_test_key",
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }

    @Before
    public void setUp() throws Exception {
        mKeyStoreEncryptionKey = generateNewRebootEscrowEncryptionKey();
        mRebootEscrowKey = RebootEscrowKey.generate();
        mServiceConnection = mock(
                ResumeOnRebootServiceProvider.ResumeOnRebootServiceConnection.class);



        Context context = new ContextWrapper(InstrumentationRegistry.getContext());

        mStorage = new LockSettingsStorageTestable(context,
                new File(InstrumentationRegistry.getContext().getFilesDir(), "locksettings"));
        mRebootEscrowProvider = new RebootEscrowProviderServerBasedImpl(mStorage,
                new RebootEscrowProviderServerBasedImpl.Injector(mServiceConnection));
    }

    @Test
    public void getAndClearRebootEscrowKey_loopback_success() throws Exception {
        Answer<byte[]> fakeEncryption = invocation -> {
            byte[] secret = invocation.getArgument(0);
            for (int i = 0; i < secret.length; i++) {
                secret[i] = (byte)(secret[i] ^ 0xf);
            }
            return secret;
        };

        when(mServiceConnection.wrapSecret(any(), anyLong(), anyLong())).thenAnswer(fakeEncryption);
        when(mServiceConnection.unwrap(any(), anyLong())).thenAnswer(fakeEncryption);

        assertTrue(mRebootEscrowProvider.hasRebootEscrowSupport());
        mRebootEscrowProvider.storeRebootEscrowKey(mRebootEscrowKey, mKeyStoreEncryptionKey);
        assertTrue(mStorage.hasRebootEscrowServerBlob());


        RebootEscrowKey ks = mRebootEscrowProvider.getAndClearRebootEscrowKey(
                mKeyStoreEncryptionKey);
        assertThat(ks.getKeyBytes(), is(mRebootEscrowKey.getKeyBytes()));
        assertFalse(mStorage.hasRebootEscrowServerBlob());
    }

    @Test
    public void getAndClearRebootEscrowKey_failure() throws Exception {
        Answer<byte[]> fakeEncryption = invocation -> {
            byte[] secret = invocation.getArgument(0);
            for (int i = 0; i < secret.length; i++) {
                secret[i] = (byte)(secret[i] ^ 0xf);
            }
            return secret;
        };

        when(mServiceConnection.wrapSecret(any(), anyLong(), anyLong())).thenAnswer(fakeEncryption);
        when(mServiceConnection.unwrap(any(), anyLong())).thenAnswer(
                invocation -> {
                    byte[] secret = invocation.getArgument(0);
                    for (int i = 0; i < secret.length; i++) {
                        secret[i] = (byte)(secret[i] ^ 0xe);
                    }
                    return secret;
                }
        );

        assertTrue(mRebootEscrowProvider.hasRebootEscrowSupport());
        mRebootEscrowProvider.storeRebootEscrowKey(mRebootEscrowKey, mKeyStoreEncryptionKey);
        assertTrue(mStorage.hasRebootEscrowServerBlob());

        RebootEscrowKey ks = mRebootEscrowProvider.getAndClearRebootEscrowKey(
                mKeyStoreEncryptionKey);
        assertNotEquals(ks.getKeyBytes(), mRebootEscrowKey.getKeyBytes());
    }

    @Test
    public void getAndClearRebootEscrowKey_failure2() throws Exception {
        Answer<byte[]> fakeEncryption = invocation -> {
            byte[] secret = invocation.getArgument(0);
            for (int i = 0; i < secret.length; i++) {
                secret[i] = (byte)(secret[i] ^ 0xf);
            }
            return secret;
        };

        when(mServiceConnection.wrapSecret(any(), anyLong(), anyLong())).thenAnswer(fakeEncryption);
        doThrow(IOException.class).when(mServiceConnection).unwrap(any(), anyLong());

        assertTrue(mRebootEscrowProvider.hasRebootEscrowSupport());
        mRebootEscrowProvider.storeRebootEscrowKey(mRebootEscrowKey, mKeyStoreEncryptionKey);
        assertTrue(mStorage.hasRebootEscrowServerBlob());

        RebootEscrowKey ks = mRebootEscrowProvider.getAndClearRebootEscrowKey(
                mKeyStoreEncryptionKey);
        assertNull(ks);
    }

}

