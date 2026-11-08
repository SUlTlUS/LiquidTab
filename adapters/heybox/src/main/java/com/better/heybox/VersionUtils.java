package com.better.heybox;

import android.content.Context;
import android.content.pm.PackageInfo;

/** 从已安装 APK 的 Manifest 读取工作流注入的 versionName。 */
public final class VersionUtils {

    private static final String MODULE_PACKAGE = com.better.heybox.compat.LegacyModule.MODULE_PACKAGE;

    private VersionUtils() {
    }

    public static String getVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(MODULE_PACKAGE, 0);
            if (info.versionName != null && !info.versionName.isEmpty()) {
                return info.versionName;
            }
        } catch (Throwable ignored) {
        }
        return io.github.offlineglass.BuildConfig.VERSION_NAME;
    }

    public static long getHeyboxVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(MainModule.TARGET_PKG, 0);
            return android.os.Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
        } catch (Throwable ignored) {
            return -1L;
        }
    }
    
}
