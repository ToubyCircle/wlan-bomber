package de.wlanbomber;

import java.util.Arrays;

/**
 * Farbe und Kopf der Figuren. Jeder legt fuer seine Farben eine Prioritaet fest; wollen zwei dieselbe, bekommt sie, wer zuerst online war,
 * und der andere seine naechste. Ein Wunsch passt in eine Zahl: je vier Bit die Farben ab der liebsten (1 bis COLORS, 0 = keine), darueber der Kopf (0 = egal).
 */
final class Looks {
    static final int COLORS = 9, HEADS = 12, RANKS = Game.SLOTS; // mehr Raenge braucht es nicht: hoechstens fuenf Farben sind weg
    static final String[] COLOR_NAMES = {"Gelb", "Blau", "Pink", "Grün", "Violett", "Weiß", "Rot", "Orange", "Türkis"};
    static final String[] HEAD_NAMES = {"Bär", "Katze", "Hase", "Schnecke", "Drache", "Hund", "Einhorn", "Frosch", "Igel", "Elefant", "Ente", "Hirsch"};

    private Looks() {}

    static int color(int look) { return look & 15; }
    static int head(int look) { return look >> 4 & 15; }
    static int look(int color, int head) { return color | head << 4; }
    static boolean valid(int look) { return look >= 0 && look < 256 && color(look) < COLORS && head(look) < HEADS; }

    /** So sieht ein Platz ohne Wuensche aus. */
    static int plain(int slot) { return look(slot, slot); }

    static int[] plain() {
        int[] out = new int[Game.SLOTS];
        for (int s = 0; s < out.length; s++) out[s] = plain(s);
        return out;
    }

    // ---- Wunsch ----

    /** Farbe auf diesem Rang ab 0, sonst -1. */
    static int ranked(int wish, int rank) { return rank >= RANKS ? -1 : Math.min(COLORS, wish >> 4 * rank & 15) - 1; }

    /** Rang dieser Farbe ab 0, sonst -1. */
    static int rank(int wish, int color) {
        for (int r = 0; r < RANKS; r++) if (ranked(wish, r) == color) return r;
        return -1;
    }

    /** Gewuenschter Kopf, sonst -1. */
    static int wishedHead(int wish) {
        int h = (wish >> 4 * RANKS & 15) - 1;
        return h < HEADS ? h : -1;
    }

    /** Antippen: gibt der Farbe die naechste Prioritaet oder nimmt sie heraus; die folgenden ruecken nach. */
    static int toggle(int wish, int color) {
        int out = wish & 15 << 4 * RANKS, n = 0;
        boolean had = false;
        for (int r = 0; r < RANKS; r++) {
            int c = ranked(wish, r);
            had |= c == color;
            if (c >= 0 && c != color) out |= c + 1 << 4 * n++;
        }
        return had || n >= RANKS ? out : out | color + 1 << 4 * n;
    }

    /** Nimmt diesen Kopf oder, wenn er schon gewaehlt war, wieder irgendeinen. */
    static int withHead(int wish, int head) { return wish & (1 << 4 * RANKS) - 1 | (wishedHead(wish) == head ? 0 : head + 1 << 4 * RANKS); }

    /** Wunsch, der genau dieses Aussehen behaelt. */
    static int keep(int look) { return color(look) + 1 | head(look) + 1 << 4 * RANKS; }

    // ---- Verteilen ----

    /** Aussehen aller Plaetze. since: seit wann online; id entscheidet bei Gleichstand. Leere Plaetze und Computer haben den Wunsch 0. */
    static int[] assign(int[] wishes, long[] since, int[] ids) {
        int n = wishes.length;
        int[] colors = new int[n], heads = new int[n], out = new int[n];
        Arrays.fill(colors, -1);
        Integer[] order = new Integer[n];
        for (int s = 0; s < n; s++) order[s] = s;
        Arrays.sort(order, (a, b) -> since[a] != since[b] ? Long.compare(since[a], since[b]) : Integer.compare(ids[a], ids[b]));
        int taken = 0, used = 0;
        for (int s : order)
            for (int r = 0; r < RANKS && colors[s] < 0; r++) {
                int c = ranked(wishes[s], r);
                if (c < 0 || (taken >> c & 1) != 0) continue;
                colors[s] = c;
                taken |= 1 << c;
            }
        for (int s = 0; s < n; s++) {
            heads[s] = wishedHead(wishes[s]);
            if (heads[s] >= 0) used |= 1 << heads[s];
        }
        for (int s = 0; s < n; s++) { // was uebrig ist, moeglichst das Uebliche
            for (int c = -1; colors[s] < 0; c++) {
                int next = c < 0 ? s : c;
                if ((taken >> next & 1) != 0) continue;
                colors[s] = next;
                taken |= 1 << next;
            }
            for (int h = -1; heads[s] < 0; h++) {
                int next = h < 0 ? s : h;
                if ((used >> next & 1) != 0) continue;
                heads[s] = next;
                used |= 1 << next;
            }
            out[s] = look(colors[s], heads[s]);
        }
        return out;
    }
}
