package de.wlanbomber;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;

import java.util.Random;

/** Das Kart-Rennen aus der Sicht hinter dem eigenen Kart. */
@SuppressLint("ViewConstructor")
final class RaceView extends View {
    private static final float BACK = 50, HEIGHT = 21; // Kamera hinter und ueber dem Kart, in Karteneinheiten
    private static final String[] ITEMS = {"", "Turbo", "Ölfleck: fällt hinter dich", "Suchkugel: jagt den Nächsten vor dir",
            "Schild", "Regenwolke: bremst alle anderen", "Gummiband: zieht dich zum Nächsten vor dir",
            "Zeitblase: darin fahren alle anderen in Zeitlupe", "Verdreher: vertauscht die Lenkung der anderen",
            "Maulwurf: grab dich durch, auch übers Gras", "Platztausch mit dem Nächsten vor dir"};

    /** Geglaettete Lage eines Karts: gleitet in der Zeit eines Schritts von der gezeigten zur neuen. */
    private static final class Pose {
        float x, y, a, h, fromX, fromY, fromA, fromH, toX, toY, toA, toH;
        /** Liefert, ob das Kart versetzt wurde statt gefahren ist. */
        boolean aim(Race.Kart k) {
            boolean jump = Math.abs(k.x - x) + Math.abs(k.y - y) > 60;
            fromX = jump ? k.x : x;
            fromY = jump ? k.y : y;
            fromA = jump ? k.angle : a;
            fromH = jump ? k.z : h;
            toH = k.z;
            toX = k.x;
            toY = k.y;
            toA = k.angle;
            return jump;
        }
        void slide(float t) {
            x = fromX + (toX - fromX) * t;
            y = fromY + (toY - fromY) * t;
            h = Math.max(0, fromH + (toH - fromH) * t);
            a = Race.wrap(fromA + Race.wrap(toA - fromA) * t);
        }
    }

    private final Session session;
    private final Sounds sounds;
    private final Figures figures = new Figures();
    private final Controls controls;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final RectF area = new RectF();
    private final float dp;
    private final Pose[] poses = new Pose[Race.SLOTS];
    private volatile Scenery scenery;
    private volatile int painting = -1;

    private boolean pad = true;
    private float size = 1, strength = 1, padX, padY, useX, useY, driftX, driftY, rocketX, rocketY, insetLeft, insetRight;
    private int stick = -1, driftFinger = -1, level, keySteer;
    private boolean brake, keyBrake, keyDrift;
    private float originX, originY, fingerX, fingerY;
    private long pressed;

    private Session.View before;
    private long arrived, lastFrame;
    private float camera, horizon, focal, high = HEIGHT, camX, camY, cos, sin;
    private boolean fresh = true;
    private String described = "", tip = "";
    private long tipUntil;
    private int jumps;
    private static final String[] FALLS = {"Platsch! Nächstes Mal über die Schanze", "In die Schlucht gestürzt! Nächstes Mal über die Schanze", "Eiskalt erwischt! Nächstes Mal über die Schanze",
            "Heiß! Nächstes Mal über die Schanze", "Von der Wolke gefallen!"};

    // Zeichenliste, von hinten nach vorn sortiert
    private float[] depth = new float[140];
    private int[] what = new int[140];
    private int count;

    RaceView(Context c, Session session, Sounds sounds) {
        super(c);
        this.session = session;
        this.sounds = sounds;
        for (int s = 0; s < poses.length; s++) poses[s] = new Pose();
        dp = getResources().getDisplayMetrics().density;
        controls = new Controls(dp);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(0xFF14181C);
        setKeepScreenOn(true);
    }

    /** steering: Lenkung von 4 (sanft) bis 7 (direkt). */
    void setControls(boolean pad, int percent, int steering) {
        this.pad = pad;
        strength = steering / (float) Race.FULL;
        size = percent / 100f;
    }

    void reset() {
        stick = driftFinger = -1;
        level = keySteer = 0;
        brake = keyBrake = keyDrift = false;
        before = null;
        fresh = true;
        send();
    }

    // ---- Steuerung ----

    private void send() {
        int steer = keySteer != 0 ? keySteer : level;
        session.hold(Race.steering(Math.round(steer * strength)) | (brake || keyBrake ? Race.BRAKE : 0) | (driftFinger >= 0 || keyDrift ? Race.DRIFT : 0));
    }

    private Race.Kart mine() {
        Session.View v = session.view;
        return v == null || v.slot < 0 || !(v.world instanceof Race) ? null : ((Race) v.world).racer(v.slot);
    }

    /** mine darf in einer Pruefung nur einmal gefragt werden: Der Stand wechselt auf einem anderen Faden. */
    private static boolean rockets(Race.Kart k) { return k != null && k.talent == World.SEEKER; }

    private boolean onQueue(float x, float y) {
        Race.Kart k = mine();
        return k != null && k.item2 > 0 && Math.abs(x - useX) < 58 * dp && Math.abs(y - queueY()) < 25 * dp;
    }

    /** Vorrat ueber dem Item-Knopf; Antippen aendert die Reihenfolge. */
    private float queueY() { return useY - 74 * dp; }

    private void press(int bits) {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        session.press(bits);
    }

    private void use() {
        pressed = SystemClock.uptimeMillis();
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        session.press(Race.USE);
    }

    @SuppressLint("ClickableViewAccessibility") // Steuerung ueber Tasten geht ebenfalls, siehe onKeyDown
    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex();
        float x = e.getX(i), y = e.getY(i);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                requestUnbufferedDispatch(e);
                if (onQueue(x, y)) press(Race.NEXT);
                else if (rockets(mine()) && Math.hypot(x - rocketX, y - rocketY) < 36 * dp) press(Race.ROCKETS);
                else if (x >= getWidth() / 2f) {
                    if (Math.hypot(x - driftX, y - driftY) < Math.hypot(x - useX, y - useY)) driftFinger = e.getPointerId(i);
                    else use();
                } else if (stick < 0) {
                    stick = e.getPointerId(i);
                    originX = pad ? padX : x;
                    originY = pad ? padY : y;
                    drag(x, y);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                int s = e.findPointerIndex(stick);
                if (stick >= 0 && s >= 0) drag(e.getX(s), e.getY(s));
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(i) == stick) letGo();
                if (e.getPointerId(i) == driftFinger) driftFinger = -1;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                letGo();
                driftFinger = -1;
                break;
            default:
        }
        send();
        return true;
    }

    private void letGo() {
        stick = -1;
        level = 0;
        brake = false;
    }

    private void drag(float x, float y) {
        fingerX = x;
        fingerY = y;
        float dx = x - originX, dy = y - originY, limit = 34 * dp * size;
        brake = dy > (pad ? 16 : 28) * dp * size && dy > Math.abs(dx);
        if (pad) level = brake || Math.abs(dx) < 8 * dp ? 0 : dx > 0 ? Race.FULL : -Race.FULL;
        else {
            level = Math.max(-Race.FULL, Math.min(Race.FULL, Math.round(dx / limit * Race.FULL)));
            if (Math.abs(dx) > limit) originX = x - Math.signum(dx) * limit; // wandert mit
        }
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_A: keySteer = -Race.FULL; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_D: keySteer = Race.FULL; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_S: keyBrake = true; break;
            case KeyEvent.KEYCODE_E: case KeyEvent.KEYCODE_BUTTON_B: keyDrift = true; break;
            case KeyEvent.KEYCODE_SPACE: case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_DPAD_CENTER:
                if (e.getRepeatCount() == 0) use();
                break;
            case KeyEvent.KEYCODE_Q: case KeyEvent.KEYCODE_BUTTON_X:
                if (e.getRepeatCount() == 0) session.press(Race.NEXT);
                break;
            case KeyEvent.KEYCODE_R: case KeyEvent.KEYCODE_BUTTON_Y:
                if (e.getRepeatCount() == 0) session.press(Race.ROCKETS);
                break;
            default: return super.onKeyDown(code, e);
        }
        send();
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_A: if (keySteer < 0) keySteer = 0; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_D: if (keySteer > 0) keySteer = 0; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_S: keyBrake = false; break;
            case KeyEvent.KEYCODE_E: case KeyEvent.KEYCODE_BUTTON_B: keyDrift = false; break;
            default: return super.onKeyUp(code, e);
        }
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

    // ---- Bild ----

    /** Die Karte malen dauert einen Moment, deshalb nebenher. */
    private Scenery scenery(Track t) {
        Scenery s = scenery;
        if (s != null && s.number == t.number) return s;
        if (painting != t.number) {
            painting = t.number;
            scenery = null;
            new Thread(() -> {
                Scenery made = new Scenery(t);
                if (painting == t.number) scenery = made;
            }, "strecke-malen").start();
        }
        return null;
    }

    /** Fuer die Vorschau ausserhalb eines Geraets. */
    void prepare(Track t) {
        painting = t.number;
        scenery = new Scenery(t);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        Session.View v = session.view;
        if (v == null || !(v.world instanceof Race)) return; // die Uebersicht erscheint gleich
        Race r = (Race) v.world;
        long now = SystemClock.uptimeMillis();
        float passed = Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        int me = v.slot;
        if (me < 0) for (int s = 0; s < Race.SLOTS; s++) if (r.racer(s) != null && r.racer(s).place == 1) me = s; // Zuschauer folgen dem Ersten
        if (me < 0) me = 0;
        if (v != before) {
            for (int s = 0; s < Race.SLOTS; s++) if (r.racer(s) != null && poses[s].aim(r.racer(s)) && s == me) fresh = true;
            arrived = now;
            react(v, r);
        }
        float t = Math.min(1.2f, (now - arrived) / 35f);
        for (Pose p : poses) p.slide(t);
        Race.Kart own = r.racer(me);
        Pose eye = poses[me];
        if (fresh) camera = eye.a;
        fresh = false;
        float aim = r.phase == Game.END ? eye.a + 2.6f : eye.a;
        camera = Race.wrap(camera + Race.wrap(aim - camera) * (1 - (float) Math.exp(-passed * (r.phase == Game.END ? 1.5f : 6.5f))));

        int w = getWidth(), h = getHeight();
        horizon = h * 0.32f;
        focal = h * (own != null && own.boost > 0 ? 1.12f : 1.25f); // bei Schub etwas weiter
        cos = (float) Math.cos(camera);
        sin = (float) Math.sin(camera);
        camX = eye.x - cos * BACK;
        camY = eye.y - sin * BACK;
        high = HEIGHT + eye.h * 0.65f; // beim Sprung geht die Kamera mit hinauf

        Track track = r.track();
        Scenery s = scenery(track);
        if (s != null) {
            drawSky(c, s, w);
            Bitmap floor = s.floor(camX, camY, camera, high, focal, w, Math.round(h - horizon));
            area.set(0, horizon, w, h);
            c.drawBitmap(floor, null, area, smooth);
            drawThings(c, v, r, track, s, me, now);
        }
        drawPanel(c, v, r, s, me, now);
        drawMessage(c, v, r);
        postInvalidateOnAnimation();
    }

    private static int mix(int a, int b, float t) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | Math.round((a >> shift & 0xFF) * (1 - t) + (b >> shift & 0xFF) * t);
        return out;
    }

    private void drawSky(Canvas c, Scenery s, int w) {
        int bands = 18;
        for (int i = 0; i < bands; i++) {
            paint.setColor(mix(s.theme[4], s.theme[5], i / (bands - 1f)));
            c.drawRect(0, horizon * i / bands, w, horizon * (i + 1) / bands + 1, paint);
        }
        if (s.number == 2) { // Sterne
            Random stars = new Random(9);
            for (int i = 0; i < 90; i++) {
                float a = Race.wrap(stars.nextFloat() * 6.283f - camera);
                float x = w / 2f + a * focal, y = stars.nextFloat() * horizon * 0.8f;
                paint.setColor(0x60FFFFFF + (stars.nextInt(0x90) << 24));
                if (x > -5 && x < w + 5) c.drawCircle(x, y, 1 * dp, paint);
            }
        }
        // Huegelkette, die sich mit der Blickrichtung verschiebt
        for (int layer = 0; layer < 2; layer++) {
            paint.setColor(mix(s.theme[6], s.theme[5], layer == 0 ? 0.55f : 0.15f));
            path.rewind();
            path.moveTo(0, horizon + 1);
            for (int i = 0; i <= 40; i++) {
                float x = w * i / 40f, a = camera + (x - w / 2f) / focal;
                double y = Math.sin(a * 3 + layer) * 0.5 + Math.sin(a * 7 + layer * 2) * 0.28 + Math.sin(a * 13) * 0.12;
                path.lineTo(x, horizon - (float) (y + 1.1) * horizon * (layer == 0 ? 0.17f : 0.09f));
            }
            path.lineTo(w, horizon + 1);
            path.close();
            c.drawPath(path, paint);
        }
    }

    // Bildlage des zuletzt berechneten Punkts
    private float sx, sy, scale, z;

    private boolean project(float x, float y) {
        float dx = x - camX, dy = y - camY;
        z = dx * cos + dy * sin;
        if (z < 9) return false;
        scale = focal / z;
        sx = getWidth() / 2f + (-dx * sin + dy * cos) * scale;
        sy = horizon + high * scale;
        return sx > -40 * scale && sx < getWidth() + 40 * scale;
    }

    private void list(int id, float x, float y, float limit) {
        if (!project(x, y) || z > limit) return;
        if (count == depth.length) return;
        int i = count++;
        while (i > 0 && depth[i - 1] < z) { // Einfuegen, die entferntesten zuerst
            depth[i] = depth[i - 1];
            what[i] = what[i - 1];
            i--;
        }
        depth[i] = z;
        what[i] = id;
    }

    private void drawThings(Canvas c, Session.View v, Race r, Track t, Scenery s, int me, long now) {
        count = 0;
        float ahead = Math.min(3, (now - arrived) / 33f) * 6;
        for (int i = 0; i < t.decor.length / 3; i++) list(i, t.decor[3 * i], t.decor[3 * i + 1], 900);
        for (int i = 0; i < r.gone.length; i++) if (r.gone[i] == 0) list(100 + i, t.boxes[2 * i], t.boxes[2 * i + 1], 500);
        for (int i = 0; i < r.oils.size(); i++) list(200 + i, r.oils.get(i)[0], r.oils.get(i)[1], 400);
        for (int i = 0; i < r.balls.size(); i++) {
            Race.Ball b = r.balls.get(i);
            list(300 + i, b.x + (float) Math.cos(b.angle) * ahead, b.y + (float) Math.sin(b.angle) * ahead, 500);
        }
        for (int i = 0; i < Race.SLOTS; i++) if (r.racer(i) != null) list(400 + i, poses[i].x, poses[i].y, 700);
        for (int i = 0; i < t.ramps.length; i += 2) list(500 + i, t.x[t.ramps[i]], t.y[t.ramps[i]], 600);
        for (int i = 0; i < t.movers.length; i++) list(600 + i, roller(t, i, r, true), roller(t, i, r, false), 500);
        for (Race.Bubble b : r.bubbles) bubble(c, b, now);
        for (int n = 0; n < count; n++) {
            int id = what[n], i = id % 100;
            if (id < 100) {
                project(t.decor[3 * i], t.decor[3 * i + 1]);
                plant(c, s, sx, sy, scale * t.decor[3 * i + 2], Math.max(0, Math.min(0.8f, (z - 260) / 700)));
            } else if (id < 200) {
                project(t.boxes[2 * i], t.boxes[2 * i + 1]);
                drawBox(c, sx, sy - (6.5f + (float) Math.sin(now / 250.0 + i)) * scale, 4.2f * scale, now + i * 300L);
            } else if (id < 300) {
                project(r.oils.get(i)[0], r.oils.get(i)[1]);
                puddle(c, sx, sy, 6.5f * scale);
            } else if (id < 400) {
                Race.Ball b = r.balls.get(i);
                project(b.x + (float) Math.cos(b.angle) * ahead, b.y + (float) Math.sin(b.angle) * ahead);
                if (b.small) rocket(c, sx, sy - 4.5f * scale, scale, b.angle, now);
                else ball(c, sx, sy - 3.5f * scale, 3.6f * scale, now);
            } else if (id >= 600) {
                project(roller(t, i, r, true), roller(t, i, r, false));
                boulder(c, s.number, sx, sy, 8 * scale, Math.cos(r.clock * 0.045 + i * 2.1) > 0 ? now : -now);
            } else if (id >= 500) ramp(c, t, t.ramps[i], t.ramps[i + 1]);
            else {
                project(poses[i].x, poses[i].y);
                if (z > 24) drawKart(c, v, r, i, me, now);
            }
        }
        for (int i = 0; i < Race.SLOTS; i++) {
            Race.Kart k = r.racer(i);
            if (k == null || k.band == 0 || r.racer(k.bandTo) == null) continue;
            project(poses[i].x, poses[i].y);
            float x = sx, y = sy - 4 * scale, thick = scale;
            if (z < 20) continue;
            project(poses[k.bandTo].x, poses[k.bandTo].y);
            if (z < 20) continue;
            stroke(0xFFFF6FB5, Math.max(2 * dp, (thick + scale) * 0.45f));
            float sag = (float) Math.sin(now / 60.0) * 3 * dp;
            c.drawLine(x, y, (x + sx) / 2, (y + sy - 4 * scale) / 2 + sag, paint);
            c.drawLine((x + sx) / 2, (y + sy - 4 * scale) / 2 + sag, sx, sy - 4 * scale, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /** Kleine Lenkrakete mit Feuerschweif, je nach Blickrichtung laenger oder kuerzer. */
    private void rocket(Canvas c, float x, float y, float u, float angle, long now) {
        float rel = Race.wrap(angle - camera), along = (float) Math.sin(rel), long2 = Math.max(1.3f, 3.4f * Math.abs(along)) * u, tail = along >= 0 ? -1 : 1;
        for (int i = 4; i > 0; i--) { // Rauch
            paint.setColor((0x70 - i * 0x16) << 24 | 0xE8EDF1);
            c.drawCircle(x + tail * (long2 + i * 1.8f * u * Math.abs(along)), y + i * 0.7f * u * (1 - Math.abs(along)), (0.9f + i * 0.35f) * u, paint);
        }
        paint.setColor(now / 50 % 2 == 0 ? 0xFFFF7A1F : 0xFFFFD45A);
        c.drawCircle(x + tail * long2, y, 1.5f * u, paint);
        paint.setColor(0xFFDCE6EC);
        c.drawRoundRect(x - long2, y - 1.2f * u, x + long2, y + 1.2f * u, 1.2f * u, 1.2f * u, paint);
        paint.setColor(0xFFE2403A);
        c.drawCircle(x - tail * Math.max(0, long2 - 1.2f * u), y, 1.2f * u, paint);
    }

    /** Lage eines rollenden Hindernisses. */
    private static float roller(Track t, int i, Race r, boolean wantX) { return t.beside(t.movers[i], Track.sway(i, r.clock), wantX); }

    /** Strohballen, Steppenlaeufer, Schneekugel, gluehender Brocken oder Wattebausch. */
    void boulder(Canvas c, int number, float x, float y, float r, long now) {
        int[] tones = number == 0 ? new int[] {0xFFE3BC55, 0xFFB98C2E} : number == 1 ? new int[] {0xFFB88A52, 0xFF7E5A30}
                : number == 2 ? new int[] {0xFFF6FBFF, 0xFFAFC9DE} : number == 3 ? new int[] {0xFF3C302F, 0xFFFF7A1F} : new int[] {0xFFFFF3FA, 0xFFFF9CC6};
        paint.setColor(0x50000000);
        c.drawOval(x - r * 1.1f, y - r * 0.25f, x + r * 1.1f, y + r * 0.25f, paint);
        c.save();
        c.rotate(now / 4 % 360, x, y - r);
        paint.setColor(tones[0]);
        c.drawCircle(x, y - r, r, paint);
        stroke(tones[1], r * 0.14f);
        for (int i = 0; i < 3; i++) {
            area.set(x - r * (0.8f - i * 0.25f), y - r - r * (0.8f - i * 0.25f), x + r * (0.8f - i * 0.25f), y - r + r * (0.8f - i * 0.25f));
            c.drawArc(area, i * 130, 230, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        c.restore();
    }

    private final float[] cx = new float[4], cy = new float[4];

    /** Schanze als schraege Flaeche mit Pfeilen. */
    private void ramp(Canvas c, Track t, int at, int half) {
        for (int n = 0; n < 2; n++) // vorn am Boden, hinten oben
            for (int e = 0; e < 2; e++) {
                float side = e == 0 ? -half : half, h = n * 7;
                project((t.beside(at + 2 * n, side, true) + t.beside(Math.max(at < t.count ? 0 : t.count, at + 2 * n - 1), side, true)) / 2,
                        (t.beside(at + 2 * n, side, false) + t.beside(Math.max(at < t.count ? 0 : t.count, at + 2 * n - 1), side, false)) / 2);
                if (z < 9) return;
                cx[2 * n + e] = sx;
                cy[2 * n + e] = sy - h * scale;
            }
        for (int i = 0; i < 6; i++) { // Laengsstreifen
            float a = i / 6f, b = (i + 1) / 6f;
            path.rewind();
            path.moveTo(cx[0] + (cx[1] - cx[0]) * a, cy[0] + (cy[1] - cy[0]) * a);
            path.lineTo(cx[2] + (cx[3] - cx[2]) * a, cy[2] + (cy[3] - cy[2]) * a);
            path.lineTo(cx[2] + (cx[3] - cx[2]) * b, cy[2] + (cy[3] - cy[2]) * b);
            path.lineTo(cx[0] + (cx[1] - cx[0]) * b, cy[0] + (cy[1] - cy[0]) * b);
            path.close();
            paint.setColor(i % 2 == 0 ? 0xFFF2F0E6 : 0xFFE2503F);
            c.drawPath(path, paint);
        }
        stroke(0xFFFFD45A, Math.max(1.5f * dp, scale * 0.8f));
        c.drawLine(cx[2], cy[2], cx[3], cy[3], paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Zeitblase: heller Kreis am Boden, darueber eine durchsichtige Kuppel. */
    private void bubble(Canvas c, Race.Bubble b, long now) {
        if (!project(b.x, b.y) && z < 9) return;
        if (z > 600) return;
        float u = Race.BUBBLE_SIZE * scale, flat = u * Math.min(0.9f, high / z), pulse = 0.96f + 0.04f * (float) Math.sin(now / 400.0);
        int alpha = b.life < 45 && now / 120 % 2 == 0 ? 0x18000000 : 0x38000000;
        paint.setColor(alpha | 0x7FD8FF);
        c.drawOval(sx - u, sy - flat, sx + u, sy + flat, paint);
        area.set(sx - u * pulse, sy - u * 0.75f, sx + u * pulse, sy + u * 0.75f);
        paint.setColor(alpha | 0xB9A2FF);
        c.drawArc(area, 180, 180, true, paint);
        stroke(0x90E6F7FF, Math.max(1, 0.5f * scale));
        c.drawOval(sx - u, sy - flat, sx + u, sy + flat, paint);
        c.drawArc(area, 180, 180, false, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Baum, Kaktus oder Tanne, je nach Strecke; fern verblasst. */
    private void plant(Canvas c, Scenery s, float x, float y, float u, float haze) {
        int sky = s.theme[5];
        paint.setColor(0x30000000);
        c.drawOval(x - 9 * u, y - 1.6f * u, x + 9 * u, y + 1.6f * u, paint);
        if (s.number == 0) {
            paint.setColor(mix(0xFF7A5230, sky, haze));
            c.drawRect(x - 1.6f * u, y - 11 * u, x + 1.6f * u, y, paint);
            paint.setColor(mix(0xFF2F7D3A, sky, haze));
            c.drawCircle(x, y - 19 * u, 9.5f * u, paint);
            c.drawCircle(x - 6 * u, y - 14 * u, 6.5f * u, paint);
            c.drawCircle(x + 6 * u, y - 14 * u, 6.5f * u, paint);
            paint.setColor(mix(0xFF4C9F4B, sky, haze));
            c.drawCircle(x - 2.5f * u, y - 21 * u, 5.5f * u, paint);
        } else if (s.number == 1) {
            stroke(mix(0xFF3E8F5A, sky, haze), 5 * u);
            c.drawLine(x, y - 2 * u, x, y - 23 * u, paint);
            stroke(mix(0xFF3E8F5A, sky, haze), 3.6f * u);
            c.drawLine(x, y - 10 * u, x + 7 * u, y - 11 * u, paint);
            c.drawLine(x + 7 * u, y - 11 * u, x + 7 * u, y - 18 * u, paint);
            c.drawLine(x, y - 13 * u, x - 7 * u, y - 14 * u, paint);
            c.drawLine(x - 7 * u, y - 14 * u, x - 7 * u, y - 20 * u, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (s.number == 3) { // Felsnadel mit gluehendem Riss
            triangle(c, x, y - 26 * u, 9 * u, y, mix(0xFF2B2123, sky, haze));
            triangle(c, x + 5 * u, y - 15 * u, 6 * u, y, mix(0xFF3A2C2D, sky, haze));
            stroke(mix(0xFFFF7A1F, sky, haze), 1.1f * u);
            c.drawLine(x - 1 * u, y - 18 * u, x + 1.5f * u, y - 11 * u, paint);
            c.drawLine(x + 1.5f * u, y - 11 * u, x - 2 * u, y - 4 * u, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (s.number == 4) { // Heissluftballon
            stroke(mix(0xFF8A6A4A, sky, haze), 0.5f * u);
            c.drawLine(x - 2 * u, y - 5 * u, x - 6 * u, y - 16 * u, paint);
            c.drawLine(x + 2 * u, y - 5 * u, x + 6 * u, y - 16 * u, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(mix(0xFFF25C78, sky, haze));
            c.drawOval(x - 10 * u, y - 34 * u, x + 10 * u, y - 12 * u, paint);
            paint.setColor(mix(0xFFFFE08A, sky, haze));
            c.drawOval(x - 4.5f * u, y - 34 * u, x + 4.5f * u, y - 12 * u, paint);
            paint.setColor(mix(0xFF9A6B3C, sky, haze));
            c.drawRect(x - 2.6f * u, y - 5 * u, x + 2.6f * u, y - 1 * u, paint);
        } else {
            paint.setColor(mix(0xFF5C4630, sky, haze));
            c.drawRect(x - 1.4f * u, y - 5 * u, x + 1.4f * u, y, paint);
            for (int i = 0; i < 3; i++) {
                float low = y - (4 + i * 7) * u, wide = (10 - i * 2.4f) * u;
                triangle(c, x, low - 13 * u, wide, low, mix(0xFF24584A, sky, haze));
                triangle(c, x, low - 13 * u, wide * 0.45f, low - 7 * u, mix(0xFFF2F8FC, sky, haze));
            }
        }
    }

    private void triangle(Canvas c, float x, float top, float half, float low, int color) {
        path.rewind();
        path.moveTo(x, top);
        path.lineTo(x + half, low);
        path.lineTo(x - half, low);
        path.close();
        paint.setColor(color);
        c.drawPath(path, paint);
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    private void drawBox(Canvas c, float x, float y, float r, long now) {
        float turn = (float) Math.abs(Math.cos(now / 700.0)) * 0.3f + 0.7f;
        paint.setColor(0xC0F2A33A);
        c.drawRoundRect(x - r * turn, y - r, x + r * turn, y + r, r * 0.25f, r * 0.25f, paint);
        paint.setColor(0xC0FFD98A);
        c.drawRoundRect(x - r * turn * 0.82f, y - r * 0.82f, x + r * turn * 0.82f, y + r * 0.82f, r * 0.2f, r * 0.2f, paint);
        write(c, "?", x, y + r * 0.55f, r * 1.6f, 0xFFB3541E, Paint.Align.CENTER);
    }

    private void puddle(Canvas c, float x, float y, float r) {
        paint.setColor(0xF01B1D26);
        c.drawOval(x - r, y - r * 0.34f, x + r, y + r * 0.34f, paint);
        c.drawOval(x - r * 1.35f, y - r * 0.1f, x - r * 0.6f, y + r * 0.2f, paint);
        paint.setColor(0x80788CC8);
        c.drawOval(x - r * 0.55f, y - r * 0.2f, x + r * 0.1f, y - r * 0.02f, paint);
    }

    private void ball(Canvas c, float x, float y, float r, long now) {
        paint.setColor(0xFF7A1F5C);
        c.drawCircle(x, y, r, paint);
        paint.setColor(0xFFD4479C);
        c.drawCircle(x - r * 0.15f, y - r * 0.15f, r * 0.75f, paint);
        paint.setColor(now / 90 % 2 == 0 ? 0xFFFFF1B0 : 0xFFFF7A5C);
        c.drawCircle(x, y, r * 0.32f, paint);
    }

    /** Ein Kart, das je nach Winkel zur Kamera von hinten, von der Seite oder von vorn zu sehen ist. */
    private void drawKart(Canvas c, Session.View v, Race r, int slot, int me, long now) {
        Race.Kart k = r.racer(slot);
        if (k.mole > 0) {
            mound(c, sx, sy, scale, slot, now);
            return;
        }
        if (k.fall > 0) { // versinkt und wird dabei kleiner
            float left = k.fall / (float) Race.FALL;
            stroke(Math.round(left * 200) << 24 | 0xFFFFFF, Math.max(1, 0.8f * scale));
            float ring = (6 + 16 * (1 - left)) * scale;
            c.drawOval(sx - ring, sy - ring * 0.35f, sx + ring, sy + ring * 0.35f, paint);
            paint.setStyle(Paint.Style.FILL);
            scale *= left;
            if (scale < 0.05f) return;
        }
        float u = scale, x = sx, y = sy, lean = k.turn * 4 + (k.drift != 0 ? Integer.signum(k.drift) * 7 : 0);
        float rel = Race.wrap(poses[slot].a - camera + (k.drift != 0 ? Integer.signum(k.drift) * 0.3f : k.turn * 0.14f) + (k.spin > 0 ? k.spin * 0.42f : 0) + (k.trick == 2 ? (k.vz + 3) * 2.1f : 0));
        float side = (float) Math.sin(rel), back = (float) Math.cos(rel);
        float half = (Math.abs(back) * 5.4f + Math.abs(side) * 7.6f) * u;
        int body = Figures.COLORS[slot], dark = Figures.SHADES[slot];
        paint.setColor(0x50000000);
        c.drawOval(x - half * 1.15f, y - 1.6f * u, x + half * 1.15f, y + 1.5f * u, paint);
        y -= poses[slot].h * u; // im Sprung bleibt nur der Schatten unten
        if (k.spin == 0 && k.speed > 2) y -= Math.abs((float) Math.sin(now / 45.0 + slot)) * 0.18f * u; // Motor vibriert
        c.save();
        c.rotate(-lean * back, x, y);
        // Raeder
        paint.setColor(0xFF16191D);
        float wheel = (Math.abs(back) * 1.5f + Math.abs(side) * 2.1f) * u;
        c.drawRoundRect(x - half - wheel * 0.5f, y - 4.4f * u, x - half + wheel, y, u, u, paint);
        c.drawRoundRect(x + half - wheel, y - 4.4f * u, x + half + wheel * 0.5f, y, u, u, paint);
        paint.setColor(0xFF9AA7B2);
        if (Math.abs(side) > 0.5f) for (int e = -1; e <= 1; e += 2) c.drawCircle(x + e * (half - wheel * 0.25f), y - 2.2f * u, 0.9f * u, paint);
        // Fahrer, danach die Karosserie davor
        int look = back > 0.75f ? World.UP : back < -0.5f ? World.DOWN : side > 0 ? World.RIGHT : World.LEFT;
        float fx = x - side * 1.6f * u, fy = y - 8.6f * u;
        figures.figure(c, slot, fx, fy, 4.3f * u, look, 0, k.gloomy());
        if (k.gloomy()) figures.misery(c, fx, fy, 4.3f * u, look, now);
        if (k.talent != 0) figures.outfit(c, k.talent, fx, fy, 4.3f * u, look, now);
        if (k.crown) figures.crown(c, slot, fx, fy, 4.3f * u);
        paint.setColor(dark);
        c.drawRoundRect(x - half * 0.92f, y - 5.6f * u, x + half * 0.92f, y - 0.9f * u, 1.6f * u, 1.6f * u, paint);
        paint.setColor(body);
        c.drawRoundRect(x - half * 0.92f, y - 5.6f * u, x + half * 0.92f, y - 2.4f * u, 1.6f * u, 1.6f * u, paint);
        if (k.talent == World.SEEKER) // Raketenwerfer links und rechts, rot geladen
            for (int e = -1; e <= 1; e += 2) {
                float px = x + e * half * 0.98f, py = y - 7.2f * u;
                paint.setColor(0xFF4C5C69);
                c.drawRoundRect(px - 1.9f * u, py - 1.5f * u, px + 1.9f * u, py + 1.5f * u, 0.6f * u, 0.6f * u, paint);
                paint.setColor(k.rockets == 0 ? 0xFFFF5A48 : 0xFF14181C);
                for (int i = -1; i <= 1; i += 2) c.drawCircle(px + i * 0.85f * u, py, 0.65f * u, paint);
            }
        if (Math.abs(side) > 0.45f) { // Schnauze in Fahrtrichtung
            float nose = x + Math.signum(side) * half;
            c.drawRoundRect(Math.min(nose, nose + Math.signum(side) * 2.4f * u), y - 3.6f * u, Math.max(nose, nose + Math.signum(side) * 2.4f * u), y - 1.4f * u, u, u, paint);
        }
        if (back > 0.4f) { // Heck: Lichter und Auspuff
            paint.setColor(0xFFFF5A48);
            c.drawRect(x - half * 0.8f, y - 4.6f * u, x - half * 0.52f, y - 3.7f * u, paint);
            c.drawRect(x + half * 0.52f, y - 4.6f * u, x + half * 0.8f, y - 3.7f * u, paint);
            for (int e = -1; e <= 1; e += 2) {
                float ex = x + e * 1.7f * u, ey = y - 2 * u;
                if (k.boost > 0) {
                    float f = (1.7f + 0.8f * (float) Math.random()) * u;
                    paint.setColor(0xFFFF7A1F);
                    c.drawCircle(ex, ey + f * 0.5f, f, paint);
                    paint.setColor(0xFFFFF1B0);
                    c.drawCircle(ex, ey + f * 0.3f, f * 0.5f, paint);
                }
                paint.setColor(0xFF2A3038);
                c.drawCircle(ex, ey, 0.95f * u, paint);
                paint.setColor(0xFF0B0E11);
                c.drawCircle(ex, ey, 0.55f * u, paint);
            }
        } else if (back < -0.4f) {
            paint.setColor(0xFFFFF6C8);
            c.drawCircle(x - half * 0.6f, y - 4 * u, 0.9f * u, paint);
            c.drawCircle(x + half * 0.6f, y - 4 * u, 0.9f * u, paint);
        }
        c.restore();
        int charge = Math.abs(k.drift);
        if (charge > 4) { // Funken verraten, wie viel Schub schon da ist
            paint.setColor(charge >= Race.DRIFT_BIG ? 0xFFFF7A2B : charge >= Race.DRIFT_SMALL ? 0xFF5CC8FF : 0xFFE8EDF1);
            for (int i = 0; i < 6; i++)
                c.drawCircle(x + (i % 2 == 0 ? -1 : 1) * half * (1 + 0.35f * (float) Math.random()), y - 1.6f * u * (float) Math.random(), (0.3f + 0.45f * (float) Math.random()) * u, paint);
        }
        if (k.shield > 0) {
            stroke(k.shield < 45 && now / 120 % 2 == 0 ? 0x4063E6A8 : 0xCC63E6A8, 0.7f * u);
            c.drawCircle(x, y - 6 * u, 9.5f * u, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (k.twist > 0) write(c, "?", x + (float) Math.sin(now / 150.0) * 3 * u, y - 14 * u, 7 * u, 0xFFFFB454, Paint.Align.CENTER);
        if (k.slow > 0) figures.misery(c, x, y - 9 * u, 4.6f * u, World.UP, now);
        if (slot != me && u * 3 > 7 * dp) write(c, v.name(slot), x, y - 16.5f * u, Math.min(14 * dp, 3.4f * u), 0xFFFFFFFF, Paint.Align.CENTER);
    }

    /** Erdhaufen, unter dem gerade jemand graebt; die Ohren schauen heraus. */
    private void mound(Canvas c, float x, float y, float u, int slot, long now) {
        float shake = (float) Math.sin(now / 40.0) * 0.4f * u;
        paint.setColor(Figures.SHADES[slot]);
        for (int e = -1; e <= 1; e += 2) c.drawOval(x + e * 1.8f * u - 0.8f * u, y - 7 * u + shake, x + e * 1.8f * u + 0.8f * u, y - 3 * u + shake, paint);
        area.set(x - 7.5f * u, y - 5 * u + shake * 0.4f, x + 7.5f * u, y + 5 * u);
        paint.setColor(0xFF7A5330);
        c.drawArc(area, 180, 180, true, paint);
        area.set(x - 5.5f * u, y - 4.6f * u + shake * 0.4f, x + 4 * u, y + 3 * u);
        paint.setColor(0xFF966A40);
        c.drawArc(area, 180, 180, true, paint);
        paint.setColor(0xFF5C3D22);
        for (int i = 0; i < 6; i++) {
            float t = (now / 5 + i * 41) % 100 / 100f, a = i * 1.05f;
            c.drawCircle(x + (float) Math.cos(a) * (5 + 5 * t) * u, y - (1 + 9 * t * (1 - t) * 2) * u, 0.7f * u, paint);
        }
    }

    // ---- Anzeigen ----

    private void write(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
        c.drawText(s, x, y, text);
    }

    private void shadowed(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        write(c, s, x + 1.5f * dp, y + 1.5f * dp, size, 0xA0000000, align);
        write(c, s, x, y, size, color, align);
    }

    private static String time(int ticks) {
        int tenths = ticks * 10 / Game.RATE;
        return tenths / 600 + ":" + (tenths / 10 % 60 < 10 ? "0" : "") + tenths / 10 % 60 + "," + tenths % 10;
    }

    /** Symbol eines Items auf hellem Feld. */
    /** Lage der Bedienelemente fuer die Erklaerseite. */
    float[] spots() {
        return new float[] {padX, padY, driftX, driftY - 36 * dp, useX + 34 * dp, useY - 34 * dp, getWidth() - insetRight - 102 * dp, 90 * dp, useX - 70 * dp, queueY() - 12 * dp};
    }

    void drawItem(Canvas c, int kind, float x, float y, float r) {
        paint.setColor(0xFFF3EFE6);
        c.drawRoundRect(x - r, y - r, x + r, y + r, r * 0.4f, r * 0.4f, paint);
        path.rewind();
        if (kind == Race.TURBO) {
            for (int i = 0; i < 2; i++) {
                float low = y + r * (i == 0 ? 0.05f : 0.6f);
                path.moveTo(x - r * 0.5f, low);
                path.lineTo(x, low - r * 0.5f);
                path.lineTo(x + r * 0.5f, low);
            }
            stroke(0xFFE2561F, r * 0.26f);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (kind == Race.OIL) puddle(c, x + r * 0.1f, y + r * 0.1f, r * 0.62f);
        else if (kind == Race.BALL) ball(c, x, y, r * 0.6f, 0);
        else if (kind == Race.SHIELD) {
            path.moveTo(x, y - r * 0.7f);
            path.lineTo(x + r * 0.6f, y - r * 0.45f);
            path.cubicTo(x + r * 0.6f, y + r * 0.3f, x + r * 0.3f, y + r * 0.6f, x, y + r * 0.75f);
            path.cubicTo(x - r * 0.3f, y + r * 0.6f, x - r * 0.6f, y + r * 0.3f, x - r * 0.6f, y - r * 0.45f);
            path.close();
            paint.setColor(0xFF2E9E6B);
            c.drawPath(path, paint);
        } else if (kind == Race.BAND) {
            stroke(0xFFE0559A, r * 0.16f);
            path.moveTo(x - r * 0.5f, y + r * 0.35f);
            path.cubicTo(x - r * 0.1f, y - r * 0.6f, x + r * 0.1f, y + r * 0.6f, x + r * 0.5f, y - r * 0.35f);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(x - r * 0.5f, y + r * 0.38f, r * 0.24f, paint);
            c.drawCircle(x + r * 0.5f, y - r * 0.38f, r * 0.24f, paint);
        } else if (kind == Race.BUBBLE) {
            paint.setColor(0xFFB9A2FF);
            c.drawCircle(x, y, r * 0.68f, paint);
            paint.setColor(0xFFEFF8FF);
            c.drawCircle(x, y, r * 0.52f, paint);
            stroke(0xFF4A3F7A, r * 0.13f);
            c.drawLine(x, y, x, y - r * 0.36f, paint);
            c.drawLine(x, y, x + r * 0.24f, y + r * 0.12f, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (kind == Race.TWIST) write(c, "?", x, y + r * 0.62f, r * 1.7f, 0xFFD9730D, Paint.Align.CENTER);
        else if (kind == Race.MOLE) {
            paint.setColor(0xFF6B5A50);
            c.drawCircle(x, y, r * 0.46f, paint);
            paint.setColor(0xFFF2A0A8);
            c.drawCircle(x, y + r * 0.02f, r * 0.14f, paint);
            paint.setColor(0xFF14181C);
            c.drawCircle(x - r * 0.2f, y - r * 0.16f, r * 0.07f, paint);
            c.drawCircle(x + r * 0.2f, y - r * 0.16f, r * 0.07f, paint);
            area.set(x - r * 0.75f, y + r * 0.1f, x + r * 0.75f, y + r * 1.1f);
            paint.setColor(0xFF966A40);
            c.drawArc(area, 180, 180, true, paint);
        } else if (kind == Race.SWAP) {
            for (int d = -1; d <= 1; d += 2) {
                path.moveTo(x - d * r * 0.55f, y + d * r * 0.28f);
                path.lineTo(x + d * r * 0.55f, y + d * r * 0.28f);
                path.lineTo(x + d * r * 0.25f, y + d * r * 0.28f - r * 0.27f);
                path.moveTo(x + d * r * 0.55f, y + d * r * 0.28f);
                path.lineTo(x + d * r * 0.25f, y + d * r * 0.28f + r * 0.27f);
            }
            stroke(0xFFC2388A, r * 0.17f);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (kind == Race.STORM) {
            paint.setColor(0xFF6FB7E8);
            for (int i = -1; i <= 1; i++) c.drawOval(x + (i * 0.35f - 0.07f) * r, y + r * 0.25f, x + (i * 0.35f + 0.07f) * r, y + r * 0.65f, paint);
            paint.setColor(0xFF6E7C88);
            c.drawCircle(x - r * 0.32f, y - r * 0.05f, r * 0.26f, paint);
            c.drawCircle(x + r * 0.32f, y - r * 0.05f, r * 0.25f, paint);
            c.drawCircle(x, y - r * 0.2f, r * 0.36f, paint);
            c.drawRoundRect(x - r * 0.55f, y - r * 0.08f, x + r * 0.55f, y + r * 0.2f, r * 0.14f, r * 0.14f, paint);
        }
    }

    private void drawPanel(Canvas c, Session.View v, Race r, Scenery s, int me, long now) {
        int w = getWidth(), h = getHeight();
        Race.Kart k = r.racer(me);
        float x = insetLeft + 12 * dp;
        if (k != null && r.phase != Game.END) {
            shadowed(c, k.place + ".", x, 100 * dp, 46 * dp, k.place == 1 ? 0xFFFFD24A : 0xFFFFFFFF, Paint.Align.LEFT);
            shadowed(c, "Runde " + Math.max(1, Math.min(Race.LAPS, k.lap)) + "/" + Race.LAPS, insetLeft + 114 * dp, 34 * dp, 18 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
            shadowed(c, time(k.finish > 0 ? k.time : r.clock), insetLeft + 224 * dp, 34 * dp, 18 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
        }
        if (s != null) { // Streckenkarte
            float side = 92 * dp, left = w - insetRight - side - 10 * dp, top = 8 * dp;
            area.set(left, top, left + side, top + side);
            c.drawBitmap(s.mini, null, area, smooth);
            for (int n = Race.SLOTS; n >= 0; n--) { // das eigene zuletzt, damit es obenauf liegt
                int i = n == Race.SLOTS ? -1 : (me + n) % Race.SLOTS;
                if (i < 0 || r.racer(i) == null) continue;
                float mx = left + poses[i].x / Track.SIZE * side, my = top + poses[i].y / Track.SIZE * side;
                paint.setColor(0xFF14181C);
                c.drawCircle(mx, my, (i == me ? 5.5f : 4) * dp, paint);
                paint.setColor(Figures.COLORS[i]);
                c.drawCircle(mx, my, (i == me ? 4 : 2.8f) * dp, paint);
            }
        }
        if (v.slot < 0) return;
        float radius = Math.min(controls.radius(pad, size), (h - 28 * dp) / 2);
        padX = insetLeft + Math.max(82 * dp, radius + 14 * dp);
        padY = h - Math.max(78 * dp, radius + 14 * dp);
        useX = w - insetRight - 66 * dp;
        useY = h - 70 * dp;
        driftX = useX - 104 * dp;
        driftY = h - 54 * dp;
        boolean held = stick >= 0;
        int steer = keySteer != 0 ? keySteer : level;
        if (pad) controls.drawPad(c, padX, padY, radius, brake || keyBrake ? World.DOWN : steer > 0 ? World.RIGHT : steer < 0 ? World.LEFT : World.NONE, false);
        else controls.drawStick(c, held ? originX : padX, held ? originY : padY, size, held ? fingerX - originX : 0, held ? fingerY - originY : 0);
        boolean down = now - pressed < 130, rolling = k != null && k.roll > 0, full = k != null && (k.item > 0 || rolling);
        int any = 1 + (int) (now / 90 % Race.ITEMS);
        paint.setColor(full ? down ? 0xFFFFC46B : 0xFFF2A33A : 0x55E8EDF1);
        c.drawCircle(useX, useY, (down ? 41 : 45) * dp, paint);
        if (full) drawItem(c, k.item > 0 ? k.item : any, useX, useY, 24 * dp);
        else write(c, "Item", useX, useY + 5 * dp, 14 * dp, 0xCCFFFFFF, Paint.Align.CENTER);
        if (k != null && k.item > 0 && (k.item2 > 0 || rolling)) { // Vorrat
            float qy = queueY();
            paint.setColor(0xD02B3640);
            c.drawRoundRect(useX - 58 * dp, qy - 22 * dp, useX + 58 * dp, qy + 22 * dp, 22 * dp, 22 * dp, paint);
            int second = k.item2 > 0 ? k.item2 : any, third = k.item3 > 0 ? k.item3 : k.item2 > 0 && rolling ? any : 0;
            drawItem(c, second, useX - 36 * dp, qy, 14 * dp);
            if (third > 0) drawItem(c, third, useX - 2 * dp, qy, 14 * dp);
            float ax = useX + 36 * dp; // Pfeile im Kreis: tauschen
            stroke(k.item2 > 0 ? 0xFFF2A33A : 0x60E8EDF1, 3 * dp);
            area.set(ax - 10 * dp, qy - 10 * dp, ax + 10 * dp, qy + 10 * dp);
            for (int e = 0; e < 2; e++) {
                c.drawArc(area, 20 + 180 * e, 130, false, paint);
                float d = e == 0 ? 1 : -1, tx = ax - d * 8.7f * dp, ty = qy + d * 5 * dp;
                c.drawLine(tx, ty, tx - d * 1.5f * dp, ty + d * 6 * dp, paint);
                c.drawLine(tx, ty, tx + d * 6 * dp, ty + d * 0.5f * dp, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }
        rocketX = driftX - 20 * dp;
        rocketY = driftY - 82 * dp;
        if (k != null && k.talent == World.SEEKER) {
            boolean ready = k.rockets == 0;
            paint.setColor(ready ? 0xFFE2403A : 0xB02B3640);
            c.drawCircle(rocketX, rocketY, 31 * dp, paint);
            if (!ready) {
                stroke(0xFFE2403A, 4 * dp);
                area.set(rocketX - 29 * dp, rocketY - 29 * dp, rocketX + 29 * dp, rocketY + 29 * dp);
                c.drawArc(area, -90, 360f * (Race.RELOAD - Math.min(Race.RELOAD, k.rockets)) / Race.RELOAD, false, paint);
                paint.setStyle(Paint.Style.FILL);
                write(c, String.valueOf((k.rockets + Game.RATE - 1) / Game.RATE), rocketX, rocketY + 6 * dp, 17 * dp, 0xFFE8EDF1, Paint.Align.CENTER);
            } else for (int i = -1; i <= 1; i++) { // drei kleine Raketen
                float rx = rocketX + i * 12 * dp, ry = rocketY + Math.abs(i) * 5 * dp;
                paint.setColor(0xFFFFD45A);
                c.drawCircle(rx, ry + 11 * dp, 3.5f * dp, paint);
                paint.setColor(0xFFFFFFFF);
                c.drawRoundRect(rx - 4 * dp, ry - 12 * dp, rx + 4 * dp, ry + 10 * dp, 4 * dp, 4 * dp, paint);
                paint.setColor(0xFF14181C);
                c.drawCircle(rx, ry - 4 * dp, 1.8f * dp, paint);
            }
        }
        boolean drifting = driftFinger >= 0 || keyDrift;
        paint.setColor(drifting ? 0xFF5CC8FF : 0xB02B3640);
        c.drawCircle(driftX, driftY, (drifting ? 33 : 36) * dp, paint);
        write(c, "Drift", driftX, driftY + 5 * dp, 14 * dp, drifting ? 0xFF14181C : 0xFFE8EDF1, Paint.Align.CENTER);
    }

    private void drawMessage(Canvas c, Session.View v, Race r) {
        float x = getWidth() / 2f, y = getHeight() * 0.3f;
        if (v.absent != null) box(c, "Pause", "Warte auf " + v.absent + " …" + (v.canGoOn ? "" : " Beenden über „Menü“."), x, y);
        else if (r.hold > 0) box(c, String.valueOf((r.hold + Game.RATE - 1) / Game.RATE), "Alle wieder da, gleich geht es weiter", x, y);
        else if (r.phase == Game.COUNTDOWN) {
            int n = (r.timer + Game.RATE - 1) / Game.RATE;
            box(c, n > 3 ? r.track().name : String.valueOf(n), Picker.heading(r, "Rennen") + ", " + Race.LAPS + " Runden" + (v.slot >= 0 && r.karts[v.slot].gift + r.karts[v.slot].gift2 > 0 ? ". Du startest mit: " + Picker.titles(Game.RACE, r.karts[v.slot]) : ""), x, y);
        } else if (r.phase == Game.PLAY && r.clock < 30) shadowed(c, "Los!", x, y, 54 * dp, 0xFFFFD24A, Paint.Align.CENTER);
        else if (r.phase == Game.END) results(c, v, r);
        else if (v.slot < 0) box(c, null, "Du schaust zu. Im nächsten Rennen bist du dabei, wenn ein Platz frei ist.", x, 60 * dp);
        else if (r.karts[v.slot].finish > 0) box(c, r.karts[v.slot].finish + ". Platz!", "Die anderen fahren noch zu Ende", x, y);
        else if (wrongWay(r, r.karts[v.slot])) box(c, null, "Falsche Richtung!", x, y);
        else if (SystemClock.uptimeMillis() < tipUntil) box(c, null, tip, x, 76 * dp);
    }

    private static boolean wrongWay(Race r, Race.Kart k) {
        int i = r.track().nearest(k.x, k.y);
        return i >= 0 && k.spin == 0 && k.speed > 1 && Math.abs(Race.wrap(k.course - r.track().dir[i])) > 2;
    }

    private void box(Canvas c, String big, String small, float x, float y) {
        text.setTextSize(14 * dp);
        float half = text.measureText(small) / 2;
        if (big != null) {
            text.setTextSize(34 * dp);
            half = Math.max(half, text.measureText(big) / 2);
        }
        half += 20 * dp;
        paint.setColor(0xD914181C);
        c.drawRoundRect(x - half, y - (big == null ? 20 : 66) * dp, x + half, y + 10 * dp, 12 * dp, 12 * dp, paint);
        if (big != null) write(c, big, x, y - 24 * dp, 34 * dp, 0xFFFFFFFF, Paint.Align.CENTER);
        write(c, small, x, y, 14 * dp, 0xFFE8EDF1, Paint.Align.CENTER);
    }

    private void results(Canvas c, Session.View v, Race r) {
        float x = getWidth() / 2f, half = 170 * dp, tall = (70 + 32 * Race.SLOTS) * dp, free = getHeight() - (Picker.needed(v) ? r.picks(v.slot) > 0 ? Picker.HEIGHT : 48 : 0) * dp, top = (free - tall) / 2;
        float small = Math.min(1, (free - 12 * dp) / tall); // ueber der Auswahl Platz finden
        c.save();
        c.scale(small, small, x, free / 2);
        paint.setColor(0xE014181C);
        c.drawRoundRect(x - half, top, x + half, top + tall, 14 * dp, 14 * dp, paint);
        String title = v.slot >= 0 ? r.karts[v.slot].finish == 1 ? "Du gewinnst!" : v.slot == r.champion() ? "Du gewinnst als " + r.karts[v.slot].finish + ".!" : r.karts[v.slot].finish + ". Platz" : r.track().name;
        write(c, title, x, top + 38 * dp, 26 * dp, 0xFFFFD24A, Paint.Align.CENTER);
        for (int s = 0; s < Race.SLOTS; s++) {
            Race.Kart k = r.racer(s);
            if (k == null) continue;
            float y = top + (38 + 32 * k.finish) * dp;
            if (s == v.slot) {
                paint.setColor(0x30FFFFFF);
                c.drawRoundRect(x - half + 10 * dp, y - 22 * dp, x + half - 10 * dp, y + 9 * dp, 8 * dp, 8 * dp, paint);
            }
            write(c, k.finish + ".", x - half + 22 * dp, y, 17 * dp, 0xFFE8EDF1, Paint.Align.LEFT);
            paint.setColor(Figures.COLORS[s]);
            c.drawCircle(x - half + 56 * dp, y - 6 * dp, 7 * dp, paint);
            boolean human = r.karts[s] != null;
            write(c, (s == v.slot ? "Du" : v.name(s)) + (human && k.wins > 0 ? "  ★" + k.wins : ""), x - half + 72 * dp, y, 17 * dp, 0xFFE8EDF1, Paint.Align.LEFT);
            write(c, k.time > 0 ? time(k.time) : "–", x + half - 20 * dp, y, 17 * dp, 0xFFE8EDF1, Paint.Align.RIGHT);
        }
        if (!r.party) write(c, "Gleich geht es auf die nächste Strecke", x, top + tall - 11 * dp, 13 * dp, 0xFF9AA7B2, Paint.Align.CENTER);
        c.restore();
    }

    // ---- Klaenge und Beschreibung ----

    private void react(Session.View v, Race r) {
        Session.View old = before;
        before = v;
        Race.Kart k = v.slot < 0 ? null : r.karts[v.slot];
        String d = (r.party ? "Party, " : "") + "Rennen " + r.round + ", " + (v.absent != null ? "Pause, warte auf " + v.absent + ", " : "")
                + (r.phase == Game.COUNTDOWN ? "gleich geht es los" : r.phase == Game.END ? "beendet" + (k == null ? "" : ", Platz " + k.finish)
                : k == null ? "du schaust zu" : "Runde " + Math.max(1, k.lap) + ", Platz " + k.place);
        if (!d.equals(described)) setContentDescription(described = d);
        if (old == null || !(old.world instanceof Race) || old.world.game != r.game || old.world.round != r.round) {
            fresh = true;
            return;
        }
        Race o = (Race) old.world;
        if (r.phase == Game.COUNTDOWN && r.timer < 3 * Game.RATE && (r.timer - 1) / Game.RATE != (o.timer - 1) / Game.RATE) sounds.play(Sounds.BEEP);
        sounds.hits(o, r, v.slot);
        if (k == null || old.slot != v.slot || o.karts[v.slot] == null) return;
        Race.Kart q = o.karts[v.slot];
        boolean moved = q.fall == 0 && Math.abs(k.x - q.x) + Math.abs(k.y - q.y) > 60;
        if (k.spin > 0 && q.spin == 0) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        else if (k.finish > 0 && q.finish == 0) sounds.play(k.finish == 1 ? Sounds.WIN : Sounds.PICKUP);
        else if (k.fall > 0 && q.fall == 0) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        else if (k.z > 0 && q.z == 0 || k.boost > q.boost + 10) sounds.play(Sounds.BOOST);
        else if (k.slow > q.slow + 10) sounds.play(Sounds.CONFUSED);
        else if (k.twist > q.twist + 10) sounds.play(Sounds.CONFUSED);
        else if (k.mole > q.mole + 10) sounds.play(Sounds.LAY);
        else if (moved) sounds.play(Sounds.PICKUP);
        else if (k.lap > q.lap && q.lap > 0) sounds.play(Sounds.BEEP);
        else if (k.roll > 0 && q.roll == 0) sounds.play(Sounds.PICKUP);
        int held = (k.item3 > 0 ? 3 : k.item2 > 0 ? 2 : k.item > 0 ? 1 : 0), had = (q.item3 > 0 ? 3 : q.item2 > 0 ? 2 : q.item > 0 ? 1 : 0);
        if (held > had) tell(ITEMS[held == 3 ? k.item3 : held == 2 ? k.item2 : k.item]);
        if (k.rockets > q.rockets + 100) sounds.play(Sounds.SHOOT);
        if (k.slow > 0 && q.slow == 0) tell("Regenwolke! Du bist kurz langsamer");
        if (r.clock / 150 != o.clock / 150) report();
        if (k.twist > 0 && q.twist == 0) tell("Verdreht! Links ist rechts");
        if (moved) tell("Platztausch!");
        if (k.fall > 0 && q.fall == 0) tell(FALLS[r.track().number]);
        if (k.trick == 0 && q.trick == 2) tell("Trick! Schub nach der Landung");
        else if (k.z > 0 && q.z == 0 && ++jumps <= 3) tell("Drück in der Luft „Drift“ für einen Trick");
        for (int s = 0; s < Race.SLOTS; s++)
            if (r.racer(s) != null && o.racer(s) != null && r.racer(s).band > o.racer(s).band && r.racer(s).bandTo == v.slot) tell("Jemand hängt an deinem Gummiband!");
        if (k.lap == Race.LAPS && q.lap == Race.LAPS - 1) tell("Letzte Runde!");
    }

    /** Fuer die Diagnose. */
    private void report() {
        Scenery s = scenery;
        if (s != null) android.util.Log.i("wlanbomber", "Boden " + s.speed());
    }

    private void tell(String s) {
        tip = s;
        tipUntil = SystemClock.uptimeMillis() + 2400;
    }
}
