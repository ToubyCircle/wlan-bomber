package de.wlanbomber;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class RaceTest {
    private final Random random = new Random(4);

    private Race race(int humans, int round) {
        Race r = new Race();
        r.round = round - 1;
        for (int s = 0; s < humans; s++) r.join(s).id = 100 + s;
        r.newRound(random);
        while (r.phase == Game.COUNTDOWN) r.advance(random);
        return r;
    }

    /** Einfacher Fahrer: haelt sich an die Mitte, driftet in Kurven. */
    private static int drive(Race r, Race.Kart k) {
        Track t = r.track();
        int i = t.nearest(k.x, k.y), at = t.next(i, 12);
        float off = Race.wrap((float) Math.atan2(t.y[at] - k.y, t.x[at] - k.x) - k.angle);
        return Race.steering(Math.round(off * 14)) | (Math.abs(off) > 0.5f ? Race.DRIFT : 0) | Race.USE;
    }

    @Test public void tracksAreWideEnoughAndClosed() {
        for (int n = 0; n < Track.count(); n++) {
            Track t = Track.get(n);
            assertTrue(t.name + " " + t.count, t.count > 200 && t.count < 500);
            for (int i = 0; i < t.count; i++) {
                assertEquals(t.name + " Bogen bei " + i, 0, Race.wrap(t.dir[(i + 1) % t.count] - t.dir[i]), 0.3f);
                for (int j = 0; j < t.count; j++) {
                    int along = Math.min(Math.floorMod(i - j, t.count), Math.floorMod(j - i, t.count));
                    if (along > 25) assertTrue(t.name + " zu eng: " + i + "/" + j, Math.hypot(t.x[i] - t.x[j], t.y[i] - t.y[j]) > 2 * Track.HALF + 14);
                }
                for (int side = -40; side <= 40; side += 20) {
                    int g = t.ground(t.beside(i, side, true), t.beside(i, side, false));
                    assertTrue(g != Track.OFF && g != Track.WALL);
                }
            }
        }
    }

    @Test public void botsFinishEveryTrack() {
        for (int n = 1; n <= Track.count(); n++) {
            Race r = race(1, n);
            int ticks = 0;
            while (r.phase == Game.PLAY) {
                r.apply(0, drive(r, r.karts[0]));
                r.advance(random);
                ticks++;
            }
            StringBuilder s = new StringBuilder(r.track().name + ": ");
            for (int k = 0; k < Game.SLOTS; k++) s.append(r.racer(k).time / 30).append("s Platz ").append(r.racer(k).finish).append("  ");
            System.out.println(s);
            assertTrue(s.toString(), ticks > 45 * 30 && ticks < 150 * 30);
            for (int k = 0; k < Game.SLOTS; k++) assertTrue(r.racer(k).finish > 0);
            assertTrue(r.karts[0].time > 0);
        }
    }

    @Test public void backwardsAndStandingDoNotCount() {
        Race r = race(1, 1);
        r.karts[0].angle = r.karts[0].course = Race.wrap(r.karts[0].angle + (float) Math.PI);
        for (int i = 0; i < 600; i++) {
            Track t = r.track();
            Race.Kart k = r.karts[0];
            int at = Math.floorMod(t.nearest(k.x, k.y) - 10, t.count);
            float off = Race.wrap((float) Math.atan2(t.y[at] - k.y, t.x[at] - k.x) - k.angle);
            r.apply(0, Race.steering(Math.round(off * 14)));
            r.advance(random);
        }
        assertEquals(0, r.karts[0].lap);
        assertEquals(Game.SLOTS, r.karts[0].place);
    }

    @Test public void endsEvenIfNobodyDrives() {
        Race r = race(2, 2);
        int ticks = 0;
        while (r.phase == Game.PLAY) {
            r.apply(0, Race.BRAKE);
            r.apply(1, 3);
            r.advance(random);
            assertTrue(++ticks <= Race.LIMIT);
        }
        int sum = 0;
        for (int s = 0; s < Game.SLOTS; s++) sum += r.racer(s).finish;
        assertEquals(21, sum);
        assertEquals("unter mehreren Mitspielern gewinnt der beste, auch hinter dem Computer", 1, r.karts[0].wins + r.karts[1].wins);
        assertEquals(1, r.karts[r.champion()].wins);
        assertEquals(1, r.karts[1 - r.champion()].losses);
    }

    @Test public void itemsHitAndShieldProtects() {
        Race r = race(2, 1);
        Race.Kart a = r.karts[0], b = r.karts[1];
        for (Race.Kart bot : r.bots) if (bot != null) bot.x = bot.y = 0;
        b.shield = 100;
        r.oils.add(new float[] {b.x, b.y, 100});
        r.advance(random);
        assertEquals(0, b.spin);
        assertEquals(0, b.shield);
        assertEquals("verbraucht", 0, r.oils.size());
        b.safe = 0;
        r.oils.add(new float[] {b.x, b.y, 100});
        r.advance(random);
        assertTrue(b.spin > 0);
        a.item = Race.STORM;
        r.apply(0, Race.USE);
        assertTrue(b.slow > 0 && a.slow == 0 && a.item == 0);
        a.item = Race.TURBO;
        r.apply(0, Race.USE);
        assertTrue(a.boost > 30);
    }

    @Test public void ballFindsTheOneAhead() {
        Race r = race(2, 1);
        Race.Kart a = r.karts[0], b = r.karts[1];
        Track t = r.track();
        for (int s = 2; s < Game.SLOTS; s++) r.bots[s].finish = 5;
        a.x = t.x[20];
        a.y = t.y[20];
        a.angle = t.dir[20];
        b.x = t.x[60];
        b.y = t.y[60];
        a.mark = b.mark = 1;
        a.lap = b.lap = 1;
        a.item = Race.BALL;
        a.place = 2;
        b.place = 1;
        r.apply(0, Race.USE);
        for (int i = 0; i < 100 && b.spin == 0; i++) r.advance(random);
        assertTrue(b.spin > 0);
        assertEquals(0, a.spin);
    }

    @Test public void survivesEncodingAndPrediction() {
        Race r = race(3, 3);
        for (int i = 0; i < 900; i++) {
            for (int s = 0; s < 3; s++) r.apply(s, drive(r, r.karts[s]));
            r.advance(random);
            byte[] b = r.encode();
            assertTrue("passt in ein Paket: " + b.length, b.length < 1200);
            Race copy = (Race) Game.decode(b);
            assertArrayEquals(b, copy.encode());
            // Vorausberechnung und Regeln fahren exakt gleich
            int input = random.nextInt(128) & ~Race.USE; // Items wirken nur beim fuehrenden Geraet
            Race other = (Race) Game.decode(b);
            copy.predict(1, input);
            other.apply(1, input);
            assertEquals(other.karts[1].x, copy.karts[1].x, 0);
            assertEquals(other.karts[1].angle, copy.karts[1].angle, 0);
        }
        byte[] good = r.encode();
        for (int i = 0; i < 20000; i++) {
            byte[] bad = good.clone();
            for (int n = random.nextInt(4); n >= 0; n--) bad[random.nextInt(bad.length)] = (byte) random.nextInt();
            Game g = Game.decode(bad);
            if (!(g instanceof Race)) continue;
            g.predict(0 , 3);
            if (((Race) g).karts[0] != null) g.encode();
        }
    }

    private static void place(Race r, int slot, int at, float side) {
        Race.Kart k = r.racer(slot);
        Track t = r.track();
        k.x = t.beside(at, side, true);
        k.y = t.beside(at, side, false);
        k.angle = k.course = t.dir[at];
        k.mark = t.sector(at);
        k.lap = 1;
    }

    @Test public void rampsCarryAcrossAndHolesCostTime() {
        for (int n = 1; n <= Track.count(); n++) {
            Race r = race(1, n);
            Track t = r.track();
            Race.Kart k = r.karts[0];
            for (int i = 0; i < t.ramps.length; i += 2) {
                for (float speed = 1; speed <= 5; speed += 2) for (int side = -1; side <= 1; side++) {
                    if (t.ramps[i] >= t.count && side != 0) continue;
                    place(r, 0, t.ramps[i], side * 14);
                    k.speed = speed;
                    k.boost = speed > 4 ? 40 : 0;
                    k.z = k.vz = k.fall = 0;
                    boolean flew = false;
                    for (int s = 0; s < 45; s++) {
                        r.drive(k, r.autopilot(k));
                        flew |= k.flying();
                        assertEquals(t.name + " Schanze " + i + " Tempo " + speed + " Seite " + side, 0, k.fall);
                    }
                    assertTrue(flew);
                }
            }
            if (t.holes.isEmpty()) continue;
            int hole = t.holes.get(0)[0];
            place(r, 0, hole + 2, Track.HALF - 6);
            k.z = 0;
            k.speed = 3;
            r.drive(k, 0);
            assertTrue(t.name, k.fall > 0);
            for (int s = 0; s < Race.FALL; s++) r.drive(k, 0);
            assertEquals(0, k.fall);
            int g = t.ground(k.x, k.y);
            assertTrue(t.name + " wieder auf der Strasse", g != Track.HOLE && g != Track.RAMP && g != Track.WALL);
        }
    }

    @Test public void winnerWearsTheCrownAndRunnerIsFaster() {
        Race r = race(2, 1);
        r.karts[1].finish = 1;
        r.karts[0].finish = 2;
        r.phase = Game.END;
        r.newRound(random);
        r = (Race) Game.decode(r.encode());
        for (int s = 0; s < Game.SLOTS; s++) assertEquals(s == 1, r.racer(s).crown);
        float[] speed = new float[2];
        for (int i = 0; i < 2; i++) {
            r = race(1, 1);
            Race.Kart k = r.karts[0];
            k.talent = i == 0 ? 0 : World.RUNNER;
            place(r, 0, 5, 0);
            for (int t = 0; t < 60; t++) {
                r.drive(k, r.autopilot(k));
                speed[i] = Math.max(speed[i], k.speed);
            }
        }
        assertTrue(speed[0] + " " + speed[1], speed[1] > speed[0] * 1.08f);
    }

    @Test public void threeItemsInAnyOrder() {
        Race r = race(1, 1);
        Race.Kart k = r.karts[0];
        Track t = r.track();
        for (int n = 1; n <= 4; n++) { // vier Kisten, aber nur drei Plaetze
            place(r, 0, 5, 0);
            k.x = t.boxes[0];
            k.y = t.boxes[1];
            r.gone[0] = 0;
            for (Race.Kart b : r.bots) if (b != null) b.x = b.y = 500;
            r.advance(random);
            for (int i = 0; i < Race.ROLL; i++) r.advance(random);
            assertEquals(n >= 1, k.item > 0);
            assertEquals(n >= 2, k.item2 > 0);
            assertEquals(n >= 3, k.item3 > 0);
        }
        k.item = Race.SHIELD;
        k.item2 = Race.TURBO;
        k.item3 = Race.OIL;
        k = (r = (Race) Game.decode(r.encode())).karts[0];
        r.apply(0, Race.NEXT);
        assertEquals("1 2 4", k.item + " " + k.item2 + " " + k.item3);
        k.spin = k.fall = 0;
        r.apply(0, Race.USE);
        assertTrue(k.boost > 30);
        assertEquals("2 4 0", k.item + " " + k.item2 + " " + k.item3);
        r.apply(0, Race.NEXT);
        assertEquals("4 2 0", k.item + " " + k.item2 + " " + k.item3);
        r.apply(0, Race.USE);
        r.apply(0, Race.NEXT); // mit einem Item aendert sich nichts
        assertEquals("2 0 0", k.item + " " + k.item2 + " " + k.item3);
        assertTrue(k.shield > 0);
    }

    @Test public void rocketsEveryTwentySeconds() {
        for (int lead = 0; lead < 2; lead++) {
            Race r = race(1, 1);
            Race.Kart k = r.karts[0];
            int hits = 0;
            place(r, 0, 60, 0);
            for (int s = 1; s < Game.SLOTS; s++) place(r, s, lead == 1 ? 60 - 8 * s : 60 + 8 * s, 0);
            r.advance(random);
            assertEquals(lead == 1 ? 1 : 6, k.place);
            r.apply(0, Race.ROCKETS);
            assertTrue("nicht fuer alle", r.balls.isEmpty());
            k.talent = World.SEEKER;
            k.rockets = 0;
            k.item = Race.OIL;
            r.apply(0, Race.ROCKETS);
            assertEquals(Race.VOLLEY, r.balls.size());
            assertEquals("Item bleibt", Race.OIL, k.item);
            r = (Race) Game.decode(r.encode());
            k = r.karts[0];
            assertTrue(r.balls.get(0).small && k.rockets == Race.RELOAD);
            boolean[] spun = new boolean[Game.SLOTS];
            for (int i = 0; i < Race.RELOAD - 1; i++) {
                r.apply(0, r.autopilot(k) | Race.ROCKETS);
                r.advance(random);
                for (int s = 1; s < Game.SLOTS && i < 150; s++) if (r.racer(s).spin > 0 && !spun[s]) {
                    spun[s] = true;
                    hits++;
                }
                assertTrue("noch nicht bereit", i < 200 || r.balls.stream().noneMatch(b -> b.small));
            }
            System.out.println("Raketen, " + (lead == 1 ? "vorn" : "hinten") + ": " + hits + " Treffer");
            assertTrue("Treffer: " + hits, hits >= 2);
            assertEquals(1, k.rockets);
        }
    }

    @Test public void trickGivesBoost() {
        for (int trick = 0; trick < 2; trick++) {
            Race r = race(1, 1);
            Race.Kart k = r.karts[0];
            place(r, 0, r.track().ramps[0], 0);
            k.speed = 3.5f;
            for (int s = 0; s < 8; s++) r.drive(k, 0);
            assertTrue(k.flying());
            r.drive(k, trick == 1 ? Race.DRIFT : 0);
            while (k.flying()) r.drive(k, 0);
            assertEquals(trick == 1, k.boost > 20);
        }
    }

    @Test public void shortcutCountsAndIsShorter() {
        for (int n = 1; n <= Track.count(); n++) {
            Race r = race(1, n);
            Track t = r.track();
            int[] ticks = new int[2];
            for (int way = 0; way < 2; way++) {
                Race.Kart k = r.karts[0];
                k.lane = way == 0 ? 1 : 2; // Runde 1: der zweite nimmt die Abkuerzung
                place(r, 0, t.leave - 12, 0);
                k.speed = Race.TOP;
                k.z = k.vz = k.boost = 0;
                int from = r.progress(k), goal = from + Math.floorMod(t.join - t.leave, t.count) + 24;
                while (r.progress(k) < goal) {
                    int lane = k.lane;
                    if (k.lap > 1) k.lane = lane - 1;
                    r.drive(k, r.autopilot(k));
                    k.lane = lane;
                    assertTrue(t.name + " Weg " + way + " bleibt haengen bei " + r.progress(k) + " Ziel " + goal, ++ticks[way] < 900);
                }
            }
            System.out.println(t.name + ": Strasse " + ticks[0] + ", Abkuerzung " + ticks[1] + " Schritte");
            assertTrue(t.name, ticks[1] < ticks[0]);
        }
    }

    /** Von ueberall quer durchs Gelaende nach ueberall, wo man hinkommt, vor oder zurueck: Die Runde zaehlt genau einmal, an der Ziellinie. */
    @Test public void lapCountsWhateverWayYouCut() {
        String wrong = "";
        for (int n = 1; n <= Track.count(); n++) {
            Race r = race(1, n);
            Track t = r.track();
            int tried = 0, lost = 0;
            for (int from = 12; from < t.total; from += 7)
                for (int to = 12; to < t.count - 12; to += 7) {
                    if (from >= t.count - 12 && from < t.count || t.ground(t.x[from], t.y[from]) == Track.HOLE) continue;
                    if (Math.hypot(t.x[to] - t.x[from], t.y[to] - t.y[from]) > 260) continue;
                    Race.Kart k = r.karts[0];
                    place(r, 0, t.main[from], 0);
                    k.lap = 1;
                    k.mark = t.sector(from);
                    k.x = t.x[from];
                    k.y = t.y[from];
                    k.angle = k.course = (float) Math.atan2(t.y[to] - k.y, t.x[to] - k.x);
                    k.z = k.vz = k.boost = k.fall = k.spin = 0;
                    k.speed = Race.TOP;
                    boolean there = false, line = false;
                    for (int i = 0; i < 200 && !there && !line; i++) {
                        float off = Race.wrap((float) Math.atan2(t.y[to] - k.y, t.x[to] - k.x) - k.angle);
                        r.drive(k, Race.steering(Math.round(off * 14)));
                        int at = t.nearest(k.x, k.y);
                        line = at >= 0 && (t.main[at] < 6 || t.main[at] > t.count - 6);
                        there = Math.hypot(t.x[to] - k.x, t.y[to] - k.y) < 30;
                    }
                    if (!there || line) continue;
                    tried++;
                    k.lane = 1;
                    k.angle = k.course = t.dir[to];
                    boolean over = false, early = k.lap != 1;
                    for (int i = 0; i < 2500 && !over; i++) {
                        r.drive(k, r.autopilot(k));
                        int at = t.nearest(k.x, k.y);
                        over = at >= 0 && t.main[at] < 6;
                        early |= !over && k.lap != 1;
                    }
                    if (!over || early || k.lap != 2) lost++;
                }
            System.out.println(t.name + ": " + tried + " Querfahrten, " + lost + " falsch gezaehlt");
            assertTrue(t.name, tried > 200);
            if (lost > 0) wrong += t.name + " " + lost + " ";
        }
        assertEquals("", wrong);
    }

    /** Kein Sprung zwischen Nachbarzellen darf weiter reichen, als die Rundenzaehlung mitmacht. */
    @Test public void noWayAcrossSkipsTooMuch() {
        for (int n = 0; n < Track.count(); n++) {
            Track t = Track.get(n);
            for (int c = 0; c < t.ground.length - Track.GRID; c++)
                for (int d : new int[] {c + 1, c + Track.GRID}) {
                    if (t.ground[c] == Track.WALL || t.ground[d] == Track.WALL) continue;
                    int apart = Math.floorMod(t.sector(t.nearest[c]) - t.sector(t.nearest[d]), Track.SECTORS);
                    assertTrue(t.name, apart <= Track.SKIP || apart >= Track.SECTORS - Track.SKIP);
                }
        }
    }

    /** Zwei Mitspieler auf einer Geraden, der zweite 15 Punkte weiter vorn; die Computer sind weit weg. */
    private Race pair() {
        Race r = race(2, 1);
        for (int s = 2; s < Game.SLOTS; s++) place(r, s, 200 + 3 * s, 0);
        for (int s = 2; s < Game.SLOTS; s++) r.racer(s).lap = 0;
        place(r, 0, 5, 0);
        place(r, 1, 20, 0);
        r.karts[0].place = 2;
        r.karts[1].place = 1;
        for (int s = 2; s < Game.SLOTS; s++) r.racer(s).place = s + 1; // sonst gaebe es Raenge doppelt
        return r;
    }

    private void both(Race r, int ticks) {
        for (int i = 0; i < ticks; i++) {
            r.apply(0, drive(r, r.karts[0]) & 15);
            r.apply(1, drive(r, r.karts[1]) & 15);
            r.advance(random);
        }
    }

    private static void use(Race r, int item) {
        r.karts[0].item = item;
        r.apply(0, Race.USE);
        assertEquals(0, r.karts[0].item);
    }

    @Test public void bandPullsCloser() {
        Race plain = pair(), r = pair();
        both(plain, 70);
        use(r, Race.BAND);
        both(r, 70);
        int before = plain.progress(plain.karts[1]) - plain.progress(plain.karts[0]), after = r.progress(r.karts[1]) - r.progress(r.karts[0]);
        assertTrue(before + " -> " + after, after < before - 5);
    }

    @Test public void bubbleSlowsOnlyOthers() {
        Race r = pair();
        place(r, 1, 5, 20);
        use(r, Race.BUBBLE);
        r.karts[0].speed = r.karts[1].speed = 0;
        both(r, 25);
        assertTrue(r.karts[1].speed < r.karts[0].speed * 0.7f);
    }

    @Test public void twistReversesSteering() {
        Race r = pair();
        use(r, Race.TWIST);
        assertTrue(r.karts[1].twist > 0);
        assertEquals("liegt hinten", 0, r.racer(3).twist);
        both(r, 1);
        r.karts[1].turn = 0;
        r.apply(1, Race.steering(7));
        assertTrue(r.karts[1].turn < 0);
    }

    @Test public void moleCrossesGrassUnharmedAndTopplesOnSurfacing() {
        Race r = pair();
        use(r, Race.MOLE);
        Race.Kart k = r.karts[0];
        place(r, 0, 5, Track.HALF + 25);
        k.speed = 3;
        for (int i = 0; i < 40; i++) {
            r.oils.add(new float[] {k.x, k.y, 5});
            both(r, 1);
            assertEquals(0, k.spin);
        }
        assertTrue(k.speed > 2.5f);
        r.oils.clear();
        k.mole = 1;
        r.karts[1].x = k.x + 6;
        r.karts[1].y = k.y;
        r.karts[1].safe = 0;
        r = (Race) Game.decode(r.encode());
        both(r, 1);
        assertTrue(r.karts[1].spin > 0);
        assertEquals(0, r.karts[0].spin);
    }

    @Test public void swapTakesThePlaceAhead() {
        Race r = pair();
        float x = r.karts[1].x;
        int ahead = r.progress(r.karts[1]);
        use(r, Race.SWAP);
        assertTrue(Math.abs(r.karts[0].x - x) < 5);
        assertTrue(Math.abs(r.progress(r.karts[0]) - ahead) <= 1);
        both(r, 1);
        assertEquals(1, r.karts[0].place);
        r.karts[0].item = Race.SWAP;
        r.apply(0, Race.USE);
        assertEquals("vorn bleibt es erhalten", Race.SWAP, r.karts[0].item);
    }

    @Test public void shortTapSteersGently() {
        Race r = race(1, 1);
        Race.Kart k = r.karts[0];
        k.speed = Race.TOP;
        float a = k.angle;
        for (int i = 0; i < 4; i++) r.drive(k, Race.steering(7));
        for (int i = 0; i < 6; i++) r.drive(k, 0);
        float tap = Math.abs(Race.wrap(k.angle - a));
        assertTrue("" + tap, tap > 0.01f && tap < 0.06f);
    }

    /** Auch mit wenigen Karts bekommt der Letzte die Aufholhilfen, und der Erste nie. */
    @Test public void theLastOneGetsTheStrongItems() {
        for (int many = 2; many <= Game.SLOTS; many++) {
            int first = 0, last = 0;
            Random r = new Random(many);
            for (int i = 0; i < 4000; i++) {
                if (Race.draw(1, many, r) == Race.SWAP) first++;
                if (Race.draw(many, many, r) == Race.SWAP) last++;
            }
            assertEquals(0, first);
            assertTrue(many + " Karts: " + last, last > 500);
        }
    }
}
