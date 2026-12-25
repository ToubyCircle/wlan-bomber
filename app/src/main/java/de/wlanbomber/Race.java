package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Kart-Rennen: drei Runden, sechs Karts, freie Plaetze faehrt der Computer. */
final class Race extends Game {
    static final int LAPS = 3;
    /** Eingabe: Lenkung in den unteren vier Bit (1 bis 7 rechts, 9 bis 15 links), dazu Tasten. Gas gibt das Kart von selbst. */
    static final int BRAKE = 16, USE = 32, DRIFT = 64, NEXT = 128, ROCKETS = 256, FULL = 7;
    static final int TURBO = 1, OIL = 2, BALL = 3, SHIELD = 4, STORM = 5, BAND = 6, BUBBLE = 7, TWIST = 8, MOLE = 9, SWAP = 10, ITEMS = 10;
    /** Startitems zur Wahl. */
    static final int[] GIFTS = {TURBO, BALL, SHIELD, OIL, BAND, MOLE};
    static final int ROLL = 45, SPIN = 32, SLOWED = 90, SHIELDED = 240, RETURN = 120, STRETCH = 75, TWISTED = 100, DIG = 90, BUBBLE_TIME = 14 * RATE, BUBBLE_SIZE = 40, FALL = 40, LIMIT = 240 * RATE, WAIT = 25 * RATE;
    static final int DRIFT_SMALL = 24, DRIFT_BIG = 50;
    static final float TOP = 3.5f;
    /** So oft kann, wer das hat, seinen Raketenwerfer ausloesen; der erste Schuss kommt etwas frueher. */
    static final int RELOAD = 20 * RATE, FIRST = 5 * RATE, VOLLEY = 4;
    private static final int MAX_OIL = 12, MAX_BALLS = 14, MAX_BUBBLES = 4;

    static final class Kart extends Seat {
        float x, y, angle, course, speed, turn;
        int item2, item3; // warten hinter item
        int rockets; // Schritte, bis der Raketenwerfer wieder bereit ist
        int lap, mark, item, roll, boost, spin, safe, shield, slow;
        int band, bandTo; // Gummiband: wie lange noch und zu wem
        int twist, mole; // Lenkung vertauscht; unter der Erde
        float z, vz; // Hoehe ueber dem Boden nach einer Schanze
        int fall, trick; // im Graben: wie lange noch; Trick: 1 bereit, 2 gemacht
        boolean flying() { return z > 0; }
        int drift; // Vorzeichen: Richtung, Betrag: wie lange schon
        int place, finish, time; // finish: Rang im Ziel, 0 = noch unterwegs
        float pace = 1; // nur Computer
        int lane, think;
    }

    /** Zeitblase: Darin laeuft alles halb so schnell, nur nicht fuer den, der sie gelegt hat. */
    static final class Bubble {
        float x, y;
        int owner, life;
    }

    static final class Ball {
        float x, y, angle;
        int owner, target, life;
        boolean small; // kleine Rakete statt Kugel
        boolean back; // jagt jemanden, der hinter dem Schuetzen liegt
    }

    final Kart[] karts = new Kart[SLOTS];
    /** Computergegner auf den freien Plaetzen. */
    final Kart[] bots = new Kart[SLOTS];
    /** Schritte, bis eine Kiste wieder da ist. */
    final byte[] gone = new byte[12];
    final List<float[]> oils = new ArrayList<>(); // x, y, Restzeit
    final List<Ball> balls = new ArrayList<>();
    final List<Bubble> bubbles = new ArrayList<>();
    int clock, finished, firstHuman;
    private final boolean[] dug = new boolean[SLOTS]; // im letzten Schritt unter der Erde

    Track track() { return Track.get(round - 1); }

    /** Fahrer auf diesem Platz: Mitspieler oder Computer. */
    Kart racer(int s) { return karts[s] != null ? karts[s] : bots[s]; }

    @Override int kind() { return RACE; }
    @Override Seat[] seats() { return karts; }
    @Override Seat join(int slot) {
        bots[slot] = null;
        return karts[slot] = new Kart();
    }
    @Override void vacate(int slot) { karts[slot] = null; }
    /** Der Erste. Faehrt der Computer vorneweg, gewinnt unter mehreren Mitspielern der beste. */
    @Override int champion() {
        int humans = 0, best = -1, first = -1;
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            if (k == null || k.finish == 0) continue;
            if (k.finish == 1) first = s;
            if (k != karts[s] || k.left) continue;
            humans++;
            if (best < 0 || k.finish < karts[best].finish) best = s;
        }
        return phase != END ? -1 : humans > 1 ? best : first;
    }
    /** Die Computerfahrer fuellen nur auf und sammeln nichts. */
    @Override Seat figure(int slot) { return karts[slot]; }
    @Override void drop(int slot) {} // das Kart faehrt von selbst weiter

    @Override void newRound(Random random) {
        int king = crowned();
        round++;
        phase = COUNTDOWN;
        timer = 4 * RATE;
        clock = finished = firstHuman = 0;
        oils.clear();
        balls.clear();
        bubbles.clear();
        Arrays.fill(gone, (byte) 0);
        Track t = track();
        int humans = 0;
        for (Kart k : karts) if (k != null) humans++;
        int want = size == 0 ? SLOTS - humans : bots(humans, 0), row = 0;
        List<Integer> grid = new ArrayList<>();
        for (int i = 0; i < humans + want; i++) grid.add(random.nextInt(i + 1), i);
        for (int s = 0; s < SLOTS; s++) {
            Kart old = karts[s], k = new Kart();
            if (old == null && --want < 0) {
                bots[s] = null;
                continue;
            }
            int start = grid.get(row++);
            k.crown = (king >> s & 1) != 0;
            if (old != null) {
                k.inherit(old);
                k.item = k.gift != 0 ? k.gift : k.gift2;
                k.item2 = k.gift != 0 ? k.gift2 : 0;
                k.rockets = FIRST;
                karts[s] = k;
                bots[s] = null;
            } else {
                bots[s] = k;
                k.pace = 0.93f + random.nextFloat() * 0.06f;
            }
            k.lane = random.nextInt(41) - 20;
            int at = t.count - 4 - 3 * start;
            k.x = t.beside(at, start % 2 == 0 ? -18 : 18, true);
            k.y = t.beside(at, start % 2 == 0 ? -18 : 18, false);
            k.angle = k.course = t.dir[at];
            k.mark = Track.SECTORS - 1;
        }
        rank();
    }

    // ---- Fahren ----

    static float wrap(float a) {
        while (a > Math.PI) a -= (float) (2 * Math.PI);
        while (a < -Math.PI) a += (float) (2 * Math.PI);
        return a;
    }

    static int steer(int input) {
        int v = input & 15;
        return v < 8 ? v : 8 - v;
    }

    /** level von -7 (links) bis 7 (rechts). */
    static int steering(int level) {
        level = Math.max(-FULL, Math.min(FULL, level));
        return level >= 0 ? level : 8 - level;
    }

    /** Ein Schritt eines Karts; haengt nur vom Kart, der Strecke und der Eingabe ab. */
    void drive(Kart k, int input) {
        if (k.safe > 0) k.safe--;
        if (k.shield > 0) k.shield--;
        if (k.slow > 0) k.slow--;
        Track t = track();
        if (k.fall > 0) {
            if (--k.fall == 0) rescue(k);
            return;
        }
        boolean flying = k.flying(), spinning = k.spin > 0;
        if (spinning) k.spin--;
        int steer = spinning ? 0 : steer(input);
        if (k.twist > 0) {
            k.twist--;
            steer = -steer;
        }
        // Der Lenkeinschlag baut sich auf: kurz antippen korrigiert nur, halten zieht richtig in die Kurve
        float to = steer / (float) FULL, change = to - k.turn, limit = Math.abs(to) < Math.abs(k.turn) || to * k.turn < 0 ? 0.2f : 0.085f;
        k.turn += Math.max(-limit, Math.min(limit, change));
        boolean dug = k.mole > 0;
        if (dug) k.mole--;

        int ground = t.ground(k.x, k.y);
        if (flying) {
            if ((input & DRIFT) == 0) k.trick = Math.max(k.trick, 1);
            else if (k.trick == 1) k.trick = 2;
            k.vz -= 0.16f;
            k.z += k.vz;
            if (k.z <= 0) {
                k.z = k.vz = 0;
                if (k.trick == 2 && !spinning) k.boost = Math.max(k.boost, 32); // schoene Landung
                k.trick = 0;
                flying = false;
            } else ground = Track.ROAD;
        }
        if (!flying && !dug && ground == Track.HOLE) {
            k.fall = FALL;
            k.speed = k.turn = 0;
            k.boost = k.drift = k.band = k.spin = 0;
            k.safe = FALL + 50;
            return;
        }
        int here = t.nearest(k.x, k.y);
        if (!flying && !dug && ground == Track.RAMP && k.speed > 0.8f && here >= 0 && Math.abs(wrap(k.course - t.dir[here])) < 1.2f) {
            k.speed = Math.max(k.speed, 3.4f); // reicht immer bis hinueber
            k.vz = 0.9f + k.speed * 0.34f;
            k.z = 0.01f;
            k.drift = k.trick = 0;
            flying = true;
        }
        if (ground == Track.PAD && !spinning && !dug) k.boost = Math.max(k.boost, 22);
        boolean brake = (input & BRAKE) != 0;
        float quick = k.talent == World.RUNNER ? 1.12f : 1, want = TOP * k.pace * quick, rate = 0.045f;
        if (k.slow > 0) want *= 0.62f;
        if (ground == Track.OFF && k.boost == 0 && !dug) {
            want = Math.min(want, 1.5f);
            rate = 0.09f;
        }
        if (ground == Track.PATH) want *= 0.95f;
        if (k.boost > 0) {
            k.boost--;
            want = Math.max(want, 5f * quick);
            rate = 0.16f;
        } else if (k.band > 0) {
            want = Math.max(want, TOP * 1.33f * quick);
            rate = 0.1f;
        } else if (brake) {
            want = -0.9f;
            rate = 0.07f;
        }
        if (k.band > 0 && --k.band == 0) k.boost = Math.max(k.boost, 24); // es schnellt zurueck
        want *= drag(k) * (1 - 0.04f * Math.abs(k.turn)); // in Kurven etwas langsamer
        if (spinning) {
            want = 0;
            rate = 0.09f;
        }
        if (!flying) k.speed += (want - k.speed) * rate;

        // Driften: enger um die Kurve, und wer lange genug driftet, bekommt danach Schub
        boolean drifting = (input & DRIFT) != 0 && !spinning && !flying && k.speed > 1.8f && !brake && (k.drift != 0 || steer != 0);
        if (drifting) {
            if (k.drift == 0) k.drift = steer > 0 ? 1 : -1;
            else if (Math.abs(k.drift) < 100) k.drift += Integer.signum(k.drift);
        } else if (k.drift != 0) {
            int held = Math.abs(k.drift);
            if (!spinning && k.speed > 1.8f) k.boost = Math.max(k.boost, held >= DRIFT_BIG ? 42 : held >= DRIFT_SMALL ? 22 : 0);
            k.drift = 0;
        }
        float bend = k.turn * (flying ? 0.02f : 0.049f);
        if (k.drift != 0) bend = Integer.signum(k.drift) * 0.037f + k.turn * 0.028f;
        k.angle = wrap(k.angle + bend * Math.max(-1, Math.min(1, k.speed / 1.5f)));
        k.course = wrap(k.course + wrap(k.angle - k.course) * (flying ? 0.05f : ground == Track.ICE && !dug ? 0.075f : k.drift != 0 ? 0.16f : 0.3f)); // auf Eis rutscht man weiter

        float dx = (float) StrictMath.cos(k.course) * k.speed, dy = (float) StrictMath.sin(k.course) * k.speed;
        if (track().ground(k.x + dx, k.y + dy) != Track.WALL) {
            k.x += dx;
            k.y += dy;
        } else { // an der Bande entlangrutschen
            if (track().ground(k.x + dx, k.y) != Track.WALL) k.x += dx;
            else if (track().ground(k.x, k.y + dy) != Track.WALL) k.y += dy;
            k.speed *= 0.8f;
        }
        lap(k);
    }

    /** Aus dem Graben zurueck auf die Strasse, gleich dahinter. */
    private void rescue(Kart k) {
        Track t = track();
        int i = Math.max(0, t.nearest(k.x, k.y));
        for (int n = 0; n < 30; n++) {
            int g = t.ground(t.x[i], t.y[i]);
            if (g != Track.HOLE && g != Track.RAMP) break;
            i = t.next(i, 1);
        }
        i = t.next(i, 2);
        k.x = t.x[i];
        k.y = t.y[i];
        k.angle = k.course = t.dir[i];
        k.speed = 1;
        lap(k);
    }

    /** Was von aussen bremst: am Gummiband eines anderen haengen oder in dessen Zeitblase stecken. */
    private float drag(Kart k) {
        float out = 1;
        for (int s = 0; s < SLOTS; s++) {
            Kart o = racer(s);
            if (o != null && o != k && o.band > 0 && racer(o.bandTo) == k) out = Math.min(out, 0.82f);
        }
        if (k.mole == 0) for (Bubble b : bubbles) if (racer(b.owner) != k && !far(k.x, k.y, b.x, b.y, BUBBLE_SIZE)) out = Math.min(out, 0.5f);
        return out;
    }

    /**
     * mark ist der Abschnitt, in dem das Kart gerade ist, vorwaerts wie rueckwaerts und egal, wohin es schaut. Wer abkuerzt, ueberspringt einige;
     * mehr als SKIP auf einmal gehen nicht, siehe Track.fence. Eine Runde zaehlt vorwaerts ueber die Ziellinie, rueckwaerts bleibt mark dort stehen.
     */
    private void lap(Kart k) {
        int i = track().nearest(k.x, k.y);
        if (i < 0) return;
        int to = track().sector(i), ahead = Math.floorMod(to - k.mark, Track.SECTORS);
        if (ahead > 0 && ahead <= Track.SKIP) {
            if (to < k.mark) k.lap++;
            k.mark = to;
        } else if (ahead >= Track.SECTORS - Track.SKIP && to < k.mark) k.mark = to;
    }

    /** Zurueckgelegter Weg in Punkten der Mittellinie. */
    int progress(Kart k) {
        Track t = track();
        int start = k.mark * t.count / Track.SECTORS, i = t.nearest(k.x, k.y);
        int in = i < 0 ? 0 : Math.floorMod(t.main[i] - start, t.count);
        return k.lap * t.count + start + (in > Track.SKIP * t.count / Track.SECTORS ? 0 : in);
    }

    @Override void predict(int slot, int input) {
        if (karts[slot].finish == 0) drive(karts[slot], input);
    }

    @Override void apply(int slot, int input) {
        Kart k = karts[slot];
        if (phase != PLAY || k == null || k.left || k.finish > 0) return;
        drive(k, input);
        if ((input & NEXT) != 0) turn(k);
        if ((input & USE) != 0) use(slot);
        if ((input & ROCKETS) != 0 && k.talent == World.SEEKER && k.rockets == 0 && k.spin == 0 && k.fall == 0) volley(slot);
    }

    /** Lenkt entlang der Mittellinie. */
    int autopilot(Kart k) {
        Track t = track();
        int i = t.nearest(k.x, k.y);
        if (i < 0) return 0;
        int n = 7 + (int) (Math.max(0, k.speed) * 2), at = (k.lane + k.lap) % 3 == 0 ? t.nextByCut(i, n) : t.next(i, n), lane = at >= t.count ? k.lane / 4 : k.lane;
        for (int r = 0; r < t.ramps.length; r += 2) { // rechtzeitig auf die Schanze einlenken
            int to = t.ramps[r] >= t.count ? 99 : Math.floorMod(t.ramps[r] - i, t.count);
            if (at < t.count && to < 30) lane = Math.max(-14, Math.min(14, lane));
        }
        float want = (float) StrictMath.atan2(t.beside(at, lane, false) - k.y, t.beside(at, lane, true) - k.x);
        float off = wrap(want - k.angle);
        if (k.flying()) return steering(Math.round(off * 17)) | (k.lane % 2 == 0 && k.vz < 0 ? DRIFT : 0);
        if (k.twist > 0) return 0; // laesst das Steuer los, bis es vorbei ist
        return steering(Math.round(off * 17)) | (Math.abs(off) > 1.3f && k.speed > 2 ? BRAKE : 0);
    }

    // ---- Items ----

    /** Das vorderste Item kommt nach hinten. */
    private static void turn(Kart k) {
        if (k.item2 == 0) return;
        int first = k.item;
        k.item = k.item2;
        k.item2 = k.item3 == 0 ? first : k.item3;
        if (k.item3 != 0) k.item3 = first;
    }

    private static void collect(Kart k, int item) {
        if (k.item == 0) k.item = item;
        else if (k.item2 == 0) k.item2 = item;
        else if (k.item3 == 0) k.item3 = item;
    }

    /** Mehrere kleine Lenkraketen: auf die Naechsten davor, fuer den Ersten auf die dahinter. */
    private void volley(int slot) {
        Kart k = racer(slot);
        List<Integer> aims = new ArrayList<>();
        for (int place = k.place - 1; place > 0; place--)
            for (int s = 0; s < SLOTS; s++) if (racer(s) != null && racer(s).place == place && racer(s).finish == 0) aims.add(s);
        boolean back = aims.isEmpty();
        for (int place = k.place + 1; place <= SLOTS && back; place++)
            for (int s = 0; s < SLOTS; s++) if (racer(s) != null && racer(s).place == place && racer(s).finish == 0) aims.add(s);
        if (aims.isEmpty()) return;
        k.rockets = RELOAD;
        for (int i = 0; i < VOLLEY; i++) {
            if (balls.size() >= MAX_BALLS) balls.remove(0);
            Ball b = new Ball();
            b.angle = wrap(k.angle + (back ? (float) Math.PI : 0) + (i - (VOLLEY - 1) / 2f) * 0.3f);
            b.x = k.x + (float) StrictMath.cos(b.angle) * 12;
            b.y = k.y + (float) StrictMath.sin(b.angle) * 12;
            b.owner = slot;
            b.target = aims.get(i % aims.size());
            b.life = 5 * RATE + 4 * i;
            b.small = true;
            b.back = back;
            balls.add(b);
        }
    }

    private void use(int slot) {
        Kart k = racer(slot);
        if (k.item == 0 || k.spin > 0 || k.fall > 0) return;
        int ahead = -1;
        for (int s = 0; s < SLOTS; s++) if (racer(s) != null && racer(s).finish == 0 && racer(s).place == k.place - 1) ahead = s;
        float dx = (float) StrictMath.cos(k.angle), dy = (float) StrictMath.sin(k.angle);
        switch (k.item) {
            case TURBO:
                k.boost = 50;
                break;
            case OIL:
                if (oils.size() >= MAX_OIL) oils.remove(0);
                oils.add(new float[] {k.x - dx * 16, k.y - dy * 16, 40 * RATE});
                break;
            case BALL:
                if (balls.size() >= MAX_BALLS) balls.remove(0);
                Ball b = new Ball();
                b.x = k.x + dx * 14;
                b.y = k.y + dy * 14;
                b.angle = k.angle;
                b.owner = slot;
                b.target = ahead;
                b.life = 6 * RATE;
                balls.add(b);
                break;
            case SHIELD:
                k.shield = SHIELDED;
                break;
            case STORM:
                for (int s = 0; s < SLOTS; s++) {
                    Kart o = racer(s);
                    if (o == null || o == k || o.finish > 0) continue;
                    if (o.shield > 0) o.shield = 0;
                    else o.slow = SLOWED;
                }
                break;
            case BAND:
                if (ahead < 0) k.boost = 30;
                else if (racer(ahead).shield > 0) racer(ahead).shield = 0;
                else {
                    k.band = STRETCH;
                    k.bandTo = ahead;
                }
                break;
            case BUBBLE:
                if (bubbles.size() >= MAX_BUBBLES) bubbles.remove(0);
                Bubble z = new Bubble();
                z.x = k.x - dx * 20;
                z.y = k.y - dy * 20;
                z.owner = slot;
                z.life = BUBBLE_TIME;
                bubbles.add(z);
                break;
            case TWIST: // alle, die vor einem liegen; der Erste trifft die hinter sich
                for (int s = 0; s < SLOTS; s++) {
                    Kart o = racer(s);
                    if (o == null || o == k || o.finish > 0 || k.place > 1 && o.place > k.place) continue;
                    if (o.shield > 0) o.shield = 0;
                    else o.twist = TWISTED;
                }
                break;
            case MOLE:
                k.mole = DIG;
                k.drift = 0;
                break;
            case SWAP:
                if (ahead < 0 || racer(ahead).fall > 0) return; // vorn gibt es niemanden zum Tauschen, also aufheben
                if (racer(ahead).shield > 0) racer(ahead).shield = 0;
                else swap(k, racer(ahead));
                break;
            default:
        }
        k.item = k.item2;
        k.item2 = k.item3;
        k.item3 = 0;
    }

    /** Zwei Karts tauschen Platz, Richtung, Tempo und Runde. */
    private static void swap(Kart a, Kart b) {
        float x = a.x, y = a.y, angle = a.angle, course = a.course, speed = a.speed;
        int lap = a.lap, mark = a.mark;
        a.x = b.x;
        a.y = b.y;
        a.angle = b.angle;
        a.course = b.course;
        a.speed = b.speed;
        a.lap = b.lap;
        a.mark = b.mark;
        b.x = x;
        b.y = y;
        b.angle = angle;
        b.course = course;
        b.speed = speed;
        b.lap = lap;
        b.mark = mark;
        for (Kart k : new Kart[] {a, b}) {
            k.turn = k.drift = k.band = 0;
            k.z = k.vz = 0;
            k.safe = Math.max(k.safe, 20);
        }
    }

    private static boolean hit(Kart k) {
        if (k.safe > 0 || k.spin > 0 || k.mole > 0 || k.fall > 0 || k.z > 5) return false;
        if (k.shield > 0) {
            k.shield = 0;
            k.safe = 30;
            return true;
        }
        k.spin = SPIN;
        k.safe = SPIN + 45;
        k.boost = k.drift = k.band = 0;
        return true;
    }

    /** Gewichte je Item von TURBO bis SWAP: fuer den Ersten, das Mittelfeld und die beiden Letzten. */
    private static final int[][] CHANCES = {
            {0, 26, 10, 22, 0, 0, 22, 10, 10, 0},
            {13, 11, 15, 9, 4, 14, 10, 9, 8, 7},
            {17, 2, 13, 3, 13, 17, 2, 8, 9, 16}};

    /** Wer hinten liegt, bekommt die staerkeren Sachen. Zu zweit oder dritt gilt nur der Letzte als hinten. */
    static int draw(int place, int many, Random random) {
        int[] c = CHANCES[place == 1 ? 0 : place == many || many > 3 && place == many - 1 ? 2 : 1];
        int r = random.nextInt(100);
        for (int i = 0; i < c.length; i++) if ((r -= c[i]) < 0) return i + 1;
        return TURBO;
    }

    // ---- Alles, was von selbst geschieht ----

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
        if (phase == PLAY) clock++;
        int many = 0;
        for (int s = 0; s < SLOTS; s++) if (racer(s) != null) many++;
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            if (k == null) continue;
            if (k.roll > 0 && --k.roll == 0) collect(k, draw(k.place, many, random));
            if (k.rockets > 0 && phase == PLAY) k.rockets--;
            if (k == karts[s] && k.finish == 0 && !k.left && phase == PLAY) continue;
            if (k == bots[s]) k.pace = pace(k, k.pace);
            drive(k, autopilot(k));
            if (k == bots[s] && k.item > 0 && k.finish == 0 && ++k.think > 40 + 23 * s) {
                k.think = 0;
                int had = k.item, next = k.item2;
                use(s);
                if (k.item == had && k.item2 == next) turn(k); // liess sich gerade nicht einsetzen
            }
        }
        for (int s = 0; s < SLOTS; s++) { // Maulwurf taucht auf und wirft um, was darueber steht
            Kart k = racer(s);
            if (k == null) continue;
            if (k.mole == 0 && dug[s]) {
                k.safe = Math.max(k.safe, 15);
                k.boost = Math.max(k.boost, 14);
                for (int o = 0; o < SLOTS; o++) if (o != s && racer(o) != null && !far(k.x, k.y, racer(o).x, racer(o).y, 24)) hit(racer(o));
            }
            dug[s] = k.mole > 0;
        }
        collide();
        for (int i = 0; i < gone.length; i++) if (gone[i] > 0) gone[i]--;
        Track t = track();
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            if (k == null) continue;
            for (int i = 0; i < gone.length; i++) {
                if (gone[i] > 0 || k.z > 9 || k.fall > 0 || far(k.x, k.y, t.boxes[2 * i], t.boxes[2 * i + 1], 13)) continue;
                gone[i] = RETURN;
                if (k.item3 == 0 && k.roll == 0 && k.finish == 0) k.roll = ROLL;
            }
            for (int i = 0; i < t.movers.length; i++) {
                float side = Track.sway(i, clock);
                if (!far(k.x, k.y, t.beside(t.movers[i], side, true), t.beside(t.movers[i], side, false), 12)) hit(k);
            }
            oils.removeIf(o -> !far(k.x, k.y, o[0], o[1], 10) && hit(k));
        }
        oils.removeIf(o -> --o[2] <= 0);
        bubbles.removeIf(z -> --z.life <= 0);
        for (int i = balls.size() - 1; i >= 0; i--) if (roll(balls.get(i))) balls.remove(i);
        rank();
        if (phase != PLAY) return;
        boolean racing = false;
        for (int place = 1; place <= SLOTS; place++) // gleichzeitig ins Ziel: nach Rang
            for (int s = 0; s < SLOTS; s++) {
                Kart k = racer(s);
                if (k == null || k.place != place) continue;
                if (k.finish == 0 && k.lap > LAPS) {
                    k.finish = ++finished;
                    k.time = clock;
                    k.item = k.item2 = k.item3 = k.roll = 0;
                    if (k == karts[s] && firstHuman == 0) firstHuman = clock;
                }
                racing |= k == karts[s] && k.finish == 0 && !k.left;
            }
        if (racing && timer > 0 && (firstHuman == 0 || clock - firstHuman < WAIT)) return;
        phase = END;
        timer = 10 * RATE;
        rank();
        for (int place = 1; place <= SLOTS; place++) // wer nicht ankam, wird nach Strecke eingereiht
            for (int s = 0; s < SLOTS; s++) if (racer(s) != null && racer(s).place == place && racer(s).finish == 0) racer(s).finish = ++finished;
        int king = champion();
        if (king >= 0 && karts[king] != null) karts[king].wins++;
        settle(random);
    }

    /** Computergegner halten sich etwas an die Mitspieler, damit es spannend bleibt. */
    private float pace(Kart bot, float now) {
        int best = Integer.MIN_VALUE;
        for (Kart k : karts) if (k != null && !k.left) best = Math.max(best, progress(k));
        int lead = best == Integer.MIN_VALUE ? 0 : progress(bot) - best;
        float want = lead > 25 ? 0.86f : lead > 5 ? 0.92f : lead > -25 ? 0.97f : 1.03f;
        return now + (want - now) * 0.02f;
    }

    private void rank() {
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            if (k == null) continue;
            int place = 1;
            for (int o = 0; o < SLOTS; o++) if (o != s && racer(o) != null && before(racer(o), k, o < s)) place++;
            k.place = place;
        }
    }

    private boolean before(Kart a, Kart b, boolean tie) {
        if (a.finish != b.finish) return b.finish == 0 || a.finish != 0 && a.finish < b.finish;
        int d = progress(a) - progress(b);
        return d != 0 ? d > 0 : tie;
    }

    private static boolean far(float x, float y, float x2, float y2, float r) {
        return (x - x2) * (x - x2) + (y - y2) * (y - y2) > r * r;
    }

    private void collide() {
        for (int a = 0; a < SLOTS; a++)
            for (int b = a + 1; b < SLOTS; b++) {
                Kart k = racer(a), o = racer(b);
                if (k == null || o == null || k.mole > 0 || o.mole > 0 || k.fall > 0 || o.fall > 0 || Math.abs(k.z - o.z) > 6 || far(k.x, k.y, o.x, o.y, 11)) continue;
                float dx = o.x - k.x, dy = o.y - k.y, d = (float) StrictMath.sqrt(dx * dx + dy * dy);
                if (d < 0.01f) {
                    dx = d = 1;
                    dy = 0;
                }
                float push = (11 - d) / 2 / d;
                shove(k, -dx * push, -dy * push);
                shove(o, dx * push, dy * push);
            }
    }

    private void shove(Kart k, float dx, float dy) {
        if (track().ground(k.x + dx, k.y + dy) == Track.WALL) return;
        k.x += dx;
        k.y += dy;
    }

    /** Die Kugel folgt der Strecke, bis das Ziel nah ist. Liefert, ob sie verbraucht ist. */
    private boolean roll(Ball b) {
        if (--b.life <= 0) return true;
        Track t = track();
        Kart aim = b.target < 0 ? null : racer(b.target);
        int i = t.nearest(b.x, b.y);
        if (i < 0) return true;
        float want;
        if (aim != null && !far(b.x, b.y, aim.x, aim.y, 90)) want = (float) StrictMath.atan2(aim.y - b.y, aim.x - b.x);
        else {
            int to = b.back ? t.before(i, 5) : t.next(i, 5);
            want = (float) StrictMath.atan2(t.y[to] - b.y, t.x[to] - b.x);
        }
        b.angle = wrap(b.angle + Math.max(-0.22f, Math.min(0.22f, wrap(want - b.angle))));
        b.x += (float) StrictMath.cos(b.angle) * 6;
        b.y += (float) StrictMath.sin(b.angle) * 6;
        if (t.ground(b.x, b.y) == Track.WALL) return true;
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            if (k == null || k.mole > 0 || k.fall > 0 || k.z > 5 || s == b.owner && (b.small || b.life > 6 * RATE - 20) || far(b.x, b.y, k.x, k.y, 11)) continue;
            if (b.small && (k.safe > 0 || k.spin > 0)) continue; // schon getroffen: vorbei und weiter zum eigenen Ziel
            boolean shielded = k.shield > 0;
            if (hit(k) && b.small && !shielded) { // kleine Raketen werfen nur kurz aus der Bahn
                k.spin = SPIN / 2;
                k.safe = SPIN / 2 + 30;
            }
            return true;
        }
        return false;
    }

    // ---- Uebertragung ----

    @Override protected void write(ByteBuffer b) {
        b.putShort((short) clock).put((byte) finished).putShort((short) firstHuman);
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            b.put((byte) (k == null ? 0 : (karts[s] != null ? 1 | (k.left ? 4 : 0) : 2) | (k.crown ? 8 : 0)));
            if (k == null) continue;
            if (k == karts[s]) b.putInt(k.id).putInt(k.ack).putShort((short) k.wins).put((byte) k.talent).put((byte) k.losses).put((byte) k.gift).put((byte) k.gift2);
            else b.putFloat(k.pace);
            b.putFloat(k.x).putFloat(k.y).putFloat(k.angle).putFloat(k.course).putFloat(k.speed).putFloat(k.turn)
                    .put((byte) k.lap).put((byte) k.mark).put((byte) k.item).put((byte) k.roll).put((byte) k.boost).put((byte) k.spin)
                    .put((byte) k.safe).put((byte) k.shield).put((byte) k.slow).put((byte) k.drift).put((byte) k.place)
                    .put((byte) k.finish).putShort((short) k.time).put((byte) k.lane).put((byte) k.think)
                    .put((byte) k.band).put((byte) k.bandTo).put((byte) k.twist).put((byte) k.mole)
                    .putFloat(k.z).putFloat(k.vz).put((byte) k.fall).put((byte) k.trick)
                    .put((byte) (k.item2 | k.item3 << 4)).putShort((short) k.rockets);
        }
        b.put(gone).put((byte) oils.size());
        for (float[] o : oils) b.putShort((short) o[0]).putShort((short) o[1]).putShort((short) o[2]);
        b.put((byte) balls.size());
        for (Ball p : balls) b.putFloat(p.x).putFloat(p.y).putFloat(p.angle).put((byte) (p.owner | (p.small ? 16 : 0) | (p.back ? 32 : 0))).put((byte) p.target).putShort((short) p.life);
        b.put((byte) bubbles.size());
        for (Bubble z : bubbles) b.putFloat(z.x).putFloat(z.y).put((byte) z.owner).putShort((short) z.life);
    }

    private static boolean inside(float... v) {
        for (float f : v) if (!(f >= 0 && f < Track.SIZE)) return false;
        return true;
    }

    @Override protected boolean read(ByteBuffer b) {
        if (round < 1) return false;
        clock = b.getShort();
        finished = b.get();
        firstHuman = b.getShort();
        for (int s = 0; s < SLOTS; s++) {
            int kind = b.get();
            if (kind == 0) continue;
            Kart k = new Kart();
            k.crown = (kind & 8) != 0;
            if ((kind & 1) != 0) {
                karts[s] = k;
                k.left = (kind & 4) != 0;
                k.id = b.getInt();
                k.ack = b.getInt();
                k.wins = b.getShort();
                k.talent = b.get();
                k.losses = b.get();
                k.gift = b.get();
                k.gift2 = b.get();
            } else {
                bots[s] = k;
                k.pace = b.getFloat();
            }
            k.x = b.getFloat();
            k.y = b.getFloat();
            k.angle = b.getFloat();
            k.course = b.getFloat();
            k.speed = b.getFloat();
            k.turn = b.getFloat();
            k.lap = b.get();
            k.mark = b.get();
            k.item = b.get();
            k.roll = b.get();
            k.boost = b.get();
            k.spin = b.get();
            k.safe = b.get();
            k.shield = b.get() & 0xFF;
            k.slow = b.get();
            k.drift = b.get();
            k.place = b.get();
            k.finish = b.get();
            k.time = b.getShort();
            k.lane = b.get();
            k.think = b.get() & 0xFF;
            k.band = b.get();
            k.bandTo = b.get();
            k.twist = b.get();
            k.mole = b.get();
            k.z = b.getFloat();
            k.vz = b.getFloat();
            k.fall = b.get();
            k.trick = b.get();
            int more = b.get();
            k.item2 = more & 15;
            k.item3 = more >> 4 & 15;
            k.rockets = b.getShort();
            if (k.item2 > ITEMS || k.item3 > ITEMS) return false;
            dug[s] = k.mole > 0;
            if (k.bandTo < 0 || k.bandTo >= SLOTS) return false;
            // Unsinnige Zahlen wuerden sich beim Weiterrechnen ausbreiten
            boolean fine = inside(k.x, k.y) && Math.abs(k.angle) < 4 && Math.abs(k.course) < 4 && Math.abs(k.speed) < 20 && Math.abs(k.turn) < 4 && k.z >= 0 && k.z < 60 && Math.abs(k.vz) < 9 && k.fall >= 0
                    && k.pace > 0 && k.pace < 3 && k.mark >= 0 && k.mark < Track.SECTORS && k.item >= 0 && k.item <= ITEMS && k.place >= 0 && k.place <= SLOTS;
            if (!fine) return false;
        }
        b.get(gone);
        for (int n = b.get(); n > 0; n--) oils.add(new float[] {b.getShort(), b.getShort(), b.getShort()});
        for (int n = b.get(); n > 0; n--) {
            Ball p = new Ball();
            p.x = b.getFloat();
            p.y = b.getFloat();
            p.angle = b.getFloat();
            int flags = b.get();
            p.owner = flags & 7;
            p.small = (flags & 16) != 0;
            p.back = (flags & 32) != 0;
            p.target = b.get();
            p.life = b.getShort();
            if (!inside(p.x, p.y) || !(Math.abs(p.angle) < 4) || p.target >= SLOTS) return false;
            balls.add(p);
        }
        for (int n = b.get(); n > 0; n--) {
            Bubble z = new Bubble();
            z.x = b.getFloat();
            z.y = b.getFloat();
            z.owner = b.get();
            z.life = b.getShort();
            if (!inside(z.x, z.y) || z.owner < 0 || z.owner >= SLOTS) return false;
            bubbles.add(z);
        }
        return true;
    }
}
