package de.wlanbomber;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Der Computergegner im Bomben-Spiel. Er sieht nur, was auch ein Mitspieler sieht, und ist absichtlich nicht perfekt:
 * Fremde Bomben bemerkt er erst nach einer Schrecksekunde, manche viel zu spaet, und er bleibt immer wieder kurz stehen.
 */
final class Rival {
    /** Fernzuender: Die eigenen zuendet er selbst, bei fremden kann es jederzeit so weit sein, wegkommen will man trotzdem. */
    /** Schrecksekunde bei fremden Bomben, und wie viel Zuendschnur eine uebersehene noch hat, wenn er sie bemerkt. */
    private static final int STARTLE = 18, LATE = 24;
    private static final int MINE = 5000, THEIRS = 70, SAFE = 100_000, CELLS = World.W * World.H;

    private Rival() {}

    /** Schritte, bis es auf jedem Feld brennt; 0 = brennt schon, SAFE = keine Gefahr. extra ist eine gedachte Bombe. */
    static int[] danger(World w, int slot, World.Bomb extra) { return danger(w, slot, extra, false); }

    /** human: ohne die Bomben, die er noch nicht bemerkt hat. */
    private static int[] danger(World w, int slot, World.Bomb extra, boolean human) {
        int[] out = new int[CELLS];
        Arrays.fill(out, SAFE);
        List<World.Bomb> known = new ArrayList<>();
        for (World.Bomb b : w.bombs) if (!human || !missed(w, b, slot)) known.add(b);
        int n = known.size() + (extra == null ? 0 : 1);
        World.Bomb[] bombs = known.toArray(new World.Bomb[n]);
        if (extra != null) bombs[n - 1] = extra;
        int[] fuse = new int[n];
        for (int i = 0; i < n; i++) fuse[i] = !bombs[i].remote ? bombs[i].fuse : bombs[i].owner == slot ? MINE : THEIRS;
        for (int round = 0; round < n; round++) // Kettenreaktionen: die fruehere Bombe zuendet die spaetere
            for (int i = 0; i < n; i++) spread(w, bombs, i, fuse, null);
        for (int i = 0; i < n; i++) spread(w, bombs, i, fuse, out);
        for (int c = 0; c < CELLS; c++) if (w.fire[c] > 0) out[c] = 0;
        if (w.timer < 60) // gleich wachsen die Waende zu
            for (int k = 0; k < 14 && w.closed + k < World.SPIRAL.length; k++) {
                int c = World.SPIRAL[w.closed + k];
                out[c] = Math.min(out[c], w.timer + k * 6);
            }
        return out;
    }

    /** Hat er diese fremde Bombe noch nicht bemerkt? Von fuenf uebersieht er eine fast bis zuletzt. */
    private static boolean missed(World w, World.Bomb b, int slot) {
        if (b.owner == slot || b.remote) return false;
        int luck = Math.floorMod(b.cell * 31 + b.owner * 7 + slot * 13 + w.round * 5, 5);
        return b.fuse > (luck == 0 ? LATE : World.FUSE - STARTLE);
    }

    private static void spread(World w, World.Bomb[] bombs, int i, int[] fuse, int[] out) {
        World.Bomb b = bombs[i];
        if (out != null) out[b.cell] = Math.min(out[b.cell], fuse[i]);
        for (int d = World.UP; d <= World.LEFT; d++)
            for (int k = 1, c = b.cell; k <= b.range; k++) {
                c += World.DX[d] + World.DY[d] * World.W;
                if (w.solid(c)) break;
                if (out != null) out[c] = Math.min(out[c], fuse[i]);
                boolean stop = w.cells[c] != World.EMPTY;
                for (int j = 0; j < bombs.length; j++)
                    if (bombs[j].cell == c) {
                        if (out == null) fuse[j] = Math.min(fuse[j], fuse[i]);
                        stop = true;
                    }
                if (stop) break;
            }
    }

    /** Wege ab dem eigenen Feld, die nicht durchs Feuer fuehren. dist = Felder bis dahin oder -1, from = voriges Feld. */
    private static void explore(World w, World.Player p, int start, int[] danger, int blocked, int[] dist, int[] from) {
        Arrays.fill(dist, -1);
        int[] queue = new int[CELLS];
        int head = 0, tail = 0;
        float ticks = World.UNIT / (float) p.step();
        dist[start] = 0;
        queue[tail++] = start;
        while (head < tail) {
            int c = queue[head++];
            for (int d = World.UP; d <= World.LEFT; d++) {
                int n = c + World.DX[d] + World.DY[d] * World.W;
                if (dist[n] >= 0 || w.solid(n) || w.bombAt(n) != null || n == blocked) continue;
                float arrive = (dist[c] + 1) * ticks, leave = arrive + ticks;
                boolean burns = danger[n] != SAFE && leave + 3 > danger[n] && arrive < danger[n] + World.FIRE + 3;
                if (burns) continue;
                dist[n] = dist[c] + 1;
                from[n] = c;
                queue[tail++] = n;
            }
        }
    }

    /** Kommt man noch weg, wenn man auf diesem Feld eine Bombe legt? */
    private static boolean escapes(World w, World.Player p, int slot, int cell) {
        int[] danger = danger(w, slot, new World.Bomb(cell, World.FUSE, slot, p.range)), dist = new int[CELLS], from = new int[CELLS];
        explore(w, p, cell, danger, cell, dist, from);
        for (int c = 0; c < CELLS; c++) if (dist[c] > 0 && dist[c] < 7 && danger[c] == SAFE) return true;
        return false;
    }

    /** Was bringt eine Bombe auf diesem Feld? */
    private static int worth(World w, World.Player p, int slot, int cell) {
        int out = 0;
        for (int d = World.UP; d <= World.LEFT; d++)
            for (int k = 1, c = cell; k <= p.range; k++) {
                c += World.DX[d] + World.DY[d] * World.W;
                if (w.cells[c] == World.CRATE) out += 3;
                if (w.solid(c) || w.bombAt(c) != null) break;
                for (int s = 0; s < Game.SLOTS; s++)
                    if (s != slot && w.players[s] != null && w.players[s].alive && w.players[s].cell() == c) out += 6;
                if (w.cells[c] != World.EMPTY) break;
            }
        return out;
    }

    static int think(World w, int slot, Random random) {
        World.Player p = w.players[slot];
        int here = p.cell();
        int[] danger = danger(w, slot, null, true), dist = new int[CELLS], from = new int[CELLS];
        explore(w, p, here, danger, -1, dist, from);

        int goal = -1;
        if (danger[here] != SAFE) { // weg hier, auf das naechste sichere Feld
            for (int c = 0; c < CELLS; c++) if (dist[c] > 0 && danger[c] == SAFE && (goal < 0 || dist[c] < dist[goal])) goal = c;
            if (goal < 0) for (int c = 0; c < CELLS; c++) // nichts ganz sicher: wenigstens dorthin, wo es am spaetesten brennt
                if (dist[c] > 0 && danger[c] > danger[here] && (goal < 0 || danger[c] > danger[goal])) goal = c;
            return head(p, here, goal, from);
        }
        // Eigene Fernzuender ausloesen, sobald man selbst sicher steht
        for (World.Bomb b : w.bombs) if (b.remote && b.owner == slot && w.tick % 45 == 0) return World.DETONATE;
        if ((w.tick / 15 + slot * 3) % 5 == 0) return World.NONE; // kurz nachdenken

        int laid = 0;
        for (World.Bomb b : w.bombs) if (b.owner == slot) laid++;
        boolean ready = laid < p.bombs;
        float best = 0;
        for (int c = 0; c < CELLS; c++) {
            if (dist[c] < 0 || danger[c] != SAFE) continue;
            float value = w.cells[c] >= World.BOMBS ? 14 : 0;
            if (w.cells[c] == World.EMPTY) {
                int worth = worth(w, p, slot, c);
                // Nur Felder, von denen er nach dem Legen auch wegkommt; sonst stuende er dort ewig und wartete
                if (worth > 0 && worth * (ready ? 1 : 0.5f) > value && escapes(w, p, slot, c)) value = worth * (ready ? 1 : 0.5f);
            }
            // Ohne lohnendes Ziel dem Gegner naeher kommen
            for (World.Player o : w.players)
                if (o != null && o != p && o.alive) value += 2f / (1 + Math.abs(c % World.W - (o.x >> 8)) + Math.abs(c / World.W - (o.y >> 8)));
            value = value / (dist[c] + 3) + (c * 7919 + w.round * 31) % 13 * 0.002f; // kleine Vorlieben, sonst zoegert er zwischen Gleichem
            if (value > best) {
                best = value;
                goal = c;
            }
        }
        if (goal == here) {
            // Nicht jede Gelegenheit sofort nutzen, sonst haette man gegen ihn kaum eine Chance
            boolean lay = ready && w.cells[here] == World.EMPTY && w.bombAt(here) == null && worth(w, p, slot, here) >= 3
                    && random.nextInt(18) == 0 && escapes(w, p, slot, here);
            return lay ? World.DROP : World.NONE;
        }
        return head(p, here, goal, from);
    }

    /** Richtung des ersten Schritts auf dem Weg zum Ziel. */
    private static int head(World.Player p, int here, int goal, int[] from) {
        if (goal < 0 || goal == here) return World.NONE;
        int c = goal;
        while (from[c] != here) c = from[c];
        for (int d = World.UP; d <= World.LEFT; d++)
            if (here + World.DX[d] + World.DY[d] * World.W == c) return p.confused > 0 ? World.opposite(d) : d;
        return World.NONE;
    }
}
