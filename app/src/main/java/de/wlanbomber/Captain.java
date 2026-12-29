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
            float far = (float) p.far(q.x, q.z);
            if (far >= most) continue;
            most = far;
            best = s;
        }
        return best;
    }

    static int think(Sea w, int slot, Random random) {
        Sea.Ship p = w.ships[slot];
        if (!p.afloat()) return 0;
        if (w.wide()) return roam(w, slot, random);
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
            if (prey >= 0 && p.loaded() > 0) {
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
            if (foe >= 0) want = (p.loaded() > 0 || p.tube < Sea.RELOAD[1][2] + 25) && !hunter && Math.abs(w.ships[foe].x - p.x) < 52 ? 2.2f : hunter ? 11 : 4;
            if (deep >= 0 && Math.abs(w.ships[deep].x - p.x) < 40) want = Math.max(1, w.ships[deep].y);
            if (p.air < Sea.AIR / 6 || goal != fort - way * 40 && foe < 0 && Math.abs(goal - p.x) < Sea.DOCK) want = 0;
            dive = Math.max(-1, Math.min(1, (want - p.y) / 1.5f));
            if (Math.abs(want - p.y) < 0.3f) dive = 0;
            int prey = deep >= 0 && Math.abs(w.ships[deep].y - p.y) < 2 ? deep : p.y < 3 ? foe : -1;
            if (prey >= 0) {
                float d = w.ships[prey].x - p.x;
                if (d * p.dir < 0 && (p.loaded() > 0 || p.tube < Sea.RELOAD[1][2] + 30)) thrust = Math.signum(d);
                else if (p.loaded() > 0 && Math.abs(d) < 55 && random.nextInt(18) == 0) bits |= Sea.TORPEDO;
            } else if (gap < 50 && p.loaded() > 0 && p.dir == way && random.nextInt(30) == 0) bits |= Sea.TORPEDO;
        }
        if (wantsItem(w, p, foe, random)) bits |= Sea.USE;
        return bits | Sea.steer(thrust, dive, aim);
    }

    private static boolean wantsItem(Sea w, Sea.Ship p, int foe, Random random) {
        if (!p.usable() || random.nextInt(30) != 0) return false;
        boolean good;
        switch (p.item) {
            case Sea.REPAIR: good = p.hp * 2 < Sea.HULL[p.type] || p.type == Sea.SUB && p.air < Sea.AIR / 5; break;
            case Sea.SMOKE: good = foe >= 0 && p.y < 1 && p.hp * 3 < Sea.HULL[p.type] * 2; break;
            case Sea.ARMOR: good = foe >= 0; break;
            case Sea.MINES: case Sea.FAN: good = foe >= 0 && p.far(w.ships[foe].x, w.ships[foe].z) < 45; break;
            default: good = random.nextInt(4) == 0;
        }
        return good;
    }

    /** Dasselbe in 3D: Er steuert mit Ruder und Fahrt auf eine Stelle zu und dreht vor Torpedos ab, wenn er sie bemerkt. */
    private static int roam(Sea w, int slot, Random random) {
        Sea.Ship p = w.ships[slot];
        int bits = 0, foe = near(w, slot, false, 75), deep = near(w, slot, true, 45), bearing = 0, reach = 0;
        float fort = Sea.home(1 - p.side), way = Sea.ahead(p.side), dive = 0, thrust = 1, hold = 10;
        int swing = (w.clock / 200 + slot * 5) % 4 - 2; // nicht alle auf derselben Linie
        float gx = fort - way * (p.type == Sea.BATTLESHIP ? 48 : 36), gz = swing * 12 + 6;
        Sea.Ship f = foe < 0 ? null : w.ships[foe], d = deep < 0 ? null : w.ships[deep];
        if (f != null && p.type != Sea.BATTLESHIP) { // umkreisen, beim Laden der Rohre auf ihn zu
            double at = Math.atan2(p.z - f.z, p.x - f.x) + 0.5;
            boolean ready = (p.loaded() > 0 || p.tube < 40);
            gx = f.x + (ready ? f.v * f.cos() * 60 : (float) Math.cos(at) * 34);
            gz = f.z + (ready ? f.v * f.sin() * 60 : (float) Math.sin(at) * 34);
        }
        if (d != null && p.type == Sea.DESTROYER) {
            gx = d.x + d.v * d.cos() * 25;
            gz = d.z + d.v * d.sin() * 25;
            hold = 0;
        } else if (d != null && p.type == Sea.SUB) {
            gx = d.x;
            gz = d.z;
        }
        if (f == null && d == null) {
            double most = p.type == Sea.DESTROYER ? 1e9 : p.type == Sea.SUB ? 95 : 50;
            for (int i = 0; i < Sea.RIGS; i++) {
                double far = p.far(Sea.rig(i), w.rigZ(i)) + (Math.abs(Sea.rig(i) - fort) < Sea.W * 0.4f ? 40 : 0);
                if (w.holder[i] == p.side || far >= most) continue;
                most = far;
                gx = Sea.rig(i);
                gz = w.rigZ(i);
                hold = 7;
            }
        }
        if (p.hp * 3 < Sea.HULL[p.type] && p.type != Sea.SUB) {
            gx = Sea.home(p.side) + way * 24;
            gz = 0;
        }
        if (p.item == 0 && d == null) for (Sea.Crate c : w.crates) if (p.far(c.x, c.z) < 30 && (p.type != Sea.SUB || foe < 0)) {
            gx = c.x;
            gz = c.z;
            hold = 0;
        }
        double far = p.far(gx, gz), want = Math.atan2(gz - p.z, gx - p.x);
        if (far < hold) thrust = 0;
        else if (hold > 0) thrust = Math.max(0.3f, Math.min(1, (float) (far - hold) / 12));
        if (p.type == Sea.BATTLESHIP && f != null && thrust == 0) thrust = 0.3f; // in Bewegung bleiben
        for (Sea.Torpedo t : w.torpedoes) { // nur jeden dritten Torpedo bemerkt er
            if (t.side == p.side || (t.owner * 7 + slot + t.life / 95 + w.round) % 3 > 0 || p.far(t.x, t.z) > 26) continue;
            double cos = Math.cos(t.angle), sin = Math.sin(t.angle), front = (p.x - t.x) * cos + (p.z - t.z) * sin, side = (p.z - t.z) * cos - (p.x - t.x) * sin;
            if (front < 0 || Math.abs(side) > p.half() + 1) continue;
            want = Math.abs(Sea.turn(t.angle - p.angle)) < Math.PI / 2 ? t.angle : t.angle + Math.PI; // laengs zum Torpedo ist der Rumpf schmal
            thrust = 1;
        }
        double error = Sea.turn(want - p.angle);
        if (Math.abs(error) > 1.8 && thrust > 0.6f) thrust = 0.7f;
        if (Math.abs(p.z) > Sea.SPAN - 6 && p.sin() * p.z > 0) error = p.cos() > 0 == p.z > 0 ? -1 : 1;

        if (p.type != Sea.SUB) {
            int t = w.target(slot);
            if (t >= 0 && p.gun == 0 && random.nextInt(p.type == Sea.BATTLESHIP ? 25 : 14) == 0) {
                if (p.type == Sea.BATTLESHIP && p.far(fort, 0) < Sea.RANGE[0] && random.nextInt(3) > 0) t = Game.SLOTS + 1 - p.side;
                float[] at = w.spot(slot, t + 1 << 5);
                float off = t >= Game.SLOTS ? 2.5f : 2;
                int aim = Sea.aimAt(p, at[0] + (float) random.nextGaussian() * off, at[1] + (float) random.nextGaussian() * off);
                reach = aim & 31;
                bearing = aim >> 5;
                bits |= Sea.FIRE;
            }
            if (p.type == Sea.DESTROYER && d != null && p.rack == 0 && p.far(d.x, d.z) < 6) bits |= Sea.CHARGE;
        } else {
            boolean hunter = false;
            for (int s = 0; s < Game.SLOTS; s++) {
                Sea.Ship q = w.ships[s];
                hunter |= q != null && q.side != p.side && q.afloat() && q.type == Sea.DESTROYER && p.far(q.x, q.z) < 26;
            }
            float level = f == null ? p.air > Sea.AIR / 3 ? 9 : 0 : (p.loaded() > 0 || p.tube < Sea.RELOAD[1][2] + 25) && !hunter ? 2.2f : hunter ? 11 : 4;
            if (d != null) level = Math.max(1, d.y);
            if (p.air < Sea.AIR / 6 || f == null && far < 14) level = 0;
            dive = Math.abs(level - p.y) < 0.3f ? 0 : Math.max(-1, Math.min(1, (level - p.y) / 1.5f));
            if (p.under() && (f != null || d != null)) thrust = Math.min(thrust, 0.57f); // Schleichfahrt
        }
        // Torpedo, wenn der Bug auf den Vorhaltepunkt zeigt
        Sea.Ship prey = p.type == Sea.SUB ? d != null && Math.abs(d.y - p.y) < 2 ? d : p.y < 3 ? f : null : d != null ? d : f;
        if (p.type != Sea.BATTLESHIP && p.loaded() > 0) {
            if (prey != null) {
                double time = p.far(prey.x, prey.z) / w.pace(), tx = prey.x + prey.v * prey.cos() * time, tz = prey.z + prey.v * prey.sin() * time;
                error = Sea.turn(Math.atan2(tz - p.z, tx - p.x) - p.angle);
                if (p.far((float) tx, (float) tz) < 60 && Math.abs(error) < 0.09 && random.nextInt(6) == 0) bits |= Sea.TORPEDO;
            } else if (p.type == Sea.SUB && p.far(fort, 0) < 60 && Math.abs(Sea.turn(Math.atan2(-p.z, fort - p.x) - p.angle)) < 0.08) bits |= Sea.TORPEDO;
        }
        if (wantsItem(w, p, foe, random)) bits |= Sea.USE;
        return bits | Sea.helm(thrust, (float) Math.max(-1, Math.min(1, error * 2.5)), dive, reach, bearing);
    }
}
