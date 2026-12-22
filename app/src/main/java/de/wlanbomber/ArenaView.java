package de.wlanbomber;

import android.annotation.SuppressLint;
import android.content.Context;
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

/** Der Bogenkampf von der Seite; die Kamera laeuft mit der eigenen Figur mit. */
@SuppressLint("ViewConstructor")
final class ArenaView extends View {
    /** Himmel oben und unten, Berge fern und nah, Gras. */
    private static final int[][] THEMES = {
            {0xFF5AA9E6, 0xFFD8F0FA, 0xFFA9CBE0, 0xFF7FB295, 0xFF6BB04A},
            {0xFF7A4E9C, 0xFFFFB37A, 0xFFB9748A, 0xFF80507A, 0xFF8AA544},
            {0xFF0E1533, 0xFF3E4A85, 0xFF343F73, 0xFF26305A, 0xFF4F8F6B}};
    private static final int BITS = 160, CHOICE = 54; // Truemmer, Abstand der Auswahl
    /** Je Pfeilart Name und Farbe. */
    private static final String[] NAMES = {"Pfeile", "Sprengpfeile", "Eispfeile", "Schrumpfpfeile", "Dreifachpfeile", "Tauschpfeile", "Suchpfeile", "Prallpfeile"};
    private static final String[] USES = {"", "explodieren beim Einschlag", "frieren Gegner ein", "machen Gegner winzig", "drei auf einen Schuss",
            "bringen dich an den Einschlag oder tauschen dich mit dem Getroffenen", "fliegen dem nächsten Gegner nach", "prallen von Wänden ab"};
    private static final int[] TINTS = {0xFFE2503F, 0xFFFF8A2B, 0xFF6FD3F7, 0xFFC583F5, 0xFFFFD45A, 0xFF45D6A8, 0xFFFF5F93, 0xFFB8D943};

    private final Session session;
    private final Sounds sounds;
    private final Figures figures = new Figures();
    private final Controls controls;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF area = new RectF();
    private final float dp;

    private boolean pad = true;
    private float size = 1, padX, padY, jumpX, jumpY, hitX, hitY, swapX, swapY, insetLeft, insetRight;
    private int stick = -1, jumpFinger = -1, bow = -1, move, keys;
    private float originX, originY, fingerX, fingerY, pullX, pullY, drawX, drawY;
    private int angle, power;
    private long hitAt;
    private boolean choosing;

    private Session.View before;
    private long arrived, lastFrame;
    private float camX, camY, tile;
    private boolean fresh = true;
    private final float[] x = new float[Game.SLOTS], y = new float[Game.SLOTS], fromX = new float[Game.SLOTS], fromY = new float[Game.SLOTS];
    private String described = "", tip = "";
    private long tipUntil;

    // Truemmer: x, y, vx, vy, Restzeit, Farbe
    private final float[][] bits = new float[BITS][5];
    private final int[] bitColor = new int[BITS];
    private int nextBit;

    ArenaView(Context c, Session session, Sounds sounds) {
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

    void setControls(boolean pad, int percent) {
        this.pad = pad;
        size = percent / 100f;
    }

    void reset() {
        stick = jumpFinger = bow = -1;
        move = keys = 0;
        before = null;
        fresh = true;
        send();
    }

    // ---- Steuerung ----

    private void send() {
        int bits = move | keys | (jumpFinger >= 0 ? Arena.JUMP : 0);
        if (bow >= 0 && power > 0) bits |= Arena.AIM | angle << 8 | power << 16;
        session.hold(bits);
    }

    private float choiceY() { return getHeight() * 0.36f + 44 * dp; }

    /** Der Knopf zum Wechseln erscheint nur mit Spezialpfeilen. */
    private boolean canSwap() {
        Session.View v = session.view;
        if (v == null || v.slot < 0 || !(v.world instanceof Arena)) return false;
        Arena.Fighter f = ((Arena) v.world).fighters[v.slot];
        return f.alive && f.extra > 0;
    }

    private void hit() {
        hitAt = SystemClock.uptimeMillis();
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        session.press(Arena.HIT);
    }

    /** Wie bei einer Schleuder: Der Pfeil fliegt entgegen der Zugrichtung. */
    private void pull(float px, float py) {
        drawX = px;
        drawY = py;
        float dx = pullX - px, dy = pullY - py, far = (float) Math.hypot(dx, dy) / dp;
        power = far < 14 ? 0 : Math.max(5, Math.min(63, Math.round(far / 105 * 63)));
        if (power > 0) angle = Math.floorMod((int) Math.round(Math.atan2(dy, dx) * 128 / Math.PI), 256);
    }

    private void loose() {
        int shot = power > 0 ? Arena.SHOOT | angle << 8 | power << 16 : 0;
        bow = -1;
        power = 0;
        send();
        if (shot != 0) session.press(shot);
    }

    private void steer(float px, float py) {
        fingerX = px;
        fingerY = py;
        float dx = px - originX, dy = py - originY, dead = 11 * dp * size;
        move = 0;
        if (Math.abs(dx) > dead && Math.abs(dx) > 0.42f * Math.abs(dy)) move |= dx > 0 ? Arena.RIGHT : Arena.LEFT;
        if (dy < -dead * 1.4f && -dy > 0.55f * Math.abs(dx)) move |= Arena.JUMP;
        if (dy > dead * 1.4f && dy > 0.75f * Math.abs(dx)) move |= Arena.CROUCH;
        float far = (float) Math.hypot(dx, dy), limit = 38 * dp * size;
        if (pad || far <= limit) return;
        originX = px - dx / far * limit;
        originY = py - dy / far * limit;
    }

    @SuppressLint("ClickableViewAccessibility") // Laufen, Springen und Schlagen gehen auch ueber Tasten
    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex(), id = e.getPointerId(i);
        float px = e.getX(i), py = e.getY(i);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                requestUnbufferedDispatch(e);
                if (choosing) {
                    int k = Math.round((px - getWidth() / 2f) / (CHOICE * dp) + Arena.KINDS / 2f);
                    if (Math.abs(py - choiceY()) < 30 * dp && k > 0 && k < Arena.KINDS) {
                        session.choose(k);
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    }
                    break;
                }
                if (px < getWidth() * 0.42f) {
                    if (stick >= 0) break;
                    stick = id;
                    originX = pad ? padX : px;
                    originY = pad ? padY : py;
                    steer(px, py);
                } else if (Math.hypot(px - jumpX, py - jumpY) < 46 * dp) {
                    jumpFinger = id;
                    session.press(Arena.JUMP); // auch ganz kurzes Antippen zaehlt
                } else if (canSwap() && Math.hypot(px - swapX, py - swapY) < 32 * dp) {
                    session.press(Arena.SWITCH);
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                }
                else if (Math.hypot(px - hitX, py - hitY) < 40 * dp) hit();
                else if (bow < 0) {
                    bow = id;
                    pullX = px;
                    pullY = py;
                    pull(px, py);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                int s = e.findPointerIndex(stick), b = e.findPointerIndex(bow);
                if (stick >= 0 && s >= 0) steer(e.getX(s), e.getY(s));
                if (bow >= 0 && b >= 0) pull(e.getX(b), e.getY(b));
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                boolean last = e.getActionMasked() == MotionEvent.ACTION_UP;
                if (id == bow) {
                    pull(px, py);
                    loose();
                }
                if (id == stick || last) {
                    stick = -1;
                    move = 0;
                }
                if (id == jumpFinger || last) jumpFinger = -1;
                break;
            case MotionEvent.ACTION_CANCEL:
                stick = jumpFinger = bow = -1;
                move = power = 0;
                break;
            default:
        }
        send();
        return true;
    }

    private static int key(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_A: return Arena.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_D: return Arena.RIGHT;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_S: return Arena.CROUCH;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_W: case KeyEvent.KEYCODE_SPACE: case KeyEvent.KEYCODE_BUTTON_A: return Arena.JUMP;
            default: return 0;
        }
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        int bit = key(code);
        if (bit != 0) keys |= bit;
        else if (code == KeyEvent.KEYCODE_E || code == KeyEvent.KEYCODE_BUTTON_B) {
            if (e.getRepeatCount() == 0) hit();
        } else if (code == KeyEvent.KEYCODE_Q || code == KeyEvent.KEYCODE_BUTTON_X) {
            if (e.getRepeatCount() == 0) session.press(Arena.SWITCH);
        } else return super.onKeyDown(code, e);
        send();
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        int bit = key(code);
        if (bit == 0) return super.onKeyUp(code, e);
        keys &= ~bit;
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

    /** Fuer die Erklaerseite: So sieht es aus, wenn man gerade zieht. */
    void pose() {
        bow = 1;
        power = 46;
        pullX = getWidth() * 0.7f;
        pullY = getHeight() * 0.42f;
        drawX = getWidth() * 0.63f;
        drawY = getHeight() * 0.57f;
    }

    float[] spots() {
        return new float[] {padX, padY, jumpX + 30 * dp, jumpY - 26 * dp, hitX - 22 * dp, hitY - 22 * dp, swapX - 26 * dp, swapY - 12 * dp, pullX, pullY, insetLeft + 76 * dp, 28 * dp};
    }

    // ---- Bild ----

    private float px(float wx) { return getWidth() / 2f + Ground.delta(camX, wx) * tile; }
    private float py(float wy) { return getHeight() / 2f + (wy - camY) * tile; }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        Session.View v = session.view;
        if (v == null || !(v.world instanceof Arena)) return; // die Uebersicht erscheint gleich
        Arena a = (Arena) v.world;
        long now = SystemClock.uptimeMillis();
        float passed = Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        if (v != before) {
            for (int s = 0; s < Game.SLOTS; s++) {
                Arena.Fighter f = a.fighters[s];
                if (f == null) continue;
                boolean jump = fresh || Math.abs(Ground.delta(x[s], f.x)) + Math.abs(f.y - y[s]) > 5;
                fromX[s] = jump ? f.x : x[s];
                fromY[s] = jump ? f.y : y[s];
            }
            arrived = now;
            react(v, a);
        }
        float t = Math.min(1.15f, (now - arrived) / 35f);
        for (int s = 0; s < Game.SLOTS; s++) {
            Arena.Fighter f = a.fighters[s];
            if (f == null) continue;
            x[s] = Ground.wrap(fromX[s] + Ground.delta(fromX[s], f.x) * t);
            y[s] = fromY[s] + (f.y - fromY[s]) * t;
        }
        int me = v.slot;
        if (me < 0) for (int s = 0; s < Game.SLOTS; s++) if (a.fighters[s] != null && (me < 0 || a.fighters[s].alive && !a.fighters[me].alive)) me = s;
        if (a.phase == Game.END && a.winner >= 0) me = a.winner; // am Schluss den Sieger zeigen
        tile = getHeight() / 12.5f;
        if (me >= 0 && a.fighters[me] != null) {
            Arena.Fighter f = a.fighters[me];
            float aimX = x[me] + f.face * 1.2f, aimY = Math.min(Arena.H - 5.6f, y[me] - 1.6f);
            if (f.aim) aimX += (float) Math.cos(f.angle * Math.PI / 128) * 3; // beim Zielen etwas vorausschauen
            float k = 1 - (float) Math.exp(-passed * 7);
            if (fresh) k = 1;
            camX = Ground.wrap(camX + Ground.delta(camX, aimX) * k);
            camY += (aimY - camY) * k;
        }
        fresh = false;

        int[] theme = THEMES[a.number % THEMES.length];
        drawSky(c, theme, a.number % THEMES.length, now);
        drawGround(c, a, theme, now);
        drawObjects(c, a, now, t);
        for (int s = 0; s < Game.SLOTS; s++) if (a.fighters[s] != null && !a.fighters[s].left) drawFighter(c, v, a, s, now);
        if (v.slot >= 0 && a.fighters[v.slot].alive && a.fighters[v.slot].aim) drawPreview(c, a, v.slot);
        drawEffects(c, a, passed, now);
        drawPointers(c, v, a, me);
        drawPanel(c, v, a, now);
        drawMessage(c, v, a);
        postInvalidateOnAnimation();
    }

    private static int mix(int a, int b, float t) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | Math.round((a >> shift & 0xFF) * (1 - t) + (b >> shift & 0xFF) * t);
        return out;
    }

    /** Himmel und Berge; die Berge laufen langsamer mit und passen nach einer ganzen Runde wieder genau aneinander. */
    private void drawSky(Canvas c, int[] theme, int kind, long now) {
        int w = getWidth(), h = getHeight(), bands = 16;
        for (int i = 0; i < bands; i++) {
            paint.setColor(mix(theme[0], theme[1], i / (bands - 1f)));
            c.drawRect(0, h * i / (float) bands, w, h * (i + 1) / (float) bands + 1, paint);
        }
        double turn = 2 * Math.PI / Arena.W;
        paint.setColor(kind == 2 ? 0xFFF4F1D8 : kind == 1 ? 0xFFFFE2A0 : 0xFFFFF6C8);
        c.drawCircle(w * 0.72f, h * 0.2f, h * 0.07f, paint);
        for (int layer = 0; layer < 2; layer++) {
            float speed = layer == 0 ? 0.2f : 0.45f, base = h * (layer == 0 ? 0.62f : 0.78f) - (camY - 18) * tile * speed * 0.4f;
            paint.setColor(theme[2 + layer]);
            path.rewind();
            path.moveTo(0, h);
            for (int i = 0; i <= 96; i++) {
                float sx = w * i / 96f;
                double u = (camX * speed + (sx - w / 2f) / tile) / speed * turn; // eine Runde der Welt = eine Runde der Berge
                double n = layer == 0 ? 3 : 2;
                double high = Math.sin(u * n) * 0.5 + Math.sin(u * (n * 2 + 1) + 1) * 0.3 + Math.sin(u * (n * 5 + 2) + 2) * 0.16;
                path.lineTo(sx, base - (float) high * h * (layer == 0 ? 0.2f : 0.12f));
            }
            path.lineTo(w, h);
            path.close();
            c.drawPath(path, paint);
        }
        paint.setColor(kind == 2 ? 0x18FFFFFF : 0x70FFFFFF);
        for (int i = 0; i < 7; i++) { // Wolken
            float wx = Ground.wrap(i * 13.7f + now / 4000f), sx = w / 2f + Ground.delta(camX, wx) * tile * 0.6f, sy = h * (0.12f + i * 37 % 23 / 100f), r = tile * (0.5f + i % 3 * 0.2f);
            c.drawCircle(sx, sy, r, paint);
            c.drawCircle(sx - r, sy + r * 0.3f, r * 0.7f, paint);
            c.drawCircle(sx + r * 1.1f, sy + r * 0.25f, r * 0.75f, paint);
        }
    }

    private void drawGround(Canvas c, Arena a, int[] theme, long now) {
        int left = (int) Math.floor(camX - getWidth() / 2f / tile) - 1, right = (int) Math.ceil(camX + getWidth() / 2f / tile) + 1;
        int top = Math.max(0, (int) Math.floor(camY - getHeight() / 2f / tile) - 1), low = Math.min(Arena.H - 1, (int) Math.ceil(camY + getHeight() / 2f / tile));
        float base = getWidth() / 2f - camX * tile;
        for (int cy = top; cy <= low; cy++)
            for (int cx = left; cx <= right; cx++) {
                int kind = a.tile(cx, cy);
                if (kind == Ground.AIR) continue;
                float sx = base + cx * tile, sy = py(cy), e = sx + tile + 0.6f, b = sy + tile + 0.6f;
                int grain = Math.floorMod(cx, Arena.W) * 31 + cy * 17;
                boolean open = !solid(a.tile(cx, cy - 1));
                switch (kind) {
                    case Ground.STONE:
                        paint.setColor(grain % 3 == 0 ? 0xFF66727E : 0xFF5E6975);
                        c.drawRect(sx, sy, e, b, paint);
                        paint.setColor(0x22000000);
                        c.drawRect(sx, sy + tile * 0.9f, e, b, paint);
                        c.drawRect(sx + tile * (0.3f + grain % 4 * 0.12f), sy + tile * 0.2f, sx + tile * (0.4f + grain % 4 * 0.12f), sy + tile * 0.7f, paint);
                        if (open) {
                            paint.setColor(0xFF8794A0);
                            c.drawRect(sx, sy, e, sy + tile * 0.14f, paint);
                        }
                        break;
                    case Ground.EARTH:
                        paint.setColor(grain % 2 == 0 ? 0xFF8A5F3C : 0xFF845A38);
                        c.drawRect(sx, sy, e, b, paint);
                        paint.setColor(0x30000000);
                        c.drawCircle(sx + tile * (0.2f + grain % 5 * 0.14f), sy + tile * (0.45f + grain % 3 * 0.17f), tile * 0.08f, paint);
                        if (open) {
                            paint.setColor(theme[4]);
                            c.drawRect(sx, sy, e, sy + tile * 0.24f, paint);
                            for (int i = 0; i < 3; i++) triangle(c, sx + tile * (0.18f + i * 0.32f), sy + tile * 0.42f, tile * 0.15f, sy + tile * 0.2f, theme[4]);
                        }
                        break;
                    case Ground.BRICK:
                        paint.setColor(0xFFCDBBA7);
                        c.drawRect(sx, sy, e, b, paint);
                        paint.setColor(grain % 3 == 0 ? 0xFFB5563F : 0xFFA94D38);
                        for (int row = 0; row < 3; row++) {
                            float ry = sy + tile * (row / 3f + 0.03f), shift = row % 2 == 0 ? 0 : tile * 0.28f;
                            c.drawRect(sx, ry, sx + tile * 0.45f - shift, ry + tile * 0.27f, paint);
                            c.drawRect(sx + tile * 0.51f - shift, ry, sx + tile * 0.97f - shift, ry + tile * 0.27f, paint);
                            if (shift > 0) c.drawRect(sx + tile * 1.03f - shift, ry, e, ry + tile * 0.27f, paint);
                        }
                        break;
                    case Ground.WOOD:
                        paint.setColor(0xFF7A5230);
                        c.drawRect(sx, sy, e, sy + tile * 0.34f, paint);
                        paint.setColor(0xFFB9854F);
                        c.drawRect(sx, sy, e, sy + tile * 0.24f, paint);
                        paint.setColor(0x40000000);
                        c.drawRect(sx + tile * 0.96f, sy, e, sy + tile * 0.24f, paint);
                        break;
                    default: // Sprungpilz
                        paint.setColor(0xFFF1E3C8);
                        c.drawRect(sx + tile * 0.32f, sy + tile * 0.4f, sx + tile * 0.68f, b, paint);
                        area.set(sx, sy + tile * 0.02f, sx + tile, sy + tile * 1.0f);
                        paint.setColor(0xFFE2503F);
                        c.drawArc(area, 180, 180, true, paint);
                        paint.setColor(0xFFFFFFFF);
                        c.drawCircle(sx + tile * 0.3f, sy + tile * 0.33f, tile * 0.08f, paint);
                        c.drawCircle(sx + tile * 0.62f, sy + tile * 0.24f, tile * 0.1f, paint);
                }
            }
        for (int[] f : a.fires) flame(c, px(f[0] % Arena.W + 0.5f), py(f[0] / Arena.W + 0.2f), tile * 0.5f, now + f[0] * 57L);
    }

    private static boolean solid(int kind) { return kind != Ground.AIR && kind != Ground.WOOD; }

    private void triangle(Canvas c, float tx, float tip, float half, float edge, int color) {
        path.rewind();
        path.moveTo(tx, tip);
        path.lineTo(tx + half, edge);
        path.lineTo(tx - half, edge);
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

    void flame(Canvas c, float fx, float fy, float r, long now) {
        float dance = (float) Math.sin(now / 70.0) * r * 0.12f;
        for (int i = 0; i < 2; i++) {
            float s = r * (i == 0 ? 1 : 0.55f), low = fy + r * 0.2f;
            path.rewind();
            path.moveTo(fx + dance, low - s * 1.9f);
            path.cubicTo(fx + s * 0.3f, low - s * 1.2f, fx + s * 0.8f, low - s * 0.8f, fx + s * 0.55f, low);
            path.lineTo(fx - s * 0.55f, low);
            path.cubicTo(fx - s * 0.8f, low - s * 0.8f, fx - s * 0.2f, low - s, fx + dance, low - s * 1.9f);
            paint.setColor(i == 0 ? 0xFFF2701D : 0xFFFFD45A);
            c.drawPath(path, paint);
        }
    }

    private boolean seen(float sx, float sy) { return sx > -2 * tile && sx < getWidth() + 2 * tile && sy > -2 * tile && sy < getHeight() + 2 * tile; }

    private void drawObjects(Canvas c, Arena a, long now, float t) {
        Ground g = a.ground();
        for (int i = 0; i < g.torches.length; i += 2) {
            float sx = px(g.torches[i]), sy = py(g.torches[i + 1]);
            if (!seen(sx, sy)) continue;
            paint.setColor(0x28FFC860);
            c.drawCircle(sx, sy - tile * 0.2f, tile * (1.1f + 0.06f * (float) Math.sin(now / 90.0)), paint);
            stroke(0xFF6B4A26, tile * 0.13f);
            c.drawLine(sx, sy, sx, sy + tile * 0.5f, paint);
            paint.setStyle(Paint.Style.FILL);
            flame(c, sx, sy, tile * 0.26f, now + i * 91L);
        }
        for (int i = 0; i < a.targets.length; i++) {
            float sx = px(g.targets[2 * i]), sy = py(g.targets[2 * i + 1]);
            if (!seen(sx, sy)) continue;
            int[] rings = a.targets[i] == 0 ? new int[] {0xFFE2403A, 0xFFFFFFFF, 0xFFE2403A} : new int[] {0xFF7C8790, 0xFFB9C2C9, 0xFF7C8790};
            for (int r = 0; r < 3; r++) {
                paint.setColor(rings[r]);
                c.drawCircle(sx, sy, tile * (0.48f - r * 0.16f), paint);
            }
        }
        for (int i = 0; i < a.weights.length; i++) {
            if (a.weights[i] < 0) continue;
            float sx = px(g.weights[2 * i]), sy = py(g.weights[2 * i + 1] + a.weights[i]);
            if (!seen(sx, sy)) continue;
            if (a.weights[i] == 0) {
                stroke(0xFFD9B77E, tile * 0.09f);
                c.drawLine(sx, py(g.anchors[i]), sx, sy - tile * 0.4f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            path.rewind();
            path.moveTo(sx - tile * 0.4f, sy - tile * 0.45f);
            path.lineTo(sx + tile * 0.4f, sy - tile * 0.45f);
            path.lineTo(sx + tile * 0.75f, sy + tile * 0.55f);
            path.lineTo(sx - tile * 0.75f, sy + tile * 0.55f);
            path.close();
            paint.setColor(0xFF39434D);
            c.drawPath(path, paint);
            write(c, "t", sx, sy + tile * 0.35f, tile * 0.7f, 0xFFDCE4EA, Paint.Align.CENTER);
        }
        for (int i = 0; i < g.barrels.length / 2; i++) {
            if ((a.barrels >> i & 1) == 0) continue;
            float sx = px(g.barrels[2 * i]), sy = py(g.barrels[2 * i + 1]);
            if (!seen(sx, sy)) continue;
            paint.setColor(0xFFB23A2E);
            c.drawRoundRect(sx - tile * 0.38f, sy - tile * 0.5f, sx + tile * 0.38f, sy + tile * 0.5f, tile * 0.16f, tile * 0.16f, paint);
            paint.setColor(0xFF6E2219);
            c.drawRect(sx - tile * 0.4f, sy - tile * 0.28f, sx + tile * 0.4f, sy - tile * 0.18f, paint);
            c.drawRect(sx - tile * 0.4f, sy + tile * 0.18f, sx + tile * 0.4f, sy + tile * 0.28f, paint);
            triangle(c, sx, sy - tile * 0.16f, tile * 0.16f, sy + tile * 0.12f, 0xFFFFD45A);
        }
        for (Arena.Stuck s : a.stuck) shaft(c, px(s.x), py(s.y), s.angle * 360f / 256, s.owner, 0, false, s.life < 90 && now / 150 % 2 == 0 ? 0.4f : 1, now);
        for (float[] q : a.quivers) {
            float sx = px(q[0]), sy = py(q[1]) + (float) Math.sin(now / 250.0 + q[0]) * tile * 0.06f;
            if (!seen(sx, sy)) continue;
            int kind = (int) q[2];
            paint.setColor(kind == 0 ? 0x40FFF1B0 : 0x70000000 | TINTS[kind] & 0xFFFFFF);
            c.drawCircle(sx, sy, tile * (kind == 0 ? 0.62f : 0.7f + 0.05f * (float) Math.sin(now / 140.0)), paint);
            stroke(0xFFE8D9B5, tile * 0.07f);
            for (int i = -1; i <= 1; i++) c.drawLine(sx + i * tile * 0.1f, sy, sx + i * tile * 0.2f, sy - tile * 0.5f, paint);
            stroke(TINTS[kind], tile * 0.12f);
            for (int i = -1; i <= 1; i++) c.drawLine(sx + i * tile * 0.19f, sy - tile * 0.42f, sx + i * tile * 0.21f, sy - tile * 0.52f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF8A5A30);
            c.drawRoundRect(sx - tile * 0.2f, sy - tile * 0.2f, sx + tile * 0.2f, sy + tile * 0.42f, tile * 0.1f, tile * 0.1f, paint);
            if (kind != 0) icon(c, kind, sx, sy + tile * 0.18f, tile * 0.3f);
        }
        for (float[] l : a.lights) {
            float sx = px(l[0]), sy = py(l[1]) + (float) Math.sin(now / 300.0 + l[0] * 3) * tile * 0.15f;
            for (int i = 3; i > 0; i--) {
                paint.setColor(i == 1 ? 0xFFFFFFFF : i == 2 ? 0x809FF3FF : 0x309FF3FF);
                c.drawCircle(sx, sy, tile * 0.17f * i * (1 + 0.1f * (float) Math.sin(now / 130.0)), paint);
            }
        }
        for (Arena.Arrow p : a.arrows) {
            float sx = px(Ground.wrap(p.x + p.vx * t)), sy = py(p.y + p.vy * t);
            shaft(c, sx, sy, (float) Math.toDegrees(Math.atan2(p.vy, p.vx)), p.owner, p.kind, p.fire, 1, now);
        }
        float water = a.flood();
        if (py(water) < getHeight()) {
            paint.setColor(0xA02F7FD0);
            path.rewind();
            path.moveTo(0, getHeight());
            for (int i = 0; i <= 40; i++) {
                float sx = getWidth() * i / 40f;
                path.lineTo(sx, py(water) + (float) Math.sin(now / 350.0 + (camX + sx / tile) * 0.9) * tile * 0.12f);
            }
            path.lineTo(getWidth(), getHeight());
            path.close();
            c.drawPath(path, paint);
        }
    }

    /** Pfeil mit der Spitze bei tx, ty. */
    private void shaft(Canvas c, float tx, float ty, float degrees, int owner, int kind, boolean fire, float solid, long now) {
        if (!seen(tx, ty)) return;
        c.save();
        c.rotate(degrees, tx, ty);
        int alpha = Math.round(solid * 255) << 24;
        stroke(alpha | 0xE8D2A6, tile * 0.09f);
        c.drawLine(tx - tile * 1.0f, ty, tx - tile * 0.1f, ty, paint);
        stroke(alpha | Figures.COLORS[owner] & 0xFFFFFF, tile * 0.13f);
        c.drawLine(tx - tile * 1.02f, ty - tile * 0.1f, tx - tile * 0.84f, ty, paint);
        c.drawLine(tx - tile * 1.02f, ty + tile * 0.1f, tx - tile * 0.84f, ty, paint);
        paint.setStyle(Paint.Style.FILL);
        float big = kind == 0 ? 1 : 1.7f;
        if (kind != 0) {
            paint.setColor(0x50000000 | TINTS[kind] & 0xFFFFFF);
            c.drawCircle(tx - tile * 0.08f, ty, tile * 0.32f, paint);
        }
        path.rewind();
        path.moveTo(tx + tile * 0.08f * big, ty);
        path.lineTo(tx - tile * 0.18f * big, ty - tile * 0.11f * big);
        path.lineTo(tx - tile * 0.18f * big, ty + tile * 0.11f * big);
        path.close();
        paint.setColor(alpha | (kind == 0 ? 0xDCE4EA : TINTS[kind] & 0xFFFFFF));
        c.drawPath(path, paint);
        c.restore();
        if (fire) flame(c, tx, ty + tile * 0.1f, tile * 0.28f, now);
    }

    private void drawFighter(Canvas c, Session.View v, Arena a, int s, long now) {
        Arena.Fighter f = a.fighters[s];
        float sx = px(x[s]), sy = py(y[s]), r = tile * 0.72f;
        if (!seen(sx, sy)) return;
        int look = f.face > 0 ? World.RIGHT : World.LEFT;
        if (!f.alive) {
            figures.spirit(c, s, sx, sy - tile * 0.8f + (float) Math.sin(now / 260.0 + s) * tile * 0.08f, tile * 0.62f, look, s == v.slot ? 215 : 130);
            if (f.crown) figures.crown(c, sx, sy - tile * 0.92f + (float) Math.sin(now / 260.0 + s) * tile * 0.08f, tile * 0.56f);
            for (int i = 0; i < f.lights; i++) {
                paint.setColor(0xFF9FF3FF);
                c.drawCircle(sx + (i - 0.5f) * tile * 0.35f, sy - tile * 1.9f, tile * 0.12f, paint);
            }
            return;
        }
        if (f.safe > 0 && f.stun == 0 && now / 80 % 2 == 0) return; // blinkt nach einem Treffer
        boolean run = f.air == 0 && Math.abs(f.vx) > 0.03f;
        c.save();
        if (f.small > 0) c.scale(0.55f, 0.55f, sx, sy);
        if (f.stun > 0) c.rotate(-84 * f.face, sx, sy - tile * 0.3f);
        else if (f.crouch) c.scale(1.12f, 0.6f, sx, sy);
        else if (f.air > 3 && f.talent == World.PHASER) c.rotate(f.vx * 110, sx, sy - tile * 0.8f); // legt sich in den Flug
        else if (f.air > 3) c.scale(0.94f, 1.07f, sx, sy);
        figures.figure(c, s, sx, sy - r * 1.12f, r, look, run ? (float) Math.sin(now / 55.0) : 0, f.gloomy());
        if (f.gloomy()) figures.misery(c, sx, sy - r * 1.12f, r, look, now);
        if (f.talent == World.RUNNER && run) // Windstriche
            for (int i = 0; i < 3; i++) {
                stroke(0x90FFFFFF, tile * 0.07f);
                float ly = sy - tile * (0.4f + i * 0.4f), from = sx - f.face * tile * (0.95f + 0.2f * (float) Math.sin(now / 60.0 + i * 2));
                c.drawLine(from, ly, from - f.face * tile * 0.7f, ly, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        if (f.talent != 0) figures.outfit(c, f.talent, sx, sy - r * 1.12f, r, look, now);
        if (f.crown) figures.crown(c, sx, sy - r * 1.12f, r);
        c.restore();
        if (f.ice > 0) {
            float wide = tile * 0.8f, high = tile * (f.tall() + 0.25f);
            paint.setColor(0x90A8E6FF);
            c.drawRoundRect(sx - wide, sy - high, sx + wide, sy, tile * 0.2f, tile * 0.2f, paint);
            stroke(0xD0FFFFFF, tile * 0.07f);
            c.drawRoundRect(sx - wide, sy - high, sx + wide, sy, tile * 0.2f, tile * 0.2f, paint);
            c.drawLine(sx - wide * 0.6f, sy - high * 0.8f, sx - wide * 0.6f, sy - high * 0.45f, paint);
            c.drawLine(sx - wide * 0.35f, sy - high * 0.8f, sx - wide * 0.35f, sy - high * 0.65f, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (f.stun > 0) {
            for (int i = 0; i < 4; i++) { // Sternchen
                double at = now / 180.0 + i * Math.PI / 2;
                write(c, "★", sx + (float) Math.cos(at) * tile * 0.7f, sy - tile * 1.35f + (float) Math.sin(at) * tile * 0.2f, tile * 0.42f, 0xFFFFD45A, Paint.Align.CENTER);
            }
        } else if (f.ice == 0) {
            c.save();
            if (f.small > 0) c.scale(0.7f, 0.7f, sx, sy - f.tall() * 0.6f * tile);
            drawBow(c, f, s, sx, sy);
            c.restore();
        }
        if (s != v.slot) {
            float top = sy - tile * (f.tall() + 0.75f);
            write(c, name(v, a, s), sx, top - tile * 0.12f, Math.max(10 * dp, tile * 0.36f), 0xFFFFFFFF, Paint.Align.CENTER);
            for (int i = 0; i < f.hearts; i++) heart(c, sx + (i - (f.hearts - 1) / 2f) * tile * 0.34f, top + tile * 0.12f, tile * 0.15f, 0xFFE23B4E);
        }
    }

    private void drawBow(Canvas c, Arena.Fighter f, int s, float sx, float sy) {
        float hy = sy - f.tall() * 0.6f * tile, degrees = f.aim ? f.angle * 360f / 256 : f.face > 0 ? 25 : 155;
        if (f.swing > 0) degrees = f.face > 0 ? -110 + (Arena.SWING - f.swing) * 22 : 290 - (Arena.SWING - f.swing) * 22;
        float reach = f.swing > 0 ? 0.85f : 0.45f, pull = f.aim ? f.power / 63f * 0.42f : 0;
        c.save();
        c.rotate(degrees, sx, hy);
        float bx = sx + tile * reach, r = tile * 0.62f;
        stroke(0xFF5C3A1C, tile * 0.13f);
        area.set(bx - r * 1.35f, hy - r, bx + r * 0.25f, hy + r);
        c.drawArc(area, -72, 144, false, paint);
        float tipX = bx - r * 0.3f, tipY = r * 0.95f;
        stroke(0xFFF2EAD8, Math.max(1, tile * 0.035f));
        c.drawLine(tipX, hy - tipY, tipX - pull * tile, hy, paint);
        c.drawLine(tipX - pull * tile, hy, tipX, hy + tipY, paint);
        paint.setStyle(Paint.Style.FILL);
        c.restore();
        if (f.aim) {
            double at = Math.toRadians(degrees);
            float far = tile * (reach + 0.42f - pull);
            shaft(c, sx + (float) Math.cos(at) * far, hy + (float) Math.sin(at) * far, degrees, s, f.loaded ? f.special : Arena.plain(f), false, 1, 0);
        }
    }

    /** Erwartete Flugbahn bis zum Einschlag, mit derselben Rechnung wie der echte Pfeil. */
    private void drawPreview(Canvas c, Arena a, int slot) {
        Arena.Fighter f = a.fighters[slot];
        Arena.Arrow p = Arena.nock(f, f.angle, f.power);
        float ox = Ground.delta(f.x, x[slot]), oy = y[slot] - f.y; // geglaettete Lage
        int color = Figures.COLORS[slot] & 0xFFFFFF;
        for (int i = 1; i < 130; i++) {
            boolean end = a.fly(p);
            float sx = px(Ground.wrap(p.x + ox)), sy = py(p.y + oy);
            if (end) {
                stroke(0xE0000000 | color, 2.5f * dp);
                c.drawCircle(sx, sy, tile * 0.3f, paint);
                c.drawLine(sx - tile * 0.18f, sy, sx + tile * 0.18f, sy, paint);
                c.drawLine(sx, sy - tile * 0.18f, sx, sy + tile * 0.18f, paint);
                paint.setStyle(Paint.Style.FILL);
                return;
            }
            if (i % 2 != 0) continue;
            paint.setColor(0x80000000);
            c.drawCircle(sx, sy, 3.6f * dp, paint);
            paint.setColor(Math.max(110, 255 - i * 2) << 24 | color);
            c.drawCircle(sx, sy, 2.7f * dp, paint);
        }
    }

    private void burst(float wx, float wy, int n, int color, float force) {
        for (int i = 0; i < n; i++) {
            float[] b = bits[nextBit];
            bitColor[nextBit] = color;
            nextBit = (nextBit + 1) % BITS;
            double at = Math.random() * Math.PI * 2;
            b[0] = wx;
            b[1] = wy;
            b[2] = (float) Math.cos(at) * force * (float) Math.random();
            b[3] = (float) Math.sin(at) * force * (float) Math.random() - force * 0.5f;
            b[4] = 0.5f + (float) Math.random() * 0.6f;
        }
    }

    private void drawEffects(Canvas c, Arena a, float passed, long now) {
        for (int i = 0; i < BITS; i++) {
            float[] b = bits[i];
            if (b[4] <= 0) continue;
            b[4] -= passed;
            b[3] += 24 * passed;
            b[0] = Ground.wrap(b[0] + b[2] * passed);
            b[1] += b[3] * passed;
            float sx = px(b[0]), sy = py(b[1]), r = tile * 0.13f * Math.min(1, b[4] * 2 + 0.2f);
            paint.setColor(bitColor[i]);
            c.drawRect(sx - r, sy - r, sx + r, sy + r, paint);
        }
        for (Arena.Blast b : a.blasts) {
            float sx = px(b.x), sy = py(b.y), t = Math.min(1, (b.age + (now - arrived) / 33f) / 14);
            int fade = Math.round((1 - t) * 220) << 24;
            if (b.kind == 0) {
                paint.setColor(fade | 0xFF7A1F);
                c.drawCircle(sx, sy, tile * (0.8f + t * 2.2f), paint);
                paint.setColor(fade | 0xFFF1B0);
                c.drawCircle(sx, sy, tile * (0.6f + t * 1.2f), paint);
            } else {
                stroke(fade | (b.kind == 1 ? 0xBFF3FF : b.kind == 2 ? 0xE8D9B5 : TINTS[b.kind - 1 + b.kind / 5] & 0xFFFFFF), tile * 0.14f);
                for (int i = 0; i < 3; i++) c.drawCircle(sx, sy, tile * (0.5f + t * 2.4f - i * 0.35f > 0.1f ? 0.5f + t * 2.4f - i * 0.35f : 0.1f), paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }

    /** Pfeile am Bildrand zeigen in der Farbe des Mitspielers, wo er steckt. */
    private void drawPointers(Canvas c, Session.View v, Arena a, int me) {
        float w = getWidth(), h = getHeight(), edge = 24 * dp;
        for (int s = 0; s < Game.SLOTS; s++) {
            Arena.Fighter f = a.fighters[s];
            if (f == null || f.left || s == me) continue;
            float sx = px(x[s]), sy = py(y[s] - 0.8f);
            if (sx > 0 && sx < w && sy > 0 && sy < h) continue;
            float dx = sx - w / 2, dy = sy - h / 2, left = insetLeft + edge, right = w - insetRight - edge;
            float k = Math.min(Math.abs(dx) < 1 ? 9 : (dx > 0 ? right - w / 2 : w / 2 - left) / Math.abs(dx), Math.abs(dy) < 1 ? 9 : (h / 2 - edge) / Math.abs(dy));
            float ex = w / 2 + dx * k, ey = h / 2 + dy * k, big = (13 - Math.min(5, Math.abs(Ground.delta(camX, x[s])) / 9)) * dp;
            c.save();
            c.rotate((float) Math.toDegrees(Math.atan2(dy, dx)), ex, ey);
            for (int i = 0; i < 2; i++) {
                float r = big * (i == 0 ? 1.25f : 1);
                path.rewind();
                path.moveTo(ex + r, ey);
                path.lineTo(ex - r * 0.7f, ey - r * 0.8f);
                path.lineTo(ex - r * 0.3f, ey);
                path.lineTo(ex - r * 0.7f, ey + r * 0.8f);
                path.close();
                int alpha = f.alive ? 0xFF000000 : 0x70000000;
                paint.setColor(i == 0 ? alpha >>> 1 & 0xFF000000 | 0x14181C : alpha | Figures.COLORS[s] & 0xFFFFFF);
                c.drawPath(path, paint);
            }
            c.restore();
        }
    }

    // ---- Anzeigen ----

    private static String name(Session.View v, Arena a, int s) { return a.fighters[s] != null && a.fighters[s].bot ? "Computer" : v.names[s] == null ? "Gerät" : v.names[s]; }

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

    void heart(Canvas c, float hx, float hy, float r, int color) {
        path.rewind();
        path.moveTo(hx, hy + r * 0.9f);
        path.cubicTo(hx - r * 1.5f, hy - r * 0.1f, hx - r * 0.7f, hy - r * 1.3f, hx, hy - r * 0.4f);
        path.cubicTo(hx + r * 0.7f, hy - r * 1.3f, hx + r * 1.5f, hy - r * 0.1f, hx, hy + r * 0.9f);
        path.close();
        paint.setColor(color);
        c.drawPath(path, paint);
    }

    private void drawPanel(Canvas c, Session.View v, Arena a, long now) {
        int w = getWidth(), h = getHeight();
        int seconds = Math.max(0, (Arena.FLOOD_AT - a.clock + Game.RATE - 1) / Game.RATE);
        if (a.phase == Game.PLAY) shadowed(c, seconds == 0 ? "Flut!" : seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60, w / 2f, 30 * dp, 20 * dp,
                seconds <= 10 ? 0xFFFF9A7C : 0xFFFFFFFF, Paint.Align.CENTER);
        float rx = w - insetRight - 14 * dp;
        for (int s = Game.SLOTS - 1; s >= 0; s--) { // alle auf einen Blick: Farbe, Herzen, Siege
            Arena.Fighter f = a.fighters[s];
            if (f == null) continue;
            paint.setColor((f.alive ? 0xC0000000 : 0x50000000) | 0x14181C);
            c.drawRoundRect(rx - 44 * dp, 8 * dp, rx, 42 * dp, 8 * dp, 8 * dp, paint);
            paint.setColor((f.alive ? 0xFF000000 : 0x60000000) | Figures.COLORS[s] & 0xFFFFFF);
            c.drawCircle(rx - 32 * dp, 20 * dp, 6 * dp, paint);
            write(c, "★" + f.wins, rx - 22 * dp, 24.5f * dp, 11 * dp, 0xFFFFD24A, Paint.Align.LEFT);
            for (int i = 0; i < f.hearts; i++) heart(c, rx - (34 - (f.hearts > 3 ? 8 : 12) * i) * dp, 35 * dp, 4 * dp, 0xFFE23B4E);
            rx -= 50 * dp;
        }
        if (v.slot < 0) return;
        Arena.Fighter me = a.fighters[v.slot];
        float lx = insetLeft + 98 * dp;
        if (me.alive) {
            for (int i = 0; i < Math.max(me.most(), me.hearts); i++) heart(c, lx + i * 24 * dp, 28 * dp, 9 * dp, i < me.hearts ? 0xFFE23B4E : 0x66000000);
            float ax = lx + (12 + 24 * me.most()) * dp;
            stroke(0xFFE8D2A6, 2.5f * dp);
            c.drawLine(ax, 34 * dp, ax + 18 * dp, 20 * dp, paint);
            paint.setStyle(Paint.Style.FILL);
            shadowed(c, (Arena.plain(me) != 0 ? "∞" : "× " + me.arrows), ax + 25 * dp, 34 * dp, 18 * dp, me.arrows == 0 ? 0xFFFF9A7C : 0xFFFFFFFF, Paint.Align.LEFT);
            float kx = ax + 78 * dp;
            for (int k = 1; k < Arena.KINDS; k++) { // alle Spezialpfeile, der aufgelegte mit hellem Rand
                if (Arena.count(me, k) == 0) continue;
                if (me.loaded && k == me.special) {
                    paint.setColor(0xFFFFFFFF);
                    c.drawCircle(kx, 28 * dp, 13.5f * dp, paint);
                }
                icon(c, k, kx, 28 * dp, 11 * dp);
                shadowed(c, String.valueOf(Arena.count(me, k)), kx + 15 * dp, 33 * dp, 15 * dp, 0xFFFFFFFF, Paint.Align.LEFT);
                kx += 40 * dp;
            }
        } else for (int i = 0; i < Arena.LIGHTS; i++) {
            paint.setColor(i < me.lights ? 0xFF9FF3FF : 0x66000000);
            c.drawCircle(lx + i * 24 * dp, 28 * dp, 8 * dp, paint);
        }
        // Bedienung
        float radius = Math.min(controls.radius(pad, size), (h - 28 * dp) / 2);
        padX = insetLeft + Math.max(82 * dp, radius + 14 * dp);
        padY = h - Math.max(78 * dp, radius + 14 * dp);
        jumpX = w - insetRight - 58 * dp;
        jumpY = h - 60 * dp;
        hitX = jumpX - 88 * dp;
        hitY = h - 44 * dp;
        swapX = jumpX + 8 * dp;
        swapY = jumpY - 80 * dp;
        boolean held = stick >= 0;
        int bits = move | keys;
        if (pad) controls.drawPad(c, padX, padY, radius, (bits & Arena.CROUCH) != 0 ? World.DOWN : (bits & Arena.LEFT) != 0 ? World.LEFT : (bits & Arena.RIGHT) != 0 ? World.RIGHT
                : (bits & Arena.JUMP) != 0 ? World.UP : World.NONE);
        else controls.drawStick(c, held ? originX : padX, held ? originY : padY, size, held ? fingerX - originX : 0, held ? fingerY - originY : 0);
        if (me.alive) button(c, jumpX, jumpY, 40, "Sprung", jumpFinger >= 0, 0xFFF2A33A, 0xFF14181C);
        button(c, hitX, hitY, 32, me.alive ? "Schlag" : "Böe", now - hitAt < 130, me.alive || me.cool == 0 ? 0xD02B3640 : 0x602B3640, 0xFFE8EDF1);
        if (me.alive && me.extra > 0) { // Pfeilart wechseln; der helle Ring zeigt, was aufliegt
            paint.setColor(0xD02B3640);
            c.drawCircle(swapX, swapY, 27 * dp, paint);
            stroke(me.loaded ? TINTS[me.special] : 0xFFE8D2A6, 3 * dp);
            c.drawCircle(swapX, swapY, 27 * dp, paint);
            paint.setStyle(Paint.Style.FILL);
            if (me.loaded) icon(c, me.special, swapX, swapY, 16 * dp);
            else {
                stroke(0xFFE8D2A6, 3 * dp);
                c.drawLine(swapX - 11 * dp, swapY + 11 * dp, swapX + 11 * dp, swapY - 11 * dp, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        if (bow >= 0 && power > 0 && me.alive) { // wie weit gespannt ist
            stroke(0x90FFFFFF, 3 * dp);
            c.drawLine(pullX, pullY, drawX, drawY, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x90FFFFFF);
            c.drawCircle(pullX, pullY, 6 * dp, paint);
            paint.setColor(mix(0xFFFFE08A, 0xFFE2403A, power / 63f));
            c.drawCircle(drawX, drawY, 12 * dp, paint);
        }
    }

    /** Rundes Zeichen einer Pfeilart. */
    void icon(Canvas c, int kind, float ix, float iy, float r) {
        paint.setColor(TINTS[kind]);
        c.drawCircle(ix, iy, r, paint);
        int ink = 0xFF14181C;
        float w = r * 0.2f;
        stroke(ink, w);
        switch (kind) {
            case Arena.BLAST: // Funkenstern
                for (int i = 0; i < 4; i++) ray(c, ix, iy, r * 0.62f, i * 45);
                break;
            case Arena.ICE: // Schneeflocke
                for (int i = 0; i < 3; i++) ray(c, ix, iy, r * 0.7f, 30 + i * 60);
                for (int i = 0; i < 6; i++) {
                    double at = Math.toRadians(30 + i * 60);
                    c.drawCircle(ix + (float) Math.cos(at) * r * 0.5f, iy + (float) Math.sin(at) * r * 0.5f, r * 0.06f, paint);
                }
                break;
            case Arena.SHRINK: // von oben und unten zusammengedrueckt
                for (int e = -1; e <= 1; e += 2) {
                    c.drawLine(ix, iy + e * r * 0.7f, ix, iy + e * r * 0.2f, paint);
                    c.drawLine(ix - r * 0.28f, iy + e * r * 0.45f, ix, iy + e * r * 0.17f, paint);
                    c.drawLine(ix + r * 0.28f, iy + e * r * 0.45f, ix, iy + e * r * 0.17f, paint);
                }
                break;
            case Arena.TRIPLE:
                for (int i = -1; i <= 1; i++) c.drawLine(ix - r * 0.55f, iy, ix + r * (0.62f - 0.12f * Math.abs(i)), iy + i * r * 0.42f, paint);
                break;
            case Arena.WARP: // Tausch
                for (int e = -1; e <= 1; e += 2) {
                    float ly = iy + e * r * 0.26f;
                    c.drawLine(ix - r * 0.55f, ly, ix + r * 0.55f, ly, paint);
                    c.drawLine(ix + e * r * 0.55f, ly, ix + e * r * 0.27f, ly + e * r * 0.28f, paint);
                }
                break;
            case Arena.SEEK: // Fadenkreuz
                c.drawCircle(ix, iy, r * 0.42f, paint);
                for (int i = 0; i < 2; i++) ray(c, ix, iy, r * 0.72f, i * 90);
                break;
            default: // Zickzack
                c.drawLine(ix - r * 0.65f, iy - r * 0.35f, ix - r * 0.2f, iy + r * 0.4f, paint);
                c.drawLine(ix - r * 0.2f, iy + r * 0.4f, ix + r * 0.2f, iy - r * 0.35f, paint);
                c.drawLine(ix + r * 0.2f, iy - r * 0.35f, ix + r * 0.62f, iy + r * 0.3f, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void ray(Canvas c, float ix, float iy, float r, float degrees) {
        float dx = (float) Math.cos(Math.toRadians(degrees)) * r, dy = (float) Math.sin(Math.toRadians(degrees)) * r;
        c.drawLine(ix - dx, iy - dy, ix + dx, iy + dy, paint);
    }

    private void button(Canvas c, float bx, float by, float r, String label, boolean down, int color, int textColor) {
        paint.setColor(color);
        c.drawCircle(bx, by, (down ? r - 4 : r) * dp, paint);
        write(c, label, bx, by + 5 * dp, 14 * dp, textColor, Paint.Align.CENTER);
    }

    private void drawMessage(Canvas c, Session.View v, Arena a) {
        String big = null, small = null;
        choosing = false;
        if (v.absent != null) {
            big = "Pause";
            small = "Warte auf " + v.absent + " …" + (v.canGoOn ? "" : " Beenden über „Menü“.");
        } else if (a.hold > 0) {
            big = String.valueOf((a.hold + Game.RATE - 1) / Game.RATE);
            small = "Alle wieder da, gleich geht es weiter";
        } else if (a.phase == Game.COUNTDOWN) {
            big = String.valueOf((a.timer + Game.RATE - 1) / Game.RATE);
            small = "Kampf " + a.round;
            if (v.slot >= 0 && a.fighters[v.slot].most() > Arena.HEARTS) small += ", " + a.fighters[v.slot].most() + " Herzen";
            if (v.slot >= 0 && a.fighters[v.slot].extra > 0) small += ": Du startest mit " + Arena.GIFT + " " + NAMES[a.fighters[v.slot].special] + "n";
        } else if (a.phase == Game.END) {
            big = result(v, a);
            small = "Gleich geht es weiter";
            choosing = a.picks(v.slot) > 0;
            if (choosing) {
                Arena.Fighter me = a.fighters[v.slot];
                small = me.gift != 0 ? NAMES[me.gift] + ": " + USES[me.gift] : me.losses + "-mal in Folge verloren: Such dir einen Spezialpfeil aus (" + (a.timer + Game.RATE - 1) / Game.RATE + ")";
            } else if (a.picking()) small = "Jemand sucht sich noch einen Spezialpfeil aus";
        } else if (v.slot < 0) small = "Du schaust zu. In der nächsten Runde bist du dabei, wenn ein Platz frei ist.";
        else if (a.fighters[v.slot].left) small = "In der nächsten Runde bist du wieder dabei.";
        else if (SystemClock.uptimeMillis() < tipUntil) small = tip;
        if (small == null) return;
        float mx = getWidth() / 2f, my = big == null ? 66 * dp : getHeight() * 0.36f, bigSize = 34 * dp;
        text.setTextSize(14 * dp);
        float half = text.measureText(small) / 2;
        if (big != null) {
            text.setTextSize(bigSize);
            bigSize *= Math.min(1, getWidth() * 0.7f / text.measureText(big));
            text.setTextSize(bigSize);
            half = Math.max(half, text.measureText(big) / 2);
        }
        if (choosing) half = Math.max(half, (Arena.KINDS - 1) * CHOICE * dp / 2);
        half += 20 * dp;
        paint.setColor(0xD914181C);
        c.drawRoundRect(mx - half, my - (big == null ? 20 : 66) * dp, mx + half, choosing ? choiceY() + 32 * dp : my + 10 * dp, 12 * dp, 12 * dp, paint);
        if (big != null) write(c, big, mx, my - 24 * dp, bigSize, a.phase == Game.END && a.winner >= 0 ? Figures.COLORS[a.winner] : 0xFFFFFFFF, Paint.Align.CENTER);
        write(c, small, mx, my, 14 * dp, 0xFFE8EDF1, Paint.Align.CENTER);
        for (int k = 1; k < Arena.KINDS && choosing; k++) {
            float kx = mx + (k - Arena.KINDS / 2f) * CHOICE * dp;
            if (a.fighters[v.slot].gift == k) {
                paint.setColor(0xFFFFFFFF);
                c.drawCircle(kx, choiceY(), 25 * dp, paint);
            }
            icon(c, k, kx, choiceY(), 21 * dp);
        }
    }

    private static String result(Session.View v, Arena a) {
        return a.winner < 0 || a.fighters[a.winner] == null ? "Unentschieden" : a.winner == v.slot ? "Du gewinnst!" : name(v, a, a.winner) + " gewinnt!";
    }

    // ---- Klaenge, Truemmer und Beschreibung ----

    private void react(Session.View v, Arena a) {
        Session.View old = before;
        before = v;
        Arena.Fighter f = v.slot < 0 ? null : a.fighters[v.slot];
        String d = "Kampf " + a.round + ", " + (v.absent != null ? "Pause, warte auf " + v.absent + ", " : "") + (a.phase == Game.COUNTDOWN ? "gleich geht es los"
                : a.phase == Game.END ? result(v, a) : a.alive() + " übrig") + (f == null ? ", du schaust zu" : f.alive ? ", du lebst, " + Arena.ammo(f) + " Pfeile" : ", du spukst") + (a.picks(v.slot) > 0 ? ", Spezialpfeil aussuchen" : "");
        if (!d.equals(described)) setContentDescription(described = d);
        if (old == null || !(old.world instanceof Arena) || old.world.game != a.game || old.world.round != a.round) {
            fresh = true;
            if (a.phase == Game.COUNTDOWN) tell("Rechts ziehen spannt den Bogen, loslassen schießt", 7000);
            return;
        }
        Arena o = (Arena) old.world;
        for (int i = 0; i < Arena.W * Arena.H; i++) // Truemmer, wo gerade etwas zerbrochen ist
            if (a.smashed(i) && !o.smashed(i) && Math.abs(Ground.delta(camX, i % Arena.W)) < 18) {
                int kind = a.ground().tile(i);
                burst(i % Arena.W + 0.5f, i / Arena.W + 0.5f, 5, kind == Ground.BRICK ? 0xFFA94D38 : kind == Ground.WOOD ? 0xFFB9854F : 0xFF845A38, 9);
            }
        boolean boom = false;
        for (Arena.Blast b : a.blasts) boom |= b.kind == 0 && b.age < 2 && (o.blasts.isEmpty() || o.blasts.get(o.blasts.size() - 1).age > 2);
        if (boom) sounds.play(Sounds.BOOM);
        else if (a.arrows.size() > o.arrows.size()) sounds.play(Sounds.SHOOT);
        else if (a.stuck.size() > o.stuck.size()) sounds.play(Sounds.LAY);
        if (a.phase == Game.COUNTDOWN && a.timer / Game.RATE != o.timer / Game.RATE) sounds.play(Sounds.BEEP);
        if (a.phase == Game.END && o.phase != Game.END && a.winner >= 0) sounds.play(Sounds.WIN);
        if (a.clock >= Arena.FLOOD_AT && o.clock < Arena.FLOOD_AT) tell("Die Flut steigt! Nach oben!", 3000);
        for (int s = 0; s < Game.SLOTS; s++) {
            Arena.Fighter n = a.fighters[s], q = o.fighters[s];
            if (n == null || q == null) continue;
            if (n.hearts < q.hearts) burst(n.x, n.y - 1, 10, Figures.COLORS[s], 7);
            else if (n.hearts > q.hearts && q.alive) burst(n.x, n.y - 1.6f, 5, 0xFFFF5C78, 4); // Herz zurueckbekommen
        }
        if (f == null || old.slot != v.slot || o.fighters[v.slot] == null) return;
        Arena.Fighter q = o.fighters[v.slot];
        if (f.hearts < q.hearts || f.stun > q.stun + 10 || f.ice > q.ice + 10) {
            sounds.play(Sounds.HIT);
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } else if (f.small > q.small + 10) sounds.play(Sounds.CONFUSED);
        else if (f.hearts > q.hearts || Arena.specials(f) > Arena.specials(q) || f.arrows > q.arrows || f.lights > q.lights) sounds.play(Sounds.PICKUP);
        if (f.stun > q.stun + 10) tell("Bewusstlos!", 1800);
        if (f.ice > q.ice + 10) tell("Eingefroren!", 1800);
        if (f.small > q.small + 10) tell("Geschrumpft! Du passt jetzt durch kleine Löcher", 2500);
        for (int k = 1; k < Arena.KINDS; k++) if (Arena.count(f, k) > Arena.count(q, k)) tell(NAMES[k] + ": " + USES[k], 3000);
        if (q.alive && f.spirit()) tell("Du bist ein Geist! Sammle 3 Lichter, dann lebst du wieder.", 5000);
        if (f.alive && !q.alive) {
            tell("Du lebst wieder!", 2500);
            sounds.play(Sounds.WIN);
        }
        if (f.alive && Arena.ammo(f) == 0 && Arena.ammo(q) > 0) tell("Keine Pfeile mehr: sammle neue oder schlag zu", 2500);
    }

    private void tell(String s, long time) {
        tip = s;
        tipUntil = SystemClock.uptimeMillis() + time;
    }
}
