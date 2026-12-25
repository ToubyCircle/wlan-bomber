package de.wlanbomber;

import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.PriorityQueue;
import java.util.Random;

/** Computersiedler: baut erst Huetten, verkauft fuer eine bessere Hacke und bahnt sich dann den Weg zum Schatz. */
final class Digger {
    private static final int N = Island.N, FOOT = 0, ANY = 1;
    private Digger() {}

    static int think(Treasure t, int slot, Random random) {
        Treasure.Settler p = t.settlers[slot];
        if ((t.clock + slot * 5) % 30 == 0) defend(t, slot, p);
        if (p.rest > 0) {
            p.rest--;
            return 0;
        }
        if (p.path == null || p.step >= p.path.length) return plan(t, slot, p, random);
        if (p.work == 0 && Math.hypot(p.x - p.lastX, p.y - p.lastY) < 0.02) p.stuck++;
        else p.stuck = 0;
        p.lastX = p.x;
        p.lastY = p.y;
        if (p.stuck > 40) {
            p.stuck = 0;
            p.path = null;
            p.rest = 5;
            return 1 + random.nextInt(32);
        }
        int next = p.path[p.step], here = Island.cell(p.x, p.y);
        if (t.open(next)) {
            float dx = Island.x(next) - p.x, dy = Island.y(next) - p.y;
            if (Math.hypot(dx, dy) < 0.22) {
                p.step++;
                return 0;
            }
            return direction(dx, dy);
        }
        // Hindernis: genau davorstellen und bearbeiten
        float ox = Island.x(here) - p.x, oy = Island.y(here) - p.y;
        if (p.work == 0 && Math.hypot(ox, oy) > 0.25) return direction(ox, oy);
        if (t.effort(p, next) == 0) {
            p.path = null; // Material fehlt, neu planen
            return 0;
        }
        if (p.work + 1 >= t.effort(p, next)) p.rest = (45 + random.nextInt(60)) * (80 + Math.floorMod(t.number * 31 + slot * 47, 70)) / 100; // verschnauft, jeder verschieden lang, sonst waere er zu flink
        return direction(Island.x(next) - p.x, Island.y(next) - p.y) | Treasure.WORK;
    }

    /** Oeffnet jemand die Truhe und fuehrt schon ein Weg hin, rueckt er mit seinen Soldaten aus, um zu stoeren. */
    private static void defend(Treasure t, int slot, Treasure.Settler p) {
        boolean thief = false, armed = false;
        for (Treasure.Settler q : t.settlers) thief |= q != null && q != p && q.target == t.land.chest;
        for (Treasure.Soldier m : t.soldiers) armed |= m.owner == slot && m.with;
        if (!thief || !armed || Island.far(t.land.chest, Island.cell(p.x, p.y)) < 2) return;
        int[] way = path(t, p, t.land.chest, -1, FOOT);
        if (way == null) return;
        p.path = way;
        p.step = p.rest = 0;
    }

    private static int direction(float dx, float dy) { return 1 + Math.floorMod(Math.round((float) (Math.atan2(dy, dx) * 16 / Math.PI)), 32); }

    private static int plan(Treasure t, int slot, Treasure.Settler p, Random random) {
        p.path = null;
        p.rest = 4 + random.nextInt(8);
        // Jeder hat seine Art: Einer von dreien rueckt mit Soldaten aus, einer schuetzt sich mit einem Turm
        int mood = Math.floorMod(t.number + slot, 3);
        boolean raider = mood == 0 || t.lasting(); // im Langzeitmodus gibt es Schluessel fast nur im Kampf
        List<Integer> houses = new ArrayList<>(Arrays.asList(Treasure.LUMBER, Treasure.QUARRY, Treasure.STORE, Treasure.LUMBER, Treasure.QUARRY)); // ohne Lager ist zu wenig Platz zum Sparen und fuer die Kaserne
        if (raider) houses.add(Treasure.BARRACKS);
        if (t.lasting() || mood == 1) houses.add(Treasure.TOWER);
        int[] have = new int[Treasure.HOUSES];
        for (int type : houses) {
            if (t.count(slot, type) > have[type]++) continue;
            int wood = t.woodFor(slot, type), stone = t.stoneFor(slot, type);
            if (p.level[Treasure.PICK] == 0 && have[type] > 1) break; // erst die Hacke
            if (p.wood < wood) return fetch(t, p, Island.TREE);
            if (p.stone < stone) return fetch(t, p, Island.ROCK);
            int spot = t.spot(p);
            if (spot >= 0 && Island.far(spot, t.home(p)) < 7) return Treasure.BUILD | type << Treasure.NUMBER;
            return go(t, p, near(t, p, random));
        }
        if (p.level[Treasure.PICK] < t.strength()) return save(t, slot, p, Treasure.PICK);
        int victim = victim(t, slot);
        boolean keyless = t.lasting() && p.keys < Treasure.KEYS;
        if (keyless && (!raider || victim < 0)) return save(t, slot, p, Treasure.KEY);
        if (raider && !p.raided && (keyless || !t.lasting())) {
            if (victim < 0 || !t.lasting() && t.clock > 6 * 60 * Game.RATE) p.raided = true;
            else if (!p.ready) return muster(t, slot, p);
            else if (marching(t, slot) == 0) {
                p.ready = false;
                p.raided = !t.lasting(); // sonst gleich noch einmal, es fehlen noch Schluessel
                return 0;
            } else {
                if (Island.far(victim, Island.cell(p.x, p.y)) < 3) {
                    p.rest = 45; // die Soldaten machen das
                    return 0;
                }
                return cross(t, p, path(t, p, victim, -1, ANY));
            }
        }
        if (t.lasting()) { // zur Truhe nur mit Begleitung, sonst stoert dort jeder
            if (marching(t, slot) == 0) p.ready = false;
            if (!p.ready) return muster(t, slot, p);
        }
        return cross(t, p, path(t, p, t.land.chest, -1, ANY));
    }

    private static int marching(Treasure t, int slot) {
        int n = 0;
        for (Treasure.Soldier m : t.soldiers) if (m.owner == slot && m.with) n++;
        return n;
    }

    /** Bildet Soldaten aus, auf zwei Schwertkaempfer einen Bogenschuetzen, bis drei mitlaufen; dann ist er bereit. */
    private static int muster(Treasure t, int slot, Treasure.Settler p) {
        if (marching(t, slot) >= 3) p.ready = true;
        else if (t.troop(slot) >= 3) p.rest = 30; // wartet auf die Ausbildung
        else if (p.coins >= Treasure.SOLDIER) {
            Treasure.House h = t.barracks(slot);
            if (h == null) for (Treasure.House o : t.houses) if (o.owner == slot && o.type == Treasure.BARRACKS) return go(t, p, o.cell);
            if (h == null) p.raided = true;
            else if (h.queued() == 0) return Treasure.TRAIN | (2 * t.troop(slot, Treasure.ARCHER) < t.troop(slot, Treasure.SWORDSMAN) - 1 ? Treasure.ARCHER : Treasure.SWORDSMAN) << Treasure.NUMBER;
            else p.rest = 30;
        } else if (p.stone < 15) return fetch(t, p, Island.ROCK);
        else return t.atHome(p) ? Treasure.SELL | 3 << Treasure.NUMBER : go(t, p, t.home(p));
        return 0;
    }

    /** Spart auf eine Verbesserung oder einen Schluessel und kauft, sobald es reicht. */
    private static int save(Treasure t, int slot, Treasure.Settler p, int tool) {
        int price = t.price(p, tool), worth = p.coins + p.wood + 2 * p.stone;
        if (p.coins >= price && t.atHome(p)) return Treasure.BUY | tool << Treasure.NUMBER;
        if (worth >= price || p.stone >= t.room(slot) - 2) {
            if (!t.atHome(p)) return go(t, p, t.home(p));
            return Treasure.SELL | (p.stone > 0 ? 3 : 1) << Treasure.NUMBER;
        }
        return fetch(t, p, Island.ROCK);
    }

    /** Naechstes fremdes Haus, -1 wenn es keines gibt. */
    private static int victim(Treasure t, int slot) {
        int best = -1;
        for (Treasure.House h : t.houses)
            if (h.owner != slot && (best < 0 || Island.far(h.cell, t.home(t.settlers[slot])) < Island.far(best, t.home(t.settlers[slot])))) best = h.cell;
        return best;
    }

    /** Geht diesen Weg, holt aber zuerst das Material fuer die Bruecken darauf. */
    private static int cross(Treasure t, Treasure.Settler p, int[] way) {
        int water = 0;
        if (way != null) for (int c : way) if (t.at(c) == Island.WATER && !t.open(c)) water++;
        if (p.wood < Math.min(water * Treasure.BRIDGE_WOOD, 36)) return fetch(t, p, Island.TREE);
        if (p.stone < Math.min(water * Treasure.BRIDGE_STONE, 32)) return fetch(t, p, Island.ROCK);
        p.path = way;
        p.step = 0;
        return 0;
    }

    /** Naechster Baum oder Stein, zu dem man zu Fuss kommt; sonst abwarten, bis etwas nachwaechst. */
    private static int fetch(Treasure t, Treasure.Settler p, int kind) {
        p.path = path(t, p, -1, kind, FOOT);
        p.step = 0;
        if (p.path == null) p.rest = 45;
        return 0;
    }

    private static int go(Treasure t, Treasure.Settler p, int cell) {
        p.path = path(t, p, cell, -1, FOOT);
        p.step = 0;
        return 0;
    }

    private static int near(Treasure t, Treasure.Settler p, Random random) {
        for (int i = 0; i < 40; i++) {
            int x = t.home(p) % N + random.nextInt(9) - 4, y = t.home(p) / N + random.nextInt(9) - 4;
            if (x > 0 && y > 0 && x < N - 1 && y < N - 1 && t.buildable(y * N + x)) return y * N + x;
        }
        return t.home(p);
    }

    /** Billigster Weg zu einem Feld oder zum naechsten Feld dieser Art; Hindernisse kosten, was ihr Wegraeumen dauert. Ohne das Startfeld, null wenn es keinen gibt. */
    static int[] path(Treasure t, Treasure.Settler p, int goal, int kind, int how) {
        int from = Island.cell(p.x, p.y);
        int[] cost = new int[N * N], back = new int[N * N];
        Arrays.fill(cost, Integer.MAX_VALUE);
        PriorityQueue<Long> open = new PriorityQueue<>();
        cost[from] = 0;
        back[from] = -1;
        open.add((long) from);
        while (!open.isEmpty()) {
            long top = open.poll();
            int c = (int) (top & 0xFFFF);
            if (top >> 16 > cost[c]) continue;
            if (c == goal || kind >= 0 && c != from && t.at(c) == kind) {
                int n = 0;
                for (int i = c; i != from; i = back[i]) n++;
                int[] way = new int[n];
                for (int i = c; i != from; i = back[i]) way[--n] = i;
                return way;
            }
            for (int d : new int[] {1, -1, N, -N}) {
                int e = c + d;
                if (e < 0 || e >= cost.length) continue;
                int at = t.at(e), price = t.open(e) || e == t.land.chest ? 10
                        : at == Island.TREE || at == Island.ROCK ? 35 : how == FOOT ? -1 : at == Island.WATER ? 110 : at == Island.GRANITE && p.level[Treasure.PICK] >= t.strength() ? 130 : -1;
                if (price < 0 || cost[c] + price >= cost[e]) continue;
                cost[e] = cost[c] + price;
                back[e] = c;
                open.add((long) cost[e] << 16 | e);
            }
        }
        return null;
    }
}
