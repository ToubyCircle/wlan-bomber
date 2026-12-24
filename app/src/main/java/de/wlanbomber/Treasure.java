package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Aufbauspiel auf der Schatzinsel: Baeume faellen, Steine brechen, Haeuser bauen, die das von selbst tun, verkaufen, Werkzeug verbessern
 * und Bruecken schlagen. Wer die Truhe in der Mitte zuerst oeffnet, gewinnt. Was schon erkundet ist, weiss nur die Anzeige jedes Geraets.
 */
final class Treasure extends Game {
    /** Eingabe: Richtung 1 bis 32, dazu Arbeiten und je Schritt hoechstens ein Befehl mit Nummer. */
    static final int WORK = 64, BUILD = 1 << 7, SELL = 2 << 7, BUY = 3 << 7, NUMBER = 10;
    /** Haeuser. */
    static final int LUMBER = 0, QUARRY = 1, MARKET = 2, STORE = 3, TOWER = 4, HOUSES = 5;
    static final int[] HOUSE_WOOD = {10, 14, 20, 16, 10}, HOUSE_STONE = {0, 4, 12, 10, 10};
    static final int MOST = 12;
    /** Verbesserungen. */
    static final int AXE = 0, PICK = 1, BOOTS = 2, CREW = 3, SCOPE = 4, TOOLS = 5;
    static final int[][] PRICE = {{20, 45, 90}, {60, 280, 200}, {25, 55, 100}, {40, 80, 130}, {15, 40}};
    static final int BRIDGE_WOOD = 6, BRIDGE_STONE = 4;
    /** Startitems, zugleich Nummern der Zeichen. */
    static final int WOOD = 1, STONE = 2, COINS = 3, GOOD_AXE = 4, GOOD_PICK = 5, GOOD_BOOTS = 6, HUT = 7;
    static final int[] GIFTS = {WOOD, STONE, COINS, GOOD_AXE, GOOD_PICK, GOOD_BOOTS, HUT};
    static final int LIMIT = 10 * 60 * RATE;
    private static final float BODY = 0.3f;

    static final class Settler extends Seat {
        float x, y;
        int face; // 0 bis 31, im Uhrzeigersinn ab rechts
        int work, target = -1; // Fortschritt an diesem Feld
        int wood, stone, coins, sector;
        final int[] level = new int[TOOLS];
        // Nur fuer Computersiedler auf dem fuehrenden Geraet
        int[] path;
        int step, rest, goal = -1, stuck;
        float lastX, lastY;
    }

    static final class House {
        int type, owner, cell, clock;
    }

    final Settler[] settlers = new Settler[SLOTS];
    final List<House> houses = new ArrayList<>();
    int number, many = 2, winner = -1, clock;
    Island land;
    /** Gefaellt, abgebaut oder ueberbrueckt, nach Island.index. */
    byte[] changed = new byte[0];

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

    /** Woran die Figur hier arbeiten wuerde: Truhe, was vor ihr ist, sonst der naechste Baum oder Stein; -1 wenn nichts. */
    int reach(Settler p) {
        if (Math.hypot(Island.x(land.chest) - p.x, Island.y(land.chest) - p.y) < 1.7) return land.chest;
        int front = front(p);
        if (at(front) > Island.GRASS || at(front) == Island.WATER && !changed(front)) return front;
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
        return best;
    }

    /** So viele Schritte dauert die Arbeit an diesem Feld, 0 wenn sie noch nicht geht. */
    int effort(Settler p, int cell) {
        if (cell < 0) return 0;
        if (cell == land.chest) return 5 * RATE;
        switch (at(cell)) {
            case Island.TREE: return 36 - 8 * p.level[AXE];
            case Island.ROCK: return 48 - 10 * p.level[PICK];
            case Island.GRANITE: return p.level[PICK] < 2 ? 0 : p.level[PICK] == 2 ? 120 : 75;
            case Island.WATER: return !changed(cell) && p.wood >= BRIDGE_WOOD && p.stone >= BRIDGE_STONE ? 30 : 0;
            default: return 0;
        }
    }

    int room(int slot) {
        int n = 40;
        for (House h : houses) if (h.owner == slot && h.type == STORE) n += 40;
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
    int price(Settler p, int tool) { return p.level[tool] >= PRICE[tool].length ? 0 : PRICE[tool][p.level[tool]]; }

    /** Bauplatz: vor der Figur, sonst unter ihr; -1 wenn dort nichts hinpasst. */
    int spot(Settler p) {
        int front = front(p), own = Island.cell(p.x, p.y);
        return buildable(front) ? front : buildable(own) ? own : -1;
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

    @Override void apply(int slot, int input) {
        Settler p = settlers[slot];
        if (phase != PLAY || p.left) return;
        walk(p, input);
        if (labour(p, input) && p.work >= effort(p, p.target)) finish(slot, p);
        command(slot, p, input >> 7 & 7, input >> NUMBER & 7);
    }

    /** Liefert, ob gerade an etwas gearbeitet wird. */
    private boolean labour(Settler p, int input) {
        int cell = (input & WORK) == 0 ? -1 : reach(p);
        if (effort(p, cell) == 0) cell = -1;
        if (cell != p.target) p.work = 0;
        p.target = cell;
        if (cell < 0) return false;
        p.work++;
        return true;
    }

    private void finish(int slot, Settler p) {
        int cell = p.target, room = room(slot);
        p.work = 0;
        p.target = -1;
        if (cell == land.chest) {
            if (winner < 0) winner = slot;
            return;
        }
        switch (at(cell)) {
            case Island.TREE: p.wood = Math.max(p.wood, Math.min(room, p.wood + 3)); break;
            case Island.ROCK: p.stone = Math.max(p.stone, Math.min(room, p.stone + 3)); break;
            case Island.GRANITE: p.stone = Math.max(p.stone, Math.min(room, p.stone + 5)); break;
            default:
                p.wood -= BRIDGE_WOOD;
                p.stone -= BRIDGE_STONE;
        }
        flip(cell);
    }

    private void command(int slot, Settler p, int what, int n) {
        if (what == BUILD >> 7 && n < HOUSES) {
            int cell = spot(p), wood = woodFor(slot, n), stone = stoneFor(slot, n);
            if (cell < 0 || p.wood < wood || p.stone < stone || count(slot, -1) >= MOST) return;
            p.wood -= wood;
            p.stone -= stone;
            house(n, slot, cell);
        } else if (what == SELL >> 7 && n < 4 && (atHome(p) || atMarket(slot))) {
            int have = n < 2 ? p.wood : p.stone, sold = n % 2 == 0 ? Math.min(10, have) : have;
            if (n < 2) p.wood -= sold;
            else p.stone -= sold;
            p.coins = Math.min(9999, p.coins + sold * (n < 2 ? 1 : 2));
        } else if (what == BUY >> 7 && n < TOOLS && atHome(p)) {
            int price = price(p, n);
            if (price == 0 || p.coins < price) return;
            p.coins -= price;
            p.level[n]++;
        }
    }

    @Override void predict(int slot, int input) {
        Settler p = settlers[slot];
        walk(p, input);
        if (labour(p, input)) p.work = Math.min(p.work, effort(p, p.target));
    }

    /** Dauer eines Arbeitsgangs in Zehntelsekunden. */
    static int period(int type, int crew) { return type == LUMBER ? 60 - 11 * crew : type == QUARRY ? 80 - 15 * crew : 40 - 7 * crew; }

    boolean trees(int cell) {
        for (int c = 0; c < land.kind.length; c++) if (land.kind[c] == Island.TREE && at(c) == Island.TREE && Island.far(c, cell) < 6) return true;
        return false;
    }

    /** Ein Arbeitsgang ist fertig. */
    private void produce(House h) {
        Settler p = settlers[h.owner];
        int room = room(h.owner);
        if (h.type == LUMBER) {
            if (trees(h.cell)) p.wood = Math.max(p.wood, Math.min(room, p.wood + 2));
        } else if (h.type == QUARRY) p.stone = Math.max(p.stone, Math.min(room, p.stone + 2));
        else { // Markt: verkauft, was reichlich da ist
            int spare = room / 2;
            if (Math.max(p.wood, p.stone) <= spare) return;
            if (p.stone >= p.wood) {
                p.stone -= 2;
                p.coins = Math.min(9999, p.coins + 4);
            } else {
                p.wood -= 3;
                p.coins = Math.min(9999, p.coins + 3);
            }
        }
    }

    @Override void advance(Random random) {
        tick++;
        if (timer > 0) timer--;
        if (phase == COUNTDOWN) {
            if (timer == 0) {
                phase = PLAY;
                timer = LIMIT;
            }
            return;
        }
        if (phase != PLAY) return;
        clock++;
        for (int s = 0; s < SLOTS; s++) if (settlers[s] != null && settlers[s].bot) apply(s, Digger.think(this, s, random));
        if (clock % 3 == 0) for (House h : houses) {
            Settler p = settlers[h.owner];
            if (h.type > MARKET || p == null || p.left || ++h.clock < period(h.type, p.level[CREW])) continue;
            h.clock = 0;
            produce(h);
        }
        grow(random);
        if (winner < 0 && timer > 0) return;
        phase = END;
        timer = 10 * RATE;
        if (winner >= 0) settlers[winner].wins++;
        settle(random);
    }

    /** Gefaelltes waechst nach, Stein seltener; nie unter Haeusern oder jemandem vor der Nase. */
    private void grow(Random random) {
        int c = random.nextInt(Island.N * Island.N), k = land.kind[c];
        if (!changed(c) || k != Island.TREE && (k != Island.ROCK || random.nextInt(2) == 0)) return;
        for (House h : houses) if (h.cell == c) return;
        for (Settler p : settlers) if (p != null && Math.hypot(Island.x(c) - p.x, Island.y(c) - p.y) < 2) return;
        flip(c);
    }

    @Override protected void write(ByteBuffer b) {
        b.putShort((short) number).put((byte) many).put((byte) winner).putShort((short) clock).put(changed);
        for (Settler p : settlers) {
            if (p == null) {
                b.put((byte) 0);
                continue;
            }
            b.put((byte) (1 | (p.left ? 2 : 0) | (p.crown ? 4 : 0) | (p.bot ? 8 : 0) | p.sector << 4));
            b.putInt(p.id).putInt(p.ack).putShort((short) p.wins).put((byte) p.talent).put((byte) p.losses).put((byte) (p.gift | p.gift2 << 4));
            b.putShort((short) Math.round(p.x * 512)).putShort((short) Math.round(p.y * 512)).put((byte) p.face).put((byte) p.work).putShort((short) p.target);
            b.putShort((short) p.wood).putShort((short) p.stone).putShort((short) p.coins);
            int levels = 0;
            for (int i = 0; i < TOOLS; i++) levels |= p.level[i] << 2 * i;
            b.putShort((short) levels);
        }
        b.put((byte) houses.size());
        for (House h : houses) b.put((byte) (h.type | h.owner << 4)).putShort((short) h.cell).put((byte) h.clock);
    }

    @Override protected boolean read(ByteBuffer b) {
        int n = b.getShort(), m = b.get();
        if (n < 0 || m < 2 || m > SLOTS) return false;
        prepare(n, m);
        winner = b.get();
        clock = b.getShort();
        b.get(changed);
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
            p.work = b.get() & 255;
            p.target = b.getShort();
            p.wood = b.getShort();
            p.stone = b.getShort();
            p.coins = b.getShort();
            int levels = b.getShort();
            for (int i = 0; i < TOOLS; i++) p.level[i] = levels >> 2 * i & 3;
            if (p.sector >= many || p.x < 0 || p.y < 0 || p.x >= Island.N || p.y >= Island.N || p.target < -1 || p.target >= cells) return false;
        }
        for (int i = b.get(); i > 0; i--) {
            House h = new House();
            int what = b.get();
            h.type = what & 15;
            h.owner = what >> 4;
            h.cell = b.getShort();
            h.clock = b.get();
            if (h.type >= HOUSES || h.owner < 0 || h.owner >= SLOTS || h.cell < 0 || h.cell >= cells) return false;
            houses.add(h);
        }
        return winner < SLOTS && (winner < 0 || settlers[winner] != null);
    }
}
