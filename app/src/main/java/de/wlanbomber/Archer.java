package de.wlanbomber;

import java.util.Random;

/** Computergegner im Bogenkampf: laeuft auf den Naechsten zu, sammelt Pfeile, zielt mit kleinen Fehlern. */
final class Archer {
    private Archer() {}

    static int think(Arena a, int slot, Random random) {
        Arena.Fighter f = a.fighters[slot];
        if (f.left) return 0;
        if (!f.alive) return drift(a, f);
        if (f.stun > 0) return 0;

        Arena.Fighter foe = null;
        float far = 999;
        for (Arena.Fighter o : a.fighters) {
            if (o == null || o == f || !o.alive) continue;
            float d = Math.abs(Ground.delta(f.x, o.x)) + Math.abs(o.y - f.y) * 1.5f;
            if (d >= far) continue;
            far = d;
            foe = o;
        }
        if (foe == null) return 0;
        float dx = Ground.delta(f.x, foe.x), dy = foe.y - f.y;

        // Nah genug: zuschlagen, wenn der andere noch steht
        if (Math.abs(dx) < 1.7f && Math.abs(dy) < 1.2f && foe.stun == 0 && foe.safe == 0 && f.cool == 0 && random.nextInt(7) == 0)
            return (dx > 0 ? Arena.RIGHT : Arena.LEFT) | Arena.HIT;

        // Gespannter Bogen: kurz halten, dann loslassen
        if (f.plan != 0) {
            if (--f.wait > 0) return Arena.AIM | f.plan;
            int shot = Arena.SHOOT | f.plan;
            f.plan = 0;
            f.wait = 25 + random.nextInt(35);
            return shot;
        }
        if (f.wait > 0) f.wait--;
        if (f.arrows > 0 && f.wait == 0 && f.cool == 0 && Math.abs(dx) < 24 && foe.safe == 0) {
            int shot = solve(a, f, foe, random);
            f.wait = shot == 0 ? 15 : 14 + random.nextInt(12);
            f.plan = shot;
            if (shot != 0) return Arena.AIM | shot;
        }

        // Wohin? Mit Pfeilen auf Schussweite, sonst zum naechsten Koecher
        float goX = dx, goY = dy;
        if (f.arrows < 2) {
            float best = 60;
            for (float[] q : a.quivers) {
                float d = Math.abs(Ground.delta(f.x, q[0])) + Math.abs(q[1] - f.y);
                if (d >= best) continue;
                best = d;
                goX = Ground.delta(f.x, q[0]);
                goY = q[1] - f.y;
            }
            for (Arena.Stuck q : a.stuck) {
                float d = Math.abs(Ground.delta(f.x, q.x)) + Math.abs(q.y - f.y) * 2;
                if (q.step || d >= best) continue;
                best = d;
                goX = Ground.delta(f.x, q.x);
                goY = q.y - f.y;
            }
        } else if (Math.abs(dx) < 6 && Math.abs(dy) < 3 && foe.stun == 0) goX = -dx; // etwas Abstand halten
        if (a.flood() < f.y + 3) goY = -9;
        return walk(a, f, goX, goY, random);
    }

    private static int walk(Arena a, Arena.Fighter f, float goX, float goY, Random random) {
        int dir = goX > 0 ? 1 : -1, out = Math.abs(goX) < 0.4f ? 0 : dir > 0 ? Arena.RIGHT : Arena.LEFT;
        int cx = (int) Math.floor(f.x + dir * 0.9f), feet = (int) Math.floor(f.y - 0.1f);
        boolean low = wall(a, cx, feet), high = wall(a, cx, feet - 1);
        // Niedriger Durchgang: buecken; Mauer: einschlagen; sonst springen
        if (high && !low) return out | Arena.CROUCH;
        if ((a.tile(cx, feet) == Ground.BRICK || a.tile(cx, feet - 1) == Ground.BRICK) && f.cool == 0) return out | Arena.HIT;
        boolean stuck = Math.abs(f.vx) < 0.03f && out != 0;
        boolean gap = f.air == 0 && !wall(a, cx, feet + 1) && !wall(a, cx, feet + 2) && !wall(a, cx, feet + 3) && a.tile(cx, feet + 1) != Ground.WOOD;
        boolean up = goY < -2 && random.nextInt(25) == 0;
        boolean jump = low || stuck || gap || up;
        if (f.air > 0) jump = f.vy < 0; // Taste im Aufstieg halten
        else if (f.jumped) jump = false;
        if (goY > 2.5f && f.air == 0 && a.tile((int) Math.floor(f.x), feet + 1) == Ground.WOOD) return Arena.CROUCH | (f.jumped ? 0 : Arena.JUMP);
        return out | (jump ? Arena.JUMP : 0);
    }

    private static boolean wall(Arena a, int cx, int cy) {
        int t = a.tile(cx, cy);
        return t != Ground.AIR && t != Ground.WOOD;
    }

    /** Sucht Winkel und Spannung, deren Flugbahn den Gegner trifft; 0, wenn keine passt. */
    private static int solve(Arena a, Arena.Fighter f, Arena.Fighter foe, Random random) {
        boolean right = Ground.delta(f.x, foe.x) > 0;
        for (int power = 63; power >= 35; power -= 14)
            for (int up = 12; up >= -52; up -= 3) {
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
