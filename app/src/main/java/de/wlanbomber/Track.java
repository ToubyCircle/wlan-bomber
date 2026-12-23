package de.wlanbomber;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Eine Rennstrecke: geschlossene Mittellinie auf einer Karte von 1024 x 1024 Einheiten. */
final class Track {
    static final int SIZE = 1024, CELL = 4, GRID = SIZE / CELL, HALF = 46, SECTORS = 12;
    /** So viele Abschnitte weiter darf es beim Abkuerzen gehen. Wo sich Strassenstuecke beruehren, die noch weiter auseinander liegen, steht eine Bande. */
    static final int SKIP = 4;
    static final int OFF = 0, ROAD = 1, WALL = 2, PAD = 3, RAMP = 4, HOLE = 5, PATH = 6, ICE = 7;
    /** Halbe Breite einer Schanze auf der Strasse und einer Abkuerzung; so breit ist der Rand der Wolkeninsel. */
    static final int RAMP_HALF = 30, PATH_HALF = 18, EDGE = 20;
    private static final float STEP = 8, VERGE = 62; // Abstand der Stuetzpunkte; so breit ist das Gelaende neben der Strasse

    private static final String[] NAMES = {"Wiesenrunde", "Dünenschleife", "Polarnacht", "Vulkanpass", "Wolkeninsel"};
    private static final int[][] POINTS = {
            {165, 620, 160, 420, 200, 240, 350, 150, 520, 190, 620, 320, 750, 380, 865, 490, 870, 680, 770, 840, 610, 850, 490, 760, 370, 760, 230, 750},
            {150, 520, 160, 300, 290, 160, 440, 210, 480, 380, 600, 450, 680, 300, 790, 170, 890, 280, 870, 470, 850, 640, 740, 770, 560, 700, 420, 620, 330, 740, 230, 700},
            {140, 560, 180, 380, 330, 340, 350, 190, 500, 130, 670, 170, 700, 330, 840, 400, 890, 560, 800, 690, 640, 640, 510, 540, 400, 610, 470, 760, 420, 890, 250, 870, 160, 740},
            {140, 640, 150, 430, 230, 230, 420, 140, 590, 220, 560, 390, 400, 450, 420, 600, 590, 610, 700, 470, 730, 270, 860, 200, 900, 380, 870, 600, 800, 800, 620, 860, 440, 780, 260, 830},
            {140, 520, 200, 330, 340, 200, 520, 250, 660, 150, 840, 180, 900, 350, 780, 480, 880, 640, 830, 830, 640, 880, 540, 740, 380, 700, 300, 860, 160, 780}};
    /** Je Strecke eine Abkuerzung: von x, y nach x, y; 1, wenn unterwegs ein Sprung noetig ist. */
    private static final int[][] CUTS = {
            {640, 335, 700, 850, 0}, {455, 230, 705, 270, 1}, {455, 690, 230, 855, 0}, {585, 300, 640, 570, 1}, {615, 860, 310, 850, 1}};
    /** Wo etwa, in Tausendsteln der Strecke: Schanzen mit Graben, Schanzen ohne, Glatteis, rollende Hindernisse. */
    private static final int[][][] EXTRAS = {
            {{250}, {860}, {}, {380, 680}},
            {{720}, {130}, {}, {420, 900}},
            {{330}, {900}, {130, 480, 620}, {200, 560}},
            {{180, 640}, {880}, {}, {300, 480, 760}},
            {{160, 700}, {400}, {}, {280, 560}}};
    private static final Track[] ALL = new Track[NAMES.length];

    /** count: Punkte der Mittellinie. Dahinter folgen in x, y, dir und main die Punkte der Abkuerzung. */
    final int number, count, total;
    final int[] main;
    /** Die Abkuerzung verlaesst die Strasse bei Punkt leave und trifft sie bei join wieder. */
    final int leave, join;
    /** Schanzen: erster Punkt, halbe Breite. Hindernisse: Punkt. */
    final int[] ramps, movers;
    final List<int[]> holes = new ArrayList<>(); // Punkte von, bis
    final String name;
    final float[] x, y, dir;
    final byte[] ground = new byte[GRID * GRID];
    /** Naechster Punkt der Mittellinie, -1 ausserhalb. */
    final short[] nearest = new short[GRID * GRID];
    /** Je Fragezeichen-Kiste x und y. */
    final float[] boxes;
    /** Zellen der Bande zwischen Nachbarstrassen. */
    final int[] fence;
    /** Baeume und Aehnliches am Rand: x, y, Groesse. */
    final float[] decor;

    static int count() { return NAMES.length; }

    static synchronized Track get(int number) {
        int i = Math.floorMod(number, NAMES.length);
        return ALL[i] == null ? ALL[i] = new Track(i) : ALL[i];
    }

    private Track(int number) {
        this.number = number;
        name = NAMES[number];
        int[] p = POINTS[number];
        int n = p.length / 2, fine = 40;
        // Runde Kurve durch alle Punkte (Catmull-Rom), danach gleichmaessig unterteilt
        float[] fx = new float[n * fine + 1], fy = new float[n * fine + 1], len = new float[n * fine + 1];
        for (int i = 0; i <= n * fine; i++) {
            int k = i / fine;
            float t = i % fine / (float) fine;
            fx[i] = curve(p[2 * ((k + n - 1) % n)], p[2 * (k % n)], p[2 * ((k + 1) % n)], p[2 * ((k + 2) % n)], t);
            fy[i] = curve(p[2 * ((k + n - 1) % n) + 1], p[2 * (k % n) + 1], p[2 * ((k + 1) % n) + 1], p[2 * ((k + 2) % n) + 1], t);
            if (i > 0) len[i] = len[i - 1] + (float) StrictMath.hypot(fx[i] - fx[i - 1], fy[i] - fy[i - 1]);
        }
        float whole = len[n * fine];
        count = Math.round(whole / STEP);
        float[] x = new float[count], y = new float[count], dir = new float[count];
        for (int i = 0, j = 0; i < count; i++) {
            float at = whole * i / count;
            while (len[j + 1] < at) j++;
            float t = (at - len[j]) / Math.max(1e-6f, len[j + 1] - len[j]);
            x[i] = fx[j] + (fx[j + 1] - fx[j]) * t;
            y[i] = fy[j] + (fy[j + 1] - fy[j]) * t;
        }
        for (int i = 0; i < count; i++) {
            int a = (i + count - 1) % count, b = (i + 1) % count;
            dir[i] = (float) StrictMath.atan2(y[b] - y[a], x[b] - x[a]);
        }
        // Abkuerzung: ein Bogen, der aus der Fahrtrichtung heraus- und wieder in sie hineinfuehrt
        int[] cut = CUTS[number];
        leave = closest(x, y, cut[0], cut[1]);
        join = closest(x, y, cut[2], cut[3]);
        float ax = x[leave], ay = y[leave], bx = x[join], by = y[join], pull = 0.55f * (float) StrictMath.hypot(bx - ax, by - ay);
        float tx = (float) StrictMath.cos(dir[leave]) * pull, ty = (float) StrictMath.sin(dir[leave]) * pull;
        float ux = (float) StrictMath.cos(dir[join]) * pull, uy = (float) StrictMath.sin(dir[join]) * pull;
        float[] hx = new float[201], hy = new float[201], far = new float[201];
        for (int i = 0; i <= 200; i++) {
            float t = i / 200f, t2 = t * t, t3 = t2 * t;
            hx[i] = (2 * t3 - 3 * t2 + 1) * ax + (t3 - 2 * t2 + t) * tx + (3 * t2 - 2 * t3) * bx + (t3 - t2) * ux;
            hy[i] = (2 * t3 - 3 * t2 + 1) * ay + (t3 - 2 * t2 + t) * ty + (3 * t2 - 2 * t3) * by + (t3 - t2) * uy;
            if (i > 0) far[i] = far[i - 1] + (float) StrictMath.hypot(hx[i] - hx[i - 1], hy[i] - hy[i - 1]);
        }
        int extra = Math.round(far[200] / STEP), skipped = Math.floorMod(join - leave, count);
        total = count + extra;
        this.x = java.util.Arrays.copyOf(x, total);
        this.y = java.util.Arrays.copyOf(y, total);
        this.dir = java.util.Arrays.copyOf(dir, total);
        main = new int[total];
        for (int i = 0; i < count; i++) main[i] = i;
        for (int i = 0, j = 0; i < extra; i++) {
            float at = far[200] * i / extra;
            while (far[j + 1] < at) j++;
            float t = (at - far[j]) / Math.max(1e-6f, far[j + 1] - far[j]);
            this.x[count + i] = hx[j] + (hx[j + 1] - hx[j]) * t;
            this.y[count + i] = hy[j] + (hy[j + 1] - hy[j]) * t;
            this.dir[count + i] = (float) StrictMath.atan2(hy[j + 1] - hy[j], hx[j + 1] - hx[j]);
            main[count + i] = (leave + skipped * i / extra) % count;
        }
        survey();
        path();
        fence = fence();
        boxes = new float[3 * 4 * 2];
        for (int row = 0, k = 0; row < 3; row++) {
            int at = count * (2 + 3 * row) / 9;
            for (int i = 0; i < 4; i++) {
                float side = (i - 1.5f) * 20;
                boxes[k++] = beside(at, side, true);
                boxes[k++] = beside(at, side, false);
            }
        }
        for (int i = 0; i < 2; i++) pad(count * (3 + 4 * i) / 9 + 6, i == 0 ? -18 : 18);
        boolean[] taken = new boolean[count];
        reserve(taken, -24, 36);
        for (int i = 0; i < 3; i++) reserve(taken, count * (2 + 3 * i) / 9 - 4, 8);
        for (int i = 0; i < 2; i++) reserve(taken, count * (3 + 4 * i) / 9 + 2, 12);
        reserve(taken, leave - 6, 16);
        reserve(taken, join - 12, 16);
        List<Integer> jumps = new ArrayList<>(), rollers = new ArrayList<>();
        int[][] plan = EXTRAS[number];
        for (int i = 0; i < 2; i++)
            for (int at : plan[i]) {
                int k = calm(taken, at, 18);
                jumps.add(k);
                jumps.add(RAMP_HALF);
                ramp(k, RAMP_HALF);
                if (i == 0) hole(k + 2, 6);
            }
        if (cut[4] != 0) {
            int first = -1, last = -1; // Stueck, das ganz neben der Strasse liegt
            for (int i = count; i < total; i++) {
                boolean clear = true;
                for (int side = -PATH_HALF + 3; side <= PATH_HALF - 3; side += 5) clear &= ground(beside(i, side, true), beside(i, side, false)) == PATH;
                if (clear && first < 0) first = i;
                if (clear) last = i;
            }
            int k = Math.max(first, (first + last) / 2 - 4);
            jumps.add(k);
            jumps.add(PATH_HALF);
            ramp(k, PATH_HALF);
            hole(k + 2, 5);
        }
        for (int at : plan[2]) ice(calm(taken, at, 14), 14);
        for (int at : plan[3]) rollers.add(calm(taken, at, 8) + 4);
        ramps = array(jumps);
        movers = array(rollers);
        decor = plant(new Random(number + 5));
    }

    private static float curve(float a, float b, float c, float d, float t) {
        return 0.5f * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t * t * t);
    }

    private static int closest(float[] x, float[] y, float px, float py) {
        int best = 0;
        for (int i = 1; i < x.length; i++) if (StrictMath.hypot(x[i] - px, y[i] - py) < StrictMath.hypot(x[best] - px, y[best] - py)) best = i;
        return best;
    }

    private static int[] array(List<Integer> l) {
        int[] out = new int[l.size()];
        for (int i = 0; i < out.length; i++) out[i] = l.get(i);
        return out;
    }

    private void reserve(boolean[] taken, int from, int n) { for (int i = 0; i < n; i++) taken[Math.floorMod(from + i, count)] = true; }

    /** Das geradeste freie Stueck in der Naehe; at in Tausendsteln der Strecke. */
    private int calm(boolean[] taken, int at, int n) {
        int best = count * at / 1000;
        float least = 1e9f;
        for (int d = -count / 12; d <= count / 12; d++) {
            int k = Math.floorMod(count * at / 1000 + d, count);
            float bend = Math.abs(d) * 0.002f;
            for (int i = 0; i < n; i++) {
                if (taken[(k + i) % count]) bend += 50;
                bend += Math.abs(Race.wrap(dir[(k + i + 1) % count] - dir[(k + i) % count]));
            }
            if (bend >= least) continue;
            least = bend;
            best = k;
        }
        reserve(taken, best, n);
        return best;
    }

    /** Punkt i plus n Schritte; von der Abkuerzung aus geht es am Ende auf der Strasse weiter. */
    int next(int i, int n) {
        if (i < count) return Math.floorMod(i + n, count);
        return i + n < total ? i + n : (join + i + n - total) % count;
    }

    /** Punkt i, n Schritte zurueck. */
    int before(int i, int n) {
        if (i < count) return Math.floorMod(i - n, count);
        return i - n >= count ? i - n : Math.floorMod(leave - (n - (i - count)), count);
    }

    /** Dasselbe wie next fuer jemanden, der die Abkuerzung nehmen will. */
    int nextByCut(int i, int n) {
        if (i >= count) return next(i, n);
        int passed = Math.floorMod(i + n - leave, count);
        return Math.floorMod(i - leave + 40, count) < 52 && passed < 60 ? next(count, Math.min(passed, total - count)) : next(i, n);
    }

    /** Punkt neben der Mittellinie, side nach rechts. */
    float beside(int i, float side, boolean wantX) {
        if (i < 0 || i >= total) i = Math.floorMod(i, count);
        return wantX ? x[i] - (float) StrictMath.sin(dir[i]) * side : y[i] + (float) StrictMath.cos(dir[i]) * side;
    }

    /** Traegt fuer jede Zelle den Untergrund und den naechsten Punkt der Strecke ein. */
    private void survey() {
        float[] best = new float[GRID * GRID];
        java.util.Arrays.fill(best, 1e9f);
        java.util.Arrays.fill(nearest, (short) -1);
        java.util.Arrays.fill(ground, (byte) WALL);
        int reach = (int) ((HALF + VERGE) / CELL) + 1;
        for (int i = 0; i < count; i++) {
            int gx = (int) (x[i] / CELL), gy = (int) (y[i] / CELL);
            for (int cy = Math.max(1, gy - reach); cy <= Math.min(GRID - 2, gy + reach); cy++)
                for (int cx = Math.max(1, gx - reach); cx <= Math.min(GRID - 2, gx + reach); cx++) {
                    float dx = (cx + 0.5f) * CELL - x[i], dy = (cy + 0.5f) * CELL - y[i], d = dx * dx + dy * dy;
                    int c = cy * GRID + cx;
                    if (d >= best[c] || d > (HALF + VERGE) * (HALF + VERGE)) continue;
                    best[c] = d;
                    nearest[c] = (short) i;
                    ground[c] = (byte) (d <= HALF * HALF ? ROAD : number == 4 && d > (HALF + EDGE) * (HALF + EDGE) ? HOLE : OFF); // neben den Wolken geht es hinunter
                }
        }
    }

    /** Traegt die Abkuerzung ein, wo noch keine Strasse ist, und daneben einen schmalen Rand. */
    private void path() {
        int wide = PATH_HALF + 14, reach = wide / CELL + 1;
        float[] best = new float[GRID * GRID];
        java.util.Arrays.fill(best, wide * wide);
        for (int i = count; i < total; i++) {
            int gx = (int) (x[i] / CELL), gy = (int) (y[i] / CELL);
            for (int cy = Math.max(1, gy - reach); cy <= Math.min(GRID - 2, gy + reach); cy++)
                for (int cx = Math.max(1, gx - reach); cx <= Math.min(GRID - 2, gx + reach); cx++) {
                    float dx = (cx + 0.5f) * CELL - x[i], dy = (cy + 0.5f) * CELL - y[i], d = dx * dx + dy * dy;
                    int c = cy * GRID + cx;
                    if (d >= best[c] || ground[c] == ROAD) continue;
                    if (d > PATH_HALF * PATH_HALF && ground[c] != WALL && ground[c] != HOLE) continue;
                    best[c] = d;
                    nearest[c] = (short) i;
                    ground[c] = (byte) (d <= PATH_HALF * PATH_HALF ? PATH : OFF);
                }
        }
    }

    /** Trennt Nachbarstrassen, zwischen denen man sonst fast eine halbe Runde ueberspringen koennte. */
    private int[] fence() {
        List<Integer> cells = new ArrayList<>();
        for (int c = 0; c < ground.length - GRID; c++)
            for (int d = c + 1; d <= c + GRID; d += GRID - 1) {
                if (ground[c] == WALL || ground[d] == WALL) continue;
                int apart = Math.floorMod(sector(nearest[c]) - sector(nearest[d]), SECTORS);
                if (apart <= SKIP || apart >= SECTORS - SKIP) continue;
                cells.add(c);
                cells.add(d);
            }
        for (int c : cells) ground[c] = WALL;
        return array(cells);
    }

    /** Alle Zellen neben den Punkten from bis from + n bekommen einen neuen Untergrund. */
    private void cover(int from, int n, float half, int kind) {
        for (int c = 0; c < ground.length; c++) {
            int i = nearest[c];
            if (i < 0 || ground[c] == WALL || i >= count != from >= count) continue;
            int in = from >= count ? i - from : Math.floorMod(i - from, count);
            if (in < 0 || in >= n) continue;
            float dx = (c % GRID + 0.5f) * CELL - x[i], dy = (c / GRID + 0.5f) * CELL - y[i];
            if (dx * dx + dy * dy <= half * half) ground[c] = (byte) kind;
        }
    }

    private void ramp(int at, int half) { cover(at, 2, half, RAMP); }

    /** Graben quer ueber alles: Ohne Schanze kommt man nicht hinueber. */
    private void hole(int at, int n) {
        cover(at, n, 999, HOLE);
        holes.add(new int[] {at, at + n});
    }

    private void ice(int at, int n) { cover(at, n, HALF - 6, ICE); }

    /** Lage eines rollenden Hindernisses zu dieser Zeit: Abstand von der Mitte. */
    static float sway(int mover, int clock) { return (float) StrictMath.sin(clock * 0.045 + mover * 2.1) * (HALF - 8); }

    private void pad(int at, float side) {
        for (int i = 0; i < 4; i++)
            for (float s = -12; s <= 12; s += 2)
                for (float f = 0; f < STEP; f += 2) {
                    int k = Math.floorMod(at + i, count);
                    ground[cell(beside(k, side + s, true) + (float) StrictMath.cos(dir[k]) * f, beside(k, side + s, false) + (float) StrictMath.sin(dir[k]) * f)] = PAD;
                }
    }

    private float[] plant(Random random) {
        float[] out = new float[70 * 3];
        for (int i = 0; i < out.length; ) {
            float px = 30 + random.nextFloat() * (SIZE - 60), py = 30 + random.nextFloat() * (SIZE - 60);
            boolean near = false;
            for (int k = 0; k < total && !near; k++) near = Math.hypot(px - x[k], py - y[k]) < HALF + 34;
            if (near) continue;
            out[i++] = px;
            out[i++] = py;
            out[i++] = 0.8f + random.nextFloat() * 0.6f;
        }
        return out;
    }

    static int cell(float px, float py) {
        int cx = Math.max(0, Math.min(GRID - 1, (int) (px / CELL))), cy = Math.max(0, Math.min(GRID - 1, (int) (py / CELL)));
        return cy * GRID + cx;
    }

    int ground(float px, float py) { return ground[cell(px, py)]; }

    int nearest(float px, float py) { return nearest[cell(px, py)]; }

    int sector(int i) { return main[i] * SECTORS / count; }
}
