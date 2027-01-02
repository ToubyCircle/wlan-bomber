package de.wlanbomber;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Stift und Tastatur der Malpost: sammelt, was auf diesem Geraet gemalt und getippt wird, und schickt dem Gastgeber, was ihm davon noch fehlt.
 * Dass etwas angekommen ist, steht in dessen Spielstand. Deshalb geht auch nichts verloren, wenn mittendrin ein anderes Geraet uebernimmt.
 */
final class Pen {
    private static final int MOST = 600; // Byte je Nachricht
    /** So weit darf die Linie vom Finger abweichen, und so lang darf ein gerades Stueck sein, im Mass des Blatts. */
    private static final float SLACK = 1.4f, ROUGH = 6;
    private static final int SPARE = 30 * Ink.ITEM; // bleibt frei, damit sich auch auf einem vollen Blatt noch etwas zuruecknehmen laesst
    private static final int LONG = 160, TAIL = 60;

    private int game, round = -1, step = -1;
    private final ByteArrayOutputStream[] ink = new ByteArrayOutputStream[Game.SLOTS];
    private final String[] texts = new String[Game.SLOTS];
    private final boolean[] typed = new boolean[Game.SLOTS]; // seit dem Oeffnen der App schon getippt
    private final boolean[] known = new boolean[Game.SLOTS]; // das Blatt ist vollstaendig hier
    boolean done;
    int color, width = 1;
    private int dipped = -1; // mit welchem Werkzeug zuletzt gemalt wurde
    private boolean down;
    private int lastX, lastY, tail;
    private final int[] tailX = new int[TAIL], tailY = new int[TAIL];

    /** Ist etwas Neues zu tun, seit dem letzten Mal? Immer zuerst aufrufen. */
    boolean follow(Sketch w, int slot) {
        if (w.game != game || w.round != round) {
            game = w.game;
            round = w.round;
            step = -1;
            down = done = false; // ein angefangener Strich gehoerte zur vorigen Runde
            tail = 0;
            java.util.Arrays.fill(ink, null);
            java.util.Arrays.fill(texts, "");
            java.util.Arrays.fill(known, false);
            java.util.Arrays.fill(typed, false);
        }
        if (w.step == step || w.step >= w.chains() || w.phase != Game.PLAY) return false;
        step = w.step;
        down = done = false;
        tail = 0;
        dipped = -1;
        if (ink[step] == null) ink[step] = new ByteArrayOutputStream(); // nach einem Wechsel des Gastgebers geht es manchmal einen Schritt zurueck
        return true;
    }

    /** Kann dieser Platz gerade malen oder tippen? */
    boolean busy(Sketch w, int slot) {
        if (w.phase != Game.PLAY || w.stage != Sketch.WORK || w.step != step || slot < 0 || w.rank(slot) < 0 || w.artists[slot] == null || w.artists[slot].left) return false;
        if (known[step]) return true;
        // Wer die App neu geoeffnet hat, malt auf seinem angefangenen Blatt weiter
        Sketch.Work mine = w.work(w.chain(slot, step), step);
        if (mine.type == Sketch.INK) {
            if (!mine.complete()) return false;
            ink[step].reset();
            ink[step].write(mine.data, 0, mine.total);
        }
        return known[step] = true;
    }

    byte[] sheet() { return step < 0 || ink[step] == null ? new byte[0] : ink[step].toByteArray(); }
    String text() { return step < 0 ? "" : texts[step]; }

    private boolean put(int item) { return put(item, SPARE); }

    private boolean put(int item, int spare) {
        if (ink[step].size() + Ink.ITEM > Ink.MOST - spare) return false;
        ink[step].write(item >> 16);
        ink[step].write(item >> 8);
        ink[step].write(item);
        return true;
    }

    private static int clampX(float x) { return Math.max(0, Math.min(Ink.WIDE - 1, Math.round(x))); }
    private static int clampY(float y) { return Math.max(0, Math.min(Ink.TALL - 1, Math.round(y))); }

    void down(float x, float y) {
        up();
        if (dipped != (color | width << 4)) put(Ink.tool(color, width));
        dipped = color | width << 4;
        down = put(Ink.start(lastX = clampX(x), lastY = clampY(y)));
        tail = 0;
    }

    /** Haelt nur fest, was die Form der Linie ausmacht. */
    void move(float fx, float fy) {
        if (!down) return;
        int x = clampX(fx), y = clampY(fy), px = tail == 0 ? lastX : tailX[tail - 1], py = tail == 0 ? lastY : tailY[tail - 1];
        if (Math.abs(x - px) + Math.abs(y - py) < 3) return;
        float dx = x - lastX, dy = y - lastY, far = (float) Math.hypot(dx, dy);
        float used = (float) ink[step].size() / Ink.MOST, slack = SLACK + Math.max(0, used - 0.4f) * (ROUGH - SLACK) / 0.6f; // wer viel schraffiert, bekommt groebere Linien statt eines vollen Blatts
        boolean bent = tail == TAIL || tail > 0 && far > LONG;
        for (int i = 0; i < tail && !bent; i++) {
            float ax = tailX[i] - lastX, ay = tailY[i] - lastY;
            bent = (far < 1 ? Math.hypot(ax, ay) : Math.abs(dx * ay - dy * ax) / far) > slack || ax * ax + ay * ay > far * far; // auch umgekehrt ist abgebogen
        }
        if (bent) commit(px, py);
        tailX[tail] = x;
        tailY[tail++] = y;
    }

    private void commit(int x, int y) {
        put(Ink.line(lastX = x, lastY = y));
        tail = 0;
    }

    void up() {
        if (down && tail > 0) commit(tailX[tail - 1], tailY[tail - 1]);
        down = false;
        tail = 0;
    }

    /** Wo der Finger gerade ist, damit der Strich nicht hinterherhinkt; null ohne. */
    int[] tip() { return !down || tail == 0 ? null : new int[] {tailX[tail - 1], tailY[tail - 1]}; }

    boolean full() { return step >= 0 && ink[step] != null && ink[step].size() + 3 * Ink.ITEM > Ink.MOST - SPARE; }

    void undo() {
        up();
        if (Ink.strokes(sheet(), Ink.MOST).isEmpty() && ink[step].size() == 0) return;
        put(Ink.undo(), 0);
    }

    void clear() {
        up();
        if (!Ink.strokes(sheet(), Ink.MOST).isEmpty()) put(Ink.clear(), 0);
    }

    private static final java.util.Set<String> SMALL = new java.util.HashSet<>(java.util.Arrays.asList("mit", "ohne", "und", "oder", "im", "in", "am", "an", "auf", "aus", "beim", "von", "vom", "zu", "zum", "zur", "vor", "für", "unter", "über", "der", "die", "das", "den", "dem", "des", "ein", "eine", "einem", "einen", "einer"));

    /** Haengt ein Zeichen an; '\b' loescht das letzte. Jedes Wort beginnt gross, ausser die ueblichen kleinen mittendrin. */
    void type(char c) {
        String s = texts[step];
        typed[step] = true;
        if (c == '\b') texts[step] = s.isEmpty() ? s : s.substring(0, s.length() - 1);
        else if (s.length() < Sketch.LETTERS && (c != ' ' || !s.isEmpty() && !s.endsWith(" "))) {
            int word = s.lastIndexOf(' ') + 1;
            if (c == ' ' && word > 0 && SMALL.contains(s.substring(word).toLowerCase(java.util.Locale.GERMAN))) s = s.substring(0, word) + s.substring(word).toLowerCase(java.util.Locale.GERMAN);
            boolean first = s.isEmpty() || s.endsWith(" ") || s.endsWith("-");
            texts[step] = Sketch.clean(s + (c == 'ß' ? c : first ? Character.toUpperCase(c) : Character.toLowerCase(c)));
        }
    }

    /** Nachricht an den Gastgeber, null wenn es nichts zu sagen gibt. */
    byte[] mail(Sketch w, int slot) {
        if (step < 0 || w.game != game || w.round != round || w.phase != Game.PLAY || w.stage == Sketch.SHOW || slot < 0 || w.rank(slot) < 0) return null;
        for (int e = 0; e < step; e++) { // ging beim Wechsel des Gastgebers etwas verloren?
            Sketch.Work mine = w.work(w.chain(slot, e), e);
            byte[] own = !known[e] || !mine.filled() ? null : mine.type == Sketch.TEXT ? texts[e].trim().getBytes(StandardCharsets.UTF_8) : ink[e].toByteArray();
            if (own != null && own.length > mine.total) return letter(e, false, mine.type == Sketch.TEXT ? 0 : mine.total, own);
        }
        if (w.step != step || w.stage == Sketch.READ || !known[step]) return null;
        boolean end = done || w.stage == Sketch.GRACE;
        int chain = w.chain(slot, step);
        if (w.job(chain, step) == Sketch.TEXT) {
            byte[] out = letter(step, end, 0, texts[step].getBytes(StandardCharsets.UTF_8));
            if (!typed[step]) out[3] |= Sketch.UNTOUCHED;
            return out;
        }
        if (w.stage == Sketch.GRACE) up();
        byte[] own = sheet();
        return letter(step, end, Math.min(own.length, w.work(chain, step).total), own);
    }

    private byte[] letter(int entry, boolean end, int from, byte[] own) {
        int n = Math.min(MOST, own.length - from);
        return ByteBuffer.allocate(6 + n).putShort((short) round).put((byte) entry).put((byte) (end && from + n == own.length ? 1 : 0)).putShort((short) from).put(own, from, n).array();
    }
}
