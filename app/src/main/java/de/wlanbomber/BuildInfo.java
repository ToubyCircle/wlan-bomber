package de.wlanbomber;

import android.content.Context;
import android.content.pm.PackageManager;

final class BuildInfo {
    private BuildInfo() {}

    static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            return "?";
        }
    }

    /** Fortlaufende Nummer des Builds. */
    @SuppressWarnings("deprecation")
    static int code(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException ignored) {
            return 0;
        }
    }
}
