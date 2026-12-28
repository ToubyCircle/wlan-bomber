package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Zwei Teams stehen links und rechts eines Huegels und schiessen abwechselnd mit Kanonen darueber. Ist ein Team dran, zielen alle
 * darin gleichzeitig, jeder hat einen Schuss. Treffer schaden und sprengen die Landschaft weg; was darueber lag, rutscht nach.
 * Wolken bringen Spezialgeschosse. x waechst nach rechts, y nach oben.
 */
final class Cannon extends Game {
    /** Eingabe: Bit 0 bis 9 der Winkel (0 rechts, 512 oben, 1024 links), ab POWER die Kraft, ab WEAPON das Geschoss, dann Tasten. */
    static final int POWER = 10, WEAPON = 18, LEFT = 1 << 21, RIGHT = 1 << 22, AIMED = 1 << 23, FIRE = 1 << 24, WILD = 1 << 25;
    /** Eingabe als Geist: Bit 0 bis 9 die Richtung als ganzer Kreis, ab POWER das Tempo; FIRE ist der Windstoss. */
    static final int SPIRIT = 1 << 26;
    static final int CALM = 3 * RATE, BLOW = 8; // so lange dauert es bis zum naechsten Windstoss, so lange blaest er
    static final float GUST = 10, HIGHEST = 50;
    static final int HALF_TURN = 1024, FULL = 255;
    /** Geschosse; SHELL gibt es unbegrenzt, STRIKE ist der Luftschlag, ROLL rollt den Hang hinab. BIT, SKY und ROUND entstehen nur aus anderen, BAT und ARROW hat nur je eine Figur; der Pfeil ruft den Luftschlag dorthin, wo er steckt. PORT versetzt die Kanone und ist immer dabei. */
    static final int SHELL = 0, BIG = 1, CLUSTER = 2, DRILL = 3, BOUNCE = 4, EARTH = 5, SEEK = 6, HAIL = 7, STRIKE = 8, ROLL = 9, KINDS = 10, BIT = 10, SKY = 11, BAT = 12, PORT = 13, ROUND = 14, ARROW = 15;
    static final int[] GIFTS = {BIG, CLUSTER, DRILL, BOUNCE, EARTH, SEEK, HAIL, ROLL};
    private static final float[] RADIUS = {4, 7, 2.6f, 5, 4.5f, 6, 3.4f, 1, 0, 4.6f, 2.6f, 3, 0, 0, 1.3f, 0, 0, 0, 0, 0, 3.2f, 0.7f};
    private static final int[] DAMAGE = {36, 55, 16, 48, 42, 8, 34, 2, 0, 42, 16, 20, 0, 0, 8, 0, 0, 0, 0, 0, 26, 2};
    /** Luftschlag: Anflugstrecke, Tempo, halbe Breite des Ziels, und wo das Flugzeug vor dem Ziel feuert. */
    static final float RUN = 75, JET = 1.3f, SWATH = 8;
    private static final float OPEN = -27, CEASE = -3;
    /** Grundwasser: So hoch steht es, und ab dieser Bodenhoehe versinkt eine Kanone darin. */
    static final float WATER = 8, DEEP = 6.8f;

    static final int W = 120, FINE = 2, COLS = W * FINE + 1, FLOOR = 2, HEALTH = 100, MOST = 9;
    static final int AIM = 20 * RATE, REST = RATE, SHORT = 8 * RATE, LAST = 30, HOT = 14;
    static final float GRAVITY = 0.0215f, WIND = 0.00035f, FUEL = 8, WHEELS = 0.13f, LONG = 2.8f, HIGH = 1.3f;
    private static final float GLIDE = 0.32f, ABOVE = 9; // Fliegen: Tempo und Abstand zum Boden
    private static final int STEPS = 4, BITES = 3, BITE = 9, CHEW = 10, DIG = 44, MAX_SHELLS = 60, MAX_CLOUDS = 5, MAX_BOOMS = 24;

    static final class Gun extends Seat {
        float gx, gy; // Geist, wenn die Kanone zerstoert ist
        int gust; // Ticks bis zum naechsten Windstoss
        float x, y, fuel, sink; // sink: Fallgeschwindigkeit
        int side, skips, hp = HEALTH, angle = HALF_TURN / 4, power = 150, weapon, shots, downs, drop, tired, mark; // mark: Ziel des Luftschlags, 0 bis 1023, nur beim Gastgeber; tired: so viele Zuege ruht das Flattertier noch; drop: Fallhoehe in Zehnteln
        boolean fired, open; // open: haengt am Fallschirm
        int chutes, turret, guard, call; // call: 1 die Notwaffe ist da, 2 verbraucht; turret: Abwehrgeschuetz noch da; guard: so viele gegnerische Zuege ist es noch an
        // skips: so oft in Folge nicht geschossen, dann wird kuerzer gewartet
        final int[] stock = new int[KINDS]; // stock[SHELL] zaehlt nicht
        // Nur fuer den Computer, wird nicht uebertragen
        int goalAngle = -1, goalPower, goalWeapon, delay;
        boolean alive() { return hp > 0 && !left; }
        boolean spirit() { return hp <= 0 && !left; }
        boolean blows() { return gust > CALM - BLOW; }
        void rise() { gx = x; gy = Math.min(HIGHEST, y + 6); }
        boolean can(int kind) { return kind == SHELL || kind == PORT || kind == GUARD && turret > 0 || kind == GUNSHIP && call == 1 || (kind == BAT ? talent == World.TINKERER && tired == 0 : endless(kind) || kind < KINDS && stock[kind] > 0); }
        boolean endless(int kind) { return kind == SEEK && talent == World.SEEKER || kind == ARROW && talent == World.ARCHER; }
    }

    static final class Shell {
        float x, y, vx, vy;
        int kind, owner, age, count; // count: Aufpraller oder Schritte unter der Erde; beim Flattertier Ziel und ab Bit 3, ob es fliegt, beisst oder heimkehrt
        boolean under; // graebt gerade
    }

    /** Fuer Anzeige und Klang. */
    static final class Boom {
        float x, y, r;
        int age;
        boolean earth;
    }

    final Gun[] guns = new Gun[SLOTS];
    final List<Shell> shells = new ArrayList<>();
    final List<Boom> booms = new ArrayList<>();
    final List<float[]> clouds = new ArrayList<>(); // x, y, Tempo, Geschoss oder HEART darin (0: leer)
    /** Keine Geschosse, sondern ein Herz oder ein Fallschirm in einer Wolke; das Herz gibt die Haelfte des vollen Lebens zurueck. */
    /** Kein Geschoss, sondern das Abwehrgeschuetz: gilt so viele gegnerische Zuege, sieht so weit und trifft erst kurz vor dem Einschlag. */
    static final int GUARD = 18, WATCH = 3;
    /** Notwaffe, einmal pro Runde ab so wenig Leben: ein Flugzeug, das auf jeden Gegner eine Granate wirft und mit dem MG schiesst. */
    static final int GUNSHIP = 19, GRENADE = 20, BULLET = 21, WEAK = 25;
    static final float CRUISE = 0.8f, CEILING = 44;
    private static final float ASIDE = 24, LEAD = 18, FLIGHT = 34; // Start neben der Karte, Abwurf so weit vorher, Flugzeit der Granate
    static final float SIGHT = 16, NEAR = 7.8f;
    static final int HEART = 16, CHUTE = 17, MEND = HEALTH / 2;
    private static final int DEEP_FALL = 30; // ab so vielen Zehnteln schadet ein Sturz
    private static final float GENTLE = 0.16f; // Sinken am Fallschirm
    /** Hoehe je Spalte in Vierteln. */
    final short[] ground = new short[COLS];
    int number, side, turn, wind, rest, winner = -1;

    @Override int kind() { return CANNON; }
    @Override Seat[] seats() {
        Seat[] out = new Seat[SLOTS];
        for (int s = 0; s < SLOTS; s++) if (guns[s] != null && !guns[s].bot) out[s] = guns[s];
        return out;
    }
    @Override Seat join(int slot) { return guns[slot] = new Gun(); }
    @Override void vacate(int slot) { guns[slot] = null; }
    @Override int champion() { return winner; }
    @Override int winners() {
        int all = 0;
        if (winner >= 0) for (int s = 0; s < SLOTS; s++) if (guns[s] != null && guns[s].side == guns[winner].side) all |= 1 << s;
        return all;
    }
    @Override Seat figure(int slot) { return guns[slot]; }
    @Override void drop(int slot) {
        guns[slot].hp = 0;
        guns[slot].rise();
    }

    boolean mates(int a, int b) { return a != b && guns[a] != null && guns[b] != null && guns[a].side == guns[b].side; }

    /** Darf dieser Platz gerade fahren und schiessen? */
    boolean turn(int slot) {
        Gun g = slot < 0 ? null : guns[slot];
        return g != null && phase == PLAY && rest == 0 && timer > 0 && g.side == side && g.alive() && !g.fired;
    }

    /** Lebenspunkte eines Teams zusammen. */
    int strength(int team) {
        int sum = 0;
        for (Gun g : guns) if (g != null && g.side == team && g.alive()) sum += g.hp;
        return sum;
    }

    // ---- Landschaft ----

    /** Unberuehrte Landschaft zu dieser Nummer; so weiss die Anzeige, was schon weggesprengt ist. */
    static short[] land(int number) {
        Random r = new Random(number * 7919L + 13);
        double middle = W / 2.0 + r.nextDouble() * 6 - 3, wide = 10 + r.nextDouble() * 4, high = 10 + r.nextDouble() * 3.5, base = 15.5;
        int form = number % 3; // runder Huegel, zwei Gipfel, Tafelberg
        double a = r.nextDouble() * 6, b = r.nextDouble() * 6, c = r.nextDouble() * 6;
        short[] out = new short[COLS];
        for (int i = 0; i < COLS; i++) {
            double x = (double) i / FINE, d = (x - middle) / wide, hill = StrictMath.exp(-d * d);
            if (form == 1) hill = 0.95 * StrictMath.exp(-(d - 0.62) * (d - 0.62) * 4) + 0.85 * StrictMath.exp(-(d + 0.62) * (d + 0.62) * 4);
            else if (form == 2) hill = Math.min(0.92, 1.7 * StrictMath.exp(-d * d * 1.1));
            double rough = StrictMath.sin(x * 0.13 + a) * 1.1 + StrictMath.sin(x * 0.29 + b) * 0.6 + StrictMath.sin(x * 0.71 + c) * 0.25;
            out[i] = (short) Math.round(4 * (base + rough + high * hill));
        }
        return out;
    }

    float height(float x) {
        float at = Math.max(0, Math.min(COLS - 1.001f, x * FINE));
        int i = (int) at;
        return (ground[i] + (ground[i + 1] - ground[i]) * (at - i)) / 4f;
    }

    /** So hoch steht das Wasser in dieser Runde; ohne Grundwasser weit unter allem. */
    float water() { return (sizes & DRY) != 0 ? -99 : WATER; }
    boolean drowned(Gun g) { return g.y < DEEP && (sizes & DRY) == 0; }

    private static boolean inside(float x) { return x >= 0 && x <= W; }

    /** Sprengt einen Kreis weg; was darueber liegt, rutscht nach. */
    private void carve(float x, float y, float r) {
        for (int i = Math.max(0, (int) Math.ceil((x - r) * FINE)); i < COLS && i <= (x + r) * FINE; i++) {
            float d = (float) i / FINE - x, half = (float) Math.sqrt(Math.max(0, r * r - d * d)), top = ground[i] / 4f;
            float gone = Math.min(top, y + half) - Math.max(FLOOR, y - half);
            if (gone > 0) ground[i] = (short) Math.max(FLOOR * 4, ground[i] - Math.round(gone * 4));
        }
    }

    private void heap(float x, float r) {
        for (int i = Math.max(0, (int) Math.ceil((x - r) * FINE)); i < COLS && i <= (x + r) * FINE; i++) {
            float d = (float) i / FINE - x;
            ground[i] = (short) Math.min(38 * 4, ground[i] + Math.round(4 * (float) Math.sqrt(Math.max(0, r * r - d * d))));
        }
    }

    // ---- Runde ----

    @Override void newRound(Random random) {
        int king = crowned();
        round++;
        phase = COUNTDOWN;
        timer = 5 * RATE;
        winner = -1;
        turn = rest = 0;
        side = random.nextInt(2);
        number = random.nextInt(30000);
        System.arraycopy(land(number), 0, ground, 0, COLS);
        shells.clear();
        booms.clear();
        clouds.clear();
        breeze(random);
        int humans = 0, bots = 0;
        for (Gun g : guns) if (g != null && !g.bot) humans++;
        int each = (humans + bots(humans, 1) + 1) / 2, want = 2 * each - humans; // beide Teams gleich gross
        for (int s = 0; s < SLOTS; s++) if (guns[s] != null && guns[s].bot && ++bots > want) guns[s] = null;
        for (int s = 0; s < SLOTS && bots < want; s++)
            if (guns[s] == null) {
                (guns[s] = new Gun()).bot = true;
                bots++;
            }
        List<Integer> order = mix(guns, random);
        for (int i = 0; i < order.size(); i++) {
            int s = order.get(i);
            Gun g = new Gun();
            g.inherit(guns[s]);
            g.crown = (king >> s & 1) != 0;
            g.side = i % 2; // siehe mix: jede Runde neue Teams
            float out = 13 + (i / 2 + 0.25f + random.nextFloat() * 0.5f) * 27f / each;
            g.x = g.side == 0 ? out : W - out;
            g.y = height(g.x);
            g.angle = g.side == 0 ? 320 : HALF_TURN - 320;
            g.stock[BIG] = g.stock[STRIKE] = g.stock[ROLL] = g.chutes = g.turret = 1;
            g.stock[1 + random.nextInt(KINDS - 1)]++;
            if (g.gift > 0) g.stock[g.gift] += 2;
            if (g.gift2 > 0) g.stock[g.gift2] += 2;
            guns[s] = g;
        }
        cloud(random, 20 + random.nextInt(80));
    }

    private void breeze(Random random) { wind = random.nextInt(11) + random.nextInt(11) - 10; }

    /** Neue Wolke mit einem Spezialgeschoss oder, sobald geschossen wurde, manchmal einem Herz oder Fallschirm darin. */
    private void cloud(Random random, float x) {
        if (clouds.size() >= MAX_CLOUDS) return;
        float speed = 0.02f + random.nextFloat() * 0.03f;
        boolean right = x < 0 || x <= W && random.nextBoolean();
        int luck = turn == 0 ? 99 : random.nextInt(100);
        clouds.add(new float[] {x, 33 + random.nextFloat() * 6, right ? speed : -speed, luck < 23 ? HEART : luck < 40 ? CHUTE : 1 + random.nextInt(KINDS - 1)});
    }

    private void next(Random random) {
        for (Gun g : guns) if (g != null && g.side == side) g.skips = g.fired ? 0 : Math.min(9, g.skips + 1);
        for (Gun g : guns) if (g != null && g.side != side && g.guard > 0) g.guard--; // ein gegnerischer Zug ist vorbei
        side ^= 1;
        turn++;
        rest = 0;
        timer = SHORT;
        for (Gun g : guns) if (g != null && !g.bot && g.side == side && g.alive() && g.skips == 0) timer = AIM; // der Computer braucht nie so lange
        breeze(random);
        int full = 0;
        for (float[] c : clouds) if (c[3] > 0) full++;
        if (full < 3 && random.nextInt(100) < 45) cloud(random, random.nextBoolean() ? -6 : W + 6);
        for (Gun g : guns) if (g != null) ready(g);
    }

    private void ready(Gun g) {
        g.fired = false;
        if (g.tired > 0) g.tired--;
        g.fuel = g.talent == World.RUNNER ? 2 * FUEL : FUEL;
        g.goalAngle = -1;
    }

    // ---- Bedienung ----

    /** Geschoss in der Eingabe; ab dem achten hilft WILD aus. */
    static int bits(int kind) { return kind == BAT ? WILD : kind == PORT ? WILD | 1 << WEAPON : kind == STRIKE ? WILD | 2 << WEAPON : kind == ARROW ? WILD | 3 << WEAPON : kind == ROLL ? WILD | 4 << WEAPON : kind == GUARD ? WILD | 5 << WEAPON : kind == GUNSHIP ? WILD | 6 << WEAPON : kind << WEAPON; }

    private static int kind(int input) {
        int n = input >> WEAPON & 7;
        return (input & WILD) == 0 ? n : n == 0 ? BAT : n == 1 ? PORT : n == 2 ? STRIKE : n == 3 ? ARROW : n == 4 ? ROLL : n == 5 ? GUARD : n == 6 ? GUNSHIP : SHELL;
    }

    /** Zielen geht immer, fahren nur, wenn man dran ist. */
    private void handle(Gun g, int slot, int input) {
        if (g.spirit()) {
            if ((input & SPIRIT) != 0) haunt(g, input);
            return;
        }
        if ((input & AIMED) == 0 || !g.alive()) return;
        int kind = kind(input);
        if (kind == STRIKE) g.mark = input & 1023; // hier ist der Winkel die Stelle
        else {
            g.angle = input & HALF_TURN - 1;
            g.power = input >> POWER & FULL;
        }
        g.weapon = g.can(kind) ? kind : SHELL;
        int way = (input & RIGHT) != 0 ? 1 : (input & LEFT) != 0 ? -1 : 0;
        if (way == 0 || !turn(slot) || g.fuel <= 0) return;
        if (g.talent == World.PHASER) { // fliegt, auch ueber den Huegel
            float up = 0;
            for (int i = 0; i <= 6; i++) up = Math.max(up, height(g.x + way * i));
            g.x = Math.max(3, Math.min(W - 3, g.x + way * GLIDE));
            g.y = Math.max(Math.max(water(), height(g.x)), g.y + Math.max(-0.5f, Math.min(0.5f, up + ABOVE - g.y)));
            g.fuel -= WHEELS / 2;
            return;
        }
        if (g.y > height(g.x) + 0.1f) return;
        float to = g.x + way * WHEELS, low = g.x >= W / 2f + 12 ? W / 2f + 12 : 3, top = g.x <= W / 2f - 12 ? W / 2f - 12 : W - 3; // auf dem Huegel steht nur, wer sich dorthin versetzt hat
        if (to < low || to > top || height(to + way * 0.5f) - height(g.x) > 1.3f) return; // zu steil
        for (int s = 0; s < SLOTS; s++) if (mates(s, slot) && guns[s].alive() && Math.abs(guns[s].x - to) < 3.4f && Math.abs(guns[s].x - to) < Math.abs(guns[s].x - g.x)) return;
        g.x = to;
        g.y = height(to);
        g.fuel -= WHEELS;
    }

    private void haunt(Gun g, int input) {
        double a = (input & 1023) * Math.PI / 512;
        float v = (g.talent == World.RUNNER ? 0.8f : 0.55f) * (input >> POWER & FULL) / FULL;
        g.gx = Math.max(2, Math.min(W - 2, g.gx + (float) StrictMath.cos(a) * v));
        g.gy = Math.max(height(g.gx) + 1.5f, Math.min(HIGHEST, g.gy + (float) StrictMath.sin(a) * v));
    }

    /** Ein Windstoss drueckt alle Geschosse und die anderen Geister in der Naehe vom Geist weg, egal zu wem sie gehoeren. */
    private void blow(Gun g) {
        for (Shell m : shells) {
            float dx = m.x - g.gx, dy = m.y - g.gy, d = (float) Math.sqrt(dx * dx + dy * dy);
            if (m.under || m.kind == STRIKE || m.kind == GUNSHIP || m.kind == ROLL && m.count > 0 || d >= GUST) continue;
            float push = 0.09f * (1 - 0.6f * d / GUST) / Math.max(0.1f, d);
            m.vx += dx * push;
            m.vy += dy * push;
        }
        for (Gun o : guns) {
            if (o == null || o == g || !o.spirit()) continue;
            float dx = o.gx - g.gx, dy = o.gy - g.gy, d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d >= GUST) continue;
            float push = 1.1f * (1 - 0.6f * d / GUST);
            if (d < 0.1f) dy = d = 1; // genau aufeinander: nach oben
            o.gx = Math.max(2, Math.min(W - 2, o.gx + dx / d * push));
            o.gy = Math.max(height(o.gx) + 1.5f, Math.min(HIGHEST, o.gy + dy / d * push));
        }
    }

    @Override void predict(int slot, int input) { handle(guns[slot], slot, input); }

    @Override void apply(int slot, int input) {
        Gun g = guns[slot];
        if (phase != PLAY || g.left) return;
        handle(g, slot, input);
        if (g.spirit()) {
            if ((input & FIRE) != 0 && g.gust == 0) g.gust = CALM;
            return;
        }
        if ((input & FIRE) == 0 || !turn(slot) || shells.size() >= MAX_SHELLS) return;
        g.fired = true;
        g.shots++;
        if (g.weapon == GUARD) { // statt eines Schusses
            g.turret--;
            g.guard = WATCH;
            g.weapon = SHELL;
            return;
        }
        if (g.weapon == GUNSHIP) {
            g.call = 2;
            g.weapon = SHELL;
            Shell m = new Shell();
            m.kind = GUNSHIP;
            m.owner = slot;
            m.vx = g.side == 0 ? CRUISE : -CRUISE;
            m.x = g.side == 0 ? -ASIDE : W + ASIDE;
            m.y = CEILING;
            shells.add(m);
            return;
        }
        if (g.weapon == BAT) {
            shells.add(release(g, slot));
            g.tired = 3; // jedes zweite Mal
            g.weapon = SHELL;
            return;
        }
        if (g.weapon != SHELL && g.weapon != PORT && !g.endless(g.weapon)) g.stock[g.weapon]--;
        if (g.weapon == STRIKE) {
            shells.add(plane(g, slot, g.mark * W / 1023f));
            g.weapon = SHELL; // das Ziel waehlt man jedes Mal neu
            return;
        }
        Shell m = shot(g, g.angle, g.power);
        m.kind = g.weapon;
        m.owner = slot;
        shells.add(m);
        if (!g.can(g.weapon) || g.weapon == PORT) g.weapon = SHELL;
    }

    /** Das Flugzeug kommt von der eigenen Seite. Bis zum Ziel braucht es immer gleich lang, daraus folgt, wo das Ziel ist. */
    private Shell plane(Gun g, int slot, float at) {
        Shell m = new Shell();
        m.kind = STRIKE;
        m.owner = slot;
        m.vx = g.side == 0 ? JET : -JET;
        m.x = at - Math.signum(m.vx) * RUN;
        m.y = path(-RUN);
        return m;
    }

    /** Mitte des Bereichs, den dieses Flugzeug beschiesst. */
    static float target(Shell m) { return m.x + m.vx * (RUN / JET - m.age); }

    private static float path(float d) { return 37 + 11 * d * d / RUN / RUN; }

    /** Der Luftschlag: Tiefflug ueber das Ziel, dabei eine Reihe kleiner Geschosse schraeg nach vorn. */
    private boolean attack(Shell m) {
        float before = m.y, d = m.age * JET - RUN;
        m.x += m.vx;
        m.y = path(d);
        m.vy = m.y - before;
        if (d >= OPEN && d <= CEASE) {
            float way = Math.signum(m.vx), nx = m.x + way * 5, ny = m.y - 1.5f;
            float tx = target(m) + way * ((d - OPEN) / (CEASE - OPEN) * 2 - 1) * SWATH + (m.age * 37 % 7 - 3) * 0.25f, dx = tx - nx, dy = height(tx) - ny, far = (float) Math.sqrt(dx * dx + dy * dy);
            spawn(m, ROUND, nx, ny, dx / far * 2.8f, dy / far * 2.8f);
        }
        return d > RUN;
    }

    /** Die Notwaffe fliegt langsam ueber die ganze Karte; count merkt sich je Platz, wer seine Granate schon hat. */
    private boolean support(Shell m) {
        m.x += m.vx;
        float way = Math.signum(m.vx), near = 1e9f;
        Gun aim = null;
        for (int s = 0; s < SLOTS; s++) {
            Gun g = guns[s];
            if (g == null || !g.alive() || s == m.owner || mates(s, m.owner)) continue;
            float ahead = (g.x - m.x) * way;
            if (Math.abs(ahead) < near) {
                near = Math.abs(ahead);
                aim = g;
            }
            if (ahead > LEAD || (m.count >> s & 1) != 0) continue;
            m.count |= 1 << s;
            float sx = m.x - way * 2, sy = m.y - 2; // Bahn, die Schwerkraft und Wind schon mitrechnet
            spawn(m, GRENADE, sx, sy, (g.x - sx) / FLIGHT - wind * WIND * FLIGHT / 2, (g.y + HIGH - sy) / FLIGHT + GRAVITY * FLIGHT / 2);
        }
        if (aim != null && near < 24 && m.age % 3 == 0) {
            float nx = m.x + way * 3, ny = m.y - 2, dx = aim.x + (m.age / 3 * 5 % 13 - 6) * 0.55f - nx, dy = aim.y + HIGH - ny, far = (float) Math.sqrt(dx * dx + dy * dy);
            spawn(m, BULLET, nx, ny, dx / far * 2.6f, dy / far * 2.6f);
        }
        return m.x < -ASIDE - 1 || m.x > W + ASIDE + 1;
    }

    /** Das Flattertier; es sucht sich den Gegner, der dem Ende der gezielten Flugbahn am naechsten steht. */
    private Shell release(Gun g, int slot) {
        Shell m = shot(g, g.angle, g.power);
        float v = 0.5f / (float) Math.sqrt(m.vx * m.vx + m.vy * m.vy);
        m.vx *= v;
        m.vy *= v;
        m.kind = BAT;
        m.owner = slot;
        m.count = Math.max(0, prey(slot, Gunner.lands(this, g, g.angle, g.power)));
        return m;
    }

    /** Lebender Gegner, der dieser Stelle am naechsten ist, oder -1. */
    private int prey(int owner, float x) {
        int best = -1;
        for (int s = 0; s < SLOTS; s++) if (guns[s] != null && guns[s].alive() && s != owner && !mates(s, owner) && (best < 0 || Math.abs(guns[s].x - x) < Math.abs(guns[best].x - x))) best = s;
        return best;
    }

    /** Das Flattertier fliegt ueber alles hinweg zum Ziel, beisst ein paarmal und verschwindet nach oben. */
    private boolean flutter(Shell m) {
        int target = m.count & 7, stage = m.count >> 3 & 3;
        Gun foe = target < SLOTS ? guns[target] : null;
        if (stage < 2 && (foe == null || !foe.alive())) {
            target = prey(m.owner, m.x);
            stage = target < 0 ? 2 : 0;
            foe = target < 0 ? null : guns[target];
            m.age = 10;
        }
        if (stage >= 2) {
            m.vx *= 0.95f;
            m.vy = Math.min(0.7f, m.vy + 0.04f);
        } else if (stage == 1) {
            m.x = foe.x;
            m.y = foe.y + HIGH + 1.2f;
            if (m.age % CHEW == 0) hurt(target, turn >= HOT ? 2 * BITE : BITE, m.owner);
            if (m.age >= BITES * CHEW) {
                stage = 2;
                m.age = 0;
            }
        } else if (m.age > 8) {
            float dx = foe.x - m.x, up = foe.y + HIGH + 0.6f;
            if (Math.abs(dx) > 7) for (int i = 0; i <= 8; i++) up = Math.max(up, height(m.x + Math.signum(dx) * i) + 5);
            m.vx += (Math.max(-0.75f, Math.min(0.75f, dx * 0.2f)) - m.vx) * 0.25f;
            m.vy += (Math.max(-0.75f, Math.min(0.75f, (up - m.y) * 0.2f)) - m.vy) * 0.25f;
            if (Math.abs(dx) + Math.abs(foe.y + HIGH - m.y) < 1.8f || m.age > 600) {
                stage = m.age > 600 ? 2 : 1;
                m.age = 0;
                m.vx = m.vy = 0;
            }
        }
        m.count = Math.max(0, target) | stage << 3;
        m.x += m.vx;
        m.y = stage == 1 ? m.y : Math.max(m.y + m.vy, height(m.x) + 0.8f);
        return m.y > 62 || stage == 2 && m.age > 120;
    }

    /** Geschoss an der Muendung. */
    static Shell shot(Gun g, int angle, int power) {
        Shell m = new Shell();
        float a = (float) (angle * Math.PI / HALF_TURN), cos = (float) StrictMath.cos(a), sin = (float) StrictMath.sin(a), v = 0.3f + 1.45f * power / FULL;
        m.x = g.x + cos * LONG;
        m.y = g.y + HIGH + sin * LONG;
        m.vx = cos * v;
        m.vy = sin * v;
        return m;
    }

    /** Ein Viertelschritt durch die Luft. */
    static void fly(Shell m, int wind) {
        m.vx += wind * WIND / STEPS;
        m.vy -= GRAVITY / STEPS;
        m.x += m.vx / STEPS;
        m.y += m.vy / STEPS;
    }

    // ---- Ablauf ----

    @Override void advance(Random random) {
        tick++;
        if (timer > 0) timer--;
        for (int i = booms.size() - 1; i >= 0; i--) if (++booms.get(i).age > 15) booms.remove(i); // neue haben danach alle Alter 1
        for (int i = clouds.size() - 1; i >= 0; i--) {
            float[] c = clouds.get(i);
            c[0] += c[2];
            if (c[0] < -8 || c[0] > W + 8) clouds.remove(i);
        }
        if (phase == COUNTDOWN) {
            if (timer > 0) return;
            phase = PLAY;
            timer = AIM;
            for (Gun g : guns) if (g != null) ready(g);
            return;
        }
        if (phase != PLAY) return;
        for (int s = 0; s < SLOTS; s++) if (guns[s] != null && guns[s].bot && turn(s)) apply(s, Gunner.think(this, s, random));
        for (int s = 0; s < SLOTS; s++) {
            Gun g = guns[s];
            if (g == null || !g.spirit()) continue;
            if (g.gust > 0) g.gust--;
            if (g.bot) apply(s, Gunner.haunt(this, s, random));
            if (g.blows()) blow(g);
        }
        for (int i = shells.size() - 1; i >= 0; i--) if (move(shells.get(i))) shells.remove(i);
        for (int s = 0; s < SLOTS; s++) intercept(s);
        boolean falling = false;
        for (int s = 0; s < SLOTS; s++) if (guns[s] != null) falling |= settle(s);
        boolean waiting = false;
        for (int s = 0; s < SLOTS; s++) waiting |= turn(s);
        boolean over = strength(0) == 0 || strength(1) == 0;
        if (!over && waiting || !shells.isEmpty() || falling) {
            rest = 0;
            return;
        }
        if (++rest < REST) return;
        if (over || turn + 1 >= LAST) finish(random);
        else next(random);
    }

    private void finish(Random random) {
        phase = END;
        timer = 7 * RATE;
        int a = strength(0), b = strength(1);
        if (a != b) for (int s = SLOTS - 1; s >= 0; s--) if (guns[s] != null && guns[s].side == (a > b ? 0 : 1)) winner = s;
        for (int s = 0; s < SLOTS; s++) if ((winners() >> s & 1) != 0) guns[s].wins++;
        settle(random);
    }

    /** Kanonen folgen dem Boden; ein tiefer Fall schadet. Liefert, ob sie noch faellt. */
    private boolean settle(int slot) {
        Gun g = guns[slot];
        float low = height(g.x);
        if (g.talent == World.PHASER && g.alive()) { // schwebt, bis er geschossen hat, und sinkt dann sanft
            g.sink = g.drop = 0;
            if (g.y > low && !turn(slot)) {
                for (Gun o : guns) if (o != null && o != g && o.alive() && Math.abs(o.x - g.x) < 3.4f) g.x = Math.max(3, Math.min(W - 3, g.x + (g.x < o.x ? -0.2f : 0.2f))); // nicht auf jemandem landen
                g.y -= 0.3f;
            }
            low = Math.max(water(), height(g.x)); // schwimmt nicht, er schwebt darueber
            g.y = Math.max(g.y, low);
            return g.y > low + 0.02f && !turn(slot);
        }
        if (g.y <= low + 0.02f) {
            g.y = low;
            if (drowned(g) && g.alive()) hurt(slot, g.hp, -1); // ertrunken
            if (g.drop > DEEP_FALL && g.alive()) hurt(slot, (g.drop - 20) / 5, -1);
            g.drop = 0;
            g.sink = 0;
            g.open = false;
            return false;
        }
        // Der Fallschirm geht von selbst auf, aber nur, wenn der Sturz sonst schaden wuerde
        if (!g.open && g.chutes > 0 && g.alive() && g.drop + (g.y - low) * 10 > DEEP_FALL) {
            g.open = true;
            g.chutes--;
        }
        if (g.open) {
            g.drop = 0;
            g.sink = GENTLE;
            g.y = Math.max(low, g.y - GENTLE);
            return true;
        }
        float before = g.y;
        g.sink = Math.min(0.9f, g.sink + 0.035f);
        g.y = Math.max(low, g.y - g.sink);
        g.drop = Math.min(120, g.drop + Math.round((before - g.y) * 10));
        return true;
    }

    /** Bewegt ein Geschoss; liefert, ob es verschwindet. */
    private boolean move(Shell m) {
        m.age++;
        if (m.kind == BAT) return flutter(m);
        if (m.kind == STRIKE) return attack(m);
        if (m.kind == GUNSHIP) return support(m);
        if (m.kind == ROLL && m.count > 0) return roll(m);
        for (int step = 0; step < STEPS; step++) {
            if (m.under) {
                float v = (float) Math.sqrt(m.vx * m.vx + m.vy * m.vy);
                m.x += m.vx / v * 0.6f / STEPS;
                m.y += m.vy / v * 0.6f / STEPS;
                if (!inside(m.x) || m.y > height(m.x)) m.under = false; // auf der anderen Seite wieder heraus
                else if (step == 0 && ++m.count > DIG || m.y < FLOOR) return explode(m);
            } else {
                boolean rising = m.vy > 0;
                if (m.kind == SEEK && !rising) seek(m);
                fly(m, wind);
                if (m.kind == CLUSTER && rising && m.vy <= 0) {
                    for (int i = -2; i <= 2; i++) spawn(m, BIT, m.x + i * 0.4f, m.y, m.vx + i * 0.09f, 0.12f - Math.abs(i) * 0.03f);
                    return true;
                }
            }
            for (float[] c : clouds) {
                float dx = (m.x - c[0]) / 5, dy = (m.y - c[1]) / 2.5f;
                if (c[3] == 0 || dx * dx + dy * dy > 1) continue;
                Gun g = guns[m.owner];
                if (c[3] == HEART) {
                    if (g == null || !g.alive() || g.hp >= HEALTH) continue; // bleibt fuer jemanden, der es braucht
                    g.hp = Math.min(HEALTH, g.hp + MEND);
                } else if (c[3] == CHUTE) {
                    if (g == null || !g.alive()) continue;
                    g.chutes = Math.min(MOST, g.chutes + 1);
                } else if (g != null) g.stock[(int) c[3]] = Math.min(MOST, g.stock[(int) c[3]] + 1);
                c[3] = 0;
            }
            if (m.x < -60 || m.x > W + 60 || m.y < -5) return true;
            for (int s = 0; s < SLOTS && m.kind != PORT; s++) {
                Gun g = guns[s];
                if (g == null || !g.alive() || s == m.owner && m.age < 12) continue;
                float dx = m.x - g.x, dy = m.y - g.y - HIGH;
                if (dx * dx + dy * dy >= 1.9f * 1.9f) continue;
                m.y = Math.min(m.y, g.y + 0.5f); // Volltreffer reissen auch den Boden darunter weg
                return explode(m);
            }
            if (m.under || !inside(m.x) || m.y > height(m.x)) continue;
            if (m.kind == PORT) {
                land(m);
                return true;
            }
            if (m.kind == ROLL) {
                float slope = slope(m.x), v = Math.abs(slope) > 0.06f ? -Math.signum(slope) * 0.2f : Math.signum(m.vx) * 0.25f;
                m.vx = v == 0 ? 0.1f : v;
                m.count = 1;
                m.y = height(m.x) + BALL;
                return false;
            }
            if (m.kind == DRILL && m.count <= DIG) {
                m.under = true;
                continue;
            }
            if (m.kind == BOUNCE && ++m.count < 3) {
                float slope = height(m.x + 0.6f) - height(m.x - 0.6f), nx = -slope / 1.2f, len = (float) Math.sqrt(nx * nx + 1), ny = 1 / len;
                nx /= len;
                float into = m.vx * nx + m.vy * ny;
                m.vx = (m.vx - 2 * into * nx) * 0.75f;
                m.vy = Math.max(0.35f, (m.vy - 2 * into * ny) * 0.75f);
                m.y = height(m.x) + 0.05f;
                continue;
            }
            return explode(m);
        }
        return false;
    }

    private static final float BALL = 0.7f; // Radius des Rollers

    private float slope(float x) { return (height(x + 1.5f) - height(x - 1.5f)) / 3; }

    /** Der Roller klebt am Boden und nimmt bergab Schwung auf. Bei jemandem, am Rand oder wenn er liegen bleibt, explodiert er. */
    private boolean roll(Shell m) {
        float slope = Math.max(-2, Math.min(2, slope(m.x))), before = m.y, way = Math.signum(m.vx);
        float v = m.vx - slope * 0.02f - way * 0.0015f;
        m.vx = Math.max(-0.75f, Math.min(0.75f, v));
        boolean lies = m.vx * way <= 0.02f;
        // An steilen Stellen geht es vor allem abwaerts
        m.x += m.vx / (float) Math.sqrt(1 + slope * slope);
        if (!inside(m.x)) {
            m.x = Math.max(0, Math.min(W, m.x));
            lies = true;
        }
        m.y = height(m.x) + BALL;
        m.vy = Math.max(-2, Math.min(2, m.y - before));
        for (int s = 0; s < SLOTS; s++) {
            Gun g = guns[s];
            if (g == null || !g.alive() || s == m.owner && m.age < 12) continue;
            float dx = m.x - g.x, dy = m.y - g.y - HIGH;
            if (dx * dx + dy * dy < 1.9f * 1.9f) return explode(m);
        }
        return (lies || m.age > 900) && explode(m);
    }

    /** Worauf das Abwehrgeschuetz dieses Platzes gerade feuert: das naechste gegnerische Geschoss, das herankommt und zu sehen ist. */
    Shell threat(int slot) {
        Gun g = guns[slot];
        if (g == null || !g.alive() || g.guard == 0) return null;
        Shell best = null;
        float near = SIGHT, ox = g.x, oy = g.y + HIGH;
        for (Shell m : shells) {
            // Unter der Erde kommt es an nichts heran, und Flugzeuge und ihre Kugeln sind zu schnell
            if (m.owner == slot || mates(m.owner, slot) || m.under || m.kind == STRIKE || m.kind == ROUND || m.kind == PORT || m.kind == GUNSHIP || m.kind == BULLET) continue;
            float dx = ox - m.x, dy = oy - m.y, d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d >= near || dx * m.vx + dy * m.vy <= 0) continue;
            boolean seen = true;
            for (int i = 1; i < 8; i++) seen &= height(m.x + dx * i / 8) < m.y + dy * i / 8 + 0.4f;
            if (!seen) continue;
            near = d;
            best = m;
        }
        return best;
    }

    /** Faengt kurz vor dem Einschlag ab. Nur die Dicke Bombe reisst dabei noch alles in ihrer Naehe mit. */
    private void intercept(int slot) {
        Shell m = threat(slot);
        if (m == null) return;
        float dx = guns[slot].x - m.x, dy = guns[slot].y + HIGH - m.y;
        if (dx * dx + dy * dy > NEAR * NEAR) return;
        shells.remove(m);
        if (m.kind == BIG) {
            explode(m);
            return;
        }
        if (booms.size() >= MAX_BOOMS) return;
        Boom b = new Boom();
        b.x = m.x;
        b.y = m.y;
        b.r = 1.6f;
        booms.add(b);
    }

    /** Versetzt die Kanone dorthin, wo ihr Geschoss gelandet ist, neben die, die dort schon stehen. */
    private void land(Shell m) {
        Gun g = guns[m.owner];
        if (g == null || !g.alive()) return;
        for (float away = 0; away < W; away += 0.5f) for (int e = -1; e <= 1; e += 2) {
            float x = m.x + e * away;
            boolean free = x >= 3 && x <= W - 3;
            for (Gun o : guns) free &= o == null || o == g || !o.alive() || Math.abs(o.x - x) >= 3.4f;
            if (!free) continue;
            g.x = x;
            g.y = height(x);
            g.sink = g.drop = 0;
            g.open = false;
            return;
        }
    }

    /** Die Suchrakete lenkt beim Sinken zum naechsten Gegner. */
    private void seek(Shell m) {
        Gun best = null;
        for (int s = 0; s < SLOTS; s++) if (guns[s] != null && guns[s].alive() && s != m.owner && !mates(s, m.owner) && (best == null || Math.abs(guns[s].x - m.x) < Math.abs(best.x - m.x))) best = guns[s];
        if (best == null) return;
        float left = Math.max(1, m.y - best.y), time = left / Math.max(0.35f, -m.vy), want = (best.x - m.x) / time;
        m.vx += Math.max(-0.009f, Math.min(0.009f, want - m.vx));
        m.vy = Math.max(m.vy, -0.8f);
    }

    private void spawn(Shell from, int kind, float x, float y, float vx, float vy) {
        if (shells.size() >= MAX_SHELLS) return;
        Shell n = new Shell();
        n.kind = kind;
        n.owner = from.owner;
        n.age = 12;
        n.x = x;
        n.y = y;
        n.vx = vx;
        n.vy = vy;
        shells.add(n);
    }

    private boolean explode(Shell m) {
        if (m.kind == ARROW) {
            if (inside(m.x) && guns[m.owner] != null && shells.size() < MAX_SHELLS) shells.add(plane(guns[m.owner], m.owner, m.x));
            return true;
        }
        float r = RADIUS[m.kind];
        if (m.kind == EARTH) heap(m.x, r);
        else carve(m.x, m.y, r);
        if (booms.size() < MAX_BOOMS) {
            Boom b = new Boom();
            b.x = m.x;
            b.y = m.y;
            b.r = r;
            b.earth = m.kind == EARTH;
            booms.add(b);
        }
        if (m.kind == HAIL) for (int i = 0; i < 6; i++) spawn(m, SKY, m.x + (i - 2.5f) * 2.6f + i % 2, 60 + i * 5, 0, -0.5f);
        for (int s = 0; s < SLOTS; s++) {
            Gun g = guns[s];
            if (g == null || !g.alive()) continue;
            float dx = g.x - m.x, dy = g.y + HIGH - m.y, d = (float) Math.sqrt(dx * dx + dy * dy), reach = r + 1.6f;
            if (d >= reach) continue;
            float hit = DAMAGE[m.kind] * Math.min(1, 1.35f * (1 - d / reach) + 0.15f);
            if (turn >= HOT) hit *= 2;
            if (s == m.owner || mates(s, m.owner)) hit /= 2;
            hurt(s, Math.max(1, Math.round(hit)), m.owner);
        }
        return true;
    }

    private void hurt(int slot, int damage, int by) {
        Gun g = guns[slot];
        g.hp = Math.max(0, g.hp - damage);
        if (g.hp > 0) {
            if (g.hp <= WEAK && g.call == 0) g.call = 1;
            return;
        }
        g.rise();
        if (by >= 0 && by != slot && !mates(by, slot) && guns[by] != null) guns[by].downs++;
        Boom b = new Boom();
        b.x = g.x;
        b.y = g.y + HIGH;
        b.r = 3.5f;
        if (booms.size() < MAX_BOOMS) booms.add(b);
    }

    // ---- Uebertragung ----

    @Override protected void write(ByteBuffer b) {
        b.putShort((short) number).put((byte) side).put((byte) turn).put((byte) wind).put((byte) rest).put((byte) winner);
        for (Gun g : guns) {
            b.put((byte) (g == null ? 0 : 1 | (g.left ? 2 : 0) | (g.bot ? 4 : 0) | (g.crown ? 8 : 0) | (g.fired ? 16 : 0) | g.side << 5));
            if (g == null) continue;
            b.putInt(g.id).putInt(g.ack).putShort((short) g.wins).put((byte) g.talent).put((byte) g.losses).put((byte) g.gift).put((byte) g.gift2)
                    .putFloat(g.x).putFloat(g.y).putFloat(g.fuel).putFloat(g.sink).put((byte) g.drop).put((byte) g.hp).putShort((short) g.angle).put((byte) g.power)
                    .put((byte) g.weapon).put((byte) Math.min(99, g.shots)).put((byte) Math.min(99, g.downs)).put((byte) g.skips).put((byte) g.tired).put((byte) (g.chutes | (g.open ? 64 : 0))).put((byte) (g.turret | g.guard << 1 | g.call << 3));
            if (g.hp <= 0) b.putFloat(g.gx).putFloat(g.gy).put((byte) g.gust);
            for (int i = 1; i < KINDS; i++) b.put((byte) g.stock[i]);
        }
        b.put((byte) shells.size());
        for (Shell m : shells) b.putFloat(m.x).putFloat(m.y).putFloat(m.vx).putFloat(m.vy).put((byte) (m.kind | m.owner << 5)).put((byte) Math.min(127, m.age)).put((byte) (m.count << 1 | (m.under ? 1 : 0)));
        b.put((byte) booms.size());
        for (Boom m : booms) b.putShort((short) Math.round(m.x * 50)).putShort((short) Math.round(m.y * 50)).put((byte) Math.round(m.r * 10)).put((byte) (m.age | (m.earth ? 64 : 0)));
        b.put((byte) clouds.size());
        for (float[] c : clouds) b.putFloat(c[0]).putFloat(c[1]).putFloat(c[2]).put((byte) c[3]);
        for (short g : ground) b.put((byte) g);
    }

    private static boolean sane(float x, float y) { return x > -80 && x < W + 80 && y > -20 && y < 400; }

    @Override protected boolean read(ByteBuffer b) {
        number = b.getShort();
        side = b.get();
        turn = b.get();
        wind = b.get();
        rest = b.get();
        winner = b.get();
        if (number < 0 || side < 0 || side > 1 || turn < 0 || Math.abs(wind) > 10 || rest < 0 || winner < -1 || winner >= SLOTS) return false;
        for (int s = 0; s < SLOTS; s++) {
            int flags = b.get();
            if ((flags & 1) == 0) continue;
            Gun g = guns[s] = new Gun();
            g.left = (flags & 2) != 0;
            g.bot = (flags & 4) != 0;
            g.crown = (flags & 8) != 0;
            g.fired = (flags & 16) != 0;
            g.side = flags >> 5 & 1;
            g.id = b.getInt();
            g.ack = b.getInt();
            g.wins = b.getShort();
            g.talent = b.get();
            g.losses = b.get();
            g.gift = b.get();
            g.gift2 = b.get();
            g.x = b.getFloat();
            g.y = b.getFloat();
            g.fuel = b.getFloat();
            g.sink = b.getFloat();
            g.drop = b.get();
            g.hp = b.get();
            g.angle = b.getShort();
            g.power = b.get() & 0xFF;
            g.weapon = b.get();
            g.shots = b.get();
            g.downs = b.get();
            g.skips = b.get();
            g.tired = b.get();
            int silk = b.get();
            g.chutes = silk & 63;
            g.open = (silk & 64) != 0;
            int watch = b.get();
            g.turret = watch & 1;
            g.guard = watch >> 1 & 3;
            g.call = watch >> 3 & 3;
            if (g.hp <= 0) {
                g.gx = b.getFloat();
                g.gy = b.getFloat();
                g.gust = b.get();
                if (!inside(g.gx) || !sane(g.gx, g.gy) || g.gust < 0 || g.gust > CALM) return false;
            }
            for (int i = 1; i < KINDS; i++) if ((g.stock[i] = b.get()) < 0) return false;
            if (!inside(g.x) || !sane(g.x, g.y) || !(g.sink >= 0 && g.sink < 2) || !(Math.abs(g.fuel) < 100) || g.hp < 0 || g.hp > HEALTH || g.angle < 0 || g.angle >= HALF_TURN || g.weapon < 0 || g.weapon >= KINDS && g.weapon != BAT && g.weapon != PORT && g.weapon != ARROW && g.weapon != GUARD && g.weapon != GUNSHIP || g.tired < 0) return false;
        }
        if (winner >= 0 && guns[winner] == null) return false;
        for (int n = b.get(); n > 0; n--) {
            Shell m = new Shell();
            m.x = b.getFloat();
            m.y = b.getFloat();
            m.vx = b.getFloat();
            m.vy = b.getFloat();
            int what = b.get() & 0xFF;
            m.kind = what & 31;
            m.owner = what >> 5;
            m.age = b.get();
            int more = b.get();
            m.count = more >> 1;
            m.under = (more & 1) != 0;
            if (!sane(m.x, m.y) || !(Math.abs(m.vx) < 20) || !(Math.abs(m.vy) < 20) || m.kind > BULLET || m.kind > ARROW && m.kind < GUNSHIP || m.owner >= SLOTS) return false;
            shells.add(m);
        }
        for (int n = b.get(); n > 0; n--) {
            Boom m = new Boom();
            m.x = b.getShort() / 50f;
            m.y = b.getShort() / 50f;
            m.r = b.get() / 10f;
            int more = b.get();
            m.age = more & 63;
            m.earth = (more & 64) != 0;
            booms.add(m);
        }
        for (int n = b.get(); n > 0; n--) {
            float[] c = {b.getFloat(), b.getFloat(), b.getFloat(), b.get()};
            if (!sane(c[0], c[1]) || !(Math.abs(c[2]) < 1) || c[3] < 0 || c[3] >= KINDS && c[3] != HEART && c[3] != CHUTE) return false;
            clouds.add(c);
        }
        for (int i = 0; i < COLS; i++) ground[i] = (short) (b.get() & 0xFF);
        return true;
    }
}
