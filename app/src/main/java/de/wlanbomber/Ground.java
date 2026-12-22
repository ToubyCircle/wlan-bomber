package de.wlanbomber;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Das Gelaende des Bogenkampfs: sechs von acht Bauteilen, je 16 Felder breit, in zufaelliger Reihenfolge.
 * Rechts geht es nahtlos links weiter. Aus derselben Nummer entsteht auf jedem Geraet dasselbe Gelaende.
 */
final class Ground {
    static final int PART = 16, PARTS = 6, W = PART * PARTS, H = 28, TOP = 8;
    static final int AIR = 0, STONE = 1, EARTH = 2, BRICK = 3, WOOD = 4, SPRING = 5;

    // # Fels, E Erde, B Mauer, = Holzsteg, S Sprungpilz, O Fass, T Fackel, @ Zielscheibe, W Gewicht am Seil, A Pfeile
    static final String[][] SHAPES = {
            { // Wachturm
                "................",
                "....BBBBBBBB....",
                "....B......B....",
                "....@..A...B....",
                "....========....",
                ".....B....B.....",
                ".....B....B.....",
                "...==B.T..B==...",
                ".....B....B.....",
                ".....======.....",
                ".....B....B.....",
                "==...B....B...==",
                ".....B....B.....",
                "..........B.....",
                "S.....O.........",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "################",
                "################"},
            { // Schlucht mit Bruecke
                "................",
                "................",
                "................",
                ".......A........",
                "......====......",
                "................",
                "................",
                "..==........==..",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................",
                "T..............T",
                "EEE==========EEE",
                "EEE..........EEE",
                "EEE..........EEE",
                "###S...OA...S###",
                "################"},
            { // Hoehle mit Gewicht
                "................",
                "................",
                "................",
                "................",
                "................",
                "....EEEEEEEE....",
                "...EEEEEEEEEE...",
                "..EEEEEEEEEEEE..",
                "..E..........E..",
                "..E..........E..",
                ".......W........",
                "................",
                "................",
                "...........T....",
                "......A....O....",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "################",
                "################"},
            { // Baumhaus
                "................",
                "......A.........",
                "...==========...",
                ".......##.......",
                ".......##.......",
                ".......##.......",
                "====...##...====",
                ".......##.......",
                ".......##.......",
                ".......##....T..",
                "...====##====...",
                "................",
                "................",
                "................",
                "..S..........O..",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "################",
                "################"},
            { // Steilwand zum Erklettern mit Pfeilen
                "................",
                "................",
                "......A..O......",
                ".....#######....",
                ".....#######....",
                ".....#######....",
                ".....#######....",
                ".....#######....",
                ".....#######@...",
                ".....#######....",
                "..==.#######....",
                ".....#######.==.",
                ".....#######....",
                ".....BBBBBBB....",
                ".....BBBBBBB....",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "################",
                "################"},
            { // Lagerhaus
                "................",
                "................",
                "................",
                "................",
                "................",
                "..============..",
                "..B..........B..",
                "..B..........B..",
                "..B..W....W..B..",
                "..B...====...B..",
                "..B..........B..",
                "..B..........B..",
                ".............B..",
                "................",
                "T...O..A..O....T",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "################",
                "################"},
            { // Schwebende Inseln
                "................",
                "...........A....",
                "..........EEEE..",
                "...........EE...",
                "...@............",
                "..EEEE..........",
                "...EE...........",
                "................",
                ".........====...",
                "................",
                "................",
                "..===...........",
                "................",
                "................",
                "........S....O..",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "################",
                "################"},
            { // Huegel mit Ruine
                "................",
                "................",
                "................",
                "................",
                "................",
                "................",
                "......======....",
                "......B....B....",
                "......B..T.B....",
                "......B....B....",
                "...........B....",
                "......O..A......",
                ".....EEEEEEE....",
                "...EEEEEEEEEEE..",
                "..EEEEEEEEEEEEE.",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "EEEEEEEEEEEEEEEE",
                "################",
                "################"}};

    private static Ground last;

    final int number;
    private final byte[] tiles = new byte[W * H];
    /** Je zwei Zahlen x, y; Feldmitte. */
    final float[] barrels, torches, targets, weights, quivers;
    /** Wo das Seil jedes Gewichts oben haengt. */
    final float[] anchors;

    static synchronized Ground get(int number) {
        if (last == null || last.number != number) last = new Ground(number);
        return last;
    }

    private Ground(int number) {
        this.number = number;
        Random random = new Random(number * 7919L + 13);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < SHAPES.length; i++) order.add(i);
        Collections.shuffle(order, random);
        List<Float> o = new ArrayList<>(), t = new ArrayList<>(), z = new ArrayList<>(), w = new ArrayList<>(), a = new ArrayList<>(), q = new ArrayList<>();
        for (int p = 0; p < PARTS; p++) {
            boolean flip = random.nextBoolean();
            String[] shape = SHAPES[order.get(p)];
            for (int y = 0; y < shape.length; y++)
                for (int x = 0; x < PART; x++) {
                    char c = shape[y].charAt(flip ? PART - 1 - x : x);
                    int cx = p * PART + x, cy = TOP + y;
                    tiles[cy * W + cx] = (byte) (c == '#' ? STONE : c == 'E' ? EARTH : c == 'B' ? BRICK : c == '=' ? WOOD : c == 'S' ? SPRING : AIR);
                    List<Float> list = c == 'O' ? o : c == 'T' ? t : c == '@' ? z : c == 'W' ? w : c == 'A' ? q : null;
                    if (list == null) continue;
                    list.add(cx + 0.5f);
                    list.add(cy + 0.5f);
                }
        }
        for (int i = 0; i < w.size(); i += 2) { // Seil bis zur Decke
            int cx = (int) (float) w.get(i), cy = (int) (float) w.get(i + 1);
            while (cy > 0 && tiles[cy * W + cx] == AIR) cy--;
            a.add(cy + 1f);
        }
        barrels = array(o);
        torches = array(t);
        targets = array(z);
        weights = array(w);
        anchors = array(a);
        quivers = array(q);
    }

    private static float[] array(List<Float> l) {
        float[] out = new float[l.size()];
        for (int i = 0; i < out.length; i++) out[i] = l.get(i);
        return out;
    }

    int tile(int index) { return tiles[index]; }

    /** Laesst sich dieses Feld ueberhaupt zerstoeren? */
    static boolean soft(int tile) { return tile == EARTH || tile == BRICK || tile == WOOD; }

    /** x auf 0 bis W zurueckgefuehrt. */
    static float wrap(float x) {
        x %= W;
        if (x < 0) x += W;
        return x >= W ? 0 : x;
    }

    /** Kuerzester Weg von a nach b, negativ nach links. */
    static float delta(float a, float b) {
        float d = wrap(b - a);
        return d > W / 2f ? d - W : d;
    }
}
