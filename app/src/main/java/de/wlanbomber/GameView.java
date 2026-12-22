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

/** Zeichnet das Spielfeld und nimmt die Steuerung entgegen: links ziehen zum Laufen, rechts tippen fuer eine Bombe. */
@SuppressLint("ViewConstructor")
final class GameView extends View {
    static final int[] COLORS = {0xFFF4D35E, 0xFF4FA8F0, 0xFFEE6C9C, 0xFF7ED36B};
    private static final int[] SHADES = {0xFFC9A331, 0xFF2F7DBE, 0xFFBB4471, 0xFF52A043};

    private final Session session;
    private final Sounds sounds;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;
    private final float[] shownX = new float[World.SLOTS], shownY = new float[World.SLOTS];
    private final int[] shownId = new int[World.SLOTS];
    private long lastFrame;
    private float tile, left, top, insetLeft, insetRight;

    /** So lange wirkt die vorige Richtung nach einem Abbiegen nach, damit man frueh lenken kann. */
    private static final long EARLY = 700; // reicht bis zur uebernaechsten Spalte, dort ist spaetestens ein Gang
    /** Festes Steuerkreuz statt eines Knueppels, der unter dem Daumen entsteht. */
    private boolean pad = true;
    private float size = 1, padX, padY;
    private final Controls controls;
    private int stick = -1, direction, previous, keys;
    private long turned;
    private float detonateX, detonateY;
    private boolean canDetonate, choosing;
    private static final int GIFT = 52; // Abstand der Startitems
    private String tip = "";
    private long tipUntil;
    private float originX, originY, fingerX, fingerY;
    private long pressed;

    private Session.View before;
    private String described = "";

    GameView(Context c, Session session, Sounds sounds) {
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

    // ---- Steuerung ----

    @SuppressLint("ClickableViewAccessibility") // Steuerung ueber Tasten geht ebenfalls, siehe onKeyDown
    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                requestUnbufferedDispatch(e); // Bewegungen ohne Verzoegerung melden
                if (choosing) { // Startitem fuer die naechste Runde
                    int g = Math.round((e.getX(i) - getWidth() / 2f) / (GIFT * dp) + (World.GIFTS.length - 1) / 2f);
                    if (Math.abs(e.getY(i) - giftY()) < 30 * dp && g >= 0 && g < World.GIFTS.length) {
                        session.choose(g + 1);
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        break;
                    }
                }
                if (e.getX(i) >= getWidth() / 2f) {
                    if (canDetonate && Math.hypot(e.getX(i) - detonateX, e.getY(i) - detonateY) < 44 * dp) detonate();
                    else drop();
                }
                else if (stick < 0) {
                    stick = e.getPointerId(i);
                    originX = pad ? padX : e.getX(i);
                    originY = pad ? padY : e.getY(i);
                    drag(e.getX(i), e.getY(i)); // das Kreuz wirkt sofort, ohne Wischen
                }
                break;
            case MotionEvent.ACTION_MOVE:
                int s = e.findPointerIndex(stick);
                if (stick >= 0 && s >= 0) drag(e.getX(s), e.getY(s));
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(i) == stick) release();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                release();
                break;
            default:
        }
        return true;
    }

    private void drag(float x, float y) {
        fingerX = x;
        fingerY = y;
        float dx = x - originX, dy = y - originY, far = (float) Math.hypot(dx, dy), limit = 26 * dp * size;
        if (far < (pad ? 10 * size : 7) * dp) return;
        boolean wasHorizontal = direction == World.LEFT || direction == World.RIGHT;
        // Die bisherige Achse etwas bevorzugen, damit schraege Finger nicht flattern
        boolean horizontal = Math.abs(dx) * (wasHorizontal ? 1.25f : 1) > Math.abs(dy) * (wasHorizontal || direction == 0 ? 1 : 1.25f);
        int h = dx > 0 ? World.RIGHT : World.LEFT, v = dy > 0 ? World.DOWN : World.UP;
        // Bei schraegem Daumen ist die schwaechere Richtung der Ausweg, wenn die staerkere versperrt ist
        boolean slanted = Math.min(Math.abs(dx), Math.abs(dy)) > 0.4f * Math.max(Math.abs(dx), Math.abs(dy));
        turn(horizontal ? h : v, slanted ? horizontal ? v : h : World.NONE);
        if (!pad && far > limit) { // der Knueppel wandert mit, dadurch wirken Richtungswechsel sofort
            originX = x - dx / far * limit;
            originY = y - dy / far * limit;
        }
    }

    private void release() {
        stick = -1;
        turn(World.NONE, World.NONE);
    }

    private void turn(int dir, int second) {
        long now = SystemClock.uptimeMillis();
        if (dir != direction) {
            previous = direction;
            turned = now;
            direction = dir;
        }
        // Vor der Abzweigung schon gelenkt: bis dahin in der alten Richtung weiterlaufen
        if (second == World.NONE && now - turned < EARLY && previous != World.NONE && (previous - dir) % 2 != 0) second = previous;
        session.steer(dir, dir == World.NONE ? World.NONE : second);
    }

    private void detonate() {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        session.detonate();
    }

    private void drop() {
        pressed = SystemClock.uptimeMillis();
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        session.dropBomb();
    }

    private static int key(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_W: return World.UP;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_D: return World.RIGHT;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_S: return World.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_A: return World.LEFT;
            default: return World.NONE;
        }
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        int dir = key(code);
        if (dir != World.NONE) turn(keys = dir, World.NONE);
        else if (code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER) {
            if (e.getRepeatCount() == 0) drop();
        } else if (code == KeyEvent.KEYCODE_E || code == KeyEvent.KEYCODE_BUTTON_B) detonate();
        else return super.onKeyDown(code, e);
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        int dir = key(code);
        if (dir == World.NONE) return super.onKeyUp(code, e);
        if (dir == keys) turn(keys = World.NONE, World.NONE);
        return true;
    }

    void setControls(boolean pad, int percent) {
        this.pad = pad;
        size = percent / 100f;
    }

    /** Beim Wechsel zur Uebersicht: nichts bleibt gedrueckt. */
    void reset() {
        release();
        keys = World.NONE;
        before = null;
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
            insetLeft = insets.getDisplayCutout().getSafeInsetLeft();
            insetRight = insets.getDisplayCutout().getSafeInsetRight();
        }
        return insets;
    }

    // ---- Zeichnen ----

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        Session.View v = session.view;
        if (v == null) return; // die Uebersicht erscheint gleich
        World w = v.world;
        long now = SystemClock.uptimeMillis();
        float passed = Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        react(v);
        // Die Nachwirkung endet auch bei ruhig liegendem Daumen
        if (direction != World.NONE && now - turned >= EARLY && previous != World.NONE) {
            previous = World.NONE;
            if (stick >= 0) drag(fingerX, fingerY);
            else turn(direction, World.NONE);
        }

        // Das Feld macht einem grossen Steuerkreuz Platz, notfalls wird es etwas kleiner
        float radius = Math.min(controls.radius(pad, size), (getHeight() - 28 * dp) / 2);
        float sideLeft = insetLeft + Math.max(104 * dp, 2 * radius + 10 * dp), sideRight = insetRight + 104 * dp;
        tile = Math.min(getHeight() / (float) World.H, (getWidth() - sideLeft - sideRight) / World.W);
        float board = tile * World.W;
        left = Math.min(Math.max((getWidth() - board) / 2, sideLeft), getWidth() - sideRight - board);
        padX = (insetLeft + left) / 2;
        padY = getHeight() - Math.max(78 * dp, radius + 14 * dp);
        top = (getHeight() - tile * World.H) / 2;

        drawBoard(c, w, now);
        for (World.Bomb b : w.bombs) {
            float x = centreX(b.cell) + World.DX[b.dir] * tile * b.slide / World.SLIDE, y = centreY(b.cell) + World.DY[b.dir] * tile * b.slide / World.SLIDE;
            drawBomb(c, x, y, tile * (b.remote ? 0.36f : 0.36f + 0.05f * (float) Math.sin(b.fuse * 0.45)), !b.remote);
            if (!b.remote) continue;
            paint.setColor(COLORS[b.owner]);
            c.drawCircle(x, y, tile * 0.13f, paint);
            paint.setColor(now / 300 % 2 == 0 ? 0xFFFF4B33 : 0xFF5A1A12);
            c.drawCircle(x, y, tile * 0.08f, paint);
        }
        drawFire(c, w);
        drawPlayers(c, v, passed, now);
        drawSides(c, v, now);
        drawMessage(c, v);
        postInvalidateOnAnimation();
    }

    private float centreX(int cell) { return left + (cell % World.W + 0.5f) * tile; }
    private float centreY(int cell) { return top + (cell / World.W + 0.5f) * tile; }

    private void box(Canvas c, float x, float y, float margin, float radius, int color) {
        paint.setColor(color);
        c.drawRoundRect(x + margin * tile, y + margin * tile, x + (1 - margin) * tile, y + (1 - margin) * tile, radius * tile, radius * tile, paint);
    }

    private void drawBoard(Canvas c, World w, long now) {
        for (int i = 0; i < w.cells.length; i++) {
            int cx = i % World.W, cy = i / World.W;
            float x = left + cx * tile, y = top + cy * tile;
            int kind = w.cells[i];
            paint.setColor(kind == World.WALL ? 0xFF3D4854 : (cx + cy) % 2 == 0 ? 0xFF232C35 : 0xFF283340);
            c.drawRect(x, y, x + tile + 0.5f, y + tile + 0.5f, paint);
            if (kind == World.WALL) {
                box(c, x, y, 0.04f, 0.12f, 0xFF75838F);
                paint.setColor(0xFF5B6874);
                c.drawRoundRect(x + 0.04f * tile, y + 0.16f * tile, x + 0.96f * tile, y + 0.96f * tile, 0.12f * tile, 0.12f * tile, paint);
            } else if (kind == World.CRATE) crate(c, x, y, 0);
            else if (kind == World.BURNING) crate(c, x, y, 1 - w.fire[i] / (float) World.FIRE);
            else if (kind >= World.BOMBS) {
                float bob = (float) Math.sin(now / 200.0 + i) * 0.03f * tile;
                drawPrize(c, kind, x + tile / 2, y + tile / 2 + bob, tile * 0.38f);
            }
        }
    }

    /** gone: 0 = heil, 1 = verbrannt. */
    private void crate(Canvas c, float x, float y, float gone) {
        float m = 0.05f + gone * 0.35f;
        box(c, x, y, m, 0.08f, gone > 0 ? 0xFF6B3A1E : 0xFF8A5A30);
        box(c, x, y, m + 0.08f * (1 - gone), 0.04f, gone > 0 ? 0xFFE0702A : 0xFFBE8549);
        if (gone > 0) return;
        paint.setColor(0xFF8A5A30);
        c.drawRect(x + 0.12f * tile, y + 0.33f * tile, x + 0.88f * tile, y + 0.38f * tile, paint);
        c.drawRect(x + 0.12f * tile, y + 0.62f * tile, x + 0.88f * tile, y + 0.67f * tile, paint);
    }

    private void drawBomb(Canvas c, float x, float y, float r, boolean lit) {
        paint.setColor(0xFF0B0E11);
        c.drawCircle(x, y + r * 0.08f, r, paint);
        paint.setColor(0xFF39434D);
        c.drawCircle(x - r * 0.12f, y - r * 0.05f, r * 0.78f, paint);
        paint.setColor(0xFFDCE4EA);
        c.drawCircle(x - r * 0.38f, y - r * 0.35f, r * 0.17f, paint);
        stroke(0xFFC9A877, r * 0.16f);
        c.drawLine(x + r * 0.55f, y - r * 0.6f, x + r * 0.85f, y - r * 0.95f, paint);
        paint.setStyle(Paint.Style.FILL);
        if (!lit) return;
        float s = r * (0.22f + 0.12f * (float) Math.random());
        paint.setColor(0xFFFF8A2B);
        c.drawCircle(x + r * 0.88f, y - r, s * 1.5f, paint);
        paint.setColor(0xFFFFF1B0);
        c.drawCircle(x + r * 0.88f, y - r, s * 0.8f, paint);
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    private void drawPrize(Canvas c, int kind, float x, float y, float r) {
        paint.setColor(0xFFF3EFE6);
        c.drawRoundRect(x - r, y - r, x + r, y + r, r * 0.4f, r * 0.4f, paint);
        path.rewind();
        if (kind == World.BOMBS) {
            drawBomb(c, x - r * 0.08f, y + r * 0.12f, r * 0.55f, false);
        } else if (kind == World.RANGE) {
            for (int i = 0; i < 2; i++) {
                float s = r * (i == 0 ? 0.72f : 0.38f), y0 = y + r * (i == 0 ? 0 : 0.28f);
                path.rewind();
                path.moveTo(x, y0 - s);
                path.cubicTo(x + s * 0.3f, y0 - s * 0.3f, x + s, y0, x + s * 0.65f, y0 + s * 0.65f);
                path.cubicTo(x + s * 0.4f, y0 + s, x - s * 0.4f, y0 + s, x - s * 0.65f, y0 + s * 0.65f);
                path.cubicTo(x - s, y0, x - s * 0.2f, y0 - s * 0.1f, x, y0 - s);
                paint.setColor(i == 0 ? 0xFFE2561F : 0xFFFFC23C);
                c.drawPath(path, paint);
            }
        } else if (kind == World.SPEED) {
            for (int i = 0; i < 2; i++) {
                float x0 = x + r * (i == 0 ? -0.5f : 0.05f);
                path.moveTo(x0, y - r * 0.5f);
                path.lineTo(x0 + r * 0.48f, y);
                path.lineTo(x0, y + r * 0.5f);
            }
            stroke(0xFF1F7FCB, r * 0.24f);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (kind == World.REMOTE) { // Fernbedienung
            stroke(0xFF39434D, r * 0.12f);
            c.drawLine(x, y - r * 0.4f, x + r * 0.25f, y - r * 0.8f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF39434D);
            c.drawRoundRect(x - r * 0.42f, y - r * 0.45f, x + r * 0.42f, y + r * 0.78f, r * 0.15f, r * 0.15f, paint);
            paint.setColor(0xFFFF4B33);
            c.drawCircle(x, y + r * 0.1f, r * 0.24f, paint);
        } else if (kind == World.GHOST) {
            path.moveTo(x - r * 0.55f, y + r * 0.7f);
            path.lineTo(x - r * 0.55f, y - r * 0.1f);
            path.cubicTo(x - r * 0.55f, y - r * 0.9f, x + r * 0.55f, y - r * 0.9f, x + r * 0.55f, y - r * 0.1f);
            path.lineTo(x + r * 0.55f, y + r * 0.7f);
            path.lineTo(x + r * 0.28f, y + r * 0.45f);
            path.lineTo(x, y + r * 0.7f);
            path.lineTo(x - r * 0.28f, y + r * 0.45f);
            path.close();
            paint.setColor(0xFF7C6BD6);
            c.drawPath(path, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(x - r * 0.2f, y - r * 0.12f, r * 0.12f, paint);
            c.drawCircle(x + r * 0.2f, y - r * 0.12f, r * 0.12f, paint);
        } else if (kind == World.SWAP) { // zwei Pfeile gegeneinander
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
        } else if (kind == World.KICK) { // Bombe mit Schweif
            stroke(0xFF1F9AA3, r * 0.16f);
            for (int i = -1; i <= 1; i++) c.drawLine(x - r * 0.72f, y + i * r * 0.32f, x - r * (i == 0 ? 0.3f : 0.2f), y + i * r * 0.32f, paint);
            paint.setStyle(Paint.Style.FILL);
            drawBomb(c, x + r * 0.28f, y + r * 0.05f, r * 0.42f, false);
        } else if (kind == World.REVIVE) { // Herz
            float beat = r * (0.92f + 0.08f * (float) Math.sin(SystemClock.uptimeMillis() / 140.0));
            path.moveTo(x, y + beat * 0.72f);
            path.cubicTo(x - beat * 1.25f, y - beat * 0.1f, x - beat * 0.6f, y - beat * 1.05f, x, y - beat * 0.32f);
            path.cubicTo(x + beat * 0.6f, y - beat * 1.05f, x + beat * 1.25f, y - beat * 0.1f, x, y + beat * 0.72f);
            path.close();
            paint.setColor(0xFFE23B4E);
            c.drawPath(path, paint);
        } else if (kind == World.CONFUSE) {
            write(c, "?", x, y + r * 0.62f, r * 1.7f, 0xFFD9730D, Paint.Align.CENTER);
        } else {
            path.moveTo(x, y - r * 0.7f);
            path.lineTo(x + r * 0.6f, y - r * 0.45f);
            path.cubicTo(x + r * 0.6f, y + r * 0.3f, x + r * 0.3f, y + r * 0.6f, x, y + r * 0.75f);
            path.cubicTo(x - r * 0.3f, y + r * 0.6f, x - r * 0.6f, y + r * 0.3f, x - r * 0.6f, y - r * 0.45f);
            path.close();
            paint.setColor(0xFF2E9E6B);
            c.drawPath(path, paint);
        }
    }

    private void drawFire(Canvas c, World w) {
        int[] colors = {0xFFE2561F, 0xFFFFA22E, 0xFFFFF1B0};
        for (int layer = 0; layer < 3; layer++) {
            paint.setColor(colors[layer]);
            for (int i = 0; i < w.fire.length; i++) {
                if (w.fire[i] == 0 || w.cells[i] == World.BURNING) continue;
                float heat = Math.min(1, w.fire[i] / (World.FIRE * 0.6f));
                float r = tile * (0.46f - layer * 0.14f) * heat * (0.94f + 0.06f * (float) Math.random());
                float x = centreX(i), y = centreY(i);
                c.drawCircle(x, y, r, paint);
                for (int d = World.UP; d <= World.LEFT; d++) { // mit benachbarten Flammen verbinden
                    int n = i + World.DX[d] + World.DY[d] * World.W;
                    if (w.fire[n] == 0) continue;
                    float x2 = x + World.DX[d] * tile / 2, y2 = y + World.DY[d] * tile / 2, half = r * 0.86f;
                    if (World.DX[d] != 0) c.drawRect(Math.min(x, x2), y - half, Math.max(x, x2), y + half, paint);
                    else c.drawRect(x - half, Math.min(y, y2), x + half, Math.max(y, y2), paint);
                }
            }
        }
    }

    private void drawPlayers(Canvas c, Session.View v, float passed, long now) {
        float follow = 1 - (float) Math.exp(-passed * 26);
        for (int s = 0; s < World.SLOTS; s++) {
            World.Player p = v.world.players[s];
            if (p == null) continue;
            float dx = p.x - shownX[s], dy = p.y - shownY[s];
            boolean jump = shownId[s] != p.id || Math.abs(dx) + Math.abs(dy) > 2 * World.UNIT;
            shownId[s] = p.id;
            shownX[s] += jump ? dx : dx * follow;
            shownY[s] += jump ? dy : dy * follow;
            if (p.left) continue;
            if (p.spirit()) {
                spirit(c, s, left + shownX[s] / World.UNIT * tile, top + shownY[s] / World.UNIT * tile
                        + (float) Math.sin(now / 260.0 + s) * tile * 0.06f, tile * 0.4f, p.dir, s == v.slot ? 215 : 120);
                continue;
            }
            if (p.invulnerable > 0 && now / 90 % 2 == 0) continue; // blinkt nach einem Treffer
            float x = left + shownX[s] / World.UNIT * tile, y = top + shownY[s] / World.UNIT * tile;
            boolean walking = Math.abs(dx) + Math.abs(dy) > 6;
            // Als Geist durchscheinend; kurz vor dem Ende flackert es
            boolean inWall = v.world.cells[p.cell()] >= World.WALL && v.world.cells[p.cell()] <= World.BURNING;
            boolean faded = p.ghost > 0 && (p.talent != World.PHASER || p.ghost > World.PHASE_TIME || inWall);
            if (p.talent == World.RUNNER && walking) // Nachbilder
                for (int i = 2; i > 0; i--) {
                    float bx = x - World.DX[p.dir] * tile * 0.3f * i, by = y - World.DY[p.dir] * tile * 0.3f * i;
                    int trail = c.saveLayerAlpha(bx - tile, by - tile, bx + tile, by + tile, 100 - i * 30);
                    figure(c, s, bx, by, tile * 0.4f, p.dir, 0, p.gloomy());
                    c.restoreToCount(trail);
                }
            int layer = faded ? c.saveLayerAlpha(x - tile, y - tile, x + tile, y + tile, p.ghost < 45 && now / 120 % 2 == 0 ? 220 : 120) : -1;
            figure(c, s, x, y, tile * 0.42f, p.dir, walking ? (float) Math.sin(now / 55.0) : 0, p.gloomy());
            outfit(c, p.talent, x, y, tile * 0.42f, p.dir, now);
            if (p.gloomy()) misery(c, x, y, tile * 0.42f, p.dir, now);
            if (layer >= 0) c.restoreToCount(layer);
            if (p.confused > 0) write(c, "?", x + (float) Math.sin(now / 150.0) * tile * 0.25f, y - tile * 0.45f, tile * 0.55f, 0xFFFFB454, Paint.Align.CENTER);
            if (p.shield) {
                stroke(0xCC63E6A8, tile * 0.06f);
                c.drawCircle(x, y, tile * 0.52f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            if (s == v.slot && v.world.phase == World.COUNTDOWN) { // zeigt, wer man ist
                float tip = y - tile * (0.75f + 0.1f * (float) Math.sin(now / 130.0));
                path.rewind();
                path.moveTo(x, tip);
                path.lineTo(x - tile * 0.25f, tip - tile * 0.32f);
                path.lineTo(x + tile * 0.25f, tip - tile * 0.32f);
                path.close();
                paint.setColor(0xFFFFFFFF);
                c.drawPath(path, paint);
            }
        }
    }

    /** Vier Tierchen, die sich auch ohne Farbe an den Ohren unterscheiden. */
    private void figure(Canvas c, int slot, float x, float y, float r, int dir, float step, boolean gloomy) {
        int body = gloomy ? dull(COLORS[slot]) : COLORS[slot], shade = gloomy ? dull(SHADES[slot]) : SHADES[slot];
        paint.setColor(0x55000000);
        c.drawOval(x - r * 0.8f, y + r * 0.7f, x + r * 0.8f, y + r * 1.1f, paint);
        paint.setColor(shade);
        c.drawCircle(x - r * 0.4f, y + r * (0.82f - 0.16f * Math.max(0, step)), r * 0.28f, paint);
        c.drawCircle(x + r * 0.4f, y + r * (0.82f - 0.16f * Math.max(0, -step)), r * 0.28f, paint);
        y -= Math.abs(step) * r * 0.06f;
        for (int e = -1; e <= 1; e += 2) {
            path.rewind();
            switch (slot) {
                case 0: // runde Ohren
                    c.drawCircle(x + e * r * 0.62f, y - r * 0.68f, r * 0.34f, paint);
                    break;
                case 1: // spitze Ohren
                    path.moveTo(x + e * r * 0.15f, y - r * 0.6f);
                    path.lineTo(x + e * r * 0.75f, y - r * 1.2f);
                    path.lineTo(x + e * r * 0.85f, y - r * 0.2f);
                    path.close();
                    c.drawPath(path, paint);
                    break;
                case 2: // lange Ohren
                    c.drawOval(x + e * r * 0.36f - r * 0.2f, y - r * 1.35f, x + e * r * 0.36f + r * 0.2f, y - r * 0.3f, paint);
                    break;
                default: // Stielaugen einer Schnecke
                    stroke(shade, r * 0.16f);
                    c.drawLine(x + e * r * 0.3f, y - r * 0.5f, x + e * r * 0.5f, y - r * 1.1f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(x + e * r * 0.5f, y - r * 1.12f, r * 0.18f, paint);
            }
        }
        c.drawRoundRect(x - r * 0.85f, y - r * 0.8f, x + r * 0.85f, y + r * 0.8f, r * 0.7f, r * 0.7f, paint);
        paint.setColor(body);
        c.drawRoundRect(x - r * 0.85f, y - r * 0.8f, x + r * 0.85f, y + r * 0.62f, r * 0.7f, r * 0.7f, paint);
        if (dir == World.UP) return; // von hinten
        float look = dir == World.RIGHT ? 0.28f : dir == World.LEFT ? -0.28f : 0;
        if (gloomy) look *= 0.6f;
        for (int e = -1; e <= 1; e += 2) {
            float ex = x + r * (e * 0.32f + look), ey = y - r * 0.12f;
            paint.setColor(0xFFFFFFFF);
            c.drawOval(ex - r * 0.22f, ey - r * 0.29f, ex + r * 0.22f, ey + r * 0.29f, paint);
            paint.setColor(0xFF14181C);
            c.drawCircle(ex + r * look * 0.3f, ey + r * (gloomy ? 0.14f : 0.05f), r * 0.13f, paint);
            if (!gloomy) continue;
            paint.setColor(body); // haengende Lider
            path.rewind();
            path.moveTo(ex - r * 0.26f, ey - r * 0.34f);
            path.lineTo(ex + r * 0.26f, ey - r * 0.34f);
            path.lineTo(ex + r * 0.26f, ey + r * (e > 0 ? 0.08f : -0.12f));
            path.lineTo(ex - r * 0.26f, ey + r * (e > 0 ? -0.12f : 0.08f));
            path.close();
            c.drawPath(path, paint);
        }
        if (!gloomy) return;
        path.rewind(); // Mundwinkel nach unten
        path.moveTo(x + r * (look - 0.22f), y + r * 0.5f);
        path.cubicTo(x + r * (look - 0.12f), y + r * 0.28f, x + r * (look + 0.12f), y + r * 0.28f, x + r * (look + 0.22f), y + r * 0.5f);
        stroke(0xFF14181C, r * 0.09f);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Farbe mit Grau gemischt. */
    private static int dull(int color) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | ((color >> shift & 0xFF) * 5 + 0x78 * 5) / 10;
        return out;
    }

    /** Eigene kleine Regenwolke und ein Pflaster fuer alle, die gerade nur verlieren. */
    private void misery(Canvas c, float x, float y, float r, int dir, long now) {
        float drift = (float) Math.sin(now / 500.0) * r * 0.12f, cy = y - r * 1.45f;
        paint.setColor(0xFF6FB7E8);
        for (int i = 0; i < 3; i++) {
            float fall = (now / 6 + i * 37) % 100 / 100f;
            float dx = x + drift + (i - 1) * r * 0.42f;
            c.drawOval(dx - r * 0.05f, cy + r * (0.2f + fall * 0.8f), dx + r * 0.05f, cy + r * (0.38f + fall * 0.8f), paint);
        }
        paint.setColor(0xFF9AA7B2);
        c.drawCircle(x + drift - r * 0.42f, cy + r * 0.06f, r * 0.28f, paint);
        c.drawCircle(x + drift + r * 0.42f, cy + r * 0.06f, r * 0.26f, paint);
        c.drawCircle(x + drift, cy - r * 0.08f, r * 0.38f, paint);
        c.drawRoundRect(x + drift - r * 0.68f, cy + r * 0.02f, x + drift + r * 0.66f, cy + r * 0.32f, r * 0.15f, r * 0.15f, paint);
        if (dir == World.UP) return;
        stroke(0xFFF0CFA0, r * 0.17f);
        c.drawLine(x - r * 0.62f, y + r * 0.2f, x - r * 0.38f, y + r * 0.36f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Eigene Ausstattung der besonderen Figuren; die Farbe des Spielers bleibt erkennbar. */
    private void outfit(Canvas c, int talent, float x, float y, float r, int dir, long now) {
        float look = dir == World.RIGHT ? 0.28f : dir == World.LEFT ? -0.28f : 0;
        if (talent == World.TINKERER) { // Tueftler: Schutzbrille auf der Stirn, Antenne, Werkzeuggurt
            stroke(0xFFC08A3E, r * 0.12f);
            c.drawLine(x, y - r * 0.75f, x, y - r * 1.3f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(now / 350 % 2 == 0 ? 0xFFFF4B33 : 0xFF7A2A20);
            c.drawCircle(x, y - r * 1.35f, r * 0.15f, paint);
            paint.setColor(0xFF6B4A26);
            c.drawRect(x - r * 0.84f, y - r * 0.62f, x + r * 0.84f, y - r * 0.46f, paint);
            c.drawRect(x - r * 0.84f, y + r * 0.3f, x + r * 0.84f, y + r * 0.46f, paint);
            paint.setColor(0xFFE0B458);
            c.drawRect(x - r * 0.12f + look * r, y + r * 0.27f, x + r * 0.12f + look * r, y + r * 0.49f, paint);
            for (int e = -1; e <= 1 && dir != World.UP; e += 2) {
                float ex = x + r * (e * 0.3f + look);
                paint.setColor(0xFFC08A3E);
                c.drawCircle(ex, y - r * 0.55f, r * 0.27f, paint);
                paint.setColor(0xFF7FE0D8);
                c.drawCircle(ex, y - r * 0.55f, r * 0.18f, paint);
            }
        } else if (talent == World.PHASER) { // Schimmerwesen: leuchtender Umriss und kreisende Funken
            float pulse = 0.5f + 0.5f * (float) Math.sin(now / 220.0);
            stroke(0x669FF3FF, r * (0.1f + 0.08f * pulse));
            c.drawRoundRect(x - r * 1.02f, y - r * 0.97f, x + r * 1.02f, y + r * 1.02f, r * 0.85f, r * 0.85f, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 3; i++) {
                double a = now / 420.0 + i * Math.PI * 2 / 3;
                paint.setColor(0xFFDFFBFF);
                c.drawCircle(x + (float) Math.cos(a) * r * 1.2f, y + (float) Math.sin(a) * r * 1.05f, r * (0.08f + 0.05f * pulse), paint);
            }
        } else if (talent == World.RUNNER) { // Laeufer: Stirnband mit flatternden Enden und Turnschuhe
            paint.setColor(0xFF2FB9A5);
            c.drawRect(x - r * 0.84f, y - r * 0.6f, x + r * 0.84f, y - r * 0.38f, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawRect(x - r * 0.84f, y - r * 0.52f, x + r * 0.84f, y - r * 0.46f, paint);
            float back = dir == World.RIGHT ? -1 : 1, wave = (float) Math.sin(now / 90.0) * r * 0.12f;
            stroke(0xFF2FB9A5, r * 0.13f);
            c.drawLine(x + back * r * 0.8f, y - r * 0.5f, x + back * r * 1.3f, y - r * 0.65f + wave, paint);
            c.drawLine(x + back * r * 0.8f, y - r * 0.48f, x + back * r * 1.25f, y - r * 0.3f - wave, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int e = -1; e <= 1; e += 2) {
                paint.setColor(0xFF2FB9A5);
                c.drawOval(x + e * r * 0.42f - r * 0.34f, y + r * 0.68f, x + e * r * 0.42f + r * 0.34f, y + r * 1.08f, paint);
                paint.setColor(0xFFFFFFFF);
                c.drawRect(x + e * r * 0.42f - r * 0.3f, y + r * 0.97f, x + e * r * 0.42f + r * 0.3f, y + r * 1.08f, paint);
            }
        }
    }

    /** Ausgeschiedene schweben als Gespenst in ihrer Farbe weiter. */
    private void spirit(Canvas c, int slot, float x, float y, float r, int dir, int alpha) {
        int layer = c.saveLayerAlpha(x - r * 1.5f, y - r * 1.5f, x + r * 1.5f, y + r * 1.5f, alpha);
        for (int i = 0; i < 2; i++) { // heller Rand, darin die Farbe des Spielers
            float s = r * (i == 0 ? 1 : 0.82f);
            path.rewind();
            path.moveTo(x - s * 0.8f, y + s);
            path.lineTo(x - s * 0.8f, y - s * 0.1f);
            path.cubicTo(x - s * 0.8f, y - s * 1.25f, x + s * 0.8f, y - s * 1.25f, x + s * 0.8f, y - s * 0.1f);
            path.lineTo(x + s * 0.8f, y + s);
            path.lineTo(x + s * 0.4f, y + s * 0.65f);
            path.lineTo(x, y + s);
            path.lineTo(x - s * 0.4f, y + s * 0.65f);
            path.close();
            paint.setColor(i == 0 ? 0xFFFFFFFF : COLORS[slot]);
            c.drawPath(path, paint);
        }
        float look = dir == World.RIGHT ? 0.18f : dir == World.LEFT ? -0.18f : 0, up = dir == World.UP ? 0.15f : 0;
        paint.setColor(0xFF14181C);
        for (int e = -1; e <= 1; e += 2)
            c.drawOval(x + r * (e * 0.27f + look - 0.12f), y - r * (0.4f + up), x + r * (e * 0.27f + look + 0.12f), y - r * (0.02f + up), paint);
        c.restoreToCount(layer);
    }

    // ---- Raender: Stand und Bedienung ----

    private void write(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
        c.drawText(s, x, y, text);
    }

    private String fit(String s, float size, float width) {
        text.setTextSize(size);
        int n = text.breakText(s, true, width, null);
        return n >= s.length() ? s : s.substring(0, Math.max(1, n - 1)) + "…";
    }

    private void drawSides(Canvas c, Session.View v, long now) {
        World w = v.world;
        float x = insetLeft + 12 * dp, y = 78 * dp; // darueber liegt die Menuetaste
        int seconds = (w.timer + World.RATE - 1) / World.RATE;
        boolean closing = w.phase == World.PLAY && w.timer == 0;
        String clock = w.phase == World.COUNTDOWN ? "2:00" : w.phase == World.END ? "" : closing ? "Eng!" : seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
        write(c, clock, x, y, 20 * dp, closing || w.phase == World.PLAY && seconds <= 15 ? 0xFFFF7A5C : 0xFFE8EDF1, Paint.Align.LEFT);
        for (int s = 0; s < World.SLOTS; s++) {
            World.Player p = w.players[s];
            if (p == null) continue;
            y += 26 * dp;
            int alpha = p.alive ? 0xFF000000 : 0x55000000;
            paint.setColor(COLORS[s] & 0xFFFFFF | alpha);
            c.drawCircle(x + 6 * dp, y - 5 * dp, 6 * dp, paint);
            String name = s == v.slot ? "Du" : v.names[s] == null ? "Gerät" : v.names[s];
            write(c, fit(name, 13 * dp, left - x - 40 * dp), x + 18 * dp, y, 13 * dp, 0xE8EDF1 | alpha, Paint.Align.LEFT);
            write(c, String.valueOf(p.wins), left - 8 * dp, y, 13 * dp, 0xF2A33A | alpha, Paint.Align.RIGHT);
        }
        float right = left + tile * World.W, middle = (right + getWidth() - insetRight) / 2;
        if (v.slot < 0) return;
        World.Player me = w.players[v.slot];
        boolean alive = me.alive;
        int[] kinds = {World.BOMBS, World.RANGE, World.SPEED, World.SHIELD}, values = {me.bombs, me.range, me.speed, me.shield ? 1 : 0};
        for (int i = 0; i < 4 && alive; i++) stock(c, i, middle, kinds[i], String.valueOf(values[i]));
        int place = 4;
        if (me.kick) stock(c, place++, middle, World.KICK, "");
        if (me.remotes > 0) stock(c, place++, middle, World.REMOTE, me.talent == World.TINKERER ? "∞" : String.valueOf(me.remotes));
        if (me.ghost > 0 && (me.talent != World.PHASER || me.ghost != World.PHASE_TIME)) stock(c, place++, middle, World.GHOST, me.ghost / World.RATE + 1 + "s");
        if (me.confused > 0) stock(c, place, middle, World.CONFUSE, me.confused / World.RATE + 1 + "s");
        // Steuerknueppel und Bombentaste
        float homeY = getHeight() - 78 * dp;
        boolean held = stick >= 0;
        if (pad) controls.drawPad(c, padX, padY, Math.min(controls.radius(true, size), (getHeight() - 28 * dp) / 2), direction);
        else controls.drawStick(c, held ? originX : padX, held ? originY : padY, size, held ? fingerX - originX : 0, held ? fingerY - originY : 0);
        canDetonate = false;
        if (!alive) return; // Gespenster legen keine Bomben
        boolean down = now - pressed < 130;
        paint.setColor(down ? 0xFFFFC46B : 0xFFF2A33A);
        c.drawCircle(middle, homeY, (down ? 37 : 41) * dp, paint);
        drawBomb(c, middle - 2 * dp, homeY + 3 * dp, 19 * dp, false);
        // Zuendtaste, solange eigene Bomben mit Fernzuender liegen
        for (World.Bomb b : w.bombs) canDetonate |= b.remote && b.owner == v.slot;
        if (!canDetonate) return;
        detonateX = middle;
        detonateY = homeY - 82 * dp;
        paint.setColor(0xFFE0402A);
        c.drawCircle(detonateX, detonateY, 32 * dp, paint);
        write(c, "Zünden", detonateX, detonateY + 5 * dp, 13 * dp, 0xFFFFFFFF, Paint.Align.CENTER);
    }

    /** Ein Feld in der Uebersicht der eigenen Verbesserungen, zwei je Zeile. */
    private void stock(Canvas c, int place, float middle, int kind, String value) {
        float x = middle + (place % 2 == 0 ? -34 : 10) * dp, y = (20 + place / 2 * 28) * dp;
        drawPrize(c, kind, x, y, 10 * dp);
        write(c, value, x + 15 * dp, y + 5 * dp, 13 * dp, 0xFFE8EDF1, Paint.Align.LEFT);
    }

    private float giftY() { return getHeight() * 0.64f; }

    private static String title(int kind) {
        switch (kind) {
            case World.BOMBS: return "einer Bombe mehr";
            case World.RANGE: return "mehr Reichweite";
            case World.SPEED: return "mehr Tempo";
            case World.SHIELD: return "Schild";
            case World.REMOTE: return "3 Fernzündern";
            default: return "Bomben-Kick";
        }
    }

    private static String gifts(World.Player p) { return title(p.gift) + (p.gift2 == 0 ? "" : " und " + title(p.gift2)); }

    private void drawMessage(Canvas c, Session.View v) {
        choosing = false;
        World w = v.world;
        String big = null, small = null;
        if (v.absent != null) {
            big = "Pause";
            small = "Warte auf " + v.absent + " …" + (v.canGoOn ? "" : " Beenden über „Menü“.");
        } else if (w.hold > 0) {
            big = String.valueOf((w.hold + World.RATE - 1) / World.RATE);
            small = "Alle wieder da, gleich geht es weiter";
        }
        else if (w.phase == World.COUNTDOWN) {
            big = String.valueOf((w.timer + World.RATE - 1) / World.RATE);
            small = "Runde " + w.round;
            if (v.slot >= 0 && w.players[v.slot].gift != 0) small += ": Du startest mit " + gifts(w.players[v.slot]);
        } else if (w.phase == World.END) {
            big = result(v);
            small = "Gleich geht es weiter";
            int picks = w.picks(v.slot);
            choosing = picks > 0;
            if (choosing) {
                World.Player me = w.players[v.slot];
                small = me.gift != 0 && (picks == 1 || me.gift2 != 0) ? "Du startest mit " + gifts(me)
                        : picks == 1 ? "Such dir etwas für die nächste Runde aus"
                        : me.gift == 0 ? me.losses + "-mal in Folge verloren: Such dir zwei Items aus" : "Noch ein Item";
            } else if (w.picking()) small = "Die anderen suchen sich Startitems aus";
        } else if (v.slot < 0) small = "Du schaust zu. In der nächsten Runde bist du dabei, wenn ein Platz frei ist.";
        else if (w.players[v.slot].left) small = "In der nächsten Runde bist du wieder dabei.";
        else if (SystemClock.uptimeMillis() < tipUntil) small = tip;
        if (small == null) return;
        float x = getWidth() / 2f, bigSize = 34 * dp, smallSize = 14 * dp;
        text.setTextSize(smallSize);
        float half = text.measureText(small) / 2;
        if (big != null) {
            text.setTextSize(bigSize);
            bigSize *= Math.min(1, (tile * World.W - 40 * dp) / text.measureText(big)); // lange Namen einpassen
            text.setTextSize(bigSize);
            half = Math.max(half, text.measureText(big) / 2);
        }
        if (choosing) half = Math.max(half, World.GIFTS.length * GIFT * dp / 2);
        half += 20 * dp;
        float y = big == null ? top + tile * World.H - 14 * dp : choosing ? giftY() - 38 * dp : getHeight() / 2f + 26 * dp;
        paint.setColor(0xD914181C);
        c.drawRoundRect(x - half, y - (big == null ? 20 : 72) * dp, x + half, choosing ? giftY() + 32 * dp : y + 10 * dp, 12 * dp, 12 * dp, paint);
        for (int i = 0; i < World.GIFTS.length && choosing; i++) {
            float gx = x + (i - (World.GIFTS.length - 1) / 2f) * GIFT * dp, gy = giftY();
            if (World.GIFTS[i] == w.players[v.slot].gift || World.GIFTS[i] == w.players[v.slot].gift2) {
                paint.setColor(0xFFF2A33A);
                c.drawRoundRect(gx - 25 * dp, gy - 25 * dp, gx + 25 * dp, gy + 25 * dp, 11 * dp, 11 * dp, paint);
            }
            drawPrize(c, World.GIFTS[i], gx, gy, 21 * dp);
        }
        if (big != null) write(c, big, x, y - 28 * dp, bigSize, w.winner >= 0 ? COLORS[w.winner] : 0xFFFFFFFF, Paint.Align.CENTER);
        write(c, small, x, y, smallSize, 0xFFE8EDF1, Paint.Align.CENTER);
    }

    private static String result(Session.View v) {
        int s = v.world.winner;
        return s < 0 ? "Unentschieden" : s == v.slot ? "Du gewinnst!" : (v.names[s] == null ? "Gerät" : v.names[s]) + " gewinnt!";
    }

    // ---- Klaenge und Beschreibung ----

    private void react(Session.View v) {
        if (v == before) return;
        World w = v.world;
        Session.View old = before;
        before = v;
        String d = "Runde " + w.round + ", " + (v.absent != null ? "Pause, warte auf " + v.absent + ", " : "") + (w.phase == World.COUNTDOWN ? "gleich geht es los" : w.phase == World.END ? result(v) + (w.picks(v.slot) == 0 ? "" : w.players[v.slot].gift == 0 ? " Startitem aussuchen" : " Startitem gewählt")
                : w.alive() + " übrig") + (v.slot < 0 ? ", du schaust zu" : w.players[v.slot].alive ? ", du lebst" : ", du spukst");
        if (!d.equals(described)) setContentDescription(described = d);
        if (old == null || old.world.game != w.game || old.world.round != w.round) return;
        World o = old.world;
        for (int i = 0; i < w.fire.length; i++)
            if (w.fire[i] > o.fire[i] + 3) {
                sounds.play(Sounds.BOOM);
                break;
            }
        for (World.Bomb b : w.bombs)
            if (w.bombs.size() > o.bombs.size() && o.bombAt(b.cell) == null) {
                sounds.play(Sounds.LAY);
                break;
            }
        if (w.phase == World.COUNTDOWN && w.timer / World.RATE != o.timer / World.RATE) sounds.play(Sounds.BEEP);
        if (w.phase == World.END && o.phase != World.END && w.winner >= 0) sounds.play(Sounds.WIN);
        if (v.slot < 0 || old.slot != v.slot) return;
        World.Player p = w.players[v.slot], q = o.players[v.slot];
        // Abgebogen: Die alte Richtung hat ausgedient
        if (direction == World.UP || direction == World.DOWN ? p.y != q.y : p.x != q.x) turned = 0;
        String got = p.remotes > q.remotes ? "Fernzünder: Die nächsten 3 Bomben zündest du selbst"
                : p.ghost > q.ghost && p.ghost > World.PHASE_TIME ? "Wandläufer: 6 Sekunden durch Wände und Kisten laufen"
                : p.kick && !q.kick ? "Kick: Lauf gegen eine Bombe, dann rollt sie weg"
                : p.confused > q.confused ? "Verwirrt! Deine Steuerung ist vertauscht"
                : Math.abs(p.x - q.x) + Math.abs(p.y - q.y) > 2 * World.UNIT && q.ghost == 0 && p.alive ? "Platztausch!" : null;
        boolean heart = false;
        for (int i = 0; i < w.cells.length; i++) heart |= w.cells[i] == World.REVIVE && o.cells[i] != World.REVIVE;
        if (p.alive && q.spirit()) {
            tip = "Du lebst wieder!";
            tipUntil = SystemClock.uptimeMillis() + 2500;
            sounds.play(Sounds.WIN);
        } else if (heart && w.phase == World.PLAY) {
            tip = p.alive ? "Ein Herz! Nimm es weg, sonst holt es sich ein Geist." : "Ein Herz! Hol es dir, dann lebst du wieder.";
            tipUntil = SystemClock.uptimeMillis() + 3000;
            sounds.play(Sounds.BEEP);
        } else if (q.alive && p.spirit() && w.phase == World.PLAY) {
            tip = "Erwischt! Als Geist läufst du durch Wände und kickst Bomben.";
            tipUntil = SystemClock.uptimeMillis() + 4000;
        } else if (got != null) {
            tip = got;
            tipUntil = SystemClock.uptimeMillis() + 2500;
            sounds.play(p.confused > q.confused ? Sounds.CONFUSED : Sounds.PICKUP);
        } else if (p.bombs > q.bombs || p.range > q.range || p.speed > q.speed || p.shield && !q.shield) sounds.play(Sounds.PICKUP);
        for (int s = 0; s < World.SLOTS && got == null; s++) // selbst andere verwirrt
            if (s != v.slot && w.players[s] != null && o.players[s] != null && w.players[s].confused > o.players[s].confused && p.confused <= q.confused) {
                tip = "Verwirrung!";
                tipUntil = SystemClock.uptimeMillis() + 1500;
                sounds.play(Sounds.CONFUSED);
                break;
            }
        if (q.alive && !p.alive || q.shield && !p.shield) { // getroffen
            sounds.play(Sounds.HIT);
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
    }
}
