package de.wlanbomber;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/** Berechtigungen fuer Nearby und Wi-Fi Direct; im gemeinsamen WLAN geht es auch ohne. */
final class Permissions {
    private Permissions() {}

    /** Google verlangt den Standort fuer die Suche auch ab Android 13. */
    static String[] missing(Context c) {
        List<String> wanted = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            wanted.add(Manifest.permission.BLUETOOTH_SCAN);
            wanted.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            wanted.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        wanted.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        wanted.add(Manifest.permission.ACCESS_FINE_LOCATION);
        wanted.removeIf(p -> c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED);
        return wanted.toArray(new String[0]);
    }
}
