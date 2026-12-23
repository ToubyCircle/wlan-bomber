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

/** Der Luftkampf von der Seite: ganze Hoehe im Bild, die Kamera folgt dem eigenen Flugzeug nach links und rechts. */
@SuppressLint("ViewConstructor")
final class FlightView extends View {
    /** Himmel oben und unten, Berge fern und nah, Gras, Erde, Wolken. */
    private static final int[][] THEMES = {
            {0xFF3E93DB, 0xFFD5EEFA, 0xFFA7CADF, 0xFF7DB08F, 0xFF69AE48, 0xFF7A5636, 0xFFFFFF},
            {0xFF6A4596, 0xFFFFB57C, 0xFFB87389, 0xFF7E4F78, 0xFF8AA544, 0xFF6E4A3A, 0xFFE3D2},
            {0xFF3FA3C9, 0xFFFFEBC0, 0xFFE3BE8C, 0xFFCB9B62, 0xFFE0BD74, 0xFFB0804A, 0xFFFFFF},
            {0xFF0C1230, 0xFF3C4882, 0xFF323D70, 0xFF252F58, 0xFF4B8867, 0xFF3A3040, 0xB9C4EA}};
    private static final int BITS = 220;
    private static final float KNOB = 40;
    private static final String[] PLANES = {"Jäger", "Bomber", "Jagdbomber", "Überlegenheitsjäger"}, TRAITS = {"wendig, 1 Bombe", "träge, 4 Bomben", "Mittelding, 2 Bomben", "sehr schnell, 6 Lenkraketen"};

    private final Session session;
    private final Sounds sounds;
    private final Figures figures = new Figures();
    private final Controls controls;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;

    private boolean pad = true;
    private float size = 1, padX, padY, fireX, fireY, dropX, dropY, rocketX, rocketY, insetLeft, insetRight;
    private int stick = -1, trigger = -1, keys;
    private boolean pointing, keyFire;
    private float originX, originY, fingerX, fingerY;
    private double heading;
    private int gas = Flight.FULL;
    private long dropped;

    private Session.View before;
    private long arrived, lastFrame;
    private float camX, tile, smoke;
    private boolean fresh = true;
    private final float[] x = new float[Game.SLOTS], y = new float[Game.SLOTS], a = new float[Game.SLOTS],
            fromX = new float[Game.SLOTS], fromY = new float[Game.SLOTS], fromA = new float[Game.SLOTS], roll = new float[Game.SLOTS];
    private String described = "", tip = "";
    private long tipUntil;

    // Teilchen: x, y, vx, vy, Restzeit, Schwere
    private final float[][] bits = new float[BITS][6];
    private final int[] bitColor = new int[BITS];
    private int nextBit;
    // Hinweise am Rand: Hoehe und Nummer, ab SLOTS Basen
    private final float[] markY = new float[2 * Game.SLOTS + 4];
    private final int[] mark = new int[2 * Game.SLOTS + 4];

    FlightView(Context c, Session session, Sounds sounds) {
        super(c);
        this.session = session;
        this.sounds = sounds;
        dp = getResources().getDisplayMetrics().density;
        controls = new Controls(dp);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(0xFF14181C);
        setKeepScreenOn(true);
    }

    /** Geflogen wird immer mit dem Joystick; wer sonst das Steuerkreuz nutzt, bekommt ihn an fester Stelle. */
    void setControls(boolean pad, int percent) {
        this.pad = pad;
        size = percent / 100f;
    }

    void reset() {
        stick = trigger = -1;
        keys = 0;
        pointing = keyFire = false;
        before = null;
        fresh = true;
        send();
    }

    // ---- Steuerung ----

    private void send() {
        int bits = trigger >= 0 || keyFire ? Flight.FIRE : 0;
        int dx = (keys & 1) - (keys >> 1 & 1), dy = (keys >> 2 & 1) - (keys >> 3 & 1);
        if (pointing) bits |= Flight.steer(heading, gas);
        else if (dx != 0 || dy != 0) bits |= Flight.steer(Math.atan2(dy, dx));
        session.hold(bits);
    }

    private void point(float px, float py) {
        fingerX = px;
        fingerY = py;
        float dx = px - originX, dy = py - originY, far = (float) Math.hypot(dx, dy), limit = KNOB * dp * size;
        if (far > 9 * dp * size) {
            pointing = true;
            heading = Math.atan2(dy, dx);
            gas = Math.round((far / (dp * size) - 9) / (KNOB - 13) * Flight.FULL); // je weiter gezogen, desto schneller
        }
        if (pad || far <= limit) return;
        originX = px - dx / far * limit; // wandert mit, dadurch wirken Richtungswechsel sofort
        originY = py - dy / far * limit;
    }

    private static final String[] TEAM = {"Blau", "Rot"};
    private static final int[] PAINT = {0xFF4A90E8, 0xFFE8574A}, DARK = {0xFF2F66B0, 0xFFAD3A30}, LIGHT = {0xFFA9D0FF, 0xFFFFB9B0};

    /** Im Team tragen Flugzeuge und Basis dessen Farbe, sonst die der Figur. */
    private static int color(Flight f, int s) { return color(f.planes[s], s); }
    private static int color(Flight.Plane p, int s) { return p == null || p.side < 0 ? Figures.COLORS[s] : PAINT[p.side]; }
    private static int shade(Flight.Plane p, int s) { return p.side < 0 ? Figures.SHADES[s] : DARK[p.side]; }

    private static boolean switching(Session.View v) { return v.world.phase == Game.COUNTDOWN && v.world.teams(); }
    private float switchY() { return Math.min(cardY() + 72 * dp, getHeight() - 26 * dp); }

    /** Wer im Team dieses Platzes ist, der eigene Name zuerst. */
    private static String team(Session.View v, Flight f, int slot) {
        StringBuilder names = new StringBuilder("Du");
        for (int s = 0; s < Game.SLOTS; s++) if (f.mates(s, slot)) names.append(", ").append(v.name(s));
        return "Team " + TEAM[f.planes[slot].side] + ": " + names;
    }

    /** Der dritte Knopf erscheint nur, wenn das Flugzeug eine Lenkrakete traegt. */
    private boolean choosing(Session.View v) {
        if (v == null || v.slot < 0 || !(v.world instanceof Flight) || v.absent != null || v.world.hold > 0) return false;
        Flight.Plane p = ((Flight) v.world).planes[v.slot];
        return !p.left && (v.world.phase == Game.COUNTDOWN || v.world.phase == Game.PLAY && p.down > 0);
    }

    private static int cards(Flight.Plane p) { return p.may(Flight.ACE) ? Flight.TYPES : Flight.TYPES - 1; }

    private float cardWidth(int many) { return Math.min(128 * dp, (getWidth() - 24 * dp) / many - 8 * dp); }
    private float cardX(int i, int many) { return getWidth() / 2f + (i - (many - 1) / 2f) * (cardWidth(many) + 8 * dp); }
    private float cardY() { return getHeight() * 0.66f; }

    /** Karten zur Wahl des Flugzeugs, vor dem Start und nach jedem Abschuss. */
    private void drawCards(Canvas c, Flight f, int slot, long now) {
        Flight.Plane p = f.planes[slot];
        int many = cards(p);
        float half = cardWidth(many) / 2, tall = 46 * dp, cy = cardY();
        for (int i = 0; i < many; i++) {
            float cx = cardX(i, many);
            boolean on = p.type == i;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(on ? 0xFFF2A33A : 0xFF56606A);
            c.drawRoundRect(cx - half - 2 * dp, cy - tall - 2 * dp, cx + half + 2 * dp, cy + tall + 2 * dp, 13 * dp, 13 * dp, paint);
            paint.setColor(on ? 0xFF4A3A20 : 0xF0222B33);
            c.drawRoundRect(cx - half, cy - tall, cx + half, cy + tall, 12 * dp, 12 * dp, paint);
            model(c, slot, i, p.side, cx, cy - 8 * dp, 13 * dp, now);
            fit(c, PLANES[i], cx, cy + 25 * dp, 14 * dp, 2 * half - 8 * dp, 0xFFFFFFFF);
            fit(c, TRAITS[i], cx, cy + 39 * dp, 11 * dp, 2 * half - 8 * dp, 0xFFB9C4CE);
        }
        if (f.phase != Game.COUNTDOWN || p.side < 0) return;
        float wide = 130 * dp, sy = switchY();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(p.swap ? 0xFF56606A : PAINT[1 - p.side]);
        c.drawRoundRect(getWidth() / 2f - wide, sy - 19 * dp, getWidth() / 2f + wide, sy + 19 * dp, 12 * dp, 12 * dp, paint);
        fit(c, p.swap ? "Warte auf jemanden aus Team " + TEAM[1 - p.side] + " …" : "Zu Team " + TEAM[1 - p.side] + " wechseln", getWidth() / 2f, sy + 5 * dp, 15 * dp, 2 * wide - 16 * dp, 0xFFFFFFFF);
    }

    private void fit(Canvas c, String s, float tx, float ty, float textSize, float most, int color) {
        text.setTextSize(textSize);
        write(c, s, tx, ty, textSize * Math.min(1, most / text.measureText(s)), color, Paint.Align.CENTER);
    }

    private void model(Canvas c, int slot, int type, int side, float mx, float my, float u, long now) {
        Flight.Plane p = new Flight.Plane();
        p.type = type;
        p.side = side;
        plane(c, slot, mx, my, u, p, now);
    }

    private boolean armed() {
        Session.View v = session.view;
        return v != null && v.slot >= 0 && v.world instanceof Flight && ((Flight) v.world).planes[v.slot].talent == World.SEEKER && ((Flight) v.world).planes[v.slot].base > 0;
    }

    private void rocket() {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        session.press(Flight.ROCKET);
    }

    private void drop() {
        dropped = SystemClock.uptimeMillis();
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        session.press(Flight.BOMB);
    }

    @SuppressLint("ClickableViewAccessibility") // alles geht auch ueber Tasten
    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex(), id = e.getPointerId(i);
        float px = e.getX(i), py = e.getY(i);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                requestUnbufferedDispatch(e);
                if (choosing(session.view)) {
                    int many = cards(((Flight) session.view.world).planes[session.view.slot]), card = -1;
                    for (int k = 0; k < many; k++) if (Math.abs(px - cardX(k, many)) < cardWidth(many) / 2 + 4 * dp && Math.abs(py - cardY()) < 50 * dp) card = k;
                    if (switching(session.view) && Math.abs(px - getWidth() / 2f) < 134 * dp && Math.abs(py - switchY()) < 23 * dp) {
                        session.press(Flight.SWITCH);
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        break;
                    }
                    if (card >= 0) {
                        session.press(card + 1 << Flight.CHOOSE);
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        break;
                    }
                }
                if (px < getWidth() * 0.5f) {
                    if (stick >= 0) break;
                    stick = id;
                    originX = pad ? padX : px;
                    originY = pad ? padY : py;
                    point(px, py);
                } else if (armed() && Math.hypot(px - rocketX, py - rocketY) < 36 * dp) rocket();
                else if (Math.hypot(px - dropX, py - dropY) < 44 * dp) drop();
                else if (trigger < 0) trigger = id;
                break;
            case MotionEvent.ACTION_MOVE:
                int s = e.findPointerIndex(stick);
                if (stick >= 0 && s >= 0) point(e.getX(s), e.getY(s));
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (id == stick) letGo();
                if (id == trigger) trigger = -1;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                letGo();
                trigger = -1;
                break;
            default:
        }
        send();
        return true;
    }

    private void letGo() {
        stick = -1;
        pointing = false;
    }

    private static int key(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_D: return 1;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_A: return 2;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_S: return 4;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_W: return 8;
            default: return 0;
        }
    }

    private static boolean shoots(int code) { return code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER; }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (key(code) != 0) keys |= key(code);
        else if (shoots(code)) keyFire = true;
        else if (code == KeyEvent.KEYCODE_E || code == KeyEvent.KEYCODE_BUTTON_B) {
            if (e.getRepeatCount() == 0) drop();
        } else if (code == KeyEvent.KEYCODE_R || code == KeyEvent.KEYCODE_BUTTON_Y) {
            if (e.getRepeatCount() == 0) rocket();
        } else return super.onKeyDown(code, e);
        send();
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (key(code) != 0) keys &= ~key(code);
        else if (shoots(code)) keyFire = false;
        else return super.onKeyUp(code, e);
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
    float[] spots() { return new float[] {padX, padY, fireX + 16 * dp, fireY - 34 * dp, dropX - 24 * dp, dropY - 20 * dp, insetLeft + 80 * dp, 30 * dp, getWidth() / 2f + 116 * dp, 56 * dp}; }

    // ---- Bild ----

    private float px(Flight f, float wx) { return getWidth() / 2f + f.delta(camX, wx) * tile; }
    private float py(float wy) { return wy * tile; }
    private boolean seen(float sx) { return sx > -6 * tile && sx < getWidth() + 6 * tile; }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        Session.View v = session.view;
        if (v == null || !(v.world instanceof Flight)) return; // die Uebersicht erscheint gleich
        Flight f = (Flight) v.world;
        long now = SystemClock.uptimeMillis();
        float passed = Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        if (v != before) {
            for (int s = 0; s < Game.SLOTS; s++) {
                Flight.Plane p = f.planes[s];
                if (p == null) continue;
                boolean jump = fresh || Math.abs(f.delta(x[s], p.x)) + Math.abs(p.y - y[s]) > 6;
                fromX[s] = jump ? p.x : x[s];
                fromY[s] = jump ? p.y : y[s];
                fromA[s] = jump ? p.angle : a[s];
                if (jump) roll[s] = Math.cos(p.angle) >= 0 ? 1 : -1;
            }
            arrived = now;
            react(v, f);
        }
        float t = Math.min(1.15f, (now - arrived) / 35f);
        for (int s = 0; s < Game.SLOTS; s++) {
            Flight.Plane p = f.planes[s];
            if (p == null) continue;
            x[s] = f.wrap(fromX[s] + f.delta(fromX[s], p.x) * t);
            y[s] = fromY[s] + (p.y - fromY[s]) * t;
            a[s] = Flight.turn(fromA[s] + Flight.turn(p.angle - fromA[s]) * t);
            double level = Math.cos(a[s]);
            if (Math.abs(level) > 0.12) roll[s] += (Math.signum((float) level) - roll[s]) * (1 - (float) Math.exp(-passed * 14)); // rollt beim Wenden
        }
        int me = v.slot;
        if (me < 0) for (int s = 0; s < Game.SLOTS; s++) if (f.planes[s] != null && (me < 0 || f.planes[s].base > f.planes[me].base)) me = s;
        if (f.phase == Game.END && f.winner >= 0) me = f.winner; // am Schluss den Sieger zeigen
        tile = getHeight() / (float) Flight.H;
        if (me >= 0) {
            float aim = f.planes[me].down > 0 ? f.planes[me].home : x[me] + (float) Math.cos(a[me]) * 7; // vorausschauen
            camX = fresh ? aim : f.wrap(camX + f.delta(camX, aim) * (1 - (float) Math.exp(-passed * 3.2f)));
        }
        fresh = false;

        int[] theme = THEMES[f.number % THEMES.length];
        drawSky(c, f, theme, now);
        for (int s = 0; s < Game.SLOTS; s++) if (f.planes[s] != null && f.leads(s)) drawBase(c, v, f, s, now);
        if (v.slot >= 0 && f.planes[v.slot].bombs > 0 && f.planes[v.slot].type != Flight.ACE && f.planes[v.slot].flying() && f.phase == Game.PLAY) drawAim(c, f, v.slot);
        drawShots(c, f, now);
        drawRockets(c, f, now);
        if (f.phase == Game.PLAY && armed() && f.planes[v.slot].rocket == 0 && f.planes[v.slot].flying()) drawLock(c, f, f.prey(v.slot), now);
        else if (f.phase == Game.PLAY && v.slot >= 0 && f.planes[v.slot].type == Flight.ACE && f.planes[v.slot].bombs > 0 && f.planes[v.slot].flying() && f.planes[v.slot].base > 0) drawLock(c, f, f.ahead(v.slot), now);
        smoke += passed;
        boolean puff = smoke > 0.05f;
        if (puff) smoke = 0;
        for (int s = 0; s < Game.SLOTS; s++) if (f.planes[s] != null && f.planes[s].flying()) drawPlane(c, v, f, s, puff, now);
        drawClouds(c, f, theme);
        drawDrops(c, f, now);
        for (int i = 0; i < f.lights.size(); i++) {
            float[] l = f.lights.get(i);
            if (seen(px(f, l[0]))) glow(c, px(f, l[0]), py(l[1]), tile * (0.75f + 0.12f * (float) Math.sin(now / 180.0 + i)));
        }
        drawEffects(c, f, passed, now);
        if (me >= 0) drawPointers(c, f, me);
        drawPanel(c, v, f, me, now);
        if (choosing(v)) drawCards(c, f, v.slot, now);
        drawMessage(c, v, f);
        postInvalidateOnAnimation();
    }

    private static int mix(int a, int b, float t) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | Math.round((a >> shift & 0xFF) * (1 - t) + (b >> shift & 0xFF) * t);
        return out;
    }

    private void drawSky(Canvas c, Flight f, int[] theme, long now) {
        int w = getWidth(), h = getHeight(), bands = 60;
        for (int i = 0; i < bands; i++) {
            paint.setColor(mix(theme[0], theme[1], i / (bands - 1f)));
            c.drawRect(0, h * i / (float) bands, w, h * (i + 1) / (float) bands + 1, paint);
        }
        int kind = f.number % THEMES.length;
        paint.setColor(kind == 3 ? 0xFFF4F1D8 : kind == 1 ? 0xFFFFE2A0 : 0xFFFFF6C8);
        c.drawCircle(w * 0.7f, h * 0.24f, h * 0.06f, paint);
        if (kind == 3) for (int i = 0; i < 40; i++) {
            paint.setColor((60 + i * 37 % 120) << 24 | 0xFFFFFF);
            c.drawCircle(w * (i * 61 % 100) / 100f, h * (i * 37 % 60) / 100f, (0.7f + i % 3 * 0.4f) * dp, paint);
        }
        double turn = 2 * Math.PI / f.w;
        float ground = py(Flight.FLOOR);
        for (int layer = 0; layer < 2; layer++) { // Berge passen nach einer Runde um die Welt wieder aneinander
            float speed = layer == 0 ? 0.3f : 0.6f;
            paint.setColor(theme[2 + layer]);
            path.rewind();
            path.moveTo(0, ground);
            for (int i = 0; i <= 96; i++) {
                float sx = w * i / 96f;
                double u = (camX + (sx - w / 2f) / tile / speed) * turn;
                int n = layer == 0 ? 3 : 4;
                double high = 0.55 + Math.sin(u * n) * 0.25 + Math.sin(u * (n * 2 + 1) + 1) * 0.16 + Math.sin(u * (n * 5 + 2) + 2) * 0.08;
                path.lineTo(sx, ground - (float) high * h * (layer == 0 ? 0.3f : 0.15f));
            }
            path.lineTo(w, ground);
            path.close();
            c.drawPath(path, paint);
        }
        paint.setColor(theme[5]);
        c.drawRect(0, ground, w, h, paint);
        paint.setColor(theme[4]);
        c.drawRect(0, ground, w, ground + tile * 0.7f, paint);
        for (int i = 0; i < f.w / 6; i++) { // Baeume, auf Abstand zu den Basen
            float wx = i * 6 + i * 37 % 40 / 10f, sx = px(f, wx), r = tile * (0.7f + i * 13 % 7 / 10f);
            boolean free = seen(sx);
            for (Flight.Plane p : f.planes) if (p != null) free &= Math.abs(f.delta(p.home, wx)) > 5;
            if (!free) continue;
            paint.setColor(mix(theme[5], 0xFF000000, 0.25f));
            c.drawRect(sx - tile * 0.15f, ground - tile * 1.1f, sx + tile * 0.15f, ground + tile * 0.1f, paint);
            paint.setColor(mix(theme[4], 0xFF12351F, 0.4f + i % 3 * 0.1f));
            c.drawCircle(sx, ground - tile * 1.1f - r * 0.6f, r, paint);
            c.drawCircle(sx - r * 0.6f, ground - tile * 1.1f, r * 0.65f, paint);
            c.drawCircle(sx + r * 0.6f, ground - tile * 1.1f, r * 0.65f, paint);
        }
    }

    /** Halle mit Turm und Fahne; mit jedem Treffer fehlt mehr, am Ende bleiben Truemmer. */
    private void drawBase(Canvas c, Session.View v, Flight f, int s, long now) {
        Flight.Plane p = f.planes[s];
        float sx = px(f, p.home), g = py(Flight.FLOOR), u = tile;
        if (!seen(sx)) return;
        int color = color(p, s), shade = shade(p, s);
        if (p.base == 0) {
            for (int i = 0; i < 7; i++) {
                float ox = (i - 3) * 0.85f * u, high = (0.4f + i * 29 % 10 / 10f) * u;
                paint.setColor(i % 2 == 0 ? 0xFF4A4F57 : mix(shade, 0xFF2A2A2E, 0.6f));
                path.rewind();
                path.moveTo(sx + ox - 0.6f * u, g);
                path.lineTo(sx + ox - 0.2f * u, g - high);
                path.lineTo(sx + ox + 0.7f * u, g);
                path.close();
                c.drawPath(path, paint);
            }
            if (Math.random() < 0.15) puff(f.wrap(p.home + (float) Math.random() * 4 - 2), Flight.FLOOR - 0.6f, 0x605A5F66, 1);
            return;
        }
        float hurt = 1 - p.base / (float) f.full;
        paint.setColor(0xFF59636E);
        c.drawRect(sx + 1.55f * u, g - 3.3f * u, sx + 2.75f * u, g, paint); // Turm
        paint.setColor(0xFFBFE6F7);
        c.drawRect(sx + 1.4f * u, g - 3.3f * u, sx + 2.9f * u, g - 2.55f * u, paint);
        paint.setColor(shade);
        c.drawRect(sx + 1.3f * u, g - 3.55f * u, sx + 3 * u, g - 3.25f * u, paint);
        paint.setColor(mix(color, 0xFF3A3A40, hurt * 0.55f)); // Halle mit rundem Dach
        path.rewind();
        path.moveTo(sx - 3 * u, g);
        path.lineTo(sx - 3 * u, g - 1.3f * u);
        path.cubicTo(sx - 2.7f * u, g - 3.1f * u, sx + 0.9f * u, g - 3.1f * u, sx + 1.2f * u, g - 1.3f * u);
        path.lineTo(sx + 1.2f * u, g);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(mix(shade, 0xFF2A2A2E, 0.45f));
        c.drawRoundRect(sx - 2.3f * u, g - 1.5f * u, sx + 0.5f * u, g + 0.02f * u, 0.3f * u, 0.3f * u, paint);
        stroke(mix(shade, 0xFF000000, 0.35f), 0.09f * u);
        for (int i = 1; i < 4; i++) c.drawLine(sx + (-2.3f + i * 0.7f) * u, g - 1.4f * u, sx + (-2.3f + i * 0.7f) * u, g, paint);
        for (int i = 0; i < Math.round(hurt * 6); i++) { // Risse
            float ox = sx + (-2.6f + i * 0.72f) * u, oy = g - (1.6f + i % 2 * 0.5f) * u;
            stroke(0xFF26282C, 0.13f * u);
            c.drawLine(ox, oy, ox + 0.3f * u, oy + 0.45f * u, paint);
            c.drawLine(ox + 0.3f * u, oy + 0.45f * u, ox + 0.05f * u, oy + 0.85f * u, paint);
        }
        stroke(0xFFDCE4EA, 0.1f * u); // Fahne
        c.drawLine(sx + 2.15f * u, g - 3.5f * u, sx + 2.15f * u, g - 5.2f * u, paint);
        paint.setStyle(Paint.Style.FILL);
        float wave = (float) Math.sin(now / 200.0 + s) * 0.15f * u;
        paint.setColor(color);
        path.rewind();
        path.moveTo(sx + 2.2f * u, g - 5.2f * u);
        path.lineTo(sx + 3.6f * u, g - 5 * u + wave);
        path.lineTo(sx + 2.2f * u, g - 4.3f * u);
        path.close();
        c.drawPath(path, paint);
        if (p.base <= f.full / 2 && Math.random() < 0.12 * (1 + hurt)) puff(f.wrap(p.home - 1), Flight.FLOOR - 2.4f, 0x70404349, 1.2f);
        float step = 4.8f * u / f.full, first = sx - 2.4f * u;
        for (int i = 0; i < f.full; i++) { // was sie noch aushaelt
            paint.setColor(i < p.base ? 0xFFFFFFFF : 0x50000000);
            c.drawRoundRect(first + (i + 0.1f) * step, g + 0.95f * u, first + (i + (p.chip && i == p.base - 1 ? 0.45f : 0.9f)) * step, g + 1.4f * u, 0.15f * u, 0.15f * u, paint);
        }
        boolean ours = s == v.slot || v.slot >= 0 && f.mates(s, v.slot);
        write(c, p.side >= 0 ? ours ? "Eure Basis" : "Basis " + TEAM[p.side] : ours ? "Deine Basis" : v.name(s), sx, g + 2.25f * u, Math.max(9 * dp, 0.75f * u), ours ? 0xFFFFE08A : 0xFFFFFFFF, Paint.Align.CENTER);
    }

    /** Wo die naechste Bombe aufschlagen wuerde. */
    private void drawAim(Canvas c, Flight f, int slot) {
        Flight.Bomb b = Flight.release(f.planes[slot], slot);
        for (int i = 1; i < 90; i++) {
            boolean end = f.fall(b);
            float sx = px(f, b.x), sy = py(Math.min(b.y, Flight.FLOOR));
            if (end) {
                stroke(0xE0FFFFFF, 2 * dp);
                c.drawCircle(sx, sy, tile * 0.8f, paint);
                c.drawLine(sx - tile * 1.2f, sy, sx + tile * 1.2f, sy, paint);
                c.drawLine(sx, sy - tile * 1.2f, sx, sy + tile * 1.2f, paint);
                paint.setStyle(Paint.Style.FILL);
                return;
            }
            if (i % 3 != 0) continue;
            paint.setColor(0x70FFFFFF);
            c.drawCircle(sx, sy, 1.8f * dp, paint);
        }
    }

    /** Licht, das Geister zurueckbringt. */
    private void glow(Canvas c, float sx, float sy, float r) {
        paint.setStyle(Paint.Style.FILL);
        for (int i = 3; i > 0; i--) {
            paint.setColor(i == 1 ? 0xFFFFFFFF : i == 2 ? 0xB09FF3FF : 0x409FF3FF);
            c.drawCircle(sx, sy, r * (0.4f + 0.6f * i), paint);
        }
    }

    /** Items am Fallschirm, am Boden ohne; kurz vor dem Verschwinden blinken sie. */
    private void drawDrops(Canvas c, Flight f, long now) {
        for (Flight.Drop d : f.drops) {
            float sx = px(f, d.x), r = tile * 1.05f, sy = py(d.y) + (d.landed() ? 0 : 0.08f * tile * Math.min(1.2f, (now - arrived) / 33f));
            if (!seen(sx) || d.life < 3 * Game.RATE && now / 120 % 2 == 0) continue;
            c.save();
            if (!d.landed()) {
                c.rotate((float) Math.sin(now / 420.0 + d.kind) * 9, sx, sy - 3 * r);
                stroke(0xD0E8EDF1, tile * 0.08f);
                for (int i = -1; i <= 1; i++) c.drawLine(sx + i * r * 1.45f, sy - r * 2.5f, sx + i * r * 0.5f, sy - r * 0.9f, paint);
                paint.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 4; i++) { // Schirm in vier Bahnen
                    paint.setColor(i % 2 == 0 ? 0xFFE2503F : 0xFFF4F1E6);
                    c.drawArc(sx - r * 1.5f, sy - r * 3.9f, sx + r * 1.5f, sy - r * 1.1f, 180 + i * 45, 45, true, paint);
                }
            }
            icon(c, d.kind, sx, sy, r);
            c.restore();
        }
    }

    private void drawShots(Canvas c, Flight f, long now) {
        float on = Math.min(1.2f, (now - arrived) / 33f);
        for (Flight.Bullet b : f.bullets) {
            float cos = (float) Math.cos(b.angle) * tile, sin = (float) Math.sin(b.angle) * tile, sx = px(f, b.x) + cos * 1.4f * on, sy = py(b.y) + sin * 1.4f * on;
            if (!seen(sx)) continue;
            stroke(0xFFFFE27A, tile * 0.2f);
            c.drawLine(sx - cos * 1.1f, sy - sin * 1.1f, sx, sy, paint);
            stroke(0xFFFFFFFF, tile * 0.09f);
            c.drawLine(sx - cos * 0.5f, sy - sin * 0.5f, sx, sy, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        for (Flight.Bomb b : f.bombs) {
            float sx = px(f, b.x) + b.vx * tile * on, sy = py(b.y) + b.vy * tile * on;
            if (!seen(sx)) continue;
            c.save();
            c.rotate((float) Math.toDegrees(Math.atan2(b.vy, b.vx)), sx, sy);
            shell(c, sx, sy, tile * 0.75f, color(f, b.owner));
            c.restore();
        }
    }

    /** Fadenkreuz auf dem Flugzeug, das die Rakete verfolgen wuerde. */
    private void drawLock(Canvas c, Flight f, int s, long now) {
        if (s < 0) return;
        boolean base = s >= Game.SLOTS;
        float sx = px(f, base ? f.planes[s - Game.SLOTS].home : x[s]), sy = base ? py(Flight.FLOOR - 1.6f) : py(y[s]);
        if (!seen(sx)) return;
        float r = tile * ((base ? 3.6f : 2.4f) + 0.15f * (float) Math.sin(now / 120.0));
        stroke(0xE0FF5A48, 2 * dp);
        for (int i = 0; i < 4; i++) c.drawArc(sx - r, sy - r, sx + r, sy + r, i * 90 + 20, 50, false, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawRockets(Canvas c, Flight f, long now) {
        float on = Math.min(1.2f, (now - arrived) / 33f);
        for (Flight.Rocket r : f.rockets) {
            float cos = (float) Math.cos(r.angle), sin = (float) Math.sin(r.angle), v = r.guided ? 0.8f : 1.15f, sx = px(f, r.x) + cos * v * on * tile, sy = py(r.y) + sin * v * on * tile;
            if (Math.random() < 0.6) puff(f.wrap(r.x - cos * 1.3f), r.y - sin * 1.3f, 0x90E8EDF1, 0.7f);
            if (!seen(sx)) continue;
            c.save();
            c.rotate((float) Math.toDegrees(r.angle), sx, sy);
            missile(c, sx, sy, tile * (r.guided ? 1 : 0.75f), color(f, r.owner), now);
            c.restore();
        }
    }

    /** Lenkrakete, Spitze nach rechts. */
    private void missile(Canvas c, float sx, float sy, float r, int color, long now) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFA23A);
        c.drawOval(sx - r * (1.7f + 0.3f * (float) Math.sin(now / 25.0)), sy - r * 0.2f, sx - r * 0.7f, sy + r * 0.2f, paint);
        paint.setColor(color);
        c.drawRect(sx - r * 0.95f, sy - r * 0.45f, sx - r * 0.55f, sy + r * 0.45f, paint);
        paint.setColor(0xFFF4F1E6);
        c.drawRoundRect(sx - r * 0.9f, sy - r * 0.2f, sx + r * 0.7f, sy + r * 0.2f, r * 0.15f, r * 0.15f, paint);
        paint.setColor(0xFFE2503F);
        c.drawOval(sx + r * 0.3f, sy - r * 0.21f, sx + r, sy + r * 0.21f, paint);
    }

    /** Bombe mit Leitwerk, Spitze nach rechts. */
    void shell(Canvas c, float sx, float sy, float r, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF2A3038);
        path.rewind();
        path.moveTo(sx - r * 0.5f, sy);
        path.lineTo(sx - r * 1.15f, sy - r * 0.6f);
        path.lineTo(sx - r * 0.95f, sy);
        path.lineTo(sx - r * 1.15f, sy + r * 0.6f);
        path.close();
        c.drawPath(path, paint);
        c.drawOval(sx - r * 0.8f, sy - r * 0.45f, sx + r, sy + r * 0.45f, paint);
        paint.setColor(color);
        c.drawRect(sx - r * 0.15f, sy - r * 0.43f, sx + r * 0.15f, sy + r * 0.43f, paint);
        paint.setColor(0x60FFFFFF);
        c.drawOval(sx + r * 0.2f, sy - r * 0.3f, sx + r * 0.7f, sy - r * 0.1f, paint);
    }

    private void drawPlane(Canvas c, Session.View v, Flight f, int s, boolean puff, long now) {
        Flight.Plane p = f.planes[s];
        float sx = px(f, x[s]), sy = py(y[s]), u = tile;
        if (!seen(sx)) return;
        if (p.base == 0) {
            float bob = (float) Math.sin(now / 260.0 + s) * u * 0.12f;
            figures.spirit(c, s, sx, sy + bob, u * 1.15f, Math.cos(a[s]) >= 0 ? World.RIGHT : World.LEFT, s == v.slot ? 215 : 130);
            if (p.crown) figures.crown(c, sx, sy + bob, u);
            for (int i = 0; i < p.lights; i++) glow(c, sx + (i - (p.lights - 1) / 2f) * u * 1.1f, sy + u * 1.9f, u * 0.3f);
            return;
        }
        if (p.stall) sx += (float) Math.sin(now / 18.0) * u * 0.12f; // schuettelt sich
        boolean blink = p.safe > 0 && now / 80 % 2 == 0;
        if (puff && p.hp * 2 <= p.health()) puff(x[s], y[s], p.hp * 4 <= p.health() ? 0xA0303238 : 0x70808790, 0.6f);
        if (!blink) {
            c.save();
            c.rotate((float) Math.toDegrees(a[s]), sx, sy);
            float flat = Math.abs(roll[s]) < 0.12f ? 0.12f * Math.signum(roll[s] + 0.001f) : roll[s];
            c.scale(1, flat, sx, sy);
            plane(c, s, sx, sy, u, p, now);
            c.restore();
        }
        if (s == v.slot) {
            if (p.stall) shadowed(c, "Strömungsabriss!", sx, sy - u * 2.4f, 15 * dp, now / 150 % 2 == 0 ? 0xFFFF6A50 : 0xFFFFFFFF, Paint.Align.CENTER);
            return;
        }
        write(c, v.name(s), sx, sy - u * 2.7f, Math.max(9 * dp, u * 0.8f), p.side < 0 ? 0xFFFFFFFF : LIGHT[p.side], Paint.Align.CENTER);
        paint.setColor(0x80000000);
        c.drawRect(sx - u * 1.5f, sy - u * 2.4f, sx + u * 1.5f, sy - u * 2.05f, paint);
        paint.setColor(p.hp * 3 <= p.health() ? 0xFFFF6A50 : 0xFF7ED36B);
        c.drawRect(sx - u * 1.5f, sy - u * 2.4f, sx + u * (-1.5f + 3f * p.hp / p.health()), sy - u * 2.05f, paint);
    }

    /** Flugzeug mit Pilot, Nase nach rechts; u ist eine Einheit der Welt. */
    private void plane(Canvas c, int s, float sx, float sy, float u, Flight.Plane p, long now) {
        int color = color(p, s), shade = shade(p, s);
        float hx = sx - u * 0.25f, hy = sy - u * 0.95f, r = u * 0.62f;
        figures.figure(c, s, hx, hy, r, World.RIGHT, 0, p.gloomy()); // Kopf schaut aus dem Rumpf
        if (p.gloomy()) figures.misery(c, hx, hy, r, World.RIGHT, now);
        if (p.talent != 0) figures.outfit(c, p.talent, hx, hy, r, World.RIGHT, now);
        if (p.crown) figures.crown(c, hx, hy, r);
        paint.setStyle(Paint.Style.FILL);
        if (p.type == Flight.ACE) jet(c, sx, sy, u, p, color, shade, now);
        else {
            // Der Bomber ist laenger und dicker, der Jaeger kurz und schlank
            float wide = p.type == Flight.BOMBER_PLANE ? 1.22f : p.type == Flight.FIGHTER ? 0.88f : 1, thick = p.type == Flight.BOMBER_PLANE ? 1.3f : p.type == Flight.FIGHTER ? 0.8f : 1;
            c.save();
            c.scale(wide, thick, sx, sy);
            propeller(c, s, sx, sy, u, p, color, shade, now);
            c.restore();
            if (p.type == Flight.BOMBER_PLANE) { // zweiter Motor am Fluegel
                paint.setColor(0xFF3B434C);
                c.drawRoundRect(sx - u * 0.2f, sy + u * 0.05f, sx + u * 0.95f, sy + u * 0.5f, u * 0.2f, u * 0.2f, paint);
                float blade = u * (0.2f + 0.5f * (float) Math.abs(Math.cos(now / 17.0 + s)));
                paint.setColor(0xE02A3038);
                c.drawRoundRect(sx + u * 0.95f, sy + u * 0.27f - blade, sx + u * 1.07f, sy + u * 0.27f + blade, u * 0.05f, u * 0.05f, paint);
            } else if (p.type == Flight.FIGHTER) { // Doppeldecker: oberer Fluegel mit Streben
                stroke(shade, u * 0.09f);
                c.drawLine(sx + u * 0.6f, sy, sx + u * 0.75f, sy - u * 1.3f, paint);
                c.drawLine(sx + u * 0.95f, sy, sx + u * 1.1f, sy - u * 1.3f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(shade);
                c.drawRoundRect(sx + u * 0.3f, sy - u * 1.45f, sx + u * 1.45f, sy - u * 1.22f, u * 0.12f, u * 0.12f, paint);
            }
        }
        for (int i = 0; i < p.bombs; i++) {
            float ox = (i % 3 - (Math.min(3, p.bombs) - 1) / 2f) * u * 0.75f, oy = (p.type == Flight.ACE ? 0.55f : p.type == Flight.BOMBER_PLANE ? 0.95f : 0.72f) * u + i / 3 * u * 0.35f;
            if (p.type == Flight.ACE) {
                paint.setColor(0xFFF4F1E6);
                c.drawRoundRect(sx + ox - u * 0.35f, sy + oy - u * 0.09f, sx + ox + u * 0.3f, sy + oy + u * 0.09f, u * 0.07f, u * 0.07f, paint);
                paint.setColor(0xFFE2503F);
                c.drawCircle(sx + ox + u * 0.3f, sy + oy, u * 0.1f, paint);
            } else shell(c, sx + ox, sy + oy, u * 0.32f, color);
        }
    }

    /** Strahlflugzeug mit Pfeilfluegeln und Nachbrenner. */
    private void jet(Canvas c, float sx, float sy, float u, Flight.Plane p, int color, int shade, long now) {
        float flame = u * (1 + 0.35f * (float) Math.sin(now / 23.0));
        paint.setColor(0xD0FF7A1F);
        c.drawOval(sx - u * 2.1f - flame, sy - u * 0.28f, sx - u * 1.7f, sy + u * 0.28f, paint);
        paint.setColor(0xF0FFF1B0);
        c.drawOval(sx - u * 2.1f - flame * 0.5f, sy - u * 0.15f, sx - u * 1.7f, sy + u * 0.15f, paint);
        shape(c, shade, sx - u * 0.9f, sy - u * 0.2f, sx - u * 2.3f, sy - u * 1.5f, sx - u * 1.85f, sy - u * 1.5f, sx - u * 0.1f, sy - u * 0.3f);
        paint.setColor(0xFF3B434C);
        c.drawRect(sx - u * 2.1f, sy - u * 0.3f, sx - u * 1.7f, sy + u * 0.3f, paint);
        paint.setColor(color);
        path.rewind();
        path.moveTo(sx - u * 1.9f, sy - u * 0.42f);
        path.cubicTo(sx - u * 0.5f, sy - u * 0.6f, sx + u, sy - u * 0.5f, sx + u * 2.6f, sy + u * 0.08f);
        path.cubicTo(sx + u, sy + u * 0.42f, sx - u, sy + u * 0.45f, sx - u * 1.9f, sy + u * 0.36f);
        path.close();
        c.drawPath(path, paint);
        shape(c, 0xFF22272D, sx + u * 1.7f, sy - u * 0.2f, sx + u * 2.95f, sy + u * 0.08f, sx + u * 1.7f, sy + u * 0.26f);
        shape(c, shade, sx + u * 0.7f, sy + u * 0.05f, sx - u * 1.7f, sy + u * 0.5f, sx - u * 1.2f, sy + u * 0.02f);
        paint.setColor(mix(0xFF22272D, 0xFFFF5A2B, Math.max(0, p.heat / 100 - 0.3f) / 0.7f));
        c.drawRect(sx + u * 0.9f, sy + u * 0.27f, sx + u * 2, sy + u * 0.39f, paint);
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

    /** Rumpf, Leitwerk, Fluegel, Rohr und Propeller der einfachen Flugzeuge. */
    private void propeller(Canvas c, int s, float sx, float sy, float u, Flight.Plane p, int color, int shade, long now) {
        paint.setColor(shade); // Leitwerk
        path.rewind();
        path.moveTo(sx - u * 1.3f, sy);
        path.lineTo(sx - u * 2.05f, sy - u * 1.15f);
        path.lineTo(sx - u * 1.6f, sy - u * 1.1f);
        path.lineTo(sx - u * 0.7f, sy - u * 0.3f);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(color); // Rumpf
        path.rewind();
        path.moveTo(sx - u * 2.05f, sy - u * 0.25f);
        path.cubicTo(sx - u, sy - u * 0.65f, sx + u * 0.6f, sy - u * 0.75f, sx + u * 1.45f, sy - u * 0.4f);
        path.cubicTo(sx + u * 1.7f, sy - u * 0.2f, sx + u * 1.7f, sy + u * 0.2f, sx + u * 1.45f, sy + u * 0.4f);
        path.cubicTo(sx + u * 0.4f, sy + u * 0.75f, sx - u, sy + u * 0.4f, sx - u * 2.05f, sy);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(0xFF3B434C); // Haube
        c.drawRoundRect(sx + u * 1.2f, sy - u * 0.42f, sx + u * 1.62f, sy + u * 0.42f, u * 0.15f, u * 0.15f, paint);
        if (p.has(Flight.ARMOR)) {
            paint.setColor(0x90C9D3DC);
            c.drawRoundRect(sx + u * 0.3f, sy - u * 0.5f, sx + u * 1.1f, sy + u * 0.5f, u * 0.12f, u * 0.12f, paint);
        }
        paint.setColor(shade); // Fluegel
        c.drawRoundRect(sx - u * 0.75f, sy + u * 0.02f, sx + u * 0.75f, sy + u * 0.34f, u * 0.16f, u * 0.16f, paint);
        paint.setColor(0xFF22272D); // Rohr, gluehend wenn heiss
        for (int e = p.has(Flight.TWIN) ? -1 : 1; e <= 1; e += 2) {
            paint.setColor(mix(0xFF22272D, 0xFFFF5A2B, Math.max(0, p.heat / 100 - 0.3f) / 0.7f));
            c.drawRect(sx + u * 0.7f, sy + e * u * 0.42f - u * 0.08f, sx + u * 1.85f, sy + e * u * 0.42f + u * 0.08f, paint);
        }
        stroke(0xFF22272D, u * 0.13f); // Fahrwerk
        c.drawLine(sx + u * 0.4f, sy + u * 0.4f, sx + u * 0.55f, sy + u * 0.8f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF22272D);
        c.drawCircle(sx + u * 0.55f, sy + u * 0.85f, u * 0.24f, paint);
        float blade = u * (0.35f + 0.65f * (float) Math.abs(Math.sin(now / 17.0 + s))); // Propeller
        paint.setColor(0x50E8EDF1);
        c.drawOval(sx + u * 1.62f, sy - u, sx + u * 1.88f, sy + u, paint);
        paint.setColor(0xE02A3038);
        c.drawRoundRect(sx + u * 1.68f, sy - blade, sx + u * 1.82f, sy + blade, u * 0.06f, u * 0.06f, paint);
    }

    /** Volle Wolken sind dicht und verdecken, was darin fliegt; durchsuchte sind nur ein Hauch und wachsen langsam nach. */
    private void drawClouds(Canvas c, Flight f, int[] theme) {
        for (int i = 0; i < f.empty.length; i++) {
            float sx = px(f, f.cloudX(i)), sy = py(f.cloudY(i)), r = f.cloudR(i) * tile;
            if (!seen(sx)) continue;
            float full = f.empty[i] == 0 ? 1 : Math.max(0, 1 - f.empty[i] / (3f * Game.RATE));
            int alpha = Math.round(28 + full * 206);
            puffs(c, sx, sy + r * 0.07f, r, Math.round(alpha * 0.55f) << 24 | mix(theme[6], theme[0], 0.45f) & 0xFFFFFF);
            puffs(c, sx, sy, r * 0.96f, alpha << 24 | theme[6]);
        }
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

    private void drawEffects(Canvas c, Flight f, float passed, long now) {
        for (int i = 0; i < BITS; i++) {
            float[] b = bits[i];
            if (b[4] <= 0) continue;
            b[4] -= passed;
            if (b[5] > 0) b[3] += b[5] * passed;
            b[0] = f.wrap(b[0] + b[2] * passed);
            b[1] += b[3] * passed;
            float sx = px(f, b[0]), sy = py(b[1]), left = Math.max(0, b[4]);
            if (b[5] < 0) {
                paint.setColor(Math.round((bitColor[i] >>> 24) * Math.min(1, left * 2)) << 24 | bitColor[i] & 0xFFFFFF);
                c.drawCircle(sx, sy, tile * (0.9f - Math.min(0.6f, left * 0.6f)), paint);
            } else {
                float r = tile * 0.26f * Math.min(1, left * 2 + 0.2f);
                paint.setColor(bitColor[i]);
                c.drawRect(sx - r, sy - r, sx + r, sy + r, paint);
            }
        }
        for (Flight.Blast b : f.blasts) {
            float sx = px(f, b.x), sy = py(b.y), t = Math.min(1, (b.age + (now - arrived) / 33f) / 15);
            if (!seen(sx)) continue;
            int fade = Math.round((1 - t) * 230) << 24;
            boolean small = b.kind == Flight.Blast.SPARK || b.kind == Flight.Blast.HIT;
            float big = tile * (small ? 0.5f : b.kind == Flight.Blast.BASE ? 5.5f : b.kind == Flight.Blast.PLANE ? 2.6f : 3.3f);
            if (small && b.age > 4) continue;
            paint.setColor(fade | (small ? 0xFFF1B0 : 0xFF7A1F));
            c.drawCircle(sx, sy, big * (0.35f + t * 0.65f), paint);
            paint.setColor(fade | 0xFFF1B0);
            c.drawCircle(sx, sy, big * (0.28f + t * 0.35f), paint);
        }
    }

    /** Am linken und rechten Rand: Pfeile zeigen Flugzeuge, Haeuschen mit Spitze Basen ausserhalb des Bildes. Je naeher, desto groesser. */
    private void drawPointers(Canvas c, Flight f, int me) {
        int w = getWidth(), h = getHeight();
        for (int side = -1; side <= 1; side += 2) {
            int n = 0;
            boolean spirit = f.planes[me].base == 0; // Geister sehen, wo Lichter sind
            for (int i = 0; i < Math.min(4, f.lights.size()) && spirit; i++) {
                float sx = px(f, f.lights.get(i)[0]);
                if (side < 0 ? sx > 0 : sx < w) continue;
                n = place(n, 2 * Game.SLOTS + i, py(f.lights.get(i)[1]));
            }
            for (int i = 0; i < 2 * Game.SLOTS; i++) { // erst Flugzeuge, dann Basen
                int s = i % Game.SLOTS;
                boolean base = i >= Game.SLOTS;
                Flight.Plane p = f.planes[s];
                if (p == null || p.left || p.base == 0 || (base ? !f.leads(s) : s == me || !p.flying())) continue;
                float sx = px(f, base ? p.home : x[s]), margin = (base ? 3 : 1.5f) * tile;
                if (side < 0 ? sx > -margin : sx < w + margin) continue;
                n = place(n, i, base ? h * 0.5f : py(y[s]));
            }
            float top = 72 * dp, low = h - 124 * dp, gap = Math.min(27 * dp, n < 2 ? 0 : (low - top) / (n - 1));
            for (int i = 0; i < n; i++) markY[i] = Math.max(markY[i], i == 0 ? top : markY[i - 1] + gap); // auseinanderschieben
            for (int i = n - 1; i >= 0; i--) markY[i] = Math.min(markY[i], i == n - 1 ? low : markY[i + 1] - gap);
            for (int i = 0; i < n; i++) {
                if (mark[i] >= 2 * Game.SLOTS) {
                    pointer(c, side < 0 ? insetLeft + 20 * dp : w - insetRight - 20 * dp, markY[i], side, 12 * dp, false, 0xFF9FF3FF);
                    continue;
                }
                int s = mark[i] % Game.SLOTS;
                boolean base = mark[i] >= Game.SLOTS;
                float far = Math.abs(f.delta(camX, base ? f.planes[s].home : x[s])), r = (13 - Math.min(5, far / 14)) * dp;
                pointer(c, side < 0 ? insetLeft + 20 * dp : w - insetRight - 20 * dp, markY[i], side, r, base, color(f, s));
            }
        }
    }

    /** Reiht einen Hinweis nach Hoehe geordnet ein; liefert die neue Anzahl. */
    private int place(int n, int what, float want) {
        int at = n;
        while (at > 0 && markY[at - 1] > want) {
            markY[at] = markY[at - 1];
            mark[at] = mark[at - 1];
            at--;
        }
        markY[at] = want;
        mark[at] = what;
        return n + 1;
    }

    private void pointer(Canvas c, float ex, float ey, int side, float r, boolean base, int color) {
        for (int i = 0; i < 2; i++) { // dunkler Rand, damit er auf jedem Himmel zu sehen ist
            float k = i == 0 ? r + 2 * dp : r;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i == 0 ? 0xC014181C : color);
            path.rewind();
            if (base) {
                float hx = ex - side * r * 0.35f;
                path.moveTo(hx - k * 0.75f, ey + k * 0.8f);
                path.lineTo(hx - k * 0.75f, ey - k * 0.15f);
                path.lineTo(hx, ey - k * 0.95f);
                path.lineTo(hx + k * 0.75f, ey - k * 0.15f);
                path.lineTo(hx + k * 0.75f, ey + k * 0.8f);
                path.close();
                path.moveTo(ex + side * r * 0.6f, ey - k * 0.4f);
                path.lineTo(ex + side * (r * 0.6f + k * 0.6f), ey + r * 0.15f);
                path.lineTo(ex + side * r * 0.6f, ey + k * 0.4f + r * 0.3f);
            } else {
                path.moveTo(ex + side * k, ey);
                path.lineTo(ex - side * k * 0.75f, ey - k * 0.8f);
                path.lineTo(ex - side * k * 0.3f, ey);
                path.lineTo(ex - side * k * 0.75f, ey + k * 0.8f);
            }
            path.close();
            c.drawPath(path, paint);
        }
    }

    // ---- Anzeigen ----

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

    private void drawPanel(Canvas c, Session.View v, Flight f, int me, long now) {
        paint.setStyle(Paint.Style.FILL);
        int w = getWidth(), h = getHeight();
        int seconds = Math.max(0, (Flight.LIMIT - f.clock + Game.RATE - 1) / Game.RATE);
        if (f.phase == Game.PLAY) shadowed(c, seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60, w / 2f, 28 * dp, 19 * dp, seconds <= 20 ? 0xFFFF9A7C : 0xFFFFFFFF, Paint.Align.CENTER);
        // Rundkarte: die eigene Lage in der Mitte, Haeuschen sind Basen, Punkte Flugzeuge
        float half = 92 * dp, my = 54 * dp;
        paint.setColor(0x9014181C);
        c.drawRoundRect(w / 2f - half - 8 * dp, my - 9 * dp, w / 2f + half + 8 * dp, my + 9 * dp, 9 * dp, 9 * dp, paint);
        float middle = me >= 0 ? x[me] : camX;
        for (int s = 0; s < Game.SLOTS; s++) {
            Flight.Plane p = f.planes[s];
            if (p == null) continue;
            float bx = w / 2f + f.delta(middle, p.home) / f.w * 2 * half;
            paint.setColor(p.base > 0 ? color(f, s) : 0xFF56606A);
            path.rewind();
            path.moveTo(bx - 5 * dp, my + 6 * dp);
            path.lineTo(bx - 5 * dp, my + 1 * dp);
            path.lineTo(bx, my - 4 * dp);
            path.lineTo(bx + 5 * dp, my + 1 * dp);
            path.lineTo(bx + 5 * dp, my + 6 * dp);
            path.close();
            if (f.leads(s)) c.drawPath(path, paint);
            if (!p.flying() || p.base == 0) continue;
            float qx = w / 2f + f.delta(middle, x[s]) / f.w * 2 * half, qy = my - 6 * dp + y[s] / Flight.FLOOR * 10 * dp;
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(qx, qy, (s == v.slot ? 4.6f : 3.6f) * dp, paint);
            paint.setColor(color(f, s));
            c.drawCircle(qx, qy, 2.7f * dp, paint);
        }
        for (float[] l : f.lights) glow(c, w / 2f + f.delta(middle, l[0]) / f.w * 2 * half, my - 6 * dp + l[1] / Flight.FLOOR * 10 * dp, 1.7f * dp);
        float rx = w - insetRight - 14 * dp;
        for (int i0 = 2 * Game.SLOTS - 1; i0 >= 0; i0--) { // alle auf einen Blick, Teams beisammen: Farbe, Basis, Siege
            int s = i0 % Game.SLOTS;
            Flight.Plane p = f.planes[s];
            if (p == null || Math.max(0, p.side) != i0 / Game.SLOTS) continue;
            paint.setColor((p.base > 0 ? 0xC0000000 : 0x50000000) | (p.side < 0 ? 0x14181C : DARK[p.side] & 0xFFFFFF));
            c.drawRoundRect(rx - 44 * dp, 8 * dp, rx, 42 * dp, 8 * dp, 8 * dp, paint);
            paint.setColor((p.base > 0 ? 0xFF000000 : 0x60000000) | Figures.COLORS[s] & 0xFFFFFF);
            c.drawCircle(rx - 32 * dp, 20 * dp, 6 * dp, paint);
            write(c, "★" + p.wins, rx - 22 * dp, 24.5f * dp, 11 * dp, 0xFFFFD24A, Paint.Align.LEFT);
            float part = 36f / f.full;
            for (int i = 0; i < f.full; i++) {
                paint.setColor(i < p.base ? 0xFFE8EDF1 : 0x40FFFFFF);
                c.drawRect(rx - (39 - part * i) * dp, 32 * dp, rx - (39 - part * (i + 0.75f)) * dp, 37 * dp, paint);
            }
            rx -= 50 * dp;
        }
        if (v.slot < 0) return;
        Flight.Plane p = f.planes[v.slot];
        float lx = insetLeft + 98 * dp;
        if (p.base > 0) {
            shadowed(c, "Flugzeug", lx, 19 * dp, 11 * dp, 0xFFE8EDF1, Paint.Align.LEFT);
            bar(c, lx + 54 * dp, 10 * dp, 74 * dp, p.hp / (float) p.health(), p.hp * 3 <= p.health() ? 0xFFFF6A50 : 0xFF7ED36B);
            shadowed(c, "Basis", lx, 36 * dp, 11 * dp, 0xFFE8EDF1, Paint.Align.LEFT);
            bar(c, lx + 54 * dp, 27 * dp, 74 * dp, (p.base - (p.chip ? 0.5f : 0)) / f.full, p.base <= f.full / 3 ? 0xFFFF6A50 : p.side < 0 ? Figures.COLORS[v.slot] : 0xFFFFD45A);
            float slow = Flight.slow(p) / (Flight.top(p) * 1.3f); // Strich: darunter reisst die Stroemung ab
            boolean danger = p.v < Flight.slow(p) * 1.2f || p.stall;
            shadowed(c, "Tempo", lx, 53 * dp, 11 * dp, 0xFFE8EDF1, Paint.Align.LEFT);
            bar(c, lx + 54 * dp, 44 * dp, 74 * dp, p.v / (Flight.top(p) * 1.3f), danger ? 0xFFFF6A50 : 0xFF9FD8F5);
            paint.setColor(0xFFFFFFFF);
            c.drawRect(lx + (54 + 74 * slow) * dp, 42.5f * dp, lx + (55.5f + 74 * slow) * dp, 54.5f * dp, paint);
            if (p.extraTime > 0) { // gefundenes Item mit Restzeit
                float ex = lx + 150 * dp;
                icon(c, p.extra, ex, 24 * dp, 13 * dp);
                bar(c, ex - 13 * dp, 40 * dp, 26 * dp, p.extraTime / (float) Flight.LASTS, 0xFFFFD45A);
            }
        } else {
            shadowed(c, "Geist", lx, 30 * dp, 16 * dp, 0xFFE8EDF1, Paint.Align.LEFT);
            for (int i = 0; i < Flight.LIGHTS; i++) {
                paint.setColor(0x66000000);
                c.drawCircle(lx + (64 + i * 24) * dp, 25 * dp, 8 * dp, paint);
                if (i < p.lights) glow(c, lx + (64 + i * 24) * dp, 25 * dp, 5 * dp);
            }
        }
        // Bedienung
        float radius = controls.radius(true, size) * 0.8f;
        padX = insetLeft + Math.max(82 * dp, radius + 16 * dp);
        padY = h - Math.max(78 * dp, radius + 16 * dp);
        fireX = w - insetRight - 64 * dp;
        fireY = h - 66 * dp;
        dropX = fireX - 100 * dp;
        dropY = h - 50 * dp;
        boolean held = stick >= 0;
        float dx = held ? fingerX - originX : 0, dy = held ? fingerY - originY : 0, far = (float) Math.hypot(dx, dy), limit = KNOB * dp * size;
        if (far > limit) {
            dx *= limit / far;
            dy *= limit / far;
        }
        controls.drawStick(c, held ? originX : padX, held ? originY : padY, size, dx, dy);
        if (p.base > 0) { // Der Ring fuellt sich mit der Hitze
            boolean down = trigger >= 0 || keyFire;
            paint.setColor(p.jam ? 0xD0702A20 : 0xD02B3640);
            c.drawCircle(fireX, fireY, (down ? 40 : 43) * dp, paint);
            stroke(0x60000000, 6 * dp);
            c.drawCircle(fireX, fireY, 46 * dp, paint);
            stroke(p.jam ? now / 150 % 2 == 0 ? 0xFFFF4A30 : 0xFFFFA08C : mix(0xFFFFD45A, 0xFFFF4A30, p.heat / 100), 6 * dp);
            if (p.heat > 1) c.drawArc(fireX - 46 * dp, fireY - 46 * dp, fireX + 46 * dp, fireY + 46 * dp, -90, 360 * p.heat / 100, false, paint);
            paint.setStyle(Paint.Style.FILL);
            write(c, p.jam ? "Zu heiss" : "MG", fireX, fireY + 6 * dp, (p.jam ? 14 : 19) * dp, 0xFFFFFFFF, Paint.Align.CENTER);
        }
        if (armed()) {
            rocketX = fireX - 6 * dp;
            rocketY = fireY - 88 * dp;
            boolean ready = p.rocket == 0;
            paint.setColor(ready ? 0xFFB3202A : 0xA02B3640);
            c.drawCircle(rocketX, rocketY, 30 * dp, paint);
            c.save();
            c.rotate(-35, rocketX, rocketY);
            if (ready) missile(c, rocketX, rocketY, 17 * dp, 0xFFFFD45A, now);
            c.restore();
            if (!ready) {
                stroke(0xFFFFD45A, 4 * dp);
                c.drawArc(rocketX - 28 * dp, rocketY - 28 * dp, rocketX + 28 * dp, rocketY + 28 * dp, -90, 360f * (Flight.RELOAD - Math.min(Flight.RELOAD, p.rocket)) / Flight.RELOAD, false, paint);
                paint.setStyle(Paint.Style.FILL);
                write(c, String.valueOf((p.rocket + Game.RATE - 1) / Game.RATE), rocketX, rocketY + 6 * dp, 17 * dp, 0xFFE8EDF1, Paint.Align.CENTER);
            }
        }
        if (p.base == 0) return; // Geister sind unbewaffnet
        paint.setColor(p.bombs > 0 ? 0xFFF2A33A : 0x802B3640);
        c.drawCircle(dropX, dropY, (now - dropped < 130 ? 33 : 36) * dp, paint);
        write(c, p.type == Flight.ACE ? "Rakete" : "Bombe", dropX, dropY - 4 * dp, 13 * dp, p.bombs > 0 ? 0xFF14181C : 0x90E8EDF1, Paint.Align.CENTER);
        for (int i = 0; i < p.room(); i++) {
            float bx = dropX + (i - (p.room() - 1) / 2f) * Math.min(17, 54f / p.room()) * dp;
            if (i < p.bombs && p.type == Flight.ACE) {
                paint.setColor(0xFF14181C);
                c.drawRoundRect(bx - 2.5f * dp, dropY + 5 * dp, bx + 2.5f * dp, dropY + 19 * dp, 2.5f * dp, 2.5f * dp, paint);
            } else if (i < p.bombs) shell(c, bx, dropY + 12 * dp, (p.room() > 3 ? 5.5f : 7) * dp, 0xFFFFFFFF);
            else {
                paint.setColor(0x40000000);
                c.drawCircle(bx, dropY + 12 * dp, (p.room() > 4 ? 2.5f : 4) * dp, paint);
            }
        }
    }

    /** Zeichen der Startitems. */
    void icon(Canvas c, int kind, float ix, float iy, float r) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFF4F1E6);
        c.drawRoundRect(ix - r, iy - r, ix + r, iy + r, r * 0.3f, r * 0.3f, paint);
        switch (kind) {
            case Flight.LOADED:
                c.save();
                c.rotate(45, ix, iy);
                shell(c, ix, iy, r * 0.75f, 0xFFE2503F);
                c.restore();
                break;
            case Flight.ARMOR:
                paint.setColor(0xFF7C8A97);
                c.drawRoundRect(ix - r * 0.65f, iy - r * 0.65f, ix + r * 0.65f, iy + r * 0.65f, r * 0.15f, r * 0.15f, paint);
                paint.setColor(0xFFDCE4EA);
                for (int i = 0; i < 4; i++) c.drawCircle(ix + (i % 2 * 2 - 1) * r * 0.42f, iy + (i / 2 * 2 - 1) * r * 0.42f, r * 0.12f, paint);
                break;
            case Flight.COOLER:
                stroke(0xFF2F9BD6, r * 0.17f);
                for (int i = 0; i < 3; i++) {
                    float ox = (float) Math.cos(i * Math.PI / 3) * r * 0.7f, oy = (float) Math.sin(i * Math.PI / 3) * r * 0.7f;
                    c.drawLine(ix - ox, iy - oy, ix + ox, iy + oy, paint);
                }
                break;
            case Flight.ENGINE: // Propeller
                paint.setColor(0xFF3B434C);
                for (int i = 0; i < 3; i++) {
                    c.save();
                    c.rotate(i * 120, ix, iy);
                    c.drawOval(ix - r * 0.17f, iy - r * 0.85f, ix + r * 0.17f, iy, paint);
                    c.restore();
                }
                paint.setColor(0xFFE2503F);
                c.drawCircle(ix, iy, r * 0.22f, paint);
                break;
            case Flight.TOOL: // Schraubenschluessel
                c.save();
                c.rotate(45, ix, iy);
                paint.setColor(0xFF56636F);
                c.drawRect(ix - r * 0.14f, iy - r * 0.45f, ix + r * 0.14f, iy + r * 0.85f, paint);
                c.drawCircle(ix, iy - r * 0.5f, r * 0.36f, paint);
                paint.setColor(0xFFF4F1E6);
                c.drawRect(ix - r * 0.13f, iy - r * 0.95f, ix + r * 0.13f, iy - r * 0.48f, paint);
                c.restore();
                break;
            default: // zwei Laeufe
                for (int e = -1; e <= 1; e += 2) {
                    paint.setColor(0xFF3B434C);
                    c.drawRect(ix - r * 0.75f, iy + e * r * 0.32f - r * 0.13f, ix + r * 0.35f, iy + e * r * 0.32f + r * 0.13f, paint);
                    paint.setColor(0xFFFFB02E);
                    c.drawCircle(ix + r * 0.6f, iy + e * r * 0.32f, r * 0.16f, paint);
                }
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Fuer die Erklaerseite: Wolke, durchsuchte Wolke, Basis, Flugzeug. */
    void sample(Canvas c, int what, float ix, float iy, float r) {
        paint.setStyle(Paint.Style.FILL);
        if (what >= 10) {
            model(c, 1, what - 10, -1, ix, iy + r * 0.2f, r * (what == 11 ? 0.4f : what == 13 ? 0.36f : 0.48f), 0);
        } else if (what < 2) {
            paint.setColor(0xFF5AA9E6);
            c.drawRoundRect(ix - r, iy - r, ix + r, iy + r, r * 0.2f, r * 0.2f, paint);
            puffs(c, ix - r * 0.1f, iy, r * 0.85f, what == 0 ? 0xF0FFFFFF : 0x40FFFFFF);
            if (what == 0) shell(c, ix, iy + r * 0.05f, r * 0.35f, 0xFFE2503F);
        } else {
            Flight.Plane p = new Flight.Plane();
            p.heat = 100;
            plane(c, 1, ix, iy + r * 0.2f, r * 0.48f, p, 0);
        }
    }

    private void tell(String s, int millis) {
        tip = s;
        tipUntil = SystemClock.uptimeMillis() + millis;
    }

    private static String result(Session.View v, Flight f) { return f.winner < 0 || f.planes[f.winner] == null ? "Unentschieden" : f.planes[f.winner].side >= 0 ? f.planes[f.winner].side == (v.slot < 0 ? -1 : f.planes[v.slot].side) ? "Dein Team gewinnt!" : "Team " + TEAM[f.planes[f.winner].side] + " gewinnt!" : f.winner == v.slot ? "Du gewinnst!" : v.name(f.winner) + " gewinnt!"; }

    private void drawMessage(Canvas c, Session.View v, Flight f) {
        String big = null, small = null;
        Flight.Plane p = v.slot < 0 ? null : f.planes[v.slot];
        if (v.absent != null) {
            big = "Pause";
            small = "Warte auf " + v.absent + " …" + (v.canGoOn ? "" : " Beenden über „Menü“.");
        } else if (f.hold > 0) {
            big = String.valueOf((f.hold + Game.RATE - 1) / Game.RATE);
            small = "Alle wieder da, gleich geht es weiter";
        } else if (f.phase == Game.COUNTDOWN) {
            if (f.timer <= 3 * Game.RATE) big = String.valueOf((f.timer + Game.RATE - 1) / Game.RATE);
            small = (big == null && p != null ? p.picked ? "Die anderen wählen noch (" + f.timer / Game.RATE + "). " : "Wähle dein Flugzeug (" + f.timer / Game.RATE + "). " : "") + (p != null && p.side >= 0 ? team(v, f, v.slot) : Picker.heading(f, "Flug")) + (p != null && p.gift + p.gift2 > 0 ? ". Du startest mit: " + Picker.titles(Game.FLIGHT, p) : "");
        } else if (f.phase == Game.END) {
            big = result(v, f);
            small = "Gleich geht es weiter";
        } else if (p == null) small = "Du schaust zu. In der nächsten Runde bist du dabei, wenn ein Platz frei ist.";
        else if (p.left) small = "In der nächsten Runde bist du wieder dabei.";
        else if (p.down > 0) small = "Wähle dein nächstes Flugzeug (" + (p.down + Game.RATE - 1) / Game.RATE + ")";
        else if (SystemClock.uptimeMillis() < tipUntil) small = tip;
        if (small == null) return;
        float mx = getWidth() / 2f, my = big == null ? 90 * dp : getHeight() * (f.phase == Game.COUNTDOWN ? 0.44f : 0.4f), bigSize = 34 * dp;
        text.setTextSize(14 * dp);
        float smallSize = 14 * dp * Math.min(1, (getWidth() - 60 * dp) / text.measureText(small));
        text.setTextSize(smallSize);
        float half = text.measureText(small) / 2;
        if (big != null) {
            text.setTextSize(bigSize);
            bigSize *= Math.min(1, getWidth() * 0.7f / text.measureText(big));
            text.setTextSize(bigSize);
            half = Math.max(half, text.measureText(big) / 2);
        }
        half += 20 * dp;
        paint.setColor(0xD914181C);
        c.drawRoundRect(mx - half, my - (big == null ? 20 : 66) * dp, mx + half, my + 10 * dp, 12 * dp, 12 * dp, paint);
        if (big != null) write(c, big, mx, my - 24 * dp, bigSize, f.phase == Game.END && f.winner >= 0 ? f.planes[f.winner].side >= 0 ? LIGHT[f.planes[f.winner].side] : Figures.COLORS[f.winner] : 0xFFFFFFFF, Paint.Align.CENTER);
        write(c, small, mx, my, smallSize, 0xFFE8EDF1, Paint.Align.CENTER);
    }

    // ---- Klaenge und Beschreibung ----

    private void react(Session.View v, Flight f) {
        Session.View old = before;
        before = v;
        Flight.Plane p = v.slot < 0 ? null : f.planes[v.slot];
        String d = (f.party ? "Party, " : "") + "Flug " + f.round + ", " + (v.absent != null ? "Pause, warte auf " + v.absent + ", " : "") + (f.phase == Game.COUNTDOWN ? "gleich geht es los" + (p == null ? "" : ", " + PLANES[p.type] + (p.picked ? " gewählt" : ", Flugzeug wählen") + (p.side < 0 ? "" : ", " + team(v, f, v.slot)))
                : f.phase == Game.END ? result(v, f) : f.standing() + " Basen stehen") + (p == null ? ", du schaust zu" : p.base == 0 ? ", du spukst" : (p.side < 0 ? ", deine Basis " : ", Team " + TEAM[p.side] + ", eure Basis ") + p.base + ", Bomben " + p.bombs + (p.jam ? ", MG zu heiss" : ""));
        if (!d.equals(described)) setContentDescription(described = d);
        if (old == null || !(old.world instanceof Flight) || old.world.game != f.game || old.world.round != f.round) {
            fresh = true;
            if (f.phase == Game.COUNTDOWN) tell(f.teams() ? "Zerstört gemeinsam die Basis des anderen Teams! Bomben stecken in Wolken" : "Flieg durch Wolken, um Bomben zu finden", 8000);
            return;
        }
        Flight o = (Flight) old.world;
        sounds.hits(o, f, v.slot);
        boolean boom = false;
        for (Flight.Blast b : f.blasts) {
            if (b.age > f.tick - o.tick) continue; // schon gesehen
            boolean small = b.kind == Flight.Blast.SPARK || b.kind == Flight.Blast.HIT;
            boom |= !small && Math.abs(f.delta(camX, b.x)) < 55;
            if (b.kind == Flight.Blast.SPARK) burst(b.x, b.y, 2, 0xFFFFE27A, 7);
            else if (b.kind == Flight.Blast.HIT) burst(b.x, b.y, 2, 0xFF4A4F57, 6);
            else {
                burst(b.x, b.y, b.kind == Flight.Blast.BASE ? 40 : 16, 0xFF5A4636, b.kind == Flight.Blast.BASE ? 20 : 13);
                burst(b.x, b.y, 8, 0xFFFFA23A, 11);
                for (int i = 0; i < 6; i++) puff(f.wrap(b.x + (float) Math.random() * 4 - 2), b.y - (float) Math.random() * 2, 0x90404349, 1.4f);
            }
        }
        if (boom) sounds.play(Sounds.BOOM);
        float loud = 0;
        for (Flight.Bullet b : f.bullets) if (b.age <= 1) loud = Math.max(loud, b.owner == v.slot ? 0.55f : 0.4f * (1 - Math.abs(f.delta(camX, b.x)) / 45));
        if (loud > 0.04f) sounds.gun(loud);
        if (f.phase == Game.COUNTDOWN && f.timer < 3 * Game.RATE && f.timer / Game.RATE != o.timer / Game.RATE) sounds.play(Sounds.BEEP);
        if (f.phase == Game.END && o.phase != Game.END && f.winner >= 0) sounds.play(Sounds.WIN);
        if (f.clock >= Flight.LATE && o.clock < Flight.LATE) tell("Ab jetzt steckt in jeder Wolke eine Bombe!", 3000);
        if (p == null || old.slot != v.slot || o.planes[v.slot] == null) return;
        Flight.Plane q = o.planes[v.slot];
        if (p.hp < q.hp || p.base < q.base) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (p.stall && !q.stall) {
            sounds.play(Sounds.CONFUSED);
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            tell(Math.sin(q.angle) < -0.6 ? "Zu steil! Steig flacher" : "Zu langsam! Zieh den Joystick weiter hinaus", 2200);
        }
        if (p.jam && !q.jam) {
            sounds.play(Sounds.HISS);
            tell("Zu heiss! Das MG muss abkühlen", 1800);
        }
        if (p.rocket > q.rocket + 100) sounds.play(Sounds.BOOST);
        for (Flight.Rocket r : f.rockets) if (r.target == v.slot && f.rockets.size() > o.rockets.size()) tell("Rakete im Anflug! Schiess sie ab", 2500);
        if (p.bombs < q.bombs && p.flying()) sounds.play(p.type == Flight.ACE ? Sounds.BOOST : Sounds.LAY);
        if (p.base == 0 && q.base > 0) tell(p.side >= 0 ? "Eure Basis ist zerstört!" : "Deine Basis ist zerstört! Sammle als Geist 3 Lichter, dann kehrst du zurück.", 5000);
        else if (p.base > 0 && q.base == 0) {
            sounds.play(Sounds.WIN);
            tell("Du bist wieder da! Deine Basis hält noch 2 Bomben aus", 3500 + 4000);
        } else if (p.base == 0) {
            if (p.lights > q.lights) sounds.play(Sounds.PICKUP);
        } else if (p.base < q.base || p.chip && !q.chip) tell(p.side >= 0 ? "Eure Basis wurde getroffen!" : "Deine Basis wurde getroffen!", 1800);
        else if (p.flying() && q.flying()) {
            if (p.downs > q.downs) {
                sounds.play(Sounds.PICKUP);
                tell(p.base > q.base ? p.side >= 0 ? "Abgeschossen! Eure Basis ist um 1 repariert" : "Abgeschossen! Deine Basis ist um 1 repariert" : "Abgeschossen!", 2200);
                return;
            }
            boolean searched = false;
            for (int i = 0; i < f.empty.length; i++) searched |= f.empty[i] > o.empty[i] && f.inCloud(i, p.x, p.y);
            if (p.bombs > q.bombs) {
                sounds.play(Sounds.PICKUP);
                tell(p.type == Flight.ACE ? "Raketen gefunden!" : searched ? "Bombe gefunden! Wirf sie auf eine fremde Basis" : "Bombe aufgefischt!", 2200);
            } else if (p.extraTime > q.extraTime) {
                sounds.play(Sounds.PICKUP);
                tell(Picker.title(Game.FLIGHT, p.extra) + " für 12 Sekunden!", 2200);
            } else if (p.hp > q.hp) {
                sounds.play(Sounds.PICKUP);
                tell(searched ? "Werkzeug! Dein Flugzeug ist wieder heil" : "Dein Flugzeug ist wieder heil", 2000);
            } else if (searched) tell("Nichts drin", 900);
        }
    }
}
