package de.wlanbomber;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.system.OsConstants;
import android.system.Os;
import android.system.ErrnoException;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Verbindet das Mesh mit allen Wegen (WLAN, Hotspot, Wi-Fi Direct, Bluetooth) und taktet das Spiel. */
final class Net {
    private static final int PORT = 47475;

    private final class UdpLink implements Mesh.Link {
        private final InetAddress to;
        UdpLink(InetAddress to) { this.to = to; }
        @Override public void send(byte[] data) { Net.this.send(data, to); }
        @Override public boolean slow() { return false; }
    }

    /** Eine lokale Schnittstelle: WLAN, Hotspot oder Wi-Fi Direct. */
    private static final class Subnet {
        final int address, mask, own, index;
        final String name, text;
        final InetAddress broadcast;
        final boolean wifi, direct;
        Subnet(InterfaceAddress a, String name, int index, boolean wifi) {
            this.index = index;
            mask = a.getNetworkPrefixLength() == 0 ? 0 : -1 << (32 - a.getNetworkPrefixLength());
            own = number(a.getAddress());
            address = own & mask;
            this.name = name;
            text = a.getAddress().getHostAddress() + "/" + a.getNetworkPrefixLength();
            broadcast = a.getBroadcast();
            this.wifi = wifi;
            // Android gibt Wi-Fi Direct immer dieses Netz; die Schnittstelle heisst nicht auf jedem Handy p2p
            direct = !wifi && (name.startsWith("p2p") || address >>> 8 == 0xC0A831); // 192.168.49.x
        }
        boolean contains(InetAddress a) { return a instanceof Inet4Address && (number(a) & mask) == address; }
        static int number(InetAddress a) { return ByteBuffer.wrap(a.getAddress()).getInt(); }
    }

    /** Seit wann die App offen ist; kurz weg zu sein, kostet die Lieblingsfarbe nicht. */
    private static final long OPENED = SystemClock.elapsedRealtime();

    final Mesh mesh;
    final Session session;
    final Updates updates;
    final Chat chat;
    private final Context context;
    private final Map<InetAddress, UdpLink> udpLinks = new ConcurrentHashMap<>();
    private final ConnectivityManager connectivity;
    private final WifiManager.MulticastLock multicastLock;
    private final List<WifiManager.WifiLock> wifiLocks = new ArrayList<>();
    private final List<Thread> threads = new ArrayList<>();
    private final Object bell = new Object();
    private boolean rung;
    private volatile boolean running, goodbye;
    private volatile NearbyLinks nearby;
    private volatile Direct direct;
    private volatile Network wifi;
    private volatile String wifiName = "";
    private volatile List<Subnet> subnets = Collections.emptyList();
    /** wifiSocket ist fest an das WLAN gebunden, localSocket erreicht Hotspot und Wi-Fi Direct. */
    private volatile DatagramSocket wifiSocket, localSocket;
    /**
     * Gesendet wird in eigenen Threads: Klemmt der Funktreiber, wartet nur der, und das Spiel laeuft ueber die anderen Wege weiter.
     * Vorher stand dann alles still, denn Mesh haelt beim Senden seine Sperre.
     */
    private static final class Outgoing {
        final DatagramPacket packet;
        final long since = SystemClock.elapsedRealtime();
        Outgoing(DatagramPacket p) { packet = p; }
    }
    /** Was laenger auf den Funk wartete, ist ueberholt. Nach einem Stau wuerde es das Neue nur aufhalten. */
    private static final long STALE = 400;
    private final BlockingQueue<Outgoing> wifiOut = new ArrayBlockingQueue<>(256), localOut = new ArrayBlockingQueue<>(256);
    private volatile boolean closed;
    /** Seit wann ein Sendeversuch laeuft (WLAN, direkt), 0 ohne. */
    private volatile long wifiBusy, localBusy;
    private static final long STUCK = 500;
    private final AtomicInteger renewed = new AtomicInteger();
    private final AtomicInteger sent = new AtomicInteger(), wifiIn = new AtomicInteger(), localIn = new AtomicInteger();
    private volatile String lastError = "keiner";

    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onLinkPropertiesChanged(Network n, LinkProperties p) {
            wifiName = p.getInterfaceName() == null ? "" : p.getInterfaceName();
            if (n.equals(wifi)) return;
            wifi = n;
            closeSocket(wifiSocket);
        }
        @Override public void onLost(Network n) {
            if (!n.equals(wifi)) return;
            wifi = null;
            wifiName = "";
            closeSocket(wifiSocket);
        }
    };

    /** Nur gegen den Computer: weder suchen noch gefunden werden. Gilt, solange es dieses Objekt gibt. */
    final boolean offline;

    Net(Context c) {
        offline = offline(c);
        context = c.getApplicationContext();
        Random random = new Random();
        mesh = new Mesh(random.nextInt(), savedName(c), SystemClock::elapsedRealtime);
        mesh.since = OPENED;
        mesh.look = look(c);
        mesh.device = device(c, random);
        session = new Session(mesh, SystemClock::elapsedRealtime, random);
        session.setup(kind(c), sizes(c));
        updates = new Updates(mesh, BuildInfo.code(c), BuildInfo.version(c), SystemClock::elapsedRealtime);
        chat = new Chat(mesh, SystemClock::elapsedRealtime);
        connectivity = context.getSystemService(ConnectivityManager.class);
        WifiManager wm = context.getSystemService(WifiManager.class);
        multicastLock = wm.createMulticastLock("wlanbomber");
        // Beide: Nicht jedes Handy unterstuetzt die niedrige Verzoegerung, Stromsparen im WLAN soll aber immer aus sein
        wifiLocks.add(wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "wlanbomber:spiel"));
        if (Build.VERSION.SDK_INT >= 29) wifiLocks.add(wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "wlanbomber:schnell"));
    }

    private static SharedPreferences settings(Context c) { return c.getSharedPreferences("spiel", Context.MODE_PRIVATE); }

    static boolean offline(Context c) { return settings(c).getBoolean("offline", false); }
    static void setOffline(Context c, boolean on) { settings(c).edit().putBoolean("offline", on).apply(); }

    /** Hebt ein angehaltenes Spiel auf, auch falls Android die App beendet; null: keines. Jede App-Version liest nur ihre eigenen. */
    static void keep(Context c, byte[] game, byte[] map) {
        File f = new File(c.getFilesDir(), "pause");
        if (game == null) {
            if (f.exists() && !f.delete()) Log.w("wlanbomber", "Altes Spiel nicht geloescht");
            return;
        }
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(f))) {
            out.writeInt(BuildInfo.code(c));
            for (byte[] part : new byte[][] {game, map}) {
                out.writeInt(part.length);
                out.write(part);
            }
        } catch (IOException e) {
            Log.w("wlanbomber", "Spiel nicht aufgehoben: " + e);
        }
    }

    /** Das aufgehobene Spiel und seine erkundete Karte, sonst null. Geht nur einmal, damit ein kaputtes die App nicht immer wieder abstuerzen laesst. */
    static byte[][] kept(Context c) {
        File f = new File(c.getFilesDir(), "pause");
        if (!f.exists()) return null;
        byte[][] out = new byte[2][];
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            if (in.readInt() != BuildInfo.code(c)) out = null;
            for (int i = 0; out != null && i < out.length; i++) {
                int n = in.readInt();
                if (n < 0 || n > 100_000) throw new IOException("Laenge " + n);
                in.readFully(out[i] = new byte[n]);
            }
        } catch (IOException e) {
            Log.w("wlanbomber", "Aufgehobenes Spiel nicht lesbar: " + e);
            out = null;
        }
        keep(c, null, null);
        return out;
    }

    /** Festes Steuerkreuz (Vorgabe) oder freier Knueppel? */
    static boolean pad(Context c) { return settings(c).getBoolean("kreuz", true); }
    /** Zuletzt gewaehltes Spiel, siehe Game. */
    static int kind(Context c) {
        int old = settings(c).getInt("spiel", Game.BOMBER); // bis Version 86 stand 7 fuer die Party
        return Math.max(0, Math.min(Game.PARTY, settings(c).getInt("auswahl", old == 7 ? Game.PARTY : old)));
    }
    static void setKind(Context c, int kind) { settings(c).edit().putInt("auswahl", kind).apply(); }

    /** Mit wie vielen dieses Spiel laeuft, wenn dieses Geraet startet; fehlende uebernimmt der Computer. Im Partymodus behaelt jedes Spiel seine Zahl. */
    static int players(Context c, int kind) { return Math.max(2, Math.min(Game.SLOTS, settings(c).getInt("spieler" + kind, 4))); }
    /** Die Zahlen aller Spiele samt Modus, siehe Game.sizes. */
    static long sizes(Context c) {
        long all = 0;
        for (int k = 0; k < Game.ALL; k++) all |= Game.sized(k, players(c, k));
        return all | (long) luck(c) << Game.LUCK | (teams(c) ? Game.TEAMS : 0) | (lasting(c) ? Game.LASTING : 0) | (dry(c) ? Game.DRY : 0) | Game.sea(sea(c)) | (long) out(c) << Game.OUT;
    }

    /** Je Spiel ein Bit: Der Zufall bestimmt vor jeder Runde den Modus. */
    static int luck(Context c) { return settings(c).getInt("zufall", 0) & (1 << Game.ALL) - 1; }
    static boolean luck(Context c, int kind) { return Game.varied(kind) && (luck(c) >> kind & 1) != 0; }
    static void setLuck(Context c, int kinds) { settings(c).edit().putInt("zufall", kinds).apply(); }

    /** Je Spiel ein Bit: in der Party nicht dabei. */
    static int out(Context c) { return settings(c).getInt("ausgelassen", 0) & (1 << Game.ALL) - 1; }
    static void setOut(Context c, int out) { settings(c).edit().putInt("ausgelassen", out).apply(); }

    /** Kanonen ohne Grundwasser? */
    static boolean dry(Context c) { return settings(c).getBoolean("trocken", false); }
    static void setDry(Context c, boolean on) { settings(c).edit().putBoolean("trocken", on).apply(); }

    /** Wie die Seeschlacht laeuft, siehe Game.VIEW. */
    static int sea(Context c) { return Math.max(0, Math.min(Game.CARRIERS, settings(c).getInt("see", 0))); }
    static void setSea(Context c, int mode) { settings(c).edit().putInt("see", mode).apply(); }

    /** Luftkampf Team gegen Team? */
    static boolean teams(Context c) { return settings(c).getBoolean("teams", false); }
    static void setTeams(Context c, boolean on) { settings(c).edit().putBoolean("teams", on).apply(); }

    /** Schatzinsel im Langzeitmodus? */
    static boolean lasting(Context c) { return settings(c).getBoolean("langzeit", false); }
    static void setLasting(Context c, boolean on) { settings(c).edit().putBoolean("langzeit", on).apply(); }

    /** Merkt sich die gemeinsame Auswahl fuers naechste Mal; liefert, ob sie sich geaendert hat. */
    static boolean remember(Context c, int kind, long sizes) {
        boolean changed = kind != kind(c);
        if (changed) setKind(c, kind);
        if (teams(c) != ((sizes & Game.TEAMS) != 0)) {
            setTeams(c, !teams(c));
            changed = true;
        }
        if (sea(c) != Game.sea(sizes)) {
            setSea(c, Game.sea(sizes));
            changed = true;
        }
        if (dry(c) != ((sizes & Game.DRY) != 0)) {
            setDry(c, !dry(c));
            changed = true;
        }
        if (lasting(c) != ((sizes & Game.LASTING) != 0)) {
            setLasting(c, !lasting(c));
            changed = true;
        }
        int luck = (int) (sizes >> Game.LUCK) & (1 << Game.ALL) - 1;
        if (luck != luck(c)) {
            setLuck(c, luck);
            changed = true;
        }
        int out = (int) (sizes >> Game.OUT) & (1 << Game.ALL) - 1;
        if (out != out(c)) {
            setOut(c, out);
            changed = true;
        }
        for (int k = 0; k < Game.ALL; k++) {
            int n = Game.players(sizes, k);
            if (n < 2 || n > Game.SLOTS || n == players(c, k)) continue;
            setPlayers(c, k, n);
            changed = true;
        }
        return changed;
    }

    static void setPlayers(Context c, int kind, int n) { settings(c).edit().putInt("spieler" + kind, Math.max(2, Math.min(Game.SLOTS, n))).apply(); }

    /** Groesse der Steuerung in Prozent. */
    static int size(Context c) { return Math.max(Controls.MIN, Math.min(Controls.MAX, settings(c).getInt("groesse", 100))); }
    /** Wie direkt das Kart lenkt, von 4 (sanft) bis 7 (direkt). */
    static int steering(Context c) { return Math.max(4, Math.min(7, settings(c).getInt("lenkung", 6))); }
    static void setControls(Context c, boolean pad, int percent, int steering) {
        settings(c).edit().putBoolean("kreuz", pad).putInt("groesse", percent).putInt("lenkung", steering).apply();
    }

    /** Der eingetragene Name, sonst der des Geraets. */
    private static String savedName(Context c) {
        String own = settings(c).getString("name", "").trim();
        if (!own.isEmpty()) return own;
        String device = Settings.Global.getString(c.getContentResolver(), Settings.Global.DEVICE_NAME);
        return device == null || device.trim().isEmpty() ? Build.MODEL : device.trim();
    }

    /** Feste Kennung dieses Geraets, einmal ausgewuerfelt. */
    private static int device(Context c, Random random) {
        int d = settings(c).getInt("geraet", 0);
        if (d == 0) settings(c).edit().putInt("geraet", d = random.nextInt() | 1).apply();
        return d;
    }

    /** Gewuenschte Farben und Kopf, siehe Looks. */
    static int look(Context c) { return settings(c).getInt("aussehen", 0); }
    void dress(int wish) {
        settings(context).edit().putInt("aussehen", wish).apply();
        mesh.look = wish;
        announceSoon();
    }

    /** Aendert den Spielernamen, auch fuer kuenftige Starts; leer steht fuer den Geraetenamen. */
    void rename(String name) {
        settings(context).edit().putString("name", name.trim()).apply();
        mesh.setName(savedName(context));
        announceSoon();
    }

    void start() {
        running = true;
        if (offline) {
            launch(this::gameLoop, "spiel");
            return;
        }
        multicastLock.acquire();
        for (WifiManager.WifiLock l : wifiLocks) l.acquire();
        connectivity.registerNetworkCallback(new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), networkCallback);
        launch(() -> receiveLoop(true), "empfang-wlan");
        launch(() -> receiveLoop(false), "empfang-direkt");
        launch(() -> sendLoop(true), "senden-wlan");
        launch(() -> sendLoop(false), "senden-direkt");
        launch(this::beaconLoop, "suche");
        launch(this::gameLoop, "spiel");
        launch(() -> {
            try {
                updates.offer(Installer.ownApk(context));
            } catch (IOException e) {
                lastError = "Eigene App nicht lesbar: " + e.getMessage();
            }
        }, "app-lesen");
    }

    /** goodbye: abmelden, damit niemand wartet. */
    void stop(boolean goodbye) {
        this.goodbye = goodbye;
        closeLinks();
        running = false;
        for (Thread t : threads) t.interrupt();
        if (offline) return;
        connectivity.unregisterNetworkCallback(networkCallback);
        multicastLock.release();
        for (WifiManager.WifiLock l : wifiLocks) l.release();
    }

    private void launch(Runnable r, String threadName) {
        Thread t = new Thread(r, threadName);
        threads.add(t);
        t.start();
    }

    /** Startet alle Wege ohne WLAN; nur im UI-Thread aufrufen. Auch nach neu erteilten Berechtigungen. */
    void openLinks() {
        closeLinks();
        if (offline) return;
        nearby = new NearbyLinks(context, mesh);
        NearbyLinks n = nearby;
        n.paused = () -> {
            Direct d = direct;
            return d != null && d.connected();
        };
        mesh.ready = Direct.supported(context);
        if (mesh.ready) direct = new Direct(context, mesh, settings(context), () -> n.someoneNear() || !n.searching(), () -> mesh.all().isEmpty() ? updates.apartBy(l -> kind(l).equals("WLAN")) : mesh.allReachedBy(l -> kind(l).equals("WLAN")), () -> mesh.all().isEmpty() ? updates.opens() : null, () -> context.getSystemService(WifiManager.class).isWifiEnabled(), updates::quaint);
    }

    private void closeLinks() {
        if (nearby != null) nearby.close();
        if (direct != null) direct.close();
        nearby = null;
        direct = null;
    }

    /** Was der Nutzer noch einschalten muss, sonst null. */
    String hint() {
        if (offline) return null;
        NearbyLinks n = nearby;
        String slow = null;
        for (Mesh.Node m : mesh.all()) if (m.joined() && !mesh.reaches(m.id)) slow = m.name;
        if (shielded && (slow != null || mesh.all().isEmpty())) return "Auf diesem Gerät läuft ein VPN. Es kann die Verbindung zu den anderen blockieren: Schalte es aus oder nimm WLAN-Games davon aus.";
        boolean wifiOn = context.getSystemService(WifiManager.class).isWifiEnabled();
        if (!wifiOn && (slow != null || mesh.all().isEmpty()) && subnets.isEmpty()) return "Schalte WLAN ein, auch wenn kein Netz da ist: Gespielt wird über WLAN oder Wi-Fi Direct.";
        if (slow != null && direct == null) return "Dieses Gerät kann kein Wi-Fi Direct. Verbindet alle mit demselben WLAN oder mit einem Hotspot.";
        Direct d = direct;
        String other = d == null ? null : d.foreign();
        if (other != null) return other + " belegt gerade Wi-Fi Direct. Beende sie ganz oder tippe auf „Wi-Fi Direct starten“.";
        if (slow != null) return slow + " ist gefunden, die Verbindung über Wi-Fi Direct wird aufgebaut. Am schnellsten geht es im selben WLAN.";
        return n == null ? null : n.hint();
    }

    /** Belegt etwas anderes den Funk fuer Wi-Fi Direct? */
    boolean blocked() {
        Direct d = direct;
        return d != null && d.blocked();
    }

    void retryDirect() {
        Direct d = direct;
        if (d != null) d.retry();
    }

    /** WLAN steht auch fuer einen Hotspot. */
    private String kind(Mesh.Link l) {
        if (!(l instanceof UdpLink)) return "Bluetooth";
        for (Subnet s : subnets) if (s.contains(((UdpLink) l).to)) return s.direct ? "Wi-Fi Direct" : "WLAN";
        return "altes Netz";
    }

    /** Wie ein Geraet erreicht wird. */
    String way(Mesh.Node n) {
        int relays = mesh.relays(n);
        return !mesh.reaches(n.id) ? "verbindet …" : relays > 0 && !mesh.hasFastLink(n.id) ? "über Relais" : "WLAN";
    }

    // ---- Spieltakt ----

    private void gameLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
        long next = System.nanoTime();
        while (running) {
            if (session.step()) announceSoon();
            updates.step();
            chat.step();
            unblock();
            next += 1_000_000_000L / World.RATE;
            long wait = next - System.nanoTime();
            if (wait < -200_000_000L) next = System.nanoTime(); // nach einer Pause nicht im Zeitraffer aufholen
            else if (wait > 0) pause(Math.max(1, wait / 1_000_000));
        }
    }

    // ---- Netzwerk ----

    /**
     * Manchmal gibt der WLAN-Treiber Pakete nie frei. Ist der Puffer des Sockets damit voll, haengt das Senden fuer immer, auch in einer
     * neuen Gruppe: Man hoert die anderen, wird aber nicht mehr gehoert. Ein neuer Socket hat wieder Platz; der Empfang oeffnet ihn.
     */
    private void unblock() {
        long now = SystemClock.elapsedRealtime();
        if (wifiBusy > 0 && now - wifiBusy > STUCK) {
            wifiBusy = 0;
            renew(wifiSocket);
        }
        if (localBusy > 0 && now - localBusy > STUCK) {
            localBusy = 0;
            renew(localSocket);
        }
    }

    private void renew(DatagramSocket s) {
        Log.w("wlanbomber", "Senden haengt, neuer Socket");
        renewed.incrementAndGet();
        closeSocket(s);
    }

    private static void closeSocket(DatagramSocket s) { if (s != null) s.close(); }

    private void receiveLoop(boolean viaWifi) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
        byte[] buf = new byte[4096];
        while (running) {
            Network n = wifi;
            if (viaWifi && n == null) {
                pause(300);
                continue;
            }
            try (DatagramSocket s = new DatagramSocket(null)) {
                s.setReuseAddress(true);
                s.setBroadcast(true);
                s.setTrafficClass(0xC0); // im WLAN bevorzugt uebertragen
                s.bind(new InetSocketAddress(PORT));
                if (viaWifi) {
                    n.bindSocket(s); // auch ohne Internet im WLAN nicht auf mobile Daten ausweichen
                    wifiSocket = s;
                    if (n != wifi) continue;
                } else {
                    localSocket = s;
                }
                while (running) {
                    DatagramPacket d = new DatagramPacket(buf, buf.length);
                    s.receive(d);
                    if (mesh.receive(buf, 0, d.getLength(), udpLink(d.getAddress()))) (viaWifi ? wifiIn : localIn).incrementAndGet();
                }
            } catch (IOException e) {
                if (running && !"Socket closed".equals(e.getMessage())) lastError = "Empfang: " + e.getMessage();
                pause(e.getMessage() != null && e.getMessage().contains("closed") ? 30 : 300); // Netzwechsel oder Port belegt: neu versuchen
            }
        }
    }

    private UdpLink udpLink(InetAddress a) {
        if (udpLinks.size() > 2000) udpLinks.clear();
        return udpLinks.computeIfAbsent(a, UdpLink::new);
    }

    private List<Mesh.Link> announceLinks() {
        List<Mesh.Link> out = new ArrayList<>();
        for (Subnet s : subnets) out.add(udpLink(s.broadcast));
        NearbyLinks n = nearby;
        if (n != null) out.addAll(n.links());
        return out;
    }

    private void announceSoon() {
        synchronized (bell) {
            rung = true;
            bell.notifyAll();
        }
    }

    private void beaconLoop() {
        for (int round = 0; running; round++) {
            scanInterfaces();
            if (round % 3 == 0) shielded = vpn();
            List<Mesh.Link> to = announceLinks();
            // Manche Router verschlucken Rundrufe: dann jede Adresse des Netzes einzeln ansprechen
            if (round % 10 == 3 && !mesh.playing && !mesh.hasAnyFastLink()) for (Subnet s : subnets) to.addAll(everyone(s));
            mesh.tick(to);
            updates.announce(to);
            mesh.updating = updates.active();
            synchronized (bell) {
                try {
                    if (!rung && running) bell.wait(1000);
                } catch (InterruptedException ignored) {
                    // stop() weckt den Thread; die Schleife prueft running
                }
                rung = false;
            }
        }
        for (int i = 0; i < 3 && goodbye; i++) { // einzelne Pakete gehen verloren
            mesh.bye(announceLinks());
            pause(30);
        }
        closed = true;
        closeSocket(wifiSocket);
        closeSocket(localSocket);
    }

    private List<Mesh.Link> everyone(Subnet s) {
        List<Mesh.Link> out = new ArrayList<>();
        if (s.mask >>> 8 != 0xFFFFFF) return out; // nur Netze mit hoechstens 254 Geraeten
        try {
            for (int a = s.address + 1; a < (s.address | ~s.mask); a++)
                if (a != s.own) out.add(udpLink(InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(a).array())));
        } catch (IOException ignored) {
            // vier Bytes sind immer eine gueltige Adresse
        }
        return out;
    }

    private void scanInterfaces() {
        List<Subnet> found = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress a : ni.getInterfaceAddresses())
                    if (a.getAddress() instanceof Inet4Address && a.getBroadcast() != null) {
                        Subnet s = new Subnet(a, ni.getName(), ni.getIndex(), ni.getName().equals(wifiName));
                        found.add(s.wifi ? 0 : found.size(), s);
                    }
            }
            subnets = found;
        } catch (IOException | RuntimeException ignored) {
            // Netz wechselt gerade; naechster Versuch in einer Sekunde
        }
    }

    private void send(byte[] data, InetAddress to) {
        boolean viaWifi = wifi != null;
        for (Subnet s : subnets)
            if (s.contains(to)) {
                viaWifi = s.wifi;
                break;
            }
        if ((viaWifi ? wifiSocket : localSocket) == null) return;
        BlockingQueue<Outgoing> out = viaWifi ? wifiOut : localOut;
        Outgoing d = new Outgoing(new DatagramPacket(data, data.length, to, PORT));
        while (!out.offer(d)) out.poll(); // Stau: das Aelteste faellt weg, das naechste Paket enthaelt wieder alles
    }

    private void sendLoop(boolean viaWifi) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
        BlockingQueue<Outgoing> out = viaWifi ? wifiOut : localOut;
        while (!closed) { // laeuft bis nach dem Abmelden
            Outgoing d = null;
            try {
                d = out.poll(500, TimeUnit.MILLISECONDS);
                DatagramSocket socket = viaWifi ? wifiSocket : localSocket;
                if (d == null || socket == null || socket.isClosed() || mesh.playing && SystemClock.elapsedRealtime() - d.since > STALE) continue;
                if (!viaWifi) steer(socket, d.packet.getAddress());
                long now = SystemClock.elapsedRealtime();
                if (viaWifi) wifiBusy = now;
                else localBusy = now;
                try {
                    socket.send(d.packet);
                } finally {
                    if (viaWifi) wifiBusy = 0;
                    else localBusy = 0;
                }
                sent.incrementAndGet();
            } catch (InterruptedException ignored) {
                // stop() weckt den Thread; die Schleife prueft closed
            } catch (IOException e) {
                // Kein erneuter Versuch
                if (!closed && !String.valueOf(e.getMessage()).contains("closed")) lastError = "Senden an " + d.packet.getAddress().getHostAddress() + ": " + e.getMessage();
            }
        }
    }

    private DatagramSocket steered;
    private int steeredTo;

    /** Legt die Schnittstelle fest. Sonst schickt Android die Pakete bei laufendem VPN dorthin statt ins Wi-Fi Direct: Man hoert dann alle, wird aber nicht gehoert. */
    private void steer(DatagramSocket socket, InetAddress to) {
        int index = 0;
        for (Subnet s : subnets) if (s.contains(to)) {
            if (s.direct || shielded) index = s.index; // sonst waehlt Android selbst richtig
            break;
        }
        if (socket == steered && index == steeredTo) return;
        steered = socket;
        steeredTo = index;
        try (ParcelFileDescriptor f = ParcelFileDescriptor.fromDatagramSocket(socket)) {
            Os.setsockoptInt(f.getFileDescriptor(), OsConstants.IPPROTO_IP, 50, Integer.reverseBytes(index)); // IP_UNICAST_IF, will die Nummer in Netzreihenfolge
        } catch (IOException | ErrnoException | RuntimeException e) {
            Log.w("wlanbomber", "Schnittstelle " + index + ": " + e);
        }
    }

    /** Laeuft auf diesem Geraet ein VPN? Die meisten lassen Apps nichts mehr empfangen, was nicht durch sie hindurch kam, auch nicht aus dem WLAN oder ueber Wi-Fi Direct. */
    private volatile boolean shielded;
    @SuppressWarnings("deprecation") // einen Ersatz ohne staendiges Mithoeren gibt es nicht
    private boolean vpn() {
        for (Network n : connectivity.getAllNetworks()) {
            NetworkCapabilities c = connectivity.getNetworkCapabilities(n);
            if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
        }
        return false;
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            // stop() weckt den Thread; die Schleife prueft running
        }
    }

    /** Text zur Fehlersuche, den der Nutzer weitergeben kann. */
    String diagnosis() {
        StringBuilder b = new StringBuilder();
        b.append("App ").append(BuildInfo.version(context)).append(", Android ").append(Build.VERSION.RELEASE)
                .append(", ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        if (offline) b.append("Offline-Modus: an\n");
        b.append("WLAN: ").append(wifi == null ? "nicht verbunden" : wifiName).append('\n');
        if (shielded) b.append("VPN: an\n");
        for (Subnet s : subnets) b.append("Netz ").append(s.name).append(": ").append(s.text).append('\n');
        b.append("Gesendet ").append(sent).append(", empfangen WLAN ").append(wifiIn).append(", direkt ").append(localIn)
                .append(renewed.get() > 0 ? ", " + renewed + "-mal hing das Senden" : "").append("\nLetzter Fehler: ").append(lastError).append('\n');
        for (Mesh.Node m : mesh.all()) b.append(m.name).append(": ").append(mesh.ways(m, this::kind)).append('\n');
        b.append("Versionen in der Nähe: ").append(updates.describe()).append('\n');
        b.append("Aussetzer im Spiel: ").append(session.outages()).append('\n');
        NearbyLinks n = nearby;
        Direct d = direct;
        b.append("Wi-Fi Direct: ").append(d == null ? "nicht unterstützt" : d.diagnosis()).append('\n');
        b.append("Nearby: ").append(n == null ? "aus" : n.diagnosis());
        for (String m : Permissions.missing(context)) b.append("\nFehlt: ").append(m.substring(m.lastIndexOf('.') + 1));
        return b.toString();
    }
}
