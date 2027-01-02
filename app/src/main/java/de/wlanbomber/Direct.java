package de.wlanbomber;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.inspector.WindowInspector;

import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Wi-Fi Direct ohne Zutun des Nutzers. Ein Handy kann dabei nur Gastgeber oder Gast sein, nicht beides.
 * Deshalb wechselt jedes ab: erst einer vorhandenen Gruppe beitreten, sonst selbst eine oeffnen.
 * Bleibt sie leer, schliesst es sie nach zufaelliger Zeit und sucht erneut, bis sich zwei treffen.
 *
 * Belegt eine andere App den Funk, etwa Quick Share von Samsung, fragt das System bei jedem Versuch nach. Deshalb wird es nur
 * versucht, wenn jemand in der Naehe ist, und nach einem Nein erst wieder, wenn der Nutzer es im Menue verlangt.
 */
@TargetApi(29)
@SuppressLint("MissingPermission") // fehlt sie, melden die Aufrufe einen Fehler
final class Direct {
    /** Steht in der WLAN-Liste aller Handys in der Umgebung, soll dort also nach nichts Boesem klingen. Den alten Namen gibt es nur noch fuer Geraete, die keinen anderen kennen. */
    private static final String GROUP = "DIRECT-WG-Spiele", OLD_GROUP = "DIRECT-WB-Bomber", KEY = "wlanbomber-direkt";

    private static final String ASKED = "direkt-gefragt-45"; // bis 44 loeste die App die Rueckfragen selbst aus, das zaehlt nicht mehr
    private static int asks; // Rueckfragen des Systems seit dem Start der App
    private static boolean refused;

    enum State { IDLE, JOINING, OPENING, HOST, GUEST }

    private final Context context;
    private final Mesh mesh;
    private final SharedPreferences settings;
    private final BooleanSupplier lan, useful, wifiOn;
    /** Rolle gegenueber einer anderen Spielversion, siehe Updates.opens. */
    private final Supplier<Boolean> stranger;
    private final BooleanSupplier quaint; // ist ein Geraet da, das nur den alten Namen kennt?
    private final long started = now();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final WifiP2pManager manager;
    private final WifiP2pManager.Channel channel;
    private State state = State.IDLE;
    private boolean closed, openNext = random.nextBoolean();
    private long until, requested, apart = now();
    private boolean asking, granted;
    private int guests, joins;
    /** Gruppe, die gerade geoeffnet oder gesucht wird, siehe Mesh.groupTag. */
    private int tag;
    private long entered = now(), lanSince;
    private int openErrors;
    private boolean wide, off;
    private String group = "", foreign;
    private String last = "";

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { check(); }
    };

    static boolean supported(Context c) {
        return Build.VERSION.SDK_INT >= 29 && c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT);
    }

    /** useful: Ist jemand in der Naehe oder laeuft die Suche ueber Bluetooth nicht? lan: Sind alle bekannten Geraete schon im selben WLAN oder Hotspot? */
    Direct(Context c, Mesh mesh, SharedPreferences settings, BooleanSupplier useful, BooleanSupplier lan, Supplier<Boolean> stranger, BooleanSupplier wifiOn, BooleanSupplier quaint) {
        this.quaint = quaint;
        this.stranger = stranger;
        this.wifiOn = wifiOn;
        this.settings = settings;
        this.useful = useful;
        this.lan = lan;
        context = c.getApplicationContext();
        this.mesh = mesh;
        manager = context.getSystemService(WifiP2pManager.class);
        channel = manager == null ? null : manager.initialize(context, Looper.getMainLooper(), null);
        if (channel == null) {
            last = "nicht verfügbar";
            return;
        }
        context.registerReceiver(receiver, new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION));
        leave(); // Rest einer frueheren Sitzung
        rest(4000); // erst dem WLAN Gelegenheit geben
        handler.postDelayed(this::step, 1000);
    }

    private static long now() { return SystemClock.elapsedRealtime(); }

    private void enter(State s, long duration) {
        if (s != state) Log.i("wlanbomber", "Direct " + state + " -> " + s);
        if (s != state) entered = now();
        state = s;
        if (s != State.HOST && s != State.GUEST) {
            mesh.host = 0;
            group = "";
        }
        until = now() + duration;
    }

    /** Beendet die eigene Gruppe. Gehoert sie einer anderen App, etwa WLAN-Funk, bleibt sie stehen. */
    private void leave() {
        try {
            manager.requestGroupInfo(channel, g -> {
                if (g == null || ours(g)) manager.removeGroup(channel, null); // null auch bei ausgeschaltetem Standort
            });
        } catch (SecurityException e) {
            last = "Berechtigung fehlt";
        }
    }

    private static boolean ours(WifiP2pGroup g) { return g.getNetworkName() == null || g.getNetworkName().startsWith(GROUP) || g.getNetworkName().startsWith(OLD_GROUP); }

    private void rest(long duration) { enter(State.IDLE, duration); }

    private void step() {
        handler.postDelayed(this::step, 1000);
        try {
            // Ohne eingeschaltetes WLAN geht Wi-Fi Direct nicht; danach sofort von vorn
            if (!wifiOn.getAsBoolean()) {
                off = true;
                guests = openErrors = 0;
                foreign = null;
                mesh.ready = false;
                last = "WLAN ist ausgeschaltet";
                rest(2000);
                return;
            }
            if (off) {
                off = false;
                last = "";
            }
            mesh.ready = !refused && asks < 2 && foreign == null && openErrors < 4;
            if (state == State.HOST || state == State.GUEST) check();
            watch();
            // Neben einem WLAN kostet Wi-Fi Direct Tempo: Das Handy muss dann staendig zwischen zwei Funkkanaelen wechseln
            // Zwei Gruppen nebeneinander koennen nicht zusammen spielen: Eine loest sich auf und tritt der anderen bei
            if (!mesh.shouldMove() || mesh.calm || !connected()) apart = now();
            else if (now() - apart > 8000) {
                Log.i("wlanbomber", "Direct: zur anderen Gruppe");
                leave();
                guests = 0;
                openNext = false;
                apart = now();
                rest(1500);
                return;
            }
            // Eine bestehende Gruppe erst schliessen, wenn das WLAN sich eine Weile bewaehrt hat
            if (!lan.getAsBoolean()) lanSince = 0;
            else if (lanSince == 0) lanSince = now();
            if (lanSince != 0 && !mesh.calm && now() - lanSince >= (state == State.HOST || state == State.GUEST ? 15_000 : 0)) {
                if (state == State.JOINING) manager.cancelConnect(channel, null);
                else if (state != State.IDLE) leave();
                guests = 0;
                last = "";
                rest(5000);
                return;
            }
            if (mesh.calm) { // waehrend einer Partie bleibt alles, wie es ist
                if (state == State.JOINING) {
                    manager.cancelConnect(channel, null);
                    rest(3000);
                }
                if (state != State.OPENING) {
                    until = Math.max(until, now() + (state == State.HOST ? 15_000 : 3000));
                    return;
                }
            }
            // Haben sich beide erst inzwischen ueber Bluetooth gefunden, stehen die Rollen fest: nicht auf das Ende des Versuchs warten
            Boolean first = asking ? null : mesh.isFirstOfSlowGroup();
            if (first != null && now() - requested > 3000 && (state == State.JOINING && first || state == State.HOST && guests == 0 && !first && !mesh.hasAnyFastLink())) {
                if (state == State.JOINING) manager.cancelConnect(channel, null);
                else leave();
                openNext = first;
                rest(700);
                return;
            }
            // Eine andere Spielversion ist da: Mit ihr gibt es keine Absprache, die Rollen folgen aus den Versionsnummern
            Boolean opens = asking || first != null ? null : stranger.get();
            if (opens != null && now() - requested > 3000 && (state == State.JOINING && opens || state == State.HOST && guests == 0 && !opens)) {
                if (state == State.JOINING) manager.cancelConnect(channel, null);
                else leave();
                openNext = opens;
                rest(700);
                return;
            }
            // Neue Absprache, waehrend noch eine andere Gruppe gesucht wird
            if (first != null && state == State.JOINING && now() - requested > 3000 && mesh.groupTag() != tag) {
                manager.cancelConnect(channel, null);
                rest(700);
                return;
            }
            // Die Gruppe steht, aber es kommt nichts an: nicht dorthin zurueck
            if (state == State.GUEST && now() - entered > (tag == Mesh.COMMON ? 25_000 : 12_000) && !mesh.hasAnyFastLink() && !mesh.updating) {
                Log.w("wlanbomber", "Direct: in der Gruppe kommt nichts an");
                if (foreign == null && tag != Mesh.COMMON) mesh.avoid(tag);
                leave();
                openNext = true;
                last = "in der Gruppe kam nichts an";
                rest(1500);
                return;
            }
            // Gaeste sind da, hoeren uns aber nicht: Platz machen, sobald sie sich fuer jemand anderen entschieden haben
            if (state == State.HOST && first != null && !first && !mesh.hasAnyFastLink() && now() - entered > 12_000) {
                leave();
                guests = 0;
                openNext = false;
                rest(1500);
                return;
            }
            if (now() < until) return;
            switch (state) {
                case IDLE:
                    next();
                    break;
                case JOINING:
                    manager.cancelConnect(channel, null);
                    joins++;
                    if (asking && !granted) {
                        refuse();
                        break;
                    }
                    openNext = true;
                    rest(1500);
                    break;
                case OPENING:
                    leave();
                    if (asking && !granted) {
                        refuse();
                        break;
                    }
                    last = "Öffnen dauerte zu lange";
                    openErrors++;
                    rest(5000);
                    break;
                case HOST:
                    if (guests > 0 || mesh.updating || mesh.hasAnyFastLink()) until = now() + 60_000; // reisst es ab, kann der Gast eine Minute lang zurueck
                    else {
                        if (mesh.isFirstOfSlowGroup() != null) wide = !wide; // der andere ist da, findet uns aber nicht
                        leave();
                        openNext = false;
                        rest(1500);
                    }
                    break;
                case GUEST:
                    if (mesh.updating || mesh.hasAnyFastLink()) until = now() + 15_000;
                    else { // Gruppe besteht noch, aber niemand antwortet
                        leave();
                        openNext = random.nextBoolean();
                        rest(1500);
                    }
                    break;
            }
        } catch (RuntimeException e) {
            last = e.getClass().getSimpleName();
            rest(15_000);
        }
    }

    /** Liegt nach einem Versuch ein fremdes Fenster ueber der App, ist es die Rueckfrage des Systems. Solange sie offen ist, wird gewartet. */
    private void watch() {
        if (state != State.JOINING && state != State.OPENING || !asking && now() - requested > 4000 || !covered()) return;
        if (!asking) {
            asking = true;
            asks++;
            settings.edit().putBoolean(ASKED, true).apply();
            Log.i("wlanbomber", "Direct: Rückfrage des Systems");
        }
        if (!granted) until = Math.max(until, now() + 3000);
    }

    /** Sichtbar, aber kein eigenes Fenster hat den Fokus, auch kein eigener Dialog? */
    private static boolean covered() {
        boolean visible = false;
        for (View v : WindowInspector.getGlobalWindowViews()) {
            if (v.hasWindowFocus()) return false;
            visible |= v.getWindowVisibility() == View.VISIBLE;
        }
        return visible;
    }

    private void refuse() {
        refused = true;
        asking = false;
        Log.i("wlanbomber", "Direct abgelehnt");
        rest(5000);
    }

    /** Warum es gerade nicht versucht wird, sonst null. */
    private String idle() {
        if (refused || asks >= 2) return "Funk belegt, siehe Knopf im Menü";
        // Allein sucht Bluetooth. Fand es lange niemanden, hilft Wi-Fi Direct mit, ausser hier kam schon einmal eine Rueckfrage
        if (mesh.all().isEmpty() && !useful.getAsBoolean() && (settings.getBoolean(ASKED, false) || now() - started < 45_000)) return "niemand in der Nähe";
        return null;
    }

    private void next() {
        String why = idle();
        if (why != null) {
            last = why;
            rest(2000);
            return;
        }
        last = "";
        requested = now();
        asking = granted = false;
        // In einem gemeinsamen WLAN genuegt ein Gastgeber fuer alle, die ausserhalb sind
        if (mesh.hasAnyFastLink() && mesh.served()) {
            rest(5000);
            return;
        }
        rest(3000);
        manager.requestGroupInfo(channel, g -> {
            if (closed || state != State.IDLE) return;
            foreign = g == null || ours(g) ? null : g.getNetworkName();
            if (g == null) {
                begin();
                return;
            }
            // Es kann nur eine Gruppe geben: eine andere App nicht verdraengen, einen eigenen Rest wegraeumen
            if (foreign != null) last = "belegt durch " + foreign;
            else manager.removeGroup(channel, null);
            rest(foreign != null ? 5000 : 1500);
        });
    }

    private void begin() {
        requested = now();
        boolean onWifi = mesh.hasAnyFastLink();
        // Sind zwei schon per Bluetooth verbunden, steht die Rollenverteilung fest
        Boolean first = onWifi ? (Boolean) (mesh.groupTag() == mesh.id) : mesh.isFirstOfSlowGroup();
        Boolean opens = first != null ? null : stranger.get();
        boolean open = first != null ? first : opens != null ? opens : openNext;
        tag = first == null || onWifi && first && mesh.isFirstOfSlowGroup() == null ? Mesh.COMMON : mesh.groupTag();
        // Wer beitritt, sucht ab und zu auch unter dem anderen Namen: Vielleicht hat der Gastgeber ein aelteres Geraet gesehen, das hier nicht zu hoeren ist
        String base = quaint.getAsBoolean() != (!open && joins % 3 == 1) ? OLD_GROUP : GROUP, name = tag == Mesh.COMMON ? base : base + "-" + Integer.toHexString(tag);
        WifiP2pConfig.Builder b = new WifiP2pConfig.Builder().setNetworkName(name).setPassphrase(KEY);
        if (open) {
            b.setGroupOperatingBand(wide ? WifiP2pConfig.GROUP_OWNER_BAND_AUTO : WifiP2pConfig.GROUP_OWNER_BAND_2GHZ); // groessere Reichweite, wenn das Handy es zulaesst
            enter(State.OPENING, 10_000);
            manager.createGroup(channel, b.build(), listen("Öffnen"));
        } else {
            // Meist nur 2,4 GHz absuchen, das geht viel schneller; jedes dritte Mal alles
            boolean all = joins % 3 == 2;
            b.setGroupOperatingBand(all ? WifiP2pConfig.GROUP_OWNER_BAND_AUTO : WifiP2pConfig.GROUP_OWNER_BAND_2GHZ);
            enter(State.JOINING, (all ? 15_000 : 9000) + random.nextInt(4000));
            manager.connect(channel, b.build(), listen("Beitreten"));
        }
    }

    private WifiP2pManager.ActionListener listen(String what) {
        State started = state;
        return new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() { if (state == started) granted = true; } // das Ergebnis meldet der Receiver
            @Override public void onFailure(int reason) {
                if (closed || state != started) return;
                if (asking) {
                    refuse();
                    return;
                }
                last = what + ": Fehler " + reason;
                if (started == State.OPENING && ++openErrors % 2 == 0) wide = !wide;
                if (started == State.JOINING) joins++;
                Log.w("wlanbomber", "Direct " + last);
                openNext = !openNext;
                rest(3000 + random.nextInt(4000));
            }
        };
    }

    private void check() {
        if (closed) return;
        manager.requestConnectionInfo(channel, info -> {
            if (closed) return;
            boolean formed = info != null && info.groupFormed;
            if (formed && info.isGroupOwner) {
                // Waehrend des Schliessens treffen noch Meldungen ueber die alte Gruppe ein
                if (state != State.OPENING && state != State.HOST) return;
                if (state != State.HOST) enter(State.HOST, mesh.isFirstOfSlowGroup() != null ? 60_000 : 20_000 + random.nextInt(25_000)); // wartet schon jemand, laenger offen bleiben
                last = "";
                openErrors = 0;
                look();
            } else if (formed) {
                if (state != State.JOINING && state != State.GUEST) return; // ebenso, oder die Gruppe einer anderen App
                if (state != State.GUEST) enter(State.GUEST, 30_000);
                joins = openErrors = 0;
                last = "";
                look();
            } else if (state == State.HOST || state == State.GUEST) {
                guests = 0;
                openNext = state == State.HOST; // Rollen behalten, so finden sich beide am schnellsten wieder
                rest(openNext ? 500 : 1500 + random.nextInt(1500));
            }
        });
    }

    /** Zaehlt die Gaeste und sieht nach, ob es ueberhaupt unsere Gruppe ist: Auch andere Apps benutzen Wi-Fi Direct. */
    private void look() {
        try {
            manager.requestGroupInfo(channel, g -> {
                if (state != State.HOST && state != State.GUEST) return;
                guests = g == null || state == State.GUEST ? 0 : g.getClientList().size();
                String name = g == null ? null : g.getNetworkName();
                if (name == null) return;
                foreign = ours(g) ? null : name;
                if (foreign != null) {
                    last = "belegt durch " + foreign;
                    rest(5000);
                    return;
                }
                mesh.host = tag;
                group = name + ", " + g.getFrequency() + " MHz";
            });
        } catch (SecurityException ignored) {
            last = "Berechtigung fehlt";
        }
    }

    /** Fehlt Wi-Fi Direct nur, weil eine andere App den Funk belegt? Dann laeuft es mit jemandem bloss ueber Bluetooth. */
    boolean blocked() { return state == State.IDLE && (refused || asks >= 2 || foreign != null) && !mesh.all().isEmpty() && !lan.getAsBoolean() && !mesh.hasAnyFastLink(); }

    /** Steht eine Gruppe mit anderen? */
    boolean connected() { return state == State.GUEST || state == State.HOST && guests > 0; }

    /** Der Nutzer will es noch einmal versuchen. */
    void retry() {
        refused = false;
        asks = openErrors = 0;
        if (foreign != null) manager.removeGroup(channel, null); // darauf hat der Hinweis aufmerksam gemacht
        foreign = null;
        rest(0);
    }

    /** Belegt eine andere App Wi-Fi Direct? Dann ihr Name. */
    String foreign() {
        String f = foreign;
        return f == null || mesh.hasAnyFastLink() || lan.getAsBoolean() ? null : f.startsWith("DIRECT-WF") ? "WLAN-Funk" : "Eine andere App";
    }

    String diagnosis() {
        String s = state == State.HOST ? "Gastgeber, " + guests + " Gäste" : state == State.GUEST ? "Gast"
                : state == State.JOINING ? "sucht" : state == State.OPENING ? "öffnet" : "wartet";
        if (!group.isEmpty()) s += " in " + group + ", seit " + (now() - entered) / 1000 + " s";
        return last.isEmpty() ? s : s + " (" + last + ")";
    }

    void close() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        if (channel == null) return;
        context.unregisterReceiver(receiver);
        try {
            manager.cancelConnect(channel, null);
            leave();
        } catch (RuntimeException ignored) {
            // Berechtigung inzwischen entzogen
        }
        // War gerade eine Gruppe im Entstehen, greift das erste Schliessen ins Leere, und sie bliebe verwaist stehen
        handler.postDelayed(() -> {
            try {
                leave();
            } catch (RuntimeException ignored) {
                // wie oben
            }
        }, 1500);
        handler.postDelayed(channel::close, 2500);
    }
}
