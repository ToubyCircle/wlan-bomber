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
import java.nio.ByteBuffer;
import java.util.Arrays;

/** Die Schatzinsel von oben: links laufen, rechts arbeiten und bauen. Was dieses Geraet noch nicht gesehen hat, liegt im Nebel. */
@SuppressLint("ViewConstructor")
final class TreasureView extends View {
    private static final int N = Island.N;
    static final String[] HOUSES = {"Holzfäller", "Steinbruch", "Markt", "Lager", "Turm", "Kaserne"};
    private static final String[] SQUADS = {"Schwertkämpfer", "Bogenschützen"};
    private static final String[] DOES = {"holt Holz", "holt Steine", "verkauft Überschuss", "Platz +40", "Ausblick, Schutz", "für Soldaten"};
    static final String[] TOOLS = {"Axt", "Hacke", "Schuhe", "Arbeiter", "Fernrohr", "Schlüssel"};
    private static final int[] TOOL_ICONS = {Treasure.GOOD_AXE, Treasure.GOOD_PICK, Treasure.GOOD_BOOTS, 8, 9};
    /** Weitere Zeichen neben den Startitems. */
    static final int CREW = 8, SCOPE = 9, HOUSE = 10, BRIDGE = 16, CHEST = 17, GRANITE = 18, TREE = 19, ROCK = 20, FOG = 21, BASE = 22, SWORD = 23, PATH = 24, KEY = 25, UNPAVE = 26, BOW = 27, HEAL = 28;
    private static final int TEXT = 0xFFE8EDF1, DIM = 0xFFA9B5BF, ACCENT = 0xFFF2A33A, DARK = 0xFF14181C;
    private static final int NOTHING = 0, BUILDING = 1, TRADING = 2, TROOPS = 3;

    private final Session session;
    private final Sounds sounds;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF area = new RectF();
    private final Figures figures = new Figures();
    private final Controls controls;
    private final float dp;
    private float insetLeft, insetRight, size = 1, padX, padY;
    private boolean pad = true;

    private int stick = -1, worker = -1, dir;
    private boolean working, near, drill;
    private float originX, originY, fingerX, fingerY;
    private int keys, panel;
    private long sent;

    private final android.util.SparseArray<int[]> workplaces = new android.util.SparseArray<>();
    /** Erkundetes dieser Runde. */
    private final boolean[] seen = new boolean[N * N];
    private String explored = "";
    private Bitmap map;
    private final int[] pixels = new int[N * N];
    private long mapped;

    private final float[] shownX = new float[Game.SLOTS], shownY = new float[Game.SLOTS];
    private final int[] shownId = new int[Game.SLOTS];
    private final float[] troopX = new float[256], troopY = new float[256];
    private float eyeX, eyeY, u;
    private long lastFrame, knocked, alarmed;
    private Session.View before;
    private String tip = "", described = "";
    private long tipUntil;

    TreasureView(Context c, Session session, Sounds sounds) {
        super(c);
        this.session = session;
        this.sounds = sounds;
        dp = getResources().getDisplayMetrics().density;
        controls = new Controls(dp);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(DARK);
        setKeepScreenOn(true);
    }

    // ---- Steuerung ----

    void setControls(boolean pad, int percent) {
        this.pad = pad;
        size = percent / 100f;
    }

    /** Beim Wechsel der Ansicht: nichts bleibt gedrueckt. */
    void reset() {
        stick = worker = -1;
        dir = keys = 0;
        working = false;
        panel = NOTHING;
        before = null;
        send();
    }

    private void send() { session.hold(dir | (working ? Treasure.WORK : 0)); }

    /** Ein Befehl; zwei im selben Schritt wuerden sich vermischen. */
    private void command(int what) {
        long now = SystemClock.uptimeMillis();
        if (now - sent < 120) return;
        sent = now;
        session.press(what);
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private float workX() { return getWidth() - insetRight - 62 * dp; }
    private float workY() { return getHeight() - 66 * dp; }
    private float buildX() { return getWidth() - insetRight - 142 * dp; }
    private float buildY() { return getHeight() - 42 * dp; }
    private float tradeX() { return getWidth() - insetRight - 130 * dp; }
    private float tradeY() { return getHeight() - 112 * dp; }

    private float drillX() { return getWidth() - insetRight - 208 * dp; }
    private float drillY() { return getHeight() - 42 * dp; }
    private int tools = Treasure.TOOLS; // im Langzeitmodus gibt es dazu Schluessel
    private int paving = NOTHING; // Treasure.PATH: legt beim Laufen einen Weg an, Treasure.UNPAVE: reisst ihn ab
    private boolean paths; // gibt es Wege zum Abreissen?
    private long paved, warned;
    private int cards() { return panel == BUILDING ? Treasure.HOUSES + (paths ? 2 : 1) : panel == TROOPS ? 5 : tools; } // Haeuser, der Weg und sein Abriss

    /** Karten: Bauen eine Reihe, an der Basis Verkaufen und darunter Verbessern. */
    private float cardW() { return Math.min(98 * dp, (getWidth() - insetLeft - insetRight - 40 * dp) / cards()); }
    private float cardLeft(int i, int many) { return getWidth() / 2f + (i - many / 2f) * cardW() + 3 * dp; }
    private float rowTop(int row) { return 50 * dp + (row == 0 ? 0 : 46 * dp); }
    private float rowHeight(int row) { return panel == TRADING && row == 0 ? 40 * dp : 84 * dp; }

    /** Tippt der Finger auf eine Karte? Liefert, ob die Beruehrung verbraucht ist. */
    private boolean tapCard(float px, float py) {
        for (int row = 0; row < (panel == TRADING ? 2 : 1); row++) {
            int many = panel == TRADING && row == 0 ? 4 : cards();
            if (py < rowTop(row) || py > rowTop(row) + rowHeight(row)) continue;
            for (int i = 0; i < many; i++)
                if (px > cardLeft(i, many) && px < cardLeft(i, many) + cardW() - 6 * dp) {
                    if (panel == BUILDING) build(i);
                    else if (panel == TROOPS) troops(i);
                    else if (row == 0) command(Treasure.SELL | i << Treasure.NUMBER);
                    else buy(i);
                    return true;
                }
        }
        return false;
    }

    private void build(int type) {
        Session.View v = session.view;
        if (v == null || v.slot < 0 || !(v.world instanceof Treasure)) return;
        Treasure t = (Treasure) v.world;
        Treasure.Settler p = t.settlers[v.slot];
        if (type >= Treasure.PATH) {
            paving = type;
            panel = NOTHING;
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            tell(type == Treasure.PATH ? "Lauf los: Hinter dir entsteht ein Weg" : "Lauf über den Weg: Er verschwindet hinter dir", 3000);
        } else if (t.count(v.slot, -1) >= Treasure.MOST) tell("Mehr als " + Treasure.MOST + " Häuser gehen nicht", 1800);
        else if (t.enough(v.slot, type)) tell(type == Treasure.MARKET ? "Ein Markt genügt, er verkauft schon allen Überschuss" : "Mehr als " + Treasure.CAMPS + " Kasernen gehen nicht", 2000);
        else if (Math.max(t.woodFor(v.slot, type), t.stoneFor(v.slot, type)) > t.room(v.slot)) tell("So viel passt nicht in dein Lager. Bau zuerst ein Lager", 2500);
        else if (p.wood < t.woodFor(v.slot, type) || p.stone < t.stoneFor(v.slot, type)) tell("Dafür fehlt noch Material", 1500);
        else if (t.spot(p) < 0) tell("Hier ist kein Platz. Geh auf eine freie Wiese", 1800);
        else {
            if (type == Treasure.LUMBER && t.workplace(type, t.spot(p)) < 0) tell("Achtung: Hier sind keine Bäume in der Nähe", 2500);
            if (type == Treasure.QUARRY && t.workplace(type, t.spot(p)) < 0) tell("Achtung: Hier sind keine Felsen in der Nähe", 2500);
            command(Treasure.BUILD | type << Treasure.NUMBER);
        }
    }

    /** Oeffnet oder schliesst die Karten zum Bauen; beim Wegebau ist damit zuerst dieser fertig. */
    private void toggleBuilding() {
        if (paving != NOTHING) paving = NOTHING;
        else panel = panel == BUILDING ? NOTHING : BUILDING;
    }

    /** Wegebau: legt unter der Figur einen Weg an, sobald dort noch keiner ist. */
    private void pave(Treasure t, Treasure.Settler me, long now) {
        if (me == null || t.phase != Game.PLAY) paving = NOTHING;
        if (paving == NOTHING || now - paved < 150) return;
        int cell = Island.cell(me.x, me.y);
        if (paving == Treasure.PATH ? !t.pavable(cell) : !t.paths[cell]) return;
        paved = now;
        session.press(Treasure.BUILD | paving << Treasure.NUMBER);
    }

    /** Befehl an der Kaserne: ausbilden, die Mischung aendern oder Verletzte heimschicken. */
    private void troops(int n) {
        Session.View v = session.view;
        if (v == null || v.slot < 0 || !(v.world instanceof Treasure)) return;
        Treasure t = (Treasure) v.world;
        if (t.barracks(v.slot) == null) return;
        int kind = n % 2;
        if (n < Treasure.MORE) {
            if (t.troop(v.slot, kind) >= t.most(v.slot)) tell("Mehr als " + t.most(v.slot) + " " + SQUADS[kind] + " gehen nicht" + (t.enough(v.slot, Treasure.BARRACKS) ? "" : ". Bau noch eine Kaserne"), 2200);
            else if (t.barracks(v.slot).queued() >= 2 * Treasure.TROOP) tell("Die Warteschlange dieser Kaserne ist voll", 1800);
            else if (t.settlers[v.slot].coins < Treasure.SOLDIER) tell("Das kostet " + Treasure.SOLDIER + " Münzen", 1800);
            else command(Treasure.TRAIN | n << Treasure.NUMBER);
        } else if (n < Treasure.HEAL) {
            if (t.squad(v.slot, kind, false) == 0) tell("In den Kasernen warten keine " + SQUADS[kind], 1800);
            else command(Treasure.TRAIN | n << Treasure.NUMBER);
        } else if (hurt(t, v.slot) == 0) tell("Niemand ist verletzt", 1500);
        else {
            command(Treasure.TRAIN | n << Treasure.NUMBER);
            tell("Sie erholen sich in der Kaserne und kommen dann nach", 2500);
        }
    }

    private static int hurt(Treasure t, int slot) {
        int n = 0;
        for (Treasure.Soldier m : t.soldiers) if (m.owner == slot && m.with && m.hp < Treasure.BRAVE) n++;
        return n;
    }

    private void buy(int tool) {
        Session.View v = session.view;
        if (v == null || v.slot < 0 || !(v.world instanceof Treasure)) return;
        Treasure t = (Treasure) v.world;
        Treasure.Settler p = t.settlers[v.slot];
        if (!t.atHome(p)) tell("Verbesserungen gibt es nur an der Basis", 1800);
        else if (t.price(p, tool) == 0) tell(tool == Treasure.KEY ? "Du hast schon alle Schlüssel" : "Besser geht es nicht", 1500);
        else if (p.coins < t.price(p, tool)) tell("Dafür fehlen noch " + (t.price(p, tool) - p.coins) + " Münzen", 1500);
        else command(Treasure.BUY | tool << Treasure.NUMBER);
    }

    @SuppressLint("ClickableViewAccessibility") // Steuerung ueber Tasten geht ebenfalls, siehe onKeyDown
    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex();
        float px = e.getX(i), py = e.getY(i);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                requestUnbufferedDispatch(e);
                if (panel != NOTHING && tapCard(px, py)) break;
                if (Math.hypot(px - buildX(), py - buildY()) < 34 * dp) toggleBuilding();
                else if (near && Math.hypot(px - tradeX(), py - tradeY()) < 34 * dp) panel = panel == TRADING ? NOTHING : TRADING;
                else if (drill && Math.hypot(px - drillX(), py - drillY()) < 33 * dp) panel = panel == TROOPS ? NOTHING : TROOPS;
                else if (px >= getWidth() / 2f) {
                    if (worker >= 0) break;
                    worker = e.getPointerId(i);
                    working = true;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                } else if (stick < 0) {
                    stick = e.getPointerId(i);
                    originX = pad ? padX : px;
                    originY = pad ? padY : py;
                    drag(px, py);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                int s = e.findPointerIndex(stick);
                if (stick >= 0 && s >= 0) drag(e.getX(s), e.getY(s));
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(i) == stick) {
                    stick = -1;
                    dir = 0;
                } else if (e.getPointerId(i) == worker) {
                    worker = -1;
                    working = false;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                stick = worker = -1;
                dir = 0;
                working = false;
                break;
            default:
        }
        send();
        return true;
    }

    private void drag(float x, float y) {
        fingerX = x;
        fingerY = y;
        float dx = x - originX, dy = y - originY, far = (float) Math.hypot(dx, dy), limit = 34 * dp * size;
        if (far < 8 * dp * size) {
            if (far < 4 * dp * size) dir = 0;
            return;
        }
        dir = 1 + Math.floorMod(Math.round((float) (Math.atan2(dy, dx) * 16 / Math.PI)), 32);
        if (!pad && far > limit) {
            originX = x - dx / far * limit;
            originY = y - dy / far * limit;
        }
    }

    private static int key(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_W: return 1;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_D: return 2;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_S: return 4;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_A: return 8;
            default: return 0;
        }
    }

    private void keyed() {
        int x = (keys >> 1 & 1) - (keys >> 3 & 1), y = (keys >> 2 & 1) - (keys & 1);
        dir = x == 0 && y == 0 ? 0 : 1 + Math.floorMod(Math.round((float) (Math.atan2(y, x) * 16 / Math.PI)), 32);
        send();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        int k = key(code);
        if (k != 0) {
            keys |= k;
            keyed();
        } else if (code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER) {
            working = true;
            send();
        } else if ((code == KeyEvent.KEYCODE_B || code == KeyEvent.KEYCODE_BUTTON_B) && e.getRepeatCount() == 0) toggleBuilding();
        else if ((code == KeyEvent.KEYCODE_E || code == KeyEvent.KEYCODE_BUTTON_X) && e.getRepeatCount() == 0 && near) panel = panel == TRADING ? NOTHING : TRADING;
        else if (code == KeyEvent.KEYCODE_R && e.getRepeatCount() == 0 && drill) panel = panel == TROOPS ? NOTHING : TROOPS;
        else if (code >= KeyEvent.KEYCODE_1 && code <= KeyEvent.KEYCODE_9 && panel != NOTHING && e.getRepeatCount() == 0) { // Karten der Reihe nach
            int n = code - KeyEvent.KEYCODE_1;
            if (panel == BUILDING && n < cards()) build(n);
            else if (panel == TROOPS && n < cards()) troops(n);
            else if (panel == TRADING && n < 4) command(Treasure.SELL | n << Treasure.NUMBER);
            else if (panel == TRADING) buy(n - 4);
        } else return super.onKeyDown(code, e);
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        int k = key(code);
        if (k != 0) {
            keys &= ~k;
            keyed();
        } else if (code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER) {
            working = false;
            send();
        } else return super.onKeyUp(code, e);
        return true;
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
            insetLeft = insets.getDisplayCutout().getSafeInsetLeft();
            insetRight = insets.getDisplayCutout().getSafeInsetRight();
        }
        return insets;
    }

    /** Fuer die Erklaerseite: Stellen der nummerierten Bedienelemente. */
    float[] spots() {
        return new float[] {padX, padY - controls.radius(pad, size) - 4 * dp, workX() + 30 * dp, workY() - 34 * dp, buildX() - 30 * dp, buildY() - 14 * dp, tradeX() - 32 * dp, tradeY() - 14 * dp,
                getWidth() / 2f - 130 * dp, 24 * dp, getWidth() - insetRight - 132 * dp, 60 * dp};
    }

    // ---- Zeichnen ----

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        Session.View v = session.view;
        if (v == null || !(v.world instanceof Treasure)) return;
        Treasure t = (Treasure) v.world;
        long now = SystemClock.uptimeMillis();
        float passed = Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        Treasure.Settler me = v.slot < 0 ? null : t.settlers[v.slot];
        react(v, t, me, now);
        explore(v, t, me);
        pave(t, me, now);
        paths = false;
        for (boolean path : t.paths) paths |= path;
        tools = t.lasting() ? Treasure.TOOLS + 1 : Treasure.TOOLS;
        u = Math.max(getHeight() / 10.5f, getWidth() / 24f);
        float follow = 1 - (float) Math.exp(-passed * 24);
        for (int s = 0; s < Game.SLOTS; s++) {
            Treasure.Settler p = t.settlers[s];
            if (p == null) continue;
            float dx = p.x - shownX[s], dy = p.y - shownY[s];
            boolean jump = shownId[s] != p.id + 1 || Math.abs(dx) + Math.abs(dy) > 3;
            shownId[s] = p.id + 1;
            shownX[s] += jump ? dx : dx * follow;
            shownY[s] += jump ? dy : dy * follow;
        }
        for (Treasure.Soldier m : t.soldiers) {
            float dx = m.x - troopX[m.id], dy = m.y - troopY[m.id];
            boolean jump = Math.abs(dx) + Math.abs(dy) > 2;
            troopX[m.id] += jump ? dx : dx * follow;
            troopY[m.id] += jump ? dy : dy * follow;
        }
        boolean over = t.phase == Game.END;
        int looked = over && t.winner >= 0 ? t.winner : v.slot;
        eyeX = looked >= 0 ? shownX[looked] : N / 2f;
        eyeY = looked >= 0 ? shownY[looked] : N / 2f;

        int wx0 = (int) Math.floor(eyeX - getWidth() / 2f / u) - 1, wx1 = (int) (eyeX + getWidth() / 2f / u) + 1;
        int wy0 = (int) Math.floor(eyeY - getHeight() / 2f / u) - 1, wy1 = (int) (eyeY + getHeight() / 2f / u) + 2;
        int x0 = Math.max(0, wx0), x1 = Math.min(N - 1, wx1), y0 = Math.max(0, wy0), y1 = Math.min(N - 1, wy1); // was davon auf der Karte liegt
        paint.setStyle(Paint.Style.FILL);
        for (int y = wy0; y <= wy1; y++) for (int x = wx0; x <= wx1; x++) if (seen(x, y)) ground(c, t, x, y, now);
        if (me != null && t.phase == Game.PLAY) hints(c, t, me, now);
        for (int y = y0; y <= y1; y++) { // von hinten nach vorn
            for (int i = 0; i < t.many; i++) if (t.land.homes[i] / N == y && seen(t.land.homes[i] % N, y)) base(c, v, t, i);
            for (int x = x0; x <= x1; x++) if (seen(x, y)) thing(c, t, x, y, now);
            for (Treasure.House h : t.houses) if (h.cell / N == y && seen(h.cell % N, y)) {
                house(c, h.type, sx(Island.x(h.cell)), sy(Island.y(h.cell)), u * 0.62f, Figures.COLORS[h.owner]);
                worker(c, t, h, now);
                damage(c, t, h, now);
            }
            for (Treasure.Soldier m : t.soldiers) if (!m.housed && (int) troopY[m.id] == y && (m.owner == v.slot || seen((int) troopX[m.id], y))) soldier(c, t, m, now);
            for (int s = 0; s < Game.SLOTS; s++) {
                Treasure.Settler p = t.settlers[s];
                if (p != null && !p.left && (int) shownY[s] == y && (s == v.slot || seen((int) shownX[s], y))) settler(c, v, t, p, s, now);
            }
        }
        fog(c, wx0, wy0, wx1, wy1);
        pointers(c, v, t, me);
        sides(c, v, t, me);
        alarm(c, v, t, now);
        message(c, v, t, me, now);
        postInvalidateOnAnimation();
    }

    private float sx(float x) { return getWidth() / 2f + (x - eyeX) * u; }
    private float sy(float y) { return getHeight() / 2f + (y - eyeY) * u; }
    /** Neben der Karte liegt Meer, so bekannt wie das naechste Feld. */
    private boolean seen(int x, int y) { return seen[Math.max(0, Math.min(N - 1, y)) * N + Math.max(0, Math.min(N - 1, x))]; }

    /** Zufaellig wirkende, aber feste Zahl je Feld. */
    private static int hash(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return (h ^ h >>> 16) & 1023;
    }

    /** Deckt auf, was die eigene Figur und die eigenen Haeuser sehen; am Ende und fuer Zuschauer liegt alles offen. */
    private void explore(Session.View v, Treasure t, Treasure.Settler me) {
        String key = t.game + "/" + t.round;
        if (!key.equals(explored)) {
            explored = key;
            Arrays.fill(seen, false);
            workplaces.clear();
        }
        if (me == null || t.phase == Game.END) {
            Arrays.fill(seen, true);
            return;
        }
        look(me.x, me.y, 4.6f + 1.8f * me.level[Treasure.SCOPE]);
        look(Island.x(t.home(me)), Island.y(t.home(me)), 5.2f);
        for (Treasure.House h : t.houses) if (h.owner == v.slot) look(Island.x(h.cell), Island.y(h.cell), h.type == Treasure.TOWER ? 12.5f : 4);
    }

    /** Was schon aufgedeckt ist, zum Aufheben. */
    byte[] remember() {
        ByteBuffer b = ByteBuffer.allocate(4 + explored.length() * 2 + seen.length).putInt(explored.length());
        for (char x : explored.toCharArray()) b.putChar(x);
        for (boolean s : seen) b.put((byte) (s ? 1 : 0));
        return b.array();
    }

    void recall(byte[] kept) {
        if (kept == null || kept.length < 4 + seen.length) return;
        ByteBuffer b = ByteBuffer.wrap(kept);
        int n = b.getInt();
        if (n < 0 || kept.length != 4 + n * 2 + seen.length) return;
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < n; i++) key.append(b.getChar());
        explored = key.toString();
        for (int i = 0; i < seen.length; i++) seen[i] = b.get() != 0;
    }

    /** Fuer gestellte Bilder: mehr aufdecken, als die Figur gerade sieht. */
    void reveal(float far) {
        Treasure t = (Treasure) session.view.world;
        explored = t.game + "/" + t.round;
        Arrays.fill(seen, false);
        Treasure.Settler me = t.settlers[session.view.slot];
        look(me.x, me.y, far);
    }

    private void look(float x, float y, float far) {
        for (int cy = Math.max(0, (int) (y - far)); cy <= Math.min(N - 1, y + far); cy++)
            for (int cx = Math.max(0, (int) (x - far)); cx <= Math.min(N - 1, x + far); cx++)
                if (Math.hypot(cx + 0.5f - x, cy + 0.5f - y) < far) seen[cy * N + cx] = true;
    }

    private static boolean wet(Treasure t, int x, int y) { return x < 0 || y < 0 || x >= N || y >= N || t.land.kind[y * N + x] <= Island.WATER; }

    private void ground(Canvas c, Treasure t, int x, int y, long now) {
        boolean beyond = x < 0 || y < 0 || x >= N || y >= N;
        int cell = beyond ? 0 : y * N + x, kind = beyond ? Island.SEA : t.land.kind[cell], h = hash(x, y);
        float left = sx(x), top = sy(y);
        if (kind <= Island.WATER) {
            paint.setColor(kind == Island.SEA ? 0xFF1F5C93 : 0xFF3485C4);
            c.drawRect(left, top, left + u + 0.6f, top + u + 0.6f, paint);
            float wave = (float) Math.sin(now / 700.0 + h) * u * 0.12f;
            if (h % 3 == 0) {
                paint.setColor(0x38FFFFFF);
                c.drawRoundRect(left + u * 0.25f + wave, top + u * 0.45f, left + u * 0.7f + wave, top + u * 0.52f, u * 0.05f, u * 0.05f, paint);
            }
            paint.setColor(0xFFD9C48A); // Ufer
            float edge = u * 0.13f;
            if (!wet(t, x, y - 1)) c.drawRect(left, top, left + u + 0.6f, top + edge, paint);
            if (!wet(t, x, y + 1)) c.drawRect(left, top + u - edge * 0.6f, left + u + 0.6f, top + u + 0.6f, paint);
            if (!wet(t, x - 1, y)) c.drawRect(left, top, left + edge, top + u + 0.6f, paint);
            if (!wet(t, x + 1, y)) c.drawRect(left + u - edge, top, left + u + 0.6f, top + u + 0.6f, paint);
            if (kind == Island.WATER && t.changed(cell)) bridge(c, left, top, u, wet(t, x, y - 1) && wet(t, x, y + 1) && !(wet(t, x - 1, y) && wet(t, x + 1, y)) || bridged(t, x - 1, y) || bridged(t, x + 1, y), 255);
            return;
        }
        double middle = Math.hypot(x - N / 2f, y - N / 2f);
        boolean ruins = middle < 7;
        paint.setColor(ruins ? h % 2 == 0 ? 0xFF8C9478 : 0xFF858D72 : middle < 16.5 ? h % 2 == 0 ? 0xFF4C8A3E : 0xFF478439 : h % 2 == 0 ? 0xFF69B04E : 0xFF63A949);
        c.drawRect(left, top, left + u + 0.6f, top + u + 0.6f, paint);
        if (h % 7 == 0 && !ruins) { // Blumen
            paint.setColor(h % 3 == 0 ? 0xFFFFE27A : h % 3 == 1 ? 0xFFF7A8C4 : 0xFFFFFFFF);
            c.drawCircle(left + u * (0.2f + h % 60 / 100f), top + u * (0.25f + h % 50 / 100f), u * 0.055f, paint);
        } else if (h % 5 == 0) {
            stroke(ruins ? 0xFF727A60 : 0xFF3F7D34, u * 0.045f);
            float gx = left + u * (0.3f + h % 40 / 100f), gy = top + u * 0.7f;
            c.drawLine(gx, gy, gx - u * 0.08f, gy - u * 0.16f, paint);
            c.drawLine(gx, gy, gx + u * 0.08f, gy - u * 0.16f, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (t.paths[cell]) lane(c, t, x, y, left, top, h);
        else if (kind == Island.TREE && t.changed(cell)) { // Baumstumpf
            paint.setColor(0xFF7A5230);
            c.drawOval(left + u * 0.36f, top + u * 0.5f, left + u * 0.64f, top + u * 0.72f, paint);
            paint.setColor(0xFFD9B27C);
            c.drawOval(left + u * 0.38f, top + u * 0.48f, left + u * 0.62f, top + u * 0.64f, paint);
        }
    }

    /** Sandweg, verbunden mit den Wegen und Bruecken daneben. */
    private void lane(Canvas c, Treasure t, int x, int y, float left, float top, int h) {
        float in = u * 0.14f, right = left + u + 0.6f, low = top + u + 0.6f;
        paint.setColor(0xFFD8BC85);
        c.drawRoundRect(left + in, top + in, left + u - in, top + u - in, u * 0.2f, u * 0.2f, paint);
        if (leads(t, x - 1, y)) c.drawRect(left, top + in, left + u / 2, top + u - in, paint);
        if (leads(t, x + 1, y)) c.drawRect(left + u / 2, top + in, right, top + u - in, paint);
        if (leads(t, x, y - 1)) c.drawRect(left + in, top, left + u - in, top + u / 2, paint);
        if (leads(t, x, y + 1)) c.drawRect(left + in, top + u / 2, left + u - in, low, paint);
        paint.setColor(0xFFBFA06A); // Kiesel
        c.drawCircle(left + u * (0.3f + h % 30 / 100f), top + u * (0.32f + h % 20 / 100f), u * 0.05f, paint);
        c.drawCircle(left + u * (0.68f - h % 20 / 100f), top + u * 0.68f, u * 0.04f, paint);
    }

    private static boolean leads(Treasure t, int x, int y) { return x >= 0 && y >= 0 && x < N && y < N && (t.paths[y * N + x] || bridged(t, x, y)); }

    private static boolean bridged(Treasure t, int x, int y) { return x >= 0 && x < N && t.land.kind[y * N + x] == Island.WATER && t.changed(y * N + x); }

    /** Bretter und Gelaender ueberdecken sich nicht, so genuegen fuer die Vorschau durchscheinende Farben. */
    private void bridge(Canvas c, float left, float top, float u, boolean flat, int alpha) {
        int clear = alpha << 24;
        for (int i = 0; i < 4; i++) {
            float a = i * u / 4;
            paint.setColor(clear | (i % 2 == 0 ? 0xB98049 : 0xA87240));
            if (flat) c.drawRect(left + a, top + u * 0.16f, left + a + u * 0.23f, top + u * 0.84f, paint);
            else c.drawRect(left + u * 0.16f, top + a, left + u * 0.84f, top + a + u * 0.23f, paint);
        }
        paint.setColor(clear | 0x7A5230);
        for (int i = 0; i < 2; i++) {
            float b = i == 0 ? 0.06f : 0.84f;
            if (flat) c.drawRect(left, top + u * b, left + u, top + u * (b + 0.1f), paint);
            else c.drawRect(left + u * b, top, left + u * (b + 0.1f), top + u, paint);
        }
    }

    private void thing(Canvas c, Treasure t, int x, int y, long now) {
        int cell = y * N + x, h = hash(x, y);
        float cx = sx(x + 0.5f), cy = sy(y + 0.5f), shake = 0;
        if (cell == t.land.chest) {
            chest(c, cx, cy, u * 0.55f, t.opened(), now);
            return;
        }
        int at = t.at(cell);
        if (at < Island.TREE) return;
        for (Treasure.Settler p : t.settlers) if (p != null && p.target == cell && p.work > 0) shake = (float) Math.sin(p.work * 0.9) * u * 0.05f;
        if (at == Island.TREE) tree(c, cx + shake, cy, u * (0.92f + h % 20 / 100f), h);
        else rock(c, cx + shake, cy, u, at == Island.GRANITE, h);
    }

    private void tree(Canvas c, float x, float y, float u, int h) {
        paint.setColor(0x40000000);
        c.drawOval(x - u * 0.36f, y + u * 0.22f, x + u * 0.4f, y + u * 0.46f, paint);
        paint.setColor(0xFF7A5230);
        c.drawRect(x - u * 0.08f, y, x + u * 0.08f, y + u * 0.36f, paint);
        if (h % 3 == 0) { // Tanne
            for (int i = 0; i < 3; i++) {
                float top = y - u * (0.92f - i * 0.26f), wide = u * (0.24f + i * 0.09f);
                path.rewind();
                path.moveTo(x, top);
                path.lineTo(x + wide, top + u * 0.42f);
                path.lineTo(x - wide, top + u * 0.42f);
                path.close();
                paint.setColor(i == 1 ? 0xFF2B7449 : 0xFF266841);
                c.drawPath(path, paint);
            }
            return;
        }
        paint.setColor(0xFF2F7A34);
        c.drawCircle(x - u * 0.2f, y - u * 0.12f, u * 0.27f, paint);
        c.drawCircle(x + u * 0.2f, y - u * 0.1f, u * 0.27f, paint);
        c.drawCircle(x, y - u * 0.36f, u * 0.32f, paint);
        paint.setColor(0xFF43984A);
        c.drawCircle(x - u * 0.09f, y - u * 0.42f, u * 0.18f, paint);
        c.drawCircle(x - u * 0.24f, y - u * 0.16f, u * 0.13f, paint);
    }

    private void rock(Canvas c, float x, float y, float u, boolean granite, int h) {
        paint.setColor(0x40000000);
        c.drawOval(x - u * 0.42f, y + u * 0.14f, x + u * 0.46f, y + u * 0.44f, paint);
        float s = u * (granite ? 0.56f : 0.42f), lean = (h % 20 - 10) / 60f * u;
        path.rewind();
        path.moveTo(x - s * 0.95f, y + s * 0.65f);
        path.lineTo(x - s * 0.75f, y - s * 0.25f);
        path.lineTo(x - s * 0.1f + lean, y - s * (granite ? 1.15f : 0.8f));
        path.lineTo(x + s * 0.7f, y - s * 0.35f);
        path.lineTo(x + s * 0.95f, y + s * 0.65f);
        path.close();
        paint.setColor(granite ? 0xFF4A4458 : 0xFF87919B);
        c.drawPath(path, paint);
        path.rewind();
        path.moveTo(x - s * 0.75f, y - s * 0.25f);
        path.lineTo(x - s * 0.1f + lean, y - s * (granite ? 1.15f : 0.8f));
        path.lineTo(x + s * 0.05f, y + s * 0.05f);
        path.close();
        paint.setColor(granite ? 0xFF6C6480 : 0xFFB4BDC5);
        c.drawPath(path, paint);
        if (!granite) return;
        paint.setColor(0xFFB9A6E8);
        c.drawCircle(x + s * 0.4f, y + s * 0.15f, u * 0.04f, paint);
        c.drawCircle(x - s * 0.4f, y + s * 0.35f, u * 0.035f, paint);
    }

    private void chest(Canvas c, float x, float y, float r, boolean open, long now) {
        float glow = 0.85f + 0.15f * (float) Math.sin(now / 300.0);
        paint.setColor(0x30FFE08A);
        c.drawCircle(x, y, r * 1.9f * glow, paint);
        c.drawCircle(x, y, r * 1.35f * glow, paint);
        paint.setColor(0xFF7A4A22);
        c.drawRoundRect(x - r, y - r * 0.1f, x + r, y + r * 0.8f, r * 0.12f, r * 0.12f, paint);
        if (open) {
            paint.setColor(0xFFFFD45A);
            for (int i = -2; i <= 2; i++) c.drawCircle(x + i * r * 0.36f, y - r * (0.12f + 0.1f * (i & 1)), r * 0.26f, paint);
            paint.setColor(0xFF8F5A2B);
            c.drawRoundRect(x - r, y - r * 1.25f, x + r, y - r * 0.65f, r * 0.2f, r * 0.2f, paint);
        } else {
            paint.setColor(0xFF9A6230);
            area.set(x - r, y - r * 0.75f, x + r, y + r * 0.55f);
            c.drawArc(area, 180, 180, true, paint);
        }
        paint.setColor(0xFFE8B93A);
        c.drawRect(x - r * 0.72f, y - r * 0.05f, x - r * 0.54f, y + r * 0.8f, paint);
        c.drawRect(x + r * 0.54f, y - r * 0.05f, x + r * 0.72f, y + r * 0.8f, paint);
        c.drawRect(x - r * 0.16f, y - r * 0.12f, x + r * 0.16f, y + r * 0.28f, paint);
    }

    private void base(Canvas c, Session.View v, Treasure t, int sector) {
        int owner = -1;
        for (int s = 0; s < Game.SLOTS; s++) if (t.settlers[s] != null && t.settlers[s].sector == sector) owner = s;
        float x = sx(Island.x(t.land.homes[sector])), y = sy(Island.y(t.land.homes[sector]));
        int color = owner < 0 ? 0xFF8A95A0 : Figures.COLORS[owner];
        camp(c, x, y, u, color);
        if (owner >= 0) write(c, owner == v.slot ? "Deine Basis" : v.name(owner), x, y + u * 1.05f, Math.max(10 * dp, u * 0.27f), owner == v.slot ? 0xFFFFE08A : 0xFFFFFFFF, Paint.Align.CENTER);
    }

    private void camp(Canvas c, float x, float y, float u, int color) {
        paint.setColor(0x40000000);
        c.drawOval(x - u * 1.05f, y + u * 0.35f, x + u * 1.15f, y + u * 0.85f, paint);
        paint.setColor(0xFFE9DDC2);
        c.drawRect(x - u * 0.85f, y - u * 0.35f, x + u * 0.85f, y + u * 0.6f, paint);
        paint.setColor(0xFFCDBE9C);
        c.drawRect(x - u * 0.85f, y + u * 0.45f, x + u * 0.85f, y + u * 0.6f, paint);
        roof(c, x, y - u * 0.35f, u * 1.05f, u * 0.75f, color);
        paint.setColor(0xFF6B4526);
        c.drawRoundRect(x - u * 0.2f, y + u * 0.02f, x + u * 0.2f, y + u * 0.6f, u * 0.1f, u * 0.1f, paint);
        paint.setColor(0xFF8FC7E8);
        c.drawRect(x - u * 0.65f, y - u * 0.12f, x - u * 0.38f, y + u * 0.18f, paint);
        c.drawRect(x + u * 0.38f, y - u * 0.12f, x + u * 0.65f, y + u * 0.18f, paint);
        stroke(0xFF5B4630, u * 0.06f);
        c.drawLine(x, y - u * 1.1f, x, y - u * 1.65f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRect(x, y - u * 1.65f, x + u * 0.45f, y - u * 1.38f, paint);
    }

    private void roof(Canvas c, float x, float y, float wide, float high, int color) {
        path.rewind();
        path.moveTo(x - wide, y + high * 0.12f);
        path.lineTo(x - wide * 0.55f, y - high);
        path.lineTo(x + wide * 0.55f, y - high);
        path.lineTo(x + wide, y + high * 0.12f);
        path.close();
        paint.setColor(Figures.dull(color));
        c.drawPath(path, paint);
        path.rewind();
        path.moveTo(x - wide * 0.86f, y - high * 0.08f);
        path.lineTo(x - wide * 0.5f, y - high * 0.92f);
        path.lineTo(x + wide * 0.5f, y - high * 0.92f);
        path.lineTo(x + wide * 0.86f, y - high * 0.08f);
        path.close();
        paint.setColor(color);
        c.drawPath(path, paint);
    }

    /** Haus der Groesse r, auch fuer Karten und Erklaerseite. */
    private void house(Canvas c, int type, float x, float y, float r, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x40000000);
        c.drawOval(x - r * 0.85f, y + r * 0.42f, x + r * 0.95f, y + r * 0.85f, paint);
        if (type == Treasure.TOWER) {
            paint.setColor(0xFFB3A183);
            c.drawRect(x - r * 0.34f, y - r * 0.9f, x + r * 0.34f, y + r * 0.7f, paint);
            paint.setColor(0xFF7A5230);
            c.drawRect(x - r * 0.55f, y - r * 1.05f, x + r * 0.55f, y - r * 0.8f, paint);
            c.drawRect(x - r * 0.12f, y + r * 0.25f, x + r * 0.12f, y + r * 0.7f, paint);
            roof(c, x, y - r * 1.02f, r * 0.6f, r * 0.5f, color);
            return;
        }
        if (type == Treasure.BARRACKS) { // kleine Burg mit Fahne
            paint.setColor(0xFF8D97A1);
            c.drawRect(x - r * 0.85f, y - r * 0.35f, x + r * 0.85f, y + r * 0.7f, paint);
            for (int i = 0; i < 4; i++) c.drawRect(x + r * (i * 0.48f - 0.85f), y - r * 0.6f, x + r * (i * 0.48f - 0.59f), y - r * 0.33f, paint);
            paint.setColor(0xFF737D87);
            c.drawRect(x - r * 0.85f, y + r * 0.52f, x + r * 0.85f, y + r * 0.7f, paint);
            paint.setColor(0xFF4A3420);
            c.drawRoundRect(x - r * 0.24f, y + r * 0.08f, x + r * 0.24f, y + r * 0.7f, r * 0.2f, r * 0.2f, paint);
            sword(c, x - r * 0.52f, y + r * 0.12f, r * 0.26f, 0.7f);
            sword(c, x + r * 0.52f, y + r * 0.12f, r * 0.26f, -0.7f);
            stroke(0xFF5B4630, r * 0.08f);
            c.drawLine(x, y - r * 0.4f, x, y - r * 1.15f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            c.drawRect(x, y - r * 1.15f, x + r * 0.6f, y - r * 0.78f, paint);
            return;
        }
        if (type == Treasure.MARKET) { // Marktstand
            paint.setColor(0xFF7A5230);
            c.drawRect(x - r * 0.8f, y - r * 0.4f, x - r * 0.68f, y + r * 0.7f, paint);
            c.drawRect(x + r * 0.68f, y - r * 0.4f, x + r * 0.8f, y + r * 0.7f, paint);
            c.drawRect(x - r * 0.8f, y + r * 0.2f, x + r * 0.8f, y + r * 0.7f, paint);
            for (int i = 0; i < 3; i++) coin(c, x + (i - 1) * r * 0.42f, y + r * 0.1f, r * 0.17f);
            for (int i = 0; i < 6; i++) {
                paint.setColor(i % 2 == 0 ? color : 0xFFFFFFFF);
                c.drawRect(x + r * (i * 0.32f - 0.96f), y - r * 0.8f, x + r * (i * 0.32f - 0.64f), y - r * 0.2f, paint);
            }
            return;
        }
        paint.setColor(type == Treasure.LUMBER ? 0xFFA8743F : type == Treasure.QUARRY ? 0xFFA3ADB6 : 0xFFD8B98A);
        c.drawRect(x - r * 0.72f, y - r * 0.25f, x + r * 0.72f, y + r * 0.7f, paint);
        if (type == Treasure.LUMBER) {
            paint.setColor(0xFF8A5C30);
            for (int i = 0; i < 3; i++) c.drawRect(x - r * 0.72f, y + r * (i * 0.3f - 0.02f), x + r * 0.72f, y + r * (i * 0.3f + 0.05f), paint);
        }
        roof(c, x, y - r * 0.22f, r * 0.92f, r * 0.6f, color);
        if (type == Treasure.STORE) {
            paint.setColor(0xFF8A5C30);
            c.drawRect(x - r * 0.4f, y + r * 0.05f, x + r * 0.4f, y + r * 0.7f, paint);
            stroke(0xFFE9DDC2, r * 0.07f);
            c.drawLine(x - r * 0.4f, y + r * 0.05f, x + r * 0.4f, y + r * 0.7f, paint);
            c.drawLine(x + r * 0.4f, y + r * 0.05f, x - r * 0.4f, y + r * 0.7f, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (type == Treasure.LUMBER) axe(c, x, y + r * 0.3f, r * 0.42f, 0xFFE8EDF1, 0xFF5B3A1E);
        else pick(c, x, y + r * 0.3f, r * 0.42f, 0xFF4F5A64, 0xFF7A5230);
    }

    private void sword(Canvas c, float x, float y, float r, float lean) {
        c.save();
        c.rotate((float) Math.toDegrees(lean), x, y);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFE8EDF1);
        c.drawRect(x - r * 0.13f, y - r * 1.2f, x + r * 0.13f, y + r * 0.35f, paint);
        paint.setColor(0xFFE8B93A);
        c.drawRect(x - r * 0.4f, y + r * 0.3f, x + r * 0.4f, y + r * 0.5f, paint);
        paint.setColor(0xFF7A5230);
        c.drawRect(x - r * 0.1f, y + r * 0.5f, x + r * 0.1f, y + r * 0.9f, paint);
        c.restore();
    }

    private void bar(Canvas c, float x, float y, float half, float part, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xB014181C);
        c.drawRoundRect(x - half - dp, y - dp, x + half + dp, y + 5 * dp, 3 * dp, 3 * dp, paint);
        paint.setColor(color);
        c.drawRoundRect(x - half, y, x - half + 2 * half * Math.min(1, part), y + 4 * dp, 2 * dp, 2 * dp, paint);
    }

    /** Schaden, Ausbildung in der Kaserne und Schuesse vom Turm. */
    private void damage(Canvas c, Treasure t, Treasure.House h, long now) {
        float x = sx(Island.x(h.cell)), y = sy(Island.y(h.cell));
        if (h.hp < Treasure.WALLS) {
            bar(c, x, y - u * 0.85f, u * 0.4f, h.hp / (float) Treasure.WALLS, h.hp < Treasure.WALLS / 3 ? 0xFFFF6A50 : 0xFF7ED36B);
            if (h.hp < Treasure.WALLS * 2 / 3) for (int i = 0; i < 3; i++) { // Rauch
                float rise = (now / 900f + i / 3f) % 1;
                paint.setColor((int) (110 * (1 - rise)) << 24 | 0x2A2A2A);
                c.drawCircle(x + u * (0.15f + 0.12f * i - 0.2f), y - u * (0.4f + rise * 0.8f), u * (0.1f + rise * 0.14f), paint);
            }
        }
        if (h.type == Treasure.BARRACKS) { // so viele warten drin
            int rest = 0;
            for (Treasure.Soldier m : t.soldiers) if (m.housed && m.owner == h.owner && Math.hypot(m.x - Island.x(h.cell), m.y - Island.y(h.cell)) < 1) rest++;
            if (rest > 0) {
                paint.setColor(0xD014181C);
                c.drawCircle(x + u * 0.45f, y + u * 0.2f, 8 * dp, paint);
                write(c, String.valueOf(rest), x + u * 0.45f, y + u * 0.2f + 4 * dp, 11 * dp, TEXT, Paint.Align.CENTER);
            }
        }
        if (h.type == Treasure.BARRACKS && h.clock > 0) bar(c, x, y + u * 0.5f, u * 0.4f, h.clock / (float) Treasure.DRILL, 0xFFFFE08A);
        Treasure.Soldier foe = h.type == Treasure.TOWER && h.clock > 13 ? t.target(h) : null;
        if (foe == null) return;
        float part = (20 - h.clock) / 7f, ax = x, ay = y - u * 0.6f, bx = sx(foe.x), by = sy(foe.y);
        stroke(0xFFFFE9C0, 2.5f * dp);
        c.drawLine(ax + (bx - ax) * part * 0.8f, ay + (by - ay) * part * 0.8f, ax + (bx - ax) * Math.min(1, part * 0.8f + 0.2f), ay + (by - ay) * Math.min(1, part * 0.8f + 0.2f), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void soldier(Canvas c, Treasure t, Treasure.Soldier m, long now) {
        boolean walking = Math.abs(m.x - troopX[m.id]) + Math.abs(m.y - troopY[m.id]) > 0.02f;
        trooper(c, sx(troopX[m.id]), sy(troopY[m.id]) - (walking ? (float) Math.abs(Math.sin(now / 90.0 + m.id)) * u * 0.05f : 0), u * 0.2f, Figures.COLORS[m.owner], m.face > 8 && m.face < 24,
                m.fighting ? (float) Math.sin(now / 70.0) * 0.9f : 0.25f, m.kind);
        if (m.fighting && m.kind == Treasure.ARCHER) arrow(c, t, m, now);
        if (m.hp < Treasure.BRAVE) bar(c, sx(troopX[m.id]), sy(troopY[m.id]) - u * 0.52f, u * 0.2f, m.hp / (float) Treasure.BRAVE, 0xFF7ED36B);
    }

    /** Fliegender Pfeil zum Ziel des Bogenschuetzen. */
    private void arrow(Canvas c, Treasure t, Treasure.Soldier m, long now) {
        Treasure.Soldier foe = t.aim(m);
        Treasure.House prey = foe != null || !m.with ? null : t.prey(m);
        if (foe == null && prey == null) return;
        int pause = foe != null ? 667 : 3000; // wie oft er schiesst
        float part = (now + m.id * 97) % pause / 300f;
        if (part > 1) return;
        float ax = sx(troopX[m.id]), ay = sy(troopY[m.id]), bx = sx(foe != null ? foe.x : Island.x(prey.cell)), by = sy(foe != null ? foe.y : Island.y(prey.cell));
        float dx = bx - ax, dy = by - ay, far = Math.max(1, (float) Math.hypot(dx, dy)), x = ax + dx * part, y = ay + dy * part - (float) Math.sin(part * Math.PI) * u * 0.3f;
        stroke(0xFFFFE9C0, 2 * dp);
        c.drawLine(x, y, x - dx / far * u * 0.35f, y - dy / far * u * 0.35f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void trooper(Canvas c, float x, float y, float r, int color, boolean left, float swing, int kind) {
        int way = left ? -1 : 1;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x40000000);
        c.drawOval(x - r * 0.9f, y + r * 1.2f, x + r * 0.9f, y + r * 1.65f, paint);
        paint.setColor(Figures.dull(color));
        c.drawRoundRect(x - r * 0.7f, y - r * 0.1f, x + r * 0.7f, y + r * 1.4f, r * 0.4f, r * 0.4f, paint);
        paint.setColor(0xFFF0C9A0);
        c.drawCircle(x, y - r * 0.55f, r * 0.66f, paint);
        paint.setColor(kind == Treasure.ARCHER ? 0xFF4E7A3A : 0xFFC3CCD4); // Helm oder gruene Kapuze mit Busch in der Farbe des Anfuehrers
        area.set(x - r * 0.8f, y - r * 1.4f, x + r * 0.8f, y + r * 0.2f);
        c.drawArc(area, 180, 180, true, paint);
        paint.setColor(color);
        c.drawRoundRect(x - r * 0.18f, y - r * 1.8f, x + r * 0.18f, y - r * 0.9f, r * 0.15f, r * 0.15f, paint);
        if (kind == Treasure.ARCHER) { // Bogen statt Schwert und Schild
            float bx = x + way * r * 0.75f, by = y + r * 0.35f;
            stroke(0xFF8A5A2E, r * 0.24f);
            area.set(bx - r * 0.75f, by - r * 1.1f, bx + r * 0.75f, by + r * 1.1f);
            c.drawArc(area, left ? 100 : -80, 160, false, paint);
            stroke(0xFFE8EDF1, r * 0.09f);
            c.drawLine(bx, by - r * 1.05f, bx, by + r * 1.05f, paint);
            c.drawLine(bx - way * r * 0.5f, by, bx + way * r * 0.95f, by, paint);
            paint.setStyle(Paint.Style.FILL);
            return;
        }
        sword(c, x + way * r * 0.95f, y + r * 0.2f, r * 0.85f, way * swing);
        paint.setColor(color);
        c.drawCircle(x - way * r * 0.6f, y + r * 0.6f, r * 0.48f, paint);
        paint.setColor(0xFFE8EDF1);
        c.drawCircle(x - way * r * 0.6f, y + r * 0.6f, r * 0.2f, paint);
    }

    /** Welcher Baum oder Fels fuer dieses Haus der naechste ist; nur ab und zu neu gesucht. */
    private int workplace(Treasure t, Treasure.House h, long now) {
        int[] known = workplaces.get(h.cell);
        if (known == null || now - known[1] > 700 || known[0] >= 0 && t.at(known[0]) < Island.TREE) workplaces.put(h.cell, known = new int[] {t.workplace(h.type, h.cell), (int) now});
        return known[0];
    }

    /** Holzfaeller und Steinbrecher pendeln zwischen ihrem Haus und dem naechsten Baum oder Fels. */
    private void worker(Canvas c, Treasure t, Treasure.House h, long now) {
        if (h.type > Treasure.QUARRY || t.settlers[h.owner] == null) return;
        float part = h.clock / (float) Treasure.period(h.type, t.settlers[h.owner].level[Treasure.CREW]), hx = Island.x(h.cell), hy = Island.y(h.cell) + 0.45f, x, y;
        int goal = workplace(t, h, now);
        if (goal < 0) {
            write(c, h.type == Treasure.LUMBER ? "keine Bäume" : "keine Felsen", sx(hx), sy(hy - 1.4f), Math.max(9 * dp, u * 0.24f), 0xFFFFB454, Paint.Align.CENTER);
            return;
        }
        float way = part < 0.35f ? part / 0.35f : part < 0.65f ? 1 : (1 - part) / 0.35f, gx = Island.x(goal), gy = Island.y(goal) + 0.3f;
        double gap = Math.max(1, Math.hypot(gx - hx, gy - hy)); // bleibt davor stehen
        x = hx + (gx - hx) * way * (float) (1 - 0.6 / gap);
        y = hy + (gy - hy) * way * (float) (1 - 0.6 / gap);
        float bob = (float) Math.abs(Math.sin(now / 120.0)) * u * 0.05f, px = sx(x), py = sy(y) - bob, r = u * 0.15f;
        paint.setColor(0xFF4A5661);
        c.drawRoundRect(px - r * 0.8f, py - r * 0.2f, px + r * 0.8f, py + r * 1.5f, r * 0.5f, r * 0.5f, paint);
        paint.setColor(0xFFF0C9A0);
        c.drawCircle(px, py - r * 0.7f, r * 0.75f, paint);
        paint.setColor(Figures.COLORS[h.owner]);
        area.set(px - r * 0.85f, py - r * 1.6f, px + r * 0.85f, py);
        c.drawArc(area, 180, 180, true, paint);
        if (part >= 0.35f && part <= 0.65f) { // schwingt das Werkzeug
            float side = gx < x ? -1 : 1;
            c.save();
            c.rotate((float) Math.sin(now / 110.0) * 40 * side, px + side * r * 1.2f, py + r * 0.6f);
            if (h.type == Treasure.LUMBER) axe(c, px + side * r * 1.2f, py + r * 0.2f, r * 0.9f, 0xFFDCE4EA, 0xFF7A5230);
            else pick(c, px + side * r * 1.2f, py + r * 0.2f, r * 0.9f, 0xFFDCE4EA, 0xFF7A5230);
            c.restore();
        } else if (part > 0.65f) {
            if (h.type == Treasure.LUMBER) log(c, px, py + r * 0.4f, r * 1.1f);
            else stone(c, px + r, py + r * 0.6f, r * 0.8f);
        }
    }

    private void settler(Canvas c, Session.View v, Treasure t, Treasure.Settler p, int s, long now) {
        float x = sx(shownX[s]), y = sy(shownY[s]) - u * 0.12f, r = u * 0.36f;
        int look = p.face < 4 || p.face >= 28 ? World.RIGHT : p.face < 12 ? World.DOWN : p.face < 20 ? World.LEFT : World.UP;
        boolean walking = Math.abs(p.x - shownX[s]) + Math.abs(p.y - shownY[s]) > 0.03f, busy = p.work > 0 && p.target >= 0;
        if (p.talent == World.RUNNER && walking)
            for (int i = 2; i > 0; i--) {
                double a = p.face * Math.PI / 16;
                float bx = x - (float) Math.cos(a) * u * 0.28f * i, by = y - (float) Math.sin(a) * u * 0.28f * i;
                int trail = c.saveLayerAlpha(bx - u, by - u, bx + u, by + u, 100 - i * 30);
                figures.figure(c, s, bx, by, r, look, 0, p.gloomy());
                c.restoreToCount(trail);
            }
        figures.figure(c, s, x, y, r, look, walking ? (float) Math.sin(now / 60.0) : 0, p.gloomy());
        figures.outfit(c, p.talent, x, y, r, look, now);
        if (p.crown) figures.crown(c, s, x, y, r);
        if (p.gloomy()) figures.misery(c, x, y, r, look, now);
        if (busy) { // Werkzeug schwingen und Fortschritt zeigen
            float tx = sx(Island.x(p.target)), ty = sy(Island.y(p.target)), far = (float) Math.max(1, Math.hypot(tx - x, ty - y));
            c.save();
            float hx = x + (tx - x) / far * u * 0.45f, hy = y + (ty - y) / far * u * 0.35f;
            c.rotate((float) Math.sin(p.work * 0.55) * 38 * (tx < x ? -1 : 1), hx, hy + u * 0.2f);
            int at = t.at(p.target);
            if (at == Island.TREE) axe(c, hx, hy, u * 0.24f, 0xFFDCE4EA, 0xFF7A5230);
            else if (at >= Island.ROCK) pick(c, hx, hy, u * 0.24f, 0xFFDCE4EA, 0xFF7A5230);
            else if (at == Island.WATER) log(c, hx, hy, u * 0.2f);
            c.restore();
            float done = Math.min(1, p.work / (float) Math.max(1, t.effort(p, p.target))), half = u * 0.42f, top = ty - u * 0.95f;
            paint.setColor(0xB014181C);
            c.drawRoundRect(tx - half - 2 * dp, top - 2 * dp, tx + half + 2 * dp, top + 8 * dp, 5 * dp, 5 * dp, paint);
            paint.setColor(p.target == t.land.chest ? 0xFFFFD45A : 0xFF7ED36B);
            c.drawRoundRect(tx - half, top, tx - half + 2 * half * done, top + 6 * dp, 3 * dp, 3 * dp, paint);
        }
        if (s != v.slot) write(c, v.name(s), x, y - r * 1.75f, Math.max(9 * dp, u * 0.25f), 0xFFFFFFFF, Paint.Align.CENTER);
        else if (t.phase == Game.COUNTDOWN) {
            float tip = y - r * (1.7f + 0.2f * (float) Math.sin(now / 130.0));
            path.rewind();
            path.moveTo(x, tip);
            path.lineTo(x - r * 0.6f, tip - r * 0.75f);
            path.lineTo(x + r * 0.6f, tip - r * 0.75f);
            path.close();
            paint.setColor(0xFFFFFFFF);
            c.drawPath(path, paint);
        }
    }

    /** Hebt hervor, woran gearbeitet oder wo gebaut wuerde. */
    private void hints(Canvas c, Treasure t, Treasure.Settler me, long now) {
        int spot = panel == BUILDING ? t.spot(me) : -1, cell = t.reach(me);
        if (spot >= 0) frame(c, spot, 0xFFFFE08A, now); // Bauplatz fuer Haeuser
        if (cell < 0) {
            if (working && t.land.kind[t.front(me)] == Island.SEA) tell("Das offene Meer ist zu tief für eine Brücke", 2000);
            return;
        }
        boolean can = t.effort(me, cell) > 0;
        if (!can && working) { // sagt, was fehlt
            if (cell == t.land.chest && t.guarded(me)) tell("Fremde Soldaten bei der Truhe! Besiege sie zuerst", 2500);
            else if (cell == t.land.chest) tell("Die Truhe hat " + Treasure.KEYS + " Schlösser, dir fehlen noch " + (Treasure.KEYS - me.keys) + " Schlüssel", 3000);
            else if (t.at(cell) == Island.GRANITE) tell("Granit! Dafür brauchst du eine Hacke der Stufe " + t.strength() + ". Die gibt es an deiner Basis", 3000);
            else if (t.at(cell) == Island.WATER) tell("Eine Brücke kostet " + Treasure.BRIDGE_WOOD + " Holz und " + Treasure.BRIDGE_STONE + " Steine", 2000);
        }
        boolean water = t.at(cell) == Island.WATER && !t.changed(cell);
        // Der Knopf zum Arbeiten geht auch bei offenen Karten, also bleibt auch die Bruecke immer sichtbar
        if (panel != BUILDING || water) frame(c, cell, can ? 0xD0FFFFFF : 0x90FF8A70, now);
        if (!water) return;
        int x = cell % N, y = cell / N;
        boolean flat = Math.abs(me.x - x - 0.5f) > Math.abs(me.y - y - 0.5f); // in der Richtung, in der man hinueberginge
        bridge(c, sx(x), sy(y), u, flat, 170);
    }

    private void frame(Canvas c, int cell, int color, long now) {
        float left = sx(cell % N), top = sy(cell / N), in = u * (0.04f + 0.03f * (float) Math.sin(now / 200.0));
        stroke(color, 2.2f * dp);
        c.drawRoundRect(left + in, top + in, left + u - in, top + u - in, u * 0.15f, u * 0.15f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Dunkle Wolken ueber allem Unbekannten; am Rand rund. */
    private void fog(Canvas c, int x0, int y0, int x1, int y1) {
        for (int pass = 0; pass < 2; pass++)
            for (int y = y0 - 1; y <= y1 + 1; y++)
                for (int x = x0 - 1; x <= x1 + 1; x++) {
                    if (seen(x, y)) continue;
                    boolean edge = seen(x - 1, y) || seen(x + 1, y) || seen(x, y - 1) || seen(x, y + 1) || seen(x - 1, y - 1) || seen(x + 1, y + 1) || seen(x - 1, y + 1) || seen(x + 1, y - 1);
                    if (edge == (pass == 1)) continue;
                    float cx = sx(x + 0.5f), cy = sy(y + 0.5f);
                    if (edge) {
                        paint.setColor(0xFF2C3642);
                        c.drawCircle(cx, cy, u * (0.72f + hash(x, y) % 12 / 100f), paint);
                    } else {
                        paint.setColor(hash(x, y) % 5 == 0 ? 0xFF222B35 : 0xFF1F2831);
                        c.drawRect(cx - u / 2, cy - u / 2, cx + u / 2 + 0.6f, cy + u / 2 + 0.6f, paint);
                    }
                }
    }

    /** Pfeile am Rand zur eigenen Basis und zur Inselmitte. */
    private void pointers(Canvas c, Session.View v, Treasure t, Treasure.Settler me) {
        if (me == null || t.phase == Game.END) return;
        pointer(c, Island.x(t.home(me)), Island.y(t.home(me)), BASE, Figures.COLORS[v.slot]);
        pointer(c, N / 2f, N / 2f, CHEST, 0xFFFFD45A);
    }

    private void pointer(Canvas c, float x, float y, int icon, int color) {
        float dx = (x - eyeX) * u, dy = (y - eyeY) * u, w = getWidth() / 2f - insetRight - 34 * dp, h = getHeight() / 2f - 34 * dp;
        if (Math.abs(dx) < getWidth() / 2f - u && Math.abs(dy) < getHeight() / 2f - u) return;
        float scale = Math.min(w / Math.max(1, Math.abs(dx)), h / Math.max(1, Math.abs(dy))), px = getWidth() / 2f + dx * scale, py = getHeight() / 2f + dy * scale;
        float far = (float) Math.hypot(dx, dy), ax = dx / far, ay = dy / far, r = 15 * dp;
        path.rewind();
        path.moveTo(px + ax * r * 1.7f, py + ay * r * 1.7f);
        path.lineTo(px + ax * r * 0.7f - ay * r * 0.75f, py + ay * r * 0.7f + ax * r * 0.75f);
        path.lineTo(px + ax * r * 0.7f + ay * r * 0.75f, py + ay * r * 0.7f - ax * r * 0.75f);
        path.close();
        paint.setColor(color);
        c.drawPath(path, paint);
        paint.setColor(0xD014181C);
        c.drawCircle(px, py, r, paint);
        icon(c, icon, px, py, r * 0.62f);
    }

    // ---- Zeichen ----

    private void axe(Canvas c, float x, float y, float r, int metal, int wood) {
        stroke(wood, r * 0.22f);
        c.drawLine(x - r * 0.55f, y + r * 0.8f, x + r * 0.35f, y - r * 0.75f, paint);
        paint.setStyle(Paint.Style.FILL);
        path.rewind();
        path.moveTo(x, y - r * 0.85f);
        path.lineTo(x + r * 0.55f, y - r * 0.5f);
        path.cubicTo(x + r * 0.95f, y - r * 0.2f, x + r * 0.9f, y + r * 0.3f, x + r * 0.55f, y + r * 0.45f);
        path.cubicTo(x + r * 0.5f, y + r * 0.1f, x + r * 0.2f, y - r * 0.1f, x - r * 0.2f, y - r * 0.3f);
        path.close();
        paint.setColor(metal);
        c.drawPath(path, paint);
    }

    private void pick(Canvas c, float x, float y, float r, int metal, int wood) {
        stroke(wood, r * 0.22f);
        c.drawLine(x - r * 0.6f, y + r * 0.8f, x + r * 0.35f, y - r * 0.45f, paint);
        stroke(metal, r * 0.28f);
        path.rewind();
        path.moveTo(x - r * 0.6f, y - r * 0.7f);
        path.cubicTo(x + r * 0.1f, y - r * 0.95f, x + r * 0.8f, y - r * 0.3f, x + r * 0.75f, y + r * 0.45f);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void coin(Canvas c, float x, float y, float r) {
        paint.setColor(0xFFC98F1E);
        c.drawCircle(x, y + r * 0.12f, r, paint);
        paint.setColor(0xFFFFD45A);
        c.drawCircle(x, y, r, paint);
        paint.setColor(0xFFE8B93A);
        c.drawCircle(x, y, r * 0.62f, paint);
    }

    private void log(Canvas c, float x, float y, float r) {
        paint.setColor(0xFF8A5C30);
        c.drawRoundRect(x - r, y - r * 0.38f, x + r * 0.8f, y + r * 0.38f, r * 0.2f, r * 0.2f, paint);
        paint.setColor(0xFFE0B984);
        c.drawOval(x + r * 0.5f, y - r * 0.38f, x + r, y + r * 0.38f, paint);
        paint.setColor(0xFFB98049);
        c.drawOval(x + r * 0.64f, y - r * 0.18f, x + r * 0.86f, y + r * 0.18f, paint);
    }

    private void stone(Canvas c, float x, float y, float r) {
        path.rewind();
        path.moveTo(x - r, y + r * 0.6f);
        path.lineTo(x - r * 0.7f, y - r * 0.3f);
        path.lineTo(x, y - r * 0.75f);
        path.lineTo(x + r * 0.8f, y - r * 0.25f);
        path.lineTo(x + r, y + r * 0.6f);
        path.close();
        paint.setColor(0xFF9BA6B0);
        c.drawPath(path, paint);
        path.rewind();
        path.moveTo(x - r * 0.7f, y - r * 0.3f);
        path.lineTo(x, y - r * 0.75f);
        path.lineTo(x + r * 0.1f, y + r * 0.05f);
        path.close();
        paint.setColor(0xFFCBD3DA);
        c.drawPath(path, paint);
    }

    /** Zeichen fuer Startitems, Karten und Erklaerseite. */
    void icon(Canvas c, int kind, float x, float y, float r) {
        paint.setStyle(Paint.Style.FILL);
        switch (kind) {
            case Treasure.WOOD:
                log(c, x - r * 0.1f, y + r * 0.35f, r * 0.85f);
                log(c, x + r * 0.1f, y - r * 0.3f, r * 0.75f);
                break;
            case Treasure.STONE: stone(c, x, y + r * 0.05f, r * 0.85f); break;
            case Treasure.COINS:
                coin(c, x - r * 0.3f, y + r * 0.25f, r * 0.5f);
                coin(c, x + r * 0.3f, y - r * 0.2f, r * 0.55f);
                break;
            case Treasure.GOOD_AXE: axe(c, x, y, r * 0.95f, 0xFFDCE4EA, 0xFFA8743F); break;
            case Treasure.GOOD_PICK: pick(c, x, y, r * 0.95f, 0xFFDCE4EA, 0xFFA8743F); break;
            case Treasure.GOOD_BOOTS:
                for (int i = 0; i < 2; i++) {
                    float bx = x + (i - 0.6f) * r * 0.85f, by = y + (i - 0.5f) * r * 0.2f;
                    paint.setColor(0xFFB5532E);
                    c.drawRoundRect(bx - r * 0.25f, by - r * 0.65f, bx + r * 0.18f, by + r * 0.55f, r * 0.12f, r * 0.12f, paint);
                    c.drawRoundRect(bx - r * 0.25f, by + r * 0.1f, bx + r * 0.6f, by + r * 0.55f, r * 0.2f, r * 0.2f, paint);
                    paint.setColor(0xFF5B2A17);
                    c.drawRect(bx - r * 0.25f, by + r * 0.5f, bx + r * 0.58f, by + r * 0.65f, paint);
                }
                break;
            case Treasure.HUT: house(c, Treasure.LUMBER, x, y, r * 0.95f, 0xFFE2503F); break;
            case CREW:
                for (int i = 0; i < 2; i++) {
                    float px = x + (i - 0.5f) * r * 0.9f;
                    paint.setColor(0xFF6E7C89);
                    c.drawRoundRect(px - r * 0.38f, y, px + r * 0.38f, y + r * 0.85f, r * 0.2f, r * 0.2f, paint);
                    paint.setColor(0xFFF0C9A0);
                    c.drawCircle(px, y - r * 0.25f, r * 0.34f, paint);
                    paint.setColor(0xFFFFB02E);
                    area.set(px - r * 0.42f, y - r * 0.75f, px + r * 0.42f, y + r * 0.1f);
                    c.drawArc(area, 180, 180, true, paint);
                }
                break;
            case SCOPE:
                stroke(0xFFB98049, r * 0.5f);
                c.drawLine(x - r * 0.55f, y + r * 0.4f, x + r * 0.05f, y, paint);
                stroke(0xFFE8B93A, r * 0.66f);
                c.drawLine(x + r * 0.2f, y - r * 0.12f, x + r * 0.5f, y - r * 0.32f, paint);
                paint.setStyle(Paint.Style.FILL);
                break;
            case BRIDGE:
                box(c, x, y, r, 0xFF3485C4);
                bridge(c, x - r, y - r * 0.55f, r * 1.1f, true, 255);
                bridge(c, x - r * 0.1f, y - r * 0.55f, r * 1.1f, true, 255);
                break;
            case CHEST: chest(c, x, y, r * 0.75f, false, 0); break;
            case GRANITE: rock(c, x, y + r * 0.3f, r * 1.7f, true, 5); break;
            case TREE: tree(c, x, y + r * 0.45f, r * 1.55f, 1); break;
            case ROCK: rock(c, x, y + r * 0.1f, r * 1.9f, false, 5); break;
            case FOG:
                box(c, x, y, r, 0xFF69B04E);
                paint.setColor(0xFF2C3642);
                c.drawCircle(x + r * 0.45f, y - r * 0.4f, r * 0.55f, paint);
                c.drawCircle(x + r * 0.5f, y + r * 0.4f, r * 0.5f, paint);
                c.drawCircle(x - r * 0.2f, y - r * 0.6f, r * 0.4f, paint);
                break;
            case UNPAVE:
                icon(c, PATH, x, y, r);
                stroke(0xFFE2503F, r * 0.26f);
                c.drawLine(x - r * 0.6f, y - r * 0.6f, x + r * 0.6f, y + r * 0.6f, paint);
                c.drawLine(x - r * 0.6f, y + r * 0.6f, x + r * 0.6f, y - r * 0.6f, paint);
                paint.setStyle(Paint.Style.FILL);
                break;
            case PATH:
                box(c, x, y, r, 0xFF69B04E);
                paint.setColor(0xFFD8BC85);
                c.drawRect(x - r * 0.42f, y - r, x + r * 0.42f, y + r, paint);
                paint.setColor(0xFFBFA06A);
                for (int i = -1; i <= 1; i++) c.drawCircle(x + i * r * 0.18f, y + i * r * 0.55f, r * 0.12f, paint);
                break;
            case KEY:
                stroke(0xFFE8B93A, r * 0.24f);
                c.drawCircle(x - r * 0.45f, y - r * 0.35f, r * 0.33f, paint);
                c.drawLine(x - r * 0.2f, y - r * 0.1f, x + r * 0.7f, y + r * 0.75f, paint);
                c.drawLine(x + r * 0.35f, y + r * 0.42f, x + r * 0.62f, y + r * 0.15f, paint);
                c.drawLine(x + r * 0.65f, y + r * 0.7f, x + r * 0.88f, y + r * 0.47f, paint);
                paint.setStyle(Paint.Style.FILL);
                break;
            case SWORD:
            case BOW: trooper(c, x - r * 0.1f, y + r * 0.1f, r * 0.52f, 0xFFE2503F, false, 0.3f, kind == BOW ? Treasure.ARCHER : Treasure.SWORDSMAN); break;
            case HEAL:
                box(c, x, y, r, 0xFFF4F1EA);
                paint.setColor(0xFFE2503F);
                c.drawRect(x - r * 0.18f, y - r * 0.6f, x + r * 0.18f, y + r * 0.6f, paint);
                c.drawRect(x - r * 0.6f, y - r * 0.18f, x + r * 0.6f, y + r * 0.18f, paint);
                break;
            case BASE: camp(c, x, y + r * 0.35f, r * 0.72f, 0xFF4FA8F0); break;
            default: house(c, kind - HOUSE, x, y + (kind == HOUSE + Treasure.TOWER ? r * 0.35f : 0), r * (kind == HOUSE + Treasure.TOWER ? 0.8f : 0.95f), 0xFFE2503F);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void box(Canvas c, float x, float y, float r, int color) {
        paint.setColor(color);
        c.drawRoundRect(x - r, y - r, x + r, y + r, r * 0.2f, r * 0.2f, paint);
    }

    // ---- Raender ----

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    private void write(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
        text.setShadowLayer(size * 0.18f, 0, 0, DARK);
        c.drawText(s, x, y, text);
        text.clearShadowLayer();
    }

    /** Schrift, die notfalls schrumpft. */
    private void fit(Canvas c, String s, float x, float y, float size, float width, int color) {
        text.setTextSize(size);
        float wide = text.measureText(s);
        write(c, s, x, y, wide > width ? size * width / wide : size, color, Paint.Align.CENTER);
    }

    private void sides(Canvas c, Session.View v, Treasure t, Treasure.Settler me) {
        // Vorraete oben in der Mitte
        near = me != null && t.phase == Game.PLAY && (t.atHome(me) || t.atMarket(v.slot));
        if (!near && panel == TRADING) panel = NOTHING;
        Treasure.House quarters = me != null && t.phase == Game.PLAY ? t.barracks(v.slot) : null;
        drill = quarters != null;
        if (!drill && panel == TROOPS) panel = NOTHING;
        float right = getWidth() - insetRight - 10 * dp;
        if (me != null && t.phase != Game.END) {
            int room = t.room(v.slot);
            String[] amounts = {me.wood + "/" + room, me.stone + "/" + room, String.valueOf(me.coins), me.keys + "/" + Treasure.KEYS};
            int many = t.lasting() ? 4 : 3;
            float x = getWidth() / 2f - (42 * many) * dp;
            paint.setColor(0xC014181C);
            c.drawRoundRect(x - 8 * dp, 7 * dp, x + (88 * many - 4) * dp, 41 * dp, 12 * dp, 12 * dp, paint);
            for (int i = 0; i < many; i++) {
                icon(c, i == 3 ? KEY : Treasure.WOOD + i, x + 14 * dp, 24 * dp, 12 * dp);
                write(c, amounts[i], x + 31 * dp, 30 * dp, 16 * dp, i < 2 && (i == 0 ? me.wood : me.stone) >= room ? 0xFFFFB454 : TEXT, Paint.Align.LEFT);
                x += 88 * dp;
            }
        }
        if (panel == NOTHING || t.phase == Game.END) map(c, v, t, right);
        if (me == null || t.phase == Game.END) return;
        float r = controls.radius(pad, size);
        padX = insetLeft + Math.max(82 * dp, r + 14 * dp);
        padY = getHeight() - Math.max(78 * dp, r + 14 * dp);
        if (pad || stick < 0) {
            if (pad) {
                int d = dir == 0 ? 0 : new int[] {World.RIGHT, World.DOWN, World.LEFT, World.UP}[(dir - 1 + 4) / 8 % 4];
                controls.drawPad(c, padX, padY, r, d);
            } else controls.drawStick(c, padX, padY, size, 0, 0);
        } else controls.drawStick(c, originX, originY, size, fingerX - originX, fingerY - originY);
        // Arbeiten: zeigt, was hier zu tun ist
        int cell = t.reach(me), at = cell < 0 ? -1 : t.at(cell);
        boolean can = t.effort(me, cell) > 0;
        boolean deep = cell < 0 && t.land.kind[t.front(me)] == Island.SEA;
        String what = deep ? "Zu tief" : cell < 0 ? "Arbeiten" : cell == t.land.chest ? can ? "Öffnen" : t.guarded(me) ? "Gestört!" : me.keys + "/" + Treasure.KEYS + " Schlüssel" : at == Island.TREE ? "Fällen" : at == Island.ROCK ? "Abbauen"
                : at == Island.GRANITE ? can ? "Granit" : "Hacke Stufe " + t.strength() : at == Island.WATER ? "Brücke" : "Arbeiten";
        int sign = cell < 0 ? Treasure.GOOD_AXE : cell == t.land.chest ? CHEST : at == Island.TREE ? Treasure.GOOD_AXE : at == Island.WATER ? BRIDGE : Treasure.GOOD_PICK;
        button(c, workX(), workY(), 42 * dp, working ? 0xFFFFC46B : can ? ACCENT : 0xFF56606A, sign, what);
        if (cell >= 0 && at == Island.WATER) write(c, Treasure.BRIDGE_WOOD + " Holz, " + Treasure.BRIDGE_STONE + " Stein", workX(), workY() - 49 * dp, 12 * dp, can ? TEXT : 0xFFFFB454, Paint.Align.CENTER);
        button(c, buildX(), buildY(), 29 * dp, panel == BUILDING || paving != NOTHING ? 0xFFFFC46B : 0xFF3FA34D, paving == NOTHING ? HOUSE : paving == Treasure.PATH ? PATH : UNPAVE,
                paving == NOTHING ? "Bauen" : paving == Treasure.PATH ? "Weg fertig" : "Fertig");
        if (near) button(c, tradeX(), tradeY(), 29 * dp, panel == TRADING ? 0xFFFFC46B : 0xFF4FA8F0, Treasure.COINS, t.atHome(me) ? "Basis" : "Markt");
        if (drill) {
            button(c, drillX(), drillY(), 29 * dp, panel == TROOPS ? 0xFFFFC46B : 0xFFE2503F, SWORD, "Truppen");
        }
        if (panel == TROOPS) {
            int swords = t.squad(v.slot, Treasure.SWORDSMAN, true), bows = t.squad(v.slot, Treasure.ARCHER, true);
            for (int k = 0; k < 2; k++) {
                int have = t.troop(v.slot, k), spare = t.squad(v.slot, k, false);
                card(c, k, 5, 0, SWORD + k * (BOW - SWORD), (k == 0 ? "Schwertk. " : "Bogensch. ") + have + "/" + t.most(v.slot), k == 0 ? "stark gegen Häuser" : "stark gegen Schwert", 0, 0, Treasure.SOLDIER, have < t.most(v.slot) && me.coins >= Treasure.SOLDIER);
                card(c, Treasure.MORE + k, 5, 0, SWORD + k * (BOW - SWORD), k == 0 ? "Schwert +1" : "Bogen +1", (k == 0 ? swords : bows) + " laufen mit", 0, 0, 0, spare > 0 && (k == 0 ? swords : bows) < t.escort(v.slot));
            }
            card(c, Treasure.HEAL, 5, 0, HEAL, "Heilen", hurt(t, v.slot) + " Verletzte", 0, 0, 0, hurt(t, v.slot) > 0);
            garrison(c, t, quarters, v.slot);
        }
        if (panel == BUILDING) for (int i = 0; i < Treasure.HOUSES; i++) {
            int wood = t.woodFor(v.slot, i), stone = t.stoneFor(v.slot, i), have = t.count(v.slot, i);
            boolean enough = t.enough(v.slot, i);
            card(c, i, cards(), 0, HOUSE + i, HOUSES[i] + (have > 0 && !enough ? " " + (have + 1) : ""), enough ? "schon gebaut" : DOES[i], enough ? 0 : wood, enough ? 0 : stone, 0, !enough && me.wood >= wood && me.stone >= stone && t.spot(me) >= 0);
        }
        if (panel == BUILDING) card(c, Treasure.PATH, cards(), 0, PATH, "Weg, gratis", "nichts wächst nach", 0, 0, 0, true);
        if (panel == BUILDING && paths) card(c, Treasure.UNPAVE, cards(), 0, UNPAVE, "Abreißen", "entfernt den Weg", 0, 0, 0, true);
        if (panel == TRADING) {
            String[] sell = {"10 Holz", "Alles Holz", "10 Steine", "Alle Steine"};
            for (int i = 0; i < 4; i++) {
                int have = i < 2 ? me.wood : me.stone, sold = i % 2 == 0 ? Math.min(10, have) : have;
                float left = cardLeft(i, 4), top = rowTop(0), wide = cardW() - 6 * dp;
                paint.setColor(sold > 0 ? 0xF02B3640 : 0xB020262C);
                c.drawRoundRect(left, top, left + wide, top + rowHeight(0), 10 * dp, 10 * dp, paint);
                fit(c, sell[i], left + wide / 2, top + 16 * dp, 12.5f * dp, wide - 8 * dp, sold > 0 ? TEXT : DIM);
                coin(c, left + wide / 2 - 12 * dp, top + 28 * dp, 6 * dp);
                write(c, "+" + sold * (i < 2 ? 1 : 2), left + wide / 2 - 2 * dp, top + 33 * dp, 13 * dp, 0xFFFFE08A, Paint.Align.LEFT);
            }
            if (tools > Treasure.TOOLS) card(c, Treasure.KEY, tools, 1, KEY, TOOLS[Treasure.KEY] + " " + me.keys + "/" + Treasure.KEYS, me.keys == Treasure.KEYS ? "alle da" : "für die Truhe", 0, 0, t.price(me, Treasure.KEY), t.price(me, Treasure.KEY) > 0 && me.coins >= Treasure.KEY_PRICE && t.atHome(me));
            for (int i = 0; i < Treasure.TOOLS; i++) {
                int price = t.price(me, i);
                String does = new String[] {"schneller fällen", "schneller abbauen", "schneller laufen", "Häuser schneller", "weiter sehen"}[i];
                card(c, i, tools, 1, TOOL_ICONS[i], TOOLS[i] + " " + (price == 0 ? me.level[i] : me.level[i] + 1), price == 0 ? "ganz oben" : i == Treasure.PICK && me.level[i] == t.strength() - 1 ? "schafft Granit" : does, 0, 0, price, price > 0 && me.coins >= price && t.atHome(me));
            }
        }
    }

    private void card(Canvas c, int i, int many, int row, int sign, String title, String does, int wood, int stone, int coins, boolean can) {
        float left = cardLeft(i, many), top = rowTop(row), wide = cardW() - 6 * dp, x = left + wide / 2;
        paint.setColor(can ? 0xF02B3640 : 0xC820262C);
        c.drawRoundRect(left, top, left + wide, top + rowHeight(row), 10 * dp, 10 * dp, paint);
        if (can) {
            stroke(ACCENT, 1.5f * dp);
            c.drawRoundRect(left, top, left + wide, top + rowHeight(row), 10 * dp, 10 * dp, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        icon(c, sign, x, top + 21 * dp, 14 * dp);
        fit(c, title, x, top + 48 * dp, 12.5f * dp, wide - 8 * dp, can ? TEXT : DIM);
        fit(c, does, x, top + 61 * dp, 10 * dp, wide - 8 * dp, DIM);
        String[] parts = {wood > 0 ? String.valueOf(wood) : "", stone > 0 ? String.valueOf(stone) : "", coins > 0 ? String.valueOf(coins) : ""};
        text.setTextSize(12.5f * dp);
        float all = 0;
        for (String s : parts) if (!s.isEmpty()) all += 19 * dp + text.measureText(s);
        float k = Math.min(1, (wide - 8 * dp) / Math.max(1, all)), px = x - all * k / 2 + 7 * dp * k, py = top + 76 * dp; // auf schmalen Karten kleiner
        for (int part = 0; part < 3; part++) {
            if (parts[part].isEmpty()) continue;
            icon(c, Treasure.WOOD + part, px, py - 4 * dp, 6.5f * dp * k);
            write(c, parts[part], px + 9 * dp * k, py, 12.5f * dp * k, can ? 0xFFFFE08A : DIM, Paint.Align.LEFT);
            text.setTextSize(12.5f * dp * k);
            px += 19 * dp * k + text.measureText(parts[part]);
        }
    }

    private void button(Canvas c, float x, float y, float r, int color, int sign, String label) {
        paint.setColor(0x60000000);
        c.drawCircle(x, y + 2 * dp, r, paint);
        paint.setColor(color);
        c.drawCircle(x, y, r, paint);
        paint.setColor(0x40000000);
        c.drawCircle(x, y, r * 0.9f, paint);
        icon(c, sign, x, y - r * 0.18f, r * 0.46f);
        fit(c, label, x, y + r * 0.66f, Math.max(10.5f * dp, r * 0.3f), r * 1.7f, 0xFFFFFFFF);
    }

    /** Uebersichtskarte mit allem Erkundeten; darunter die Zeit. */
    private void map(Canvas c, Session.View v, Treasure t, float right) {
        long now = SystemClock.uptimeMillis();
        if (map == null) map = Bitmap.createBitmap(N, N, Bitmap.Config.ARGB_8888);
        if (now - mapped > 300 || now < mapped) {
            mapped = now;
            for (int i = 0; i < pixels.length; i++) {
                int k = t.at(i);
                pixels[i] = !seen[i] ? 0xFF1F2831 : k == Island.SEA ? 0xFF1F5C93 : k == Island.WATER ? t.changed(i) ? 0xFFC98F52 : 0xFF3485C4
                        : k == Island.TREE ? 0xFF2F7A34 : k == Island.ROCK ? 0xFF98A2AB : k == Island.GRANITE ? 0xFF5B5470 : t.paths[i] ? 0xFFD8BC85 : 0xFF69B04E;
            }
            for (Treasure.House h : t.houses) if (seen[h.cell]) pixels[h.cell] = Figures.COLORS[h.owner];
            map.setPixels(pixels, 0, N, 0, 0, N, N);
        }
        float side = Math.min(104 * dp, getHeight() * 0.3f), left = right - side, top = 10 * dp, k = side / N;
        paint.setColor(0xC014181C);
        c.drawRoundRect(left - 4 * dp, top - 4 * dp, right + 4 * dp, top + side + 4 * dp, 8 * dp, 8 * dp, paint);
        area.set(left, top, right, top + side);
        paint.setColor(0xFFFFFFFF);
        c.drawBitmap(map, null, area, paint);
        for (int i = 0; i < t.many; i++) {
            int home = t.land.homes[i];
            if (!seen[home]) continue;
            int owner = -1;
            for (int s = 0; s < Game.SLOTS; s++) if (t.settlers[s] != null && t.settlers[s].sector == i) owner = s;
            float x = left + Island.x(home) * k, y = top + Island.y(home) * k;
            paint.setColor(DARK);
            c.drawRect(x - 4 * dp, y - 4 * dp, x + 4 * dp, y + 4 * dp, paint);
            paint.setColor(owner < 0 ? 0xFF8A95A0 : Figures.COLORS[owner]);
            c.drawRect(x - 3 * dp, y - 3 * dp, x + 3 * dp, y + 3 * dp, paint);
        }
        chest(c, left + side / 2, top + side / 2, 5 * dp, t.opened(), 0);
        for (int s = 0; s < Game.SLOTS; s++) {
            Treasure.Settler p = t.settlers[s];
            if (p == null || p.left || s != v.slot && !seen((int) p.x, (int) p.y)) continue;
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(left + p.x * k, top + p.y * k, (s == v.slot ? 3.8f : 3) * dp, paint);
            paint.setColor(Figures.COLORS[s]);
            c.drawCircle(left + p.x * k, top + p.y * k, (s == v.slot ? 2.6f : 2) * dp, paint);
        }
        if (t.phase != Game.PLAY) return;
        int seconds = (t.timer + Game.RATE - 1) / Game.RATE;
        write(c, seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60, right, top + side + 20 * dp, 14 * dp, seconds < 60 ? 0xFFFF7A5C : DIM, Paint.Align.RIGHT);
    }

    private void tell(String s, int millis) {
        tip = s;
        tipUntil = SystemClock.uptimeMillis() + millis;
    }

    /** Solange ein anderer die Truhe oeffnet: roter Balken mit Restzeit, roter Rand und ein Warnton jede Sekunde. */
    private void alarm(Canvas c, Session.View v, Treasure t, long now) {
        int thief = -1;
        for (int s = 0; s < Game.SLOTS; s++) {
            Treasure.Settler p = t.settlers[s];
            if (s != v.slot && p != null && !p.left && p.target == t.land.chest && (thief < 0 || p.work > t.settlers[thief].work)) thief = s;
        }
        if (thief < 0 || t.phase != Game.PLAY || v.absent != null) return;
        if (now - warned >= 1000) {
            warned = now;
            sounds.play(Sounds.BEEP);
        }
        Treasure.Settler p = t.settlers[thief];
        int all = Math.max(1, t.effort(p, t.land.chest)), rest = Math.max(0, all - p.work);
        String what = v.name(thief) + " öffnet den Schatz! Noch " + (rest + Game.RATE - 1) / Game.RATE + " s";
        stroke((int) (110 + 90 * Math.sin(now / 130.0)) << 24 | 0xFF3B30, 10 * dp);
        c.drawRect(0, 0, getWidth(), getHeight(), paint);
        paint.setStyle(Paint.Style.FILL);
        text.setTextSize(18 * dp);
        float x = getWidth() / 2f, top = panel == NOTHING ? 48 * dp : getHeight() - 56 * dp;
        float half = Math.min(panel == NOTHING ? x - 104 * dp : buildX() - 40 * dp - x, text.measureText(what) / 2 + 18 * dp);
        paint.setColor(0xF0B3261E);
        c.drawRoundRect(x - half, top, x + half, top + 44 * dp, 12 * dp, 12 * dp, paint);
        fit(c, what, x, top + 22 * dp, 18 * dp, 2 * half - 20 * dp, 0xFFFFFFFF);
        paint.setColor(0x60000000);
        c.drawRoundRect(x - half + 12 * dp, top + 31 * dp, x + half - 12 * dp, top + 37 * dp, 3 * dp, 3 * dp, paint);
        paint.setColor(0xFFFFE08A);
        c.drawRoundRect(x - half + 12 * dp, top + 31 * dp, x - half + 12 * dp + (2 * half - 24 * dp) * Math.min(1, p.work / (float) all), top + 37 * dp, 3 * dp, 3 * dp, paint);
    }

    /** Streifen unter den Karten: wer mitlaeuft, wer in der Kaserne wartet und wer noch ausgebildet wird. */
    private void garrison(Canvas c, Treasure t, Treasure.House h, int slot) {
        float left = cardLeft(0, 5), right = cardLeft(4, 5) + cardW() - 6 * dp, top = rowTop(0) + rowHeight(0) + 6 * dp, third = (right - left) / 3;
        paint.setColor(0xE014181C);
        c.drawRoundRect(left, top, right, top + 46 * dp, 10 * dp, 10 * dp, paint);
        String[] titles = {"Mit dir (höchstens " + t.escort(slot) + ")", "In den Kasernen", "Warteschlange hier"};
        for (int part = 0; part < 3; part++) {
            float x = left + part * third + 10 * dp, y = top + 31 * dp;
            write(c, titles[part], x, top + 13 * dp, 10 * dp, DIM, Paint.Align.LEFT);
            int n = 0, many = part == 2 ? h.queued() : 0;
            for (Treasure.Soldier m : t.soldiers) if (part < 2 && m.owner == slot && m.with == (part == 0)) many++;
            float gap = Math.min(16 * dp, (third - 24 * dp) / Math.max(1, many));
            if (part == 2) for (; n < many; n++) {
                trooper(c, x + 6 * dp + n * gap, y, 6 * dp, n == 0 ? Figures.COLORS[slot] : 0xFF7C8894, false, 0.3f, h.order(n));
                if (n == 0) bar(c, x + 6 * dp, y + 9 * dp, 6 * dp, h.clock / (float) Treasure.DRILL, 0xFFFFE08A);
            } else for (int kind = 0; kind < 2; kind++) for (Treasure.Soldier m : t.soldiers) {
                if (m.owner != slot || m.kind != kind || m.with != (part == 0)) continue;
                trooper(c, x + 6 * dp + n * gap, y, 6 * dp, Figures.COLORS[slot], false, 0.3f, kind);
                if (m.hp < Treasure.BRAVE) bar(c, x + 6 * dp + n * gap, y + 9 * dp, 6 * dp, m.hp / (float) Treasure.BRAVE, 0xFF7ED36B);
                n++;
            }
        }
    }

    private void message(Canvas c, Session.View v, Treasure t, Treasure.Settler me, long now) {
        String big = "", small = "";
        if (v.absent != null) {
            big = "Pause";
            small = v.reason();
        } else if (t.hold > 0) {
            big = String.valueOf((t.hold + Game.RATE - 1) / Game.RATE);
            small = "Gleich geht es weiter";
        } else if (t.phase == Game.COUNTDOWN) {
            big = String.valueOf((t.timer + Game.RATE - 1) / Game.RATE);
            small = Picker.heading(t, "Insel") + (t.lasting() ? ". Langzeit: Sammle " + Treasure.KEYS + " Schlüssel für den Schatz!" : ". Finde als Erster den Schatz in der Mitte!");
            if (me != null && me.gift != 0) small += " Du startest mit: " + Picker.titles(Game.TREASURE, me);
        } else if (t.phase == Game.END) {
            big = t.winner < 0 ? "Zeit um, unentschieden!" : !t.opened() ? "Zeit um: " + (t.winner == v.slot ? "Du hast" : v.name(t.winner) + " hat") + " die meisten Schlüssel!"
                    : t.winner == v.slot ? "Du hast den Schatz!" : v.name(t.winner) + " hat den Schatz!";
            StringBuilder wins = new StringBuilder("Siege: ");
            boolean first = true;
            for (int s = 0; s < Game.SLOTS; s++) {
                Treasure.Settler p = t.settlers[s];
                if (p == null || p.left) continue;
                wins.append(first ? "" : ", ").append(s == v.slot ? "Du" : v.name(s)).append(" ").append(p.wins);
                first = false;
            }
            small = wins.toString();
        } else if (me == null) small = "Du schaust zu und spielst ab der nächsten Runde mit";
        float x = getWidth() / 2f, y = getHeight() * (t.phase == Game.END ? 0.2f : 0.3f);
        if (!big.isEmpty()) {
            text.setTextSize(14 * dp);
            float wide = text.measureText(small);
            float half = Math.min(getWidth() / 2f - 12 * dp, Math.max(wide / 2, 90 * dp) + 18 * dp);
            paint.setColor(0xC014181C);
            c.drawRoundRect(x - half, y - 42 * dp, x + half, y + 34 * dp, 14 * dp, 14 * dp, paint);
            fit(c, big, x, y - 4 * dp, 32 * dp, 2 * half - 24 * dp, t.phase == Game.END && t.winner >= 0 ? Figures.COLORS[t.winner] : 0xFFFFFFFF);
            fit(c, small, x, y + 22 * dp, 14 * dp, 2 * half - 24 * dp, TEXT);
        } else if (!small.isEmpty()) write(c, small, x, getHeight() - 16 * dp, 14 * dp, TEXT, Paint.Align.CENTER);
        if (now < tipUntil && t.phase == Game.PLAY && big.isEmpty()) {
            float ty = getHeight() - 24 * dp;
            text.setTextSize(15 * dp);
            float room = 2 * Math.min(x - padX - controls.radius(pad, size), buildX() - 34 * dp - x) - 12 * dp, half = Math.min(room, text.measureText(tip) + 24 * dp) / 2;
            paint.setColor(0xD014181C);
            c.drawRoundRect(x - half, ty - 20 * dp, x + half, ty + 9 * dp, 10 * dp, 10 * dp, paint);
            fit(c, tip, x, ty, 15 * dp, 2 * half - 16 * dp, 0xFFFFE08A);
        }
        String s = "Schatzinsel, " + (t.party ? "Party, " : "") + v.pause() + "Insel " + t.round + ", "
                + (t.phase == Game.COUNTDOWN ? "gleich geht es los" : t.phase == Game.END ? big : me == null ? "zuschauen"
                : "Holz " + me.wood + ", Stein " + me.stone + ", Münzen " + me.coins + (t.lasting() ? ", Schlüssel " + me.keys : "") + ", Häuser " + t.count(v.slot, -1) + (t.troop(v.slot) > 0 ? ", Soldaten " + t.troop(v.slot) : "") + (t.atHome(me) ? ", an der Basis" : ""));
        if (!s.equals(described)) setContentDescription(described = s);
    }

    /** Klaenge und Hinweise aus dem Vergleich mit dem vorigen Stand. */
    private void react(Session.View v, Treasure t, Treasure.Settler me, long now) {
        Session.View old = before;
        if (v == old) return;
        before = v;
        if (sounds == null || old == null || !(old.world instanceof Treasure) || old.world.game != t.game) return;
        Treasure o = (Treasure) old.world;
        if (t.phase == Game.COUNTDOWN && o.timer / Game.RATE != t.timer / Game.RATE) sounds.play(Sounds.BEEP);
        if (o.phase == Game.COUNTDOWN && t.phase == Game.PLAY) {
            sounds.play(Sounds.BOOST);
            tell(t.lasting() ? "Reiß fremde Häuser ein: Jedes bringt einen Schlüssel für die Truhe" : "Fäll Bäume, brich Steine und bau Häuser", 6000);
        }
        if (o.phase == Game.PLAY && t.phase == Game.END) sounds.play(t.winner == v.slot && v.slot >= 0 ? Sounds.WIN : Sounds.CONFUSED);
        Treasure.Settler q = v.slot < 0 ? null : o.settlers[v.slot];
        if (me == null || q == null || o.round != t.round || t.phase != Game.PLAY) return;
        if (me.work > 0 && now - knocked > 330) {
            knocked = now;
            sounds.play(Sounds.LAY);
        }
        if (me.wood > q.wood + 2 || me.stone > q.stone + 2 || me.coins > q.coins + 4) sounds.play(Sounds.PICKUP);
        if (t.count(v.slot, -1) > o.count(v.slot, -1)) {
            sounds.play(Sounds.BOOST);
            tell(HOUSES[t.houses.get(t.houses.size() - 1).type] + " gebaut", 1500);
        }
        for (int i = 0; i < Treasure.TOOLS; i++) if (me.level[i] > q.level[i]) {
            sounds.play(Sounds.BOOST);
            tell(i == Treasure.PICK && me.level[i] == t.strength() ? "Diese Hacke schafft Granit!" : TOOLS[i] + " verbessert", 2200);
        }
        int room = t.room(v.slot);
        if (t.count(v.slot, Treasure.MARKET) == 0 && (me.wood >= room && q.wood < room || me.stone >= room && q.stone < room)) tell("Lager voll: verkaufen, bauen, ein Lager oder einen Markt errichten", 2500);
        int mine = 0, had = 0, walls = 0, stood = 0;
        for (Treasure.Soldier m : t.soldiers) if (m.owner == v.slot) mine++;
        for (Treasure.Soldier m : o.soldiers) if (m.owner == v.slot) had++;
        int with = t.squad(v.slot, 0, true) + t.squad(v.slot, 1, true);
        for (Treasure.House h : t.houses) if (h.owner == v.slot) walls += h.hp;
        for (Treasure.House h : o.houses) if (h.owner == v.slot) stood += h.hp;
        if (mine > had) {
            sounds.play(Sounds.PICKUP);
            tell(with < t.escort(v.slot) ? "Ausgebildet! Er folgt dir, sobald der Weg frei ist" : "Ausgebildet! Er wartet in der Kaserne, bis einer fehlt", 3000);
        }
        if (t.count(v.slot, -1) < o.count(v.slot, -1)) {
            sounds.play(Sounds.CONFUSED);
            tell(me.keys < q.keys ? "Haus zerstört, und sie haben einen Schlüssel mitgenommen!" : "Eines deiner Häuser wurde zerstört!", 3500);
        } else if (walls < stood && now - alarmed > 6000) {
            alarmed = now;
            sounds.play(Sounds.CONFUSED);
            tell("Deine Häuser werden angegriffen!", 3000);
        } else if (me.keys > q.keys) {
            sounds.play(Sounds.BOOST);
            tell(me.keys == Treasure.KEYS ? "Alle Schlüssel beisammen. Auf zur Truhe!" : "Schlüssel " + me.keys + " von " + Treasure.KEYS, 3000);
        } else if (t.count(v.slot, -1) == o.count(v.slot, -1) && t.houses.size() < o.houses.size() && me.wood > q.wood) tell("Haus zerstört, Beute mitgenommen", 2500);
        for (int s = 0; s < Game.SLOTS; s++) { // Alarm: jemand macht sich an der Truhe zu schaffen
            Treasure.Settler p = t.settlers[s], w = o.settlers[s];
            if (s == v.slot || p == null || w == null || p.target != t.land.chest || w.target == t.land.chest) continue;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); // den Rest zeigt alarm()
        }
    }
}
