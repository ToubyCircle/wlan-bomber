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

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Die Malpost: Blatt mit Farben zum Malen, Bild mit eigener Tastatur zum Raten (die des Handys wuerde im Querformat das Bild verdecken und Woerter
 * vorschlagen) und am Schluss die Geschichte jedes Begriffs.
 */
@SuppressLint("ViewConstructor")
final class SketchView extends View {
    /** Zu den Nummern in Ink; die zweite ist Weiss und dient als Radierer. */
    private static final int[] COLORS = {0xFF1E2226, 0xFFFFFFFF, 0xFF8C959D, 0xFF7A4A28, 0xFFF6C79E, 0xFFE0382E, 0xFFF58A1F, 0xFFFFD21F, 0xFF7CCB3F, 0xFF22803C,
            0xFF6EC6F5, 0xFF2367C9, 0xFF7C3FB8, 0xFFF277B5, 0xFF18A79B};
    private static final String[] KEYS = {"QWERTZUIOPÜ", "ASDFGHJKLÖÄ", "YXCVBNMß-"};
    private static final int WIDTH = 20, UNDO = 30, CLEAR = 31, DONE = 32, TURN = 33, KEY = 100;
    private static final int DESK = 0xFF24313C, PAPER = 0xFFFFFFFF, PANEL = 0xFF14181C, BUTTON = 0xFF3A4A57, TEXT = 0xFFE8EDF1, DIM = 0xFFA9B6C0, ACCENT = 0xFFF2A33A, GREEN = 0xFF3FA34D;

    private final Session session;
    private final Sounds sounds;
    final Pen pen = new Pen(); // auch fuer die Erklaerseite
    private final Figures figures = new Figures();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF sheet = new RectF();
    private final float dp;
    private float insetLeft, insetRight;

    /** Tasten, wie sie zuletzt gezeichnet wurden. */
    private final List<RectF> boxes = new ArrayList<>();
    private final List<Integer> ids = new ArrayList<>();
    private int finger = -1, pressed = -1;
    private long pressedAt, arrived;
    private final Map<Sketch.Work, List<Ink.Stroke>> drawn = new IdentityHashMap<>();
    private List<Ink.Stroke> mine = new ArrayList<>();
    private int mineLength = -1, mineStep = -1;
    private Session.View before;
    private String described = "";

    SketchView(Context c, Session session, Sounds sounds) {
        super(c);
        this.session = session;
        this.sounds = sounds;
        dp = getResources().getDisplayMetrics().density;
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(DESK);
        setKeepScreenOn(true);
    }

    void reset() {
        pen.up();
        finger = pressed = -1;
        before = null;
        drawn.clear();
        session.hold(0);
        session.mail(null);
    }

    private static Sketch sketch(Session.View v) { return v == null || !(v.world instanceof Sketch) ? null : (Sketch) v.world; }

    /** Darf hier gerade gemalt oder getippt werden? */
    private boolean open(Session.View v) {
        Sketch w = sketch(v);
        return w != null && v.absent == null && pen.busy(w, v.slot);
    }

    /** Spielt dieses Geraet in dieser Runde mit? */
    private static boolean in(Session.View v, Sketch w) { return v.slot >= 0 && w.rank(v.slot) >= 0 && w.artists[v.slot] != null && !w.artists[v.slot].left; }

    private static boolean drawing(Session.View v) { return ((Sketch) v.world).job(((Sketch) v.world).chain(v.slot, ((Sketch) v.world).step), ((Sketch) v.world).step) == Sketch.INK; }

    // ---- Bedienung ----

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        Session.View v = session.view;
        int action = e.getActionMasked();
        if (sketch(v) == null) {
            finger = -1;
            return false;
        }
        if (action == MotionEvent.ACTION_DOWN) finger = -1;
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int i = e.getActionIndex();
            float x = e.getX(i), y = e.getY(i);
            int hit = hit(x, y);
            if (hit >= 0) press(v, hit);
            else if (finger < 0 && open(v) && !pen.done && drawing(v) && x > sheet.left - 12 * dp && x < sheet.right + 12 * dp && y > sheet.top - 12 * dp && y < sheet.bottom + 12 * dp) {
                finger = e.getPointerId(i);
                pen.down(toX(x), toY(y));
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            int i = finger < 0 ? -1 : e.findPointerIndex(finger);
            if (i >= 0 && open(v) && !pen.done) {
                for (int h = 0; h < e.getHistorySize(); h++) pen.move(toX(e.getHistoricalX(i, h)), toY(e.getHistoricalY(i, h)));
                pen.move(toX(e.getX(i)), toY(e.getY(i)));
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.getActionIndex()) == finger) {
            pen.up();
            finger = -1;
        }
        return true;
    }

    private float toX(float x) { return (x - sheet.left) * Ink.WIDE / Math.max(1, sheet.right - sheet.left); }
    private float toY(float y) { return (y - sheet.top) * Ink.TALL / Math.max(1, sheet.bottom - sheet.top); }

    private int hit(float x, float y) {
        int best = -1;
        float near = 7 * dp; // auch knapp daneben
        for (int i = 0; i < boxes.size(); i++) {
            RectF b = boxes.get(i);
            float far = Math.max(Math.max(b.left - x, x - b.right), Math.max(b.top - y, y - b.bottom));
            if (far >= near) continue;
            near = Math.max(0, far);
            best = ids.get(i);
        }
        return best;
    }

    private void press(Session.View v, int id) {
        Sketch w = (Sketch) v.world;
        if (id == TURN) {
            if (w.phase == Game.PLAY && w.stage == Sketch.SHOW) session.press(Sketch.NEXT | w.place() << Sketch.PLACE);
        } else {
            if (!open(v)) return;
            if (id == DONE) {
                pen.up();
                pen.done = !pen.done;
                finger = -1;
            } else if (pen.done) return;
            else if (id >= KEY) pen.type((char) (id - KEY));
            else if (id == UNDO) pen.undo();
            else if (id == CLEAR) pen.clear();
            else if (id >= WIDTH) pen.width = id - WIDTH;
            else pen.color = id;
        }
        pressed = id;
        pressedAt = SystemClock.uptimeMillis();
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        Session.View v = session.view;
        Sketch w = sketch(v);
        if (w == null) return super.onKeyDown(code, e);
        if (w.stage == Sketch.SHOW && (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (e.getRepeatCount() == 0) press(v, TURN);
            return true;
        }
        if (!open(v)) return super.onKeyDown(code, e);
        if (code == KeyEvent.KEYCODE_ENTER) {
            if (e.getRepeatCount() == 0) press(v, DONE);
            return true;
        }
        if (drawing(v)) return super.onKeyDown(code, e);
        int c = code == KeyEvent.KEYCODE_DEL ? '\b' : e.getUnicodeChar();
        if (c != '\b' && c != ' ' && c != '-' && !Character.isLetter(c)) return super.onKeyDown(code, e);
        press(v, KEY + c);
        return true;
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
            insetLeft = insets.getDisplayCutout().getSafeInsetLeft();
            insetRight = insets.getDisplayCutout().getSafeInsetRight();
        }
        return insets;
    }

    // ---- Anzeige ----

    /** Fuer die Erklaerseite: wohin die Nummern der Legende gehoeren. */
    float[] spots() {
        Sketch w = (Sketch) session.view.world;
        float w2 = getWidth() / 2f;
        if (w.stage == Sketch.SHOW) return new float[] {w2 - 150 * dp, 24 * dp, sheet.right, (sheet.top + sheet.bottom) / 2, box(TURN).left, box(TURN).top};
        if (!drawing(session.view)) return new float[] {sheet.left + 18 * dp, sheet.top + 20 * dp, field.left, field.top, box(KEY + 'T').left, box(KEY + 'T').top, box(DONE).left, box(DONE).top};
        return new float[] {w2 - 90 * dp, 24 * dp, sheet.left + 14 * dp, sheet.top + 40 * dp, box(5).left, box(5).top, box(WIDTH).left, box(WIDTH).top, box(UNDO).left, box(UNDO).top, box(DONE).left, box(DONE).top};
    }

    private RectF box(int id) {
        int i = ids.indexOf(id);
        return i < 0 ? sheet : boxes.get(i);
    }

    private RectF button(int id, float l, float t, float r, float b) {
        RectF box = new RectF(l, t, r, b);
        boxes.add(box);
        ids.add(id);
        return box;
    }

    private void fill(Canvas c, RectF b, int color, float round) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRoundRect(b.left, b.top, b.right, b.bottom, round, round, paint);
    }

    /** Text, der in die Breite passt; notfalls kleiner. */
    private void write(Canvas c, String s, float x, float y, float size, float most, int color, Paint.Align align) {
        text.setTextAlign(align);
        text.setTextSize(size);
        float wide = text.measureText(s);
        if (wide > most && wide > 0) text.setTextSize(size * most / wide);
        text.setColor(color);
        c.drawText(s, x, y, text);
    }

    private void middle(Canvas c, String s, float x, float y, float size, float most, int color) { write(c, s, x, y + size * 0.35f, size, most, color, Paint.Align.CENTER); }

    private boolean flash(int id) { return pressed == id && SystemClock.uptimeMillis() - pressedAt < 120; }

    private void label(Canvas c, int id, RectF b, String s, int color, int ink, float size) {
        fill(c, b, flash(id) ? TEXT : color, 8 * dp);
        middle(c, s, (b.left + b.right) / 2, (b.top + b.bottom) / 2, size, b.right - b.left - 8 * dp, flash(id) ? PANEL : ink);
    }

    /** Ein Blatt mit dieser Zeichnung. */
    private void picture(Canvas c, List<Ink.Stroke> strokes, float left, float top, float wide) {
        float scale = wide / Ink.WIDE, high = Ink.TALL * scale;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x50000000);
        c.drawRect(left + 2 * dp, top + 3 * dp, left + wide + 2 * dp, top + high + 3 * dp, paint);
        paint.setColor(PAPER);
        c.drawRect(left, top, left + wide, top + high, paint);
        c.save();
        c.clipRect(left, top, left + wide, top + high);
        c.translate(left, top);
        c.scale(scale, scale);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        for (Ink.Stroke s : strokes) {
            paint.setColor(COLORS[s.color]);
            float thick = Ink.WIDTHS[s.width];
            if (s.n == 1) {
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(s.xy[0], s.xy[1], thick / 2, paint);
                continue;
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(thick);
            path.rewind();
            path.moveTo(s.xy[0], s.xy[1]);
            for (int i = 1; i < s.n; i++) bend(s, i);
            c.drawPath(path, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        c.restore();
    }

    /** Weiter zum naechsten Punkt: Sanfte Biegungen werden rund, Ecken bleiben Ecken. */
    private void bend(Ink.Stroke s, int i) {
        float x = s.xy[2 * i], y = s.xy[2 * i + 1];
        if (i + 1 < s.n) {
            float ax = x - s.xy[2 * i - 2], ay = y - s.xy[2 * i - 1], bx = s.xy[2 * i + 2] - x, by = s.xy[2 * i + 3] - y;
            float a = (float) Math.hypot(ax, ay), b = (float) Math.hypot(bx, by);
            if (a > 0 && b > 0 && ax * bx + ay * by > 0.8f * a * b) {
                float k = Math.min(40, Math.min(a, b) / 2);
                path.lineTo(x - ax / a * k, y - ay / a * k);
                path.quadTo(x, y, x + bx / b * k, y + by / b * k);
                return;
            }
        }
        path.lineTo(x, y);
    }

    private List<Ink.Stroke> strokes(Sketch.Work w) {
        List<Ink.Stroke> s = drawn.get(w);
        if (s != null) return s;
        if (drawn.size() > 60) drawn.clear();
        drawn.put(w, s = Ink.strokes(w.data, w.have()));
        return s;
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        Session.View v = session.view;
        Sketch w = sketch(v);
        if (w == null) return; // die Uebersicht erscheint gleich
        long now = SystemClock.uptimeMillis();
        pen.follow(w, v.slot);
        boolean open = open(v);
        if (!open) {
            pen.up();
            finger = -1;
        }
        session.mail(pen.mail(w, v.slot));
        if (v != before) {
            react(before, v);
            arrived = now;
            before = v;
        }
        boxes.clear();
        ids.clear();
        float high = getHeight(), left = insetLeft + 12 * dp, right = getWidth() - insetRight - 12 * dp;
        if (w.phase == Game.END) drawEnd(c, v, w, left, right, high);
        else if (w.phase == Game.PLAY && w.stage == Sketch.SHOW) drawShow(c, v, w, left, right, high, v.absent == null && w.hold == 0 ? Math.min(3, (now - arrived) * Game.RATE / 1000f) : 0);
        else if (w.phase == Game.COUNTDOWN) {
            head(c, Picker.heading(w, "Malpost, Runde"), left, right, -1);
            sign(c, "Gleich bekommt jeder einen Begriff", "Male ihn so, dass ihn die anderen erraten. Keine Buchstaben, keine Zahlen!", high);
            people(c, v, w, high * 0.78f, false);
        } else if (!in(v, w)) {
            head(c, "Schritt " + (w.step + 1) + " von " + w.chains(), left, right, w.stage == Sketch.WORK ? w.timer : -1);
            sign(c, "Die anderen malen und raten", "Die Bilder siehst du am Schluss, und in der nächsten Runde bist du dabei.", high);
            people(c, v, w, high * 0.78f, true);
        } else if (w.stage == Sketch.READ) drawTask(c, v, w, left, right, high);
        else if (drawing(v)) drawCanvas(c, v, w, left, right, high);
        else drawGuess(c, v, w, left, right, high);
        if (v.absent != null) {
            paint.setColor(0xB0101418);
            c.drawRect(0, 0, getWidth(), high, paint);
            middle(c, "Pause", getWidth() / 2f, high * 0.34f, 34 * dp, getWidth(), TEXT);
            middle(c, v.reason(), getWidth() / 2f, high * 0.46f, 17 * dp, getWidth() - 60 * dp, TEXT);
        }
        describe(v, w);
        postInvalidateOnAnimation();
    }

    private void react(Session.View old, Session.View v) {
        Sketch w = (Sketch) v.world, o = sketch(old);
        if (sounds == null || o == null || o.round != w.round || v.absent != null) return;
        if (w.phase == Game.PLAY && (w.stage == Sketch.READ && (o.stage != Sketch.READ || o.phase != Game.PLAY) || w.stage == Sketch.SHOW && o.stage == Sketch.SHOW && w.place() != o.place())) sounds.play(Sounds.PICKUP, 0.6f);
        if (w.stage == Sketch.SHOW && o.stage != Sketch.SHOW) sounds.play(Sounds.WIN, 0.7f);
        if (w.stage == Sketch.WORK && o.stage == Sketch.WORK && !pen.done && w.timer <= 5 * Game.RATE && w.timer / Game.RATE != o.timer / Game.RATE) sounds.play(Sounds.BEEP, 0.5f);
    }

    private void describe(Session.View v, Sketch w) {
        String s;
        boolean in = in(v, w);
        if (w.phase == Game.COUNTDOWN) s = "Gleich bekommt jeder einen Begriff";
        else if (w.phase == Game.END) s = "Ende";
        else if (w.stage == Sketch.SHOW) s = "Die Geschichte von " + w.words[w.page] + ": " + (w.overview() ? "alles zusammen" : w.at < 0 ? "der Begriff" : w.work(w.page, w.at).type == Sketch.INK ? "Bild von " + v.name(w.author(w.page, w.at)) : v.name(w.author(w.page, w.at)) + " rät " + w.word(w.page, w.at));
        else if (!in) s = "Die anderen malen und raten";
        else {
            int chain = w.chain(v.slot, w.step);
            boolean ink = drawing(v);
            s = w.stage == Sketch.READ ? ink ? "Gleich malen: " + w.word(chain, w.source(chain, w.step)) : "Gleich raten" : pen.done ? "Fertig, warte auf die anderen" : ink ? "Male: " + w.word(chain, w.source(chain, w.step)) : "Was soll das sein? " + pen.text();
        }
        s = "Malpost. " + v.pause() + s;
        if (!s.equals(described)) setContentDescription(described = s);
    }

    /** Kopfzeile rechts von Menue- und Sprechtaste, daneben die Uhr; time in Schritten, -1: keine. */
    private void head(Canvas c, String s, float left, float right, int time) {
        float from = left + 106 * dp, to = right - 60 * dp;
        middle(c, s, (from + to) / 2, 26 * dp, 21 * dp, to - from, TEXT);
        if (time < 0) return;
        int seconds = (time + Game.RATE - 1) / Game.RATE;
        boolean late = seconds <= 5;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4 * dp);
        paint.setColor(0x40FFFFFF);
        c.drawCircle(right - 24 * dp, 26 * dp, 19 * dp, paint);
        paint.setColor(late ? 0xFFF0584A : ACCENT);
        c.drawArc(right - 43 * dp, 7 * dp, right - 5 * dp, 45 * dp, -90, 360f * time / Sketch.TIME, false, paint);
        paint.setStyle(Paint.Style.FILL);
        middle(c, String.valueOf(seconds), right - 24 * dp, 26 * dp, 16 * dp, 40 * dp, late ? 0xFFF0584A : TEXT);
    }

    private void sign(Canvas c, String big, String small, float high) {
        middle(c, big, getWidth() / 2f, high * 0.38f, 30 * dp, getWidth() - 60 * dp, ACCENT);
        middle(c, small, getWidth() / 2f, high * 0.52f, 17 * dp, getWidth() - 60 * dp, TEXT);
    }

    /** Alle Mitspieler nebeneinander; mit Haken, wer fertig ist. */
    private void people(Canvas c, Session.View v, Sketch w, float y, boolean ticks) {
        int n = w.chains();
        float each = Math.min(110 * dp, (getWidth() - insetLeft - insetRight - 30 * dp) / Math.max(1, n));
        for (int i = 0; i < n; i++) person(c, v, w, w.order[i], getWidth() / 2f + (i - (n - 1) / 2f) * each, y, 15 * dp, each - 8 * dp, ticks);
    }

    private void person(Canvas c, Session.View v, Sketch w, int slot, float x, float y, float r, float most, boolean tick) {
        Sketch.Artist a = w.artists[slot];
        figures.figure(c, slot, x, y, r, World.DOWN, 0, a != null && a.gloomy());
        if (a != null && a.crown) figures.crown(c, slot, x, y, r);
        middle(c, v.name(slot), x, y + r + 12 * dp, 13 * dp, most, a == null || a.left ? 0xFF6F7C87 : TEXT);
        if (tick && a != null && a.done) tick(c, x + r, y - r * 0.6f, 8 * dp);
    }

    private void tick(Canvas c, float x, float y, float r) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(GREEN);
        c.drawCircle(x, y, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * 0.3f);
        paint.setColor(0xFFFFFFFF);
        path.rewind();
        path.moveTo(x - r * 0.45f, y);
        path.lineTo(x - r * 0.1f, y + r * 0.38f);
        path.lineTo(x + r * 0.5f, y - r * 0.38f);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawTask(Canvas c, Session.View v, Sketch w, float left, float right, float high) {
        int chain = w.chain(v.slot, w.step), from = w.source(chain, w.step);
        head(c, "Schritt " + (w.step + 1) + " von " + w.chains(), left, right, -1);
        float half = Math.min(270 * dp, getWidth() / 2f - 30 * dp), x = getWidth() / 2f, y = high * 0.46f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PAPER);
        c.drawRoundRect(x - half, y - 62 * dp, x + half, y + 62 * dp, 10 * dp, 10 * dp, paint);
        if (drawing(v)) {
            middle(c, from < 0 ? "Dein Begriff" : v.name(w.author(chain, from)) + " meint, das war", x, y - 36 * dp, 16 * dp, 2 * half - 30 * dp, 0xFF5B6770);
            middle(c, w.word(chain, from), x, y + 4 * dp, 38 * dp, 2 * half - 40 * dp, 0xFF1E2226);
            middle(c, "Male das!", x, y + 43 * dp, 16 * dp, 2 * half, 0xFFC46A12);
        } else {
            middle(c, "Gleich kommt ein Bild von " + v.name(w.author(chain, from)), x, y - 18 * dp, 21 * dp, 2 * half - 30 * dp, 0xFF1E2226);
            middle(c, "Rate, was es sein soll!", x, y + 20 * dp, 18 * dp, 2 * half, 0xFFC46A12);
        }
        people(c, v, w, high * 0.8f, false);
    }

    /** Fertig-Taste; solange noch andere beschaeftigt sind, laesst sich das zuruecknehmen. */
    private void done(Canvas c, Sketch w, RectF b) {
        if (w.stage == Sketch.WORK) label(c, DONE, b, pen.done ? "Doch noch nicht" : "Fertig", pen.done ? BUTTON : GREEN, 0xFFFFFFFF, 16 * dp);
    }

    private String waiting(Session.View v, Sketch w) {
        StringBuilder b = new StringBuilder();
        for (int s : w.order) if (s != v.slot && w.artists[s] != null && !w.artists[s].left && !w.artists[s].done) b.append(b.length() == 0 ? "" : ", ").append(v.name(s));
        return b.length() == 0 ? "Alle sind fertig" : "Warte auf " + b;
    }

    private void drawCanvas(Canvas c, Session.View v, Sketch w, float left, float right, float high) {
        int chain = w.chain(v.slot, w.step);
        head(c, w.stage == Sketch.GRACE ? "Die Zeit ist um" : "Male: " + w.word(chain, w.source(chain, w.step)), left, right, w.stage == Sketch.WORK ? w.timer : 0);
        float top = 52 * dp, low = high - 10 * dp, gap = 5 * dp, unit = Math.min(50 * dp, (low - top + gap) / 8.4f), size = unit - gap;
        float tools = right - 3 * unit + gap, room = tools - 16 * dp - left;
        float wide = Math.min(room - Math.min(84 * dp, room * 0.16f), (low - top) * Ink.WIDE / Ink.TALL), tall = wide * Ink.TALL / Ink.WIDE;
        float x = Math.min(tools - 16 * dp - wide, Math.max(left + 84 * dp, (left + tools - 16 * dp - wide) / 2)), y = top + (low - top - tall) / 2;
        sheet.set(x, y, x + wide, y + tall);
        byte[] own = pen.sheet();
        if (own.length != mineLength || w.step != mineStep || own.length == 0) {
            mine = Ink.strokes(own, own.length);
            mineLength = own.length;
            mineStep = w.step;
        }
        picture(c, mine, x, y, wide);
        int[] tip = pen.tip();
        if (tip != null && !mine.isEmpty()) { // vom letzten festen Punkt bis zum Finger
            Ink.Stroke s = mine.get(mine.size() - 1);
            float k = wide / Ink.WIDE;
            c.save();
            c.clipRect(x, y, x + wide, y + tall);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Ink.WIDTHS[s.width] * k);
            paint.setColor(COLORS[s.color]);
            c.drawLine(x + s.xy[2 * s.n - 2] * k, y + s.xy[2 * s.n - 1] * k, x + tip[0] * k, y + tip[1] * k, paint);
            paint.setStyle(Paint.Style.FILL);
            c.restore();
        }
        if (pen.done || w.stage == Sketch.GRACE) {
            paint.setColor(0xC814181C);
            c.drawRoundRect(x + wide / 2 - wide * 0.42f, y + tall - 44 * dp, x + wide / 2 + wide * 0.42f, y + tall - 8 * dp, 10 * dp, 10 * dp, paint);
            middle(c, waiting(v, w), x + wide / 2, y + tall - 26 * dp, 15 * dp, wide * 0.8f, TEXT);
        } else if (pen.full()) middle(c, "Das Blatt ist voll", x + wide / 2, y + tall - 16 * dp, 14 * dp, wide, 0xFFC0392B);
        for (int i = 0; i < COLORS.length; i++) {
            float cx = tools + i % 3 * unit, cy = top + i / 3 * unit;
            RectF b = button(i, cx, cy, cx + size, cy + size);
            if (pen.color == i) fill(c, new RectF(cx - 3 * dp, cy - 3 * dp, cx + size + 3 * dp, cy + size + 3 * dp), ACCENT, 11 * dp);
            fill(c, b, COLORS[i], 9 * dp);
            if (i == 1) rubber(c, cx + size / 2, cy + size / 2, size * 0.3f);
        }
        for (int i = 0; i < Ink.WIDTHS.length; i++) {
            float cx = tools + i * unit, cy = top + 5.15f * unit;
            RectF b = button(WIDTH + i, cx, cy, cx + size, cy + size);
            fill(c, b, pen.width == i ? ACCENT : BUTTON, 9 * dp);
            paint.setColor(pen.width == i ? PANEL : TEXT);
            c.drawCircle(cx + size / 2, cy + size / 2, size * (0.08f + 0.11f * i), paint);
        }
        float cy = top + 6.15f * unit, half = (right - tools - gap) / 2;
        label(c, UNDO, button(UNDO, tools, cy, tools + half, cy + size), "Zurück", BUTTON, TEXT, 14 * dp);
        label(c, CLEAR, button(CLEAR, tools + half + gap, cy, right, cy + size), "Leeren", BUTTON, TEXT, 14 * dp);
        done(c, w, button(DONE, tools, top + 7.15f * unit, right, Math.min(low, top + 7.15f * unit + 64 * dp)));
        float column = (left + x - 8 * dp) / 2;
        if (x - left > 56 * dp) for (int i = 0; i < w.chains(); i++) {
            float each = Math.min(50 * dp, (low - 70 * dp) / w.chains());
            person(c, v, w, w.order[i], column, 84 * dp + i * each, Math.min(11 * dp, each * 0.26f), x - left - 12 * dp, true);
        }
    }

    private void rubber(Canvas c, float x, float y, float r) {
        c.save();
        c.rotate(-35, x, y);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFF08CA0);
        c.drawRoundRect(x - r, y - r * 0.55f, x + r * 0.3f, y + r * 0.55f, r * 0.2f, r * 0.2f, paint);
        paint.setColor(0xFF4F8FD0);
        c.drawRoundRect(x, y - r * 0.55f, x + r, y + r * 0.55f, r * 0.2f, r * 0.2f, paint);
        c.restore();
    }

    private final RectF field = new RectF();

    private void drawGuess(Canvas c, Session.View v, Sketch w, float left, float right, float high) {
        int chain = w.chain(v.slot, w.step), from = w.source(chain, w.step);
        head(c, w.stage == Sketch.GRACE ? "Die Zeit ist um" : "Was soll das sein?", left, right, w.stage == Sketch.WORK ? w.timer : 0);
        float top = 60 * dp, low = high - 12 * dp, all = right - left, wide = Math.min(all * 0.46f, (low - top - 24 * dp) * Ink.WIDE / Ink.TALL), tall = wide * Ink.TALL / Ink.WIDE, y = top + (low - top - 24 * dp - tall) / 2;
        sheet.set(left, y, left + wide, y + tall);
        Sketch.Work given = w.work(chain, from);
        picture(c, strokes(given), left, y, wide);
        if (!given.complete()) middle(c, "Bild kommt an …", left + wide / 2, y + 18 * dp, 14 * dp, wide, 0xFF5B6770);
        boolean done = pen.done || w.stage == Sketch.GRACE;
        middle(c, done ? waiting(v, w) : "gemalt von " + v.name(w.author(chain, from)), left + wide / 2, y + tall + 15 * dp, 14 * dp, wide, done ? ACCENT : DIM);
        float x = left + wide + 18 * dp, unit = (right - x) / KEYS[0].length(), gap = Math.min(5 * dp, unit * 0.12f), key = Math.min(54 * dp, (low - top - 62 * dp) / 4);
        float line = low - 4 * key, upper = Math.max(top, line - 96 * dp);
        field.set(x, upper, right, upper + 48 * dp);
        fill(c, field, PAPER, 9 * dp);
        String s = pen.text();
        boolean blink = !done && SystemClock.uptimeMillis() / 500 % 2 == 0;
        write(c, s.isEmpty() && done ? "–" : s + (blink ? "|" : ""), x + 14 * dp, upper + 33 * dp, 26 * dp, right - x - 28 * dp, 0xFF1E2226, Paint.Align.LEFT);
        if (s.isEmpty() && !done) write(c, "Tipp, was du erkennst", x + 24 * dp, upper + 31 * dp, 18 * dp, right - x - 40 * dp, 0xFF98A3AC, Paint.Align.LEFT);
        for (int r = 0; r < KEYS.length; r++) for (int i = 0; i < KEYS[r].length(); i++) {
            char k = KEYS[r].charAt(i);
            key(c, KEY + k, x + i * unit, line + r * key, unit - gap, key - gap, String.valueOf(k), done);
        }
        int short3 = KEYS[2].length();
        key(c, KEY + '\b', x + short3 * unit, line + 2 * key, (KEYS[0].length() - short3) * unit - gap, key - gap, "⌫", done);
        key(c, KEY + ' ', x, line + 3 * key, 6.5f * unit - gap, key - gap, "Leertaste", done);
        done(c, w, button(DONE, x + 6.5f * unit, line + 3 * key, right - gap, low - gap));
    }

    private void key(Canvas c, int id, float x, float y, float wide, float high, String s, boolean off) {
        RectF b = button(id, x, y, x + wide, y + high);
        if (id == KEY + '\b') { // nicht jede Schrift kennt das Zeichen
            fill(c, b, flash(id) ? TEXT : BUTTON, 8 * dp);
            float mx = (b.left + b.right) / 2, my = (b.top + b.bottom) / 2, r = 7 * dp;
            paint.setColor(flash(id) ? PANEL : off ? 0xFF7C8A95 : TEXT);
            path.rewind();
            path.moveTo(mx - 2 * r, my);
            path.lineTo(mx - r, my - r);
            path.lineTo(mx + 1.5f * r, my - r);
            path.lineTo(mx + 1.5f * r, my + r);
            path.lineTo(mx - r, my + r);
            path.close();
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * dp);
            paint.setColor(BUTTON);
            c.drawLine(mx - 0.3f * r, my - 0.45f * r, mx + 0.7f * r, my + 0.45f * r, paint);
            c.drawLine(mx - 0.3f * r, my + 0.45f * r, mx + 0.7f * r, my - 0.45f * r, paint);
            paint.setStyle(Paint.Style.FILL);
            return;
        }
        label(c, id, b, s, BUTTON, off ? 0xFF7C8A95 : TEXT, s.length() == 1 ? 20 * dp : 14 * dp);
    }

    // ---- Vorfuehrung ----

    /** Ein Beitrag als Karte; part: wie viel vom Bild schon entstanden ist. */
    private void card(Canvas c, Session.View v, Sketch w, int chain, int entry, float x, float y, float wide, float part, boolean small) {
        float tall = wide * Ink.TALL / Ink.WIDE, size = small ? Math.max(11 * dp, Math.min(15 * dp, wide * 0.085f)) : 17 * dp;
        Sketch.Work work = entry < 0 ? null : w.work(chain, entry);
        String who = v.name(w.author(chain, Math.max(0, entry)));
        if (work != null && work.type == Sketch.INK) {
            picture(c, part >= 1 ? strokes(work) : Ink.strokes(work.data, Math.round(work.have() / Ink.ITEM * part) * Ink.ITEM), x, y, wide);
            middle(c, who + (small ? "" : " hat gemalt"), x + wide / 2, y + tall + size * 0.95f, size, wide, TEXT);
            return;
        }
        picture(c, new ArrayList<>(), x, y, wide);
        if (!small || wide > 90 * dp) middle(c, entry < 0 ? "Der Begriff" : "geraten", x + wide / 2, y + tall * 0.24f, Math.min(16 * dp, wide * 0.1f), wide * 0.9f, 0xFF7B8790);
        String said = w.word(chain, entry);
        middle(c, said.isEmpty() ? "…" : entry < 0 ? said : said + "?", x + wide / 2, y + tall * 0.52f, Math.min(44 * dp, wide * 0.17f), wide * 0.9f, entry < 0 ? 0xFFC46A12 : 0xFF1E2226);
        middle(c, entry < 0 ? small ? "Begriff" : "für " + who : small ? who : who + " hat geraten", x + wide / 2, y + tall + size * 0.95f, size, wide, TEXT);
    }

    private List<Integer> story(Sketch w, int chain, int to) {
        List<Integer> out = new ArrayList<>();
        out.add(-1);
        for (int e = 0; e < w.chains() && e <= to; e++) if (w.work(chain, e).filled()) out.add(e);
        return out;
    }

    private void drawShow(Canvas c, Session.View v, Sketch w, float left, float right, float high, float ahead) {
        head(c, "Die Geschichte von „" + w.words[w.page] + "“", left, right, -1);
        middle(c, w.page + 1 + "/" + w.chains(), right - 24 * dp, 26 * dp, 16 * dp, 50 * dp, DIM);
        float top = 54 * dp, side = 104 * dp, edge = right - side - 12 * dp;
        boolean mayTurn = in(v, w);
        if (w.overview()) {
            List<Integer> all = story(w, w.page, w.chains());
            // So viele Spalten, dass die Karten moeglichst gross werden
            int cols = 1;
            float wide = 0, room = edge - left, tall = high - top - 8 * dp, gap = 12 * dp;
            for (int n = 1; n <= all.size(); n++) {
                int rows = (all.size() + n - 1) / n;
                float fit = Math.min((room - (n - 1) * gap) / n, (tall / rows - 30 * dp) * Ink.WIDE / Ink.TALL);
                if (fit > wide) {
                    wide = fit;
                    cols = n;
                }
            }
            int rows = (all.size() + cols - 1) / cols;
            float row = Math.min(tall / rows, wide * Ink.TALL / Ink.WIDE + 40 * dp), y0 = top + (tall - row * rows) / 2;
            for (int i = 0; i < all.size(); i++) {
                int inRow = i / cols == rows - 1 ? all.size() - cols * (rows - 1) : cols;
                float x = left + room / 2 + (i % cols - (inRow - 1) / 2f) * (wide + gap) - wide / 2;
                card(c, v, w, w.page, all.get(i), x, y0 + i / cols * row, wide, 1, true);
            }
            sheet.set(left, top, edge, high - 8 * dp);
        } else {
            List<Integer> all = story(w, w.page, w.at - 1); // schon gezeigt, als kleine Karten links
            if (w.at < 0) all.clear();
            float strip = 108 * dp, each = Math.min((high - top - 8 * dp) / Math.max(1, all.size()), 112 * dp), little = Math.min(strip - 8 * dp, (each - 20 * dp) * Ink.WIDE / Ink.TALL);
            for (int i = 0; i < all.size(); i++) card(c, v, w, w.page, all.get(i), left + (strip - little) / 2 - 4 * dp, top + i * each, little, 1, true);
            float from = left + strip + 8 * dp, room = edge - from, wide = Math.min(room, (high - top - 36 * dp) * Ink.WIDE / Ink.TALL), tall = wide * Ink.TALL / Ink.WIDE;
            float x = from + (room - wide) / 2, y = top + (high - top - 30 * dp - tall) / 2;
            sheet.set(x, y, x + wide, y + tall);
            boolean ink = w.at >= 0 && w.work(w.page, w.at).type == Sketch.INK;
            card(c, v, w, w.page, w.at, x, y, wide, ink ? Math.min(1, (Sketch.PICTURE - w.timer + ahead) / Sketch.REPLAY) : 1, false);
        }
        if (!mayTurn) return;
        boolean mine = w.artists[v.slot].done;
        RectF b = button(TURN, right - side, high - 66 * dp, right, high - 14 * dp);
        label(c, TURN, b, mine ? "✓ Weiter" : "Weiter", mine ? GREEN : ACCENT, mine ? 0xFFFFFFFF : PANEL, 17 * dp);
        if (w.active() > 2) middle(c, w.votes() + " von " + w.quorum() + " nötig", right - side / 2, high - 78 * dp, 12 * dp, side, DIM);
    }

    private void drawEnd(Canvas c, Session.View v, Sketch w, float left, float right, float high) {
        head(c, "Das ist daraus geworden", left, right, -1);
        float top = 58 * dp, low = high - (Picker.needed(v) ? Picker.HEIGHT : 30) * dp, each = Math.min(46 * dp, (low - top) / Math.max(1, w.chains())), x = getWidth() / 2f;
        for (int i = 0; i < w.chains(); i++) {
            String last = "";
            for (int e = 0; e < w.chains(); e++) if (w.work(i, e).type == Sketch.TEXT) last = w.word(i, e);
            float y = top + (i + 0.5f) * each + Math.max(0, (low - top - each * w.chains()) / 2), size = Math.min(22 * dp, each * 0.6f);
            write(c, w.words[i], x - 24 * dp, y + size * 0.35f, size, x - left - 30 * dp, ACCENT, Paint.Align.RIGHT);
            middle(c, "→", x, y, size, 30 * dp, DIM);
            write(c, last.isEmpty() ? "…" : last, x + 24 * dp, y + size * 0.35f, size, right - x - 30 * dp, TEXT, Paint.Align.LEFT);
        }
        if (!Picker.needed(v)) middle(c, v.slot >= 0 && w.needed() > w.active() ? "Alle anderen sind gegangen" : "Gleich kommt die nächste Runde", x, high - 18 * dp, 14 * dp, right - left, DIM);
    }

    /** Zeichen fuer die Erklaerseite. */
    void icon(Canvas c, int kind, float x, float y, float r) {
        if (kind == 2) rubber(c, x, y, r * 0.8f);
        else if (kind == 1) { // Blatt mit Gekritzel
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PAPER);
            c.drawRect(x - r * 0.9f, y - r * 0.68f, x + r * 0.9f, y + r * 0.68f, paint);
            paint.setColor(COLORS[7]);
            c.drawCircle(x + r * 0.45f, y - r * 0.25f, r * 0.24f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(r * 0.1f);
            paint.setColor(COLORS[11]);
            path.rewind();
            path.moveTo(x - r * 0.7f, y + r * 0.42f);
            path.lineTo(x - r * 0.3f, y - r * 0.3f);
            path.lineTo(x + r * 0.05f, y + r * 0.42f);
            path.close();
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (kind == 3) tick(c, x, y, r * 0.75f);
        else if (kind == 6) {
            figures.figure(c, 0, x - r * 0.42f, y, r * 0.5f, World.DOWN, 0, false);
            figures.figure(c, 1, x + r * 0.42f, y, r * 0.5f, World.DOWN, 0, false);
        } else { // Frage oder Weiter
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(kind == 4 ? PAPER : ACCENT);
            c.drawRoundRect(x - r * 0.85f, y - r * 0.6f, x + r * 0.85f, y + r * 0.6f, r * 0.2f, r * 0.2f, paint);
            middle(c, kind == 4 ? "?" : "→", x, y, r * 0.9f, r * 2, PANEL);
        }
    }
}
