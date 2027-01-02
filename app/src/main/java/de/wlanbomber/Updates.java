package de.wlanbomber;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * Vergleicht Versionen mit den Geraeten in der Naehe und holt von ihnen auf Wunsch die neuere App.
 * Das laeuft neben dem Spiel her, auch wenn sich beide im Spiel nicht mehr verstehen. Deshalb gilt:
 * DIESES FORMAT DARF SICH NIE AENDERN, sonst koennen aeltere Versionen sich nicht mehr aktualisieren.
 */
final class Updates {
    private static final int MAGIC = 0x57424D55; // "WBMU"
    private static final byte HELLO = 21, REQUEST = 22, DATA = 23;
    static final int CHUNK = 1000, FAST = 24, SLOW = 12, LIMIT = 40_000_000;
    private static final long ALIVE = 5000, PATIENCE = 60_000;
    /** So lange bleibt ein Geraet in der Liste: Ueber Bluetooth kommt beim Neuverbinden schon einmal zehn Sekunden nichts an. */
    private static final long LISTED = 15_000;

    /** Ab dieser Nummer tragen die Ausgaben den neuen Schluessel. Aeltere nimmt Android nicht als Grundlage fuer ein Update. */
    static final int NEW_KEY = 40;

    /** Ab diesem Bau heisst die Gruppe von Wi-Fi Direct anders. */
    static final int NEW_NAME = 152;
    private volatile long quaint = Long.MIN_VALUE / 2; // zuletzt ein Geraet mit dem alten Namen gehoert

    /** War eben noch jemand da, der nur die alte Gruppe kennt? */
    boolean quaint() { return clock.getAsLong() - quaint < 60_000; }

    static final class Peer {
        final int id;
        volatile String name = "", version = "";
        volatile int code, format, size;
        volatile byte[] hash = new byte[32];
        private final Map<Mesh.Link, Long> links = new ConcurrentHashMap<>();
        private volatile long seen;
        Peer(int id) { this.id = id; }
        /** Koennen beide miteinander spielen? */
        boolean compatible() { return format == Packet.MAGIC; }
        /** Kommt nur durch Deinstallieren und neu Installieren weiter. */
        boolean stranded() { return code < NEW_KEY; }
    }

    private final int id, code;
    private final String version;
    private final Mesh mesh;
    private final LongSupplier clock;
    private final Map<Integer, Peer> peers = new ConcurrentHashMap<>();
    /** Wege, ueber die Pakete einer anderen Spielversion kommen. */
    private final Map<Mesh.Link, Long> strangers = new ConcurrentHashMap<>();
    /** Adressen, von denen kuerzlich eine Begruessung kam. Sie bekommen die Antwort direkt, falls das Netz Rundrufe verschluckt. */
    private final Map<Mesh.Link, Long> heard = new ConcurrentHashMap<>();
    private volatile byte[] own;
    private byte[] ownHash = new byte[32];
    private volatile long served = Long.MIN_VALUE / 2;

    // Laufender Empfang
    private volatile Peer source;
    private byte[] buffer, wanted;
    private boolean[] got;
    private int have, requested;
    private long asked, progressed;
    private Consumer<byte[]> done;
    private volatile String problem = "";

    Updates(Mesh mesh, int code, String version, LongSupplier clock) {
        this.mesh = mesh;
        id = mesh.id;
        this.code = code;
        this.version = version;
        this.clock = clock;
        mesh.others = this::receive;
    }

    /** Die eigene App, zum Weitergeben. */
    synchronized void offer(byte[] apk) {
        ownHash = sha(apk);
        own = apk;
    }

    private static byte[] sha(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // gehoert zu jedem Android
        }
    }

    // ---- Stand fuer die Anzeige ----

    private boolean near(Peer p) { return clock.getAsLong() - p.seen < LISTED; }

    /** Das Geraet mit der neuesten Version, falls sie neuer ist als die eigene, sonst null. */
    Peer newest() {
        Peer best = null;
        for (Peer p : peers.values()) if (near(p) && p.code > code && p.size > 0 && (best == null || p.code > best.code)) best = p;
        return best;
    }

    /** Geraete in der Naehe, mit denen man erst nach einem Update spielen kann. */
    List<Peer> apart() {
        List<Peer> out = new ArrayList<>();
        for (Peer p : peers.values()) if (near(p) && !p.compatible()) out.add(p);
        out.sort((a, b) -> Integer.compare(a.id, b.id));
        return out;
    }

    /** Ist eines davon gerade ueber einen Weg dieser Art erreichbar? */
    boolean apartBy(Predicate<Mesh.Link> kind) {
        long now = clock.getAsLong();
        for (Peer p : apart()) for (Map.Entry<Mesh.Link, Long> e : p.links.entrySet()) if (now - e.getValue() < ALIVE && kind.test(e.getKey())) return true;
        return false;
    }

    /**
     * Wer oeffnet Wi-Fi Direct, wenn sich zwei Spielversionen nicht verstehen und sich deshalb nicht absprechen koennen? true: dieses Geraet,
     * false: das andere, null: niemand da. Das neuere tritt bei, denn aeltere Ausgaben bleiben als Gastgeber stehen, sobald sie jemanden hoeren.
     */
    Boolean opens() {
        Boolean out = null;
        for (Peer p : apart()) {
            if (p.code > code || p.code == code && p.id > id) return true;
            out = false;
        }
        return out;
    }

    /** Ein Geraet mit aelterer Version oder null. */
    Peer older() {
        for (Peer p : peers.values()) if (near(p) && p.code < code) return p;
        return null;
    }

    /** Ist eine alte Version in der Naehe, die sich noch nicht selbst aktualisieren kann? */
    boolean stranger() {
        long now = clock.getAsLong();
        for (Map.Entry<Mesh.Link, Long> s : strangers.entrySet()) {
            if (now - s.getValue() > ALIVE) continue;
            boolean known = false;
            for (Peer p : peers.values()) known |= p.links.containsKey(s.getKey());
            if (!known) return true;
        }
        return false;
    }

    boolean loading() { return source != null; }

    synchronized int percent() { return got == null ? 0 : have * 100 / got.length; }

    String problem() { return problem; }

    /** Werden die Verbindungen gerade fuer ein Update gebraucht, obwohl kein Spiel zustande kommt? */
    boolean active() {
        if (loading() || clock.getAsLong() - served < 10_000) return true;
        for (Peer p : peers.values()) if (near(p) && !p.compatible()) return true;
        return false;
    }

    // ---- Ablauf ----

    /** Holt die App von diesem Geraet; done erhaelt sie vollstaendig und geprueft. */
    synchronized void fetch(Peer p, Consumer<byte[]> done) {
        if (source != null || p.size <= 0 || p.size > LIMIT) return;
        problem = "";
        this.done = done;
        wanted = p.hash;
        buffer = new byte[p.size];
        got = new boolean[(p.size + CHUNK - 1) / CHUNK];
        have = requested = 0;
        progressed = clock.getAsLong();
        source = p; // die erste Anfrage stellt step(), im UI-Thread darf nichts gesendet werden
    }

    /** Etwa einmal pro Sekunde. */
    void announce(Iterable<Mesh.Link> to) {
        byte[] v = version.getBytes(StandardCharsets.UTF_8), n = mesh.name.getBytes(StandardCharsets.UTF_8), h;
        int size;
        synchronized (this) {
            size = own == null ? 0 : own.length;
            h = ownHash;
        }
        byte[] b = ByteBuffer.allocate(55 + v.length + n.length).putInt(MAGIC).put(HELLO).put((byte) 0).putInt(id).putInt(Packet.MAGIC)
                .putInt(code).putInt(size).put(h).put(v.length > 0 ? (byte) v.length : 0).put(v).put(n).array();
        for (Mesh.Link l : to) l.send(b);
        long now = clock.getAsLong();
        heard.values().removeIf(t -> now - t > 60_000);
        Set<Mesh.Link> reached = new HashSet<>();
        for (Mesh.Link l : to) reached.add(l);
        Set<Mesh.Link> direct = new HashSet<>(heard.keySet());
        direct.addAll(mesh.direct()); // Mitspieler, die nur einzeln erreichbar sind
        for (Mesh.Link l : direct) if (!reached.contains(l)) l.send(b);
        for (Peer p : peers.values()) {
            p.links.values().removeIf(t -> now - t > ALIVE);
            if (!near(p) && p != source) peers.remove(p.id);
        }
        strangers.values().removeIf(t -> now - t > ALIVE);
    }

    /** Oft aufrufen: fragt nach, was noch fehlt. */
    void step() {
        if (source == null) return;
        synchronized (this) {
            Peer p = source;
            if (p == null) return;
            long now = clock.getAsLong();
            Mesh.Link l = link(p);
            if (now - progressed > PATIENCE) {
                fail("Übertragung abgebrochen. Bleibt näher zusammen und versucht es noch einmal.");
                return;
            }
            if (requested == 0 || now - asked > (l != null && l.slow() ? 2500 : 400)) request();
        }
    }

    private Mesh.Link link(Peer p) {
        Mesh.Link best = null;
        long seen = 0;
        // Jeder mit derselben Datei hilft, auch dasselbe Geraet, wenn es die App inzwischen neu geoeffnet hat und anders heisst
        for (Peer q : peers.values()) for (Map.Entry<Mesh.Link, Long> e : q.links.entrySet()) {
            if (q != p && !Arrays.equals(q.hash, wanted) || clock.getAsLong() - e.getValue() > ALIVE) continue;
            boolean better = best == null || (best.slow() == e.getKey().slow() ? e.getValue() > seen : best.slow());
            if (!better) continue;
            best = e.getKey();
            seen = e.getValue();
        }
        return best;
    }

    /** Fordert die naechsten fehlenden Stuecke an. */
    private void request() {
        Mesh.Link l = link(source);
        asked = clock.getAsLong();
        if (l == null) return;
        boolean silent = asked - progressed > 1500; // auf dem besten Weg kommt nichts: alle zugleich versuchen
        int first = 0, count = 0;
        while (first < got.length && got[first]) first++;
        while (first + count < got.length && !got[first + count] && count < (l.slow() ? SLOW : FAST)) count++;
        requested = count;
        byte[] b = ByteBuffer.allocate(22).putInt(MAGIC).put(REQUEST).put((byte) 0).putLong(ByteBuffer.wrap(wanted).getLong())
                .putInt(first).putInt(count).array();
        l.send(b);
        if (silent) for (Peer p : peers.values()) if (p == source || Arrays.equals(p.hash, wanted)) for (Mesh.Link other : p.links.keySet()) if (other != l) other.send(b);
    }

    private void fail(String why) {
        problem = why;
        source = null;
        buffer = null;
        got = null;
    }

    /** Alles, was kein Paket der eigenen Spielversion ist. */
    private void receive(byte[] data, int offset, int length, Mesh.Link from) {
        if (length < 6) return;
        ByteBuffer b = ByteBuffer.wrap(data, offset, length).slice();
        int magic = b.getInt();
        if (magic != MAGIC) {
            if (magic >>> 16 == MAGIC >>> 16 && strangers.size() < 50) strangers.put(from, clock.getAsLong());
            return;
        }
        byte type = b.get();
        b.get();
        try {
            if (type == HELLO) hello(b, from);
            else if (type == REQUEST) serve(b.getLong(), b.getInt(), b.getInt(), from);
            else if (type == DATA) store(b.getLong(), b.getInt(), b, from);
        } catch (BufferUnderflowException | IllegalArgumentException ignored) {
            // beschaedigt
        }
    }

    private void hello(ByteBuffer b, Mesh.Link from) {
        int who = b.getInt();
        if (who == id || peers.size() > 50 && !peers.containsKey(who)) return;
        int format = b.getInt(), theirCode = b.getInt(), size = b.getInt();
        byte[] hash = new byte[32];
        b.get(hash);
        int n = b.get() & 0xFF;
        if (n > 40) return;
        byte[] v = new byte[n];
        b.get(v);
        byte[] name = new byte[Math.min(96, b.remaining())];
        b.get(name);
        Peer p = peers.computeIfAbsent(who, Peer::new);
        p.format = format;
        p.code = theirCode;
        p.size = size > LIMIT ? 0 : size;
        p.hash = hash;
        p.version = new String(v, StandardCharsets.UTF_8);
        p.name = new String(name, StandardCharsets.UTF_8);
        p.seen = clock.getAsLong();
        if (theirCode < NEW_NAME) quaint = p.seen;
        p.links.put(from, p.seen);
        if (!from.slow() && heard.size() < 50) heard.put(from, p.seen);
    }

    private void serve(long key, int first, int count, Mesh.Link to) {
        byte[] apk = own;
        if (apk == null || key != ByteBuffer.wrap(ownHash).getLong() || first < 0) return;
        served = clock.getAsLong();
        for (int i = first; i < first + Math.min(count, FAST) && (long) i * CHUNK < apk.length; i++) {
            int at = i * CHUNK, n = Math.min(CHUNK, apk.length - at);
            to.send(ByteBuffer.allocate(18 + n).putInt(MAGIC).put(DATA).put((byte) 0).putLong(key).putInt(i).put(apk, at, n).array());
        }
    }

    private void store(long key, int i, ByteBuffer b, Mesh.Link from) {
        byte[] complete;
        Consumer<byte[]> then;
        synchronized (this) {
            if (source == null || key != ByteBuffer.wrap(wanted).getLong() || i < 0 || i >= got.length || got[i]) return;
            int at = i * CHUNK, n = Math.min(CHUNK, buffer.length - at);
            if (b.remaining() != n) return;
            b.get(buffer, at, n);
            got[i] = true;
            have++;
            progressed = asked = clock.getAsLong();
            source.seen = progressed;
            source.links.put(from, progressed);
            if (have < got.length) {
                if (--requested <= 0) request();
                return;
            }
            if (!Arrays.equals(sha(buffer), wanted)) {
                fail("Die Datei kam beschädigt an. Versuche es noch einmal.");
                return;
            }
            complete = buffer;
            then = done;
            source = null;
            buffer = null;
            got = null;
        }
        then.accept(complete);
    }

    /** Fuer die Diagnose. */
    String describe() {
        List<String> out = new ArrayList<>();
        for (Peer p : peers.values()) out.add(p.name + " " + p.version + (p.compatible() ? "" : " (andere Spielversion)"));
        if (stranger()) out.add("Gerät mit alter Version");
        return out.isEmpty() ? "keine" : String.join(", ", out);
    }
}
