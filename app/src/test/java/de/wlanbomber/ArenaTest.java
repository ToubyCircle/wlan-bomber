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
        java.util.Arrays.fill(a.weights, -1); // sonst fallen sie ohne Decke herunter und schlagen Loecher
        java.util.Arrays.fill(a.targets, (byte) 120);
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
                for (int y = 12; y < 21 && ok; y++) ok = a.tile(x, y) == Ground.STONE && (y > 17 || a.tile(x - 1, y) == Ground.AIR && a.tile(x - 2, y) == Ground.AIR);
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
        assertTrue(wall + ": " + s.x + "," + s.y + " auf " + a.tile((int) s.x, (int) s.y) + " Schuetze " + f.x + "," + f.y, s.step);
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

    private Arena.Arrow special(Arena a, int kind, int owner, float x, float y, float vx, float vy) {
        Arena.Arrow p = new Arena.Arrow();
        p.kind = kind;
        p.owner = owner;
        p.x = Ground.wrap(x);
        p.y = y;
        p.vx = vx;
        p.vy = vy;
        p.age = 20;
        a.arrows.add(p);
        return p;
    }

    @Test public void secondJumpInTheAirButNoThird() {
        Arena a = open(2, 14);
        Arena.Fighter f = a.fighters[0];
        step(a, 3, 0, 0);
        float top = f.y;
        for (int t = 0; t < 70; t++) { // dreimal druecken
            step(a, 1, t % 16 < 14 && t < 48 ? Arena.JUMP : 0, 0);
            top = Math.min(top, f.y);
        }
        assertTrue("" + (23 - top), 23 - top > 5.8f && 23 - top < 7.5f);
        step(a, 40, 0, 0);
        assertEquals(23, f.y, 0.01f);
        assertFalse("am Boden wieder bereit", f.twice);
    }

    @Test public void specialArrowsDoTheirThing() {
        Arena a = open(2, 16);
        Arena.Fighter f = a.fighters[0], g = a.fighters[1];
        g.x = Ground.wrap(f.x + 8);
        step(a, 2, 0, 0);
        special(a, Arena.ICE, 0, g.x - 1, g.y - 0.6f, 0.5f, 0);
        step(a, 4, 0, Arena.RIGHT);
        assertTrue(g.ice > 60);
        assertEquals(Arena.HEARTS - 1, g.hearts);
        float x = g.x;
        step(a, 30, 0, Arena.RIGHT);
        x = g.x;
        step(a, 10, 0, Arena.RIGHT);
        assertEquals("eingefroren", x, g.x, 0.05f);
        g.ice = g.safe = 0;
        special(a, Arena.SHRINK, 0, g.x - 1, g.y - 0.6f, 0.5f, 0);
        step(a, 4, 0, 0);
        assertTrue(g.small > 200 && g.tall() < 1);
        assertEquals("Schrumpfen tut nicht weh", Arena.HEARTS - 1, g.hearts);
        step(a, Arena.SMALL, 0, 0);
        assertEquals(Arena.TALL, g.tall(), 0);
        a.arrows.clear();
        a.lights.clear();
        float fx = f.x, gx = g.x;
        special(a, Arena.WARP, 0, g.x - 1, g.y - 0.6f, 0.5f, 0);
        step(a, 4, 0, 0);
        assertEquals("getauscht", gx, f.x, 0.05f);
        assertEquals(fx, g.x, 0.05f);
        g.safe = 0;
        special(a, Arena.BLAST, 0, g.x - 1, g.y - 0.6f, 0.5f, 0);
        step(a, 4, 0, 0);
        assertFalse("Volltreffer", g.alive);
    }

    @Test public void tripleSeekAndBounce() {
        Arena a = open(2, 16);
        Arena.Fighter f = a.fighters[0], g = a.fighters[1];
        g.x = Ground.wrap(f.x + 9);
        step(a, 2, 0, 0);
        f.special = Arena.TRIPLE;
        f.extra = 2;
        f.loaded = true;
        step(a, 1, Arena.SHOOT | shot(240, 30), 0);
        assertEquals(3, a.arrows.size());
        assertEquals(1, f.extra);
        assertEquals(Arena.START_ARROWS, f.arrows);
        step(a, 1, Arena.SWITCH, 0);
        assertFalse(f.loaded);
        a.arrows.clear();
        a.stuck.clear();
        g.hearts = 3;
        g.safe = 0;
        special(a, Arena.SEEK, 0, f.x, f.y - 5, 0, -0.3f); // zielt eigentlich nach oben
        step(a, 90, 0, 0);
        assertTrue("findet sein Ziel", g.hearts < 3);
        a.arrows.clear();
        a.stuck.clear();
        Arena.Arrow p = special(a, Arena.BOUNCE, 0, f.x + 3, 21, 0.1f, 0.4f);
        step(a, 6, 0, 0);
        assertTrue("prallt vom Boden ab", p.bounces > 0 && p.y < 23);
        assertTrue(a.stuck.isEmpty());
    }

    @Test public void warpNeverEndsInsideAWall() {
        for (int i = 0; i < 400; i++) {
            Arena a = arena(2);
            Arena.Fighter f = a.fighters[0];
            special(a, Arena.WARP, 0, random.nextInt(Arena.W), 9.5f, random.nextFloat() - 0.5f, random.nextFloat() * 0.5f);
            for (int t = 0; t < 120; t++) step(a, 1, 0, 0);
            assertTrue(a.arrows.isEmpty());
            float x = f.x;
            boolean moved = false;
            for (int dir = 1; dir <= 2; dir++) for (int t = 0; t < 40; t++) {
                step(a, 1, dir | (t % 20 < 14 ? Arena.JUMP : 0), 0);
                moved |= Math.abs(Ground.delta(x, f.x)) > 0.3f;
            }
            StringBuilder map = new StringBuilder();
            for (int y = (int) f.y - 5; y < f.y + 3; y++, map.append('\n')) for (int d = -4; d <= 4; d++) map.append(a.tile((int) f.x + d, y));
            assertTrue("haengt bei " + f.x + "," + f.y + " stun " + f.stun + " lebt " + f.alive + "\n" + map, moved);
        }
    }

    @Test public void threeLossesInARowEarnASpecialArrow() {
        Arena a = arena(2);
        for (int round = 1; round <= 4; round++) {
            Arena.Fighter g = a.fighters[1];
            assertEquals(round == 4, g.gloomy());
            assertEquals(round == 4 ? Arena.GIFT : 0, g.extra);
            if (round == 4) {
                assertEquals(Arena.ICE, g.special);
                assertTrue(g.loaded);
                break;
            }
            g.alive = false;
            while (a.phase != Game.END) step(a, 1, 0, 0);
            assertEquals("auch der Sieger darf waehlen", 1, a.picks(0));
            assertEquals(round == 3 ? 1 : 0, a.picks(1));
            assertTrue(a.timer > 10 * Game.RATE);
            a.pick(0, Arena.BLAST);
            assertEquals(round < 3, a.hurry());
            a.pick(1, Arena.ICE);
            assertEquals(round == 3 ? Arena.ICE : 0, a.fighters[1].gift);
            assertTrue(a.hurry());
            a = (Arena) Game.decode(a.encode());
            a.newRound(random);
            while (a.phase == Game.COUNTDOWN) a.advance(random);
        }
        a.fighters[0].alive = false;
        while (a.phase != Game.END) step(a, 1, 0, 0);
        assertFalse("ein Sieg macht alles gut", a.fighters[1].gloomy());
    }

    /** Ein bunter Koecher darf den ausgesuchten Pfeil nicht verdraengen. */
    @Test public void chosenArrowSurvivesOtherQuivers() {
        Arena a = open(2, 16);
        Arena.Fighter f = a.fighters[0];
        f.special = Arena.SEEK;
        f.extra = Arena.GIFT;
        f.loaded = true;
        for (int kind : new int[] {Arena.ICE, Arena.BOUNCE, Arena.PLAIN, Arena.SEEK}) {
            a.quivers.add(new float[] {f.x, f.y - 0.6f, kind});
            step(a, 1, 0, 0);
        }
        assertEquals(Arena.SEEK, f.special);
        assertTrue(f.loaded);
        assertEquals(Arena.GIFT + 2, f.extra);
        f = (a = (Arena) Game.decode(a.encode())).fighters[0];
        assertEquals(2, Arena.count(f, Arena.ICE));
        int[] order = {Arena.BOUNCE, Arena.PLAIN, Arena.ICE, Arena.SEEK, Arena.BOUNCE}; // der Knopf schaltet alle durch
        for (int kind : order) {
            step(a, 1, Arena.SWITCH, 0);
            assertEquals(kind, f.loaded ? f.special : Arena.PLAIN);
            assertEquals(Arena.GIFT + 2 + 4, Arena.specials(f));
        }
        for (int n = 0; n < 2; n++) {
            a.arrows.clear();
            step(a, 1, Arena.SHOOT | shot(192, 30), 0);
            assertEquals(Arena.BOUNCE, a.arrows.get(0).kind);
            step(a, 15, 0, 0);
        }
        assertFalse("danach wieder normale", f.loaded);
        assertEquals(Arena.GIFT + 2 + 2, Arena.specials(f));
    }

    @Test public void hitsHealAndLosersGetExtraHearts() {
        Arena a = open(3, 16);
        Arena.Fighter f = a.fighters[0], g = a.fighters[1];
        g.x = Ground.wrap(f.x + 9);
        a.fighters[2].x = Ground.wrap(f.x + 45);
        step(a, 2, 0, 0);
        f.hearts = 1;
        special(a, Arena.PLAIN, 0, g.x - 1, g.y - 0.6f, 0.5f, 0);
        step(a, 4, 0, 0);
        assertEquals("2 2", f.hearts + " " + g.hearts);
        f.hearts = 1;
        g.hearts = 1;
        g.safe = 0;
        special(a, Arena.PLAIN, 0, g.x - 1, g.y - 0.6f, 0.5f, 0);
        step(a, 4, 0, 0);
        assertFalse(g.alive);
        assertEquals("ausgeschaltet: alles wieder voll", Arena.HEARTS, f.hearts);
        Arena.Fighter o = a.fighters[2];
        o.safe = 0;
        special(a, Arena.PLAIN, 0, o.x - 1, o.y - 0.6f, 0.5f, 0);
        step(a, 4, 0, 0);
        assertTrue(o.hearts < Arena.HEARTS);
        assertEquals("nie mehr als das Maximum", Arena.HEARTS, f.hearts);
        f.safe = 0;
        special(a, Arena.PLAIN, 0, f.x - 1, f.y - 0.6f, 0.5f, 0);
        step(a, 4, 0, 0);
        assertEquals("sich selbst treffen heilt nicht", Arena.HEARTS - 1, f.hearts);
        for (int losses = 0; losses < 7; losses++) {
            a.fighters[0].losses = losses;
            a.newRound(random);
            assertEquals(losses < 3 ? 3 : losses == 3 ? 4 : 5, a.fighters[0].hearts);
        }
    }

    @Test public void talentsInTheArena() {
        Arena a = open(2, 14);
        Arena.Fighter f = a.fighters[0];
        for (int talent : new int[] {World.ARCHER, World.SEEKER}) {
            f.talent = talent;
            step(a, 12, 0, 0); // vorigen Schuss abwarten
            f.arrows = Arena.START_ARROWS;
            for (int n = 0; n < Arena.START_ARROWS; n++) {
                a.arrows.clear();
                step(a, 1, Arena.SHOOT | shot(192, 30), 0);
                assertEquals(talent == World.ARCHER ? 3 : 1, a.arrows.size());
                assertEquals(talent == World.ARCHER ? Arena.TRIPLE : Arena.SEEK, a.arrows.get(0).kind);
                a.arrows.clear();
                step(a, 12, 0, 0);
            }
            assertEquals("nicht mehr unendlich", 0, f.arrows);
            step(a, 1, Arena.SHOOT | shot(192, 30), 0);
            assertTrue(a.arrows.isEmpty());
            a.quivers.clear();
            a.quivers.add(new float[] {f.x, f.y - 0.6f, Arena.PLAIN});
            step(a, 1, 0, 0);
            assertEquals("Koecher fuellt auf", 3, f.arrows);
            a.stuck.clear();
            a.quivers.clear();
            step(a, 1, Arena.SHOOT | shot(talent == World.ARCHER ? 40 : 60, 30), 0);
            for (int i = 0; i < 200 && !a.arrows.isEmpty(); i++) {
                a.fighters[1].safe = 100;
                f.arrows = 2;
                step(a, 1, 0, 0);
            }
            assertTrue("hoechstens einer zum Aufheben: " + a.stuck.size(), a.stuck.size() + f.arrows - 2 <= 1);
        }
        float[] far = new float[2];
        for (int i = 0; i < 2; i++) {
            f.talent = i == 0 ? 0 : World.RUNNER;
            f.vx = 0;
            float x = f.x;
            step(a, 20, i == 0 ? Arena.RIGHT : Arena.LEFT, 0);
            far[i] = Math.abs(Ground.delta(x, f.x));
        }
        assertTrue(far[0] + " " + far[1], far[1] > far[0] * 1.35f);
        f.talent = World.PHASER;
        a.fighters[1].safe = 100;
        step(a, 1, 0, 0);
        step(a, 60, Arena.JUMP, 0);
        float y = f.y;
        assertTrue("fliegt hoch: " + y, y < 13);
        step(a, 30, 0, 0);
        assertEquals("schwebt", y, f.y, 1.6f);
        assertTrue(f.air > 0);
        step(a, 90, Arena.CROUCH, 0);
        assertEquals("landet", 0, f.air);
        step(a, 1, 0, 0);
        step(a, 400, Arena.JUMP, 0);
        assertTrue("bleibt im Bild", f.y > 1);
        assertTrue(Game.decode(a.encode()) != null);
    }

    @Test public void winnerWearsTheCrown() {
        Arena a = arena(3);
        for (Game.Seat s : a.seats()) assertFalse(s != null && s.crown);
        a.fighters[0].alive = a.fighters[2].alive = false;
        while (a.phase != Game.END) step(a, 1, 0, 0);
        a.newRound(random);
        a = (Arena) Game.decode(a.encode());
        for (int s = 0; s < 3; s++) assertEquals(s == 1, a.fighters[s].crown);
        a.newRound(random); // ohne Sieger keine Krone
        for (int s = 0; s < 3; s++) assertFalse(a.fighters[s].crown);
    }

    /** Computergegner duerfen nirgends festhaengen. */
    @Test public void computersFindTheirWay() {
        int still = 0, checks = 0;
        for (int seed = 0; seed < 30; seed++) {
            Random r = new Random(seed);
            Arena a = new Arena();
            a.join(0).id = 1;
            a.newRound(r);
            float[] x = new float[Game.SLOTS], y = new float[Game.SLOTS], most = new float[Game.SLOTS];
            for (int t = 0; t < 1800 && a.phase != Game.END; t++) {
                a.fighters[0].safe = 9; // der Mensch bleibt stehen und ist unverwundbar
                a.apply(0, 0);
                a.advance(r);
                for (int s = 1; s < 3; s++) {
                    Arena.Fighter f = a.fighters[s];
                    if (!f.alive) continue;
                    most[s] = Math.max(most[s], Math.abs(Ground.delta(x[s], f.x)) + Math.abs(y[s] - f.y));
                    if (t % 150 != 149) continue;
                    checks++;
                    if (most[s] < 2) still++;
                    x[s] = f.x;
                    y[s] = f.y;
                    most[s] = 0;
                }
            }
        }
        System.out.println("Computer steht still: " + still + " von " + checks);
        assertTrue(still * 20 < checks);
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
            for (int s = 0; s < 4; s++) a.apply(s, random.nextInt(256) | random.nextInt(16384) << 8);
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

    @Test public void fiveComputersAreFastEnough() {
        Arena a = new Arena();
        a.size = 6;
        a.join(0).id = 1;
        a.newRound(random);
        long worst = 0, from = System.nanoTime();
        int ticks = 0;
        for (int n = 0; n < 5; n++) {
            while (a.phase != Game.END) {
                long t = System.nanoTime();
                a.advance(random);
                if (++ticks > 300) worst = Math.max(worst, System.nanoTime() - t);
            }
            a.newRound(random);
            assertEquals(6, a.alive());
        }
        System.out.println("Fuenf Computer im Bogenkampf: im Schnitt " + (System.nanoTime() - from) / ticks / 1000 + " us je Schritt, laengster " + worst / 1000 + " us");
    }
}
