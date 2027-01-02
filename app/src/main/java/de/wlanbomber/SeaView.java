package de.wlanbomber;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;

import java.util.ArrayDeque;

/** Die Seeschlacht von der Seite. Je weiter ein Schiff schiesst, desto mehr Meer zeigt das Bild. */
@SuppressLint("ViewConstructor")
final class SeaView extends View {
    /** Himmel oben und unten, Wasser oben und unten, Strand, Grund, Land in der Ferne. */
    private static final int[][] THEMES = {
            {0xFF4A9BDD, 0xFFD9F0FA, 0xFF2E8FB5, 0xFF0B2C4A, 0xFFD9C07F, 0xFF8A7350, 0xFF9DC3D3},
            {0xFF5D4A91, 0xFFFFB27A, 0xFF3C6E91, 0xFF141F40, 0xFFC79A6B, 0xFF6E5248, 0xFFB07F96},
            {0xFF0B1230, 0xFF38497F, 0xFF1D4C70, 0xFF050F22, 0xFF6C7A78, 0xFF3A4148, 0xFF2A376A}};
    private static final int BITS = 240;
    private static final float BELOW = Sea.DEPTH + 2;
    /** Das Schlachtschiff ist als Bild so viel groesser gezeichnet, als seine Masse in hull angeben; Haefen und Bohrinseln ebenso. */
    static final float HUGE = 1.7f, BUILT = 1.5f;
    static final String[] SHIPS = {"Schlachtschiff", "Zerstörer", "U-Boot", "Flugzeugträger"}, PLANES = {"Jäger", "Bomber", "Torpedobomber", "Aufklärer"};
    private static final String[] TRAITS = {"stark gegen Basis und Zerstörer", "jagt U-Boote, Torpedos", "taucht, Torpedos", "träge, startet Flugzeuge"},
            DUTIES = {"wendig, gegen Flugzeuge", "4 leichte Bomben", "1 schwerer Torpedo", "findet und jagt U-Boote"};
    private static final float[] TALL = {66, 60, 56, 66};
    private static final String[] TEAM = {"Blau", "Rot"};
    /** Farben je Seite: die beiden Teams, bei der U-Boot-Jagd die Farben der Spieler. Nur vom Bildschirmfaden benutzt, siehe hues. */
    static int[] PAINT, DARK, LIGHT;
    private static final int[][] TEAMS = {{0xFF4A90E8, 0xFFE8574A}, {0xFF2F66B0, 0xFFAD3A30}, {0xFFA9D0FF, 0xFFFFB9B0}};
    static { hues(false); }

    static void hues(boolean hunt) {
        PAINT = TEAMS[0];
        DARK = TEAMS[1];
        LIGHT = TEAMS[2];
        if (!hunt) return;
        PAINT = Figures.COLORS.clone();
        DARK = new int[Game.SLOTS];
        LIGHT = new int[Game.SLOTS];
        for (int s = 0; s < Game.SLOTS; s++) {
            DARK[s] = mix(PAINT[s], 0xFF000000, 0.32f);
            LIGHT[s] = mix(PAINT[s], 0xFFFFFFFF, 0.5f);
        }
    }

    private final Session session;
    private final Sounds sounds;
    private final Figures figures = new Figures();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;

    private final SeaScene scene;
    /** Nur in 3D: Ruder, Blick zur Seite, angetippte Stelle, die Karte in gross und wo sie klein liegt. */
    /** Rastet das Ruder rechts (1) oder links (-1) ein? slid: Der Finger kam von innen. */
    private int latched, hints;
    private boolean slid;
    private float rudder, gaze, distance = 0.6f, tapX, tapY, markX, markZ, mapX, mapY, mapW, mapH;
    private boolean looking, away, big, shop, swap; // swap: die Karten zum Tauschen bei der Basis sind offen
    /** Grosse Karte: Lage, gewaehlter Befehl; dazu die Zeile mit den beschaedigten Teilen. */
    private float bigX, bigY, bigW, bigH, partsX, partsY;
    private int planning; // 0: Route
    private final Route route = new Route();
    private static final String[] PLANS = {"Route", "Angreifen", "Verteidigen", "Sammeln"};
    private static final int[] FLAGS = {0xFF7ED36B, 0xFFFF7A50, 0xFF7FB8FF, 0xFFFFD45A};
    private long buying, pressed;
    private int wanted;
    private int keyRudder;
    private float size = 1, padX, padY, deepX, deepY, fireX, fireY, dropX, dropY, chargeX, chargeY, sonarX, sonarY, itemX, itemY, rocketX, rocketY, deckX, deckY, insetLeft, insetRight;
    /** Fahrbefehl von -2 (volle Kraft nach links) bis 2 und Tiefenstufe; beides gilt, bis man es aendert. */
    private int course, level, stick = -1, lever = -1, trigger = -1, second = -1, third = -1, sight = -1, throttle = -1, lock = -1;
    private boolean keyTorpedo, keyCharge;
    /** Faecher des Zerstoerers in 3D: seit wann der Knopf gehalten wird, bis wann der Schuss in der Eingabe steht und ob es der breite ist. */
    private long loading, salvo;
    private boolean carpet;
    private static final int HOLD = 350;
    /** Von Hand zielen: die Stelle auf dem Meer und ob ein Schuss dorthin noch aussteht. lock: Schiff oder ab SLOTS Basis, auf die von selbst gefeuert wird. */
    private float sightAt;
    private boolean drawn, queued;
    private long queuedUntil, used;
    /** Schlachtschiff: bestellte Einzelschuesse, ob alle zusammen feuern sollen, und bis wann der Knopf dazwischen losgelassen gilt. */
    private int shots;
    private boolean volley, spent, assigned;
    private long pause;

    /** Der Stand, mit dem gerade gearbeitet wird. session.view wechselt auf einem anderen Faden und kann mitten in einer Beruehrung verschwinden; siehe look. */
    private Session.View current;
    private Session.View before;
    private long arrived, lastFrame;
    private float camX, tile, tall = 60, ahead, smoke;
    private boolean fresh = true;
    private final float[] x = new float[Game.SLOTS], y = new float[Game.SLOTS], fromX = new float[Game.SLOTS], fromY = new float[Game.SLOTS],
            z = new float[Game.SLOTS], a = new float[Game.SLOTS], fromZ = new float[Game.SLOTS], fromA = new float[Game.SLOTS], turn = new float[Game.SLOTS];
    /** Flugzeuge, zwischen zwei Staenden geglaettet; from: wo sie beim letzten Stand gezeichnet waren. */
    private final Flyer[] air = new Flyer[Game.SLOTS], from = new Flyer[Game.SLOTS];
    /** Eingaben, die allein stehen muessen, nacheinander: Auswahl und Wegpunkte fuer den Traeger. */
    private final ArrayDeque<Integer> mail = new ArrayDeque<>();
    private float landX, landY, helmX, helmY, moreX, moreY;
    private String described = "", tip = "";
    private long tipUntil;

    // Teilchen: x, y, vx, vy, Restzeit, Schwere (negativ: Rauch, 0: Luftblase)
    private final float[][] bits = new float[BITS][6];
    private final int[] bitColor = new int[BITS];
    private int nextBit;

    SeaView(Context c, Session session, Sounds sounds) {
        super(c);
        this.session = session;
        this.sounds = sounds;
        dp = getResources().getDisplayMetrics().density;
        scene = new SeaScene(figures, dp);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(0xFF14181C);
        setKeepScreenOn(true);
    }

    static final float[] LEVELS = {0, 2.2f, 10, 20};
    private static final String[] ORDERS = {"Voll", "Halb", "Stopp", "Halb", "Voll"}, DEPTHS = {"Oben", "Flach", "Tief", "Grund"};

    /** Wie gross Telegraf und Tiefenhebel sind. */
    void setControls(int percent) { size = Math.max(0.8f, Math.min(1.25f, percent / 100f)); }

    void reset() {
        stick = trigger = second = third = sight = -1;
        lever = lock = -1;
        course = level = keyRudder = 0;
        loose();
        looking = away = big = shop = swap = volley = false;
        shots = 0;
        route.clear();
        buying = 0;
        mail.clear();
        scene.reset();
        keyTorpedo = keyCharge = drawn = queued = false;
        before = null;
        fresh = true;
        look();
        send();
    }

    // ---- Steuerung ----

    /** Am Anfang jedes Ereignisses: den Stand festhalten, falls er noch zur Seeschlacht gehoert. */
    private void look() {
        Session.View v = session.view;
        current = v != null && v.world instanceof Sea ? v : null;
    }

    private static Sea.Ship mine(Session.View v) { return v == null || v.slot < 0 || !(v.world instanceof Sea) ? null : ((Sea) v.world).ships[v.slot]; }

    /** Das eigene Flugzeug, solange man es lenkt, sonst null. */
    private static Flyer flying(Session.View v) {
        Flyer f = mine(v) == null ? null : ((Sea) v.world).flyers[v.slot];
        return f != null && f.piloted() ? f : null;
    }

    private void post(int input) {
        if (mail.size() < 12) mail.add(input);
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void send() {
        Sea.Ship p = mine(current);
        if (p == null) mail.clear();
        else if (!mail.isEmpty() && buying <= SystemClock.uptimeMillis()) {
            wanted = mail.poll();
            buying = SystemClock.uptimeMillis() + 120;
        }
        if (buying > SystemClock.uptimeMillis()) { // Kaufen steht allein in der Eingabe, ein paar Schritte lang
            session.hold(wanted);
            return;
        }
        if (flying(current) != null) {
            session.hold((trigger >= 0 || keyTorpedo ? Sea.FIRE : 0) | Sea.helm(course == 2 ? 1 : course == 1 ? 0.5f : course == 0 ? 0 : -1, keyRudder != 0 ? keyRudder : rudder, 0, 0, 0));
            return;
        }
        int out = 0;
        float dive = 0;
        if (p != null) {
            Sea w = (Sea) current.world;
            boolean sub = p.type == Sea.SUB, big = p.type == Sea.BATTLESHIP;
            if (big && (shots > 0 || volley) && SystemClock.uptimeMillis() > pause) out |= volley ? Sea.FIRE | Sea.ALL : Sea.FIRE;
            if (sub && (third >= 0 || keyCharge) && Sea.ready(p)) out |= Sea.FIRE;
            if (w.wide() && p.type == Sea.DESTROYER && trigger >= 0) out |= Sea.FIRE;
            if (w.wide() && p.type == Sea.DESTROYER) {
                if (salvo > SystemClock.uptimeMillis()) out |= Sea.TORPEDO;
            } else if (sub && trigger >= 0 || second >= 0 || keyTorpedo) out |= Sea.TORPEDO;
            if (p.type == Sea.DESTROYER && (third >= 0 || keyCharge)) out |= Sea.CHARGE;
            if (big) {
                if (lock >= 0 && !drawn && !queued) sightAt = locked(w);
            } else if (!sub && lock >= 0 && w.wide()) {
                if (p.far(lock < Game.SLOTS ? w.ships[lock].x : w.home(lock - Game.SLOTS), lock < Game.SLOTS ? w.ships[lock].z : 0) <= w.range(p.type)) out |= Sea.FIRE;
            } else if (!sub && lock >= 0 && !drawn && !queued) {
                sightAt = locked(w);
                if (Math.abs(sightAt - p.x) <= w.range(p.type)) out |= Sea.FIRE;
            }
            if (queued && p.type == Sea.DESTROYER) out |= Sea.FIRE;
            if (route.on() && p.afloat() && w.phase == Game.PLAY && current.absent == null) pilot(w, p);
            float gap = LEVELS[level] - p.y;
            if (sub && Math.abs(gap) > 0.15f) dive = Math.signum(gap) * Math.max(0.3f, Math.min(1, Math.abs(gap) / 1.5f));
        }
        if (p != null && current.world.wide()) {
            Sea w = (Sea) current.world;
            int at;
            if (!Sea.ready(p) || (out & Sea.TORPEDO) != 0) { // der Torpedo folgt dem Blick, nicht dem Ziel der Geschuetze
                at = (p.type == Sea.DESTROYER && carpet ? Sea.CARPET : 31) | (int) Math.round(gaze * 256 / Math.PI) << 5;
                out &= ~Sea.FIRE;
            } else if (lock >= 0 && !queued) at = lock + 1 << 5;
            else {
                float[] spot = aimed((Sea) current.world, p, current.slot);
                at = w.aimAt(p, spot[0], spot[1]);
            }
            if (route.on() && stick < 0 && latched != 0) loose(); // jetzt lenkt der Autopilot
            session.hold(out | Sea.helm(route.on() ? route.thrust : course == 2 ? 1 : course == 1 ? 0.57f : course == 0 ? 0 : -1, keyRudder != 0 ? keyRudder : route.on() ? route.rudder : rudder, dive, at & 31, at >> 5));
            return;
        }
        session.hold(out | Sea.steer(course / 2f, dive, p != null && (drawn || queued || lock >= 0) ? aim(p) : 0));
    }

    /** Wohin man auf das zugewiesene Ziel schiessen muss; bewegte Schiffe mit Vorhalt. */
    private float locked(Sea w) {
        if (lock >= Game.SLOTS) return w.home(lock - Game.SLOTS);
        Sea.Ship q = w.ships[lock];
        return q.x + q.v * Sea.flight(q.x - w.ships[current.slot].x);
    }

    /** Darf das zugewiesene Ziel noch bleiben? */
    private boolean valid(Sea w, Sea.Ship p) {
        if (lock >= Game.SLOTS) return true;
        Sea.Ship q = w.ships[lock];
        return q != null && q.side != p.side && q.afloat() && q.y < 1.5f && w.sees(p.side, lock);
    }

    private int aim(Sea.Ship p) {
        Sea w = (Sea) current.world;
        if (p.type == Sea.SUB) return 0; // das Deckgeschuetz sucht sich das naechste Schiff selbst
        int n = Math.round(Math.max(-1, Math.min(1, (sightAt - p.x) / w.range(p.type))) * 127);
        return n == 0 ? 1 : n;
    }

    /** In 3D sitzt der Fahrhebel links aussen und der Tiefenhebel daneben. */
    private float depthX() { return current != null && current.world.wide() ? deepX + 92 * dp * size : deepX; }

    /** Ruder in 3D: Es stellt sich beim Loslassen zurueck, ausser man schiebt es ueber den Anschlag hinaus bis auf den Pfeil. Dort rastet es ein. */
    private void turn(float px) {
        float n = (px - padX) / (1.7f * step());
        rudder = Math.abs(n) < 0.08f ? 0 : Math.max(-1, Math.min(1, n));
        int was = latched;
        if (Math.abs(n) < 1.08f) {
            slid = true; // ein Tippen auf den Pfeil rastet nicht ein, sondern loest
            latched = 0;
        } else if (slid && Math.abs(n) >= 1.2f) latched = n > 0 ? 1 : -1;
        if (latched == was) return;
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (latched != 0 && hints++ < 3) tell("Ruder eingerastet. Tipp es an, um es zu lösen", 2500);
    }

    /** Eingerastetes Ruder wieder in die Mitte. */
    private void loose() {
        latched = 0;
        slid = false;
        rudder = 0;
    }

    private float step() { return 46 * dp * size; }

    /** Stellung des Telegrafen unter dem Finger. */
    private void order(float px) {
        int n = Math.max(-2, Math.min(2, Math.round((px - padX) / step())));
        if (n != course) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        course = n;
    }

    /** Fahrhebel in 3D, von oben: voll, halb, Stopp, zurueck. */
    private void throttle(float py) {
        int n = 2 - Math.max(0, Math.min(3, Math.round((py - deepY) / (30 * dp * size))));
        if (flying(current) != null) n = Math.max(0, n); // stehen bleiben kann es nicht
        if (n != course) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        course = n;
    }

    /** In 3D aufs Meer getippt: Ziel zuweisen oder einen Schuss an diese Stelle bestellen. */
    private void pick(Sea w, Sea.Ship p, boolean held) {
        if (p.type == Sea.SUB || p.type == Sea.CARRIER || !p.afloat() || flying(current) != null) return;
        int best = -1;
        double near = 44 * dp;
        for (int s = 0; s < Game.SLOTS + 2; s++) {
            Sea.Ship q = s < Game.SLOTS ? w.ships[s] : null;
            if (s < Game.SLOTS ? q == null || q.side == p.side || !q.afloat() || q.y > 1.5f || !w.sees(p.side, s) : w.hunt() || s - Game.SLOTS == p.side) continue;
            if (!scene.at(q == null ? w.home(s - Game.SLOTS) : x[s], q == null ? -3 : -1.5f, q == null ? 0 : z[s])) continue;
            double far = Math.max(0, Math.hypot(scene.sx - tapX, scene.sy - tapY) - (q == null ? 6 : q.half()) * scene.focal / scene.depth);
            if (far >= near) continue;
            near = far;
            best = s;
        }
        boolean again = lock == best;
        lock = best;
        queued = false;
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (best >= 0) {
            if (held || again) shoot(held);
            return;
        }
        float[] at = scene.sea(tapX, tapY);
        if (at == null) return;
        double far = p.far(at[0], at[1]), reach = Math.min(1, w.range(p.type) / Math.max(1, far));
        markX = p.x + (float) ((at[0] - p.x) * reach);
        markZ = p.z + (float) ((at[1] - p.z) * reach);
        queued = true;
        queuedUntil = SystemClock.uptimeMillis() + 9000;
        shoot(held);
    }

    private void sink(float py) {
        int n = Math.max(0, Math.min(LEVELS.length - 1, Math.round((py - deepY) / (30 * dp * size))));
        if (n != level) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        level = n;
    }

    /** Schlachtschiff: eine Kanone oder alle zusammen. Der Schuss faellt, sobald geladen ist und die Tuerme hinzeigen. */
    private void shoot(boolean all) {
        Sea.Ship p = mine(current);
        if (p == null || p.type != Sea.BATTLESHIP || !p.afloat() || current.world.phase != Game.PLAY) return;
        Sea w = (Sea) current.world;
        if (!w.wide() && lock < 0 && !queued) {
            lock = w.target(current.slot);
            if (lock < 0) {
                tell("Kein Ziel in Reichweite. Tipp aufs Meer, um dorthin zu schießen", 2000);
                return;
            }
        }
        if (lock >= 0 && p.far(lock < Game.SLOTS ? w.ships[lock].x : w.home(lock - Game.SLOTS), lock < Game.SLOTS ? w.ships[lock].z : 0) > w.range(p.type)) {
            tell("Das Ziel ist zu weit weg", 1800);
            return;
        }
        if (all) volley = true;
        else shots = Math.min(w.barrels(p.type), shots + 1);
        queuedUntil = SystemClock.uptimeMillis() + 9000;
        performHapticFeedback(all ? HapticFeedbackConstants.LONG_PRESS : HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /** Lange genug gehalten: alle Kanonen, noch bevor der Finger loslaesst. */
    private void hold(Sea.Ship p, long now) {
        if (p == null || p.type != Sea.BATTLESHIP || trigger < 0 && !keyTorpedo || spent || now - loading < HOLD) return;
        spent = true;
        shoot(true);
    }

    /** Knopf unter dem Geschuetz: das naechste Ziel zuweisen oder das Feuer einstellen. */
    private void fire() {
        Session.View v = current;
        Sea w = (Sea) v.world;
        if (w.ships[v.slot].type == Sea.CARRIER || flying(v) != null) return;
        int t = lock >= 0 ? -1 : w.target(v.slot);
        if (lock < 0 && t < 0) tell("Kein Ziel in Reichweite. Tipp aufs Meer, um dorthin zu schießen", 2000);
        queued = drawn = false;
        lock = t;
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /** Welches Ziel liegt unter dem Finger? */
    private int spot(Sea w, Sea.Ship p, float px, float py) {
        int best = -1;
        float near = 1e9f;
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship q = w.ships[s];
            if (q == null || q.side == p.side || !q.afloat() || q.y > 1.5f || !w.sees(p.side, s)) continue;
            float far = Math.abs(px(x[s]) - px);
            if (far > (q.half() + 1) * tile + 8 * dp || far >= near || py < py(-9) || py > py(4)) continue;
            near = far;
            best = s;
        }
        if (best < 0 && Math.abs(px(w.home(1 - p.side)) - px) < 9 * tile && py > py(-10) && py < py(4)) best = Game.SLOTS + 1 - p.side;
        return best;
    }

    private static int color(Sea.Ship p) { return PAINT[p.side]; }

    /** Wer im Team dieses Platzes ist, der eigene Name zuerst. */
    private static String team(Session.View v, Sea w, int slot) {
        StringBuilder names = new StringBuilder("Du");
        for (int s = 0; s < Game.SLOTS; s++) if (w.mates(s, slot)) names.append(", ").append(v.name(s));
        if (w.hunt()) return "Jeder gegen jeden: Wer zuerst " + w.goal() + " versenkt, gewinnt";
        return "Team " + TEAM[w.ships[slot].side] + ": " + names;
    }

    private boolean choosing(Session.View v) {
        Sea.Ship p = mine(v);
        return p != null && v.absent == null && v.world.hold == 0 && !p.left && (v.world.phase == Game.COUNTDOWN || v.world.phase == Game.PLAY && p.down > 0 && flying(v) == null);
    }

    /** Was gerade zur Wahl steht: die Schiffe, der Traeger und, wenn einer schwimmt, seine Flugzeuge. */
    private int[] cards() {
        Sea w = (Sea) current.world;
        int slot = current.slot, n = Sea.TYPES;
        int[] all = {0, 1, 2, 0, 0, 0, 0, 0};
        if (w.available(slot)) all[n++] = Sea.CARRIER;
        if (w.phase == Game.PLAY && w.carrier(w.ships[slot].side) != null && !(w.ships[slot].type == Sea.CARRIER && w.ships[slot].afloat())) for (int k = 0; k < Flyer.KINDS; k++) all[n++] = Sea.PLANES + k;
        return java.util.Arrays.copyOf(all, n);
    }

    private float cardWidth() { return Math.min(176 * dp, (getWidth() - insetLeft - insetRight - 24 * dp) / cards().length - 8 * dp); }
    private float cardX(int i) { return getWidth() / 2f + (i - (cards().length - 1) / 2f) * (cardWidth() + 8 * dp); }
    private float cardY() { return getHeight() * 0.68f; }

    private void drawCards(Canvas c, Sea.Ship p, int slot, long now) {
        float half = cardWidth() / 2, high = 46 * dp, cy = cardY();
        int[] cards = cards();
        for (int k = 0; k < cards.length; k++) {
            int i = cards[k], plane = i - Sea.PLANES;
            float cx = cardX(k);
            boolean closed = swap && plane >= 0 && !((Sea) current.world).boardable(slot);
            boolean on = p.wish > 0 ? plane == p.wish - 1 : p.type == i && (p.picked || p.down == 0 || !((Sea) current.world).air());
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(on ? 0xFFF2A33A : 0xFF56606A);
            c.drawRoundRect(cx - half - 2 * dp, cy - high - 2 * dp, cx + half + 2 * dp, cy + high + 2 * dp, 13 * dp, 13 * dp, paint);
            paint.setColor(on ? 0xFF4A3A20 : 0xF0222B33);
            c.drawRoundRect(cx - half, cy - high, cx + half, cy + high, 12 * dp, 12 * dp, paint);
            if (plane >= 0) plane(c, plane, p.side, cx, cy - 10 * dp, Math.min(7 * dp, half * 0.2f));
            else model(c, slot, i, p.side, cx, cy - (i == Sea.BATTLESHIP || i == Sea.CARRIER ? 0 : 4) * dp, Math.min(4.2f * dp * (i == Sea.BATTLESHIP || i == Sea.CARRIER ? 1 : 1.6f), 1.8f * half / Sea.LENGTH[i]), now);
            fit(c, plane >= 0 ? PLANES[plane] : SHIPS[i], cx, cy + 24 * dp, 15 * dp, 2 * half - 8 * dp, 0xFFFFFFFF);
            if (closed) {
                paint.setColor(0xA014181C);
                c.drawRoundRect(cx - half, cy - high, cx + half, cy + 29 * dp, 12 * dp, 12 * dp, paint);
            }
            fit(c, closed ? p.hp < Sea.HULL[p.type] ? "nur ohne Schaden" : "Deck beschädigt" : plane >= 0 ? DUTIES[plane] : TRAITS[i], cx, cy + 39 * dp, 11 * dp, 2 * half - 8 * dp, 0xFFB9C4CE);
        }
    }

    private void fit(Canvas c, String s, float tx, float ty, float textSize, float most, int color) {
        text.setTextSize(textSize);
        write(c, s, tx, ty, textSize * Math.min(1, most / text.measureText(s)), color, Paint.Align.CENTER);
    }

    /** Flugzeug von der Seite, Nase nach rechts; u ist etwa ein Achtel seiner Laenge. */
    private void plane(Canvas c, int kind, int side, float px, float py, float u) {
        int body = kind == Flyer.SCOUT ? 0xFF7E8C74 : kind == Flyer.TORPEDO ? 0xFF5E7086 : kind == Flyer.BOMBER ? 0xFF6B7782 : 0xFF8C9AA6;
        float fat = kind == Flyer.FIGHTER ? 0.75f : kind == Flyer.BOMBER ? 1.15f : 0.95f;
        shape(c, PAINT[side], px - 4 * u, py - 2.4f * u, px - 3 * u, py - 2.4f * u, px - 2 * u, py, px - 3.9f * u, py);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFBFE6F7);
        c.drawOval(px - 0.8f * u, py - 1.7f * u * fat, px + 1.6f * u, py + 0.3f * u, paint);
        shape(c, body, px - 4 * u, py - 0.5f * u, px + 2.8f * u, py - fat * u, px + 4 * u, py, px + 2.8f * u, py + fat * u, px - 1.5f * u, py + fat * u);
        float wing = kind == Flyer.SCOUT ? -1.9f * u : 0.25f * u;
        if (kind == Flyer.SCOUT) {
            stroke(0xFF333B44, 0.25f * u);
            c.drawLine(px, py, px - 0.4f * u, py + wing, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        rect(c, PAINT[side], px - 1.6f * u, py + wing - 0.25f * u, px + 1.6f * u, py + wing + 0.25f * u);
        stroke(0xFF333B44, 0.25f * u);
        c.drawLine(px + 4.1f * u, py - 1.5f * u, px + 4.1f * u, py + 1.5f * u, paint);
        paint.setStyle(Paint.Style.FILL);
        if (kind == Flyer.TORPEDO) torpedo(c, px, py + 1.9f * u, 1.3f * u, 1, 0xFFE2503F);
        if (kind == Flyer.SCOUT) barrel(c, px, py + 1.9f * u, 0.8f * u);
        if (kind == Flyer.BOMBER) for (int i = -1; i <= 1; i++) {
            paint.setColor(0xFF23292F);
            c.drawOval(px + (i * 1.6f - 0.6f) * u, py + 1.5f * u, px + (i * 1.6f + 0.6f) * u, py + 2.2f * u, paint);
        }
    }

    private void model(Canvas c, int slot, int type, int side, float mx, float my, float u, long now) {
        Sea.Ship p = new Sea.Ship();
        p.type = type;
        p.side = side;
        hull(c, slot, p, mx, my, u, 1, 0, now);
    }

    private void use() {
        Sea.Ship p = mine(current);
        if (p != null && p.item != 0 && p.down == 0 && !p.usable()) {
            tell("Erst muss das laufende Item enden", 1500);
            return;
        }
        used = SystemClock.uptimeMillis();
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        session.press(Sea.USE);
    }

    private static boolean on(float px, float py, float bx, float by, float r) { return Math.hypot(px - bx, py - by) < r; }

    @SuppressLint("ClickableViewAccessibility") // alles geht auch ueber Tasten
    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex(), id = e.getPointerId(i);
        float px = e.getX(i), py = e.getY(i);
        look();
        Sea.Ship p = mine(current);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                requestUnbufferedDispatch(e);
                if (current == null) break; // die Runde ist gerade zu Ende
                if (fleet(current)) {
                    int card = -1;
                    int[] cards = cards();
                    for (int k = 0; k < cards.length; k++) if (Math.abs(px - cardX(k)) < cardWidth() / 2 + 4 * dp && Math.abs(py - cardY()) < 50 * dp) card = cards[k];
                    if (swap) {
                        swap = false;
                        if (card < 0 || card == p.type) break;
                        if (card >= Sea.PLANES && !((Sea) current.world).boardable(current.slot)) {
                            tell(p.hp < Sea.HULL[p.type] ? "Ein Flugzeug bekommst du nur für ein Schiff ohne Schaden. Repariere es an einer Bohrinsel oder mit einem Item" : "Das Flugdeck ist beschädigt, gleich geht es wieder", 3500);
                            break;
                        }
                    }
                    if (card >= Sea.CARRIER) {
                        post(Sea.pick(card));
                        break;
                    }
                    if (card >= 0) {
                        session.press(card + 1 << Sea.CHOOSE);
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        break;
                    }
                }
                boolean wide = current.world.wide();
                if (shopRow(current)) {
                    int kind = 0;
                    for (int k = 1; k <= Sea.ITEMS; k++) if (Math.abs(px - shopX(k)) < shopStep() / 2 && py > shopY() - 28 * dp && py < shopY() + 42 * dp) kind = k;
                    if (kind > 0) {
                        buy((Sea) current.world, p, kind);
                        break;
                    }
                    if (shop) {
                        shop = false;
                        break;
                    }
                }
                if (big) {
                    command(px, py, p);
                    break;
                }
                if (px > mapX - 6 * dp && px < mapX + mapW + 6 * dp && py > mapY - 6 * dp && py < mapY + mapH + 14 * dp) {
                    big = true;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    break;
                }
                if (p == null) break;
                if (trading() && Math.abs(px - getWidth() / 2f) < 72 * dp && Math.abs(py - tradeY()) < 18 * dp) {
                    swap();
                    break;
                }
                Flyer f = flying(current);
                if (f != null && on(px, py, landX, landY, 52 * dp) && ((Sea) current.world).approach(f)) {
                    post(Sea.pick(Sea.LAND));
                    break;
                }
                if (f != null && carrying() && on(px, py, helmX, helmY, 42 * dp)) {
                    post(Sea.pick(Sea.HELM));
                    break;
                }
                int part = f != null ? -1 : part(p, px, py);
                if (part >= 0) {
                    wanted = Sea.deal(Sea.MEND + part);
                    buying = SystemClock.uptimeMillis() + 150;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    break;
                }
                if (wide && Math.abs(px - deepX) < 42 * dp * size && py > deepY - 22 * dp * size && py < deepY + 112 * dp * size) {
                    throttle = id;
                    throttle(py);
                    taken();
                } else if (Math.abs(px - padX) < step() * 2.8f && Math.abs(py - padY) < 34 * dp * size) {
                    stick = id;
                    if (wide) {
                        loose();
                        turn(px);
                        if (f == null) release();
                    } else {
                        order(px);
                        taken();
                    }
                } else if (f != null) {
                    if (on(px, py, fireX, fireY, 60 * dp)) trigger = id;
                    else if (away && Math.abs(px - helmX) < 50 * dp && Math.abs(py - helmY + 57 * dp) < 17 * dp) away = false;
                    else if (sight < 0) {
                        sight = id;
                        looking = false;
                        pressed = SystemClock.uptimeMillis();
                        tapX = px;
                        tapY = py;
                    }
                } else if (p.type == Sea.CARRIER && back(p) && on(px, py, fireX, fireY, 56 * dp)) post(Sea.pick(Sea.COCKPIT));
                else if (p.type == Sea.CARRIER && !back(p) && deck(px, py) >= 0) take(p, deck(px, py));
                else if (more((Sea) current.world, p) && Math.abs(px - moreX) < 38 * dp && Math.abs(py - moreY) < 18 * dp) shop = true;
                else if (p.type == Sea.SUB && Math.abs(px - depthX()) < 44 * dp * size && py > deepY - 22 * dp * size && py < deepY + 112 * dp * size) {
                    lever = id;
                    sink(py);
                } else if (((Sea) current.world).rockets(p) && on(px, py, rocketX, rocketY, 34 * dp)) rocket((Sea) current.world, p);
                else if (on(px, py, sonarX, sonarY, 34 * dp)) ping();
                else if (p.item == 0 && on(px, py, itemX, itemY, 38 * dp)) {
                    if (((Sea) current.world).shopping(p)) shop = true;
                    else tell(((Sea) current.world).hunt() ? "Items gibt es bei den Bohrinseln zu kaufen" : "Items gibt es bei eurer Basis und den Bohrinseln zu kaufen", 2000);
                } else if (on(px, py, itemX, itemY, 38 * dp)) use();
                else if (p.type == Sea.DESTROYER && on(px, py, chargeX, chargeY, 40 * dp)) third = id;
                else if (p.type == Sea.SUB && on(px, py, deckX, deckY, 36 * dp)) {
                    third = id;
                    if (!Sea.ready(p)) tell("Das Deckgeschütz geht nur ganz aufgetaucht", 1800);
                }
                else if (p.type == Sea.DESTROYER && on(px, py, dropX, dropY, 42 * dp)) {
                    second = id;
                    loading = SystemClock.uptimeMillis();
                }
                else if (p.type != Sea.CARRIER && on(px, py, fireX, fireY, 56 * dp)) {
                    if (p.type == Sea.BATTLESHIP) {
                        trigger = id;
                        loading = SystemClock.uptimeMillis();
                        spent = false;
                    } else if (p.type == Sea.SUB || wide && lock < 0) trigger = id;
                    else if (p.afloat()) fire();
                } else if (wide && away && Math.abs(px - aheadX()) < 50 * dp && Math.abs(py - aheadY()) < 20 * dp) away = false;
                else if (route.on() && Math.abs(px - getWidth() / 2f) < 70 * dp && Math.abs(py - pilotY()) < 19 * dp) release();
                else if (wide) {
                    if (sight >= 0) break;
                    sight = id;
                    looking = false;
                    pressed = SystemClock.uptimeMillis();
                    tapX = px;
                    tapY = py;
                } else if (p.type != Sea.SUB && p.afloat() && sight < 0 && current.world.phase == Game.PLAY) { // aufs Meer getippt
                    Sea w = (Sea) current.world;
                    int t = spot(w, p, px, py);
                    queued = looking = false;
                    pressed = SystemClock.uptimeMillis();
                    tapX = px;
                    tapY = py;
                    if (t >= 0) {
                        if (p.type == Sea.BATTLESHIP) { // schon zugewiesen: tippen feuert, halten feuert alle
                            trigger = id;
                            loading = pressed;
                            spent = false;
                            assigned = lock != t;
                        }
                        lock = t;
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    } else {
                        lock = -1;
                        sight = id;
                        drawn = true;
                        mark(p, px);
                    }
                }
                break;
            case MotionEvent.ACTION_MOVE:
                int s = e.findPointerIndex(stick), l = e.findPointerIndex(lever), a = e.findPointerIndex(sight);
                int g = e.findPointerIndex(throttle);
                if (current != null && current.world.wide()) {
                    if (stick >= 0 && s >= 0) turn(e.getX(s));
                    if (throttle >= 0 && g >= 0) {
                        throttle(e.getY(g));
                        if (p != null) taken();
                    }
                    if (lever >= 0 && l >= 0) sink(e.getY(l));
                    if (sight >= 0 && a >= 0) { // ziehen dreht den Blick
                        if (Math.hypot(e.getX(a) - tapX, e.getY(a) - tapY) > 14 * dp) looking = true;
                        if (looking) {
                            gaze = Sea.turn(gaze + (e.getX(a) - tapX) / getWidth() * 3.4f);
                            distance = Math.max(0.12f, Math.min(1, distance - (e.getY(a) - tapY) / getHeight() * 1.2f)); // hoch und runter: Weite
                            tapX = e.getX(a);
                            tapY = e.getY(a);
                            away = true; // bleibt so stehen, auch wenn das Schiff dreht
                        }
                    }
                    break;
                }
                if (stick >= 0 && s >= 0) {
                    order(e.getX(s));
                    if (p != null) taken();
                }
                if (lever >= 0 && l >= 0) sink(e.getY(l));
                if (sight >= 0 && a >= 0 && p != null) {
                    if (Math.abs(e.getX(a) - tapX) > 14 * dp) looking = true;
                    mark(p, e.getX(a));
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                lift(id);
                break;
            case MotionEvent.ACTION_UP:
                lift(id);
                letGo();
                break;
            case MotionEvent.ACTION_CANCEL:
                looking = true;
                drawn = false;
                sight = -1;
                letGo();
                break;
            default:
        }
        send();
        return true;
    }

    /** Startknoepfe an Deck, zwei mal zwei unten rechts. */
    private float deckOf(int kind, boolean up) { return up ? fireY + 6 * dp - (1 - kind / 2) * 82 * dp : fireX + 6 * dp - (1 - kind % 2) * 86 * dp; }

    /** Kommt gerade das eigene Flugzeug allein zurueck? */
    private boolean back(Sea.Ship p) {
        Flyer f = p == null || p != mine(current) ? null : ((Sea) current.world).flyers[current.slot];
        return f != null && f.mode == Flyer.HOME;
    }

    private int deck(float px, float py) {
        for (int k = 0; k < Flyer.KINDS; k++) if (on(px, py, deckOf(k, false), deckOf(k, true), 40 * dp)) return k;
        return -1;
    }

    private void take(Sea.Ship p, int kind) {
        if (!p.afloat() || current.world.phase != Game.PLAY) return;
        if (back(p)) tell("Dein Flugzeug muss erst landen", 2000);
        else if (p.broken[Sea.FRONT] > 0) tell("Das Flugdeck ist beschädigt, es wird gerade repariert", 2000);
        else post(Sea.pick(Sea.PLANES + kind));
    }

    private void mark(Sea.Ship p, float px) {
        Sea w = (Sea) current.world;
        float reach = w.range(p.type);
        sightAt = Math.max(p.x - reach, Math.min(p.x + reach, camX + (px - getWidth() / 2f) / tile));
    }

    private void lift(int id) {
        if (id == stick) {
            stick = -1;
            rudder = latched;
        }
        if (id == throttle) throttle = -1;
        if (id == lever) lever = -1;
        if (id == trigger) {
            trigger = -1;
            if (!spent && !assigned) shoot(false);
            assigned = false;
        }
        if (id == second) {
            second = -1;
            spread();
        }
        if (id == third) third = -1;
        if (id != sight) return;
        sight = -1;
        if (current != null && current.world.wide()) {
            if (!looking && mine(current) != null && current.world.phase == Game.PLAY) pick((Sea) current.world, mine(current), SystemClock.uptimeMillis() - pressed >= HOLD);
            return;
        }
        if (drawn) { // der Schuss faellt, sobald geladen ist
            queued = true;
            queuedUntil = SystemClock.uptimeMillis() + 7000;
            shoot(!looking && SystemClock.uptimeMillis() - pressed >= HOLD);
        }
        drawn = false;
    }

    private void letGo() {
        stick = lever = throttle = trigger = second = third = sight = -1;
        assigned = false;
        rudder = latched;
    }

    /** Knopf losgelassen: kurz getippt ein enger Faecher, gehalten ein breiter Teppich. */
    private void spread() {
        Sea.Ship p = mine(current);
        if (p == null || p.type != Sea.DESTROYER || !current.world.wide()) return;
        long now = SystemClock.uptimeMillis();
        carpet = now - loading >= HOLD;
        salvo = now + 130;
        send();
    }

    private boolean weapon(int code, boolean down) {
        Sea.Ship p = mine(current);
        if (flying(current) != null) {
            if (code == KeyEvent.KEYCODE_L || code == KeyEvent.KEYCODE_BUTTON_B) {
                if (down) post(Sea.pick(Sea.LAND));
            } else if (code == KeyEvent.KEYCODE_T) {
                if (down && carrying()) post(Sea.pick(Sea.HELM));
            } else if (code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER) keyTorpedo = down;
            else return false;
            return true;
        }
        if (code == KeyEvent.KEYCODE_T && back(p)) {
            if (down) post(Sea.pick(Sea.COCKPIT));
            return true;
        }
        if (p != null && p.type == Sea.CARRIER && code >= KeyEvent.KEYCODE_1 && code <= KeyEvent.KEYCODE_4) {
            if (down) take(p, code - KeyEvent.KEYCODE_1);
            return true;
        }
        if (code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER) {
            if (p == null || p.type == Sea.SUB) keyTorpedo = down;
            else if (p.type == Sea.BATTLESHIP) {
                if (down && !keyTorpedo) {
                    loading = SystemClock.uptimeMillis();
                    spent = false;
                }
                if (!down && keyTorpedo && !spent) shoot(false);
                keyTorpedo = down;
            } else if (down) fire();
        } else if (code == KeyEvent.KEYCODE_E || code == KeyEvent.KEYCODE_BUTTON_B) {
            if (down && !keyTorpedo) loading = SystemClock.uptimeMillis();
            if (!down && keyTorpedo) spread();
            keyTorpedo = down;
        }
        else if (code == KeyEvent.KEYCODE_C && trading()) {
            if (down) swap();
        } else if (code == KeyEvent.KEYCODE_F && down) ping();
        else if (code == KeyEvent.KEYCODE_R || code == KeyEvent.KEYCODE_BUTTON_X) keyCharge = down;
        else return false;
        return true;
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        look();
        boolean first = e.getRepeatCount() == 0;
        if (current != null && current.world.wide()) {
            if (code == KeyEvent.KEYCODE_A || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_D || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                keyRudder = code == KeyEvent.KEYCODE_A || code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
                if (stick < 0) loose();
                release();
                send();
                return true;
            }
            if (code == KeyEvent.KEYCODE_W || code == KeyEvent.KEYCODE_S) {
                if (first) course = Math.max(flying(current) != null ? 0 : -1, Math.min(2, course + (code == KeyEvent.KEYCODE_W ? 1 : -1)));
                if (mine(current) != null) taken();
                send();
                return true;
            }
        }
        if (code == KeyEvent.KEYCODE_M && current != null) {
            if (first) big = !big;
            return true;
        }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_D: if (first) course = Math.min(2, course + 1); break;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_A: if (first) course = Math.max(-2, course - 1); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_S: if (first) level = Math.min(LEVELS.length - 1, level + 1); break;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_W: if (first) level = Math.max(0, level - 1); break;
            case KeyEvent.KEYCODE_Q: case KeyEvent.KEYCODE_BUTTON_Y: if (first) use(); break;
            default: if (first && !weapon(code, true)) return super.onKeyDown(code, e);
        }
        if (mine(current) != null) taken();
        send();
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        look();
        if (keyRudder != 0 && (code == KeyEvent.KEYCODE_A || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_D || code == KeyEvent.KEYCODE_DPAD_RIGHT)) keyRudder = 0;
        else if (!weapon(code, false)) return super.onKeyUp(code, e);
        send();
        return true;
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
            insetLeft = insets.getDisplayCutout().getSafeInsetLeft();
            insetRight = insets.getDisplayCutout().getSafeInsetRight();
        }
        return insets;
    }

    /** Fuer die Erklaerseite. */
    float[] spots() {
        float left = insetLeft + 100 * dp, lookX = getWidth() * 0.62f, lookY = getHeight() * 0.42f, items = itemX - 24 * dp, itemsY = itemY - 22 * dp, pingX = sonarX - 22 * dp, pingY = sonarY - 20 * dp, chart = mapX - 4 * dp, chartY = mapY + mapH - 6 * dp;
        if (current == null || !current.world.wide()) return new float[] {padX - 2.3f * step(), padY - 30 * dp * size, fireX + 16 * dp, fireY - 34 * dp, dropX - 24 * dp, dropY - 20 * dp, chargeX + 24 * dp, chargeY - 22 * dp, items, itemsY, left, 30 * dp, getWidth() / 2f + 142 * dp, 56 * dp, pingX, pingY};
        if (flying(current) != null) return new float[] {deepX - 30 * dp * size, deepY - 24 * dp * size, padX + 2.3f * step(), padY - 30 * dp * size, lookX, lookY, fireX + 16 * dp, fireY - 40 * dp, landX - 34 * dp, landY - 28 * dp, helmX - 24 * dp, helmY - 26 * dp, left, 30 * dp, chart, chartY};
        if (((Sea) current.world).hunt()) return new float[] {deepX - 30 * dp * size, deepY - 24 * dp * size, depthX() + 30 * dp * size, deepY - 24 * dp * size, padX + 2.3f * step(), padY - 30 * dp * size, lookX, lookY, fireX + 16 * dp, fireY - 34 * dp, deckX - 20 * dp, deckY - 20 * dp, items, itemsY, pingX, pingY, left, 30 * dp, chart, chartY};
        return new float[] {deepX - 30 * dp * size, deepY - 24 * dp * size, padX + 2.3f * step(), padY - 30 * dp * size, lookX, lookY, fireX + 16 * dp, fireY - 34 * dp, dropX - 24 * dp, dropY - 20 * dp, chargeX + 24 * dp, chargeY - 22 * dp, items, itemsY, pingX, pingY, left, 30 * dp, chart, chartY};
    }

    // ---- Bild ----

    private float px(float wx) { return getWidth() / 2f + (wx - camX) * tile; }
    private float py(float wy) { return getHeight() - (BELOW - wy) * tile; }
    private boolean seen(float sx) { return sx > -14 * tile && sx < getWidth() + 14 * tile; }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        look();
        Session.View v = current;
        if (v == null) return; // die Uebersicht erscheint gleich
        Sea w = (Sea) v.world;
        hues(w.hunt());
        long now = SystemClock.uptimeMillis();
        float passed = Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        if (v != before) {
            for (int s = 0; s < Game.SLOTS; s++) {
                Sea.Ship p = w.ships[s];
                if (p == null) continue;
                boolean jump = fresh || Math.abs(x[s] - p.x) + Math.abs(p.y - y[s]) + Math.abs(p.z - z[s]) > 6;
                fromZ[s] = jump ? p.z : z[s];
                fromA[s] = jump ? p.angle : a[s];
                fromX[s] = jump ? p.x : x[s];
                fromY[s] = jump ? p.y : y[s];
                if (jump) turn[s] = p.dir;
            }
            for (int s = 0; s < Game.SLOTS; s++) {
                Flyer f = w.flyers[s];
                boolean jump = f == null || air[s] == null || fresh || Math.hypot(air[s].x - f.x, air[s].z - f.z) > 9;
                from[s] = f == null ? null : jump ? f : air[s];
            }
            arrived = now;
            react(v, w);
        }
        float t = Math.min(1.15f, (now - arrived) / 35f);
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship p = w.ships[s];
            if (p == null) continue;
            x[s] = fromX[s] + (p.x - fromX[s]) * t;
            y[s] = Math.max(0, fromY[s] + (p.y - fromY[s]) * t);
            z[s] = fromZ[s] + (p.z - fromZ[s]) * t;
            a[s] = Sea.turn(fromA[s] + Sea.turn(p.angle - fromA[s]) * t);
            turn[s] += (p.dir - turn[s]) * (1 - (float) Math.exp(-passed * 9));
        }
        for (int s = 0; s < Game.SLOTS; s++) {
            Flyer f = w.flyers[s], old = from[s];
            if (f == null || old == null || !w.sees(v.slot < 0 || w.ships[v.slot] == null ? -1 : w.ships[v.slot].side, f)) {
                air[s] = null;
                continue;
            }
            Flyer g = air[s] = new Flyer();
            g.kind = f.kind;
            g.side = f.side;
            g.mode = f.mode;
            g.hp = f.hp;
            g.load = f.load;
            g.burst = f.burst;
            g.safe = f.safe;
            g.v = f.v;
            g.x = old.x + (f.x - old.x) * t;
            g.y = old.y + (f.y - old.y) * t;
            g.z = old.z + (f.z - old.z) * t;
            g.bank = old.bank + (f.bank - old.bank) * Math.min(1, t);
            g.angle = Sea.turn(old.angle + Sea.turn(f.angle - old.angle) * t);
        }
        Sea.Ship own = mine(v);
        if (queued && (own == null || !own.afloat() || now > queuedUntil)) queued = false;
        if (own == null || !own.afloat() || own.type != Sea.BATTLESHIP || now > queuedUntil) {
            shots = 0;
            volley = false;
        }
        hold(own, now);
        if (own == null || !own.afloat()) drawn = false;
        if (lock >= 0 && (own == null || !own.afloat() || own.type == Sea.SUB || !valid(w, own))) lock = -1;
        if (own != null && own.gasp) level = 0;
        if (own != null) send(); // Tiefe und Ziel stimmen nur, solange jemand nachregelt
        int me = v.slot;
        if (me < 0) for (int s = 0; s < Game.SLOTS; s++) if (w.ships[s] != null && (me < 0 || w.ships[s].downs > w.ships[me].downs)) me = s;
        if (w.wide()) {
            if (me >= 0) drawWide(c, v, w, me, own, passed, now);
            return;
        }
        if (me >= 0) {
            Sea.Ship p = w.ships[me];
            float ease = fresh ? 1 : 1 - (float) Math.exp(-passed * 2.4f);
            tall += (TALL[p.type] - tall) * ease;
            tile = getHeight() / tall;
            float half = getWidth() / tile / 2, look = Math.min(half - Sea.LENGTH[p.type] / 2 - 3, half * 0.42f) * p.dir;
            if (!drawn) ahead += (look - ahead) * ease; // beim Zielen bleibt das Bild ruhig
            float want = p.down > 0 ? w.home(p.side) + Sea.ahead(p.side) * half * 0.55f : x[me] + ahead;
            if (w.phase == Game.END && w.winner >= 0 && (w.base[0] == 0 || w.base[1] == 0)) want = w.home(w.base[0] == 0 ? 0 : 1); // am Schluss die zerstoerte Basis zeigen
            want = Math.max(half - 5, Math.min(w.width() + 5 - half, want));
            camX = fresh ? want : camX + (want - camX) * (1 - (float) Math.exp(-passed * 4));
        }
        fresh = false;

        int team = v.slot < 0 ? -1 : w.ships[v.slot].side;
        int[] theme = THEMES[w.number % THEMES.length];
        drawBack(c, w, theme, now);
        for (Sea.Plane p : w.planes) drawPlane(c, p, now);
        for (Sea.Missile m : w.missiles) {
            int way = Math.cos(m.angle) > 0 ? 1 : -1;
            float mx = px(m.x + way * Sea.SOAR * Math.min(1.2f, (now - arrived) / 33f));
            if (!seen(mx)) continue;
            torpedo(c, mx, py(m.y), tile, way, PAINT[m.side]);
            puff(m.x - way * 2, m.y, Math.random() < 0.3 ? 0xD0FFB04A : 0xA0F2EFE8, 0.8f);
        }
        for (int i = 0; i < Sea.RIGS; i++) drawRig(c, w, i, 8, now);
        smoke += passed;
        boolean puff = smoke > 0.06f;
        if (puff) smoke = 0;
        for (Sea.Mine m : w.mines) if (seen(px(m.x))) mine(c, px(m.x), py(0.9f + 0.1f * (float) Math.sin(now / 500.0 + m.x)), tile * 0.62f, m.side);
        for (int s = 0; s < Game.SLOTS; s++) if (w.ships[s] != null && w.ships[s].afloat() && w.sees(team, s)) drawShip(c, v, w, s, puff, now);
        drawWeapons(c, w, team, puff, now);
        drawFront(c, theme, now);
        for (int side = 0; side < 2; side++) drawBase(c, w, side, team, now);
        drawShells(c, w);
        if (own != null && own.type != Sea.SUB && own.afloat() && w.phase == Game.PLAY && v.absent == null) drawAim(c, w, v.slot);
        drawEffects(c, w, passed, now);
        drawEchoes(c, w, team);
        for (Sea.Fog f : w.fogs) drawFog(c, f, now);
        for (int s = 0; s < Game.SLOTS; s++) if (w.ships[s] != null && w.ships[s].afloat() && w.sees(team, s)) drawTag(c, v, w, s);
        for (int s = 0; s < Game.SLOTS; s++) if (ordered(w, team, s) && seen(px(w.ships[s].orderX))) pennant(c, w.ships[s].order, px(w.ships[s].orderX), py(0), py(-11), v.name(s));
        drawPointers(c, w, me, team);
        drawPanel(c, v, w, team, now);
        if (fleet(v)) drawCards(c, own, v.slot, now);
        if (shop) swap = false;
        drawTrade(c);
        if (shopRow(v)) drawShop(c, w, own);
        else shop = false;
        drawMessage(c, v, w);
        if (big) drawBig(c, v, w, team, now);
        postInvalidateOnAnimation();
    }

    /** Dasselbe Spiel raeumlich, von hinten ueber das eigene Schiff geschaut. */
    private void drawWide(Canvas c, Session.View v, Sea w, int me, Sea.Ship own, float passed, long now) {
        Sea.Ship p = w.ships[me];
        int team = v.slot < 0 ? -1 : w.ships[v.slot].side;
        Flyer fly = w.piloting(me) ? air[me] : null;
        if (!away || v.slot < 0) gaze = fly != null ? fly.angle : a[me];
        float sx = x[me], sy = y[me], sz = z[me], heading = gaze, back = p.big() ? 58 : p.type == Sea.DESTROYER ? 42 : 36, up = p.big() ? 27 : p.type == Sea.DESTROYER ? 19 : 16;
        boolean over = w.phase == Game.END && w.winner >= 0 && (w.base[0] == 0 || w.base[1] == 0);
        if (fly != null && !over) {
            sx = fly.x;
            sy = fly.y * 0.55f;
            sz = fly.z;
            back = 24;
            up = 7 - fly.y;
        } else if (w.hunt() && p.down > 0) { // die Stelle des Untergangs von oben
            sy = 0;
            heading = (float) (now % 60000 / 60000.0 * 2 * Math.PI);
            back = 70;
            up = 32;
        } else if (over || p.down > 0) { // die zerstoerte Basis oder der eigene Hafen
            int side = over ? w.base[0] == 0 ? 0 : 1 : p.side;
            sx = w.home(side);
            sy = 0;
            sz = 0;
            heading = (side == 0 ? (float) Math.PI : 0) + (float) Math.sin(now / 4000.0) * 0.5f;
            back = 80;
            up = 30;
        }
        scene.follow(sx, sy, sz, heading, back, up, passed, getWidth(), getHeight());
        fresh = false;
        camX = fly != null ? fly.x : x[me];
        scene.draw(c, w, team, x, y, z, a, air, THEMES[w.number % THEMES.length], Math.min(1.2f, (now - arrived) / 33f), passed, now);
        if (own != null && w.phase == Game.PLAY && v.absent == null) {
            if (flying(v) != null && fly != null) drawSight(c, w, flying(v), fly);
            else if (own.afloat()) drawHelp(c, w, own, v.slot, now);
        }
        if (route.on() && flying(v) == null) {
            float nx = route.x[route.done], nz = route.z[route.done], deep = scene.under() ? sy : 0;
            scene.ring(c, nx, deep, nz, 7, FLAGS[0], 3 * dp);
            if (scene.at(nx, deep - 3, nz)) shadowed(c, "Wegpunkt " + (route.done + 1), scene.sx, scene.sy, 12 * dp, FLAGS[0], Paint.Align.CENTER);
        }
        for (Sea.Echo e : w.echoes) {
            if (team >= 0 && e.team != team || team < 0 && e.kind >= 4) continue;
            float age = (Sea.ECHO - e.life) / (float) Sea.ECHO;
            if (e.kind >= 4 && age < 0.31f) scene.ring(c, e.x, scene.under() ? e.y : 0, e.z, Math.max(1, age * 3.2f * Sea.PING), Math.round(170 * (1 - age / 0.31f)) << 24 | 0x7FF0D8, 3 * dp);
            if (e.kind >= 4 && own != null && own.sonar > Sea.CHARGING - Sea.ECHO - 5 && own.far(e.x, e.z) < 25) continue; // der eigene Ping verdeckt sonst das Schiff
            if (scene.at(e.x, scene.under() ? e.y : 0, e.z)) mark(c, w, e, scene.sx, scene.sy, Math.max(9 * dp, 5 * scene.focal / scene.depth), Math.round(255 * Math.min(1, e.life / 60f)) << 24, true);
        }
        if (own != null && own.type == Sea.DESTROYER && own.afloat() && !scene.under()) for (int s = 0; s < Game.SLOTS; s++) { // an der Oberflaeche: hierhin fahren
            Sea.Ship q = w.ships[s];
            if (q == null || q.side == own.side || !q.afloat() || !q.under() || !w.sees(own.side, s) || own.far(q.x, q.z) > Sea.KEEL * 2) continue;
            scene.ring(c, q.x, 0, q.z, 4, w.over(own, q) ? 0xFF7ED36B : 0xFFFFE24A, 3 * dp);
        }
        for (int s = 0; s < Game.SLOTS; s++) { // Namen und Zustand
            Sea.Ship q = w.ships[s];
            if (q == null || !q.afloat() || !w.sees(team, s) || !scene.at(x[s], y[s] - (q.big() ? 13 : q.type == Sea.DESTROYER ? 6.5f : 4), z[s])) continue;
            float tx = scene.sx, ty = scene.sy, half = Math.max(16 * dp, Math.min(40 * dp, scene.focal / scene.depth * 2)), far = scene.depth;
            if (s == v.slot && flying(v) == null) {
                ownBar(c, q, tx, Math.max(64 * dp, ty));
                continue;
            }
            if (far > (q.side == team ? 420 : 190) || tx < 0 || tx > getWidth()) continue;
            write(c, v.name(s), tx, ty - 3 * dp, Math.max(9 * dp, Math.min(15 * dp, 700 * dp / far)), LIGHT[q.side], Paint.Align.CENTER);
            rect(c, 0x80000000, tx - half, ty, tx + half, ty + 4 * dp);
            rect(c, q.hp * 3 <= Sea.HULL[q.type] ? 0xFFFF6A50 : 0xFF7ED36B, tx - half, ty, tx - half + 2 * half * q.hp / Sea.HULL[q.type], ty + 4 * dp);
        }
        for (int s = 0; s < Game.SLOTS; s++) { // dasselbe fuer Flugzeuge
            Flyer q = air[s];
            if (q == null || !scene.at(q.x, q.y - 2.2f, q.z)) continue;
            float tx = scene.sx, ty = s == v.slot ? Math.max(64 * dp, scene.sy) : scene.sy, half = s == v.slot ? 30 * dp : Math.max(12 * dp, Math.min(34 * dp, scene.focal / scene.depth * 2)), far = scene.depth;
            if (far > (q.side == team ? 420 : 260) || tx < 0 || tx > getWidth()) continue;
            if (s != v.slot || flying(v) == null) write(c, s == v.slot ? "Dein Flugzeug" : v.name(s), tx, ty - 3 * dp, Math.max(9 * dp, Math.min(14 * dp, 700 * dp / far)), LIGHT[q.side], Paint.Align.CENTER);
            rect(c, 0x80000000, tx - half, ty, tx + half, ty + 4 * dp);
            rect(c, q.hp * 3 <= Flyer.HULL[q.kind] ? 0xFFFF6A50 : 0xFF7ED36B, tx - half, ty, tx - half + 2 * half * q.hp / Flyer.HULL[q.kind], ty + 4 * dp);
        }
        for (int s = 0; s < Game.SLOTS; s++) if (!scene.under() && ordered(w, team, s) && scene.at(w.ships[s].orderX, 0, w.ships[s].orderZ)) {
            float fx = scene.sx, fy = scene.sy, tall = Math.max(26 * dp, 14 * scene.focal / scene.depth);
            pennant(c, w.ships[s].order, fx, fy, fy - tall, v.name(s));
        }
        drawPanel(c, v, w, team, now);
        if (own != null && own.afloat() && flying(v) == null) warn(c, w, own, now);
        if (fleet(v)) drawCards(c, own, v.slot, now);
        if (shop) swap = false;
        drawTrade(c);
        if (shopRow(v)) drawShop(c, w, own);
        else shop = false;
        drawMessage(c, v, w);
        if (big) drawBig(c, v, w, team, now);
        postInvalidateOnAnimation();
    }

    /** Ist gerade ein geortetes U-Boot dort, wo die Wasserbomben hinfallen? */
    private static boolean below(Sea w, Sea.Ship p) {
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship q = w.ships[s];
            if (q != null && q.side != p.side && q.afloat() && w.sees(p.side, s) && w.over(p, q)) return true;
        }
        return false;
    }

    // ---- Autopilot ----

    private float pilotY() { return padY - (away && current != null && current.world.wide() ? 38 * dp : 0); }

    /** Der Mensch uebernimmt das Steuer. */
    private void release() {
        if (!route.on()) return;
        route.clear();
        if (carrying()) post(Sea.halt());
        tell("Autopilot aus, du steuerst wieder selbst", 1800);
    }

    /** Am Fahrhebel gedreht: Nur das Tempo zu aendern laesst den Autopiloten an, Stopp und Gegenrichtung schalten ihn ab. */
    private void taken() {
        if (route.on() && (course == 0 || course * (current.world.wide() ? 1 : route.way) < 0)) release();
    }

    /** Ist das eigene Schiff der Traeger? Seine Route kennt auch der Spielstand, damit er sie ohne uns weiterfaehrt. */
    private boolean carrying() {
        Sea.Ship p = mine(current);
        return p != null && p.type == Sea.CARRIER && p.afloat();
    }

    private void pilot(Sea w, Sea.Ship p) {
        if (course == 0 || w.wide() && course < 0) course = 1;
        int pace = Math.abs(course);
        boolean there = route.steer(w, p, pace == 2 ? 1 : 0.57f);
        if (there) {
            course = 0;
            route.clear();
            sounds.play(Sounds.PICKUP);
            tell("Ziel erreicht, der Autopilot hält an", 2500);
        } else if (!w.wide()) course = route.way * pace;
    }

    private void drawPilot(Canvas c) {
        if (!route.on()) return;
        float mx = getWidth() / 2f, my = pilotY();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE02F7A3A);
        c.drawRoundRect(mx - 66 * dp, my - 15 * dp, mx + 66 * dp, my + 15 * dp, 15 * dp, 15 * dp, paint);
        write(c, "Autopilot " + (route.done + 1) + "/" + route.size + "  ✕", mx, my + 5 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.CENTER);
    }

    /** Die Route auf der Karte: Linie vom Schiff durch alle Wegpunkte. */
    private void drawRoute(Canvas c, Session.View v, Sea w, float left, float middle, float high, float k, boolean large) {
        if (!route.on() || v.slot < 0) return;
        float fx = left + x[v.slot] * k, fy = row(w, middle, high, k, z[v.slot], 0);
        for (int i = route.done; i < route.size; i++) {
            float tx = left + route.x[i] * k, ty = row(w, middle, high, k, route.z[i], 0);
            stroke(FLAGS[0], (large ? 2.5f : 1.3f) * dp);
            c.drawLine(fx, fy, tx, ty, paint);
            fx = tx;
            fy = ty;
        }
        paint.setStyle(Paint.Style.FILL);
        for (int i = route.done; i < route.size; i++) {
            float tx = left + route.x[i] * k, ty = row(w, middle, high, k, route.z[i], 0);
            paint.setColor(0xFF14181C);
            c.drawCircle(tx, ty, (large ? 10 : 2.8f) * dp, paint);
            paint.setColor(FLAGS[0]);
            c.drawCircle(tx, ty, (large ? 8.5f : 2) * dp, paint);
            if (large) write(c, String.valueOf(i + 1), tx, ty + 4 * dp, 11 * dp, 0xFF14181C, Paint.Align.CENTER);
        }
    }

    // ---- Grosse Karte und Befehle ----

    private boolean commands(Session.View v) { return mine(v) != null && !mine(v).left && v.world.phase == Game.PLAY && v.absent == null; }
    private float planStep() { return Math.min(118 * dp, (getWidth() - 24 * dp) / 5); }
    private float planX(int kind) { return ((Sea) current.world).hunt() ? getWidth() / 2f + (kind == 0 ? -0.5f : 0.5f) * planStep() : getWidth() / 2f + (kind - 2) * planStep(); }

    private void drawBig(Canvas c, Session.View v, Sea w, int team, long now) {
        boolean may = commands(v);
        rect(c, 0xC0101820, 0, 0, getWidth(), getHeight());
        float most = getWidth() - insetLeft - insetRight - 60 * dp, tall = getHeight() - (may ? 104 : 64) * dp;
        bigW = w.wide() ? Math.min(most, tall * w.width() / (2 * Sea.SPAN)) : most;
        bigH = w.wide() ? bigW * 2 * Sea.SPAN / w.width() : Math.min(tall, 150 * dp);
        bigX = getWidth() / 2f - bigW / 2;
        bigY = 36 * dp + (tall - bigH) / 2;
        drawMap(c, v, w, team, bigX, bigY, bigW, bigH, true, now);
        write(c, may ? planning == 0 ? "Autopilot: Wegpunkte der Reihe nach antippen. Neben die Karte tippen schließt sie" : "Befehl ans Team: Stelle antippen. Neben die Karte tippen schließt sie" : "Karte: antippen zum Schließen", getWidth() / 2f, bigY - 11 * dp, 14 * dp, 0xFFE8EDF1, Paint.Align.CENTER);
        for (int k = 0; may && k <= (route.on() ? 4 : 3); k++) {
            if (w.hunt() && k > 0 && k < 4) continue; // keine Teams, keine Befehle
            float bx = planX(k), by = bigY + bigH + 32 * dp, r = planStep() / 2 - 4 * dp;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(planning == k ? FLAGS[k] : 0xFF2B3640);
            c.drawRoundRect(bx - r, by - 18 * dp, bx + r, by + 18 * dp, 18 * dp, 18 * dp, paint);
            fit(c, k == 4 ? "Route löschen" : PLANS[k], bx, by + 5 * dp, 14 * dp, 2 * r - 14 * dp, planning == k ? 0xFF14181C : k == 4 ? 0xFFE8EDF1 : FLAGS[k]);
        }
    }

    /** Auf die grosse Karte getippt: Befehl waehlen, geben oder die Karte schliessen. */
    private void command(float px, float py, Sea.Ship p) {
        if (commands(current)) {
            for (int k = 0; k <= (route.on() ? 4 : 3); k++) if ((k == 0 || k == 4 || !((Sea) current.world).hunt()) && Math.abs(px - planX(k)) < planStep() / 2 && Math.abs(py - bigY - bigH - 32 * dp) < 24 * dp) {
                if (k == 4) release();
                else planning = k;
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                return;
            }
            if (px >= bigX && px <= bigX + bigW && py >= bigY && py <= bigY + bigH) {
                Sea w = (Sea) current.world;
                float k = bigW / w.width();
                if (planning == 0) { // die Karte bleibt offen fuer weitere Wegpunkte
                    if (p.afloat() && route.add(Math.max(w.west(p), Math.min(w.east(p), (px - bigX) / k)), w.wide() ? Math.max(4 - Sea.SPAN, Math.min(Sea.SPAN - 4, (py - bigY - bigH / 2) / k)) : 0)) {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        if (carrying()) post(w.way(route.x[route.size - 1], route.z[route.size - 1], route.size - route.done == 1));
                    }
                    return;
                }
                wanted = w.command(planning, (px - bigX) / k, w.wide() ? (py - bigY - bigH / 2) / k : 0);
                buying = SystemClock.uptimeMillis() + 150;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
        }
        big = false;
    }

    private static boolean ordered(Sea w, int team, int s) { return w.ships[s] != null && w.ships[s].order > 0 && (team < 0 || w.ships[s].side == team); }

    /** Fahne an der Stelle, fuer die ein Befehl gilt. */
    private void pennant(Canvas c, int kind, float sx, float foot, float top, String name) {
        float r = 15 * dp;
        stroke(0xFFFFFFFF, 2 * dp);
        c.drawLine(sx, foot, sx, top, paint);
        paint.setStyle(Paint.Style.FILL);
        shape(c, FLAGS[kind], sx, top, sx + r, top + r * 0.4f, sx, top + r * 0.8f);
        if (name != null) shadowed(c, PLANS[kind] + " (" + name + ")", sx, top - 5 * dp, 11 * dp, FLAGS[kind], Paint.Align.CENTER);
    }

    // ---- Beschaedigte Teile ----

    private static String partName(Sea w, Sea.Ship p, int part) {
        return part == Sea.RUDDER ? "Ruder" : part == Sea.ENGINE ? "Maschine" : p.type == Sea.CARRIER ? "Flugdeck" : p.type == Sea.SUB ? part == Sea.FRONT ? "Bugrohr" : "Heckrohr" : !w.wide() || p.type == Sea.DESTROYER ? "Geschütz" : part == Sea.FRONT ? "Turm vorn" : "Turm hinten";
    }

    /** Je zwei nebeneinander unter dem Zustand des Schiffs; das gerade reparierte ist umrandet. */
    private void drawParts(Canvas c, Sea w, Sea.Ship p) {
        for (int i = 0, n = 0; i < Sea.PARTS; i++) if (p.broken[i] > 0) {
            float bx = partsX + n % 2 * 82 * dp, by = partsY + n / 2 * 27 * dp;
            n++;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(p.fixing == i ? 0xFFFFD45A : 0xC014181C);
            c.drawRoundRect(bx - 1.5f * dp, by - 1.5f * dp, bx + 79.5f * dp, by + 24.5f * dp, 7 * dp, 7 * dp, paint);
            paint.setColor(0xFF7A2A20);
            c.drawRoundRect(bx, by, bx + 78 * dp, by + 23 * dp, 6 * dp, 6 * dp, paint);
            fit(c, partName(w, p, i), bx + 39 * dp, by + 14 * dp, 11.5f * dp, 72 * dp, 0xFFFFFFFF);
            bar(c, bx + 5 * dp, by + 16.5f * dp, 68 * dp, 1 - p.broken[i] / (float) Sea.MENDING, 0xFFFFD45A);
        }
    }

    /** Welches beschaedigte Teil liegt unter dem Finger? */
    private int part(Sea.Ship p, float px, float py) {
        if (!p.afloat()) return -1;
        for (int i = 0, n = 0; i < Sea.PARTS; i++) if (p.broken[i] > 0) {
            float bx = partsX + n % 2 * 82 * dp, by = partsY + n / 2 * 27 * dp;
            n++;
            if (px > bx - 2 * dp && px < bx + 80 * dp && py > by - 2 * dp && py < by + 26 * dp) return i;
        }
        return -1;
    }

    /** Hoehe auf der Karte: in 3D die Draufsicht, in 2D die Tiefe. */
    private static float row(Sea w, float middle, float high, float k, float wz, float wy) { return w.wide() ? middle + wz * k : middle + wy / Sea.DEPTH * high * 0.4f; }

    /** Zielhilfen auf dem Wasser: Schwenkbereiche und Tuerme, der Einschlag, oder der Lauf des Torpedos und wohin man vorhalten muss. */
    private void drawHelp(Canvas c, Sea w, Sea.Ship p, int slot, long now) {
        float ox = x[slot], oz = z[slot], heading = a[slot];
        if (Sea.ready(p)) {
            float reach = w.range(p.type), most = Sea.arc(p);
            scene.arc(c, ox, oz, reach, heading - most, heading + most, 0x60FFFFFF, 2 * dp);
            if (p.type == Sea.BATTLESHIP) scene.arc(c, ox, oz, reach - 5, heading + (float) Math.PI - most, heading + (float) Math.PI + most, 0x60FFC27A, 2 * dp);
            float[] at = aimed(w, p, slot);
            float view = (float) Math.atan2(at[1] - p.z, at[0] - p.x);
            boolean near = p.far(at[0], at[1]) <= reach + 1, any = false;
            for (int k = 0; k < (p.type == Sea.BATTLESHIP ? 2 : 1); k++) { // wohin die Tuerme gerade zeigen
                boolean aft = k == 1, ready = Sea.aimed(p, aft, view);
                any |= Sea.covers(p, aft, view);
                scene.dots(c, ox, 0, oz, heading + (aft ? (float) Math.PI + p.rear : p.fore), p.half() + 3, Math.min(reach, (float) p.far(at[0], at[1])), ready && near ? 0xFF7ED36B : 0xFFFFD45A);
            }
            int color = !near || !any ? 0xFFB9C4CE : lock >= 0 ? 0xFFFFD45A : 0xFFFFFFFF;
            float r = p.type == Sea.BATTLESHIP ? 5 : p.type == Sea.SUB ? 2.5f : 3.5f;
            scene.ring(c, at[0], -0.1f, at[1], r, color, 2.5f * dp);
            scene.ring(c, at[0], -0.1f, at[1], r * 0.4f, color, 2 * dp);
            if ((!near || !any) && p.type != Sea.SUB && scene.at(at[0], -2, at[1])) write(c, near ? "Dreh das Schiff, kein Geschütz reicht dorthin" : "außer Reichweite", scene.sx, scene.sy - 14 * dp, 12 * dp, color, Paint.Align.CENTER);
        }
        if (Sea.RELOAD[1][p.type] == 0) return;
        float level = scene.under() ? p.y : 0, course = Sea.muzzle(p, gaze);
        boolean loaded = w.primed(p, Sea.second(p, gaze)) > 0;
        if (p.type == Sea.DESTROYER) { // Faecher; gehalten geht er auf
            boolean held = (second >= 0 || keyTorpedo) && now - loading >= HOLD;
            for (int i = -1; i <= 1; i++) scene.dots(c, ox, level, oz, course + i * (held ? Sea.BROAD : Sea.TIGHT), 4, 114, loaded ? held ? 0xFFFFD45A : 0xFF9FE8FF : 0xFF7F94A4);
        } else scene.dots(c, ox, level, oz, course, p.half() + 2, 114, loaded ? 0xFF9FE8FF : 0xFF7F94A4);
        int best = -1;
        double near = 1.2;
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship q = w.ships[s];
            if (q == null || q.side == p.side || !q.afloat() || !w.sees(p.side, s) || p.type == Sea.SUB && p.y > 4 && Math.abs(q.y - p.y) > 3 && !w.rises(p.y, q) || p.far(q.x, q.z) > 105) continue;
            double off = Math.abs(Sea.turn(Math.atan2(q.z - p.z, q.x - p.x) - course));
            if (off >= near) continue;
            near = off;
            best = s;
        }
        if (best < 0) return;
        Sea.Ship q = w.ships[best];
        double time = p.far(q.x, q.z) / w.pace();
        time = p.far(q.x + q.v * q.cos() * (float) time, q.z + q.v * q.sin() * (float) time) / w.pace();
        float tx = q.x + q.v * q.cos() * (float) time, tz = q.z + q.v * q.sin() * (float) time;
        boolean good = Math.abs(Sea.turn(Math.atan2(tz - p.z, tx - p.x) - course)) < 0.07;
        scene.ring(c, tx, level, tz, 2.8f, good ? 0xFF7ED36B : 0xFFFF9A7C, 3 * dp);
        if (scene.at(tx, level - 1.5f, tz)) write(c, good ? "Torpedo jetzt!" : "Vorhalt", scene.sx, scene.sy - 6 * dp, 12 * dp, good ? 0xFF7ED36B : 0xFFFF9A7C, Paint.Align.CENTER);
    }

    /** Wohin die Geschuetze in 3D zielen: bestellte Stelle, zugewiesenes Ziel, ein Gegner in Blickrichtung oder einfach geradeaus. */
    private float[] aimed(Sea w, Sea.Ship p, int slot) {
        if (queued) return new float[] {markX, markZ};
        if (lock >= 0) return w.spot(slot, lock + 1 << 5);
        int best = -1;
        double near = 1;
        for (int s = 0; s < Game.SLOTS + 2; s++) {
            Sea.Ship q = s < Game.SLOTS ? w.ships[s] : null;
            if (s < Game.SLOTS ? q == null || q.side == p.side || !q.afloat() || q.y > 1.5f || !w.sees(p.side, s) : w.hunt() || s - Game.SLOTS == p.side) continue;
            float tx = q == null ? w.home(s - Game.SLOTS) : q.x, tz = q == null ? 0 : q.z;
            double far = p.far(tx, tz), off = Math.abs(Sea.turn(Math.atan2(tz - p.z, tx - p.x) - gaze)) / (0.08 + 8 / Math.max(8, far));
            if (far > w.range(p.type) || off >= near) continue;
            near = off;
            best = s;
        }
        if (best >= 0) return w.spot(slot, best + 1 << 5);
        return new float[] {p.x + (float) Math.cos(gaze) * distance * w.range(p.type), p.z + (float) Math.sin(gaze) * distance * w.range(p.type)};
    }

    /** Warnt vor Torpedos, die auf das Schiff zulaufen, und zeigt die Richtung. */
    private void warn(Canvas c, Sea w, Sea.Ship p, long now) {
        for (Sea.Torpedo t : w.torpedoes) {
            if (t.side == p.side || p.far(t.x, t.z) > Sea.WAKE || Math.abs(t.y - p.y) > 5) continue;
            double cos = Math.cos(t.angle), sin = Math.sin(t.angle), front = (p.x - t.x) * cos + (p.z - t.z) * sin, off = (p.z - t.z) * cos - (p.x - t.x) * sin;
            if (front < 0 || Math.abs(off) > p.half() + 3) continue;
            float away = Sea.turn(Math.atan2(t.z - p.z, t.x - p.x) - scene.yaw), mx = getWidth() / 2f, my = getHeight() * 0.36f, r = 66 * dp;
            double at = away - Math.PI / 2;
            float ox = (float) Math.cos(at), oy = (float) Math.sin(at), px = mx + ox * r * 1.5f, py = my + oy * r * 0.8f, k = 13 * dp;
            if (now / 160 % 3 > 0) shape(c, 0xFFFF4A30, px + ox * k, py + oy * k, px - ox * k * 0.6f - oy * k * 0.9f, py - oy * k * 0.6f + ox * k * 0.9f, px - ox * k * 0.6f + oy * k * 0.9f, py - oy * k * 0.6f - ox * k * 0.9f);
            shadowed(c, "Torpedo! Dreh ab", mx, my + 5 * dp, 17 * dp, 0xFFFF9A7C, Paint.Align.CENTER);
            return;
        }
    }

    /** Seekarte von oben: links die blaue, rechts die rote Basis. */
    private void drawMap(Canvas c, Session.View v, Sea w, int team, float left, float top, float wide, float high, boolean large, long now) {
        float k = wide / w.width(), u = large ? 2 : 1, middle = top + high / 2;
        boolean radar = team >= 0 && w.scans(team);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE0101820);
        c.drawRoundRect(left - 4 * dp, top - 4 * dp, left + wide + 4 * dp, top + high + 4 * dp, 7 * dp, 7 * dp, paint);
        light(c, w, team, left, top, wide, high, 0xFF0F2A3A, 0xFF2A6B8C, radar ? 0xFF14504A : 0);
        for (int i = 1; i < 8; i++) rect(c, 0x18FFFFFF, left + wide * i / 8, top, left + wide * i / 8 + 1, top + high);
        for (int i = 1; i < 4; i++) rect(c, 0x18FFFFFF, left, top + high * i / 4, left + wide, top + high * i / 4 + 1);
        if (radar) {
            float at = left + now % 2600 / 2600f * wide;
            rect(c, 0x607FF0D8, at - 2 * dp, top, at, top + high);
        }
        for (int side = 0; side < 2; side++) {
            float shore = (Sea.HOME + 10) * k, bx = left + w.home(side) * k;
            rect(c, 0xFFC9B27A, side == 0 ? left : left + wide - shore, top, side == 0 ? left + shore : left + wide, top + high);
            if (w.hunt()) continue;
            float r = 4.5f * dp * u;
            shape(c, w.base[side] > 0 ? DARK[side] : 0xFF56606A, bx - r, middle + r, bx - r, middle - r * 0.2f, bx, middle - r * 1.2f, bx + r, middle - r * 0.2f, bx + r, middle + r);
            if (large) write(c, Math.round(100f * w.base[side] / w.full) + "%", bx, middle + r + 15 * dp, 10 * dp, 0xFF14181C, Paint.Align.CENTER);
        }
        for (Sea.Fog f : w.fogs) {
            paint.setColor(0x90DDE3E8);
            c.drawCircle(left + f.x * k, middle + (w.wide() ? f.z * k : 0), Sea.FOGGY * k, paint);
        }
        for (int i = 0; i < Sea.RIGS; i++) {
            float qx = left + w.rig(i) * k, qy = middle + w.rigZ(i) * k, r = 5 * dp * u;
            shape(c, 0xFF14181C, qx - r, qy, qx, qy - r, qx + r, qy, qx, qy + r);
            r -= 1.4f * dp;
            shape(c, w.holder[i] < 0 ? 0xFFB9C4CE : PAINT[w.holder[i]], qx - r, qy, qx, qy - r, qx + r, qy, qx, qy + r);
            if (large) write(c, "Bohrinsel", qx, qy + r + 15 * dp, 11 * dp, 0xFFE8EDF1, Paint.Align.CENTER);
        }
        for (Sea.Mine m : w.mines) if (m.side == team) {
            paint.setColor(0xFF14181C);
            c.drawCircle(left + m.x * k, row(w, middle, high, k, m.z, 0), 1.6f * dp * u, paint);
        }
        Sea.Ship own = mine(v);
        Flyer mine = v.slot < 0 ? null : air[v.slot];
        if (own != null && flying(v) != null && mine != null) shape(c, 0x38FFFFFF, left + mine.x * k, middle + mine.z * k, left + mine.x * k + (float) Math.cos(scene.yaw - 0.7) * 60 * k, middle + mine.z * k + (float) Math.sin(scene.yaw - 0.7) * 60 * k, left + mine.x * k + (float) Math.cos(scene.yaw + 0.7) * 60 * k, middle + mine.z * k + (float) Math.sin(scene.yaw + 0.7) * 60 * k);
        else if (own != null && own.afloat()) { // Blickfeld und Reichweite
            float ox = left + x[v.slot] * k, oy = row(w, middle, high, k, z[v.slot], 0);
            double half = Math.atan(getWidth() / 2f / scene.focal);
            if (w.wide()) shape(c, 0x28FFFFFF, ox, oy, ox + (float) Math.cos(scene.yaw - half) * 85 * k, oy + (float) Math.sin(scene.yaw - half) * 85 * k, ox + (float) Math.cos(scene.yaw + half) * 85 * k, oy + (float) Math.sin(scene.yaw + half) * 85 * k);
            if (large && w.wide() && w.range(own.type) > 0) {
                stroke(0x60FFFFFF, 1.5f * dp);
                c.drawCircle(ox, oy, w.range(own.type) * k, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        if (own != null && flying(v) == null || carrying()) drawRoute(c, v, w, left, middle, high, k, large);
        for (Sea.Torpedo t : w.torpedoes) {
            if (!w.spies(team, t)) continue;
            blip(c, left + t.x * k, row(w, middle, high, k, t.z, t.y), t.angle, t.side, (large ? 1.7f : 1) * dp, large);
        }
        for (Sea.Missile m : w.missiles) {
            float qx = left + m.x * k, qy = row(w, middle, high, k, m.z, 0), r = 5 * dp * u, cos = (float) Math.cos(m.angle), sin = (float) Math.sin(m.angle);
            shape(c, 0xFFFFFFFF, qx + cos * r, qy + sin * r, qx - cos * r - sin * r * 0.7f, qy - sin * r + cos * r * 0.7f, qx - cos * r + sin * r * 0.7f, qy - sin * r - cos * r * 0.7f);
            r *= 0.65f;
            shape(c, 0xFFFF9A30, qx + cos * r, qy + sin * r, qx - cos * r - sin * r * 0.7f, qy - sin * r + cos * r * 0.7f, qx - cos * r + sin * r * 0.7f, qy - sin * r - cos * r * 0.7f);
        }
        for (Sea.Echo e : w.echoes) if (team < 0 ? e.kind < 4 : e.team == team) mark(c, w, e, left + e.x * k, row(w, middle, high, k, e.z, e.y), 4 * dp * u, Math.round(255 * Math.min(1, e.life / 60f)) << 24, large);
        paint.setStyle(Paint.Style.FILL);
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship p = w.ships[s];
            if (p == null || !p.afloat() || !w.charted(team, s)) continue;
            float qx = left + x[s] * k, qy = row(w, middle, high, k, z[s], y[s]), cos = (float) Math.cos(a[s]) * p.dir, sin = (float) Math.sin(a[s]), r = (p.type == Sea.CARRIER ? 6.5f : p.type == Sea.BATTLESHIP ? 5.5f : 4.3f) * dp * u;
            for (int i = 0; i < 2; i++) {
                float n = i == 0 ? r + 1.6f * dp : r, b = n * 0.62f;
                shape(c, i == 0 ? s == v.slot ? 0xFFFFE08A : 0xFFFFFFFF : p.under() ? DARK[p.side] : PAINT[p.side], qx + cos * n * 1.3f, qy + sin * n * 1.3f, qx - cos * n - sin * b, qy - sin * n + cos * b, qx - cos * n + sin * b, qy - sin * n - cos * b);
            }
            if (large) write(c, s == v.slot ? flying(v) != null ? "Dein Träger" : "Du" : v.name(s), qx, qy - r - 7 * dp, 12 * dp, LIGHT[p.side], Paint.Align.CENTER);
        }
        for (int s = 0; s < Game.SLOTS; s++) if (air[s] != null) { // Flugzeuge als kleine Kreuze
            float qx = left + air[s].x * k, qy = middle + air[s].z * k, cos = air[s].cos(), sin = air[s].sin(), r = 4.5f * dp * u;
            for (int i = 0; i < 2; i++) {
                stroke(i == 0 ? s == v.slot ? 0xFFFFE08A : 0xFFFFFFFF : PAINT[air[s].side], (i == 0 ? 2.6f : 1.3f) * dp * (large ? 1.5f : 1));
                c.drawLine(qx - cos * r, qy - sin * r, qx + cos * r, qy + sin * r, paint);
                c.drawLine(qx - sin * r, qy + cos * r, qx + sin * r, qy - cos * r, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            if (large) write(c, s == v.slot ? "Du" : v.name(s), qx, qy - r - 6 * dp, 12 * dp, LIGHT[air[s].side], Paint.Align.CENTER);
        }
        for (int s = 0; s < Game.SLOTS; s++) if (ordered(w, team, s)) {
            float fx = left + w.ships[s].orderX * k, fy = row(w, middle, high, k, w.ships[s].orderZ, 0);
            pennant(c, w.ships[s].order, fx, fy, fy - (large ? 26 : 13) * dp, large ? v.name(s) : null);
        }
    }

    /** Torpedo auf der Karte: heller Punkt mit Spur, auf der grossen auch wohin er laeuft. */
    private void blip(Canvas c, float qx, float qy, float angle, int side, float u, boolean course) {
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        stroke(0xFFFFFFFF, 1.6f * u);
        c.drawLine(qx, qy, qx - cos * 8 * u, qy - sin * 8 * u, paint);
        if (course) {
            stroke(LIGHT[side] & 0xFFFFFF | 0x90000000, 1.2f * dp);
            for (int i = 0; i < 6; i++) c.drawLine(qx + cos * (8 + i * 9) * dp, qy + sin * (8 + i * 9) * dp, qx + cos * (12 + i * 9) * dp, qy + sin * (12 + i * 9) * dp, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(qx, qy, 3 * u, paint);
        paint.setColor(PAINT[side]);
        c.drawCircle(qx, qy, 2 * u, paint);
    }

    /** Nebel des Krieges auf der Karte: dunkel, hell nur, wo das Team etwas sehen kann. whole: Farbe, wenn das Radar alles zeigt. */
    private void light(Canvas c, Sea w, int team, float left, float top, float wide, float high, int dark, int bright, int whole) {
        rect(c, team < 0 ? bright : whole != 0 ? whole : dark, left, top, left + wide, top + high);
        if (team < 0 || whole != 0) return;
        c.save();
        c.clipRect(left, top, left + wide, top + high);
        if (!w.hunt()) lit(c, w, w.home(team), 0, Sea.LOOKOUT, left, top, wide, high, bright);
        for (int i = 0; i < Sea.RIGS; i++) if (w.holder[i] == team) lit(c, w, w.rig(i), w.rigZ(i), Sea.TOWER, left, top, wide, high, bright);
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship p = w.ships[s];
            if (p != null && p.side == team && p.afloat()) lit(c, w, x[s], z[s], p.y < Sea.HIDDEN ? Sea.VIEW : Sea.VIEW * 0.4f, left, top, wide, high, bright);
            Flyer f = w.flyers[s];
            if (f != null && f.side == team) lit(c, w, f.x, f.z, Flyer.SIGHT[f.kind], left, top, wide, high, bright);
        }
        c.restore();
    }

    private void lit(Canvas c, Sea w, float wx, float wz, float reach, float left, float top, float wide, float high, int color) {
        float k = wide / w.width();
        if (w.wide()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            c.drawCircle(left + wx * k, top + high / 2 + wz * k, reach * k, paint);
        } else rect(c, color, left + (wx - reach) * k, top, left + (wx + reach) * k, top + high);
    }

    private static int mix(int a, int b, float t) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | Math.round((a >> shift & 0xFF) * (1 - t) + (b >> shift & 0xFF) * t);
        return out;
    }

    private float wave(float wx, long now) { return (float) (Math.sin(wx * 0.9 + now / 620.0) * 0.13 + Math.sin(wx * 0.37 - now / 900.0) * 0.12); }

    private void drawBack(Canvas c, Sea w, int[] theme, long now) {
        int wide = getWidth(), kind = w.number % THEMES.length, bands = 36;
        float water = py(0), low = getHeight();
        for (int i = 0; i < bands; i++) {
            paint.setColor(mix(theme[0], theme[1], i / (bands - 1f)));
            c.drawRect(0, water * i / bands, wide, water * (i + 1) / bands + 1, paint);
        }
        paint.setColor(kind == 2 ? 0xFFF4F1D8 : kind == 1 ? 0xFFFFE2A0 : 0xFFFFF6C8);
        c.drawCircle(wide * 0.72f - camX * 0.6f, water * (kind == 1 ? 0.72f : 0.42f), 3.2f * tile * 0.6f, paint);
        if (kind == 2) for (int i = 0; i < 40; i++) {
            paint.setColor((60 + i * 37 % 120) << 24 | 0xFFFFFF);
            c.drawCircle(wide * (i * 61 % 100) / 100f, water * (i * 37 % 80) / 100f, (0.7f + i % 3 * 0.4f) * dp, paint);
        }
        for (int i = 0; i < 9; i++) { // Wolken ziehen, ferne Inseln stehen
            float sx = ((i * 53 + i * i * 7 + now / 900f - camX * 0.25f) % 190 + 190) % 190 * tile * 0.7f - 12 * tile;
            puffs(c, sx, (2.4f + i * 37 % 7) * tile * 0.9f, (1.6f + i % 3 * 0.6f) * tile, (kind == 2 ? 0x30B9C4EA : 0xB0FFFFFF));
        }
        paint.setColor(theme[6]);
        for (int i = 0; i < 7; i++) {
            float sx = wide / 2f + (i * 41 + i * i % 5 * 4 - camX * 0.4f) * tile, r = (5 + i * 7 % 6) * tile;
            path.rewind();
            path.moveTo(sx - r * 1.5f, water + tile * 0.4f);
            path.cubicTo(sx - r * 0.6f, water - r * 0.2f, sx - r * 0.5f, water - r * 0.42f, sx, water - r * 0.36f);
            path.cubicTo(sx + r * 0.4f, water - r * 0.32f, sx + r * 0.6f, water - r * 0.06f, sx + r * 1.4f, water + tile * 0.4f);
            path.close();
            c.drawPath(path, paint);
        }
        for (int i = 0; i < bands; i++) {
            paint.setColor(mix(theme[2], theme[3], i / (bands - 1f)));
            c.drawRect(0, water + (low - water) * i / bands, wide, water + (low - water) * (i + 1) / bands + 1, paint);
        }
        for (int i = 0; i < 7; i++) { // Lichtstrahlen
            float sx = ((i * 17 - camX * 0.8f) % 110 + 110) % 110 * tile - 14 * tile, deep = (7 + i % 3 * 2) * tile;
            paint.setColor(kind == 2 ? 0x08FFFFFF : 0x12FFFFFF);
            path.rewind();
            path.moveTo(sx, water);
            path.lineTo(sx + 2.4f * tile, water);
            path.lineTo(sx + 6 * tile, water + deep);
            path.lineTo(sx + 1.2f * tile, water + deep);
            path.close();
            c.drawPath(path, paint);
        }
        paint.setColor(theme[5]); // Grund mit Tang und Steinen
        path.rewind();
        path.moveTo(0, low);
        for (int i = 0; i <= 80; i++) {
            float sx = wide * i / 80f, wx = camX + (sx - wide / 2f) / tile;
            path.lineTo(sx, py(Sea.DEPTH + 0.3f + (float) (Math.sin(wx * 0.31) * 0.3 + Math.sin(wx * 0.83) * 0.15)));
        }
        path.lineTo(wide, low);
        path.close();
        c.drawPath(path, paint);
        for (int i = 0; i < w.width() / 7; i++) {
            float sx = px(i * 7 + i * 31 % 50 / 10f), g = py(Sea.DEPTH + 0.5f);
            if (!seen(sx)) continue;
            if (i % 3 == 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(mix(theme[5], theme[3], 0.35f));
                c.drawOval(sx - tile, g - 0.7f * tile, sx + tile * 0.8f, g + 0.4f * tile, paint);
            } else for (int k = -1; k <= 1; k++) {
                stroke(mix(0xFF3E8E5A, theme[3], 0.45f), 0.18f * tile);
                float sway = (float) Math.sin(now / 700.0 + i + k) * 0.35f * tile, top = (1.2f + (i + k + 3) % 3 * 0.5f) * tile;
                path.rewind();
                path.moveTo(sx + k * 0.4f * tile, g);
                path.cubicTo(sx + k * 0.4f * tile - sway, g - top * 0.4f, sx + k * 0.5f * tile + sway, g - top * 0.7f, sx + k * 0.5f * tile + sway, g - top);
                c.drawPath(path, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Wasser vor den Ruempfen: ein Schleier mit Wellenkamm. */
    private void drawFront(Canvas c, int[] theme, long now) {
        int wide = getWidth(), n = 90;
        path.rewind();
        path.moveTo(0, getHeight());
        for (int i = 0; i <= n; i++) {
            float sx = wide * i / (float) n, wx = camX + (sx - wide / 2f) / tile;
            path.lineTo(sx, py(wave(wx, now)));
        }
        path.lineTo(wide, getHeight());
        path.close();
        paint.setColor(0x58000000 | theme[2] & 0xFFFFFF);
        c.drawPath(path, paint);
        path.rewind();
        for (int i = 0; i <= n; i++) {
            float sx = wide * i / (float) n, wx = camX + (sx - wide / 2f) / tile, sy = py(wave(wx, now));
            if (i == 0) path.moveTo(sx, sy);
            else path.lineTo(sx, sy);
        }
        stroke(0xB0E9F7FF, 0.13f * tile);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Hafen mit Halle, Kran, Kuestengeschuetz und Fahne. */
    private void drawBase(Canvas c, Sea w, int side, int team, long now) {
        int way = Sea.ahead(side);
        float sx = px(w.home(side)), u = tile * BUILT, g = py(-1);
        if (sx < -40 * u || sx > getWidth() + 40 * u) return;
        int[] theme = THEMES[w.number % THEMES.length];
        paint.setColor(theme[4]); // Land bis ueber den Rand hinaus
        path.rewind();
        path.moveTo(sx - way * 60 * u, g);
        path.lineTo(sx + way * 7 * u, g);
        path.lineTo(sx + way * 7.6f * u, py(0));
        path.lineTo(sx + way * 9 * u, py(4));
        path.lineTo(sx + way * 14 * u, py(Sea.DEPTH * 0.65f));
        path.lineTo(sx + way * 20 * u, py(Sea.DEPTH + 1));
        path.lineTo(sx + way * 20 * u, getHeight());
        path.lineTo(sx - way * 60 * u, getHeight());
        path.close();
        c.drawPath(path, paint);
        paint.setColor(mix(theme[4], 0xFF3B3226, 0.45f));
        path.rewind();
        path.moveTo(sx - way * 60 * u, py(1.2f));
        path.lineTo(sx + way * 7 * u, py(1.2f));
        path.lineTo(sx + way * 12 * u, py(Sea.DEPTH * 0.65f));
        path.lineTo(sx + way * 18 * u, getHeight());
        path.lineTo(sx - way * 60 * u, getHeight());
        path.close();
        c.drawPath(path, paint);
        rect(c, 0xFF6B747D, sx - way * 60 * u, g - 0.1f * u, sx + way * 7.2f * u, g + 0.8f * u); // Kai
        float hurt = 1 - w.base[side] / (float) w.full;
        if (w.base[side] == 0) {
            for (int i = 0; i < 11; i++) {
                float ox = (i - 5) * 1.05f * u, high = (0.5f + i * 29 % 13 / 10f) * u;
                shape(c, i % 2 == 0 ? 0xFF4A4F57 : mix(DARK[side], 0xFF2A2A2E, 0.6f), sx + ox - 0.8f * u, g, sx + ox - 0.2f * u, g - high, sx + ox + 0.9f * u, g);
            }
            if (Math.random() < 0.3) puff(w.home(side) + (float) Math.random() * 9 - 4.5f, -2, 0x80404349, 1.6f);
        } else {
            int wall = mix(PAINT[side], 0xFF3A3A40, 0.2f + hurt * 0.5f);
            float hx = sx - way * 2.6f * u;
            rect(c, wall, hx - 2.8f * u, g - 2.4f * u, hx + 2.8f * u, g); // Halle mit Saegedach
            for (int i = 0; i < 3; i++) shape(c, mix(DARK[side], 0xFF2A2A2E, 0.3f), hx + (-2.8f + i * 1.87f) * u, g - 2.4f * u, hx + (-2.8f + i * 1.87f) * u, g - 3.5f * u, hx + (-0.95f + i * 1.87f) * u, g - 2.4f * u);
            rect(c, 0xFF2B333B, hx - 1.4f * u, g - 1.7f * u, hx + 1.4f * u, g);
            for (int i = 1; i < 4; i++) rect(c, 0xFF45505A, hx - 1.4f * u, g - i * 0.45f * u, hx + 1.4f * u, g - (i * 0.45f - 0.08f) * u);
            float tx = sx + way * 1.4f * u; // Leitturm
            rect(c, 0xFF7C8A97, tx - 0.55f * u, g - 4 * u, tx + 0.55f * u, g);
            rect(c, 0xFFBFE6F7, tx - 0.85f * u, g - 4.7f * u, tx + 0.85f * u, g - 3.9f * u);
            rect(c, DARK[side], tx - u, g - 5 * u, tx + u, g - 4.65f * u);
            stroke(0xFFDCE4EA, 0.1f * u);
            c.drawLine(tx, g - 5 * u, tx, g - 7 * u, paint);
            float flap = (float) Math.sin(now / 200.0 + side) * 0.16f * u;
            shape(c, PAINT[side], tx, g - 7 * u, tx - way * 1.7f * u, g - 6.7f * u + flap, tx, g - 6 * u);
            float kx = sx - way * 6.6f * u; // Kran
            stroke(0xFFE0A63A, 0.22f * u);
            c.drawLine(kx, g, kx, g - 5 * u, paint);
            c.drawLine(kx, g - 4.6f * u, kx + way * 3.4f * u, g - 5.6f * u, paint);
            stroke(0xFF3B434C, 0.07f * u);
            c.drawLine(kx + way * 3.1f * u, g - 5.5f * u, kx + way * 3.1f * u, g - 3.9f * u, paint);
            float qx = sx + way * 4.6f * u; // Geschuetz
            stroke(0xFF3B434C, 0.32f * u);
            float kick = Math.max(0, w.battery[side] - 104) * 0.07f * u;
            c.drawLine(qx, g - 1.1f * u, qx + way * (2 * u - kick), g - 2 * u + kick * 0.4f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF59636E);
            c.drawCircle(qx, g - 0.7f * u, 0.85f * u, paint);
            rect(c, 0xFF59636E, qx - 0.85f * u, g - 0.7f * u, qx + 0.85f * u, g);
            for (int i = 0; i < Math.round(hurt * 6); i++) { // Risse
                float ox = hx + (-2.4f + i * 0.85f) * u, oy = g - (1.7f + i % 2 * 0.4f) * u;
                stroke(0xFF26282C, 0.13f * u);
                c.drawLine(ox, oy, ox + 0.3f * u, oy + 0.45f * u, paint);
                c.drawLine(ox + 0.3f * u, oy + 0.45f * u, ox + 0.05f * u, oy + 0.9f * u, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            if (hurt > 0.45f && Math.random() < 0.18 * hurt * 2) puff(w.home(side) - way * 2.5f, -4, 0x80404349, 1.5f);
        }
        float bw = 9 * u, bx = sx - bw / 2, by = g - 8.3f * u;
        rect(c, 0xA014181C, bx - 2 * dp, by - 2 * dp, bx + bw + 2 * dp, by + 0.7f * u + 2 * dp);
        rect(c, PAINT[side], bx, by, bx + bw * w.base[side] / w.full, by + 0.7f * u);
        write(c, side == team ? "Eure Basis" : "Basis " + TEAM[side], sx, by - 0.5f * u, Math.max(10 * dp, 0.9f * u), side == team ? 0xFFFFE08A : 0xFFFFFFFF, Paint.Align.CENTER);
    }

    private void drawShip(Canvas c, Session.View v, Sea w, int s, boolean puff, long now) {
        Sea.Ship p = w.ships[s];
        float sx = px(x[s]), u = tile, sy = py(y[s]);
        if (!seen(sx)) return;
        if (p.y < 0.6f) sy += wave(x[s], now) * u * (p.type == Sea.BATTLESHIP ? 0.6f : 1);
        float roll = p.y < 0.6f ? (float) Math.sin(now / 800.0 + s) * (p.type == Sea.BATTLESHIP ? 0.7f : 1.5f) : (p.y - fromY[s]) * p.dir * 60;
        if (Math.abs(p.v) > 0.03f && puff && p.y < 1) { // Bugwelle und Kielwasser
            bit(p.x + p.dir * p.half() * 0.95f, -0.1f, p.v * 12, -2 - (float) Math.random() * 2, 0.35f, 16, 0xFFEAF7FF);
            bit(p.x - p.dir * p.half(), 0.1f, (float) Math.random() - 0.5f, -0.6f, 0.5f, 5, 0xC0EAF7FF);
        }
        if (puff && p.type != Sea.SUB && Math.abs(p.v) > 0.03f && Math.random() < 0.5) puff(p.x - p.dir * (p.type == Sea.BATTLESHIP ? 2 : 0.5f), p.type == Sea.BATTLESHIP ? -7.8f : -3.2f, 0x50606870, 0.7f);
        if (puff && p.under() && Math.random() < 0.35) bit(p.x - p.dir * 3.4f, p.y, -p.v * 6, -1.6f, 1.2f, 0, 0x90DDF3FF);
        if (puff && p.hp * 2 <= Sea.HULL[p.type] && p.y < 1) puff(p.x + (float) Math.random() * 3 - 1.5f, -1.5f, p.hp * 4 <= Sea.HULL[p.type] ? 0xA0303238 : 0x70808790, 0.9f);
        if (p.turbo > 0 && puff) bit(p.x - p.dir * p.half(), 0.4f, -p.dir * 7, -2.5f, 0.4f, 12, 0xFFFFFFFF);
        paint.setStyle(Paint.Style.FILL);
        if (p.safe > 0 && now / 80 % 2 == 0) return;
        c.save();
        c.rotate(roll, sx, sy);
        float flat = Math.abs(turn[s]) < 0.15f ? 0.15f * Math.signum(turn[s] + 0.001f) : turn[s];
        hull(c, s, p, sx, sy, u, flat, kick(p), now);
        c.restore();
        if (p.armor > 0) {
            stroke(0xB0DCE4EA, 0.22f * u);
            c.drawOval(sx - (p.half() + 1.2f) * u, sy - 0.45f * p.half() * u - 2 * u, sx + (p.half() + 1.2f) * u, sy + 0.4f * p.half() * u + u, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /** Rueckstoss kurz nach dem Schuss. */
    private static float kick(Sea.Ship p) {
        int most = 0;
        for (int left : p.guns) most = Math.max(most, left);
        return Math.max(0, most - Sea.RELOAD[0][p.type] + 8) / 8f;
    }

    /** Wie viele Kanonen haben zwischen diesen beiden Staenden gefeuert? */
    private static int fired(Sea.Ship a, Sea.Ship b) {
        int n = 0;
        if (a.type != b.type) return 0; // getauscht, nicht geschossen
        for (int i = 0; i < Sea.BARRELS; i++) if (b.guns[i] > a.guns[i] + 3) n++;
        return n;
    }

    /** Zustand des eigenen Schiffs, etwas groesser als bei den anderen. */
    private void ownBar(Canvas c, Sea.Ship p, float sx, float top) {
        float half = 34 * dp;
        rect(c, 0xA0101418, sx - half - dp, top - dp, sx + half + dp, top + 7 * dp);
        rect(c, p.hp * 3 <= Sea.HULL[p.type] ? 0xFFFF6A50 : 0xFF7ED36B, sx - half, top, sx + half * (Math.min(2, 2f * p.hp / Sea.HULL[p.type]) - 1), top + 6 * dp);
    }

    /** Name und Zustand ueber dem Schiff. */
    private void drawTag(Canvas c, Session.View v, Sea w, int s) {
        Sea.Ship p = w.ships[s];
        float sx = px(x[s]), u = tile;
        if (!seen(sx)) return;
        float top = py(y[s]) - (p.type == Sea.BATTLESHIP ? 12.5f : p.type == Sea.DESTROYER ? 6.2f : 4) * u;
        if (p.crown) figures.crown(c, sx, top + 0.6f * u, 1.1f * u);
        if (s == v.slot) {
            if (p.afloat()) ownBar(c, p, sx, top);
            return;
        }
        write(c, v.name(s), sx, top - 0.4f * u - (p.crown ? 1.4f * u : 0), Math.max(10 * dp, u * 0.95f), LIGHT[p.side], Paint.Align.CENTER);
        rect(c, 0x80000000, sx - u * 3, top, sx + u * 3, top + u * 0.6f);
        rect(c, p.hp * 3 <= Sea.HULL[p.type] ? 0xFFFF6A50 : 0xFF7ED36B, sx - u * 3, top, sx + u * (-3 + 6f * p.hp / Sea.HULL[p.type]), top + u * 0.6f);
    }

    /** Schiff mit Kapitaen, Bug bei flat > 0 nach rechts, die Wasserlinie auf sy; u ist eine Einheit der Welt. */
    private void hull(Canvas c, int s, Sea.Ship p, float sx, float sy, float u, float flat, float kick, long now) {
        int color = color(p), shade = DARK[p.side], grey = 0xFF8794A0, dark = 0xFF5B6772, black = 0xFF333B44;
        c.save();
        c.translate(sx, sy);
        if (p.big()) u *= HUGE;
        c.scale(u * flat, u);
        if (p.type == Sea.CARRIER) {
            shape(c, 0xFF7A3A34, -6.4f, 0, 6.6f, 0, 5.6f, 1.5f, -5.8f, 1.5f);
            shape(c, grey, -7, -1.5f, -6.3f, 0.35f, 6.5f, 0.35f, 7.4f, -1.5f);
            shape(c, color, -6.7f, -0.75f, -6.55f, -0.35f, 6.75f, -0.35f, 6.95f, -0.75f);
            rect(c, 0xFF4D565F, -7.3f, -1.95f, 7.4f, -1.5f);
            rect(c, 0xFFE8EDF1, -6.6f, -2.02f, 6.9f, -1.93f);
            rect(c, dark, -0.6f, -3.3f, 1.9f, -1.95f);
            rect(c, grey, 0.3f, -4.3f, 1.5f, -3.3f);
            rect(c, 0xFFBFE6F7, 0.5f, -4.1f, 1.6f, -3.65f);
            shape(c, black, -0.5f, -4.4f, 0.1f, -4.4f, 0.2f, -3.2f, -0.6f, -3.2f);
            stroke(black, 0.1f);
            c.drawLine(0.9f, -4.3f, 0.9f, -6, paint);
            for (int i = 0; i < 3; i++) shape(c, i == 1 ? color : 0xFF97A4B0, -5.8f + i * 1.8f, -2, -4.4f + i * 1.8f, -2, -4.6f + i * 1.8f, -2.4f, -5.5f + i * 1.8f, -2.35f, -5.8f + i * 1.8f, -2.8f);
        } else if (p.type == Sea.BATTLESHIP) {
            shape(c, 0xFF7A3A34, -6, 0, 5.9f, 0, 5, 1.5f, -5.4f, 1.5f);
            shape(c, grey, -6.5f, -1.1f, -5.9f, 0.35f, 5.8f, 0.35f, 7, -1.5f, 4.2f, -1.2f);
            shape(c, color, -6.35f, -0.75f, -6.2f, -0.35f, 6.15f, -0.35f, 6.5f, -0.75f);
            rect(c, dark, -2.6f, -2.1f, 2.6f, -1.1f);
            rect(c, grey, -1.7f, -3.2f, 1.9f, -2.1f);
            rect(c, dark, 0.2f, -4.6f, 1.6f, -3.2f); // Bruecke
            rect(c, 0xFFBFE6F7, 0.5f, -4.4f, 1.75f, -3.85f);
            shape(c, black, -1.7f, -4.5f, -0.5f, -4.5f, -0.35f, -3.1f, -1.5f, -3.1f); // Schornstein
            rect(c, color, -1.68f, -4.15f, -0.45f, -3.8f);
            stroke(black, 0.12f);
            c.drawLine(0.6f, -4.6f, 0.6f, -6.4f, paint);
            c.drawLine(0, -5.7f, 1.2f, -5.7f, paint);
            for (int i = 0; i < 3; i++) turret(c, i == 0 ? 3 : i == 1 ? 4.7f : -4.3f, i == 1 ? -1.4f : i == 0 ? -1.7f : -1.2f, i == 2 ? -1 : 1, 0.62f, 2.3f - kick * 0.7f, 0.22f, grey, black);
        } else if (p.type == Sea.DESTROYER) {
            shape(c, 0xFF7A3A34, -3.9f, 0, 3.9f, 0, 3.2f, 1, -3.5f, 1);
            shape(c, grey, -4.25f, -0.75f, -3.9f, 0.3f, 3.8f, 0.3f, 4.6f, -1.25f, 2.6f, -0.85f);
            shape(c, color, -4.15f, -0.5f, -4.02f, -0.15f, 4, -0.15f, 4.2f, -0.55f);
            rect(c, dark, -1.6f, -1.6f, 1.7f, -0.75f);
            rect(c, grey, 0.3f, -2.7f, 1.6f, -1.6f);
            rect(c, 0xFFBFE6F7, 0.6f, -2.5f, 1.7f, -2.05f);
            shape(c, black, -1.1f, -2.8f, -0.2f, -2.8f, 0, -1.5f, -1, -1.5f);
            rect(c, color, -1.1f, -2.5f, -0.15f, -2.2f);
            stroke(black, 0.1f);
            c.drawLine(0.6f, -2.7f, 0.4f, -4.3f, paint);
            c.drawLine(0, -3.7f, 0.9f, -3.7f, paint);
            turret(c, 2.5f, -0.95f, 1, 0.45f, 1.5f - kick * 0.5f, 0.16f, grey, black);
            for (int i = 0; i < 3; i++) barrel(c, -2.3f - i * 0.62f, -1, 0.3f); // Wasserbomben am Heck
        } else {
            paint.setStyle(Paint.Style.FILL);
            shape(c, shade, -3.7f, 0.1f, -2.6f, 0.45f, -2.6f, 0.95f, -3.7f, 1.35f); // Ruder
            paint.setColor(black);
            c.drawOval(-3.75f, 0.68f - 0.55f * (float) Math.abs(Math.cos(now / 60.0)), -3.5f, 0.72f + 0.55f * (float) Math.abs(Math.cos(now / 60.0)), paint);
            paint.setColor(dark);
            c.drawRoundRect(-3.2f, -0.15f, 3.5f, 1.55f, 0.95f, 0.85f, paint);
            paint.setColor(mix(grey, 0xFFFFFFFF, 0.1f));
            c.drawRoundRect(-3, -0.12f, 3.35f, 0.75f, 0.8f, 0.45f, paint);
            rect(c, color, -2.6f, 0.62f, 3.3f, 0.95f);
            turret(c, 1.9f, -0.35f, 1, 0.24f, 1 - kick * 0.35f, 0.12f, grey, black); // Deckgeschuetz
            shape(c, grey, -0.9f, -0.05f, -0.65f, -1.35f, 0.75f, -1.35f, 1, -0.05f); // Turm
            shape(c, color, -0.78f, -0.7f, -0.7f, -1.1f, 0.83f, -1.1f, 0.9f, -0.7f);
            stroke(black, 0.13f);
            c.drawLine(0.3f, -1.35f, 0.3f, -2.3f, paint);
            c.drawLine(0.3f, -2.3f, 0.7f, -2.3f, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 3; i++) {
                paint.setColor(0xFFFFE9A8);
                c.drawCircle(-1.5f + i * 1.5f, 0.3f, 0.17f, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
        c.restore();
        // Kapitaen in seiner Farbe, auf der Bruecke oder im Turm
        float hx = p.big() ? 1.05f : p.type == Sea.DESTROYER ? 1 : -0.1f, hy = p.type == Sea.BATTLESHIP ? -5 : p.type == Sea.CARRIER ? -4.7f : p.type == Sea.DESTROYER ? -3.05f : p.y > 0.6f ? 0.35f : -1.55f;
        if (p.type == Sea.SUB && p.y > 0.6f) { // getaucht hinter dem Bullauge
            paint.setColor(0xFFBFE6F7);
            c.drawCircle(sx + 1.9f * u * flat, sy + 0.5f * u, 0.72f * u, paint);
            hx = 1.9f;
            hy = 0.6f;
        }
        figures.figure(c, s, sx + hx * u * flat, sy + hy * u, (p.type == Sea.SUB ? 0.75f : p.type == Sea.DESTROYER ? 0.95f : 0.72f) * u, flat > 0 ? World.RIGHT : World.LEFT, 0, p.gloomy());
        if (p.talent != 0) figures.outfit(c, p.talent, sx + hx * u * flat, sy + hy * u, (p.type == Sea.SUB ? 0.75f : p.type == Sea.DESTROYER ? 0.95f : 0.72f) * u, flat > 0 ? World.RIGHT : World.LEFT, now);
    }

    private void turret(Canvas c, float tx, float ty, int way, float r, float reach, float thick, int color, int black) {
        stroke(black, thick);
        c.drawLine(tx, ty, tx + way * reach, ty - reach * 0.42f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRoundRect(tx - r * 1.25f, ty - r * 0.75f, tx + r * 1.25f, ty + r * 0.75f, r * 0.5f, r * 0.5f, paint);
        rect(c, black, tx - r * 0.9f, ty + r * 0.6f, tx + r * 0.9f, ty + r * 0.85f);
    }

    private void barrel(Canvas c, float bx, float by, float r) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF4B5A3C);
        c.drawRoundRect(bx - r, by - r * 0.8f, bx + r, by + r * 0.8f, r * 0.35f, r * 0.35f, paint);
        rect(c, 0xFFE0A63A, bx - r * 0.25f, by - r * 0.8f, bx + r * 0.25f, by + r * 0.8f);
    }

    private void torpedo(Canvas c, float tx, float ty, float r, int way, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF39424B);
        c.drawRoundRect(tx - r * 1.5f, ty - r * 0.33f, tx + r * 1.5f, ty + r * 0.33f, r * 0.33f, r * 0.33f, paint);
        rect(c, color, way > 0 ? tx + r * 0.55f : tx - r * 1.05f, ty - r * 0.33f, way > 0 ? tx + r * 1.05f : tx - r * 0.55f, ty + r * 0.33f);
        shape(c, 0xFF39424B, tx - way * r * 1.2f, ty, tx - way * r * 1.8f, ty - r * 0.55f, tx - way * r * 1.8f, ty + r * 0.55f);
    }

    private void mine(Canvas c, float mx, float my, float r, int side) {
        stroke(0xFF23292F, r * 0.24f);
        for (int i = 0; i < 8; i++) {
            float ox = (float) Math.cos(i * Math.PI / 4) * r * 1.35f, oy = (float) Math.sin(i * Math.PI / 4) * r * 1.35f;
            c.drawLine(mx, my, mx + ox, my + oy, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF23292F);
        c.drawCircle(mx, my, r, paint);
        paint.setColor(PAINT[side]);
        c.drawCircle(mx, my, r * 0.42f, paint);
    }

    private void drawShells(Canvas c, Sea w) {
        float t = Math.min(1.2f, (SystemClock.uptimeMillis() - arrived) / 33f), u = tile;
        for (Sea.Shell b : w.shells) {
            float sx = px(b.x + b.vx * t), sy = py(b.y + b.vy * t);
            if (!seen(sx)) continue;
            stroke(0x60FFF1C0, 0.18f * u);
            c.drawLine(sx, sy, px(b.x - b.vx * 3), py(b.y - (b.vy - Sea.GRAVITY * 1.5f) * 3), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF23292F);
            c.drawCircle(sx, sy, (b.kind == Sea.Shell.BIG ? 0.42f : 0.27f) * u, paint);
            paint.setColor(LIGHT[b.side]);
            c.drawCircle(sx, sy, (b.kind == Sea.Shell.BIG ? 0.2f : 0.13f) * u, paint);
        }
    }

    private void drawWeapons(Canvas c, Sea w, int team, boolean puff, long now) {
        float t = Math.min(1.2f, (now - arrived) / 33f), u = tile;
        for (Sea.Torpedo b : w.torpedoes) {
            if (!w.spies(team, b)) continue;
            int way = Math.cos(b.angle) > 0 ? 1 : -1;
            float sx = px(b.x + way * Sea.RUN * t);
            if (!seen(sx)) continue;
            torpedo(c, sx, py(b.y), 0.72f * u, way, PAINT[b.side]);
            if (puff) bit(b.x - way * 1.3f, b.y, 0, -1.2f, 0.9f, 0, 0xA0E6F6FF);
        }
        for (Sea.Charge b : w.charges) {
            float sx = px(b.x), sy = py(b.y + (b.y < 0 ? 0.4f : 0.15f) * t);
            if (!seen(sx)) continue;
            c.save();
            c.rotate((b.y * 25 + b.x * 30) % 360, sx, sy);
            barrel(c, sx, sy, 0.6f * u);
            c.restore();
            if (puff && b.y > 0) bit(b.x, b.y - 0.5f, 0, -1.4f, 0.8f, 0, 0x90E6F6FF);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawPlane(Canvas c, Sea.Plane p, long now) {
        float t = Math.min(1.2f, (now - arrived) / 33f), u = tile * 1.1f, sx = px(p.x + Sea.ahead(p.side) * 0.75f * t), sy = py(-9);
        if (seen(sx)) bomber(c, sx, sy, u, Sea.ahead(p.side), PAINT[p.side], now);
    }

    private void bomber(Canvas c, float sx, float sy, float u, int way, int color, long now) {
        paint.setStyle(Paint.Style.FILL);
        c.save();
        c.translate(sx, sy);
        c.scale(u * way, u);
        shape(c, color, -2.9f, -1.6f, -2.1f, -1.6f, -1.6f, -0.3f, -2.8f, -0.3f);
        paint.setColor(0xFF7C8A97);
        c.drawOval(-3, -0.7f, 2.8f, 0.7f, paint);
        paint.setColor(0xFFBFE6F7);
        c.drawOval(0.9f, -0.75f, 2.2f, 0.05f, paint);
        paint.setColor(0xFF59636E);
        c.drawRoundRect(-1.2f, -0.05f, 1.4f, 0.4f, 0.2f, 0.2f, paint);
        paint.setColor(color);
        c.drawCircle(-1.4f, -0.1f, 0.33f, paint);
        float blade = 1.1f * (float) Math.abs(Math.cos(now / 40.0));
        rect(c, 0xC02B333B, 2.75f, -blade, 2.95f, blade);
        c.restore();
    }

    private void drawFog(Canvas c, Sea.Fog f, long now) {
        float sx = px(f.x);
        if (sx < -24 * tile || sx > getWidth() + 24 * tile) return;
        float full = Math.min(1, Math.min(f.life / 30f, (Sea.FOG - f.life) / 20f));
        for (int i = 0; i < 7; i++) {
            float ox = (i - 3) * 4.6f + (float) Math.sin(now / 900.0 + i * 2) * 0.6f, oy = -1.2f - i * 3 % 4 * 0.9f + (float) Math.sin(now / 700.0 + i) * 0.3f;
            puffs(c, sx + ox * tile, py(oy), 4.6f * tile * (0.5f + 0.5f * full), Math.round(150 * full) << 24 | (i % 2 == 0 ? 0xDDE3E8 : 0xC3CCD4));
        }
    }

    /** Wohin das Geschuetz schiesst: von selbst auf das naechste Ziel, beim Ziehen dorthin, wo der Finger es will. */
    private void drawAim(Canvas c, Sea w, int slot) {
        Sea.Ship p = w.ships[slot];
        boolean hand = drawn || queued || lock >= 0;
        if (!hand) return;
        float at = w.impact(slot, hand ? aim(p) : 0), from = x[slot] + p.dir * 2, dx = at - from, t = Sea.flight(dx), vy = -Sea.GRAVITY * t / 2 + Sea.MUZZLE / t;
        int color = hand ? 0xFFFFD45A : 0xFFFFFFFF;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor((hand ? 0xB0000000 : 0x55000000) | color & 0xFFFFFF);
        for (int i = 1; i < 24; i++) {
            float k = t * i / 24;
            c.drawCircle(px(from + dx * i / 24), py(-Sea.MUZZLE + vy * k + Sea.GRAVITY * k * k / 2), (hand ? 2.4f : 1.7f) * dp, paint);
        }
        float sx = px(at), sy = py(-0.4f), r = tile * (p.type == Sea.BATTLESHIP ? 1.6f : 1);
        stroke((w.charge(p) == 0 ? 0xF0000000 : 0x80000000) | color & 0xFFFFFF, 2 * dp);
        c.drawOval(sx - r * 1.3f, sy - r * 0.7f, sx + r * 1.3f, sy + r * 0.7f, paint);
        c.drawLine(sx - r * 1.8f, sy, sx + r * 1.8f, sy, paint);
        c.drawLine(sx, sy - r * 1.2f, sx, sy + r * 1.2f, paint);
        paint.setStyle(Paint.Style.FILL);
        if (!hand) return;
        float reach = w.range(p.type);
        if (Math.abs(at - p.x) > reach * 0.99f) write(c, lock >= 0 ? "außer Reichweite" : "weiter reicht es nicht", sx, sy - r * 1.6f, 12 * dp, 0xFFFFD45A, Paint.Align.CENTER);
    }

    /** Alle Ballen in einem Zug, damit sich halbdurchsichtige nicht ueberlagern. */
    private void puffs(Canvas c, float sx, float sy, float r, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        path.rewind();
        path.addCircle(sx - r * 0.55f, sy + r * 0.12f, r * 0.42f, Path.Direction.CW);
        path.addCircle(sx - r * 0.1f, sy - r * 0.16f, r * 0.52f, Path.Direction.CW);
        path.addCircle(sx + r * 0.42f, sy - r * 0.02f, r * 0.45f, Path.Direction.CW);
        path.addCircle(sx + r * 0.78f, sy + r * 0.2f, r * 0.3f, Path.Direction.CW);
        path.addCircle(sx + r * 0.1f, sy + r * 0.22f, r * 0.38f, Path.Direction.CW);
        c.drawPath(path, paint);
    }

    private void bit(float wx, float wy, float vx, float vy, float life, float weight, int color) {
        float[] b = bits[nextBit];
        bitColor[nextBit] = color;
        nextBit = (nextBit + 1) % BITS;
        b[0] = wx;
        b[1] = wy;
        b[2] = vx;
        b[3] = vy;
        b[4] = life;
        b[5] = weight;
    }

    /** Rauch steigt auf und wird dabei groesser (negative Schwere). */
    private void puff(float wx, float wy, int color, float life) { bit(wx, wy, (float) Math.random() - 0.5f, -1.5f, life, -1, color); }

    private void burst(float wx, float wy, int n, int color, float force) {
        for (int i = 0; i < n; i++) {
            double at = Math.random() * Math.PI * 2, v = force * Math.random();
            bit(wx, wy, (float) (Math.cos(at) * v), (float) (Math.sin(at) * v) - force * 0.4f, 0.5f + (float) Math.random() * 0.7f, 22, color);
        }
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    private void write(Canvas c, String s, float tx, float ty, float textSize, int color, Paint.Align align) {
        text.setTextSize(textSize);
        text.setColor(color);
        text.setTextAlign(align);
        c.drawText(s, tx, ty, text);
    }

    private void shadowed(Canvas c, String s, float tx, float ty, float textSize, int color, Paint.Align align) {
        write(c, s, tx + 1.5f * dp, ty + 1.5f * dp, textSize, 0xA0000000, align);
        write(c, s, tx, ty, textSize, color, align);
    }

    private void bar(Canvas c, float lx, float ty, float wide, float part, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xA014181C);
        c.drawRoundRect(lx, ty, lx + wide, ty + 9 * dp, 4 * dp, 4 * dp, paint);
        paint.setColor(color);
        if (part > 0) c.drawRoundRect(lx, ty, lx + Math.max(8 * dp, wide * Math.min(1, part)), ty + 9 * dp, 4 * dp, 4 * dp, paint);
    }

    private void rect(Canvas c, int color, float x1, float y1, float x2, float y2) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRect(Math.min(x1, x2), Math.min(y1, y2), Math.max(x1, x2), Math.max(y1, y2), paint);
    }

    private void shape(Canvas c, int color, float... p) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        path.rewind();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        path.close();
        c.drawPath(path, paint);
    }

    private void drawEffects(Canvas c, Sea w, float passed, long now) {
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < BITS; i++) {
            float[] b = bits[i];
            if (b[4] <= 0) continue;
            b[4] -= passed;
            if (b[5] > 0) b[3] += b[5] * passed;
            b[0] += b[2] * passed;
            b[1] += b[3] * passed;
            if (b[5] == 0 && b[1] < 0.1f || b[5] > 0 && b[1] > 0.6f && b[3] > 0) b[4] = 0; // Blasen platzen oben, Tropfen fallen ins Meer
            float sx = px(b[0]), sy = py(b[1]), left = Math.max(0, b[4]);
            int fade = Math.round((bitColor[i] >>> 24) * Math.min(1, left * 2)) << 24 | bitColor[i] & 0xFFFFFF;
            if (b[5] < 0) {
                paint.setColor(fade);
                c.drawCircle(sx, sy, tile * (1 - Math.min(0.65f, left * 0.6f)), paint);
            } else if (b[5] == 0) {
                stroke(fade, tile * 0.08f);
                c.drawCircle(sx, sy, tile * (0.14f + i % 4 * 0.06f), paint);
                paint.setStyle(Paint.Style.FILL);
            } else {
                paint.setColor(fade);
                c.drawCircle(sx, sy, tile * 0.2f * Math.min(1, left * 2 + 0.3f), paint);
            }
        }
        for (Sea.Blast b : w.blasts) {
            float sx = px(b.x), sy = py(b.y), t = Math.min(1, (b.age + (now - arrived) / 33f) / 15);
            if (!seen(sx)) continue;
            int fade = Math.round((1 - t) * 225) << 24;
            if (b.kind == Sea.Blast.SPLASH) { // Wassersaeule
                float high = (float) Math.sin(Math.min(1, t * 1.15) * Math.PI) * 3.4f * tile, wide = (0.5f + t * 0.5f) * tile;
                shape(c, fade | 0xEAF7FF, sx - wide, py(0), sx - wide * 0.35f, py(0) - high, sx + wide * 0.35f, py(0) - high, sx + wide, py(0));
                continue;
            }
            boolean deep = b.kind == Sea.Blast.DEEP;
            float big = tile * (b.kind == Sea.Blast.HIT ? 1.2f : deep ? 2.6f : b.kind == Sea.Blast.SUNK ? 4 : 7);
            paint.setColor(fade | (deep ? 0xBFE9FF : 0xFF7A1F));
            c.drawCircle(sx, sy, big * (0.35f + t * 0.65f), paint);
            paint.setColor(fade | (deep ? 0xFFFFFF : 0xFFF1B0));
            c.drawCircle(sx, sy, big * (0.28f + t * 0.35f), paint);
        }
    }

    /** Pfeile am Rand zeigen, was die Karte kennt und ausserhalb des Bildes liegt. */
    private void drawPointers(Canvas c, Sea w, int me, int team) {
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship p = w.ships[s];
            if (p == null || s == me || !p.afloat() || !w.charted(team, s)) continue;
            float sx = px(x[s]);
            int way = sx < -p.half() * tile ? -1 : sx > getWidth() + p.half() * tile ? 1 : 0;
            if (way == 0) continue;
            float ex = way < 0 ? insetLeft + 20 * dp : getWidth() - insetRight - 20 * dp, ey = Math.max(76 * dp, Math.min(getHeight() - 150 * dp, py(y[s]) + (s - 2.5f) * 9 * dp)), r = (13 - Math.min(5, Math.abs(p.x - camX) / 26)) * dp;
            for (int i = 0; i < 2; i++) {
                float k = i == 0 ? r + 2 * dp : r;
                shape(c, i == 0 ? 0xC014181C : color(p), ex + way * k, ey, ex - way * k * 0.75f, ey - k * 0.8f, ex - way * k * 0.3f, ey, ex - way * k * 0.75f, ey + k * 0.8f);
            }
        }
    }

    // ---- Anzeigen ----

    private boolean narrow(Sea w) {
        int many = 0;
        for (Sea.Ship p : w.ships) if (p != null) many++;
        return getWidth() / 2f - insetRight < (150 + 42 * many) * dp;
    }

    private void drawPanel(Canvas c, Session.View v, Sea w, int team, long now) {
        paint.setStyle(Paint.Style.FILL);
        int wide = getWidth(), h = getHeight(), seconds = Math.max(0, (Sea.LIMIT - w.clock + Game.RATE - 1) / Game.RATE);
        if (w.phase == Game.PLAY) shadowed(c, seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60, wide / 2f, 23 * dp, 17 * dp, seconds <= 20 ? 0xFFFF9A7C : 0xFFFFFFFF, Paint.Align.CENTER);
        if (w.wide()) { // Draufsicht statt Linie
            mapW = Math.min(170 * dp, wide * 0.26f) * (w.hunt() ? 0.72f : 1); // das kleinere Meer ist fast quadratisch
            mapH = mapW * 2 * Sea.SPAN / w.width();
            mapX = wide - insetRight - 18 * dp - mapW; // unter den Mitspielern, damit die Mitte frei bleibt
            mapY = 52 * dp;
            drawMap(c, v, w, team, mapX, mapY, mapW, mapH, false, now);
            if (w.hunt()) shadowed(c, "Ziel: " + w.goal() + " versenken", mapX + mapW / 2, mapY + mapH + 17 * dp, 12 * dp, 0xFFFFE08A, Paint.Align.CENTER);
            else for (int side = 0; side < 2; side++) {
                float bar = 0.46f * mapW, sx = side == 0 ? mapX : mapX + mapW - bar, by = mapY + mapH + 6 * dp, full = bar * w.base[side] / w.full;
                rect(c, 0x80101820, sx, by, sx + bar, by + 5 * dp);
                rect(c, PAINT[side], side == 0 ? sx : sx + bar - full, by, side == 0 ? sx + full : sx + bar, by + 5 * dp);
            }
        }
        // Karte: links und rechts die Basen mit ihrem Zustand, dazwischen die Schiffe
        boolean narrow = narrow(w); // dann rutscht die Karte unter die Liste der Mitspieler
        float half = (narrow ? 86 : 118) * dp, my = (narrow ? 64 : 47) * dp, left = wide / 2f - half, part = 2 * half / w.width();
        boolean radar = team >= 0 && w.scans(team);
        if (!w.wide()) {
        paint.setColor(radar ? 0xD00F3A35 : 0xA014181C);
        c.drawRoundRect(left - 8 * dp, my - 15 * dp, left + 2 * half + 8 * dp, my + 15 * dp, 9 * dp, 9 * dp, paint);
        mapX = left - 8 * dp;
        mapY = my - 15 * dp;
        mapW = 2 * half + 16 * dp;
        mapH = 24 * dp;
        if (!radar) light(c, w, team, left, my - 12 * dp, 2 * half, 19 * dp, 0x50000000, 0x3078C8F0, 0);
        if (radar) {
            float at = left + now % 2200 / 2200f * 2 * half;
            rect(c, 0x607FF0D8, at - 2 * dp, my - 13 * dp, at, my + 13 * dp);
        }
        rect(c, 0x707FC4E8, left + 12 * part, my - 0.7f * dp, left + 2 * half - 12 * part, my + 0.7f * dp);
        for (int side = 0; side < 2; side++) {
            float bx = left + w.home(side) * part;
            shape(c, w.base[side] > 0 ? PAINT[side] : 0xFF56606A, bx - 6 * dp, my + 3 * dp, bx - 6 * dp, my - 3 * dp, bx, my - 9 * dp, bx + 6 * dp, my - 3 * dp, bx + 6 * dp, my + 3 * dp);
            float bar = 0.75f * half, sx = side == 0 ? left : left + 2 * half - bar;
            rect(c, 0x60000000, sx, my + 8 * dp, sx + bar, my + 12 * dp);
            float full = bar * w.base[side] / w.full;
            rect(c, PAINT[side], side == 0 ? sx : sx + bar - full, my + 8 * dp, side == 0 ? sx + full : sx + bar, my + 12 * dp);
        }
        for (int i = 0; i < Sea.RIGS; i++) { // Bohrinseln als Rauten
            float qx = left + w.rig(i) * part, r = 6.5f * dp;
            shape(c, 0xFF14181C, qx - r, my, qx, my - r, qx + r, my, qx, my + r);
            r -= 1.5f * dp;
            shape(c, w.holder[i] < 0 ? 0xFFB9C4CE : PAINT[w.holder[i]], qx - r, my, qx, my - r, qx + r, my, qx, my + r);
        }
        for (Sea.Fog f : w.fogs) {
            paint.setColor(0x70DDE3E8);
            c.drawCircle(left + f.x * part, my, 7 * dp, paint);
        }
        for (Sea.Torpedo t : w.torpedoes) if (w.spies(team, t)) blip(c, left + t.x * part, my + t.y / Sea.DEPTH * 9 * dp, t.angle, t.side, 0.9f * dp, false);
        for (Sea.Missile m : w.missiles) {
            paint.setColor(0xFFFF9A30);
            c.drawCircle(left + m.x * part, my - 5 * dp, 2.6f * dp, paint);
        }
        for (Sea.Echo e : w.echoes) if (team < 0 ? e.kind < 4 : e.team == team) mark(c, w, e, left + e.x * part, my + e.y / Sea.DEPTH * 9 * dp, 4 * dp, Math.round(255 * Math.min(1, e.life / 60f)) << 24, false);
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship p = w.ships[s];
            if (p == null || !p.afloat() || !w.charted(team, s)) continue;
            float qx = left + x[s] * part, qy = my + y[s] / Sea.DEPTH * 9 * dp, r = p.type == Sea.BATTLESHIP ? 4.2f * dp : 3 * dp;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(s == v.slot ? 0xFFFFE08A : 0xFFFFFFFF);
            c.drawCircle(qx, qy, r + 1.6f * dp, paint);
            paint.setColor(color(p));
            c.drawCircle(qx, qy, r, paint);
        }
        for (int s = 0; s < Game.SLOTS; s++) if (ordered(w, team, s)) pennant(c, w.ships[s].order, left + w.ships[s].orderX * part, my, my - 13 * dp, null);
        }
        float rx = wide - insetRight - 14 * dp;
        for (int i0 = 2 * Game.SLOTS - 1; i0 >= 0; i0--) { // alle auf einen Blick, Teams beisammen: Farbe, Siege, Versenkte
            int s = i0 % Game.SLOTS;
            Sea.Ship p = w.ships[s];
            if (p == null || (w.hunt() ? 0 : p.side) != i0 / Game.SLOTS) continue;
            paint.setStyle(Paint.Style.FILL);
            boolean here = p.down == 0 || w.flyers[s] != null;
            paint.setColor((here ? 0xC0000000 : 0x50000000) | DARK[p.side] & 0xFFFFFF);
            c.drawRoundRect(rx - 38 * dp, 8 * dp, rx, 42 * dp, 8 * dp, 8 * dp, paint);
            paint.setColor((here ? 0xFF000000 : 0x60000000) | Figures.COLORS[s] & 0xFFFFFF);
            c.drawCircle(rx - 28 * dp, 18 * dp, 5.5f * dp, paint);
            write(c, "★" + p.wins, rx - 20 * dp, 22 * dp, 11 * dp, 0xFFFFD24A, Paint.Align.LEFT);
            write(c, !here ? "✕" : String.valueOf(p.downs), rx - 19 * dp, 37 * dp, 11 * dp, 0xFFE8EDF1, Paint.Align.CENTER);
            rx -= 42 * dp;
        }
        if (v.slot < 0) return;
        Sea.Ship p = w.ships[v.slot];
        float lx = insetLeft + 114 * dp;
        Flyer fly = flying(v);
        if (fly != null) { // was noch zu holen ist und was es dafuer braucht
            boolean lost = w.carrier(fly.side) == null, empty = fly.kind != Flyer.FIGHTER && fly.load == 0;
            coin(c, lx + 8 * dp, 15 * dp, p.coins, 0xFFFFE08A);
            shadowed(c, PLANES[fly.kind], lx + 48 * dp, 19 * dp, 13 * dp, 0xFFFFE08A, Paint.Align.LEFT);
            shadowed(c, lost ? empty || fly.kind == Flyer.FIGHTER ? "Kein Träger mehr, das Flugzeug dreht ab" : "Kein Träger mehr: letzter Angriff!" : empty ? "Leer: zum Nachladen landen" : fly.mode == Flyer.LANDING ? "Landet von selbst" : shot(w, fly) ? "Du wirst beschossen!" : fly.kind == Flyer.FIGHTER ? "Munition geht nicht aus" : "Nachladen: beim Träger landen", lx, 36 * dp, 11 * dp, lost || empty || shot(w, fly) ? 0xFFFF9A7C : 0xFFE8EDF1, Paint.Align.LEFT);
        } else if (p.down == 0) {
            coin(c, lx + (p.type == Sea.SUB ? 128 : 8) * dp, 15 * dp, p.coins, 0xFFFFE08A);
            float ey = 27 * dp;
            if (p.type == Sea.SUB) {
                shadowed(c, "Luft", lx, 19 * dp, 11 * dp, 0xFFE8EDF1, Paint.Align.LEFT);
                bar(c, lx + 38 * dp, 10 * dp, 74 * dp, p.air / (float) Sea.AIR, p.gasp || p.air * 4 < Sea.AIR ? now / 200 % 2 == 0 ? 0xFFFF4A30 : 0xFFFFA08C : 0xFF9FD8F5);
                shadowed(c, p.gasp ? "Auftauchen!" : p.loud() ? "Zu laut: Man hört dich!" : p.noisy > 0 && p.under() ? "Verraten durch den Schuss" : p.y >= Sea.HIDDEN && !w.hunt() ? "Unsichtbar für Schiffe" : p.under() ? "Nur aus der Nähe zu sehen" : "Zu sehen", lx, 36 * dp, 11 * dp, p.gasp || p.loud() ? 0xFFFF9A7C : p.y >= Sea.HIDDEN && p.noisy == 0 ? 0xFF7FF0D8 : 0xFFE8EDF1, Paint.Align.LEFT);
                ey = 43 * dp;
            }
            int n = 0; // laufende Items mit Restzeit
            int[] kinds = {Sea.RADAR, Sea.ARMOR, Sea.TURBO}, rest = {p.radar, p.armor, p.turbo}, whole = {Sea.SCAN, Sea.PLATED, Sea.BOOSTED};
            for (int i = 0; i < 3; i++) if (rest[i] > 0) {
                float ix = lx + (12 + 32 * n++) * dp;
                icon(c, kinds[i], ix, ey + 11 * dp, 11 * dp);
                bar(c, ix - 11 * dp, ey + 24 * dp, 22 * dp, rest[i] / (float) whole[i], 0xFFFFD45A);
            }
            partsX = lx;
            partsY = ey + (n > 0 ? 34 : 1) * dp;
            drawParts(c, w, p);
        }
        // Bedienung
        padX = insetLeft + 2.75f * step();
        padY = h - 40 * dp * size;
        deepX = insetLeft + 48 * dp * size;
        deepY = h - 186 * dp * size;
        deepY = Math.max(96 * dp, deepY);
        fireX = wide - insetRight - 64 * dp;
        fireY = h - 66 * dp;
        dropX = fireX - 98 * dp;
        dropY = h - 50 * dp;
        chargeX = fireX - 8 * dp;
        chargeY = fireY - 92 * dp;
        itemX = p.type == Sea.DESTROYER ? dropX - 18 * dp : fireX - 100 * dp;
        itemY = p.type == Sea.DESTROYER ? dropY - 84 * dp : fireY - 24 * dp;
        sonarX = p.type == Sea.DESTROYER ? itemX - 66 * dp : chargeX;
        sonarY = p.type == Sea.DESTROYER ? itemY + 14 * dp : chargeY;
        if (p.type == Sea.CARRIER) { // rechts unten sind die Startknoepfe
            itemX = sonarX = fireX - 166 * dp;
            itemY = fireY + 6 * dp;
            sonarY = fireY - 66 * dp;
        }
        if (fly != null && w.phase == Game.PLAY) {
            drawCockpit(c, w, fly, wide, h);
            return;
        }
        if (p.down > 0 || w.phase == Game.COUNTDOWN) return;
        boolean sub = p.type == Sea.SUB;
        if (w.wide()) {
            drawRudder(c);
            float top = Sea.top(p), speed = p.v / top;
            drawLever(c, deepX, THROTTLE, 2 - course, speed > 0.5f ? 1 - (speed - 0.5f) * 2 : speed >= 0 ? 2 - speed * 2 : 2 - speed * 2);
        } else drawTelegraph(c, p);
        if (sub) drawDepth(c, p);
        boolean wide3 = w.wide(), turned = wide3 && Sea.second(p, gaze);
        boolean guns = p.type == Sea.BATTLESHIP, held = guns && (trigger >= 0 || keyTorpedo) && now - loading >= HOLD;
        int whole = sub ? w.reload(p.type) : Sea.RELOAD[0][p.type];
        int broken = turned ? Sea.BACK : Sea.FRONT;
        boolean jammed = p.broken[broken] > 0 && (sub || p.type != Sea.BATTLESHIP || !wide3 || p.broken[Sea.BACK] > 0);
        if (p.type == Sea.CARRIER && back(p)) {
            Flyer f = w.flyers[v.slot];
            button(c, fireX, fireY, 43 * dp, "", 0, 1, false, 0xFF2D5E86);
            plane(c, f.kind, p.side, fireX, fireY - 8 * dp, 6 * dp);
            write(c, "Steuern", fireX, fireY + 22 * dp, 12 * dp, 0xFFFFFFFF, Paint.Align.CENTER);
        } else if (p.type == Sea.CARRIER) {
            for (int k = 0; k < Flyer.KINDS; k++) {
                float bx = deckOf(k, false), by = deckOf(k, true);
                button(c, bx, by, 36 * dp, "", p.broken[Sea.FRONT], Sea.MENDING, false, 0xFF2D5E86);
                plane(c, k, p.side, bx, by - 6 * dp, 5.5f * dp);
                fit(c, k == Flyer.TORPEDO ? "Torpedo" : PLANES[k], bx, by + 20 * dp, 11 * dp, 60 * dp, 0xFFFFFFFF);
            }
        } else if (jammed) button(c, fireX, fireY, 43 * dp, "Klemmt", p.broken[broken], Sea.MENDING, false, 0);
        else button(c, fireX, fireY, 43 * dp, sub ? "Torpedo" : guns ? held || volley ? "Alle!" : "Feuer" : lock >= 0 ? "Feuer halt" : wide3 ? "Feuer" : "Feuer frei", sub ? wide3 ? w.primed(p, turned) > 0 ? 0 : (turned ? p.tube2 : p.tube) - whole : p.loaded() > 0 ? 0 : p.tube - whole : w.charge(p), whole, trigger >= 0, !sub && !guns && lock >= 0 ? 0xFFD0561F : 0xFFB3352A);
        if (wide3 && sub) gauge(c, fireX, fireY + 21 * dp, new int[] {p.tube, p.tube2}, whole, "Bug", "Heck", 2);
        else if (guns) { // jede Kanone fuer sich, in 3D links die vorderen und rechts die hinteren
            for (int i = 0; i < w.barrels(p.type); i++) {
                if (wide3) fill(c, fireX + (i < 4 ? i / 2 * 15 - 20 : 18) * dp, fireY + (21 - i % 2 * 7.5f) * dp, 6.5f, 1 - p.guns[i] / (float) whole);
                else fill(c, fireX + (i - 1) * 22 * dp, fireY + 19 * dp, 1 - p.guns[i] / (float) whole);
            }
            for (int k = 0; wide3 && k < 2; k++) write(c, k == 0 ? "vorn" : "hinten", fireX + (k == 0 ? -12.5f : 17) * dp, fireY + 32 * dp, 8.5f * dp, (k == 0 ? Math.min(Math.min(p.guns[0], p.guns[1]), Math.min(p.guns[2], p.guns[3])) : Math.min(p.guns[4], p.guns[5])) == 0 ? 0xFFFFFFFF : 0xB0FFD45A, Paint.Align.CENTER);
        }
        else if (sub) for (int i = 0; i < p.tubes(); i++) // zwei Rohre am Bug: eines nach dem anderen laedt
            fill(c, fireX + (i * 2 - 1) * 13 * dp, fireY + 21 * dp, i < p.loaded() ? 1 : i > p.loaded() ? 0 : 1 - (p.tube - (p.tubes() - 1 - i) * (float) whole) / whole);
        if (p.type == Sea.DESTROYER) {
            button(c, dropX, dropY, 35 * dp, !wide3 ? "Torpedo" : (second >= 0 || keyTorpedo) && now - loading >= HOLD ? "Teppich" : "Fächer", turned ? p.tube2 : p.tube, w.reload(p.type), second >= 0 || keyTorpedo, 0xFF2D6E9E);
            if (wide3) gauge(c, dropX, dropY + 16 * dp, new int[] {p.tube2, p.tube}, w.reload(p.type), "links", "rechts", 1);
            button(c, chargeX, chargeY, 33 * dp, "Wasserb.", p.rack, Sea.RELOAD[2][p.type], third >= 0 || keyCharge, below(w, p) ? 0xFF3FAE4A : 0xFF56703E);
        }
        paint.setColor(p.usable() ? 0xFFF2A33A : 0x602B3640);
        c.drawCircle(itemX, itemY, (now - used < 130 ? 29 : 32) * dp, paint);
        if (p.item != 0) icon(c, p.item, itemX, itemY, 17 * dp);
        else write(c, "Item", itemX, itemY + 4 * dp, 12 * dp, 0x90E8EDF1, Paint.Align.CENTER);
        if (p.item2 != 0) icon(c, p.item2, itemX - 29 * dp, itemY - 24 * dp, 11 * dp);
        if (p.item3 != 0) icon(c, p.item3, itemX - 34 * dp, itemY + 3 * dp, 9 * dp);
        if (p.item == 0 && w.shopping(p)) {
            paint.setColor(0xFFE0B040);
            c.drawCircle(itemX, itemY, 32 * dp, paint);
            write(c, "Kaufen", itemX, itemY + 5 * dp, 14 * dp, 0xFF14181C, Paint.Align.CENTER);
        }
        moreX = p.type == Sea.DESTROYER || p.type == Sea.CARRIER ? itemX - 68 * dp : itemX; // was neben der Taste „Item“ frei ist
        moreY = p.type == Sea.DESTROYER ? itemY + 56 * dp : p.type == Sea.CARRIER ? itemY - 36 * dp : itemY + 46 * dp;
        if (more(w, p)) {
            paint.setColor(0xFFE0B040);
            c.drawRoundRect(moreX - 34 * dp, moreY - 13 * dp, moreX + 34 * dp, moreY + 13 * dp, 13 * dp, 13 * dp, paint);
            write(c, "Kaufen", moreX, moreY + 5 * dp, 14 * dp, 0xFF14181C, Paint.Align.CENTER);
        }
        deckX = fireX - 174 * dp;
        deckY = fireY + 10 * dp;
        if (sub) button(c, deckX, deckY, 28 * dp, "Geschütz", Sea.ready(p) ? p.guns[0] : Math.max(1, p.guns[0]), Sea.RELOAD[0][p.type], third >= 0 || keyCharge, 0xFFB3352A);
        rocketX = itemX;
        rocketY = itemY - 78 * dp;
        if (w.rockets(p)) button(c, rocketX, rocketY, 28 * dp, "Rakete", p.y > 1 ? Math.max(1, p.rocket) : p.rocket, Sea.ROCKETS, false, 0xFFC0452F);
        button(c, sonarX, sonarY, 27 * dp, "Sonar", p.sonar, Sea.CHARGING, false, 0xFF1F7F78);
        drawPilot(c);
        if (w.wide() && away) forward(c, aheadX(), aheadY());
    }

    /** Rechter Rand des Ruders. */
    private float rim() { return padX + 2.6f * step() + 3 * dp; }

    /** „Blick voraus“ sitzt unten in der Mitte oder, wenn das Ruder bis dorthin reicht, ueber dessen rechtem Ende. */
    private float aheadX() { return tight() ? rim() - 46 * dp : getWidth() / 2f; }

    private float aheadY() { return tight() ? padY - 25 * dp * size - 21 * dp : padY; }

    private boolean tight() { return getWidth() / 2f - 48 * dp < rim(); }

    /** Taste: Blick wieder nach vorn. */
    private void forward(Canvas c, float bx, float by) {
        paint.setColor(0xD02B3640);
        c.drawRoundRect(bx - 46 * dp, by - 15 * dp, bx + 46 * dp, by + 15 * dp, 15 * dp, 15 * dp, paint);
        write(c, "Blick voraus", bx, by + 5 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.CENTER);
    }

    /** Bedienung im Flugzeug: Ruder, Tempo, Waffe und, nah am Traeger, die Landung. */
    private void drawCockpit(Canvas c, Sea w, Flyer f, int wide, int h) {
        drawRudder(c);
        float pace = f.v / Flyer.SPEED[f.kind];
        drawLever(c, deepX, TEMPO, 2 - course, Math.max(0, Math.min(2, (1 - pace) / 0.19f)));
        String[] arms = {"MG", "Bombe", "Torpedo", "Wasserb."};
        boolean good = f.kind == Flyer.FIGHTER ? w.ahead(f) >= 0 : f.kind == Flyer.SCOUT && under(w, f);
        button(c, fireX, fireY, 43 * dp, arms[f.kind], f.kind != Flyer.FIGHTER && f.load == 0 ? 1 : 0, 1, trigger >= 0 || keyTorpedo, good ? 0xFF3FAE4A : 0xFFB3352A);
        if (f.kind != Flyer.FIGHTER) for (int i = 0; i < Flyer.LOAD[f.kind]; i++) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i < f.load ? 0xFFFFFFFF : 0x60000000);
            c.drawCircle(fireX + (i - (Flyer.LOAD[f.kind] - 1) / 2f) * 12 * dp, fireY + 22 * dp, 4 * dp, paint);
        }
        landX = Math.max(wide / 2f, Math.min(rim() + 46 * dp, dropX - 76 * dp)); // mittig, solange das Ruder nicht im Weg ist
        landY = h - 66 * dp; // mittig, aber unter Flugzeug und Zielring
        if (w.approach(f)) {
            button(c, landX, landY, 40 * dp, "Landen", 0, 1, false, 0xE02F7A3A);
        }
        helmX = dropX;
        helmY = dropY;
        if (carrying()) button(c, helmX, helmY, 34 * dp, "Träger", 0, 1, false, 0xFF2D5E86);
        if (away) forward(c, helmX, helmY - 57 * dp); // in der Mitte sitzt „Landen“
    }

    private static final String[] TEMPO = {"Schnell", "Mittel", "Langsam"};

    private static boolean shot(Sea w, Flyer f) {
        for (int from = 0; from < Game.SLOTS + 2; from++) if (w.flak(from, f)) return true;
        return false;
    }

    /** Wuerde der Aufklaerer mit seinen Wasserbomben jetzt treffen? */
    private static boolean under(Sea w, Flyer f) {
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship q = w.ships[s];
            if (q != null && q.side != f.side && q.afloat() && w.sees(f.side, s) && w.over(f, q)) return true;
        }
        return false;
    }

    /** Zielhilfen im Flugzeug: wo Bombe oder Wasserbombe aufschlaegt, wohin der Torpedo laeuft, oder der Vorhalt fuers MG. g ist geglaettet. */
    private void drawSight(Canvas c, Sea w, Flyer f, Flyer g) {
        float cos = g.cos(), sin = g.sin();
        if (f.kind == Flyer.FIGHTER) {
            int prey = w.ahead(f);
            float gx = getWidth() / 2f, gy = getHeight() / 2f;
            if (scene.at(g.x + cos * 30, g.y, g.z + sin * 30)) {
                gx = scene.sx;
                gy = scene.sy;
            }
            stroke(prey >= 0 ? 0xFF7ED36B : 0xB0FFFFFF, 2 * dp);
            c.drawCircle(gx, gy, 20 * dp, paint);
            for (int i = 0; i < 4; i++) c.drawLine(gx + (i == 0 ? 14 : i == 1 ? -14 : 0) * dp, gy + (i == 2 ? 14 : i == 3 ? -14 : 0) * dp, gx + (i == 0 ? 26 : i == 1 ? -26 : 0) * dp, gy + (i == 2 ? 26 : i == 3 ? -26 : 0) * dp, paint);
            paint.setStyle(Paint.Style.FILL);
            if (prey >= 0 && air[prey] != null && scene.at(air[prey].x, air[prey].y, air[prey].z)) {
                stroke(0xFF7ED36B, 2.5f * dp);
                c.drawCircle(scene.sx, scene.sy, Math.max(16 * dp, scene.focal / scene.depth * 4), paint);
                paint.setStyle(Paint.Style.FILL);
            }
            return;
        }
        if (f.load == 0) return;
        if (f.kind == Flyer.BOMBER) {
            float far = f.falling() * f.v, bx = g.x + cos * far, bz = g.z + sin * far;
            boolean hit = Math.hypot(bx - w.home(1 - f.side), bz) < Sea.FORT;
            for (int s = 0; s < Game.SLOTS; s++) {
                Sea.Ship q = w.ships[s];
                if (q == null || q.side == f.side || !q.afloat() || q.y > 1.5f || !w.sees(f.side, s)) continue;
                hit |= q.over(bx - q.v * q.cos() * f.falling(), bz - q.v * q.sin() * f.falling(), 1.6f);
            }
            scene.dots(c, g.x, 0, g.z, g.angle, 4, far, 0xFFFFFFFF);
            scene.ring(c, bx, -0.1f, bz, 4, hit ? 0xFF7ED36B : 0xFFFFFFFF, 3 * dp);
            scene.ring(c, bx, -0.1f, bz, 1.4f, hit ? 0xFF7ED36B : 0xFFFFFFFF, 2 * dp);
            return;
        }
        if (f.kind == Flyer.SCOUT) {
            float far = 12 * f.v;
            scene.ring(c, g.x + cos * far, -0.1f, g.z + sin * far, 4, under(w, f) ? 0xFF7ED36B : 0xFFFFFFFF, 3 * dp);
            for (int s = 0; s < Game.SLOTS; s++) {
                Sea.Ship q = w.ships[s];
                if (q == null || q.side == f.side || !q.afloat() || !q.under() || !w.sees(f.side, s)) continue;
                scene.ring(c, x[s], 0, z[s], 5, w.over(f, q) ? 0xFF7ED36B : 0xFFFFE24A, 3 * dp);
            }
            return;
        }
        scene.dots(c, g.x, 0, g.z, g.angle, 4, 108, 0xFF9FE8FF);
        int best = -1;
        double near = 1;
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship q = w.ships[s];
            if (q == null || q.side == f.side || !q.afloat() || q.y > 1.5f || !w.sees(f.side, s) || f.far(q.x, q.z) > 130) continue;
            double off = Math.abs(Sea.turn(Math.atan2(q.z - f.z, q.x - f.x) - f.angle));
            if (off >= near) continue;
            near = off;
            best = s;
        }
        if (best < 0) return;
        Sea.Ship q = w.ships[best];
        float time = (float) f.far(q.x, q.z) / w.pace(), tx = q.x + q.v * q.cos() * time, tz = q.z + q.v * q.sin() * time;
        boolean good = Math.abs(Sea.turn(Math.atan2(tz - f.z, tx - f.x) - f.angle)) < 0.07;
        scene.ring(c, tx, 0, tz, 3.2f, good ? 0xFF7ED36B : 0xFFFF9A7C, 3 * dp);
        if (scene.at(tx, -2, tz)) write(c, good ? "Torpedo jetzt!" : "Vorhalt", scene.sx, scene.sy - 6 * dp, 12 * dp, good ? 0xFF7ED36B : 0xFFFF9A7C, Paint.Align.CENTER);
    }

    // ---- Laden ----

    /** Echos eines Pings in 2D: Ringe an der Stelle, wo etwas war; vom Ursprung laeuft eine Welle hinaus. */
    private void drawEchoes(Canvas c, Sea w, int team) {
        for (Sea.Echo e : w.echoes) {
            if (team >= 0 && e.team != team || team < 0 && e.kind >= 4) continue;
            float sx = px(e.x), sy = py(e.y), age = (Sea.ECHO - e.life) / (float) Sea.ECHO;
            int fade = Math.round(255 * Math.min(1, e.life / 60f)) << 24;
            if (e.kind >= 4) {
                float r = Math.min(1, age * 3.2f) * Sea.PING * tile;
                if (age < 0.31f) {
                    stroke(Math.round(170 * (1 - age / 0.31f)) << 24 | 0x7FF0D8, 3 * dp);
                    c.drawCircle(sx, sy, r, paint);
                }
            }
            if (!seen(sx)) continue;
            mark(c, w, e, sx, sy, Math.max(9 * dp, 4 * tile), fade, true);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Ein Echo: zwei Ringe und was es war. */
    private void mark(Canvas c, Sea w, Sea.Echo e, float sx, float sy, float r, int fade, boolean named) {
        int color = e.kind >= 4 ? 0x7FF0D8 : w.hunt() ? 0xFFB9B0 : LIGHT[1 - e.team] & 0xFFFFFF;
        stroke(fade | color, 2 * dp);
        c.drawCircle(sx, sy, r, paint);
        c.drawCircle(sx, sy, r * 0.45f, paint);
        paint.setStyle(Paint.Style.FILL);
        if (named) write(c, e.kind >= 4 ? "Ping" : SHIPS[e.kind], sx, sy - r - 4 * dp, 11 * dp, fade | color, Paint.Align.CENTER);
    }

    /** Rakete auf das Schiff, das der Blickrichtung am naechsten liegt; in 2D auf das naechste. */
    private void rocket(Sea w, Sea.Ship p) {
        if (!p.afloat() || w.phase != Game.PLAY) return;
        if (p.rocket > 0) tell("Die Rakete lädt noch " + (p.rocket + Game.RATE - 1) / Game.RATE + " Sekunden", 1500);
        else if (p.y > 1) tell("Erst auftauchen", 1500);
        else {
            int best = -1;
            double near = 1e9;
            for (int s = 0; s < Game.SLOTS; s++) if (w.reachable(p, s)) {
                Sea.Ship q = w.ships[s];
                double far = p.far(q.x, q.z), by = w.wide() ? Math.abs(Sea.turn(Math.atan2(q.z - p.z, q.x - p.x) - gaze)) * 400 + far : far;
                if (by >= near) continue;
                near = by;
                best = s;
            }
            if (best < 0) {
                tell("Kein Schiff in Sicht. Radar oder euer Team kann eines finden", 2500);
                return;
            }
            wanted = Sea.rocket(best);
            buying = SystemClock.uptimeMillis() + 150;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
    }

    private void ping() {
        Sea.Ship p = mine(current);
        if (p == null || !p.afloat() || current.world.phase != Game.PLAY) return;
        if (p.sonar > 0) {
            tell("Das Sonar lädt noch " + (p.sonar + Game.RATE - 1) / Game.RATE + " Sekunden", 1500);
            return;
        }
        wanted = Sea.deal(Sea.PINGS);
        buying = SystemClock.uptimeMillis() + 150;
        sounds.play(Sounds.BEEP);
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private float shopStep() { return Math.min(58 * dp, (getWidth() - 30 * dp) / Sea.ITEMS); }
    private float shopX(int kind) { return getWidth() / 2f + (kind - 1 - (Sea.ITEMS - 1) / 2f) * shopStep(); }
    /** Wird gerade ein Schiff ausgesucht? Bei der Jagd gibt es nur U-Boote. */
    private boolean fleet(Session.View v) { return choosing(v) && !((Sea) v.world).hunt() || swap && trading(); }

    /** Laesst sich das Schiff gerade tauschen? */
    private boolean trading() { return mine(current) != null && current.absent == null && current.world.hold == 0 && ((Sea) current.world).tradable(current.slot); }

    private float tradeY() { return current.world.wide() ? 46 * dp : (narrow((Sea) current.world) ? 118 : 100) * dp; }

    private void swap() {
        swap = !swap;
        shop = false;
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void drawTrade(Canvas c) {
        if (!trading() || big) {
            swap = false;
            return;
        }
        if (shop && !swap) return;
        float cx = getWidth() / 2f, cy = tradeY();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xA014181C);
        c.drawRoundRect(cx - 67 * dp, cy - 15 * dp, cx + 67 * dp, cy + 15 * dp, 15 * dp, 15 * dp, paint);
        paint.setColor(0xFFE0B040);
        c.drawRoundRect(cx - 65 * dp, cy - 13 * dp, cx + 65 * dp, cy + 13 * dp, 13 * dp, 13 * dp, paint);
        write(c, swap ? "Behalten" : "Schiff tauschen", cx, cy + 5 * dp, 14 * dp, 0xFF14181C, Paint.Align.CENTER);
    }
    private float shopY() { return fleet(current) ? cardY() - 100 * dp : getHeight() * 0.45f; }

    /** Steht die Reihe mit Items gerade da? Vor dem Start, beim Warten auf ein neues Schiff und nach „Kaufen“. */
    private boolean shopRow(Session.View v) {
        Sea.Ship p = mine(v);
        if (p == null || v.absent != null || v.world.hold > 0 || p.left) return false;
        return v.world.phase == Game.COUNTDOWN ? v.world.timer > 3 * Game.RATE : ((Sea) v.world).shopping(p) && flying(v) == null && (p.down > 0 || shop);
    }

    /** Ist an Bord neben dem ersten Item noch Platz und der Laden nah? Dann gibt es eine eigene Taste. */
    private boolean more(Sea w, Sea.Ship p) { return p.item != 0 && p.afloat() && w.shopping(p); }

    private void buy(Sea w, Sea.Ship p, int kind) {
        if (w.phase == Game.PLAY && p.coins < Sea.PRICES[kind]) {
            tell("Zu wenig Münzen. Jedes versenkte Schiff bringt " + Sea.BOUNTY + (w.air() ? ", ein Flug mit Treffer und Landung " + Sea.SORTIE : ""), 2200);
            return;
        }
        wanted = Sea.deal(kind);
        buying = SystemClock.uptimeMillis() + 150;
        shop = false;
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void drawShop(Canvas c, Sea w, Sea.Ship p) {
        boolean free = w.phase == Game.COUNTDOWN;
        float half = shopStep() / 2, y = shopY(), r = Math.min(20 * dp, half - 5 * dp);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE014181C);
        c.drawRoundRect(shopX(1) - half - 6 * dp, y - 46 * dp, shopX(Sea.ITEMS) + half + 6 * dp, y + (free ? 28 : 44) * dp, 12 * dp, 12 * dp, paint);
        write(c, free ? p.item == 0 ? "Ein Item bekommst du gratis: Such dir eines aus" : "Du startest mit: " + Picker.title(Game.SEA, p.item) : (w.hunt() ? "Laden: Du hast " : "Hafenladen: Du hast ") + p.coins + (p.coins == 1 ? " Münze" : " Münzen"), getWidth() / 2f, y - 29 * dp, 13 * dp, 0xFFFFE08A, Paint.Align.CENTER);
        for (int k = 1; k <= Sea.ITEMS; k++) {
            boolean dear = !free && p.coins < Sea.PRICES[k];
            paint.setColor(free && p.item == k ? 0xFFF2A33A : dear ? 0xFF20272E : 0xFF3A4652);
            c.drawRoundRect(shopX(k) - half + 2 * dp, y - 23 * dp, shopX(k) + half - 2 * dp, y + 23 * dp, 9 * dp, 9 * dp, paint);
            icon(c, k, shopX(k), y, r);
            if (dear) rect(c, 0x9014181C, shopX(k) - r, y - r, shopX(k) + r, y + r);
            if (!free) coin(c, shopX(k), y + 34 * dp, Sea.PRICES[k], dear ? 0xFF8A949D : 0xFFFFE08A);
        }
    }

    /** Muenze mit Anzahl. */
    private void coin(Canvas c, float cx, float cy, int many, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFB07A2E);
        c.drawCircle(cx - 7 * dp, cy, 6 * dp, paint);
        paint.setColor(0xFFF2C14A);
        c.drawCircle(cx - 7 * dp, cy, 4.5f * dp, paint);
        write(c, String.valueOf(many), cx + 2 * dp, cy + 4.5f * dp, 13 * dp, color, Paint.Align.LEFT);
    }

    /** Maschinentelegraf: fuenf Stellungen, die gewaehlte leuchtet; der Zeiger darueber zeigt die wirkliche Fahrt. */
    private void drawTelegraph(Canvas c, Sea.Ship p) {
        float w = step(), r = 25 * dp * size;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xD0B08A3C);
        c.drawRoundRect(padX - 2.6f * w - 3 * dp, padY - r - 3 * dp, padX + 2.6f * w + 3 * dp, padY + r + 3 * dp, r, r, paint);
        paint.setColor(0xF01B242C);
        c.drawRoundRect(padX - 2.6f * w, padY - r, padX + 2.6f * w, padY + r, r, r, paint);
        for (int i = -2; i <= 2; i++) {
            float cx = padX + i * w;
            if (i == course) {
                paint.setColor(i == 0 ? 0xFFE8574A : 0xFFF2A33A);
                c.drawRoundRect(cx - w * 0.46f, padY - r + 4 * dp, cx + w * 0.46f, padY + r - 4 * dp, r * 0.7f, r * 0.7f, paint);
            }
            int ink = i == course ? 0xFF14181C : 0xFFE8D9A8;
            for (int k = 0; k < Math.abs(i); k++) {
                int way = i > 0 ? 1 : -1;
                float ax = cx + (k - (Math.abs(i) - 1) / 2f) * 8 * dp * size, ay = padY - 6 * dp * size, a = 6 * dp * size;
                shape(c, ink, ax + way * a * 0.7f, ay, ax - way * a * 0.6f, ay - a, ax - way * a * 0.6f, ay + a);
            }
            if (i == 0) rect(c, ink, cx - 5 * dp * size, padY - 11 * dp * size, cx + 5 * dp * size, padY - dp * size);
            fit(c, ORDERS[i + 2], cx, padY + 15 * dp * size, 11 * dp * size, w * 0.86f, ink);
        }
        float at = padX + Math.max(-1.15f, Math.min(1.15f, p.v / Sea.top(p))) * 2 * w;
        shape(c, 0xFFFFFFFF, at - 6 * dp, padY - r - 9 * dp, at + 6 * dp, padY - r - 9 * dp, at, padY - r + dp);
    }

    private static final String[] THROTTLE = {"Voll", "Halb", "Stopp", "Zurück"};

    /** Ruder in 3D: ein Balken, dessen Knauf dem Daumen folgt. */
    private void drawRudder(Canvas c) {
        float w = step(), r = 25 * dp * size, n = keyRudder != 0 ? keyRudder : route.on() ? route.rudder : rudder, cx = padX + n * (latched != 0 && n == latched ? 1.95f : 1.7f) * w;
        boolean fast = latched != 0 && n == latched;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xD0B08A3C);
        c.drawRoundRect(padX - 2.6f * w - 3 * dp, padY - r - 3 * dp, padX + 2.6f * w + 3 * dp, padY + r + 3 * dp, r, r, paint);
        paint.setColor(0xF01B242C);
        c.drawRoundRect(padX - 2.6f * w, padY - r, padX + 2.6f * w, padY + r, r, r, paint);
        for (int way = -1; way <= 1; way += 2) {
            float ax = padX + way * 2.15f * w, k = 9 * dp * size;
            shape(c, 0xFFE8D9A8, ax + way * k * 0.8f, padY, ax - way * k * 0.6f, padY - k, ax - way * k * 0.6f, padY + k);
        }
        if (fast) {
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(cx, padY, r * 0.98f, paint);
        }
        paint.setColor(n == 0 ? 0xFF56606A : fast ? 0xFFE0702A : 0xFFF2A33A);
        c.drawCircle(cx, padY, r * 0.86f, paint);
        write(c, fast ? "Fest" : "Ruder", cx, padY + 4 * dp * size, 12 * dp * size, n == 0 ? 0xFFFFFFFF : 0xFF14181C, Paint.Align.CENTER);
    }

    /** Tiefenhebel des U-Boots; der Zeiger daneben zeigt, wo es gerade ist. */
    private void drawDepth(Canvas c, Sea.Ship p) {
        float at = LEVELS.length - 1;
        for (int i = 0; i + 1 < LEVELS.length; i++) if (p.y < LEVELS[i + 1]) {
            at = i + (p.y - LEVELS[i]) / (LEVELS[i + 1] - LEVELS[i]);
            break;
        }
        drawLever(c, depthX(), DEPTHS, level, at);
    }

    /** Hebel mit vier Stellungen; der Zeiger daneben zeigt den wirklichen Stand. */
    private void drawLever(Canvas c, float deepX, String[] names, int chosen, float at) {
        float gap = 30 * dp * size, half = 33 * dp * size, top = deepY - gap * 0.6f, low = deepY + gap * (names.length - 0.4f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xD0B08A3C);
        c.drawRoundRect(deepX - half - 3 * dp, top - 3 * dp, deepX + half + 3 * dp, low + 3 * dp, 14 * dp, 14 * dp, paint);
        paint.setColor(0xF01B242C);
        c.drawRoundRect(deepX - half, top, deepX + half, low, 12 * dp, 12 * dp, paint);
        for (int i = 0; i < names.length; i++) {
            if (i == chosen) {
                paint.setColor(0xFFF2A33A);
                c.drawRoundRect(deepX - half + 4 * dp, deepY + (i - 0.45f) * gap, deepX + half - 4 * dp, deepY + (i + 0.45f) * gap, 9 * dp, 9 * dp, paint);
            }
            write(c, names[i], deepX, deepY + i * gap + 5 * dp * size, 13 * dp * size, i == chosen ? 0xFF14181C : 0xFFE8D9A8, Paint.Align.CENTER);
        }
        float ax = deepX + half + 12 * dp, ay = deepY + at * gap;
        shape(c, 0xFFFFFFFF, ax, ay - 6 * dp, ax, ay + 6 * dp, ax - 10 * dp, ay);
    }

    /** Bohrinsel auf Stelzen; Fahne und Balken zeigen, wem sie gehoert und wie weit sie eingenommen ist. */
    private void drawRig(Canvas c, Sea w, int i, int braces, long now) {
        float sx = px(w.rig(i)), u = tile * BUILT, deck = py(-2.6f * BUILT);
        if (!seen(sx)) return;
        int[] theme = THEMES[w.number % THEMES.length];
        int steel = 0xFF6D7780, h = w.holder[i], color = h < 0 ? 0xFFB9C4CE : PAINT[h];
        for (int e = -1; e <= 1; e += 2) {
            stroke(mix(steel, theme[3], 0.55f), 0.45f * u);
            c.drawLine(sx + e * 3 * u, py(0), sx + e * 3.8f * u, py(braces * 3.4f + 0.4f), paint);
            stroke(steel, 0.45f * u);
            c.drawLine(sx + e * 2.7f * u, deck, sx + e * 3 * u, py(0), paint);
        }
        for (int k = 0; k < braces; k++) {
            stroke(mix(steel, theme[3], 0.6f), 0.16f * u);
            float a = k * 3.4f, b = a + 3.4f;
            c.drawLine(sx - (3 + a * 0.047f) * u, py(a), sx + (3 + b * 0.047f) * u, py(b), paint);
            c.drawLine(sx + (3 + a * 0.047f) * u, py(a), sx - (3 + b * 0.047f) * u, py(b), paint);
        }
        rect(c, 0xFFE0A63A, sx - 4.3f * u, deck - 0.3f * u, sx + 4.3f * u, deck + 0.35f * u);
        rect(c, 0xFF8794A0, sx - 3.7f * u, deck - 1.9f * u, sx - 1.1f * u, deck - 0.3f * u);
        for (int k = 0; k < 3; k++) rect(c, 0xFFFFE9A8, sx + (-3.4f + k * 0.8f) * u, deck - 1.5f * u, sx + (-2.95f + k * 0.8f) * u, deck - 1.05f * u);
        stroke(0xFF4A545D, 0.2f * u); // Bohrturm
        c.drawLine(sx + 0.1f * u, deck - 0.3f * u, sx + 1.3f * u, deck - 5 * u, paint);
        c.drawLine(sx + 2.7f * u, deck - 0.3f * u, sx + 1.5f * u, deck - 5 * u, paint);
        for (int k = 0; k < 3; k++) c.drawLine(sx + (0.45f + k * 0.35f) * u, deck - (1.6f + k * 1.3f) * u, sx + (2.35f - k * 0.35f) * u, deck - (1.6f + k * 1.3f) * u, paint);
        stroke(0xFFDCE4EA, 0.1f * u);
        c.drawLine(sx - 2.4f * u, deck - 1.9f * u, sx - 2.4f * u, deck - 4.6f * u, paint);
        float flap = (float) Math.sin(now / 200.0 + i) * 0.15f * u;
        shape(c, color, sx - 2.4f * u, deck - 4.6f * u, sx - 4 * u, deck - 4.2f * u + flap, sx - 2.4f * u, deck - 3.5f * u);
        if (Math.abs(w.seized[i]) > 0 && Math.abs(w.seized[i]) < Sea.SEIZE) {
            float part = w.seized[i] / (float) Sea.SEIZE, top = deck - 6 * u;
            rect(c, 0xA014181C, sx - 3 * u, top, sx + 3 * u, top + 0.6f * u);
            rect(c, PAINT[part < 0 ? 0 : 1], sx - 3 * u, top, sx + (-3 + 6 * Math.abs(part)) * u, top + 0.6f * u);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Zwei Ladebalken mit Namen, denn jede Seite laedt fuer sich nach. */
    private void gauge(Canvas c, float gx, float gy, int[] left, int whole, String one, String two, int each) {
        for (int i = 0; i < 2; i++) {
            for (int k = 0; k < each; k++) fill(c, gx + (i * 2 - 1) * 13 * dp, gy - k * 7.5f * dp, 1 - (left[i] - (each - 1 - k) * whole) / (float) whole);
            write(c, i == 0 ? one : two, gx + (i * 2 - 1) * 13 * dp, gy + 11 * dp, 8.5f * dp, left[i] == 0 ? 0xFFFFFFFF : 0xB0FFD45A, Paint.Align.CENTER);
        }
    }

    private void fill(Canvas c, float bx, float by, float part) { fill(c, bx, by, 10, part); }

    private void fill(Canvas c, float bx, float by, float half, float part) {
        rect(c, 0x70000000, bx - half * dp, by - 3 * dp, bx + half * dp, by + 3 * dp);
        rect(c, part >= 1 ? 0xFFFFFFFF : 0xFFFFD45A, bx - half * dp, by - 3 * dp, bx + (-half + 2 * half * Math.max(0, Math.min(1, part))) * dp, by + 3 * dp);
    }

    /** Runder Knopf, dessen Ring sich beim Nachladen fuellt. */
    private void button(Canvas c, float bx, float by, float r, String name, int wait, int whole, boolean down, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(wait == 0 ? color : 0xC02B3640);
        c.drawCircle(bx, by, down ? r - 3 * dp : r, paint);
        stroke(0x60000000, 5 * dp);
        c.drawCircle(bx, by, r + 2 * dp, paint);
        if (wait > 0) {
            stroke(0xFFFFD45A, 5 * dp);
            c.drawArc(bx - r - 2 * dp, by - r - 2 * dp, bx + r + 2 * dp, by + r + 2 * dp, -90, 360f * (whole - Math.min(whole, wait)) / whole, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        fit(c, name, bx, by + 5 * dp, r * 0.42f, 1.7f * r, wait == 0 ? 0xFFFFFFFF : 0x90E8EDF1);
    }

    /** Zeichen der Items. */
    void icon(Canvas c, int kind, float ix, float iy, float r) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(kind == Sea.RADAR ? 0xFF143A35 : 0xFFF4F1E6);
        c.drawRoundRect(ix - r, iy - r, ix + r, iy + r, r * 0.3f, r * 0.3f, paint);
        switch (kind) {
            case Sea.SONAR:
                paint.setColor(0xFF2F7DBE);
                c.drawCircle(ix - r * 0.55f, iy, r * 0.2f, paint);
                for (int i = 1; i < 4; i++) {
                    stroke(0xFF2F7DBE, r * 0.14f);
                    c.drawArc(ix - r * 0.55f - i * r * 0.4f, iy - i * r * 0.4f, ix - r * 0.55f + i * r * 0.4f, iy + i * r * 0.4f, -42, 84, false, paint);
                }
                break;
            case Sea.RADAR:
                stroke(0xFF7FF0D8, r * 0.1f);
                c.drawCircle(ix, iy, r * 0.75f, paint);
                c.drawCircle(ix, iy, r * 0.38f, paint);
                c.drawLine(ix, iy, ix + r * 0.55f, iy - r * 0.5f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFFF6A50);
                c.drawCircle(ix - r * 0.35f, iy - r * 0.25f, r * 0.13f, paint);
                c.drawCircle(ix + r * 0.3f, iy + r * 0.42f, r * 0.13f, paint);
                break;
            case Sea.PLANE:
                bomber(c, ix, iy - r * 0.2f, r * 0.29f, 1, 0xFFE2503F, 0);
                barrel(c, ix, iy + r * 0.58f, r * 0.24f);
                break;
            case Sea.SMOKE:
                puffs(c, ix - r * 0.05f, iy, r * 0.75f, 0xFF9AA6B1);
                break;
            case Sea.REPAIR: // Schraubenschluessel
                c.save();
                c.rotate(45, ix, iy);
                rect(c, 0xFF56636F, ix - r * 0.14f, iy - r * 0.45f, ix + r * 0.14f, iy + r * 0.85f);
                c.drawCircle(ix, iy - r * 0.5f, r * 0.36f, paint);
                rect(c, 0xFFF4F1E6, ix - r * 0.13f, iy - r * 0.95f, ix + r * 0.13f, iy - r * 0.48f);
                c.restore();
                break;
            case Sea.MINES:
                mine(c, ix, iy, r * 0.5f, 1);
                break;
            case Sea.ARMOR:
                paint.setColor(0xFF7C8A97);
                c.drawRoundRect(ix - r * 0.65f, iy - r * 0.65f, ix + r * 0.65f, iy + r * 0.65f, r * 0.15f, r * 0.15f, paint);
                paint.setColor(0xFFDCE4EA);
                for (int i = 0; i < 4; i++) c.drawCircle(ix + (i % 2 * 2 - 1) * r * 0.42f, iy + (i / 2 * 2 - 1) * r * 0.42f, r * 0.12f, paint);
                break;
            case Sea.TURBO: // Schiffsschraube
                paint.setColor(0xFFB07A2E);
                for (int i = 0; i < 3; i++) {
                    c.save();
                    c.rotate(i * 120, ix, iy);
                    c.drawOval(ix - r * 0.3f, iy - r * 0.82f, ix + r * 0.3f, iy, paint);
                    c.restore();
                }
                paint.setColor(0xFF6E4A18);
                c.drawCircle(ix, iy, r * 0.2f, paint);
                break;
            default:
                for (int i = -1; i <= 1; i++) torpedo(c, ix + i * r * 0.12f, iy + i * r * 0.55f, r * 0.45f, 1, 0xFFE2503F);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Fuer die Erklaerseite: die drei Schiffe. */
    void sample(Canvas c, int type, float ix, float iy, float r) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF2E8FB5);
        c.drawRoundRect(ix - r, iy + r * 0.15f, ix + r, iy + r, r * 0.2f, r * 0.2f, paint);
        hues(false);
        model(c, 1, type, type == Sea.DESTROYER ? 1 : 0, ix, iy + r * (type == Sea.SUB ? 0.4f : 0.3f), r * 1.8f / Sea.LENGTH[type], 0);
    }

    /** Fuer die Erklaerseite: ein Flugzeug vom Traeger. */
    void sampleWing(Canvas c, int kind, float ix, float iy, float r) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF6FA9CF);
        c.drawRoundRect(ix - r, iy - r, ix + r, iy + r, r * 0.2f, r * 0.2f, paint);
        hues(false);
        plane(c, kind, 0, ix, iy, r * 0.21f);
    }

    private void tell(String s, int millis) {
        tip = s;
        tipUntil = SystemClock.uptimeMillis() + millis;
    }

    private static String result(Session.View v, Sea w) {
        if (w.winner < 0 || w.ships[w.winner] == null) return "Unentschieden";
        if (w.hunt()) return w.winner == v.slot ? "Du gewinnst die Jagd!" : v.name(w.winner) + " gewinnt die Jagd!";
        int side = w.ships[w.winner].side;
        return side == (v.slot < 0 ? -1 : w.ships[v.slot].side) ? "Dein Team gewinnt!" : "Team " + TEAM[side] + " gewinnt!";
    }

    private void drawMessage(Canvas c, Session.View v, Sea w) {
        String big = null, small = null;
        Sea.Ship p = mine(v);
        if (v.absent != null) {
            big = "Pause";
            small = v.reason();
        } else if (w.hold > 0) {
            big = String.valueOf((w.hold + Game.RATE - 1) / Game.RATE);
            small = v.solo ? "Gleich geht es weiter" : "Alle wieder da, gleich geht es weiter";
        } else if (w.phase == Game.COUNTDOWN) {
            if (w.timer <= 3 * Game.RATE) big = String.valueOf((w.timer + Game.RATE - 1) / Game.RATE);
            small = (big == null && p != null ? (!p.picked ? p.item == 0 ? "Wähle Schiff und Item (" : "Wähle dein Schiff (" : p.item == 0 ? "Wähle noch ein Item (" : "Die anderen wählen noch (") + w.timer / Game.RATE + "). " : "") + (p != null ? team(v, w, v.slot) : Picker.heading(w, "Seeschlacht")) + (p != null && p.gift + p.gift2 > 0 ? ". Du startest mit: " + Picker.titles(Game.SEA, p) : "");
        } else if (w.phase == Game.END) {
            big = result(v, w);
            small = "Gleich geht es weiter";
        } else if (p == null) small = "Du schaust zu. In der nächsten Runde bist du dabei, wenn ein Platz frei ist.";
        else if (p.left) small = "In der nächsten Runde bist du wieder dabei.";
        else if (flying(v) != null) small = SystemClock.uptimeMillis() < tipUntil ? tip : null;
        else if (w.flyers[v.slot] != null && p.down > 0) small = "Dein Flugzeug fliegt davon. Wähle schon dein nächstes Schiff";
        else if (w.air() && p.down > 0 && !p.picked) small = (w.carrier(p.side) != null ? "Wähle ein Schiff oder ein Flugzeug" : "Wähle dein nächstes Schiff") + (p.down > 1 ? " (" + (p.down + Game.RATE - 1) / Game.RATE + ")" : "");
        else if (p.wish > 0 && p.down == 1) small = "Das Flugdeck wird repariert, gleich startest du";
        else if (p.down > 1) small = (w.hunt() ? "Versenkt! Du bekommst ein neues U-Boot (" : "Versenkt! Wähle dein nächstes Schiff (") + (p.down + Game.RATE - 1) / Game.RATE + ")";
        else if (p.down > 0) small = "Ein Schlachtschiff versperrt euren Hafen! Du musst noch warten (" + (Sea.BLOCKADE - p.held + Game.RATE - 1) / Game.RATE + ")";
        else if (fleet(v)) small = p.hp < Sea.HULL[p.type] ? "Womit weiter? Der Schaden kommt mit, und die Waffen laden neu" : "Womit weiter? Die Waffen laden danach neu";
        else if (SystemClock.uptimeMillis() < tipUntil) small = tip;
        if (small == null) return;
        float mx = getWidth() / 2f, my = big == null ? fleet(v) ? cardY() + 72 * dp : w.wide() ? (trading() ? 74 : 62) * dp : ((narrow(w) ? 112 : 94) + (trading() ? 30 : 0)) * dp : getHeight() * (w.phase == Game.COUNTDOWN ? 0.34f : 0.42f), bigSize = 34 * dp;
        text.setTextSize(14 * dp);
        float smallSize = 14 * dp * Math.min(1, (getWidth() - (w.wide() && big == null && !fleet(v) ? 2 * mapW + 90 * dp : 60 * dp)) / text.measureText(small));
        text.setTextSize(smallSize);
        float half = text.measureText(small) / 2;
        if (big != null) {
            text.setTextSize(bigSize);
            bigSize *= Math.min(1, getWidth() * 0.7f / text.measureText(big));
            text.setTextSize(bigSize);
            half = Math.max(half, text.measureText(big) / 2);
        }
        half += 20 * dp;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xD914181C);
        c.drawRoundRect(mx - half, my - (big == null ? 20 : 66) * dp, mx + half, my + 10 * dp, 12 * dp, 12 * dp, paint);
        if (big != null) write(c, big, mx, my - 24 * dp, bigSize, w.phase == Game.END && w.winner >= 0 ? LIGHT[w.ships[w.winner].side] : 0xFFFFFFFF, Paint.Align.CENTER);
        write(c, small, mx, my, smallSize, 0xFFE8EDF1, Paint.Align.CENTER);
    }

    // ---- Klaenge und Beschreibung ----

    private static final String[] USES = {"", "Radarkarte: Oben siehst du alle Schiffe über Wasser", "Wasserbombenflugzeug ist unterwegs!", "Nebelwand: Aus der Ferne sieht euch darin niemand", "Repariert!",
            "Drei Minen gelegt", "Panzerung: nur halber Schaden", "Volle Kraft voraus!", "Drei Torpedos!"};

    /** Bordwaffen der Flugzeuge: das eigene laut, andere je nach Entfernung. */
    private void planes(Sea o, Sea w, int me) {
        Sea.Ship own = me < 0 ? null : w.ships[me];
        Flyer mine = me >= 0 && w.piloting(me) ? w.flyers[me] : null;
        float hx = mine != null ? mine.x : own != null ? own.x : camX, hz = mine != null ? mine.z : own != null ? own.z : 0, rattle = 0;
        for (int s = 0; s < Game.SLOTS; s++) {
            Flyer a = o.flyers[s], b = w.flyers[s];
            if (b == null || !w.sees(own == null ? -1 : own.side, b)) continue;
            float loud = b == mine ? 1 : 0.7f * (1 - (float) b.far(hx, hz) / 110);
            if (loud < 0.05f) continue;
            if (b.kind == Flyer.FIGHTER) {
                if (b.burst > 0) rattle = Math.max(rattle, loud);
            } else if (a != null && a.kind == b.kind && b.load < a.load) sounds.play(b.kind == Flyer.TORPEDO ? Sounds.HISS : Sounds.LAY, loud);
        }
        if (rattle > 0) sounds.gun(rattle);
    }

    private void react(Session.View v, Sea w) {
        Session.View old = before;
        before = v;
        Sea.Ship p = mine(v);
        String d = (w.party ? "Party, " : "") + "Seeschlacht " + w.round + ", " + v.pause() + (w.phase == Game.COUNTDOWN ? "gleich geht es los" + (p == null ? "" : ", " + SHIPS[p.type] + (p.picked ? " gewählt" : ", Schiff wählen") + ", " + team(v, w, v.slot))
                : w.phase == Game.END ? result(v, w) : w.hunt() ? "U-Boot-Jagd bis " + w.goal() + (p == null ? "" : ", versenkt " + p.downs) : "Basis Blau " + w.base[0] + ", Basis Rot " + w.base[1]) + (p == null ? ", du schaust zu" : flying(v) != null ? ", fliegt " + PLANES[flying(v).kind] + (w.approach(flying(v)) ? ", Landen möglich" : "") : p.down > 0 ? ", versenkt" : ", Schiff " + p.hp + (p.item == 0 ? "" : ", Item " + Picker.title(Game.SEA, p.item)) + (p.order == 0 ? "" : ", Befehl " + PLANS[p.order]) + (route.on() ? ", Autopilot" : "") + (w.tradable(v.slot) ? ", Tauschen möglich" : ""));
        if (!d.equals(described)) setContentDescription(described = d);
        if (old == null || !(old.world instanceof Sea) || old.world.game != w.game || old.world.round != w.round) {
            if (old != null && old.world instanceof Sea && Sea.sea(old.world.sizes) != Sea.sea(w.sizes)) { // ausgeloster Modus: Was noch gedrueckt ist, bedeutet dort etwas anderes
                stick = trigger = second = third = sight = lever = -1;
                keyRudder = 0;
                looking = away = shop = swap = keyTorpedo = keyCharge = false;
                scene.reset();
            }
            loose();
            fresh = true;
            queued = drawn = volley = false;
            shots = 0;
            course = 0;
            level = w.hunt() ? 2 : 0; // dort beginnt man getaucht
            lock = -1;
            route.clear();
            mail.clear();
            planning = 0;
            big = false;
            for (float[] b : bits) b[4] = 0;
            return;
        }
        Sea o = (Sea) old.world;
        sounds.hits(o, w, v.slot);
        if (w.phase == Game.PLAY && w.tick != o.tick) planes(o, w, v.slot);
        boolean boom = false;
        for (Sea.Blast b : w.blasts) {
            if (b.age > w.tick - o.tick) continue; // schon gesehen
            if (w.wide()) scene.hit(b);
            boolean near = Math.abs(camX - b.x) < 95, splash = b.kind == Sea.Blast.SPLASH;
            boom |= near && !splash && b.kind != Sea.Blast.FLAK;
            if (b.kind == Sea.Blast.FLAK) {
                if (near) sounds.gun(0.16f);
            } else if (splash) burst(b.x, 0, 7, 0xE0EAF7FF, 8);
            else if (b.kind == Sea.Blast.DEEP) {
                for (int i = 0; i < 12; i++) bit(b.x + (float) Math.random() * 3 - 1.5f, b.y + (float) Math.random() * 2 - 1, (float) Math.random() * 4 - 2, -1 - (float) Math.random() * 3, 1.4f, 0, 0xC0E6F6FF);
                if (b.y < 3) burst(b.x, 0, 12, 0xE0EAF7FF, 13);
            } else {
                int many = b.kind == Sea.Blast.HIT ? 6 : b.kind == Sea.Blast.SUNK ? 24 : 50;
                burst(b.x, b.y, many, 0xFF4A4F57, b.kind == Sea.Blast.BASE ? 20 : 12);
                burst(b.x, b.y, many / 2, 0xFFFFA23A, 11);
                for (int i = 0; i < many / 5; i++) puff(b.x + (float) Math.random() * 4 - 2, b.y - (float) Math.random() * 2, 0x90404349, 1.6f);
            }
        }
        if (boom) sounds.play(Sounds.BOOM);
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship a = o.ships[s], b = w.ships[s];
            if (a == null || b == null || Math.abs(b.x - camX) > 95) continue;
            int n = fired(a, b);
            if (n > 0) {
                sounds.gun((s == v.slot ? 0.9f : 0.5f) * (b.type == Sea.SUB ? 0.45f : n > 1 ? 1 : 0.75f));
                for (int i = 0; i < 5; i++) if (w.wide()) scene.smoke(b.x + b.cos() * (2 + i * 0.6f), -2, b.z + b.sin() * (2 + i * 0.6f), 0x90E8E2D2, 0.6f);
                else puff(b.x + b.dir * (2.5f + i * 0.5f), -2.3f, 0x90E8E2D2, 0.5f);
            }
            if (a.type != b.type) continue;
            if ((b.tube > a.tube + 3 || b.tube2 > a.tube2 + 3) && w.sees(p == null ? -1 : p.side, s)) sounds.play(Sounds.HISS);
            if (b.rack > a.rack + 3) sounds.play(Sounds.LAY);
        }
        if (w.phase == Game.COUNTDOWN && w.timer < 3 * Game.RATE && w.timer / Game.RATE != o.timer / Game.RATE) sounds.play(Sounds.BEEP);
        if (w.phase == Game.END && o.phase != Game.END && w.winner >= 0) sounds.play(Sounds.WIN);
        for (Sea.Echo e : w.echoes) if (p != null && e.kind >= 4 && e.team == p.side && e.life > Sea.ECHO - 1 - (w.tick - o.tick)) {
            boolean own = false;
            for (Sea.Ship q : w.ships) own |= q != null && q.side == p.side && q.sonar > Sea.CHARGING - 8;
            if (own) continue;
            sounds.play(Sounds.BEEP);
            tell("Ein Gegner hat gepingt: Schau, woher das Signal kam", 2500);
        }
        for (int s = 0; s < Game.SLOTS; s++) { // neue Befehle im eigenen Team
            Sea.Ship a = o.ships[s], b = w.ships[s];
            if (p == null || a == null || b == null || b.side != p.side || b.order == 0 || b.orderLeft <= a.orderLeft + 20 && b.order == a.order && b.orderX == a.orderX && b.orderZ == a.orderZ) continue;
            sounds.play(Sounds.BEEP);
            tell((s == v.slot ? "Befehl ans Team: " : v.name(s) + " befiehlt: ") + PLANS[b.order] + (s == v.slot ? "" : "! Die Fahne steht auf der Karte"), 3500);
        }
        if (w.missiles.size() > o.missiles.size()) {
            sounds.play(Sounds.HISS);
            if (p != null && w.missiles.get(w.missiles.size() - 1).target == v.slot) tell("Rakete im Anflug! Tauch ab oder leg eine Nebelwand", 4000);
        }
        if (!w.hunt() && w.clock >= Sea.LATE && o.clock < Sea.LATE) tell("Endspurt: Jeder Treffer auf eine Basis zählt jetzt doppelt!", 3500);
        if (p == null || old.slot != v.slot || o.ships[v.slot] == null) return;
        Sea.Ship q = o.ships[v.slot];
        if (fired(q, p) > 0) { // der Schuss ist draussen
            shots = volley ? 0 : Math.max(0, shots - 1);
            volley = false;
            pause = SystemClock.uptimeMillis() + 130;
            if (shots == 0) queued = false;
        }
        if (w.phase != Game.PLAY) return;
        if (w.air()) {
            Flyer now = flying(v), then = o.piloting(v.slot) ? o.flyers[v.slot] : null, plane = w.flyers[v.slot], past = o.flyers[v.slot];
            if (now != null && carrying() && mail.isEmpty()) { // unterwegs faehrt der Traeger seine Route ohne uns ab
                route.clear();
                for (int i = 0; i < p.ways; i++) route.add(p.wayX[i], p.wayZ[i]);
            }
            if (past != null && plane == null && past.mode != Flyer.GONE) { // gelandet oder abgeschossen
                Sea.Ship c = w.carrier(p.side);
                boolean landed = past.mode != Flyer.FREE && c != null && past.far(c.x, c.z) < 10;
                if (then != null) {
                    fresh = true;
                    away = false;
                    course = 0;
                    loose();
                    letGo();
                }
                sounds.play(landed ? Sounds.PICKUP : Sounds.CONFUSED);
                tell(!landed ? "Abgeschossen!" + (q.coins > p.coins ? " Das kostet dich " + (q.coins - p.coins) + (q.coins - p.coins == 1 ? " Münze" : " Münzen") : "") : past.scored ? "Gelandet! " + Sea.SORTIE + " Münzen für deine Treffer" : carrying() ? "Gelandet! Du kannst sofort wieder starten" : "Gelandet! Such dir ein Flugzeug oder Schiff aus", 2500);
                return;
            }
            if (now != null && then == null && past != null) { // wieder am Steuerknueppel
                fresh = true;
                away = false;
                course = 2;
                loose();
                letGo();
                if (w.carrier(p.side) == null) {
                    sounds.play(Sounds.CONFUSED);
                    tell("Euer Flugzeugträger ist gesunken! Du fliegst wieder selbst", 4000);
                }
                return;
            }
            if (now != null && then == null) {
                fresh = true;
                away = false;
                course = 2;
                loose();
                letGo();
                sounds.play(Sounds.BOOST);
                tell(now.kind == Flyer.FIGHTER ? "Halte den grünen Kreis auf Flugzeuge und dann „MG“ gedrückt" : now.kind == Flyer.BOMBER ? "Der Ring auf dem Wasser zeigt, wo die Bombe einschlägt" : now.kind == Flyer.TORPEDO ? "Flieg auf den Vorhaltepunkt zu, der Torpedo läuft geradeaus" : "Such getauchte U-Boote. Am Grund findest du sie nicht", 5000);
                return;
            }
            if (now == null && then != null) {
                fresh = true;
                away = false;
                course = 0;
                loose();
                letGo();
                rudder = 0;
                if (plane != null && plane.mode == Flyer.HOME) {
                    sounds.play(Sounds.BEEP);
                    tell("Du steuerst den Träger. Dein Flugzeug kommt allein zurück", 3000);
                }
                return;
            }
            if (now != null && then != null && now.hp < then.hp) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (w.carrier(p.side) == null && o.carrier(p.side) != null) {
                sounds.play(Sounds.CONFUSED);
                tell("Euer Flugzeugträger ist gesunken!", 4000);
                return;
            }
            if (now != null) return;
        }
        if (p.type != q.type && p.down == 0 && q.down == 0 && o.phase == Game.PLAY) { // bei der Basis getauscht
            queued = drawn = volley = false;
            shots = 0;
            lock = -1;
            level = 0;
            route.clear();
            letGo();
            sounds.play(Sounds.PICKUP);
            tell(SHIPS[p.type] + " übernommen" + (p.hp < Sea.HULL[p.type] ? ", der Schaden ist geblieben" : "") + ". Die Waffen laden noch", 3500);
            return;
        }
        if (p.hp < q.hp) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        boolean launched = p.down == 0 && q.down > 0;
        if (o.phase == Game.COUNTDOWN || launched) {
            queued = drawn = volley = false;
            shots = 0;
            lock = -1;
            if (launched) {
                loose();
                course = 0;
                level = w.hunt() ? 2 : 0;
                route.clear();
            }
            tell(p.type == Sea.CARRIER ? "Starte rechts ein Flugzeug. Solange du fliegst, fährt der Träger allein; auf der Karte gibst du ihm eine Route" : p.type == Sea.BATTLESHIP ? "Stell unten links die Fahrt ein. Tipp ein Ziel an, dann auf „Feuer“: kurz für eine Kanone, lang für alle" : p.type == Sea.DESTROYER ? "Stell unten links die Fahrt ein. Nimm Bohrinseln ein und jag U-Boote mit Wasserbomben" : w.hunt() ? "Alle sind Gegner. Getaucht nur mit halber Kraft fahren, sonst hört man dich" : "Links wählst du Fahrt und Tiefe. Getaucht nur mit halber Kraft fahren, sonst hört man dich", 5500);
        } else if (rigs(w, o, p.side) != 0) {
            sounds.play(rigs(w, o, p.side) > 0 ? Sounds.PICKUP : Sounds.CONFUSED);
            tell(rigs(w, o, p.side) > 0 ? "Bohrinsel erobert!" : "Ihr habt eine Bohrinsel verloren", 2500);
        } else if (p.downs > q.downs) {
            sounds.play(Sounds.PICKUP);
            tell(w.hunt() ? "Versenkt! " + p.downs + " von " + w.goal() + ", dazu " + Sea.BOUNTY + " Münzen" : "Versenkt! Das bringt dir " + Sea.BOUNTY + " Münzen und kostet ihre Basis Kraft", 2500);
        } else if (hit(q, p) >= 0) {
            int part = hit(q, p);
            sounds.play(Sounds.CONFUSED);
            tell(partName(w, p, part) + (part == Sea.RUDDER ? " getroffen: Das Schiff lenkt nur noch träge" : part == Sea.ENGINE ? " getroffen: nur noch halbe Fahrt" : " klemmt nach dem Treffer") + ". Oben links antippen, was zuerst repariert wird", 3500);
        } else if (p.gasp && !q.gasp) {
            sounds.play(Sounds.CONFUSED);
            tell("Die Luft ist aus, dein U-Boot taucht auf!", 2500);
        } else if (q.item != 0 && p.item != q.item && now(q, p)) {
            sounds.play(Sounds.BOOST);
            tell(USES[q.item], 2500);
        } else if (p.item != 0 && q.item == 0) {
            sounds.play(Sounds.PICKUP);
            tell(Picker.title(Game.SEA, p.item) + " gekauft!", 1800);
        } else if (!w.hunt() && w.base[p.side] * 4 < w.full && o.base[p.side] * 4 >= w.full) tell("Eure Basis hält nicht mehr viel aus!", 2500);
    }

    /** Welches Teil ist gerade kaputtgegangen? */
    private static int hit(Sea.Ship q, Sea.Ship p) {
        for (int i = 0; i < Sea.PARTS; i++) if (p.down == 0 && q.broken[i] == 0 && p.broken[i] > 0) return i;
        return -1;
    }

    /** 1: Bohrinsel dazugewonnen, -1: eine verloren. */
    private static int rigs(Sea w, Sea o, int side) {
        for (int i = 0; i < Sea.RIGS; i++) if (w.holder[i] != o.holder[i]) {
            if (w.holder[i] == side) return 1;
            if (o.holder[i] == side) return -1;
        }
        return 0;
    }

    /** Fuer die Erklaerseite. */
    void sampleRig(Canvas c, float ix, float iy, float r) {
        float t = tile, cam = camX;
        Sea w = new Sea();
        w.holder[0] = 0;
        tile = r * 0.1f;
        camX = w.rig(0) + (getWidth() / 2f - ix) / tile;
        c.save();
        c.translate(0, iy + r * 0.35f - py(0));
        drawRig(c, w, 0, 1, 0);
        c.restore();
        tile = t;
        camX = cam;
    }

    /** Ist das Item verbraucht und nicht nur mit dem Schiff untergegangen? */
    private static boolean now(Sea.Ship q, Sea.Ship p) { return p.down == 0 && q.down == 0 && p.item == q.item2; }
}
