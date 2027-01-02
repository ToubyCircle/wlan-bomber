package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Seeschlacht von der Seite. Zwei Teams mit je einer Basis, weit auseinander. Das Schlachtschiff ist stark gegen Basis und Zerstoerer,
 * das U-Boot versteckt sich in der Tiefe und schiesst Torpedos, der Zerstoerer jagt es mit Wasserbomben. Wessen Basis faellt, der verliert.
 */
final class Sea extends Game {
    /** Eingabe: Tasten, ab CHOOSE das gewaehlte Schiff + 1, dann je ein Byte mit Vorzeichen: Fahrt, Tiefe (unten positiv) und Schussweite (0: von selbst zielen). */
    static final int FIRE = 1, TORPEDO = 2, CHARGE = 4, USE = 8, CHOOSE = 4, THRUST = 8, DIVE = 16, AIM = 24;
    /** Eingabe in 3D: dieselben Tasten, dann je vier Bit mit Vorzeichen Fahrt, Ruder und Tiefe, fuenf Bit Schussweite und neun Bit Richtung; bei Weite 0 steht dort das Ziel + 1. */
    private static final int THRUST3 = 6, RUDDER3 = 10, DIVE3 = 14, REACH3 = 18, BEARING3 = 23;
    static final int BATTLESHIP = 0, DESTROYER = 1, SUB = 2, TYPES = 3, CARRIER = 3; // TYPES: was es in jedem Modus gibt
    static final int[] HULL = {210, 50, 32, 170};
    static final float[] LENGTH = {22, 8.5f, 7, 25}, BEAM = {5.8f, 2.4f, 2, 7}, TURN = {0.0042f, 0.009f, 0.0078f, 0.0034f}, DRAUGHT = {4.4f, 1.8f, 1.4f, 4.4f}, RANGE = {95, 58, 45, 1};
    private static final float[] SPEED = {0.14f, 0.23f, 0.17f, 0.115f}, AGILE = {0.009f, 0.02f, 0.015f, 0.006f};
    /** Nachladen: Geschuetz, Torpedo, Wasserbomben; 0 hat es nicht. */
    static final int[][] RELOAD = {{300, 95, 120, 0}, {0, 400, 270, 0}, {0, 360, 0, 0}};
    static final int RADAR = 1, PLANE = 2, SMOKE = 3, REPAIR = 4, MINES = 5, ARMOR = 6, TURBO = 7, FAN = 8, ITEMS = 8, SONAR = 9; // Sonar ist kein Item, jedes Schiff hat eines
    static final int[] GIFTS = {RADAR, PLANE, SMOKE, REPAIR, MINES, ARMOR, TURBO, FAN};
    /** So lange wirken Radar, Panzerung und Turbo. */
    static final int SCAN = 50 * RATE, PLATED = 25 * RATE, BOOSTED = 20 * RATE;
    /** Sonar: so lange laedt es, so weit reicht ein Ping, so lange bleibt sein Echo auf der Karte stehen. */
    static final int CHARGING = 45 * RATE, ECHO = 6 * RATE;
    static final float PING = 150;
    static final int SPAN = 200, DEPTH = 26, CHOICE = 18 * RATE, LIMIT = 900 * RATE, LATE = 390 * RATE, AIR = 150 * RATE, PAUSE = 4 * RATE, BLOCKADE = 8 * RATE, FOG = 25 * RATE;
    /** Getaucht ist, wer tiefer als UNDER liegt; ab HIDDEN sieht ihn kein Schiff mehr. */
    static final float UNDER = 2.6f, HIDDEN = 7, HOME = 11, FORT = 9, SHORE = 28, FOGGY = 16, NEAR_BASE = 100, QUAY = 14, WATCH = 52;
    /** So viel verliert die Basis fuer jedes neue Schiff. */
    static final int LOSS = 5;
    /** So viele Schritte, bis eine Bohrinsel Vorsprung die gegnerische Basis einen Punkt kostet. */
    private static final int DRAIN = 15 * RATE;
    static final float RUN = 0.32f, GRAVITY = 0.007f, MUZZLE = 1.8f;
    private static final float SINK = 0.15f, HEARD = 48;
    /** So weit im Umkreis ortet ein Zerstoerer getauchte U-Boote in jeder Tiefe: genug fuer seine Wasserbomben. */
    static final float KEEL = 24;
    /** So tief darf ein U-Boot in 3D liegen, damit seine Torpedos noch bis zu einem Zerstoerer aufsteigen, und so schnell tun sie es. */
    static final float RISE = 13, CLIMB = 0.14f;
    private static final int MAX_SHELLS = 45, MAX_BLASTS = 24, NOBODY = 7;
    private static final float FINE = 40; // Ort im Paket: so passt das ganze Meer in zwei Byte

    static final class Ship extends Seat {
        float x, y, v; // y: Tiefe
        /** Nachladen jeder einzelnen Kanone. Schlachtschiff in 3D: zwei vorn, zwei hinten, in 2D drei; die anderen haben nur die erste. */
        final int[] guns = new int[BARRELS];
        boolean latch; // ein Schuss je Knopfdruck, nur beim Gastgeber
        int tube2; // nur in 3D: Nachladen des zweiten Rohrs (U-Boot: Heck, Zerstoerer: links)
        float fore, rear; // nur in 3D: Drehung der Tuerme, vorn gegen den Bug, hinten gegen das Heck gemessen
        float z, angle; // nur in 3D: seitlich und Kurs; in 2D bleibt beides 0, und dir sagt, wohin der Bug zeigt
        int side, dir = 1, type = DESTROYER, hp, air = AIR, tube, rack, down, held, safe, noisy, downs, item, item2, item3, coins; // item2 und item3 ruecken nach
        int sonar, radar, armor, turbo;
        /** Beschaedigte Teile, je Schritte bis zur Reparatur; die Mannschaft arbeitet nur an einem, naemlich fixing. */
        final int[] broken = new int[PARTS];
        int fixing;
        /** Letzter Befehl auf der Karte: Art (0: keiner), wo und wie lange er noch gilt. */
        int order, orderLeft;
        /** Schritte, bis die naechste Rakete bereit ist. */
        int rocket;
        float orderX, orderZ;
        /** Nur mit Traegern: gewaehltes Flugzeug + 1 (0: ein Schiff) und wie lange schon auf eine Wahl gewartet wird. */
        int wish, idle;
        /** Route des Traegers; sie gilt, solange niemand am Steuer steht. */
        final float[] wayX = new float[WAYS], wayZ = new float[WAYS];
        int ways;
        boolean picked, gasp; // gasp: Luft ist aus, muss bis ganz nach oben
        boolean afloat() { return down == 0 && !left; }
        int gap; // kurze Pause zwischen zwei Torpedos desselben U-Boots, nur beim Gastgeber
        /** So viele Torpedos sind gerade geladen; tube zaehlt die Nachladezeit aller Rohre zusammen. */
        int loaded() {
            int each = RELOAD[1][type];
            return each == 0 ? 0 : tubes() - (tube + each - 1) / each;
        }
        /** Schlachtschiff oder Traeger. */
        boolean big() { return type == BATTLESHIP || type == CARRIER; }
        int tubes() { return type == SUB ? 2 : 1; }
        boolean under() { return type == SUB && y > UNDER; }
        /** Von Radar, Panzerung und Turbo laeuft immer nur eines. */
        boolean busy() { return radar + armor + turbo > 0; }
        /** Getaucht mit mehr als halber Kraft: zu hoeren. */
        boolean loud() { return under() && Math.abs(v) > 0.62f * top(this); }
        boolean usable() { return item != 0 && !(busy() && (item == RADAR || item == ARMOR || item == TURBO)); }
        float half() { return LENGTH[type] / 2; }
        float cos() { return angle == 0 ? 1 : (float) Math.cos(angle); }
        float sin() { return angle == 0 ? 0 : (float) Math.sin(angle); }
        double far(float ox, float oz) { return z == oz ? Math.abs(ox - x) : Math.hypot(ox - x, oz - z); }
        /** Liegt dieser Punkt ueber dem Rumpf? */
        boolean over(float ox, float oz, float more) {
            float dx = ox - x, dz = oz - z;
            return Math.abs(dx * cos() + dz * sin()) <= half() + more && Math.abs(dz * cos() - dx * sin()) <= BEAM[type] / 2 + more;
        }
    }

    /** Teile, die ein Treffer beschaedigen kann: Ruder, Maschine, vordere und hintere Waffen. */
    static final int RUDDER = 0, ENGINE = 1, FRONT = 2, BACK = 3, PARTS = 4, MENDING = 22 * RATE;
    /** Befehle ans Team. */
    static final int ATTACK = 1, DEFEND = 2, GATHER = 3, STANDING = 60 * RATE;

    static final class Shell {
        static final int BIG = 0, SMALL = 1, COAST = 2, MID = 3, TINY = 4, BOMB = 5;
        float x, y, z, vx, vy, vz;
        int kind, owner, side;
    }

    static final class Torpedo {
        float x, y, z, angle, goal; // goal: Tiefe, auf der er laufen will
        int owner, side, life;
        boolean sub, light, heavy; // heavy: vom Torpedobomber; die vom U-Boot sind in 3D staerker, die aus dem Faecher des Zerstoerers schwaecher
    }

    static final class Charge {
        float x, y, z, vx, vz;
        int owner, side;
    }

    static final class Mine {
        float x, z;
        int owner, side, life;
    }

    static final class Fog {
        float x, z;
        int side, life;
    }

    /** Was ein Ping verraten hat: eine Stelle, kein Schiff, das man weiter verfolgen koennte. kind: Schiffstyp, dazu 4, wenn hier selbst gepingt wurde. */
    static final class Echo {
        float x, y, z;
        int team, kind, life;
    }

    /** Flugzeug mit Wasserbomben. */
    static final class Plane {
        float x, z;
        int side, owner, load, wait;
    }

    /** Langstreckenrakete: steigt, fliegt niedrig zum Ziel und taucht es unter oder verschwindet es im Nebel, geradeaus weiter. */
    static final class Missile {
        float x, y, z, angle;
        int target, owner, side, life = 1000;
    }

    /** Fuer Anzeige und Klang. */
    static final class Blast {
        static final int SPLASH = 0, HIT = 1, SUNK = 2, DEEP = 3, BASE = 4, FLAK = 5;
        float x, y, z;
        int kind, age;
    }

    final Ship[] ships = new Ship[SLOTS];
    /** Wer gerade fliegt; das Schiff desselben Platzes ist dann der Traeger ohne ihn am Steuer oder nicht auf See. */
    final Flyer[] flyers = new Flyer[SLOTS];
    /** Letzter Kauf, solange dieselbe Eingabe noch ankommt: Er kommt mehrere Schritte lang an und zaehlt nur einmal. */
    private final int[] bought = new int[SLOTS];
    /** Hatte dieses Team in dieser Runde schon seinen Traeger? */
    final boolean[] spent = new boolean[2];
    /** Zustand des Traegers in Prozent, falls ihn zwischendurch jemand eingetauscht hat: So kommt er nicht wie neu zurueck. Nur beim Gastgeber. */
    private final int[] worn = {100, 100};
    final List<Shell> shells = new ArrayList<>();
    final List<Torpedo> torpedoes = new ArrayList<>();
    final List<Charge> charges = new ArrayList<>();
    final List<Mine> mines = new ArrayList<>();
    final List<Fog> fogs = new ArrayList<>();
    final List<Echo> echoes = new ArrayList<>();
    final List<Plane> planes = new ArrayList<>();
    final List<Missile> missiles = new ArrayList<>();
    final List<Blast> blasts = new ArrayList<>();
    /** Bohrinseln: Wer als Einziger Schiffe davor liegen hat, nimmt sie nach und nach ein. */
    static final int RIGS = 3, SEIZE = 10 * RATE;
    static final float DOCK = 17;
    /** Fortschritt von -SEIZE (ganz Blau) bis SEIZE (ganz Rot) und wem sie gehoert, -1 niemandem. */
    final int[] seized = new int[RIGS], holder = new int[RIGS];
    float rig(int i) { return width() * (0.3f + 0.2f * i); }
    /** In 3D liegen sie nicht auf einer Linie. */
    float rigZ(int i) { return wide() ? (i - 1) * 110 : 0; }
    private float dock() { return wide() ? DOCK + 9 : DOCK; }

    /** Zustand der beiden Basen und ihrer Kuestengeschuetze. */
    final int[] base = {1, 1}, battery = new int[2];
    int number, clock, winner = -1, ending, full = 1;

    @Override int kind() { return SEA; }
    @Override Seat[] seats() {
        Seat[] out = new Seat[SLOTS];
        for (int s = 0; s < SLOTS; s++) if (ships[s] != null && !ships[s].bot) out[s] = ships[s];
        return out;
    }
    @Override Seat join(int slot) { return ships[slot] = new Ship(); }
    @Override void vacate(int slot) {
        ships[slot] = null;
        flyers[slot] = null;
    }
    @Override boolean listens() { return phase != END; } // Schiffswahl vor dem Start
    @Override int champion() { return winner; }
    @Override int winners() {
        int all = 0;
        if (winner >= 0 && ships[winner] != null) for (int s = 0; s < SLOTS; s++) if (ships[s] != null && ships[s].side == ships[winner].side) all |= 1 << s;
        return all;
    }
    @Override Seat figure(int slot) { return ships[slot]; }
    @Override void drop(int slot) {
        Ship p = ships[slot];
        if (p.afloat()) blast(p.x, p.y, p.z, Blast.SUNK);
        flyers[slot] = null;
        p.down = PAUSE;
    }

    boolean mates(int a, int b) { return a != b && ships[a] != null && ships[b] != null && ships[a].side == ships[b].side; }

    /** U-Boot-Jagd: jeder gegen jeden, side ist dann der eigene Platz, und es gibt keine Basen. */
    boolean hunt() { return goal() > 0; }

    float home(int side) { return side == 0 ? HOME : width() - HOME; }
    /** So weit liegen die Enden des Meeres auseinander; in 3D ist es viel groesser. */
    float width() { return hunt() ? 420 : wide() ? 640 : 500; }
    static int ahead(int side) { return side == 0 ? 1 : -1; }

    // ---- Runde ----

    @Override void newRound(Random random) {
        int king = crowned();
        round++;
        phase = COUNTDOWN;
        timer = CHOICE;
        clock = ending = 0;
        winner = -1;
        number = random.nextInt(30000);
        shells.clear();
        torpedoes.clear();
        charges.clear();
        mines.clear();
        fogs.clear();
        planes.clear();
        missiles.clear();
        echoes.clear();
        blasts.clear();
        java.util.Arrays.fill(flyers, null);
        spent[0] = spent[1] = false;
        worn[0] = worn[1] = 100;
        int humans = 0, bots = 0;
        for (Ship p : ships) if (p != null && !p.bot) humans++;
        int each = (Math.max(2, humans + bots(humans, 3)) + 1) / 2, want = hunt() ? Math.max(2, humans + bots(humans, 3)) - humans : 2 * each - humans; // beide Teams gleich gross
        full = 60 + 24 * each;
        base[0] = base[1] = full;
        battery[0] = battery[1] = 0;
        for (int i = 0; i < RIGS; i++) {
            seized[i] = 0;
            holder[i] = -1;
        }
        for (int s = 0; s < SLOTS; s++) if (ships[s] != null && ships[s].bot && ++bots > want) ships[s] = null;
        for (int s = 0; s < SLOTS && bots < want; s++)
            if (ships[s] == null) {
                (ships[s] = new Ship()).bot = true;
                bots++;
            }
        List<Integer> order = hunt() ? new ArrayList<>() : mix(ships, random);
        if (hunt()) for (int s = 0; s < SLOTS; s++) if (ships[s] != null) order.add(s);
        int turn = random.nextInt(TYPES);
        for (int i = 0; i < order.size(); i++) {
            int s = order.get(i);
            Ship p = new Ship();
            p.inherit(ships[s]);
            p.crown = (king >> s & 1) != 0;
            p.side = hunt() ? s : i % 2; // siehe mix
            p.type = hunt() ? SUB : p.bot ? (turn + i / 2) % TYPES : ships[s].type == CARRIER ? DESTROYER : ships[s].type;
            p.picked = p.bot || hunt();
            p.item = p.bot ? 1 + random.nextInt(ITEMS) : 0; // eines waehlt jeder gratis, siehe buy
            p.item2 = p.gift;
            p.item3 = p.gift2;
            ships[s] = p;
        }
        for (Ship p : ships) if (p != null) launch(p);
    }

    private void launch(Ship p) {
        int before = 0;
        for (Ship q : ships) {
            if (q == p) break;
            if (q != null && q.side == p.side) before++;
        }
        p.ways = p.wish = p.idle = 0;
        p.dir = ahead(p.side);
        p.x = home(p.side) + p.dir * (26 + 13 * before);
        p.y = p.v = p.z = p.angle = 0;
        if (wide()) {
            p.x = home(p.side) + p.dir * 32;
            p.z = (before - 1) * (air() ? 34 : 28);
            p.angle = p.side == 0 ? 0 : (float) Math.PI;
            p.dir = 1;
        }
        if (hunt()) scatter(p);
        p.hp = p.type == CARRIER ? Math.max(1, HULL[CARRIER] * worn[p.side] / 100) : HULL[p.type];
        p.air = AIR;
        p.tube2 = 0;
        java.util.Arrays.fill(p.guns, 0);
        p.fore = p.rear = 0;
        p.tube = p.rack = p.down = p.held = p.noisy = p.radar = p.armor = p.turbo = 0;
        p.gasp = false;
        java.util.Arrays.fill(p.broken, 0);
        p.safe = (hunt() ? 4 : 3) * RATE; // hoechstens 127, es reist als Byte
    }

    /** Setzt ein U-Boot getaucht irgendwo ab, moeglichst weit weg von allen anderen. */
    private void scatter(Ship p) {
        double best = -1;
        for (int i = 0; i < 30; i++) {
            int hash = (tick * 31 + number * 7 + i * 613 + p.side * 97) * 0x9E3779B9;
            float ox = 50 + (hash >>> 8 & 1023) / 1023f * (width() - 100), oz = ((hash >>> 20 & 1023) / 511.5f - 1) * (SPAN - 25);
            double near = 1e9;
            for (Ship q : ships) if (q != null && q != p && q.hp > 0 && q.afloat()) near = Math.min(near, q.far(ox, oz));
            if (near <= best) continue;
            best = near;
            p.x = ox;
            p.z = oz;
        }
        p.y = 10;
        p.angle = (float) Math.atan2(-p.z, width() / 2 - p.x);
    }

    // ---- Fahren ----

    static int steer(float thrust, float dive, int aim) {
        return (Math.round(Math.max(-1, Math.min(1, thrust)) * 127) & 0xFF) << THRUST | (Math.round(Math.max(-1, Math.min(1, dive)) * 127) & 0xFF) << DIVE | (Math.max(-127, Math.min(127, aim)) & 0xFF) << AIM;
    }

    /** Eingabe in 3D; reach 0: bearing ist das Ziel + 1 oder 0 fuer von selbst. */
    static int helm(float thrust, float rudder, float dive, int reach, int bearing) {
        return quarter(thrust) << THRUST3 | quarter(rudder) << RUDDER3 | quarter(dive) << DIVE3 | (reach & 31) << REACH3 | (bearing & 511) << BEARING3;
    }
    private static int quarter(float v) { return Math.round(Math.max(-1, Math.min(1, v)) * 7) & 15; }
    private static float four(int input, int at) { return (input << 28 - at >> 28) / 7f; }

    /** Zielangabe fuer helm: diese Stelle, von diesem Schiff aus. */
    int aimAt(Ship p, float x, float z) {
        int reach = Math.max(1, Math.min(31, Math.round((float) p.far(x, z) * 31 / range(p.type))));
        return reach | (int) Math.round(Math.atan2(z - p.z, x - p.x) * 256 / Math.PI) << 5;
    }

    static float turn(double angle) { return (float) Math.IEEEremainder(angle, 2 * Math.PI); }

    static float top(Ship p) { return SPEED[p.type] * (p.under() ? 0.8f : 1) * (p.turbo > 0 ? 1.6f : 1) * (p.talent == World.RUNNER ? 1.25f : 1) * (p.broken[ENGINE] > 0 ? 0.45f : 1); }

    /** So weit kann dieses Schiff nach links und rechts fahren. */
    float west(Ship p) { return p.side == 0 && !hunt() ? HOME + 14 : SHORE + HOME; }
    float east(Ship p) { return p.side == 0 || hunt() ? width() - SHORE - HOME : width() - HOME - 14; }

    private void sail(Ship p, int input) {
        if (!p.afloat()) return;
        boolean wide = wide();
        float want = wide ? four(input, THRUST3) : (byte) (input >> THRUST) / 127f, dive = wide ? four(input, DIVE3) : (byte) (input >> DIVE) / 127f;
        if (wide && want < 0) want *= 0.5f; // rueckwaerts geht es langsam
        p.v += (want * top(p) - p.v) * AGILE[p.type] * (p.turbo > 0 ? 2 : 1) * (!wide && p.broken[RUDDER] > 0 ? 0.35f : 1);
        if (wide) {
            float bite = Math.max(-1, Math.min(1, p.v / (0.45f * top(p)))); // ohne Fahrt greift das Ruder nicht
            p.angle = turn(p.angle + four(input, RUDDER3) * bite * TURN[p.type] * (p.turbo > 0 ? 1.4f : 1) * (p.broken[RUDDER] > 0 ? 0.25f : 1));
            p.z = Math.max(-SPAN, Math.min(SPAN, p.z + p.v * p.sin()));
        } else if (Math.abs(want) > 0.25f) p.dir = want > 0 ? 1 : -1;
        p.x = Math.max(west(p), Math.min(east(p), p.x + p.v * p.cos()));
        if (p.type != SUB) return;
        if (p.gasp) p.y -= 0.12f;
        else if (Math.abs(dive) > 0.2f) p.y += dive * 0.1f;
        else if (p.y < 0.7f) p.y -= 0.04f; // fast oben: ganz auftauchen
        p.y = Math.max(0, Math.min(DEPTH - 1.5f, p.y));
        if (p.y == 0) p.gasp = false;
        if (p.y <= UNDER) p.air = Math.min(AIR, p.air + 8);
        else if (p.talent != World.PHASER && --p.air <= 0) {
            p.air = 0;
            p.gasp = true;
        }
    }

    @Override void predict(int slot, int input) { if (phase == PLAY && (input & 0xFFFFFF0F) != deal(0) && (input & 0xFF00000F) != ORDER && (input & 0xFFFFFF0F) != ROCKET) {
        if (!special(input)) {
            if (piloting(slot)) control(flyers[slot], input);
            else sail(ships[slot], input);
        }
        if (flyers[slot] != null) {
            flyers[slot].glide(width(), carrier(flyers[slot].side));
        }
    } }

    @Override void apply(int slot, int input) {
        Ship p = ships[slot];
        if (phase == END || p.left) return;
        if (input != bought[slot]) bought[slot] = 0;
        if ((input & 0xFF00000F) == ORDER) {
            if (hunt()) return;
            p.order = input >> 4 & 3;
            p.orderX = (input >> 15 & 511) * width() / 511;
            p.orderZ = wide() ? ((input >> 6 & 511) / 255.5f - 1) * SPAN : 0;
            p.orderLeft = STANDING;
            return;
        }
        if ((input & 0xFFFFFF0F) == ROCKET) {
            if (phase == PLAY) rocket(p, slot, input >> 4 & 15);
            return;
        }
        if ((input & 0xFFFFFF0F) == deal(0)) {
            int coins = p.coins;
            if (bought[slot] == 0) buy(p, input >> 4 & 15);
            if (p.coins != coins) bought[slot] = input;
            return;
        }
        if (special(input)) {
            if ((input & 0xFF00000F) == PICK) choose(p, slot, input >> 4 & 15);
            else way(p, input);
            return;
        }
        if (piloting(slot)) {
            control(flyers[slot], input);
            return;
        }
        int wish = (input >> CHOOSE & 3) - 1;
        if (wish >= 0 && !hunt() && (phase == COUNTDOWN || p.down > 0)) {
            p.wish = 0;
            p.type = wish;
            p.picked = true;
            if (phase == COUNTDOWN) launch(p); // steht schon so da
        } else if (wish >= 0) trade(p, slot, wish);
        if (phase != PLAY) return;
        sail(p, input);
        if (!p.afloat()) return;
        int aim = wide() ? input >>> REACH3 : (byte) (input >> AIM);
        if (wide()) {
            train(p, slot, aim, (input & FIRE) != 0, (input & ALL) != 0);
            if ((input & TORPEDO) != 0 && RELOAD[1][p.type] > 0) {
                float view = bearing(slot, aim);
                boolean second = second(p, view);
                if (primed(p, second) > 0 && p.gap == 0 && (p.type != SUB || p.broken[second ? BACK : FRONT] == 0)) {
                    if (second) p.tube2 += reload(p.type);
                    else p.tube += reload(p.type);
                    if (p.type == SUB) p.gap = 15;
                    p.noisy = RATE;
                    launch(p, slot, p.type == DESTROYER ? 3 : p.talent == World.ARCHER ? 3 : 1, p.type != DESTROYER ? 0.13f : (aim & 31) == CARPET ? BROAD : TIGHT, muzzle(p, view));
                }
            }
        } else if ((input & FIRE) == 0) p.latch = false;
        else if (!p.latch && charge(p) == 0 && !jammed(p, false) && ready(p)) fire(p, slot, aim, (input & ALL) != 0);
        if (!wide() && (input & TORPEDO) != 0 && p.loaded() > 0 && (p.type != SUB || p.broken[FRONT] == 0) && p.noisy <= RATE - 12) { // kurzer Abstand, damit nicht beide auf einmal hinausgehen
            p.tube += RELOAD[1][p.type];
            p.noisy = RATE;
            launch(p, slot, p.talent == World.ARCHER ? 3 : 1, 0, 0);
        }
        if ((input & CHARGE) != 0 && p.rack == 0 && RELOAD[2][p.type] > 0) {
            p.rack = RELOAD[2][p.type];
            int many = p.talent == World.TINKERER ? 4 : 2;
            for (int i = 0; i < many; i++) {
                float back = p.dir * (i - (many - 1) / 2f) * 3.4f;
                charge(p.x - back * p.cos(), 0.5f, p.z - back * p.sin(), p.v * 0.5f * p.cos(), p.v * 0.5f * p.sin(), slot, p.side);
            }
        }
        if ((input & USE) != 0 && p.usable()) use(p, slot, aim);
    }

    // ---- Traeger und Flugzeuge ----

    /** Zur Wahl stehen die Schiffe, CARRIER und ab PLANES die Flugzeuge; LAND leitet die Landung ein. */
    static final int PLANES = 4, LAND = 8, HELM = 9, COCKPIT = 10, WAYS = Route.MOST;
    private static final int PICK = 0x5E00000F, WAY = 0x5F00000F;
    /** Reichweite der leichten Geschuetze gegen Flugzeuge, und ab wo man die Landung einleiten kann. */
    static final float FLAK = 34, APPROACH = 75;
    /** Schaden je Treffer: Schlachtschiff, Zerstoerer, U-Boot, Traeger. */
    private static final int[] AIRGUN = {2, 2, 1, 3};
    private static final int IDLE = 15 * RATE;
    /** Bis zu dieser Tiefe sieht der Aufklaerer getauchte U-Boote, die nah sind; am Grund nicht. */
    static final float CLEAR = 17, GLIMPSE = 38;

    static int pick(int kind) { return PICK | kind << 4; }
    /** Wegpunkt fuer den Traeger; first: Die bisherige Route verfaellt. */
    int way(float x, float z, boolean first) { return command(0, x, z) & 0xFFFFFF & ~0xF | WAY | (first ? 16 : 0); }
    static int halt() { return WAY | 32; }
    private static boolean special(int input) { return (input & 0xFF00000F) == PICK || (input & 0xFF00000F) == WAY; }

    /** Der schwimmende Traeger dieses Teams oder null. */
    Ship carrier(int side) {
        if (air()) for (Ship p : ships) if (p != null && p.side == side && p.type == CARRIER && p.afloat()) return p;
        return null;
    }

    /** Kann dieser Platz den Traeger seines Teams noch nehmen? */
    boolean available(int slot) {
        if (!air() || spent[ships[slot].side]) return false;
        for (int s = 0; s < SLOTS; s++) if (s != slot && ships[s] != null && !ships[s].left && ships[s].side == ships[slot].side && ships[s].type == CARRIER) return false;
        return true;
    }

    /** Darf dieser Platz gerade waehlen, womit er weitermacht? */
    boolean deciding(int slot) { return phase == COUNTDOWN || phase == PLAY && ships[slot].down > 0 && (flyers[slot] == null || flyers[slot].mode == Flyer.GONE); }

    /** Liegt das Schiff dieses Platzes bei der eigenen Basis, wo es sich tauschen laesst? */
    boolean tradable(int slot) {
        Ship p = ships[slot];
        return phase == PLAY && !hunt() && p != null && !p.left && p.afloat() && flyers[slot] == null && p.far(home(p.side), 0) < MARKET;
    }

    /** Kann dieser Platz dort vom Schiff in ein Flugzeug umsteigen? Nur mit heilem Schiff und solange der Traeger starten lassen kann. */
    boolean boardable(int slot) {
        Ship p = ships[slot], c = p == null ? null : carrier(p.side);
        return tradable(slot) && p.type != CARRIER && c != null && c.broken[FRONT] == 0 && p.hp >= HULL[p.type];
    }

    /** Tauscht das Schiff bei der Basis gegen ein anderes. Der Schaden kommt anteilig mit, und geladen ist noch nichts: So bringt Hin- und Hertauschen keinen Vorteil. */
    private void trade(Ship p, int slot, int type) {
        if (type == p.type || !tradable(slot) || type == CARRIER && !available(slot)) return;
        float health = (float) p.hp / HULL[p.type];
        if (p.type == CARRIER) { // er bleibt im Hafen, und jemand anders darf ihn nehmen
            spent[p.side] = false;
            worn[p.side] = Math.max(1, (int) (health * 100));
            p.ways = 0;
        } else if (type == CARRIER) health = Math.min(health, worn[p.side] / 100f);
        if (type == CARRIER) spent[p.side] = true;
        p.type = type;
        p.hp = health >= 1 ? HULL[type] : Math.max(1, (int) (HULL[type] * health));
        p.picked = true;
        p.wish = p.idle = 0;
        p.v *= 0.5f;
        if (type != SUB) p.y = 0;
        p.gasp = false;
        java.util.Arrays.fill(p.guns, RELOAD[0][type]);
        p.tube = p.tube2 = reload(type) * (type == SUB ? 2 : 1);
        if (!wide()) p.tube2 = 0;
        p.rack = RELOAD[2][type];
        p.fore = p.rear = 0;
        p.latch = true;
        if (!wide() || type == DESTROYER || type == CARRIER) { // hat hinten keine eigenen Waffen
            p.broken[FRONT] = Math.max(p.broken[FRONT], p.broken[BACK]);
            p.broken[BACK] = 0;
        }
    }

    private void choose(Ship p, int slot, int kind) {
        if (!air()) return;
        Flyer f = flyers[slot];
        if (kind == LAND) {
            if (f != null && approach(f)) f.mode = Flyer.LANDING;
        } else if (kind == HELM) { // zurueck auf die Bruecke, das Flugzeug kommt allein nach
            if (piloting(slot) && p.type == CARRIER && p.afloat()) {
                f.mode = Flyer.HOME;
                f.fire = false;
                f.thrust = 1;
            }
        } else if (kind == COCKPIT) {
            if (f != null && f.mode == Flyer.HOME) f.mode = Flyer.FREE;
        } else if (kind >= PLANES) {
            if (phase != PLAY || kind >= PLANES + Flyer.KINDS) return;
            if (p.type == CARRIER && p.afloat()) {
                if (f == null && p.broken[FRONT] == 0) start(p, slot, kind - PLANES);
            } else if (boardable(slot)) { // das Schiff bleibt im Hafen
                p.down = 1;
                p.held = 0;
                p.picked = true;
                start(carrier(p.side), slot, kind - PLANES);
            } else if (deciding(slot) && carrier(p.side) != null) {
                p.wish = kind - PLANES + 1;
                p.picked = true;
            }
        } else if (kind == CARRIER && deciding(slot) && available(slot)) {
            p.type = CARRIER;
            p.picked = true;
            p.wish = 0;
            if (phase == COUNTDOWN) launch(p);
        } else if (kind == CARRIER) trade(p, slot, CARRIER);
    }

    /** Lenkt dieser Platz gerade ein Flugzeug? Sonst steuert er sein Schiff. */
    boolean piloting(int slot) { return flyers[slot] != null && flyers[slot].piloted(); }

    /** Ist der eigene Traeger nah genug zum Landen? */
    boolean approach(Flyer f) {
        Ship c = carrier(f.side);
        return c != null && f.mode == Flyer.FREE && f.far(c.x, c.z) < APPROACH && f.y < -5;
    }

    private void start(Ship from, int slot, int kind) {
        Flyer f = flyers[slot] = new Flyer();
        f.kind = kind;
        f.side = from.side;
        f.angle = from.angle;
        f.x = from.x + from.cos() * from.half() * 0.8f;
        f.z = from.z + from.sin() * from.half() * 0.8f;
        f.y = -4;
        f.v = Flyer.SPEED[kind] * 0.6f;
        f.thrust = 1;
        f.hp = Flyer.HULL[kind];
        f.load = Flyer.LOAD[kind];
        f.safe = 2 * RATE;
        ships[slot].wish = 0;
    }

    private static void control(Flyer f, int input) {
        f.thrust = four(input, THRUST3);
        f.rudder = four(input, RUDDER3);
        f.fire = (input & FIRE) != 0;
    }

    /** Wegpunkte fuer den Traeger. Dieselbe Eingabe kommt mehrmals an, zweimal dieselbe Stelle zaehlt deshalb nur einmal. */
    private void way(Ship p, int input) {
        if (p.type != CARRIER || !p.afloat()) return;
        if ((input & 32) != 0) {
            p.ways = 0;
            return;
        }
        float wx = Math.max(west(p), Math.min(east(p), (input >> 15 & 511) * width() / 511)), wz = Math.max(4 - SPAN, Math.min(SPAN - 4, ((input >> 6 & 511) / 255.5f - 1) * SPAN));
        if (p.ways > 0 && p.wayX[p.ways - 1] == wx && p.wayZ[p.ways - 1] == wz) return;
        if ((input & 16) != 0) p.ways = 0;
        if (p.ways == WAYS) return;
        p.wayX[p.ways] = wx;
        p.wayZ[p.ways++] = wz;
    }

    /** Das Flugzeug ist gelandet, abgeschossen oder weg: Wer keinen Traeger hat, waehlt neu. */
    private void leave(int slot, int wait) {
        flyers[slot] = null;
        Ship p = ships[slot];
        if (p == null || p.type == CARRIER && p.afloat()) return;
        p.down = Math.max(p.down, wait);
        p.picked = false;
        p.wish = p.idle = 0;
    }

    /** Ein Schritt fuer jedes Flugzeug. */
    private void soar(int slot) {
        Flyer f = flyers[slot];
        Ship home = carrier(f.side);
        if (home == null) { // Bomben und Torpedos darf es noch loswerden, dann geht es hinaus
            if (f.mode == Flyer.LANDING || f.mode == Flyer.HOME) f.mode = Flyer.FREE;
            if (f.left < 0) f.left = f.kind == Flyer.FIGHTER ? 6 * RATE : 45 * RATE;
            if (f.kind != Flyer.FIGHTER && f.load == 0) f.left = Math.min(f.left, RATE);
            if (f.left > 0) f.left--;
            else f.mode = Flyer.GONE;
        } else f.left = -1;
        f.glide(width(), home);
        f.wait = less(f.wait);
        f.burst = less(f.burst);
        f.safe = less(f.safe);
        if (f.mode == Flyer.GONE && (f.x < -20 || f.x > width() + 20 || Math.abs(f.z) > SPAN + 20)) {
            leave(slot, 1);
            return;
        }
        if ((f.mode == Flyer.LANDING || f.mode == Flyer.HOME) && f.far(home.x, home.z) < 6) {
            if (f.scored) pay(slot, SORTIE);
            leave(slot, 1);
            return;
        }
        if (f.fire && f.mode == Flyer.FREE && f.wait == 0 && f.y < -5) attack(f, slot);
    }

    private void attack(Flyer f, int slot) {
        float cos = f.cos(), sin = f.sin();
        if (f.kind == Flyer.FIGHTER) {
            f.wait = 5;
            f.burst = 4;
            int prey = ahead(f);
            boolean lucky = dice(slot) % 100 < 70;
            if (prey >= 0) {
                if (lucky) {
                    wound(prey, 2, slot);
                    f.scored = true;
                }
                return;
            }
            for (Ship q : ships) {
                if (q == null || q.side == f.side || !q.afloat() || q.y > 1.5f || f.far(q.x, q.z) > 28 || Math.abs(turn(Math.atan2(q.z - f.z, q.x - f.x) - f.angle)) > 0.3) continue;
                if (tick / 5 % 7 == 0) {
                    blast(q.x, -1, q.z, Blast.FLAK);
                    hurt(q, 1, slot, q.x, q.z);
                }
                return;
            }
            return;
        }
        if (f.load == 0) return;
        f.load--;
        if (f.kind == Flyer.BOMBER) {
            f.wait = 12;
            if (shells.size() >= MAX_SHELLS) return;
            Shell b = new Shell();
            b.x = f.x;
            b.y = f.y + 0.5f;
            b.z = f.z;
            b.vx = cos * f.v;
            b.vz = sin * f.v;
            b.kind = Shell.BOMB;
            b.owner = slot;
            b.side = f.side;
            shells.add(b);
        } else if (f.kind == Flyer.TORPEDO) {
            f.wait = 30;
            if (torpedoes.size() >= 40) return;
            Torpedo t = new Torpedo();
            t.x = f.x + cos * 3;
            t.z = f.z + sin * 3;
            t.y = t.goal = 1.2f;
            t.angle = f.angle;
            t.owner = slot;
            t.side = f.side;
            t.heavy = true;
            t.life = 300;
            torpedoes.add(t);
            blast(t.x, 0, t.z, Blast.SPLASH);
        } else {
            f.wait = 20;
            for (int i = -1; i <= 1; i += 2) charge(f.x + i * 1.7f * cos, f.y, f.z + i * 1.7f * sin, f.v * 0.5f * cos, f.v * 0.5f * sin, slot, f.side);
        }
    }

    /** Welches gegnerische Flugzeug hat dieser Jaeger vor dem Rohr? -1: keines. */
    int ahead(Flyer f) {
        int best = -1;
        double near = FLAK;
        for (int s = 0; s < SLOTS; s++) {
            Flyer q = flyers[s];
            if (q == null || q.side == f.side || q.safe > 0 || f.far(q.x, q.z) >= near || Math.abs(turn(Math.atan2(q.z - f.z, q.x - f.x) - f.angle)) > 0.24) continue;
            near = f.far(q.x, q.z);
            best = s;
        }
        return best;
    }

    /** Bringt ein Flugzeug zu Schaden; by: wem der Abschuss gehoert. */
    private void wound(int slot, int damage, int by) {
        Flyer f = flyers[slot];
        if (f == null || f.safe > 0) return;
        f.hp -= damage;
        if (f.hp > 0) return;
        blast(f.x, f.y, f.z, Blast.SUNK);
        pay(slot, -SORTIE);
        leave(slot, PAUSE);
        if (by < SLOTS && ships[by] != null) {
            ships[by].downs++;
            pay(by, 1);
        }
    }

    private void pay(int slot, int coins) {
        if (slot < SLOTS && ships[slot] != null) ships[slot].coins = Math.max(0, Math.min(99, ships[slot].coins + coins));
    }

    /** Wer mit einem Flugzeug etwas trifft und heimkommt, wird bezahlt. */
    private void credit(int by) { if (by >= 0 && by < SLOTS && flyers[by] != null) flyers[by].scored = true; }

    /** Kann das Schiff auf diesem Platz (ab SLOTS die Basis) dieses Flugzeug beschiessen? */
    boolean flak(int from, Flyer f) {
        if (f.mode == Flyer.GONE || f.y > -3 || foggy(f.x, f.z)) return false;
        if (from >= SLOTS) return from - SLOTS != f.side && base[from - SLOTS] > 0 && f.far(home(from - SLOTS), 0) < FLAK;
        Ship p = ships[from];
        return p != null && p.side != f.side && p.afloat() && p.y <= AWASH && f.far(p.x, p.z) < FLAK;
    }

    /** Zufall aus dem Zaehler; er muss auch bei gleichmaessigen Abstaenden gut streuen. */
    private int dice(int salt) {
        int h = tick * 0x9E3779B9 + (salt + 1) * 0x85EBCA6B;
        h = (h ^ h >>> 15) * 0x2C1B3C6D;
        h = (h ^ h >>> 12) * 0x297A2D39;
        return (h ^ h >>> 15) >>> 1;
    }

    /** Alle Schiffe und Basen feuern von selbst auf Flugzeuge in Reichweite, jeweils auf das naechste. */
    private void barrage() {
        for (int from = tick % 10; from < SLOTS + 2; from += 10) {
            int best = -1;
            double near = FLAK;
            float fx = from >= SLOTS ? home(from - SLOTS) : ships[from] == null ? 0 : ships[from].x, fz = from >= SLOTS || ships[from] == null ? 0 : ships[from].z;
            for (int s = 0; s < SLOTS; s++) if (flyers[s] != null && flyers[s].safe == 0 && flak(from, flyers[s]) && flyers[s].far(fx, fz) < near) {
                near = flyers[s].far(fx, fz);
                best = s;
            }
            if (best < 0 || dice(from) % 100 >= 6 + 12 * (1 - near / FLAK)) continue;
            Flyer f = flyers[best];
            blast(f.x, f.y, f.z, Blast.FLAK);
            wound(best, from >= SLOTS ? 2 : AIRGUN[ships[from].type], from >= SLOTS ? NOBODY : from);
        }
    }

    /** Sieht dieses Team das Flugzeug? Es faellt weiter auf als ein Schiff. */
    boolean sees(int team, Flyer f) { return team < 0 || f.side == team || spots(team, f.x, f.z, 1.3f); }

    /** Vor dem Start: Hat kein Mensch im Team den Traeger genommen, faehrt ihn ein Computer, falls noch jemand anders im Team ist. */
    private void commission() {
        for (int side = 0; side < 2; side++) {
            Ship bot = null;
            int many = 0;
            boolean taken = false;
            for (Ship p : ships) if (p != null && !p.left && p.side == side) {
                many++;
                taken |= p.type == CARRIER;
                if (p.bot) bot = p;
            }
            if (!taken && bot != null && many > 1) {
                bot.type = CARRIER;
                launch(bot);
                taken = true;
            }
            spent[side] = taken;
        }
    }

    /** Wer kein Schiff hat und nicht fliegt: warten, waehlen, neu auslaufen oder starten. */
    private void renew(Ship p, int slot) {
        if (p.down > 1) {
            p.down--;
            return;
        }
        if (p.wish > 0 && carrier(p.side) == null) { // der Traeger ist inzwischen gesunken
            p.wish = 0;
            p.picked = false;
        }
        if (!p.picked) {
            int hash = dice(slot) % 1000;
            if (p.bot) {
                if (hash % 3 == 0 && carrier(p.side) != null) p.wish = 1 + hash / 3 % Flyer.KINDS;
                else p.type = hash % TYPES;
            } else if (++p.idle < IDLE) return;
            if (p.type == CARRIER) p.type = DESTROYER;
            p.picked = true;
        }
        if (p.wish > 0) {
            Ship c = carrier(p.side);
            if (c.broken[FRONT] == 0) start(c, slot, p.wish - 1);
        } else if (blocked(p.side) && p.held < BLOCKADE) p.held++;
        else {
            if (p.type == CARRIER) {
                if (!available(slot)) p.type = DESTROYER;
                else spent[p.side] = true;
            }
            launch(p);
        }
    }

    // ---- Sehen ----

    boolean foggy(float x, float z) {
        for (Fog f : fogs) if (Math.hypot(f.x - x, f.z - z) < FOGGY) return true;
        return false;
    }

    /** So weit reicht der Blick eines Schiffs, der Basis und einer eigenen Bohrinsel; wer gerade schiesst, faellt weiter auf. */
    static final float VIEW = 115, LOOKOUT = 140, TOWER = 95, FLASH = 1.45f, WAKE = 70;

    /** Schaden an Basen zaehlt spaeter doppelt, am Ende vierfach. */
    private int rush() { return clock < LATE ? 1 : clock < LATE + 240 * RATE ? 2 : 4; }

    /** Nebel des Krieges: Liegt diese Stelle in Sichtweite dieses Teams? */
    boolean spots(int team, float x, float z, float more) {
        if (team < 0) return true;
        if (!hunt() && Math.hypot(x - home(team), z) < LOOKOUT * more) return true;
        for (int i = 0; i < RIGS; i++) if (holder[i] == team && Math.hypot(x - rig(i), z - rigZ(i)) < TOWER * more) return true;
        for (Ship p : ships) if (p != null && p.side == team && p.afloat() && p.far(x, z) < (p.y < HIDDEN ? VIEW : VIEW * 0.4f) * more) return true;
        for (Flyer f : flyers) if (f != null && f.side == team && f.far(x, z) < Flyer.SIGHT[f.kind] * Math.min(1.2f, more)) return true;
        return false;
    }

    /** Bemerkt dieses Team den Torpedo? Die Blasenspur faellt erst auf, wenn er nah ist. */
    boolean spies(int team, Torpedo t) {
        if (team < 0 || t.side == team) return true;
        for (Ship p : ships) if (p != null && p.side == team && p.afloat() && p.far(t.x, t.z) < WAKE) return true;
        return false;
    }

    /** Sieht dieses Team das Schiff auf diesem Platz? Tief getauchte bemerkt nur ein U-Boot auf aehnlicher Tiefe; ein Sonar verraet nur, wo es im Augenblick des Pings war, siehe Echo. */
    boolean sees(int team, int slot) {
        Ship q = ships[slot];
        if (q.side == team || team < 0) return true;
        boolean fog = q.y < 1.5f && foggy(q.x, q.z), hidden = q.under() && q.noisy == 0;
        if (!fog && !hidden) return spots(team, q.x, q.z, q.noisy > 0 ? FLASH : 1);
        if (hidden) for (Flyer f : flyers) if (f != null && f.side == team && f.kind == Flyer.SCOUT && q.y < CLEAR && f.far(q.x, q.z) < GLIMPSE) return true;
        for (Ship p : ships) {
            if (p == null || p.side != team || !p.afloat()) continue;
            double far = p.far(q.x, q.z);
            if (fog && far < 22) return true;
            if (!hidden) continue;
            if (q.loud() && far < HEARD) return true;
            if (hunt() ? Math.abs(p.y - q.y) < 6 && far < 80 : p.type == SUB ? Math.abs(p.y - q.y) < 3.5f && far < 70 : q.y < HIDDEN && far < 28 || p.type == DESTROYER && far < KEEL) return true;
        }
        return false;
    }

    /** Zeigt die Karte dieses Schiff diesem Team? Mit Radar alles, was ueber Wasser faehrt. */
    boolean charted(int team, int slot) {
        Ship q = ships[slot];
        return q.y < 1.5f && scans(team) || sees(team, slot);
    }

    /** Verraet das Radar diesem Team, was ueber Wasser faehrt? */
    boolean scans(int team) {
        for (Ship p : ships) if (p != null && p.side == team && p.afloat() && p.radar > 0) return true;
        return false;
    }

    /** Worauf das Geschuetz von selbst zielt: das naechste sichtbare Schiff in Reichweite, sonst die Basis (ab SLOTS), sonst -1. */
    int target(int slot) {
        Ship p = ships[slot];
        int best = -1;
        float near = range(p.type);
        for (int s = 0; s < SLOTS; s++) {
            Ship q = ships[s];
            if (q == null || q.side == p.side || !q.afloat() || q.y > 1.5f || q.safe > 0 || !sees(p.side, s)) continue;
            float far = (float) p.far(q.x, q.z);
            if (far >= near) continue;
            near = far;
            best = s;
        }
        return best >= 0 || hunt() ? best : p.far(home(1 - p.side), 0) < range(p.type) ? SLOTS + 1 - p.side : -1;
    }

    /** Wo dieses Schiff mit dieser Eingabe hinschiessen wuerde. */
    float impact(int slot, int aim) { return spot(slot, aim)[0]; }

    /** Dasselbe mit seitlicher Lage; aim ist in 3D, was aimAt liefert. */
    float[] spot(int slot, int aim) {
        Ship p = ships[slot];
        int t = -1;
        if (!wide()) {
            if (aim != 0) return new float[] {p.x + aim * range(p.type) / 127, 0};
        } else if ((aim & 31) != 0) {
            float far = (aim & 31) * range(p.type) / 31;
            double at = (aim >> 5) * Math.PI / 256;
            return new float[] {p.x + (float) Math.cos(at) * far, p.z + (float) Math.sin(at) * far};
        } else {
            t = (aim >> 5) - 1;
            if (t >= SLOTS + 2 || t >= 0 && t < SLOTS && (ships[t] == null || !ships[t].afloat())) t = -1;
        }
        if (t < 0) t = target(slot);
        if (t < 0) return new float[] {p.x + p.dir * p.cos() * range(p.type) * 0.6f, p.z + p.sin() * range(p.type) * 0.6f};
        if (t >= SLOTS) return new float[] {home(t - SLOTS), 0};
        Ship q = ships[t];
        float time = flight((float) p.far(q.x, q.z));
        return new float[] {q.x + q.v * q.cos() * time, q.z + q.v * q.sin() * time};
    }

    // ---- Waffen ----

    /** Tuerme in 3D: wie weit sie sich nach beiden Seiten drehen lassen und wie schnell. Vorn und hinten reicht es beim Schlachtschiff ueber die Querlinie hinaus. */
    static final float ARC = 1.8f, ARC_SMALL = 2.3f, SIDE = 0.87f;
    private static final float SLEW = 0.0085f, SLEW_SMALL = 0.02f, AIMED = 0.07f;

    /** Richtung vom Schiff zu der Stelle, die aim meint. */
    float bearing(int slot, int aim) {
        Ship p = ships[slot];
        if ((aim & 31) != 0) return turn((aim >> 5) * Math.PI / 256);
        float[] at = spot(slot, aim);
        return (float) Math.atan2(at[1] - p.z, at[0] - p.x);
    }

    /** Welches Rohr in diese Richtung schiesst: beim U-Boot vorn oder hinten (true), beim Zerstoerer rechts oder links (true). */
    static boolean second(Ship p, float view) {
        float off = turn(view - p.angle);
        return p.type == SUB ? Math.abs(off) > Math.PI / 2 : off < 0;
    }

    /** Wohin der Torpedo dann wirklich laeuft: beim U-Boot genau laengs, beim Zerstoerer zur Seite und etwas nach vorn oder hinten. */
    static float muzzle(Ship p, float view) {
        boolean second = second(p, view);
        if (p.type == SUB) return turn(p.angle + (second ? Math.PI : 0));
        double off = Math.max(Math.PI / 2 - SIDE, Math.min(Math.PI / 2 + SIDE, Math.abs(turn(view - p.angle))));
        return turn(p.angle + (second ? -off : off));
    }

    static float arc(Ship p) { return p.type == BATTLESHIP ? ARC : ARC_SMALL; }

    /** Schlachtschiff: Mit diesem Bit feuern alle Kanonen zusammen, ohne nur eine. */
    static final int ALL = CHARGE, BARRELS = 6;
    /** In 3D: vier Rohre vorn in zwei Tuermen, ab diesem die beiden hinteren. */
    static final int STERN = 4;
    /** Bis zu dieser Tiefe gilt ein U-Boot als ganz aufgetaucht, nur dann ist sein Deckgeschuetz zu gebrauchen. */
    static final float AWASH = 0.4f;

    int barrels(int type) { return type != BATTLESHIP ? 1 : wide() ? BARRELS : 3; }

    /** Schritte, bis wieder eine Kanone geladen ist. */
    int charge(Ship p) {
        int least = p.guns[0];
        for (int i = 1; i < barrels(p.type); i++) least = Math.min(least, p.guns[i]);
        return least;
    }

    static boolean ready(Ship p) { return p.type != CARRIER && (p.type != SUB || p.y <= AWASH); }
    /** Beim U-Boot treffen Schaeden nur die Rohre. */
    private static boolean jammed(Ship p, boolean aft) { return p.type != SUB && p.broken[aft ? BACK : FRONT] > 0; }

    /** Reicht der vordere oder hintere Turm in diese Richtung? */
    static boolean covers(Ship p, boolean aft, float view) {
        return (p.type == BATTLESHIP || !aft) && Math.abs(turn(view - p.angle - (aft ? Math.PI : 0))) <= arc(p);
    }

    /** Zeigt der Turm schon dorthin? */
    static boolean aimed(Ship p, boolean aft, float view) {
        return covers(p, aft, view) && Math.abs(turn(view - p.angle - (aft ? Math.PI : 0)) - (aft ? p.rear : p.fore)) < AIMED;
    }

    /** Dreht die Tuerme Stueck fuer Stueck zum Ziel. Gefeuert wird, was geladen ist und schon hinzeigt: beim Schlachtschiff eine Kanone je Knopfdruck oder mit all alle zusammen. */
    private void train(Ship p, int slot, int aim, boolean fire, boolean all) {
        float[] at = spot(slot, aim);
        double far = p.far(at[0], at[1]);
        boolean big = p.type == BATTLESHIP;
        float view = far < 0.1 ? p.angle : (float) Math.atan2(at[1] - p.z, at[0] - p.x), most = arc(p), slew = big ? SLEW : SLEW_SMALL;
        for (int k = 0; k < (big ? 2 : 1); k++) {
            boolean aft = k == 1;
            if (jammed(p, aft)) continue;
            float now = aft ? p.rear : p.fore, want = Math.max(-most, Math.min(most, turn(view - p.angle - (aft ? Math.PI : 0))));
            now += Math.max(-slew, Math.min(slew, want - now)); // nie ueber die Aufbauten hinweg
            if (aft) p.rear = now;
            else p.fore = now;
        }
        if (!fire) p.latch = false;
        if (!fire || p.latch || far > range(p.type) + 2 || !ready(p)) return;
        if (big && all) for (int i = 0; i < BARRELS; i++) // warten, bis auch der langsamere Turm hinzeigt
            if (p.guns[i] == 0 && !jammed(p, i >= STERN) && covers(p, i >= STERN, view) && !aimed(p, i >= STERN, view)) return;
        float ox = (float) Math.cos(view), oz = (float) Math.sin(view);
        for (int i = 0; i < barrels(p.type); i++) {
            boolean aft = i >= STERN;
            if (p.guns[i] > 0 || jammed(p, aft) || !aimed(p, aft, view)) continue;
            p.noisy = RATE; // das Muendungsfeuer sieht man weit
            p.guns[i] = RELOAD[0][p.type];
            p.latch = big;
            int kind = p.type == SUB ? Shell.TINY : !big ? Shell.SMALL : aft ? Shell.MID : Shell.BIG, hash = Math.abs((tick * 7919 + slot * 104729 + i * 31337 >>> 2) % 1000);
            float from = p.type == SUB ? 1.8f : !big ? 2.5f : aft ? -7.3f : i < 2 ? 6 : 4, off = (hash / 1000f - 0.5f) * 4, side = (hash / 7 % 100 / 100f - 0.5f) * 2.4f + (big ? i % 2 * 2 - 1 : 0);
            shell(p.x + from * p.cos() + ox * 2, -MUZZLE, p.z + from * p.sin() + oz * 2, at[0] + ox * off - oz * side, at[1] + oz * off + ox * side, kind, slot, p.side);
            if (!all) return;
        }
    }

    /** Faecher des Zerstoerers in 3D: enger und breiter Winkel zwischen den Torpedos; CARPET steht als Weite in der Eingabe und waehlt den breiten. */
    static final float TIGHT = 0.05f, BROAD = 0.15f;
    static final int CARPET = 30;

    /** Nachladezeit eines Rohrs. Der Faecher des Zerstoerers in 3D braucht laenger. */
    int reload(int type) { return !wide() ? RELOAD[1][type] : type == DESTROYER ? 32 * RATE : type == SUB ? 12 * RATE : 0; }

    /** So viele Torpedos liegen in 3D auf dieser Seite bereit: beim U-Boot vorn und hinten je bis zu zwei, beim Zerstoerer ein Faecher je Seite. tube und tube2 zaehlen die Nachladezeit zusammen. */
    int primed(Ship p, boolean second) {
        int each = reload(p.type);
        return each == 0 ? 0 : (p.type == SUB ? 2 : 1) - ((second ? p.tube2 : p.tube) + each - 1) / each;
    }

    /** Reichweite der Geschuetze; in 3D schiesst das Schlachtschiff weiter, weiter als es selbst sieht. */
    float range(int type) { return wide() && type == BATTLESHIP ? 130 : RANGE[type]; }

    static float flight(float dx) { return 40 + Math.abs(dx) * 0.9f; }

    /** In 2D: eine Kanone, beim Schlachtschiff mit all alle geladenen als kleiner Teppich. */
    private void fire(Ship p, int slot, int aim, boolean all) {
        float at = impact(slot, aim);
        if (Math.abs(at - p.x) > range(p.type) + 2) return; // das zugewiesene Ziel ist zu weit weg
        boolean big = p.type == BATTLESHIP;
        for (int i = 0; i < barrels(p.type); i++) {
            if (p.guns[i] > 0) continue;
            p.guns[i] = RELOAD[0][p.type];
            p.noisy = RATE;
            p.latch = big;
            int hash = Math.abs((tick * 7919 + slot * 104729 + (i - 1) * 31337 >>> 2) % 1000);
            float from = p.dir * (big ? i * 3.4f : 2.2f), off = (hash / 1000f - 0.5f) * (big ? 4 : 3) + (big && all ? (i - 1) * 2 : 0);
            shell(p.x + from, -MUZZLE, p.z, at + off, p.z, big ? Shell.BIG : p.type == SUB ? Shell.TINY : Shell.SMALL, slot, p.side);
            if (!all) return;
        }
    }

    private void shell(float x, float y, float z, float at, float atZ, int kind, int owner, int side) {
        if (shells.size() >= MAX_SHELLS) return;
        Shell b = new Shell();
        float t = flight(z == atZ ? at - x : (float) Math.hypot(at - x, atZ - z));
        b.x = x;
        b.z = z;
        b.vz = (atZ - z) / t;
        b.y = y;
        b.vx = (at - x) / t;
        b.vy = -y / t - GRAVITY * t / 2;
        b.kind = kind;
        b.owner = owner;
        b.side = side;
        shells.add(b);
    }

    /** Torpedo in Fahrtrichtung; er sucht sich die Tiefe des naechsten sichtbaren Ziels vor dem Bug, aber nur ein Stueck weit. */
    private void launch(Ship p, int slot, int many, float spread, float course) {
        for (int i = 0; i < many; i++) {
            if (torpedoes.size() >= 40) return;
            Torpedo t = new Torpedo();
            if (wide()) {
                float out = p.type == SUB ? p.half() + 0.6f : p.type == BATTLESHIP ? 5 : 2.4f;
                t.angle = turn(course + (i - (many - 1) / 2f) * spread);
                t.x = p.x + out * (float) Math.cos(course);
                t.z = p.z + out * (float) Math.sin(course);
            } else {
                t.x = p.x + p.dir * (p.half() + 0.6f);
                t.angle = p.dir > 0 ? 0 : (float) Math.PI;
            }
            t.y = Math.max(1.2f, p.y);
            t.owner = slot;
            t.side = p.side;
            t.sub = p.type == SUB;
            t.light = wide() && p.type == DESTROYER;
            t.life = 360;
            t.goal = many > 1 && !wide() ? 1.2f + 5.5f * i : depth(t, p.type == SUB && p.y > 4 ? hunt() ? 6 : 3 : 20);
            torpedoes.add(t);
        }
    }

    /** Kann ein Torpedo aus dieser Tiefe das Schiff erreichen, obwohl er sonst darunter durchliefe? Nur gegen Zerstoerer, sonst waere das U-Boot unangreifbar stark. */
    boolean rises(float y, Ship q) { return wide() && !hunt() && q.type == DESTROYER && y < RISE; }

    private float depth(Torpedo t, float reach) {
        float near = 100, goal = t.y, cos = (float) Math.cos(t.angle), sin = wide() ? (float) Math.sin(t.angle) : 0;
        for (int s = 0; s < SLOTS; s++) {
            Ship q = ships[s];
            float far = q == null ? -1 : (q.x - t.x) * cos + (q.z - t.z) * sin;
            if (q == null || q.side == t.side || !q.afloat() || far < -2 || far >= near || !sees(t.side, s)) continue;
            if (Math.abs((q.z - t.z) * cos - (q.x - t.x) * sin) > 14) continue;
            float at = q.type == SUB ? Math.max(0.8f, q.y) : 1.2f;
            if (Math.abs(at - t.y) > (t.sub && rises(t.y, q) ? RISE : reach)) continue;
            near = far;
            goal = at;
        }
        return goal;
    }

    private void charge(float x, float y, float z, float vx, float vz, int owner, int side) {
        if (charges.size() >= 24) return;
        Charge c = new Charge();
        c.x = x;
        c.y = y;
        c.vx = vx;
        c.z = z;
        c.vz = vz;
        c.owner = owner;
        c.side = side;
        charges.add(c);
    }

    private static void shift(Ship p) {
        p.item = p.item2;
        p.item2 = p.item3;
        p.item3 = 0;
    }

    /** Preise der Items in Muenzen und was ein versenktes Schiff einbringt. */
    static final int[] PRICES = {0, 2, 3, 1, 2, 2, 2, 1, 3};
    static final int BOUNTY = 3, SORTIE = 2;
    static final float MARKET = 62, STALL = 45;
    /** Kein Kauf, sondern das Sonar: Es nutzt denselben Weg. */
    static final int PINGS = 15;
    /** Ab hier: welches Teil die Mannschaft zuerst flicken soll. */
    static final int MEND = 10;
    private static final int ORDER = 0x5C00000F, ROCKET = 0x5D00000F;

    /** Eingabe fuer einen Befehl an dieser Stelle der Karte. */
    int command(int kind, float x, float z) {
        int a = Math.max(0, Math.min(511, Math.round(x * 511 / width()))), b = Math.max(0, Math.min(511, Math.round((z / SPAN + 1) * 255.5f)));
        return ORDER | kind << 4 | a << 15 | b << 6;
    }
    private static final int DEAL = 0xA5C35A00;

    /** Eingabe, mit der dieses Item gewaehlt oder gekauft wird; sie steht allein, ohne Fahrbefehl. */
    static int deal(int kind) { return DEAL | kind << 4 | FIRE | TORPEDO | CHARGE | USE; }

    /** Kaufen geht beim eigenen Hafen und an jeder Bohrinsel, auch waehrend man auf ein neues Schiff wartet, solange an Bord noch Platz ist. */
    boolean shopping(Ship p) {
        if (phase != PLAY || p.left || p.item3 != 0) return false;
        if (p.down > 0 || (hunt() ? docked(p) : p.far(home(p.side), 0) < MARKET)) return true;
        for (int i = 0; !hunt() && i < RIGS; i++) if (p.far(rig(i), rigZ(i)) < STALL) return true;
        return false;
    }

    /** Liegt das Schiff an irgendeiner Bohrinsel? */
    boolean docked(Ship p) {
        for (int i = 0; i < RIGS; i++) if (p.far(rig(i), rigZ(i)) < dock() + 8) return true;
        return false;
    }

    /** Sendet einen Ping: Das eigene Team erfaehrt, wo Gegner in diesem Augenblick sind, das andere, woher er kam. */
    private void ping(Ship p) {
        if (phase != PLAY || !p.afloat() || p.sonar > 0) return;
        p.sonar = CHARGING;
        for (int team = 0; team < (hunt() ? SLOTS : 2); team++) if (!hunt() || ships[team] != null) echo(p, team, p.type + 4);
        for (Ship q : ships) if (q != null && q.side != p.side && q.afloat() && p.far(q.x, q.z) < PING) echo(q, p.side, q.type);
    }

    private void echo(Ship q, int team, int kind) {
        if (echoes.size() >= 40) echoes.remove(0);
        Echo e = new Echo();
        e.x = q.x;
        e.y = q.y;
        e.z = q.z;
        e.team = team;
        e.kind = kind;
        e.life = ECHO;
        echoes.add(e);
    }

    /** Vor dem Start ist die Wahl frei und laesst sich noch aendern, danach kostet es. */
    void buy(Ship p, int kind) {
        if (kind == PINGS) ping(p);
        if (kind >= MEND && kind < MEND + PARTS && p.broken[kind - MEND] > 0) p.fixing = kind - MEND;
        if (kind < 1 || kind > ITEMS) return;
        if (phase == COUNTDOWN) p.item = kind;
        else if (shopping(p) && p.coins >= PRICES[kind]) {
            p.coins -= PRICES[kind];
            if (p.item == 0) p.item = kind;
            else if (p.item2 == 0) p.item2 = kind;
            else p.item3 = kind;
        }
    }

    private void use(Ship p, int slot, int aim) {
        int kind = p.item;
        shift(p);
        switch (kind) {
            case RADAR: p.radar = SCAN; break;
            case ARMOR: p.armor = PLATED; break;
            case TURBO: p.turbo = BOOSTED; break;
            case REPAIR:
                p.hp = Math.min(HULL[p.type], p.hp + HULL[p.type] * 3 / 5);
                p.air = AIR;
                p.gasp = false;
                java.util.Arrays.fill(p.broken, 0);
                break;
            case FAN: launch(p, slot, wide() && p.type == DESTROYER ? 5 : 3, 0.13f, wide() ? bearing(slot, aim) : 0); break;
            case SMOKE:
                Fog f = new Fog();
                f.x = p.x;
                f.z = p.z;
                f.side = p.side;
                f.life = FOG;
                if (fogs.size() < 6) fogs.add(f);
                break;
            case MINES:
                for (int i = 0; i < 3 && mines.size() < 18; i++) {
                    Mine m = new Mine();
                    float off = (i - 1) * (wide() ? 14 : 9); // in 3D quer zur Fahrt
                    m.x = Math.max(SHORE, Math.min(width() - SHORE, p.x + (wide() ? -p.sin() * off : off)));
                    m.z = wide() ? Math.max(-SPAN, Math.min(SPAN, p.z + p.cos() * off)) : 0;
                    m.side = p.side;
                    m.owner = slot;
                    m.life = 200 * RATE;
                    mines.add(m);
                }
                break;
            case PLANE:
                Plane a = new Plane();
                a.side = p.side;
                a.owner = slot;
                a.x = p.side == 0 ? -12 : width() + 12;
                a.load = 9;
                a.z = p.z;
                if (planes.size() < 6) planes.add(a);
                break;
            default:
        }
    }

    // ---- Treffer ----

    private void blast(float x, float y, float z, int kind) {
        if (blasts.size() >= MAX_BLASTS) {
            if (kind == Blast.SPLASH || kind == Blast.HIT) return;
            blasts.remove(0);
        }
        Blast b = new Blast();
        b.x = x;
        b.y = y;
        b.z = z;
        b.kind = kind;
        blasts.add(b);
    }

    /** Ein Treffer an dieser Stelle kann ein Teil beschaedigen: am Heck Ruder oder Maschine, in der Mitte Maschine oder Waffen, am Bug die vorderen Waffen. */
    private void wreck(Ship q, int damage, float x, float z) {
        int hash = ((tick * 0x9E3779B9 ^ Float.floatToIntBits(x) * 0x85EBCA6B) >>> 9) % 1000;
        if (hash > Math.min(0.55f, damage / (0.45f * HULL[q.type])) * 1000) return;
        float along = ((x - q.x) * q.cos() + (z - q.z) * q.sin()) * q.dir / q.half();
        boolean even = (hash & 1) == 0, two = wide() && q.type != DESTROYER && q.type != CARRIER; // nur dann gibt es hinten eigene Waffen
        int part = along < -0.4f ? even ? RUDDER : two ? BACK : ENGINE : along > 0.4f ? FRONT : even ? ENGINE : two && along < 0 ? BACK : FRONT;
        if (q.broken[q.fixing] == 0) q.fixing = part;
        q.broken[part] = MENDING;
    }

    private void hurt(Ship q, int damage, int by, float x, float z) {
        if (!q.afloat() || q.safe > 0) return;
        credit(by);
        q.hp -= q.armor > 0 ? (damage + 1) / 2 : damage;
        if (q.hp > 0) {
            wreck(q, q.armor > 0 ? damage / 2 : damage, x, z);
            return;
        }
        q.hp = 0;
        q.down = PAUSE;
        q.held = 0;
        blast(q.x, q.y, q.z, Blast.SUNK);
        bomb(q.side, wide() && q.big() ? 12 : LOSS, home(q.side), 0); // Ersatz kostet die Basis Kraft
        if (by < SLOTS && ships[by] != null) {
            ships[by].downs++;
            ships[by].coins = Math.min(99, ships[by].coins + BOUNTY);
        }
        if (q.type == CARRIER) { // den gibt es nur einmal
            q.type = DESTROYER;
            q.picked = false;
            q.wish = q.idle = q.ways = 0;
        }
        if (q.bot && air()) q.picked = false;
        if (q.bot && !hunt()) q.type = (tick * 0x9E3779B9 >>> 13) % TYPES;
    }

    private void bomb(int side, int damage, float x, float z) {
        if (hunt() || phase != PLAY || base[side] == 0) return;
        base[side] = Math.max(0, base[side] - damage * rush()); // damit es ein Ende nimmt
        blast(x, -1, z, base[side] == 0 ? Blast.BASE : Blast.HIT);
    }

    private int power(int kind, int type) {
        if (type == CARRIER) type = BATTLESHIP;
        if (wide() && kind == Shell.COAST && type == DESTROYER) return 7;
        if (wide() && (kind == Shell.BIG || kind == Shell.MID)) return type == DESTROYER ? 9 : kind == Shell.BIG ? 4 : 3; // vier vorn statt zwei in 2D, dafuer jede etwas leichter
        return kind == Shell.BOMB ? 8 : kind == Shell.TINY ? type == SUB ? 2 : 1 : kind == Shell.BIG ? type == BATTLESHIP ? 5 : 7 : kind == Shell.MID ? type == BATTLESHIP ? 3 : 4 : type == BATTLESHIP ? 1 : 2;
    }

    /** Liefert, ob das Geschoss am Ziel oder im Wasser ist. */
    private boolean fly(Shell b) {
        b.vy += GRAVITY;
        b.x += b.vx;
        b.y += b.vy;
        b.z += b.vz;
        if (b.y < 0) return false;
        Ship best = null;
        float near = 1e9f;
        for (Ship q : ships) {
            if (q == null || q.side == b.side || !q.afloat() || q.y > 1.5f) continue;
            float far = (float) q.far(b.x, b.z);
            if (!q.over(b.x, b.z, b.kind == Shell.BOMB ? 1.6f : 0.5f) || far >= near) continue;
            near = far;
            best = q;
        }
        if (best != null) {
            blast(b.x, -0.6f, b.z, Blast.HIT);
            hurt(best, power(b.kind, best.type), b.owner, b.x, b.z);
        } else if (!hunt() && Math.abs(home(1 - b.side) - b.x) < FORT && Math.abs(b.z) < QUAY && b.kind != Shell.COAST) {
            credit(b.owner);
            bomb(1 - b.side, b.kind == Shell.BIG ? wide() ? 3 : 4 : b.kind == Shell.BOMB ? 3 : b.kind == Shell.MID ? 2 : 1, b.x, b.z);
        }
        else blast(b.x, 0, b.z, Blast.SPLASH);
        return true;
    }

    /** So schnell laufen Torpedos. */
    float pace() { return wide() ? 0.36f : RUN; }

    /** Schaden eines Torpedos: Schlachtschiffe trifft er unter der Panzerung. In 3D trifft man seltener, dort ist der vom U-Boot viel staerker. */
    private int punch(Torpedo t, int type) {
        if (type == CARRIER) type = BATTLESHIP;
        if (t.heavy) return type == BATTLESHIP ? 62 : type == DESTROYER ? 30 : 20;
        if (t.light) return type == BATTLESHIP ? 15 : 7;
        if (wide() && t.sub) return type == BATTLESHIP ? 70 : 18;
        return type == BATTLESHIP ? 34 : t.sub && type == DESTROYER ? 6 : 12;
    }

    // Stein, Schere, Papier: Schlachtschiff schlaegt Zerstoerer, Zerstoerer schlaegt U-Boot, U-Boot schlaegt Schlachtschiff (SeaTest prueft es)
    private boolean run(Torpedo t) {
        float run = pace();
        t.x += run * (float) Math.cos(t.angle);
        if (wide()) t.z += run * (float) Math.sin(t.angle);
        if (t.owner < SLOTS && ships[t.owner] != null && ships[t.owner].talent == World.SEEKER) {
            t.goal = depth(t, 20);
            home(t);
        }
        t.y += Math.max(wide() && t.sub ? -CLIMB : -0.08f, Math.min(0.08f, t.goal - t.y));
        for (int s = 0; s < SLOTS; s++) {
            Ship q = ships[s];
            if (q == null || q.side == t.side || !q.afloat() || !q.over(t.x, t.z, wide() ? 0.5f : 0)) continue;
            if (q.type == SUB ? Math.abs(q.y - t.y) > 1.6f : t.y > DRAUGHT[q.type]) continue;
            blast(t.x, t.y, t.z, Blast.DEEP);
            hurt(q, punch(t, q.type), t.owner, t.x, t.z);
            return true;
        }
        if (!hunt() && Math.abs(home(1 - t.side) - t.x) < FORT + 1) {
            if (Math.abs(t.z) < QUAY) {
                credit(t.owner);
                bomb(1 - t.side, 4, t.x, t.z);
            }
            else blast(t.x, t.y, t.z, Blast.DEEP);
            return true;
        }
        return --t.life <= 0 || t.x < 0 || t.x > width() || Math.abs(t.z) > SPAN + 5;
    }

    /** Dreht langsam zum naechsten sichtbaren Ziel vor dem Bug. */
    private void home(Torpedo t) {
        if (!wide()) return;
        double near = 120, want = t.angle;
        for (int s = 0; s < SLOTS; s++) {
            Ship q = ships[s];
            if (q == null || q.side == t.side || !q.afloat() || q.far(t.x, t.z) > 50 && !sees(t.side, s)) continue;
            double at = Math.atan2(q.z - t.z, q.x - t.x), far = q.far(t.x, t.z);
            if (far >= near || Math.abs(turn(at - t.angle)) > 1) continue;
            near = far;
            want = at;
        }
        t.angle = turn(t.angle + Math.max(-0.018, Math.min(0.018, turn(want - t.angle))));
    }

    /** Abstand eines getauchten Rumpfs zur Wasserbombe. */
    private static double gap(Ship q, Charge c) { return Math.hypot(Math.max(0, q.far(c.x, c.z) - 2), q.y - c.y); }

    /** Trifft eine Wasserbombe, die p jetzt abwirft, dieses U-Boot, wenn beide weiterfahren wie bisher? */
    boolean over(Ship p, Ship q) {
        return hits(p.x, p.z, p.angle, p.v, 0, q);
    }

    /** Dasselbe fuer den Aufklaerer; seine fallen erst durch die Luft. */
    boolean over(Flyer f, Ship q) { return hits(f.x, f.z, f.angle, f.v, -f.y / 0.35f, q); }

    private static boolean hits(float x, float z, float angle, float v, float before, Ship q) {
        if (q.type != SUB || !q.under()) return false;
        float time = before + q.y / SINK, drift = 12 * v, cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        for (int i = -1; i <= 1; i += 2) { // zwei fallen kurz hintereinander
            float at = drift + 1.7f * i;
            if (Math.hypot(q.x + q.v * q.cos() * time - x - at * cos, q.z + q.v * q.sin() * time - z - at * sin) < 3.5) return true;
        }
        return false;
    }

    private boolean fall(Charge c) {
        c.y += c.y < 0 ? 0.35f : SINK;
        c.vx *= 0.96f;
        c.x += c.vx;
        c.vz *= 0.96f;
        c.z += c.vz;
        boolean close = c.y >= DEPTH - 0.4f;
        for (Ship q : ships) close |= q != null && q.side != c.side && q.type == SUB && q.afloat() && c.y > -0.5f && gap(q, c) < 1.7;
        if (!close) return false;
        blast(c.x, c.y, c.z, Blast.DEEP);
        for (Ship q : ships) {
            if (q == null || q.side == c.side || q.type != SUB) continue;
            double far = gap(q, c);
            if (far < 4.5) hurt(q, (int) Math.round((wide() ? 9 : 14) * (1 - far / 6)), c.owner, c.x, c.z);
        }
        return true;
    }

    private boolean lurk(Mine m) {
        for (Ship q : ships) {
            if (q == null || q.side == m.side || !q.afloat() || q.safe > 0 || q.y > UNDER || !q.over(m.x, m.z, wide() ? 0.6f : 0)) continue;
            blast(m.x, 1, m.z, Blast.DEEP);
            hurt(q, q.big() ? 30 : 12, m.owner, m.x, m.z);
            return true;
        }
        return --m.life <= 0;
    }

    private boolean cruise(Plane a) {
        int way = ahead(a.side);
        a.x += way * 0.7f;
        if (wide()) { // schwenkt zum naechsten U-Boot voraus
            float near = 140, want = a.z;
            for (Ship q : ships) {
                float d = q == null ? -1 : (q.x - a.x) * way;
                if (q == null || q.side == a.side || q.type != SUB || !q.afloat() || d < 0 || d >= near) continue;
                near = d;
                want = q.z;
            }
            a.z += Math.max(-0.55f, Math.min(0.55f, want - a.z));
        }
        if (a.wait > 0) a.wait--;
        if (a.load > 0 && a.wait == 0) for (Ship q : ships) {
            if (q == null || q.side == a.side || q.type != SUB || !q.afloat() || q.y < 0.5f && q.safe > 0) continue;
            float d = (q.x - a.x) * way;
            if (d < -5 || d > 11 || Math.abs(q.z - a.z) > 5) continue;
            charge(a.x, -8, a.z, way * 0.2f, 0, a.owner, a.side);
            a.load--;
            a.wait = 9;
            break;
        }
        if (a.load > 6 && a.wait == 0 && ((int) a.x) % 60 == 0) { // auch ohne Ziel faellt ab und zu eine
            charge(a.x, -8, a.z, way * 0.2f, 0, a.owner, a.side);
            a.wait = 12;
        }
        return a.x < -14 || a.x > width() + 14;
    }

    /** Das Kuestengeschuetz haelt Schiffe auf Abstand; ein Schlachtschiff schiesst weiter. */
    private void defend(int side) {
        if (battery[side] > 0) battery[side]--;
        if (battery[side] > 0 || base[side] == 0) return;
        Ship best = null;
        float near = WATCH;
        for (int s = 0; s < SLOTS; s++) {
            Ship q = ships[s];
            if (q == null || q.side == side || !q.afloat() || q.y > 1.5f || !sees(side, s)) continue;
            float far = (float) q.far(home(side), 0);
            if (far >= near) continue;
            near = far;
            best = q;
        }
        if (best == null) return;
        battery[side] = 110;
        float time = flight(near);
        shell(home(side), -4, 0, best.x + best.v * best.cos() * time + (tick % 7 - 3) * 0.9f, wide() ? best.z + best.v * best.sin() * time + (tick % 5 - 2) : 0, Shell.COAST, NOBODY, side);
    }

    /** Liegt ein gegnerisches Schlachtschiff vor dem Hafen? */
    boolean blocked(int side) {
        if (hunt()) return false;
        for (Ship q : ships) if (q != null && q.side != side && q.type == BATTLESHIP && q.afloat() && q.far(home(side), 0) < NEAR_BASE) return true;
        return false;
    }

    private void seize(int i) {
        if (hunt()) { // gehoert niemandem und flickt jeden, der aufgetaucht daneben liegt
            for (Ship q : ships) if (q != null && q.afloat() && q.y < 1.5f && q.far(rig(i), rigZ(i)) < dock() && clock % 40 == 0) q.hp = Math.min(HULL[q.type], q.hp + 1);
            return;
        }
        int blue = 0, red = 0;
        for (Ship q : ships) if (q != null && q.afloat() && q.y < 1.5f && q.far(rig(i), rigZ(i)) < dock()) {
            if (q.side == 0) blue++;
            else red++;
            if (holder[i] == q.side && clock % 40 == 0) q.hp = Math.min(HULL[q.type], q.hp + 1); // eigene flicken Schiffe
        }
        if (blue > 0 && red > 0) return; // umkaempft
        int want = blue > 0 ? -SEIZE : red > 0 ? SEIZE : holder[i] == 0 ? -SEIZE : holder[i] == 1 ? SEIZE : 0;
        seized[i] += Integer.signum(want - seized[i]);
        if (seized[i] == -SEIZE) holder[i] = 0;
        else if (seized[i] == SEIZE) holder[i] = 1;
        else if (holder[i] == 0 && seized[i] >= 0 || holder[i] == 1 && seized[i] <= 0) holder[i] = -1;
    }

    /** So viele Bohrinseln hat dieses Team mehr als das andere. */
    int lead(int side) {
        int n = 0;
        for (int h : holder) if (h >= 0) n += h == side ? 1 : -1;
        return n;
    }

    /** Die Mannschaft flickt ein Teil nach dem anderen, beim eigenen Hafen und an eigenen Bohrinseln dreimal so schnell. */
    private void mend(Ship p) {
        if (!p.afloat()) return;
        if (p.broken[p.fixing] == 0) for (int i = 0; i < PARTS; i++) if (p.broken[i] > 0) p.fixing = i;
        if (p.broken[p.fixing] == 0) return;
        boolean near = hunt() ? docked(p) : p.far(home(p.side), 0) < MARKET;
        for (int i = 0; i < RIGS; i++) near |= holder[i] == p.side && p.far(rig(i), rigZ(i)) < dock();
        p.broken[p.fixing] = Math.max(0, p.broken[p.fixing] - (near ? 3 : 1));
    }

    static final int ROCKETS = 40 * RATE;
    static final float SOAR = 0.8f, CLOSE = 25;

    /** Eingabe fuer eine Rakete auf dieses Schiff. */
    static int rocket(int target) { return ROCKET | target << 4; }

    boolean rockets(Ship p) { return p.talent == World.SEEKER && p.type == SUB; }

    /** Taugt dieses Schiff als Ziel einer Rakete? Das Team muss wissen, wo es ist. */
    boolean reachable(Ship p, int target) {
        Ship q = target < 0 || target >= SLOTS ? null : ships[target];
        return q != null && q.side != p.side && q.afloat() && q.safe == 0 && q.y < 1.5f && p.far(q.x, q.z) > CLOSE && charted(p.side, target);
    }

    private void rocket(Ship p, int slot, int target) {
        if (!rockets(p) || !p.afloat() || p.rocket > 0 || p.y > 1 || !reachable(p, target) || missiles.size() >= 12) return;
        Missile m = new Missile();
        m.x = p.x;
        m.y = -1.5f;
        m.z = p.z;
        m.owner = slot;
        m.side = p.side;
        m.target = target;
        m.angle = (float) Math.atan2(ships[target].z - p.z, ships[target].x - p.x);
        missiles.add(m);
        p.rocket = ROCKETS;
        p.noisy = 2 * RATE;
    }

    private boolean soar(Missile m) {
        Ship q = ships[m.target];
        boolean locked = q != null && q.afloat() && q.y < 1.5f && !foggy(q.x, q.z);
        float high = -9;
        if (locked) {
            float far = (float) q.far(m.x, m.z), want = (float) Math.atan2(q.z - m.z, q.x - m.x);
            m.angle = wide() ? turn(m.angle + Math.max(-0.06, Math.min(0.06, turn(want - m.angle)))) : want;
            if (far < 32) high = -1 - far * 0.25f;
            if (q.over(m.x, m.z, 0.8f) && m.y > -5) {
                blast(m.x, 0, m.z, Blast.HIT);
                hurt(q, q.big() ? 60 : 24, m.owner, m.x, m.z);
                return true;
            }
        } else {
            m.life = Math.min(m.life, 3 * RATE);
            if (m.life < 25) high = 0;
        }
        m.y += Math.max(-0.3f, Math.min(0.35f, high - m.y));
        m.x += SOAR * (float) Math.cos(m.angle);
        if (wide()) m.z += SOAR * (float) Math.sin(m.angle);
        if (--m.life > 0 && m.x > -20 && m.x < width() + 20 && Math.abs(m.z) < SPAN + 20) return false;
        blast(m.x, 0, m.z, Blast.SPLASH);
        return true;
    }

    private static int less(int n) { return Math.max(0, n - 1); }

    @Override void advance(Random random) {
        tick++;
        if (timer > 0) timer--;
        if (phase == COUNTDOWN) {
            boolean all = true;
            for (Ship p : ships) all &= p == null || p.left || p.picked && p.item != 0;
            if (all) timer = Math.min(timer, 3 * RATE);
            if (timer == 0) {
                phase = PLAY;
                if (air()) commission();
                for (Ship p : ships) if (p != null && p.item == 0) p.item = 1 + random.nextInt(ITEMS); // nicht gewaehlt: der Zufall
            }
            return;
        }
        if (phase == PLAY) for (int s = 0; s < SLOTS; s++) if (ships[s] != null && ships[s].bot) apply(s, Captain.think(this, s, random));
        for (int i = shells.size() - 1; i >= 0; i--) if (fly(shells.get(i))) shells.remove(i);
        for (int i = torpedoes.size() - 1; i >= 0; i--) if (run(torpedoes.get(i))) torpedoes.remove(i);
        for (int i = charges.size() - 1; i >= 0; i--) if (fall(charges.get(i))) charges.remove(i);
        planes.removeIf(this::cruise);
        missiles.removeIf(this::soar);
        for (int i = blasts.size() - 1; i >= 0; i--) if (++blasts.get(i).age > 15) blasts.remove(i); // neue haben danach alle Alter 1
        fogs.removeIf(f -> --f.life <= 0);
        echoes.removeIf(e -> --e.life <= 0);
        if (phase != PLAY) return;
        clock++;
        if (air()) {
            for (int s = 0; s < SLOTS; s++) if (flyers[s] != null) soar(s);
            barrage();
        }
        for (int s = 0; s < SLOTS; s++) {
            Ship p = ships[s];
            if (p == null) continue;
            for (int i = 0; i < BARRELS; i++) p.guns[i] = less(p.guns[i]);
            p.gap = less(p.gap);
            p.tube = less(p.tube);
            p.tube2 = less(p.tube2);
            p.rack = less(p.rack);
            p.safe = less(p.safe);
            p.noisy = less(p.noisy);
            p.rocket = less(p.rocket);
            if (p.orderLeft > 0 && --p.orderLeft == 0) p.order = 0;
            mend(p);
            p.sonar = less(p.sonar);
            p.radar = less(p.radar);
            p.armor = less(p.armor);
            p.turbo = less(p.turbo);
            if (p.type == CARRIER && p.afloat()) {
                if (p.ways > 0 && p.far(p.wayX[0], p.wayZ[0]) < Route.NEAR) {
                    p.ways--;
                    System.arraycopy(p.wayX, 1, p.wayX, 0, p.ways);
                    System.arraycopy(p.wayZ, 1, p.wayZ, 0, p.ways);
                }
                if (piloting(s)) sail(p, Captain.steam(this, s)); // niemand am Steuer
            }
            if (p.down == 0) continue;
            if (air()) {
                if (flyers[s] != null) p.down = Math.max(1, p.down - 1); // die Wartezeit laeuft schon im Flug
                else if (!p.left) renew(p, s);
                continue;
            }
            if (p.down > 1) p.down--;
            else if (blocked(p.side) && p.held < BLOCKADE) p.held++; // der Hafen ist versperrt, aber nicht fuer immer
            else if (!p.left) launch(p);
        }
        for (int i = mines.size() - 1; i >= 0; i--) if (lurk(mines.get(i))) mines.remove(i);
        for (int i = 0; i < RIGS; i++) seize(i);
        for (int side = 0; side < 2; side++) if (lead(side) > 0 && clock % (DRAIN / lead(side)) == 0) { // der Nachschub bleibt aus
            if (base[1 - side] > 2) base[1 - side] = Math.max(2, base[1 - side] - rush());
            else bomb(1 - side, 1, home(1 - side), 0);
        }
        if (hunt()) {
            finish(random);
            return;
        }
        defend(0);
        defend(1);
        if (base[0] > 0 && base[1] > 0 && clock < LIMIT) return;
        if (++ending <= RATE && clock < LIMIT) return; // fallen beide fast zugleich, ist es unentschieden
        phase = END;
        timer = 7 * RATE;
        int[] score = {base[0] * 200, base[1] * 200}; // nach Ablauf der Zeit zaehlt die heilere Basis, dann die Versenkten
        for (Ship p : ships) if (p != null) score[p.side] += Math.min(60, p.downs);
        for (int s = 0; s < SLOTS && score[0] != score[1]; s++) if (ships[s] != null && ships[s].side == (score[0] > score[1] ? 0 : 1)) winner = s;
        for (int s = 0; s < SLOTS; s++) if ((winners() >> s & 1) != 0) ships[s].wins++;
        settle(random);
    }

    /** Ende der Jagd: Jemand hat genug versenkt, oder die Zeit ist um. Bei Gleichstand gewinnt niemand. */
    private void finish(Random random) {
        int most = 0, many = 0, best = -1;
        for (int s = 0; s < SLOTS; s++) if (ships[s] != null && !ships[s].left) {
            if (ships[s].downs == most) many++;
            if (ships[s].downs <= most) continue;
            most = ships[s].downs;
            many = 1;
            best = s;
        }
        if (most < goal() && clock < LIMIT) return;
        phase = END;
        timer = 7 * RATE;
        winner = many == 1 ? best : -1;
        if (winner >= 0) ships[winner].wins++;
        settle(random);
    }

    // ---- Uebertragung ----

    /** Zwei Teams passen in ein Bit; bei der Jagd ist die Seite der Besitzer. */
    private int bit(int side) { return side & 1; }
    private int side(int bit, int owner) { return hunt() ? Math.min(owner, SLOTS - 1) : bit & 1; }

    private static short fine(float v) { return (short) Math.round(v * FINE); }

    @Override protected void write(ByteBuffer b) {
        b.putShort((short) number).putShort((short) clock).put((byte) winner).put((byte) ending).putShort((short) full);
        for (int i = 0; i < 2; i++) b.putShort((short) base[i]).put((byte) battery[i]);
        for (int i = 0; i < RIGS; i++) b.putShort((short) seized[i]).put((byte) holder[i]);
        for (Ship p : ships) {
            b.put((byte) (p == null ? 0 : 1 | (p.left ? 2 : 0) | (p.bot ? 4 : 0) | (p.crown ? 8 : 0) | (p.picked ? 16 : 0) | (p.gasp ? 32 : 0) | (p.dir > 0 ? 64 : 0)));
            if (p == null) continue;
            b.putInt(p.id).putInt(p.ack).putShort((short) p.wins).put((byte) p.talent).put((byte) p.losses).put((byte) p.gift).put((byte) p.gift2)
                    .putFloat(p.x).putFloat(p.y).putFloat(p.v).putFloat(p.z).putFloat(p.angle).putShort((short) p.guns[1]).putShort((short) p.guns[2]).putShort((short) p.guns[3]).putShort((short) p.guns[4]).putShort((short) p.guns[5]).putShort((short) p.tube2).putShort((short) Math.round(p.fore * 5000)).putShort((short) Math.round(p.rear * 5000)).put((byte) (p.side | p.type << 3)).putShort((short) p.hp).putShort((short) p.air).putShort((short) p.guns[0]).putShort((short) p.tube).putShort((short) p.rack)
                    .put((byte) p.down).putShort((short) p.held).put((byte) p.safe).put((byte) p.noisy).put((byte) Math.min(99, p.downs)).put((byte) (p.item | p.item2 << 4)).putShort((short) p.broken[0]).putShort((short) p.broken[1]).putShort((short) p.broken[2]).putShort((short) p.broken[3]).put((byte) (p.fixing | p.order << 2)).putShort((short) p.orderLeft).putShort(fine(p.orderX)).putShort(fine(p.orderZ)).putShort((short) p.rocket).put((byte) p.item3).put((byte) p.coins)
                    .putShort((short) p.sonar).putShort((short) p.radar).putShort((short) p.armor).putShort((short) p.turbo);
            if (!air()) continue;
            b.put((byte) (p.wish | p.ways << 4)).putShort((short) p.idle);
            for (int i = 0; i < p.ways; i++) b.putShort(fine(p.wayX[i])).putShort(fine(p.wayZ[i]));
        }
        if (air()) {
            int more = (spent[0] ? 64 : 0) | (spent[1] ? 128 : 0);
            for (int s = 0; s < SLOTS; s++) if (flyers[s] != null) more |= 1 << s;
            b.put((byte) more);
            for (Flyer f : flyers) if (f != null) f.write(b);
        }
        b.put((byte) shells.size());
        for (Shell p : shells) b.putShort(fine(p.x)).putShort(fine(p.y)).putShort((short) Math.round(p.vx * 10000)).putShort((short) Math.round(p.vy * 10000)).putShort(fine(p.z)).putShort((short) Math.round(p.vz * 10000)).put((byte) (p.owner | bit(p.side) << 3 | p.kind << 4));
        b.put((byte) torpedoes.size());
        for (Torpedo p : torpedoes) b.putShort(fine(p.x)).putShort(fine(p.y)).putShort(fine(p.goal)).putShort(fine(p.z)).putShort((short) Math.round(p.angle * 5000)).put((byte) (p.owner | bit(p.side) << 3 | (p.sub ? 16 : 0) | (p.light ? 32 : 0) | (p.heavy ? 64 : 0))).putShort((short) p.life);
        b.put((byte) charges.size());
        for (Charge p : charges) b.putShort(fine(p.x)).putShort(fine(p.y)).putShort((short) Math.round(p.vx * 10000)).putShort(fine(p.z)).putShort((short) Math.round(p.vz * 10000)).put((byte) (p.owner | bit(p.side) << 3));
        b.put((byte) mines.size());
        for (Mine p : mines) b.putShort(fine(p.x)).putShort(fine(p.z)).putShort((short) p.life).put((byte) (p.owner | bit(p.side) << 3));
        b.put((byte) fogs.size());
        for (Fog p : fogs) b.putShort(fine(p.x)).putShort(fine(p.z)).putShort((short) p.life).put((byte) p.side);
        b.put((byte) echoes.size());
        for (Echo p : echoes) b.putShort(fine(p.x)).putShort(fine(p.y)).putShort(fine(p.z)).putShort((short) p.life).put((byte) (p.team | p.kind << 3));
        b.put((byte) planes.size());
        for (Plane p : planes) b.putShort(fine(p.x)).putShort(fine(p.z)).put((byte) (p.owner | bit(p.side) << 3)).put((byte) p.load).put((byte) p.wait);
        b.put((byte) missiles.size());
        for (Missile p : missiles) b.putShort(fine(p.x)).putShort(fine(p.y)).putShort(fine(p.z)).putShort((short) Math.round(p.angle * 5000)).put((byte) (p.owner | bit(p.side) << 3 | p.target << 4)).putShort((short) p.life);
        b.put((byte) blasts.size());
        for (Blast p : blasts) b.putShort(fine(p.x)).putShort(fine(p.y)).putShort(fine(p.z)).put((byte) (p.kind | p.age << 3));
    }

    private static boolean sane(float x, float y) { return x > -100 && x < 800 && y > -120 && y < DEPTH + 5; }

    @Override protected boolean read(ByteBuffer b) {
        number = b.getShort();
        clock = b.getShort();
        winner = b.get();
        ending = b.get();
        full = b.getShort();
        if (number < 0 || winner >= SLOTS || full < 1) return false;
        for (int i = 0; i < 2; i++) {
            base[i] = b.getShort();
            battery[i] = b.get();
            if (base[i] < 0 || base[i] > full) return false;
        }
        for (int i = 0; i < RIGS; i++) {
            seized[i] = b.getShort();
            holder[i] = b.get();
            if (Math.abs(seized[i]) > SEIZE || holder[i] < -1 || holder[i] > 1) return false;
        }
        for (int s = 0; s < SLOTS; s++) {
            int flags = b.get();
            if ((flags & 1) == 0) continue;
            Ship p = ships[s] = new Ship();
            p.left = (flags & 2) != 0;
            p.bot = (flags & 4) != 0;
            p.crown = (flags & 8) != 0;
            p.picked = (flags & 16) != 0;
            p.gasp = (flags & 32) != 0;
            p.dir = (flags & 64) != 0 ? 1 : -1;
            p.id = b.getInt();
            p.ack = b.getInt();
            p.wins = b.getShort();
            p.talent = b.get();
            p.losses = b.get();
            p.gift = b.get();
            p.gift2 = b.get();
            p.x = b.getFloat();
            p.y = b.getFloat();
            p.v = b.getFloat();
            p.z = b.getFloat();
            p.angle = b.getFloat();
            for (int i = 1; i < BARRELS; i++) p.guns[i] = b.getShort();
            p.tube2 = b.getShort();
            p.fore = b.getShort() / 5000f;
            p.rear = b.getShort() / 5000f;
            int what = b.get();
            p.side = what & 7;
            p.type = what >> 3 & 3;
            if (p.side > (hunt() ? SLOTS - 1 : 1)) return false;
            p.hp = b.getShort();
            p.air = b.getShort();
            p.guns[0] = b.getShort();
            p.tube = b.getShort();
            p.rack = b.getShort();
            p.down = b.get() & 0xFF;
            p.held = b.getShort();
            p.safe = b.get();
            p.noisy = b.get();
            p.downs = b.get();
            int items = b.get() & 0xFF;
            p.item = items & 15;
            p.item2 = items >> 4;
            for (int i = 0; i < PARTS; i++) p.broken[i] = b.getShort();
            int crew = b.get();
            p.fixing = crew & 3;
            p.order = crew >> 2 & 3;
            p.orderLeft = b.getShort();
            p.orderX = b.getShort() / FINE;
            p.orderZ = b.getShort() / FINE;
            p.rocket = b.getShort();
            p.item3 = b.get();
            p.coins = b.get();
            p.sonar = b.getShort();
            p.radar = b.getShort();
            p.armor = b.getShort();
            p.turbo = b.getShort();
            if (!sane(p.x, p.y) || !(Math.abs(p.v) < 3) || !(Math.abs(p.z) <= SPAN) || !(Math.abs(p.angle) < 4) || p.type >= TYPES && !air() || p.hp < 0 || p.item > ITEMS || p.item2 > ITEMS || p.item3 < 0 || p.item3 > ITEMS || p.coins < 0) return false;
            if (!air()) continue;
            int plan = b.get() & 0xFF;
            p.wish = plan & 15;
            p.ways = plan >> 4;
            p.idle = b.getShort();
            if (p.wish > Flyer.KINDS || p.ways > WAYS) return false;
            for (int i = 0; i < p.ways; i++) {
                p.wayX[i] = b.getShort() / FINE;
                p.wayZ[i] = b.getShort() / FINE;
            }
        }
        if (air()) {
            int more = b.get();
            spent[0] = (more & 64) != 0;
            spent[1] = (more & 128) != 0;
            for (int s = 0; s < SLOTS; s++) if ((more >> s & 1) != 0 && (ships[s] == null || (flyers[s] = Flyer.read(b)) == null)) return false;
        }
        for (int n = b.get(); n > 0; n--) {
            Shell p = new Shell();
            p.x = b.getShort() / FINE;
            p.y = b.getShort() / FINE;
            p.vx = b.getShort() / 10000f;
            p.vy = b.getShort() / 10000f;
            p.z = b.getShort() / FINE;
            p.vz = b.getShort() / 10000f;
            int more = b.get();
            p.owner = more & 7;
            p.side = side(more >> 3, p.owner);
            p.kind = more >> 4 & 7;
            if (!sane(p.x, p.y)) return false;
            shells.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Torpedo p = new Torpedo();
            p.x = b.getShort() / FINE;
            p.y = b.getShort() / FINE;
            p.goal = b.getShort() / FINE;
            p.z = b.getShort() / FINE;
            p.angle = b.getShort() / 5000f;
            int more = b.get();
            p.owner = more & 7;
            p.side = side(more >> 3, p.owner);
            p.sub = (more & 16) != 0;
            p.light = (more & 32) != 0;
            p.heavy = (more & 64) != 0;
            p.life = b.getShort();
            if (!sane(p.x, p.y)) return false;
            torpedoes.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Charge p = new Charge();
            p.x = b.getShort() / FINE;
            p.y = b.getShort() / FINE;
            p.vx = b.getShort() / 10000f;
            p.z = b.getShort() / FINE;
            p.vz = b.getShort() / 10000f;
            int more = b.get();
            p.owner = more & 7;
            p.side = side(more >> 3, p.owner);
            if (!sane(p.x, p.y)) return false;
            charges.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Mine p = new Mine();
            p.x = b.getShort() / FINE;
            p.z = b.getShort() / FINE;
            p.life = b.getShort();
            int more = b.get();
            p.owner = more & 7;
            p.side = side(more >> 3, p.owner);
            mines.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Fog p = new Fog();
            p.x = b.getShort() / FINE;
            p.z = b.getShort() / FINE;
            p.life = b.getShort();
            p.side = Math.min(b.get() & 7, SLOTS - 1);
            fogs.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Echo p = new Echo();
            p.x = b.getShort() / FINE;
            p.y = b.getShort() / FINE;
            p.z = b.getShort() / FINE;
            p.life = b.getShort();
            int more = b.get();
            p.team = more & 7;
            p.kind = more >> 3 & 7;
            if (p.life < 0 || (p.kind & 3) >= TYPES && !air() || p.team >= (hunt() ? SLOTS : 2)) return false;
            echoes.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Plane p = new Plane();
            p.x = b.getShort() / FINE;
            p.z = b.getShort() / FINE;
            int more = b.get();
            p.owner = more & 7;
            p.side = side(more >> 3, p.owner);
            p.load = b.get();
            p.wait = b.get();
            planes.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Missile p = new Missile();
            p.x = b.getShort() / FINE;
            p.y = b.getShort() / FINE;
            p.z = b.getShort() / FINE;
            p.angle = b.getShort() / 5000f;
            int more = b.get();
            p.owner = more & 7;
            p.side = side(more >> 3, p.owner);
            p.target = more >> 4 & 7;
            p.life = b.getShort();
            if (!sane(p.x, p.y) || p.target >= SLOTS) return false;
            missiles.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Blast p = new Blast();
            p.x = b.getShort() / FINE;
            p.y = b.getShort() / FINE;
            p.z = b.getShort() / FINE;
            int more = b.get() & 0xFF;
            p.kind = more & 7;
            p.age = more >> 3;
            blasts.add(p);
        }
        return true;
    }
}
