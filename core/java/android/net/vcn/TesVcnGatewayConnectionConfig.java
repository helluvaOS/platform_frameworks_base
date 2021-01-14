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
package android.net.vcn;

import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.annotation.SystemApi.Client;
import android.content.Context;
import android.os.PersistableBundle;

import dalvik.system.PathClassLoader;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

public abstract class TesVcnGatewayConnectionConfig {

    @NonNull
    public static TesVcnGatewayConnectionConfig buildFromPersistableBundle(
            @NonNull PersistableBundle bundle) {
        return new IkeClassFactory().getVcnConfigFromPersistableBundle(bundle);
    }

    @NonNull
    public abstract PersistableBundle toPersistableBundle();

    /** @hide */
    public static class IkeClassFactory {
        private static final String IKE_LIB_PATH =
                "/apex/com.android.ipsec/javalib/android.net.ipsec.ike.jar";

        private final PathClassLoader mIkeClassLoader;

        public IkeClassFactory() {
            mIkeClassLoader =
                    new PathClassLoader(IKE_LIB_PATH, IkeClassFactory.class.getClassLoader());
        }

        public TesVcnGatewayConnectionConfig getVcnConfigFromPersistableBundle(
                PersistableBundle bundle) {
            try {
                Class<?> vcnIkeClass =
                        Class.forName("android.net.ipsec.ike.VcnIkeConfig", true, mIkeClassLoader);
                Method method =
                        vcnIkeClass.getMethod(
                                "fromPersistableBundle", PersistableBundle.class);

                return (TesVcnGatewayConnectionConfig)
                        method.invoke(null /*underlying obj; unsused */, bundle);
            } catch (ClassNotFoundException
                    | NoSuchMethodException
                    | IllegalAccessException
                    | InvocationTargetException
                    | ExceptionInInitializerError e) {
                throw new IllegalArgumentException("Failed to load or invoke method", e);
            }
        }
    }
}
