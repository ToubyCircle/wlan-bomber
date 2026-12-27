package de.wlanbomber;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Der Computergegner an der Kanone: Er rechnet Flugbahnen durch, zielt aber ungenau und schiesst sich erst nach und nach ein. */
final class Gunner {
    private Gunner() {}

    static int think(Cannon w, int slot, Random random) {
        Cannon.Gun g = w.guns[slot];
        if (g.goalAngle < 0) plan(w, g, slot, random);
        int angle = g.angle + step(g.goalAngle - g.angle, 9), power = g.power + step(g.goalPower - g.power, 4);
        int input = Cannon.AIMED | angle | power << Cannon.POWER | g.goalWeapon << Cannon.WEAPON;
        if (g.delay > 0) g.delay--;
        return g.delay > 0 || angle != g.goalAngle || power != g.goalPower ? input : input | Cannon.FIRE;
    }

    private static int step(int d, int most) { return Math.max(-most, Math.min(most, d)); }

    private static void plan(Cannon w, Cannon.Gun g, int slot, Random random) {
        g.delay = 50 + random.nextInt(70);
        g.goalWeapon = Cannon.SHELL;
        if (random.nextInt(100) < 35) {
            int kind = 1 + random.nextInt(Cannon.KINDS - 1);
            if (kind != Cannon.EARTH && g.can(kind)) g.goalWeapon = kind;
        }
        List<Cannon.Gun> foes = new ArrayList<>();
        for (Cannon.Gun f : w.guns) if (f != null && f.alive() && f.side != g.side) foes.add(f);
        g.goalAngle = g.angle;
        g.goalPower = g.power;
        if (foes.isEmpty()) return;
        Cannon.Gun foe = foes.get(random.nextInt(foes.size()));
        float best = 1e9f;
        for (int a = 240; a <= 460; a += 20) {
            int angle = foe.x > g.x ? a : Cannon.HALF_TURN - a; // meist drueben, Flieger landen aber auch einmal hinter ihm
            for (int power = 60; power <= Cannon.FULL; power += 5) {
                float miss = Math.abs(lands(w, g, angle, power) - foe.x);
                if (miss + random.nextFloat() * 1.5f >= best) continue; // unter guten Bahnen eine zufaellige
                best = miss;
                g.goalAngle = angle;
                g.goalPower = power;
            }
        }
        double wrong = 3.5 + 8 * Math.pow(0.7, g.shots); // anfangs einige Laengen daneben
        g.goalPower = (int) Math.max(30, Math.min(Cannon.FULL, Math.round(g.goalPower + random.nextGaussian() * wrong)));
        g.goalAngle = (int) Math.max(5, Math.min(Cannon.HALF_TURN - 5, Math.round(g.goalAngle + random.nextGaussian() * wrong * 0.6)));
    }

    /** Wo ein einfaches Geschoss den Boden erreicht. */
    static float lands(Cannon w, Cannon.Gun g, int angle, int power) {
        Cannon.Shell m = Cannon.shot(g, angle, power);
        for (int i = 0; i < 1600; i++) {
            Cannon.fly(m, w.wind);
            if (m.x < 0 || m.x > Cannon.W) return m.vx > 0 ? 1000 : -1000;
            if (m.y <= w.height(m.x)) return m.x;
        }
        return -1000;
    }
}
