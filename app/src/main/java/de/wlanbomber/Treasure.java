package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Aufbauspiel auf der Schatzinsel: Baeume faellen, Steine brechen, Haeuser bauen, die das von selbst tun, verkaufen, Werkzeug verbessern
 * und Bruecken schlagen. Soldaten aus der Kaserne laufen mit und reissen fremde Haeuser ein. Wer die Truhe in der Mitte zuerst oeffnet, gewinnt. Was schon erkundet ist, weiss nur die Anzeige jedes Geraets.
 */
final class Treasure extends Game {
    /** Eingabe: Richtung 1 bis 32, dazu Arbeiten und je Schritt hoechstens ein Befehl mit Nummer. */
    static final int WORK = 64, BUILD = 1 << 7, SELL = 2 << 7, BUY = 3 << 7, TRAIN = 4 << 7, NUMBER = 10;
    /** Haeuser. */
    static final int LUMBER = 0, QUARRY = 1, MARKET = 2, STORE = 3, TOWER = 4, BARRACKS = 5, HOUSES = 6;
    static final int PATH = HOUSES; // wird wie ein Haus gebaut, kostet nichts und liegt unter der Figur
    static final int UNPAVE = HOUSES + 1; // reisst den Weg unter der Figur wieder ab
    static final int[] HOUSE_WOOD = {10, 14, 20, 16, 10, 30}, HOUSE_STONE = {0, 4, 12, 10, 10, 26};
    /** Haeuser je Spieler. Erst wenn fast alle so viel bauen, braucht der Stand mehr als ein Paket. */
    static final int MOST = 40;
    /** Verbesserungen. */
    static final int AXE = 0, PICK = 1, BOOTS = 2, CREW = 3, SCOPE = 4, TOOLS = 5;
    static final int[][] PRICE = {{20, 45, 90}, {40, 140, 100}, {25, 55, 100}, {40, 80, 130}, {15, 40}};
    /** Die Hacke ist im Langzeitmodus teurer, denn an ihr haengt der Weg durch den Granit. */
    static final int[] LONG_PICK = {60, 280, 200};
    /** So viel passt von allem ohne Lager hinein, und so viel mehr mit jedem Lager. Die Kaserne kostet absichtlich mehr als ohne Lager Platz hat. */
    static final int ROOM = 25, STORE_ROOM = 40;
    static final int BRIDGE_WOOD = 12, BRIDGE_STONE = 8;
    /** Truppen: Schwertkaempfer reissen Haeuser ein, Bogenschuetzen treffen aus der Ferne, vor allem Schwertkaempfer. */
    static final int SWORDSMAN = 0, ARCHER = 1;
    /** Was man an der Kaserne befiehlt: ausbilden (0 und 1 wie oben), einen mehr dieser Art mitnehmen, Verletzte heimschicken. */
    static final int MORE = 2, HEAL = 4;
    static final int RANGE = 5, HOUSE_RANGE = 3; // Reichweite der Bogenschuetzen
    /** So viele Kasernen je Spieler; jede bildet TROOP je Art aus, und ab der zweiten laufen je EXTRA mehr mit. */
    static final int CAMPS = 4, EXTRA = 2;
    /** Soldaten: Preis in Muenzen, so viele laufen bei einer Kaserne mit und so viele gibt es dort je Art, Ausbildung in Zehntelsekunden, was sie und Haeuser aushalten. */
    static final int SOLDIER = 25, TROOP = 5, DRILL = 50, BRAVE = 10, WALLS = 40;
    static final int SIGHT = 8; // so weit sehen Soldaten fremde Soldaten
    static final int GUARD = 5; // so nahe bei der Truhe stoeren fremde Soldaten
    static final int REACH = 8; // so weit laufen Arbeiter
    /** Startitems, zugleich Nummern der Zeichen. */
    static final int WOOD = 1, STONE = 2, COINS = 3, GOOD_AXE = 4, GOOD_PICK = 5, GOOD_BOOTS = 6, HUT = 7;
    static final int[] GIFTS = {WOOD, STONE, COINS, GOOD_AXE, GOOD_PICK, GOOD_BOOTS, HUT};
    static final int LIMIT = 10 * 60 * RATE, LONG_LIMIT = 60 * 60 * RATE;
    /** Langzeitmodus: So viele Schloesser hat die Truhe. Einen Schluessel gibt es fuer jedes zerstoerte fremde Haus oder fuer viel Geld. */
    static final int KEYS = 10, KEY = TOOLS, KEY_PRICE = 500;
    private static final float BODY = 0.3f;

    static final class Settler extends Seat {
        float x, y;
        int face; // 0 bis 31, im Uhrzeigersinn ab rechts
        int work, target = -1; // Fortschritt an diesem Feld
        int wood, stone, coins, sector, keys;
        int mix = -1; // so viele der Begleiter sollen Schwertkaempfer sein, -1: wie sie kommen
        final int[] level = new int[TOOLS];
        // Nur fuer Computersiedler auf dem fuehrenden Geraet
        int[] path;
        boolean held; // haelt seit dem letzten Baum oder Stein die Taste
        int step, rest, stuck;
        boolean ready, raided; // Ueberfall vorbereitet, erledigt
        float lastX, lastY;
    }

    static final class House {
        int type, owner, cell, clock, hp = WALLS;
        /** Warteschlange der Kaserne: nach einer fuehrenden Eins je Auftrag ein Bit, der vorderste zuerst und schon in Ausbildung. */
        int queue = 1;

        int queued() { return 31 - Integer.numberOfLeadingZeros(queue); }
        /** Art des Auftrags an dieser Stelle. */
        int order(int i) { return queue >> queued() - 1 - i & 1; }
    }

    static final class Soldier {
        int id, owner, kind, hp = BRAVE, face, rest;
        float x, y;
        boolean fighting, with = true; // laeuft mit, sonst wartet er in der Kaserne
        int base = -1; // Feld der Kaserne, zu der er gehoert
        boolean housed; // ist gerade drin: unsichtbar, sicher vor Tuermen und erholt sich
        // Nur auf dem fuehrenden Geraet: Weg zum fremden Soldaten, auf den er es abgesehen hat
        short[] way;
    }

    final Settler[] settlers = new Settler[SLOTS];
    final List<House> houses = new ArrayList<>();
    final List<Soldier> soldiers = new ArrayList<>();
    private final short[][] fields = new short[SLOTS][]; // Wege der Soldaten zu ihrem Anfuehrer, nur auf dem fuehrenden Geraet
    private int recruits;
    int number, many = 2, winner = -1, clock;
    Island land;
    /** Gefaellt, abgebaut oder ueberbrueckt, nach Island.index. */
    byte[] changed = new byte[0];
    /** Wege: Darauf waechst nichts nach. */
    final boolean[] paths = new boolean[Island.N * Island.N];

    @Override int kind() { return TREASURE; }

    @Override Seat[] seats() {
        Seat[] out = new Seat[SLOTS];
        for (int s = 0; s < SLOTS; s++) if (settlers[s] != null && !settlers[s].bot) out[s] = settlers[s];
        return out;
    }

    @Override Seat join(int slot) { return settlers[slot] = new Settler(); }
    @Override void vacate(int slot) { settlers[slot] = null; }
    @Override void drop(int slot) { settlers[slot].work = 0; }
    @Override int champion() { return winner; }
    @Override Seat figure(int slot) { return settlers[slot]; }

    private void prepare(int number, int many) {
        this.number = number;
        this.many = many;
        land = Island.get(number, many);
        changed = new byte[(land.changing + 7) / 8];
    }

    @Override void newRound(Random random) {
        round++;
        phase = COUNTDOWN;
        timer = 4 * RATE;
        clock = 0;
        int king = crowned(), humans = 0, bots = 0;
        winner = -1;
        houses.clear();
        soldiers.clear();
        Arrays.fill(paths, false);
        for (Settler p : settlers) if (p != null && !p.bot) humans++;
        int want = bots(humans, 2);
        for (int s = 0; s < SLOTS; s++) if (settlers[s] != null && settlers[s].bot && ++bots > want) settlers[s] = null;
        for (int s = 0; s < SLOTS && bots < want; s++)
            if (settlers[s] == null) {
                (settlers[s] = new Settler()).bot = true;
                bots++;
            }
        List<Integer> order = new ArrayList<>();
        for (int s = 0; s < SLOTS; s++) if (settlers[s] != null) order.add(s);
        Collections.shuffle(order, random);
        prepare(random.nextInt(30000), Math.max(2, order.size()));
        for (int i = 0; i < order.size(); i++) {
            int s = order.get(i);
            Settler p = new Settler();
            p.inherit(settlers[s]);
            settlers[s] = p;
            p.crown = (king >> s & 1) != 0;
            p.sector = i;
            p.x = Island.x(home(p));
            p.y = Island.y(home(p)) + 1.4f;
            p.face = 8;
            p.wood = 10;
            for (int gift : new int[] {p.gift, p.gift2}) {
                if (gift == WOOD) p.wood += 25;
                else if (gift == STONE) p.stone += 20;
                else if (gift == COINS) p.coins += 40;
                else if (gift == GOOD_AXE) p.level[AXE] = 1;
                else if (gift == GOOD_PICK) p.level[PICK] = 1;
                else if (gift == GOOD_BOOTS) p.level[BOOTS] = 1;
                else if (gift == HUT) house(LUMBER, s, home(p) + 2);
            }
        }
    }

    private void house(int type, int owner, int cell) {
        House h = new House();
        h.type = type;
        h.owner = owner;
        h.cell = cell;
        houses.add(h);
    }

    int home(Settler p) { return land.homes[p.sector]; }
    boolean changed(int cell) { return land.index[cell] >= 0 && (changed[land.index[cell] >> 3] >> (land.index[cell] & 7) & 1) != 0; }
    private void flip(int cell) { changed[land.index[cell] >> 3] ^= (byte) (1 << (land.index[cell] & 7)); }

    /** Was hier jetzt ist: gefaellte Baeume sind Wiese, ueberbruecktes Wasser bleibt Wasser, siehe open. */
    int at(int cell) { return land.kind[cell] >= Island.TREE && changed(cell) ? Island.GRASS : land.kind[cell]; }
    boolean open(int cell) { return cell != land.chest && (at(cell) == Island.GRASS || land.kind[cell] == Island.WATER && changed(cell)); }

    private boolean free(Settler p, float x, float y) {
        for (int i = 0; i < 4; i++) {
            int c = Island.cell(x + (i % 2 == 0 ? -BODY : BODY), y + (i < 2 ? -BODY : BODY));
            if (!open(c) && !(p.talent == World.PHASER && (at(c) == Island.TREE || at(c) == Island.ROCK))) return false;
        }
        return true;
    }

    float pace(Settler p) { return (0.112f + 0.017f * p.level[BOOTS]) * (p.talent == World.RUNNER ? 1.4f : 1); }

    private void walk(Settler p, int input) {
        int dir = input & 63;
        if (dir == 0 || dir > 32) return;
        p.face = dir - 1;
        double a = p.face * Math.PI / 16;
        float dx = (float) Math.cos(a) * pace(p), dy = (float) Math.sin(a) * pace(p);
        boolean caught = !free(p, p.x, p.y); // sollte nicht vorkommen, dann aber wenigstens hinauslassen
        if (caught || free(p, p.x + dx, p.y)) p.x += dx;
        if (caught || free(p, p.x, p.y + dy)) p.y += dy;
        p.x = Math.max(1, Math.min(Island.N - 1, p.x));
        p.y = Math.max(1, Math.min(Island.N - 1, p.y));
    }

    /** Feld direkt vor der Figur. */
    int front(Settler p) {
        double a = p.face * Math.PI / 16;
        return Island.cell(p.x + (float) Math.cos(a) * 0.95f, p.y + (float) Math.sin(a) * 0.95f);
    }

    /** Erstes Hindernis in dieser Richtung, an dem man arbeiten kann: Baum, Stein oder Wasser gleich neben Begehbarem; sonst -1. */
    private int ahead(Settler p, double angle) {
        for (float far = 0.3f; far < 1.2f; far += 0.1f) {
            int c = Island.cell(p.x + (float) Math.cos(angle) * far, p.y + (float) Math.sin(angle) * far);
            if (open(c)) continue;
            if (at(c) > Island.GRASS) return c;
            if (at(c) != Island.WATER) return -1;
            for (int d : new int[] {1, -1, Island.N, -Island.N}) if (c + d >= 0 && c + d < land.kind.length && open(c + d)) return c;
            return -1;
        }
        return -1;
    }

    /** Woran die Figur hier arbeiten wuerde: Truhe, was vor ihr ist, sonst der naechste Baum oder Stein, sonst das naechste Wasser; -1 wenn nichts. */
    int reach(Settler p) {
        if (Math.hypot(Island.x(land.chest) - p.x, Island.y(land.chest) - p.y) < 1.7) return land.chest;
        for (int turn : new int[] {0, 2, -2, 4, -4}) { // geradeaus, sonst leicht daneben, etwa schraeg am Ufer
            int cell = ahead(p, (p.face + turn) * Math.PI / 16);
            if (cell < 0) continue;
            int gap = Math.abs(cell - Island.cell(p.x, p.y)), bank = turn == 0 || at(cell) != Island.WATER || gap == 1 || gap == Island.N ? -1 : bank(p);
            return bank >= 0 ? bank : cell; // lieber das Wasser direkt nebenan als das schraeg gegenueber
        }
        int best = -1;
        double near = 1.4;
        int cx = (int) p.x, cy = (int) p.y;
        for (int y = Math.max(0, cy - 1); y <= Math.min(Island.N - 1, cy + 1); y++)
            for (int x = Math.max(0, cx - 1); x <= Math.min(Island.N - 1, cx + 1); x++) {
                double far = Math.hypot(x + 0.5 - p.x, y + 0.5 - p.y);
                if (at(y * Island.N + x) <= Island.GRASS || far >= near) continue;
                near = far;
                best = y * Island.N + x;
            }
        return best >= 0 ? best : bank(p);
    }

    /** Naechstes Wasser gleich neben der Figur, egal wohin sie schaut, etwa wenn sie am Ufer entlanglaeuft; sonst -1. */
    private int bank(Settler p) {
        int own = Island.cell(p.x, p.y), best = -1;
        double near = 1.6;
        if (!open(own)) return -1;
        for (int d : new int[] {1, -1, Island.N, -Island.N}) {
            int c = own + d;
            if (c < 0 || c >= land.kind.length || at(c) != Island.WATER || open(c)) continue;
            double far = Math.hypot(Island.x(c) - p.x, Island.y(c) - p.y);
            if (far >= near) continue;
            near = far;
            best = c;
        }
        return best;
    }

    /** So viele Schritte dauert die Arbeit an diesem Feld, 0 wenn sie noch nicht geht. */
    int effort(Settler p, int cell) {
        if (cell < 0) return 0;
        if (cell == land.chest) return guarded(p) ? 0 : !lasting() ? 5 * RATE : p.keys < KEYS ? 0 : 15 * RATE;
        switch (at(cell)) {
            case Island.TREE: return 36 - 8 * p.level[AXE];
            case Island.ROCK: return 48 - 10 * p.level[PICK];
            case Island.GRANITE: return p.level[PICK] < strength() ? 0 : p.level[PICK] == 2 ? 100 : 60;
            case Island.WATER: return !changed(cell) && p.wood >= BRIDGE_WOOD && p.stone >= BRIDGE_STONE ? 30 : 0;
            default: return 0;
        }
    }

    /** Stehen fremde Soldaten bei der Truhe? Dann laesst sie sich nicht oeffnen, und wer dabei war, faengt danach von vorn an. */
    boolean guarded(Settler p) {
        for (Soldier m : soldiers)
            if (m.hp > 0 && settlers[m.owner] != p && Math.hypot(m.x - Island.x(land.chest), m.y - Island.y(land.chest)) < GUARD) return true;
        return false;
    }

    /** Welche Hacke der Granit braucht. */
    int strength() { return lasting() ? 3 : 2; }

    int room(int slot) {
        int n = ROOM;
        for (House h : houses) if (h.owner == slot && h.type == STORE) n += STORE_ROOM;
        return n;
    }

    int count(int slot, int type) {
        int n = 0;
        for (House h : houses) if (h.owner == slot && (type < 0 || h.type == type)) n++;
        return n;
    }

    /** Jedes weitere Haus derselben Art kostet die Haelfte mehr. */
    int woodFor(int slot, int type) { return HOUSE_WOOD[type] * (2 + count(slot, type)) / 2; }
    int stoneFor(int slot, int type) { return HOUSE_STONE[type] * (2 + count(slot, type)) / 2; }
    int price(Settler p, int tool) {
        if (tool == KEY) return lasting() && p.keys < KEYS ? KEY_PRICE : 0;
        int[] prices = lasting() && tool == PICK ? LONG_PICK : PRICE[tool];
        return p.level[tool] >= prices.length ? 0 : prices[p.level[tool]];
    }

    /** Bauplatz: vor der Figur, sonst unter ihr; -1 wenn dort nichts hinpasst. */
    int spot(Settler p) {
        int front = front(p), own = Island.cell(p.x, p.y);
        return buildable(front) ? front : buildable(own) ? own : -1;
    }

    /** Passt hier ein Weg hin? Ueberall, wo man auf freiem Land steht. */
    boolean pavable(int cell) {
        if (paths[cell] || cell == land.chest || at(cell) != Island.GRASS) return false;
        for (House h : houses) if (h.cell == cell) return false;
        return true;
    }

    boolean buildable(int cell) {
        if (cell == land.chest || at(cell) != Island.GRASS) return false;
        for (int i = 0; i < many; i++) if (Island.far(cell, land.homes[i]) < 1.5) return false;
        for (House h : houses) if (h.cell == cell) return false;
        return true;
    }

    /** Verkaufen und einkaufen geht an der eigenen Basis, verkaufen auch am eigenen Markt. */
    boolean atHome(Settler p) { return Math.hypot(Island.x(home(p)) - p.x, Island.y(home(p)) - p.y) < 3; }
    boolean atMarket(int slot) {
        for (House h : houses) if (h.owner == slot && h.type == MARKET && Math.hypot(Island.x(h.cell) - settlers[slot].x, Island.y(h.cell) - settlers[slot].y) < 2.5) return true;
        return false;
    }

    /** Eigene Kaserne in der Naehe, am liebsten die mit der kuerzesten Warteschlange. */
    House barracks(int slot) {
        House best = null;
        for (House h : houses)
            if (h.owner == slot && h.type == BARRACKS && Math.hypot(Island.x(h.cell) - settlers[slot].x, Island.y(h.cell) - settlers[slot].y) < 2.5 && (best == null || h.queued() < best.queued())) best = h;
        return best;
    }

    /** Alle Soldaten dieser Art samt denen in Ausbildung. */
    int troop(int slot, int kind) {
        int n = 0;
        for (Soldier m : soldiers) if (m.owner == slot && m.kind == kind) n++;
        for (House h : houses) if (h.owner == slot && h.type == BARRACKS) for (int i = 0; i < h.queued(); i++) if (h.order(i) == kind) n++;
        return n;
    }

    int troop(int slot) { return troop(slot, SWORDSMAN) + troop(slot, ARCHER); }

    private int camps(int slot) { return Math.max(1, Math.min(CAMPS, count(slot, BARRACKS))); }

    /** So viele gibt es je Art hoechstens. */
    int most(int slot) { return TROOP * camps(slot); }

    /** So viele laufen hoechstens mit. */
    int escort(int slot) { return TROOP + EXTRA * (camps(slot) - 1); }

    /** Lohnt sich kein weiteres Haus dieser Art? Ein Markt verkauft schon alles. */
    boolean enough(int slot, int type) { return type == MARKET && count(slot, type) > 0 || type == BARRACKS && count(slot, type) >= CAMPS; }

    /** Wie viele dieser Art mitlaufen (with) oder in der Kaserne bleiben. */
    int squad(int slot, int kind, boolean with) {
        int n = 0;
        for (Soldier m : soldiers) if (m.owner == slot && m.kind == kind && m.with == with) n++;
        return n;
    }

    @Override void apply(int slot, int input) {
        Settler p = settlers[slot];
        if (phase != PLAY || p.left) return;
        walk(p, input);
        if (labour(p, input) && p.work >= effort(p, p.target)) finish(slot, p);
        command(slot, p, input >> 7 & 7, input >> NUMBER & 7);
    }

    /** Liefert, ob gerade an etwas gearbeitet wird. */
    private boolean labour(Settler p, int input) {
        if ((input & WORK) == 0) p.held = false;
        int cell = (input & WORK) == 0 ? -1 : reach(p);
        if (cell >= 0 && p.held && !p.bot && at(cell) == Island.WATER) cell = -1; // nach dem Faellen nicht aus Versehen eine Bruecke
        if (effort(p, cell) == 0) cell = -1;
        if (cell != p.target) p.work = 0;
        p.target = cell;
        if (cell < 0) return false;
        p.work++;
        return true;
    }

    private void finish(int slot, Settler p) {
        int cell = p.target;
        p.held = at(cell) != Island.WATER;
        p.work = 0;
        p.target = -1;
        if (cell == land.chest) {
            if (winner < 0) winner = slot;
            return;
        }
        switch (at(cell)) {
            case Island.TREE: gain(slot, 3, 0); break;
            case Island.ROCK: gain(slot, 0, 3); break;
            case Island.GRANITE: gain(slot, 0, 5); break;
            default:
                p.wood -= BRIDGE_WOOD;
                p.stone -= BRIDGE_STONE;
        }
        flip(cell);
    }

    private void command(int slot, Settler p, int what, int n) {
        if (what == BUILD >> 7 && n == UNPAVE) paths[Island.cell(p.x, p.y)] = false;
        else if (what == BUILD >> 7 && n == PATH) {
            int cell = Island.cell(p.x, p.y);
            if (pavable(cell)) paths[cell] = true;
        } else if (what == BUILD >> 7 && n < HOUSES) {
            int cell = spot(p), wood = woodFor(slot, n), stone = stoneFor(slot, n);
            if (cell < 0 || p.wood < wood || p.stone < stone || count(slot, -1) >= MOST || enough(slot, n)) return;
            p.wood -= wood;
            p.stone -= stone;
            house(n, slot, cell);
        } else if (what == TRAIN >> 7) {
            House h = barracks(slot);
            if (h == null) return;
            if (n < MORE) {
                if (p.coins < SOLDIER || troop(slot, n) >= most(slot) || h.queued() >= 2 * TROOP) return;
                p.coins -= SOLDIER;
                h.queue = h.queue << 1 | n;
            } else if (n < HEAL) swap(slot, p, n - MORE);
            else if (n == HEAL) for (Soldier m : soldiers) if (m.owner == slot && m.hp < BRAVE) m.with = false;
        } else if (what == SELL >> 7 && n < 4 && (atHome(p) || atMarket(slot))) {
            int have = n < 2 ? p.wood : p.stone, sold = n % 2 == 0 ? Math.min(10, have) : have;
            if (n < 2) p.wood -= sold;
            else p.stone -= sold;
            p.coins = Math.min(9999, p.coins + sold * (n < 2 ? 1 : 2));
        } else if (what == BUY >> 7 && n <= KEY && atHome(p)) {
            int price = price(p, n);
            if (price == 0 || p.coins < price) return;
            p.coins -= price;
            if (n == KEY) p.keys++;
            else p.level[n]++;
        }
    }

    @Override void predict(int slot, int input) {
        Settler p = settlers[slot];
        walk(p, input);
        if (labour(p, input)) p.work = Math.min(p.work, effort(p, p.target));
    }

    /** Dauer eines Arbeitsgangs in Zehntelsekunden. */
    static int period(int type, int crew) { return type == LUMBER ? 60 - 11 * crew : 80 - 15 * crew; }

    /** Wohin der Arbeiter dieses Hauses laeuft: naechster Baum oder Fels, zu dem kein Wasser den Weg versperrt; -1 wenn es keinen gibt. */
    int workplace(int type, int cell) {
        int best = -1;
        double near = REACH;
        for (int y = Math.max(0, cell / Island.N - REACH); y <= Math.min(Island.N - 1, cell / Island.N + REACH); y++)
            for (int x = Math.max(0, cell % Island.N - REACH); x <= Math.min(Island.N - 1, cell % Island.N + REACH); x++) {
                int c = y * Island.N + x, k = at(c);
                if (type == LUMBER ? k != Island.TREE : k != Island.ROCK && k != Island.GRANITE) continue;
                double far = Island.far(c, cell);
                if (far >= near || !clear(Island.x(cell), Island.y(cell), Island.x(c), Island.y(c))) continue;
                near = far;
                best = c;
            }
        return best;
    }

    /** Trocken, also Land oder Bruecke. */
    private boolean dry(int cell) { return land.kind[cell] >= Island.GRASS || land.kind[cell] == Island.WATER && changed(cell); }

    /** Fuehrt der gerade Weg nur ueber Trockenes? */
    boolean clear(float x, float y, float tx, float ty) {
        int n = 1 + (int) (Math.hypot(tx - x, ty - y) * 3);
        for (int i = 0; i <= n; i++) if (!dry(Island.cell(x + (tx - x) * i / n, y + (ty - y) * i / n))) return false;
        return true;
    }

    // ---- Soldaten ----

    private void army() {
        for (House h : houses) {
            if (h.type == BARRACKS && h.queued() > 0 && clock % 3 == 0 && ++h.clock > DRILL) {
                h.clock = 0;
                Soldier m = new Soldier();
                m.id = number();
                m.owner = h.owner;
                m.kind = h.order(0);
                m.with = false; // wer mitkommt, entscheidet call()
                int rest = h.queued() - 1;
                h.queue = h.queue & (1 << rest) - 1 | 1 << rest;
                m.x = Island.x(h.cell);
                m.y = Island.y(h.cell);
                m.base = h.cell;
                soldiers.add(m);
            }
            if (h.hp < WALLS && clock % (5 * RATE) == 0) h.hp++;
            if (h.type != TOWER || h.clock > 0 && h.clock-- > 0) continue;
            Soldier foe = target(h);
            if (foe == null) continue;
            h.clock = 20;
            foe.hp--;
        }
        for (int s = 0; s < SLOTS; s++) if (settlers[s] == null || settlers[s].left) {
            int owner = s;
            soldiers.removeIf(m -> m.owner == owner);
        }
        if (soldiers.isEmpty()) return;
        if (clock % 10 == 0) Arrays.fill(fields, null);
        if (clock % 10 == 0) for (int s = 0; s < SLOTS; s++) if (settlers[s] != null) {
            call(s, settlers[s]);
            spread(s);
        }
        for (Soldier m : soldiers) m.housed = !m.with && inside(m);
        // Auch wer eben fiel, schlaegt noch zu, und die Reihenfolge wechselt: Sie soll nichts entscheiden
        for (int i = 0, n = soldiers.size(); i < n; i++) march(soldiers.get(clock % 2 == 0 ? i : n - 1 - i));
        soldiers.removeIf(m -> m.hp <= 0);
    }

    /** Freie Nummer fuer einen neuen Soldaten. */
    private int number() {
        while (true) {
            int id = recruits++ & 255;
            boolean taken = false;
            for (Soldier m : soldiers) taken |= m.id == id;
            if (!taken) return id;
        }
    }

    /** Die Kaserne, zu der dieser Soldat gehoert, sonst die naechste eigene. */
    private House quarters(Soldier m) {
        House best = null;
        double near = 1e9;
        for (House h : houses) {
            if (h.cell == m.base && h.type == BARRACKS && h.owner == m.owner && h.hp > 0) return h;
            double far = Math.hypot(Island.x(h.cell) - m.x, Island.y(h.cell) - m.y);
            if (h.type != BARRACKS || h.owner != m.owner || h.hp <= 0 || far >= near) continue;
            near = far;
            best = h;
        }
        return best;
    }

    private boolean inside(Soldier m) {
        House h = m.fighting ? null : quarters(m);
        return h != null && Math.hypot(Island.x(h.cell) - m.x, Island.y(h.cell) - m.y) < 0.4;
    }

    /** Fuehrt trockenen Fusses ein Weg zum Anfuehrer? */
    private boolean linked(Soldier m, Settler p) {
        if (fields[m.owner] == null) fields[m.owner] = field(Island.cell(p.x, p.y));
        return fields[m.owner][Island.cell(m.x, m.y)] >= 0;
    }

    /** Laufen weniger als fuenf mit, rueckt der naechste Gesunde aus der Kaserne nach, wenn der Weg frei ist. Wer fehlt, sagt die gewaehlte Mischung. */
    private void call(int slot, Settler p) {
        int swords = squad(slot, SWORDSMAN, true), free = escort(slot) - swords - squad(slot, ARCHER, true);
        if (free < 0 && count(slot, BARRACKS) > 0) { // eine Kaserne ist gefallen: Der Schwaechste geht heim
            Soldier weak = null;
            for (Soldier m : soldiers) if (m.owner == slot && m.with && (weak == null || m.hp < weak.hp)) weak = m;
            weak.with = false;
        }
        if (free <= 0) return;
        int want = p.mix < 0 ? -1 : swords < p.mix ? SWORDSMAN : ARCHER;
        Soldier best = null;
        for (Soldier m : soldiers)
            if (m.owner == slot && !m.with && m.hp >= BRAVE && (best == null || m.kind == want && best.kind != want) && linked(m, p)) best = m;
        if (best != null) best.with = true;
    }

    /** Verteilt die Wartenden gleichmaessig auf die Kasernen, die sie zu Fuss erreichen. */
    private void spread(int slot) {
        int n = 0;
        House[] camps = new House[houses.size()];
        for (House h : houses) if (h.owner == slot && h.type == BARRACKS && h.hp > 0) camps[n++] = h;
        if (n == 0) return;
        int[] crew = new int[n];
        for (Soldier m : soldiers) {
            if (m.owner != slot || m.with) continue;
            House h = quarters(m);
            m.base = h.cell;
            for (int i = 0; i < n; i++) if (camps[i] == h) crew[i]++;
        }
        int full = 0;
        for (int i = 1; i < n; i++) if (crew[i] > crew[full]) full = i;
        int goal = -1;
        for (int i = 0; i < n; i++) {
            if (crew[full] - crew[i] < 2 || goal >= 0 && crew[i] >= crew[goal]) continue;
            if (field(camps[i].cell)[camps[full].cell] >= 0) goal = i;
        }
        if (goal < 0) return;
        for (Soldier m : soldiers)
            if (m.owner == slot && !m.with && m.base == camps[full].cell && m.hp >= BRAVE) { // Verletzte erholen sich erst
                m.base = camps[goal].cell;
                m.way = null;
                return;
            }
    }

    /** Nimmt einen mehr dieser Art mit; sind schon alle Plaetze besetzt, geht dafuer der Schwaechste der anderen Art zurueck. */
    private void swap(int slot, Settler p, int kind) {
        Soldier in = null, out = null;
        for (Soldier m : soldiers) {
            if (m.owner != slot) continue;
            if (!m.with && m.kind == kind && (in == null || m.hp > in.hp) && linked(m, p)) in = m;
            if (m.with && m.kind != kind && (out == null || m.hp < out.hp)) out = m;
        }
        int swords = squad(slot, SWORDSMAN, true), all = swords + squad(slot, ARCHER, true), most = escort(slot);
        if (in == null || all >= most && out == null) return;
        in.with = true;
        if (all >= most) out.with = false;
        p.mix = kind == SWORDSMAN ? swords + 1 : most - squad(slot, ARCHER, true);
    }

    /** Auf wen der Turm schiesst; die Anzeige zeichnet damit den Pfeil. */
    Soldier target(House tower) {
        Soldier best = null;
        double near = 5;
        for (Soldier m : soldiers) {
            double far = Math.hypot(m.x - Island.x(tower.cell), m.y - Island.y(tower.cell));
            if (m.owner == tower.owner || m.hp <= 0 || m.housed || far >= near) continue;
            near = far;
            best = m;
        }
        return best;
    }

    /** Naechster fremder Soldat in Schussweite, auch ueber Wasser; die Anzeige zeichnet damit den Pfeil. */
    Soldier aim(Soldier m) {
        Soldier best = null;
        double near = RANGE;
        for (Soldier o : soldiers) {
            double far = Math.hypot(o.x - m.x, o.y - m.y);
            if (o.owner == m.owner || o.hp <= 0 || far >= near) continue;
            near = far;
            best = o;
        }
        return best;
    }

    /** Naechstes fremdes Haus, zu dem es geradeaus trocken hingeht. */
    House prey(Soldier m) {
        House best = null;
        double near = 5.5;
        for (House h : houses) {
            double far = Math.hypot(Island.x(h.cell) - m.x, Island.y(h.cell) - m.y);
            if (h.owner == m.owner || h.hp <= 0 || far >= near || !clear(m.x, m.y, Island.x(h.cell), Island.y(h.cell))) continue;
            near = far;
            best = h;
        }
        return best;
    }

    private void march(Soldier m) {
        Settler lead = settlers[m.owner];
        House home = m.with ? null : quarters(m);
        boolean bow = m.kind == ARCHER;
        // Wer mitlaeuft, bleibt beim Anfuehrer; die anderen verteidigen die Kaserne
        float ax = m.with ? lead.x : home != null ? Island.x(home.cell) : m.x, ay = m.with ? lead.y : home != null ? Island.y(home.cell) : m.y;
        m.fighting = false;
        if (m.rest > 0) m.rest--;
        double away = Math.hypot(ax - m.x, ay - m.y);
        if (away < (m.with ? SIGHT + 4 : 6)) {
            Soldier foe = bow ? aim(m) : null;
            double near = m.with ? SIGHT : 5;
            if (foe == null) for (Soldier o : soldiers) {
                double far = Math.hypot(o.x - m.x, o.y - m.y);
                if (o.owner == m.owner || o.hp <= 0 || far >= near || !clear(m.x, m.y, o.x, o.y)) continue;
                near = far;
                foe = o;
            }
            if (foe != null) {
                if (Math.hypot(foe.x - m.x, foe.y - m.y) > (bow ? RANGE : 0.75)) step(m, foe.x, foe.y);
                else if (strike(m, foe.x, foe.y, bow ? 20 : 15)) foe.hp -= bow && foe.kind == SWORDSMAN ? 3 : 1;
                return;
            }
            if (m.with && detour(m)) return;
            House prey = m.with ? prey(m) : null;
            if (prey != null) {
                float x = Island.x(prey.cell), y = Island.y(prey.cell);
                if (Math.hypot(x - m.x, y - m.y) > (bow ? HOUSE_RANGE : 0.95)) step(m, x, y);
                else if (strike(m, x, y, bow ? 90 : 15) && --prey.hp <= 0) loot(prey, m.owner);
                return;
            }
        }
        if (!m.with) {
            if (away < 0.25) { // in der Kaserne erholt er sich
                if (home != null && m.hp < BRAVE && (clock + m.id) % (2 * RATE) == 0) m.hp++;
                return;
            }
            if (away < 6 && clear(m.x, m.y, ax, ay)) step(m, ax, ay);
            else {
                if (m.way == null || (clock + m.id) % 30 == 0) m.way = field(home.cell);
                descend(m, m.way);
            }
            return;
        }
        if (away < 1.5) {
            step(m, m.x, m.y);
            return;
        }
        if (away < 6 && clear(m.x, m.y, lead.x, lead.y)) {
            step(m, lead.x, lead.y);
            return;
        }
        linked(m, lead);
        descend(m, fields[m.owner]);
    }

    /** Schlaegt zu oder schiesst; liefert, ob jetzt ein Treffer faellt. */
    private static boolean strike(Soldier m, float x, float y, int pause) {
        turn(m, x, y);
        m.fighting = true;
        if (m.rest > 0) return false;
        m.rest = pause;
        return true;
    }

    /** Kein Gegner auf geradem Weg: Vielleicht fuehrt eine Bruecke in der Naehe hin. Liefert, ob er unterwegs ist. */
    private boolean detour(Soldier m) {
        if ((clock + m.id) % 10 == 0) {
            m.way = null;
            double near = SIGHT;
            Soldier foe = null;
            for (Soldier o : soldiers) {
                double far = Math.hypot(o.x - m.x, o.y - m.y);
                if (o.owner == m.owner || o.hp <= 0 || far >= near) continue;
                near = far;
                foe = o;
            }
            if (foe != null) {
                short[] way = field(Island.cell(foe.x, foe.y));
                int steps = way[Island.cell(m.x, m.y)];
                if (steps >= 0 && steps <= 2 * SIGHT) m.way = way;
            }
        }
        if (m.way == null) return false;
        descend(m, m.way);
        return true;
    }

    /** Einen Schritt den kuerzesten Weg entlang. */
    private void descend(Soldier m, short[] way) {
        int here = Island.cell(m.x, m.y), best = here;
        for (int d : new int[] {1, -1, Island.N, -Island.N}) {
            int c = here + d;
            if (c >= 0 && c < way.length && way[c] >= 0 && (way[best] < 0 || way[c] < way[best])) best = c;
        }
        step(m, Island.x(best), Island.y(best));
    }

    /** Schritte bis zu diesem Feld, -1 wo man nicht hinkommt. Soldaten schluepfen durch Wald und Felsen, aber nicht ueber Wasser. */
    private short[] field(int goal) {
        short[] out = new short[Island.N * Island.N];
        Arrays.fill(out, (short) -1);
        int[] open = new int[out.length];
        int from = 0, to = 0;
        open[to++] = goal;
        out[goal] = 0;
        while (from < to) {
            int c = open[from++];
            for (int d : new int[] {1, -1, Island.N, -Island.N}) {
                int e = c + d;
                if (e < 0 || e >= out.length || out[e] >= 0 || !dry(e)) continue;
                out[e] = (short) (out[c] + 1);
                open[to++] = e;
            }
        }
        return out;
    }

    private static void turn(Soldier m, float x, float y) { m.face = Math.floorMod(Math.round((float) (Math.atan2(y - m.y, x - m.x) * 16 / Math.PI)), 32); }

    /** Ein Schritt dorthin, mit etwas Abstand zu den Kameraden. */
    private void step(Soldier m, float x, float y) {
        float dx = x - m.x, dy = y - m.y, far = (float) Math.hypot(dx, dy), pace = 0.135f;
        if (far > 0.05f) {
            turn(m, x, y);
            dx *= Math.min(1, pace / far);
            dy *= Math.min(1, pace / far);
        }
        for (Soldier o : soldiers) {
            if (o.housed || !m.with && !m.fighting) continue; // zurueck in die Kaserne draengelt niemand
            float ox = m.x - o.x, oy = m.y - o.y, apart = (float) Math.hypot(ox, oy);
            if (o == m || apart > 0.6f) continue;
            if (apart < 0.02f) { // genau aufeinander: verschieden weit weg
                ox = m.id % 2 == 0 ? 1 : -1;
                oy = m.id % 3 - 1;
                apart = 1;
            }
            dx += ox / apart * 0.05f;
            dy += oy / apart * 0.05f;
        }
        if (dry(Island.cell(m.x + dx, m.y))) m.x += dx;
        if (dry(Island.cell(m.x, m.y + dy))) m.y += dy;
    }

    /** Haus eingerissen: Die Sieger nehmen etwas mit, im Langzeitmodus viel mehr und einen Schluessel, notfalls den des Besitzers. */
    private void loot(House h, int by) {
        Settler p = settlers[by], q = settlers[h.owner];
        gain(by, lasting() ? 30 : 10, lasting() ? 20 : 5);
        if (!lasting()) return;
        p.coins = Math.min(9999, p.coins + 40);
        p.keys = Math.min(KEYS, p.keys + 1);
        if (q != null && q.keys > 0) q.keys--;
    }

    /** Ein Arbeitsgang ist fertig. */
    private void produce(House h) {
        if (workplace(h.type, h.cell) >= 0) gain(h.owner, h.type == LUMBER ? 2 : 0, h.type == QUARRY ? 2 : 0);
    }

    /** Legt ins Lager, was hineinpasst. Den Rest verkauft der Markt sofort, ohne Markt geht er verloren. */
    private void gain(int slot, int wood, int stone) {
        Settler p = settlers[slot];
        int room = room(slot), w = Math.min(wood, Math.max(0, room - p.wood)), s = Math.min(stone, Math.max(0, room - p.stone));
        p.wood += w;
        p.stone += s;
        if (count(slot, MARKET) > 0) p.coins = Math.min(9999, p.coins + wood - w + 2 * (stone - s));
    }

    @Override void advance(Random random) {
        tick++;
        if (timer > 0) timer--;
        if (phase == COUNTDOWN) {
            if (timer == 0) {
                phase = PLAY;
                timer = lasting() ? LONG_LIMIT : LIMIT;
            }
            return;
        }
        if (phase != PLAY) return;
        clock++;
        for (int s = 0; s < SLOTS; s++) if (settlers[s] != null && settlers[s].bot) apply(s, Digger.think(this, s, random));
        if (clock % 3 == 0) for (House h : houses) {
            Settler p = settlers[h.owner];
            if (h.type > QUARRY || p == null || p.left || ++h.clock < period(h.type, p.level[CREW])) continue;
            h.clock = 0;
            produce(h);
        }
        army();
        houses.removeIf(h -> h.hp <= 0);
        grow(random);
        if (winner < 0 && timer > 0) return;
        if (winner < 0 && lasting()) winner = richest();
        phase = END;
        timer = 10 * RATE;
        if (winner >= 0) settlers[winner].wins++;
        settle(random);
    }

    /** Zeit um im Langzeitmodus: wer die meisten Schluessel hat, bei Gleichstand -1. */
    private int richest() {
        int best = -1, most = 0;
        for (int s = 0; s < SLOTS; s++) {
            Settler p = settlers[s];
            if (p == null || p.left || p.keys < most) continue;
            best = p.keys > most ? s : -1;
            most = p.keys;
        }
        return best;
    }

    /** Hat der Sieger die Truhe geoeffnet, statt nur nach Ablauf der Zeit vorn zu liegen? */
    boolean opened() { return winner >= 0 && !(lasting() && clock >= LONG_LIMIT - 2); }

    /** Gefaelltes waechst nach, Stein seltener; nie auf Wegen, unter Haeusern oder jemandem vor der Nase. */
    private void grow(Random random) {
        int c = random.nextInt(Island.N * Island.N), k = land.kind[c];
        if (paths[c] || !changed(c) || k != Island.TREE && (k != Island.ROCK || random.nextInt(2) == 0)) return;
        for (House h : houses) if (h.cell == c) return;
        for (Settler p : settlers) if (p != null && Math.hypot(Island.x(c) - p.x, Island.y(c) - p.y) < 2) return;
        flip(c);
    }

    /** Nur Zeilen mit Wegen: je Zeile ein Bit, dann je Feld eines. */
    private void writePaths(ByteBuffer b) {
        int at = b.position(), n = Island.N;
        long rows = 0;
        b.putLong(0);
        for (int y = 0; y < n; y++) {
            long row = 0;
            for (int x = 0; x < n; x++) if (paths[y * n + x]) row |= 1L << x;
            if (row == 0) continue;
            rows |= 1L << y;
            for (int i = 0; i < n; i += 8) b.put((byte) (row >> i));
        }
        b.putLong(at, rows);
    }

    private void readPaths(ByteBuffer b) {
        int n = Island.N;
        long rows = b.getLong();
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n && (rows >> y & 1) != 0; x += 8) {
                int bits = b.get();
                for (int i = 0; i < 8; i++) paths[y * n + x + i] = (bits >> i & 1) != 0;
            }
    }

    @Override protected void write(ByteBuffer b) {
        b.putShort((short) number).put((byte) many).put((byte) winner).putInt(clock).put(changed);
        writePaths(b);
        for (Settler p : settlers) {
            if (p == null) {
                b.put((byte) 0);
                continue;
            }
            b.put((byte) (1 | (p.left ? 2 : 0) | (p.crown ? 4 : 0) | (p.bot ? 8 : 0) | p.sector << 4));
            b.putInt(p.id).putInt(p.ack).putShort((short) p.wins).put((byte) p.talent).put((byte) p.losses).put((byte) (p.gift | p.gift2 << 4));
            b.putShort((short) Math.round(p.x * 512)).putShort((short) Math.round(p.y * 512)).put((byte) p.face).putShort((short) p.work).putShort((short) p.target);
            b.putShort((short) p.wood).putShort((short) p.stone).putShort((short) p.coins);
            int levels = 0;
            for (int i = 0; i < TOOLS; i++) levels |= p.level[i] << 2 * i;
            b.putShort((short) (levels | p.keys << 2 * TOOLS)).put((byte) p.mix);
        }
        b.put((byte) houses.size());
        for (House h : houses) {
            b.putInt(h.type | h.owner << 3 | Math.max(0, h.hp) << 6 | h.cell << 12 | h.clock << 24);
            if (h.type == BARRACKS) b.putShort((short) h.queue);
        }
        b.put((byte) soldiers.size());
        for (Soldier m : soldiers)
            b.put((byte) m.id).put((byte) (m.owner | m.hp << 3)).put((byte) (m.face | (m.fighting ? 32 : 0) | m.kind << 6 | (m.with ? 128 : 0))).putShort((short) Math.round(m.x * 512)).putShort((short) Math.round(m.y * 512));
    }

    @Override protected boolean read(ByteBuffer b) {
        int n = b.getShort(), m = b.get();
        if (n < 0 || m < 2 || m > SLOTS) return false;
        prepare(n, m);
        winner = b.get();
        clock = b.getInt();
        b.get(changed);
        readPaths(b);
        int cells = Island.N * Island.N;
        for (int s = 0; s < SLOTS; s++) {
            int flags = b.get();
            if (flags == 0) continue;
            Settler p = settlers[s] = new Settler();
            p.left = (flags & 2) != 0;
            p.crown = (flags & 4) != 0;
            p.bot = (flags & 8) != 0;
            p.sector = flags >> 4 & 7;
            p.id = b.getInt();
            p.ack = b.getInt();
            p.wins = b.getShort();
            p.talent = b.get();
            p.losses = b.get();
            int gifts = b.get();
            p.gift = gifts & 15;
            p.gift2 = gifts >> 4 & 15;
            p.x = b.getShort() / 512f;
            p.y = b.getShort() / 512f;
            p.face = b.get() & 31;
            p.work = b.getShort();
            p.target = b.getShort();
            p.wood = b.getShort();
            p.stone = b.getShort();
            p.coins = b.getShort();
            int levels = b.getShort();
            for (int i = 0; i < TOOLS; i++) p.level[i] = levels >> 2 * i & 3;
            p.keys = levels >> 2 * TOOLS & 15;
            p.mix = b.get();
            if (p.mix < -1 || p.mix > TROOP + EXTRA * (CAMPS - 1) || p.keys > KEYS || p.sector >= many || p.x < 0 || p.y < 0 || p.x >= Island.N || p.y >= Island.N || p.target < -1 || p.target >= cells) return false;
        }
        for (int i = b.get() & 0xFF; i > 0; i--) {
            House h = new House();
            int what = b.getInt();
            h.type = what & 7;
            h.owner = what >> 3 & 7;
            h.hp = what >> 6 & 63;
            h.cell = what >> 12 & 4095;
            h.clock = what >>> 24;
            if (h.type >= HOUSES || h.owner >= SLOTS || h.cell >= cells) return false;
            if (h.type == BARRACKS) h.queue = b.getShort();
            if (h.queue < 1 || h.queued() > 2 * TROOP) return false;
            houses.add(h);
        }
        for (int i = b.get() & 0xFF; i > 0; i--) {
            Soldier q = new Soldier();
            q.id = b.get() & 0xFF;
            int what = b.get();
            q.owner = what & 7;
            q.hp = what >> 3 & 15;
            what = b.get();
            q.face = what & 31;
            q.fighting = (what & 32) != 0;
            q.kind = what >> 6 & 1;
            q.with = (what & 128) != 0;
            q.x = b.getShort() / 512f;
            q.y = b.getShort() / 512f;
            if (q.owner >= SLOTS || q.x < 0 || q.y < 0 || q.x >= Island.N || q.y >= Island.N) return false;
            recruits = Math.max(recruits, q.id + 1);
            soldiers.add(q);
        }
        for (Soldier q : soldiers) q.housed = !q.with && inside(q);
        return winner < SLOTS && (winner < 0 || settlers[winner] != null);
    }
}
