package de.wlanbomber;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

/** Regeln des Kanonen-Spiels. */
public class CannonTest {
    private final Random random = new Random(11);

    private Cannon running(int humans, int size) {
        Cannon c = new Cannon();
        c.size = size;
        for (int s = 0; s < humans; s++) c.join(s).id = s + 1;
        c.newRound(random);
        while (c.phase == Game.COUNTDOWN) c.advance(random);
        c.clouds.clear();
        c.wind = 0;
        return c;
    }

    private static int aim(int angle, int power, int kind) { return Cannon.AIMED | angle | power << Cannon.POWER | kind << Cannon.WEAPON; }

    /** Wer gerade dran ist. */
    private static int on(Cannon c) {
        for (int s = 0; s < Game.SLOTS; s++) if (c.turn(s)) return s;
        return -1;
    }

    /** Kraft, mit der ein einfaches Geschoss beim Ziel landet. */
    private static int power(Cannon c, Cannon.Gun g, int angle, float x) {
        int best = 0;
        float miss = 1e9f;
        for (int p = 30; p <= 255; p++) {
            float d = Math.abs(Gunner.lands(c, g, angle, p) - x);
            if (d < miss) {
                miss = d;
                best = p;
            }
        }
        return best;
    }

    private void settle(Cannon c) { for (int i = 0; i < 900 && !(c.shells.isEmpty() && c.rest > 0); i++) c.advance(random); }

    @Test public void teamsAreEqualAndStandOnTheirSides() {
        for (int humans = 1; humans <= 6; humans++) for (int size = 2; size <= 6; size++) for (int n = 0; n < 20; n++) {
            Cannon c = running(humans, size);
            int[] team = new int[2];
            for (Cannon.Gun g : c.guns) {
                if (g == null) continue;
                team[g.side]++;
                assertTrue(g.side == 0 ? g.x < 42 : g.x > 78);
                assertEquals(c.height(g.x), g.y, 0.01);
            }
            assertEquals(team[0], team[1]);
            assertTrue(team[0] + team[1] >= Math.max(humans, size));
            float top = 0;
            for (int x = 45; x < 75; x++) top = Math.max(top, c.height(x));
            assertTrue("Huegel " + top, top > 21 && top < 32);
        }
    }

    @Test public void hitHurtsAndBlowsTheGroundAway() {
        Cannon c = running(2, 2);
        int me = on(c), foe = 1 - me;
        Cannon.Gun g = c.guns[me], f = c.guns[foe];
        int angle = g.side == 0 ? 330 : 1024 - 330, p = power(c, g, angle, f.x);
        float before = c.height(f.x);
        c.apply(me, aim(angle, p, 0) | Cannon.FIRE);
        assertEquals(1, c.shells.size());
        c.apply(me, aim(angle, p, 0) | Cannon.FIRE);
        assertEquals("nur ein Schuss", 1, c.shells.size());
        c.apply(foe, aim(angle, p, 0) | Cannon.FIRE);
        assertEquals("der andere ist nicht dran", 1, c.shells.size());
        settle(c);
        assertTrue("Schaden " + f.hp, f.hp < 80 && f.hp > 30);
        assertTrue(c.height(f.x) < before - 1);
        assertEquals("rutscht mit", c.height(f.x), f.y, 0.01);
        while (on(c) < 0) c.advance(random);
        assertEquals("jetzt der andere", foe, on(c));
    }

    @Test public void theHillCanBeShotAway() {
        Cannon c = running(2, 2);
        int me = on(c);
        Cannon.Gun g = c.guns[me];
        short[] before = c.ground.clone();
        c.apply(me, aim(g.side == 0 ? 60 : 1024 - 60, 255, Cannon.BIG) | Cannon.FIRE);
        assertEquals(0, g.stock[Cannon.BIG] - (c.shells.get(0).kind == Cannon.BIG ? g.stock[Cannon.BIG] : -1));
        settle(c);
        int gone = 0;
        for (int i = 0; i < before.length; i++) {
            assertTrue(c.ground[i] <= before[i]);
            assertTrue(c.ground[i] >= Cannon.FLOOR * 4);
            gone += before[i] - c.ground[i];
        }
        assertTrue("" + gone, gone > 300);
    }

    @Test public void cloudsGiveSpecialShells() {
        Cannon c = running(2, 2);
        int me = on(c);
        Cannon.Gun g = c.guns[me];
        int had = g.stock[Cannon.SEEK];
        c.clouds.add(new float[] {g.x, 36, 0, Cannon.SEEK});
        c.apply(me, aim(512, 200, 0) | Cannon.FIRE);
        for (int i = 0; i < 60; i++) c.advance(random);
        assertEquals(had + 1, g.stock[Cannon.SEEK]);
        assertEquals(0, c.clouds.get(0)[3], 0);
    }

    @Test public void specialShellsAreLimitedAndAllDoSomething() {
        for (int kind = 1; kind < Cannon.STRIKE; kind++) {
            int hits = 0;
            for (int n = 0; n < 12; n++) {
                Cannon c = running(2, 2);
                int me = on(c);
                Cannon.Gun g = c.guns[me], f = c.guns[1 - me];
                java.util.Arrays.fill(g.stock, 0);
                g.stock[kind] = 1;
                int angle = g.side == 0 ? 340 : 1024 - 340;
                c.apply(me, aim(angle, power(c, g, angle, f.x), kind) | Cannon.FIRE);
                assertEquals(kind, c.shells.get(0).kind);
                assertEquals(0, g.stock[kind]);
                assertEquals("danach wieder die normale", 0, g.weapon);
                short[] before = c.ground.clone();
                settle(c);
                assertTrue("Geschoss " + kind + " verschwindet", c.shells.isEmpty());
                if (f.hp < 100) hits++;
                boolean changed = false;
                for (int i = 0; i < before.length; i++) changed |= before[i] != c.ground[i];
                assertTrue("Geschoss " + kind, changed || f.hp < 100);
            }
            System.out.println("Geschoss " + kind + ": Treffer " + hits + "/12");
            assertTrue("Geschoss " + kind, hits >= (kind == Cannon.CLUSTER || kind == Cannon.BOUNCE ? 4 : 8));
        }
    }

    private Cannon special(int talent) {
        Cannon c = running(2, 2);
        c.guns[on(c)].talent = talent;
        return c;
    }

    @Test public void oneFigureNeverRunsOutOfSeekers() {
        Cannon c = special(World.SEEKER);
        int me = on(c);
        c.guns[me].stock[Cannon.SEEK] = 0;
        for (int n = 0; n < 4; n++) {
            while (on(c) != me) c.advance(random);
            c.guns[1 - me].hp = c.guns[me].hp = 100;
            c.apply(me, aim(512, 120, Cannon.SEEK) | Cannon.FIRE);
            assertEquals(Cannon.SEEK, c.shells.get(0).kind);
            settle(c);
        }
        assertEquals(0, c.guns[me].stock[Cannon.SEEK]);
    }

    @Test public void oneFigureFliesOverTheHillAndLandsSoftly() {
        for (int n = 0; n < 30; n++) {
            Cannon c = special(World.PHASER);
            int me = on(c);
            Cannon.Gun g = c.guns[me];
            g.x = g.side == 0 ? 40 : 80; // vor dem Huegel
            g.y = c.height(g.x);
            for (int i = 0; i < 200; i++) {
                c.apply(me, aim(512, 100, 0) | (g.side == 0 ? Cannon.RIGHT : Cannon.LEFT));
                c.advance(random);
                assertTrue(g.y >= c.height(g.x) - 0.01f);
            }
            assertTrue("drueben " + g.x, g.side == 0 ? g.x > 75 : g.x < 45);
            assertTrue("schwebt", g.y > c.height(g.x) + 4);
            c.apply(me, aim(512, 255, 0) | Cannon.FIRE);
            c.shells.clear();
            for (int i = 0; i < 300 && c.rest == 0; i++) c.advance(random);
            assertEquals("gelandet", c.height(g.x), g.y, 0.05);
            assertEquals(100, g.hp);
            assertTrue(Math.abs(g.x - c.guns[1 - me].x) > 3);
        }
    }

    @Test public void theBatFindsAnEnemyBitesAndRests() {
        for (int n = 0; n < 40; n++) {
            Cannon c = special(World.TINKERER);
            int me = on(c);
            Cannon.Gun g = c.guns[me], f = c.guns[1 - me];
            f.hp = n % 4 == 3 ? 15 : 100;
            c.apply(me, aim(n * 25, 120, 0) | Cannon.WILD | Cannon.FIRE);
            assertEquals(Cannon.BAT, c.shells.get(0).kind);
            for (int i = 0; i < 900 && !c.shells.isEmpty(); i++) {
                c.advance(random);
                byte[] data = c.encode();
                assertArrayEquals(data, Game.decode(data).encode());
            }
            assertTrue("fliegt wieder weg", c.shells.isEmpty());
            assertEquals(n % 4 == 3 ? 0 : 73, f.hp);
            if (n % 4 == 3) continue;
            while (on(c) != me) c.advance(random);
            assertTrue("ruht noch", !g.can(Cannon.BAT));
            c.apply(me, aim(512, 255, 0) | Cannon.WILD);
            assertEquals(0, g.weapon);
            while (on(c) == me) c.advance(random);
            while (on(c) != me) c.advance(random);
            assertTrue("wieder wach", g.can(Cannon.BAT));
        }
        Cannon c = running(2, 2);
        c.apply(on(c), aim(512, 200, 0) | Cannon.WILD | Cannon.FIRE);
        assertEquals("alle anderen haben keins", 0, c.shells.get(0).kind);
    }

    @Test public void aGhostFliesAndBlowsShellsAway() {
        for (int n = 0; n < 20; n++) {
            Cannon c = running(4, 4);
            int me = on(c), ghost = -1;
            for (int s = 0; s < 4; s++) if (c.guns[s].side != c.guns[me].side) ghost = s;
            Cannon.Gun g = c.guns[ghost];
            g.hp = 0;
            g.gx = g.x;
            g.gy = g.y + 6;
            int up = Cannon.SPIRIT | 256 | 255 << Cannon.POWER, left = Cannon.SPIRIT | 512 | 255 << Cannon.POWER;
            float y = g.gy, x = g.gx;
            for (int i = 0; i < 20; i++) c.apply(ghost, up);
            assertEquals(y + 11, g.gy, 0.1);
            for (int i = 0; i < 20; i++) c.apply(ghost, left);
            assertEquals(Math.max(2, x - 11), g.gx, 0.1);
            for (int i = 0; i < 400; i++) c.apply(ghost, up - 256 + 768);
            assertTrue("nicht in die Erde", g.gy >= c.height(g.gx));
            Cannon.Shell m = new Cannon.Shell();
            m.owner = me;
            m.age = 20;
            m.x = 60;
            m.y = 45;
            m.vx = 0.8f;
            c.shells.add(m);
            g.gx = 66;
            g.gy = 45;
            c.apply(ghost, Cannon.SPIRIT | Cannon.FIRE);
            assertTrue(g.blows());
            c.apply(ghost, Cannon.SPIRIT | Cannon.FIRE);
            assertEquals("Atem holen", Cannon.CALM, g.gust);
            for (int i = 0; i < 10; i++) {
                c.advance(random);
                byte[] data = c.encode();
                assertArrayEquals(data, Game.decode(data).encode());
            }
            assertTrue("abgelenkt " + m.vx, m.vx < 0.4f);
            for (int i = 0; i < 90; i++) c.advance(random);
            assertEquals(0, g.gust);
            assertEquals(0, g.hp);
        }
    }

    @Test public void gunsDrownInTheGroundWater() {
        for (int n = 0; n < 40; n++) {
            Cannon c = running(2, 2);
            for (int i = 0; i < Cannon.COLS; i++) assertTrue("am Anfang trocken", c.ground[i] / 4f > Cannon.WATER + 3);
            Cannon.Gun g = c.guns[n % 2];
            int hits = 0;
            while (g.hp > 0) { // immer genau darauf, aber vor jedem Schuss wieder heil
                g.hp = 100;
                Cannon.Shell m = new Cannon.Shell();
                m.owner = 1 - n % 2;
                m.x = g.x;
                m.y = g.y + 8;
                m.vy = -0.5f;
                m.kind = n % 4 < 2 ? Cannon.SHELL : Cannon.BIG;
                c.shells.add(m);
                for (int i = 0; i < 60; i++) c.advance(random);
                hits++;
            }
            assertTrue("nach " + hits, hits >= 2 && hits <= 6);
            assertTrue(g.y < Cannon.DEEP);
        }
    }

    @Test public void groundWaterCanBeSwitchedOff() {
        for (int dry = 0; dry < 2; dry++) {
            Cannon c = running(2, 2);
            c.count(0x222222 | dry * Game.DRY);
            assertEquals(2, c.size);
            Cannon.Gun g = c.guns[0];
            java.util.Arrays.fill(c.ground, (short) (Cannon.FLOOR * 4));
            for (int i = 0; i < 60; i++) c.advance(random);
            assertEquals(Cannon.FLOOR, g.y, 0.1);
            assertEquals(dry == 1, g.alive());
            assertEquals(dry == 1, Game.decode(c.encode()).sizes >> 23 == 1);
        }
    }

    @Test public void theTeleporterMovesTheGun() {
        int moved = 0;
        for (int n = 0; n < 40; n++) {
            Cannon c = running(4, 4);
            int me = on(c);
            Cannon.Gun g = c.guns[me];
            float x = g.x;
            int all = c.strength(0) + c.strength(1);
            c.apply(me, aim(g.side == 0 ? 330 : 694, 100 + n * 3, 1) | Cannon.WILD | Cannon.FIRE);
            assertEquals(Cannon.PORT, c.shells.get(0).kind);
            assertEquals("danach wieder die Kugel", Cannon.SHELL, g.weapon);
            for (int i = 0; i < 900 && !c.shells.isEmpty(); i++) c.advance(random);
            assertEquals(c.height(g.x), g.y, 0.3);
            assertEquals("schadet niemandem", all, c.strength(0) + c.strength(1));
            for (Cannon.Gun o : c.guns) assertTrue(o == null || o == g || Math.abs(o.x - g.x) >= 3.3f);
            if (Math.abs(g.x - x) > 5) moved++;
            assertTrue("immer dabei", g.can(Cannon.PORT));
        }
        assertTrue("" + moved, moved > 32);
    }

    @Test public void airStrikeRakesTheMarkedGround() {
        int sum = 0;
        for (int n = 0; n < 40; n++) {
            Cannon c = running(2, 2);
            int me = on(c);
            Cannon.Gun f = c.guns[1 - me];
            short[] before = c.ground.clone();
            int had = c.guns[me].stock[Cannon.STRIKE];
            float mark = n % 2 == 0 ? f.x : n * 3;
            c.apply(me, Cannon.AIMED | Math.round(mark * 1023 / Cannon.W) | Cannon.bits(Cannon.STRIKE) | Cannon.FIRE);
            assertEquals(Cannon.STRIKE, c.shells.get(0).kind);
            assertEquals(had - 1, c.guns[me].stock[Cannon.STRIKE]);
            for (int i = 0; i < 400 && !c.shells.isEmpty(); i++) {
                if (c.shells.get(0).kind == Cannon.STRIKE) assertEquals(mark, Cannon.target(c.shells.get(0)), 0.3);
                c.advance(random);
                byte[] data = c.encode();
                assertArrayEquals(data, Game.decode(data).encode());
            }
            assertTrue(c.shells.isEmpty());
            int in = 0, out = 0;
            for (int i = 0; i < before.length; i++) if (before[i] != c.ground[i]) {
                if (Math.abs((float) i / Cannon.FINE - mark) < 12) in++;
                else out++;
            }
            if (n % 2 == 0) {
                sum += 100 - f.hp;
                assertTrue("Streifen " + in, in >= 20 && out == 0);
            }
        }
        System.out.println("Luftschlag: im Schnitt " + sum / 20 + " Schaden");
        assertTrue("" + sum / 20, sum / 20 >= 25 && sum / 20 <= 60);
    }

    @Test public void arrowsCallTheStrikeWhereTheyLand() {
        int hurt = 0;
        for (int n = 0; n < 30; n++) {
            Cannon c = special(World.ARCHER);
            int me = on(c);
            Cannon.Gun g = c.guns[me], f = c.guns[1 - me];
            java.util.Arrays.fill(g.stock, 0);
            int angle = g.side == 0 ? 340 : 684;
            float land = 0;
            c.apply(me, aim(angle, power(c, g, angle, f.x), 0) | Cannon.bits(Cannon.ARROW) | Cannon.FIRE);
            assertEquals(Cannon.ARROW, c.shells.get(0).kind);
            for (int i = 0; i < 900 && !c.shells.isEmpty(); i++) {
                Cannon.Shell m = c.shells.get(0);
                if (m.kind == Cannon.ARROW) land = m.x;
                else if (m.kind == Cannon.STRIKE) assertEquals(land, Cannon.target(m), 2);
                assertTrue("noch nicht der andere", on(c) != 1 - me);
                c.advance(random);
                byte[] data = c.encode();
                assertArrayEquals(data, Game.decode(data).encode());
            }
            if (f.hp < 100) hurt++;
            assertTrue("unbegrenzt", g.can(Cannon.ARROW));
            assertTrue("nur fuer einen", !f.can(Cannon.ARROW));
        }
        assertTrue("" + hurt, hurt > 24);
    }

    @Test public void teamsNeverStayTheSame() {
        for (int humans = 2; humans <= 6; humans++) {
            Cannon c = running(humans, humans == 2 ? 4 : 6);
            for (int n = 0; n < 30; n++) {
                String before = crews(c, humans);
                c.newRound(random);
                assertTrue(humans + " Spieler", !before.equals(crews(c, humans)));
            }
        }
    }

    private static String crews(Cannon c, int humans) {
        StringBuilder s = new StringBuilder();
        for (int a = 0; a < humans; a++) for (int b = 0; b < a; b++) s.append(c.guns[a].side == c.guns[b].side ? '1' : '0');
        return s.toString();
    }

    @Test public void drillGoesThroughTheHill() {
        Cannon c = running(2, 2);
        int me = on(c);
        Cannon.Gun g = c.guns[me];
        g.stock[Cannon.DRILL] = 1;
        float far = 0;
        c.apply(me, aim(g.side == 0 ? 40 : 1024 - 40, 230, Cannon.DRILL) | Cannon.FIRE);
        boolean under = false;
        for (int i = 0; i < 400 && !c.shells.isEmpty(); i++) {
            if (!c.shells.isEmpty()) {
                under |= c.shells.get(0).under;
                far = Math.abs(c.shells.get(0).x - g.x);
            }
            c.advance(random);
        }
        assertTrue(under);
        assertTrue("" + far, far > 25);
    }

    @Test public void drivingNeedsFuelAndStaysOnTheOwnSide() {
        Cannon c = running(2, 2);
        int me = on(c);
        Cannon.Gun g = c.guns[me];
        float x = g.x;
        for (int i = 0; i < 300 && c.turn(me); i++) c.apply(me, aim(300, 100, 0) | (g.side == 0 ? Cannon.LEFT : Cannon.RIGHT));
        assertTrue(Math.abs(g.x - x) > 2 && Math.abs(g.x - x) <= Cannon.FUEL + 0.2f);
        Cannon.Gun f = c.guns[1 - me];
        x = f.x;
        c.apply(1 - me, aim(300, 100, 0) | Cannon.LEFT);
        assertEquals("nicht dran", x, f.x, 0);
        assertEquals("zielen geht trotzdem", 300, f.angle);
    }

    @Test public void stateSurvivesTheWayToTheOthers() {
        for (int n = 0; n < 30; n++) {
            Cannon c = running(1 + n % 6, 2 + n % 5);
            for (int i = 0; i < 400 + n * 40 && c.phase == Game.PLAY; i++) {
                for (int s = 0; s < Game.SLOTS; s++) if (c.guns[s] != null && !c.guns[s].bot && c.turn(s)) c.apply(s, Gunner.think(c, s, random));
                c.advance(random);
                if (i % 25 > 0) continue;
                byte[] data = c.encode();
                assertTrue("" + data.length, data.length < 2500);
                Cannon d = (Cannon) Game.decode(data);
                assertNotNull(d);
                assertArrayEquals(c.ground, d.ground);
                assertArrayEquals(data, d.encode());
            }
        }
        byte[] data = running(3, 6).encode();
        for (int i = 0; i < 20000; i++) { // unsinnige Daten duerfen nichts zum Absturz bringen
            byte[] wild = data.clone();
            for (int k = 0; k < 3; k++) wild[random.nextInt(wild.length)] = (byte) random.nextInt();
            Game g = Game.decode(wild);
            if (g != null) for (int k = 0; k < 5; k++) g.advance(random);
        }
    }

    @Test public void wholeRoundsEndInTime() {
        int sum = 0, longest = 0, draws = 0, left = 0;
        for (int n = 0; n < 60; n++) {
            Cannon c = running(1, 2 + n % 3 * 2);
            int steps = 0;
            while (c.phase == Game.PLAY && steps++ < 40000) {
                if (c.turn(0)) c.apply(0, Gunner.think(c, 0, random));
                c.advance(random);
            }
            assertEquals(Game.END, c.phase);
            sum += steps;
            longest = Math.max(longest, steps);
            if (c.winner < 0) draws++;
            else if (c.guns[c.winner].side == 0) left++;
            assertTrue(c.winner < 0 || Integer.bitCount(c.winners()) == Math.max(1, c.size / 2));
        }
        System.out.println("Kanonen: im Schnitt " + sum / 60 / Game.RATE + " s, laengste " + longest / Game.RATE + " s, unentschieden " + draws + ", links gewinnt " + left);
        assertTrue(longest < 420 * Game.RATE);
    }
}
