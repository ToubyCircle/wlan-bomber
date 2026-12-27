package de.wlanbomber;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * Mesh aus WLAN-Funk: Jedes Geraet ist zugleich Relais. Pakete werden an direkte Nachbarn weitergereicht,
 * die der vorige Absender nicht selbst erreicht; doppelt eintreffende werden verworfen.
 */
final class Mesh {
    /** Weg zu einem direkten Nachbarn oder ein Rundruf. */
    interface Link {
        void send(byte[] data);
        boolean slow();
    }

    interface Listener { void received(int type, int origin, byte[] payload); }

    static final int JOINED = 1, WISH = 2; // Zustand: spielt mit / ist bereit
    static final int CHOICE = 2; // ab diesem Bit: gewaehlte Startitems, siehe Session.choose
    static final int KIND = 8; // ab diesem Bit: das gemeinsam gewaehlte Spiel
    private static final int MAX_NODES = 32;
    private static final long NODE_TIMEOUT = 9000, LINK_TIMEOUT = 5000, QUIET = 250;

    static final class Node {
        final int id;
        private final Window beacons = new Window(), states = new Window(), inputs = new Window(), chats = new Window(), voices = new Window();
        volatile String name = "Gerät";
        volatile int status, game;
        /** Stand der Auswahl: Die hoechste Nummer gilt fuer alle, bei Gleichstand die groessere Kennung dessen, der sie traf. */
        volatile int revision, author;
        /** Rest der Auswahl: Spielerzahlen und was in der Party fehlt, siehe Game.sizes. */
        volatile int sizes;
        /** Gewuenschtes Aussehen, siehe Looks, und seit wann das Geraet nach unserer Uhr online ist. */
        volatile int look;
        volatile long since = Long.MAX_VALUE;
        private volatile int relays;
        private volatile Set<Integer> neighbours = Collections.emptySet();
        /** Alle Wege zu diesem Nachbarn und wann zuletzt etwas darueber kam. */
        private final Map<Link, Long> links = new ConcurrentHashMap<>();
        private volatile long seen;
        Node(int id) { this.id = id; }
        boolean joined() { return (status & JOINED) != 0; }
        int kind() { return status >> KIND & 7; }
        int sizes() { return sizes; }
        int choice() { return status >> CHOICE & 63; }
        boolean wishes() { return (status & WISH) != 0; }
    }

    /** Merkt sich die letzten 64 Laufnummern, um Doppelte zu erkennen. */
    private static final class Window {
        private int max;
        private long bits;
        boolean accept(int seq) {
            int ahead = seq - max;
            if (bits == 0 || ahead >= 64) bits = 1;
            else if (ahead > 0) bits = bits << ahead | 1;
            else if (ahead > -64 && (bits >>> -ahead & 1) == 0) {
                bits |= 1L << -ahead;
                return true;
            } else return false;
            max = seq;
            return true;
        }
    }

    final int id;
    static final int MAX_NAME = 16;
    volatile String name;
    /** Eigenes gewuenschtes Aussehen und seit wann die App offen ist. */
    volatile int look;
    volatile long since;
    volatile Listener listener;
    /** Erhaelt Nachrichten, getrennt vom Spiel. */
    volatile Listener talk;
    /** Erhaelt Sprache. */
    volatile Listener voice;
    /** Erhaelt alles, was kein Paket dieser Spielversion ist. */
    interface Others { void received(byte[] data, int offset, int length, Link from); }
    volatile Others others;
    /** Verbindungen werden fuer ein Update gebraucht, auch ohne gemeinsames Spiel. */
    volatile boolean updating;
    volatile boolean playing;
    /** Solange eine Partie ungestoert laeuft, ruht jede Suche. Fehlt jemand, wird neu gesucht. */
    volatile boolean calm;
    private volatile int status, game, revision, author, sizes;
    private final LongSupplier clock;
    private final Map<Integer, Node> nodes = new ConcurrentHashMap<>();
    /** Abgemeldete Geraete: verspaetete Pakete duerfen sie nicht wieder auftauchen lassen. Kennungen gelten nur einmal. */
    private final Set<Integer> departed = ConcurrentHashMap.newKeySet();
    private int beaconSeq, stateSeq, inputSeq, chatSeq, voiceSeq;

    Mesh(int id, String name, LongSupplier clock) {
        this.id = id;
        setName(name);
        this.clock = clock;
        since = clock.getAsLong();
    }

    void setName(String n) { name = n.substring(0, Math.min(MAX_NAME, n.length())).trim(); }

    /** Liefert, ob sich etwas geaendert hat und die Kennung sofort neu verbreitet werden sollte. */
    boolean setStatus(int status, int game) { return setStatus(status, game, revision, author, sizes); }

    boolean setStatus(int status, int game, int revision, int author, int sizes) {
        if (this.status == status && this.game == game && this.revision == revision && this.author == author && this.sizes == sizes) return false;
        this.sizes = sizes;
        this.revision = revision;
        this.author = author;
        this.status = status;
        this.game = game;
        return true;
    }

    List<Node> all() { return new ArrayList<>(nodes.values()); }

    Node find(int nodeId) { return nodes.get(nodeId); }

    /** Hat sich das Geraet abgemeldet, ist also nicht bloss gerade unerreichbar? */
    boolean departed(int nodeId) { return departed.contains(nodeId); }

    /** Wie lange kam von diesem Geraet nichts mehr an? */
    long silence(int nodeId) {
        Node n = nodes.get(nodeId);
        return n == null ? Long.MAX_VALUE : clock.getAsLong() - n.seen;
    }

    /** Zahl der Geraete dazwischen, 0 bei direkter Verbindung. */
    int relays(Node n) { return link(n) != null ? 0 : n.relays; }

    /** Ist das Geraet schon direkt ueber WLAN erreichbar? */
    boolean hasFastLink(int nodeId) {
        Node n = nodes.get(nodeId);
        Link l = n == null ? null : link(n);
        return l != null && !l.slow();
    }

    boolean hasAnyFastLink() {
        for (Node n : nodes.values()) if (hasFastLink(n.id)) return true;
        return false;
    }

    /** Ist jedes bekannte Geraet direkt ueber einen Weg dieser Art erreichbar? */
    boolean allReachedBy(Predicate<Link> kind) {
        long now = clock.getAsLong();
        for (Node n : nodes.values()) {
            boolean found = false;
            for (Map.Entry<Link, Long> e : n.links.entrySet()) found |= now - e.getValue() < LINK_TIMEOUT && kind.test(e.getKey());
            if (!found) return false;
        }
        return !nodes.isEmpty();
    }

    /** Wege zu einem Geraet und wie lange dort nichts mehr ankam, fuer die Diagnose. */
    String ways(Node n, Function<Link, String> names) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<Link, Long> e : n.links.entrySet())
            b.append(b.length() == 0 ? "" : ", ").append(names.apply(e.getKey())).append(" vor ").append(clock.getAsLong() - e.getValue()).append(" ms");
        return b.length() == 0 ? "nur über Relais" : b.toString();
    }

    /** Hat dieses Geraet unter allen direkt ueber WLAN verbundenen die kleinste Kennung? */
    boolean isFirstOfFastGroup() {
        for (Node n : nodes.values()) if (hasFastLink(n.id) && n.id < id) return false;
        return true;
    }

    /** Dasselbe fuer Bluetooth-Nachbarn; null, wenn es keine gibt. */
    Boolean isFirstOfSlowGroup() {
        Boolean first = null;
        for (Node n : nodes.values()) {
            Link l = link(n);
            if (l != null && l.slow()) first = !Boolean.FALSE.equals(first) && id < n.id;
        }
        return first;
    }

    private Link link(Node n) {
        long now = clock.getAsLong(), best = 0;
        Link out = null;
        for (Map.Entry<Link, Long> e : n.links.entrySet()) {
            long age = now - e.getValue();
            if (age >= LINK_TIMEOUT) continue;
            boolean better = out == null || (out.slow() == e.getKey().slow() ? age < best : out.slow());
            if (!better) continue;
            out = e.getKey();
            best = age;
        }
        return out;
    }

    /** Der beste Weg zu jedem direkten Nachbarn. */
    List<Link> direct() {
        List<Link> out = new ArrayList<>();
        for (Node n : nodes.values()) {
            Link l = link(n);
            if (l != null) out.add(l);
        }
        return out;
    }

    // ---- Senden ----

    /** Etwa einmal pro Sekunde: eigene Kennung ueber alle Wege verbreiten. */
    synchronized void tick(Collection<? extends Link> announce) {
        long now = clock.getAsLong();
        nodes.values().removeIf(n -> now - n.seen > NODE_TIMEOUT);
        for (Node n : nodes.values()) n.links.values().removeIf(t -> now - t >= LINK_TIMEOUT);
        List<Integer> ids = new ArrayList<>();
        for (Node n : nodes.values()) if (link(n) != null) ids.add(n.id);
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        ByteBuffer b = ByteBuffer.allocate(29 + ids.size() * 4 + n.length).put((byte) ids.size());
        for (int i : ids) b.putInt(i);
        emit(Packet.BEACON, b.putInt(status).putInt(game).putInt(revision).putInt(author).putInt(sizes).putInt(look).putInt((int) (now - since)).put(n).array(), announce);
    }

    synchronized void bye(Collection<? extends Link> announce) { emit(Packet.BYE, new byte[0], announce); }

    /** Spielstand oder Eingaben an alle Geraete. */
    synchronized void broadcast(int type, byte[] payload) {
        Packet p = own(type, type == Packet.STATE ? stateSeq++ : type == Packet.CHAT ? chatSeq++ : type == Packet.VOICE ? voiceSeq++ : inputSeq++, payload);
        for (Node n : nodes.values()) reply(p, n);
    }

    private void reply(Packet p, Node n) {
        Link l = link(n);
        if (l == null) return;
        l.send(p.encode());
        // Im Spiel kommt staendig etwas an. Bleibt es auf dem besten Weg still, alle Wege zugleich nutzen,
        // statt auf einem toten zu warten; doppelt Eintreffendes wird ohnehin verworfen
        Long heard = n.links.get(l);
        if (playing && heard != null && clock.getAsLong() - heard > QUIET)
            for (Link other : n.links.keySet()) if (other != l) other.send(p.encode());
    }

    private Packet own(int type, int seq, byte[] payload) {
        Packet p = new Packet();
        p.type = type;
        p.ttl = Packet.MAX_TTL;
        p.origin = p.via = id;
        p.seq = seq;
        p.payload = payload;
        return p;
    }

    private void emit(int type, byte[] payload, Collection<? extends Link> announce) {
        Packet p = own(type, beaconSeq++, payload);
        for (Link l : announce) l.send(p.encode());
        for (Node n : nodes.values()) {
            Link l = link(n);
            if (l != null && !announce.contains(l)) l.send(p.encode()); // falls das Netz Rundrufe verschluckt
        }
    }

    // ---- Empfangen und Weiterleiten ----

    /** Liefert, ob das Paket von einem anderen Geraet mit dieser App stammt. */
    boolean receive(byte[] data, int offset, int length, Link from) {
        Packet p = Packet.decode(data, offset, length);
        if (p == null) {
            Others o = others;
            if (o != null) o.received(data, offset, length, from);
            return false;
        }
        if (p.via == id) return false;
        synchronized (this) {
            if (!departed.contains(p.via)) process(p, from);
        }
        return true;
    }

    private void process(Packet p, Link from) {
        long now = clock.getAsLong();
        Node via = node(p.via);
        if (via == null) return;
        via.links.put(from, now);
        via.seen = now;
        if (p.origin == id || departed.contains(p.origin)) return;
        Node origin = node(p.origin);
        if (origin == null) return;
        Window w = p.type == Packet.STATE ? origin.states : p.type == Packet.INPUT ? origin.inputs : p.type == Packet.CHAT ? origin.chats : p.type == Packet.VOICE ? origin.voices : origin.beacons;
        if (!w.accept(p.seq)) return;
        origin.seen = now;
        origin.relays = Packet.MAX_TTL - p.ttl;
        if (p.type == Packet.BEACON) readBeacon(origin, p.payload);
        else if (p.type == Packet.CHAT || p.type == Packet.VOICE) {
            Listener t = p.type == Packet.CHAT ? talk : voice;
            if (t != null) t.received(p.type, p.origin, p.payload);
        } else if (p.type != Packet.BYE && listener != null) listener.received(p.type, p.origin, p.payload);
        if (p.ttl > 1) forward(p, via);
        if (p.type == Packet.BYE) {
            nodes.remove(p.origin);
            if (departed.size() > 500) departed.clear();
            departed.add(p.origin);
        }
    }

    private void forward(Packet p, Node via) {
        p.ttl--;
        p.via = id;
        for (Node n : nodes.values()) if (n.id != p.origin && !covered(n, via)) reply(p, n);
    }

    /** Hat n ein Paket von via schon selbst bekommen? */
    private static boolean covered(Node n, Node via) {
        return n == via || via.neighbours.contains(n.id) && n.neighbours.contains(via.id);
    }

    private Node node(int nodeId) {
        Node n = nodes.get(nodeId);
        if (n == null && nodes.size() < MAX_NODES) {
            n = new Node(nodeId);
            n.seen = clock.getAsLong();
            nodes.put(nodeId, n);
        }
        return n;
    }

    private void readBeacon(Node n, byte[] payload) {
        if (payload.length == 0 || payload[0] < 0 || payload.length < 29 + payload[0] * 4) return;
        ByteBuffer b = ByteBuffer.wrap(payload);
        Set<Integer> ids = new HashSet<>();
        for (int i = b.get(); i > 0; i--) ids.add(b.getInt());
        n.neighbours = ids;
        n.status = b.getInt();
        n.game = b.getInt();
        n.revision = b.getInt();
        n.author = b.getInt();
        n.sizes = b.getInt();
        n.look = b.getInt();
        // Laufzeiten schwanken; die Reihenfolge soll deshalb nicht hin und her springen
        long since = clock.getAsLong() - Math.max(0, b.getInt());
        if (Math.abs(since - n.since) > 5000) n.since = since;
        String s = new String(payload, b.position(), Math.min(96, b.remaining()), StandardCharsets.UTF_8);
        if (!s.isEmpty()) n.name = s;
    }
}
