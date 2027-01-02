package de.wlanbomber;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Was alle Spiele gemeinsam haben. Session kuemmert sich um Verbindung, Pause und Uebernahme und kennt nur diese Klasse.
 * Ein Spiel rechnet in festen Schritten, und sein ganzer Stand passt in ein Paket. Dadurch schaden Paketverluste nicht,
 * und jedes Geraet kann es jederzeit uebernehmen.
 */
abstract class Game {
    static final int BOMBER = 0, RACE = 1, ARENA = 2, FLIGHT = 3, TREASURE = 4, CANNON = 5, SEA = 6, SKETCH = 7, ALL = 8;
    /** Kein eigenes Spiel, sondern der Wunsch nach staendigem Wechsel. */
    static final int PARTY = 8;
    private static final int CHOOSING = 18 * 30; // Schritte, Zeit zum Aussuchen
    static final int RATE = 30, SLOTS = 6;
    static final int COUNTDOWN = 0, PLAY = 1, END = 2;

    /** Ein Mitspieler. */
    static class Seat {
        int id, ack, wins, talent;
        boolean left; // hat das Spiel verlassen
        boolean crown; // hat die letzte Runde gewonnen
        boolean bot;
        int losses; // Niederlagen in Folge, ueber alle Spiele
        int gift, gift2; // ausgesuchte Startitems, 0 = keines; was sie bedeuten, bestimmt das Spiel, siehe offer
        int crew = -1; // mit welchen Menschen zuletzt im Team, je Platz ein Bit; -1: noch nie. Nur beim Gastgeber
        /** Ab drei Niederlagen in Folge: geknicktes Aussehen, dafuer mehr Hilfe zum Start. */
        final boolean gloomy() { return losses >= 3; }

        /** Was jemand in die naechste Runde mitnimmt, auch in ein anderes Spiel. */
        final void inherit(Seat old) {
            id = old.id;
            ack = old.ack;
            wins = old.wins;
            talent = old.talent;
            bot = old.bot;
            losses = old.losses;
            gift = old.gift;
            gift2 = old.gift2;
            crew = old.crew;
        }
    }

    /** Neue Reihenfolge der Plaetze, abwechselnd Team 0 und 1. Wenn es geht, spielen nicht wieder dieselben Menschen zusammen. */
    static List<Integer> mix(Seat[] all, Random random) {
        List<Integer> order = new ArrayList<>();
        int[] crew = new int[SLOTS];
        for (int go = 0; go < 40; go++) {
            order.clear();
            for (int s = 0; s < SLOTS; s++) if (all[s] != null) order.add(random.nextInt(order.size() + 1), s);
            boolean same = true;
            for (int i = 0; i < order.size(); i++) {
                int s = order.get(i);
                crew[s] = 0;
                for (int k = i % 2; k < order.size(); k += 2) if (k != i && !all[order.get(k)].bot) crew[s] |= 1 << order.get(k);
                if (!all[s].bot && crew[s] != all[s].crew) same = false;
            }
            if (!same) break;
        }
        for (int s : order) all[s].crew = crew[s];
        return order;
    }

    int game, epoch, tick, round, phase, timer;
    /** Auf diesen Mitspieler wird gerade gewartet, sonst -1. */
    int waiting = -1;
    /** Schritte, bis es nach einer Pause weitergeht. */
    int hold;
    /** So viele sollen mitspielen (2 bis 6); was an Mitspielern fehlt, uebernimmt der Computer. 0: jedes Spiel nach eigener Vorgabe. */
    int size;
    /** Eingestellte Spielerzahl aller Spiele, je drei Bit, damit im Partymodus jedes seine eigene hat; dann ab OUT, was in der Party fehlt, TEAMS, LASTING, DRY und ab VIEW die Art der Seeschlacht. */
    long sizes;
    /** Farbe und Kopf auf jedem Platz, siehe Looks. */
    int[] looks = Looks.plain();
    /** Nach jeder Runde ein anderes Spiel. */
    boolean party;
    /** Welches Spiel nach dieser Runde kommt; steht schon vorher fest, damit man sich das Passende aussuchen kann. */
    int next = kind();
    private static final int UNSET = -1;
    /** Wer die naechste Runde mit Krone beginnt, je Platz ein Bit, falls nicht einfach die Sieger der vorigen, sonst UNSET. */
    int heir = UNSET;

    static Game create(int kind) { return kind == RACE ? new Race() : kind == ARENA ? new Arena() : kind == FLIGHT ? new Flight() : kind == TREASURE ? new Treasure() : kind == CANNON ? new Cannon() : kind == SEA ? new Sea() : kind == SKETCH ? new Sketch() : new World(); }

    /** Zaehlen Eingaben gerade? Meist nur waehrend der Runde. */
    boolean listens() { return phase == PLAY; }

    /** So viele muessen uebrig sein, damit es nach der Runde weitergeht. Anfangen kann man immer allein. */
    int needed() { return 1; }

    /** Zaehlen Sieg und Niederlage? */
    boolean counts() { return true; }

    /** Was die Eingaben nicht fassen, siehe Session.mail. */
    void mail(int slot, byte[] data) {}

    /** Uebernimmt, was nicht in jedem Paket steckt, aus dem vorigen Stand. */
    void adopt(Game old) {}

    abstract int kind();

    /** Diese Spielerzahl an ihrer Stelle in sizes. */
    static int sized(int kind, int players) { return players << 3 * kind; }
    static int players(long sizes, int kind) { return (int) (sizes >> 3 * kind & 7); }

    /** In sizes ab diesem Bit: Spiele, die in der Party nicht drankommen. */
    static final int OUT = 3 * ALL;
    static boolean takesPart(long sizes, int kind) { return (sizes >> OUT + kind & 1) == 0; }

    /** In sizes: Der Luftkampf geht Team gegen Team. */
    static final long TEAMS = 1L << OUT + ALL;
    final boolean teams() { return kind() == FLIGHT && (sizes & TEAMS) != 0; }

    /** In sizes: Schatzinsel im Langzeitmodus. */
    static final long LASTING = TEAMS << 1;
    final boolean lasting() { return kind() == TREASURE && (sizes & LASTING) != 0; }

    /** In sizes: Kanonen ohne Grundwasser. */
    static final long DRY = TEAMS << 2;

    /** In sizes ab diesem Bit, drei Bit: wie die Seeschlacht laeuft. 0: 2D, 1: 3D, CARRIERS: 3D mit Flugzeugtraegern, ab HUNT: 3D, nur U-Boote, jeder gegen jeden bis zu so vielen Versenkten, wie in GOALS steht. */
    static final int VIEW = OUT + ALL + 3, HUNT = 2;
    static final int[] GOALS = {3, 5, 10};
    static long sea(int mode) { return (long) mode << VIEW; }
    /** 3D mit Flugzeugtraegern. */
    static final int CARRIERS = HUNT + GOALS.length;
    static int sea(long sizes) { return Math.min(CARRIERS, (int) (sizes >> VIEW & 7)); }
    static boolean hunting(int mode) { return mode >= HUNT && mode < CARRIERS; }
    final boolean air() { return kind() == SEA && sea(sizes) == CARRIERS; }
    final boolean wide() { return kind() == SEA && sea(sizes) > 0; }
    /** U-Boot-Jagd: So viele muss man versenken, 0 in den anderen Spielen. */
    final int goal() { return kind() == SEA && hunting(sea(sizes)) ? GOALS[sea(sizes) - HUNT] : 0; }

    /** In sizes ab diesem Bit, je Spiel eines: Vor jeder Runde entscheidet der Zufall ueber den Modus. Die Bits der Modi sagen dann im laufenden Spiel, welcher es geworden ist. */
    static final int LUCK = VIEW + 3;
    static long luck(int kind) { return 1L << LUCK + kind; }
    final boolean luck() { return (sizes & luck(kind())) != 0; }

    /** Diese Einstellungen ohne die Spiele, die man nicht allein spielen kann. */
    static long alone(long sizes) { return sizes | 1L << OUT + SKETCH; }

    /** Hat dieses Spiel verschiedene Modi? */
    static boolean varied(int kind) { return kind == FLIGHT || kind == TREASURE || kind == CANNON || kind == SEA; }

    /** Lost den Modus dieses Spiels aus; die Jagd kommt so oft wie jede andere Art der Seeschlacht, ihre Laenge wird eigens gelost. */
    static long shuffle(long sizes, int kind, Random random) {
        if (kind == SEA) {
            int mode = random.nextInt(4);
            return sizes & ~(7L << VIEW) | sea(mode < 2 ? mode : mode == 2 ? CARRIERS : HUNT + random.nextInt(GOALS.length));
        }
        long flag = kind == FLIGHT ? TEAMS : kind == TREASURE ? LASTING : kind == CANNON ? DRY : 0;
        return random.nextBoolean() ? sizes | flag : sizes & ~flag;
    }

    /** So heisst der Modus, der in diesen Einstellungen steckt. */
    static String mode(int kind, long sizes) {
        int sea = sea(sizes);
        return kind == SEA ? sea == 0 ? "2D" : sea == 1 ? "3D" : sea == CARRIERS ? "3D mit Trägern" : "U-Boot-Jagd bis " + GOALS[sea - HUNT]
                : kind == FLIGHT ? (sizes & TEAMS) != 0 ? "Zwei Teams" : "Jeder gegen jeden"
                : kind == TREASURE ? (sizes & LASTING) != 0 ? "Langzeit" : "Normal"
                : kind == CANNON ? (sizes & DRY) != 0 ? "Ohne Grundwasser" : "Mit Grundwasser" : "";
    }

    /** Zufaelliges Spiel fuer die Party, nach Moeglichkeit ein anderes als das letzte. */
    static int draw(long sizes, int last, Random random) {
        int[] in = new int[ALL];
        int n = 0;
        for (int k = 0; k < ALL; k++) if (k != last && takesPart(sizes, k)) in[n++] = k;
        return n > 0 ? in[random.nextInt(n)] : last >= 0 ? last : random.nextInt(ALL);
    }

    static final String[] NICKNAMES = {
            "Blechbert", "Schraubine", "Robo-Rüdiger", "Toastbrot", "Kabelsalat", "Pixelpaul", "Bitbärbel", "Knatterkarl", "Turbo-Trudi", "Wackelkontakt",
            "Rostlaube", "Gurkenhans", "Dosenöffner", "Oma Erna", "Schnitzelfritz", "Zahnradzenzi", "Piepmatz", "Hektik-Heidi", "Lötkolben-Lutz", "Quietschi",
            "Käsefuss", "Sir Bugsalot", "Fehler 404", "Akku leer", "Prof. Zufall", "Graf Koks", "Knallfrosch", "Speckgürtel", "Nudelholger", "Miss Geschick", "Bruchpilot"};

    /** So heisst der Computergegner auf diesem Platz: auf allen Geraeten gleich, in einer Partie immer und nie zwei gleich. */
    final String nickname(int slot) {
        int n = NICKNAMES.length; // eine Primzahl, daher gibt jede Schrittweite lauter verschiedene
        return NICKNAMES[(Math.floorMod(game, n) + slot * (1 + (game >>> 8) % (n - 1))) % n];
    }

    /** Uebernimmt aus den Zahlen aller Spiele die eigene. */
    final void count(long sizes) {
        this.sizes = sizes;
        if (sizes != 0) size = Math.min(SLOTS, players(sizes, kind()));
    }

    /** Wie viele Computergegner es bei so vielen Mitspielern braucht; usual gilt ohne Vorgabe fuer jemanden, der allein ist. */
    final int bots(int humans, int usual) { return size == 0 ? humans == 1 ? usual : 0 : Math.max(0, Math.min(SLOTS, size) - humans); }

    /** Die Mitspieler, ohne Computergegner. */
    abstract Seat[] seats();
    abstract void vacate(int slot);
    /** Setzt einen neuen Mitspieler auf einen freien Platz. */
    abstract Seat join(int slot);
    abstract void newRound(Random random);
    /** Eine Eingabe entspricht genau einem Schritt des Mitspielers. */
    abstract void apply(int slot, int input);
    /** Derselbe Schritt ohne Folgen fuer andere: So rechnet jedes Geraet die eigene Figur voraus. */
    abstract void predict(int slot, int input);
    /** Alles, was von selbst geschieht. */
    abstract void advance(Random random);
    /** Ein Mitspieler faellt aus. */
    abstract void drop(int slot);
    protected abstract void write(ByteBuffer b);
    /** Liefert false bei unsinnigen Daten. */
    protected abstract boolean read(ByteBuffer b);

    /** Wer am Ende der Runde gewonnen hat, sonst -1. */
    abstract int champion();
    /** Alle Sieger der Runde, je Platz ein Bit; im Team sind es mehrere. */
    int winners() { return champion() < 0 ? 0 : 1 << champion(); }
    /** Wer Siege und Niederlagen sammelt: Mitspieler und Computergegner, die einen Mitspieler ersetzen. */
    abstract Seat figure(int slot);

    // ---- Zwischen den Runden: Krone, Pechvoegel und Startitems gelten ueber alle Spiele ----

    /** Setzt die Mitspieler mit allem, was sie mitnehmen, in ein anderes Spiel; danach fehlt nur noch newRound. */
    final Game change(int kind) {
        Game g = create(kind);
        g.game = game;
        g.epoch = epoch;
        g.tick = tick;
        g.round = round;
        g.party = party;
        g.size = size;
        g.count(sizes);
        g.looks = looks.clone();
        g.heir = heir == UNSET ? winners() : heir;
        Seat[] seats = seats();
        for (int s = 0; s < SLOTS; s++) if (seats[s] != null) g.join(s).inherit(seats[s]);
        return g;
    }

    /** Wer in der neuen Runde die Krone traegt, je Platz ein Bit. */
    final int crowned() {
        int king = heir == UNSET ? winners() : heir;
        heir = UNSET;
        return king;
    }

    /** Was sich jemand fuer den Start in dieses Spiel aussuchen kann, hoechstens fuenfzehn. */
    static int[] offer(int kind) { return kind == RACE ? Race.GIFTS : kind == ARENA ? Arena.GIFTS : kind == FLIGHT ? Flight.GIFTS : kind == TREASURE ? Treasure.GIFTS : kind == CANNON ? Cannon.GIFTS : kind == SEA ? Sea.GIFTS : kind == SKETCH ? NOTHING : World.GIFTS; }
    private static final int[] NOTHING = {};

    /** Nach dem Ende einer Runde: Niederlagen zaehlen und die Auswahl eroeffnen. */
    final void settle(Random random) {
        int kings = winners();
        for (int s = 0; s < SLOTS; s++) {
            Seat p = figure(s);
            if (p == null) continue;
            p.gift = p.gift2 = 0;
            if (kings != 0 && counts()) p.losses = (kings >> s & 1) != 0 ? 0 : Math.min(99, p.losses + 1); // unentschieden zaehlt nicht
            if (!p.bot) continue;
            int many = offer(next).length;
            if (many == 0) continue;
            int first = 1 + random.nextInt(many); // der Computer waehlt sofort
            pick(s, first | (picks(s) > 1 ? first % many + 1 << 4 : 0));
        }
        if (picking()) timer = CHOOSING;
    }

    /** Wie viel darf sich dieser Mitspieler nach der Runde aussuchen? Der Sieger eines, Pechvoegel zwei; im Bogenkampf haben sie dafuer mehr Herzen. */
    final int picks(int slot) {
        Seat p = slot < 0 || phase != END ? null : figure(slot);
        return p == null || p.left || offer(next).length == 0 ? 0 : (winners() >> slot & 1) != 0 ? 1 : !p.gloomy() ? 0 : next == ARENA ? 1 : 2;
    }

    /** Uebernimmt die Auswahl: zwei Nummern aus offer(next) ab 1, je vier Bit. */
    final void pick(int slot, int choice) {
        int[] offer = offer(next);
        int allowed = picks(slot), first = choice & 15, second = choice >> 4 & 15;
        if (allowed == 0 || first > offer.length || second > offer.length || first == second && first != 0) return;
        Seat p = figure(slot);
        p.gift = first == 0 ? 0 : offer[first - 1];
        p.gift2 = second == 0 || allowed < 2 ? 0 : offer[second - 1];
    }

    /** Fehlt bei jemandem noch eine Auswahl? */
    final boolean picking() {
        for (int s = 0; s < SLOTS; s++) {
            int n = picks(s);
            if (n > 0 && (figure(s).gift == 0 || n > 1 && figure(s).gift2 == 0)) return true;
        }
        return false;
    }

    /** Alle haben gewaehlt, es kann schon weitergehen; ohne Auswahl laeuft die uebliche Zeit ab. */
    final boolean hurry() {
        for (int s = 0; s < SLOTS; s++) if (picks(s) > 0) return !picking();
        return false;
    }

    int slotOf(int id) {
        Seat[] seats = seats();
        for (int s = 0; s < SLOTS; s++) if (seats[s] != null && seats[s].id == id) return s;
        return -1;
    }

    final byte[] encode() {
        ByteBuffer b = ByteBuffer.allocate(Packet.MAX_STATE);
        b.put((byte) (kind() | (party ? 64 : 0) | next << 3)).putInt(game).putInt(epoch).putInt(tick).putShort((short) round).put((byte) phase).putInt(timer)
                .put((byte) waiting).put((byte) hold).put((byte) size).putLong(sizes);
        for (int l : looks) b.put((byte) l);
        write(b);
        byte[] out = new byte[b.position()];
        System.arraycopy(b.array(), 0, out, 0, out.length);
        return out;
    }

    /** Liefert null bei beschaedigten Daten. */
    static Game decode(byte[] data) {
        try {
            ByteBuffer b = ByteBuffer.wrap(data);
            int head = b.get(), kind = head & 7, next = head >> 3 & 7;
            if (kind >= ALL || next >= ALL) return null;
            Game g = create(kind);
            g.party = (head & 64) != 0;
            g.next = next;
            g.game = b.getInt();
            g.epoch = b.getInt();
            g.tick = b.getInt();
            g.round = b.getShort();
            g.phase = b.get();
            g.timer = b.getInt();
            g.waiting = b.get();
            g.hold = b.get();
            g.size = b.get();
            g.sizes = b.getLong();
            boolean fine = true;
            for (int s = 0; s < SLOTS; s++) fine &= Looks.valid(g.looks[s] = b.get() & 0xFF);
            fine &= g.timer >= 0 && g.size >= 0 && g.size <= SLOTS && g.waiting < SLOTS && g.phase >= COUNTDOWN && g.phase <= END && g.round >= 0;
            return fine && g.read(b) ? g : null;
        } catch (BufferUnderflowException | IndexOutOfBoundsException ignored) {
            return null;
        }
    }
}
