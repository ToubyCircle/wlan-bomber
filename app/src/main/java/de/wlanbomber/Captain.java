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
        if (p.item == 0 && w.shopping(p) && random.nextInt(40) == 0) {
            int kind = 1 + random.nextInt(Sea.ITEMS);
            if (p.coins >= Sea.PRICES[kind]) return Sea.deal(kind);
        }
        if (w.piloting(slot)) return fly(w, slot, random);
        if (!p.afloat()) return 0;
        if (p.type == Sea.CARRIER) return p.broken[Sea.FRONT] == 0 && random.nextInt(90) == 0 && w.flyers[slot] == null ? Sea.pick(Sea.PLANES + random.nextInt(Flyer.KINDS)) : steam(w, slot);
        if (p.sonar == 0 && w.clock > 20 * Game.RATE && random.nextInt(p.type == Sea.DESTROYER ? 200 : 900) == 0) return Sea.deal(Sea.PINGS);
        if (w.wide()) return roam(w, slot, random);
        int bits = 0, foe = near(w, slot, false, 105), deep = near(w, slot, true, 60), aim = 0;
        float fort = w.home(1 - p.side), way = Sea.ahead(p.side), goal, dive = 0;
        float gap = Math.abs(fort - p.x);
        if (p.type == Sea.BATTLESHIP) goal = fort - way * 78;
        else if (p.type == Sea.DESTROYER) {
            goal = foe >= 0 && Math.abs(w.ships[foe].x - p.x) < 68 ? w.ships[foe].x - way * 36 : fort - way * 54;
            if (deep >= 0) goal = w.ships[deep].x + w.ships[deep].v * 40;
        } else goal = foe >= 0 ? w.ships[foe].x - way * 42 : fort - way * 62;
        if (foe < 0 && deep < 0) { // unterwegs Bohrinseln einnehmen; der Zerstoerer sucht sie, die anderen halten nur an
            float most = p.type == Sea.DESTROYER ? 1e9f : p.type == Sea.SUB ? 150 : 45;
            for (int i = 0; i < Sea.RIGS; i++) {
                float far = Math.abs(w.rig(i) - p.x) + (Math.abs(w.rig(i) - fort) < w.width() * 0.4f ? 40 : 0);
                if (w.holder[i] == p.side || far >= most) continue;
                most = far;
                goal = w.rig(i);
            }
        }
        Sea.Echo heard = foe < 0 && deep < 0 ? echo(w, p) : null;
        if (heard != null && p.type != Sea.BATTLESHIP) goal = heard.x;
        Sea.Ship boss = order(w, p);
        if (boss != null && deep < 0 && (foe < 0 || Math.abs(boss.orderX - p.x) > 90) && (boss.order != Sea.ATTACK || Math.abs(boss.orderX - p.x) > 45)) goal = boss.orderX;
        boolean weak = p.hp * 3 < Sea.HULL[p.type];
        if (weak && p.type != Sea.SUB) goal = w.home(p.side) + way * 36; // zurueck unter die eigenen Geschuetze
        float thrust = Math.max(-1, Math.min(1, (goal - p.x) / 9));
        int mood = (w.clock / 45 + slot * 7) % 5; // keine ruhige Hand
        if (p.under() && (foe >= 0 || deep >= 0)) thrust *= 0.55f; // Schleichfahrt
        if (Math.abs(goal - p.x) < 6) thrust = mood < 2 ? 0.5f : mood < 4 ? -0.5f : 0;

        if (p.type != Sea.SUB) {
            int t = w.target(slot);
            if (t >= 0 && w.charge(p) == 0 && random.nextInt(p.type == Sea.BATTLESHIP ? 25 : 14) == 0) {
                if (p.type == Sea.BATTLESHIP && gap < w.range(0) && random.nextInt(3) > 0) t = Game.SLOTS; // zuerst die Basis
                float off = (float) random.nextGaussian() * (t >= Game.SLOTS ? 3 : 4.5f);
                aim = Math.round(((t >= Game.SLOTS ? fort : w.impact(slot, 0)) + off - p.x) * 127 / w.range(p.type));
                if (aim == 0) aim = 1;
                bits |= p.type == Sea.BATTLESHIP ? Sea.FIRE | Sea.ALL : Sea.FIRE;
            }
        }
        if (p.type == Sea.DESTROYER) {
            if (heard != null && heard.y > Sea.UNDER && p.rack == 0 && Math.abs(heard.x - p.x) < 6) bits |= Sea.CHARGE; // blind auf das Echo
            if (deep >= 0 && p.rack == 0 && Math.abs(w.ships[deep].x - p.x) < 9) bits |= Sea.CHARGE;
            int prey = deep >= 0 ? deep : foe;
            if (prey >= 0 && p.loaded() > 0) {
                float d = w.ships[prey].x - p.x;
                if (d * p.dir < 0) thrust = Math.signum(d); // erst wenden
                else if (Math.abs(d) < 75 && random.nextInt(25) == 0) bits |= Sea.TORPEDO;
            }
        }
        if (p.type == Sea.SUB) {
            boolean hunter = false;
            for (int s = 0; s < Game.SLOTS; s++) {
                Sea.Ship q = w.ships[s];
                hunter |= q != null && q.side != p.side && q.afloat() && q.type == Sea.DESTROYER && Math.abs(q.x - p.x) < 38;
            }
            float want = foe < 0 && p.air > Sea.AIR / 3 ? 9 : 0;
            if (foe >= 0) want = (p.loaded() > 0 || p.tube < Sea.RELOAD[1][2] + 25) && !hunter && Math.abs(w.ships[foe].x - p.x) < 85 ? 2.2f : hunter ? 11 : 4;
            if (deep >= 0 && Math.abs(w.ships[deep].x - p.x) < 60) want = Math.max(1, w.ships[deep].y);
            if (p.air < Sea.AIR / 6 || goal != fort - way * 62 && foe < 0 && Math.abs(goal - p.x) < Sea.DOCK) want = 0;
            dive = Math.max(-1, Math.min(1, (want - p.y) / 1.5f));
            if (Math.abs(want - p.y) < 0.3f) dive = 0;
            int prey = deep >= 0 && Math.abs(w.ships[deep].y - p.y) < 2 ? deep : p.y < 3 ? foe : -1;
            if (prey >= 0) {
                float d = w.ships[prey].x - p.x;
                if (d * p.dir < 0 && (p.loaded() > 0 || p.tube < Sea.RELOAD[1][2] + 30)) thrust = Math.signum(d);
                else if (p.loaded() > 0 && Math.abs(d) < 85 && random.nextInt(18) == 0) bits |= Sea.TORPEDO;
            } else if (gap < 80 && p.loaded() > 0 && p.dir == way && random.nextInt(30) == 0) bits |= Sea.TORPEDO;
        }
        if (wantsItem(w, p, foe, random)) bits |= Sea.USE;
        return bits | Sea.steer(thrust, dive, aim);
    }

    /** Der juengste Befehl eines Menschen im Team; Computer geben keine. */
    private static Sea.Ship order(Sea w, Sea.Ship p) {
        Sea.Ship best = null;
        for (Sea.Ship q : w.ships) if (q != null && !q.bot && !q.left && q.side == p.side && q.order > 0 && (best == null || q.orderLeft > best.orderLeft)) best = q;
        return best;
    }

    /** Das naechste frische Echo eines Gegners. */
    private static Sea.Echo echo(Sea w, Sea.Ship p) {
        Sea.Echo best = null;
        for (Sea.Echo e : w.echoes) if (e.team == p.side && e.kind < 4 && (best == null || p.far(e.x, e.z) < p.far(best.x, best.z))) best = e;
        return best;
    }

    private static boolean wantsItem(Sea w, Sea.Ship p, int foe, Random random) {
        if (!p.usable() || random.nextInt(30) != 0) return false;
        boolean good;
        switch (p.item) {
            case Sea.REPAIR: good = p.hp * 2 < Sea.HULL[p.type] || p.type == Sea.SUB && p.air < Sea.AIR / 5; break;
            case Sea.SMOKE: good = foe >= 0 && p.y < 1 && p.hp * 3 < Sea.HULL[p.type] * 2; break;
            case Sea.ARMOR: good = foe >= 0; break;
            case Sea.MINES: case Sea.FAN: good = foe >= 0 && p.far(w.ships[foe].x, w.ships[foe].z) < 70; break;
            default: good = random.nextInt(4) == 0;
        }
        return good;
    }

    /** Der Traeger faehrt seine Route ab; ohne eine bleibt er vor dem eigenen Hafen und weicht Schiffen aus. */
    static int steam(Sea w, int slot) {
        Sea.Ship p = w.ships[slot];
        float way = Sea.ahead(p.side), gx = w.home(p.side) + way * 62, gz = p.side == 0 ? 45 : -45, thrust = 0.6f;
        if (p.ways > 0) {
            gx = p.wayX[0];
            gz = p.wayZ[0];
            thrust = 1;
        } else {
            int foe = near(w, slot, false, 100);
            if (foe >= 0) { // zurueck unter die eigenen Geschuetze
                gx = w.home(p.side) + way * 40;
                gz = w.ships[foe].z > 0 ? -30 : 30;
                thrust = 1;
            }
            if (p.far(gx, gz) < 14) thrust = 0;
        }
        double error = Sea.turn(Math.atan2(gz - p.z, gx - p.x) - p.angle);
        if (Math.abs(error) > 0.9 && p.far(gx, gz) < 80) thrust = Math.min(thrust, 0.5f);
        return Sea.helm(thrust, (float) Math.max(-1, Math.min(1, error * 3)), 0, 0, 0);
    }

    /** Computer im Flugzeug: sucht sich ein Ziel fuer seine Waffe und landet zum Nachladen. */
    private static int fly(Sea w, int slot, Random random) {
        Flyer f = w.flyers[slot];
        Sea.Ship home = w.carrier(f.side);
        int team = f.side, bits = 0;
        float fort = w.home(1 - team), gx = fort, gz = 0;
        if (home != null && (f.hp * (f.kind == Flyer.FIGHTER ? 3 : 2) < Flyer.HULL[f.kind] || f.kind != Flyer.FIGHTER && f.load == 0 || f.kind == Flyer.SCOUT && chased(w, f))) { // leer, angeschlagen oder verfolgt
            if (w.approach(f)) return Sea.pick(Sea.LAND);
            return course(f, home.x, home.z, 1);
        }
        int leg = w.clock / (9 * Game.RATE) + slot * 5;
        float px = w.width() * (0.2f + 0.6f * (leg * 37 % 100) / 100f), pz = Sea.SPAN * 0.7f * ((leg * 61 + slot * 17) % 100 / 50f - 1); // Streife
        if (f.kind == Flyer.FIGHTER) {
            double most = 220;
            int best = -1;
            for (int s = 0; s < Game.SLOTS; s++) if (w.flyers[s] != null && w.flyers[s].side != team && w.sees(team, w.flyers[s]) && f.far(w.flyers[s].x, w.flyers[s].z) < most) {
                most = f.far(w.flyers[s].x, w.flyers[s].z);
                best = s;
            }
            if (best >= 0) {
                Flyer q = w.flyers[best];
                float lead = (float) Math.min(30, most * 0.5);
                gx = q.x + q.cos() * q.v * lead;
                gz = q.z + q.sin() * q.v * lead;
            } else {
                gx = px;
                gz = pz;
            }
            if (w.ahead(f) >= 0 && random.nextInt(3) > 0) bits = Sea.FIRE;
            return course(f, gx, gz, 1) | bits;
        }
        Sea.Ship prey = null;
        double most = 1e9;
        for (int s = 0; s < Game.SLOTS; s++) {
            Sea.Ship q = w.ships[s];
            if (q == null || q.side == team || !q.afloat() || !w.charted(team, s) || (f.kind == Flyer.SCOUT ? !q.under() : q.y > 1.5f)) continue;
            double far = f.far(q.x, q.z) - (f.kind == Flyer.TORPEDO && q.big() ? 150 : 0);
            if (far >= most) continue;
            most = far;
            prey = q;
        }
        if (f.kind == Flyer.SCOUT) {
            gx = prey == null ? px : prey.x + prey.v * prey.cos() * 60;
            gz = prey == null ? pz : prey.z + prey.v * prey.sin() * 60;
            if (prey != null && w.over(f, prey)) bits = Sea.FIRE;
        } else if (f.kind == Flyer.BOMBER) {
            float time = f.falling();
            if (prey != null) {
                gx = prey.x + prey.v * prey.cos() * time;
                gz = prey.z + prey.v * prey.sin() * time;
            }
            if (Math.hypot(f.x + f.cos() * f.v * time - gx, f.z + f.sin() * f.v * time - gz) < (prey == null ? 7 : 4) && random.nextInt(3) == 0) bits = Sea.FIRE;
        } else {
            if (prey != null) {
                double time = f.far(prey.x, prey.z) / w.pace();
                gx = prey.x + prey.v * prey.cos() * (float) time;
                gz = prey.z + prey.v * prey.sin() * (float) time;
            }
            double off = Math.abs(Sea.turn(Math.atan2(gz - f.z, gx - f.x) - f.angle)), far = f.far(gx, gz);
            if (off < 0.06 && far < 62 && far > 12 && random.nextInt(6) == 0) bits = Sea.FIRE;
        }
        // Zu nah, um noch hinzudrehen: erst geradeaus weg und dann neu anfliegen
        if (bits == 0 && f.far(gx, gz) < 45 && Math.abs(Sea.turn(Math.atan2(gz - f.z, gx - f.x) - f.angle)) > 0.9) return Sea.helm(1, 0, 0, 0, 0);
        return course(f, gx, gz, 1) | bits;
    }

    /** Kommt dem Aufklaerer ein Jaeger zu nah? Er selbst kann sich nicht wehren. */
    private static boolean chased(Sea w, Flyer f) {
        for (Flyer q : w.flyers) if (q != null && q.side != f.side && q.kind == Flyer.FIGHTER && q.far(f.x, f.z) < 70 && w.sees(f.side, q)) return true;
        return false;
    }

    private static int course(Flyer f, float gx, float gz, float thrust) {
        return Sea.helm(thrust, Math.max(-1, Math.min(1, Sea.turn(Math.atan2(gz - f.z, gx - f.x) - f.angle) * 3)), 0, 0, 0);
    }

    /** Dasselbe in 3D: Er steuert mit Ruder und Fahrt auf eine Stelle zu und dreht vor Torpedos ab, wenn er sie bemerkt. */
    private static int roam(Sea w, int slot, Random random) {
        Sea.Ship p = w.ships[slot];
        int bits = 0, foe = near(w, slot, false, 115), deep = near(w, slot, true, w.hunt() ? 80 : 65), bearing = 0, reach = 0;
        float fort = w.home(1 - p.side), way = Sea.ahead(p.side), dive = 0, thrust = 1, hold = 10;
        int swing = (w.clock / 200 + slot * 5) % 4 - 2; // nicht alle auf derselben Linie
        float gx = fort - way * (p.type == Sea.BATTLESHIP ? 0.72f * w.range(0) : 54), gz = swing * 18 + 9;
        if (w.hunt()) { // auf Streife, bei jedem anders; mit Geld und ohne Item zur naechsten Bohrinsel
            int leg = w.clock / (22 * Game.RATE) + slot * 5;
            gx = w.width() * (0.16f + 0.68f * (leg * 37 % 100) / 100f);
            gz = Sea.SPAN * 0.8f * ((leg * 61 + slot * 17) % 100 / 50f - 1);
            hold = 0;
            if (p.item == 0 && p.coins > 1 || p.hp * 2 < Sea.HULL[Sea.SUB]) {
                double most = 1e9;
                for (int i = 0; i < Sea.RIGS; i++) if (p.far(w.rig(i), w.rigZ(i)) < most) {
                    most = p.far(w.rig(i), w.rigZ(i));
                    gx = w.rig(i);
                    gz = w.rigZ(i);
                }
                hold = 14;
            }
        }
        Sea.Ship f = foe < 0 ? null : w.ships[foe], d = deep < 0 ? null : w.ships[deep];
        if (f != null && p.type != Sea.BATTLESHIP) { // umkreisen, beim Laden der Rohre auf ihn zu
            double at = Math.atan2(p.z - f.z, p.x - f.x) + 0.5;
            boolean ready = p.type == Sea.SUB && Math.min(p.tube, p.tube2) < w.reload(Sea.SUB) + 40;
            gx = f.x + (ready ? f.v * f.cos() * 60 : (float) Math.cos(at) * 52);
            gz = f.z + (ready ? f.v * f.sin() * 60 : (float) Math.sin(at) * 52);
        }
        if (d != null && p.type == Sea.DESTROYER) {
            gx = d.x + d.v * d.cos() * 25;
            gz = d.z + d.v * d.sin() * 25;
            hold = 0;
        } else if (d != null && p.type == Sea.SUB) {
            gx = d.x;
            gz = d.z;
        }
        if (f == null && d == null && !w.hunt()) {
            double most = p.type == Sea.DESTROYER ? 1e9 : p.type == Sea.SUB ? 190 : 90;
            for (int i = 0; i < Sea.RIGS; i++) {
                double far = p.far(w.rig(i), w.rigZ(i)) + (Math.abs(w.rig(i) - fort) < w.width() * 0.4f ? 40 : 0);
                if (w.holder[i] == p.side || far >= most) continue;
                most = far;
                gx = w.rig(i);
                gz = w.rigZ(i);
                hold = 12;
            }
        }
        Sea.Echo heard = f == null && d == null ? echo(w, p) : null;
        if (p.type == Sea.SUB && d == null && (f == null || f.type != Sea.BATTLESHIP)) for (int s = 0; s < Game.SLOTS; s++) { // ein Schlachtschiff vor dem eigenen Hafen geht vor
            Sea.Ship q = w.ships[s];
            if (q == null || q.side == p.side || !q.afloat() || q.type != Sea.BATTLESHIP || !w.charted(p.side, s) || q.far(w.home(p.side), 0) > 140) continue;
            gx = q.x;
            gz = q.z;
            hold = 0;
        }
        if (heard != null && p.type != Sea.BATTLESHIP) {
            gx = heard.x;
            gz = heard.z;
            hold = 0;
        }
        Sea.Ship boss = order(w, p);
        if (boss != null && d == null && (f == null || p.far(boss.orderX, boss.orderZ) > 90) && (boss.order != Sea.ATTACK || p.far(boss.orderX, boss.orderZ) > 45)) {
            gx = boss.orderX;
            gz = boss.orderZ;
            hold = 18;
        }
        if (p.hp * 3 < Sea.HULL[p.type] && p.type != Sea.SUB) {
            gx = w.home(p.side) + way * 40;
            gz = 0;
        }
        double far = p.far(gx, gz), want = Math.atan2(gz - p.z, gx - p.x);
        if (far < hold) thrust = 0;
        else if (hold > 0) thrust = Math.max(0.3f, Math.min(1, (float) (far - hold) / 18));
        if (p.type == Sea.BATTLESHIP && f != null && thrust == 0) thrust = 0.3f; // in Bewegung bleiben
        for (Sea.Torpedo t : w.torpedoes) { // nur jeden dritten Torpedo bemerkt er
            if (t.side == p.side || (t.owner * 7 + slot + t.life / 95 + w.round) % 3 > 0 || p.far(t.x, t.z) > 40) continue;
            double cos = Math.cos(t.angle), sin = Math.sin(t.angle), front = (p.x - t.x) * cos + (p.z - t.z) * sin, side = (p.z - t.z) * cos - (p.x - t.x) * sin;
            if (front < 0 || Math.abs(side) > p.half() + 1) continue;
            want = Math.abs(Sea.turn(t.angle - p.angle)) < Math.PI / 2 ? t.angle : t.angle + Math.PI; // laengs zum Torpedo ist der Rumpf schmal
            thrust = 1;
        }
        boolean dodging = want != Math.atan2(gz - p.z, gx - p.x);
        if (!dodging && p.type != Sea.SUB) { // Breitseite zeigen, wenn etwas in Reichweite ist
            double tx = f != null ? f.x : fort, tz = f != null ? f.z : 0, away = p.far((float) tx, (float) tz);
            if (away < (p.type == Sea.BATTLESHIP ? 0.8f * w.range(0) : 48) && d == null && p.hp * 3 >= Sea.HULL[p.type] && (f != null || p.type == Sea.BATTLESHIP)) {
                double to = Math.atan2(tz - p.z, tx - p.x), side = Sea.turn(to - p.angle) > 0 ? -1.35 : 1.35;
                want = to + side;
                thrust = p.type == Sea.BATTLESHIP ? 0.45f : 0.8f;
            }
        }
        double error = Sea.turn(want - p.angle);
        if (Math.abs(error) > 1.8 && thrust > 0.6f) thrust = 0.7f;
        if (Math.abs(p.z) > Sea.SPAN - 12 && p.sin() * p.z > 0) error = p.cos() > 0 == p.z > 0 ? -1 : 1;

        if (p.type != Sea.SUB) {
            int t = w.target(slot);
            if (t >= 0) { // die Tuerme folgen dem Ziel dauernd, er zielt dabei nie ganz genau
                if (p.type == Sea.BATTLESHIP && p.far(fort, 0) < w.range(0) && (w.clock / 300 + slot) % 3 > 0) t = Game.SLOTS + 1 - p.side;
                float[] at = w.spot(slot, t + 1 << 5);
                double shake = w.clock / 41.0 + slot * 2;
                int aim = w.aimAt(p, at[0] + (float) Math.sin(shake) * 2.6f, at[1] + (float) Math.sin(shake * 1.7) * 2.6f);
                reach = aim & 31;
                bearing = aim >> 5;
                float view = w.bearing(slot, aim & 0x3FFF);
                boolean fore = p.guns[0] == 0 && Sea.aimed(p, false, view), rear = p.type == Sea.BATTLESHIP && p.guns[Sea.STERN] == 0 && Sea.aimed(p, true, view);
                if ((fore || rear) && random.nextInt(p.type == Sea.BATTLESHIP ? 25 : 14) == 0) bits |= p.type == Sea.BATTLESHIP ? Sea.FIRE | Sea.ALL : Sea.FIRE;
            }
            if (p.type == Sea.DESTROYER && heard != null && heard.y > Sea.UNDER && p.rack == 0 && p.far(heard.x, heard.z) < 7) bits |= Sea.CHARGE;
            if (p.type == Sea.DESTROYER && d != null && p.rack == 0 && p.far(d.x, d.z) < 8) bits |= Sea.CHARGE;
        } else {
            boolean hunter = false;
            for (int s = 0; s < Game.SLOTS; s++) {
                Sea.Ship q = w.ships[s];
                hunter |= q != null && q.side != p.side && q.afloat() && q.type == Sea.DESTROYER && p.far(q.x, q.z) < 40;
            }
            float level = f == null ? p.air > Sea.AIR / 3 ? 9 : 0 : Math.min(p.tube, p.tube2) < w.reload(Sea.SUB) + 25 && !hunter ? 2.2f : hunter ? 11 : 4;
            if (d != null) level = Math.max(1, d.y);
            if (p.air < Sea.AIR / 6 || f == null && far < 24 && (!w.hunt() || d == null && hold > 0)) level = 0;
            dive = Math.abs(level - p.y) < 0.3f ? 0 : Math.max(-1, Math.min(1, (level - p.y) / 1.5f));
            if (p.under() && (f != null || d != null)) thrust = Math.min(thrust, 0.57f); // Schleichfahrt
            if (f != null && Sea.ready(p) && p.far(f.x, f.z) < w.range(Sea.SUB)) { // aufgetaucht mit dem Deckgeschuetz
                bearing = foe + 1;
                if (p.guns[0] == 0 && random.nextInt(20) == 0) bits |= Sea.FIRE;
            }
        }
        // Torpedo, wenn der Bug auf den Vorhaltepunkt zeigt
        Sea.Ship prey = p.type == Sea.SUB ? d != null && Math.abs(d.y - p.y) < 2 ? d : f != null && (p.y < 3 || w.rises(p.y, f) && p.far(f.x, f.z) > (p.y - 1) / Sea.CLIMB * w.pace()) ? f : null : d != null ? d : f;
        if (p.type != Sea.BATTLESHIP) {
            double tx = fort, tz = 0;
            if (prey != null) {
                double time = p.far(prey.x, prey.z) / w.pace();
                tx = prey.x + prey.v * prey.cos() * time;
                tz = prey.z + prey.v * prey.sin() * time;
            }
            float view = (float) Math.atan2(tz - p.z, tx - p.x), off = Math.abs(Sea.turn(Sea.muzzle(p, view) - view));
            boolean ready = w.primed(p, Sea.second(p, view)) > 0;
            if (ready && (prey != null || p.type == Sea.SUB && !w.hunt()) && p.far((float) tx, (float) tz) < 95 && off < 0.08 && random.nextInt(8) == 0) {
                bits = bits & ~Sea.FIRE | Sea.TORPEDO;
                reach = p.type == Sea.DESTROYER && prey != null && (p.far(prey.x, prey.z) < 38 || prey.type == Sea.BATTLESHIP && p.far(prey.x, prey.z) < 60) ? 31 : Sea.CARPET;
                bearing = (int) Math.round(view * 256 / Math.PI);
            } else if (ready && prey != null && p.type == Sea.SUB) error = Sea.turn((Sea.second(p, view) ? view + Math.PI : view) - p.angle);
        }
        if (wantsItem(w, p, foe, random)) bits |= Sea.USE;
        return bits | Sea.helm(thrust, (float) Math.max(-1, Math.min(1, error * 2.5)), dive, reach, bearing);
    }
}
