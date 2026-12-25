package de.wlanbomber;

import java.util.Arrays;
import java.util.PriorityQueue;
import java.util.Random;

/**
 * Computergegner im Bogenkampf. Seinen Weg sucht er mit der echten Bewegungsrechnung: Er probiert Laufen, Springen,
 * Doppelsprung und Fallenlassen in Gedanken aus und fuehrt danach genau die Folge aus, die am besten ans Ziel fuehrt.
 */
final class Archer {
    private Archer() {}

    /** Laufen, Sprung, Doppelsprung, hoch und dann seitlich, gebueckt laufen: je links und rechts; zuletzt durch den Steg fallen. */
    private static final int MOVES = 11, DROP = 10, SEARCH = 60, LONGEST = 90;

    static int think(Arena a, int slot, Random random) {
        Arena.Fighter f = a.fighters[slot];
        if (f.left) return 0;
        if (!f.alive) return drift(a, f);
        if (f.stun > 0 || f.ice > 0) {
            f.route = null;
            f.plan = 0;
            return 0;
        }
        if (f.wait > 0) f.wait--;
        if (f.lost > 0) f.lost--;

        // Eine begonnene Bewegung zu Ende fuehren, sonst landet man woanders als berechnet
        if (f.route != null && f.at < f.route.length) {
            if (!done(f.route[f.at], f.beat, f)) return keys(f.route[f.at], f.beat++);
            f.at++;
            f.beat = 0;
        }

        Arena.Fighter foe = null;
        float far = 999;
        for (Arena.Fighter o : a.fighters) {
            if (o == null || o == f || !o.alive) continue;
            float d = (Math.abs(Ground.delta(f.x, o.x)) + Math.abs(o.y - f.y) * 1.5f) * (o.bot ? 1.6f : 1); // lieber Menschen
            if (d >= far) continue;
            far = d;
            foe = o;
        }
        if (foe == null) return 0;
        float dx = Ground.delta(f.x, foe.x), dy = foe.y - f.y;

        // Gespannter Bogen: kurz halten, dann loslassen
        if (f.plan != 0) {
            if (--f.hold > 0) return Arena.AIM | f.plan;
            int shot = Arena.SHOOT | f.plan;
            f.plan = 0;
            f.wait = 25 + random.nextInt(35);
            return shot;
        }

        // Nah genug: zuschlagen, wenn der andere noch steht
        if (Math.abs(dx) < 1.7f && Math.abs(dy) < 1.2f && foe.stun == 0 && foe.safe == 0 && f.cool == 0 && random.nextInt(7) == 0)
            return (dx > 0 ? Arena.RIGHT : Arena.LEFT) | Arena.HIT;

        if (danger(a, f, slot) && random.nextInt(5) == 0) {
            route(f, new int[] {random.nextBoolean() ? 2 : 3});
            return keys(f.route[0], f.beat++);
        }

        // Sprengpfeile nicht vor die eigenen Fuesse schiessen
        if (f.special == Arena.BLAST && f.extra > 0 && f.loaded == Math.abs(dx) < 4 && f.arrows > 0) return Arena.SWITCH;
        if (Arena.ammo(f) > 0 && f.wait == 0 && f.cool == 0 && f.air == 0 && Math.abs(dx) < 24 && foe.safe == 0) {
            int shot = solve(a, f, foe, random);
            f.sees = shot != 0;
            if (shot == 0) f.wait = 8;
            else {
                f.hold = 14 + random.nextInt(12);
                f.plan = shot;
                return Arena.AIM | shot;
            }
        }

        if (f.route == null || f.at >= f.route.length) {
            float[] goal = goal(a, f, foe, dx, random);
            int[] way = search(a, f, goal[0], goal[1]);
            if (way == null) { // hier geht es nicht weiter: Mauer einschlagen oder eine Weile woanders hin
                int dir = Ground.delta(f.x, goal[0]) > 0 ? 1 : -1;
                if (f.cool == 0 && (brick(a, f, dir) || brick(a, f, -dir))) return (brick(a, f, dir) == dir > 0 ? Arena.RIGHT : Arena.LEFT) | Arena.HIT;
                f.lost = 60;
                f.lostX = Ground.wrap(f.x + (random.nextBoolean() ? 1 : -1) * (6 + random.nextInt(8)));
                way = new int[] {random.nextInt(8)};
            }
            route(f, way);
        }
        return keys(f.route[f.at], f.beat++);
    }

    private static void route(Arena.Fighter f, int[] way) {
        f.route = way;
        f.at = f.beat = 0;
    }

    private static boolean brick(Arena a, Arena.Fighter f, int dir) {
        int cx = (int) Math.floor(f.x + dir * (Arena.HALF + 0.35f)), feet = (int) Math.floor(f.y - 0.1f);
        return a.tile(cx, feet) == Ground.BRICK || a.tile(cx, feet - 1) == Ground.BRICK;
    }

    /** Fliegt ein fremder Pfeil gleich hierher? */
    private static boolean danger(Arena a, Arena.Fighter f, int slot) {
        if (f.air > 0) return false;
        for (Arena.Arrow p : a.arrows) {
            float d = Ground.delta(p.x, f.x);
            if (p.owner != slot && d * p.vx > 0 && Math.abs(d) < 5 && Math.abs(p.y + p.vy * d / p.vx - f.y + 0.8f) < 1.2f) return true;
        }
        return false;
    }

    /** Wohin? Vor der Flut nach oben, ohne Pfeile zum naechsten Koecher, sonst auf Schussweite. */
    private static float[] goal(Arena a, Arena.Fighter f, Arena.Fighter foe, float dx, Random random) {
        if (a.clock > Arena.FLOOD_AT - 90 && f.y > Math.min(a.flood(), Arena.H - 5) - 5) return new float[] {f.x, 6};
        if (f.lost > 0) return new float[] {f.lostX, f.y};
        float best = Arena.ammo(f) < 2 ? 60 : 7, d; // unterwegs auch mitnehmen, was nahe liegt
        float[] to = null;
        if (f.arrows < Arena.MAX_ARROWS)
            for (Arena.Stuck q : a.stuck) {
                d = Math.abs(Ground.delta(f.x, q.x)) + Math.abs(q.y - f.y) * 2;
                if (q.step || d >= best || Arena.ammo(f) > 3) continue;
                best = d;
                to = new float[] {q.x, q.y};
            }
        for (float[] q : a.quivers) {
            d = Math.abs(Ground.delta(f.x, q[0])) + Math.abs(q[1] - f.y);
            if (d >= best || q[2] == 0 && f.arrows > 6) continue;
            best = d;
            to = new float[] {q[0], q[1] + 0.5f};
        }
        if (to != null) return to;
        if (Arena.ammo(f) > 0 && foe.stun == 0 && foe.ice == 0 && Math.abs(dx) < 5) return new float[] {Ground.wrap(foe.x - Math.signum(dx) * 8), f.y}; // Abstand halten
        if (f.sees && Math.abs(dx) < 15) return new float[] {Ground.wrap(f.x + random.nextInt(7) - 3), f.y}; // in Bewegung bleiben
        return new float[] {foe.x, foe.y};
    }

    // ---- Wegsuche ----

    private static int keys(int move, int t) {
        int side = (move & 1) == 0 ? Arena.LEFT : Arena.RIGHT;
        boolean first = t > 0 && t < 15, second = t > 16 && t < 31; // Taste im ersten Schritt los, damit der Sprung zaehlt
        switch (move >> 1) {
            case 0: return side;
            case 1: return side | (first ? Arena.JUMP : 0);
            case 2: return side | (first || second ? Arena.JUMP : 0);
            case 3: return (t > 20 ? side : 0) | (first || second ? Arena.JUMP : 0);
            case 4: return side | Arena.CROUCH;
            default: return t == 0 ? 0 : t < 3 ? Arena.CROUCH | Arena.JUMP : 0;
        }
    }

    private static boolean done(int move, int t, Arena.Fighter f) {
        return t >= LONGEST || f.air == 0 && t >= (move < 2 ? 8 : move == DROP ? 5 : move > 7 ? 12 : 4);
    }

    private static final class Node {
        Arena.Fighter f;
        Node from;
        int move, depth;
        float cost, rest;
    }

    private static float rest(float x, float y, float gx, float gy) { return Math.abs(Ground.delta(x, gx)) * 4.3f + Math.abs(y - gy) * 7; }

    /** Folge von Bewegungen, die dem Ziel am naechsten kommt; null, wenn keine naeher heranfuehrt. */
    private static int[] search(Arena a, Arena.Fighter me, float gx, float gy) {
        PriorityQueue<Node> open = new PriorityQueue<>((p, q) -> Float.compare(p.cost + p.rest, q.cost + q.rest));
        boolean[] seen = new boolean[Arena.W * (Arena.H + 1)];
        Node start = new Node(), best = start;
        start.f = me.copy();
        start.rest = rest(me.x, me.y, gx, gy);
        open.add(start);
        float water = a.flood();
        for (int n = 0; n < SEARCH && !open.isEmpty(); n++) {
            Node o = open.poll();
            if (o.rest < best.rest) best = o;
            if (o.rest < 7) break;
            for (int move = 0; move < MOVES; move++) {
                Arena.Fighter f = o.f.copy();
                int t = 0;
                while (!done(move, t, f)) a.walk(f, keys(move, t++));
                int cell = Arena.index((int) f.x, Math.max(0, Math.min(Arena.H, Math.round(f.y))));
                if (f.air > 0 || seen[cell]) continue;
                seen[cell] = true;
                Node next = new Node();
                next.f = f;
                next.from = o;
                next.move = move;
                next.depth = o.depth + 1;
                next.cost = o.cost + t + (f.y > water ? 150 : 0);
                next.rest = rest(f.x, f.y, gx, gy);
                open.add(next);
            }
        }
        if (best == start || best.rest > start.rest - 2) return null;
        int[] way = new int[best.depth];
        for (Node n = best; n != start; n = n.from) way[n.depth - 1] = n.move;
        return way.length > 5 ? Arrays.copyOf(way, 5) : way; // danach neu ueberlegen, der Gegner laeuft ja auch
    }

    /** Sucht Winkel und Spannung, deren Flugbahn den Gegner trifft; 0, wenn keine passt. */
    private static int solve(Arena a, Arena.Fighter f, Arena.Fighter foe, Random random) {
        boolean right = Ground.delta(f.x, foe.x) > 0;
        for (int power = 63; power >= 35; power -= 14)
            for (int up = 24; up >= -60; up -= 3) {
                int angle = Math.floorMod(right ? up : 128 - up, 256);
                Arena.Arrow p = Arena.nock(f, angle, power);
                for (int i = 0; i < 70; i++) {
                    if (a.fly(p)) break;
                    if (Math.abs(Ground.delta(p.x, foe.x + foe.vx * i * 0.6f)) > 0.5f || p.y < foe.y - foe.tall() || p.y > foe.y) continue;
                    angle = Math.floorMod(angle + (int) Math.round(random.nextGaussian() * 2.2), 256); // niemand zielt perfekt
                    return angle << 8 | power << 16;
                }
            }
        return 0;
    }

    /** Als Geist zum naechsten Licht. */
    private static int drift(Arena a, Arena.Fighter f) {
        f.route = null;
        f.plan = 0;
        float best = 999, gx = 0, gy = 0;
        for (float[] l : a.lights) {
            float dx = Ground.delta(f.x, l[0]), dy = l[1] - f.y + 0.8f, d = Math.abs(dx) + Math.abs(dy);
            if (d >= best) continue;
            best = d;
            gx = dx;
            gy = dy;
        }
        return (gx > 0.3f ? Arena.RIGHT : gx < -0.3f ? Arena.LEFT : 0) | (gy > 0.3f ? Arena.CROUCH : gy < -0.3f ? Arena.JUMP : 0);
    }
}
