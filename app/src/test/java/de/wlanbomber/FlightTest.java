package de.wlanbomber;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class FlightTest {
    private final Random random = new Random(5);

    private Flight flight(int players) {
        Flight f = new Flight();
        for (int s = 0; s < players; s++) f.join(s).id = s + 1;
        f.newRound(random);
        while (f.phase == Game.COUNTDOWN) f.advance(random);
        for (Flight.Plane p : f.planes) if (p != null) p.safe = p.bombs = 0;
        java.util.Arrays.fill(f.empty, (short) 3000); // keine Funde, ausser der Test will es
        return f;
    }

    private void step(Flight f, int... inputs) {
        for (int s = 0; s < inputs.length; s++) f.apply(s, inputs[s]);
        f.advance(random);
    }

    private static int to(double degrees) { return Flight.steer(Math.toRadians(degrees)); }

    @Test public void fliesWhereYouPoint() {
        Flight f = flight(2);
        Flight.Plane p = f.planes[0];
        for (int degrees = 0; degrees < 360; degrees += 45) {
            p.y = 15;
            p.v = 0.42f;
            for (int i = 0; i < 20; i++) step(f, to(degrees));
            p.y = 15;
            float x = p.x;
            for (int i = 0; i < 20; i++) step(f, to(degrees));
            double got = Math.toDegrees(Math.atan2(p.y - 15, f.delta(x, p.x)));
            assertEquals(degrees + " Grad", 0, Math.abs(((got - degrees) % 360 + 540) % 360 - 180), 2);
        }
        float angle = p.angle;
        p.y = 15;
        step(f, 0);
        assertEquals("ohne Zeigen geradeaus", angle, p.angle, 0);
    }

    @Test public void groundBouncesOrCrashes() {
        Flight f = flight(2);
        Flight.Plane p = f.planes[0];
        p.y = 28;
        p.angle = 0;
        for (int i = 0; i < 60; i++) step(f, to(12));
        assertTrue("flach aufgesetzt ist nichts passiert", p.flying() && p.hp == Flight.HEALTH);
        p.y = 20;
        for (int i = 0; i < 60 && p.flying(); i++) step(f, to(90));
        assertFalse(p.flying());
        assertEquals(Flight.BASE, p.base);
        for (int i = 0; i < Flight.PAUSE + 5; i++) step(f, 0);
        assertTrue("startet neu", p.flying() && p.hp == Flight.HEALTH);
        p.y = 3;
        for (int i = 0; i < 60; i++) step(f, to(-90));
        assertTrue(p.y >= 1.8f);
    }

    @Test public void gunOverheatsAndCoolsDown() {
        Flight f = flight(2);
        Flight.Plane p = f.planes[0];
        int shots = 0, ticks = 0;
        while (!p.jam) {
            p.y = 10;
            int had = f.bullets.size();
            f.apply(0, to(0) | Flight.FIRE);
            shots += f.bullets.size() - had;
            f.advance(random);
            assertTrue(++ticks < 200);
        }
        assertTrue("Schuesse " + shots, shots >= 20 && shots <= 28);
        for (ticks = 0; p.jam; ticks++) {
            p.y = 10;
            f.apply(0, to(0) | Flight.FIRE);
            f.advance(random);
            assertTrue(ticks < 100);
        }
        assertTrue("Abkuehlen " + ticks, ticks > 40);
    }

    @Test public void gunHitsPlanesButNeverBases() {
        Flight f = flight(2);
        Flight.Plane a = f.planes[0], b = f.planes[1];
        a.bombs = 0;
        b.bombs = 2;
        a.base = 3;
        for (int i = 0; i < 200 && b.flying(); i++) {
            a.x = 20;
            b.x = 30;
            a.y = b.y = 10;
            a.heat = 0;
            step(f, to(0) | Flight.FIRE, to(0));
        }
        assertFalse(b.flying());
        assertEquals("zwei Bomben und ein Item", 3, f.drops.size());
        f.drops.clear();
        assertEquals(1, a.downs);
        assertEquals("flickt die eigene Basis", 4, a.base);
        a.base = Flight.BASE;
        while (!b.flying() || b.safe > 0) f.advance(random);
        for (int i = 0; i < 200 && b.flying(); i++) {
            a.x = 20;
            b.x = 30;
            a.y = b.y = 10;
            a.heat = 0;
            step(f, to(0) | Flight.FIRE, to(0));
        }
        assertEquals("2 6", a.downs + " " + a.base);
        f.drops.clear();
        a.bombs = 0;
        int sparks = 0;
        for (int i = 0; i < 400; i++) {
            a.x = f.wrap(b.home - 10);
            a.y = Flight.FLOOR - 1.5f;
            a.angle = 0;
            a.heat = 0;
            b.y = 3;
            step(f, to(0) | Flight.FIRE, to(0));
            for (Flight.Blast p : f.blasts) if (p.kind == Flight.Blast.SPARK) sparks++;
        }
        assertTrue(sparks > 100);
        assertEquals("das MG kann der Basis nichts anhaben", Flight.BASE, b.base);
    }

    /** Fliegt waagrecht ueber die Basis und laesst im richtigen Moment los. */
    private boolean bomb(Flight f, int by, int at) {
        Flight.Plane a = f.planes[by], b = f.planes[at];
        a.bombs = 1;
        a.x = f.wrap(b.home - 25);
        a.angle = 0;
        a.wait = 0;
        for (int i = 0; i < 100; i++) {
            a.y = 18;
            Flight.Bomb m = Flight.release(a, by);
            while (!f.fall(m)) { }
            boolean now = Math.abs(f.delta(m.x, b.home)) < 1;
            f.apply(by, to(0) | (now ? Flight.BOMB : 0));
            f.advance(random);
            if (a.bombs > 0) continue;
            int had = b.base;
            for (int n = 0; n < 90; n++) f.advance(random);
            return b.base == had - 1;
        }
        return false;
    }

    @Test public void bombsDestroyTheBaseAndDecideTheRound() {
        Flight f = flight(3);
        for (int i = 0; i < Flight.BASE; i++) assertTrue("Treffer " + i, bomb(f, 0, 1));
        assertTrue(f.planes[1].spirit());
        assertEquals(Game.PLAY, f.phase);
        f = (Flight) Game.decode(f.encode());
        assertNotNull(f);
        for (int i = 0; i < 40; i++) {
            f.planes[1].y = 15;
            step(f, 0, to(0) | Flight.FIRE);
        }
        assertTrue("Geister schiessen nicht", f.bullets.isEmpty());
        assertFalse("und werfen keine Bomben", bomb(f, 1, 2));
        f.lights.clear();
        for (int i = 0; i < Flight.BASE; i++) assertTrue(bomb(f, 0, 2));
        for (int i = 0; i < 60; i++) f.advance(random);
        assertEquals(Game.END, f.phase);
        assertEquals(0, f.winner);
        assertEquals(1, f.planes[0].wins);
        assertEquals("eigene Basis bleibt heil", Flight.BASE, f.planes[0].base);
    }

    @Test public void ownBombsSpareTheOwnBase() {
        Flight f = flight(2);
        Flight.Plane p = f.planes[0];
        p.type = Flight.BOMBER_PLANE;
        p.bombs = 3;
        for (int i = 0; i < 120; i++) {
            p.x = p.home;
            p.y = 12;
            step(f, to(0) | Flight.BOMB);
        }
        assertEquals("0 6", p.bombs + " " + p.base);
    }

    @Test public void cloudsHoldBombs() {
        Flight f = flight(2);
        Flight.Plane p = f.planes[0];
        int searched = 0, found = 0, row = 0;
        for (int n = 0; n < 300; n++) {
            p.bombs = 0;
            int i = n % f.empty.length;
            f.empty[i] = 0;
            p.x = f.cloudX(i);
            p.y = f.cloudY(i);
            f.clock = 100;
            f.advance(random);
            assertTrue("danach leer", f.empty[i] > 300);
            searched++;
            found += p.bombs;
            row = p.bombs > 0 ? 0 : row + 1;
            assertTrue("nie mehr als zweimal nacheinander nichts", row < 3);
        }
        assertTrue(found + " von " + searched, found > 120 && found < 190);
        assertTrue(p.bombs <= p.room());
    }

    @Test public void startItemsWork() {
        Flight f = flight(2);
        f.planes[0].gift = Flight.LOADED;
        f.planes[0].gift2 = Flight.ARMOR;
        f.planes[1].gift = Flight.TWIN;
        f.planes[1].gift2 = Flight.ENGINE;
        f.newRound(random);
        while (f.phase == Game.COUNTDOWN) f.advance(random);
        assertEquals("2 12", f.planes[0].bombs + " " + f.planes[0].hp);
        f.apply(1, Flight.FIRE);
        assertEquals(2, f.bullets.size());
        f.planes[1].angle = f.planes[0].angle = 0;
        assertTrue(Flight.top(f.planes[1]) > Flight.top(f.planes[0]) * 1.1f);
    }

    @Test public void packetsStaySmallAndSurviveTheTrip() {
        Flight f = flight(6);
        int most = 0;
        for (int i = 0; i < 900 && f.phase == Game.PLAY; i++) {
            for (Flight.Plane p : f.planes) {
                p.gift = Flight.TWIN;
                p.heat = 0;
                p.hp = 8;
                p.type = Flight.BOMBER_PLANE;
                p.bombs = 4;
            }
            int[] in = new int[6];
            for (int s = 0; s < 6; s++) in[s] = Pilot.think(f, s, random) | Flight.FIRE;
            step(f, in);
            byte[] data = f.encode();
            most = Math.max(most, data.length);
            Flight g = (Flight) Game.decode(data);
            assertNotNull("Schritt " + i, g);
            assertEquals(f.bullets.size(), g.bullets.size());
            assertEquals(f.planes[3].x, g.planes[3].x, 0);
        }
        assertTrue("groesstes Paket " + most, most > 500 && most < 1300);
    }

    @Test public void computersPlayWellEnoughAndRoundsEnd() {
        int longest = 0, total = 0, decided = 0, beat = 0, crashes = 0;
        for (int n = 0; n < 80; n++) {
            Flight f = new Flight();
            f.join(0).id = 1;
            f.newRound(random);
            assertTrue(f.planes[1].bot && f.planes[2].bot && f.planes[3] == null);
            f.planes[0].losses = n % 8 == 1 ? 3 : 0;
            f.apply(0, choose(n % 8 == 1 ? Flight.ACE : n / 2 % 3));
            int ticks = 0, down = 0;
            while (f.phase != Game.END) {
                f.apply(0, n % 2 == 0 ? to(Math.sin(ticks / 30.0) * 40) : Pilot.think(f, 0, random)); // einer fliegt nur herum, einer spielt mit
                f.advance(random);
                for (Flight.Blast b : f.blasts) if (b.kind == Flight.Blast.PLANE && b.age == 1) down++;
                assertTrue(++ticks < 9000);
            }
            longest = Math.max(longest, ticks);
            total += ticks;
            crashes += down;
            if (f.winner >= 0) decided++;
            if (f.winner == 0 && n % 2 == 1) beat++;
        }
        System.out.println("Luftkampf: Runde im Schnitt " + total / 80 / 30 + " s, laengste " + longest / 30 + " s, entschieden " + decided + "/80, Mitspieler auf Computerniveau gewinnt " + beat + "/40, Abschuesse je Runde " + crashes / 80);
        assertTrue(decided > 60);
    }

    @Test public void rocketChasesOnlyPlanesAndReloads() {
        int hits = 0, circles = 0;
        for (int n = 0; n < 40; n++) {
            Flight f = flight(3);
            Flight.Plane a = f.planes[0], b = f.planes[1];
            f.planes[2].safe = 100;
            step(f, to(0) | Flight.ROCKET);
            assertTrue("nur mit dieser Faehigkeit", f.rockets.isEmpty());
            a.talent = World.SEEKER;
            a.rocket = 0;
            a.x = 10;
            b.x = 28 + n % 10;
            a.y = 12;
            b.y = 8 + n % 9;
            step(f, to(0) | Flight.ROCKET);
            assertEquals(1, f.rockets.size());
            assertEquals(1, f.rockets.get(0).target);
            f = (Flight) Game.decode(f.encode());
            b = f.planes[1];
            for (int i = 0; i < 160 && !f.rockets.isEmpty(); i++) step(f, to(-10) | Flight.ROCKET, n % 2 == 0 ? to(0) : Flight.steer(i * 0.16));
            assertTrue(f.rockets.isEmpty());
            assertTrue("laedt nach", f.planes[0].rocket > 200);
            assertEquals("Basen bleiben heil", 3 * Flight.BASE, f.planes[0].base + b.base + f.planes[2].base);
            if (!b.flying() || b.safe > 0) {
                if (n % 2 == 0) hits++;
                else circles++;
            }
        }
        System.out.println("Lenkrakete trifft geradeaus " + hits + "/20, enge Kurven " + circles + "/20");
        assertTrue(hits >= 16);
    }

    @Test public void wrecksLeaveItems() {
        java.util.Set<Integer> kinds = new java.util.HashSet<>();
        for (int n = 0; n < 60; n++) {
            Flight f = flight(3);
            for (int i = 0; i < n; i++) f.advance(random);
            Flight.Plane a = f.planes[0], b = f.planes[1];
            f.planes[2].x = f.wrap(b.home + 44);
            b.bombs = 2;
            b.x = f.wrap(b.home + 15);
            b.y = 27;
            b.angle = 1.5f;
            for (int i = 0; i < 30 && b.flying(); i++) step(f, to(-20), to(90), to(-20));
            assertFalse(b.flying());
            assertEquals(3, f.drops.size());
            f = (Flight) Game.decode(f.encode());
            assertEquals(3, f.drops.size());
            a = f.planes[0];
            Flight.Drop bonus = f.drops.get(2);
            kinds.add(bonus.kind);
            a.type = Flight.BOMBER_PLANE;
            a.bombs = 0;
            a.hp = 3;
            for (int i = 0; i < 6; i++) { // der Reihe nach einsammeln
                if (f.drops.isEmpty()) break;
                a.x = f.drops.get(0).x;
                a.y = f.drops.get(0).y;
                f.advance(random);
            }
            assertTrue(f.drops.isEmpty());
            assertEquals(bonus.kind == Flight.LOADED ? 3 : 2, a.bombs);
            if (bonus.kind == Flight.TOOL) assertEquals(Flight.HEALTH, a.hp);
            if (bonus.kind == Flight.ARMOR) assertEquals(12, a.hp);
            if (bonus.kind == Flight.LOADED || bonus.kind == Flight.TOOL) continue;
            assertTrue(a.has(bonus.kind));
            for (int i = 0; i < Flight.LASTS; i++) f.advance(random);
            assertFalse("wirkt nur eine Weile", a.has(bonus.kind));
            assertTrue(a.hp <= Flight.HEALTH);
        }
        assertEquals("" + kinds, 6, kinds.size());
    }

    @Test public void itemsVanishWhenNobodyComes() {
        Flight f = flight(2);
        Flight.Plane b = f.planes[1];
        b.x = f.wrap(b.home + 20);
        b.y = 27;
        b.angle = 1.5f;
        for (int i = 0; i < 30 && b.flying(); i++) step(f, 0, to(90));
        assertEquals(1, f.drops.size());
        for (int i = 0; i < Flight.LIES + 5; i++) {
            f.planes[0].y = f.planes[1].y = 3;
            f.advance(random);
        }
        assertTrue(f.drops.isEmpty());
    }

    @Test public void threeLightsBringASpiritBack() {
        Flight f = flight(3);
        f.planes[1].bombs = 2;
        f.planes[1].base = 1;
        assertTrue(bomb(f, 0, 1));
        Flight.Plane p = f.planes[1];
        assertTrue(p.spirit() && p.bombs == 0);
        java.util.Arrays.fill(f.empty, (short) 0);
        for (int n = 0; n < 3; n++) {
            assertTrue(p.spirit());
            f.lights.clear();
            f.lights.add(new float[] {60, 10});
            p.x = f.cloudX(0);
            p.y = f.cloudY(0);
            f.planes[0].y = f.planes[2].y = 30;
            f.advance(random);
            assertEquals("Geister finden nichts in Wolken", 0, p.bombs + f.empty[0]);
            f = (Flight) Game.decode(f.encode());
            p = f.planes[1];
            assertEquals(n, p.lights);
            p.x = 60;
            p.y = 10;
            f.advance(random);
        }
        assertEquals("2 0", p.base + " " + p.lights);
        assertTrue("darf ein Flugzeug aussuchen", !p.flying());
        for (int i = 0; i < Flight.PAUSE; i++) f.advance(random);
        assertTrue(p.flying() && p.safe > 0 && Math.abs(f.delta(p.x, p.home)) < 1);
        // Lebende loeschen Lichter
        f.planes[2].base = 0;
        f.lights.clear();
        f.lights.add(new float[] {90, 10});
        f.planes[0].x = 90;
        f.planes[0].y = 10;
        f.advance(random);
        assertEquals("6 0", f.planes[0].base + " " + f.planes[2].lights);
        for (float[] l : f.lights) assertTrue(Math.abs(l[0] - 90) > 0.01f);
        // Es erscheinen von selbst welche, gegen Ende nicht mehr
        int seen = 0;
        for (int i = 0; i < 700 && f.phase == Game.PLAY; i++) {
            for (Flight.Plane q : f.planes) if (q != null) {
                q.x = 0;
                q.y = 30;
            }
            f.advance(random);
            seen = Math.max(seen, f.lights.size());
        }
        assertTrue("Lichter " + seen, seen >= 3);
        f.lights.clear();
        f.clock = Flight.LATE;
        for (int i = 0; i < 400; i++) f.advance(random);
        assertTrue(f.lights.isEmpty());
    }

    private static int choose(int type) { return type + 1 << Flight.CHOOSE; }

    @Test public void everyoneChoosesAPlane() {
        Flight f = new Flight();
        for (int s = 0; s < 4; s++) f.join(s).id = s + 1;
        f.planes[2].losses = 3;
        f.planes[3].talent = World.TINKERER;
        f.newRound(random);
        assertEquals(Flight.MIXED, f.planes[0].type);
        f.apply(0, choose(Flight.BOMBER_PLANE));
        f.apply(1, choose(Flight.ACE)); // darf er nicht
        f.apply(2, choose(Flight.ACE));
        f.apply(3, choose(Flight.ACE));
        f.advance(random);
        assertTrue("einer fehlt noch", f.timer > 3 * Game.RATE);
        f = (Flight) Game.decode(f.encode());
        assertEquals("1 2 3 3", f.planes[0].type + " " + f.planes[1].type + " " + f.planes[2].type + " " + f.planes[3].type);
        f.apply(1, choose(Flight.FIGHTER));
        f.advance(random);
        assertTrue("alle fertig", f.timer <= 3 * Game.RATE);
        while (f.phase == Game.COUNTDOWN) f.advance(random);
        assertEquals("2 0 3 3", f.planes[0].bombs + " " + f.planes[1].bombs + " " + f.planes[2].bombs + " " + f.planes[3].bombs);
        assertEquals("4 1 6", f.planes[0].room() + " " + f.planes[1].room() + " " + f.planes[2].room());
        // In der Luft geht es nicht, nach dem Abschuss schon
        f.apply(0, choose(Flight.FIGHTER));
        assertEquals(Flight.BOMBER_PLANE, f.planes[0].type);
        for (Flight.Plane p : f.planes) if (p != null) p.angle = 0;
        assertTrue(Flight.top(f.planes[3]) > Flight.top(f.planes[1]) * 1.3f && Flight.top(f.planes[1]) > Flight.top(f.planes[0]));
        Flight.Plane p = f.planes[0];
        p.safe = 0;
        p.angle = 1.5f;
        while (p.flying()) step(f, to(90));
        f.apply(0, choose(Flight.FIGHTER));
        for (int i = 0; i < Flight.PAUSE; i++) f.advance(random);
        assertEquals("0 0", p.type + " " + p.bombs);
        int[] turned = new int[2];
        for (int i = 0; i < 2; i++) {
            p.type = i == 0 ? Flight.FIGHTER : Flight.BOMBER_PLANE;
            p.angle = 0;
            for (p.y = 15; Math.abs(p.angle) < 3; turned[i]++) step(f, to(180));
        }
        assertTrue(turned[0] + " " + turned[1], turned[0] * 1.8 < turned[1]);
    }

    @Test public void aceRocketsKillPlanesAndHalfHurtBases() {
        Flight f = flight(2);
        Flight.Plane a = f.planes[0], b = f.planes[1];
        a.type = Flight.ACE;
        a.bombs = 6;
        a.x = 20;
        b.x = 40;
        a.y = b.y = 10;
        a.angle = b.angle = 0;
        b.gift = Flight.ARMOR;
        b.hp = 12;
        step(f, to(0) | Flight.BOMB);
        assertEquals("5 1", a.bombs + " " + f.rockets.size());
        f = (Flight) Game.decode(f.encode());
        for (int i = 0; i < 60 && f.planes[1].flying(); i++) f.advance(random);
        assertFalse("ein Treffer genuegt", f.planes[1].flying());
        assertEquals(Flight.BASE, f.planes[1].base);
        a = f.planes[0];
        b = f.planes[1];
        a.base = 5;
        for (int n = 1; n <= 4; n++) {
            f.drops.clear();
            a.x = f.wrap(b.home - 20);
            a.y = Flight.FLOOR - 2;
            a.angle = 0;
            a.wait = 0;
            b.down = 200;
            f.apply(0, to(0) | Flight.BOMB);
            for (int i = 0; i < 40; i++) f.advance(random);
            assertEquals("Treffer " + n, Flight.BASE - n / 2 + " " + (n % 2 == 1), b.base + " " + b.chip);
        }
        assertEquals("0 5", f.rockets.size() + " " + a.base);
    }

    /** Schritte bis zum Stroemungsabriss bei dieser Richtung und diesem Schub, hoechstens 150. */
    private int untilStall(int type, double degrees, int gas) {
        Flight f = flight(2);
        Flight.Plane p = f.planes[0];
        p.type = type;
        p.angle = 0;
        p.v = Flight.top(p);
        for (int i = 0; i < 150; i++) {
            p.y = 15;
            step(f, Flight.steer(Math.toRadians(degrees), gas));
            if (p.stall) return i;
        }
        return 150;
    }

    @Test public void tooSteepOrTooSlowStalls() {
        StringBuilder all = new StringBuilder();
        for (int type = 0; type < Flight.TYPES; type++) {
            int up = untilStall(type, -90, Flight.FULL), slope = untilStall(type, -30, Flight.FULL), crawl = untilStall(type, 0, 0), slow = untilStall(type, 0, 7);
            all.append(type).append(": steil ").append(up).append(", 30 Grad ").append(slope).append(", kein Schub ").append(crawl).append(", halber ").append(slow).append("  ");
            assertEquals("flach steigen geht: " + all, 150, slope);
            assertEquals("langsam geht: " + all, 150, slow);
            assertTrue("zu langsam: " + all, crawl > 15 && crawl < 90);
            assertTrue("steil: " + all, type == Flight.ACE ? up == 150 : up > 20 && up < 130);
        }
        System.out.println("Stroemungsabriss nach Schritten: " + all);
        // Langsam ist wirklich langsamer, und nach dem Abkippen faengt sich das Flugzeug von selbst
        Flight f = flight(2);
        Flight.Plane p = f.planes[0];
        p.angle = 0;
        for (int i = 0; i < 100; i++) step(f, Flight.steer(0, 7));
        assertTrue("" + p.v, p.v < Flight.top(p) * 0.72f && !p.stall);
        p.y = 8;
        p.angle = -1.5f;
        p.v = Flight.slow(p);
        step(f, to(-90));
        assertTrue(p.stall);
        f = (Flight) Game.decode(f.encode());
        p = f.planes[0];
        float from = p.y;
        int ticks = 0;
        while (p.stall) {
            step(f, to(-90));
            assertTrue("faengt sich", ++ticks < 90);
        }
        System.out.println("Gefangen nach " + ticks + " Schritten und " + (p.y - from) + " Einheiten");
        assertTrue(p.flying() && p.angle > 0.5f && p.y - from < 16);
        for (int i = 0; i < 100; i++) step(f, 0);
        assertFalse("losgelassen kippt es nicht ab", p.stall && p.flying());
    }

    @Test public void aceFindsTwoAndFiresFast() {
        Flight f = flight(3);
        Flight.Plane a = f.planes[0];
        a.type = Flight.ACE;
        a.bombs = 1;
        a.dry = 2;
        f.empty[0] = 0;
        a.x = f.cloudX(0);
        a.y = f.cloudY(0);
        f.advance(random);
        assertEquals("zwei je Wolke", 3, a.bombs);
        a.bombs = 6;
        a.wait = 0;
        a.x = 20;
        f.planes[1].x = 45;
        f.planes[2].x = 50;
        for (Flight.Plane p : f.planes) if (p != null) {
            p.y = 12;
            p.angle = 0;
        }
        java.util.Set<Integer> targets = new java.util.HashSet<>();
        for (int i = 0; i < 24; i++) {
            step(f, to(0) | Flight.BOMB, to(0), to(0));
            for (Flight.Rocket r : f.rockets) targets.add(r.target);
        }
        assertTrue("alle sechs in einer Sekunde: " + a.bombs, a.bombs == 0);
        assertTrue("verteilt sich " + targets, targets.contains(1) && targets.contains(2));
        for (int i = 0; i < 60; i++) f.advance(random);
        assertTrue(!f.planes[1].flying() && !f.planes[2].flying());
    }

    private Flight team(int humans, int size) {
        Flight f = new Flight();
        f.count(Game.sized(Game.FLIGHT, size) | Game.TEAMS);
        for (int s = 0; s < humans; s++) f.join(s).id = s + 1;
        f.newRound(random);
        return f;
    }

    private static int[] sides(Flight f) {
        int[] n = new int[4]; // Mitglieder je Team, dann Mitspieler je Team
        for (Flight.Plane p : f.planes) {
            if (p == null) continue;
            n[p.side]++;
            if (!p.bot) n[2 + p.side]++;
        }
        return n;
    }

    @Test public void teamsAreEvenAndShareABase() {
        for (int humans = 1; humans <= 6; humans++)
            for (int size = 2; size <= 6; size++) {
                Flight f = team(humans, size);
                int[] n = sides(f);
                assertEquals(n[0], n[1]);
                assertEquals((Math.max(humans, size) + 1) / 2, n[0]);
                assertEquals(2, f.standing());
                for (int a = 0; a < Game.SLOTS; a++)
                    for (int b = 0; b < Game.SLOTS; b++)
                        if (f.mates(a, b)) assertEquals(f.planes[a].home, f.planes[b].home, 0);
                Flight g = (Flight) Game.decode(f.encode());
                assertNotNull(g);
                assertTrue(java.util.Arrays.equals(f.encode(), g.encode()));
                assertTrue(g.teams() && g.full == f.full);
            }
    }

    private static int[] pair(Flight f) { // zwei aus einem Team, einer aus dem anderen
        for (int a = 0; a < Game.SLOTS; a++) for (int b = 0; b < Game.SLOTS; b++) for (int c = 0; c < Game.SLOTS; c++)
            if (f.mates(a, b) && f.planes[c] != null && f.foes(a, c)) return new int[] {a, b, c};
        throw new AssertionError();
    }

    private void drop(Flight f, int owner, float at) {
        Flight.Bomb b = new Flight.Bomb();
        b.owner = owner;
        b.x = at;
        b.y = Flight.FLOOR - 6;
        f.bombs.add(b);
        for (int i = 0; i < 40; i++) f.advance(random);
    }

    @Test public void teamBaseIsHitOnceAndNeverByMates() {
        Flight f = team(4, 4);
        while (f.phase == Game.COUNTDOWN) f.advance(random);
        java.util.Arrays.fill(f.empty, (short) 3000);
        int[] who = pair(f);
        Flight.Plane a = f.planes[who[0]], b = f.planes[who[1]], c = f.planes[who[2]];
        for (Flight.Plane p : f.planes) if (p != null) p.y = 5;
        assertEquals(9, a.base);
        drop(f, who[1], a.home);
        assertEquals("eigenes Team", 9, a.base);
        drop(f, who[2], a.home);
        assertEquals(8, a.base);
        assertEquals("eine Bombe, ein Treffer, bei beiden", 8, b.base);
        // Kugeln gehen durch Freunde hindurch
        a.safe = b.safe = c.safe = 0;
        b.x = f.wrap(a.x + 6);
        b.y = a.y;
        a.angle = 0;
        for (int i = 0; i < 30; i++) step(f, who[0] == 0 ? Flight.FIRE : 0, who[0] == 1 ? Flight.FIRE : 0, who[0] == 2 ? Flight.FIRE : 0);
        assertEquals(b.health(), b.hp);
        assertTrue(f.prey(who[0]) != who[1]);
        // Geht einer, verteidigt der andere weiter; danach faellt die Basis und alle Gegner siegen
        f.drop(who[0]);
        a.left = true;
        for (int i = 0; i < 40; i++) f.advance(random);
        assertEquals(Game.PLAY, f.phase);
        assertEquals(2, f.standing());
        while (f.phase == Game.PLAY && b.base > 0) drop(f, who[2], b.home);
        for (int i = 0; i < 40; i++) f.advance(random);
        assertEquals(Game.END, f.phase);
        assertEquals(2, Integer.bitCount(f.winners()));
        for (int s = 0; s < 4; s++) {
            boolean won = f.planes[s].side == c.side;
            assertEquals(won ? 1 : 0, f.planes[s].wins);
            assertEquals(won ? 0 : 1, f.planes[s].losses);
            assertEquals(won ? 1 : 0, f.picks(s));
        }
        f.vacate(who[0]);
        f.newRound(random);
        for (int s = 0; s < 4; s++) if (!f.planes[s].bot) {
            assertEquals("alle Sieger mit Krone", f.planes[s].wins == 1, f.planes[s].crown);
        }
        assertEquals(sides(f)[0], sides(f)[1]);
    }

    @Test public void teamsAreShuffledEveryRound() {
        Flight f = team(3, 6);
        int together = 0, blue = 0, all = 0, changed = 0;
        for (int n = 0; n < 1000; n++) {
            boolean before = f.mates(0, 1);
            int crew = (f.mates(0, 1) ? 1 : 0) | (f.mates(0, 2) ? 2 : 0) | (f.mates(1, 2) ? 4 : 0);
            f.newRound(random);
            assertTrue(crew != ((f.mates(0, 1) ? 1 : 0) | (f.mates(0, 2) ? 2 : 0) | (f.mates(1, 2) ? 4 : 0)));
            assertEquals(3, sides(f)[0]);
            assertEquals(3, sides(f)[1]);
            if (f.mates(0, 1)) together++;
            if (f.mates(0, 1) && f.mates(1, 2)) all++;
            if (f.planes[0].side == 0) blue++;
            if (f.mates(0, 1) != before) changed++;
        }
        assertEquals("zwei von sechs: 2/5", 400, together, 70);
        assertEquals("alle drei: 1/10", 100, all, 45);
        assertEquals(500, blue, 70);
        assertTrue("nie zweimal dieselbe Aufteilung, also wechseln zwei bestimmte oefter: " + changed, changed > 560 && changed < 800);
    }

    @Test public void teamRoundsEndAndAreFair() {
        for (int each = 1; each <= 3; each++) {
            int total = 0, longest = 0, decided = 0, first = 0, late = 0;
            for (int n = 0; n < 60; n++) {
                Flight f = team(1, 2 * each);
                int ticks = 0;
                while (f.phase != Game.END) {
                    f.apply(0, f.phase == Game.COUNTDOWN ? choose(n % 3) : Pilot.think(f, 0, random));
                    f.advance(random);
                    assertTrue(++ticks < 9000);
                    if (ticks % 50 == 0) assertNotNull(Game.decode(f.encode()));
                    assertTrue(f.encode().length < 1300);
                }
                total += f.clock;
                longest = Math.max(longest, f.clock);
                if (f.clock >= Flight.LIMIT) late++;
                if (f.winner < 0) continue;
                decided++;
                if (f.planes[f.winner].side == 0) first++;
            }
            System.out.println("Teams " + each + " gegen " + each + ": im Schnitt " + total / 60 / 30 + " s, laengste " + longest / 30 + " s, durch Zeitablauf " + late + "/60, entschieden " + decided + "/60, davon links " + first);
            assertTrue(decided > 45 && first > 12 && first < decided - 12);
        }
    }

    @Test public void leavingEndsTheRound() {
        Flight f = flight(2);
        f.drop(1);
        f.planes[1].left = true;
        for (int i = 0; i < 40; i++) step(f, to(-20));
        assertEquals(Game.END, f.phase);
        assertEquals(0, f.winner);
    }
}
