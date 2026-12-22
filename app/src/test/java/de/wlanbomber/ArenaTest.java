package de.wlanbomber;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class ArenaTest {
    private final Random random = new Random(8);

    private Arena arena(int humans) {
        Arena a = new Arena();
        for (int s = 0; s < humans; s++) a.join(s).id = 100 + s;
        a.newRound(random);
        while (a.phase == Game.COUNTDOWN) a.advance(random);
        return a;
    }

    /** Sucht ein Gelaende und darin die Stelle, an der ein Bauteil beginnt. */
    private static int find(Arena a, int tile, int fromY) {
        for (int y = fromY; y < Arena.H; y++) for (int x = 0; x < Arena.W; x++) if (a.tile(x, y) == tile) return y * Arena.W + x;
        return -1;
    }

    /** Leere Ebene: Boden ab Reihe 23, sonst nichts. */
    private Arena plain(int humans) {
        Arena a = arena(humans);
        for (int y = 0; y < 23; y++) for (int x = 0; x < Arena.W; x++) a.smash(x, y);
        a.barrels = 0;
        a.quivers.clear();
        for (int s = 0; s < humans; s++) {
            a.fighters[s].x = 20 + 4 * s;
            a.fighters[s].y = 12;
        }
        return a;
    }

    private void step(Arena a, int n, int... inputs) {
        for (int i = 0; i < n; i++) {
            for (int s = 0; s < inputs.length; s++) a.apply(s, inputs[s]);
            a.advance(random);
        }
    }

    /** Ein freies Stueck ebener Boden, mindestens so breit; liefert die linke Spalte. */
    private static int flat(Arena a, int width) {
        for (int x = 0; x < Arena.W; x++) {
            boolean ok = true;
            for (int i = 0; i < width && ok; i++) {
                ok = a.tile(x + i, 23) != Ground.AIR && a.tile(x + i, 23) != Ground.SPRING;
                for (int y = 17; y < 23 && ok; y++) ok = a.tile(x + i, y) == Ground.AIR;
            }
            if (ok) return x;
        }
        return -1;
    }

    private Arena open(int humans, int width) {
        while (true) {
            Arena a = plain(humans);
            int x = flat(a, width);
            if (x < 0) continue;
            for (int s = 0; s < humans; s++) {
                a.fighters[s].x = Ground.wrap(x + 2 + 3 * s);
                a.fighters[s].y = 23;
                a.fighters[s].air = 0;
            }
            return a;
        }
    }

    @Test public void partsFitTogether() {
        for (String[] shape : Ground.SHAPES) {
            assertEquals(20, shape.length);
            for (String row : shape) assertEquals(row, Ground.PART, row.length());
            for (int side = 0; side < Ground.PART; side += Ground.PART - 1) { // Uebergaenge auf gleicher Hoehe und frei
                assertTrue(shape[15].charAt(side) != '.');
                for (int y = 12; y < 15; y++) assertTrue(".T@=S".indexOf(shape[y].charAt(side)) >= 0);
            }
        }
        for (int n = 0; n < 200; n++) assertTrue(new String("" + Ground.get(n).barrels.length / 2), Ground.get(n).barrels.length / 2 <= 15);
    }

    @Test public void runningLeadsBackToTheStart() {
        Arena a = open(2, 14);
        Arena.Fighter f = a.fighters[0];
        f.x = Arena.W - 1.5f;
        f.y = 5;
        float before = f.x;
        for (int i = 0; i < 10; i++) {
            f.y = 5;
            f.vy = 0;
            a.walk(f, Arena.RIGHT);
        }
        assertTrue(f.x < 3);
        assertTrue(Ground.delta(before, f.x) > 1);
        assertEquals(-2, Ground.delta(1, Arena.W - 1), 0.001f);
    }

    @Test public void jumpsAboutThreeFieldsAndDucks() {
        Arena a = open(2, 14);
        Arena.Fighter f = a.fighters[0];
        step(a, 3, 0, 0);
        float floor = f.y, top = f.y;
        assertEquals(23, floor, 0.01f);
        for (int i = 0; i < 40; i++) {
            step(a, 1, i < 25 ? Arena.JUMP : 0, 0);
            top = Math.min(top, f.y);
        }
        assertEquals(floor, f.y, 0.01f);
        assertTrue("" + (floor - top), floor - top > 3.1f && floor - top < 3.9f);
        step(a, 2, Arena.CROUCH, 0);
        assertEquals(Arena.LOW, f.tall(), 0);
        step(a, 2, 0, 0);
        assertEquals(Arena.TALL, f.tall(), 0);
    }

    private static int shot(int angle, int power) { return Math.floorMod(angle, 256) << 8 | power << 16; }

    @Test public void arrowFollowsPreviewAndHits() {
        Arena a = open(2, 16);
        Arena.Fighter f = a.fighters[0], g = a.fighters[1];
        g.x = Ground.wrap(f.x + 9);
        step(a, 2, 0, 0);
        Arena.Arrow p = Arena.nock(f, 250, 50);
        int steps = 0;
        while (!a.fly(p)) steps++;
        float x = p.x;
        g.x = Ground.wrap(f.x + 40);
        step(a, 1, Arena.SHOOT | shot(250, 50), 0);
        assertEquals(1, a.arrows.size());
        assertEquals(Arena.START_ARROWS - 1, f.arrows);
        step(a, steps + 3, 0, 0);
        assertEquals(1, a.stuck.size());
        assertEquals(x, a.stuck.get(0).x, 0.05f);
        g.x = Ground.wrap(f.x + 6);
        g.y = 23;
        g.safe = 0;
        step(a, 1, Arena.SHOOT | shot(254, 63), 0);
        step(a, 20, 0, 0);
        assertTrue(g.hearts < Arena.HEARTS);
        assertEquals(Arena.HEARTS, f.hearts);
    }

    @Test public void duckingAvoidsAHighShot() {
        Arena a = open(2, 16);
        Arena.Fighter f = a.fighters[0], g = a.fighters[1];
        g.x = Ground.wrap(f.x + 4);
        step(a, 1, 0, Arena.CROUCH);
        step(a, 1, Arena.SHOOT | shot(252, 63), Arena.CROUCH);
        step(a, 12, 0, Arena.CROUCH);
        assertEquals(Arena.HEARTS, g.hearts);
    }

    @Test public void bowStrikeStunsForSomeSeconds() {
        Arena a = open(2, 14);
        Arena.Fighter f = a.fighters[0], g = a.fighters[1];
        g.x = Ground.wrap(f.x + 1);
        step(a, 1, Arena.RIGHT | Arena.HIT, 0);
        assertTrue(g.stun > 60);
        float x = g.x;
        step(a, 30, 0, 0);
        x = g.x;
        step(a, 20, 0, Arena.RIGHT);
        assertEquals("bewusstlos", x, g.x, 0.1f);
        step(a, 40, 0, Arena.RIGHT);
        assertTrue(Math.abs(Ground.delta(x, g.x)) > 0.5f);
        assertEquals(Arena.HEARTS, g.hearts);
    }

    @Test public void arrowsInAWallBecomeStairs() {
        Arena a = null;
        int wall = -1;
        while (wall < 0) { // Steilwand suchen: 12 Felder Fels uebereinander, links davon frei
            a = arena(2);
            for (int x = 0; x < Arena.W && wall < 0; x++) {
                boolean ok = true;
                for (int y = 12; y < 18 && ok; y++) ok = a.tile(x, y) == Ground.STONE && a.tile(x - 1, y) == Ground.AIR && a.tile(x - 2, y) == Ground.AIR;
                if (ok) wall = x;
            }
        }
        a.quivers.clear();
        Arena.Fighter f = a.fighters[0];
        a.fighters[1].x = Ground.wrap(wall + 48);
        f.x = Ground.wrap(wall - 3.5f);
        f.y = 23;
        a.smash(wall - 3, 19);
        a.smash(wall - 2, 19);
        a.smash(wall - 1, 19);
        a.smash(wall - 1, 18);
        step(a, 3, 0, 0);
        step(a, 1, Arena.SHOOT | shot(238, 63), 0);
        step(a, 12, 0, 0);
        assertEquals(1, a.stuck.size());
        Arena.Stuck s = a.stuck.get(0);
        assertTrue(s.step);
        f.x = Ground.wrap(wall - 0.7f);
        f.y = s.y - 1;
        f.vx = f.vy = 0;
        step(a, 40, 0, 0);
        assertEquals("steht auf dem Pfeil", s.y, f.y, 0.01f);
        assertEquals("Stufe bleibt", 1, a.stuck.size());
        int had = f.arrows;
        step(a, 2, Arena.CROUCH, 0);
        assertEquals("gebueckt nimmt man sie mit", had + 1, f.arrows);
        step(a, 30, 0, 0);
        assertTrue(f.y > s.y + 0.5f);
    }

    @Test public void barrelBlowsHoleAndHurts() {
        Arena a = arena(2);
        while (a.ground().barrels.length == 0) a = arena(2);
        float x = a.ground().barrels[0], y = a.ground().barrels[1];
        Arena.Fighter g = a.fighters[1];
        g.x = Ground.wrap(x + 1.6f);
        g.y = y + 0.5f;
        g.safe = 0;
        a.fighters[0].x = Ground.wrap(x + 30);
        Arena.Arrow p = new Arena.Arrow();
        p.x = Ground.wrap(x - 0.9f);
        p.y = y;
        p.vx = 0.4f;
        p.age = 20;
        a.arrows.add(p);
        step(a, 4, 0, 0);
        assertEquals(0, a.barrels & 1);
        assertTrue(g.hearts <= 1);
        assertFalse(a.blasts.isEmpty());
    }

    @Test public void cutRopeDropsTheWeight() {
        Arena a = arena(2);
        while (a.ground().weights.length == 0) a = arena(2);
        float x = a.ground().weights[0], y = a.ground().weights[1];
        Arena.Fighter g = a.fighters[1];
        a.fighters[0].x = Ground.wrap(x + 40);
        g.x = x;
        g.y = 23;
        g.safe = 0;
        Arena.Arrow p = new Arena.Arrow(); // quer durch das Seil geschossen
        p.x = Ground.wrap(x - 1);
        p.y = (a.ground().anchors[0] + y) / 2;
        p.vx = 0.5f;
        p.age = 20;
        a.arrows.add(p);
        step(a, 40, 0, 0);
        assertEquals(-1, a.weights[0], 0);
        assertEquals(1, g.hearts);
    }

    @Test public void torchLightsArrowAndWoodBurns() {
        Arena a = arena(2);
        java.util.Arrays.fill(a.targets, (byte) 120);
        int wood = find(a, Ground.WOOD, 8);
        int cx = wood % Arena.W, cy = wood / Arena.W;
        Arena.Arrow p = new Arena.Arrow();
        p.x = cx + 0.5f;
        p.y = cy - 0.6f;
        p.vy = 0.3f;
        p.age = 20;
        p.fire = true;
        a.arrows.add(p);
        step(a, 3, 0, 0);
        assertEquals(1, a.fires.size());
        step(a, 80, 0, 0);
        assertEquals(Ground.AIR, a.tile(cx, cy));
    }

    @Test public void spiritReturnsAfterThreeLights() {
        Arena a = open(3, 16);
        Arena.Fighter g = a.fighters[1];
        a.fighters[0].x = Ground.wrap(g.x + 40);
        a.fighters[2].x = Ground.wrap(g.x + 44);
        g.hearts = 1;
        g.safe = 0;
        Arena.Arrow p = new Arena.Arrow();
        p.x = Ground.wrap(g.x - 1);
        p.y = g.y - 0.7f;
        p.vx = 0.5f;
        p.age = 20;
        p.owner = 0;
        a.arrows.add(p);
        step(a, 4, 0, 0, 0);
        assertTrue(g.spirit());
        assertEquals("Pfeile bleiben liegen", 1, a.quivers.size());
        assertEquals(Game.PLAY, a.phase);
        for (int i = 0; i < 3; i++) {
            assertEquals(i, g.lights);
            a.lights.add(new float[] {g.x, g.y - 0.8f});
            step(a, 1, 0, 0, 0);
        }
        assertTrue(g.alive);
        assertEquals(2, g.hearts);
        a.lights.clear();
        a.fighters[2].alive = false;
        a.lights.add(new float[] {a.fighters[0].x, a.fighters[0].y - 0.8f});
        step(a, 1, 0, 0, 0);
        assertEquals("Lebende loeschen Lichter", 0, a.fighters[2].lights);
        assertTrue(a.lights.isEmpty());
    }

    @Test public void computersFightAndEveryRoundEnds() {
        int shots = 0, hits = 0, longest = 0, moved = 0;
        for (int seed = 0; seed < 25; seed++) {
            Random r = new Random(seed);
            Arena a = new Arena();
            a.join(0).id = 1;
            a.newRound(r);
            assertEquals(3, a.alive());
            int ticks = 0, before = 0;
            float low = 999, high = -999, way = 0, last = a.fighters[1].x;
            while (a.phase != Game.END) {
                a.apply(0, 0);
                a.advance(r);
                if (a.arrows.size() > before) shots++;
                before = a.arrows.size();
                if (a.phase == Game.PLAY && a.fighters[1].alive) way += Math.abs(Ground.delta(last, a.fighters[1].x));
                last = a.fighters[1].x;
                assertTrue(++ticks < 200 * Game.RATE);
                assertTrue(a.encode().length < 1400);
            }
            if (!a.fighters[0].alive) hits++;
            moved += (int) way;
            longest = Math.max(longest, ticks / 30);
        }
        System.out.println("Kampf: " + shots / 25 + " Schuesse je Runde, Stehender besiegt " + hits + "/25, laengste Runde " + longest + " s, Weg je Runde " + moved / 25);
        assertTrue(shots / 25 >= 4);
        assertTrue(hits >= 15);
        assertTrue(moved / 25 > 25);
    }

    @Test public void survivesEncodingAndPrediction() {
        Arena a = arena(4);
        for (int i = 0; i < 1500 && a.phase == Game.PLAY; i++) {
            for (int s = 0; s < 4; s++) a.apply(s, random.nextInt(128) | random.nextInt(16384) << 8);
            a.advance(random);
            byte[] b = a.encode();
            assertTrue("" + b.length, b.length < 1400);
            Arena copy = (Arena) Game.decode(b), other = (Arena) Game.decode(b);
            assertArrayEquals(b, copy.encode());
            int input = random.nextInt(16) | Arena.AIM;
            copy.predict(1, input);
            other.apply(1, input);
            assertEquals(other.fighters[1].x, copy.fighters[1].x, 0);
            assertEquals(other.fighters[1].y, copy.fighters[1].y, 0);
        }
        byte[] good = a.encode();
        for (int i = 0; i < 20000; i++) {
            byte[] bad = good.clone();
            for (int n = random.nextInt(4); n >= 0; n--) bad[random.nextInt(bad.length)] = (byte) random.nextInt();
            Game g = Game.decode(bad);
            if (g instanceof Arena && ((Arena) g).fighters[0] != null) {
                g.predict(0, 3);
                g.encode();
            }
        }
    }
}
