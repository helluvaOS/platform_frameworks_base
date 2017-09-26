/*
 * Copyright (C) 2017 The Android Open Source Project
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

package android.content.pm.permission;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.pm.IOnPermissionsChangeListener;
import android.content.pm.PackageParser;
import android.content.pm.ParceledListSlice;
import android.content.pm.PermissionInfo;
import android.content.pm.PackageManagerInternal.PackagesProvider;
import android.content.pm.PackageManagerInternal.SyncAdapterPackagesProvider;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Permission manager local system service interface.
 *
 * @hide Only for use within the system server.
 */
public abstract class PermissionManagerInternal {
    public static final int PERMISSION_OTHER = 0;
    public static final int PERMISSION_RUNTIME = 1;
    public static final int PERMISSION_INSTALL = 2;
    @IntDef(value = {
            PERMISSION_OTHER,
            PERMISSION_RUNTIME,
            PERMISSION_INSTALL,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface PermissionType {}

    public abstract void updateAllPermissions(String volumeUuid, boolean sdkUpdated);
    public abstract void updatePermissions(String packageName, PackageParser.Package pkg, boolean replaceGrant);
    public abstract void grantRuntimePermission(String packageName, String name, int userId, boolean overridePolicy);
    public abstract void grantRequestedRuntimePermissions(PackageParser.Package pkg, int[] userIds, String[] grantedPermissions);
    public abstract void revokeRuntimePermission(String packageName, String name, int userId, boolean overridePolicy);
    public abstract boolean addPermission(PermissionInfo info, boolean async);
    public abstract void removePermission(String permissionName);
    public abstract void resetRuntimePermissions();
    public abstract int getPermissionFlags(@NonNull String permName, @NonNull PackageParser.Package pkg, int userId);
    public abstract @PermissionType int updatePermissionFlags(@NonNull String permName, @NonNull PackageParser.Package pkg, int flagMask, int flagValues, int callingUid, int userId);
    public abstract boolean updatePermissionFlagsForAllPermissions(@NonNull PackageParser.Package pkg, int flagMask, int flagValues, boolean isSystem, int userId);
    public abstract boolean shouldShowRequestPermissionRationale(String permissionName, String packageName, int userId);
    public abstract void addOnPermissionsChangeListener(IOnPermissionsChangeListener listener);
    public abstract void removeOnPermissionsChangeListener(IOnPermissionsChangeListener listener);
    public abstract boolean isPermissionsReviewRequired(@NonNull PackageParser.Package pkg, int userId);
    public abstract void resetUserChangesToRuntimePermissionsAndFlags(@NonNull PackageParser.Package pkg, int userId);
    public abstract int checkPermission(PackageParser.Package pkg, String permName, int userId);
    public abstract int checkPermission(Object settings, String permName, int uid, int userId);
    public abstract void onNewUserCreated(int userId);
    public abstract void grantDefaultPermissionsToDefaultBrowser(String packageName, int userId);
    public abstract void setLocationPackagesProvider(PackagesProvider provider);
    public abstract void setVoiceInteractionPackagesProvider(PackagesProvider provider);
    public abstract void setSmsAppPackagesProvider(PackagesProvider provider);
    public abstract void setDialerAppPackagesProvider(PackagesProvider provider);
    public abstract void setSimCallManagerPackagesProvider(PackagesProvider provider);
    public abstract void setSyncAdapterPackagesProvider(SyncAdapterPackagesProvider provider);
    public abstract void grantDefaultPermissionsToDefaultSmsApp(String packageName, int userId);
    public abstract void grantDefaultPermissionsToDefaultDialerApp(String packageName, int userId);
    public abstract void grantDefaultPermissionsToDefaultSimCallManager(String packageName, int userId);
    public abstract void grantDefaultPermissionsToEnabledCarrierApps(String[] packageNames, int userId);
    public abstract void grantDefaultPermissionsToEnabledImsServices(String[] packageNames, int userId);
    public abstract PermissionInfo getPermissionInfo(String name, int flags);
    public abstract ParceledListSlice<PermissionInfo> queryPermissionsByGroup(String group, int flags);
    public abstract void grantRuntimePermissionsToNewChild(PackageParser.Package pkg);
    public abstract void updatePermissionGroups(PackageParser.Package pkg);
    public abstract void updatePermissionInfo(PackageParser.Package pkg);
    public abstract void cleanPermissionInfo(PackageParser.Package pkg);
    public abstract byte[] getPermissionGrantBackup(int userId);
    public abstract void restorePermissionGrants(byte[] backup, int userId);
    public abstract void grantDefaultPermissions(int[] allUsers);

}
