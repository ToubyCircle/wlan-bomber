package de.wlanbomber;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class SeaTest {
    private final Random random = new Random(5);

    /** Zwei gegeneinander: Platz 0 links in Blau, Platz 1 rechts in Rot, beide mitten auf dem Meer, 30 auseinander. */
    private Sea duel(int mine, int other) {
        Sea w = new Sea();
        w.size = 2;
        for (int s = 0; s < 2; s++) w.join(s).id = s + 1;
        w.newRound(random);
        if (w.ships[0].side == 1) {
            w.ships[0].side = 0;
            w.ships[1].side = 1;
        }
        w.apply(0, mine + 1 << Sea.CHOOSE);
        w.apply(1, other + 1 << Sea.CHOOSE);
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        for (Sea.Ship p : w.ships) if (p != null) p.safe = p.item = p.item2 = p.item3 = 0;
        w.ships[0].x = 100;
        w.ships[1].x = 130;
        w.ships[1].dir = -1;
        return w;
    }

    private void step(Sea w, int times, int mine, int other) {
        for (int i = 0; i < times; i++) {
            w.apply(0, mine);
            w.apply(1, other);
            w.advance(random);
        }
    }

    @Test public void shipsAreChosenBeforeTheStart() {
        Sea w = new Sea();
        w.size = 4;
        for (int s = 0; s < 2; s++) w.join(s).id = s + 1;
        w.newRound(random);
        int blue = 0, all = 0;
        for (Sea.Ship p : w.ships) if (p != null) {
            all++;
            if (p.side == 0) blue++;
        }
        assertEquals(4, all);
        assertEquals(2, blue);
        assertFalse(w.mates(0, 1) && w.mates(1, 0) && w.ships[0].side != w.ships[1].side);
        w.apply(0, Sea.SUB + 1 << Sea.CHOOSE);
        assertEquals(Sea.SUB, w.ships[0].type);
        for (int i = 0; i < 100; i++) w.advance(random);
        assertEquals("einer waehlt noch", Game.COUNTDOWN, w.phase);
        w.apply(1, Sea.BATTLESHIP + 1 << Sea.CHOOSE);
        w.apply(0, Sea.deal(Sea.MINES));
        w.apply(0, Sea.deal(Sea.RADAR));
        w.apply(1, Sea.deal(Sea.SMOKE));
        assertEquals("vor dem Start frei und aenderbar", Sea.RADAR, w.ships[0].item);
        for (int i = 0; i < 3 * Game.RATE + 1; i++) w.advance(random);
        assertEquals("alle haben gewaehlt", Game.PLAY, w.phase);
        assertEquals(Sea.HULL[Sea.BATTLESHIP], w.ships[1].hp);
        w.ships[0].x = w.width() / 2;
        w.apply(0, Sea.DESTROYER + 1 << Sea.CHOOSE);
        assertEquals("unterwegs wechselt man nicht", Sea.SUB, w.ships[0].type);
    }

    @Test public void theDestroyerIsFasterThanTheBattleship() {
        Sea w = duel(Sea.BATTLESHIP, Sea.DESTROYER);
        step(w, 250, Sea.steer(-1, 0, 0), Sea.steer(1, 0, 0));
        assertTrue(100 - w.ships[0].x < 0.8f * (w.ships[1].x - 130));
        step(w, 6000, Sea.steer(1, 0, 0), Sea.steer(1, 0, 0));
        assertTrue("nicht in die Basis hinein", w.ships[1].x <= w.home(1) - Sea.FORT);
    }

    @Test public void onlySubmarinesDiveAndAirRunsOut() {
        Sea w = duel(Sea.SUB, Sea.DESTROYER);
        int down = Sea.steer(0, 1, 0);
        step(w, 250, down, down);
        assertEquals(0, w.ships[1].y, 0);
        assertTrue("" + w.ships[0].y, w.ships[0].y > Sea.HIDDEN);
        w.ships[1].x = 200;
        int ticks = 0;
        for (; !w.ships[0].gasp; ticks++) {
            step(w, 1, down, 0);
            assertTrue(ticks < Sea.AIR);
        }
        for (int i = 0; w.ships[0].y > 0; i++) {
            step(w, 1, down, 0);
            assertTrue("muss auftauchen", i < 400);
        }
        assertFalse(w.ships[0].gasp);
        int had = w.ships[0].air;
        step(w, 30, 0, 0);
        assertTrue("oben gibt es Luft", w.ships[0].air > had);
    }

    @Test public void deepSubmarinesAreHiddenFromShipsButNotFromSubmarinesNearby() {
        Sea w = duel(Sea.SUB, Sea.BATTLESHIP);
        Sea.Ship sub = w.ships[0], foe = w.ships[1];
        assertTrue("oben sieht man es", w.sees(1, 0));
        sub.y = 5;
        assertFalse("getaucht und fern", w.sees(1, 0));
        foe.x = 110;
        assertTrue("halb getaucht und nah", w.sees(1, 0));
        sub.y = 10;
        assertFalse("tief", w.sees(1, 0));
        assertTrue("das eigene Team immer", w.sees(0, 0));
        w.apply(1, Sea.deal(Sea.PINGS));
        assertFalse("ein Ping verraet nur die Stelle", w.sees(1, 0));
        Sea.Echo e = null;
        for (Sea.Echo k : w.echoes) if (k.team == 1 && k.kind == Sea.SUB) e = k;
        assertNotNull(e);
        assertEquals(sub.x, e.x, 0);
        assertEquals(10, e.y, 0);
        boolean warned = false;
        for (Sea.Echo k : w.echoes) warned |= k.team == 0 && k.kind == Sea.BATTLESHIP + 4 && k.x == foe.x;
        assertTrue("und auch den, der gepingt hat", warned);
        int many = w.echoes.size();
        w.apply(1, Sea.deal(Sea.PINGS));
        assertEquals("laedt lange", many, w.echoes.size());
        assertEquals(Sea.CHARGING, foe.sonar);
        foe.type = Sea.SUB;
        foe.x = 130;
        foe.y = 0;
        assertFalse("U-Boot, aber andere Tiefe", w.sees(1, 0));
        foe.y = 11;
        assertTrue("U-Boot auf aehnlicher Tiefe", w.sees(1, 0));
        foe.type = Sea.BATTLESHIP;
        foe.y = 0;
        w.apply(0, Sea.TORPEDO);
        assertTrue("wer schiesst, verraet sich", w.sees(1, 0));
    }

    @Test public void torpedoesHitShipsAndTellWhatTheyDo() {
        Sea w = duel(Sea.SUB, Sea.BATTLESHIP);
        step(w, 1, Sea.TORPEDO, 0);
        assertEquals(1, w.torpedoes.size());
        step(w, 225, 0, 0);
        assertEquals(0, w.torpedoes.size());
        assertEquals(Sea.HULL[Sea.BATTLESHIP] - 34, w.ships[1].hp);
        w = duel(Sea.SUB, Sea.SUB);
        w.ships[0].y = w.ships[1].y = 10;
        step(w, 1, Sea.TORPEDO, 0);
        step(w, 225, 0, 0);
        assertEquals(Sea.HULL[Sea.SUB] - 12, w.ships[1].hp);
        w = duel(Sea.SUB, Sea.SUB);
        w.ships[0].y = 2;
        w.ships[1].y = 14; // darunter hindurch
        step(w, 1, Sea.TORPEDO, 0);
        step(w, 225, 0, 0);
        assertEquals(Sea.HULL[Sea.SUB], w.ships[1].hp);
    }

    @Test public void submarinesHaveTwoTubes() {
        Sea w = duel(Sea.SUB, Sea.BATTLESHIP);
        w.ships[1].x = 280;
        assertEquals(2, w.ships[0].loaded());
        step(w, 1, Sea.TORPEDO, 0);
        assertEquals(1, w.torpedoes.size());
        step(w, 20, Sea.TORPEDO, 0);
        assertEquals("gehalten: der zweite folgt kurz darauf", 2, w.torpedoes.size());
        assertEquals(0, w.ships[0].loaded());
        step(w, 200, Sea.TORPEDO, 0);
        assertEquals(2, w.torpedoes.size());
        step(w, 150, 0, 0);
        assertEquals("eines ist nachgeladen", 1, w.ships[0].loaded());
        w = duel(Sea.DESTROYER, Sea.BATTLESHIP);
        step(w, 1, Sea.TORPEDO, 0);
        assertEquals(0, w.ships[0].loaded());
    }

    @Test public void battleshipShellsHurtBasesAndDestroyersMost() {
        Sea w = duel(Sea.BATTLESHIP, Sea.DESTROYER);
        step(w, 1, Sea.FIRE | Sea.ALL, 0);
        assertEquals(3, w.shells.size());
        assertArrayEquals("Nachladen passt ins Paket", w.ships[0].guns, ((Sea) Game.decode(w.encode())).ships[0].guns);
        step(w, 150, 0, 0);
        assertTrue("" + w.ships[1].hp, w.ships[1].hp <= Sea.HULL[Sea.DESTROYER] - 14);
        w.ships[1].x = 40;
        w.ships[0].x = w.home(1) - 50;
        java.util.Arrays.fill(w.ships[0].guns, 0);
        w.shells.clear();
        step(w, 1, Sea.FIRE | Sea.ALL, 0);
        step(w, 200, 0, 0);
        assertEquals("drei Granaten", w.full - 12, w.base[1]);
        w = duel(Sea.DESTROYER, Sea.DESTROYER);
        w.ships[1].x = 40;
        w.ships[0].x = w.home(1) - 36;
        step(w, 1, Sea.FIRE, 0);
        step(w, 150, 0, 0);
        assertEquals(w.full - 1, w.base[1]);
    }

    @Test public void aimingByHandHitsThatSpot() {
        Sea w = duel(Sea.BATTLESHIP, Sea.DESTROYER);
        step(w, 1, Sea.FIRE | Sea.steer(0, 0, -64), 0);
        float want = w.ships[0].x - 64 * Sea.RANGE[Sea.BATTLESHIP] / 127;
        for (int i = 0; i < 300 && !w.shells.isEmpty(); i++) step(w, 1, 0, 0);
        boolean near = false;
        for (Sea.Blast b : w.blasts) near |= Math.abs(b.x - want) < 6;
        assertTrue(near);
        assertEquals(Sea.HULL[Sea.DESTROYER], w.ships[1].hp);
    }

    @Test public void depthChargesReachOnlySubmarines() {
        Sea w = duel(Sea.DESTROYER, Sea.SUB);
        w.ships[1].x = 100;
        w.ships[1].y = 10;
        step(w, 1, Sea.CHARGE, 0);
        assertEquals(2, w.charges.size());
        step(w, 225, 0, 0);
        assertTrue(w.ships[1].hp < Sea.HULL[Sea.SUB]);
        assertEquals("sich selbst nicht", Sea.HULL[Sea.DESTROYER], w.ships[0].hp);
        w = duel(Sea.DESTROYER, Sea.BATTLESHIP);
        w.ships[1].x = 100;
        step(w, 1, Sea.CHARGE, 0);
        step(w, 300, 0, 0);
        assertEquals(Sea.HULL[Sea.BATTLESHIP], w.ships[1].hp);
    }

    @Test public void sunkShipsReturnToTheirBaseAndLaterIfABattleshipBlocksIt() {
        for (int blocked = 0; blocked < 2; blocked++) {
            Sea w = duel(Sea.SUB, Sea.BATTLESHIP);
            w.ships[1].x = 105;
            w.ships[0].hp = 1;
            w.battery[0] = 100;
            step(w, 1, 0, Sea.FIRE);
            for (int i = 0; w.ships[0].down == 0; i++) {
                step(w, 1, 0, 0);
                assertTrue(i < 200);
            }
            assertEquals("das kostet die Basis Kraft", w.full - Sea.LOSS, w.base[0]);
            assertEquals(1, w.ships[1].downs);
            assertEquals(Sea.BOUNTY, w.ships[1].coins);
            w.shells.clear();
            w.ships[1].x = blocked == 1 ? w.home(0) + 50 : 150;
            w.apply(0, Sea.DESTROYER + 1 << Sea.CHOOSE);
            int ticks = 0;
            for (; w.ships[0].down > 0; ticks++) step(w, 1, 0, 0);
            assertEquals(Sea.PAUSE + blocked * Sea.BLOCKADE, ticks, 3);
            assertEquals(Sea.DESTROYER, w.ships[0].type);
            assertEquals(Sea.HULL[Sea.DESTROYER], w.ships[0].hp);
            assertTrue(Math.abs(w.ships[0].x - w.home(0)) < 30);
        }
    }

    @Test public void itemsDoWhatTheyPromise() {
        Sea w = duel(Sea.DESTROYER, Sea.BATTLESHIP);
        Sea.Ship me = w.ships[0], foe = w.ships[1];
        me.item = Sea.SMOKE;
        assertTrue(w.sees(1, 0));
        step(w, 1, Sea.USE, 0);
        assertEquals(0, me.item);
        assertFalse("im Nebel", w.sees(1, 0));
        foe.x = 230;
        assertFalse(w.charted(0, 1));
        me.item = Sea.RADAR;
        step(w, 1, Sea.USE, 0);
        assertTrue("Radarkarte", w.charted(0, 1));
        me.item = Sea.ARMOR;
        step(w, 1, Sea.USE, 0);
        assertEquals("immer nur eines auf einmal", Sea.ARMOR, me.item);
        me.item = Sea.MINES;
        me.item2 = Sea.REPAIR;
        step(w, 1, Sea.USE, 0);
        assertEquals(3, w.mines.size());
        assertEquals("das zweite rueckt nach", Sea.REPAIR, me.item);
        step(w, 5, 0, 0);
        assertEquals("eigene Minen tun nichts", Sea.HULL[Sea.DESTROYER], me.hp);
        foe.x = 100;
        foe.armor = 100;
        step(w, 1, 0, 0);
        assertEquals("gepanzert", Sea.HULL[Sea.BATTLESHIP] - 45, foe.hp);
        foe.type = Sea.SUB;
        foe.hp = 15;
        foe.y = 8;
        foe.x = 60;
        foe.armor = 0;
        me.item = Sea.PLANE;
        step(w, 1, Sea.USE, 0);
        step(w, 300, 0, 0);
        assertTrue("Flugzeug trifft U-Boot", foe.hp < 15);
    }

    @Test public void rigsAreTakenRepairShipsAndWearDownTheOtherBase() {
        Sea w = duel(Sea.DESTROYER, Sea.BATTLESHIP);
        Sea.Ship me = w.ships[0], foe = w.ships[1];
        me.x = w.rig(0);
        foe.x = w.rig(0) + 5;
        me.safe = foe.safe = 100000;
        step(w, 150, 0, 0);
        assertEquals("umkaempft", 0, w.seized[0]);
        foe.x = 290;
        step(w, Sea.SEIZE - 1, 0, 0);
        assertEquals(-1, w.holder[0]);
        step(w, 1, 0, 0);
        assertEquals(0, w.holder[0]);
        assertEquals(1, w.lead(0));
        int had = w.base[1];
        me.hp = 10;
        step(w, 45 * Game.RATE, 0, 0);
        assertTrue("repariert", me.hp > 30);
        assertTrue(w.base[1] < had);
        assertEquals(w.full, w.base[0]);
        me.x = 200;
        foe.x = w.rig(0);
        step(w, Sea.SEIZE, 0, 0);
        assertEquals("zuerst neutral", -1, w.holder[0]);
        step(w, Sea.SEIZE, 0, 0);
        assertEquals(1, w.holder[0]);
    }

    @Test public void fastSubmarinesAreHeard() {
        Sea w = duel(Sea.SUB, Sea.DESTROYER);
        Sea.Ship sub = w.ships[0];
        sub.y = 12;
        step(w, 150, Sea.steer(-0.5f, 0, 0), 0);
        w.ships[1].x = sub.x + 25;
        assertFalse("Schleichfahrt", w.sees(1, 0));
        step(w, 150, Sea.steer(-1, 0, 0), 0);
        w.ships[1].x = sub.x + 25;
        assertTrue("volle Kraft", w.sees(1, 0));
        w.ships[1].x = sub.x + 50;
        assertFalse("zu weit weg", w.sees(1, 0));
    }

    /** Wie duel, aber in 3D; 0 schaut nach rechts, 1 liegt 30 davor quer. */
    private Sea wide(int mine, int other) {
        Sea w = duel(mine, other);
        w.count(Game.sea(1) | Game.sized(Game.SEA, 2));
        w.ships[0].angle = 0;
        w.ships[0].dir = w.ships[1].dir = 1;
        w.ships[1].angle = (float) Math.PI / 2;
        w.ships[0].z = w.ships[1].z = 0;
        return w;
    }

    @Test public void inThreeDimensionsShipsSteerWithTheRudder() {
        Sea w = wide(Sea.DESTROYER, Sea.BATTLESHIP);
        Sea.Ship p = w.ships[0];
        for (int i = 0; i < 60; i++) w.apply(0, Sea.helm(0, 1, 0, 0, 0));
        assertEquals("ohne Fahrt dreht nichts", 0, p.angle, 0.001);
        for (int i = 0; i < 200; i++) w.apply(0, Sea.helm(1, 0, 0, 0, 0));
        assertTrue(p.x > 110 && p.z == 0);
        for (int i = 0; i < 140; i++) w.apply(0, Sea.helm(1, 1, 0, 0, 0));
        assertTrue("nach rechts", p.angle > 0.7 && p.z > 3);
        for (int i = 0; i < 4000; i++) w.apply(0, Sea.helm(1, 0, 0, 0, 0));
        assertTrue("bleibt im Seegebiet", p.z <= Sea.SPAN && p.x <= w.width());
        for (int i = 0; i < 300; i++) w.apply(0, Sea.helm(-1, 0, 0, 0, 0));
        assertTrue("rueckwaerts langsamer", p.v < 0 && p.v > -0.6f * Sea.top(p));
    }

    @Test public void itemsAreBoughtAtTheOwnBase() {
        Sea w = duel(Sea.DESTROYER, Sea.BATTLESHIP);
        Sea.Ship p = w.ships[0];
        p.coins = 4;
        w.apply(0, Sea.deal(Sea.PLANE));
        assertEquals("mitten auf dem Meer nicht", 0, p.item);
        p.x = 30;
        w.apply(0, Sea.deal(Sea.PLANE));
        w.apply(0, Sea.deal(Sea.PLANE));
        assertEquals("einmal getippt, einmal gekauft", Sea.PLANE, p.item);
        assertEquals(1, p.coins);
        assertEquals(0, p.item2);
        p.coins = 9;
        for (int i = 0; i < 4; i++) {
            w.apply(0, Sea.deal(Sea.SMOKE));
            w.apply(0, 0);
        }
        assertEquals("drei passen an Bord", Sea.SMOKE, p.item3);
        assertEquals(7, p.coins);
        p.item2 = p.item3 = 0;
        p.x = w.rig(1) + 10;
        w.apply(0, Sea.deal(Sea.SMOKE));
        assertEquals("auch an jeder Bohrinsel", Sea.SMOKE, p.item2);
        p.item2 = 0;
        p.coins = 1;
        p.v = 0;
        w.apply(0, Sea.deal(Sea.PINGS));
        assertEquals("kein Fahrbefehl", 0, p.v, 0);
        p.item = 0;
        w.apply(0, Sea.deal(Sea.FAN));
        assertEquals("zu teuer", 0, p.item);
        p.x = 150;
        p.down = 50;
        w.apply(0, Sea.deal(Sea.TURBO));
        assertEquals("beim Warten auf das neue Schiff", Sea.TURBO, p.item);
        assertEquals(0, p.coins);
    }

    @Test public void turretsTurnSlowlyAndOnlyInTheirArc() {
        Sea w = wide(Sea.BATTLESHIP, Sea.SUB);
        Sea.Ship p = w.ships[0];
        w.ships[1].x = 250;
        int right = w.aimAt(p, p.x, p.z + 40), fire = Sea.FIRE | Sea.ALL | Sea.helm(0, 0, 0, right & 31, right >> 5);
        step(w, 60, fire, 0);
        assertEquals("die Tuerme drehen noch", 0, w.shells.size());
        int most = 0;
        for (int i = 0; i < 180; i++) {
            step(w, 1, fire, 0);
            most = Math.max(most, w.shells.size());
        }
        assertEquals("quer schiessen alle: vier vorn, zwei hinten", 6, most);
        int back = w.aimAt(p, p.x - 40, p.z);
        java.util.Arrays.fill(p.guns, 0);
        for (int i = 0; i < 700; i++) step(w, 1, Sea.helm(0, 0, 0, back & 31, back >> 5), 0);
        w.shells.clear();
        step(w, 1, Sea.FIRE | Sea.ALL | Sea.helm(0, 0, 0, back & 31, back >> 5), 0);
        assertEquals("nach hinten nur die hinteren", 2, w.shells.size());
        assertTrue(p.guns[4] > 0 && p.guns[5] > 0 && p.guns[0] == 0);
        int ahead = w.aimAt(p, p.x + 60, p.z);
        w.shells.clear();
        java.util.Arrays.fill(p.guns, 0);
        step(w, 700, Sea.helm(0, 0, 0, ahead & 31, ahead >> 5), 0);
        for (int shots = 1; shots <= 5; shots++) {
            step(w, 1, Sea.helm(0, 0, 0, ahead & 31, ahead >> 5), 0);
            step(w, 1, Sea.FIRE | Sea.helm(0, 0, 0, ahead & 31, ahead >> 5), 0);
            assertEquals("nach vorn viermal", Math.min(4, shots), w.shells.size());
        }
    }

    @Test public void battleshipOutrangesEveryoneInThreeDimensions() {
        for (int type : new int[] {Sea.BATTLESHIP, Sea.DESTROYER}) {
            Sea w = wide(type, Sea.BATTLESHIP);
            assertTrue(w.range(Sea.BATTLESHIP) > 2 * w.range(Sea.DESTROYER));
            w.ships[0].x = 150;
            w.ships[0].angle = (float) Math.PI / 2; // Breitseite
            w.ships[0].noisy = 0;
            w.ships[1].x = 150 + 122;
            w.ships[1].z = w.ships[0].z;
            for (int i = 0; i < 400; i++) {
                w.ships[0].hp = Sea.HULL[type];
                w.ships[0].broken[0] = 0;
                step(w, 1, Sea.FIRE | Sea.helm(0, 0, 0, w.aimAt(w.ships[0], w.ships[1].x, w.ships[1].z) & 31, w.aimAt(w.ships[0], w.ships[1].x, w.ships[1].z) >> 5), 0);
            }
            assertEquals(type == Sea.BATTLESHIP, w.ships[1].hp < Sea.HULL[Sea.BATTLESHIP]);
        }
    }

    private static Sea hunt(int mode, int size, Random r) {
        Sea w = new Sea();
        w.count(Game.sea(mode) | Game.sized(Game.SEA, size));
        w.join(0).id = 1;
        w.newRound(r);
        return w;
    }

    @Test public void huntHasOnlySubmarinesAndNoTeams() {
        for (int size = 2; size <= 6; size++) {
            Sea w = hunt(2, size, random);
            assertTrue(w.wide() && w.hunt());
            int many = 0;
            for (int s = 0; s < Game.SLOTS; s++) if (w.ships[s] != null) {
                many++;
                assertEquals(Sea.SUB, w.ships[s].type);
                for (int t = 0; t < Game.SLOTS; t++) assertFalse(w.mates(s, t));
                for (int t = 0; t < s; t++) if (w.ships[t] != null) assertTrue("weit genug auseinander", w.ships[s].far(w.ships[t].x, w.ships[t].z) > 60);
            }
            assertEquals("auch ungerade Zahlen", size, many);
            w.apply(0, 1 << Sea.CHOOSE);
            assertEquals("nichts anderes waehlbar", Sea.SUB, w.ships[0].type);
            w.apply(0, Sea.deal(Sea.TURBO));
            for (int i = 0; i < 4 * Game.RATE; i++) w.advance(random);
            assertEquals("nur das Item ist zu waehlen", Game.PLAY, w.phase);
            w.apply(0, w.command(Sea.ATTACK, 100, 0));
            assertEquals("keine Befehle", 0, w.ships[0].order);
        }
    }

    @Test public void huntEndsWhenSomeoneSankEnough() {
        for (int mode = Game.HUNT; mode < Game.HUNT + Game.GOALS.length; mode++) {
            Sea w = hunt(mode, 4, random);
            assertEquals(Game.GOALS[mode - Game.HUNT], w.goal());
            w.ships[0].bot = true;
            int[] base = w.base.clone();
            while (w.phase != Game.END) {
                w.advance(random);
                if (w.tick % 40 == 0) assertArrayEquals(w.encode(), Game.decode(w.encode()).encode());
            }
            assertArrayEquals("die Basen spielen nicht mit", base, w.base);
            if (w.clock >= Sea.LIMIT) continue;
            assertEquals(w.goal(), w.ships[w.winner].downs);
            assertEquals("genau einer", 1 << w.winner, w.winners());
        }
    }

    @Test public void battleshipFiresOneGunPerTapOrAllTogether() {
        for (int mode = 0; mode < 2; mode++) {
            Sea w = mode == 1 ? wide(Sea.BATTLESHIP, Sea.DESTROYER) : duel(Sea.BATTLESHIP, Sea.DESTROYER);
            Sea.Ship p = w.ships[0];
            int still = Sea.steer(0, 0, 60), many = w.barrels(Sea.BATTLESHIP);
            if (mode == 1) {
                p.x = 200;
                p.angle = (float) Math.PI / 2;
                w.ships[1].x = 400;
                int aim = w.aimAt(p, 260, p.z);
                still = Sea.helm(0, 0, 0, aim & 31, aim >> 5);
                step(w, 250, still, 0); // Tuerme drehen
            }
            step(w, 20, Sea.FIRE | still, 0);
            assertEquals("gehalten bleibt es bei einer", 1, w.shells.size());
            step(w, 1, still, 0);
            step(w, 1, Sea.FIRE | still, 0);
            assertEquals("die naechste ist schon geladen", 2, w.shells.size());
            assertTrue("jede laedt fuer sich", p.guns[0] > 0 && p.guns[1] > p.guns[0] && p.guns[2] == 0);
            step(w, 1, still, 0);
            step(w, 1, Sea.FIRE | Sea.ALL | still, 0);
            assertEquals("alle uebrigen zusammen", many, w.shells.size());
            for (int i = 0; i < many; i++) assertTrue(p.guns[i] > 0);
            w.shells.clear();
            step(w, 320, still, 0);
            assertEquals(0, w.charge(p));
            step(w, 1, Sea.FIRE | Sea.ALL | still, 0);
            assertEquals(many, w.shells.size());
        }
    }

    @Test public void deckGunWorksOnlySurfacedAndHurtsLittle() {
        for (int mode = 0; mode < 2; mode++) {
            Sea w = mode == 1 ? wide(Sea.SUB, Sea.BATTLESHIP) : duel(Sea.SUB, Sea.BATTLESHIP);
            w.ships[1].x = w.ships[0].x + 28;
            w.ships[1].z = w.ships[0].z;
            int fire = Sea.FIRE | (mode == 1 ? Sea.helm(0, 0, 0, 0, 2) : 0), stay = mode == 1 ? Sea.helm(0, 0, 0, 0, 2) : 0;
            w.ships[0].y = 3;
            for (int i = 0; i < 40; i++) {
                w.ships[0].y = 3;
                step(w, 1, fire, 0);
            }
            assertEquals("getaucht nicht", 0, w.shells.size());
            w.ships[0].y = 0;
            step(w, 100, stay, 0);
            step(w, 1, fire, 0);
            assertEquals(1, w.shells.size());
            assertEquals(Sea.Shell.TINY, w.shells.get(0).kind);
            assertEquals(Sea.Shell.TINY, ((Sea) Game.decode(w.encode())).shells.get(0).kind);
            step(w, 100, stay, 0);
            int lost = Sea.HULL[Sea.BATTLESHIP] - w.ships[1].hp;
            assertTrue(mode + ": " + lost, lost <= 1);
        }
        Sea w = hunt(2, 3, random);
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        w.ships[0].y = 0;
        for (int i = 0; i < 400; i++) { // ohne Basen darf nichts schiefgehen
            w.apply(0, Sea.FIRE | Sea.helm(0, 0, -1, 31, i));
            w.advance(random);
            assertArrayEquals(w.encode(), Game.decode(w.encode()).encode());
        }
    }

    @Test public void everyNumberSurvivesTheTrip() throws Exception {
        for (int mode = 0; mode < Game.HUNT + 1; mode++) {
            Sea w = hunt(mode, 6, random);
            w.ships[0].bot = true;
            for (int i = 0; i < 6000 && w.phase != Game.END; i++) {
                w.advance(random);
                if (i % 7 > 0) continue;
                Sea back = (Sea) Game.decode(w.encode());
                for (int s = 0; s < Game.SLOTS; s++) if (w.ships[s] != null) for (java.lang.reflect.Field f : Sea.Ship.class.getDeclaredFields()) {
                    if (f.isSynthetic() || f.getType() != int.class || f.getName().equals("gap")) continue; // gap braucht nur der Gastgeber
                    assertEquals(mode + " " + f.getName(), f.getInt(w.ships[s]), f.getInt(back.ships[s]));
                }
            }
        }
    }

    @Test public void shipsReachEveryWaypointTheMapOffers() {
        for (int mode = 0; mode < Game.HUNT + 1; mode++) for (int side = 0; side < 2; side++) for (int edge = 0; edge < 2; edge++) {
            Sea w = hunt(mode, 2, random);
            while (w.phase == Game.COUNTDOWN) w.advance(random);
            Sea.Ship p = w.ships[0];
            for (Sea.Ship q : w.ships) if (q != null && q != p) q.down = 1 << 14;
            if (mode < Game.HUNT) p.side = side;
            Route route = new Route();
            route.add(edge == 0 ? w.west(p) : w.east(p), mode == 0 ? 0 : 4 - Sea.SPAN);
            boolean there = false;
            for (int i = 0; i < 9000 && !there; i++) {
                p.hp = Sea.HULL[p.type];
                w.base[0] = w.base[1] = w.full;
                there = route.steer(w, p, 1);
                w.apply(0, mode > 0 ? Sea.helm(route.thrust, route.rudder, 0, 0, 0) : Sea.steer(there ? 0 : route.way, 0, 0));
                w.clock = 50;
                w.advance(random);
            }
            assertTrue(mode + " " + side + " " + edge, there);
        }
    }

    @Test public void huntersShopAndRepairAtAnyRig() {
        Sea w = hunt(2, 2, random);
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        Sea.Ship p = w.ships[0];
        for (Sea.Ship q : w.ships) if (q != null && q != p) q.down = 1 << 14;
        p.item = 0;
        p.coins = 5;
        p.x = w.home(0);
        p.z = 0;
        assertFalse("kein Hafen", w.shopping(p));
        p.x = w.rig(2) + 10;
        p.z = w.rigZ(2);
        p.y = 0;
        p.hp = 10;
        assertTrue(w.shopping(p));
        w.apply(0, Sea.deal(Sea.TURBO));
        assertEquals(Sea.TURBO, p.item);
        for (int i = 0; i < 200; i++) w.advance(random);
        assertTrue(p.hp > 12);
        assertEquals("gehoert niemandem", -1, w.holder[2]);
    }

    @Test public void tubesPointWhereTheyShould() {
        Sea w = wide(Sea.SUB, Sea.BATTLESHIP);
        w.ships[1].x = 250;
        for (int deg : new int[] {20, 160}) {
            step(w, 1, Sea.TORPEDO | Sea.helm(0, 0, 0, 31, deg * 256 / 180), 0);
            step(w, 15, 0, 0);
        }
        assertEquals(2, w.torpedoes.size());
        assertEquals("genau nach vorn", 0, w.torpedoes.get(0).angle, 0.01);
        assertEquals("genau nach hinten", Math.PI, Math.abs(w.torpedoes.get(1).angle), 0.01);
        assertEquals(1, w.primed(w.ships[0], false));
        step(w, 5, Sea.TORPEDO | Sea.helm(0, 0, 0, 31, 0), 0);
        assertEquals("vorn noch einer, aber nicht alle auf einmal", 3, w.torpedoes.size());
        step(w, 60, Sea.TORPEDO | Sea.helm(0, 0, 0, 31, 0), 0);
        assertEquals("vorn leer", 3, w.torpedoes.size());
        assertEquals(1, w.primed(w.ships[0], true));
        step(w, w.reload(Sea.SUB), 0, 0);
        assertEquals("einer nachgeladen", 1, w.primed(w.ships[0], false));
        assertEquals(2, w.primed(w.ships[0], true));
        step(w, w.reload(Sea.SUB), 0, 0);
        assertEquals(2, w.primed(w.ships[0], false));
        w = wide(Sea.DESTROYER, Sea.BATTLESHIP);
        w.ships[1].x = 250;
        for (int deg : new int[] {10, -120}) step(w, 1, Sea.TORPEDO | Sea.helm(0, 0, 0, 31, deg * 256 / 180), 0);
        assertEquals("hoechstens 50 Grad nach vorn", Math.PI / 2 - Sea.SIDE, w.torpedoes.get(1).angle, 0.02);
        assertEquals("links nach hinten", -120 * Math.PI / 180, w.torpedoes.get(4).angle, 0.02);
        assertEquals("je ein Faecher", 6, w.torpedoes.size());
    }

    @Test public void destroyerFiresTightOrBroadSpreads() {
        int[] reach = {31, Sea.CARPET};
        for (int broad = 0; broad < 2; broad++) {
            Sea w = wide(Sea.DESTROYER, Sea.BATTLESHIP);
            w.ships[1].x = 300;
            step(w, 1, Sea.TORPEDO | Sea.helm(0, 0, 0, reach[broad], 128), 0);
            assertEquals(3, w.torpedoes.size());
            assertEquals(broad == 1 ? Sea.BROAD : Sea.TIGHT, w.torpedoes.get(1).angle - w.torpedoes.get(0).angle, 0.001);
            assertTrue(w.torpedoes.get(0).light);
            assertTrue(w.ships[0].tube > 24 * Game.RATE);
            assertEquals("andere Seite bleibt geladen", 0, w.ships[0].tube2);
            assertArrayEquals(w.encode(), Game.decode(w.encode()).encode());
            step(w, 20, Sea.TORPEDO | Sea.helm(0, 0, 0, reach[broad], 128), 0);
            assertEquals("ein Faecher je Ladung", 3, w.torpedoes.size());
        }
        int[] lost = new int[2]; // U-Boot gegen einen vollen Faecher auf dasselbe ruhende Schlachtschiff
        for (int k = 0; k < 2; k++) {
            Sea w = wide(k == 0 ? Sea.DESTROYER : Sea.SUB, Sea.BATTLESHIP);
            w.ships[0].x = 250;
            w.ships[0].z = -100;
            w.ships[0].angle = k == 0 ? 0 : (float) Math.PI / 2;
            w.ships[1].x = 250;
            w.ships[1].z = -70;
            w.ships[1].angle = 0;
            step(w, 1, Sea.TORPEDO | Sea.helm(0, 0, 0, 31, 128), 0);
            for (int i = 0; i < 100; i++) {
                w.ships[0].hp = 30;
                step(w, 1, 0, 0);
            }
            lost[k] = Sea.HULL[Sea.BATTLESHIP] - w.ships[1].hp;
        }
        assertEquals("alle drei treffen", 45, lost[0]);
        assertEquals("ein Torpedo vom U-Boot", 70, lost[1]);
    }

    @Test public void rocketsHitDistantShipsUnlessTheyHide() {
        for (int mode = 0; mode < 2; mode++) for (int hide = 0; hide < 2; hide++) {
            Sea w = mode == 1 ? wide(Sea.SUB, Sea.BATTLESHIP) : duel(Sea.SUB, Sea.BATTLESHIP);
            w.ships[1].x = 300;
            if (mode == 1) w.ships[1].z = 90;
            w.apply(0, Sea.rocket(1));
            assertEquals("ohne die Gabe nichts", 0, w.missiles.size());
            w.ships[0].talent = World.SEEKER;
            w.apply(0, Sea.rocket(1));
            assertEquals("Ziel unbekannt", 0, w.missiles.size());
            w.ships[0].radar = 100;
            w.ships[0].y = 8;
            w.apply(0, Sea.rocket(1));
            assertEquals("nur aufgetaucht", 0, w.missiles.size());
            w.ships[0].y = 0;
            w.apply(0, Sea.rocket(1));
            w.apply(0, Sea.rocket(1));
            assertEquals("eine je Ladung", 1, w.missiles.size());
            assertArrayEquals(w.encode(), Game.decode(w.encode()).encode());
            if (hide == 1) {
                Sea.Fog f = new Sea.Fog();
                f.x = 300;
                f.z = w.ships[1].z;
                f.life = 2000;
                w.fogs.add(f);
            }
            step(w, 600, 0, mode == 1 ? Sea.helm(1, 0.5f, 0, 0, 0) : 0);
            assertEquals(0, w.missiles.size());
            if (hide == 0) assertEquals(mode + "", Sea.HULL[Sea.BATTLESHIP] - 60, w.ships[1].hp);
        }
    }

    /** Platz 0 (Blau) hat den Traeger, Platz 1 (Rot) ein anderes Schiff; beide weit auseinander. */
    private Sea fleet(int other) {
        Sea w = new Sea();
        w.count(Game.sea(Game.CARRIERS) | Game.sized(Game.SEA, 2));
        for (int s = 0; s < 2; s++) w.join(s).id = s + 1;
        w.newRound(random);
        w.ships[0].side = 0;
        w.ships[1].side = 1;
        w.apply(0, Sea.pick(Sea.CARRIER));
        w.apply(1, other + 1 << Sea.CHOOSE);
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        for (int s = 0; s < 2; s++) w.ships[s].safe = w.ships[s].item = 0;
        w.fogs.clear();
        return w;
    }

    private Flyer launch(Sea w, int kind) {
        w.apply(0, Sea.pick(Sea.PLANES + kind));
        assertNotNull(w.flyers[0]);
        assertEquals(kind, w.flyers[0].kind);
        return w.flyers[0];
    }

    private static Sea copy(Sea w) {
        Game g = Game.decode(w.encode());
        assertNotNull(g);
        assertArrayEquals(w.encode(), g.encode());
        return (Sea) g;
    }

    /** Ein gejagtes U-Boot kann sich wehren: aus mittlerer Tiefe, mit etwas Abstand und nur gegen Zerstoerer. */
    @Test public void torpedoesRiseToDestroyersOnly() {
        for (int type = 0; type < 2; type++) for (float deep : new float[] {9, 20}) for (float far : new float[] {12, 27}) {
            Sea w = fleet(Sea.SUB);
            Sea.Ship q = w.ships[0], p = w.ships[1];
            q.type = type;
            q.hp = Sea.HULL[type];
            q.x = 200;
            q.z = p.z = 60;
            q.v = p.v = 0;
            q.angle = (float) Math.PI / 2;
            p.x = 200 + far + 4;
            p.angle = (float) Math.PI;
            p.y = deep;
            p.talent = q.talent = 0;
            int hp = q.hp, aim = 256; // nach Westen
            step(w, 1, 0, Sea.TORPEDO | Sea.helm(0, 0, 0, 31, aim));
            assertTrue("geschossen", !w.torpedoes.isEmpty());
            for (int i = 0; i < 240 && !w.torpedoes.isEmpty(); i++) step(w, 1, 0, Sea.helm(0, 0, 0, 31, aim));
            assertEquals(type + " " + deep + " " + far, type == Sea.DESTROYER && deep < Sea.RISE && far > 20, q.hp < hp);
        }
    }

    @Test public void shipsAreTradedAtTheBaseAndKeepTheirDamage() {
        for (int mode : new int[] {0, 1, Game.CARRIERS}) for (int from = 0; from < Sea.TYPES; from++) for (int to = 0; to < Sea.TYPES; to++) {
            Sea w = new Sea();
            w.count(Game.sea(mode) | Game.sized(Game.SEA, 2));
            for (int s = 0; s < 2; s++) w.join(s).id = s + 1;
            w.newRound(random);
            for (int s = 0; s < 2; s++) w.apply(s, from + 1 << Sea.CHOOSE);
            while (w.phase == Game.COUNTDOWN) w.advance(random);
            Sea.Ship p = w.ships[0];
            assertTrue(w.tradable(0));
            p.hp = Sea.HULL[from] / 2;
            p.broken[Sea.BACK] = 300;
            float x = p.x;
            p.x = w.width() / 2;
            w.apply(0, to + 1 << Sea.CHOOSE);
            assertEquals("nur bei der Basis", from, p.type);
            p.x = x;
            for (int i = 0; i < 3; i++) w.apply(0, to + 1 << Sea.CHOOSE); // kommt mehrmals an
            assertEquals(to, p.type);
            assertEquals(from == to ? Sea.HULL[from] / 2 : Sea.HULL[to] / 2, p.hp, 1);
            assertTrue(p.hp < Sea.HULL[to] && p.afloat());
            assertTrue("Teile bleiben beschaedigt", p.broken[Sea.BACK] + p.broken[Sea.FRONT] == 300);
            if (from != to) {
                for (int i = 0; i < 30; i++) w.apply(0, Sea.FIRE | Sea.TORPEDO | (mode == 0 ? Sea.steer(0, 0, 40) : Sea.helm(0, 0, 0, 20, 0)));
                assertTrue("noch nichts geladen", w.shells.isEmpty() && w.torpedoes.isEmpty());
            }
            copy(w);
            p.hp = Sea.HULL[to];
            w.apply(0, (to + 1) % Sea.TYPES + 1 << Sea.CHOOSE);
            assertEquals("heil bleibt heil", Sea.HULL[p.type], p.hp);
            p.hp = 1;
            for (int i = 0; i < 9; i++) w.apply(0, i % Sea.TYPES + 1 << Sea.CHOOSE);
            assertTrue("davon geht niemand unter und niemand wird gesund", p.hp > 0 && p.hp * 20 < Sea.HULL[p.type]);
        }
        Sea w = hunt(Game.HUNT, 2, random);
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        for (int s = 0; s < Game.SLOTS; s++) if (w.ships[s] != null) assertFalse(w.tradable(s));
    }

    @Test public void onlyAnUndamagedShipGetsAPlane() {
        for (int what = 0; what < 4; what++) {
            Sea w = new Sea();
            w.count(Game.sea(Game.CARRIERS) | Game.sized(Game.SEA, 4));
            for (int s = 0; s < 4; s++) w.join(s).id = s + 1;
            w.newRound(random);
            for (int s = 0; s < 4; s++) w.ships[s].side = s / 2;
            w.apply(0, Sea.pick(Sea.CARRIER));
            for (int s = 1; s < 4; s++) w.apply(s, Sea.DESTROYER + 1 << Sea.CHOOSE);
            while (w.phase == Game.COUNTDOWN) w.advance(random);
            Sea.Ship p = w.ships[1];
            if (what == 1) p.hp--;
            if (what == 2) w.ships[0].broken[Sea.FRONT] = 100;
            if (what == 3) p.x = w.width() / 2;
            assertEquals(what == 0, w.boardable(1));
            assertFalse("dort gibt es keinen Traeger", w.boardable(2));
            assertFalse("startet vom eigenen Deck", w.boardable(0));
            for (int i = 0; i < 3; i++) w.apply(1, Sea.pick(Sea.PLANES + Flyer.BOMBER));
            w.apply(2, Sea.pick(Sea.PLANES));
            assertNull(w.flyers[2]);
            if (what > 0) {
                assertNull(w.flyers[1]);
                assertTrue(p.afloat());
                continue;
            }
            int base = w.base[0], coins = p.coins;
            assertTrue(w.piloting(1) && !p.afloat() && w.flyers[1].kind == Flyer.BOMBER);
            copy(w);
            for (int i = 0; i < 60; i++) w.advance(random);
            assertTrue(w.piloting(1));
            assertEquals("kostet nichts", base, w.base[0]);
            assertEquals(coins, p.coins);
            w.flyers[1].x = w.ships[0].x;
            w.flyers[1].z = w.ships[0].z;
            w.flyers[1].mode = Flyer.LANDING;
            for (int i = 0; i < 400 && w.flyers[1] != null; i++) w.advance(random);
            assertTrue("gelandet, neue Wahl", w.flyers[1] == null && w.deciding(1));
            w.apply(1, Sea.BATTLESHIP + 1 << Sea.CHOOSE);
            for (int i = 0; i < 9; i++) w.advance(random);
            assertTrue(p.afloat() && p.hp == Sea.HULL[Sea.BATTLESHIP]);
        }
    }

    @Test public void aTradedCarrierStaysTheSame() {
        Sea w = new Sea();
        w.count(Game.sea(Game.CARRIERS) | Game.sized(Game.SEA, 4));
        for (int s = 0; s < 4; s++) w.join(s).id = s + 1;
        w.newRound(random);
        for (int s = 0; s < 4; s++) w.ships[s].side = s / 2;
        w.apply(0, Sea.pick(Sea.CARRIER));
        for (int s = 1; s < 4; s++) w.apply(s, Sea.DESTROYER + 1 << Sea.CHOOSE);
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        w.apply(1, Sea.pick(Sea.CARRIER));
        assertEquals("es gibt nur einen", Sea.DESTROYER, w.ships[1].type);
        w.ships[0].hp = Sea.HULL[Sea.CARRIER] * 3 / 10;
        w.apply(0, Sea.DESTROYER + 1 << Sea.CHOOSE);
        assertEquals(Sea.HULL[Sea.DESTROYER] * 0.3, w.ships[0].hp, 1);
        assertNull(w.carrier(0));
        assertTrue(w.available(1));
        for (int i = 0; i < 3; i++) w.apply(1, Sea.pick(Sea.CARRIER));
        assertEquals(Sea.CARRIER, w.ships[1].type);
        assertEquals("nicht wie neu", Sea.HULL[Sea.CARRIER] * 0.3, w.ships[1].hp, 3);
        assertFalse(w.available(0));
        copy(w);
    }

    @Test public void everyTeamHasOneCarrierAtMost() {
        Sea w = new Sea();
        w.count(Game.sea(Game.CARRIERS) | Game.sized(Game.SEA, 4));
        for (int s = 0; s < 4; s++) w.join(s).id = s + 1;
        w.newRound(random);
        for (int s = 0; s < 4; s++) w.ships[s].side = s / 2;
        w.apply(0, Sea.pick(Sea.CARRIER));
        assertEquals(Sea.CARRIER, w.ships[0].type);
        assertTrue(!w.available(1) && w.available(2));
        w.apply(1, Sea.pick(Sea.CARRIER));
        assertTrue("schon vergeben", w.ships[1].type != Sea.CARRIER);
        w.apply(0, Sea.SUB + 1 << Sea.CHOOSE);
        w.apply(1, Sea.pick(Sea.CARRIER));
        assertEquals("wieder frei", Sea.CARRIER, w.ships[1].type);
        for (int s = 2; s < 4; s++) w.apply(s, Sea.DESTROYER + 1 << Sea.CHOOSE);
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        assertTrue(w.spent[0] && !w.spent[1]);
        w.ships[1].type = Sea.DESTROYER;
        assertFalse("nur einer pro Runde", w.available(1));
        copy(w);
        for (int mode : new int[] {0, 1, 2}) { // ohne die Option gibt es keinen
            w = new Sea();
            w.count(Game.sea(mode) | Game.sized(Game.SEA, 4));
            for (int s = 0; s < 2; s++) w.join(s).id = s + 1;
            w.newRound(random);
            w.apply(0, Sea.pick(Sea.CARRIER));
            for (int i = 0; i < 900; i++) w.advance(random);
            for (Sea.Ship p : w.ships) if (p != null) assertTrue(p.type != Sea.CARRIER);
            for (Flyer f : w.flyers) assertNull(f);
        }
    }

    @Test public void planesStartFightAndReloadOnTheCarrier() {
        Sea w = fleet(Sea.BATTLESHIP);
        Sea.Ship home = w.ships[0], q = w.ships[1];
        float slow = Sea.top(home);
        assertTrue("traege", slow < Sea.top(q));
        Flyer f = launch(w, Flyer.TORPEDO);
        assertEquals(1, f.load);
        for (int i = 0; i < 90; i++) step(w, 1, 0, 0);
        assertTrue("oben", f.y < -5);
        q.x = f.x + f.cos() * 30;
        q.z = f.z + f.sin() * 30;
        q.angle = f.angle + (float) Math.PI / 2;
        q.v = 0;
        int hp = q.hp;
        step(w, 3, Sea.FIRE, 0);
        assertEquals(0, f.load);
        step(w, 150, 0, 0);
        assertTrue("grosser Schaden: " + (hp - q.hp), hp - q.hp >= 40);
        copy(w);
        f = w.flyers[0];
        f.safe = 0;
        f.hp = Flyer.HULL[f.kind];
        q.x = w.width() - 30;
        f.x = home.x + Sea.APPROACH + 20;
        f.z = home.z;
        step(w, 1, Sea.pick(Sea.LAND), 0);
        assertEquals("zu weit weg", Flyer.FREE, f.mode);
        f.x = home.x + Sea.APPROACH - 10;
        step(w, 1, Sea.pick(Sea.LAND), 0);
        assertEquals(Flyer.LANDING, f.mode);
        for (int i = 0; i < 900 && w.flyers[0] != null; i++) step(w, 1, 0, 0);
        assertNull("gelandet", w.flyers[0]);
        assertTrue(home.afloat() && home.type == Sea.CARRIER);
        assertEquals("neue Bomben", 4, launch(w, Flyer.BOMBER).load);
    }

    @Test public void theCaptainReturnsToTheBridge() {
        Sea w = fleet(Sea.DESTROYER);
        Sea.Ship p = w.ships[0];
        w.ships[1].x = w.width() - 20;
        w.ships[1].z = 150;
        Flyer f = launch(w, Flyer.BOMBER);
        step(w, 400, 0, 0);
        assertTrue(w.piloting(0) && f.far(p.x, p.z) > Sea.APPROACH);
        step(w, 1, Sea.pick(Sea.HELM), 0);
        assertFalse(w.piloting(0));
        assertEquals(Flyer.HOME, copy(w).flyers[0].mode);
        float from = p.angle;
        step(w, 60, Sea.helm(1, 1, 0, 0, 0), 0);
        assertTrue("er steuert wieder das Schiff", p.v > 0 && p.angle != from);
        step(w, 1, Sea.pick(Sea.COCKPIT), 0);
        assertTrue("und auch wieder zurueck", w.piloting(0));
        step(w, 1, Sea.pick(Sea.HELM), 0);
        for (int i = 0; i < 1500 && w.flyers[0] != null; i++) step(w, 1, 0, 0);
        assertTrue("allein gelandet", w.flyers[0] == null && p.afloat());
        assertEquals("ohne Treffer kein Geld", 0, p.coins);
        w.ships[1].type = Sea.CARRIER; // wer nicht auf der Bruecke sitzt, kann nicht dorthin wechseln
        w.ships[1].side = 0;
        p.type = Sea.DESTROYER;
        p.hp = 0;
        p.down = 5;
        for (int i = 0; i < 60 && w.flyers[0] == null; i++) step(w, 1, Sea.pick(Sea.PLANES), 0);
        step(w, 1, Sea.pick(Sea.HELM), 0);
        assertTrue(w.piloting(0));
    }

    @Test public void sortiesPayAndLossesCost() {
        Sea w = fleet(Sea.BATTLESHIP);
        Sea.Ship p = w.ships[0], q = w.ships[1];
        Flyer f = launch(w, Flyer.BOMBER);
        step(w, 90, 0, 0);
        q.x = f.x + f.cos() * f.v * f.falling();
        q.z = f.z + f.sin() * f.v * f.falling();
        q.v = 0;
        int hp = q.hp;
        step(w, 1, Sea.FIRE, 0);
        step(w, 100, 0, 0);
        assertTrue("Treffer", q.hp < hp && f.scored && copy(w).flyers[0].scored);
        q.x = w.width() - 20;
        step(w, 1, Sea.pick(Sea.HELM), 0);
        for (int i = 0; i < 1500 && w.flyers[0] != null; i++) step(w, 1, 0, 0);
        assertEquals(Sea.SORTIE, p.coins);
        for (int coins : new int[] {5, 1}) {
            p.coins = coins;
            f = launch(w, Flyer.SCOUT);
            step(w, 90, 0, 0);
            f.hp = 1;
            Sea.Ship c = w.ships[1];
            c.y = 0;
            for (int i = 0; i < 900 && w.flyers[0] != null; i++) {
                c.x = f.x;
                c.z = f.z;
                step(w, 1, 0, 0);
            }
            assertNull("abgeschossen", w.flyers[0]);
            assertEquals(Math.max(0, coins - Sea.SORTIE), p.coins);
            c.x = w.width() - 20;
        }
    }

    @Test public void unknownChoicesDoNothing() {
        for (int kind = Sea.COCKPIT + 1; kind < 16; kind++) {
            Sea w = fleet(Sea.DESTROYER);
            step(w, 1, Sea.pick(kind), 0);
            assertNull(w.flyers[0]);
            w.ships[1].side = 0;
            w.ships[1].hp = 0;
            w.ships[1].down = 2;
            step(w, 5, 0, Sea.pick(kind));
            assertEquals(0, w.ships[1].wish);
            copy(w);
        }
    }

    @Test public void theCarrierFollowsItsRouteAlone() {
        Sea w = fleet(Sea.DESTROYER);
        Sea.Ship p = w.ships[0];
        Flyer f = launch(w, Flyer.SCOUT);
        w.ships[1].x = w.width() - 20;
        step(w, 1, w.way(120, 40, true), 0);
        step(w, 1, w.way(120, 40, true), 0);
        assertEquals("dieselbe Eingabe zaehlt einmal", 1, p.ways);
        step(w, 1, w.way(160, -30, false), 0);
        assertEquals(2, p.ways);
        copy(w);
        double near = 999, then = 999;
        for (int i = 0; i < 9000 && p.ways > 0; i++) {
            f.hp = Flyer.HULL[f.kind];
            step(w, 1, 0, 0);
            near = Math.min(near, p.far(120, 40));
            then = Math.min(then, p.far(160, -30));
        }
        assertTrue(near + " " + then, near < 20 && then < 20 && p.ways == 0);
        step(w, 1, w.way(60, 0, true), 0);
        step(w, 1, Sea.halt(), 0);
        assertEquals(0, p.ways);
    }

    @Test public void planesLeaveWhenTheCarrierIsGone() {
        for (int kind = 0; kind < Flyer.KINDS; kind++) {
            Sea w = fleet(Sea.SUB);
            w.ships[1].y = 12; // taucht, schiesst also nicht auf Flugzeuge
            w.ships[1].x = w.width() - 20;
            Flyer f = launch(w, kind);
            for (int i = 0; i < 120; i++) step(w, 1, 0, 0);
            f.x = w.width() / 2;
            f.z = 0;
            w.ships[0].hp = 0;
            w.ships[0].down = Sea.PAUSE;
            assertNull(w.carrier(0));
            step(w, 60, 0, 0);
            assertEquals("darf noch angreifen", Flyer.FREE, f.mode);
            int load = f.load;
            step(w, 5, Sea.FIRE, 0);
            assertTrue(kind == Flyer.FIGHTER || f.load == load - 1);
            step(w, 150, 0, 0);
            if (kind == Flyer.FIGHTER || kind == Flyer.TORPEDO) assertTrue("dreht ab", w.flyers[0] == null || f.mode == Flyer.GONE);
            else assertEquals(Flyer.FREE, f.mode);
            for (int i = 0; i < 2500 && w.flyers[0] != null; i++) step(w, 1, 0, 0);
            assertNull(w.flyers[0]);
            assertTrue(w.deciding(0));
            step(w, 1, Sea.pick(Sea.CARRIER), 0);
            step(w, 1, Sea.pick(Sea.PLANES), 0);
            step(w, 30, Sea.DESTROYER + 1 << Sea.CHOOSE, 0);
            assertEquals("ein anderes Schiff", Sea.DESTROYER, w.ships[0].type);
            assertTrue(w.ships[0].down + " " + w.ships[0].hp + " " + w.ships[0].held + " " + w.ships[0].picked + " " + kind, w.ships[0].afloat() && w.flyers[0] == null);
        }
    }

    @Test public void othersMayStartFromTheCarrierToo() {
        Sea w = fleet(Sea.SUB);
        w.ships[1].side = 0;
        w.apply(1, Sea.pick(Sea.PLANES + Flyer.BOMBER));
        assertNull("sein Schiff schwimmt noch", w.flyers[1]);
        w.ships[1].hp = 0;
        w.ships[1].down = 30;
        for (int i = 0; i < 60 && w.flyers[1] == null; i++) step(w, 1, 0, Sea.pick(Sea.PLANES + Flyer.BOMBER));
        assertNotNull(w.flyers[1]);
        assertTrue(w.flyers[1].far(w.ships[0].x, w.ships[0].z) < 25);
        copy(w);
        step(w, 90, 0, 0);
        step(w, 1, 0, Sea.pick(Sea.LAND));
        for (int i = 0; i < 900 && w.flyers[1] != null; i++) step(w, 1, 0, 0);
        assertTrue("waehlt neu", w.flyers[1] == null && w.deciding(1));
        step(w, 60, 0, Sea.BATTLESHIP + 1 << Sea.CHOOSE);
        assertTrue(w.ships[1].afloat() && w.ships[1].type == Sea.BATTLESHIP);
    }

    @Test public void scoutsFindDeepSubmarinesButNotOnTheGround() {
        Sea w = fleet(Sea.SUB);
        Sea.Ship q = w.ships[1];
        w.ships[0].x = 20;
        Flyer f = launch(w, Flyer.SCOUT);
        q.x = 300;
        q.z = 0;
        q.noisy = 0;
        f.x = 300 - Sea.GLIMPSE + 2;
        f.z = 0;
        q.y = 12;
        assertTrue(w.sees(0, 1));
        f.x -= 4;
        assertFalse("zu weit weg", w.sees(0, 1));
        f.x += 4;
        q.y = 20;
        assertFalse("am Grund", w.sees(0, 1));
        q.y = 12;
        for (int kind = 0; kind < Flyer.SCOUT; kind++) {
            f.kind = kind;
            assertFalse(w.sees(0, 1));
        }
    }

    @Test public void everythingShootsAtPlanesByItself() {
        for (int type = -1; type < Sea.TYPES; type++) {
            Sea w = fleet(Math.max(0, type));
            Sea.Ship q = w.ships[1];
            q.z = 0;
            q.x = type < 0 ? 200 : 300; // -1: nur die Basis
            Flyer f = launch(w, Flyer.BOMBER);
            f.safe = 0;
            f.y = -17;
            int before = f.hp;
            for (int i = 0; i < 400 && w.flyers[0] != null; i++) {
                f.x = type < 0 ? w.home(1) - 15 : 290;
                f.z = 10;
                step(w, 1, 0, 0);
            }
            assertTrue("Schiff " + type, f.hp < before);
            assertTrue("leicht, sonst braucht es keine Jaeger", f.hp > 0);
            if (type != Sea.SUB) continue;
            w = fleet(Sea.SUB);
            q = w.ships[1];
            q.x = 300;
            q.y = q.z = 0;
            f = launch(w, Flyer.BOMBER);
            f.x = 290;
            f.z = 0;
            f.y = -17;
            assertTrue(w.flak(1, f));
            q.y = 8;
            assertFalse("getaucht schiesst es nicht", w.flak(1, f));
        }
    }

    /** Nur der Zerstoerer ortet, was tief unter ihm liegt, und die Anzeige verspricht nur echte Treffer. */
    @Test public void destroyerFindsSubmarinesBelow() {
        for (boolean wide : new boolean[] {false, true}) for (int hunter = 0; hunter < 3; hunter++) {
            Sea w = wide ? wide(hunter, Sea.SUB) : duel(hunter, Sea.SUB);
            Sea.Ship p = w.ships[0], q = w.ships[1];
            w.fogs.clear();
            p.x = 200;
            p.y = p.z = q.z = p.v = q.v = 0;
            q.x = 200 + Sea.KEEL - 1;
            q.y = 12;
            q.noisy = q.safe = 0;
            assertEquals(hunter == Sea.DESTROYER, w.sees(0, 1));
            q.x += 2;
            assertFalse("zu weit weg", w.sees(0, 1));
        }
        int promised = 0;
        Random r = new Random(3);
        for (int i = 0; i < 400; i++) {
            Sea w = i % 2 == 0 ? wide(Sea.DESTROYER, Sea.SUB) : duel(Sea.DESTROYER, Sea.SUB);
            Sea.Ship p = w.ships[0], q = w.ships[1];
            p.x = 200;
            p.z = 0;
            q.x = 200 + r.nextFloat() * 12 - 6;
            q.z = i % 2 == 0 ? r.nextFloat() * 12 - 6 : 0;
            q.y = 3 + r.nextFloat() * 8;
            p.v = q.v = 0;
            q.safe = 0;
            int hp = q.hp;
            if (!w.over(p, q)) continue;
            promised++;
            p.rack = 0;
            w.apply(0, Sea.CHARGE);
            for (int t = 0; t < 120; t++) w.advance(r);
            assertTrue("versprochen, aber daneben", q.hp < hp || q.down > 0);
        }
        assertTrue(promised > 60);
    }

    /** Zwei gegen zwei Computer, jedes Team mit nur einer Sorte: Wer wird oefter versenkt? */
    @Test public void everyShipTypeBeatsOneAndFearsAnother() {
        int[][] pairs = {{Sea.BATTLESHIP, Sea.DESTROYER}, {Sea.DESTROYER, Sea.SUB}, {Sea.SUB, Sea.BATTLESHIP}};
        for (int mode = 0; mode < 2; mode++) for (int[] pair : pairs) {
            int won = 0, lost = 0;
            for (int seed = 0; seed < 14; seed++) {
                Random r = new Random(seed);
                Sea w = new Sea();
                w.count((mode == 1 ? Game.sea(1) : 0) | Game.sized(Game.SEA, 4));
                w.join(0).id = 1;
                w.newRound(r);
                w.ships[0].bot = w.ships[0].picked = true;
                int[] was = new int[Game.SLOTS];
                while (w.phase != Game.END) {
                    for (Sea.Ship p : w.ships) if (p != null && (p.down > 0 || w.phase == Game.COUNTDOWN)) {
                        p.type = pair[(p.side + seed) % 2];
                        if (w.phase == Game.COUNTDOWN) p.hp = Sea.HULL[p.type];
                    }
                    w.advance(r);
                    for (int s = 0; s < Game.SLOTS; s++) if (w.ships[s] != null) {
                        if (w.ships[s].down > 0 && was[s] == 0) {
                            if ((w.ships[s].side + seed) % 2 == 0) lost++;
                            else won++;
                        }
                        was[s] = w.ships[s].down;
                    }
                }
            }
            assertTrue(mode + ": " + pair[0] + " gegen " + pair[1] + " " + won + ":" + lost, won > lost);
        }
    }

    @Test public void torpedoesCanBeDodgedInThreeDimensions() {
        for (int dodge = 0; dodge < 2; dodge++) {
            Sea w = wide(Sea.SUB, Sea.DESTROYER);
            w.ships[1].x = 140;
            step(w, 1, Sea.TORPEDO, 0);
            for (int i = 0; i < 250; i++) step(w, 1, 0, dodge == 1 ? Sea.helm(1, 0, 0, 0, 0) : 0);
            assertEquals(dodge == 0, w.ships[1].hp < Sea.HULL[Sea.DESTROYER]);
        }
    }

    @Test public void gunsHitTheChosenTargetInThreeDimensions() {
        Sea w = wide(Sea.BATTLESHIP, Sea.DESTROYER);
        w.ships[1].z = 25;
        for (int i = 0; i < 160 && w.shells.isEmpty(); i++) step(w, 1, Sea.FIRE | Sea.ALL | Sea.helm(0, 0, 0, 0, 2), 0); // Ziel: Platz 1
        assertEquals("nur die vorderen Tuerme reichen hin", 4, w.shells.size());
        step(w, 175, 0, 0);
        assertTrue(w.ships[1].hp < Sea.HULL[Sea.DESTROYER]);
        step(w, 1, 0, 0);
        java.util.Arrays.fill(w.ships[0].guns, 0);
        int had = w.ships[1].hp, aim = w.aimAt(w.ships[0], 80, -30);
        float[] at = w.spot(0, aim);
        assertEquals(80, at[0], 1.5);
        assertEquals(-30, at[1], 1.5);
        step(w, 290, Sea.FIRE | Sea.helm(0, 0, 0, aim & 31, aim >> 5), 0);
        step(w, 175, 0, 0);
        assertEquals("daneben gezielt", had, w.ships[1].hp);
    }

    @Test public void computersPlayThreeDimensionsAndPacketsFit() {
        int ended = 0;
        for (int seed = 0; seed < 25; seed++) {
            Random r = new Random(seed);
            Sea w = new Sea();
            w.count(Game.sea(1) | Game.sized(Game.SEA, 6));
            w.join(0).id = 1;
            w.newRound(r);
            w.ships[0].picked = w.ships[0].bot = true;
            for (int i = 0; w.phase != Game.END; i++) {
                w.advance(r);
                if (i % 200 != 0) continue;
                byte[] data = w.encode();
                assertTrue("" + data.length, data.length < 1300);
                Game back = Game.decode(data);
                assertNotNull(back);
                assertTrue(back.wide());
                assertArrayEquals(data, back.encode());
            }
            if (w.clock < Sea.LIMIT) ended++;
        }
        assertTrue("" + ended, ended > 18);
    }

    @Test public void enemiesAreOnlySeenNearby() {
        Sea w = duel(Sea.BATTLESHIP, Sea.DESTROYER);
        w.ships[0].x = 100;
        w.ships[1].x = 200;
        assertTrue(w.sees(0, 1));
        w.ships[1].x = 100 + Sea.VIEW + 20;
        assertFalse("zu weit weg", w.sees(0, 1));
        assertFalse(w.charted(0, 1));
        assertTrue("Zuschauer sehen alles", w.sees(-1, 1));
        w.ships[1].noisy = 20;
        assertTrue("Muendungsfeuer", w.sees(0, 1));
        w.ships[1].noisy = 0;
        w.ships[0].radar = 100;
        assertTrue("Radar", w.charted(0, 1));
        assertFalse(w.sees(0, 1));
        w.ships[0].radar = 0;
        w.holder[1] = 0;
        w.ships[1].x = w.rig(1) + 20;
        assertTrue("Bohrinsel haelt Ausschau", w.sees(0, 1));
        Sea.Torpedo t = new Sea.Torpedo();
        t.side = 1;
        t.x = 100 + Sea.WAKE + 5;
        assertFalse(w.spies(0, t));
        assertTrue(w.spies(1, t));
        t.x = 120;
        assertTrue(w.spies(0, t));
    }

    @Test public void damagedPartsMatterAndGetRepaired() {
        Sea w = duel(Sea.BATTLESHIP, Sea.DESTROYER);
        w.ships[0].x = 250; // fern von Hafen und Bohrinseln
        while (Math.abs(w.ships[0].x - w.rig(0)) < 40 || Math.abs(w.ships[0].x - w.rig(1)) < 40 || Math.abs(w.ships[0].x - w.rig(2)) < 40) w.ships[0].x -= 5;
        w.ships[1].x = w.width() - 60;
        float top = Sea.top(w.ships[0]);
        w.ships[0].broken[Sea.ENGINE] = Sea.MENDING;
        w.ships[0].broken[Sea.FRONT] = Sea.MENDING;
        w.ships[0].fixing = Sea.ENGINE;
        assertTrue(Sea.top(w.ships[0]) < top * 0.6f);
        step(w, 30, Sea.FIRE | Sea.steer(0, 0, 60), 0);
        assertEquals("klemmt", 0, w.ships[0].guns[0]);
        assertEquals("nur ein Teil auf einmal", Sea.MENDING, w.ships[0].broken[Sea.FRONT]);
        assertEquals(Sea.MENDING - 30, w.ships[0].broken[Sea.ENGINE]);
        w.apply(0, Sea.deal(Sea.MEND + Sea.FRONT));
        assertEquals(Sea.FRONT, w.ships[0].fixing);
        assertArrayEquals(w.encode(), Game.decode(w.encode()).encode());
        step(w, 2 * Sea.MENDING, 0, 0);
        for (int part : w.ships[0].broken) assertEquals(0, part);
    }

    @Test public void someHitsDamageParts() {
        int[] seen = new int[Sea.PARTS];
        for (int k = 0; k < 60; k++) {
            Sea w = duel(Sea.DESTROYER, Sea.BATTLESHIP);
            w.ships[1].x = 125;
            for (int i = 0; i < k; i++) w.advance(random);
            for (int i = 0; i < 300; i++) {
                w.apply(0, Sea.TORPEDO | Sea.steer(0, 0, 0));
                w.advance(random);
                for (int j = 0; j < Sea.PARTS; j++) if (w.ships[1].broken[j] > 0) seen[j]++;
            }
        }
        assertTrue("" + java.util.Arrays.toString(seen), seen[0] + seen[1] + seen[2] > 0);
        assertEquals("in 2D gibt es hinten keine eigenen Waffen", 0, seen[Sea.BACK]);
    }

    @Test public void ordersReachTheTeamAndComputersFollow() {
        for (int mode = 0; mode < 2; mode++) {
            Sea w = new Sea();
            w.count((mode == 1 ? Game.sea(1) : 0) | Game.sized(Game.SEA, 4));
            w.join(0).id = 1;
            w.newRound(random);
            while (w.phase == Game.COUNTDOWN) w.advance(random);
            Sea.Ship me = w.ships[0];
            int mate = -1;
            for (int s = 1; s < 4; s++) if (w.mates(0, s)) mate = s;
            for (int s = 1; s < 4; s++) if (s != mate) w.ships[s].down = 1 << 14; // ungestoert
            float x = w.home(me.side) + Sea.ahead(me.side) * 70, z = mode == 1 ? 60 : 0;
            w.apply(0, w.command(Sea.GATHER, x, z));
            assertEquals(Sea.GATHER, me.order);
            assertEquals(x, me.orderX, 1);
            assertEquals(z, me.orderZ, 1);
            Sea back = (Sea) Game.decode(w.encode());
            assertEquals(Sea.GATHER, back.ships[0].order);
            assertEquals(x, back.ships[0].orderX, 1.1);
            double near = 1e9;
            for (int i = 0; i < Sea.STANDING - 5; i++) {
                w.advance(random);
                near = Math.min(near, w.ships[mate].far(me.orderX, me.orderZ));
            }
            assertTrue(mode + ": " + near, near < 25);
            for (int i = 0; i < 10; i++) w.advance(random);
            assertEquals("verfaellt", 0, me.order);
        }
    }

    @Test public void autopilotVisitsAllWaypointsAndStops() {
        for (int mode = 0; mode < 2; mode++) for (int type = 0; type < Sea.TYPES; type++) for (int half = 0; half < 2; half++) for (int seed = 0; seed < 12; seed++) {
            Random r = new Random(seed);
            Sea w = new Sea();
            w.count((mode == 1 ? Game.sea(1) : 0) | Game.sized(Game.SEA, 2));
            w.join(0).id = 1;
            w.newRound(r);
            while (w.phase == Game.COUNTDOWN) w.advance(r);
            Sea.Ship p = w.ships[0];
            p.type = type;
            p.hp = Sea.HULL[type];
            Route route = new Route();
            float[] nearest = new float[3];
            for (int i = 0; i < 3; i++) {
                float z = mode == 1 ? r.nextInt(300) - 150 : 0;
                assertTrue(route.add(80 + r.nextInt((int) w.width() - 160), z));
                nearest[i] = 1e9f;
            }
            boolean there = false;
            float speed = half == 1 ? 0.57f : 1;
            int steps = 0;
            for (; !there && steps < 40000; steps++) {
                w.ships[1].down = 1 << 14; // ungestoert
                w.clock = 100;
                w.base[0] = w.base[1] = w.full;
                p.hp = Sea.HULL[type];
                java.util.Arrays.fill(p.broken, 0);
                if (steps % 500 < 100) p.broken[Sea.RUDDER] = 50; // auch mit klemmendem Ruder
                for (int i = 0; i < 3; i++) nearest[i] = Math.min(nearest[i], (float) p.far(route.x[i], route.z[i]));
                there = route.steer(w, p, speed);
                w.apply(0, mode == 1 ? Sea.helm(route.thrust, route.rudder, 0, 0, 0) : Sea.steer(there ? 0 : route.way * speed, 0, 0));
                w.advance(r);
                assertEquals(Game.PLAY, w.phase);
            }
            String what = mode + " " + type + " " + half + " " + seed + " " + steps;
            assertTrue(what, there);
            for (float n : nearest) assertTrue(what + " " + n, n < 30);
            for (int i = 0; i < 400; i++) {
                w.ships[1].down = 1 << 14;
                w.clock = 100;
                w.apply(0, mode == 1 ? Sea.helm(0, 0, 0, 0, 0) : Sea.steer(0, 0, 0));
                w.advance(r);
            }
            assertTrue(what, Math.abs(p.v) < 0.01f && p.far(route.x[2], route.z[2]) < 30);
        }
    }

    @Test public void routeKeepsRoomForNewWaypoints() {
        Route route = new Route();
        for (int i = 0; i < Route.MOST; i++) assertTrue(route.add(i, 0));
        assertFalse(route.add(99, 0));
        route.done = 3;
        assertTrue(route.add(99, 0));
        assertEquals(0, route.done);
        assertEquals(3, route.x[0], 0);
        assertEquals(99, route.x[route.size - 1], 0);
        route.done = route.size;
        assertFalse(route.on());
        assertTrue(route.add(5, 0));
        assertEquals(1, route.size);
    }

    @Test public void theBaseFallsAndTheTeamWins() {
        Sea w = duel(Sea.BATTLESHIP, Sea.SUB);
        w.base[1] = 3;
        w.ships[1].x = 30;
        w.ships[0].x = w.home(1) - 50;
        step(w, 1, Sea.FIRE, 0);
        step(w, 150 + Game.RATE, 0, 0);
        assertEquals(Game.END, w.phase);
        assertEquals(0, w.winner);
        assertEquals(1, w.winners());
        assertEquals(1, w.ships[0].wins);
        assertEquals(1, w.ships[1].losses);
    }

    @Test public void theWholeStateSurvivesThePacketAndGoesOnTheSame() {
        for (int seed = 0; seed < 6; seed++) {
            Random r = new Random(seed);
            Sea w = new Sea();
            w.size = 6;
            w.join(0).id = 1;
            w.newRound(r);
            w.ships[0].picked = w.ships[0].bot = true;
            for (int i = 0; i < 3500 && w.phase != Game.END; i++) {
                w.advance(r);
                if (i % 50 != 0) continue;
                byte[] data = w.encode();
                assertTrue("" + data.length, data.length < 1200);
                Game back = Game.decode(data);
                assertNotNull(back);
                assertArrayEquals(data, back.encode());
                if (i % 500 == 0) for (int n = 0; n < data.length; n += 7) assertNull(Game.decode(java.util.Arrays.copyOf(data, n)));
            }
        }
    }

    @Test public void computersFinishTheirGamesFairly() {
        int[] wins = new int[2];
        int long_ = 0;
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed);
            Sea w = new Sea();
            w.size = 4;
            w.join(0).id = 1;
            w.newRound(r);
            w.ships[0].picked = w.ships[0].bot = true;
            while (w.phase != Game.END) w.advance(r);
            if (w.clock >= Sea.LIMIT) long_++;
            if (w.winner >= 0) wins[w.ships[w.winner].side]++;
        }
        assertTrue("Zeit um: " + long_, long_ < 10);
        assertTrue(wins[0] + " zu " + wins[1], Math.abs(wins[0] - wins[1]) < 28);
    }
}
