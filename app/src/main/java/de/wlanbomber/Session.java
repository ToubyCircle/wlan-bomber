package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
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
    private static final int RESEND = 20, TAKEOVER = 1500, WISH_TIME = 10_000;

    /** Was gerade zu sehen ist; wird nach der Veroeffentlichung nicht mehr geaendert. */
    static final class View {
        final World world;
        final int slot;      // eigene Figur oder -1 beim Zuschauen
        final String[] names;
        View(World world, int slot, String[] names) {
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
    private final LongSupplier clock;
    private final Random random;
    /** Empfangen wird in anderen Threads; verarbeitet wird alles in step(). */
    private final Queue<Message> inbox = new ConcurrentLinkedQueue<>();
    private volatile boolean joined = true, drop;
    private volatile int direction;
    private volatile long wished = Long.MIN_VALUE / 2;

    private World world;
    private int host;
    private long heard;
    private int seq;
    private final Deque<int[]> pending = new ArrayDeque<>();
    @SuppressWarnings("unchecked")
    private final Deque<int[]>[] queues = new Deque[World.SLOTS];
    private final int[] queued = new int[World.SLOTS];
    private final String[] names = new String[World.SLOTS];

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

    void steer(int dir) { direction = dir; }

    void dropBomb() { drop = true; }

    /** Startet das Spiel, sobald mindestens zwei bereit sind. */
    void start() { wished = clock.getAsLong(); }

    void setJoined(boolean j) { joined = j; }

    boolean isJoined() { return joined; }

    /** Wie viele koennten jetzt miteinander starten, mit diesem Geraet? */
    int ready() { return candidates(0).size(); }

    // ---- Ablauf ----

    /** 30-mal pro Sekunde aufrufen. Liefert, ob die Kennung sofort neu verbreitet werden sollte. */
    boolean step() {
        long now = clock.getAsLong();
        for (Message m; (m = inbox.poll()) != null; ) {
            if (!joined) continue;
            if (m.type == Packet.STATE) state(m.origin, m.payload, now);
            else inputs(m.origin, m.payload);
        }
        if (!joined) world = null;
        if (world == null) maybeStart(now);
        if (world != null) {
            wished = Long.MIN_VALUE / 2;
            int input = direction | (drop ? World.DROP : 0);
            drop = false;
            if (host == mesh.id) lead(input);
            else follow(input, now);
        }
        publish();
        mesh.playing = world != null;
        boolean wish = joined && now - wished < WISH_TIME;
        return mesh.setStatus((joined ? Mesh.JOINED : 0) | (wish ? Mesh.WISH : 0), world == null ? 0 : world.game);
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
        List<Integer> ready = candidates(0);
        // Nur das Geraet mit der kleinsten Kennung legt los, sonst entstuenden zwei Spiele
        if (!joined || ready.size() < 2 || ready.get(0) != mesh.id) return;
        boolean wish = now - wished < WISH_TIME;
        for (Mesh.Node n : mesh.all()) wish |= n.joined() && n.wishes();
        if (!wish) return;
        world = new World();
        do world.game = random.nextInt(); while (world.game == 0);
        takeOver();
        nextRound();
    }

    private void takeOver() {
        host = mesh.id;
        world.epoch++;
        for (int s = 0; s < queues.length; s++) {
            queues[s].clear();
            queued[s] = world.players[s] == null ? 0 : world.players[s].ack;
        }
        pending.clear();
    }

    /** Wer weg ist, verliert den Platz; wer dazugekommen ist, bekommt einen. */
    private void nextRound() {
        List<Integer> ready = candidates(world.game);
        for (int s = 0; s < World.SLOTS; s++)
            if (world.players[s] != null && !ready.remove((Integer) world.players[s].id)) world.players[s] = null;
        for (int s = 0; s < World.SLOTS && !ready.isEmpty(); s++)
            if (world.players[s] == null) {
                world.players[s] = new World.Player();
                world.players[s].id = ready.remove(0);
                queues[s].clear();
                queued[s] = 0;
                names[s] = null;
            }
        int count = 0;
        for (World.Player p : world.players) if (p != null) count++;
        if (count < 2) world = null; // allein: zurueck zur Uebersicht
        else world.newRound(random);
    }

    private boolean present(int id) {
        if (id == mesh.id) return true;
        Mesh.Node n = mesh.find(id);
        return n != null && n.joined() && (n.game == 0 || n.game == world.game);
    }

    // ---- Fuehrendes Geraet ----

    private void lead(int input) {
        if (world.phase == World.END && world.timer == 0) {
            nextRound();
            if (world == null) return;
        }
        for (int s = 0; s < World.SLOTS; s++) {
            World.Player p = world.players[s];
            if (p == null) continue;
            if (!present(p.id)) p.alive = false;
            if (p.id == mesh.id) {
                world.apply(s, input);
                p.ack = queued[s] = ++seq;
                continue;
            }
            Deque<int[]> q = queues[s];
            while (q.size() > 12) q.poll();
            // Eingaben kommen in Schueben an: Rueckstand mit doppeltem Tempo aufholen
            for (int n = q.size() > 2 ? 2 : 1; n > 0 && !q.isEmpty(); n--) {
                int[] i = q.poll();
                world.apply(s, i[1]);
                p.ack = i[0];
            }
        }
        world.advance(random);
        mesh.broadcast(Packet.STATE, world.encode());
    }

    private void inputs(int origin, byte[] payload) {
        if (world == null || host != mesh.id || payload.length < 9) return;
        ByteBuffer b = ByteBuffer.wrap(payload);
        int slot = world.slotOf(origin);
        if (b.getInt() != world.game || slot < 0) return;
        for (int i = b.getInt() - b.remaining() + 1; b.hasRemaining(); i++) {
            int input = b.get();
            if (i <= queued[slot]) continue;
            queued[slot] = i;
            queues[slot].add(new int[] {i, input});
        }
    }

    // ---- Alle anderen ----

    private void state(int origin, byte[] payload, long now) {
        World w = World.decode(payload);
        if (w == null || w.game == 0) return;
        if (world != null) {
            if (w.game != world.game || w.epoch < world.epoch) return;
            if (w.epoch == world.epoch && (origin > host || origin == host && w.tick <= world.tick)) return;
        }
        world = w;
        host = origin;
        heard = now;
        while (!pending.isEmpty()) { // schon verrechnete Eingaben vergessen
            int s = w.slotOf(mesh.id);
            if (s >= 0 && pending.peek()[0] > w.players[s].ack) break;
            pending.poll();
        }
    }

    private void follow(int input, long now) {
        int slot = world.slotOf(mesh.id);
        int before = 0; // Mitspieler, die vor diesem Geraet mit dem Uebernehmen dran sind
        for (int s = 0; s < slot; s++)
            if (world.players[s] != null && world.players[s].id != host && present(world.players[s].id)) before++;
        if (slot >= 0 && now - heard > TAKEOVER + before * 1000L) {
            takeOver();
            lead(input);
            return;
        }
        if (now - heard > 6000) {
            world = null;
            return;
        }
        if (slot < 0 || world.phase != World.PLAY || !world.players[slot].alive) {
            pending.clear();
            return;
        }
        pending.add(new int[] {++seq, input});
        while (pending.size() > 45) pending.poll();
        int count = Math.min(RESEND, pending.size()), skip = pending.size() - count;
        ByteBuffer b = ByteBuffer.allocate(8 + count).putInt(world.game).putInt(seq);
        for (int[] i : pending) if (skip-- <= 0) b.put((byte) i[1]);
        mesh.broadcast(Packet.INPUT, b.array());
    }

    // ---- Anzeige ----

    private void publish() {
        if (world == null) {
            view = null;
            pending.clear();
            return;
        }
        World w = World.decode(world.encode());
        int slot = w.slotOf(mesh.id);
        // Eigene Figur um die noch unbestaetigten Eingaben vorausrechnen
        if (slot >= 0 && host != mesh.id && w.phase == World.PLAY && w.players[slot].alive)
            for (int[] i : pending) w.move(w.players[slot], i[1] & 7);
        for (int s = 0; s < names.length; s++) {
            World.Player p = w.players[s];
            if (p == null) continue;
            Mesh.Node n = mesh.find(p.id);
            if (p.id == mesh.id) names[s] = mesh.name;
            else if (n != null) names[s] = n.name;
        }
        view = new View(w, slot, names.clone());
    }
}
