package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Bogenkampf von der Seite, auf einem Gelaende, das rechts und links ineinander uebergeht.
 * Masse in Feldern, y nach unten; ein Kaempfer ist 1,7 Felder hoch, x und y sind die Mitte seiner Fuesse.
 */
final class Arena extends Game {
    /** Eingabe: Tasten, ab Bit 8 der Winkel (256 = ganze Drehung), ab Bit 16 die Spannung (0 bis 63). */
    static final int LEFT = 1, RIGHT = 2, JUMP = 4, CROUCH = 8, HIT = 16, AIM = 32, SHOOT = 64, SWITCH = 128;
    static final int W = Ground.W, H = Ground.H;
    static final int HEARTS = 3, START_ARROWS = 5, MAX_ARROWS = 9, STUN = 75, SWING = 9, RELOAD = 11, CALM = 40, GUST = 75;
    /** Pfeilarten: Sprengpfeil, Eis, Schrumpfen, drei auf einmal, Ortswechsel, zielsuchend, abprallend. */
    static final int PLAIN = 0, BLAST = 1, ICE = 2, SHRINK = 3, TRIPLE = 4, WARP = 5, SEEK = 6, BOUNCE = 7, KINDS = 8;
    static final int FROZEN = 75, SMALL = 240, MAX_EXTRA = 6, GIFT = 3;
    static final int FLOOD_AT = 120 * RATE, LIGHTS = 3;
    static final float TALL = 1.7f, LOW = 0.95f, HALF = 0.34f;
    private static final float GRAVITY = 0.03f, DROP = 0.0135f, RUN = 0.235f, LEAP = 0.455f;
    private static final int MAX_FLYING = 24, MAX_STUCK = 40, MAX_QUIVERS = 7;

    static final class Fighter extends Seat {
        float x, y, vx, vy;
        int face = 1, hearts = HEARTS, arrows = START_ARROWS;
        int stun, safe, cool, swing, air, angle, power, lights;
        int losses, gift; // Niederlagen in Folge, ausgesuchte Pfeilart
        boolean gloomy() { return losses >= 3; }
        /** Hoechstzahl der Herzen: Pechvoegel haben eins mehr, beim zweiten Mal hintereinander zwei. */
        int most() { return HEARTS + Math.max(0, Math.min(2, losses - 2)); }
        int ice, small, special, extra; // eingefroren, geschrumpft, gewaehlte Art und Zahl der Spezialpfeile
        final int[] stock = new int[KINDS]; // was von den anderen Arten noch da ist
        boolean alive = true, aim, crouch, jumped, bot;
        boolean twice, loaded; // Doppelsprung verbraucht; Spezialpfeil aufgelegt
        boolean spirit() { return !alive && !left; }
        float tall() { return (crouch || stun > 0 ? LOW : TALL) * (small > 0 ? 0.55f : 1); }

        // Nur Computer: gespannter Schuss, Wartezeiten, Weg
        int plan, hold, wait, lost, at, beat;
        int[] route;
        float lostX;
        boolean sees;

        /** Fuer die Wegsuche: alles, was die Bewegung bestimmt. */
        Fighter copy() {
            Fighter f = new Fighter();
            f.x = x;
            f.y = y;
            f.vx = vx;
            f.vy = vy;
            f.face = face;
            f.small = small;
            f.air = air;
            f.crouch = crouch;
            f.jumped = jumped;
            f.talent = talent;
            f.twice = twice;
            return f;
        }
    }

    static final class Arrow {
        float x, y, vx, vy;
        int owner, age, kind, bounces;
        boolean fire;
    }

    /** Steckender Pfeil; step: seitlich in einer Wand, man kann darauf stehen. */
    static final class Stuck {
        float x, y;
        int angle, life, owner;
        boolean step;
    }

    /** Fuer die Anzeige: Explosion oder Einschlag vor kurzem. */
    static final class Blast {
        float x, y;
        int age, kind; // 0 Explosion, 1 Windstoss, 2 Gewicht, 3 Eis, 4 Schrumpfen, 5 Ortswechsel
    }

    final Fighter[] fighters = new Fighter[SLOTS];
    private final byte[] broken = new byte[W * H / 8];
    final List<Arrow> arrows = new ArrayList<>();
    final List<Stuck> stuck = new ArrayList<>();
    final List<float[]> quivers = new ArrayList<>(), lights = new ArrayList<>(); // x, y und beim Koecher die Pfeilart
    final List<int[]> fires = new ArrayList<>(); // Feld, Restzeit
    final List<Blast> blasts = new ArrayList<>();
    int number, barrels, clock, winner = -1, ending;
    byte[] targets = new byte[0]; // Schritte bis zur naechsten Belohnung
    private int[] cutter = new int[0]; // wer das Seil durchtrennt hat, sonst -1
    float[] weights = new float[0]; // Fallhoehe: 0 haengt, darueber gefallen, -1 weg
    private Ground ground = Ground.get(0);

    Ground ground() { return ground; }

    @Override int kind() { return ARENA; }
    @Override Seat[] seats() {
        Seat[] out = new Seat[SLOTS];
        for (int s = 0; s < SLOTS; s++) if (fighters[s] != null && !fighters[s].bot) out[s] = fighters[s];
        return out;
    }
    @Override Seat join(int slot) { return fighters[slot] = new Fighter(); }
    @Override void vacate(int slot) { fighters[slot] = null; }
    @Override void drop(int slot) { fighters[slot].alive = false; }

    private void prepare(int number) {
        this.number = number;
        ground = Ground.get(number);
        targets = new byte[ground.targets.length / 2];
        weights = new float[ground.weights.length / 2];
        java.util.Arrays.fill(cutter = new int[weights.length], -1);
    }

    @Override void newRound(Random random) {
        round++;
        phase = COUNTDOWN;
        timer = 3 * RATE;
        clock = ending = 0;
        int king = winner;
        winner = -1;
        prepare(random.nextInt(30000));
        java.util.Arrays.fill(broken, (byte) 0);
        arrows.clear();
        stuck.clear();
        quivers.clear();
        lights.clear();
        fires.clear();
        blasts.clear();
        barrels = (1 << ground.barrels.length / 2) - 1;
        for (int i = 0; i < ground.quivers.length && quivers.size() < MAX_QUIVERS; i += 2) quivers.add(new float[] {ground.quivers[i], ground.quivers[i + 1], i % 4 == 0 ? 1 + random.nextInt(KINDS - 1) : PLAIN});
        int humans = 0;
        for (Fighter f : fighters) if (f != null && !f.bot) humans++;
        // Allein: zwei Computergegner, damit man auch als Geist zurueckkommen kann
        int bots = 0;
        for (int s = 0; s < SLOTS; s++) {
            if (fighters[s] != null && fighters[s].bot && (humans > 1 || ++bots > 2)) fighters[s] = null;
        }
        for (int s = 0; s < SLOTS && humans == 1 && bots < 2; s++)
            if (fighters[s] == null) {
                (fighters[s] = new Fighter()).bot = true;
                bots++;
            }
        int turn = random.nextInt(SLOTS);
        for (int s = 0; s < SLOTS; s++) {
            Fighter old = fighters[s];
            if (old == null) continue;
            Fighter f = fighters[s] = new Fighter();
            f.id = old.id;
            f.ack = old.ack;
            f.wins = old.wins;
            f.crown = s == king;
            f.talent = old.talent;
            f.bot = old.bot;
            f.losses = old.losses;
            f.hearts = f.most();
            if (old.gift != PLAIN) {
                f.special = old.gift;
                f.extra = GIFT;
                f.loaded = true;
            }
            f.x = ((s * 5 + turn) % SLOTS) * (W / SLOTS) + 1.5f; // jeder an einem anderen Bauteil
            f.y = 6;
            while (f.y < H - 3 && !solid(f.x, f.y + 0.1f)) f.y++; // schon am Boden, Fuesse auf der Feldkante
            f.y = (float) Math.floor(f.y + 0.1f);
        }
    }

    /** Wer dreimal in Folge verloren hat, sucht sich eine Pfeilart fuer den naechsten Kampf aus. */
    @Override int picks(int slot) {
        Fighter f = slot < 0 ? null : fighters[slot];
        return phase != END || f == null || f.left || slot == winner || !f.gloomy() ? 0 : 1;
    }

    @Override void pick(int slot, int choice) {
        if (picks(slot) > 0 && choice >= 0 && choice < KINDS) fighters[slot].gift = choice;
    }

    boolean picking() {
        for (int s = 0; s < SLOTS; s++) if (picks(s) > 0 && fighters[s].gift == PLAIN) return true;
        return false;
    }

    /** Alle haben gewaehlt; ohne Auswahl laeuft die uebliche Zeit ab. */
    @Override boolean hurry() {
        for (int s = 0; s < SLOTS; s++) if (picks(s) > 0) return !picking();
        return false;
    }

    int alive() {
        int n = 0;
        for (Fighter f : fighters) if (f != null && f.alive) n++;
        return n;
    }

    // ---- Gelaende ----

    static int index(int cx, int cy) { return cy * W + Math.floorMod(cx, W); }

    int tile(int cx, int cy) {
        if (cy < 0) return Ground.AIR;
        if (cy >= H) return Ground.STONE;
        int i = index(cx, cy);
        return (broken[i >> 3] >> (i & 7) & 1) != 0 ? Ground.AIR : ground.tile(i);
    }

    private static int floor(float v) { return (int) Math.floor(v); }

    private static boolean full(int tile) { return tile != Ground.AIR && tile != Ground.WOOD; }

    private boolean solid(float x, float y) { return tile(floor(x), floor(y)) != Ground.AIR; }

    void smash(int cx, int cy) {
        if (cy < 0 || cy >= H || !Ground.soft(tile(cx, cy))) return;
        int i = index(cx, cy);
        broken[i >> 3] |= 1 << (i & 7);
    }

    boolean smashed(int i) { return (broken[i >> 3] >> (i & 7) & 1) != 0; }

    /** Wasserstand als y; H + 1, solange nichts steigt. */
    float flood() { return clock < FLOOD_AT ? H + 1 : H + 1 - (clock - FLOOD_AT) / (float) RATE * 0.55f; }

    // ---- Bewegung, auf jedem Geraet gleich ----

    private boolean blocked(float x, float y, float tall) {
        for (float dy = 0.02f; ; dy += 0.8f) { // von den Fuessen bis zum Kopf
            float at = Math.min(dy, tall - 0.02f);
            if (full(tile(floor(x - HALF), floor(y - at))) || full(tile(floor(x + HALF), floor(y - at)))) return true;
            if (at >= tall - 0.02f) return false;
        }
    }

    /** Hoehe der naechsten Trittflaeche zwischen from und to, sonst NaN. through: durch Stege und Pfeile hindurch. */
    private float landing(float x, float from, float to, boolean through) {
        for (int cy = floor(from + 0.001f); cy <= floor(to); cy++) {
            if (cy < from - 0.025f) continue; // so viel laesst blocked durchgehen; sonst saenke man in die Kante ein
            int a = tile(floor(x - HALF), cy), b = tile(floor(x + HALF), cy);
            if (full(a) || full(b) || !through && (a == Ground.WOOD || b == Ground.WOOD)) {
                float best = cy;
                return through ? best : Math.min(best, step(x, from, to, best));
            }
        }
        if (through) return Float.NaN;
        float s = step(x, from, to, Float.MAX_VALUE);
        return s == Float.MAX_VALUE ? Float.NaN : s;
    }

    private float step(float x, float from, float to, float best) {
        for (Stuck p : stuck)
            if (p.step && p.y >= from - 0.001f && p.y <= to && Math.abs(Ground.delta(x, tail(p))) < 0.62f + HALF) best = Math.min(best, p.y);
        return best;
    }

    /** Mitte des Schafts, der aus der Wand ragt. */
    private static float tail(Stuck p) { return p.x - (float) StrictMath.cos(p.angle * Math.PI / 128) * 0.5f; }

    void walk(Fighter f, int input) {
        if (f.safe > 0) f.safe--;
        if (f.cool > 0) f.cool--;
        if (f.swing > 0) f.swing--;
        if (f.small > 1 || f.small == 1 && !blocked(f.x, f.y, TALL)) f.small--; // in einem engen Loch bleibt man klein
        if (!f.alive) {
            float dx = ((input & RIGHT) != 0 ? 1 : 0) - ((input & LEFT) != 0 ? 1 : 0), dy = ((input & CROUCH) != 0 ? 1 : 0) - ((input & JUMP) != 0 ? 1 : 0);
            if (dx != 0) f.face = dx > 0 ? 1 : -1;
            f.vx += (dx * 0.27f - f.vx) * 0.2f;
            f.vy += (dy * 0.24f - f.vy) * 0.2f;
            f.x = Ground.wrap(f.x + f.vx);
            f.y = Math.max(2, Math.min(H - 1, f.y + f.vy));
            f.aim = false;
            return;
        }
        boolean stunned = f.stun > 0 || f.ice > 0;
        if (stunned) {
            if (f.stun > 0) f.stun--;
            if (f.ice > 0) f.ice--;
            input = 0;
        }
        if (f.extra == 0) { // aufgebraucht: die naechste Art liegt bereit
            f.loaded = false;
            take(f, 0);
        }
        if ((input & SWITCH) != 0 && f.extra > 0) {
            if (!f.loaded) f.loaded = true;
            else if (!take(f, f.special)) {
                f.loaded = false;
                take(f, 0);
            }
        }
        if (f.extra == 0) f.loaded = false;
        else if (f.arrows == 0) f.loaded = true;
        f.aim = (input & AIM) != 0 && ammo(f) > 0;
        if ((input & (AIM | SHOOT)) != 0) {
            f.angle = input >> 8 & 255;
            f.power = input >> 16 & 63;
        }
        boolean down = (input & CROUCH) != 0, grounded = f.air == 0;
        if (down) f.crouch = true;
        else if (f.crouch && !blocked(f.x, f.y, f.small > 0 ? TALL * 0.55f : TALL)) f.crouch = false; // unter niedriger Decke bleibt man gebueckt
        float run = f.talent == World.RUNNER ? RUN * 1.5f : RUN, want = ((input & RIGHT) != 0 ? run : 0) - ((input & LEFT) != 0 ? run : 0);
        if (want != 0) f.face = want > 0 ? 1 : -1;
        if (f.aim) f.face = f.angle < 64 || f.angle > 192 ? 1 : -1;
        if (f.crouch) want *= 0.45f;
        else if (f.aim) want *= 0.6f;
        f.vx += (want - f.vx) * (grounded ? 0.35f : stunned ? 0.02f : 0.14f);
        if (Math.abs(f.vx) < 0.002f) f.vx = 0;

        // Springen: kurz nach der Kante geht es noch, laenger druecken springt hoeher
        boolean jump = (input & JUMP) != 0;
        boolean through = false;
        if (jump && !f.jumped && f.air < 4) {
            if (down && onWood(f)) through = true;
            else f.vy = -LEAP;
            f.air = 4;
            f.jumped = true;
        } else if (jump && !f.jumped && !f.twice) { // in der Luft noch einmal
            f.vy = -LEAP;
            f.air = 5;
            f.jumped = f.twice = true;
        }
        if (!jump) f.jumped = false;
        boolean hover = f.talent == World.PHASER && !grounded && !stunned;
        if (!hover && !jump && f.vy < -0.2f && f.vy > -LEAP - 0.01f) f.vy *= 0.8f;
        if (hover && f.vy > -0.3f) { // fliegt: hoch steigt, runter sinkt, sonst schwebt er fast
            float lift = jump ? -0.26f : down ? 0.4f : 0.03f;
            f.vy += (lift - f.vy) * 0.2f;
            if (f.y < 3) f.vy = Math.max(0, f.vy);
        } else f.vy = Math.min(0.62f, f.vy + GRAVITY);

        float nx = f.x + f.vx;
        if (blocked(nx, f.y, f.tall())) {
            if (!blocked(nx, f.y - 0.55f, f.tall()) && grounded) f.y -= 0.55f; // kleine Kanten nimmt man mit
            else {
                f.vx = 0;
                nx = f.x;
            }
        }
        f.x = Ground.wrap(nx);
        if (f.vy >= 0) {
            float from = through ? f.y + 0.3f : f.y, land = landing(f.x, from, from + f.vy, through);
            if (Float.isNaN(land)) {
                f.y = from + f.vy;
                if (f.air < 100) f.air++;
            } else {
                f.y = land;
                f.air = 0;
                f.twice = false;
                f.vy = 0;
                if (tile(floor(f.x), floor(land)) == Ground.SPRING) {
                    f.vy = -0.82f;
                    f.air = 5;
                }
            }
        } else {
            if (blocked(f.x, f.y + f.vy, f.tall())) f.vy = 0;
            else f.y += f.vy;
            if (f.air < 100) f.air++;
        }
        if (f.y > H - 0.5f) f.y = H - 2;
    }

    private boolean onWood(Fighter f) {
        int cy = floor(f.y + 0.05f), a = tile(floor(f.x - HALF), cy), b = tile(floor(f.x + HALF), cy);
        return !full(a) && !full(b);
    }

    @Override void predict(int slot, int input) { walk(fighters[slot], input); }

    // ---- Schiessen und Schlagen ----

    static float speed(int power) { return 0.24f + power / 63f * 0.54f; }

    /** Nimmt die naechste vorhandene Art nach dieser zur Hand; false, wenn keine mehr kommt. */
    private static boolean take(Fighter f, int after) {
        for (int k = after + 1; k < KINDS; k++) {
            if (k == f.special ? f.extra == 0 : f.stock[k] == 0) continue;
            if (k == f.special) return true;
            f.stock[f.special] = f.extra;
            f.special = k;
            f.extra = f.stock[k];
            f.stock[k] = 0;
            return true;
        }
        return false;
    }

    /** So viele hat er von dieser besonderen Art. */
    static int count(Fighter f, int kind) { return kind == f.special ? f.extra : f.stock[kind]; }

    static int specials(Fighter f) {
        int n = 0;
        for (int k = 1; k < KINDS; k++) n += count(f, k);
        return n;
    }

    /** Alle Pfeile zusammen. */
    static int ammo(Fighter f) { return f.arrows + specials(f); }

    /** Womit er ohne Spezialpfeil schiesst; manche haben davon unendlich viele. */
    static int plain(Fighter f) { return f.talent == World.ARCHER ? TRIPLE : f.talent == World.SEEKER ? SEEK : PLAIN; }

    /** Hier verlaesst ein Pfeil den Bogen. */
    static Arrow nock(Fighter f, int angle, int power) {
        Arrow a = new Arrow();
        a.kind = f.loaded && f.extra > 0 ? f.special : plain(f);
        double r = angle * Math.PI / 128;
        a.vx = (float) StrictMath.cos(r) * speed(power);
        a.vy = (float) StrictMath.sin(r) * speed(power);
        a.x = Ground.wrap(f.x + (float) StrictMath.cos(r) * 0.5f);
        a.y = f.y - f.tall() * 0.62f + (float) StrictMath.sin(r) * 0.5f;
        return a;
    }

    /** Fliegt einen Schritt; liefert true, wenn der Pfeil in etwas Festem steckt. Fuer die Vorschau ebenso benutzt. */
    boolean fly(Arrow a) {
        float px = a.x, py = a.y;
        a.vy += DROP;
        int parts = 1 + (int) (Math.max(Math.abs(a.vx), Math.abs(a.vy)) / 0.18f);
        for (int i = 0; i < parts; i++) {
            px = a.x;
            py = a.y;
            a.x = Ground.wrap(a.x + a.vx / parts);
            a.y += a.vy / parts;
            if (solid(a.x, a.y)) {
                if (a.kind == BOUNCE && a.bounces < 5) {
                    boolean across = solid(a.x, py), along = solid(px, a.y);
                    if (across || !along) a.vx *= -0.88f;
                    if (along || !across) a.vy *= -0.88f;
                    a.bounces++;
                    a.x = px;
                    a.y = py;
                    return false;
                }
                side = tile(floor(px), floor(a.y)) == Ground.AIR && full(tile(floor(a.x), floor(a.y)));
                return true;
            }
            if (touch != null && touch.at(a)) return false;
        }
        return a.y > H + 2 || a.y < -30;
    }

    private interface Touch { boolean at(Arrow a); }
    private Touch touch;
    private boolean side; // letzter Einschlag seitlich in eine Wand

    @Override void apply(int slot, int input) {
        Fighter f = fighters[slot];
        if (phase == COUNTDOWN || f == null || f.left) return;
        boolean could = f.alive && f.stun == 0 && f.ice == 0;
        walk(f, input);
        if (phase != PLAY) return;
        if (!f.alive) {
            if ((input & HIT) != 0 && f.cool == 0) gust(f);
            return;
        }
        if (!could) return;
        if ((input & SHOOT) != 0 && ammo(f) > 0 && f.cool == 0 && f.power > 3 && arrows.size() < MAX_FLYING - 2) {
            int kind = nock(f, f.angle, f.power).kind;
            for (int side = kind == TRIPLE ? -1 : 0; side <= (kind == TRIPLE ? 1 : 0); side++) {
                Arrow a = nock(f, f.angle + side * 7, f.power);
                a.owner = slot;
                arrows.add(a);
            }
            if (f.loaded && f.extra > 0) f.extra--;
            else if (plain(f) == PLAIN) f.arrows--;
            f.cool = RELOAD;
        }
        if ((input & HIT) != 0 && f.swing == 0 && f.cool == 0) strike(slot);
    }

    /** Schlag mit dem Bogen: betaeubt Gegner, wirft Pfeile zurueck, bricht Mauern und oeffnet Faesser. */
    private void strike(int slot) {
        Fighter f = fighters[slot];
        f.swing = SWING;
        f.cool = 14;
        float cx = f.x + f.face * 0.9f, cy = f.y - f.tall() * 0.55f;
        for (int s = 0; s < SLOTS; s++) {
            Fighter o = fighters[s];
            if (s == slot || o == null || !o.alive || o.safe > 0 || o.stun > 0) continue;
            if (Math.abs(Ground.delta(cx, o.x)) < 1.15f && Math.abs(o.y - o.tall() / 2 - cy) < 1.3f) {
                if (o.ice > 0) { // Eisblock zerschlagen
                    hurt(o, 1, f.face * 0.3f, slot);
                    continue;
                }
                o.stun = STUN;
                o.aim = false;
                o.vx = f.face * 0.28f;
                o.vy = -0.18f;
                o.air = 5;
            }
        }
        for (Arrow a : arrows)
            if (Math.abs(Ground.delta(cx, a.x)) < 1.4f && Math.abs(a.y - cy) < 1.4f && a.owner != slot) {
                a.vx = f.face * Math.abs(a.vx);
                a.vy = -0.1f;
                a.owner = slot;
                a.age = 0;
            }
        for (int i = 0; i < ground.barrels.length / 2; i++)
            if ((barrels >> i & 1) != 0 && near(cx, cy, ground.barrels[2 * i], ground.barrels[2 * i + 1], 1.1f)) {
                explodeBarrel(i, slot);
                return;
            }
        // Das erste zerbrechliche Feld vor einem, von oben nach unten
        int column = floor(f.x + f.face * (HALF + 0.35f));
        for (int row = floor(f.y - f.tall() + 0.1f); row <= floor(f.y - 0.1f); row++)
            if (tile(column, row) == Ground.BRICK) {
                smash(column, row);
                return;
            }
    }

    /** Windstoss eines Geists: wirft Lebende und Pfeile weg und blaest Feuer aus. */
    private void gust(Fighter f) {
        f.cool = GUST;
        blast(f.x, f.y - 0.8f, 1);
        for (Fighter o : fighters) {
            if (o == null || !o.alive || !near(f.x, f.y - 0.8f, o.x, o.y - 0.8f, 3)) continue;
            float d = Ground.delta(f.x, o.x);
            o.vx = (d >= 0 ? 1 : -1) * 0.5f;
            o.vy = -0.33f;
            o.air = 5;
        }
        for (Arrow a : arrows) if (near(f.x, f.y - 0.8f, a.x, a.y, 3)) a.vx = -a.vx;
        fires.removeIf(p -> near(f.x, f.y - 0.8f, p[0] % W + 0.5f, p[0] / W + 0.5f, 3));
    }

    private static boolean near(float x, float y, float x2, float y2, float r) {
        float dx = Ground.delta(x, x2), dy = y2 - y;
        return dx * dx + dy * dy < r * r;
    }

    private void blast(float x, float y, int kind) {
        if (blasts.size() >= 8) blasts.remove(0);
        Blast b = new Blast();
        b.x = x;
        b.y = y;
        b.kind = kind;
        blasts.add(b);
    }

    /** by ist, wer getroffen hat, oder -1. Er bekommt ein Herz zurueck, fuers Ausschalten alle. */
    private void hurt(Fighter f, int damage, float push, int by) {
        if (!f.alive || f.safe > 0) return;
        f.hearts -= damage;
        Fighter winner = by < 0 ? null : fighters[by];
        if (winner != null && winner != f && winner.alive) winner.hearts = f.hearts <= 0 ? winner.most() : Math.min(winner.most(), winner.hearts + 1);
        f.safe = CALM;
        f.ice = 0;
        f.vx = push;
        f.vy = Math.min(f.vy, -0.2f);
        f.air = 5;
        if (f.hearts > 0) return;
        f.hearts = 0;
        f.alive = f.aim = f.crouch = false;
        f.stun = f.lights = f.small = f.extra = 0;
        java.util.Arrays.fill(f.stock, 0);
        f.cool = 30;
        // Die Pfeile des Ausgeschiedenen bleiben liegen
        if (f.arrows > 0 && quivers.size() < MAX_QUIVERS) quivers.add(new float[] {f.x, f.y - 0.5f, PLAIN});
        f.arrows = 0;
    }

    private void explodeBarrel(int i, int by) {
        barrels &= ~(1 << i);
        explode(ground.barrels[2 * i], ground.barrels[2 * i + 1], 2.7f, 2, by);
    }

    private void explode(float x, float y, float r, int damage, int by) {
        blast(x, y, 0);
        for (int cy = floor(y - r); cy <= floor(y + r); cy++)
            for (int cx = floor(x - r); cx <= floor(x + r); cx++) {
                float dx = cx + 0.5f - x, dy = cy + 0.5f - y;
                if (dx * dx + dy * dy < r * r) smash(cx, cy);
            }
        for (Fighter f : fighters)
            if (f != null && f.alive && near(x, y, f.x, f.y - 0.8f, r + 0.6f)) hurt(f, damage, (Ground.delta(x, f.x) >= 0 ? 1 : -1) * 0.4f, by);
        for (int i = 0; i < weights.length; i++)
            if (weights[i] == 0 && near(x, y, ground.weights[2 * i], ground.weights[2 * i + 1], r + 0.5f)) {
                weights[i] = 0.01f;
                cutter[i] = by;
            }
        for (int i = 0; i < ground.barrels.length / 2; i++) // Kettenreaktion
            if ((barrels >> i & 1) != 0 && near(x, y, ground.barrels[2 * i], ground.barrels[2 * i + 1], r + 0.8f)) explodeBarrel(i, by);
    }

    private void ignite(int cx, int cy) {
        if (tile(cx, cy) != Ground.WOOD || fires.size() >= 40) return;
        int i = index(cx, cy);
        for (int[] f : fires) if (f[0] == i) return;
        fires.add(new int[] {i, 70});
    }

    /** Trifft der Pfeil hier etwas ausser dem Gelaende? Dann ist er verbraucht. */
    private boolean meets(Arrow a) {
        for (int i = 0; i < ground.torches.length && !a.fire; i += 2)
            if (near(a.x, a.y, ground.torches[i], ground.torches[i + 1], 0.7f)) a.fire = true;
        for (int s = 0; s < SLOTS; s++) {
            Fighter f = fighters[s];
            if (f == null || !f.alive || s == a.owner && a.age < 8) continue;
            float up = f.y - a.y;
            if (Math.abs(Ground.delta(f.x, a.x)) > HALF + 0.12f || up < 0 || up > f.tall()) continue;
            if (f.safe > 0) continue;
            a.age = 9999;
            if (a.kind == SHRINK || a.kind == WARP) {
                Fighter by = fighters[a.owner];
                if (a.kind == SHRINK) shrink(f);
                else if (by != null && by != f && by.alive) swap(by, f);
                return true;
            }
            boolean head = f.tall() == TALL && up > TALL - 0.5f;
            hurt(f, head || a.kind == BLAST ? 2 : 1, Math.signum(a.vx) * 0.22f, a.owner);
            if (a.kind == BLAST) explode(a.x, a.y, 1.8f, 1, a.owner);
            if (a.kind == ICE) freeze(f);
            return true;
        }
        for (int i = 0; i < ground.barrels.length / 2; i++)
            if ((barrels >> i & 1) != 0 && near(a.x, a.y, ground.barrels[2 * i], ground.barrels[2 * i + 1], 0.6f)) {
                explodeBarrel(i, a.owner);
                a.age = 9999;
                return true;
            }
        for (int i = 0; i < targets.length; i++)
            if (targets[i] == 0 && near(a.x, a.y, ground.targets[2 * i], ground.targets[2 * i + 1], 0.6f)) {
                targets[i] = 120; // zaehlt nur jeden dritten Schritt
                if (quivers.size() < MAX_QUIVERS) quivers.add(new float[] {ground.targets[2 * i], ground.targets[2 * i + 1], 1 + (tick + i) % (KINDS - 1)});
                a.age = 9999;
                return true;
            }
        for (int i = 0; i < weights.length; i++) {
            float wx = ground.weights[2 * i], wy = ground.weights[2 * i + 1];
            if (weights[i] == 0 && Math.abs(Ground.delta(wx, a.x)) < 0.22f && a.y > ground.anchors[i] && a.y < wy) { // Seil durchtrennt
                weights[i] = 0.01f;
                cutter[i] = a.owner;
            }
        }
        for (int i = lights.size() - 1; i >= 0; i--)
            if (near(a.x, a.y, lights.get(i)[0], lights.get(i)[1], 0.6f)) lights.remove(i);
        return false;
    }

    private void freeze(Fighter f) {
        if (!f.alive) return;
        f.ice = FROZEN;
        f.aim = false;
        blast(f.x, f.y - 0.8f, 3);
    }

    private void shrink(Fighter f) {
        if (!f.alive) return;
        f.small = SMALL;
        blast(f.x, f.y - 0.6f, 4);
    }

    private void swap(Fighter f, Fighter o) {
        blast(f.x, f.y - 0.8f, 5);
        blast(o.x, o.y - 0.8f, 5);
        float x = f.x, y = f.y;
        f.x = o.x;
        f.y = o.y;
        o.x = x;
        o.y = y;
        f.vx = f.vy = o.vx = o.vy = 0;
        f.air = o.air = 5;
    }

    /** Ein Spezialpfeil schlaegt im Gelaende ein; true, wenn er dabei verbraucht ist. */
    private boolean lands(Arrow a, float fromX, float fromY) {
        switch (a.kind) {
            case BLAST:
                explode(a.x, a.y, 1.8f, 1, a.owner);
                return true;
            case ICE:
            case SHRINK:
                blast(fromX, fromY, a.kind == ICE ? 3 : 4);
                for (Fighter f : fighters)
                    if (f != null && f.alive && f.safe == 0 && near(fromX, fromY, f.x, f.y - 0.6f, 1.4f)) {
                        if (a.kind == ICE) freeze(f);
                        else shrink(f);
                    }
                return true;
            case WARP:
                Fighter f = fighters[a.owner];
                if (f == null || !f.alive) return true;
                for (int i = 0; i < 24; i++) { // freier Platz neben dem Einschlag, zuerst zurueck zum Schuetzen hin
                    float x = Ground.wrap(fromX - Math.signum(a.vx) * (i % 4) * 0.35f), y = fromY + (i / 4 % 2 == 0 ? 0 : 1) * f.tall() - i / 8 * 0.6f;
                    if (y < 2 || y > H - 2 || blocked(x, y, f.tall())) continue;
                    blast(f.x, f.y - 0.8f, 5);
                    f.x = x;
                    f.y = y;
                    f.vx = f.vy = 0;
                    f.air = 5;
                    f.twice = false;
                    blast(x, y - 0.8f, 5);
                    break;
                }
                return true;
            default:
                return false;
        }
    }

    /** Zielsuchender Pfeil dreht auf den naechsten Gegner zu. */
    private void seek(Arrow a) {
        Fighter aim = null;
        float best = 15;
        for (int s = 0; s < SLOTS; s++) {
            Fighter f = fighters[s];
            if (f == null || !f.alive || s == a.owner) continue;
            float d = Math.abs(Ground.delta(a.x, f.x)) + Math.abs(f.y - 0.8f - a.y);
            if (d >= best) continue;
            best = d;
            aim = f;
        }
        if (aim == null || a.age < 6) return;
        float dx = Ground.delta(a.x, aim.x), dy = aim.y - aim.tall() / 2 - a.y, d = Math.max(0.1f, (float) Math.sqrt(dx * dx + dy * dy));
        a.vx += (dx / d * 0.42f - a.vx) * 0.13f;
        a.vy += (dy / d * 0.42f - a.vy) * 0.13f - DROP;
    }

    // ---- Alles, was von selbst geschieht ----

    @Override void advance(Random random) {
        tick++;
        if (timer > 0) timer--;
        if (phase == COUNTDOWN) {
            if (timer == 0) phase = PLAY;
            return;
        }
        for (int s = 0; s < SLOTS; s++) if (fighters[s] != null && fighters[s].bot) apply(s, Archer.think(this, s, random));
        for (Blast b : blasts) b.age++;
        blasts.removeIf(b -> b.age > 14);

        touch = this::meets;
        for (int i = arrows.size() - 1; i >= 0; i--) {
            Arrow a = arrows.get(i);
            a.age++;
            if (a.kind == SEEK && a.age < 100) seek(a);
            boolean stuckNow = fly(a);
            if (a.age < 9000 && !stuckNow) continue;
            arrows.remove(i);
            if (a.age >= 9000 || a.y > H || a.y < -20) continue;
            int parts = 1 + (int) (Math.max(Math.abs(a.vx), Math.abs(a.vy)) / 0.18f);
            if (lands(a, Ground.wrap(a.x - a.vx / parts), a.y - a.vy / parts)) continue; // letzte freie Stelle vor dem Einschlag
            int cx = floor(a.x), cy = floor(a.y);
            if (a.fire && tile(cx, cy) == Ground.WOOD) {
                ignite(cx, cy);
                continue;
            }
            Stuck p = new Stuck();
            p.x = Math.round(a.x * 256) / 256f; // so genau wird uebertragen
            p.y = Math.round(a.y * 256) / 256f;
            p.angle = Math.floorMod((int) Math.round(StrictMath.atan2(a.vy, a.vx) * 128 / Math.PI), 256);
            p.owner = a.owner;
            p.step = side;
            p.life = (side ? 30 : 25) * RATE;
            if (stuck.size() >= MAX_STUCK) stuck.remove(0);
            stuck.add(p);
        }
        touch = null;

        burn(random);
        fallWeights();
        for (int i = 0; i < ground.barrels.length / 2; i++) // Boden weggesprengt: Fass geht hoch
            if ((barrels >> i & 1) != 0 && tick % 8 == 0 && tile(floor(ground.barrels[2 * i]), floor(ground.barrels[2 * i + 1]) + 1) == Ground.AIR) explodeBarrel(i, -1);
        if (tick % 3 == 0) for (int i = 0; i < targets.length; i++) if (targets[i] > 0) targets[i]--;
        for (int i = stuck.size() - 1; i >= 0; i--) {
            Stuck p = stuck.get(i);
            if (--p.life <= 0 || !solid(p.x, p.y)) stuck.remove(i);
        }
        for (float[] q : quivers) if (!solid(q[0], q[1] + 0.35f) && q[1] < H - 1) q[1] += 0.12f;
        if (tick % (7 * RATE) == 0 && quivers.size() < 5) quivers.add(new float[] {random.nextInt(W) + 0.5f, 1, random.nextInt(5) < 3 ? 1 + random.nextInt(KINDS - 1) : PLAIN});
        collect();
        spirits(random);
        if (phase != PLAY) return;
        clock++;
        float water = flood();
        for (Fighter f : fighters) if (f != null && f.alive && f.y - 0.6f > water && clock % 30 == 0) hurt(f, 1, 0, -1);
        if (alive() > 1) ending = 0;
        else if (++ending > RATE) {
            phase = END;
            timer = 7 * RATE;
            for (int s = 0; s < SLOTS; s++)
                if (fighters[s] != null && fighters[s].alive) {
                    winner = s;
                    fighters[s].wins++;
                }
            for (int s = 0; s < SLOTS; s++) {
                Fighter f = fighters[s];
                if (f == null) continue;
                if (winner >= 0) f.losses = s == winner ? 0 : Math.min(99, f.losses + 1); // unentschieden zaehlt nicht
                if (f.bot) pick(s, 1 + random.nextInt(KINDS - 1));
            }
            if (picking()) timer = 18 * RATE; // Zeit zum Aussuchen
        }
    }

    private void burn(Random random) {
        for (int i = fires.size() - 1; i >= 0; i--) {
            int[] f = fires.get(i);
            int cx = f[0] % W, cy = f[0] / W;
            if (--f[1] == 40) for (int d = -1; d <= 1; d += 2) if (random.nextInt(10) < 7) ignite(cx + d, cy);
            for (Fighter o : fighters) if (o != null && o.alive && near(cx + 0.5f, cy - 0.2f, o.x, o.y - 0.3f, 0.8f)) hurt(o, 1, 0, -1);
            if (f[1] > 0) continue;
            smash(cx, cy);
            fires.remove(f);
        }
    }

    private void fallWeights() {
        for (int i = 0; i < weights.length; i++) {
            if (weights[i] == 0) { // haelt die Decke noch?
                if (tick % 8 == 0 && tile(floor(ground.weights[2 * i]), floor(ground.anchors[i]) - 1) == Ground.AIR) weights[i] = 0.01f;
                continue;
            }
            if (weights[i] < 0) continue;
            weights[i] += 0.12f + weights[i] * 0.09f;
            float x = ground.weights[2 * i], y = ground.weights[2 * i + 1] + weights[i];
            for (Fighter f : fighters)
                if (f != null && f.alive && Math.abs(Ground.delta(x, f.x)) < 1 && y > f.y - f.tall() - 0.3f && y < f.y + 0.4f) hurt(f, 2, Ground.delta(x, f.x) >= 0 ? 0.25f : -0.25f, cutter[i]);
            if (!solid(x, y + 0.6f) && y < H - 1) continue;
            weights[i] = -1;
            blast(x, y, 2);
            for (int cx = floor(x - 0.9f); cx <= floor(x + 0.9f); cx++) for (int cy = floor(y); cy <= floor(y + 1.2f); cy++) smash(cx, cy);
        }
    }

    private void collect() {
        for (Fighter f : fighters) {
            if (f == null || !f.alive || f.stun > 0 || f.ice > 0) continue;
            for (int i = quivers.size() - 1; i >= 0; i--)
                if (near(f.x, f.y - 0.6f, quivers.get(i)[0], quivers.get(i)[1], 1.1f)) {
                    int kind = (int) quivers.get(i)[2];
                    if (kind == PLAIN ? f.arrows >= MAX_ARROWS || plain(f) != PLAIN : count(f, kind) >= MAX_EXTRA) continue;
                    quivers.remove(i);
                    if (kind == PLAIN) f.arrows = Math.min(MAX_ARROWS, f.arrows + 3);
                    else if (kind == f.special || specials(f) == 0) {
                        f.special = kind;
                        f.extra = Math.min(MAX_EXTRA, f.extra + 2);
                        f.loaded = true;
                    } else f.stock[kind] = Math.min(MAX_EXTRA, f.stock[kind] + 2); // die gewaehlte Art bleibt aufgelegt
                }
            for (int i = stuck.size() - 1; i >= 0 && f.arrows < MAX_ARROWS && (plain(f) == PLAIN || f.crouch); i--) {
                Stuck p = stuck.get(i);
                // Stufen nimmt man nur gebueckt mit, sonst zoege man sich die Treppe selbst weg
                if (p.step && !f.crouch || !near(f.x, f.y - 0.4f, p.step ? tail(p) : p.x, p.y, 0.95f)) continue;
                stuck.remove(i);
                if (plain(f) == PLAIN) f.arrows++;
            }
        }
    }

    /** Geister sammeln drei Lichter und kehren zurueck; Lebende koennen die Lichter ausloeschen. */
    private void spirits(Random random) {
        boolean any = false;
        for (Fighter f : fighters) any |= f != null && f.spirit();
        if (!any || clock >= FLOOD_AT || phase != PLAY) {
            lights.clear();
            return;
        }
        if (lights.size() < 4 && tick % 50 == 0)
            for (int attempt = 0; attempt < 20; attempt++) {
                float x = random.nextInt(W) + 0.5f, y = 9 + random.nextInt(14) + 0.5f;
                if (solid(x, y)) continue;
                lights.add(new float[] {x, y});
                break;
            }
        for (int i = lights.size() - 1; i >= 0; i--) {
            float[] l = lights.get(i);
            for (Fighter f : fighters) {
                if (f == null || f.left || !near(f.x, f.y - 0.8f, l[0], l[1], 1.1f)) continue;
                lights.remove(i);
                if (!f.alive && ++f.lights >= LIGHTS) revive(f);
                break;
            }
        }
    }

    private void revive(Fighter f) {
        for (float up = 0; up < H; up += 0.5f) { // nicht in einer Wand aufwachen
            if (f.y - up < 2) break;
            if (blocked(f.x, f.y - up, TALL)) continue;
            f.y -= up;
            break;
        }
        if (blocked(f.x, f.y, TALL)) f.y = 3;
        f.alive = true;
        f.hearts = 2;
        f.arrows = 3;
        f.lights = 0;
        f.safe = 2 * RATE;
        f.air = 5;
        f.vx = f.vy = 0;
    }

    // ---- Uebertragung ----

    private static short fine(float v) { return (short) Math.round(v * 256); }

    @Override protected void write(ByteBuffer b) {
        b.putShort((short) number).putShort((short) barrels).putShort((short) clock).put((byte) winner).put((byte) ending);
        for (Fighter f : fighters) {
            b.put((byte) (f == null ? 0 : 1 | (f.alive ? 2 : 0) | (f.left ? 4 : 0) | (f.aim ? 8 : 0) | (f.crouch ? 16 : 0) | (f.jumped ? 32 : 0) | (f.bot ? 64 : 0) | (f.twice ? 128 : 0)));
            if (f == null) continue;
            b.putInt(f.id).putInt(f.ack).putShort((short) f.wins).put((byte) f.talent).putFloat(f.x).putFloat(f.y).putFloat(f.vx).putFloat(f.vy)
                    .put((byte) f.face).put((byte) f.hearts).put((byte) f.arrows).put((byte) f.stun).put((byte) f.safe).put((byte) f.cool)
                    .put((byte) f.swing).put((byte) f.air).put((byte) f.angle).put((byte) f.power).put((byte) f.lights)
                    .put((byte) f.ice).put((byte) f.small).put((byte) (f.special | (f.loaded ? 8 : 0))).put((byte) f.extra)
                    .put((byte) f.losses).put((byte) (f.gift | (f.crown ? 8 : 0)));
            int packed = 0;
            for (int k = 1; k < KINDS; k++) packed |= f.stock[k] << 3 * k;
            b.putInt(packed);
        }
        b.put((byte) arrows.size());
        for (Arrow a : arrows) b.putShort(fine(a.x)).putShort(fine(a.y)).putShort((short) (a.vx * 16384)).putShort((short) (a.vy * 16384))
                .put((byte) (a.owner | (a.fire ? 16 : 0) | a.kind << 5)).put((byte) Math.min(100, a.age));
        b.put((byte) stuck.size());
        for (Stuck p : stuck) b.putShort(fine(p.x)).putShort(fine(p.y)).put((byte) p.angle).put((byte) (p.owner | (p.step ? 16 : 0))).put((byte) Math.min(127, p.life / 10));
        b.put((byte) quivers.size());
        for (float[] q : quivers) b.putShort(fine(q[0])).putShort(fine(q[1])).put((byte) q[2]);
        b.put((byte) lights.size());
        for (float[] q : lights) b.putShort(fine(q[0])).putShort(fine(q[1]));
        b.put((byte) fires.size());
        for (int[] f : fires) b.putShort((short) f[0]).put((byte) f[1]);
        b.put((byte) blasts.size());
        for (Blast p : blasts) b.putShort(fine(p.x)).putShort(fine(p.y)).put((byte) p.age).put((byte) p.kind);
        b.put(targets);
        for (float w : weights) b.putShort(fine(w));
        int used = 0;
        for (byte v : broken) if (v != 0) used++;
        b.putShort((short) used); // nur Stellen, an denen etwas fehlt
        for (int i = 0; i < broken.length; i++) if (broken[i] != 0) b.putShort((short) i).put(broken[i]);
    }

    private static float[] spot(ByteBuffer b) { return new float[] {b.getShort() / 256f, b.getShort() / 256f}; }

    private static boolean sane(float x, float y) { return x >= 0 && x < W && y > -40 && y < H + 4; }

    @Override protected boolean read(ByteBuffer b) {
        int n = b.getShort();
        if (n < 0) return false;
        prepare(n);
        barrels = b.getShort() & 0xFFFF;
        clock = b.getShort();
        winner = b.get();
        ending = b.get();
        if (winner >= SLOTS) return false;
        for (int s = 0; s < SLOTS; s++) {
            int flags = b.get();
            if ((flags & 1) == 0) continue;
            Fighter f = fighters[s] = new Fighter();
            f.alive = (flags & 2) != 0;
            f.left = (flags & 4) != 0;
            f.aim = (flags & 8) != 0;
            f.crouch = (flags & 16) != 0;
            f.jumped = (flags & 32) != 0;
            f.bot = (flags & 64) != 0;
            f.twice = (flags & 128) != 0;
            f.id = b.getInt();
            f.ack = b.getInt();
            f.wins = b.getShort();
            f.talent = b.get();
            f.x = b.getFloat();
            f.y = b.getFloat();
            f.vx = b.getFloat();
            f.vy = b.getFloat();
            f.face = b.get() < 0 ? -1 : 1;
            f.hearts = b.get();
            f.arrows = b.get();
            f.stun = b.get();
            f.safe = b.get();
            f.cool = b.get();
            f.swing = b.get();
            f.air = b.get();
            f.angle = b.get() & 0xFF;
            f.power = b.get() & 63;
            f.lights = b.get();
            f.ice = b.get();
            f.small = b.get() & 0xFF;
            int kind = b.get();
            f.special = kind & 7;
            f.loaded = (kind & 8) != 0;
            f.extra = b.get();
            f.losses = b.get();
            int gift = b.get(), packed = b.getInt();
            f.gift = gift & 7;
            f.crown = (gift & 8) != 0;
            for (int k = 1; k < KINDS; k++) f.stock[k] = packed >> 3 * k & 7;
            if (!sane(f.x, f.y) || !(Math.abs(f.vx) < 2) || !(Math.abs(f.vy) < 2)) return false;
        }
        for (int i = b.get(); i > 0; i--) {
            Arrow a = new Arrow();
            a.x = b.getShort() / 256f;
            a.y = b.getShort() / 256f;
            a.vx = b.getShort() / 16384f;
            a.vy = b.getShort() / 16384f;
            int flags = b.get();
            a.owner = flags & 7;
            a.fire = (flags & 16) != 0;
            a.kind = flags >> 5 & 7;
            a.age = b.get();
            a.x = Ground.wrap(a.x);
            if (a.owner >= SLOTS) return false;
            arrows.add(a);
        }
        for (int i = b.get(); i > 0; i--) {
            Stuck p = new Stuck();
            p.x = b.getShort() / 256f;
            p.y = b.getShort() / 256f;
            p.angle = b.get() & 0xFF;
            int flags = b.get();
            p.owner = flags & 7;
            p.step = (flags & 16) != 0;
            p.life = b.get() * 10;
            if (p.owner >= SLOTS || p.x < 0 || p.x > W) return false;
            stuck.add(p);
        }
        for (int i = b.get(); i > 0; i--) quivers.add(new float[] {b.getShort() / 256f, b.getShort() / 256f, b.get() & 7});
        for (int i = b.get(); i > 0; i--) lights.add(spot(b));
        for (int i = b.get(); i > 0; i--) {
            int at = b.getShort();
            if (at < 0 || at >= W * H) return false;
            fires.add(new int[] {at, b.get()});
        }
        for (int i = b.get(); i > 0; i--) {
            Blast p = new Blast();
            p.x = b.getShort() / 256f;
            p.y = b.getShort() / 256f;
            p.age = b.get();
            p.kind = b.get();
            blasts.add(p);
        }
        b.get(targets);
        for (int i = 0; i < weights.length; i++) weights[i] = b.getShort() / 256f;
        for (int i = b.getShort(); i > 0; i--) broken[b.getShort()] = b.get();
        return true;
    }
}
