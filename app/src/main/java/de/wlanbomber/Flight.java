package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Luftkampf von der Seite. Jeder hat ein Flugzeug mit Maschinengewehr und eine Basis am Boden. Nur Bomben zerstoeren
 * Basen, und die stecken in Wolken. Wessen Basis als letzte steht, gewinnt. Der Himmel geht links und rechts endlos weiter.
 * Mit Teams gibt es nur zwei Basen: Jedes Mitglied fuehrt denselben Stand (home, base, chip), siehe share.
 */
final class Flight extends Game {
    /** Eingabe: Tasten, dazu ab Bit 8 die Richtung in 256 Teilen eines Kreises (0 rechts, 64 unten), ab Bit 16 der Schub von 0 bis 15. */
    static final int STEER = 1, FIRE = 2, BOMB = 4, ROCKET = 8, SWITCH = 128, CHOOSE = 4; // ab diesem Bit: gewaehltes Flugzeug + 1
    /** Flugzeuge: Jaeger, Bomber, Jagdbomber und der Ueberlegene, den nicht jeder nehmen darf. */
    static final int FIGHTER = 0, BOMBER_PLANE = 1, MIXED = 2, ACE = 3, TYPES = 4;
    private static final float[] TURNS = {0.21f, 0.1f, 0.15f, 0.17f}, SPEEDS = {1.08f, 0.92f, 1, 1.5f};
    private static final int[] CARRY = {1, 4, 2, 6}, START = {0, 2, 1, 3};
    /** Langsamer traegt der Fluegel nicht mehr. */
    private static final float[] STALLS = {0.21f, 0.2f, 0.2f, 0.27f};
    static final int FULL = 15;
    private static final float DRAG = 0.04f, WEIGHT = 0.01f;
    static final int CHOICE = 10 * RATE, PAUSE = 4 * RATE;
    /** Als Startitem wirken sie die ganze Runde, vom Fallschirm gefischt nur eine Weile. */
    static final int LOADED = 1, ARMOR = 2, COOLER = 3, ENGINE = 4, TWIN = 5, TOOL = 6, LASTS = 12 * RATE, LIES = 14 * RATE;
    /** So viele Lichter bringen einen Geist zurueck, und so viel haelt seine neue Basis aus. */
    static final int LIGHTS = 3, AGAIN = 2, LIGHT_EVERY = 7 * RATE;
    static final int[] GIFTS = {LOADED, ARMOR, COOLER, ENGINE, TWIN};
    static final int H = 34, SPACE = 44, BASE = 6, HEALTH = 8, REFILL = 12 * RATE, LATE = 150 * RATE, LIMIT = 240 * RATE, RELOAD = 15 * RATE, FIRST = 4 * RATE;
    static final float FLOOR = 31.5f, HOT = 100, COOL = 30, REACH = 3, TALL = 3.4f;
    private static final float SPEED = 0.42f, SHOT = 1.4f, FALL = 0.03f;
    private static final int MAX_BULLETS = 70, RANGE = 24, MAX_BLASTS = 20, MAX_DROPS = 14;

    static final class Plane extends Seat {
        float x, y, angle, heat, home; // home: Lage der eigenen Basis
        int rocket = FIRST; // Schritte, bis die Lenkrakete wieder bereit ist, nur mit dieser Faehigkeit
        int hp = HEALTH, base = BASE, bombs, cool, wait, down, safe, dry, downs;
        float v; // Tempo
        int gas = FULL;
        boolean stall; // Stroemung abgerissen: Das Flugzeug kippt nach unten, bis es wieder schnell genug ist
        int type = MIXED;
        int side = -1; // Team 0 oder 1, -1: jeder gegen jeden
        boolean swap; // moechte vor dem Start das Team wechseln und wartet auf einen Tauschpartner
        boolean picked; // hat vor dem Start gewaehlt
        boolean chip; // die Basis hat einen halben Treffer abbekommen
        int lights; // als Geist eingesammelt
        int extra, extraTime; // gefundenes Item und wie lange es noch wirkt
        boolean jam; // ueberhitzt, muss erst abkuehlen
        boolean has(int gift) { return this.gift == gift || gift2 == gift || extraTime > 0 && extra == gift; }
        /** So viele Bomben oder Raketen passen hinein. */
        int room() { return CARRY[type]; }
        /** Der Ueberlegene ist Trost fuer Pechvoegel; manche duerfen ihn immer nehmen. */
        boolean may(int type) { return type >= 0 && type < TYPES && (type != ACE || gloomy() || talent == World.TINKERER || talent == World.SEEKER); }
        int health() { return has(ARMOR) ? HEALTH * 3 / 2 : HEALTH; }
        /** Ohne Basis spukt man unbewaffnet weiter und sucht Lichter, um zurueckzukehren. */
        boolean spirit() { return base == 0 && !left; }
        boolean flying() { return down == 0 && !left; }
    }

    static final class Bullet {
        float x, y, angle;
        int owner, age;
    }

    static final class Bomb {
        float x, y, vx, vy;
        int owner;
    }

    /** Verfolgt ein Flugzeug; Kugeln schiessen sie ab. */
    static final class Rocket {
        float x, y, angle;
        int owner, target, life; // target -1: ohne Ziel
        /** Nur auf Flugzeuge; die Lenkraketen des Ueberlegenen sind schneller und treffen auch Basen. */
        boolean guided;
    }

    /** Was ein zerstoertes Flugzeug hinterlaesst; schwebt am Fallschirm zu Boden und bleibt dort eine Weile liegen. */
    static final class Drop {
        float x, y, vx;
        int kind, life;
        boolean landed() { return y >= FLOOR - 1.1f; }
    }

    /** Fuer Anzeige und Klang. */
    static final class Blast {
        static final int BOOM = 0, PLANE = 1, SPARK = 2, BASE = 3, HIT = 4;
        float x, y;
        int kind, age;
    }

    final Plane[] planes = new Plane[SLOTS];
    final List<Bullet> bullets = new ArrayList<>();
    final List<Bomb> bombs = new ArrayList<>();
    final List<Rocket> rockets = new ArrayList<>();
    final List<Drop> drops = new ArrayList<>();
    final List<float[]> lights = new ArrayList<>(); // x, y
    final List<Blast> blasts = new ArrayList<>();
    int number, clock, winner = -1, ending, w = 3 * SPACE;
    /** So viel haelt eine heile Basis aus; im Team mehr, weil mehr Bomben fallen. */
    int full = BASE;
    /** Je Wolke: Schritte, bis sie nachgewachsen ist. */
    short[] empty = new short[0];

    @Override int kind() { return FLIGHT; }
    @Override Seat[] seats() {
        Seat[] out = new Seat[SLOTS];
        for (int s = 0; s < SLOTS; s++) if (planes[s] != null && !planes[s].bot) out[s] = planes[s];
        return out;
    }
    @Override Seat join(int slot) { return planes[slot] = new Plane(); }
    @Override void vacate(int slot) { planes[slot] = null; }
    @Override boolean listens() { return phase != END; } // Flugzeugwahl vor dem Start
    @Override int champion() { return winner; }
    @Override int winners() {
        if (winner < 0 || planes[winner] == null) return 0;
        int all = 1 << winner;
        for (int s = 0; s < SLOTS; s++) if (mates(s, winner)) all |= 1 << s;
        return all;
    }

    /** Verschiedene Mitglieder desselben Teams? */
    boolean mates(int a, int b) { return a != b && planes[a] != null && planes[b] != null && planes[a].side >= 0 && planes[a].side == planes[b].side; }
    boolean foes(int a, int b) { return a != b && !mates(a, b); }

    /** Steht dieser Platz fuer seine Basis? Im Team nur der erste, damit gemeinsame Basen einmal zaehlen. */
    boolean leads(int slot) {
        for (int s = 0; s < SLOTS; s++) if ((s == slot || mates(s, slot)) && planes[s].base > 0) return s == slot;
        return true;
    }

    /** Traegt den Zustand der Basis bei allen im Team ein. */
    private void share(Plane p) {
        for (Plane q : planes) {
            if (q == null || q == p || q.left || q.side < 0 || q.side != p.side) continue;
            q.base = p.base;
            q.chip = p.chip;
        }
    }

    @Override Seat figure(int slot) { return planes[slot]; }
    @Override void drop(int slot) {
        Plane p = planes[slot];
        boolean had = p.base > 0;
        p.base = 0;
        for (int s = 0; s < SLOTS; s++) if (mates(s, slot) && planes[s].base > 0) return; // das Team verteidigt sie weiter
        if (had) blast(p.home, FLOOR - 1.5f, Blast.BASE);
    }

    private void size(int width) {
        w = width;
        empty = new short[w / 11];
    }

    @Override void newRound(Random random) {
        int king = crowned();
        round++;
        phase = COUNTDOWN;
        timer = CHOICE;
        clock = ending = 0;
        winner = -1;
        number = random.nextInt(30000);
        bullets.clear();
        bombs.clear();
        rockets.clear();
        drops.clear();
        lights.clear();
        blasts.clear();
        int humans = 0, bots = 0;
        for (Plane p : planes) if (p != null && !p.bot) humans++;
        int each = teams() ? sides(humans, random) : 0, want = teams() ? 2 * each - humans : bots(humans, 2);
        full = teams() ? 3 + 3 * each : BASE;
        for (int s = 0; s < SLOTS; s++) if (planes[s] != null && planes[s].bot && ++bots > want) planes[s] = null;
        for (int s = 0; s < SLOTS && bots < want; s++)
            if (planes[s] == null) {
                (planes[s] = new Plane()).bot = true;
                bots++;
            }
        List<Integer> order = new ArrayList<>();
        for (int s = 0; s < SLOTS; s++) if (planes[s] != null) order.add(random.nextInt(order.size() + 1), s);
        if (teams()) {
            int[] free = {each, each};
            for (Plane p : planes) if (p != null && !p.bot) free[p.side]--;
            for (Plane p : planes) if (p != null && p.bot) p.side = free[0]-- > 0 ? 0 : 1;
        }
        size((teams() ? Math.max(3, 2 + each) : Math.max(3, order.size())) * SPACE);
        for (int i = 0; i < order.size(); i++) {
            int s = order.get(i);
            Plane p = new Plane();
            p.inherit(planes[s]);
            p.crown = (king >> s & 1) != 0;
            p.side = teams() ? planes[s].side : -1;
            p.base = full;
            p.home = p.side < 0 ? (i + 0.5f) * w / order.size() : (p.side + 0.5f) * w / 2; // gleich weit voneinander entfernt
            p.type = p.may(planes[s].type) ? planes[s].type : MIXED;
            if (p.bot) {
                p.type = random.nextInt(p.gloomy() ? TYPES : ACE);
                p.picked = true;
            }
            planes[s] = p;
        }
        for (Plane p : planes) if (p != null) launch(p);
    }

    /** Verteilt die Mitspieler; wer schon ein Team hat, behaelt es. Liefert die Groesse beider Teams, der Computer gleicht aus. */
    private int sides(int humans, Random random) {
        int[] many = new int[2];
        for (Plane p : planes) if (p != null && !p.bot && p.side >= 0) many[p.side]++;
        for (Plane p : planes) {
            if (p == null || p.bot || p.side >= 0) continue;
            p.side = many[0] == many[1] ? random.nextInt(2) : many[0] < many[1] ? 0 : 1;
            many[p.side]++;
        }
        return Math.max((humans + bots(humans, 3) + 1) / 2, Math.max(many[0], many[1]));
    }

    /** Teamwechsel vor dem Start: sofort mit einem Computer, sonst sobald auch drueben jemand wechseln will. */
    private void cross(int slot) {
        Plane p = planes[slot];
        p.swap = !p.swap;
        if (!p.swap) return;
        for (int pass = 0; pass < 2; pass++)
            for (Plane q : planes) {
                if (q == null || q.side == p.side || !(pass == 0 ? q.swap : q.bot)) continue;
                float home = p.home;
                p.home = q.home;
                q.home = home;
                q.side = p.side;
                p.side = 1 - p.side;
                p.swap = q.swap = false;
                for (Plane o : planes) if (o != null) launch(o);
                return;
            }
    }

    private void launch(Plane p) {
        int before = 0, all = 0; // im Team nebeneinander
        for (Plane q : planes) {
            if (q == null || q.side < 0 || q.side != p.side) continue;
            if (q == p) before = all;
            all++;
        }
        p.x = all < 2 ? p.home : wrap(p.home + (before - (all - 1) / 2f) * 4);
        p.y = FLOOR - 9;
        p.angle = -0.35f;
        p.hp = p.health();
        p.heat = p.cool = p.wait = p.down = p.extraTime = 0;
        p.jam = p.stall = false;
        p.gas = FULL;
        p.v = top(p);
        p.bombs = Math.min(p.room(), START[p.type] + (p.has(LOADED) ? 1 : 0));
        p.safe = 2 * RATE;
    }

    int standing() {
        int n = 0;
        for (int s = 0; s < SLOTS; s++) if (planes[s] != null && planes[s].base > 0 && leads(s)) n++;
        return n;
    }

    // ---- Himmel ohne Rand ----

    float wrap(float x) {
        x %= w;
        return x < 0 ? x + w : x;
    }

    /** Kuerzester Weg von a nach b, links negativ. */
    float delta(float a, float b) {
        float d = wrap(b - a);
        return d > w / 2f ? d - w : d;
    }

    // ---- Wolken: Lage und Groesse folgen aus Nummer und Zeit, uebertragen wird nur, welche leer sind ----

    private int hash(int i, int salt) { return ((number + 1) * 7919 + i * 104729 + salt * 1299709 >>> 3) % 1000; }
    float cloudX(int i) { return wrap((i + 0.15f + hash(i, 1) * 0.0007f) * w / empty.length + clock * 0.012f); }
    float cloudY(int i) { return 4.5f + hash(i, 2) * 0.0135f; }
    float cloudR(int i) { return 3 + hash(i, 3) * 0.0014f; }
    boolean inCloud(int i, float x, float y) {
        float r = cloudR(i), dx = delta(cloudX(i), x) / r, dy = (y - cloudY(i)) / (r * 0.62f);
        return dx * dx + dy * dy < 1;
    }

    // ---- Fliegen ----

    static float turn(float a) {
        while (a > Math.PI) a -= (float) (2 * Math.PI);
        while (a < -Math.PI) a += (float) (2 * Math.PI);
        return a;
    }

    /** Eingabe fuer diese Richtung mit vollem Schub. */
    static int steer(double angle) { return steer(angle, FULL); }

    static int steer(double angle, int gas) { return STEER | Math.max(0, Math.min(FULL, gas)) << 16 | Math.floorMod((int) Math.round(angle * 128 / Math.PI), 256) << 8; }

    /** Darunter reisst die Stroemung ab. */
    static float slow(Plane p) { return STALLS[p.type]; }

    /** Tempo, das der Motor im Geradeausflug schafft. */
    static float top(Plane p) {
        return SPEED * SPEEDS[p.type] * (p.has(ENGINE) ? 1.18f : 1) * (p.talent == World.RUNNER ? 1.22f : 1);
    }

    /** Ein Schritt in die gezeigte Richtung; ohne Zeigen geradeaus. Liefert, ob das Flugzeug am Boden zerschellt. */
    private boolean fly(Plane p, int input) {
        if (!p.flying()) return false;
        float sink = 0;
        if (p.base == 0) p.v = SPEED; // Geister schweben
        else {
            // Losgelassen fliegt es weiter, aber nie so langsam, dass es von allein abkippt
            p.gas = (input & STEER) != 0 ? input >> 16 & FULL : Math.max(p.gas, FULL * 2 / 3);
            float want = top(p) * (0.35f + 0.65f * p.gas / FULL);
            p.v += (want - p.v) * DRAG + (float) StrictMath.sin(p.angle) * WEIGHT; // bergauf bremst, bergab treibt an
            p.v = Math.max(0.05f, Math.min(1.7f * top(p), p.v));
            if (p.safe > 0) p.v = Math.max(p.v, STALLS[p.type] * 1.3f);
            else if (p.v < STALLS[p.type]) p.stall = true;
            if (p.stall) {
                sink = 0.1f;
                p.angle = turn(p.angle + Math.max(-0.1f, Math.min(0.1f, turn((float) Math.PI / 2 - p.angle))));
                if (p.v > STALLS[p.type] * 1.4f && StrictMath.sin(p.angle) > 0.8) p.stall = false; // Nase unten und wieder schnell
            }
        }
        if ((input & STEER) != 0 && !p.stall) p.angle = turn(p.angle + Math.max(-TURNS[p.type], Math.min(TURNS[p.type], turn((float) ((input >> 8 & 0xFF) * Math.PI / 128) - p.angle))));
        float v = p.v, sin = (float) StrictMath.sin(p.angle), cos = (float) StrictMath.cos(p.angle);
        p.x = wrap(p.x + cos * v);
        p.y = Math.max(1.8f, p.y + sin * v + sink);
        if (p.y < FLOOR - 0.9f) return false;
        p.y = FLOOR - 0.9f;
        p.angle = cos >= 0 ? -0.2f : (float) -Math.PI + 0.2f; // flach aufgesetzt: federt wieder hoch
        p.stall = false;
        p.v = Math.max(p.v, STALLS[p.type] * 1.4f);
        return sin > 0.5f && p.safe == 0 && p.base > 0;
    }

    @Override void predict(int slot, int input) { fly(planes[slot], input); }

    @Override void apply(int slot, int input) {
        Plane p = planes[slot];
        if (phase == END || p.left) return;
        int wish = (input >> CHOOSE & 7) - 1;
        if ((phase == COUNTDOWN || p.down > 0) && p.may(wish)) {
            p.type = wish;
            p.picked = true;
            if (phase == COUNTDOWN) launch(p); // steht schon so da
        }
        if (phase == COUNTDOWN && (input & SWITCH) != 0 && p.side >= 0) cross(slot);
        if (phase != PLAY) return;
        if (fly(p, input)) {
            shootDown(p, -1);
            return;
        }
        if (p.rocket > 0) p.rocket--;
        if ((input & ROCKET) != 0 && p.talent == World.SEEKER && p.rocket == 0 && p.flying() && p.base > 0) chase(p, slot);
        if (p.wait > 0) p.wait--;
        if (p.cool > 0) p.cool--;
        boolean firing = (input & FIRE) != 0 && !p.jam && p.flying() && p.base > 0;
        if (firing) {
            if (p.cool == 0) shoot(p, slot);
        } else {
            p.heat = Math.max(0, p.heat - (p.has(COOLER) ? 2 : 1.3f));
            if (p.heat <= COOL) p.jam = false;
        }
        if ((input & BOMB) != 0 && p.bombs > 0 && p.wait == 0 && p.flying() && p.base > 0) {
            if (p.type == ACE) rockets.add(rocket(p, slot, ahead(slot), false));
            else bombs.add(release(p, slot));
            p.bombs--;
            p.wait = p.type == ACE ? 4 : 20; // Raketen in schneller Folge
        }
    }

    /** Das naechste Flugzeug, lieber eines vor der Nase. */
    int prey(int slot) {
        Plane p = planes[slot];
        int best = -1;
        double least = 70;
        for (int s = 0; s < SLOTS; s++) {
            Plane q = planes[s];
            if (q == null || !foes(s, slot) || !q.flying() || q.base == 0 || q.safe > 0) continue;
            float dx = delta(p.x, q.x), dy = q.y - p.y;
            double cost = StrictMath.sqrt(dx * dx + dy * dy) * (dx * StrictMath.cos(p.angle) + dy * StrictMath.sin(p.angle) < 0 ? 1.8 : 1);
            if (cost >= least) continue;
            least = cost;
            best = s;
        }
        return best;
    }

    private void chase(Plane p, int slot) {
        int target = prey(slot);
        if (target < 0) return; // ohne Ziel bleibt sie an Bord
        rockets.add(rocket(p, slot, target, true));
        p.rocket = RELOAD;
    }

    private static Rocket rocket(Plane p, int slot, int target, boolean guided) {
        Rocket r = new Rocket();
        r.x = p.x;
        r.y = p.y + 0.6f;
        r.angle = p.angle;
        r.owner = slot;
        r.target = target;
        r.guided = guided;
        r.life = guided ? 5 * RATE : 3 * RATE;
        return r;
    }

    /** Ziel des Ueberlegenen in Flugrichtung: ein Flugzeug, sonst eine Basis (ab SLOTS), sonst -1. Auf wen schon eine fliegt, kommt spaeter dran. */
    int ahead(int slot) {
        Plane p = planes[slot];
        int best = -1;
        float least = 1e9f;
        for (int s = 0; s < SLOTS; s++) {
            Plane q = planes[s];
            if (q == null || !foes(s, slot) || !q.flying() || q.base == 0 || q.safe > 0) continue;
            float dx = delta(p.x, q.x), dy = q.y - p.y, d = (float) StrictMath.sqrt(dx * dx + dy * dy);
            if (d > 65 || Math.abs(turn((float) StrictMath.atan2(dy, dx) - p.angle)) > 0.7f) continue;
            for (Rocket r : rockets) if (r.owner == slot && r.target == s) d += 100;
            if (d >= least) continue;
            least = d;
            best = s;
        }
        if (best >= 0) return best;
        for (int s = 0; s < SLOTS; s++) {
            if (planes[s] == null || !foes(s, slot) || planes[s].base == 0) continue;
            float dx = delta(p.x, planes[s].home), dy = FLOOR - 1.5f - p.y, d = (float) StrictMath.sqrt(dx * dx + dy * dy);
            if (d > 50 || d >= least || Math.abs(turn((float) StrictMath.atan2(dy, dx) - p.angle)) > 0.6f) continue;
            least = d;
            best = SLOTS + s;
        }
        return best;
    }

    /** Liefert, ob sie am Ende ist. */
    private boolean steer(Rocket r) {
        boolean ground = r.target >= SLOTS;
        Plane q = r.target < 0 ? null : planes[r.target % SLOTS];
        float bend = r.guided ? 0.045f : 0.075f, v = r.guided ? 0.8f : 1.15f;
        boolean valid = q != null && q.base > 0 && (ground || q.flying());
        if (valid && ground) r.angle = turn(r.angle + Math.max(-bend, Math.min(bend, turn((float) StrictMath.atan2(FLOOR - 1.5f - r.y, delta(r.x, q.home)) - r.angle))));
        else if (valid) r.angle = turn(r.angle + Math.max(-bend, Math.min(bend, turn((float) StrictMath.atan2(q.y - r.y, delta(r.x, q.x)) - r.angle))));
        r.x = wrap(r.x + (float) StrictMath.cos(r.angle) * v);
        r.y += (float) StrictMath.sin(r.angle) * v;
        if (!r.guided) for (int s = 0; s < SLOTS; s++) {
            Plane o = planes[s];
            if (o == null || !foes(s, r.owner)) continue;
            float dx = delta(r.x, o.x), dy = o.y - r.y;
            if (o.flying() && o.base > 0 && o.safe == 0 && dx * dx + dy * dy < 1.4f * 1.4f) {
                shootDown(o, r.owner);
                return true;
            }
            if (!onBase(s, r.x, r.y)) continue;
            blast(r.x, r.y, Blast.BOOM);
            wreck(o, true);
            return true;
        }
        if (valid && r.guided) {
            float dx = delta(r.x, q.x), dy = q.y - r.y;
            if (dx * dx + dy * dy < 1.3f * 1.3f) {
                if (q.safe == 0) shootDown(q, r.owner);
                else blast(r.x, r.y, Blast.PLANE);
                return true;
            }
        }
        if (--r.life > 0 && r.y < FLOOR && r.y > -20) return false;
        blast(r.x, Math.min(r.y, FLOOR), Blast.PLANE);
        return true;
    }

    private void shoot(Plane p, int slot) {
        p.cool = 3;
        p.heat += p.has(COOLER) ? 2.7f : 4.2f;
        if (p.heat >= HOT) {
            p.heat = HOT;
            p.jam = true;
        }
        float sin = (float) StrictMath.sin(p.angle), cos = (float) StrictMath.cos(p.angle);
        for (int side = p.has(TWIN) ? -1 : 0; side <= (p.has(TWIN) ? 1 : 0); side += 2) {
            if (bullets.size() >= MAX_BULLETS) return;
            Bullet b = new Bullet();
            b.owner = slot;
            b.angle = p.angle + ((tick * 7 + slot * 3) % 5 - 2) * 0.012f; // streut ein wenig
            b.x = wrap(p.x + cos * 2.1f - sin * side * 0.5f);
            b.y = p.y + sin * 2.1f + cos * side * 0.5f;
            bullets.add(b);
        }
    }

    /** Die Bombe, wie sie sich jetzt loesen wuerde. */
    static Bomb release(Plane p, int slot) {
        Bomb b = new Bomb();
        b.owner = slot;
        b.x = p.x;
        b.y = p.y + 0.8f;
        b.vx = (float) StrictMath.cos(p.angle) * p.v;
        b.vy = (float) StrictMath.sin(p.angle) * p.v;
        return b;
    }

    /** Ein Schritt im Fall; liefert, ob sie aufschlaegt. */
    boolean fall(Bomb b) {
        b.vy += FALL;
        b.x = wrap(b.x + b.vx);
        b.y += b.vy;
        if (b.y >= FLOOR) return true;
        for (int s = 0; s < SLOTS; s++) if (foes(s, b.owner) && onBase(s, b.x, b.y)) return true;
        return false;
    }

    private boolean onBase(int s, float x, float y) {
        Plane p = planes[s];
        return p != null && p.base > 0 && y > FLOOR - TALL && Math.abs(delta(p.home, x)) < REACH;
    }

    // ---- Treffer ----

    private void blast(float x, float y, int kind) {
        if (blasts.size() >= MAX_BLASTS) {
            if (kind == Blast.SPARK || kind == Blast.HIT) return;
            blasts.remove(0);
        }
        Blast b = new Blast();
        b.x = x;
        b.y = y;
        b.kind = kind;
        blasts.add(b);
    }

    private void hurt(Plane p, int damage, int by) {
        if (!p.flying() || p.safe > 0 || p.base == 0) return;
        p.hp -= damage;
        if (p.hp <= 0) shootDown(p, by);
    }

    private void shootDown(Plane p, int by) {
        blast(p.x, p.y, Blast.PLANE);
        for (int i = 0; i < Math.min(3, p.bombs); i++) leave(p, LOADED, i + 1);
        leave(p, 1 + ((tick * 0x9E3779B9 ^ Float.floatToIntBits(p.x) * 0x85EBCA6B) >>> 12) % TOOL, 0);
        Plane q = by < 0 ? null : planes[by];
        if (q != null && q != p && q.base > 0) { // der Schuetze und seine Basis werden geflickt
            if (q.base == full) q.chip = false;
            q.base = Math.min(full, q.base + 1);
            share(q);
            q.hp = q.health();
            q.downs++;
        }
        p.hp = p.bombs = 0;
        p.down = PAUSE;
        if (p.bot) p.type = (tick + clock * 5 >>> 2) % (p.gloomy() ? TYPES : ACE);
    }

    /** Schaden an einer Basis; zwei halbe Treffer zaehlen wie eine Bombe. */
    private void wreck(Plane p, boolean half) {
        if (half) {
            p.chip = !p.chip;
            if (p.chip) {
                share(p);
                return;
            }
        }
        p.base--;
        if (p.base == 0) p.chip = false;
        share(p);
        if (p.base > 0) return;
        blast(p.home, FLOOR - 1.5f, Blast.BASE);
        for (Plane q : planes) if (q == p || q != null && !q.left && q.side >= 0 && q.side == p.side) haunts(q);
    }

    private static void haunts(Plane p) {
        p.bombs = p.lights = p.extraTime = 0;
        p.down = 0; // ab jetzt Geist, auch wenn das Flugzeug gerade kaputt war
        p.hp = p.health();
        p.jam = false;
        p.heat = 0;
    }

    private void leave(Plane p, int kind, int n) {
        if (drops.size() >= MAX_DROPS) drops.remove(0);
        Drop d = new Drop();
        d.x = p.x;
        d.y = Math.min(p.y, FLOOR - 2);
        d.vx = (n % 2 == 0 ? 1 : -1) * (n + 1) / 2 * 0.1f + (float) StrictMath.cos(p.angle) * 0.05f; // auseinander
        d.kind = kind;
        d.life = LIES;
        drops.add(d);
    }

    /** Kann dieses Flugzeug das gerade brauchen? */
    boolean wants(Plane p, int kind) {
        return p.flying() && p.base > 0 && (kind == LOADED ? p.bombs < p.room() : kind != TOOL || p.hp < p.health());
    }

    /** Raketen gibt es immer paarweise. */
    private static int find(Plane p) { return p.type == ACE ? 2 : 1; }

    /** Liefert, ob es weg ist: eingesammelt oder zu lange gelegen. */
    private boolean drift(Drop d) {
        if (!d.landed()) {
            d.y = Math.min(FLOOR - 1.1f, d.y + 0.08f);
            d.x = wrap(d.x + d.vx);
            d.vx *= 0.985f;
        }
        for (Plane p : planes) {
            if (p == null || !wants(p, d.kind)) continue;
            float dx = delta(d.x, p.x), dy = p.y - d.y;
            if (dx * dx + dy * dy > 2.4f * 2.4f) continue;
            if (d.kind == LOADED) p.bombs = Math.min(p.room(), p.bombs + find(p));
            else if (d.kind == TOOL) p.hp = p.health();
            else {
                p.extra = d.kind;
                p.extraTime = LASTS;
                if (d.kind == ARMOR) p.hp = p.health();
                p.hp = Math.min(p.hp, p.health()); // eine abgeloeste Panzerung haelt nichts mehr
            }
            return true;
        }
        return --d.life <= 0;
    }

    private void explode(Bomb b) {
        blast(b.x, Math.min(b.y, FLOOR), Blast.BOOM);
        for (int s = 0; s < SLOTS; s++) {
            Plane p = planes[s];
            if (p == null || !foes(s, b.owner)) continue;
            if (p.base > 0 && leads(s) && b.y > FLOOR - TALL - 1 && Math.abs(delta(p.home, b.x)) < REACH + 1.2f) wreck(p, false);
            float dx = delta(p.x, b.x), dy = p.y - b.y;
            if (dx * dx + dy * dy < 3.5f * 3.5f) hurt(p, 5, b.owner);
        }
    }

    /** Kommt die Kugel auf ihrem letzten Stueck diesem Punkt nahe? */
    private boolean near(Bullet b, float x, float y, float r) {
        float dx = delta(b.x, x), dy = y - b.y, cos = (float) StrictMath.cos(b.angle), sin = (float) StrictMath.sin(b.angle);
        float along = Math.max(-SHOT, Math.min(0, dx * cos + dy * sin)), ox = dx - along * cos, oy = dy - along * sin;
        return ox * ox + oy * oy < r * r;
    }

    private boolean strikes(Bullet b) {
        for (int s = 0; s < SLOTS; s++) {
            Plane p = planes[s];
            if (p == null || !foes(s, b.owner)) continue;
            if (p.flying() && p.base > 0 && p.safe == 0 && near(b, p.x, p.y, 1.35f)) {
                blast(b.x, b.y, Blast.HIT);
                hurt(p, 1, b.owner);
                return true;
            }
            if (onBase(s, b.x, b.y)) { // Kugeln prallen an Basen ab
                blast(b.x, b.y, Blast.SPARK);
                return true;
            }
        }
        for (int i = bombs.size() - 1; i >= 0; i--) {
            Bomb m = bombs.get(i);
            if (!foes(m.owner, b.owner) || !near(b, m.x, m.y, 0.9f)) continue;
            bombs.remove(i);
            explode(m);
            return true;
        }
        for (int i = rockets.size() - 1; i >= 0; i--) {
            Rocket r = rockets.get(i);
            if (!foes(r.owner, b.owner) || !near(b, r.x, r.y, 0.9f)) continue;
            rockets.remove(i);
            blast(r.x, r.y, Blast.PLANE);
            return true;
        }
        return b.y >= FLOOR;
    }

    @Override void advance(Random random) {
        tick++;
        if (timer > 0) timer--;
        if (phase == COUNTDOWN) {
            boolean all = true;
            for (Plane p : planes) all &= p == null || p.left || p.picked;
            if (all) timer = Math.min(timer, 3 * RATE);
            if (timer == 0) phase = PLAY;
            return;
        }
        if (phase == PLAY) for (int s = 0; s < SLOTS; s++) if (planes[s] != null && planes[s].bot) apply(s, Pilot.think(this, s, random));
        for (int i = bullets.size() - 1; i >= 0; i--) {
            Bullet b = bullets.get(i);
            b.x = wrap(b.x + (float) StrictMath.cos(b.angle) * SHOT);
            b.y += (float) StrictMath.sin(b.angle) * SHOT;
            if (++b.age > RANGE || strikes(b)) bullets.remove(b);
        }
        for (int i = bombs.size() - 1; i >= 0; i--) {
            Bomb b = bombs.get(i);
            if (!fall(b)) continue;
            bombs.remove(i);
            explode(b);
        }
        rockets.removeIf(this::steer);
        for (int i = blasts.size() - 1; i >= 0; i--) if (++blasts.get(i).age > 15) blasts.remove(i); // neue haben danach alle Alter 1
        if (phase != PLAY) return;
        clock++;
        for (Plane p : planes) {
            if (p == null) continue;
            if (p.safe > 0) p.safe--;
            if (p.extraTime > 0 && --p.extraTime == 0) p.hp = Math.min(p.hp, p.health());
            if (p.down > 0 && --p.down == 0) launch(p);
        }
        drops.removeIf(this::drift);
        haunt(random);
        search(random);
        if (standing() > 1 && clock < LIMIT) {
            ending = 0;
            return;
        }
        if (++ending <= RATE && clock < LIMIT) return; // fallen die letzten beiden fast zugleich, ist es unentschieden
        phase = END;
        timer = 7 * RATE;
        int best = 0;
        for (int s = 0; s < SLOTS; s++) { // nach Ablauf der Zeit zaehlt die heilste Basis, dann die Abschuesse
            if (planes[s] == null || planes[s].base == 0 || !leads(s)) continue;
            int downs = planes[s].downs;
            for (int m = 0; m < SLOTS; m++) if (mates(m, s)) downs += planes[m].downs;
            int score = planes[s].base * 200 - (planes[s].chip ? 100 : 0) + Math.min(99, downs);
            if (score == best) winner = -1;
            if (score <= best) continue;
            best = score;
            winner = s;
        }
        for (int s = 0; s < SLOTS; s++) if ((winners() >> s & 1) != 0) planes[s].wins++;
        settle(random);
    }

    /** Solange jemand spukt, leuchten Lichter auf. Geister sammeln sie, Lebende loeschen sie; gegen Ende kommen keine mehr. */
    private void haunt(Random random) {
        boolean anyone = false;
        for (Plane p : planes) anyone |= p != null && p.spirit() && p.side < 0; // im Team ist ohne Basis Schluss
        if (!anyone) {
            lights.clear();
            return;
        }
        if (clock % LIGHT_EVERY == 0 && lights.size() < 4 && clock < LATE) lights.add(new float[] {random.nextFloat() * (w - 1), 5 + random.nextFloat() * 19});
        for (int i = lights.size() - 1; i >= 0; i--) {
            float[] l = lights.get(i);
            for (Plane p : planes) {
                if (p == null || !p.flying()) continue;
                float dx = delta(l[0], p.x), dy = p.y - l[1];
                if (dx * dx + dy * dy > 2.2f * 2.2f) continue;
                lights.remove(i);
                if (p.base == 0 && ++p.lights >= LIGHTS) {
                    p.base = AGAIN;
                    p.lights = 0;
                    p.chip = false;
                    p.down = PAUSE; // Flugzeug aussuchen
                }
                break;
            }
        }
    }

    /** Wer durch eine volle Wolke fliegt, findet vielleicht etwas; danach ist sie eine Weile leer. */
    private void search(Random random) {
        for (int i = 0; i < empty.length; i++) {
            if (empty[i] > 0) {
                empty[i]--;
                continue;
            }
            for (Plane p : planes) {
                if (p == null || !p.flying() || p.base == 0 || p.bombs >= p.room() && p.hp >= p.health() || !inCloud(i, p.x, p.y)) continue;
                empty[i] = REFILL;
                int r = random.nextInt(100);
                if (p.bombs < p.room() && (r < 38 || p.dry >= 2 || clock > LATE)) { // spaetestens die dritte Wolke hat eine
                    p.bombs = Math.min(p.room(), p.bombs + find(p));
                    p.dry = 0;
                } else {
                    p.dry++;
                    if (r >= 80) p.hp = p.health(); // Werkzeug
                }
                break;
            }
        }
    }

    // ---- Uebertragung ----

    private static short fine(float v) { return (short) Math.round(v * 100); }

    @Override protected void write(ByteBuffer b) {
        b.putShort((short) number).put((byte) (w / SPACE)).putShort((short) clock).put((byte) winner).put((byte) ending).put((byte) full);
        for (Plane p : planes) {
            b.put((byte) (p == null ? 0 : 1 | (p.jam ? 2 : 0) | (p.left ? 4 : 0) | (p.bot ? 8 : 0) | (p.crown ? 16 : 0) | (p.picked ? 32 : 0) | (p.chip ? 64 : 0) | (p.swap ? 128 : 0)));
            if (p == null) continue;
            b.putInt(p.id).putInt(p.ack).putShort((short) p.wins).put((byte) p.talent).put((byte) p.losses).put((byte) p.gift).put((byte) p.gift2)
                    .putFloat(p.x).putFloat(p.y).putFloat(p.angle).put((byte) p.heat).putShort(fine(p.home))
                    .put((byte) p.hp).put((byte) p.base).put((byte) p.bombs).put((byte) p.cool).put((byte) p.wait).put((byte) p.down).put((byte) p.safe)
                    .put((byte) Math.min(9, p.dry)).put((byte) Math.min(99, p.downs)).putShort((short) p.rocket).putFloat(p.v).put((byte) (p.gas | (p.stall ? 16 : 0) | p.side + 1 << 5)).put((byte) (p.lights | p.type << 4)).put((byte) p.extra).putShort((short) p.extraTime);
        }
        b.put((byte) bullets.size());
        for (Bullet p : bullets) b.putShort(fine(p.x)).putShort(fine(p.y)).put((byte) Math.round(p.angle * 128 / Math.PI)).put((byte) (p.owner | p.age << 3));
        b.put((byte) bombs.size());
        for (Bomb p : bombs) b.putShort(fine(p.x)).putShort(fine(p.y)).putShort((short) (p.vx * 10000)).putShort((short) (p.vy * 10000)).put((byte) p.owner);
        b.put((byte) rockets.size());
        for (Rocket p : rockets) b.putFloat(p.x).putFloat(p.y).putFloat(p.angle).put((byte) p.owner).put((byte) p.target).put((byte) (p.life / 2 | (p.guided ? 128 : 0)));
        b.put((byte) drops.size());
        for (Drop p : drops) b.putShort(fine(p.x)).putShort(fine(p.y)).putShort((short) (p.vx * 10000)).put((byte) p.kind).putShort((short) p.life);
        b.put((byte) lights.size());
        for (float[] l : lights) b.putShort(fine(l[0])).putShort(fine(l[1]));
        b.put((byte) blasts.size());
        for (Blast p : blasts) b.putShort(fine(p.x)).putShort(fine(p.y)).put((byte) (p.kind | p.age << 3));
        for (short e : empty) b.putShort(e);
    }

    private boolean sane(float x, float y) { return x >= 0 && x <= w && y > -50 && y < H + 5; }

    @Override protected boolean read(ByteBuffer b) {
        number = b.getShort();
        int parts = b.get();
        if (number < 0 || parts < 3 || parts > SLOTS) return false;
        size(parts * SPACE);
        clock = b.getShort();
        winner = b.get();
        ending = b.get();
        full = b.get();
        if (winner >= SLOTS || full < BASE || full > 2 * BASE) return false;
        for (int s = 0; s < SLOTS; s++) {
            int flags = b.get();
            if ((flags & 1) == 0) continue;
            Plane p = planes[s] = new Plane();
            p.jam = (flags & 2) != 0;
            p.left = (flags & 4) != 0;
            p.bot = (flags & 8) != 0;
            p.crown = (flags & 16) != 0;
            p.picked = (flags & 32) != 0;
            p.chip = (flags & 64) != 0;
            p.swap = (flags & 128) != 0;
            p.id = b.getInt();
            p.ack = b.getInt();
            p.wins = b.getShort();
            p.talent = b.get();
            p.losses = b.get();
            p.gift = b.get();
            p.gift2 = b.get();
            p.x = b.getFloat();
            p.y = b.getFloat();
            p.angle = b.getFloat();
            p.heat = b.get();
            p.home = b.getShort() / 100f;
            p.hp = b.get();
            p.base = b.get();
            p.bombs = b.get();
            p.cool = b.get();
            p.wait = b.get();
            p.down = b.get();
            p.safe = b.get();
            p.dry = b.get();
            p.downs = b.get();
            p.rocket = b.getShort();
            p.v = b.getFloat();
            int thrust = b.get();
            p.gas = thrust & 15;
            p.stall = (thrust & 16) != 0;
            p.side = (thrust >> 5 & 3) - 1;
            if (p.side > 1) return false;
            int more = b.get();
            p.lights = more & 15;
            p.type = more >> 4 & 3;
            p.extra = b.get();
            p.extraTime = b.getShort();
            if (!sane(p.x, p.y) || !sane(p.home, 0) || !(Math.abs(p.angle) < 4) || !(p.v >= 0 && p.v < 3) || p.base < 0 || p.bombs < 0 || p.bombs > p.room()) return false;
        }
        for (int n = b.get(); n > 0; n--) {
            Bullet p = new Bullet();
            p.x = b.getShort() / 100f;
            p.y = b.getShort() / 100f;
            p.angle = (float) (b.get() * Math.PI / 128);
            int more = b.get() & 0xFF;
            p.owner = more & 7;
            p.age = more >> 3;
            if (!sane(p.x, p.y) || p.owner >= SLOTS) return false;
            bullets.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Bomb p = new Bomb();
            p.x = b.getShort() / 100f;
            p.y = b.getShort() / 100f;
            p.vx = b.getShort() / 10000f;
            p.vy = b.getShort() / 10000f;
            p.owner = b.get();
            if (!sane(p.x, p.y) || p.owner < 0 || p.owner >= SLOTS) return false;
            bombs.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Rocket p = new Rocket();
            p.x = b.getFloat();
            p.y = b.getFloat();
            p.angle = b.getFloat();
            p.owner = b.get();
            p.target = b.get();
            int more = b.get();
            p.life = (more & 127) * 2;
            p.guided = (more & 128) != 0;
            if (!sane(p.x, p.y) || !(Math.abs(p.angle) < 4) || p.owner < 0 || p.owner >= SLOTS || p.target < -1 || p.target >= 2 * SLOTS) return false;
            rockets.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Drop p = new Drop();
            p.x = b.getShort() / 100f;
            p.y = b.getShort() / 100f;
            p.vx = b.getShort() / 10000f;
            p.kind = b.get();
            p.life = b.getShort();
            if (!sane(p.x, p.y) || p.kind < LOADED || p.kind > TOOL) return false;
            drops.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            float[] l = {b.getShort() / 100f, b.getShort() / 100f};
            if (!sane(l[0], l[1])) return false;
            lights.add(l);
        }
        for (int n = b.get(); n > 0; n--) {
            Blast p = new Blast();
            p.x = b.getShort() / 100f;
            p.y = b.getShort() / 100f;
            int more = b.get() & 0xFF;
            p.kind = more & 7;
            p.age = more >> 3;
            blasts.add(p);
        }
        for (int i = 0; i < empty.length; i++) empty[i] = b.getShort();
        return true;
    }
}
