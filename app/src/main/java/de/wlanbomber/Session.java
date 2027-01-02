package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongSupplier;

/**
 * Ein gemeinsames Spiel ohne festen Server. Ein Geraet fuehrt es (host) und schickt 30-mal pro Sekunde den ganzen Stand;
 * die anderen schicken ihre Eingaben. Die eigene Figur laeuft sofort los und wird mit dem Stand abgeglichen.
 * Faellt das fuehrende Geraet aus, uebernimmt ein anderer Mitspieler.
 */
final class Session {
    /** Ohne Nachricht: nach FREEZE steht die eigene Figur, nach SILENT pausiert das Spiel, bis alle zurueck sind. */
    private static final int FREEZE = 500, SILENT = 1500, TAKEOVER = 3000, SEARCH = 2500,
            OVER = 180_000, HOLD = 2 * Game.RATE, MAX_PENDING = 40;

    /** Was gerade zu sehen ist; wird nach der Veroeffentlichung nicht mehr geaendert. */
    static final class View {
        final Game world;
        final int slot;      // eigene Figur oder -1 beim Zuschauen
        final String[] names;
        final boolean stalled; // vom fuehrenden Geraet kommt gerade nichts
        final String absent;   // auf wen gewartet wird, sonst null
        final boolean canGoOn; // sind genug da, um ohne ihn weiterzuspielen?
        final boolean solo;    // nur gegen den Computer: Dann darf man anhalten
        final boolean halted;  // hier angehalten; absent ist dann ebenfalls gesetzt
        /** Steht gross im Bild, solange gewartet wird. */
        String reason() { return halted ? "Es geht erst weiter, wenn du willst" : "Warte auf " + absent + " …" + (canGoOn ? "" : " Beenden über „Menü“."); }
        /** Dasselbe fuer Vorleseprogramme, leer ohne Pause. */
        String pause() { return absent == null ? "" : halted ? "Pause, " : "Pause, warte auf " + absent + ", "; }
        /** Name auf diesem Platz, ob Mitspieler oder Computergegner. */
        String name(int s) {
            if (world.seats()[s] == null) return world.nickname(s);
            return names[s] == null ? "Gerät" : names[s];
        }

        View(Game world, int slot, String[] names, boolean stalled) { this(world, slot, names, stalled, null, false); }
        View(Game world, int slot, String[] names, boolean stalled, String absent, boolean canGoOn) { this(world, slot, names, stalled, absent, canGoOn, false, false); }
        View(Game world, int slot, String[] names, boolean stalled, String absent, boolean canGoOn, boolean solo, boolean halted) {
            this.solo = solo;
            this.halted = halted;
            this.absent = absent;
            this.canGoOn = canGoOn;
            this.stalled = stalled;
            this.world = world;
            this.slot = slot;
            this.names = names;
        }
    }

    private static final class Message {
        final int type, origin;
        final byte[] payload;
        Message(int type, int origin, byte[] payload) {
            this.type = type;
            this.origin = origin;
            this.payload = payload;
        }
    }

    final Mesh mesh;
    /** Spielfeld, solange eines laeuft, sonst null. */
    volatile View view;
    /** Warum die letzte Partie endete, falls das eine Erklaerung braucht, sonst leer. */
    volatile String notice = "";
    private final LongSupplier clock;
    private final Random random;
    /** Empfangen wird in anderen Threads; verarbeitet wird alles in step(). */
    private final Queue<Message> inbox = new ConcurrentLinkedQueue<>();
    private volatile boolean joined = true, goOn, halted;
    private int pressed;
    private volatile int direction, tapped, choice;
    /** So lange wird auf die gewartet, die noch nicht bereit sind. */
    long patience = 10_000;
    /** Gemeinsame Auswahl aller Geraete im Menue: Spiel, Spielerzahlen, laufende Nummer und wer sie zuletzt geaendert hat. */
    private volatile int kind, revision, author;
    private volatile long sizes;
    private volatile boolean ready, without;
    /** Auf wessen WLAN-Verbindung der Start wartet, sonst null. */
    private volatile String held;
    private volatile long readySince = -1;

    private final Map<Integer, Long> gaps = new HashMap<>();
    private final List<String> outages = new ArrayList<>();
    private final List<Long> outageTimes = new ArrayList<>();
    Game world; // nur fuer die Tests nicht privat
    /** Stand nach der letzten Runde, auch wenn seither das Menue zu sehen war: Krone und Pechvoegel gelten im naechsten Spiel weiter. */
    private Game last;
    private int host;
    private long heard, waitingSince, leaderlessSince;
    private boolean stalled;
    private int seq;
    private final Deque<int[]> pending = new ArrayDeque<>();
    @SuppressWarnings({"unchecked", "rawtypes"})
    private final Deque<int[]>[] queues = new Deque[Game.SLOTS];
    private final int[] queued = new int[Game.SLOTS];
    private final String[] names = new String[Game.SLOTS];

    Session(Mesh mesh, LongSupplier clock, Random random) {
        this.mesh = mesh;
        this.clock = clock;
        this.random = random;
        for (int s = 0; s < queues.length; s++) queues[s] = new ArrayDeque<>();
        mesh.listener = (type, origin, payload) -> {
            if (inbox.size() < 1000) inbox.add(new Message(type, origin, payload));
        };
    }

    // ---- Bedienung, aus jedem Thread ----

    /** dir zuerst; geht es dort nicht weiter, dann second. */
    void steer(int dir, int second) {
        direction = dir | second << World.SECOND;
        if (dir != World.NONE) tapped = direction; // auch kurzes Antippen zwischen zwei Schritten zaehlt
    }

    /** Dauerhaft gehaltene Tasten eines Spiels, dessen Eingaben keine Richtungen sind. */
    void hold(int bits) {
        direction = bits;
        tapped = 0;
    }

    /** Einmaliger Tastendruck. */
    void press(int bits) { synchronized (this) { pressed |= bits; } }

    private volatile byte[] mail;
    /** Was fuer eine Eingabe zu viel ist, etwa eine Zeichnung; geht mit jedem Schritt mit, bis es ersetzt wird. Der Empfaenger muss Wiederholungen und Luecken vertragen. */
    void mail(byte[] data) { mail = data; }

    void detonate() { press(World.DETONATE); }

    void dropBomb() { press(World.DROP); }

    /** Zuletzt hier benutzte Auswahl; gilt nur, solange niemand in der Naehe eine neuere hat. */
    synchronized void setup(int kind, long sizes) {
        this.kind = kind;
        this.sizes = sizes;
    }

    /** Neue Auswahl fuer alle: Spiel (oder Game.PARTY) und Spielerzahlen, je Spiel vier Bit. Wer schon bereit war, muss es noch einmal sagen. */
    synchronized void select(int kind, long sizes) {
        if (kind == this.kind && sizes == this.sizes) return;
        int newest = revision;
        for (Mesh.Node n : mesh.all()) newest = Math.max(newest, n.revision);
        this.kind = kind;
        this.sizes = sizes;
        revision = newest + 1;
        author = mesh.id;
        ready = false;
    }

    int kind() { return kind; }
    long sizes() { return sizes; }

    /** Uebernimmt eine neuere Auswahl von den anderen. */
    private synchronized void adopt() {
        for (Mesh.Node n : mesh.all()) {
            if (n.author == 0 || n.revision < revision || n.revision == revision && n.author <= author || n.kind() > Game.PARTY) continue;
            if (n.kind() != kind || n.sizes() != sizes) ready = false;
            kind = n.kind();
            sizes = n.sizes();
            revision = n.revision;
            author = n.author;
        }
    }

    /** Sind alle bereit, geht es los, spaetestens aber, wenn die Geduld mit dem Rest zu Ende ist. */
    void setReady(boolean r) {
        if (r) notice = "";
        ready = r;
        without = false;
    }

    boolean isReady() { return ready; }

    /** Alle waeren bereit, aber dieses Geraet ist bisher nur ueber Bluetooth zu erreichen; sonst null. */
    String held() { return held; }

    /** Ohne die starten, die nur ueber Bluetooth da sind. */
    void startWithout() { without = true; }

    boolean isReady(Mesh.Node n) { return n.joined() && n.game == 0 && n.wishes() && n.revision == revision && n.author == author; }

    /** Sekunden bis zum Start, -1 solange niemand bereit ist. */
    int countdown() {
        long since = readySince;
        return since < 0 ? -1 : (int) Math.max(0, (patience - (clock.getAsLong() - since) + 999) / 1000);
    }

    /** Auswaehlen und bereit sein in einem. */
    void start(int kind) { start(kind, 0); }

    void start(int kind, long sizes) {
        select(kind, sizes);
        setReady(true);
    }

    /** Antippen eines Startitems: waehlt es oder nimmt es zurueck. choice enthaelt bis zu zwei Nummern (World.GIFTS oder Pfeilart). */
    void choose(int number) {
        View v = view;
        int allowed = v == null ? 0 : v.world.picks(v.slot), first = choice & 15, second = choice >> 4;
        if (allowed == 0) return;
        if (allowed == 1) choice = number;
        else if (number == first) choice = second;
        else if (number == second) choice = first;
        else choice = first == 0 ? number : second == 0 ? first | number << 4 : second | number << 4; // das aeltere weicht
    }

    /** Nicht laenger auf Fehlende warten. */
    void goOn() { goOn = true; }

    /** Haelt das Spiel an oder laesst es weitergehen. Wirkt nur, solange niemand ausser dem Computer mitspielt. */
    void halt(boolean on) { halted = on; }

    /** Spielt ausser diesem Geraet nur der Computer? */
    private boolean solo() {
        if (world == null || host != mesh.id || world.slotOf(mesh.id) < 0) return false;
        return !populated();
    }

    /** Ist ausser diesem Geraet noch jemand im Spiel? Wer nur nicht zu hoeren ist, zaehlt mit. */
    private boolean populated() {
        for (Game.Seat p : world.seats()) if (p != null && p.id != mesh.id && !p.left && !gone(p.id)) return true;
        return false;
    }

    /** Das Spiel gegen den Computer zum Aufheben, sonst null. Aus jedem Thread. */
    byte[] save() {
        View v = view;
        if (v == null || !v.solo || v.world instanceof Sketch) return null; // allein ist die Malpost ohnehin vorbei
        byte[] state = v.world.encode();
        return ByteBuffer.allocate(1 + state.length).put((byte) v.slot).put(state).array();
    }

    /** Setzt ein aufgehobenes Spiel angehalten fort; nur vor dem ersten Schritt aufrufen. Liefert, ob das ging. */
    boolean resume(byte[] saved) {
        Game g = saved == null || saved.length < 2 ? null : Game.decode(Arrays.copyOfRange(saved, 1, saved.length));
        int slot = saved == null || saved.length < 2 ? -1 : saved[0];
        if (g == null || slot < 0 || slot >= Game.SLOTS || g.seats()[slot] == null) return false;
        for (int s = 0; s < Game.SLOTS; s++) if (s != slot && g.seats()[s] != null) g.seats()[s].left = true; // war schon gegangen
        g.seats()[slot].id = mesh.id; // nach jedem Oeffnen der App eine neue
        g.seats()[slot].ack = 0;
        world = g;
        takeOver();
        halted = true;
        rest();
        publish();
        return true;
    }

    void setJoined(boolean j) {
        joined = j;
        ready = false;
    }

    boolean isJoined() { return joined; }

    /** Wie viele koennten jetzt miteinander starten, mit diesem Geraet? */
    int ready() { return candidates(0).size(); }

    // ---- Ablauf ----

    /** 30-mal pro Sekunde aufrufen. Liefert, ob die Kennung sofort neu verbreitet werden sollte. */
    boolean step() {
        long now = clock.getAsLong();
        for (Message m; (m = inbox.poll()) != null; ) {
            if (!joined || halted) continue;
            if (m.type == Packet.STATE) state(m.origin, m.payload, now);
            else inputs(m.origin, m.payload);
        }
        if (!joined) world = null;
        adopt();
        if (halted && !solo()) halted = false;
        if (world == null) maybeStart(now);
        if (world != null) {
            ready = without = false;
            held = null;
            readySince = -1;
            notice = "";
            int held = direction, input;
            synchronized (this) {
                input = (held != 0 ? held : tapped) | pressed;
                pressed = 0;
            }
            tapped = 0;
            if (halted) rest();
            else if (host == mesh.id) lead(input, now);
            else follow(input, now);
        }
        publish();
        mesh.playing = world != null && !halted;
        mesh.calm = watch(now);
        // Im Spiel bedeutet dasselbe Zeichen: ohne die Fehlenden weiter
        boolean wish = joined && (world == null ? ready : goOn);
        if (world == null || world.phase != Game.END) choice = 0;
        synchronized (this) {
            // Wer angehalten hat, ist fuer die anderen nicht da: Sie sollen ohne ihn spielen koennen
            return mesh.setStatus((joined && !halted ? Mesh.JOINED : 0) | choice << Mesh.CHOICE | (wish ? Mesh.WISH : 0) | (without ? Mesh.WITHOUT : 0) | kind << Mesh.KIND, world == null || halted ? 0 : world.game,
                    revision, author == 0 ? mesh.id : author, sizes);
        }
    }

    /** Fuehrt Buch ueber Aussetzer; liefert, ob alle Mitspieler zu hoeren sind oder es erst seit kurzem nicht sind. */
    private boolean watch(long now) {
        if (world == null) {
            gaps.clear();
            return false;
        }
        boolean calm = true;
        for (Game.Seat p : world.seats()) {
            if (p == null || p.id == mesh.id) continue;
            long silence = p.left || gone(p.id) ? 0 : mesh.silence(p.id);
            Long since = gaps.get(p.id);
            if (silence > FREEZE && since == null) gaps.put(p.id, now - Math.min(silence, 60_000));
            else if (silence <= FREEZE && since != null) {
                gaps.remove(p.id);
                Mesh.Node n = mesh.find(p.id);
                synchronized (outages) {
                    if (outages.size() >= 12) outages.remove(0);
                    outages.add((n == null ? "Gerät" : n.name) + " " + (now - since) + " ms still, vor");
                    outageTimes.add(now);
                    if (outageTimes.size() > outages.size()) outageTimes.remove(0);
                }
            }
            if (silence > SEARCH) calm = false;
        }
        return calm;
    }

    /** Die letzten Aussetzer im Spiel, fuer die Diagnose. */
    String outages() {
        StringBuilder b = new StringBuilder();
        synchronized (outages) {
            for (int i = 0; i < outages.size(); i++)
                b.append("\n  ").append(outages.get(i)).append(' ').append((clock.getAsLong() - outageTimes.get(i)) / 1000).append(" s");
        }
        return b.length() == 0 ? "keine" : b.toString();
    }

    /** Alle, die mitspielen koennen und in keinem anderen Spiel sind, nach Kennung sortiert. */
    private List<Integer> candidates(int game) {
        List<Integer> out = new ArrayList<>();
        if (joined) out.add(mesh.id);
        for (Mesh.Node n : mesh.all()) if (n.joined() && (n.game == 0 || n.game == game)) out.add(n.id);
        Collections.sort(out);
        return out;
    }

    private void maybeStart(long now) {
        List<Integer> here = candidates(0);
        int waiting = 0; // auf wen wir noch warten
        boolean anyone = ready, running = false, skip = without;
        String slow = null;
        if (!ready) waiting++;
        for (Mesh.Node n : mesh.all()) {
            running |= n.joined() && n.game != 0; // dann kommt gleich dessen Stand an
            if (!here.contains(n.id)) continue;
            boolean fit = mesh.reaches(n.id);
            if (isReady(n)) {
                anyone = true;
                if (fit) skip |= (n.status & Mesh.WITHOUT) != 0;
            } else waiting++;
            if (fit) continue;
            slow = n.name;
            here.remove((Integer) n.id);
        }
        if (!joined || running || !anyone) {
            held = null;
            readySince = -1;
            return;
        }
        if (readySince < 0) readySince = now;
        if (waiting > 0 && now - readySince < patience) {
            held = null;
            return;
        }
        // Gespielt wird nur ueber WLAN oder Wi-Fi Direct. Auf wen das noch nicht zutrifft, auf den wird gewartet
        if (slow != null && !skip) {
            held = slow;
            return;
        }
        held = null;
        // Nur das Geraet mit der kleinsten Kennung legt los, sonst entstuenden zwei Spiele
        if (here.get(0) != mesh.id) return;
        if (kind == Game.SKETCH && here.size() < 2) { // dazu braucht es mindestens zwei
            readySince = -1;
            return;
        }
        world = Game.create(kind == Game.PARTY ? Game.draw(here.size() < 2 ? Game.alone(sizes) : sizes, -1, random) : kind);
        world.party = kind == Game.PARTY;
        world.count(sizes);
        do world.game = random.nextInt(); while (world.game == 0);
        takeOver();
        nextRound();
    }

    private void takeOver() {
        host = mesh.id;
        world.epoch++;
        world.waiting = -1;
        waitingSince = Long.MAX_VALUE;
        stalled = false;
        int own = world.slotOf(mesh.id);
        if (own >= 0) for (int[] i : pending) { // schon Gelaufenes behalten
            world.apply(own, i[1]);
            world.seats()[own].ack = i[0];
        }
        for (int s = 0; s < queues.length; s++) {
            queues[s].clear();
            queued[s] = world.seats()[s] == null ? 0 : world.seats()[s].ack;
        }
        pending.clear();
    }

    /** Wer weg ist, verliert den Platz; wer dazugekommen ist, bekommt einen. */
    private void nextRound() {
        reseat();
        List<Integer> ready = candidates(world.game);
        ready.removeIf(id -> world.slotOf(id) < 0 && !mesh.reaches(id)); // dazu kommt nur, wer nicht bloss ueber Bluetooth da ist
        int kings = world.winners();
        for (int s = 0; s < Game.SLOTS; s++)
            if (world.seats()[s] != null && !ready.remove((Integer) world.seats()[s].id)) {
                // Wer nur gerade nicht zu hoeren ist, behaelt den Platz; auf ihn wird gewartet
                if (world.seats()[s].left || gone(world.seats()[s].id)) {
                    world.vacate(s);
                    kings &= ~(1 << s);
                }
            }
        for (int s = 0; s < Game.SLOTS && !ready.isEmpty(); s++)
            if (world.seats()[s] == null) {
                world.join(s).id = ready.remove(0);
                kings &= ~(1 << s); // sass ein Computergegner
                queues[s].clear();
                queued[s] = 0;
                names[s] = null;
            }
        int count = 0;
        for (Game.Seat p : world.seats()) if (p != null) count++;
        if (count < world.needed()) world = null; // allein: zurueck zur Uebersicht
        else {
            for (int s = 0; s < Game.SLOTS && world.round == 0 && last != null; s++) {
                Game.Seat p = world.seats()[s];
                int then = p == null ? -1 : last.slotOf(p.id);
                if (then < 0) continue;
                p.losses = last.seats()[then].losses;
                if ((last.winners() >> then & 1) != 0) kings |= 1 << s;
            }
            world.heir = kings;
            long open = count < 2 ? Game.alone(world.sizes) : world.sizes;
            if (world.party && world.next == Game.SKETCH && count < 2) world.next = Game.draw(open, world.kind(), random); // die anderen sind inzwischen gegangen
            if (world.round > 0 && (world.party || world.luck())) world = world.change(world.party ? world.next : world.kind()); // auch ein anderer Modus faengt von vorn an
            if (world.luck()) world.count(Game.shuffle(world.sizes, world.kind(), random));
            world.next = world.party ? Game.draw(open, world.kind(), random) : world.kind();
            for (Game.Seat p : world.seats()) {
                Mesh.Node n = p == null ? null : mesh.find(p.id);
                if (p != null) p.talent = p.id == mesh.id ? talent(mesh.name) : n == null ? p.talent : talent(n.name);
            }
            world.looks = dress(world);
            world.newRound(random);
        }
    }

    /** Verteilt Farben und Koepfe nach den Wuenschen; wer gerade nicht zu hoeren ist, behaelt seine. */
    private int[] dress(Game g) {
        int[] wishes = new int[Game.SLOTS], ids = new int[Game.SLOTS];
        long[] since = new long[Game.SLOTS];
        for (int s = 0; s < Game.SLOTS; s++) {
            Game.Seat p = g.seats()[s];
            if (p == null) continue;
            Mesh.Node n = mesh.find(p.id);
            ids[s] = p.id;
            wishes[s] = p.id == mesh.id ? mesh.look : n == null ? Looks.keep(g.looks[s]) : n.look;
            since[s] = p.id == mesh.id ? mesh.since : n == null ? Long.MIN_VALUE : n.since;
        }
        return Looks.assign(wishes, since, ids);
    }

    /** Farbe, die jedes Geraet nach jetzigem Stand bekommt, nach Kennung; im Menue zeigt sie die Liste. */
    Map<Integer, Integer> colors() {
        List<Integer> here = candidates(0);
        int n = Math.min(Game.SLOTS, here.size());
        int[] wishes = new int[Game.SLOTS], ids = new int[Game.SLOTS];
        long[] since = new long[Game.SLOTS];
        for (int s = 0; s < n; s++) {
            Mesh.Node node = mesh.find(ids[s] = here.get(s));
            wishes[s] = ids[s] == mesh.id ? mesh.look : node == null ? 0 : node.look;
            since[s] = ids[s] == mesh.id ? mesh.since : node == null ? Long.MAX_VALUE : node.since;
        }
        int[] looks = Looks.assign(wishes, since, ids);
        Map<Integer, Integer> out = new HashMap<>();
        for (int s = 0; s < n; s++) out.put(ids[s], Looks.color(looks[s]));
        return out;
    }

    /** Hat dieser Mitspieler das Spiel verlassen? Wer nur nicht zu hoeren ist, zaehlt nicht dazu. */
    private boolean gone(int id) {
        if (id == mesh.id) return false;
        if (mesh.departed(id)) return true;
        Mesh.Node n = mesh.find(id);
        return n != null && (!n.joined() || n.game != 0 && n.game != world.game);
    }

    /** Kleines Geheimnis: Manche Namen bringen eine Faehigkeit mit. In der App wird das nirgends verraten. */
    static int talent(String name) {
        switch (name.trim().toLowerCase(Locale.ROOT)) {
            case "batman": return World.TINKERER;
            case "superman": return World.PHASER;
            case "flash": return World.RUNNER;
            case "arrow": return World.ARCHER;
            case "ironman": return World.SEEKER;
            default: return 0;
        }
    }

    private boolean silent(int id) { return id != mesh.id && mesh.silence(id) > SILENT; }

    /**
     * Darf dieses Geraet das Spiel ohne die Verstummten fortsetzen? Trennt sich die Gruppe, darf das nur eine Haelfte,
     * sonst gaebe es zwei Spiele und zwei Sieger: die groessere, bei Gleichstand die mit dem fuehrenden Geraet.
     */
    private boolean mayContinue(boolean leading) {
        int all = 0, here = 0;
        for (Game.Seat p : world.seats())
            if (p != null && !p.left && !gone(p.id)) {
                all++;
                if (!silent(p.id) || returned(p) != null) here++;
            }
        return here * 2 > all || leading && here * 2 == all;
    }

    /** Wer die App neu geoeffnet hat, traegt eine neue Kennung; am Namen ist er zu erkennen. */
    private Mesh.Node returned(Game.Seat p) {
        String name = names[world.slotOf(p.id)];
        for (Mesh.Node n : mesh.all())
            if (n.name.equals(name) && n.joined() && (n.game == 0 || n.game == world.game) && !silent(n.id) && world.slotOf(n.id) < 0) return n;
        return null;
    }

    /** Wie viele Mitspieler sind gerade da? */
    private int here() {
        int here = 0;
        for (Game.Seat p : world.seats()) if (p != null && !p.left && !gone(p.id) && !silent(p.id)) here++;
        return here;
    }

    private void end(String why) {
        world = null;
        notice = why;
    }

    // ---- Fuehrendes Geraet ----

    /** Wer die App neu geoeffnet hat, bekommt seinen alten Platz zurueck, statt auf einem zweiten zu sitzen. */
    private void reseat() {
        for (int s = 0; s < Game.SLOTS; s++) {
            Game.Seat p = world.seats()[s];
            int now = p == null || p.left ? 0 : mesh.successor(p.id);
            if (p == null || p.left || now == p.id || world.slotOf(now) >= 0) continue;
            p.id = now;
            p.ack = queued[s] = 0;
            queues[s].clear();
        }
    }

    /** Angehalten: Nichts geschieht, und danach geht es mit kurzem Vorlauf weiter. */
    private void rest() {
        world.waiting = -1;
        world.hold = world.phase == Game.END ? 0 : HOLD;
        waitingSince = Long.MAX_VALUE;
    }

    private void lead(int input, long now) {
        reseat();
        if (world.phase == Game.END) {
            int staying = 0;
            for (int i = 0; i < Game.SLOTS; i++) {
                Game.Seat p = world.seats()[i];
                if (p == null || p.left) continue;
                if (gone(p.id)) p.left = true;
                else staying++;
                Mesh.Node n = mesh.find(p.id);
                if (p.id == mesh.id) world.pick(i, choice);
                else if (n != null) world.pick(i, n.choice());
            }
            // Alle fertig, oder niemand mehr da, gegen den man damit spielen koennte
            if (world.hurry() || staying < world.needed()) world.timer = Math.min(world.timer, 3 * Game.RATE);
        }
        if (world.phase == Game.END && world.timer == 0) {
            nextRound();
            if (world == null) return;
        }
        if (waits(now)) {
            if (world != null) mesh.broadcast(Packet.STATE, Packet.squeeze(world.encode()));
            return;
        }
        for (int s = 0; s < Game.SLOTS; s++) {
            Game.Seat p = world.seats()[s];
            if (p == null) continue;
            if (gone(p.id) && !p.left) {
                world.drop(s);
                p.left = true;
            }
            if (p.id == mesh.id) {
                byte[] own = mail;
                if (own != null) world.mail(s, own);
                world.apply(s, input);
                p.ack = queued[s] = ++seq;
                continue;
            }
            Deque<int[]> q = queues[s];
            // Eingaben kommen in Schueben an: Rueckstand schneller aufholen, aber nie etwas weglassen,
            // sonst spraenge die Figur auf dem anderen Geraet zurueck
            for (int n = q.size() > 9 ? 3 : q.size() > 2 ? 2 : 1; n > 0 && !q.isEmpty(); n--) {
                int[] i = q.poll();
                world.apply(s, i[1]);
                p.ack = i[0];
            }
        }
        world.advance(random);
        mesh.broadcast(Packet.STATE, Packet.squeeze(world.encode()));
    }

    /** Haelt das Spiel an, bis alle wieder da sind, und laesst es dann nach kurzem Vorlauf weitergehen. */
    private boolean waits(long now) {
        world.waiting = -1;
        if (world.phase != Game.END)
            for (int s = 0; s < Game.SLOTS; s++) {
                Game.Seat p = world.seats()[s];
                if (p == null || p.left || gone(p.id) || !silent(p.id)) continue;
                Mesh.Node back = returned(p);
                if (back == null) {
                    world.waiting = s;
                    continue;
                }
                p.id = back.id;
                p.ack = queued[s] = 0;
                queues[s].clear();
            }
        if (world.waiting < 0) {
            if (waitingSince != Long.MAX_VALUE && now - waitingSince > 2000) world.hold = HOLD;
            waitingSince = Long.MAX_VALUE;
            goOn = false;
            if (world.hold == 0) return false;
            world.hold--;
            world.tick++;
            return true;
        }
        world.hold = 0;
        world.tick++; // damit die anderen den Stand als neu erkennen
        if (waitingSince == Long.MAX_VALUE) waitingSince = now;
        if (now - waitingSince > OVER) {
            end("Verbindung verloren. Die Runde zählt nicht.");
            return true;
        }
        boolean wish = goOn;
        for (Game.Seat p : world.seats()) {
            Mesh.Node n = p == null || p.left || silent(p.id) ? null : mesh.find(p.id);
            wish |= n != null && n.wishes();
        }
        if (!wish || now - waitingSince < 1500 || here() < world.needed() || !mayContinue(true)) return true;
        for (int s = 0; s < Game.SLOTS; s++) {
            Game.Seat p = world.seats()[s];
            if (p == null || p.left || !silent(p.id)) continue;
            world.drop(s);
            p.left = true;
        }
        return true;
    }

    private void inputs(int origin, byte[] payload) {
        if (world == null || host != mesh.id || payload.length < 9) return;
        ByteBuffer b = ByteBuffer.wrap(payload);
        int slot = world.slotOf(origin);
        if (b.getInt() != world.game || slot < 0) return;
        int newest = b.getInt();
        int many = b.get();
        if (many < 0 || many * 4 > b.remaining()) return;
        for (int i = newest - many + 1; i <= newest; i++) {
            int input = b.getInt();
            if (i <= queued[slot]) continue;
            queued[slot] = i;
            queues[slot].add(new int[] {i, input});
        }
        if (!b.hasRemaining()) return;
        byte[] more = new byte[b.remaining()];
        b.get(more);
        world.mail(slot, more);
    }

    // ---- Alle anderen ----

    private void state(int origin, byte[] payload, long now) {
        byte[] raw = Packet.expand(payload);
        Game w = raw == null ? null : Game.decode(raw);
        if (w == null || w.game == 0) return;
        if (world != null) {
            // Zwei gleichzeitig gestartete Spiele: alle einigen sich auf eines, solange noch nichts passiert ist
            boolean merge = w.game < world.game && w.round == 1 && world.round == 1
                    && w.phase == Game.COUNTDOWN && world.phase == Game.COUNTDOWN;
            if (w.game != world.game && !merge || !merge && w.epoch < world.epoch) return;
            if (!merge && w.epoch == world.epoch && (origin > host || origin == host && w.tick <= world.tick)) return;
        }
        if (world != null) w.adopt(world);
        world = w;
        host = origin;
        heard = now;
        stalled = false;
        while (!pending.isEmpty()) { // schon verrechnete Eingaben vergessen
            int s = w.slotOf(mesh.id);
            if (s >= 0 && pending.peek()[0] > w.seats()[s].ack) break;
            pending.poll();
        }
    }

    private void follow(int input, long now) {
        int slot = world.slotOf(mesh.id);
        if ((slot < 0 || world.seats()[slot].left) && !populated()) { // die Zuschauer sind unter sich, auch wer gegangen war und wieder zuschaut
            end("");
            return;
        }
        int before = 0; // Mitspieler, die vor diesem Geraet mit dem Uebernehmen dran sind
        for (int s = 0; s < slot; s++) {
            Game.Seat p = world.seats()[s];
            if (p != null && p.id != host && !gone(p.id) && !silent(p.id)) before++;
        }
        long quiet = now - heard;
        if (world.waiting < 0) goOn = false;
        stalled = quiet > FREEZE;
        // Kehrt die Verbindung zurueck, ist vielleicht erst ein anderer zu hoeren und das fuehrende Geraet gleich danach:
        // nur uebernehmen, wenn dieses eine Weile durchgehend fehlt, obwohl die Mehrheit da ist
        Mesh.Node leader = mesh.find(host);
        boolean leaderless = gone(host) || silent(host) || leader != null && leader.game == 0;
        if (quiet <= SILENT && !gone(host) || !leaderless || !mayContinue(false)) leaderlessSince = now;
        if (slot >= 0 && quiet > (gone(host) ? 300 : TAKEOVER) && now - leaderlessSince > (gone(host) ? 0 : 1200) + before * 1000L) {
            takeOver();
            waitingSince = heard; // so lange fehlt das bisher fuehrende Geraet schon
            lead(input, now);
            return;
        }
        if (quiet > OVER) {
            end("Verbindung verloren. Die Runde zählt nicht.");
            return;
        }
        if (slot < 0 || !world.listens() || world.seats()[slot].left) pending.clear();
        // Ohne Verbindung stehen bleiben: Alles, was man jetzt liefe, muesste nachher zurueckgenommen werden
        else if (!stalled && world.waiting < 0 && world.hold == 0 && pending.size() < MAX_PENDING) pending.add(new int[] {++seq, input});
        // Auch ohne Eingaben senden, damit das fuehrende Geraet weiss, dass dieses noch da ist
        byte[] more = slot < 0 || mail == null ? new byte[0] : mail;
        ByteBuffer b = ByteBuffer.allocate(9 + 4 * pending.size() + more.length).putInt(world.game).putInt(seq).put((byte) pending.size());
        for (int[] i : pending) b.putInt(i[1]);
        b.put(more);
        mesh.broadcast(Packet.INPUT, b.array());
    }

    // ---- Anzeige ----

    private void publish() {
        if (world == null) {
            view = null;
            pending.clear();
            return;
        }
        Game w = Game.decode(world.encode());
        w.adopt(world);
        if (w.phase == Game.END) last = w;
        int slot = w.slotOf(mesh.id);
        // Eigene Figur um die noch unbestaetigten Eingaben vorausrechnen
        if (slot >= 0 && host != mesh.id && w.phase == Game.PLAY && !w.seats()[slot].left)
            for (int[] i : pending) w.predict(slot, i[1]);
        for (int s = 0; s < names.length; s++) {
            Game.Seat p = w.seats()[s];
            if (p == null) continue;
            Mesh.Node n = mesh.find(p.id);
            if (p.id == mesh.id) names[s] = mesh.name;
            else if (n != null) names[s] = n.name;
        }
        long quiet = host == mesh.id ? 0 : clock.getAsLong() - heard;
        int missing = quiet > SILENT ? w.slotOf(host) : w.waiting;
        String absent = missing < 0 || missing == slot ? quiet > SILENT || missing >= 0 ? "Verbindung" : null
                : names[missing] == null ? "Mitspieler" : names[missing];
        if (halted) absent = mesh.name;
        view = new View(w, slot, names.clone(), stalled, absent, !halted && absent != null && slot >= 0 && quiet <= SILENT && here() >= w.needed(), solo(), halted);
    }
}
