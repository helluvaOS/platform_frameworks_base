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

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.content.Context;
import android.provider.Settings;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * A manager class for connectivity module settings.
 *
 * @hide
 */
@SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
public class ConnectivitySettingsManager {

    private ConnectivitySettingsManager() {}

    /** Data activity timeout settings */

    /**
     * Inactivity timeout to track mobile data activity.
     *
     * If set to a positive integer, it indicates the inactivity timeout value in seconds to
     * infer the data activity of mobile network. After a period of no activity on mobile
     * networks with length specified by the timeout, an {@code ACTION_DATA_ACTIVITY_CHANGE}
     * intent is fired to indicate a transition of network status from "active" to "idle". Any
     * subsequent activity on mobile networks triggers the firing of {@code
     * ACTION_DATA_ACTIVITY_CHANGE} intent indicating transition from "idle" to "active".
     *
     * Network activity refers to transmitting or receiving data on the network interfaces.
     *
     * Tracking is disabled if set to zero or negative value.
     *
     * @hide
     */
    public static final String DATA_ACTIVITY_TIMEOUT_MOBILE = "data_activity_timeout_mobile";

    /**
     * Timeout to tracking Wifi data activity. Same as {@code DATA_ACTIVITY_TIMEOUT_MOBILE}
     * but for Wifi network.
     *
     * @hide
     */
    public static final String DATA_ACTIVITY_TIMEOUT_WIFI = "data_activity_timeout_wifi";

    /** Dns resolver settings */

    /**
     * Sample validity in seconds to configure for the system DNS resolver.
     *
     * @hide
     */
    public static final String DNS_RESOLVER_SAMPLE_VALIDITY_SECONDS =
            "dns_resolver_sample_validity_seconds";

    /**
     * Success threshold in percent for use with the system DNS resolver.
     *
     * @hide
     */
    public static final String DNS_RESOLVER_SUCCESS_THRESHOLD_PERCENT =
            "dns_resolver_success_threshold_percent";

    /**
     * Minimum number of samples needed for statistics to be considered meaningful in the
     * system DNS resolver.
     *
     * @hide
     */
    public static final String DNS_RESOLVER_MIN_SAMPLES = "dns_resolver_min_samples";

    /**
     * Maximum number taken into account for statistics purposes in the system DNS resolver.
     *
     * @hide
     */
    public static final String DNS_RESOLVER_MAX_SAMPLES = "dns_resolver_max_samples";

    /** Network switch notification settings */

    /**
     * The maximum number of notifications shown in 24 hours when switching networks.
     *
     * @hide
     */
    public static final String NETWORK_SWITCH_NOTIFICATION_DAILY_LIMIT =
            "network_switch_notification_daily_limit";

    /**
     * The minimum time in milliseconds between notifications when switching networks.
     *
     * @hide
     */
    public static final String NETWORK_SWITCH_NOTIFICATION_RATE_LIMIT_MILLIS =
            "network_switch_notification_rate_limit_millis";

    /** Captive portal settings */

    /**
     * The URL used for HTTP captive portal detection upon a new connection.
     * A 204 response code from the server is used for validation.
     *
     * @hide
     */
    public static final String CAPTIVE_PORTAL_HTTP_URL = "captive_portal_http_url";

    /**
     * What to do when connecting a network that presents a captive portal.
     * Must be one of the CAPTIVE_PORTAL_MODE_* constants above.
     *
     * The default for this setting is CAPTIVE_PORTAL_MODE_PROMPT.
     *
     * @hide
     */
    public static final String CAPTIVE_PORTAL_MODE = "captive_portal_mode";

    /**
     * Don't attempt to detect captive portals.
     */
    public static final int CAPTIVE_PORTAL_MODE_IGNORE = 0;

    /**
     * When detecting a captive portal, display a notification that
     * prompts the user to sign in.
     */
    public static final int CAPTIVE_PORTAL_MODE_PROMPT = 1;

    /**
     * When detecting a captive portal, immediately disconnect from the
     * network and do not reconnect to that network in the future.
     */
    public static final int CAPTIVE_PORTAL_MODE_AVOID = 2;

    /** @hide */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(value = {
            CAPTIVE_PORTAL_MODE_IGNORE,
            CAPTIVE_PORTAL_MODE_PROMPT,
            CAPTIVE_PORTAL_MODE_AVOID,
    })
    public @interface CaptivePortalMode {}

    /** Global http proxy settings */

    /**
     * Host name for global http proxy. Set via ConnectivityManager.
     *
     * @hide
     */
    public static final String GLOBAL_HTTP_PROXY_HOST = "global_http_proxy_host";

    /**
     * Integer host port for global http proxy. Set via ConnectivityManager.
     *
     * @hide
     */
    public static final String GLOBAL_HTTP_PROXY_PORT = "global_http_proxy_port";

    /**
     * Exclusion list for global proxy. This string contains a list of
     * comma-separated domains where the global proxy does not apply.
     * Domains should be listed in a comma- separated list. Example of
     * acceptable formats: ".domain1.com,my.domain2.com" Use
     * ConnectivityManager to set/get.
     *
     * @hide
     */
    public static final String GLOBAL_HTTP_PROXY_EXCLUSION_LIST =
            "global_http_proxy_exclusion_list";

    /**
     * The location PAC File for the proxy.
     *
     * @hide
     */
    public static final String GLOBAL_HTTP_PROXY_PAC = "global_proxy_pac_url";

    /** Private dns settings */

    /**
     * The requested Private DNS mode (string), and an accompanying specifier (string).
     *
     * Currently, the specifier holds the chosen provider name when the mode requests
     * a specific provider. It may be used to store the provider name even when the
     * mode changes so that temporarily disabling and re-enabling the specific
     * provider mode does not necessitate retyping the provider hostname.
     *
     * @hide
     */
    public static final String PRIVATE_DNS_MODE = "private_dns_mode";

    /**
     * The specific Private DNS provider name.
     *
     * @hide
     */
    public static final String PRIVATE_DNS_SPECIFIER = "private_dns_specifier";

    /**
     * Forced override of the default mode (hardcoded as "automatic", nee "opportunistic").
     * This allows changing the default mode without effectively disabling other modes,
     * all of which require explicit user action to enable/configure. See also b/79719289.
     *
     * Value is a string, suitable for assignment to PRIVATE_DNS_MODE above.
     *
     * @hide
     */
    public static final String PRIVATE_DNS_DEFAULT_MODE = "private_dns_default_mode";

    /** Other settings */

    /**
     * The number of milliseconds to hold on to a PendingIntent based request. This delay gives
     * the receivers of the PendingIntent an opportunity to make a new network request before
     * the Network satisfying the request is potentially removed.
     *
     * @hide
     */
    public static final String CONNECTIVITY_RELEASE_PENDING_INTENT_DELAY_MS =
            "connectivity_release_pending_intent_delay_ms";

    /**
     * Whether the mobile data connection should remain active even when higher
     * priority networks like WiFi are active, to help make network switching faster.
     *
     * See ConnectivityService for more info.
     *
     * (0 = disabled, 1 = enabled)
     *
     * @hide
     */
    public static final String MOBILE_DATA_ALWAYS_ON = "mobile_data_always_on";

    /**
     * Whether the wifi data connection should remain active even when higher
     * priority networks like Ethernet are active, to keep both networks.
     * In the case where higher priority networks are connected, wifi will be
     * unused unless an application explicitly requests to use it.
     *
     * See ConnectivityService for more info.
     *
     * (0 = disabled, 1 = enabled)
     *
     * @hide
     */
    public static final String WIFI_ALWAYS_REQUESTED = "wifi_always_requested";

    /**
     * Whether to automatically switch away from wifi networks that lose Internet access.
     * Only meaningful if config_networkAvoidBadWifi is set to 0, otherwise the system always
     * avoids such networks. Valid values are:
     *
     * 0: Don't avoid bad wifi, don't prompt the user. Get stuck on bad wifi like it's 2013.
     * null: Ask the user whether to switch away from bad wifi.
     * 1: Avoid bad wifi.
     *
     * @hide
     */
    public static final String NETWORK_AVOID_BAD_WIFI = "network_avoid_bad_wifi";

    /**
     * User setting for ConnectivityManager.getMeteredMultipathPreference(). This value may be
     * overridden by the system based on device or application state. If null, the value
     * specified by config_networkMeteredMultipathPreference is used.
     *
     * @hide
     */
    public static final String NETWORK_METERED_MULTIPATH_PREFERENCE =
            "network_metered_multipath_preference";

    /**
     * Get mobile data activity timeout from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default timeout if no setting value.
     * @return The timeout to track mobile data activity.
     */
    public static int getMobileDataActivityTimeout(@NonNull Context context, int def) {
        return Settings.Global.getInt(
                context.getContentResolver(), DATA_ACTIVITY_TIMEOUT_MOBILE, def);
    }

    /**
     * Set mobile data activity timeout to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param timeout The mobile data activity timeout.
     */
    public static void setMobileDataActivityTimeout(@NonNull Context context, int timeout) {
        Settings.Global.putInt(context.getContentResolver(), DATA_ACTIVITY_TIMEOUT_MOBILE, timeout);
    }

    /**
     * Get wifi data activity timeout from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default timeout if no setting value.
     * @return The timeout to track wifi data activity.
     */
    public static int getWifiDataActivityTimeout(@NonNull Context context, int def) {
        return Settings.Global.getInt(
                context.getContentResolver(), DATA_ACTIVITY_TIMEOUT_WIFI, def);
    }

    /**
     * Set wifi data activity timeout to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param timeout The wifi data activity timeout.
     */
    public static void setWifiDataActivityTimeout(@NonNull Context context, int timeout) {
        Settings.Global.putInt(context.getContentResolver(), DATA_ACTIVITY_TIMEOUT_WIFI, timeout);
    }

    /**
     * Get dns resolver sample validity time(second) from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default time if no setting value.
     * @return The sample validity time in seconds to configure for the system DNS resolver.
     */
    public static int getDnsResolverSampleValidityTime(@NonNull Context context, int def) {
        return Settings.Global.getInt(
                context.getContentResolver(), DNS_RESOLVER_SAMPLE_VALIDITY_SECONDS, def);
    }

    /**
     * Set dns resolver sample validity time(second) to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param time The sample validity time in seconds.
     */
    public static void setDnsResolverSampleValidityTime(@NonNull Context context, int time) {
        Settings.Global.putInt(
                context.getContentResolver(), DNS_RESOLVER_SAMPLE_VALIDITY_SECONDS, time);
    }

    /**
     * Get dns resolver success threshold percent from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default value if no setting value.
     * @return The success threshold in percent for use with the system DNS resolver.
     */
    public static int getDnsResolverSuccessThresholdPercent(@NonNull Context context, int def) {
        return Settings.Global.getInt(
                context.getContentResolver(), DNS_RESOLVER_SUCCESS_THRESHOLD_PERCENT, def);
    }

    /**
     * Set dns resolver success threshold percent to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param percent The success threshold percent.
     */
    public static void setDnsResolverSuccessThresholdPercent(@NonNull Context context,
            int percent) {
        Settings.Global.putInt(
                context.getContentResolver(), DNS_RESOLVER_SUCCESS_THRESHOLD_PERCENT, percent);
    }

    /**
     * Get dns resolver minimum number of samples from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default number if no setting value.
     * @return The minimum number of samples needed for statistics to be considered meaningful in
     *         the system DNS resolver.
     */
    public static int getDnsResolverMinimumSamples(@NonNull Context context, int def) {
        return Settings.Global.getInt(context.getContentResolver(), DNS_RESOLVER_MIN_SAMPLES, def);
    }

    /**
     * Set dns resolver minimum number of samples to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param number The minimum number of samples.
     */
    public static void setDnsResolverMinimumSamples(@NonNull Context context, int number) {
        Settings.Global.putInt(context.getContentResolver(), DNS_RESOLVER_MIN_SAMPLES, number);
    }

    /**
     * Get dns resolver maximum number of samples from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default number if no setting value.
     * @return The maximum number of samples needed for statistics to be considered meaningful in
     *         the system DNS resolver.
     */
    public static int getDnsResolverMaximumSamples(@NonNull Context context, int def) {
        return Settings.Global.getInt(context.getContentResolver(), DNS_RESOLVER_MAX_SAMPLES, def);
    }

    /**
     * Set dns resolver maximum number of samples to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param number The maximum number of samples.
     */
    public static void setDnsResolverMaximumSamples(@NonNull Context context, int number) {
        Settings.Global.putInt(context.getContentResolver(), DNS_RESOLVER_MAX_SAMPLES, number);
    }

    /**
     * Get maximum number of switching network notifications shown in 24 hours from {@link Settings}
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default number if no setting value.
     * @return The maximum number of notifications shown in 24 hours when switching networks.
     */
    public static int getNetworkSwitchNotificationDailyLimit(@NonNull Context context, int def) {
        return Settings.Global.getInt(
                context.getContentResolver(), NETWORK_SWITCH_NOTIFICATION_DAILY_LIMIT, def);
    }

    /**
     * Set maximum number of switching network notifications shown in 24 hours to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param limit The maximum number of switching network notifications shown in 24 hours.
     */
    public static void setNetworkSwitchNotificationDailyLimit(@NonNull Context context, int limit) {
        Settings.Global.putInt(
                context.getContentResolver(), NETWORK_SWITCH_NOTIFICATION_DAILY_LIMIT, limit);
    }

    /**
     * Get minimum time in milliseconds between each switching network notifications from
     * {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default time if no setting value.
     * @return The minimum time in milliseconds between notifications when switching networks.
     */
    public static int getNetworkSwitchNotificationRateLimit(@NonNull Context context, int def) {
        return Settings.Global.getInt(
                context.getContentResolver(), NETWORK_SWITCH_NOTIFICATION_RATE_LIMIT_MILLIS, def);
    }

    /**
     * Set minimum time in milliseconds between each switching network notifications to
     * {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param timeMs The minimum time in milliseconds between notifications when switching networks.
     */
    public static void setNetworkSwitchNotificationRateLimit(@NonNull Context context, int timeMs) {
        Settings.Global.putInt(context.getContentResolver(),
                NETWORK_SWITCH_NOTIFICATION_RATE_LIMIT_MILLIS, timeMs);
    }

    /**
     * Get URL used for HTTP captive portal detection upon a new connection from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @return The URL used for HTTP captive portal detection upon a new connection.
     */
    @Nullable
    public static String getCaptivePortalHttpUrl(@NonNull Context context) {
        return Settings.Global.getString(context.getContentResolver(), CAPTIVE_PORTAL_HTTP_URL);
    }

    /**
     * Set URL used for HTTP captive portal detection upon a new connection to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param url The URL used for HTTP captive portal detection upon a new connection.
     */
    public static void setCaptivePortalHttpUrl(@NonNull Context context, @Nullable String url) {
        Settings.Global.putString(context.getContentResolver(), CAPTIVE_PORTAL_HTTP_URL, url);
    }

    /**
     * Get mode when connecting a network that presents a captive portal from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default mode if no setting value.
     * @return The mode when connecting a network that presents a captive portal.
     */
    @CaptivePortalMode
    public static int getCaptivePortalMode(@NonNull Context context,
            @CaptivePortalMode int def) {
        return Settings.Global.getInt(context.getContentResolver(), CAPTIVE_PORTAL_MODE, def);
    }

    /**
     * Set mode when connecting a network that presents a captive portal to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param mode The mode when connecting a network that presents a captive portal.
     */
    public static void setCaptivePortalMode(@NonNull Context context, @CaptivePortalMode int mode) {
        Settings.Global.putInt(context.getContentResolver(), CAPTIVE_PORTAL_MODE, mode);
    }

    /**
     * Get host name for global http proxy from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @return The host name for global http proxy.
     */
    @Nullable
    public static String getGlobalHttpProxyHost(@NonNull Context context) {
        return Settings.Global.getString(context.getContentResolver(), GLOBAL_HTTP_PROXY_HOST);
    }

    /**
     * Set host name for global http proxy to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param host The host name for global http proxy.
     */
    public static void setGlobalHttpProxyHost(@NonNull Context context, @Nullable String host) {
        Settings.Global.putString(context.getContentResolver(), GLOBAL_HTTP_PROXY_HOST, host);
    }

    /**
     * Get host port for global http proxy from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default port if no setting value.
     * @return The host port for global http proxy.
     */
    public static int getGlobalHttpProxyPort(@NonNull Context context, int def) {
        return Settings.Global.getInt(context.getContentResolver(), GLOBAL_HTTP_PROXY_PORT, def);
    }

    /**
     * Set host port for global http proxy to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param port The host port for global http proxy.
     */
    public static void setGlobalHttpProxyPort(@NonNull Context context, int port) {
        Settings.Global.putInt(context.getContentResolver(), GLOBAL_HTTP_PROXY_PORT, port);
    }

    /**
     * Get exclusion list for global proxy from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @return The exclusion list for global proxy.
     */
    @Nullable
    public static String getGlobalHttpProxyExclusionList(@NonNull Context context) {
        return Settings.Global.getString(
                context.getContentResolver(), GLOBAL_HTTP_PROXY_EXCLUSION_LIST);
    }

    /**
     * Set exclusion list for global proxy to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param list The exclusion list for global proxy.
     */
    public static void setGlobalHttpProxyExclusionList(@NonNull Context context,
            @Nullable String list) {
        Settings.Global.putString(
                context.getContentResolver(), GLOBAL_HTTP_PROXY_EXCLUSION_LIST, list);
    }

    /**
     * Get location PAC File for the proxy from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @return The location PAC File for the proxy.
     */
    @Nullable
    public static String getGlobalHttpProxyPac(@NonNull Context context) {
        return Settings.Global.getString(context.getContentResolver(), GLOBAL_HTTP_PROXY_PAC);
    }

    /**
     * Set location PAC File for the proxy to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param pacFile The location PAC File for the proxy.
     */
    public static void setGlobalHttpProxyPac(@NonNull Context context, @Nullable String pacFile) {
        Settings.Global.putString(context.getContentResolver(), GLOBAL_HTTP_PROXY_PAC, pacFile);
    }

    /**
     * Get specific private dns provider name from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @return The specific private dns provider name.
     */
    @Nullable
    public static String getPrivateDnsSpecifier(@NonNull Context context) {
        return Settings.Global.getString(context.getContentResolver(), PRIVATE_DNS_SPECIFIER);
    }

    /**
     * Set specific private dns provider name to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param specifier The specific private dns provider name.
     */
    public static void setPrivateDnsSpecifier(@NonNull Context context,
            @Nullable String specifier) {
        Settings.Global.putString(context.getContentResolver(), PRIVATE_DNS_SPECIFIER, specifier);
    }

    /**
     * Get default private dns mode from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @return The default private dns mode.
     */
    @Nullable
    public static String getPrivateDnsDefaultMode(@NonNull Context context) {
        return Settings.Global.getString(context.getContentResolver(), PRIVATE_DNS_DEFAULT_MODE);
    }

    /**
     * Set default private dns mode to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param mode The default private dns mode.
     */
    public static void setPrivateDnsDefaultMode(@NonNull Context context, @Nullable String mode) {
        Settings.Global.putString(context.getContentResolver(), PRIVATE_DNS_DEFAULT_MODE, mode);
    }

    /**
     * Get time to hold on to a PendingIntent based request from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default port if no setting value.
     * @return The time in milliseconds to hold on to a PendingIntent based request.
     */
    public static int getConnectivityReleasePendingIntentDelay(@NonNull Context context, int def) {
        return Settings.Secure.getInt(
                context.getContentResolver(), CONNECTIVITY_RELEASE_PENDING_INTENT_DELAY_MS, def);
    }

    /**
     * Set delay to hold on to a PendingIntent based request to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param delay The time in milliseconds to hold on to a PendingIntent based request.
     */
    public static void setConnectivityReleasePendingIntentDelay(@NonNull Context context,
            int delay) {
        Settings.Secure.putInt(
                context.getContentResolver(), CONNECTIVITY_RELEASE_PENDING_INTENT_DELAY_MS, delay);
    }

    /**
     * Get setting that the mobile data connection should remain active even when higher
     * priority networks are active from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default port if no setting value.
     * @return Whether the mobile data connection should remain active even when higher
     *         priority networks are active.
     */
    public static int getMobileDataAlwaysOn(@NonNull Context context, int def) {
        return Settings.Global.getInt(context.getContentResolver(), MOBILE_DATA_ALWAYS_ON, def);
    }

    /**
     * Set setting that the mobile data connection should remain active even when higher
     * priority networks are active to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param enable Whether the mobile data connection should remain active even when higher
     *               priority networks are active
     */
    public static void setMobileDataAlwaysOn(@NonNull Context context, int enable) {
        Settings.Global.putInt(context.getContentResolver(), MOBILE_DATA_ALWAYS_ON, enable);
    }

    /**
     * Get setting that the wifi data connection should remain active even when higher
     * priority networks are active from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @param def The default port if no setting value.
     * @return Whether the wifi data connection should remain active even when higher
     *         priority networks are active.
     */
    public static int getWifiAlwaysRequested(@NonNull Context context, int def) {
        return Settings.Global.getInt(context.getContentResolver(), WIFI_ALWAYS_REQUESTED, def);
    }

    /**
     * Set setting that the wifi data connection should remain active even when higher
     * priority networks are active to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param enable Whether the wifi data connection should remain active even when higher
     *               priority networks are active
     */
    public static void setWifiAlwaysRequested(@NonNull Context context, int enable) {
        Settings.Global.putInt(context.getContentResolver(), WIFI_ALWAYS_REQUESTED, enable);
    }

    /**
     * Get avoid bad wifi setting from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @return The setting whether to automatically switch away from wifi networks that lose
     *         internet access.
     */
    @Nullable
    public static String getNetworkAvoidBadWifi(@NonNull Context context) {
        return Settings.Global.getString(context.getContentResolver(), NETWORK_AVOID_BAD_WIFI);
    }

    /**
     * Set avoid bad wifi setting to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param value Whether to automatically switch away from wifi networks that lose internet
     *              access.
     */
    public static void setNetworkAvoidBadWifi(@NonNull Context context, @Nullable String value) {
        Settings.Global.putString(context.getContentResolver(), NETWORK_AVOID_BAD_WIFI, value);
    }

    /**
     * Get network metered multipath preference from {@link Settings}.
     *
     * @param context The {@link Context} to query the setting.
     * @return The network metered multipath preference.
     */
    @Nullable
    public static String getNetworkMeteredMultipathPreference(@NonNull Context context) {
        return Settings.Global.getString(
                context.getContentResolver(), NETWORK_METERED_MULTIPATH_PREFERENCE);
    }

    /**
     * Set network metered multipath preference to {@link Settings}.
     *
     * @param context The {@link Context} to set the setting.
     * @param preference The network metered multipath preference.
     */
    public static void setNetworkMeteredMultipathPreference(@NonNull Context context,
            @Nullable String preference) {
        Settings.Global.putString(
                context.getContentResolver(), NETWORK_METERED_MULTIPATH_PREFERENCE, preference);
    }
}
