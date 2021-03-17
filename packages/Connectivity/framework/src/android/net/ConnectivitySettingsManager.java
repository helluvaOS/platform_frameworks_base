/*
 * Copyright (C) 2021 The Android Open Source Project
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

package android.net;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.content.Context;
import android.provider.Settings;

/**
 * A manager class to set and get connectivity module settings.
 *
 * @hide
 */
@SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
public class ConnectivitySettingsManager {

    private ConnectivitySettingsManager() {}

    /**
     * Whether to automatically switch away from wifi networks that lose Internet access.
     * Only meaningful if config_networkAvoidBadWifi is set to 0, otherwise the system always
     * avoids such networks. Valid values are:
     *
     * 0: Don't avoid bad wifi, don't prompt the user. Get stuck on bad wifi like it's 2013.
     * null: Ask the user whether to switch away from bad wifi.
     * 1: Avoid bad wifi.
     */
    private static final String NETWORK_AVOID_BAD_WIFI = "network_avoid_bad_wifi";

    /**
     * User setting for ConnectivityManager.getMeteredMultipathPreference(). This value may be
     * overridden by the system based on device or application state. If null, the value
     * specified by config_networkMeteredMultipathPreference is used.
     */
    private static final String NETWORK_METERED_MULTIPATH_PREFERENCE =
            "network_metered_multipath_preference";

    /**
     * Get network avoid bad wifi value from settings.
     */
    @Nullable
    public static String getNetworkAvoidBadWifi(@NonNull Context context) {
        return Settings.Global.getString(context.getContentResolver(), NETWORK_AVOID_BAD_WIFI);
    }

    /**
     * Set network avoid bad wifi value from settings.
     */
    public static void setNetworkAvoidBadWifi(@NonNull Context context, @Nullable String value) {
        Settings.Global.putString(context.getContentResolver(), NETWORK_AVOID_BAD_WIFI, value);
    }

    /**
     * Get network avoid bad wifi value uri.
     */
    @NonNull
    public static Uri getNetworkAvoidBadWifiUri() {
        return Settings.Global.getUriFor(NETWORK_AVOID_BAD_WIFI);
    }

    /**
     * Get network metered multipath preference from settings.
     */
    @Nullable
    public static String getNetworkMeteredMultipathPreference(@NonNull Context context) {
        return Settings.Global.getString(
                context.getContentResolver(), NETWORK_METERED_MULTIPATH_PREFERENCE);
    }

    /**
     * Set network metered multipath preference to settings.
     */
    public static void setNetworkMeteredMultipathPreference(@NonNull Context context,
            @Nullable String preference) {
        Settings.Global.putString(
                context.getContentResolver(), NETWORK_METERED_MULTIPATH_PREFERENCE, preference);
    }

    /**
     * Get network metered multipath preference uri.
     */
    @NonNull
    public static Uri getNetworkMeteredMultipathPreferenceUri() {
        return Settings.Global.getUriFor(NETWORK_METERED_MULTIPATH_PREFERENCE);
    }
}
