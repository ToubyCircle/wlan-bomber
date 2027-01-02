package de.wlanbomber;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

/**
 * Malpost, wie Stille Post mit Bildern: Jeder bekommt einen Begriff und malt ihn, der Naechste raet nur anhand des Bildes, der Uebernaechste malt das Geratene,
 * bis jeder jeden Begriff einmal hatte. Danach ist von jedem Begriff die ganze Geschichte zu sehen. Gewertet wird nichts; Krone und Pechstraehnen
 * aus anderen Spielen bleiben, wie sie sind.
 */
final class Sketch extends Game {
    /** Abschnitte der Runde: Aufgabe lesen, malen oder raten, Nachzuegler abwarten, Geschichten ansehen. */
    static final int READ = 0, WORK = 1, GRACE = 2, SHOW = 3;
    static final int TIME = 30 * RATE;
    private static final int READING = 3 * RATE, LATE = 3 * RATE, OVERVIEW = 7 * RATE;
    /** So lange ist ein Bild zu sehen, davon REPLAY beim Entstehen. */
    static final int PICTURE = 7 * RATE, REPLAY = 4 * RATE;
    private static final int WORDS = 7 * RATE / 2;
    /** Was in einem Beitrag steckt. */
    static final int NONE = 0, INK = 1, TEXT = 2;
    /** So lang darf ein geratener Begriff sein, in Zeichen und in Byte. */
    static final int LETTERS = 24, MOST_TEXT = 2 * LETTERS;
    /** In diesen Stuecken reist das Album mit den Spielstaenden; ein ganzes waere fuer ein Paket viel zu gross. */
    static final int PAGE = 240;
    /** Eingabe „Weiter“, darueber die Stelle, auf die sie sich bezieht. */
    static final int NEXT = 1, PLACE = 1;

    /** In der Nachricht neben „fertig“: Hier wurde noch nichts getippt, was schon da ist, bleibt. So geht beim Neuoeffnen der App nichts verloren. */
    static final int UNTOUCHED = 2;

    static final class Artist extends Seat {
        boolean done; // mit dem laufenden Schritt fertig, oder in der Vorfuehrung: moechte weiter
        byte[] draft = {}; // geratener Begriff, solange daran getippt wird. Nur beim Gastgeber
    }

    /** Ein Beitrag. Die Daten aendern sich nie, es entstehen neue: Die Anzeige liest sie in einem anderen Thread. */
    static final class Work {
        static final Work EMPTY = new Work(NONE, new byte[0]);
        final int type, total;
        final byte[] data;
        final int[] got; // angekommene Bytes je Stueck

        private Work(int type, int total, byte[] data, int[] got) {
            this.type = type;
            this.total = total;
            this.data = data;
            this.got = got;
        }

        Work(int type, byte[] data) {
            this(type, data.length, data, new int[(data.length + PAGE - 1) / PAGE]);
            for (int p = 0; p < got.length; p++) got[p] = size(p);
        }

        private int size(int page) { return Math.min(PAGE, total - page * PAGE); }

        /** So viele Bytes vom Anfang an sind lueckenlos da. */
        int have() {
            int n = 0;
            for (int g : got) {
                n += g;
                if (g < PAGE) break;
            }
            return n;
        }

        boolean complete() { return have() == total; }
        boolean filled() { return type != NONE; }
        String text() { return type == TEXT ? clean(new String(data, 0, have(), StandardCharsets.UTF_8)) : ""; }

        private static Work blank(int type, int total) { return new Work(type, total, new byte[total], new int[(total + PAGE - 1) / PAGE]); }

        /** Ergaenzt, was hier noch fehlt, aus einem frueheren Stand. */
        private Work fill(Work old) {
            if (old.type != type || complete()) return this;
            if (old.total == total && old.complete()) return old;
            byte[] all = data.clone();
            int[] parts = got.clone();
            for (int p = 0; p < parts.length && p < old.got.length; p++) {
                int n = Math.min(old.got[p], size(p));
                if (n <= parts[p]) continue;
                System.arraycopy(old.data, p * PAGE, all, p * PAGE, n);
                parts[p] = n;
            }
            return new Work(type, total, all, parts);
        }
    }

    final Artist[] artists = new Artist[SLOTS];
    /** Plaetze in der Reihenfolge, in der die Begriffe wandern; so viele Begriffe gibt es auch. */
    int[] order = {};
    String[] words = {};
    /** Beitraege: je Begriff SLOTS, der Reihe nach. */
    final Work[] album = new Work[SLOTS * SLOTS];
    int step, stage;
    /** Vorfuehrung: welcher Begriff und was davon, siehe place. */
    int page, at;

    Sketch() { Arrays.fill(album, Work.EMPTY); }

    @Override int kind() { return SKETCH; }
    @Override Seat[] seats() { return artists.clone(); }
    @Override Seat join(int slot) { return artists[slot] = new Artist(); }
    @Override void vacate(int slot) { artists[slot] = null; }
    @Override Seat figure(int slot) { return artists[slot]; }
    @Override int champion() { return -1; }
    /** Niemand gewinnt: Die Krone bleibt, wo sie war. */
    @Override int winners() {
        int all = 0;
        for (int s = 0; s < SLOTS; s++) if (artists[s] != null && artists[s].crown) all |= 1 << s;
        return all;
    }
    @Override boolean counts() { return false; }
    /** Allein geht es nicht weiter, in der Party kommt dann aber ein anderes Spiel. */
    @Override int needed() { return phase == END && next == SKETCH ? 2 : 1; }
    @Override void drop(int slot) { artists[slot].done = false; }

    // ---- Wer macht was ----

    int chains() { return order.length; }

    /** An welcher Stelle der Reihe sitzt dieser Platz? -1: schaut zu. */
    int rank(int slot) {
        for (int i = 0; i < order.length; i++) if (order[i] == slot) return i;
        return -1;
    }

    /** Welchen Begriff hat dieser Platz in diesem Schritt? So hat jeder jeden genau einmal. */
    int chain(int slot, int step) { return Math.floorMod(rank(slot) - step, order.length); }
    /** Von wem ist dieser Beitrag? */
    int author(int chain, int entry) { return order[(chain + entry) % order.length]; }
    Work work(int chain, int entry) { return album[chain * SLOTS + entry]; }
    private void put(int chain, int entry, Work w) { album[chain * SLOTS + entry] = w; }

    /** Worauf sich dieser Beitrag bezieht: der letzte davor, zu dem jemandem etwas eingefallen ist; -1: der Begriff selbst. */
    int source(int chain, int entry) {
        for (int e = entry - 1; e >= 0; e--) if (work(chain, e).filled()) return e;
        return -1;
    }

    /** Ist zu malen oder zu raten? */
    int job(int chain, int entry) {
        int from = source(chain, entry);
        return from < 0 || work(chain, from).type == TEXT ? INK : TEXT;
    }

    /** Der Begriff oder das Geratene an dieser Stelle. */
    String word(int chain, int entry) { return entry < 0 ? words[chain] : work(chain, entry).text(); }

    /** Wie viele haben noch zu tun oder wuerden noch zuschauen? */
    int active() {
        int n = 0;
        for (int s : order) if (artists[s] != null && !artists[s].left) n++;
        return n;
    }

    private int finished() {
        int n = 0;
        for (int s : order) if (artists[s] != null && !artists[s].left && artists[s].done) n++;
        return n;
    }

    /** So viele muessen „Weiter“ tippen: die Haelfte. */
    int quorum() { return (active() + 1) / 2; }
    int votes() { return finished(); }

    /** Nummer der gerade gezeigten Stelle. */
    int place() { return page * 8 + at + 1; }
    /** Ist die Geschichte dieses Begriffs durch und alles zusammen zu sehen? */
    boolean overview() { return at == order.length; }

    /** Nur Zeichen, die sich ueberall darstellen lassen, und nicht zu viele. */
    static String clean(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < LETTERS; i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c) && c < 0x250 || " -!?.,'&+".indexOf(c) >= 0) b.append(c);
        }
        return b.toString();
    }

    // ---- Ablauf ----

    @Override void newRound(Random random) {
        int king = crowned();
        round++;
        phase = COUNTDOWN;
        timer = 4 * RATE;
        step = stage = page = at = 0;
        Arrays.fill(album, Work.EMPTY);
        int n = 0;
        int[] in = new int[SLOTS];
        for (int s = 0; s < SLOTS; s++) {
            if (artists[s] == null) continue;
            Artist fresh = new Artist();
            fresh.inherit(artists[s]);
            fresh.crown = (king >> s & 1) != 0;
            artists[s] = fresh;
            int k = random.nextInt(n + 1);
            in[n++] = in[k];
            in[k] = s;
        }
        order = Arrays.copyOf(in, n);
        words = Words.draw(n, random);
    }

    @Override boolean listens() { return phase == PLAY && stage == SHOW; }

    @Override void apply(int slot, int input) {
        Artist a = artists[slot];
        if (phase == PLAY && stage == SHOW && (input & NEXT) != 0 && input >> PLACE == place() && !a.left) a.done = true;
    }

    @Override void predict(int slot, int input) {}

    /** Beitrag eines Mitspielers: laufende Nummer der Runde, Schritt, fertig?, ab welchem Byte, Daten. Jede Nachricht darf fehlen oder mehrfach kommen. */
    @Override void mail(int slot, byte[] data) {
        if (data.length < 6 || phase != PLAY || stage == SHOW || slot < 0 || artists[slot] == null || rank(slot) < 0) return;
        seal();
        ByteBuffer b = ByteBuffer.wrap(data);
        int of = b.getShort(), entry = b.get(), flags = b.get(), from = b.getShort() & 0xFFFF;
        byte[] more = new byte[b.remaining()];
        b.get(more);
        if (of != (short) round || entry < 0 || entry > step || entry == step && stage == READ) return;
        int chain = chain(slot, entry), type = job(chain, entry);
        Work w = work(chain, entry);
        boolean now = entry == step;
        if (!now && !w.filled()) return; // zu spaet, der Naechste hat sich schon auf etwas anderes bezogen
        if (type == TEXT) {
            if (from != 0 || more.length > MOST_TEXT) return;
            if (now && (flags & UNTOUCHED) == 0) artists[slot].draft = more;
            else if (now) more = artists[slot].draft;
            else if (more.length > w.total) put(chain, entry, new Work(TEXT, more));
        } else {
            if (from % Ink.ITEM != 0 || more.length % Ink.ITEM != 0 || from > w.total || from + more.length > Ink.MOST) return;
            if (from + more.length > w.total) {
                byte[] all = Arrays.copyOf(w.data, from + more.length);
                System.arraycopy(more, 0, all, from, more.length);
                put(chain, entry, w = new Work(INK, all));
            }
        }
        if (now) artists[slot].done = (flags & 1) != 0 && (type == TEXT || from + more.length == w.total);
    }

    /** Eben erst uebernommen: Was nicht mehr ganz angekommen ist, endet hier, und wer es gemacht hat, schickt den Rest noch einmal. */
    private void seal() {
        for (int i = 0; i < album.length; i++) if (!album[i].complete()) album[i] = new Work(album[i].type, Arrays.copyOf(album[i].data, album[i].have() / Ink.ITEM * Ink.ITEM));
    }

    @Override void advance(Random random) {
        tick++;
        if (timer > 0) timer--;
        if (phase == END) return;
        seal();
        if (phase == COUNTDOWN) {
            if (timer > 0) return;
            phase = PLAY;
            begin(READ);
        } else if (stage == SHOW) {
            if (timer == 0 || votes() >= quorum()) turnPage(random);
        } else if (active() < 2) {
            collect(); // allein gibt es niemanden mehr zum Weitergeben
            show(random);
        } else if (stage == READ) {
            if (timer == 0) begin(WORK);
        } else if (finished() == active() || stage == GRACE && timer == 0) {
            collect();
            if (++step == order.length) show(random);
            else begin(READ);
        } else if (timer == 0) begin(GRACE);
    }

    private void begin(int stage) {
        this.stage = stage;
        timer = stage == READ ? READING : stage == WORK ? TIME : LATE;
        if (stage != READ) return;
        for (Artist a : artists) if (a != null) {
            a.done = false;
            a.draft = new byte[0];
        }
    }

    /** Ende eines Schritts: Was geraten wurde, kommt ins Album, leere Blaetter fliegen heraus. */
    private void collect() {
        for (int s : order) {
            int chain = chain(s, step);
            Work w = work(chain, step);
            if (artists[s] != null && job(chain, step) == TEXT) {
                String said = clean(new String(artists[s].draft, StandardCharsets.UTF_8)).trim();
                w = said.isEmpty() ? Work.EMPTY : new Work(TEXT, said.getBytes(StandardCharsets.UTF_8));
            } else if (w.type == INK && !Ink.visible(w.data, w.total)) w = Work.EMPTY;
            put(chain, step, w);
        }
    }

    private void show(Random random) {
        stage = SHOW;
        page = -1;
        at = order.length;
        turnPage(random);
    }

    private void turnPage(Random random) {
        for (Artist a : artists) if (a != null) a.done = false;
        if (overview()) {
            page++;
            at = -1;
            while (page < order.length && !told(page)) page++; // zu diesem Begriff ist niemandem etwas eingefallen
            if (page >= order.length) {
                page = order.length - 1;
                at = order.length;
                phase = END;
                timer = 8 * RATE;
                settle(random);
                return;
            }
        } else do at++; while (!overview() && !work(page, at).filled());
        timer = overview() ? OVERVIEW : at >= 0 && work(page, at).type == INK ? PICTURE : WORDS;
    }

    boolean told(int chain) {
        for (int e = 0; e < order.length; e++) if (work(chain, e).filled()) return true;
        return false;
    }

    /** Uebernimmt vom vorigen Stand derselben Runde, was in diesem Paket nicht steckt. */
    @Override void adopt(Game old) {
        if (!(old instanceof Sketch) || old.round != round || old.game != game) return;
        for (int i = 0; i < album.length; i++) album[i] = album[i].fill(((Sketch) old).album[i]);
    }

    // ---- Uebertragung ----

    @Override protected void write(ByteBuffer b) {
        b.put((byte) order.length).put((byte) step).put((byte) stage).put((byte) page).put((byte) at);
        for (int s : order) b.put((byte) s);
        for (String w : words) {
            byte[] raw = w.getBytes(StandardCharsets.UTF_8);
            b.put((byte) raw.length).put(raw);
        }
        for (Artist a : artists) {
            b.put((byte) (a == null ? 0 : 1 | (a.left ? 2 : 0) | (a.crown ? 4 : 0) | (a.done ? 8 : 0)));
            if (a != null) b.putInt(a.id).putInt(a.ack).putShort((short) a.wins).put((byte) a.talent).put((byte) a.losses).put((byte) a.gift).put((byte) a.gift2);
        }
        int n = order.length;
        for (int c = 0; c < n; c++) for (int e = 0; e < n; e++) b.putShort((short) (work(c, e).type << 13 | work(c, e).total));
        // Dazu zwei Stuecke des Albums: eines aus dem, was als Naechstes gebraucht wird, und reihum eines von allem
        page(b, Math.max(0, step - 1), n);
        page(b, 0, n);
    }

    /** Ein Stueck der Beitraege ab diesem Schritt, mit jedem Stand das naechste. */
    private void page(ByteBuffer b, int from, int n) {
        int many = 0;
        for (int c = 0; c < n; c++) for (int e = from; e < n; e++) many += work(c, e).got.length;
        int which = many == 0 ? -1 : Math.floorMod(tick, many);
        for (int c = 0; which >= 0 && c < n; c++)
            for (int e = from; e < n; e++) {
                Work w = work(c, e);
                if (which >= w.got.length) {
                    which -= w.got.length;
                    continue;
                }
                b.put((byte) (c * SLOTS + e)).put((byte) which).put((byte) w.got[which]).put(w.data, which * PAGE, w.got[which]);
                return;
            }
        b.put((byte) -1);
    }

    @Override protected boolean read(ByteBuffer b) {
        int n = b.get();
        step = b.get();
        stage = b.get();
        page = b.get();
        at = b.get();
        if (n < 0 || n > SLOTS || step < 0 || step > n || stage < READ || stage > SHOW || step == n && n > 0 && stage != SHOW || page < 0 || page > 0 && page >= n || at < -1 || at > n) return false;
        order = new int[n];
        int seen = 0;
        for (int i = 0; i < n; i++) {
            order[i] = b.get();
            if (order[i] < 0 || order[i] >= SLOTS) return false;
            seen |= 1 << order[i];
        }
        if (Integer.bitCount(seen) != n) return false;
        words = new String[n];
        for (int i = 0; i < n; i++) {
            byte[] raw = new byte[b.get() & 0xFF];
            b.get(raw);
            words[i] = new String(raw, StandardCharsets.UTF_8);
        }
        for (int s = 0; s < SLOTS; s++) {
            int flags = b.get();
            if ((flags & 1) == 0) continue;
            Artist a = artists[s] = new Artist();
            a.left = (flags & 2) != 0;
            a.crown = (flags & 4) != 0;
            a.done = (flags & 8) != 0;
            a.id = b.getInt();
            a.ack = b.getInt();
            a.wins = b.getShort();
            a.talent = b.get();
            a.losses = b.get();
            a.gift = b.get();
            a.gift2 = b.get();
        }
        for (int c = 0; c < n; c++)
            for (int e = 0; e < n; e++) {
                int all = b.getShort() & 0xFFFF, type = all >> 13, total = all & 0x1FFF;
                if (type > TEXT || total > (type == INK ? Ink.MOST : type == TEXT ? MOST_TEXT : 0)) return false;
                if (type != NONE) put(c, e, Work.blank(type, total));
            }
        for (int i = 0; i < 2; i++) {
            int which = b.get();
            if (which == -1) continue;
            int page = b.get(), size = b.get() & 0xFF;
            if (which < 0 || which >= album.length || page < 0 || page >= album[which].got.length || size > album[which].size(page)) return false;
            b.get(album[which].data, page * PAGE, size);
            album[which].got[page] = size;
        }
        return true;
    }
}
