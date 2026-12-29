package de.wlanbomber;

import java.util.Random;

/** Computergegner auf See. Er weiss nur, was sein Team sehen kann, zielt ungenau und laesst sich Zeit. */
final class Captain {
    private Captain() {}

    /** Naechster sichtbarer Gegner; under: nur getauchte, sonst nur solche an der Oberflaeche. */
    private static int near(Sea w, int slot, boolean under, float most) {
        Sea.Ship p = w.ships[slot];
        int best = -1;
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship q = w.ships[s];
            if (q == null || q.side == p.side || !q.afloat() || q.y > 1.5f != under || !w.sees(p.side, s)) continue;
            float far = Math.abs(q.x - p.x);
            if (far >= most) continue;
            most = far;
            best = s;
        }
        return best;
    }

    static int think(Sea w, int slot, Random random) {
        Sea.Ship p = w.ships[slot];
        if (!p.afloat()) return 0;
        int bits = 0, foe = near(w, slot, false, 70), deep = near(w, slot, true, 40), aim = 0;
        float fort = Sea.home(1 - p.side), way = Sea.ahead(p.side), goal, dive = 0;
        float gap = Math.abs(fort - p.x);
        if (p.type == Sea.BATTLESHIP) goal = fort - way * 48;
        else if (p.type == Sea.DESTROYER) {
            goal = foe >= 0 && Math.abs(w.ships[foe].x - p.x) < 45 ? w.ships[foe].x - way * 22 : fort - way * 36;
            if (deep >= 0) goal = w.ships[deep].x + w.ships[deep].v * 40;
        } else goal = foe >= 0 ? w.ships[foe].x - way * 26 : fort - way * 40;
        if (foe < 0 && deep < 0) { // unterwegs Bohrinseln einnehmen; der Zerstoerer sucht sie, die anderen halten nur an
            float most = p.type == Sea.DESTROYER ? 1e9f : p.type == Sea.SUB ? 90 : 26;
            for (int i = 0; i < Sea.RIGS; i++) {
                float far = Math.abs(Sea.rig(i) - p.x) + (Math.abs(Sea.rig(i) - fort) < Sea.W * 0.4f ? 40 : 0);
                if (w.holder[i] == p.side || far >= most) continue;
                most = far;
                goal = Sea.rig(i);
            }
        }
        boolean weak = p.hp * 3 < Sea.HULL[p.type];
        if (weak && p.type != Sea.SUB) goal = Sea.home(p.side) + way * 22; // zurueck unter die eigenen Geschuetze
        // Eine Kiste in der Naehe nimmt er mit
        if (p.item == 0 && deep < 0) for (Sea.Crate c : w.crates) if (Math.abs(c.x - p.x) < 22 && (p.type != Sea.SUB || foe < 0 || p.air < Sea.AIR / 2)) goal = c.x;
        float thrust = Math.max(-1, Math.min(1, (goal - p.x) / 6));
        int mood = (w.clock / 45 + slot * 7) % 5; // keine ruhige Hand
        if (p.under() && (foe >= 0 || deep >= 0)) thrust *= 0.55f; // Schleichfahrt
        if (Math.abs(goal - p.x) < 6) thrust = mood < 2 ? 0.5f : mood < 4 ? -0.5f : 0;

        if (p.type != Sea.SUB) {
            int t = w.target(slot);
            if (t >= 0 && p.gun == 0 && random.nextInt(p.type == Sea.BATTLESHIP ? 25 : 14) == 0) {
                if (p.type == Sea.BATTLESHIP && gap < Sea.RANGE[0] && random.nextInt(3) > 0) t = Game.SLOTS; // zuerst die Basis
                float off = (float) random.nextGaussian() * (t >= Game.SLOTS ? 3 : 4.5f);
                aim = Math.round(((t >= Game.SLOTS ? fort : w.impact(slot, 0)) + off - p.x) * 127 / Sea.RANGE[p.type]);
                if (aim == 0) aim = 1;
                bits |= Sea.FIRE;
            }
        }
        if (p.type == Sea.DESTROYER) {
            if (deep >= 0 && p.rack == 0 && Math.abs(w.ships[deep].x - p.x) < 7) bits |= Sea.CHARGE;
            int prey = deep >= 0 ? deep : foe;
            if (prey >= 0 && p.tube == 0) {
                float d = w.ships[prey].x - p.x;
                if (d * p.dir < 0) thrust = Math.signum(d); // erst wenden
                else if (Math.abs(d) < 45 && random.nextInt(25) == 0) bits |= Sea.TORPEDO;
            }
        }
        if (p.type == Sea.SUB) {
            boolean hunter = false;
            for (int s = 0; s < Game.SLOTS; s++) {
                Sea.Ship q = w.ships[s];
                hunter |= q != null && q.side != p.side && q.afloat() && q.type == Sea.DESTROYER && Math.abs(q.x - p.x) < 24;
            }
            float want = foe < 0 && p.air > Sea.AIR / 3 ? 9 : 0;
            if (foe >= 0) want = p.tube < 25 && !hunter && Math.abs(w.ships[foe].x - p.x) < 52 ? 2.2f : hunter ? 11 : 4;
            if (deep >= 0 && Math.abs(w.ships[deep].x - p.x) < 40) want = Math.max(1, w.ships[deep].y);
            if (p.air < Sea.AIR / 6 || goal != fort - way * 40 && foe < 0 && Math.abs(goal - p.x) < Sea.DOCK) want = 0;
            dive = Math.max(-1, Math.min(1, (want - p.y) / 1.5f));
            if (Math.abs(want - p.y) < 0.3f) dive = 0;
            int prey = deep >= 0 && Math.abs(w.ships[deep].y - p.y) < 2 ? deep : p.y < 3 ? foe : -1;
            if (prey >= 0) {
                float d = w.ships[prey].x - p.x;
                if (d * p.dir < 0 && p.tube < 30) thrust = Math.signum(d);
                else if (p.tube == 0 && Math.abs(d) < 55 && random.nextInt(18) == 0) bits |= Sea.TORPEDO;
            } else if (gap < 50 && p.tube == 0 && p.dir == way && random.nextInt(30) == 0) bits |= Sea.TORPEDO;
        }
        if (p.usable() && random.nextInt(30) == 0) {
            boolean good;
            switch (p.item) {
                case Sea.REPAIR: good = p.hp * 2 < Sea.HULL[p.type] || p.type == Sea.SUB && p.air < Sea.AIR / 5; break;
                case Sea.SMOKE: good = foe >= 0 && p.y < 1 && p.hp * 3 < Sea.HULL[p.type] * 2; break;
                case Sea.ARMOR: good = foe >= 0; break;
                case Sea.MINES: case Sea.FAN: good = foe >= 0 && Math.abs(w.ships[foe].x - p.x) < 45; break;
                default: good = random.nextInt(4) == 0;
            }
            if (good) bits |= Sea.USE;
        }
        return bits | Sea.steer(thrust, dive, aim);
    }
}
