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

    @Test public void everyStartItemCanBeChosen() {
        for (int first = 1; first <= Cannon.GIFTS.length; first++) {
            Cannon c = running(2, 2);
            assertTrue("eine Rollbombe hat jeder", c.guns[0].stock[Cannon.ROLL] >= 1 && c.guns[1].stock[Cannon.ROLL] >= 1);
            c.next = Game.CANNON;
            c.guns[0].losses = 5;
            c.guns[1].hp = 100;
            c.guns[0].hp = 0;
            while (c.phase == Game.PLAY) c.advance(random);
            assertEquals(2, c.picks(0));
            int second = first % Cannon.GIFTS.length + 1;
            c.pick(0, first | second << 4);
            assertEquals(Cannon.GIFTS[first - 1], c.guns[0].gift);
            assertEquals(Cannon.GIFTS[second - 1], c.guns[0].gift2);
            c.newRound(random);
            assertTrue(c.guns[0].stock[Cannon.GIFTS[first - 1]] >= 2 && c.guns[0].stock[Cannon.GIFTS[second - 1]] >= 2);
        }
    }

    @Test public void theGuardShootsDownWhatComesClose() {
        int[] kinds = {Cannon.SHELL, Cannon.CLUSTER, Cannon.BOUNCE, Cannon.SEEK, Cannon.HAIL, Cannon.ROLL, Cannon.BAT, Cannon.BIG, Cannon.STRIKE};
        for (int kind : kinds) for (int n = 0; n < 12; n++) {
            Cannon c = running(2, 2);
            int me = on(c), foe = 1 - me;
            Cannon.Gun g = c.guns[me], f = c.guns[foe];
            c.apply(me, Cannon.AIMED | 512 | Cannon.bits(Cannon.GUARD) | Cannon.FIRE);
            assertTrue("kostet den Schuss", c.shells.isEmpty() && g.fired && !g.can(Cannon.GUARD));
            assertEquals(3, g.guard);
            while (on(c) != foe) c.advance(random);
            c.clouds.clear();
            c.wind = 0;
            g.hp = 100;
            int angle = f.side == 0 ? 360 : 664, before = g.hp;
            if (kind < Cannon.KINDS) f.stock[kind] = 1;
            else f.talent = World.TINKERER;
            int input = kind == Cannon.STRIKE ? Math.round(g.x * 1023 / Cannon.W) : angle | power(c, f, angle, g.x) << Cannon.POWER;
            c.apply(foe, Cannon.AIMED | input | Cannon.bits(kind) | Cannon.FIRE);
            assertEquals(kind, c.shells.get(0).kind);
            for (int i = 0; i < 1200 && !c.shells.isEmpty(); i++) {
                c.advance(random);
                byte[] data = c.encode();
                assertArrayEquals(data, Game.decode(data).encode());
            }
            int lost = before - g.hp;
            if (kind == Cannon.BIG) assertTrue("Dicke Bombe: " + lost, lost >= 8 && lost <= 40);
            else if (kind == Cannon.STRIKE) assertTrue("Luftschlag kommt durch", lost > 0);
            else assertEquals("Geschoss " + kind, 0, lost);
        }
    }

    @Test public void theGuardLastsThreeEnemyTurns() {
        Cannon c = running(2, 2);
        int me = on(c);
        c.apply(me, Cannon.AIMED | 512 | Cannon.bits(Cannon.GUARD) | Cannon.FIRE);
        for (int left = 3; left >= 1; left--) {
            while (on(c) != 1 - me) c.advance(random);
            assertEquals(left, c.guns[me].guard);
            while (on(c) != me) c.advance(random);
        }
        assertEquals(0, c.guns[me].guard);
        c.apply(me, Cannon.AIMED | 512 | Cannon.bits(Cannon.GUARD));
        assertEquals("nur einmal", Cannon.SHELL, c.guns[me].weapon);
        c.newRound(random);
        assertTrue(c.guns[me].can(Cannon.GUARD));
    }

    @Test public void ghostsBlowEachOtherAway() {
        for (float apart : new float[] {0, 3, 8, 12}) {
            Cannon c = running(6, 6);
            Cannon.Gun a = c.guns[0], b = null;
            for (int s = 1; s < 6; s++) if (c.guns[s].side != a.side) b = c.guns[s];
            a.hp = b.hp = 0;
            a.gx = 60;
            b.gx = 60 + apart;
            a.gy = b.gy = 40;
            c.apply(0, Cannon.SPIRIT | Cannon.FIRE);
            for (int i = 0; i < 20; i++) c.advance(random);
            float moved = (float) Math.hypot(b.gx - 60 - apart, b.gy - 40);
            assertTrue(apart + ": " + moved, apart > Cannon.GUST ? moved == 0 : moved > 2 && moved < 8);
            assertEquals("wer blaest, bleibt stehen", 60, a.gx, 0);
        }
    }

    @Test public void theGunshipComesOnceWhenLifeIsLow() {
        int plain = 0, guarded = 0;
        for (int n = 0; n < 40; n++) {
            Cannon c = running(6, 6);
            int me = on(c), hurt = 0;
            Cannon.Gun g = c.guns[me];
            assertTrue(!g.can(Cannon.GUNSHIP));
            Cannon.Shell m = new Cannon.Shell(); // ein Treffer, der nur wenig uebrig laesst
            m.x = g.x;
            m.y = g.y + 4;
            m.vy = -0.5f;
            for (int s = 0; s < 6; s++) if (c.guns[s].side != g.side) m.owner = s;
            g.hp = 50;
            c.shells.add(m);
            while (!c.shells.isEmpty()) c.advance(random);
            assertTrue(g.hp + " Leben", g.hp > 0 && g.hp <= Cannon.WEAK && g.can(Cannon.GUNSHIP));
            for (Cannon.Gun o : c.guns) {
                if (o == g) continue;
                o.hp = 100;
                o.guard = n % 2 == 0 || o.side == g.side ? 0 : 3;
            }
            c.apply(me, Cannon.AIMED | 512 | Cannon.bits(Cannon.GUNSHIP) | Cannon.FIRE);
            assertEquals(Cannon.GUNSHIP, c.shells.get(0).kind);
            assertTrue("nur einmal", !g.can(Cannon.GUNSHIP));
            int grenades = 0;
            java.util.Set<Cannon.Shell> seen = new java.util.HashSet<>();
            for (int i = 0; i < 900 && !c.shells.isEmpty(); i++) {
                c.advance(random);
                for (Cannon.Shell b : c.shells) if (b.kind == Cannon.GRENADE && seen.add(b)) grenades++;
                byte[] data = c.encode();
                assertArrayEquals(data, Game.decode(data).encode());
            }
            assertTrue(c.shells.isEmpty());
            assertEquals("eine je Gegner", 3, grenades);
            for (int s = 0; s < 6; s++) {
                Cannon.Gun o = c.guns[s];
                if (o.side == g.side) assertEquals("das eigene Team bleibt heil", o == g ? g.hp : 100, o.hp);
                else {
                    hurt += 100 - o.hp;
                    assertTrue("alle bekommen etwas ab", o.hp < 100);
                }
            }
            if (n % 2 == 0) plain += hurt;
            else guarded += hurt;
        }
        System.out.println("AC-130: je Gegner " + plain / 60 + ", mit Abwehr " + guarded / 60);
        assertTrue(plain / 60 >= 28 && plain / 60 <= 50);
        assertTrue(guarded / 60 >= 4 && guarded / 60 <= 22);
    }

    @Test public void parachuteSavesOnceFromADeepFall() {
        Cannon c = running(2, 2);
        Cannon.Gun g = c.guns[0];
        assertEquals(1, g.chutes);
        int left = (int) (g.x * Cannon.FINE) - 8;
        for (int fall = 0; fall < 4; fall++) {
            int deep = fall == 0 ? 2 : 10; // erst nur ein kleiner Absatz
            g.y = c.height(g.x);
            for (int i = left; i < left + 17; i++) c.ground[i] = (short) (c.ground[i] + deep * 4);
            g.y = c.height(g.x);
            for (int i = left; i < left + 17; i++) c.ground[i] = (short) (c.ground[i] - deep * 4);
            if (fall == 3) g.chutes = 2;
            boolean opened = false;
            int hp = g.hp;
            for (int i = 0; i < 120; i++) {
                c.advance(random);
                opened |= g.open;
                byte[] data = c.encode();
                assertArrayEquals(data, Game.decode(data).encode());
            }
            assertEquals(c.height(g.x), g.y, 0.05);
            assertTrue(!g.open);
            assertEquals("Sturz " + fall, fall == 1 || fall == 3, opened);
            assertEquals("Schaden bei Sturz " + fall, fall == 2, g.hp < hp);
        }
        assertEquals(1, g.chutes);
        int me = on(c);
        g = c.guns[me];
        g.chutes = 0;
        c.clouds.clear();
        c.clouds.add(new float[] {g.x, 36, 0, Cannon.CHUTE});
        c.apply(me, aim(512, 200, 0) | Cannon.FIRE);
        for (int i = 0; i < 60; i++) c.advance(random);
        assertEquals(1, g.chutes);
    }

    @Test public void theRollerRunsDownhill() {
        int long1 = 0;
        for (int n = 0; n < 60; n++) {
            Cannon c = running(2, 2);
            int me = on(c);
            Cannon.Gun g = c.guns[me], f = c.guns[1 - me];
            boolean target = n % 3 == 0;
            g.x = g.side == 0 ? 4 : 116;
            f.x = target ? f.side == 0 ? 37 : 83 : f.side == 0 ? 4 : 116;
            f.y = c.height(f.x);
            g.y = c.height(g.x);
            Cannon.Shell m = new Cannon.Shell();
            m.kind = Cannon.ROLL;
            m.owner = me;
            m.x = f.side == 0 ? 46 : 74; // auf dem Hang zum Gegner hin
            m.y = c.height(m.x) + 1;
            m.vy = -0.3f;
            c.shells.add(m);
            float start = 0, high = c.height(m.x);
            for (int i = 0; i < 1000 && !c.shells.isEmpty(); i++) {
                c.advance(random);
                if (m.count > 0 && start == 0) start = m.x;
                byte[] data = c.encode();
                assertArrayEquals(data, Game.decode(data).encode());
            }
            assertTrue("explodiert", c.shells.isEmpty());
            assertTrue("bergab " + high + " " + m.y + " bei " + m.x, m.y - 0.7f < high + 1); // mit Schwung auch ueber eine kleine Kuppe
            if (Math.abs(m.x - start) > 5) long1++;
            if (target) assertTrue("trifft den im Weg, " + m.x + " statt " + f.x, f.hp < 80);
        }
        assertTrue("" + long1, long1 > 45);
        Cannon c = running(2, 2);
        int me = on(c);
        c.guns[me].stock[Cannon.ROLL] = 1;
        c.apply(me, Cannon.AIMED | 400 | 150 << Cannon.POWER | Cannon.bits(Cannon.ROLL) | Cannon.FIRE);
        assertEquals(Cannon.ROLL, c.shells.get(0).kind);
        assertEquals(0, c.guns[me].stock[Cannon.ROLL]);
    }

    @Test public void heartsInCloudsGiveHalfTheLifeBack() {
        for (int[] hp : new int[][] {{20, 70}, {80, 100}, {100, 100}}) {
            Cannon c = running(2, 2);
            int me = on(c);
            Cannon.Gun g = c.guns[me];
            g.hp = hp[0];
            c.clouds.add(new float[] {g.x, 36, 0, Cannon.HEART});
            assertArrayEquals(c.encode(), Game.decode(c.encode()).encode());
            c.apply(me, aim(512, 200, 0) | Cannon.FIRE);
            for (int i = 0; i < 60; i++) c.advance(random);
            assertEquals(hp[1], g.hp);
            assertEquals("wer nichts braucht, laesst es drin", hp[0] == 100 ? Cannon.HEART : 0, c.clouds.get(0)[3], 0);
        }
        int hearts = 0, all = 0;
        for (int n = 0; n < 60; n++) {
            Cannon c = running(2, 2);
            for (int i = 0; i < 6000 && c.phase == Game.PLAY; i++) {
                int before = c.clouds.size();
                c.advance(random);
                if (c.clouds.size() <= before) continue;
                all++;
                if (c.clouds.get(c.clouds.size() - 1)[3] == Cannon.HEART) hearts++;
            }
        }
        assertTrue(hearts + " von " + all, hearts * 100 > all * 15 && hearts * 100 < all * 35);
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
            c.count(022222222 | dry * Game.DRY);
            assertEquals(2, c.size);
            Cannon.Gun g = c.guns[0];
            java.util.Arrays.fill(c.ground, (short) (Cannon.FLOOR * 4));
            g.chutes = 0;
            for (int i = 0; i < 60; i++) c.advance(random);
            assertEquals(Cannon.FLOOR, g.y, 0.1);
            assertEquals(dry == 1, g.alive());
            assertEquals(dry == 1, Game.decode(c.encode()).sizes == (022222222 | Game.DRY));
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
