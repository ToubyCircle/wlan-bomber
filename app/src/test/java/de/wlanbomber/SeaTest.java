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
        for (Sea.Ship p : w.ships) if (p != null) p.safe = 0;
        w.ships[0].x = 100;
        w.ships[1].x = 130;
        w.ships[1].dir = -1;
        w.crates.clear();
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
        for (int i = 0; i < 3 * Game.RATE + 1; i++) w.advance(random);
        assertEquals("alle haben gewaehlt", Game.PLAY, w.phase);
        assertEquals(Sea.HULL[Sea.BATTLESHIP], w.ships[1].hp);
        w.apply(0, Sea.DESTROYER + 1 << Sea.CHOOSE);
        assertEquals("unterwegs wechselt man nicht", Sea.SUB, w.ships[0].type);
    }

    @Test public void theDestroyerIsFasterThanTheBattleship() {
        Sea w = duel(Sea.BATTLESHIP, Sea.DESTROYER);
        step(w, 100, Sea.steer(-1, 0, 0), Sea.steer(1, 0, 0));
        assertTrue(100 - w.ships[0].x < 0.8f * (w.ships[1].x - 130));
        step(w, 3000, Sea.steer(1, 0, 0), Sea.steer(1, 0, 0));
        assertTrue("nicht in die Basis hinein", w.ships[1].x <= Sea.home(1) - Sea.FORT);
    }

    @Test public void onlySubmarinesDiveAndAirRunsOut() {
        Sea w = duel(Sea.SUB, Sea.DESTROYER);
        int down = Sea.steer(0, 1, 0);
        step(w, 150, down, down);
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
            assertTrue("muss auftauchen", i < 200);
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
        foe.sonar = 10;
        assertTrue("Sonar", w.sees(1, 0));
        foe.sonar = 0;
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
        step(w, 90, 0, 0);
        assertEquals(0, w.torpedoes.size());
        assertEquals(Sea.HULL[Sea.BATTLESHIP] - 17, w.ships[1].hp);
        w = duel(Sea.SUB, Sea.SUB);
        w.ships[0].y = w.ships[1].y = 10;
        step(w, 1, Sea.TORPEDO, 0);
        step(w, 90, 0, 0);
        assertEquals(Sea.HULL[Sea.SUB] - 12, w.ships[1].hp);
        w = duel(Sea.SUB, Sea.SUB);
        w.ships[0].y = 2;
        w.ships[1].y = 14; // darunter hindurch
        step(w, 1, Sea.TORPEDO, 0);
        step(w, 90, 0, 0);
        assertEquals(Sea.HULL[Sea.SUB], w.ships[1].hp);
    }

    @Test public void battleshipShellsHurtBasesAndDestroyersMost() {
        Sea w = duel(Sea.BATTLESHIP, Sea.DESTROYER);
        step(w, 1, Sea.FIRE, 0);
        assertEquals(3, w.shells.size());
        assertEquals("Nachladen passt ins Paket", w.ships[0].gun, ((Sea) Game.decode(w.encode())).ships[0].gun);
        step(w, 60, 0, 0);
        assertTrue("" + w.ships[1].hp, w.ships[1].hp <= Sea.HULL[Sea.DESTROYER] - 14);
        w.ships[1].x = 40;
        w.ships[0].x = Sea.home(1) - 50;
        w.ships[0].gun = 0;
        w.shells.clear();
        step(w, 1, Sea.FIRE, 0);
        step(w, 80, 0, 0);
        assertEquals("drei Granaten", w.full - 12, w.base[1]);
        w = duel(Sea.DESTROYER, Sea.DESTROYER);
        w.ships[1].x = 40;
        w.ships[0].x = Sea.home(1) - 36;
        step(w, 1, Sea.FIRE, 0);
        step(w, 60, 0, 0);
        assertEquals(w.full - 1, w.base[1]);
    }

    @Test public void aimingByHandHitsThatSpot() {
        Sea w = duel(Sea.BATTLESHIP, Sea.DESTROYER);
        step(w, 1, Sea.FIRE | Sea.steer(0, 0, -64), 0);
        float want = w.ships[0].x - 64 * Sea.RANGE[Sea.BATTLESHIP] / 127;
        for (int i = 0; i < 100 && !w.shells.isEmpty(); i++) step(w, 1, 0, 0);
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
        step(w, 90, 0, 0);
        assertTrue(w.ships[1].hp < Sea.HULL[Sea.SUB]);
        assertEquals("sich selbst nicht", Sea.HULL[Sea.DESTROYER], w.ships[0].hp);
        w = duel(Sea.DESTROYER, Sea.BATTLESHIP);
        w.ships[1].x = 100;
        step(w, 1, Sea.CHARGE, 0);
        step(w, 120, 0, 0);
        assertEquals(Sea.HULL[Sea.BATTLESHIP], w.ships[1].hp);
    }

    @Test public void sunkShipsReturnToTheirBaseAndLaterIfABattleshipBlocksIt() {
        for (int blocked = 0; blocked < 2; blocked++) {
            Sea w = duel(Sea.SUB, Sea.BATTLESHIP);
            w.ships[1].x = 105;
            w.ships[0].hp = 1;
            w.battery[0] = 100;
            w.ships[1].item = w.ships[1].item2 = Sea.SONAR; // kein Platz fuer die Kiste
            step(w, 1, 0, Sea.FIRE);
            for (int i = 0; w.ships[0].down == 0; i++) {
                step(w, 1, 0, 0);
                assertTrue(i < 60);
            }
            assertEquals("das kostet die Basis Kraft", w.full - Sea.LOSS, w.base[0]);
            assertEquals(1, w.ships[1].downs);
            assertEquals("Wrackteile", 1, w.crates.size());
            w.shells.clear();
            w.ships[1].x = blocked == 1 ? Sea.home(0) + 50 : 150;
            w.apply(0, Sea.DESTROYER + 1 << Sea.CHOOSE);
            int ticks = 0;
            for (; w.ships[0].down > 0; ticks++) step(w, 1, 0, 0);
            assertEquals(Sea.PAUSE + blocked * Sea.BLOCKADE, ticks, 3);
            assertEquals(Sea.DESTROYER, w.ships[0].type);
            assertEquals(Sea.HULL[Sea.DESTROYER], w.ships[0].hp);
            assertTrue(Math.abs(w.ships[0].x - Sea.home(0)) < 30);
        }
    }

    @Test public void itemsDoWhatTheyPromise() {
        Sea w = duel(Sea.DESTROYER, Sea.BATTLESHIP);
        Sea.Ship me = w.ships[0], foe = w.ships[1];
        Sea.Crate c = new Sea.Crate();
        c.x = me.x;
        c.kind = Sea.SMOKE;
        c.life = 100;
        w.crates.add(c);
        step(w, 1, 0, 0);
        assertEquals("aufgesammelt", Sea.SMOKE, me.item);
        assertTrue(w.sees(1, 0));
        step(w, 1, Sea.USE, 0);
        assertEquals(0, me.item);
        assertFalse("im Nebel", w.sees(1, 0));
        foe.x = 180;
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
        assertEquals("gepanzert", Sea.HULL[Sea.BATTLESHIP] - 18, foe.hp);
        foe.type = Sea.SUB;
        foe.hp = 15;
        foe.y = 8;
        foe.x = 60;
        foe.armor = 0;
        me.item = Sea.PLANE;
        step(w, 1, Sea.USE, 0);
        step(w, 250, 0, 0);
        assertTrue("Flugzeug trifft U-Boot", foe.hp < 15);
    }

    @Test public void rigsAreTakenRepairShipsAndWearDownTheOtherBase() {
        Sea w = duel(Sea.DESTROYER, Sea.BATTLESHIP);
        Sea.Ship me = w.ships[0], foe = w.ships[1];
        me.x = Sea.rig(0);
        foe.x = Sea.rig(0) + 5;
        me.safe = foe.safe = 100000;
        step(w, 60, 0, 0);
        assertEquals("umkaempft", 0, w.seized[0]);
        foe.x = 290;
        step(w, Sea.SEIZE - 1, 0, 0);
        assertEquals(-1, w.holder[0]);
        step(w, 1, 0, 0);
        assertEquals(0, w.holder[0]);
        assertEquals(1, w.lead(0));
        int had = w.base[1];
        me.hp = 10;
        step(w, 20 * Game.RATE, 0, 0);
        assertTrue("repariert", me.hp > 30);
        assertTrue(w.base[1] < had);
        assertEquals(w.full, w.base[0]);
        me.x = 200;
        foe.x = Sea.rig(0);
        step(w, Sea.SEIZE, 0, 0);
        assertEquals("zuerst neutral", -1, w.holder[0]);
        step(w, Sea.SEIZE, 0, 0);
        assertEquals(1, w.holder[0]);
    }

    @Test public void fastSubmarinesAreHeard() {
        Sea w = duel(Sea.SUB, Sea.DESTROYER);
        Sea.Ship sub = w.ships[0];
        sub.y = 12;
        step(w, 60, Sea.steer(-0.5f, 0, 0), 0);
        w.ships[1].x = sub.x + 25;
        assertFalse("Schleichfahrt", w.sees(1, 0));
        step(w, 60, Sea.steer(-1, 0, 0), 0);
        w.ships[1].x = sub.x + 25;
        assertTrue("volle Kraft", w.sees(1, 0));
        w.ships[1].x = sub.x + 50;
        assertFalse("zu weit weg", w.sees(1, 0));
    }

    @Test public void theBaseFallsAndTheTeamWins() {
        Sea w = duel(Sea.BATTLESHIP, Sea.SUB);
        w.base[1] = 3;
        w.ships[1].x = 30;
        w.ships[0].x = Sea.home(1) - 50;
        step(w, 1, Sea.FIRE, 0);
        step(w, 60 + Game.RATE, 0, 0);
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
        assertTrue("Zeit um: " + long_, long_ < 6);
        assertTrue(wins[0] + " zu " + wins[1], Math.abs(wins[0] - wins[1]) < 28);
    }
}
