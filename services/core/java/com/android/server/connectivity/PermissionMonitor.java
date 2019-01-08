/*
 * Copyright (C) 2014 The Android Open Source Project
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

package com.android.server.connectivity;

import static android.Manifest.permission.CHANGE_NETWORK_STATE;
import static android.Manifest.permission.CONNECTIVITY_INTERNAL;
import static android.Manifest.permission.CONNECTIVITY_USE_RESTRICTED_NETWORKS;
import static android.Manifest.permission.NETWORK_STACK;
import static android.content.pm.PackageManager.GET_PERMISSIONS;
import static android.content.pm.PackageManager.MATCH_ANY_USER;
import static android.os.Process.INVALID_UID;
import static android.os.Process.SYSTEM_UID;

import android.annotation.NonNull;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.pm.UserInfo;
import android.net.INetd;
import android.net.UidRange;
import android.net.util.NetdService;
import android.os.Build;
import android.os.INetworkManagementService;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

/**
 * A utility class to inform Netd of UID permisisons.
 * Does a mass update at boot and then monitors for app install/remove.
 *
 * @hide
 */
public class PermissionMonitor {
    private static final String TAG = "PermissionMonitor";
    private static final boolean DBG = true;
    protected static final Boolean SYSTEM = Boolean.TRUE;
    protected static final Boolean NETWORK = Boolean.FALSE;
    private static final int VERSION_Q = Build.VERSION_CODES.Q;

    private final Context mContext;
    private final PackageManager mPackageManager;
    private final UserManager mUserManager;
    private final INetworkManagementService mNetd;

    // Values are User IDs.
    private final Set<Integer> mUsers = new HashSet<>();

    // Keys are App IDs. Values are true for SYSTEM permission and false for NETWORK permission.
    private final Map<Integer, Boolean> mApps = new HashMap<>();

    // Keys are active non-bypassable and fully-routed VPN's netId, Values are uid ranges for
    // apps under the VPN
    private final Map<Integer, Set<UidRange>> mVpnUidRanges = new HashMap<>();

    // A set of appIds for apps across all users on the device.
    private final Set<Integer> mAllApps = new HashSet<>();

    public PermissionMonitor(Context context, INetworkManagementService netd) {
        mContext = context;
        mPackageManager = context.getPackageManager();
        mUserManager = UserManager.get(context);
        mNetd = netd;
    }

    // Intended to be called only once at startup, after the system is ready. Installs a broadcast
    // receiver to monitor ongoing UID changes, so this shouldn't/needn't be called again.
    public synchronized void startMonitoring() {
        log("Monitoring");

        List<PackageInfo> apps = mPackageManager.getInstalledPackages(
                GET_PERMISSIONS | MATCH_ANY_USER);
        if (apps == null) {
            loge("No apps");
            return;
        }

        for (PackageInfo app : apps) {
            log("app: " + app + " uid = " + app.applicationInfo.uid);
            int uid = app.applicationInfo != null ? app.applicationInfo.uid : INVALID_UID;
            if (uid < 0) {
                continue;
            }
            if (UserHandle.getUserId(uid) == UserHandle.USER_SYSTEM) {
                boolean isNetwork = hasNetworkPermission(app);
                boolean hasRestrictedPermission = hasRestrictedNetworkPermission(app);

                if (isNetwork || hasRestrictedPermission) {
                    Boolean permission = mApps.get(uid);
                    // If multiple packages share a UID (cf: android:sharedUserId) and ask for different
                    // permissions, don't downgrade (i.e., if it's already SYSTEM, leave it as is).
                    if (permission == null || permission == NETWORK) {
                        mApps.put(uid, hasRestrictedPermission);
                    }
                }
            }
            mAllApps.add(UserHandle.getAppId(uid));
        }

        List<UserInfo> users = mUserManager.getUsers(true);  // exclude dying users
        if (users != null) {
            for (UserInfo user : users) {
                mUsers.add(user.id);
            }
        }

        log("Users: " + mUsers.size() + ", Apps: " + mApps.size());
        dump();
        update(mUsers, mApps, true);
    }


    @VisibleForTesting
    static boolean isVendorApp(@NonNull ApplicationInfo appInfo) {
        return appInfo.isVendor() || appInfo.isOem() || appInfo.isProduct();
    }

    @VisibleForTesting
    protected int getDeviceFirstSdkInt() {
        return Build.VERSION.FIRST_SDK_INT;
    }

    @VisibleForTesting
    boolean hasPermission(PackageInfo app, String permission) {
        if (app.requestedPermissions != null) {
            for (String p : app.requestedPermissions) {
                if (permission.equals(p)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasNetworkPermission(PackageInfo app) {
        return hasPermission(app, CHANGE_NETWORK_STATE);
    }

    private boolean hasRestrictedNetworkPermission(PackageInfo app) {
        // TODO : remove this check in the future(b/31479477). All apps should just
        // request the appropriate permission for their use case since android Q.
        if (app.applicationInfo != null) {
            // Backward compatibility for b/114245686, on devices that launched before Q daemons
            // and apps running as the system UID are exempted from this check.
            if (app.applicationInfo.uid == SYSTEM_UID && getDeviceFirstSdkInt() < VERSION_Q) {
                return true;
            }

            if (app.applicationInfo.targetSdkVersion < VERSION_Q
                    && isVendorApp(app.applicationInfo)) {
                return true;
            }
        }
        return hasPermission(app, CONNECTIVITY_INTERNAL)
                || hasPermission(app, CONNECTIVITY_USE_RESTRICTED_NETWORKS);
    }

    private boolean hasUseBackgroundNetworksPermission(PackageInfo app) {
        // This function defines what it means to hold the permission to use
        // background networks.
        return hasPermission(app, CHANGE_NETWORK_STATE)
                || hasPermission(app, NETWORK_STACK)
                || hasRestrictedNetworkPermission(app);
    }

    public boolean hasUseBackgroundNetworksPermission(int uid) {
        final String[] names = mPackageManager.getPackagesForUid(uid);
        if (null == names || names.length == 0) return false;
        try {
            // Only using the first package name. There may be multiple names if multiple
            // apps share the same UID, but in that case they also share permissions so
            // querying with any of the names will return the same results.
            int userId = UserHandle.getUserId(uid);
            final PackageInfo app = mPackageManager.getPackageInfoAsUser(
                    names[0], GET_PERMISSIONS, userId);
            return hasUseBackgroundNetworksPermission(app);
        } catch (NameNotFoundException e) {
            // App not found.
            loge("NameNotFoundException " + names[0], e);
            return false;
        }
    }

    private int[] toIntArray(List<Integer> list) {
        int[] array = new int[list.size()];
        for (int i = 0; i < list.size(); i++) {
            array[i] = list.get(i);
        }
        return array;
    }

    private void update(Set<Integer> users, Map<Integer, Boolean> apps, boolean add) {
        List<Integer> network = new ArrayList<>();
        List<Integer> system = new ArrayList<>();
        for (Entry<Integer, Boolean> app : apps.entrySet()) {
            List<Integer> list = app.getValue() ? system : network;
            for (int user : users) {
                list.add(UserHandle.getUid(user, app.getKey()));
            }
        }
        try {
            if (add) {
                mNetd.setPermission("NETWORK", toIntArray(network));
                mNetd.setPermission("SYSTEM", toIntArray(system));
            } else {
                mNetd.clearPermission(toIntArray(network));
                mNetd.clearPermission(toIntArray(system));
            }
        } catch (RemoteException e) {
            loge("Exception when updating permissions: " + e);
        }
    }

    /**
     * Called when a user is added. See {link #ACTION_USER_ADDED}.
     *
     * @param user The integer userHandle of the added user. See {@link #EXTRA_USER_HANDLE}.
     *
     * @hide
     */
    public synchronized void onUserAdded(int user) {
        if (user < 0) {
            loge("Invalid user in onUserAdded: " + user);
            return;
        }
        log("onUserAdded: " + user);
        dump();
        mUsers.add(user);

        Set<Integer> users = new HashSet<>();
        users.add(user);
        update(users, mApps, true);
    }

    /**
     * Called when an user is removed. See {link #ACTION_USER_REMOVED}.
     *
     * @param user The integer userHandle of the removed user. See {@link #EXTRA_USER_HANDLE}.
     *
     * @hide
     */
    public synchronized void onUserRemoved(int user) {
        if (user < 0) {
            loge("Invalid user in onUserRemoved: " + user);
            return;
        }
        log("onUserRemoved: " + user);
        dump();

        mUsers.remove(user);

        Set<Integer> users = new HashSet<>();
        users.add(user);
        update(users, mApps, false);
    }

    @VisibleForTesting
    protected Boolean highestPermissionForUid(Boolean currentPermission, String name) {
        if (currentPermission == SYSTEM) {
            return currentPermission;
        }
        try {
            final PackageInfo app = mPackageManager.getPackageInfo(name, GET_PERMISSIONS);
            final boolean isNetwork = hasNetworkPermission(app);
            final boolean hasRestrictedPermission = hasRestrictedNetworkPermission(app);
            if (isNetwork || hasRestrictedPermission) {
                currentPermission = hasRestrictedPermission;
            }
        } catch (NameNotFoundException e) {
            // App not found.
            loge("NameNotFoundException " + name);
        }
        return currentPermission;
    }

    /**
     * Called when a package is added. See {link #ACTION_PACKAGE_ADDED}.
     *
     * @param packageName The name of the new package.
     * @param uid The uid of the new package.
     *
     * @hide
     */
    public synchronized void onPackageAdded(String packageName, int uid) {
        log("onPackageAdded: " + packageName + " uid: " + uid);
        dump();
        // If multiple packages share a UID (cf: android:sharedUserId) and ask for different
        // permissions, don't downgrade (i.e., if it's already SYSTEM, leave it as is).
        final Boolean permission = highestPermissionForUid(mApps.get(uid), packageName);
        if (permission != mApps.get(uid)) {
            mApps.put(uid, permission);

            Map<Integer, Boolean> apps = new HashMap<>();
            apps.put(uid, permission);
            update(mUsers, apps, true);
        }

        // If the newly-installed package falls within some VPN's uid range, update Netd with it.
        // This needs to happen after the mApps update above, since intersectUids()  depends on information
        //  in mApps.
        final Set<Integer> appIds = new HashSet<>(Collections.singletonList(UserHandle.getAppId(uid)));
        for (Map.Entry<Integer, Set<UidRange>> vpn : mVpnUidRanges.entrySet()) {
            Set<Integer> changedUids = intersectUids(vpn.getValue(), appIds);
            updateVpnUids(vpn.getKey(), changedUids, true);
        }
        mAllApps.add(UserHandle.getAppId(uid));
    }

    /**
     * Called when a package is removed. See {link #ACTION_PACKAGE_REMOVED}.
     *
     * @param uid containing the integer uid previously assigned to the package.
     *
     * @hide
     */
    public synchronized void onPackageRemoved(int uid) {
        log("onPackageRemoved: uid = " + uid);
        dump();
        // If the newly-removed package falls within some VPN's uid range, update Netd with it.
        // This needs to happen after the mApps update above, since intersectUids()  depends on information
        // in mApps.
        final Set<Integer> appIds = new HashSet<>(Collections.singletonList(UserHandle.getAppId(uid)));
        for (Map.Entry<Integer, Set<UidRange>> vpn : mVpnUidRanges.entrySet()) {
            Set<Integer> changedUids = intersectUids(vpn.getValue(), appIds);
            updateVpnUids(vpn.getKey(), changedUids, false);
        }
        mAllApps.remove(UserHandle.getAppId(uid));

        Map<Integer, Boolean> apps = new HashMap<>();
        Boolean permission = null;
        String[] packages = mPackageManager.getPackagesForUid(uid);
        if (packages != null && packages.length > 0) {
            for (String name : packages) {
                permission = highestPermissionForUid(permission, name);
                if (permission == SYSTEM) {
                    // An app with this UID still has the SYSTEM permission.
                    // Therefore, this UID must already have the SYSTEM permission.
                    // Nothing to do.
                    return;
                }
            }
        }
        if (permission == mApps.get(uid)) {
            // The permissions of this UID have not changed. Nothing to do.
            return;
        } else if (permission != null) {
            mApps.put(uid, permission);
            apps.put(uid, permission);
            update(mUsers, apps, true);
        } else {
            mApps.remove(uid);
            apps.put(uid, NETWORK);  // doesn't matter which permission we pick here
            update(mUsers, apps, false);
        }
    }

    /**
     * Called when a new interface or UID range is added to an active VPN network
     *
     */
    public synchronized void onVpnUidRangesAdded(int netId, Set<UidRange> ranges) {
        log("onVpnUidRangesAdded: netId = " + netId);
        StringBuilder sb = new StringBuilder();
        sb.append("vpn range: ");
        for (UidRange range : ranges) {
            sb.append(range.toString() + " ");
        }
        log(sb.toString());

        // Calculate all app uids under the new VPN range and update Netd about it.
        updateVpnUids(netId, intersectUids(ranges, mAllApps), true);
        if (mVpnUidRanges.containsKey(netId)) {
            mVpnUidRanges.get(netId).addAll(ranges);
        } else {
            mVpnUidRanges.put(netId, new HashSet<UidRange>(ranges));
        }
    }

    /**
     * Called when a interface or UID range is removed from an active VPN network
     */
    public synchronized void onVpnUidRangesRemoved(int netId, Set<UidRange> ranges) {
        // Calculate all app uids under the new VPN range and update Netd about it.
        updateVpnUids(netId, intersectUids(ranges, mAllApps), false);
        Set<UidRange> existingRanges = mVpnUidRanges.getOrDefault(netId, null);
        if (existingRanges != null) {
            existingRanges.removeAll(ranges);
            if (existingRanges.size() == 0) {
                mVpnUidRanges.remove(netId);
            }
        } else {
            loge("Remove unknown vpn range on net " + netId);
        }
    }

    /**
     * Compute the intersection of a set of UidRanges and appIds. Returns a set of uids
     * that satisfies:
     *   1. falls into one of the UidRange,
     *   2. matches one of the appIds,
     *   3. does not hold SYSTEM permission
     * This will be the list of uids that are under active VPN and cannot bypass it.
     */
    private Set<Integer> intersectUids(Set<UidRange> ranges, Set<Integer> appIds) {
        Set<Integer> result = new HashSet<>();
        for (UidRange range : ranges) {
            final int userId = range.getStartUser();
            for (int appId : appIds) {
                final int uid = UserHandle.getUid(userId, appId);
                if (range.contains(uid) && mApps.getOrDefault(appId, NETWORK) != SYSTEM) {
                    result.add(uid);
                }
            }
        }
        return result;
    }

    private void updateVpnUids(int netId, Set<Integer> ranges, boolean add) {
        if (ranges.size() == 0) {
            return;
        }
        try {
            StringBuilder sb = new StringBuilder();
            INetd netd = NetdService.getInstance();
            int[] uids = new int[ranges.size()];
            int i = 0;
            for (int uid : ranges) {
                // SANITY CHECK ONLY: STOPSHIP
                if (netd.networkCanProtect(uid)) {
                    loge("Privilleged uid " + uid + " should not be included in the filter list");
                }
                sb.append(uid);
                sb.append(", ");
                uids[i++] = uid;
            }

            if (add) {
                log("Add VPN Uid range: " + netId + " " + sb.toString());
                netd.firewallAddUidInterfaceRules(netId, uids);
            } else {
                log("Remove VPN Uid range: " + netId + " " + sb.toString());
                netd.firewallRemoveUidInterfaceRules(netId, uids);
            }
        } catch (RemoteException e) {
            loge("Exception when updating permissions: ", e);
        }
    }

    private void dump() {
        for (Map.Entry<Integer, Set<UidRange>> vpn : mVpnUidRanges.entrySet()) {
            StringBuilder sb = new StringBuilder();
            sb.append("VPN: " + vpn.getKey() + " - uids:");
            for (UidRange range : vpn.getValue()) {
                sb.append(range.toString() + " ");
            }
            log(sb.toString());
        }

        StringBuilder sb = new StringBuilder();
        sb.append("AllApps: ");
        for (Integer range : mAllApps) {
            sb.append(range.toString() + " ");
        }
        log(sb.toString());
    }

    private static void log(String s) {
        if (DBG) {
            Log.d(TAG, s);
        }
    }

    private static void loge(String s) {
        Log.e(TAG, s);
    }

    private static void loge(String s, Throwable e) {
        Log.e(TAG, s, e);
    }
}
