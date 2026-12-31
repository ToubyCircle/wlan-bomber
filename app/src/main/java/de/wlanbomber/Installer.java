package de.wlanbomber;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.util.Arrays;

/** Liest die eigene App zum Weitergeben und installiert eine empfangene; Android fragt dabei immer nach. */
final class Installer {
    /** Immer die neueste Ausgabe. Fuer Handys mit Internet, falls die Uebertragung vom anderen Geraet nicht klappt. */
    private static final String LATEST = "https://github.com/ToubyCircle/wlan-bomber/releases/latest/download/wlan-games.apk";
    /** Warum die letzte Installation nicht ging; steht im Menue, bis man es noch einmal versucht. */
    static volatile String problem = "";

    private Installer() {}

    /** Laedt die neueste Ausgabe aus dem Internet. Ob sie echt ist, prueft install. */
    static byte[] download() throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(LATEST).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(15_000);
        try (InputStream in = c.getInputStream()) {
            if (c.getResponseCode() != 200) throw new IOException("Antwort " + c.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] part = new byte[16_384];
            for (int n; (n = in.read(part)) > 0; ) {
                out.write(part, 0, n);
                if (out.size() > Updates.LIMIT) throw new IOException("zu gross");
            }
            return out.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    static byte[] ownApk(Context c) throws IOException {
        return Files.readAllBytes(new File(c.getApplicationInfo().sourceDir).toPath());
    }

    /** Lohnt es sich, diese Datei zu installieren? */
    static boolean newer(Context c, byte[] apk) throws IOException {
        File file = new File(c.getCacheDir(), "internet.apk");
        try {
            Files.write(file.toPath(), apk);
            return genuine(c, file);
        } finally {
            if (!file.delete()) Log.i("wlanbomber", "Datei blieb liegen");
        }
    }

    /** Liefert null oder den Grund, warum es nicht geht. Nicht im UI-Thread aufrufen. */
    static String install(Context c, byte[] apk) {
        File file = new File(c.getCacheDir(), "update.apk");
        try {
            try (OutputStream out = new FileOutputStream(file)) {
                out.write(apk);
            }
            if (!genuine(c, file)) return "Das ist keine echte neuere Version dieser App. Sie wurde nicht installiert.";
            PackageInstaller installer = c.getPackageManager().getPackageInstaller();
            for (PackageInstaller.SessionInfo old : installer.getMySessions()) installer.abandonSession(old.getSessionId()); // nie beantwortete Rueckfragen, Android erlaubt nur 50
            PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            p.setAppPackageName(c.getPackageName());
            p.setSize(apk.length);
            int id = installer.createSession(p);
            try (PackageInstaller.Session s = installer.openSession(id)) {
                try (OutputStream out = s.openWrite("app", 0, apk.length)) {
                    out.write(apk);
                    s.fsync(out);
                }
                Intent result = new Intent(c, Result.class);
                s.commit(PendingIntent.getBroadcast(c, id, result, PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0)).getIntentSender());
            }
            return null;
        } catch (IOException | RuntimeException e) {
            Log.w("wlanbomber", "Update", e);
            return "Installieren ging nicht: " + e.getMessage();
        } finally {
            if (!file.delete()) Log.i("wlanbomber", "Update-Datei blieb liegen");
        }
    }

    /**
     * Nur dieselbe App mit demselben Schluessel und hoeherer Nummer. Sonst koennte jemand im selben WLAN
     * eine beliebige andere App als Update anbieten.
     */
    @SuppressWarnings("deprecation") // die neueren Abfragen liefern fuer Dateien nicht auf jedem Android etwas
    @SuppressLint("PackageManagerGetSignatures")
    private static boolean genuine(Context c, File file) throws IOException {
        PackageManager pm = c.getPackageManager();
        try {
            PackageInfo mine = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES);
            PackageInfo theirs = pm.getPackageArchiveInfo(file.getPath(), PackageManager.GET_SIGNATURES);
            Signature[] a = mine.signatures, b = theirs == null ? null : theirs.signatures;
            if (theirs == null || !theirs.packageName.equals(mine.packageName) || theirs.versionCode <= mine.versionCode) return false;
            // Manche Handys nennen fuer Dateien keine Unterschrift. Dann prueft Android beim Installieren: Ein fremder Schluessel wird dort abgelehnt
            return b == null || b.length == 0 || Arrays.equals(a, b);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException(e);
        }
    }

    /** Rueckmeldung von Android: Rueckfrage anzeigen oder Fehler melden. Nicht von aussen erreichbar. */
    public static final class Result extends BroadcastReceiver {
        @SuppressWarnings("deprecation")
        @SuppressLint("UnsafeIntentLaunch") // kommt vom System, der Empfaenger ist nicht exportiert
        @Override public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                problem = "Die Installation wurde abgebrochen. Tippt noch einmal auf „Update holen“ und bestätigt die Frage von Android.";
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                String why = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Log.w("wlanbomber", "Update " + status + " " + why);
                problem = (status == PackageInstaller.STATUS_FAILURE_BLOCKED ? "Dieses Handy verbietet die Installation. Bei Samsung hilft es, in den Einstellungen „Automatische Sperre“ auszuschalten."
                        : status == PackageInstaller.STATUS_FAILURE_STORAGE ? "Für das Update ist zu wenig Speicher frei."
                        : status == PackageInstaller.STATUS_FAILURE_CONFLICT ? "Das Update passt nicht zur installierten App. Deinstalliert sie und installiert die neue APK von Hand."
                        : "Update ging nicht.") + (why == null ? "" : " (" + why + ")");
                Toast.makeText(c, problem, Toast.LENGTH_LONG).show();
            }
        }
    }
}
