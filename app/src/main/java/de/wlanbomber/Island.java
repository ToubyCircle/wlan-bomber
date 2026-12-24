package de.wlanbomber;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Random;

/**
 * Karte der Schatzinsel, aus einer Zahl berechnet: aussen je Spieler ein Landstueck, durch Fluesse getrennt, dann ein Ringfluss, die Wildnis,
 * ein breiter See und in der Mitte der Schatz hinter Granit. Aendert sich nie; was gefaellt oder ueberbrueckt ist, merkt sich Treasure.
 */
final class Island {
    static final int N = 56;
    static final int SEA = 0, WATER = 1, GRASS = 2, TREE = 3, ROCK = 4, GRANITE = 5;
    private static final float MID = N / 2f;

    final byte[] kind = new byte[N * N];
    /** Laufende Nummer der Zellen, die sich aendern koennen, sonst -1. */
    final short[] index = new short[N * N];
    int changing;
    final int[] homes;
    int chest;
    private final int seed, many;
    private static Island last;

    /** many: Zahl der Landstuecke, 2 bis 6. */
    static synchronized Island get(int seed, int many) {
        if (last == null || last.seed != seed || last.many != many) last = new Island(seed, many);
        return last;
    }

    private Island(int seed, int many) {
        this.seed = seed;
        this.many = many;
        homes = new int[many];
        long s = seed;
        do build(new Random(s++ * 7919 + many)); while (!fine());
        for (int c = 0; c < index.length; c++) index[c] = kind[c] == SEA || kind[c] == GRASS ? -1 : (short) changing++;
    }

    static int cell(float x, float y) { return Math.max(0, Math.min(N - 1, (int) y)) * N + Math.max(0, Math.min(N - 1, (int) x)); }
    static float x(int cell) { return cell % N + 0.5f; }
    static float y(int cell) { return cell / N + 0.5f; }

    /** Weiches Rauschen zwischen -1 und 1. */
    private static float[] noise(Random random, int step) {
        int n = N / step + 2;
        float[] at = new float[n * n], out = new float[N * N];
        for (int i = 0; i < at.length; i++) at[i] = random.nextFloat() * 2 - 1;
        for (int c = 0; c < out.length; c++) {
            float fx = c % N / (float) step, fy = c / N / (float) step;
            int ix = (int) fx, iy = (int) fy;
            fx -= ix;
            fy -= iy;
            fx *= fx * (3 - 2 * fx);
            fy *= fy * (3 - 2 * fy);
            int i = iy * n + ix;
            out[c] = (at[i] * (1 - fx) + at[i + 1] * fx) * (1 - fy) + (at[i + n] * (1 - fx) + at[i + n + 1] * fx) * fy;
        }
        return out;
    }

    private void build(Random random) {
        float[] bendX = noise(random, 9), bendY = noise(random, 9), wood = noise(random, 5), stone = noise(random, 4);
        double turn = random.nextDouble() * 2 * Math.PI, part = 2 * Math.PI / many;
        for (int c = 0; c < kind.length; c++) {
            double dx = x(c) - MID + 2.4 * bendX[c], dy = y(c) - MID + 2.4 * bendY[c], far = Math.hypot(dx, dy);
            double angle = Math.floorMod((long) ((Math.atan2(dy, dx) - turn) * 1e6), (long) (part * 1e6)) / 1e6; // im eigenen Sektor, die Grenze liegt bei 0
            double border = far * Math.sin(Math.min(Math.PI / 2, Math.min(angle, part - angle)));
            int edge = Math.min(Math.min(c % N, c / N), Math.min(N - 1 - c % N, N - 1 - c / N));
            int k = edge < 1 || far > 25.6 ? SEA : far > 17.6 ? border < 1.15 ? WATER : GRASS : far > 15.4 ? WATER : far > 11.3 ? GRASS : far > 8.2 ? WATER : far > 6 ? GRASS : far > 3.4 ? GRANITE : GRASS;
            if (k == GRASS && far > 6) {
                float wild = far < 17 ? 0.12f : 0; // die Wildnis ist dichter
                if (wood[c] * 0.6f + random.nextFloat() * 0.7f > 0.48f - wild) k = TREE;
                else if (stone[c] * 0.6f + random.nextFloat() * 0.7f > 0.62f - wild / 2) k = ROCK;
            }
            kind[c] = (byte) k;
        }
        chest = cell(MID + random.nextInt(3) - 1, MID + random.nextInt(3) - 1);
        for (int i = 0; i < many; i++) {
            double a = turn + (i + 0.5) * part;
            homes[i] = cell((float) (MID + 21.3 * Math.cos(a)), (float) (MID + 21.3 * Math.sin(a)));
            for (int c = 0; c < kind.length; c++) if (kind[c] >= TREE && far(c, homes[i]) < 2.3) kind[c] = GRASS;
        }
    }

    static double far(int a, int b) { return Math.hypot(a % N - b % N, a / N - b / N); }

    /** Trennen die Fluesse wirklich alle, und hat jeder genug, um anzufangen? */
    private boolean fine() {
        int[] least = new int[2];
        Arrays.fill(least, 999);
        for (int home : homes) {
            for (int c = 0; c < kind.length; c++) if (kind[c] != GRASS && far(c, home) < 2.3) return false;
            boolean[] here = flood(home, GRANITE);
            int land = 0, trees = 0, rocks = 0;
            for (int c = 0; c < here.length; c++) {
                if (!here[c]) continue;
                land++;
                if (kind[c] == TREE) trees++;
                if (kind[c] == ROCK) rocks++;
            }
            for (int other : homes) if (other != home && here[other]) return false;
            if (here[chest] || land < 90 || trees < 14 || rocks < 9) return false;
        }
        boolean[] core = flood(chest, ROCK); // der Granit muss den Schatz ganz umschliessen
        int inside = 0;
        for (int c = 0; c < core.length; c++) {
            if (core[c] && far(c, chest) > 9) return false;
            if (core[c]) inside++;
        }
        return inside >= 9 && inside < 90;
    }

    /** Alles, was von hier aus zusammenhaengt; begehbar ist Land bis zu dieser Art. */
    private boolean[] flood(int from, int most) {
        boolean[] seen = new boolean[N * N];
        ArrayDeque<Integer> open = new ArrayDeque<>();
        seen[from] = true;
        open.add(from);
        while (!open.isEmpty()) {
            int c = open.poll();
            for (int d : new int[] {1, -1, N, -N}) {
                int e = c + d;
                if (e < 0 || e >= seen.length || seen[e] || kind[e] < GRASS || kind[e] > most) continue;
                seen[e] = true;
                open.add(e);
            }
        }
        return seen;
    }
}
