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
 * Langsame Wege (Bluetooth) dienen nur dazu, sich zu finden und abzusprechen; Spiel und Sprache nehmen nur schnelle.
 */
final class Mesh {
    /** Weg zu einem direkten Nachbarn oder ein Rundruf. */
    interface Link {
        void send(byte[] data);
        boolean slow();
    }

    interface Listener { void received(int type, int origin, byte[] payload); }

    static final int JOINED = 1, WISH = 2, WITHOUT = 1 << 14; // Zustand: spielt mit / ist bereit / will nicht auf die warten, die nur per Bluetooth da sind
    static final int CHOICE = 2; // ab diesem Bit: gewaehlte Startitems, siehe Session.choose
    static final int KIND = 10; // ab diesem Bit: das gemeinsam gewaehlte Spiel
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
        volatile long sizes;
        /** Gewuenschtes Aussehen, siehe Looks, und seit wann das Geraet nach unserer Uhr online ist. */
        volatile int look;
        volatile long since = Long.MAX_VALUE;
        private volatile int device;
        /** Wi-Fi-Direct-Gruppe, in der es ist, und die, in der es niemanden hoert; siehe groupTag. */
        private volatile int host, bad;
        /** Kann es gerade eine Gruppe oeffnen? */
        private volatile boolean ready;
        private volatile int relays;
        /** Direkte Nachbarn, und welche davon ueber WLAN oder Wi-Fi Direct. */
        private volatile Set<Integer> neighbours = Collections.emptySet(), fast = Collections.emptySet();
        /** Alle Wege zu diesem Nachbarn und wann zuletzt etwas darueber kam. */
        private final Map<Link, Long> links = new ConcurrentHashMap<>();
        /** Zuletzt ueberhaupt gehoert, und zuletzt auf einem Weg, der zum Spielen taugt. */
        private volatile long seen, live;
        Node(int id) { this.id = id; }
        boolean joined() { return (status & JOINED) != 0; }
        int kind() { return status >> KIND & 15; }
        long sizes() { return sizes; }
        int choice() { return status >> CHOICE & 255; }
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
    /** Bleibt gleich, auch wenn die App neu geoeffnet wird und damit eine neue Kennung bekommt. */
    volatile int device;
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
    private volatile int status, game, revision, author;
    private volatile long sizes;
    private final LongSupplier clock;
    private final Map<Integer, Node> nodes = new ConcurrentHashMap<>();
    /** Abgemeldete Geraete: verspaetete Pakete duerfen sie nicht wieder auftauchen lassen. Kennungen gelten nur einmal. */
    private final Set<Integer> departed = ConcurrentHashMap.newKeySet();
    /** Kennungen, die dasselbe Geraet inzwischen durch eine neue ersetzt hat. */
    private final Map<Integer, Integer> successors = new ConcurrentHashMap<>();
    /** Zuletzt gesehene Kennung je Geraet. */
    private final Map<Integer, Integer> known = new ConcurrentHashMap<>();
    private int beaconSeq, stateSeq, inputSeq, chatSeq, voiceSeq;

    /** Gruppe von Wi-Fi Direct, in der dieses Geraet ist: Kennung dessen, der sie geoeffnet hat, COMMON ohne solche Absprache, 0 keine. */
    volatile int host;
    /** Kann dieses Geraet gerade eine Gruppe oeffnen? */
    volatile boolean ready = true;
    static final int COMMON = 1;
    /** Gastgeber, von dem hier nichts ankommt, obwohl die Gruppe steht; den Platz uebernimmt dann ein anderer. */
    private volatile int bad;
    private volatile long badSince;

    void avoid(int tag) {
        bad = tag;
        badSince = clock.getAsLong();
    }

    Mesh(int id, String name, LongSupplier clock) {
        this.id = id;
        setName(name);
        this.clock = clock;
        since = clock.getAsLong();
        device = id;
    }

    void setName(String n) { name = n.substring(0, Math.min(MAX_NAME, n.length())).trim(); }

    /** Liefert, ob sich etwas geaendert hat und die Kennung sofort neu verbreitet werden sollte. */
    boolean setStatus(int status, int game) { return setStatus(status, game, revision, author, sizes); }

    boolean setStatus(int status, int game, int revision, int author, long sizes) {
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

    /** Heutige Kennung dieses Geraets, falls es die App inzwischen neu geoeffnet hat, sonst dieselbe. */
    int successor(int nodeId) {
        for (int i = 0; i < 50 && successors.containsKey(nodeId); i++) nodeId = successors.get(nodeId);
        return nodeId;
    }

    /** Hat sich das Geraet abgemeldet, ist also nicht bloss gerade unerreichbar? */
    boolean departed(int nodeId) { return departed.contains(nodeId); }

    /** Wie lange kam von diesem Geraet nichts mehr auf einem Weg an, der zum Spielen taugt? */
    long silence(int nodeId) {
        Node n = nodes.get(nodeId);
        return n == null || n.live == 0 ? Long.MAX_VALUE : clock.getAsLong() - n.live;
    }

    /** Zahl der Geraete dazwischen, 0 bei direkter Verbindung. */
    int relays(Node n) { return link(n) != null ? 0 : n.relays; }

    /** Ist das Geraet schon direkt ueber WLAN erreichbar, und zwar in beide Richtungen? */
    boolean hasFastLink(int nodeId) {
        Node n = nodes.get(nodeId);
        return n != null && hears(n) && n.fast.contains(id);
    }

    /** Kommt von dort ueber WLAN etwas an? Ob es umgekehrt klappt, weiss nur das andere Geraet. */
    private boolean hears(Node n) {
        Link l = link(n);
        return l != null && !l.slow();
    }

    /** Alle, die ab diesem Geraet ohne Bluetooth zu erreichen sind, notfalls ueber andere; auch es selbst. */
    private Set<Integer> group(int from) {
        Set<Integer> out = new HashSet<>();
        List<Integer> open = new ArrayList<>();
        out.add(from);
        open.add(from);
        while (!open.isEmpty()) {
            int at = open.remove(open.size() - 1);
            Node n = nodes.get(at);
            for (Node o : nodes.values()) {
                boolean linked = at == id ? hasFastLink(o.id) : n != null && n.fast.contains(o.id) && o.fast.contains(at);
                if (linked && out.add(o.id)) open.add(o.id);
            }
            if (at != id && hasFastLink(at) && out.add(id)) open.add(id);
        }
        return out;
    }

    /** Laesst sich mit diesem Geraet spielen, also ohne Bluetooth? */
    boolean reaches(int nodeId) { return nodeId == id || group(id).contains(nodeId); }

    /** Hat jemand in seiner Runde Wi-Fi Direct offen, sodass man dazukommen kann? */
    private boolean joinable(Node n) {
        for (int i : group(n.id)) {
            Node o = nodes.get(i);
            if (o != null && o.host != 0 && o.host != bad) return true;
        }
        return false;
    }

    /** Oeffnet ein anderes Geraet, das ohnehin schon ueber WLAN erreichbar ist, die Gruppe fuer alle ausserhalb? */
    boolean served() {
        int tag = groupTag();
        if (tag == id) return false;
        for (int i : group(id)) {
            Node n = nodes.get(i);
            if (n != null && (i == tag || n.host == tag)) return true;
        }
        return false;
    }

    /** Kleinste Kennung darunter, die eine Gruppe oeffnen kann und nicht gemieden wird; 0 ohne. */
    private int least(Collection<Integer> ids, Set<Integer> without) {
        int best = 0;
        for (int i : ids) {
            Node n = nodes.get(i);
            if (without.contains(i) || !(i == id ? ready : n != null && n.ready)) continue;
            if (best == 0 || i < best) best = i;
        }
        return best;
    }

    /** Gibt es daneben eine zweite Gruppe, der sich unsere anschliessen soll? Die mit der kleinsten Kennung bleibt. */
    boolean shouldMove() {
        Set<Integer> own = group(id);
        int least = Collections.min(own);
        for (Node n : nodes.values()) if (!own.contains(n.id) && n.joined() && joinable(n) && group(n.id).size() > 1 && Collections.min(group(n.id)) < least) return true;
        return false;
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
            found &= n.fast.contains(id);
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

    /** Hat es, wenn Bluetooth-Nachbarn da sind, die kleinste Kennung aller bekannten? Null ohne solche. Wer schon eine Gruppe hat, geht vor. */
    Boolean isFirstOfSlowGroup() {
        boolean any = false;
        for (Node n : nodes.values()) for (Map.Entry<Link, Long> e : n.links.entrySet()) any |= e.getKey().slow() && clock.getAsLong() - e.getValue() < LINK_TIMEOUT && !hasFastLink(n.id);
        return any ? groupTag() == id : null;
    }

    /**
     * Welche Gruppe von Wi-Fi Direct alle benutzen sollen, die sich ueber Bluetooth gefunden haben. Sie heisst nach ihrem Gastgeber:
     * So landet niemand in einer verwaisten Gruppe. Es gilt die schon belebte mit der kleinsten Kennung, sonst eine leere, sonst oeffnet die kleinste.
     */
    int groupTag() {
        long now = clock.getAsLong();
        if (bad != 0 && now - badSince > 90_000) bad = 0;
        Set<Integer> out = new HashSet<>();
        if (bad != 0) out.add(bad);
        for (Node n : nodes.values()) if (n.bad != 0) out.add(n.bad);
        int key = 0, tag = 0;
        List<Integer> all = new ArrayList<>(nodes.keySet()), empty = new ArrayList<>();
        all.add(id);
        for (int i : all) {
            Set<Integer> group = group(i);
            if (group.size() < 2) continue;
            int k = Collections.min(group), t = 0;
            for (int m : group) {
                int h = m == id ? host : nodes.containsKey(m) ? nodes.get(m).host : 0;
                if (h != 0 && !out.contains(h)) t = h;
            }
            if (t == 0) t = least(group, out);
            if (t == 0 || tag != 0 && k >= key) continue;
            key = k;
            tag = t;
        }
        if (tag != 0) return tag;
        for (int i : all) if (i == id ? host == id : nodes.containsKey(i) && nodes.get(i).host == i) empty.add(i);
        if ((tag = least(empty, out)) == 0 && (tag = least(all, out)) == 0) tag = least(all, Collections.emptySet());
        return tag == 0 ? Collections.min(all) : tag;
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
        int fast = 0;
        for (Node n : nodes.values()) {
            Link l = link(n);
            if (l == null) continue;
            if (!hears(n)) ids.add(n.id);
            else ids.add(fast++, n.id); // die schnellen zuerst
        }
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        ByteBuffer b = ByteBuffer.allocate(47 + ids.size() * 4 + n.length).put((byte) ids.size()).put((byte) fast);
        for (int i : ids) b.putInt(i);
        emit(Packet.BEACON, b.putInt(status).putInt(game).putInt(revision).putInt(author).putLong(sizes).putInt(look).putInt((int) (now - since)).putInt(device).putInt(host).putInt(bad).put((byte) (ready ? 1 : 0)).put(n).array(), announce);
    }

    synchronized void bye(Collection<? extends Link> announce) { emit(Packet.BYE, new byte[0], announce); }

    /** Spielstand oder Eingaben an alle Geraete. */
    synchronized void broadcast(int type, byte[] payload) {
        Packet p = own(type, type == Packet.STATE ? stateSeq++ : type == Packet.CHAT ? chatSeq++ : type == Packet.VOICE ? voiceSeq++ : inputSeq++, payload);
        for (Node n : nodes.values()) reply(p, n);
    }

    private void reply(Packet p, Node n) {
        Link l = link(n);
        if (l == null || Packet.live(p.type) && l.slow()) return;
        l.send(p.encode());
        // Kommt drueben ueber WLAN nichts an, hilft Bluetooth aus
        if (!l.slow() && !Packet.live(p.type) && !n.fast.contains(id)) for (Link other : n.links.keySet()) if (other.slow()) other.send(p.encode());
        // Im Spiel kommt staendig etwas an. Bleibt es auf dem besten Weg still, alle Wege zugleich nutzen,
        // statt auf einem toten zu warten; doppelt Eintreffendes wird ohnehin verworfen
        Long heard = n.links.get(l);
        if (playing && heard != null && clock.getAsLong() - heard > QUIET)
            for (Link other : n.links.keySet()) if (other != l && !(Packet.live(p.type) && other.slow())) other.send(p.encode());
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
        if (!from.slow()) via.live = now;
        if (p.origin == id || departed.contains(p.origin)) return;
        Node origin = node(p.origin);
        if (origin == null) return;
        Window w = p.type == Packet.STATE ? origin.states : p.type == Packet.INPUT ? origin.inputs : p.type == Packet.CHAT ? origin.chats : p.type == Packet.VOICE ? origin.voices : origin.beacons;
        if (!w.accept(p.seq)) return;
        origin.seen = now;
        if (Packet.live(p.type) || !playing && reaches(origin.id)) origin.live = now;
        origin.relays = Packet.MAX_TTL - p.ttl;
        if (p.type == Packet.BEACON) readBeacon(origin, p.payload);
        else if (p.type == Packet.CHAT || p.type == Packet.VOICE) {
            Listener t = p.type == Packet.CHAT ? talk : voice;
            if (t != null) t.received(p.type, p.origin, p.payload);
        } else if (p.type != Packet.BYE && listener != null) listener.received(p.type, p.origin, p.payload);
        if (p.ttl > 1) forward(p, via);
        if (p.type == Packet.BYE) {
            depart(p.origin);
        }
    }

    private void depart(int nodeId) {
        nodes.remove(nodeId);
        if (departed.size() > 500) departed.clear();
        departed.add(nodeId);
    }

    private void forward(Packet p, Node via) {
        p.ttl--;
        p.via = id;
        for (Node n : nodes.values()) if (n.id != p.origin && !covered(n, via, Packet.live(p.type))) reply(p, n);
    }

    /** Hat n ein Paket von via schon selbst bekommen? */
    private static boolean covered(Node n, Node via, boolean live) {
        return n == via || (live ? via.fast : via.neighbours).contains(n.id) && (live ? n.fast : n.neighbours).contains(via.id);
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
        if (payload.length == 0 || payload[0] < 0 || payload.length < 47 + payload[0] * 4) return;
        ByteBuffer b = ByteBuffer.wrap(payload);
        Set<Integer> ids = new HashSet<>(), fast = new HashSet<>();
        int all = b.get(), quick = b.get();
        for (int i = 0; i < all; i++) {
            int other = b.getInt();
            ids.add(other);
            if (i < quick) fast.add(other);
        }
        n.neighbours = ids;
        n.fast = fast;
        n.status = b.getInt();
        n.game = b.getInt();
        n.revision = b.getInt();
        n.author = b.getInt();
        n.sizes = b.getLong();
        n.look = b.getInt();
        // Laufzeiten schwanken; die Reihenfolge soll deshalb nicht hin und her springen
        long since = clock.getAsLong() - Math.max(0, b.getInt());
        if (Math.abs(since - n.since) > 5000) n.since = since;
        n.device = b.getInt();
        n.host = b.getInt();
        n.bad = b.getInt();
        n.ready = b.get() != 0;
        String s = new String(payload, b.position(), Math.min(96, b.remaining()), StandardCharsets.UTF_8);
        if (!s.isEmpty()) n.name = s;
        // Dasselbe Geraet mit neuer Kennung: Die alte verschwindet sofort, auch wenn sie schon eine Weile verstummt war, sonst waere es doppelt da
        Integer old = known.put(n.device, n.id);
        if (old == null || old == n.id) return;
        if (successors.size() > 500) successors.clear();
        successors.put(old, n.id);
        depart(old);
    }
}
