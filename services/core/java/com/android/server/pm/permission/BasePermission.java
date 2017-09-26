/*
 * Copyright (C) 2006 The Android Open Source Project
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

package com.android.server.pm.permission;

import static android.Manifest.permission.READ_EXTERNAL_STORAGE;
import static com.android.server.pm.PackageManagerServiceConstants.DEBUG_UPGRADE;

import android.content.pm.PackageParser;
import android.content.pm.PermissionInfo;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;

import com.android.server.pm.PackageManagerService.DumpState;
import com.android.server.pm.PackageManagerService;
import com.android.server.pm.PackageSettingBase;
import com.android.server.pm.Settings;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlSerializer;

import java.io.PrintWriter;
import java.util.Arrays;


public final class BasePermission {
    private static final String TAG = "PackageManager";

    public static final int TYPE_NORMAL = 0;
    public static final int TYPE_BUILTIN = 1;
    public static final int TYPE_DYNAMIC = 2;
//    @IntDef(value = {
//            TYPE_NORMAL,
//            TYPE_BUILTIN,
//            TYPE_DYNAMIC,
//    })
//    @Retention(RetentionPolicy.SOURCE)

    final String name;

    String sourcePackage;

    PackageSettingBase packageSetting;

    final int type;

    int protectionLevel;

    PackageParser.Permission perm;

    PermissionInfo pendingInfo;

    /** UID that owns the definition of this permission */
    int uid;

    /** Additional GIDs given to apps granted this permission */
    private int[] gids;

    /**
     * Flag indicating that {@link #gids} should be adjusted based on the
     * {@link UserHandle} the granted app is running as.
     */
    private boolean perUser;

    public BasePermission(String _name, String _sourcePackage, int _type) {
        name = _name;
        sourcePackage = _sourcePackage;
        type = _type;
        // Default to most conservative protection level.
        protectionLevel = PermissionInfo.PROTECTION_SIGNATURE;
    }

    @Override
    public String toString() {
        return "BasePermission{" + Integer.toHexString(System.identityHashCode(this)) + " " + name
                + "}";
    }

    public boolean isDynamic() {
        return type == BasePermission.TYPE_DYNAMIC;
    }

    public boolean isNormal() {
        return (protectionLevel & PermissionInfo.PROTECTION_MASK_BASE)
                == PermissionInfo.PROTECTION_NORMAL;
    }

    public boolean isRuntime() {
        return (protectionLevel & PermissionInfo.PROTECTION_MASK_BASE)
                == PermissionInfo.PROTECTION_DANGEROUS;
    }

    public boolean isDevelopment() {
        return (protectionLevel & PermissionInfo.PROTECTION_MASK_BASE)
                == PermissionInfo.PROTECTION_SIGNATURE
                && (protectionLevel & PermissionInfo.PROTECTION_FLAG_DEVELOPMENT) != 0;
    }

    public boolean isInstant() {
        return (protectionLevel & PermissionInfo.PROTECTION_FLAG_EPHEMERAL) != 0;
    }

    public boolean isRuntimeOnly() {
        return (protectionLevel & PermissionInfo.PROTECTION_FLAG_RUNTIME_ONLY) != 0;
    }

    public void setGids(int[] gids, boolean perUser) {
        this.gids = gids;
        this.perUser = perUser;
    }

    public int[] computeGids(int userId) {
        if (perUser) {
            final int[] userGids = new int[gids.length];
            for (int i = 0; i < gids.length; i++) {
                userGids[i] = UserHandle.getUid(userId, gids[i]);
            }
            return userGids;
        } else {
            return gids;
        }
    }

    public void transferPermissionLPw(String origPackageName, String newPackageName) {
        if (!origPackageName.equals(sourcePackage)) {
            return;
        }
        if (DEBUG_UPGRADE) Log.v(TAG,
                "Moving permission " + name
                + " from pkg " + sourcePackage
                + " to " + newPackageName);
        sourcePackage = newPackageName;
        packageSetting = null;
        perm = null;
        if (pendingInfo != null) {
            pendingInfo.packageName = newPackageName;
        }
        uid = 0;
        setGids(null, false);
    }

    public void writePermissionLPr(XmlSerializer serializer) throws java.io.IOException {
        if (sourcePackage == null) {
            return;
        }
        serializer.startTag(null, Settings.TAG_ITEM);
        serializer.attribute(null, Settings.ATTR_NAME, name);
        serializer.attribute(null, "package", sourcePackage);
        if (isNormal()) {
            serializer.attribute(null, "protection", Integer.toString(protectionLevel));
        }
        if (isDynamic()) {
            final PermissionInfo pi = perm != null ? perm.info : pendingInfo;
            if (pi != null) {
                serializer.attribute(null, "type", "dynamic");
                if (pi.icon != 0) {
                    serializer.attribute(null, "icon", Integer.toString(pi.icon));
                }
                if (pi.nonLocalizedLabel != null) {
                    serializer.attribute(null, "label", pi.nonLocalizedLabel.toString());
                }
            }
        }
        serializer.endTag(null, Settings.TAG_ITEM);
    }

    public static boolean readPermissionLPw(
            ArrayMap<String, BasePermission> out, XmlPullParser parser) {
        final String tagName = parser.getName();
        if (!tagName.equals(Settings.TAG_ITEM)) {
            return false;
        }
        final String name = parser.getAttributeValue(null, Settings.ATTR_NAME);
        final String sourcePackage = parser.getAttributeValue(null, "package");
        final String ptype = parser.getAttributeValue(null, "type");
        if (name != null && sourcePackage != null) {
            final boolean dynamic = "dynamic".equals(ptype);
            BasePermission bp = out.get(name);
            // If the permission is builtin, do not clobber it.
            if (bp == null || bp.type != BasePermission.TYPE_BUILTIN) {
                bp = new BasePermission(name.intern(), sourcePackage,
                        dynamic ? BasePermission.TYPE_DYNAMIC : BasePermission.TYPE_NORMAL);
            }
            bp.protectionLevel = readInt(parser, null, "protection",
                    PermissionInfo.PROTECTION_NORMAL);
            bp.protectionLevel = PermissionInfo.fixProtectionLevel(bp.protectionLevel);
            if (dynamic) {
                PermissionInfo pi = new PermissionInfo();
                pi.packageName = sourcePackage.intern();
                pi.name = name.intern();
                pi.icon = readInt(parser, null, "icon", 0);
                pi.nonLocalizedLabel = parser.getAttributeValue(null, "label");
                pi.protectionLevel = bp.protectionLevel;
                bp.pendingInfo = pi;
            }
            out.put(bp.name, bp);
        } else {
            PackageManagerService.reportSettingsProblem(Log.WARN,
                    "Error in package manager settings: permissions has" + " no name at "
                            + parser.getPositionDescription());
        }
        return true;
    }

    private static int readInt(XmlPullParser parser, String ns, String name, int defValue) {
        String v = parser.getAttributeValue(ns, name);
        try {
            if (v == null) {
                return defValue;
            }
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            PackageManagerService.reportSettingsProblem(Log.WARN,
                    "Error in package manager settings: attribute " + name
                            + " has bad integer value " + v + " at "
                            + parser.getPositionDescription());
        }
        return defValue;
    }

    public boolean dumpPermissionLPr(PrintWriter pw, String packageName,
            ArraySet<String> permissionNames, Boolean readExternalStorageEnforced,
            DumpState dumpState) {
        if (packageName != null && !packageName.equals(sourcePackage)) {
            return false;
        }
        if (permissionNames != null && !permissionNames.contains(name)) {
            return false;
        }
        pw.print("  Permission ["); pw.print(name); pw.print("] (");
                pw.print(Integer.toHexString(System.identityHashCode(this)));
                pw.println("):");
        pw.print("    sourcePackage="); pw.println(sourcePackage);
        pw.print("    uid="); pw.print(uid);
                pw.print(" gids="); pw.print(Arrays.toString(
                        computeGids(UserHandle.USER_SYSTEM)));
                pw.print(" type="); pw.print(type);
                pw.print(" prot=");
                pw.println(PermissionInfo.protectionToString(protectionLevel));
        if (perm != null) {
            pw.print("    perm="); pw.println(perm);
            if ((perm.info.flags & PermissionInfo.FLAG_INSTALLED) == 0
                    || (perm.info.flags & PermissionInfo.FLAG_REMOVED) != 0) {
                pw.print("    flags=0x"); pw.println(Integer.toHexString(perm.info.flags));
            }
        }
        if (packageSetting != null) {
            pw.print("    packageSetting="); pw.println(packageSetting);
        }
        if (READ_EXTERNAL_STORAGE.equals(name)) {
            pw.print("    enforced=");
            pw.println(readExternalStorageEnforced);
        }
        return true;
    }
}
