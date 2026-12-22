package de.wlanbomber;

import java.util.Random;

/** Eine Rennstrecke: geschlossene Mittellinie auf einer Karte von 1024 x 1024 Einheiten. */
final class Track {
    static final int SIZE = 1024, CELL = 4, GRID = SIZE / CELL, HALF = 46, SECTORS = 12;
    static final int OFF = 0, ROAD = 1, WALL = 2, PAD = 3;
    private static final float STEP = 8, VERGE = 62; // Abstand der Stuetzpunkte; so breit ist das Gelaende neben der Strasse

    private static final String[] NAMES = {"Wiesenrunde", "Dünenschleife", "Polarnacht"};
    private static final int[][] POINTS = {
            {165, 620, 160, 420, 200, 240, 350, 150, 520, 190, 620, 320, 750, 380, 865, 490, 870, 680, 770, 840, 610, 850, 490, 760, 370, 760, 230, 750},
            {150, 520, 160, 300, 290, 160, 440, 210, 480, 380, 600, 450, 680, 300, 790, 170, 890, 280, 870, 470, 850, 640, 740, 770, 560, 700, 420, 620, 330, 740, 230, 700},
            {140, 560, 180, 380, 330, 340, 350, 190, 500, 130, 670, 170, 700, 330, 840, 400, 890, 560, 800, 690, 640, 640, 510, 540, 400, 610, 470, 760, 420, 890, 250, 870, 160, 740}};
    private static final Track[] ALL = new Track[NAMES.length];

    final int number, count;
    final String name;
    final float[] x, y, dir;
    final byte[] ground = new byte[GRID * GRID];
    /** Naechster Punkt der Mittellinie, -1 ausserhalb. */
    final short[] nearest = new short[GRID * GRID];
    /** Je Fragezeichen-Kiste x und y. */
    final float[] boxes;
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
        float total = len[n * fine];
        count = Math.round(total / STEP);
        x = new float[count];
        y = new float[count];
        dir = new float[count];
        for (int i = 0, j = 0; i < count; i++) {
            float at = total * i / count;
            while (len[j + 1] < at) j++;
            float t = (at - len[j]) / Math.max(1e-6f, len[j + 1] - len[j]);
            x[i] = fx[j] + (fx[j + 1] - fx[j]) * t;
            y[i] = fy[j] + (fy[j + 1] - fy[j]) * t;
        }
        for (int i = 0; i < count; i++) {
            int a = (i + count - 1) % count, b = (i + 1) % count;
            dir[i] = (float) StrictMath.atan2(y[b] - y[a], x[b] - x[a]);
        }
        survey();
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
        decor = plant(new Random(number + 5));
    }

    private static float curve(float a, float b, float c, float d, float t) {
        return 0.5f * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t * t * t);
    }

    /** Punkt neben der Mittellinie, side nach rechts. */
    float beside(int i, float side, boolean wantX) {
        i = Math.floorMod(i, count);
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
                    ground[c] = (byte) (d <= HALF * HALF ? ROAD : OFF);
                }
        }
    }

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
            for (int k = 0; k < count && !near; k++) near = Math.hypot(px - x[k], py - y[k]) < HALF + 34;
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

    int sector(int i) { return i * SECTORS / count; }
}
