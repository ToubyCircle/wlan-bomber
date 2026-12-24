package de.wlanbomber;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Random;

public final class TreasureTest {
    private final Random random = new Random(11);

    private Treasure game(int humans, int size) {
        Treasure t = new Treasure();
        t.size = size;
        for (int s = 0; s < humans; s++) t.join(s).id = s + 1;
        t.newRound(random);
        return t;
    }

    private Treasure running(int humans, int size) {
        Treasure t = game(humans, size);
        while (t.phase == Game.COUNTDOWN) t.advance(random);
        return t;
    }

    /** Stellt die Figur links neben ein Feld dieser Art, Blick dorthin; liefert das Feld. */
    private int face(Treasure t, Treasure.Settler p, int kind) {
        for (int c = 1; c < Island.N * Island.N; c++) {
            if (t.at(c) != kind || t.changed(c) || !t.open(c - 1) || Math.hypot(c % Island.N - t.home(p) % Island.N, c / Island.N - t.home(p) / Island.N) < 3) continue;
            p.x = Island.x(c - 1);
            p.y = Island.y(c);
            p.face = 0;
            return c;
        }
        throw new AssertionError("nichts gefunden");
    }

    private void work(Treasure t, int ticks) { for (int i = 0; i < ticks; i++) t.apply(0, Treasure.WORK); }

    @Test public void everyoneStartsBehindARiver() {
        for (int many = 2; many <= 6; many++)
            for (int n = 0; n < 300; n++) { // Island prueft Trennung und Granit selbst, hier noch einmal mit den Augen einer Figur
                Treasure t = game(1, many);
                assertEquals(many, t.land.homes.length);
                boolean[] here = new boolean[Island.N * Island.N];
                java.util.ArrayDeque<Integer> open = new java.util.ArrayDeque<>();
                open.add(t.land.homes[0]);
                here[t.land.homes[0]] = true;
                while (!open.isEmpty()) {
                    int c = open.poll();
                    for (int d : new int[] {1, -1, Island.N, -Island.N}) {
                        int k = t.at(c + d);
                        if (here[c + d] || k < Island.GRASS) continue;
                        here[c + d] = true;
                        open.add(c + d);
                    }
                }
                for (int i = 1; i < many; i++) assertFalse(here[t.land.homes[i]]);
                assertFalse(here[t.land.chest]);
                for (Treasure.Settler p : t.settlers) if (p != null) assertTrue(t.open(Island.cell(p.x, p.y)));
            }
    }

    @Test public void chopMineAndBridge() {
        Treasure t = running(1, 2);
        Treasure.Settler p = t.settlers[0];
        p.wood = p.stone = 0;
        int tree = face(t, p, Island.TREE);
        assertEquals(tree, t.reach(p));
        work(t, 35);
        assertEquals(0, p.wood);
        work(t, 1);
        assertEquals(3, p.wood);
        assertTrue(t.open(tree));
        face(t, p, Island.ROCK);
        work(t, 48);
        assertEquals(3, p.stone);
        int water = face(t, p, Island.WATER);
        work(t, 100);
        assertFalse("ohne Material keine Bruecke", t.open(water));
        float x = p.x;
        for (int i = 0; i < 60; i++) t.apply(0, 1);
        assertTrue("und kein Weg ueber das Wasser", p.x < x + 0.3f);
        p.wood = p.stone = 10;
        work(t, 30);
        assertTrue(t.open(water));
        assertEquals(4, p.wood);
        assertEquals(6, p.stone);
        for (int i = 0; i < 8; i++) t.apply(0, 1);
        assertEquals(water, Island.cell(p.x, p.y));
    }

    @Test public void housesWorkOnTheirOwn() {
        Treasure t = running(1, 2);
        Treasure.Settler p = t.settlers[0];
        t.apply(0, Treasure.BUILD | Treasure.QUARRY << Treasure.NUMBER);
        assertEquals("zu teuer", 0, t.houses.size());
        p.wood = p.stone = 40;
        while (t.spot(p) < 0) p.face = (p.face + 1) % 32;
        t.apply(0, Treasure.BUILD | Treasure.QUARRY << Treasure.NUMBER);
        assertEquals(1, t.houses.size());
        assertEquals(26, p.wood);
        assertEquals(36, p.stone);
        assertEquals(21, t.woodFor(0, Treasure.QUARRY));
        while (t.spot(p) < 0) p.face = (p.face + 1) % 32;
        t.apply(0, Treasure.BUILD | Treasure.LUMBER << Treasure.NUMBER);
        assertEquals(2, t.houses.size());
        int wood = p.wood;
        t.settlers[1].left = true; // stoert sonst
        for (int i = 0; i < 40 * Game.RATE; i++) t.advance(random);
        assertEquals("volles Lager", 40, p.stone);
        assertTrue(p.wood >= wood + 10);
        // Der Markt verkauft den Ueberschuss
        Treasure.House h = new Treasure.House();
        h.type = Treasure.MARKET;
        h.cell = 5;
        t.houses.add(h);
        for (int i = 0; i < 40 * Game.RATE; i++) t.advance(random);
        assertTrue(p.coins > 15);
        assertTrue(p.wood >= 17 && p.stone >= 17);
    }

    @Test public void sellAndBuyAtTheBaseOnly() {
        Treasure t = running(1, 2);
        Treasure.Settler p = t.settlers[0];
        p.wood = 30;
        p.stone = 35;
        t.apply(0, Treasure.SELL);
        assertEquals(10, p.coins);
        t.apply(0, Treasure.SELL | 3 << Treasure.NUMBER);
        assertEquals(80, p.coins);
        t.apply(0, Treasure.BUY | Treasure.PICK << Treasure.NUMBER);
        assertEquals(1, p.level[Treasure.PICK]);
        assertEquals(20, p.coins);
        t.apply(0, Treasure.BUY | Treasure.PICK << Treasure.NUMBER);
        assertEquals("zu teuer", 1, p.level[Treasure.PICK]);
        face(t, p, Island.TREE);
        t.apply(0, Treasure.SELL);
        t.apply(0, Treasure.BUY);
        assertEquals("zu weit weg", 20, p.coins);
    }

    @Test public void graniteNeedsAGoodPickAndTheChestWins() {
        Treasure t = running(2, 2);
        Treasure.Settler p = t.settlers[0];
        int granite = -1;
        for (int c = 0; c < t.land.kind.length && granite < 0; c++) if (t.at(c) == Island.GRANITE && t.open(c - 1)) granite = c;
        p.x = Island.x(granite - 1);
        p.y = Island.y(granite);
        p.face = 0;
        work(t, 400);
        assertFalse(t.open(granite));
        p.level[Treasure.PICK] = 2;
        work(t, 120);
        assertTrue(t.open(granite));
        p.x = Island.x(t.land.chest) + 1.2f;
        p.y = Island.y(t.land.chest);
        work(t, 5 * Game.RATE - 1);
        t.advance(random);
        assertEquals(Game.PLAY, t.phase);
        work(t, 1);
        t.advance(random);
        assertEquals(Game.END, t.phase);
        assertEquals(0, t.champion());
        assertEquals(1, p.wins);
        assertEquals(1, t.settlers[1].losses);
        assertEquals(1, t.picks(0));
    }

    @Test public void stateSurvivesTheTrip() {
        for (int g = 0; g < 4; g++) {
            Treasure t = game(2, 6);
            t.settlers[1].left = true;
            for (int i = 0; i < 6000; i++) {
                t.apply(0, Digger.think(t, 0, random));
                t.advance(random);
                if (i % 100 != 0) continue;
                byte[] data = t.encode();
                assertTrue("" + data.length, data.length < 1000);
                Game u = Game.decode(data);
                assertNotNull(u);
                assertArrayEquals(data, u.encode());
                byte[] broken = data.clone();
                for (int k = 0; k < 5; k++) broken[random.nextInt(broken.length)] ^= (byte) (1 << random.nextInt(8));
                Game.decode(broken); // darf nicht abstuerzen
                Game.decode(java.util.Arrays.copyOf(data, random.nextInt(data.length)));
            }
        }
        // Auch voll bebaut passt alles in ein Paket
        Treasure t = game(6, 6);
        for (int i = 0; i < 6 * Treasure.MOST; i++) {
            Treasure.House h = new Treasure.House();
            h.owner = i % 6;
            h.cell = 100 + i;
            t.houses.add(h);
        }
        assertTrue(t.encode().length < 1000);
    }

    @Test public void computersFindTheTreasureInReasonableTime() {
        int total = 0, longest = 0, none = 0;
        int[] wins = new int[6];
        for (int g = 0; g < 40; g++) {
            Treasure t = game(1, 2 + g % 5);
            t.settlers[0].bot = true;
            while (t.phase != Game.END) t.advance(random);
            total += t.clock;
            longest = Math.max(longest, t.clock);
            if (t.winner < 0) none++;
            else wins[t.winner]++;
        }
        System.out.println("Schatz: im Schnitt " + total / 40 / Game.RATE + " s, laengste " + longest / Game.RATE + " s, ohne Sieger " + none + ", Siege " + java.util.Arrays.toString(wins));
        assertTrue(none <= 2 && total / 40 > 200 * Game.RATE);
    }

    @Test public void giftsAreGranted() {
        Treasure t = game(1, 2);
        for (int gift : Treasure.GIFTS) {
            t.settlers[0].gift = gift;
            t.newRound(random);
            Treasure.Settler p = t.settlers[0];
            assertTrue("" + gift, p.wood > 10 || p.stone > 0 || p.coins > 0 || t.houses.size() == 1 || p.level[0] + p.level[1] + p.level[2] == 1);
        }
    }

    @Test public void nobodyIsEverStuck() {
        Treasure t = running(3, 3);
        for (int i = 0; i < 9000 && t.phase == Game.PLAY; i++) {
            for (int s = 0; s < 3; s++) t.apply(s, 1 + random.nextInt(32) | (random.nextInt(3) > 0 ? Treasure.WORK : 0) | (random.nextInt(50) == 0 ? (1 + random.nextInt(3)) << 7 | random.nextInt(8) << Treasure.NUMBER : 0));
            t.advance(random);
            for (int s = 0; s < 3; s++) assertTrue(t.open(Island.cell(t.settlers[s].x, t.settlers[s].y)));
        }
    }
}
