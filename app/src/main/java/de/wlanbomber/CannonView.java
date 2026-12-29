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

/** Das Kanonen-Spiel von der Seite, immer die ganze Landschaft im Bild. Ziehen, egal wo, verschiebt die Spitze des Zielpfeils. */
@SuppressLint("ViewConstructor")
final class CannonView extends View {
    /** Himmel oben und unten, Berge fern und nah, Gras, Erde, tiefe Erde, Wolken. */
    private static final int[][] THEMES = {
            {0xFF3E93DB, 0xFFD5EEFA, 0xFFA7CADF, 0xFF86B79A, 0xFF69AE48, 0xFF8A6242, 0xFF5C4030, 0xFFFFFF},
            {0xFF6A4596, 0xFFFFB57C, 0xFFB87389, 0xFF8D5A80, 0xFF8AA544, 0xFF7C5443, 0xFF523832, 0xFFE3D2},
            {0xFF5FA8D8, 0xFFEAF5FB, 0xFFC5DAE8, 0xFFA3BFD2, 0xFFF4F9FC, 0xFF77808C, 0xFF4B525D, 0xFFFFFF},
            {0xFF0C1230, 0xFF3C4882, 0xFF323D70, 0xFF252F58, 0xFF4B8867, 0xFF4C3E4E, 0xFF2E2633, 0xB9C4EA}};
    private static final String[] TEAM = {"Blau", "Rot"};
    private static final int[] PAINT = {0xFF4A90E8, 0xFFE8574A}, DARK = {0xFF2F66B0, 0xFFAD3A30}, LIGHT = {0xFFA9D0FF, 0xFFFFB9B0};
    private static final int[] TINTS = {0xFF2B3036, 0xFF8E2F26, 0xFFF2A33A, 0xFF8A97A3, 0xFF58C06A, 0xFF9A6B3F, 0xFFD94FB0, 0xFF4FA8F0, 0xFF7C8A86, 0xFF2FB5A5};
    private static final int BITS = 260;
    /** So lang ist der Zielpfeil bei voller Kraft, in dp. */
    private static final float REACH = 130;

    private final Session session;
    private final Sounds sounds;
    private final Figures figures = new Figures();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;

    private float u, insetLeft, insetRight, fireX, fireY, leftX, rightX, driveY, boxY;
    private final float[] boxX = new float[Cannon.KINDS + 5]; // siehe kind()
    private int drag = -1, drive = -1, driving, keys;
    private float stickX, stickY; // Geist: Auslenkung, y nach oben, 1 ist volles Tempo
    private boolean ghostly;
    private float fingerX, fingerY, aimX, aimY; // aimX, aimY: Spitze des Pfeils ab der Kanone in dp, y nach oben
    private int weapon;
    private float mark = Cannon.W / 2f; // Luftschlag: ausgewaehlte Stelle
    private boolean synced;
    private long keyed;

    private Session.View before;
    private long arrived, lastFrame, tipUntil;
    private float shake, puffs;
    private String described = "", tip = "";
    private final float[] shownX = new float[Game.SLOTS], shownY = new float[Game.SLOTS];
    private short[] land = new short[0];
    private int landNumber = -1;
    // Teilchen: x, y, vx, vy, Restzeit, Groesse, Schwere
    private final float[][] bits = new float[BITS][7];
    private final int[] bitColor = new int[BITS];
    private int nextBit;

    CannonView(Context c, Session session, Sounds sounds) {
        super(c);
        this.session = session;
        this.sounds = sounds;
        dp = getResources().getDisplayMetrics().density;
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(0xFF14181C);
        setKeepScreenOn(true);
    }

    void reset() {
        drag = drive = -1;
        driving = keys = 0;
        synced = false;
        before = null;
        session.hold(0);
    }

    // ---- Steuerung ----

    private static Cannon.Gun mine(Session.View v) { return v == null || v.slot < 0 || !(v.world instanceof Cannon) ? null : ((Cannon) v.world).guns[v.slot]; }

    private int angle() { return Math.max(0, Math.min(Cannon.HALF_TURN - 1, (int) Math.round(Math.atan2(Math.max(0, aimY), aimX) * Cannon.HALF_TURN / Math.PI))); }
    private int power() { return Math.max(12, Math.min(Cannon.FULL, Math.round((float) Math.hypot(aimX, aimY) / REACH * Cannon.FULL))); }

    private void take(int angle, int power) {
        double a = angle * Math.PI / Cannon.HALF_TURN;
        float far = power * REACH / Cannon.FULL;
        aimX = (float) Math.cos(a) * far;
        aimY = (float) Math.sin(a) * far;
    }

    private static final float STICK = 48;

    private void send() {
        if (!synced) return;
        Cannon.Gun g = mine(session.view);
        if (g != null && g.spirit()) {
            float x = drag >= 0 ? stickX : (keys >> 3 & 1 | keys & 1) - (keys >> 2 & 1 | keys >> 1 & 1), y = drag >= 0 ? stickY : (keys >> 4 & 1) - (keys >> 5 & 1), far = (float) Math.hypot(x, y);
            session.hold(Cannon.SPIRIT | (int) Math.round(Math.atan2(y, x) * 512 / Math.PI) & 1023 | (far < 0.12f ? 0 : Math.round(Math.min(1, far) * Cannon.FULL)) << Cannon.POWER);
            return;
        }
        int way = driving != 0 ? driving : (keys & 1) != 0 ? 1 : (keys & 2) != 0 ? -1 : 0;
        session.hold(Cannon.AIMED | (weapon == Cannon.STRIKE ? Math.round(mark * 1023 / Cannon.W) : angle()) | power() << Cannon.POWER | Cannon.bits(weapon) | (way > 0 ? Cannon.RIGHT : way < 0 ? Cannon.LEFT : 0));
    }

    private void fire() {
        Session.View v = session.view;
        if (mine(v) == null || !synced) return;
        if (mine(v).spirit()) {
            if (v.world.phase != Game.PLAY || mine(v).gust > 0) return;
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            session.press(Cannon.FIRE);
            return;
        }
        if (!((Cannon) v.world).turn(v.slot)) {
            if (v.world.phase == Game.PLAY && mine(v).alive()) tell(mine(v).fired ? "Du hast schon geschossen" : "Das andere Team ist dran", 1200);
            return;
        }
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        session.press(Cannon.FIRE);
    }

    /** Reihenfolge der Felder: Kugel, Teleporter, Spezialgeschosse, Flattertier, Pfeil. */
    private static int kind(int place) { return place == Cannon.KINDS + 4 ? Cannon.GUNSHIP : place == Cannon.KINDS + 3 ? Cannon.GUARD : place == 0 ? Cannon.SHELL : place == 1 ? Cannon.PORT : place == Cannon.KINDS + 2 ? Cannon.ARROW : place > Cannon.KINDS ? Cannon.BAT : place - 1; }

    private void choose(int kind) {
        Session.View v = session.view; // wechselt auf einem anderen Faden
        Cannon.Gun g = mine(v);
        if (g == null || !g.can(kind)) return;
        if (kind == Cannon.STRIKE && weapon != kind) { // Vorschlag: der naechste Gegner
            Cannon w = (Cannon) v.world;
            mark = Cannon.W / 2f;
            float best = 1e9f;
            for (Cannon.Gun f : w.guns) if (f != null && f.alive() && f.side != g.side && Math.abs(f.x - g.x) < best) best = Math.abs((mark = f.x) - g.x);
        }
        weapon = kind;
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        tell(kind == Cannon.BAT ? "Fledermaus" : kind == Cannon.ARROW ? "Pfeil" : GuideArt.name(Game.CANNON, kind) + (kind == Cannon.STRIKE ? ": Tipp auf das Ziel" : ""), kind == Cannon.STRIKE ? 2500 : 1200);
    }

    private void point(float px) { mark = Math.max(0, Math.min(Cannon.W, px / u)); }

    /** Verschiebt die Spitze des Pfeils; laenger als volle Kraft wird er nicht. */
    private void move(float dx, float dy) {
        aimX += dx;
        aimY = Math.max(0, aimY + dy);
        float far = (float) Math.hypot(aimX, aimY), least = REACH * 0.06f;
        if (far > REACH || far < least) {
            float to = far > REACH ? REACH : least;
            aimX = far < 0.01f ? 0 : aimX / far * to;
            aimY = far < 0.01f ? to : aimY / far * to;
        }
    }

    @SuppressLint("ClickableViewAccessibility") // alles geht auch ueber Tasten
    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex(), id = e.getPointerId(i);
        float px = e.getX(i), py = e.getY(i);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (Math.hypot(px - fireX, py - fireY) < 40 * dp) fire();
                else if (ghostly) {
                    if (drag < 0) {
                        drag = id;
                        fingerX = px;
                        fingerY = py;
                        stickX = stickY = 0;
                    }
                } else if (drive < 0 && Math.abs(py - driveY) < 34 * dp && px < rightX + 32 * dp) {
                    drive = id;
                    driving = px < (leftX + rightX) / 2 ? -1 : 1;
                } else {
                    int box = -1;
                    for (int k = 0; k < boxX.length; k++) if (boxX[k] > 0 && Math.abs(px - boxX[k]) < 21 * dp && Math.abs(py - boxY) < 26 * dp) box = k;
                    if (box >= 0) choose(kind(box));
                    else if (drag < 0) {
                        if (weapon == Cannon.STRIKE) point(px);
                        drag = id;
                        fingerX = px;
                        fingerY = py;
                    }
                }
                break;
            case MotionEvent.ACTION_MOVE:
                int s = e.findPointerIndex(drag);
                if (drag >= 0 && s >= 0 && ghostly) {
                    stickX = (e.getX(s) - fingerX) / STICK / dp;
                    stickY = (fingerY - e.getY(s)) / STICK / dp;
                    float far = (float) Math.hypot(stickX, stickY);
                    if (far > 1) { // der Mittelpunkt kommt mit
                        stickX /= far;
                        stickY /= far;
                        fingerX = e.getX(s) - stickX * STICK * dp;
                        fingerY = e.getY(s) + stickY * STICK * dp;
                    }
                } else if (drag >= 0 && s >= 0 && weapon == Cannon.STRIKE) point(e.getX(s));
                else if (drag >= 0 && s >= 0) {
                    move((e.getX(s) - fingerX) / dp, (fingerY - e.getY(s)) / dp);
                    fingerX = e.getX(s);
                    fingerY = e.getY(s);
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                release(id);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                release(drag);
                release(drive);
                break;
            default:
        }
        send();
        return true;
    }

    private void release(int id) {
        if (id == drag) drag = -1;
        if (id == drive) {
            drive = -1;
            driving = 0;
        }
    }

    private static int key(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_D: return 1;
            case KeyEvent.KEYCODE_A: return 2;
            case KeyEvent.KEYCODE_DPAD_LEFT: return 4;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 8;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_W: return 16;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_S: return 32;
            default: return 0;
        }
    }

    /** Mit Tasten: links und rechts drehen, hoch und runter aendern die Kraft. */
    private void turnByKeys(long now) {
        float t = Math.min(0.05f, (now - keyed) / 1000f);
        keyed = now;
        if ((keys & 60) == 0) return;
        if (weapon == Cannon.STRIKE) {
            mark = Math.max(0, Math.min(Cannon.W, mark + ((keys >> 3 & 1) - (keys >> 2 & 1)) * t * 40));
            send();
            return;
        }
        take(Math.max(0, Math.min(Cannon.HALF_TURN - 1, Math.round(angle() + ((keys >> 2 & 1) - (keys >> 3 & 1)) * Math.max(1, t * 170)))),
                Math.max(12, Math.min(Cannon.FULL, Math.round(power() + ((keys >> 4 & 1) - (keys >> 5 & 1)) * Math.max(1, t * 90)))));
        send();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (key(code) != 0) keys |= key(code);
        else if (code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER) {
            if (e.getRepeatCount() == 0) fire();
        } else if (code == KeyEvent.KEYCODE_E || code == KeyEvent.KEYCODE_BUTTON_B) {
            Cannon.Gun g = mine(session.view);
            int at = 0;
            while (kind(at) != weapon) at++;
            for (int i = 1; g != null && i < boxX.length; i++) {
                int next = kind((at + i) % boxX.length);
                if (!g.can(next)) continue;
                choose(next);
                break;
            }
        } else return super.onKeyDown(code, e);
        send();
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (key(code) == 0) return super.onKeyUp(code, e);
        keys &= ~key(code);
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

    /** Fuer die Erklaerseite: Fahren, Zielen, Geschosse, Feuer, Anzeige, Wind. */
    float[] spots() {
        Cannon.Gun g = mine(session.view);
        return new float[] {(leftX + rightX) / 2, driveY - 26 * dp, sx(g.x) + aimX * dp + 14 * dp, sy(g.y + Cannon.HIGH) - aimY * dp, boxX[0] - 26 * dp, boxY, fireX, fireY - 36 * dp, getWidth() / 2f + 96 * dp, 20 * dp, getWidth() / 2f + 62 * dp, 44 * dp};
    }

    // ---- Bild ----

    private float sx(float x) { return x * u; }
    private float sy(float y) { return getHeight() - y * u; }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        Session.View v = session.view;
        if (v == null || !(v.world instanceof Cannon)) return; // die Uebersicht erscheint gleich
        Cannon w = (Cannon) v.world;
        long now = SystemClock.uptimeMillis();
        float passed = Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        u = getWidth() / (float) Cannon.W;
        if (landNumber != w.number) {
            landNumber = w.number;
            land = Cannon.land(w.number);
        }
        if (v != before) {
            arrived = now;
            react(v, w);
        }
        Cannon.Gun me = mine(v);
        if (me != null && !synced) {
            take(me.angle, me.power);
            weapon = me.weapon;
            synced = true;
            send();
        }
        if (me != null && !me.can(weapon)) {
            weapon = Cannon.SHELL;
            send();
        }
        if (ghostly != (me != null && me.spirit())) { // gerade zum Geist geworden, oder neue Runde
            ghostly = !ghostly;
            drag = drive = -1;
            driving = 0;
            stickX = stickY = 0;
            send();
        }
        if (!ghostly) turnByKeys(now);
        for (int s = 0; s < Game.SLOTS; s++) {
            Cannon.Gun g = w.guns[s];
            if (g == null) continue;
            float gx = g.spirit() ? g.gx : g.x, gy = g.spirit() ? g.gy : g.y; // vom Geist aus gesehen
            boolean jump = Math.abs(gx - shownX[s]) + Math.abs(gy - shownY[s]) > 12;
            float near = 1 - (float) Math.exp(-passed * 22);
            shownX[s] = jump ? gx : shownX[s] + (gx - shownX[s]) * near;
            shownY[s] = jump ? gy : shownY[s] + (gy - shownY[s]) * near;
        }
        int[] theme = THEMES[w.number % THEMES.length];
        shake = Math.max(0, shake - passed * 26);
        c.save();
        c.translate((float) Math.sin(now / 17.0) * shake * dp, (float) Math.cos(now / 13.0) * shake * dp);
        drawSky(c, w, theme);
        for (float[] cloud : w.clouds) drawCloud(c, cloud, theme, now);
        drawGround(c, w, theme);
        for (int s = 0; s < Game.SLOTS; s++) if (w.guns[s] != null && !w.guns[s].left) drawGun(c, v, w, s, now);
        if (me != null && me.alive() && w.phase == Game.PLAY && !me.fired && w.side == me.side && v.absent == null) {
            if (weapon == Cannon.STRIKE) drawTarget(c, w, mark, now);
            else if (weapon == Cannon.GUNSHIP) for (Cannon.Gun f : w.guns) {
                if (f != null && f.alive() && f.side != me.side) cross(c, sx(f.x), sy(f.y + Cannon.HIGH), 2.6f * u);
            }
            else if (weapon == Cannon.GUARD) dome(c, sx(shownX[v.slot]), sy(shownY[v.slot] + Cannon.HIGH), 0xB07CC4F5);
            else drawAim(c, w, me, v.slot);
        }
        float ahead = v.absent == null && w.hold == 0 ? Math.min(3, (now - arrived) * Game.RATE / 1000f) : 0;
        puffs += passed;
        boolean puff = puffs > 0.03f;
        if (puff) puffs = 0;
        for (Cannon.Shell m : w.shells) if (m.kind == Cannon.BAT) drawBat(c, m, ahead, now); else if (m.kind == Cannon.STRIKE) drawJet(c, w, m, ahead, now); else if (m.kind == Cannon.GUNSHIP) drawShip(c, w, m, ahead, now); else drawShell(c, m, ahead, puff);
        for (Cannon.Boom b : w.booms) drawBoom(c, b, (b.age + ahead) / 15f);
        drawBits(c, passed);
        c.restore();
        drawPanel(c, v, w, me, now);
        drawMessage(c, v, w, me);
        postInvalidateOnAnimation();
    }

    private static int mix(int a, int b, float t) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | Math.round((a >> shift & 0xFF) * (1 - t) + (b >> shift & 0xFF) * t);
        return out;
    }

    private void drawSky(Canvas c, Cannon w, int[] theme) {
        int wide = getWidth(), h = getHeight(), bands = 50, kind = w.number % THEMES.length;
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < bands; i++) {
            paint.setColor(mix(theme[0], theme[1], i / (bands - 1f)));
            c.drawRect(-9 * dp, h * i / (float) bands - (i == 0 ? 9 * dp : 0), wide + 9 * dp, h * (i + 1) / (float) bands + 1, paint);
        }
        paint.setColor(kind == 3 ? 0xFFF4F1D8 : kind == 1 ? 0xFFFFE2A0 : 0xFFFFF6C8);
        c.drawCircle(wide * 0.3f, h * 0.27f, h * 0.055f, paint);
        if (kind == 3) for (int i = 0; i < 40; i++) {
            paint.setColor((60 + i * 37 % 120) << 24 | 0xFFFFFF);
            c.drawCircle(wide * (i * 61 % 100) / 100f, h * (i * 37 % 60) / 100f, (0.7f + i % 3 * 0.4f) * dp, paint);
        }
        for (int layer = 0; layer < 2; layer++) {
            paint.setColor(theme[2 + layer]);
            path.rewind();
            path.moveTo(-9 * dp, h);
            for (int i = 0; i <= 80; i++) {
                double x = i / 80.0 * 9 + w.number % 50 + layer * 20;
                float high = (float) (0.5 + 0.25 * Math.sin(x) + 0.16 * Math.sin(x * 2.3 + 1) + 0.07 * Math.sin(x * 5.1 + 2));
                path.lineTo(wide * (i / 80f * 1.04f - 0.02f), sy(13 + high * (layer == 0 ? 17 : 9)));
            }
            path.lineTo(wide + 9 * dp, h);
            path.close();
            c.drawPath(path, paint);
        }
    }

    private void drawCloud(Canvas c, float[] cloud, int[] theme, long now) {
        float x = sx(cloud[0]), y = sy(cloud[1]) + (float) Math.sin(now / 700.0 + cloud[1]) * u * 0.2f;
        boolean full = cloud[3] > 0;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor((full ? 0xF0000000 : 0x60000000) | theme[7]);
        c.drawCircle(x - 2.7f * u, y + 0.4f * u, 1.7f * u, paint);
        c.drawCircle(x - 0.9f * u, y - 0.7f * u, 2.3f * u, paint);
        c.drawCircle(x + 1.6f * u, y - 0.3f * u, 2f * u, paint);
        c.drawCircle(x + 3.3f * u, y + 0.6f * u, 1.4f * u, paint);
        c.drawRoundRect(x - 4.2f * u, y + 0.2f * u, x + 4.5f * u, y + 2.1f * u, u, u, paint);
        if (full) icon(c, (int) cloud[3], x, y + 0.3f * u, Math.max(1.9f * u, 10 * dp));
    }

    /** Boden als eine Flaeche; Gras waechst nur, wo noch nichts weggesprengt wurde, die Raender der Krater sind verbrannt. */
    private void drawGround(Canvas c, Cannon w, int[] theme) {
        float h = getHeight() + 9 * dp;
        boolean wet = w.water() > 0;
        paint.setColor(0xFF3F8FD0); // Grundwasser, offen nur in tiefen Kratern
        paint.setStyle(Paint.Style.FILL);
        if (wet) c.drawRect(-9 * dp, sy(Cannon.WATER), getWidth() + 9 * dp, h, paint);
        paint.setStyle(Paint.Style.FILL);
        for (int layer = 0; layer < 2; layer++) {
            path.rewind();
            path.moveTo(-9 * dp, h);
            path.lineTo(-9 * dp, sy(w.ground[0] / 4f - layer * 4));
            for (int i = 0; i < Cannon.COLS; i++) path.lineTo(sx((float) i / Cannon.FINE), sy(w.ground[i] / 4f - layer * (3.6f + 0.8f * (float) Math.sin(i * 0.21))));
            path.lineTo(getWidth() + 9 * dp, sy(w.ground[Cannon.COLS - 1] / 4f - layer * 4));
            path.lineTo(getWidth() + 9 * dp, h);
            path.close();
            paint.setColor(theme[5 + layer]);
            c.drawPath(path, paint);
        }
        paint.setColor(0x702F86D0); // nasse Erde
        if (wet) c.drawRect(-9 * dp, sy(Cannon.WATER), getWidth() + 9 * dp, h, paint);
        stroke(0x907CC4F5, 1.5f * dp);
        path.rewind();
        for (int i = 0; i <= 60; i++) {
            float x = i * Cannon.W / 60f, y = sy(Cannon.WATER) + (float) Math.sin(i * 1.3 + SystemClock.uptimeMillis() / 500.0) * 0.12f * u;
            if (i == 0) path.moveTo(sx(x), y);
            else path.lineTo(sx(x), y);
        }
        if (wet) c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x26000000);
        for (int i = 0; i < 46; i++) { // Steine in der Erde
            float x = i * 53 % 120 + 0.4f, y = 1 + i * 31 % 90 / 5f;
            if (y < w.height(x) - 1.6f) c.drawOval(sx(x) - 0.7f * u, sy(y) - 0.4f * u, sx(x) + 0.7f * u, sy(y) + 0.4f * u, paint);
        }
        for (int i = 0; i < 9; i++) { // Baeume stehen, bis der Boden unter ihnen weg ist
            float x = 45.5f + i * 3.6f + i * 17 % 5 * 0.3f;
            int at = Math.round(x * Cannon.FINE);
            if (Math.abs(w.ground[at] - land[at]) > 2 || (w.number + i * 7) % 3 == 0) continue;
            float bx = sx(x), by = sy(land[at] / 4f), r = u * (0.9f + i * 13 % 5 / 8f);
            paint.setColor(mix(theme[6], 0xFF000000, 0.15f));
            c.drawRect(bx - 0.2f * u, by - 1.6f * u, bx + 0.2f * u, by + 0.3f * u, paint);
            paint.setColor(mix(theme[4], 0xFF12351F, 0.42f));
            for (int k = 0; k < 3; k++) {
                float low = by - (1 + k * 0.9f) * u, half = r * (1.15f - k * 0.28f);
                path.rewind();
                path.moveTo(bx - half, low);
                path.lineTo(bx + half, low);
                path.lineTo(bx, low - 1.5f * u);
                path.close();
                c.drawPath(path, paint);
            }
        }
        for (int i = 0; i + 1 < Cannon.COLS; i++) {
            boolean fresh = Math.abs(w.ground[i] - land[i]) <= 1 && Math.abs(w.ground[i + 1] - land[i + 1]) <= 1;
            stroke(fresh ? theme[4] : mix(theme[6], 0xFF000000, 0.3f), (fresh ? 0.95f : 0.4f) * u);
            c.drawLine(sx((float) i / Cannon.FINE), sy(w.ground[i] / 4f) + (fresh ? 0.3f : 0.15f) * u, sx((i + 1f) / Cannon.FINE), sy(w.ground[i + 1] / 4f) + (fresh ? 0.3f : 0.15f) * u, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawGun(Canvas c, Session.View v, Cannon w, int s, long now) {
        Cannon.Gun g = w.guns[s];
        float x = sx(shownX[s]), y = sy(shownY[s]), r = Math.max(1.35f * u, 8 * dp);
        boolean own = s == v.slot;
        if (!g.alive()) { // Truemmer
            float wx = sx(g.x), wy = sy(g.y);
            paint.setColor(0xFF3A4048);
            for (int i = 0; i < 4; i++) c.drawRect(wx + (i - 2.2f) * 0.6f * r, wy - (0.25f + i * 7 % 3 * 0.18f) * r, wx + (i - 1.5f) * 0.6f * r, wy + 0.1f * r, paint);
            if (g.blows()) { // Windstoss: Ring und Striche nach aussen
                float t = Math.min(1, (Cannon.CALM - g.gust + 1f) / Cannon.BLOW), out = Cannon.GUST * u;
                stroke(Math.round(230 * (1 - t * 0.7f)) << 24 | 0xFFFFFF, 2.5f * dp);
                c.drawCircle(x, y, out * (0.25f + 0.75f * t), paint);
                for (int i = 0; i < 12; i++) {
                    double a = i * Math.PI / 6 + 0.2;
                    float from = out * (0.15f + 0.6f * t), to = from + out * 0.2f;
                    c.drawLine(x + (float) Math.cos(a) * from, y + (float) Math.sin(a) * from, x + (float) Math.cos(a) * to, y + (float) Math.sin(a) * to, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            } else if (own && g.gust == 0 && w.phase == Game.PLAY) { // so weit reicht er
                stroke(0x38FFFFFF, 1.5f * dp);
                c.drawCircle(x, y, Cannon.GUST * u, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            float bob = y + (float) Math.sin(now / 300.0 + s) * r * 0.2f;
            figures.spirit(c, s, x, bob, r * 0.9f, g.side == 0 ? World.RIGHT : World.LEFT, own ? 230 : 140);
            shadowed(c, own ? "Du" : v.name(s), x, bob - r * 1.4f, 10 * dp, own ? 0xFFFFD45A : LIGHT[g.side], Paint.Align.CENTER);
            return;
        }
        double a = (own && synced ? angle() : g.angle) * Math.PI / Cannon.HALF_TURN;
        if (g.talent == World.PHASER && g.y > w.height(g.x) + 0.3f) { // in der Luft
            y += (float) Math.sin(now / 260.0) * 0.3f * u;
            paint.setColor(0x50FFFFFF);
            for (int i = 0; i < 3; i++) c.drawOval(x - (1.1f - i * 0.3f) * r, y + (0.25f + i * 0.4f) * r, x + (1.1f - i * 0.3f) * r, y + (0.45f + i * 0.4f) * r, paint);
        }
        if (g.open) canopy(c, x + (float) Math.sin(now / 300.0) * r * 0.15f, y - r * 1.2f, r * 2.2f);
        if (g.guard > 0) drawGuard(c, w, s, x, y, r, now);
        gun(c, s, g, x, y, r, a, now);
        // Leben und Name darueber
        float wide = 17 * dp, top = y - r * 3.7f;
        paint.setColor(0xA014181C);
        c.drawRoundRect(x - wide - dp, top - 3.5f * dp, x + wide + dp, top + 3.5f * dp, 3.5f * dp, 3.5f * dp, paint);
        paint.setColor(PAINT[g.side]);
        c.drawRoundRect(x - wide, top - 2.5f * dp, x - wide + Math.max(4 * dp, 2 * wide * g.hp / Cannon.HEALTH), top + 2.5f * dp, 2.5f * dp, 2.5f * dp, paint);
        shadowed(c, own ? "Du" : v.name(s), x, top - 7 * dp, 11 * dp, own ? 0xFFFFD45A : 0xFFFFFFFF, Paint.Align.CENTER);
        if (w.turn(s) && !own) { // zielt noch
            paint.setColor(LIGHT[g.side]);
            for (int i = 0; i < 3; i++) c.drawCircle(x + (i - 1) * 5 * dp, top - 22 * dp - (now / 200 % 3 == i ? 2 * dp : 0), 1.7f * dp, paint);
        }
    }

    /** Kanone mit Tierchen; a ist der Winkel des Rohrs. */
    private void gun(Canvas c, int s, Cannon.Gun g, float x, float y, float r, double a, long now) {
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a), px = x, py = y - r * 0.95f;
        int back = g.side == 0 ? -1 : 1, look = cos >= 0 ? World.RIGHT : World.LEFT;
        float hx = x + back * r * 0.75f, hy = y - r * 1.5f;
        figures.figure(c, s, hx, hy, r * 0.8f, look, 0, g.gloomy());
        if (g.gloomy()) figures.misery(c, hx, hy, r * 0.8f, look, now);
        if (g.talent != 0) figures.outfit(c, g.talent, hx, hy, r * 0.8f, look, now);
        if (g.crown) figures.crown(c, s, hx, hy, r * 0.8f);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * 0.95f);
        paint.setColor(0xFF20252B);
        c.drawLine(px - cos * r * 0.3f, py + sin * r * 0.3f, px + cos * r * 2f, py - sin * r * 2f, paint);
        paint.setStrokeWidth(r * 0.65f);
        paint.setColor(0xFF4A545F);
        c.drawLine(px - cos * r * 0.2f, py + sin * r * 0.2f, px + cos * r * 1.95f, py - sin * r * 1.95f, paint);
        paint.setStrokeWidth(r * 1.1f);
        paint.setColor(0xFF2B323A);
        c.drawLine(px + cos * r * 1.75f, py - sin * r * 1.75f, px + cos * r * 2.1f, py - sin * r * 2.1f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(DARK[g.side]);
        c.drawRoundRect(x - r * 1.2f, y - r * 1.05f, x + r * 1.2f, y - r * 0.3f, r * 0.3f, r * 0.3f, paint);
        paint.setColor(PAINT[g.side]);
        c.drawRoundRect(x - r * 1.2f, y - r * 1.05f, x + r * 1.2f, y - r * 0.55f, r * 0.3f, r * 0.3f, paint);
        for (int e = -1; e <= 1; e += 2) {
            float wx = x + e * r * 0.75f, wy = y - r * 0.42f, turn = x / r * 1.2f;
            paint.setColor(0xFF20252B);
            c.drawCircle(wx, wy, r * 0.52f, paint);
            paint.setColor(0xFFB98A4E);
            c.drawCircle(wx, wy, r * 0.38f, paint);
            stroke(0xFF6E4A26, r * 0.1f);
            for (int i = 0; i < 2; i++) {
                float ox = (float) Math.cos(turn + i * Math.PI / 2) * r * 0.36f, oy = (float) Math.sin(turn + i * Math.PI / 2) * r * 0.36f;
                c.drawLine(wx - ox, wy - oy, wx + ox, wy + oy, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /** Pfeil fuer Winkel und Kraft, dazu der Anfang der Flugbahn. */
    private void drawAim(Canvas c, Cannon w, Cannon.Gun me, int slot) {
        float x = sx(shownX[slot]), y = sy(shownY[slot] + Cannon.HIGH), tx = x + aimX * dp, ty = y - aimY * dp;
        boolean on = w.turn(slot);
        Cannon.Shell m = Cannon.shot(me, angle(), power());
        paint.setColor(on ? 0xE0FFFFFF : 0x70FFFFFF);
        for (int i = 1; i <= 26 * 4; i++) {
            Cannon.fly(m, w.wind);
            if (i % 12 == 0) c.drawCircle(sx(m.x), sy(m.y), (2.6f - i * 0.012f) * dp, paint);
        }
        float far = (float) Math.hypot(aimX, aimY), nx = aimX / far, ny = -aimY / far;
        int color = mix(0xFFFFE08A, 0xFFE2403A, power() / 255f);
        stroke(on ? color : 0x80FFFFFF, 3.5f * dp);
        c.drawLine(x + nx * 20 * dp, y + ny * 20 * dp, tx, ty, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(on ? color : 0x80FFFFFF);
        path.rewind();
        path.moveTo(tx + nx * 9 * dp, ty + ny * 9 * dp);
        path.lineTo(tx - ny * 7 * dp - nx * 3 * dp, ty + nx * 7 * dp - ny * 3 * dp);
        path.lineTo(tx + ny * 7 * dp - nx * 3 * dp, ty - nx * 7 * dp - ny * 3 * dp);
        path.close();
        c.drawPath(path, paint);
    }

    private void drawBat(Canvas c, Cannon.Shell m, float ahead, long now) {
        float x = sx(m.x + m.vx * ahead), y = sy(m.y + m.vy * ahead);
        boolean bites = (m.count >> 3 & 3) == 1;
        bat(c, x + (bites ? (float) Math.sin(now / 35.0) * 0.25f * u : 0), y, Math.max(1.5f * u, 9 * dp), (float) Math.sin(now / (bites ? 40.0 : 65.0)));
    }

    /** Markierter Bereich des Luftschlags. */
    private void drawTarget(Canvas c, Cannon w, float x, long now) {
        paint.setStyle(Paint.Style.FILL);
        for (float at = x - Cannon.SWATH; at < x + Cannon.SWATH; at += 1) {
            paint.setColor(((int) (at - x + 100) & 1) == 0 ? 0xB0E2403A : 0x70FFE08A);
            c.drawRect(sx(at), sy(w.height(at + 0.5f)) - 0.8f * u, sx(at + 1), sy(w.height(at + 0.5f)) + 0.5f * u, paint);
        }
        float px = sx(x), py = sy(w.height(x) + 1.5f), r = (3 + 0.3f * (float) Math.sin(now / 130.0)) * u;
        for (int i = 0; i < 2; i++) {
            stroke(i == 0 ? 0x90000000 : 0xFFFF5A4A, (i == 0 ? 4 : 2) * dp);
            c.drawCircle(px, py, r, paint);
            for (int k = 0; k < 4; k++) {
                float ex = k == 0 ? 1 : k == 1 ? -1 : 0, ey = k == 2 ? 1 : k == 3 ? -1 : 0;
                c.drawLine(px + ex * r * 0.5f, py + ey * r * 0.5f, px + ex * r * 1.45f, py + ey * r * 1.45f, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawJet(Canvas c, Cannon w, Cannon.Shell m, float ahead, long now) {
        if (m.age < Cannon.RUN / Cannon.JET - 5) drawTarget(c, w, Cannon.target(m), now);
        float x = sx(m.x + m.vx * ahead), y = sy(m.y + m.vy * ahead);
        boolean right = m.vx > 0;
        c.save();
        c.rotate((float) Math.toDegrees(Math.atan2(-m.vy, Math.abs(m.vx))) * (right ? 1 : -1), x, y);
        if (!right) c.scale(-1, 1, x, y);
        boolean fires = false;
        for (Cannon.Shell b : w.shells) fires |= b.kind == Cannon.ROUND && b.owner == m.owner && Math.abs(b.x - m.x) < 13 && b.y > m.y - 9;
        jet(c, x, y, Math.max(1.35f * u, 7 * dp), fires && now / 40 % 2 == 0);
        c.restore();
    }

    /** Erdkampfflugzeug von der Seite, nach rechts: gerade Fluegel, zwei dicke Triebwerke hinten oben, doppeltes Leitwerk, Kanone in der Nase. */
    private void jet(Canvas c, float x, float y, float r, boolean flash) {
        paint.setStyle(Paint.Style.FILL);
        if (flash) {
            paint.setColor(0xFFFFC04A);
            c.drawCircle(x + r * 5f, y + r * 0.35f, r * 0.75f, paint);
            paint.setColor(0xFFFFF6D0);
            c.drawCircle(x + r * 4.8f, y + r * 0.35f, r * 0.4f, paint);
        }
        paint.setColor(0xFF39413F);
        c.drawRect(x + r * 3.6f, y + r * 0.25f, x + r * 4.7f, y + r * 0.45f, paint); // Rohr
        paint.setColor(0xFF59645F); // hinteres Leitwerk
        c.drawRect(x - r * 4.2f, y - r * 1.7f, x - r * 3.3f, y + r * 0.1f, paint);
        paint.setColor(0xFF7C8A86);
        path.rewind();
        path.moveTo(x + r * 4.2f, y + r * 0.2f);
        path.cubicTo(x + r * 3.6f, y - r * 0.6f, x + r * 2.2f, y - r * 0.75f, x + r, y - r * 0.7f);
        path.lineTo(x - r * 4.2f, y - r * 0.35f);
        path.lineTo(x - r * 4.2f, y);
        path.lineTo(x - r * 1.5f, y + r * 0.65f);
        path.lineTo(x + r * 3f, y + r * 0.65f);
        path.cubicTo(x + r * 3.8f, y + r * 0.6f, x + r * 4.1f, y + r * 0.5f, x + r * 4.2f, y + r * 0.2f);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(0xFFAFE0F2); // Kanzel
        path.rewind();
        path.moveTo(x + r * 3.1f, y - r * 0.45f);
        path.cubicTo(x + r * 2.8f, y - r * 1.25f, x + r * 1.8f, y - r * 1.25f, x + r * 1.4f, y - r * 0.68f);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(0xFF59645F); // Triebwerk
        c.drawRoundRect(x - r * 2.8f, y - r * 1.5f, x - r * 0.4f, y - r * 0.5f, r * 0.4f, r * 0.4f, paint);
        paint.setColor(0xFF2B3230);
        c.drawOval(x - r * 0.75f, y - r * 1.42f, x - r * 0.3f, y - r * 0.58f, paint);
        paint.setColor(0xFFFFB45A);
        c.drawRect(x - r * 3.05f, y - r * 1.2f, x - r * 2.75f, y - r * 0.8f, paint);
        paint.setColor(0xFF69766F); // Fluegel und vorderes Leitwerk
        c.drawRoundRect(x - r * 0.9f, y + r * 0.15f, x + r * 1.3f, y + r * 0.45f, r * 0.15f, r * 0.15f, paint);
        c.drawRect(x - r * 4.5f, y - r * 1.75f, x - r * 3.7f, y + r * 0.05f, paint);
        paint.setColor(0xFF39413F);
        for (int i = 0; i < 3; i++) c.drawRoundRect(x + (i * 0.75f - 0.8f) * r, y + r * 0.5f, x + (i * 0.75f - 0.25f) * r, y + r * 0.8f, r * 0.12f, r * 0.12f, paint);
    }

    /** Fledermaus; flap von -1 (Fluegel unten) bis 1. */
    private void bat(Canvas c, float x, float y, float r, float flap) {
        for (int layer = 0; layer < 2; layer++) { // heller Rand, damit sie auch nachts zu sehen ist
            int color = layer == 0 ? 0xB0E6DDF5 : 0xFF2A2233;
            for (int e = -1; e <= 1; e += 2) {
                float tip = y - flap * r * 0.9f;
                path.rewind();
                path.moveTo(x, y - r * 0.25f);
                path.cubicTo(x + e * r * 0.5f, y - r * 0.6f, x + e * r * 1.2f, tip - r * 0.7f, x + e * r * 2f, tip);
                path.cubicTo(x + e * r * 1.6f, tip, x + e * r * 1.4f, tip + r * 0.2f, x + e * r * 1.3f, (tip + y) / 2 + r * 0.45f);
                path.cubicTo(x + e * r, (tip + y) / 2 + r * 0.1f, x + e * r * 0.7f, y + r * 0.1f, x + e * r * 0.6f, y + r * 0.45f);
                path.lineTo(x, y + r * 0.35f);
                path.close();
                if (layer == 0) stroke(color, r * 0.22f);
                else {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xFF4A3A5C);
                }
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
                path.rewind(); // Ohr
                path.moveTo(x + e * r * 0.08f, y - r * 0.4f);
                path.lineTo(x + e * r * 0.42f, y - r * (layer == 0 ? 1.1f : 0.98f));
                path.lineTo(x + e * r * 0.5f, y - r * 0.2f);
                path.close();
                c.drawPath(path, paint);
            }
            paint.setColor(color);
            c.drawCircle(x, y, r * (layer == 0 ? 0.62f : 0.52f), paint);
        }
        for (int e = -1; e <= 1; e += 2) {
            paint.setColor(0xFFFFD45A);
            c.drawCircle(x + e * r * 0.2f, y - r * 0.12f, r * 0.13f, paint);
            paint.setColor(0xFFFFFFFF);
            path.rewind(); // Zahn
            path.moveTo(x + e * r * 0.24f, y + r * 0.16f);
            path.lineTo(x + e * r * 0.06f, y + r * 0.16f);
            path.lineTo(x + e * r * 0.15f, y + r * 0.42f);
            path.close();
            c.drawPath(path, paint);
        }
    }

    private void drawShell(Canvas c, Cannon.Shell m, float ahead, boolean puff) {
        float x = m.x + (m.under ? 0 : m.vx * ahead), y = m.y + (m.under ? 0 : m.vy * ahead), px = sx(x), py = sy(y), r = Math.max(0.62f * u, 3.4f * dp) * (m.kind == Cannon.BIG ? 1.6f : m.kind == Cannon.GRENADE ? 1.15f : m.kind >= Cannon.BIT ? 0.7f : 1);
        if (m.under) { // darueber broeckelt die Erde
            if (puff) dust(m.x, m.y, 2, 0xFF6E4A33, 3);
            return;
        }
        if (py < -r) { // zu hoch fuers Bild: Pfeil mit Abstand
            paint.setColor(0xFFFFFFFF);
            path.rewind();
            path.moveTo(px, 60 * dp);
            path.lineTo(px - 7 * dp, 71 * dp);
            path.lineTo(px + 7 * dp, 71 * dp);
            path.close();
            c.drawPath(path, paint);
            return;
        }
        if (m.kind == Cannon.PORT) {
            if (puff) particle(x, y, (float) Math.random() * 2 - 1, (float) Math.random() * 2 - 1, 0xC0B77BFF, 0.7f, 0.4f, 0);
            portal(c, px, py, r * 1.2f);
            return;
        }
        if (m.kind == Cannon.ROUND || m.kind == Cannon.BULLET) { // Leuchtspur
            stroke(m.kind == Cannon.BULLET ? 0xFFFF9A6A : 0xFFFFE08A, m.kind == Cannon.BULLET ? Math.max(0.14f * u, 1.2f * dp) : Math.max(0.22f * u, 1.5f * dp));
            c.drawLine(px, py, px - m.vx * 0.9f * u, py + m.vy * 0.9f * u, paint);
            paint.setStyle(Paint.Style.FILL);
            return;
        }
        if (puff) particle(x, y, 0, 0.6f, m.kind == Cannon.SEEK ? 0xFFFFA23A : 0x90D8DEE4, 0.5f, 0.35f, 0);
        double way = m.kind == Cannon.ROLL ? (m.count > 0 ? m.x / 0.7 : m.age * 0.2) : Math.atan2(-m.vy, m.vx);
        c.save();
        c.rotate((float) Math.toDegrees(way), px, py);
        shell(c, m.kind, px, py, r);
        c.restore();
    }

    private void portal(Canvas c, float x, float y, float r) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF3B2163);
        c.drawCircle(x, y, r, paint);
        float turn = SystemClock.uptimeMillis() % 100000 / 3f;
        for (int i = 0; i < 3; i++) {
            stroke(i == 1 ? 0xFFE9D4FF : 0xFFB77BFF, r * 0.2f);
            float in = r * (0.9f - i * 0.27f);
            c.drawArc(x - in, y - in, x + in, y + in, turn + i * 100, 230, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void arrow(Canvas c, float x, float y, float r) {
        stroke(0xFF14181C, r * 0.5f);
        c.drawLine(x - r * 1.6f, y, x + r * 1.5f, y, paint);
        stroke(0xFFB98A4E, r * 0.24f);
        c.drawLine(x - r * 1.6f, y, x + r * 1.5f, y, paint);
        for (int e = -1; e <= 1; e += 2) { // Federn
            stroke(0xFF3FA35B, r * 0.24f);
            for (int i = 0; i < 2; i++) c.drawLine(x - r * (1.05f + i * 0.4f), y, x - r * (1.45f + i * 0.4f), y + e * r * 0.5f, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFE2403A); // Leuchtspitze
        path.rewind();
        path.moveTo(x + r * 2.1f, y);
        path.lineTo(x + r * 1.1f, y - r * 0.55f);
        path.lineTo(x + r * 1.1f, y + r * 0.55f);
        path.close();
        c.drawPath(path, paint);
    }

    /** Geschoss, das nach rechts fliegt. */
    private void shell(Canvas c, int kind, float x, float y, float r) {
        paint.setStyle(Paint.Style.FILL);
        int tint = TINTS[kind < Cannon.KINDS ? kind : kind == Cannon.BIT ? Cannon.CLUSTER : kind == Cannon.GRENADE ? Cannon.STRIKE : Cannon.HAIL];
        if (kind == Cannon.ARROW) {
            arrow(c, x, y, r * 1.3f);
            return;
        }
        paint.setColor(0xFF14181C);
        if (kind == Cannon.DRILL) {
            c.drawRect(x - r * 1.3f, y - r * 0.85f, x + r * 0.2f, y + r * 0.85f, paint);
            paint.setColor(tint);
            path.rewind();
            path.moveTo(x + r * 1.7f, y);
            path.lineTo(x + r * 0.1f, y - r);
            path.lineTo(x + r * 0.1f, y + r);
            path.close();
            c.drawPath(path, paint);
            stroke(0xFF4C5662, r * 0.2f);
            c.drawLine(x + r * 0.45f, y - r * 0.7f, x + r * 0.7f, y + r * 0.6f, paint);
            c.drawLine(x + r * 0.95f, y - r * 0.4f, x + r * 1.15f, y + r * 0.3f, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (kind == Cannon.SEEK || kind == Cannon.HAIL || kind == Cannon.SKY) {
            c.drawRoundRect(x - r * 1.4f, y - r * 0.7f, x + r * 1.4f, y + r * 0.7f, r * 0.7f, r * 0.7f, paint);
            paint.setColor(tint);
            c.drawRoundRect(x - r * 1.2f, y - r * 0.5f, x + r * 1.2f, y + r * 0.5f, r * 0.5f, r * 0.5f, paint);
            c.drawRect(x - r * 1.6f, y - r, x - r * 0.9f, y + r, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(x + r * 0.6f, y, r * 0.28f, paint);
        } else {
            c.drawCircle(x, y, r * 1.15f, paint);
            paint.setColor(tint);
            c.drawCircle(x, y, r * 0.92f, paint);
            if (kind == Cannon.ROLL) { // Streifen, damit man es rollen sieht
                stroke(0xFFF4F1E6, r * 0.3f);
                c.drawLine(x - r * 0.65f, y, x + r * 0.65f, y, paint);
                c.drawLine(x, y - r * 0.65f, x, y + r * 0.65f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF14181C);
                c.drawCircle(x, y, r * 0.3f, paint);
                return;
            }
            paint.setColor(0x80FFFFFF);
            c.drawCircle(x - r * 0.3f, y - r * 0.35f, r * 0.25f, paint);
        }
    }

    private void cross(Canvas c, float x, float y, float r) {
        stroke(0xFFFF5A4A, 2 * dp);
        c.drawCircle(x, y, r, paint);
        c.drawLine(x - r * 1.4f, y, x - r * 0.6f, y, paint);
        c.drawLine(x + r * 0.6f, y, x + r * 1.4f, y, paint);
        c.drawLine(x, y - r * 1.4f, x, y - r * 0.6f, paint);
        c.drawLine(x, y + r * 0.6f, x, y + r * 1.4f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawShip(Canvas c, Cannon w, Cannon.Shell m, float ahead, long now) {
        float x = sx(m.x + m.vx * ahead), y = sy(m.y) + (float) Math.sin(now / 500.0) * 0.3f * u, r = Math.max(1.5f * u, 8 * dp);
        boolean fires = false;
        for (Cannon.Shell b : w.shells) fires |= b.kind == Cannon.BULLET && b.owner == m.owner;
        c.save();
        if (m.vx < 0) c.scale(-1, 1, x, y);
        ship(c, x, y, r, now, fires && now / 40 % 2 == 0);
        c.restore();
    }

    /** Grosses Propellerflugzeug von der Seite, nach rechts: dicker Rumpf, Fluegel oben, hohes Leitwerk, Geschuetze unten. */
    private void ship(Canvas c, float x, float y, float r, long now, boolean flash) {
        paint.setStyle(Paint.Style.FILL);
        if (flash) {
            paint.setColor(0xFFFFC04A);
            c.drawCircle(x + r * 2f, y + r * 1.45f, r * 0.4f, paint);
        }
        paint.setColor(0xFF23292B); // Rohre
        c.drawRect(x + r * 1.5f, y + r * 0.7f, x + r * 1.65f, y + r * 1.35f, paint);
        c.drawRect(x + r * 1.8f, y + r * 0.7f, x + r * 1.95f, y + r * 1.35f, paint);
        c.drawRect(x - r * 1.5f, y + r * 0.6f, x - r * 1.2f, y + r * 1.35f, paint);
        paint.setColor(0xFF4A5452); // Leitwerk
        path.rewind();
        path.moveTo(x - r * 3.1f, y - r * 0.5f);
        path.lineTo(x - r * 4.5f, y - r * 2.5f);
        path.lineTo(x - r * 5.2f, y - r * 2.5f);
        path.lineTo(x - r * 5f, y - r * 0.5f);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(0xFF5E6A67); // Rumpf
        path.rewind();
        path.moveTo(x + r * 4.4f, y + r * 0.35f);
        path.cubicTo(x + r * 4.2f, y - r * 0.5f, x + r * 3.4f, y - r * 0.9f, x + r * 2.6f, y - r * 0.9f);
        path.lineTo(x - r * 3f, y - r * 0.9f);
        path.lineTo(x - r * 5.2f, y - r * 0.55f);
        path.lineTo(x - r * 5.1f, y - r * 0.25f);
        path.cubicTo(x - r * 3.8f, y + r * 0.1f, x - r * 2.8f, y + r * 0.85f, x - r * 1.8f, y + r * 0.85f);
        path.lineTo(x + r * 3.2f, y + r * 0.85f);
        path.cubicTo(x + r * 3.9f, y + r * 0.85f, x + r * 4.4f, y + r * 0.7f, x + r * 4.4f, y + r * 0.35f);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(0xFFAFE0F2); // Kanzel
        path.rewind();
        path.moveTo(x + r * 2.75f, y - r * 0.68f);
        path.lineTo(x + r * 3.35f, y - r * 0.62f);
        path.lineTo(x + r * 3.95f, y - r * 0.1f);
        path.lineTo(x + r * 3.1f, y - r * 0.15f);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(0xFF75827E); // Fluegel und hinteres Leitwerk
        c.drawRoundRect(x - r * 1.3f, y - r * 1.15f, x + r * 1.4f, y - r * 0.8f, r * 0.15f, r * 0.15f, paint);
        c.drawRoundRect(x - r * 5.5f, y - r * 0.75f, x - r * 4.1f, y - r * 0.55f, r * 0.1f, r * 0.1f, paint);
        for (int i = 0; i < 2; i++) { // Triebwerke mit drehenden Propellern
            float ex = x + r * (1.1f + i * 0.75f), ey = y - r * (0.72f - i * 0.3f), spin = Math.abs((float) Math.sin(now / 27.0 + i)) * r * 0.85f;
            paint.setColor(i == 0 ? 0xFF434D4A : 0xFF39423F);
            c.drawRoundRect(ex - r * 1.5f, ey - r * 0.27f, ex, ey + r * 0.27f, r * 0.2f, r * 0.2f, paint);
            paint.setColor(0x50FFFFFF);
            c.drawOval(ex, ey - r * 0.88f, ex + r * 0.16f, ey + r * 0.88f, paint);
            paint.setColor(0xFF1B2022);
            c.drawRect(ex + r * 0.02f, ey - spin, ex + r * 0.13f, ey + spin, paint);
        }
    }

    private void dome(Canvas c, float x, float y, int color) {
        stroke(color, 1.5f * dp);
        for (int i = 0; i < 12; i++) c.drawArc(x - Cannon.NEAR * u, y - Cannon.NEAR * u, x + Cannon.NEAR * u, y + Cannon.NEAR * u, 180 + i * 15 + 3, 9, false, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Eingeschaltetes Abwehrgeschuetz hinter der Kanone; es feuert auf alles, was herankommt. */
    private void drawGuard(Canvas c, Cannon w, int s, float x, float y, float r, long now) {
        Cannon.Gun g = w.guns[s];
        dome(c, x, y - Cannon.HIGH * u, 0x60FFFFFF & (g.side == 0 ? 0xFF7CC4F5 : 0xFFF59A8C));
        float tx = x + (g.side == 0 ? -2.3f : 2.3f) * r, ty = y - r * 1.15f;
        Cannon.Shell m = w.threat(s);
        double a = m != null ? Math.atan2(sy(m.y) - ty, sx(m.x) - tx) : -Math.PI / 2 + Math.sin(now / 900.0 + s) * 0.7;
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        if (m != null) { // Leuchtspur, sehr schnelle Folge
            float far = (float) Math.hypot(sx(m.x) - tx, sy(m.y) - ty);
            stroke(0xFFFFE08A, Math.max(0.16f * u, 1.3f * dp));
            for (int i = 0; i < 7; i++) {
                float at = (now % 90 / 90f + i) / 7 * far, side = (float) Math.sin(i * 2.4 + now / 90) * 0.35f * u * at / Math.max(1, far), end = Math.min(far, at + far * 0.07f);
                c.drawLine(tx + cos * at - sin * side, ty + sin * at + cos * side, tx + cos * end - sin * side, ty + sin * end + cos * side, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }
        turret(c, tx, ty, r * 0.8f, a, m != null && now / 40 % 2 == 0);
        for (int i = 0; i < Cannon.WATCH; i++) { // so viele Zuege noch
            paint.setColor(i < g.guard ? 0xFF7ED36B : 0x80303840);
            c.drawCircle(tx + (i - 1) * 4.5f * dp, y + 5 * dp, 1.8f * dp, paint);
        }
    }

    /** Abwehrgeschuetz mit drehbaren Laeufen; x und y sind die Drehachse. */
    private void turret(Canvas c, float x, float y, float r, double a, boolean flash) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF39434D);
        path.rewind();
        path.moveTo(x - r * 0.3f, y);
        path.lineTo(x + r * 0.3f, y);
        path.lineTo(x + r * 0.95f, y + r * 1.45f);
        path.lineTo(x - r * 0.95f, y + r * 1.45f);
        path.close();
        c.drawPath(path, paint);
        c.save();
        c.rotate((float) Math.toDegrees(a), x, y);
        if (flash) {
            paint.setColor(0xFFFFC04A);
            c.drawCircle(x + r * 2.1f, y, r * 0.5f, paint);
        }
        paint.setColor(0xFF14181C);
        for (int i = -1; i <= 1; i++) c.drawRect(x, y + (i * 0.26f - 0.09f) * r, x + r * 1.9f, y + (i * 0.26f + 0.09f) * r, paint);
        c.drawRect(x + r * 1.45f, y - r * 0.4f, x + r * 1.65f, y + r * 0.4f, paint);
        c.restore();
        paint.setColor(0xFFE8EDF1); // Radarkuppel
        c.drawCircle(x, y - r * 0.1f, r * 0.62f, paint);
        paint.setColor(0xFF9FB0BE);
        c.drawRect(x - r * 0.62f, y + r * 0.05f, x + r * 0.62f, y + r * 0.35f, paint);
    }

    /** Offener Fallschirm; x und y sind der Punkt, an dem die Leinen zusammenlaufen. */
    private void canopy(Canvas c, float x, float y, float r) {
        stroke(0xFFD8DEE4, r * 0.07f);
        for (int i = -1; i <= 1; i++) c.drawLine(x + i * r * 0.9f, y - r * 1.2f, x, y, paint);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 4; i++) {
            float from = x + (i * 0.5f - 1) * r;
            paint.setColor(i % 2 == 0 ? 0xFFF2F2F2 : 0xFFE5533F);
            path.rewind();
            path.moveTo(from, y - r * 1.15f);
            path.cubicTo(x + (from - x) * 0.95f, y - r * 1.8f, x + (from - x) * 0.5f, y - r * 2.1f, x, y - r * 2.15f);
            path.cubicTo(x + (from + r * 0.5f - x) * 0.5f, y - r * 2.1f, x + (from + r * 0.5f - x) * 0.95f, y - r * 1.8f, from + r * 0.5f, y - r * 1.15f);
            path.close();
            c.drawPath(path, paint);
        }
    }

    /** Zeichen eines Geschosses auf hellem Feld; auch fuer Startitems und Erklaerseite. */
    void icon(Canvas c, int kind, float x, float y, float r) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFF4F1E6);
        c.drawRoundRect(x - r, y - r, x + r, y + r, r * 0.3f, r * 0.3f, paint);
        switch (kind) {
            case Cannon.HEART:
                path.rewind();
                path.moveTo(x, y + r * 0.68f);
                path.cubicTo(x - r * 1.2f, y - r * 0.05f, x - r * 0.55f, y - r * 1.05f, x, y - r * 0.32f);
                path.cubicTo(x + r * 0.55f, y - r * 1.05f, x + r * 1.2f, y - r * 0.05f, x, y + r * 0.68f);
                path.close();
                paint.setColor(0xFFE23B4E);
                c.drawPath(path, paint);
                break;
            case Cannon.GUNSHIP:
                ship(c, x + r * 0.1f, y + r * 0.15f, r * 0.18f, 0, false);
                break;
            case Cannon.GUARD:
                turret(c, x - r * 0.15f, y - r * 0.1f, r * 0.52f, -0.8, false);
                break;
            case Cannon.CHUTE:
                canopy(c, x, y + r * 0.8f, r * 0.75f);
                break;
            case Cannon.ROLL:
                stroke(0xFF7A8691, r * 0.14f);
                c.drawLine(x - r * 0.8f, y - r * 0.05f, x + r * 0.8f, y + r * 0.8f, paint);
                shell(c, kind, x + r * 0.05f, y - r * 0.18f, r * 0.42f);
                break;
            case Cannon.ARROW:
                c.save();
                c.rotate(-35, x, y);
                arrow(c, x, y, r * 0.42f);
                c.restore();
                break;
            case Cannon.STRIKE:
                jet(c, x, y + r * 0.25f, r * 0.2f, false);
                break;
            case Cannon.PORT:
                portal(c, x, y, r * 0.66f);
                break;
            case Cannon.BAT:
                bat(c, x, y + r * 0.1f, r * 0.45f, 0.5f);
                break;
            case Cannon.BIG:
                shell(c, kind, x, y, r * 0.68f);
                break;
            case Cannon.CLUSTER:
                for (int i = 0; i < 3; i++) shell(c, kind, x + (i - 1) * r * 0.55f, y + (i == 1 ? -0.35f : 0.35f) * r, r * 0.32f);
                break;
            case Cannon.BOUNCE:
                stroke(0xFF7A8691, r * 0.12f);
                path.rewind();
                path.moveTo(x - r * 0.85f, y - r * 0.1f);
                path.cubicTo(x - r * 0.7f, y - r * 0.8f, x - r * 0.35f, y - r * 0.6f, x - r * 0.2f, y + r * 0.7f);
                path.cubicTo(x - r * 0.05f, y - r * 0.2f, x + r * 0.2f, y - r * 0.4f, x + r * 0.45f, y);
                c.drawPath(path, paint);
                shell(c, kind, x + r * 0.45f, y + r * 0.05f, r * 0.36f);
                break;
            case Cannon.EARTH:
                paint.setColor(TINTS[kind]);
                path.rewind();
                path.moveTo(x - r * 0.9f, y + r * 0.7f);
                path.cubicTo(x - r * 0.4f, y - r * 1.1f, x + r * 0.4f, y - r * 1.1f, x + r * 0.9f, y + r * 0.7f);
                path.close();
                c.drawPath(path, paint);
                stroke(0xFF69AE48, r * 0.2f);
                c.drawLine(x - r * 0.35f, y - r * 0.4f, x + r * 0.35f, y - r * 0.4f, paint);
                break;
            case Cannon.HAIL:
                c.save();
                c.rotate(90, x, y);
                for (int i = -1; i <= 1; i++) shell(c, kind, x + (i == 0 ? 0.25f : -0.2f) * r, y + i * r * 0.55f, r * 0.34f);
                c.restore();
                break;
            default:
                shell(c, kind, x, y, r * (kind == Cannon.SHELL ? 0.5f : 0.48f));
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawBoom(Canvas c, Cannon.Boom b, float t) {
        if (b.earth || t >= 1) return;
        float x = sx(b.x), y = sy(b.y), r = b.r * u;
        int alpha = Math.round(255 * (1 - t));
        for (int i = 0; i < 3; i++) {
            paint.setColor(alpha << 24 | (i == 0 ? 0xE2503F : i == 1 ? 0xFFA23A : 0xFFF1B0));
            c.drawCircle(x, y, r * (1 - i * 0.28f) * (0.55f + 0.5f * (float) Math.sqrt(t)), paint);
        }
        stroke(alpha / 2 << 24 | 0xFFFFFF, 2 * dp);
        c.drawCircle(x, y, r * (0.6f + t * 0.9f), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void particle(float x, float y, float vx, float vy, int color, float life, float size, float weight) {
        float[] p = bits[nextBit];
        p[0] = x;
        p[1] = y;
        p[2] = vx;
        p[3] = vy;
        p[4] = life;
        p[5] = size;
        p[6] = weight;
        bitColor[nextBit] = color;
        nextBit = (nextBit + 1) % BITS;
    }

    private void dust(float x, float y, int many, int color, float speed) {
        for (int i = 0; i < many; i++) {
            double a = Math.random() * Math.PI;
            float v = speed * (0.4f + 0.8f * (float) Math.random());
            particle(x, y, (float) Math.cos(a) * v, (float) Math.sin(a) * v * 1.4f, color, 0.6f + 0.6f * (float) Math.random(), 0.25f + 0.4f * (float) Math.random(), 26);
        }
    }

    private void drawBits(Canvas c, float passed) {
        for (int i = 0; i < BITS; i++) {
            float[] p = bits[i];
            if (p[4] <= 0) continue;
            p[4] -= passed;
            p[3] -= p[6] * passed;
            p[0] += p[2] * passed;
            p[1] += p[3] * passed;
            int alpha = Math.round((bitColor[i] >>> 24) * Math.max(0, Math.min(1, p[4] * 2.5f)));
            paint.setColor(alpha << 24 | bitColor[i] & 0xFFFFFF);
            c.drawCircle(sx(p[0]), sy(p[1]), p[5] * u, paint);
        }
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    private void write(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
        c.drawText(s, x, y, text);
    }

    private void shadowed(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        write(c, s, x + dp, y + dp, size, 0xB0000000, align);
        write(c, s, x, y, size, color, align);
    }

    private void drawPanel(Canvas c, Session.View v, Cannon w, Cannon.Gun me, long now) {
        int wide = getWidth(), h = getHeight();
        paint.setStyle(Paint.Style.FILL);
        if (w.phase == Game.PLAY) { // wer dran ist, und der Wind
            int left = (w.timer + Game.RATE - 1) / Game.RATE;
            boolean aiming = false;
            for (int s = 0; s < Game.SLOTS; s++) aiming |= w.turn(s);
            String s = "Team " + TEAM[w.side] + (aiming ? " zielt: " + left : " schießt");
            paint.setColor(0xC0000000 | DARK[w.side] & 0xFFFFFF);
            c.drawRoundRect(wide / 2f - 78 * dp, 7 * dp, wide / 2f + 78 * dp, 32 * dp, 12 * dp, 12 * dp, paint);
            write(c, s, wide / 2f, 25 * dp, 15 * dp, aiming && left <= 5 ? 0xFFFFE08A : 0xFFFFFFFF, Paint.Align.CENTER);
            float ax = wide / 2f, ay = 44 * dp, half = Math.abs(w.wind) * 4 * dp;
            shadowed(c, w.wind == 0 ? "Windstill" : "Wind " + Math.abs(w.wind), ax - 6 * dp, ay + 4 * dp, 12 * dp, 0xFFFFFFFF, Paint.Align.RIGHT);
            if (w.wind != 0) {
                float from = ax + 4 * dp + (w.wind < 0 ? half + 8 * dp : 0), to = from + Integer.signum(w.wind) * (half + 8 * dp);
                for (int i = 0; i < 2; i++) {
                    float o = i == 0 ? dp : 0;
                    stroke(i == 0 ? 0xB0000000 : 0xFFFFFFFF, 2.5f * dp);
                    c.drawLine(from + o, ay + o, to + o, ay + o, paint);
                    c.drawLine(to + o, ay + o, to - Integer.signum(w.wind) * 5 * dp + o, ay - 4 * dp + o, paint);
                    c.drawLine(to + o, ay + o, to - Integer.signum(w.wind) * 5 * dp + o, ay + 4 * dp + o, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            }
        }
        int all = 0;
        for (Cannon.Gun g : w.guns) if (g != null) all++;
        float rx = wide - insetRight - 14 * dp, fit = Math.min(1, (rx - wide / 2f - 84 * dp) / Math.max(1, all * 44 * dp)); // auf schmalen Bildschirmen kleiner
        c.save();
        c.scale(fit, fit, rx, 8 * dp);
        for (int i = 2 * Game.SLOTS - 1; i >= 0; i--) { // alle auf einen Blick, Teams beisammen: Farbe, Leben, Siege
            int s = i % Game.SLOTS;
            Cannon.Gun g = w.guns[s];
            if (g == null || g.side != i / Game.SLOTS) continue;
            paint.setColor((g.alive() ? 0xC0000000 : 0x50000000) | DARK[g.side] & 0xFFFFFF);
            c.drawRoundRect(rx - 40 * dp, 8 * dp, rx, 42 * dp, 8 * dp, 8 * dp, paint);
            paint.setColor((g.alive() ? 0xFF000000 : 0x60000000) | Figures.COLORS[s] & 0xFFFFFF);
            c.drawCircle(rx - 30 * dp, 20 * dp, 6 * dp, paint);
            write(c, "★" + g.wins, rx - 21 * dp, 24.5f * dp, 11 * dp, 0xFFFFD24A, Paint.Align.LEFT);
            paint.setColor(0x60000000);
            c.drawRoundRect(rx - 36 * dp, 32 * dp, rx - 4 * dp, 37 * dp, 2.5f * dp, 2.5f * dp, paint);
            paint.setColor(g.hp > 30 ? 0xFF7ED36B : 0xFFFFB02E);
            if (g.alive()) c.drawRoundRect(rx - 36 * dp, 32 * dp, rx - (36 - 32f * g.hp / Cannon.HEALTH) * dp, 37 * dp, 2.5f * dp, 2.5f * dp, paint);
            rx -= 44 * dp;
        }
        c.restore();
        java.util.Arrays.fill(boxX, 0);
        fireX = wide - insetRight - 46 * dp;
        fireY = h - 42 * dp;
        leftX = insetLeft + 38 * dp;
        rightX = leftX + 62 * dp;
        driveY = h - 34 * dp;
        boxY = h - 29 * dp;
        if (me == null || w.phase == Game.END) return;
        if (me.spirit()) {
            float full = 1 - me.gust / (float) Cannon.CALM;
            paint.setColor(full >= 1 ? 0xFF4FA8F0 : 0x902B3640);
            c.drawCircle(fireX, fireY, 36 * dp, paint);
            if (full < 1) {
                stroke(0xFF4FA8F0, 3 * dp);
                c.drawArc(fireX - 34 * dp, fireY - 34 * dp, fireX + 34 * dp, fireY + 34 * dp, -90, 360 * full, false, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            write(c, "Wind", fireX, fireY + 5.5f * dp, 16 * dp, full >= 1 ? 0xFFFFFFFF : 0x90E8EDF1, Paint.Align.CENTER);
            if (drag >= 0) {
                paint.setColor(0x40FFFFFF);
                c.drawCircle(fingerX, fingerY, STICK * dp, paint);
                paint.setColor(0xB0FFFFFF);
                c.drawCircle(fingerX + stickX * STICK * dp, fingerY - stickY * STICK * dp, 18 * dp, paint);
            }
            return;
        }
        float lx = insetLeft + 114 * dp;
        int degrees = Math.round(angle() * 180f / Cannon.HALF_TURN);
        if (weapon == Cannon.GUNSHIP) shadowed(c, "AC-130", lx, 21 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        else if (weapon == Cannon.GUARD) shadowed(c, "Abwehrgeschütz", lx, 21 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        else if (weapon == Cannon.STRIKE) shadowed(c, "Luftschlag", lx, 21 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        else shadowed(c, "Winkel " + (degrees > 90 ? 180 - degrees : degrees) + "°", lx, 21 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        if (weapon == Cannon.GUNSHIP) shadowed(c, "Alle Gegner", lx, 39 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        else if (weapon == Cannon.GUARD) shadowed(c, "statt Schuss", lx, 39 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        else if (weapon == Cannon.STRIKE) shadowed(c, "Tipp aufs Ziel", lx, 39 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        else shadowed(c, "Kraft " + Math.round(power() / 2.55f) + " %", lx, 39 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        if (!me.alive()) return;
        if (me.chutes > 0) {
            canopy(c, lx + 9 * dp, 63 * dp, 8.5f * dp);
            shadowed(c, "× " + me.chutes, lx + 23 * dp, 60 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        }
        boolean on = w.turn(v.slot);
        // Fahren, der Balken zeigt den Rest
        for (int e = -1; e <= 1; e += 2) {
            float bx = e < 0 ? leftX : rightX;
            boolean down = driving == e;
            paint.setColor(on && me.fuel > 0 ? down ? 0xF03F4D5A : 0xD02B3640 : 0x702B3640);
            c.drawCircle(bx, driveY, (down ? 25 : 27) * dp, paint);
            paint.setColor(on && me.fuel > 0 ? 0xFFFFFFFF : 0x60FFFFFF);
            path.rewind();
            path.moveTo(bx + e * 11 * dp, driveY);
            path.lineTo(bx - e * 7 * dp, driveY - 10 * dp);
            path.lineTo(bx - e * 7 * dp, driveY + 10 * dp);
            path.close();
            c.drawPath(path, paint);
        }
        float part = me.fuel / (me.talent == World.RUNNER ? 2 * Cannon.FUEL : Cannon.FUEL), mid = (leftX + rightX) / 2;
        paint.setColor(0x80000000);
        c.drawRoundRect(mid - 24 * dp, h - 7 * dp, mid + 24 * dp, h - 3 * dp, 2 * dp, 2 * dp, paint);
        paint.setColor(0xFFF2A33A);
        if (part > 0.02f) c.drawRoundRect(mid - 24 * dp, h - 7 * dp, mid + (-24 + 48 * part) * dp, h - 3 * dp, 2 * dp, 2 * dp, paint);
        // Geschosse
        int many = 0;
        for (int k = 0; k < boxX.length; k++) if (me.can(kind(k))) many++;
        float gap = Math.min(46 * dp, (fireX - 42 * dp - rightX - 32 * dp) / many), x = (rightX + fireX - 10 * dp) / 2 - (many - 1) / 2f * gap, half = gap / 2 - 2.5f * dp;
        for (int i = 0; i < boxX.length; i++) {
            int k = kind(i);
            if (!me.can(k)) continue;
            boxX[i] = x;
            paint.setColor(k == weapon ? 0xFFF2A33A : 0xD02B3640);
            c.drawRoundRect(x - half, boxY - half, x + half, boxY + half, 9 * dp, 9 * dp, paint);
            icon(c, k, x, boxY, half * 0.74f);
            if (k > 0 && k < Cannon.KINDS || me.endless(k)) {
                paint.setColor(0xF014181C);
                c.drawCircle(x + half * 0.72f, boxY - half * 0.72f, 7.5f * dp, paint);
                write(c, me.endless(k) ? "∞" : String.valueOf(me.stock[k]), x + half * 0.72f, boxY - half * 0.72f + 4 * dp, 11 * dp, 0xFFFFFFFF, Paint.Align.CENTER);
            }
            x += gap;
        }
        // Feuer
        float beat = on ? 1.5f * (float) Math.sin(now / 160.0) : 0;
        paint.setColor(on ? 0xFFE2403A : 0x902B3640);
        c.drawCircle(fireX, fireY, (36 + beat) * dp, paint);
        write(c, weapon == Cannon.GUARD ? "An" : "Feuer", fireX, fireY + 5.5f * dp, 16 * dp, on ? 0xFFFFFFFF : 0x90E8EDF1, Paint.Align.CENTER);
    }

    private void tell(String s, int millis) {
        tip = s;
        tipUntil = SystemClock.uptimeMillis() + millis;
    }

    /** Wer im Team dieses Platzes ist, der eigene Name zuerst. */
    private static String team(Session.View v, Cannon w, int slot) {
        StringBuilder names = new StringBuilder("Du");
        for (int s = 0; s < Game.SLOTS; s++) if (w.mates(s, slot)) names.append(", ").append(v.name(s));
        return "Team " + TEAM[w.guns[slot].side] + ": " + names;
    }

    private static String result(Session.View v, Cannon w) {
        if (w.winner < 0 || w.guns[w.winner] == null) return "Unentschieden";
        int side = w.guns[w.winner].side;
        Cannon.Gun me = mine(v);
        int many = 0;
        for (Cannon.Gun g : w.guns) if (g != null && g.side == side) many++;
        return me != null && me.side == side ? many > 1 ? "Dein Team gewinnt!" : "Du gewinnst!" : "Team " + TEAM[side] + " gewinnt!";
    }

    private void drawMessage(Canvas c, Session.View v, Cannon w, Cannon.Gun me) {
        String big = null, small = null;
        if (v.absent != null) {
            big = "Pause";
            small = "Warte auf " + v.absent + " …" + (v.canGoOn ? "" : " Beenden über „Menü“.");
        } else if (w.hold > 0) {
            big = String.valueOf((w.hold + Game.RATE - 1) / Game.RATE);
            small = "Alle wieder da, gleich geht es weiter";
        } else if (w.phase == Game.COUNTDOWN) {
            big = w.timer <= 3 * Game.RATE ? String.valueOf((w.timer + Game.RATE - 1) / Game.RATE) : Picker.heading(w, "Kanonen");
            small = (me != null ? team(v, w, v.slot) + ". " : "") + "Team " + TEAM[w.side] + " fängt an" + (me != null && me.gift + me.gift2 > 0 ? ". Zusätzlich dabei: " + Picker.titles(Game.CANNON, me) : "");
        } else if (w.phase == Game.END) {
            big = result(v, w);
            small = "Gleich geht es weiter";
        } else if (me == null) small = "Du schaust zu. In der nächsten Runde bist du dabei, wenn ein Platz frei ist.";
        else if (me.left) small = "In der nächsten Runde bist du wieder dabei.";
        else if (SystemClock.uptimeMillis() < tipUntil) small = tip;
        if (small == null) return;
        float mx = getWidth() / 2f, my = big == null ? 78 * dp : getHeight() * 0.42f, bigSize = 34 * dp;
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
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xD914181C);
        c.drawRoundRect(mx - half, my - (big == null ? 20 : 66) * dp, mx + half, my + 10 * dp, 12 * dp, 12 * dp, paint);
        if (big != null) write(c, big, mx, my - 24 * dp, bigSize, w.phase == Game.END && w.winner >= 0 ? LIGHT[w.guns[w.winner].side] : 0xFFFFFFFF, Paint.Align.CENTER);
        write(c, small, mx, my, smallSize, 0xFFE8EDF1, Paint.Align.CENTER);
    }

    // ---- Klaenge und Beschreibung ----

    private void react(Session.View v, Cannon w) {
        Session.View old = before;
        before = v;
        Cannon.Gun me = mine(v);
        String d = (w.party ? "Party, " : "") + "Kanonen " + w.round + ", " + (v.absent != null ? "Pause, warte auf " + v.absent + ", " : "")
                + (w.phase == Game.COUNTDOWN ? "gleich geht es los" + (me == null ? "" : ", " + team(v, w, v.slot)) : w.phase == Game.END ? result(v, w) : "Team " + TEAM[w.side] + " ist dran")
                + (me == null ? ", du schaust zu" : !me.alive() ? me.spirit() ? ", du fliegst als Geist" : ", deine Kanone ist zerstört" : ", Leben " + me.hp + (w.turn(v.slot) ? ", du kannst schießen" : ""));
        if (!d.equals(described)) setContentDescription(described = d);
        if (old == null || !(old.world instanceof Cannon) || old.world.game != w.game || old.world.round != w.round) {
            synced = false;
            for (float[] p : bits) p[4] = 0;
            for (int s = 0; s < Game.SLOTS; s++) if (w.guns[s] != null) {
                shownX[s] = w.guns[s].spirit() ? w.guns[s].gx : w.guns[s].x;
                shownY[s] = w.guns[s].spirit() ? w.guns[s].gy : w.guns[s].y;
            }
            return;
        }
        Cannon o = (Cannon) old.world;
        sounds.hits(o, w, v.slot);
        int[] theme = THEMES[w.number % THEMES.length];
        boolean boom = false;
        for (Cannon.Boom b : w.booms) {
            if (b.age > w.tick - o.tick) continue; // schon gesehen
            boom |= !b.earth && b.r > 1.5f;
            shake = Math.max(shake, b.earth ? 2 : Math.min(9, b.r * 1.2f));
            dust(b.x, b.y, Math.round(b.r * 4), theme[5], 5 + b.r * 2.2f);
            for (int i = 0; i < b.r && !b.earth; i++) particle(b.x + ((float) Math.random() - 0.5f) * b.r, b.y + (float) Math.random() * b.r * 0.6f, 0, 2.5f, 0x90404349, 1.3f, 0.9f, 0);
            if (b.earth) sounds.play(Sounds.LAY);
        }
        if (boom) sounds.play(Sounds.BOOM);
        for (Cannon.Shell m : w.shells) {
            if ((m.kind == Cannon.STRIKE || m.kind == Cannon.GUNSHIP) && m.age < 4 && w.tick > o.tick) sounds.play(Sounds.HISS);
            if (m.kind == Cannon.ROUND) sounds.gun(1);
            if (m.kind == Cannon.BULLET) sounds.gun(0.6f);
        }
        for (int s = 0; s < Game.SLOTS; s++) if (w.guns[s] != null && o.guns[s] != null && w.guns[s].blows() && !o.guns[s].blows()) sounds.play(Sounds.HISS);
        for (int s = 0; s < Game.SLOTS; s++) if (w.guns[s] != null && o.guns[s] != null && w.guns[s].shots > o.guns[s].shots) {
            Cannon.Gun g = w.guns[s];
            sounds.play(Sounds.SHOOT);
            double a = g.angle * Math.PI / Cannon.HALF_TURN;
            for (int i = 0; i < 9; i++) particle(g.x + (float) Math.cos(a) * Cannon.LONG, g.y + Cannon.HIGH + (float) Math.sin(a) * Cannon.LONG, (float) (Math.cos(a) * 6 + Math.random() * 4 - 2), (float) (Math.sin(a) * 6 + Math.random() * 4 - 2), i % 2 == 0 ? 0xFFFFC04A : 0xA0D0D4D8, 0.5f, 0.6f, 0);
        }
        for (Cannon.Shell m : w.shells) { // Biss
            int s = m.count & 7;
            if (m.kind == Cannon.BAT && s < Game.SLOTS && w.guns[s] != null && o.guns[s] != null && w.guns[s].hp < o.guns[s].hp && Math.abs(m.x - w.guns[s].x) < 3) dust(m.x, m.y, 7, 0xFFE2403A, 5);
        }
        for (int s = 0; s < Game.SLOTS; s++) {
            Cannon.Gun g = w.guns[s], q = o.guns[s];
            if (g == null || q == null || !q.alive()) continue;
            if (w.phase == Game.PLAY && g.hp > q.hp) { // Herz eingesammelt
                if (s == v.slot) tell("+" + (g.hp - q.hp) + " Leben", 1500);
                sounds.play(Sounds.PICKUP);
                for (int i = 0; i < 14; i++) particle(g.x + (float) Math.random() * 4 - 2, g.y + 1, 0, 3 + (float) Math.random() * 4, i % 2 == 0 ? 0xFF7ED36B : 0xFFE23B4E, 0.8f, 0.4f, 0);
            }
            if (w.threat(s) != null) sounds.gun(1);
            if (w.phase == Game.PLAY && g.guard > q.guard) {
                sounds.play(Sounds.BOOST);
                if (s == v.slot) tell("Abwehrgeschütz an: drei gegnerische Züge lang", 2500);
            }
            if (s == v.slot && g.alive() && w.phase == Game.PLAY && g.guard == 0 && q.guard > 0) tell("Dein Abwehrgeschütz ist jetzt aus", 2000);
            if (g.open && !q.open) {
                sounds.play(Sounds.HISS);
                if (s == v.slot) tell("Fallschirm!", 1500);
            }
            if (g.alive() && Math.abs(g.x - q.x) > 2.5f) { // versetzt
                sounds.play(Sounds.BOOST);
                shownX[s] = g.x;
                shownY[s] = g.y;
                for (int i = 0; i < 24; i++) {
                    Cannon.Gun at = i % 2 == 0 ? g : q;
                    double a = Math.random() * Math.PI * 2;
                    particle(at.x, at.y + Cannon.HIGH, (float) Math.cos(a) * 7, (float) Math.sin(a) * 7, i % 3 == 0 ? 0xFFE9D4FF : 0xFFB77BFF, 0.7f, 0.5f, 0);
                }
            }
            if (!g.alive() && w.drowned(g)) dust(g.x, Cannon.WATER, 22, 0xFF9AD4FA, 9); // platsch
        }
        if (w.phase == Game.COUNTDOWN && w.timer < 3 * Game.RATE && w.timer / Game.RATE != o.timer / Game.RATE) sounds.play(Sounds.BEEP);
        if (w.phase == Game.END && o.phase != Game.END && w.winner >= 0) sounds.play(Sounds.WIN);
        if (me == null || old.slot != v.slot || o.guns[v.slot] == null) return;
        Cannon.Gun q = o.guns[v.slot];
        if ((weapon == Cannon.PORT || weapon == Cannon.STRIKE) && me.shots > q.shots) { // danach wieder die Kugel
            weapon = Cannon.SHELL;
            send();
        }
        if (w.turn(v.slot) && !o.turn(v.slot)) {
            sounds.play(Sounds.PICKUP);
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            tell(w.turn == Cannon.HOT || w.turn == Cannon.HOT + 1 ? "Du bist dran! Ab jetzt doppelter Schaden" : me.shots == 0 ? "Du bist dran! Zieh irgendwo, um zu zielen" : "Du bist dran!", me.shots == 0 ? 4500 : 1600);
        }
        if (w.turn(v.slot) && w.timer < 5 * Game.RATE && w.timer / Game.RATE != o.timer / Game.RATE) sounds.play(Sounds.BEEP);
        for (int k = 1; k < Cannon.KINDS; k++) if (me.stock[k] > q.stock[k]) {
            sounds.play(Sounds.PICKUP);
            tell(GuideArt.name(Game.CANNON, k) + " gefunden!", 2200);
        }
        if (w.phase == Game.PLAY && me.call == 1 && q.call == 0) {
            sounds.play(Sounds.PICKUP);
            tell("Kaum noch Leben: Du hast jetzt einmal eine AC-130!", 3500);
        }
        if (w.phase == Game.PLAY && me.chutes > q.chutes) {
            sounds.play(Sounds.PICKUP);
            tell("Fallschirm gefunden!", 2200);
        }
        if (me.hp < q.hp) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (me.hp == 0 && q.hp > 0) tell((w.drowned(me) ? "Ertrunken! " : "") + "Du bist jetzt ein Geist: Zieh irgendwo, um zu fliegen. „Wind“ bläst Geschosse weg.", 6000);
    }
}
