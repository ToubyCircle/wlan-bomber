package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Kart-Rennen: drei Runden, sechs Karts, freie Plaetze faehrt der Computer. */
final class Race extends Game {
    static final int LAPS = 3;
    /** Eingabe: Lenkung in den unteren drei Bit (1 bis 3 rechts, 5 bis 7 links), dazu Tasten. Gas gibt das Kart von selbst. */
    static final int BRAKE = 8, USE = 16, DRIFT = 32;
    static final int TURBO = 1, OIL = 2, BALL = 3, SHIELD = 4, STORM = 5, ITEMS = 5;
    static final int ROLL = 45, SPIN = 32, SLOWED = 90, SHIELDED = 240, RETURN = 120, LIMIT = 240 * RATE, WAIT = 25 * RATE;
    static final int DRIFT_SMALL = 24, DRIFT_BIG = 50;
    static final float TOP = 3.5f;
    private static final int MAX_OIL = 12, MAX_BALLS = 6;

    static final class Kart extends Seat {
        float x, y, angle, course, speed, turn;
        int lap, mark, item, roll, boost, spin, safe, shield, slow;
        int drift; // Vorzeichen: Richtung, Betrag: wie lange schon
        int place, finish, time; // finish: Rang im Ziel, 0 = noch unterwegs
        float pace = 1; // nur Computer
        int lane, think;
    }

    static final class Ball {
        float x, y, angle;
        int owner, target, life;
    }

    final Kart[] karts = new Kart[SLOTS];
    /** Computergegner auf den freien Plaetzen. */
    final Kart[] bots = new Kart[SLOTS];
    /** Schritte, bis eine Kiste wieder da ist. */
    final byte[] gone = new byte[12];
    final List<float[]> oils = new ArrayList<>(); // x, y, Restzeit
    final List<Ball> balls = new ArrayList<>();
    int clock, finished, firstHuman;

    Track track() { return Track.get(round - 1); }

    /** Fahrer 0 bis 3: Mitspieler oder Computer. */
    Kart racer(int s) { return karts[s] != null ? karts[s] : bots[s]; }

    @Override int kind() { return RACE; }
    @Override Seat[] seats() { return karts; }
    @Override Seat join(int slot) {
        bots[slot] = null;
        return karts[slot] = new Kart();
    }
    @Override void vacate(int slot) { karts[slot] = null; }
    @Override void drop(int slot) {} // das Kart faehrt von selbst weiter

    @Override void newRound(Random random) {
        round++;
        phase = COUNTDOWN;
        timer = 4 * RATE;
        clock = finished = firstHuman = 0;
        oils.clear();
        balls.clear();
        java.util.Arrays.fill(gone, (byte) 0);
        Track t = track();
        List<Integer> grid = new ArrayList<>();
        for (int i = 0; i < SLOTS; i++) grid.add(random.nextInt(i + 1), i);
        for (int s = 0; s < SLOTS; s++) {
            Kart old = karts[s], k = new Kart();
            if (old != null) {
                k.id = old.id;
                k.ack = old.ack;
                k.wins = old.wins;
                k.talent = old.talent;
                karts[s] = k;
                bots[s] = null;
            } else {
                bots[s] = k;
                k.pace = 0.93f + random.nextFloat() * 0.06f;
            }
            k.lane = random.nextInt(41) - 20;
            int at = t.count - 4 - 3 * grid.get(s);
            k.x = t.beside(at, grid.get(s) % 2 == 0 ? -18 : 18, true);
            k.y = t.beside(at, grid.get(s) % 2 == 0 ? -18 : 18, false);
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
        int v = input & 7;
        return v == 0 || v == 4 ? 0 : v < 4 ? v : 4 - v;
    }

    /** level von -3 (links) bis 3 (rechts). */
    static int steering(int level) { return level >= 0 ? level : 4 - level; }

    /** Ein Schritt eines Karts; haengt nur vom Kart, der Strecke und der Eingabe ab. */
    void drive(Kart k, int input) {
        if (k.safe > 0) k.safe--;
        if (k.shield > 0) k.shield--;
        if (k.slow > 0) k.slow--;
        boolean spinning = k.spin > 0;
        if (spinning) k.spin--;
        int steer = spinning ? 0 : steer(input);
        k.turn += (steer / 3f - k.turn) * 0.35f;

        int ground = track().ground(k.x, k.y);
        if (ground == Track.PAD && !spinning) k.boost = Math.max(k.boost, 22);
        boolean brake = (input & BRAKE) != 0;
        float want = TOP * k.pace, rate = 0.045f;
        if (k.slow > 0) want *= 0.62f;
        if (ground == Track.OFF && k.boost == 0) {
            want = Math.min(want, 1.5f);
            rate = 0.09f;
        }
        if (k.boost > 0) {
            k.boost--;
            want = Math.max(want, 5f);
            rate = 0.16f;
        } else if (brake) {
            want = -0.9f;
            rate = 0.07f;
        }
        if (spinning) {
            want = 0;
            rate = 0.09f;
        }
        k.speed += (want - k.speed) * rate;

        // Driften: enger um die Kurve, und wer lange genug driftet, bekommt danach Schub
        boolean drifting = (input & DRIFT) != 0 && !spinning && k.speed > 1.8f && !brake && (k.drift != 0 || steer != 0);
        if (drifting) {
            if (k.drift == 0) k.drift = steer > 0 ? 1 : -1;
            else if (Math.abs(k.drift) < 100) k.drift += Integer.signum(k.drift);
        } else if (k.drift != 0) {
            int held = Math.abs(k.drift);
            if (!spinning && k.speed > 1.8f) k.boost = Math.max(k.boost, held >= DRIFT_BIG ? 42 : held >= DRIFT_SMALL ? 22 : 0);
            k.drift = 0;
        }
        float bend = k.turn * 0.05f;
        if (k.drift != 0) bend = Integer.signum(k.drift) * 0.042f + k.turn * 0.032f;
        k.angle = wrap(k.angle + bend * Math.max(-1, Math.min(1, k.speed / 1.5f)));
        k.course = wrap(k.course + wrap(k.angle - k.course) * (k.drift != 0 ? 0.16f : 0.34f));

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

    /** Runden zaehlen nur, wenn die Abschnitte der Reihe nach kommen; einen darf man auslassen. */
    private void lap(Kart k) {
        int i = track().nearest(k.x, k.y);
        if (i < 0) return;
        int ahead = Math.floorMod(track().sector(i) - k.mark, Track.SECTORS);
        if (ahead != 1 && ahead != 2 || Math.abs(wrap(k.course - track().dir[i])) > 1.5f) return;
        if (k.mark + ahead >= Track.SECTORS) k.lap++;
        k.mark = (k.mark + ahead) % Track.SECTORS;
    }

    /** Zurueckgelegter Weg in Punkten der Mittellinie. */
    int progress(Kart k) {
        Track t = track();
        int start = k.mark * t.count / Track.SECTORS, i = t.nearest(k.x, k.y);
        int in = i < 0 ? 0 : Math.floorMod(i - start, t.count);
        return k.lap * t.count + start + (in > 2 * t.count / Track.SECTORS ? 0 : in);
    }

    @Override void predict(int slot, int input) {
        if (karts[slot].finish == 0) drive(karts[slot], input);
    }

    @Override void apply(int slot, int input) {
        Kart k = karts[slot];
        if (phase != PLAY || k == null || k.left || k.finish > 0) return;
        drive(k, input);
        if ((input & USE) != 0) use(slot);
    }

    /** Lenkt entlang der Mittellinie. */
    private int autopilot(Kart k) {
        Track t = track();
        int i = t.nearest(k.x, k.y);
        if (i < 0) return 0;
        int at = i + 7 + (int) (Math.max(0, k.speed) * 2);
        float want = (float) StrictMath.atan2(t.beside(at, k.lane, false) - k.y, t.beside(at, k.lane, true) - k.x);
        float off = wrap(want - k.angle);
        int level = Math.max(-3, Math.min(3, Math.round(off * 7)));
        return steering(level) | (Math.abs(off) > 1.3f && k.speed > 2 ? BRAKE : 0);
    }

    // ---- Items ----

    private void use(int slot) {
        Kart k = racer(slot);
        if (k.item == 0 || k.roll > 0 || k.spin > 0) return;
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
                b.target = -1;
                for (int s = 0; s < SLOTS; s++) if (racer(s) != null && racer(s).finish == 0 && racer(s).place == k.place - 1) b.target = s;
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
            default:
        }
        k.item = 0;
    }

    private static boolean hit(Kart k) {
        if (k.safe > 0 || k.spin > 0) return false;
        if (k.shield > 0) {
            k.shield = 0;
            k.safe = 30;
            return true;
        }
        k.spin = SPIN;
        k.safe = SPIN + 45;
        k.boost = k.drift = 0;
        return true;
    }

    /** Wer hinten liegt, bekommt die staerkeren Sachen. */
    private static int draw(int place, Random random) {
        int r = random.nextInt(100);
        if (place == 1) return r < 45 ? OIL : r < 80 ? SHIELD : r < 95 ? BALL : TURBO;
        if (place >= SLOTS - 1) return r < 40 ? TURBO : r < 70 ? BALL : r < 95 ? STORM : SHIELD;
        return r < 28 ? TURBO : r < 62 ? BALL : r < 78 ? OIL : r < 90 ? SHIELD : STORM;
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
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            if (k == null) continue;
            if (k.roll > 0 && --k.roll == 0) k.item = draw(k.place, random);
            if (k == karts[s] && k.finish == 0 && !k.left && phase == PLAY) continue;
            if (k == bots[s]) k.pace = pace(k, k.pace);
            drive(k, autopilot(k));
            if (k == bots[s] && k.item > 0 && k.roll == 0 && k.finish == 0 && ++k.think > 40 + 23 * s) {
                k.think = 0;
                use(s);
            }
        }
        collide();
        for (int i = 0; i < gone.length; i++) if (gone[i] > 0) gone[i]--;
        Track t = track();
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            if (k == null) continue;
            for (int i = 0; i < gone.length; i++) {
                if (gone[i] > 0 || far(k.x, k.y, t.boxes[2 * i], t.boxes[2 * i + 1], 13)) continue;
                gone[i] = RETURN;
                if (k.item == 0 && k.roll == 0 && k.finish == 0) k.roll = ROLL;
            }
            oils.removeIf(o -> !far(k.x, k.y, o[0], o[1], 10) && hit(k));
        }
        oils.removeIf(o -> --o[2] <= 0);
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
                    k.item = k.roll = 0;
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
        for (Kart k : karts) if (k != null && k.finish == 1) k.wins++;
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
                if (k == null || o == null || far(k.x, k.y, o.x, o.y, 11)) continue;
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
        else want = (float) StrictMath.atan2(t.y[(i + 5) % t.count] - b.y, t.x[(i + 5) % t.count] - b.x);
        b.angle = wrap(b.angle + Math.max(-0.22f, Math.min(0.22f, wrap(want - b.angle))));
        b.x += (float) StrictMath.cos(b.angle) * 6;
        b.y += (float) StrictMath.sin(b.angle) * 6;
        if (t.ground(b.x, b.y) == Track.WALL) return true;
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            if (k == null || s == b.owner && b.life > 6 * RATE - 20 || far(b.x, b.y, k.x, k.y, 11)) continue;
            hit(k);
            return true;
        }
        return false;
    }

    // ---- Uebertragung ----

    @Override protected void write(ByteBuffer b) {
        b.putShort((short) clock).put((byte) finished).putShort((short) firstHuman);
        for (int s = 0; s < SLOTS; s++) {
            Kart k = racer(s);
            b.put((byte) (k == null ? 0 : karts[s] != null ? 1 | (k.left ? 4 : 0) : 2));
            if (k == null) continue;
            if (k == karts[s]) b.putInt(k.id).putInt(k.ack).putShort((short) k.wins).put((byte) k.talent);
            else b.putFloat(k.pace);
            b.putFloat(k.x).putFloat(k.y).putFloat(k.angle).putFloat(k.course).putFloat(k.speed).putFloat(k.turn)
                    .put((byte) k.lap).put((byte) k.mark).put((byte) k.item).put((byte) k.roll).put((byte) k.boost).put((byte) k.spin)
                    .put((byte) k.safe).put((byte) k.shield).put((byte) k.slow).put((byte) k.drift).put((byte) k.place)
                    .put((byte) k.finish).putShort((short) k.time).put((byte) k.lane).put((byte) k.think);
        }
        b.put(gone).put((byte) oils.size());
        for (float[] o : oils) b.putShort((short) o[0]).putShort((short) o[1]).putShort((short) o[2]);
        b.put((byte) balls.size());
        for (Ball p : balls) b.putFloat(p.x).putFloat(p.y).putFloat(p.angle).put((byte) p.owner).put((byte) p.target).putShort((short) p.life);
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
            if ((kind & 1) != 0) {
                karts[s] = k;
                k.left = (kind & 4) != 0;
                k.id = b.getInt();
                k.ack = b.getInt();
                k.wins = b.getShort();
                k.talent = b.get();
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
            k.think = b.get();
            // Unsinnige Zahlen wuerden sich beim Weiterrechnen ausbreiten
            boolean fine = inside(k.x, k.y) && Math.abs(k.angle) < 4 && Math.abs(k.course) < 4 && Math.abs(k.speed) < 20 && Math.abs(k.turn) < 4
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
            p.owner = b.get();
            p.target = b.get();
            p.life = b.getShort();
            if (!inside(p.x, p.y) || !(Math.abs(p.angle) < 4) || p.target >= SLOTS) return false;
            balls.add(p);
        }
        return true;
    }
}
