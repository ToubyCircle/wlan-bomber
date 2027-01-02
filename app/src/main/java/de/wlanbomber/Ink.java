package de.wlanbomber;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Eine Zeichnung als Folge von Schritten zu je drei Byte, die nur waechst: So schadet kein verlorenes Paket, und sie laesst sich spaeter nochmals
 * beim Entstehen zusehen. Auch „Zurueck“ und „Leeren“ sind deshalb Schritte.
 */
final class Ink {
    static final int WIDE = 1024, TALL = 768, ITEM = 3, MOST = 1300 * ITEM;
    private static final int START = 0, LINE = 1, TOOL = 2, UNDO = 3, CLEAR = UNDO << 22 | 1;
    /** Strichbreiten im Mass des Blatts. */
    static final int[] WIDTHS = {8, 20, 52};
    static final int COLORS = 15;

    /** Ein Strich, oder das Leeren des Blatts. */
    static final class Stroke {
        int color, width, n;
        boolean clear;
        short[] xy = new short[16];

        private void add(int x, int y) {
            if (n * 2 == xy.length) xy = Arrays.copyOf(xy, n * 4);
            xy[n * 2] = (short) x;
            xy[n * 2 + 1] = (short) y;
            n++;
        }
    }

    private Ink() {}

    static int start(int x, int y) { return START << 22 | x << 11 | y; }
    static int line(int x, int y) { return LINE << 22 | x << 11 | y; }
    static int tool(int color, int width) { return TOOL << 22 | color | width << 4; }
    static int undo() { return UNDO << 22; }
    static int clear() { return CLEAR; }

    /** Was nach so vielen Bytes zu sehen ist. */
    static List<Stroke> strokes(byte[] data, int length) {
        List<Stroke> all = new ArrayList<>();
        int color = 0, width = 1;
        for (int i = 0; i + ITEM <= length && i + ITEM <= data.length; i += ITEM) {
            int item = (data[i] & 0xFF) << 16 | (data[i + 1] & 0xFF) << 8 | data[i + 2] & 0xFF, op = item >> 22;
            int x = Math.min(WIDE - 1, item >> 11 & 2047), y = Math.min(TALL - 1, item & 2047);
            if (op == TOOL) {
                color = Math.min(COLORS - 1, item & 15);
                width = Math.min(WIDTHS.length - 1, item >> 4 & 3);
            } else if (item == CLEAR) {
                Stroke s = new Stroke();
                s.clear = true;
                all.add(s);
            } else if (op == UNDO) {
                if (!all.isEmpty()) all.remove(all.size() - 1); // holt auch ein geleertes Blatt zurueck
            } else if (op == START || all.isEmpty() || all.get(all.size() - 1).clear) {
                Stroke s = new Stroke();
                s.color = color;
                s.width = width;
                s.add(x, y);
                all.add(s);
            } else all.get(all.size() - 1).add(x, y);
        }
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).clear) return new ArrayList<>(all.subList(i + 1, all.size()));
        return all;
    }

    /** Ist darauf etwas zu sehen? Farbe 1 ist Weiss. */
    static boolean visible(byte[] data, int length) {
        for (Stroke s : strokes(data, length)) if (s.color != 1) return true;
        return false;
    }
}
