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
        int input = Cannon.AIMED | angle | power << Cannon.POWER | Cannon.bits(g.goalWeapon);
        if (g.delay > 0) g.delay--;
        if (g.goalWeapon == Cannon.STRIKE) return Cannon.AIMED | g.goalAngle | Cannon.bits(Cannon.STRIKE) | (g.delay > 0 ? 0 : Cannon.FIRE);
        return g.delay > 0 || angle != g.goalAngle || power != g.goalPower ? input : input | Cannon.FIRE;
    }

    /** Als Geist schwebt er gemuetlich zu gegnerischen Geschossen und blaest nicht immer rechtzeitig. */
    static int haunt(Cannon w, int slot, Random random) {
        Cannon.Gun g = w.guns[slot];
        Cannon.Shell near = null;
        float best = 1e9f;
        for (Cannon.Shell m : w.shells) {
            float d = (float) Math.hypot(m.x - g.gx, m.y - g.gy);
            if (m.owner == slot || w.mates(m.owner, slot) || d >= best) continue;
            best = d;
            near = m;
        }
        if (near == null) return Cannon.SPIRIT;
        int way = (int) Math.round(Math.atan2(near.y - g.gy, near.x - g.gx) * 512 / Math.PI) & 1023;
        return Cannon.SPIRIT | way | 110 << Cannon.POWER | (best < 7 && random.nextInt(12) == 0 ? Cannon.FIRE : 0);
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
        if (g.can(Cannon.GUNSHIP)) {
            g.goalWeapon = Cannon.GUNSHIP;
            return;
        }
        if (w.turn > 1 && g.can(Cannon.GUARD) && random.nextInt(6) == 0) {
            g.goalWeapon = Cannon.GUARD;
            return;
        }
        Cannon.Gun foe = foes.get(random.nextInt(foes.size()));
        float best = 1e9f, goal = foe.x;
        if (g.y < w.water() + 2.5f && random.nextBoolean()) { // gleich nasse Fuesse: lieber auf trockenen Boden
            float x = g.side == 0 ? 8 + random.nextInt(34) : Cannon.W - 8 - random.nextInt(34);
            if (Math.abs(x - g.x) > 8 && w.height(x) > g.y + 2) {
                goal = x;
                g.goalWeapon = Cannon.PORT;
            }
        }
        if (g.goalWeapon == Cannon.STRIKE) { // auch hier nicht ganz genau
            g.goalAngle = Math.max(0, Math.min(1023, Math.round((foe.x + (float) random.nextGaussian() * 5) * 1023 / Cannon.W)));
            return;
        }
        for (int a = 240; a <= 460; a += 20) {
            int angle = goal > g.x ? a : Cannon.HALF_TURN - a; // meist drueben, Flieger landen aber auch einmal hinter ihm
            for (int power = 60; power <= Cannon.FULL; power += 5) {
                float miss = Math.abs(lands(w, g, angle, power) - goal);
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
