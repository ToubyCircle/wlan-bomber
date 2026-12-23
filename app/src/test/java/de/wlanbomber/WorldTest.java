package de.wlanbomber;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class WorldTest {
    private final Random random = new Random(5);

    private World world(int players) {
        World w = new World();
        for (int s = 0; s < players; s++) {
            w.players[s] = new World.Player();
            w.players[s].id = 100 + s;
        }
        w.newRound(random);
        for (int i = 0; i < 90; i++) w.advance(random);
        assertEquals(World.PLAY, w.phase);
        return w;
    }

    private void clear(World w) { for (int c = 0; c < w.cells.length; c++) if (w.cells[c] == World.CRATE) w.cells[c] = World.EMPTY; }

    private void run(World w, int ticks) { for (int i = 0; i < ticks; i++) w.advance(random); }

    @Test public void sixPlayersStartWithRoomToEscape() {
        World w = world(6);
        for (int s = 0; s < 6; s++) {
            for (int o = 0; o < s; o++) assertTrue(w.players[s].cell() != w.players[o].cell());
            int open = 0;
            for (int d = 1; d <= 4; d++) if (w.cells[w.players[s].cell() + World.DX[d] + World.DY[d] * World.W] == World.EMPTY) open++;
            assertTrue(open >= 2);
        }
        assertTrue(w.encode().length < 900);
    }

    @Test public void turnsIntoLaneByItself() {
        World w = world(2);
        clear(w);
        World.Player p = w.players[0];
        for (int i = 0; i < 13; i++) w.move(p, World.RIGHT); // steht nun kurz hinter oder vor der Kreuzung bei x=3
        assertTrue(p.x != 3 * 256 + 128);
        for (int i = 0; i < 6; i++) w.move(p, World.DOWN);
        assertEquals(3 * 256 + 128, p.x);
        assertTrue(p.y > 2 * 256);
    }

    @Test public void neverEntersSolidCells() {
        for (int seed = 0; seed < 50; seed++) {
            World w = world(4);
            for (int i = 0; i < w.cells.length; i++) if (w.cells[i] == World.CRATE && random.nextInt(3) > 0) w.cells[i] = 0;
            World.Player p = w.players[seed % 4];
            p.speed = seed % 6;
            int dir = 1;
            for (int i = 0; i < 2000; i++) {
                if (random.nextInt(8) == 0) dir = 1 + random.nextInt(4);
                w.move(p, dir);
                int c = w.cells[p.cell()];
                assertFalse("Schritt " + i, c == World.WALL || c == World.CRATE);
                assertTrue((p.x & 255) == 128 || (p.y & 255) == 128);
            }
        }
    }

    @Test public void bombOpensCrateAndSparesPlayerAroundTheCorner() {
        World w = world(2);
        w.cells[World.at(3, 1)] = World.CRATE;
        for (int i = 0; i < 8; i++) w.apply(0, World.RIGHT);
        w.apply(0, World.DROP);
        assertEquals(1, w.bombs.size());
        w.apply(0, World.DROP);
        assertEquals("nur eine Bombe zu Beginn", 1, w.bombs.size());
        for (int i = 0; i < 20; i++) w.apply(0, World.LEFT);
        for (int i = 0; i < 20; i++) w.apply(0, World.DOWN);
        run(w, World.FUSE);
        assertEquals(World.BURNING, w.cells[World.at(3, 1)]);
        run(w, World.FIRE);
        assertTrue(w.cells[World.at(3, 1)] == World.EMPTY || w.cells[World.at(3, 1)] >= World.BOMBS);
        assertTrue(w.players[0].alive);
        assertEquals(World.WALL, w.cells[World.at(2, 0)]);
    }

    @Test public void bombBlocksOnceLeft() {
        World w = world(2);
        clear(w);
        w.apply(0, World.DROP);
        for (int i = 0; i < 10; i++) w.apply(0, World.RIGHT);
        for (int i = 0; i < 20; i++) w.apply(0, World.LEFT);
        assertEquals(2 * 256 + 128, w.players[0].x);
    }

    @Test public void chainReactionKillsAndWins() {
        World w = world(2);
        clear(w);
        w.bombs.add(new World.Bomb(World.at(9, 9), 5, 0, 2));
        w.bombs.add(new World.Bomb(World.at(11, 9), 70, 0, 2));
        run(w, 6);
        assertTrue(w.bombs.isEmpty());
        assertFalse(w.players[1].alive);
        run(w, 30);
        assertEquals(World.END, w.phase);
        assertEquals(0, w.winner);
        assertEquals(1, w.players[0].wins);
    }

    @Test public void shieldSavesOnceAndUpgradesCount() {
        World w = world(2);
        clear(w);
        w.cells[World.at(2, 1)] = World.SHIELD;
        w.cells[World.at(3, 1)] = World.RANGE;
        w.cells[World.at(4, 1)] = World.BOMBS;
        w.cells[World.at(5, 1)] = World.SPEED;
        for (int i = 0; i < 32; i++) w.apply(0, World.RIGHT);
        World.Player p = w.players[0];
        assertTrue(p.shield);
        assertEquals("3 2 1", p.range + " " + p.bombs + " " + p.speed);
        w.bombs.add(new World.Bomb(p.cell(), 1, 1, 2));
        run(w, 40);
        assertTrue(p.alive);
        assertFalse(p.shield);
        w.bombs.add(new World.Bomb(p.cell(), 30, 1, 2));
        run(w, 40);
        assertFalse(p.alive);
    }

    @Test public void roundAlwaysEnds() {
        World w = world(4);
        for (int i = 0; w.phase == World.PLAY; i++) {
            w.advance(random);
            assertTrue(i < 6000);
        }
        assertEquals(World.END, w.phase);
    }

    @Test public void survivesEncoding() {
        World w = world(3);
        w.players[1].shield = true;
        w.players[1].ack = 1234567;
        w.bombs.add(new World.Bomb(World.at(13, 9), 1, 2, 8));
        run(w, 3);
        byte[] b = w.encode();
        assertTrue("passt in ein Paket: " + b.length, b.length < 700);
        assertArrayEquals(b, Game.decode(b).encode());
        for (int cut = 0; cut < b.length; cut++) assertNull((World) Game.decode(java.util.Arrays.copyOf(b, cut)));
        for (int i = 0; i < 20000; i++) { // beschaedigte Daten duerfen nichts zum Absturz bringen
            byte[] bad = b.clone();
            bad[random.nextInt(bad.length)] = (byte) random.nextInt();
            Game d = Game.decode(bad);
            if (d != null) d.encode();
        }
    }

    private World duel() {
        World w = world(2);
        clear(w);
        return w;
    }

    private static int in(int first, int second) { return first | second << World.SECOND; }

    @Test public void earlyTurnKeepsWalkingUntilTheGap() {
        World w = duel();
        World.Player p = w.players[0];
        for (int i = 0; i < 9; i++) w.apply(0, World.RIGHT); // kurz hinter x=2, dort ist unten Mauer
        assertEquals(2, p.x >> 8);
        for (int i = 0; i < 12; i++) w.apply(0, in(World.DOWN, World.RIGHT));
        assertEquals(3 * 256 + 128, p.x);
        assertTrue(p.y >= 2 * 256);
    }

    @Test public void remoteBombWaitsForItsOwner() {
        World w = duel();
        w.players[0].remotes = 1;
        w.apply(0, World.DROP);
        for (int i = 0; i < 20; i++) w.apply(0, World.RIGHT);
        for (int i = 0; i < 12; i++) w.apply(0, World.DOWN);
        run(w, 300);
        assertEquals(1, w.bombs.size());
        w.apply(1, World.DETONATE);
        w.advance(random);
        assertEquals("nur der Besitzer zuendet", 1, w.bombs.size());
        w.apply(0, World.DETONATE);
        w.advance(random);
        assertEquals(0, w.bombs.size());
        assertTrue(w.players[0].alive);
        assertEquals(0, w.players[0].remotes);
    }

    @Test public void ghostPassesWallsAndNeverStaysInside() {
        int through = 0;
        for (int seed = 0; seed < 300; seed++) {
            World w = world(2);
            World.Player p = w.players[0];
            p.ghost = World.GHOST_TIME;
            boolean inside = false;
            int dir = 2 + random.nextInt(2);
            for (int i = 0; i < World.GHOST_TIME; i++) {
                if (random.nextInt(9) == 0) dir = 1 + random.nextInt(4);
                w.apply(0, dir);
                int c = p.cell();
                assertTrue(c % World.W > 0 && c % World.W < World.W - 1 && c / World.W > 0 && c / World.W < World.H - 1);
                inside |= w.cells[c] == World.WALL || w.cells[c] == World.CRATE;
            }
            assertEquals(0, p.ghost);
            if (inside) through++;
            for (int i = 0; i < 60; i++) {
                assertFalse(w.cells[p.cell()] == World.WALL || w.cells[p.cell()] == World.CRATE);
                w.apply(0, 1 + random.nextInt(4));
            }
        }
        assertTrue(through > 200);
    }

    @Test public void swapExchangesPlaces() {
        World w = duel();
        w.cells[w.players[0].cell()] = World.SWAP;
        w.apply(0, World.NONE);
        assertEquals(World.at(13, 9), w.players[0].cell());
        assertEquals(World.at(1, 1), w.players[1].cell());
        assertEquals(World.EMPTY, w.cells[World.at(1, 1)]);
    }

    @Test public void kickedBombRollsToTheNextObstacle() {
        World w = duel();
        w.players[0].kick = true;
        w.cells[World.at(8, 1)] = World.CRATE;
        w.bombs.add(new World.Bomb(World.at(3, 1), World.FUSE, 1, 2));
        for (int i = 0; i < 40; i++) {
            w.apply(0, i < 14 ? World.RIGHT : World.NONE);
            w.advance(random);
        }
        assertEquals(World.at(7, 1), w.bombs.get(0).cell);
        assertEquals(World.NONE, w.bombs.get(0).dir);
    }

    @Test public void confusionReversesOthersForAWhile() {
        World w = duel();
        w.cells[w.players[1].cell()] = World.CONFUSE;
        w.apply(1, World.NONE);
        int x = w.players[0].x;
        w.apply(0, World.LEFT);
        assertTrue(w.players[0].x > x);
        assertEquals(0, w.players[1].confused);
        for (int i = 0; i < World.CONFUSE_TIME; i++) w.apply(0, World.NONE);
        x = w.players[0].x;
        w.apply(0, World.RIGHT);
        assertTrue(w.players[0].x > x);
    }

    @Test public void spiritWalksThroughWallsAndKicksButDoesNothingElse() {
        World w = world(3);
        World.Player p = w.players[0];
        w.die(p);
        for (int i = 0; i < 100; i++) w.apply(0, World.RIGHT);
        assertEquals("nur der Rand haelt auf", 13 * 256 + 128, p.x);
        for (int i = 0; i < 100; i++) w.apply(0, World.LEFT);
        clear(w);
        w.cells[World.at(2, 1)] = World.SHIELD;
        w.bombs.add(new World.Bomb(World.at(4, 1), World.FUSE, 1, 2));
        for (int i = 0; i < 26; i++) {
            w.apply(0, World.RIGHT | World.DROP);
            w.advance(random);
        }
        assertEquals(World.SHIELD, w.cells[World.at(2, 1)]);
        assertEquals("keine eigene Bombe", 1, w.bombs.size());
        assertTrue("gekickt", w.bombs.get(0).cell > World.at(4, 1));
        w.fire[p.cell()] = 5;
        for (int i = 0; i < 40; i++) w.advance(random);
        assertEquals("beendet die Runde nicht", World.PLAY, w.phase);
        assertEquals(2, w.alive());
        assertFalse(p.alive);
        w.players[1].left = true;
        w.die(w.players[1]);
        int x = w.players[1].x;
        w.apply(1, World.LEFT);
        assertEquals(x, w.players[1].x);
        w.newRound(random);
        assertTrue(w.players[0].alive);
    }

    private World talented(int talent) {
        World w = world(2);
        w.players[0].talent = talent;
        w.newRound(random);
        run(w, 90);
        clear(w);
        return (World) Game.decode(w.encode());
    }

    /** Mit Fernzuendern darf der Computer nicht neben seiner eigenen Bombe erstarren. */
    @Test public void computerUsesRemoteBombs() {
        int frozen = 0, blasts = 0;
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed);
            World w = new World();
            w.join(0).id = 1;
            w.join(1).id = 2;
            w.newRound(r);
            while (w.phase == Game.COUNTDOWN) w.advance(r);
            int still = 0, longest = 0, remote = 0;
            for (int t = 0; t < 1500 && w.phase == Game.PLAY; t++) {
                World.Player p = w.players[1];
                w.players[0].invulnerable = 9;
                p.remotes = 3;
                int x = p.x, y = p.y;
                w.apply(1, Rival.think(w, 1, r));
                w.advance(r);
                int now = 0;
                for (World.Bomb b : w.bombs) if (b.remote) now++;
                if (now < remote) blasts++;
                remote = now;
                still = p.x == x && p.y == y ? still + 1 : 0;
                longest = Math.max(longest, still);
            }
            if (longest > 240) frozen++;
        }
        System.out.println("Fernzuender: erstarrt " + frozen + "/60, gezuendet " + blasts);
        assertTrue(frozen <= 1);
        assertTrue(blasts > 300);
    }

    @Test public void winnerWearsTheCrown() {
        World w = world(3);
        w.winner = 2;
        w.newRound(random);
        w.players[1].talent = World.SEEKER;
        w = (World) Game.decode(w.encode());
        for (int s = 0; s < 3; s++) assertEquals(s == 2, w.players[s].crown);
        assertEquals(World.SEEKER, w.players[1].talent);
        assertFalse(w.players[1].bot);
    }

    @Test public void tinkererAlwaysHasRemoteBombs() {
        World w = talented(World.TINKERER);
        World.Player p = w.players[0];
        p.invulnerable = 0;
        for (int i = 0; i < 8; i++) {
            w.apply(0, World.DROP);
            assertTrue(w.bombs.get(0).remote);
            w.bombs.clear();
        }
    }

    @Test public void tinkererLaysAsManyRemoteBombsAsCollected() {
        World w = talented(World.TINKERER);
        for (int i = 0; i < 5; i++) {
            w.cells[w.players[0].cell()] = World.BOMBS;
            w.apply(0, World.NONE);
        }
        for (int i = 0; i < 100; i++) w.apply(0, World.RIGHT | World.DROP);
        run(w, 200);
        assertEquals(6, w.bombs.size());
        for (World.Bomb b : w.bombs) assertTrue(b.remote);
        w.apply(0, World.DETONATE);
        w.advance(random);
        assertEquals(0, w.bombs.size());
    }

    @Test public void phaserWalksThroughWallsButCannotHideInside() {
        World w = talented(World.PHASER);
        World.Player p = w.players[0];
        for (int i = 0; i < 8; i++) w.apply(0, World.RIGHT);
        int inside = 0;
        for (int i = 0; i < 7; i++) w.apply(0, World.DOWN);
        assertEquals(World.at(2, 2), p.cell());
        while (w.cells[p.cell()] == World.WALL) {
            w.apply(0, World.NONE);
            assertTrue(++inside <= World.PHASE_TIME);
        }
        assertTrue(inside > 30);
        for (int i = 0; i < 400; i++) w.apply(0, World.RIGHT);
        for (int i = 0; i < 400; i++) w.apply(0, World.DOWN);
        assertEquals("immer wieder", World.at(13, 9), p.cell());
    }

    @Test public void runnerBeatsTopSpeed() {
        World w = talented(World.RUNNER);
        World.Player fast = w.players[0], top = new World.Player();
        top.speed = World.MAX_SPEED;
        assertTrue(fast.step() > top.step() * 1.2);
        for (int i = 0; i < 2000; i++) {
            w.move(fast, 1 + random.nextInt(4));
            assertFalse(w.cells[fast.cell()] == World.WALL);
        }
        w.die(fast);
        assertEquals(34, fast.step());
    }

    @Test public void secretNames() {
        assertEquals(World.TINKERER, Session.talent("Batman"));
        assertEquals(World.PHASER, Session.talent(" SUPERMAN "));
        assertEquals(World.RUNNER, Session.talent("flash"));
        assertEquals(0, Session.talent("Batman2"));
    }

    private static int find(World w, int kind) {
        for (int c = 0; c < w.cells.length; c++) if (w.cells[c] == kind) return c;
        return -1;
    }

    @Test public void heartAppearsOnlyWithinReachOfTheLiving() {
        for (int seed = 0; seed < 200; seed++) {
            World w = world(3); // Kisten schliessen jede Ecke ein
            run(w, 310);
            assertEquals("ohne Geist kein Herz", -1, find(w, World.REVIVE));
            w.die(w.players[0]);
            run(w, 310);
            int heart = find(w, World.REVIVE);
            if (heart < 0) continue; // nur wenn wirklich nirgends Platz war
            boolean[] seen = new boolean[w.cells.length];
            java.util.ArrayDeque<Integer> open = new java.util.ArrayDeque<>();
            for (int s = 1; s < 3; s++) open.add(w.players[s].cell());
            while (!open.isEmpty()) {
                int c = open.poll();
                if (seen[c] || w.cells[c] == World.WALL || w.cells[c] == World.CRATE) continue;
                seen[c] = true;
                for (int d = 1; d <= 4; d++) open.add(c + World.DX[d] + World.DY[d] * World.W);
            }
            assertTrue(seen[heart]);
            run(w, 600);
            int count = 0;
            for (byte c : w.cells) if (c == World.REVIVE) count++;
            assertEquals("immer nur eines", 1, count);
        }
        World w = world(3);
        w.die(w.players[0]);
        run(w, 310);
        assertTrue(find(w, World.REVIVE) >= 0);
        assertArrayEquals(w.encode(), Game.decode(w.encode()).encode());
    }

    @Test public void heartRevivesSpiritOrIsDestroyedByTheLiving() {
        World w = world(3);
        clear(w);
        World.Player p = w.players[0];
        p.speed = 4;
        p.range = 6;
        w.die(p);
        w.cells[World.at(2, 1)] = World.REVIVE;
        for (int i = 0; i < 5; i++) w.apply(0, World.RIGHT);
        assertTrue(p.alive);
        assertEquals("2 1 0", p.range + " " + p.bombs + " " + p.speed);
        assertTrue(p.invulnerable > 0);
        assertEquals(3, w.alive());
        assertEquals(World.EMPTY, w.cells[World.at(2, 1)]);
        w.die(p);
        w.cells[w.players[1].cell()] = World.REVIVE;
        w.apply(1, World.NONE);
        assertEquals(-1, find(w, World.REVIVE));
        assertFalse(p.alive);
    }

    /** Spielt Runden, in denen der Computer gegen eine Figur antritt, die nur steht oder selbst ein Computer ist. */
    @Test public void computerPlaysSensibly() {
        int beatsIdle = 0, suicides = 0, crates = 0;
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed);
            World w = new World();
            w.join(0).id = 100;
            w.newRound(r);
            assertTrue(w.players[1].bot);
            int before = 0, after = 0;
            for (byte c : w.cells) if (c == World.CRATE) before++;
            while (w.phase != World.END) {
                w.advance(r);
                if (w.timer == World.ROUND - 40 * World.RATE) for (byte c : w.cells) if (c == World.CRATE) after++;
                if (w.phase == World.PLAY && w.timer > 0 && !w.players[1].alive && w.players[0].alive && w.ending == 1) suicides++;
            }
            crates += after == 0 ? 0 : before - after;
            if (w.winner == 1) beatsIdle++;
            assertTrue(w.players[1].gift != 0 || w.winner != 1);
        }
        System.out.println("Computer: " + beatsIdle + "/60 gegen Stehende, " + suicides + " Eigentore, " + crates / 60 + " Kisten in 40 s");
        assertTrue(beatsIdle >= 45);
        assertTrue("Kisten " + crates / 60, crates / 60 >= 12);
        assertTrue(suicides <= 8);
    }

    @Test public void computerStartsAtOnceInEveryCorner() {
        for (int seed = 0; seed < 300; seed++) {
            Random r = new Random(seed);
            World w = new World();
            w.join(0).id = 100;
            w.newRound(r);
            int waited = 0;
            while (w.bombs.isEmpty()) {
                w.advance(r);
                assertTrue("Runde " + seed, ++waited < 90 + 6 * World.RATE);
            }
        }
    }

    /** Jeder gegen jeden: Mehrere Computer kommen auch untereinander zurecht. */
    @Test public void manyComputersPlayRounds() {
        int longest = 0, first = 0;
        for (int n = 0; n < 20; n++) {
            World w = new World();
            w.size = 6;
            w.join(0).id = 1;
            w.newRound(random);
            assertEquals(6, w.alive());
            int ticks = 0;
            while (w.phase != Game.END) {
                w.apply(0, 0);
                w.advance(random);
                if (first == 0 && w.alive() < 6) first = ticks;
                assertTrue(++ticks < 9000);
            }
            longest = Math.max(longest, ticks);
        }
        System.out.println("Sechs im Labyrinth: laengste Runde " + longest / 30 + " s");
    }
}
