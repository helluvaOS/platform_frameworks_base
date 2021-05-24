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

package com.android.server.pm.dex;

import static com.android.server.pm.InstructionSets.getAppDexInstructionSets;

import android.annotation.NonNull;
import android.content.pm.ApplicationInfo;

import com.android.server.pm.PackageDexOptimizer;
import com.android.server.pm.PackageSetting;
import com.android.server.pm.parsing.pkg.AndroidPackage;
import com.android.server.pm.parsing.pkg.AndroidPackageUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Utility class to interface between PM and ART tooling (e.g. DexManager).
 */
public final class ArtUtils {
    private ArtUtils() {
    }

    /**
     * Create the ART-representation of package info.
     */
    public static ArtPackageInfo createArtPackageInfo(
            AndroidPackage pkg, PackageSetting pkgSetting) {
        int flags = (pkg.isDebuggable() ? ArtPackageInfo.ART_INFO_DEBUGGABLE : 0)
                | (pkg.isVmSafeMode() ? ArtPackageInfo.ART_INFO_SAFE_MODE : 0)
                | (pkg.isUseEmbeddedDex() ? ArtPackageInfo.ART_INFO_USE_EMBEDDED_DEX : 0)
                | (pkg.isPrivileged() ? ArtPackageInfo.ART_INFO_PRIVILEGED : 0);

        return new ArtPackageInfo(
                pkg.getPackageName(),
                Arrays.asList(getAppDexInstructionSets(
                        AndroidPackageUtils.getPrimaryCpuAbi(pkg, pkgSetting),
                        AndroidPackageUtils.getSecondaryCpuAbi(pkg, pkgSetting))),
                AndroidPackageUtils.getAllCodePaths(pkg),
                getOatDir(pkg, pkgSetting),
                flags);
    }

    /**
     * * Create the ART-representation of package info.
     *
     * TODO: this is only used in a path where we dexopt secondary dex files.
     * We should improve the PM API to return an ArtPackageInfo directly and
     * remote this method as it creates a lot of duplications.
     */
    public static ArtPackageInfo createArtPackageInfo(ApplicationInfo info) {
        int flags =
                (((info.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0)
                        ? ArtPackageInfo.ART_INFO_DEBUGGABLE : 0)
                | (((info.flags & ApplicationInfo.FLAG_VM_SAFE_MODE) != 0)
                        ? ArtPackageInfo.ART_INFO_SAFE_MODE : 0)
                | (info.isEmbeddedDexUsed() ? ArtPackageInfo.ART_INFO_USE_EMBEDDED_DEX : 0)
                | (info.isPrivilegedApp() ? ArtPackageInfo.ART_INFO_PRIVILEGED : 0);

        return new ArtPackageInfo(
                info.packageName,
                Arrays.asList(getAppDexInstructionSets(info.primaryCpuAbi, info.secondaryCpuAbi)),
                getAllCodePaths(info),
                getOatDir(info),
                flags);
    }

    private static List<String> getAllCodePaths(ApplicationInfo info) {
        ArrayList<String> paths = new ArrayList<>();
        paths.add(info.getBaseCodePath());

        String[] splitCodePaths = info.getSplitCodePaths();
        if (splitCodePaths != null) {
            Collections.addAll(paths, splitCodePaths);
        }
        return paths;
    }

    private static String getOatDir(AndroidPackage pkg, @NonNull PackageSetting pkgSetting) {
        if (!AndroidPackageUtils.canHaveOatDir(pkg,
                pkgSetting.getPkgState().isUpdatedSystemApp())) {
            return null;
        }
        File codePath = new File(pkg.getCodePath());
        if (codePath.isDirectory()) {
            return PackageDexOptimizer.getOatDir(codePath).getAbsolutePath();
        }
        return null;
    }

    private static String getOatDir(ApplicationInfo info) {
        // The following app types CANNOT have oat directory
        // - non-updated system apps,
        // - incrementally installed apps.
        if (info.isSystemApp() && !info.isUpdatedSystemApp()) {
            return null;
        }
        if (info.isInstantApp()) {
            return null;
        }
        File codePath = new File(info.getCodePath());
        if (codePath.isDirectory()) {
            return PackageDexOptimizer.getOatDir(codePath).getAbsolutePath();
        }
        return null;
    }

}
