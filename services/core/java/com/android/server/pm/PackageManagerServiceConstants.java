package com.android.server.pm;

import android.os.Build;

public final class PackageManagerServiceConstants {
    public static final boolean DEBUG_SETTINGS = false;
    public static final boolean DEBUG_PREFERRED = false;
    public static final boolean DEBUG_UPGRADE = false;
    public static final boolean DEBUG_DOMAIN_VERIFICATION = false;
    public static final boolean DEBUG_BACKUP = false;
    public static final boolean DEBUG_INSTALL = false;
    public static final boolean DEBUG_REMOVE = false;
    public static final boolean DEBUG_BROADCASTS = false;
    public static final boolean DEBUG_SHOW_INFO = false;
    public static final boolean DEBUG_PACKAGE_INFO = false;
    public static final boolean DEBUG_INTENT_MATCHING = false;
    public static final boolean DEBUG_PACKAGE_SCANNING = false;
    public static final boolean DEBUG_VERIFY = false;
    public static final boolean DEBUG_FILTERS = false;
    public static final boolean DEBUG_SHARED_LIBRARIES = false;

    // Debug output for dexopting. This is shared between PackageManagerService, OtaDexoptService
    // and PackageDexOptimizer. All these classes have their own flag to allow switching a single
    // user, but by default initialize to this.
    public static final boolean DEBUG_DEXOPT = false;

    public static final boolean DEBUG_ABI_SELECTION = false;
    public static final boolean DEBUG_EPHEMERAL = Build.IS_DEBUGGABLE;
    public static final boolean DEBUG_TRIAGED_MISSING = false;
    public static final boolean DEBUG_APP_DATA = false;

}
