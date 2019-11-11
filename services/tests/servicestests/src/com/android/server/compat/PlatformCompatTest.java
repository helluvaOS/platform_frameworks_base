/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.server.compat;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertThrows;

import android.compat.Compatibility;
import android.content.Context;
import android.content.pm.PackageManager;
import android.util.ArraySet;

import com.android.internal.compat.CompatibilityChangeConfig;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.HashMap;
import java.util.Map;

@RunWith(MockitoJUnitRunner.class)
public class PlatformCompatTest {

    @Mock
    private Context mContext;
    @Mock
    private PackageManager mPackageManager;

    private static final String PACKAGE_NAME = "my.package";

    @Before
    public void setUp() throws Exception {
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mPackageManager.getPackageUid(eq(PACKAGE_NAME), eq(0))).thenThrow(
                new PackageManager.NameNotFoundException());
    }

    class TestListener implements PlatformCompat.ChangeListener {
        private Map<String, Integer> mCalls = new HashMap<>();

        @Override
        public void onCompatChange(String packageName) {
            mCalls.put(packageName, mCalls.getOrDefault(packageName, 0) + 1);
        }

        Integer getNumCalls(String packageName) {
            return mCalls.getOrDefault(packageName, 0);
        }
    }

    private void testListenerCalledOnSetOverrides(boolean forTest) {
        PlatformCompat pc = new PlatformCompat(mContext);
        TestListener listener = new TestListener();

        pc.registerListener(1, listener);
        pc.registerListener(2, listener);

        ArraySet<Long> enabled = new ArraySet<>();
        ArraySet<Long> disabled = new ArraySet<>();
        enabled.add(1L);
        disabled.add(2L);

        if (forTest) {
            pc.setOverridesForTest(
                    new CompatibilityChangeConfig(
                            new Compatibility.ChangeConfig(enabled, disabled)),
                    PACKAGE_NAME);
        } else {
            pc.setOverrides(
                    new CompatibilityChangeConfig(
                            new Compatibility.ChangeConfig(enabled, disabled)),
                    PACKAGE_NAME);
        }
        assertThat(listener.getNumCalls(PACKAGE_NAME).equals(2)).isTrue();
    }

    private void testListenerCalledOnSetOverridesTwoListeners(boolean forTest) {
        PlatformCompat pc = new PlatformCompat(mContext);
        TestListener listener1 = new TestListener();

        pc.registerListener(1, listener1);

        ArraySet<Long> enabled = new ArraySet<>();
        ArraySet<Long> disabled = new ArraySet<>();
        enabled.add(1L);
        disabled.add(2L);

        if (forTest) {
            pc.setOverridesForTest(
                    new CompatibilityChangeConfig(
                            new Compatibility.ChangeConfig(enabled, disabled)),
                    PACKAGE_NAME);
        } else {
            pc.setOverrides(
                    new CompatibilityChangeConfig(
                            new Compatibility.ChangeConfig(enabled, disabled)),
                    PACKAGE_NAME);
        }
        assertThat(listener1.getNumCalls(PACKAGE_NAME).equals(1)).isTrue();

        TestListener listener2 = new TestListener();

        pc.registerListener(2, listener2);
        if (forTest) {
            pc.setOverridesForTest(
                    new CompatibilityChangeConfig(
                            new Compatibility.ChangeConfig(enabled, disabled)),
                    PACKAGE_NAME);
        } else {
            pc.setOverrides(
                    new CompatibilityChangeConfig(
                            new Compatibility.ChangeConfig(enabled, disabled)),
                    PACKAGE_NAME);
        }
        assertThat(listener1.getNumCalls(PACKAGE_NAME).equals(2)).isTrue();
        assertThat(listener2.getNumCalls(PACKAGE_NAME).equals(1)).isTrue();
    }

    @Test
    public void testRegisterListenerToSameIdThrows() {
        PlatformCompat pc = new PlatformCompat(mContext);
        TestListener listener = new TestListener();

        // Registering a listener to change 1 is successful.
        pc.registerListener(1, listener);
        // Registering a listener to change 2 is successful.
        pc.registerListener(2, listener);
        // Trying to register another listener to change id 1 fails.
        assertThrows(IllegalArgumentException.class, () -> pc.registerListener(1, listener));
    }

    @Test
    public void testListenerCalledOnSetOverrides() {
        testListenerCalledOnSetOverrides(false);
    }

    @Test
    public void testListenerNotCalledOnWrongPackage() {
        PlatformCompat pc = new PlatformCompat(mContext);
        TestListener listener = new TestListener();

        pc.registerListener(1, listener);
        pc.registerListener(2, listener);

        ArraySet<Long> enabled = new ArraySet<>();
        ArraySet<Long> disabled = new ArraySet<>();
        enabled.add(1L);
        disabled.add(2L);

        pc.setOverridesForTest(
                new CompatibilityChangeConfig(
                        new Compatibility.ChangeConfig(enabled, disabled)),
                PACKAGE_NAME);

        assertThat(listener.getNumCalls("other.package").equals(0)).isTrue();
    }

    @Test
    public void testListenerCalledOnSetOverridesTwoListeners() {
        testListenerCalledOnSetOverridesTwoListeners(false);
    }

    @Test
    public void testListenerCalledOnSetOverridesForTest() {
        testListenerCalledOnSetOverrides(true);
    }

    @Test
    public void testListenerCalledOnSetOverridesTwoListenersForTest() {
        testListenerCalledOnSetOverridesTwoListeners(true);
    }

    @Test
    public void testListenerCalledOnClearOverrides() {
        PlatformCompat pc = new PlatformCompat(mContext);
        TestListener listener1 = new TestListener();
        TestListener listener2 = new TestListener();

        pc.registerListener(1, listener1);
        pc.registerListener(2, listener2);

        ArraySet<Long> enabled = new ArraySet<>();
        ArraySet<Long> disabled = new ArraySet<>();
        enabled.add(1L);

        pc.setOverrides(
                new CompatibilityChangeConfig(
                        new Compatibility.ChangeConfig(enabled, disabled)),
                PACKAGE_NAME);
        assertThat(listener1.getNumCalls(PACKAGE_NAME).equals(1)).isTrue();
        assertThat(listener2.getNumCalls(PACKAGE_NAME).equals(0)).isTrue();

        pc.clearOverrides(PACKAGE_NAME);
        assertThat(listener1.getNumCalls(PACKAGE_NAME).equals(2)).isTrue();
        assertThat(listener2.getNumCalls(PACKAGE_NAME).equals(0)).isTrue();
    }

    @Test
    public void testListenerCalledOnClearOverridesMultipleOverrides() {
        PlatformCompat pc = new PlatformCompat(mContext);
        TestListener listener1 = new TestListener();
        TestListener listener2 = new TestListener();

        pc.registerListener(1, listener1);
        pc.registerListener(2, listener2);

        ArraySet<Long> enabled = new ArraySet<>();
        ArraySet<Long> disabled = new ArraySet<>();
        enabled.add(1L);
        disabled.add(2L);

        pc.setOverrides(
                new CompatibilityChangeConfig(
                        new Compatibility.ChangeConfig(enabled, disabled)),
                PACKAGE_NAME);
        assertThat(listener1.getNumCalls(PACKAGE_NAME).equals(1)).isTrue();
        assertThat(listener2.getNumCalls(PACKAGE_NAME).equals(1)).isTrue();

        pc.clearOverrides(PACKAGE_NAME);
        assertThat(listener1.getNumCalls(PACKAGE_NAME).equals(2)).isTrue();
        assertThat(listener2.getNumCalls(PACKAGE_NAME).equals(2)).isTrue();
    }

    @Test
    public void testListenerCalledOnClearOverrideExists() {
        PlatformCompat pc = new PlatformCompat(mContext);
        TestListener listener1 = new TestListener();
        TestListener listener2 = new TestListener();

        pc.registerListener(1, listener1);
        pc.registerListener(2, listener2);

        ArraySet<Long> enabled = new ArraySet<>();
        ArraySet<Long> disabled = new ArraySet<>();
        enabled.add(1L);

        pc.setOverrides(
                new CompatibilityChangeConfig(
                        new Compatibility.ChangeConfig(enabled, disabled)),
                PACKAGE_NAME);
        assertThat(listener1.getNumCalls(PACKAGE_NAME).equals(1)).isTrue();
        assertThat(listener2.getNumCalls(PACKAGE_NAME).equals(0)).isTrue();

        pc.clearOverride(1, PACKAGE_NAME);
        assertThat(listener1.getNumCalls(PACKAGE_NAME).equals(2)).isTrue();
        assertThat(listener2.getNumCalls(PACKAGE_NAME).equals(0)).isTrue();
    }

    @Test
    public void testListenerCalledOnClearOverrideDoesntExist() {
        PlatformCompat pc = new PlatformCompat(mContext);
        TestListener listener = new TestListener();

        pc.registerListener(1, listener);

        pc.clearOverride(1, PACKAGE_NAME);
        // Listener not called when a non existing override is removed.
        assertThat(listener.getNumCalls(PACKAGE_NAME).equals(0)).isTrue();
    }


}
