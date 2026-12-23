package de.wlanbomber;

import java.util.Random;

/** Computergegner im Luftkampf: sucht Bomben in Wolken, wirft sie auf die naechste Basis und schiesst, was ihm vor die Nase fliegt. */
final class Pilot {
    private Pilot() {}

    /** Als Geist: zum naechsten Licht. */
    private static int haunt(Flight f, Flight.Plane p, int slot) {
        float best = 1e9f, tx = 10, ty = 14 - p.y;
        for (float[] l : f.lights) {
            float dx = f.delta(p.x, l[0]), dy = l[1] - p.y, d = (float) Math.hypot(dx, dy);
            if (d >= best) continue;
            best = d;
            tx = dx;
            ty = dy;
        }
        return Flight.steer(Math.atan2(ty, tx) + Math.sin(f.clock * 0.06 + slot * 2) * 0.3);
    }

    static int think(Flight f, int slot, Random random) {
        Flight.Plane p = f.planes[slot];
        if (!p.flying()) return 0;
        int bits = 0;
        float tx = 10, ty = 0; // Ziel, vom Flugzeug aus gesehen
        // Naechster Gegner und naechste fremde Basis
        Flight.Plane prey = null, home = null;
        float close = 1e9f, far = 1e9f;
        for (int s = 0; s < Game.SLOTS; s++) {
            Flight.Plane q = f.planes[s];
            if (q == null || !f.foes(s, slot) || q.base == 0) continue;
            float d = Math.abs(f.delta(p.x, q.home));
            if (d < far) {
                far = d;
                home = q;
            }
            float dx = f.delta(p.x, q.x), dy = q.y - p.y, e = (float) Math.hypot(dx, dy);
            if (q.flying() && q.safe == 0 && e < close) {
                close = e;
                prey = q;
            }
        }
        // Etwa ein Drittel der Zeit jagt er, sonst denkt er an die Bomben
        if (p.base == 0) return haunt(f, p, slot);
        boolean hunting = prey != null && p.base > 0 && !p.jam && close < 24 && (f.clock / 90 + slot * 2) % 3 == 0;
        if (p.type == Flight.ACE && p.bombs > 0 && home != null) { // Raketen: auf Flugzeuge vor der Nase, sonst im Sturzflug auf die Basis
            boolean plane = prey != null && close < 30;
            tx = f.delta(p.x, plane ? prey.x : home.home);
            ty = plane ? prey.y - p.y : Math.abs(tx) > 30 ? 12 - p.y : Flight.FLOOR - 2 - p.y;
            if (!plane && Math.abs(tx) < 9) tx = Math.cos(p.angle) >= 0 ? 10 : -10;
            double error = Flight.turn((float) Math.atan2(ty, tx) - p.angle);
            if (Math.abs(error) < 0.16 && Math.abs(tx) < 30 && random.nextInt(18) == 0) bits |= Flight.BOMB;
        } else if (p.bombs > 0 && home != null && !hunting) {
            Flight.Bomb b = Flight.release(p, slot);
            int fall = 0;
            while (!f.fall(b) && fall++ < 90) { }
            float dx = f.delta(p.x, home.home);
            if (Math.abs(f.delta(b.x, home.home)) < 9 && random.nextInt(10) == 0) bits |= Flight.BOMB;
            if (p.wait > 0 || Math.abs(dx) < 9 && dx * Math.cos(p.angle) < 0) tx = Math.cos(p.angle) >= 0 ? 10 : -10; // erst Abstand gewinnen
            else tx = dx;
            ty = (Flight.FLOOR - 12 - p.y) * Math.max(1, Math.abs(tx) / 12);
        } else if (hunting) {
            float ahead = close / 1.4f * 0.7f; // haelt nur ungefaehr vor
            tx = f.delta(p.x, prey.x) + (float) Math.cos(prey.angle) * prey.v * ahead;
            ty = prey.y - p.y + (float) Math.sin(prey.angle) * prey.v * ahead;
        } else {
            float best = 1e9f;
            for (int i = 0; i < f.empty.length; i++) {
                if (f.empty[i] > 0) continue;
                float dx = f.delta(p.x, f.cloudX(i)), dy = f.cloudY(i) - p.y;
                float cost = (float) Math.hypot(dx, dy) + (dx * Math.cos(p.angle) < 0 ? 10 : 0); // lieber nach vorn
                if (cost >= best) continue;
                best = cost;
                tx = dx;
                ty = dy;
            }
            for (Flight.Drop d : f.drops) { // was andere verloren haben, liegt oft naeher
                if (!f.wants(p, d.kind)) continue;
                float dx = f.delta(p.x, d.x), dy = d.y - p.y, cost = (float) Math.hypot(dx, dy) + (dx * Math.cos(p.angle) < 0 ? 10 : 0);
                if (cost >= best) continue;
                best = cost;
                tx = dx;
                ty = dy;
            }
        }
        double want = Math.atan2(ty, tx) + Math.sin(f.clock * 0.06 + slot * 2) * 0.16; // keine ruhige Hand
        if (p.y > Flight.FLOOR - 6 - (p.type == Flight.BOMBER_PLANE ? 2 : p.type == Flight.ACE ? 1.5 : 0) && Math.sin(want) > -0.2) want = Math.cos(p.angle) >= 0 ? -0.5 : -Math.PI + 0.5; // hochziehen
        if (p.v < Flight.slow(p) * 1.35f && Math.sin(want) < 0) want = Math.cos(p.angle) >= 0 ? 0.1 : Math.PI - 0.1; // erst wieder Fahrt holen
        if (prey != null && close < 26 && p.heat < 80) {
            double error = Flight.turn((float) Math.atan2(prey.y - p.y, f.delta(p.x, prey.x)) - p.angle);
            if (Math.abs(error) < 0.22 && (f.clock / 14 + slot) % 3 != 0) bits |= Flight.FIRE;
        }
        return bits | Flight.steer(want);
    }
}
