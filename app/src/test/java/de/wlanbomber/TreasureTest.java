package de.wlanbomber;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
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
        p.wood = 16;
        p.stone = 14;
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
        int wood = p.wood = 5;
        t.settlers[1].left = true; // stoert sonst
        p.stone = t.room(0) - 5;
        for (int i = 0; i < 40 * Game.RATE; i++) t.advance(random);
        assertEquals("volles Lager", t.room(0), p.stone);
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

    /** Zwei freie Felder nebeneinander, vom Wasser weg und fern der Basen. */
    private int meadow(Treasure t) {
        for (int c = 0; c < t.land.kind.length; c++) if (t.at(c) == Island.GRASS && t.at(c + 1) == Island.GRASS && t.at(c + 2) == Island.GRASS && t.buildable(c + 2) && t.buildable(c)) return c;
        throw new AssertionError();
    }

    private Treasure.House put(Treasure t, int type, int owner, int cell) {
        Treasure.House h = new Treasure.House();
        h.type = type;
        h.owner = owner;
        h.cell = cell;
        t.houses.add(h);
        return h;
    }

    @Test public void soldiersFollowAndRazeForeignHouses() {
        Treasure t = running(2, 2);
        Treasure.Settler p = t.settlers[0];
        int c = meadow(t);
        put(t, Treasure.BARRACKS, 0, c);
        p.x = Island.x(c) + 1;
        p.y = Island.y(c);
        t.apply(0, Treasure.TRAIN);
        assertEquals("ohne Geld keiner", 0, t.troop(0));
        p.coins = 60;
        t.apply(0, Treasure.TRAIN);
        t.apply(0, Treasure.TRAIN);
        assertEquals("beide eingereiht", 10, p.coins);
        assertEquals(2, t.houses.get(0).queued());
        for (int i = 0; i < 6 * Game.RATE; i++) t.advance(random);
        assertEquals("einer nach dem anderen", 1, t.soldiers.size());
        assertTrue("und kommt gleich mit", t.soldiers.get(0).with);
        t.houses.get(0).queue = 1;
        // Folgt ueber Land bis nach Hause
        Treasure.Soldier m = t.soldiers.get(0);
        p.x = Island.x(t.home(p));
        p.y = Island.y(t.home(p)) + 1;
        for (int i = 0; i < 20 * Game.RATE; i++) t.advance(random);
        assertTrue(t.land.kind[Island.cell(m.x, m.y)] >= Island.GRASS);
        // Fremdes Haus neben ihm: greift an, nimmt Beute; eigene Haeuser bleiben stehen
        p.x = m.x;
        p.y = m.y;
        int foe = -1;
        for (int d : new int[] {1, -1, Island.N, -Island.N}) if (t.land.kind[Island.cell(m.x, m.y) + d] >= Island.GRASS) foe = Island.cell(m.x, m.y) + d;
        put(t, Treasure.STORE, 1, foe);
        p.wood = p.stone = 0;
        for (int i = 0; i < 25 * Game.RATE; i++) t.advance(random);
        assertEquals(0, t.count(1, -1));
        assertEquals(1, t.count(0, -1));
        assertEquals(10, p.wood);
        assertEquals(5, p.stone);
        // Der Turm wehrt sich
        put(t, Treasure.TOWER, 1, foe).hp = 100;
        for (int i = 0; i < 10 * Game.RATE; i++) t.advance(random);
        assertEquals(0, t.soldiers.size());
    }

    /** Zwei Trupps in Sichtweite kaempfen, bis einer geschlagen ist; Gleichstarke haben gleiche Aussichten. */
    @Test public void twoSoldiersLootAHouseOnlyOnce() {
        Treasure t = running(2, 2);
        Treasure.Settler p = t.settlers[0];
        int c = meadow(t);
        put(t, Treasure.STORE, 1, c);
        Treasure.House h = t.houses.get(t.houses.size() - 1);
        h.hp = 1;
        p.x = Island.x(c) + 0.5f;
        p.y = Island.y(c);
        for (int i = 0; i < 2; i++) { // schlagen im selben Schritt zu
            Treasure.Soldier m = new Treasure.Soldier();
            m.id = i;
            m.x = p.x;
            m.y = p.y;
            t.soldiers.add(m);
        }
        p.wood = p.stone = 0;
        t.advance(random);
        assertFalse(t.houses.contains(h));
        assertEquals(10, p.wood);
        assertEquals(5, p.stone);
    }

    @Test public void nothingGrowsOnPaths() {
        Treasure t = running(2, 2);
        Treasure.Settler p = t.settlers[0];
        p.wood = p.stone = p.coins = 0;
        List<Integer> felled = new ArrayList<>();
        for (int c = 0; c < t.land.kind.length; c++)
            if (t.land.kind[c] == Island.TREE || t.land.kind[c] == Island.ROCK) {
                t.changed[t.land.index[c] >> 3] |= (byte) (1 << (t.land.index[c] & 7));
                felled.add(c);
            }
        for (int i = 0; i < felled.size(); i += 2) {
            p.x = Island.x(felled.get(i));
            p.y = Island.y(felled.get(i));
            t.apply(0, Treasure.BUILD | Treasure.PATH << Treasure.NUMBER);
        }
        p.x = Island.x(t.home(p));
        p.y = Island.y(t.home(p));
        assertEquals("kostet nichts", 0, p.wood + p.stone + p.coins);
        t = (Treasure) Game.decode(t.encode()); // Wege kommen auf den anderen Geraeten an
        for (int i = 0; i < 4 * 60 * Game.RATE; i++) t.advance(random);
        int grown = 0;
        for (int i = 0; i < felled.size(); i++) {
            assertEquals(i % 2 == 0, t.paths[felled.get(i)]);
            if (i % 2 == 0) assertEquals(Island.GRASS, t.at(felled.get(i)));
            else if (t.at(felled.get(i)) != Island.GRASS) grown++;
        }
        assertTrue("nachgewachsen " + grown, grown > felled.size() / 8);
    }

    private Treasure lasting(int humans, int size) {
        Treasure t = new Treasure();
        t.count(Game.sized(Game.TREASURE, size) | Game.LASTING);
        for (int s = 0; s < humans; s++) t.join(s).id = s + 1;
        t.newRound(random);
        return t;
    }

    @Test public void theLongGameNeedsKeys() {
        Treasure t = lasting(2, 2);
        while (t.phase == Game.COUNTDOWN) t.advance(random);
        t = (Treasure) Game.decode(t.encode());
        assertTrue(t.lasting());
        assertEquals("passt durch die Leitung", Treasure.LONG_LIMIT, t.timer);
        Treasure.Settler p = t.settlers[0], q = t.settlers[1];
        q.keys = 2;
        int c = meadow(t);
        put(t, Treasure.STORE, 1, c);
        t.houses.get(t.houses.size() - 1).hp = 1;
        Treasure.Soldier m = new Treasure.Soldier();
        m.x = p.x = Island.x(c) + 0.5f;
        m.y = p.y = Island.y(c);
        t.soldiers.add(m);
        t.advance(random);
        assertEquals(1, p.keys);
        assertEquals("geraubt", 1, q.keys);
        assertEquals(40, p.coins);
        assertEquals(0, t.effort(p, t.land.chest));
        p.x = Island.x(t.home(p));
        p.y = Island.y(t.home(p)) + 1;
        p.coins = Treasure.KEYS * Treasure.KEY_PRICE;
        for (int i = 0; i < Treasure.KEYS + 1; i++) t.apply(0, Treasure.BUY | Treasure.KEY << Treasure.NUMBER);
        assertEquals(Treasure.KEYS, p.keys);
        assertEquals("einen hatte er schon", Treasure.KEY_PRICE, p.coins);
        assertEquals(Treasure.KEYS, ((Treasure) Game.decode(t.encode())).settlers[0].keys);
        assertEquals(15 * Game.RATE, t.effort(p, t.land.chest));
        Treasure n = running(2, 2); // im normalen Modus gibt es keine
        n.settlers[0].coins = 500;
        n.apply(0, Treasure.BUY | Treasure.KEY << Treasure.NUMBER);
        assertEquals(500, n.settlers[0].coins);
    }

    @Test public void pathsCanBeRemoved() {
        Treasure t = running(1, 2);
        Treasure.Settler p = t.settlers[0];
        int c = meadow(t);
        p.x = Island.x(c);
        p.y = Island.y(c);
        t.apply(0, Treasure.BUILD | Treasure.PATH << Treasure.NUMBER);
        assertTrue(t.paths[c]);
        int houses = t.houses.size();
        t.apply(0, Treasure.BUILD | Treasure.UNPAVE << Treasure.NUMBER);
        assertFalse(t.paths[c]);
        t.apply(0, Treasure.BUILD | Treasure.UNPAVE << Treasure.NUMBER); // ohne Weg geschieht nichts
        assertFalse(t.paths[c]);
        assertEquals(houses, t.houses.size());
        assertTrue("und wieder neu", t.pavable(c));
    }

    @Test public void barracksNeedAStore() {
        Treasure t = running(1, 2);
        assertTrue(t.woodFor(0, Treasure.BARRACKS) > t.room(0) && t.stoneFor(0, Treasure.BARRACKS) > t.room(0));
        put(t, Treasure.STORE, 0, meadow(t));
        assertTrue(t.woodFor(0, Treasure.BARRACKS) <= t.room(0) && t.stoneFor(0, Treasure.BARRACKS) <= t.room(0));
        for (int type = 0; type < Treasure.BARRACKS; type++) assertTrue(Treasure.HOUSE_WOOD[type] <= Treasure.ROOM && Treasure.HOUSE_STONE[type] <= Treasure.ROOM);
    }

    @Test public void thePickCostsLessInTheNormalGame() {
        Treasure n = running(1, 2), l = lasting(1, 2);
        for (int tool = 0; tool < Treasure.TOOLS; tool++)
            for (int level = 0; level <= 3; level++) {
                n.settlers[0].level[tool] = l.settlers[0].level[tool] = level;
                int a = n.price(n.settlers[0], tool), b = l.price(l.settlers[0], tool);
                if (tool == Treasure.PICK && level < 3) assertTrue(a > 0 && a < b);
                else assertEquals(b, a);
            }
    }

    @Test public void afterAnHourTheMostKeysWin() {
        for (int more = 0; more < 2; more++) {
            Treasure t = lasting(2, 2);
            t.settlers[0].keys = 3;
            t.settlers[1].keys = 3 + more;
            int steps = 0;
            for (; t.phase != Game.END; steps++) t.advance(random);
            assertTrue(steps >= Treasure.LONG_LIMIT);
            assertEquals(more == 0 ? -1 : 1, t.winner);
            Treasure u = (Treasure) Game.decode(t.encode());
            assertEquals(t.clock, u.clock);
            assertFalse(u.opened());
        }
    }

    @Test public void theLongGameLastsAndHasRaids() {
        int total = 0, none = 0, fallen = 0;
        for (int g = 0; g < 20; g++) {
            Treasure t = lasting(1, 2 + g % 5);
            t.settlers[0].bot = true;
            while (t.phase != Game.END) {
                int before = t.houses.size();
                t.advance(random);
                fallen += Math.max(0, before - t.houses.size());
            }
            total += t.clock;
            if (t.winner < 0) none++;
        }
        System.out.println("Langzeit: im Schnitt " + total / 20 / Game.RATE + " s, ohne Sieger " + none + ", zerstörte Häuser " + fallen);
        assertTrue(none <= 4 && total / 20 > 15 * 60 * Game.RATE && fallen > 20);
    }

    @Test public void oneMarketSellsAllThatDoesNotFit() {
        Treasure t = running(2, 2);
        Treasure.Settler p = t.settlers[0];
        int c = meadow(t);
        put(t, Treasure.LUMBER, 0, c); // so liegt gleich nebenan Wiese
        p.wood = t.room(0) - 1;
        p.coins = 0;
        for (int i = 0; i < 2; i++) { // ohne Markt geht der Rest verloren, mit ihm wird er zu Geld
            int cell = face(t, p, Island.TREE);
            for (int k = 0; k < 40 && t.at(cell) == Island.TREE; k++) t.apply(0, Treasure.WORK);
            assertEquals(t.room(0), p.wood);
            assertEquals(3 * i, p.coins);
            put(t, Treasure.MARKET, 0, c);
        }
        t.houses.remove(t.houses.size() - 1);
        int before = t.houses.size();
        p.x = Island.x(t.home(p)) + 3;
        p.y = Island.y(t.home(p));
        for (int i = 0; i < 32 && t.spot(p) < 0; i++) p.face = i;
        assertTrue(t.spot(p) >= 0);
        p.wood = p.stone = 40;
        t.apply(0, Treasure.BUILD | Treasure.MARKET << Treasure.NUMBER);
        assertEquals("nur einer", before, t.houses.size());
        assertEquals(40, p.wood);
    }

    @Test public void foreignSoldiersInterruptTheOpening() {
        Treasure t = running(2, 2);
        Treasure.Settler p = t.settlers[0];
        p.x = Island.x(t.land.chest) + 1.2f;
        p.y = Island.y(t.land.chest);
        for (int i = 0; i < 4 * Game.RATE; i++) t.apply(0, Treasure.WORK);
        assertTrue(p.work > 100);
        Treasure.Soldier m = new Treasure.Soldier();
        m.x = p.x + 2;
        m.y = p.y;
        t.soldiers.add(m); // der eigene stoert nicht
        t.apply(0, Treasure.WORK);
        assertTrue(p.work > 100);
        m.owner = 1;
        for (int i = 0; i < 6 * Game.RATE; i++) t.apply(0, Treasure.WORK);
        assertEquals(0, p.work);
        assertEquals(-1, t.winner);
        t.soldiers.clear();
        for (int i = 0; i < 4 * Game.RATE; i++) t.apply(0, Treasure.WORK);
        assertEquals("von vorn", -1, t.winner);
        for (int i = 0; i < Game.RATE + 1; i++) t.apply(0, Treasure.WORK);
        assertEquals(0, t.winner);
    }

    /** Eine Siedlung mit Kaserne, viel Geld und der Figur daneben. */
    private Treasure garrison() {
        Treasure t = running(2, 2);
        t.settlers[1].left = true; // stoert sonst
        int c = meadow(t);
        put(t, Treasure.BARRACKS, 0, c);
        t.settlers[0].x = Island.x(c) + 1;
        t.settlers[0].y = Island.y(c);
        t.settlers[0].coins = 1000;
        return t;
    }

    private void seconds(Treasure t, int n) { for (int i = 0; i < n * Game.RATE; i++) t.advance(random); }

    @Test public void fiveFollowAndTheRestWaitsInTheBarracks() {
        Treasure t = garrison();
        for (int i = 0; i < 7; i++) t.apply(0, Treasure.TRAIN);
        assertEquals("fuenf je Art", 5, t.troop(0));
        for (int i = 0; i < 7; i++) t.apply(0, Treasure.TRAIN | Treasure.ARCHER << Treasure.NUMBER);
        assertEquals(10, t.troop(0));
        assertEquals(1000 - 10 * Treasure.SOLDIER, t.settlers[0].coins);
        assertEquals(10, ((Treasure) Game.decode(t.encode())).troop(0));
        seconds(t, 26);
        assertEquals("die ersten fuenf kommen mit", 5, t.squad(0, Treasure.SWORDSMAN, true));
        seconds(t, 30);
        assertEquals(1, t.houses.get(0).queue);
        assertEquals(5, t.squad(0, Treasure.SWORDSMAN, true));
        assertEquals("die uebrigen bleiben", 5, t.squad(0, Treasure.ARCHER, false));
        for (Treasure.Soldier m : t.soldiers) assertEquals(!m.with, m.housed);
        // Einen Bogenschuetzen statt eines Schwertkaempfers
        t.soldiers.get(2).hp = 4;
        t.apply(0, Treasure.TRAIN | (Treasure.MORE + Treasure.ARCHER) << Treasure.NUMBER);
        assertEquals(4, t.squad(0, Treasure.SWORDSMAN, true));
        assertEquals(1, t.squad(0, Treasure.ARCHER, true));
        assertFalse("der Verletzte geht", t.soldiers.get(2).with);
        seconds(t, 16);
        assertEquals("erholt", Treasure.BRAVE, t.soldiers.get(2).hp);
        assertEquals("und die Mischung bleibt", 4, t.squad(0, Treasure.SWORDSMAN, true));
        // Faellt der Bogenschuetze, rueckt wieder einer nach
        t.soldiers.removeIf(m -> m.with && m.kind == Treasure.ARCHER);
        seconds(t, 1);
        assertEquals(1, t.squad(0, Treasure.ARCHER, true));
        assertEquals(4, t.squad(0, Treasure.SWORDSMAN, true));
        // Verletzte heimschicken: Gesunde springen ein
        for (Treasure.Soldier m : t.soldiers) if (m.with) m.hp = 3;
        t.apply(0, Treasure.TRAIN | Treasure.HEAL << Treasure.NUMBER);
        assertEquals(0, t.squad(0, 0, true) + t.squad(0, 1, true));
        seconds(t, 3);
        assertEquals(4, t.squad(0, 0, true) + t.squad(0, 1, true));
        seconds(t, 20);
        assertEquals(5, t.squad(0, 0, true) + t.squad(0, 1, true));
    }

    @Test public void everyBarracksAddsSoldiersAndSharesTheReserve() {
        Treasure t = garrison();
        Treasure.Settler p = t.settlers[0];
        int first = t.houses.get(0).cell, second = -1;
        for (int c = 0; c < t.land.kind.length && second < 0; c++)
            if (Island.far(c, first) > 3 && Island.far(c, first) < 7 && t.buildable(c) && t.clear(Island.x(c), Island.y(c), Island.x(first), Island.y(first))) second = c;
        assertTrue(second >= 0);
        assertEquals(5, t.most(0));
        assertEquals(5, t.escort(0));
        put(t, Treasure.BARRACKS, 0, second);
        assertEquals(10, t.most(0));
        assertEquals(7, t.escort(0));
        for (int i = 0; i < 25; i++) t.apply(0, Treasure.TRAIN | i % 2 << Treasure.NUMBER); // steht nur bei der ersten
        assertEquals("ihre Warteschlange ist voll", 10, t.troop(0));
        seconds(t, 60);
        p.coins = 1000;
        for (int i = 0; i < 25; i++) t.apply(0, Treasure.TRAIN | i % 2 << Treasure.NUMBER);
        seconds(t, 80);
        assertEquals(20, t.troop(0));
        assertEquals("sieben laufen mit", 7, t.squad(0, 0, true) + t.squad(0, 1, true));
        int[] crew = new int[2];
        for (Treasure.Soldier m : t.soldiers) if (!m.with) {
            assertTrue(m.housed);
            crew[Math.hypot(m.x - Island.x(first), m.y - Island.y(first)) < 1 ? 0 : 1]++;
        }
        assertEquals("gleichmaessig verteilt", 1, Math.abs(crew[0] - crew[1]));
        // Faellt eine Kaserne, gehen zwei zurueck, und alle Wartenden sammeln sich in der anderen
        t.houses.removeIf(h -> h.type == Treasure.BARRACKS && h.cell != first);
        seconds(t, 15);
        assertEquals(5, t.squad(0, 0, true) + t.squad(0, 1, true));
        for (Treasure.Soldier m : t.soldiers) if (!m.with) assertTrue(Math.hypot(m.x - Island.x(first), m.y - Island.y(first)) < 1);
        for (int i = 0; i < Treasure.CAMPS; i++) assertFalse(t.enough(1, Treasure.BARRACKS));
        while (t.count(0, Treasure.BARRACKS) < Treasure.CAMPS) put(t, Treasure.BARRACKS, 0, second);
        assertTrue(t.enough(0, Treasure.BARRACKS));
        assertEquals(11, t.escort(0));
        assertEquals(20, t.most(0));
    }

    @Test public void reservesComeOnlyWhenTheWayIsClear() {
        Treasure t = garrison();
        Treasure.Settler p = t.settlers[0];
        t.apply(0, Treasure.TRAIN);
        int c = t.houses.get(0).cell, one = t.home(p), two = t.home(t.settlers[1]), far = Island.far(c, one) > Island.far(c, two) ? one : two;
        p.x = Island.x(far); // jenseits des Flusses
        p.y = Island.y(far);
        seconds(t, 10);
        assertEquals("kein Weg", 1, t.squad(0, Treasure.SWORDSMAN, false));
        for (int w = 0; w < t.land.kind.length; w++) if (t.land.kind[w] == Island.WATER) t.changed[t.land.index[w] >> 3] |= (byte) (1 << (t.land.index[w] & 7));
        seconds(t, 40);
        assertEquals(1, t.squad(0, Treasure.SWORDSMAN, true));
        assertTrue(Math.hypot(t.soldiers.get(0).x - p.x, t.soldiers.get(0).y - p.y) < 3);
    }

    /** Wer gewinnt, fuenf gegen fuenf aus einiger Entfernung? Liefert die Ueberlebenden beider Seiten. */
    private int[] duel(int a, int b) {
        Treasure t = running(2, 2);
        int c = meadow(t);
        for (int i = 0; i < 10; i++) {
            Treasure.Soldier m = new Treasure.Soldier();
            m.id = i;
            m.owner = i % 2;
            m.kind = i % 2 == 0 ? a : b;
            m.x = t.settlers[i % 2].x = Island.x(c) + (i % 2 == 0 ? 0 : 1);
            m.y = t.settlers[i % 2].y = Island.y(c);
            t.soldiers.add(m);
        }
        for (int i = 0; i < 60 * Game.RATE && t.troop(0) > 0 && t.troop(1) > 0; i++) t.advance(random);
        return new int[] {t.troop(0), t.troop(1)};
    }

    @Test public void archersBeatSwordsmenButNotHouses() {
        int swords = 0, bows = 0;
        for (int g = 0; g < 30; g++) {
            int[] left = duel(Treasure.SWORDSMAN, Treasure.ARCHER);
            swords += left[0];
            bows += left[1];
        }
        System.out.println("Schwerter gegen Bogen, selbst Mann an Mann: " + swords + " zu " + bows);
        assertTrue(bows > 3 * 30 && swords < 10);
        int[] time = new int[2];
        for (int kind = 0; kind < 2; kind++) {
            Treasure t = running(2, 2);
            int c = meadow(t);
            put(t, Treasure.STORE, 1, c);
            Treasure.Soldier m = new Treasure.Soldier();
            m.kind = kind;
            m.x = t.settlers[0].x = Island.x(c) + 1;
            m.y = t.settlers[0].y = Island.y(c);
            t.soldiers.add(m);
            while (t.count(1, -1) > 0 && time[kind] < 400 * Game.RATE) {
                t.advance(random);
                time[kind]++;
            }
        }
        assertTrue(time[0] + " " + time[1], time[1] > 4 * time[0]);
    }

    @Test public void soldiersFightSoldiers() {
        int[] wins = new int[3];
        for (int g = 0; g < 200; g++) {
            Treasure t = running(2, 2);
            Treasure.Settler p = t.settlers[0], q = t.settlers[1];
            double gap = 2 + g % 5, a = random.nextDouble() * 2 * Math.PI;
            p.x = Island.x(t.home(p));
            p.y = Island.y(t.home(p));
            q.x = p.x + (float) (Math.cos(a) * gap);
            q.y = p.y + (float) (Math.sin(a) * gap);
            if (t.land.kind[Island.cell(q.x, q.y)] < Island.GRASS) continue;
            int[] way = Digger.path(t, p, Island.cell(q.x, q.y), -1, 0);
            if (way == null || way.length > 14) continue; // Fluss dazwischen
            for (int i = 0; i < 6; i++) {
                Treasure.Soldier m = new Treasure.Soldier();
                m.id = i;
                m.owner = i % 2;
                m.x = t.settlers[i % 2].x;
                m.y = t.settlers[i % 2].y;
                t.soldiers.add(m);
            }
            for (int i = 0; i < 40 * Game.RATE && t.troop(0) > 0 && t.troop(1) > 0; i++) t.advance(random);
            assertTrue("Abstand " + gap + ": " + t.troop(0) + " gegen " + t.troop(1), t.troop(0) == 0 || t.troop(1) == 0);
            wins[t.troop(0) > 0 ? 0 : t.troop(1) > 0 ? 1 : 2]++;
        }
        System.out.println("Gefechte: " + java.util.Arrays.toString(wins));
        assertTrue(Math.abs(wins[0] - wins[1]) < 45);
    }

    /** Fluss dazwischen: erst ueber eine Bruecke kommen sie zusammen. */
    @Test public void soldiersUseABridgeToReachTheEnemy() {
        int tried = 0;
        for (int g = 0; g < 200 && tried < 15; g++) {
            Treasure t = running(2, 2);
            int left = -1;
            for (int c = Island.N; c < t.land.kind.length - Island.N - 4 && left < 0; c++)
                if (t.open(c) && t.land.kind[c + 1] == Island.WATER && t.land.kind[c + 2] == Island.WATER && t.open(c + 3) && c % Island.N < Island.N - 4) left = c;
            if (left < 0) continue;
            t.settlers[0].x = Island.x(left);
            t.settlers[0].y = Island.y(left);
            if (Digger.path(t, t.settlers[0], left + 3, -1, 0) != null) continue; // geht auch aussen herum
            tried++;
            for (int i = 0; i < 2; i++) {
                Treasure.Soldier m = new Treasure.Soldier();
                m.id = i;
                m.owner = i;
                m.x = t.settlers[i].x = Island.x(left + 3 * i);
                m.y = t.settlers[i].y = Island.y(left);
                t.soldiers.add(m);
            }
            for (int i = 0; i < 200; i++) t.advance(random);
            assertEquals(2, t.soldiers.size());
            for (int c = left + 1; c < left + 3; c++) t.changed[t.land.index[c] >> 3] |= (byte) (1 << (t.land.index[c] & 7));
            for (int i = 0; i < 25 * Game.RATE; i++) t.advance(random);
            assertTrue(t.soldiers.size() < 2);
        }
        assertTrue(tried > 5);
    }

    @Test public void soldiersCrossBridgesButNotWater() {
        for (int g = 0; g < 20; g++) {
            Treasure t = running(1, 2);
            Treasure.Settler p = t.settlers[0];
            Treasure.Soldier m = new Treasure.Soldier();
            m.x = Island.x(t.home(p));
            m.y = Island.y(t.home(p));
            t.soldiers.add(m);
            t.settlers[1].left = true;
            p.x = Island.x(t.home(t.settlers[1]));
            p.y = Island.y(t.home(t.settlers[1]));
            for (int i = 0; i < 300; i++) {
                t.advance(random);
                assertTrue(t.land.kind[Island.cell(m.x, m.y)] >= Island.GRASS);
            }
            assertTrue("kommt nicht hinueber", Math.hypot(m.x - p.x, m.y - p.y) > 8);
            for (int c = 0; c < t.land.kind.length; c++) if (t.land.kind[c] == Island.WATER) t.changed[t.land.index[c] >> 3] |= (byte) (1 << (t.land.index[c] & 7));
            for (int i = 0; i < 40 * Game.RATE; i++) t.advance(random);
            assertTrue("ueber die Bruecken schon", Math.hypot(m.x - p.x, m.y - p.y) < 3);
        }
    }

    @Test public void fellingDoesNotRunOnIntoABridge() {
        Treasure t = running(1, 4);
        Treasure.Settler p = t.settlers[0];
        int tried = 0;
        for (int c = Island.N; c < t.land.kind.length - Island.N; c++) {
            if (t.land.kind[c] != Island.TREE || !t.open(c - 1) || t.at(c + 1) != Island.WATER || t.at(c - 1 - Island.N) > Island.GRASS || t.at(c - 1 + Island.N) > Island.GRASS) continue;
            p.x = Island.x(c) - 0.8f;
            p.y = Island.y(c);
            p.face = 0;
            p.wood = p.stone = 30;
            for (int i = 0; i < 40; i++) t.apply(0, Treasure.WORK);
            assertEquals(Island.GRASS, t.at(c));
            p.x = Island.x(c);
            for (int i = 0; i < 60; i++) t.apply(0, Treasure.WORK);
            assertFalse("Taste nie losgelassen", t.open(c + 1));
            t.apply(0, 0);
            for (int i = 0; i < 31; i++) t.apply(0, Treasure.WORK);
            assertTrue("neu gedrueckt", t.open(c + 1));
            tried++;
        }
        assertTrue("" + tried, tried > 0);
    }

    /** Ueberall am Ufer, auch schraeg, in den Ecken und auf der Bruecke, muss die Bruecke angeboten werden. */
    @Test public void bridgeIsOfferedAllAlongTheBank() {
        Treasure t = running(1, 4);
        Treasure.Settler p = t.settlers[0];
        int tried = 0, old = 0;
        int[] step = {1, Island.N, -1, -Island.N};
        for (int bridges = 0; bridges < 2; bridges++) {
            for (int c = 0; c < t.land.kind.length; c++) {
                if (!t.open(c)) continue;
                for (int d = 0; d < 4; d++) {
                    if (t.at(c + step[d]) != Island.WATER || t.open(c + step[d])) continue;
                    for (float side = -0.45f; side < 0.5f; side += 0.15f) for (float back = -0.45f; back < 0.25f; back += 0.1f) for (int turn = -15; turn <= 16; turn++) {
                        double a = d * Math.PI / 2;
                        p.x = Island.x(c) + (float) (Math.cos(a) * back - Math.sin(a) * side);
                        p.y = Island.y(c) + (float) (Math.sin(a) * back + Math.cos(a) * side);
                        p.face = Math.floorMod(d * 8 + turn, 32);
                        int cell = t.reach(p);
                        assertTrue("nichts angeboten", cell >= 0);
                        if (turn == 0) assertEquals(c + step[d], cell);
                        tried++;
                        if (t.open(t.front(p))) old++; // hier zeigte die fruehere Fassung keine Bruecke
                    }
                }
            }
            for (int c = 0; c < t.land.kind.length; c++) if (t.land.kind[c] == Island.WATER && (c % Island.N + c / Island.N) % 2 == 0) t.changed[t.land.index[c] >> 3] |= (byte) (1 << (t.land.index[c] & 7));
        }
        System.out.println("Ufer: " + tried + " Stellungen, frueher ohne Vorschau " + old);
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
        assertEquals(40, p.coins);
        t.apply(0, Treasure.BUY | Treasure.PICK << Treasure.NUMBER);
        assertEquals("zu teuer", 1, p.level[Treasure.PICK]);
        face(t, p, Island.TREE);
        t.apply(0, Treasure.SELL);
        t.apply(0, Treasure.BUY);
        assertEquals("zu weit weg", 40, p.coins);
    }

    @Test public void graniteNeedsAGoodPickAndTheChestWins() {
        Treasure t = running(2, 2);
        Treasure.Settler p = t.settlers[0];
        int granite = -1;
        for (int c = 0; c < t.land.kind.length && granite < 0; c++) if (t.at(c) == Island.GRANITE && t.open(c - 1)) granite = c;
        p.x = Island.x(granite - 1);
        p.y = Island.y(granite);
        p.face = 0;
        p.level[Treasure.PICK] = 1;
        work(t, 400);
        assertFalse(t.open(granite));
        p.level[Treasure.PICK] = 2;
        work(t, 100);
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
                assertTrue("" + data.length, data.length < 1200);
                Game u = Game.decode(data);
                assertNotNull(u);
                assertArrayEquals(data, u.encode());
                byte[] broken = data.clone();
                for (int k = 0; k < 5; k++) broken[random.nextInt(broken.length)] ^= (byte) (1 << random.nextInt(8));
                Game.decode(broken); // darf nicht abstuerzen
                Game.decode(java.util.Arrays.copyOf(data, random.nextInt(data.length)));
            }
        }
        // Drei volle Siedlungen passen in ein Paket; voller geht es auch, dann teilt das Netz es auf
        Treasure t = game(6, 6);
        for (int i = 0; i < 6 * Treasure.MOST; i++) {
            Treasure.House h = new Treasure.House();
            h.owner = i % 6;
            h.cell = Island.N * Island.N - 1 - i;
            h.type = i % Treasure.HOUSES;
            h.hp = 1 + i % Treasure.WALLS;
            h.clock = i % 128;
            if (h.type == Treasure.BARRACKS) h.queue = 1024 + i;
            t.houses.add(h);
            if (i == 3 * Treasure.MOST) assertTrue("" + t.encode().length, t.encode().length + Packet.HEADER + 28 <= 1500); // mit IP- und UDP-Kopf
        }
        java.util.Arrays.fill(t.paths, true);
        for (int i = 0; i < 240; i++) {
            Treasure.Soldier m = new Treasure.Soldier();
            m.id = i;
            m.owner = i % 6;
            m.kind = i / 6 % 2;
            m.with = i % 4 > 0;
            t.soldiers.add(m);
        }
        Treasure u = (Treasure) Game.decode(t.encode());
        assertNotNull(u);
        assertEquals(6 * Treasure.MOST, u.houses.size());
        for (int i = 0; i < u.houses.size(); i++) {
            Treasure.House a = t.houses.get(i), b = u.houses.get(i);
            assertEquals(a.queue, b.queue);
            assertArrayEquals(new int[] {a.type, a.owner, a.cell, a.hp, a.clock}, new int[] {b.type, b.owner, b.cell, b.hp, b.clock});
        }
        System.out.println("Voll bebaute Insel: " + t.encode().length + " Byte");
        assertArrayEquals(t.paths, u.paths);
        for (int i = 0; i < t.soldiers.size(); i++) {
            assertEquals(t.soldiers.get(i).kind, u.soldiers.get(i).kind);
            assertEquals(t.soldiers.get(i).with, u.soldiers.get(i).with);
        }
        assertTrue("" + t.encode().length, t.encode().length < 4096 - Packet.HEADER);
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
