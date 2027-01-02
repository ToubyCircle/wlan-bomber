package de.wlanbomber;

import static org.junit.Assert.*;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class SketchTest {
    private final Random random = new Random(4);

    private Sketch game(int players) {
        Sketch g = new Sketch();
        g.game = 5;
        for (int s = 0; s < players; s++) g.join(s).id = s + 1;
        g.newRound(random);
        return g;
    }

    private void until(Sketch g, int stage, int step) {
        for (int i = 0; g.phase != Game.PLAY || g.stage != stage || g.step != step; i++) {
            g.advance(random);
            assertTrue("nie bei " + stage + "/" + step, i < 9000);
        }
    }

    private static void doodle(Pen p, int seed) {
        Random r = new Random(seed);
        for (int k = 0; k < 4; k++) {
            p.color = k == 1 ? 1 : r.nextInt(Ink.COLORS);
            p.width = r.nextInt(3);
            p.down(r.nextInt(1000), r.nextInt(700));
            double a = r.nextDouble() * 6;
            float x = 500, y = 300;
            for (int i = 0; i < 60; i++) p.move(x += (float) Math.cos(a += 0.2) * 12, y += (float) Math.sin(a) * 12);
            p.up();
        }
        p.undo();
    }

    /** Erledigt, was dieser Platz gerade zu tun hat. */
    private void work(Sketch g, Pen p, int s, String said) {
        p.follow(g, s);
        assertTrue(p.busy(g, s));
        if (g.job(g.chain(s, g.step), g.step) == Sketch.INK) doodle(p, s * 10 + g.step);
        else for (char c : said.toCharArray()) p.type(c);
        p.done = true;
        for (int i = 0; i < 10; i++) g.mail(s, p.mail(g, s));
        assertTrue(g.artists[s].done);
    }

    @Test public void everyoneGetsEveryWordOnceAndNeverTheirOwnPicture() {
        for (int n = 2; n <= 6; n++) {
            Sketch g = game(n);
            assertEquals(n, new HashSet<>(Arrays.asList(g.words)).size());
            Pen[] pens = new Pen[n];
            for (int s = 0; s < n; s++) pens[s] = new Pen();
            for (int step = 0; step < n; step++) {
                until(g, Sketch.WORK, step);
                Set<Integer> now = new HashSet<>();
                for (int s = 0; s < n; s++) {
                    assertTrue("keiner doppelt", now.add(g.chain(s, step)));
                    assertEquals(s, g.author(g.chain(s, step), step));
                    assertEquals(step % 2 == 0 ? Sketch.INK : Sketch.TEXT, g.job(g.chain(s, step), step));
                    if (step > 0) assertTrue(g.author(g.chain(s, step), g.source(g.chain(s, step), step)) != s);
                    work(g, pens[s], s, "roter  ball" + s);
                }
                g.advance(random); // alle fertig, es geht sofort weiter
                assertTrue(g.stage == (step == n - 1 ? Sketch.SHOW : Sketch.READ));
            }
            for (int s = 0; s < n; s++) {
                Set<Integer> all = new HashSet<>();
                for (int e = 0; e < n; e++) assertTrue(all.add(g.chain(s, e)));
            }
            for (int c = 0; c < n; c++) for (int e = 0; e < n; e++)
                if (e % 2 == 1) assertEquals("Roter Ball" + g.author(c, e), g.word(c, e));
                else assertEquals(3, Ink.strokes(g.work(c, e).data, Ink.MOST).size());
            // Vorfuehrung: jeder Begriff der Reihe nach, erst das Wort, dann jeder Beitrag, dann alles zusammen
            StringBuilder told = new StringBuilder(), want = new StringBuilder();
            for (int c = 0; c < n; c++) for (int at = -1; at <= n; at++) want.append(c).append('/').append(at).append(' ');
            int last = -1, steps = 0;
            for (; g.phase == Game.PLAY; steps++) {
                if (g.place() != last) told.append(g.page).append('/').append(g.at).append(' ');
                last = g.place();
                g.advance(random);
            }
            assertEquals(want.toString(), told.toString());
            assertTrue(n + ": " + steps / 30, steps < 30 * (n == 6 ? 300 : 60 * n));
            assertTrue(g.winners() == 0 && g.champion() == -1 && !g.picking());
        }
    }

    @Test public void whoDoesNothingBreaksNoChain() {
        Sketch g = game(3);
        Pen p = new Pen();
        until(g, Sketch.WORK, 0);
        work(g, p, 1, "");
        until(g, Sketch.WORK, 1); // die anderen haben nichts gemalt: Wer danach kommt, malt den Begriff selbst
        for (int s = 0; s < 3; s++) {
            int c = g.chain(s, 1);
            assertEquals(g.author(c, 0) == 1 ? Sketch.TEXT : Sketch.INK, g.job(c, 1));
        }
        until(g, Sketch.WORK, 2); // auch niemand geraten
        for (int s = 0; s < 3; s++) assertEquals(g.author(g.chain(s, 2), 0) == 1 ? Sketch.TEXT : Sketch.INK, g.job(g.chain(s, 2), 2));
        int pages = 0, last = -1;
        until(g, Sketch.SHOW, 3);
        for (; g.phase == Game.PLAY; g.advance(random)) {
            if (g.place() != last) pages++;
            last = g.place();
        }
        assertEquals("nur ein Begriff mit Wort, Bild und Uebersicht", 3, pages);
    }

    @Test public void nobodyDoesAnythingAndItStillEnds() {
        Sketch g = game(6);
        int i = 0;
        for (; g.phase != Game.END; i++) g.advance(random);
        assertTrue(i < 30 * 6 * 40);
    }

    @Test public void halfTypedCountsAndAnEmptySheetDoesNot() {
        Sketch g = game(2);
        Pen a = new Pen(), b = new Pen();
        until(g, Sketch.WORK, 0);
        a.follow(g, 0);
        assertTrue(a.busy(g, 0));
        doodle(a, 1);
        b.follow(g, 1);
        assertTrue(b.busy(g, 1));
        b.color = 1; // weiss auf weiss
        b.down(10, 10);
        b.up();
        for (int i = 0; g.step == 0; i++) {
            if (i % 2 == 0) for (int s = 0; s < 2; s++) if ((s == 0 ? a : b).mail(g, s) != null) g.mail(s, (s == 0 ? a : b).mail(g, s));
            g.advance(random);
        }
        assertEquals(Sketch.TEXT, g.job(g.chain(1, 1), 1));
        assertEquals("bekommt den Begriff selbst", Sketch.INK, g.job(g.chain(0, 1), 1));
        until(g, Sketch.WORK, 1);
        b.follow(g, 1);
        assertTrue(b.busy(g, 1));
        for (char c : "hau".toCharArray()) b.type(c);
        g.mail(1, b.mail(g, 1));
        until(g, Sketch.SHOW, 2); // die Zeit ist um, ohne „Fertig“
        assertEquals("Hau", g.word(g.chain(1, 1), 1));
    }

    /** Dreissig Sekunden ununterbrochen schraffieren, mit dem Zittern eines echten Fingers bei 120 Punkten je Sekunde. */
    @Test public void aWholeTurnOfScribblingFits() {
        for (int speed = 2; speed <= 6; speed += 2) {
            Pen p = new Pen();
            Sketch g = game(2);
            until(g, Sketch.WORK, 0);
            p.follow(g, 0);
            assertTrue(p.busy(g, 0));
            p.down(300, 200);
            for (int i = 0; i < 3600; i++) {
                double t = i / 120.0;
                p.move((float) (500 + 250 * Math.sin(t * speed * Math.PI) + random.nextGaussian() * 0.8), (float) (100 + t * 18 + 20 * Math.cos(t * speed * 2) + random.nextGaussian() * 0.8));
            }
            p.up();
            System.out.println("Schraffur " + speed + ": " + p.sheet().length / Ink.ITEM);
            assertTrue(p.sheet().length > 100 * Ink.ITEM);
            assertTrue(speed + " voll", !p.full());
        }
    }

    @Test public void aFullSheetCanStillBeUndone() {
        Pen p = new Pen();
        Sketch g = game(2);
        until(g, Sketch.WORK, 0);
        p.follow(g, 0);
        assertTrue(p.busy(g, 0));
        while (!p.full()) {
            p.down(random.nextInt(1000), random.nextInt(700));
            for (int k = 0; k < 20; k++) p.move(random.nextInt(1000), random.nextInt(700));
            p.up();
        }
        p.down(3, 3);
        assertTrue(p.full());
        int before = Ink.strokes(p.sheet(), Ink.MOST).size();
        p.undo();
        assertEquals(before - 1, Ink.strokes(p.sheet(), Ink.MOST).size());
        p.clear();
        assertEquals(0, Ink.strokes(p.sheet(), Ink.MOST).size());
    }

    /** Das neue fuehrende Geraet ist einen Schritt zurueck: Was dort schon gemalt war, bleibt. */
    @Test public void goingBackAStepKeepsTheSheet() {
        Sketch g = game(2);
        Pen p = new Pen();
        until(g, Sketch.WORK, 0);
        work(g, p, 0, "");
        byte[] own = p.sheet(), earlier = g.encode();
        until(g, Sketch.WORK, 1);
        p.follow(g, 0);
        Sketch back = (Sketch) Game.decode(earlier);
        p.follow(back, 0);
        assertTrue(p.busy(back, 0));
        assertArrayEquals(own, p.sheet());
    }

    @Test public void reopeningTheAppKeepsWhatWasTyped() {
        Sketch g = game(2);
        Pen[] p = {new Pen(), new Pen()};
        until(g, Sketch.WORK, 0);
        for (int s = 0; s < 2; s++) work(g, p[s], s, "");
        until(g, Sketch.WORK, 1);
        p[0].follow(g, 0);
        assertTrue(p[0].busy(g, 0));
        for (char c : "haus".toCharArray()) p[0].type(c);
        g.mail(0, p[0].mail(g, 0));
        Pen fresh = new Pen();
        fresh.follow(g, 0);
        assertTrue(fresh.busy(g, 0));
        g.mail(0, fresh.mail(g, 0));
        until(g, Sketch.GRACE, 1);
        g.mail(0, fresh.mail(g, 0));
        assertTrue(g.artists[0].done);
        until(g, Sketch.SHOW, 2);
        assertEquals("Haus", g.word(g.chain(0, 1), 1));
    }

    @Test public void smallWordsAreWrittenSmall() {
        Sketch g = game(2);
        until(g, Sketch.WORK, 0);
        Pen p = new Pen();
        p.follow(g, 0);
        for (char c : "  DER  hund mit hut\b\bAI-Fisch 7\b".toCharArray()) p.type(c);
        assertEquals("Der Hund mit Hai-Fisch ", p.text());
        for (int i = 0; i < 40; i++) p.type('\b');
        assertEquals("", p.text());
    }

    @Test public void halfOfThemCanTurnThePage() {
        Sketch g = game(4);
        Pen p = new Pen();
        until(g, Sketch.WORK, 0);
        work(g, p, 2, "");
        until(g, Sketch.SHOW, 4);
        int place = g.place();
        for (int i = 0; i < 9; i++) g.apply(0, Sketch.NEXT | place << Sketch.PLACE); // einer allein, so oft er will
        g.advance(random);
        assertEquals(place, g.place());
        g.apply(1, Sketch.NEXT | place + 1 << Sketch.PLACE); // meint etwas anderes
        g.advance(random);
        assertEquals(place, g.place());
        g.apply(1, Sketch.NEXT | place << Sketch.PLACE);
        g.advance(random);
        assertTrue(place != g.place() && g.votes() == 0);
        g.drop(0);
        g.artists[0].left = true;
        g.artists[1].left = g.artists[2].left = true;
        g.apply(3, Sketch.NEXT | g.place() << Sketch.PLACE);
        g.advance(random);
        assertEquals("einer allein blaettert allein", 0, g.votes());
    }

    @Test public void whenAllOthersLeaveTheStoriesSoFarAreShown() {
        Sketch g = game(3);
        Pen p = new Pen();
        until(g, Sketch.WORK, 0);
        work(g, p, 0, "");
        for (int s = 1; s < 3; s++) {
            g.drop(s);
            g.artists[s].left = true;
        }
        g.advance(random);
        assertEquals(Sketch.SHOW, g.stage);
        assertEquals(1, g.needed());
        while (g.phase == Game.PLAY) g.advance(random);
        assertEquals("allein keine neue Runde", 2, g.needed());
        g.next = Game.RACE;
        assertEquals("in der Party aber ein anderes Spiel", 1, g.needed());
    }

    @Test public void crownAndBadLuckStayAsTheyWere() {
        World w = new World();
        for (int s = 0; s < 3; s++) w.join(s).id = s + 1;
        w.newRound(random);
        w.players[1].losses = 3;
        w.party = true;
        w.next = Game.SKETCH;
        w.heir = 1 << 2;
        Sketch g = (Sketch) w.change(Game.SKETCH);
        g.newRound(random);
        g.next = Game.BOMBER;
        g = (Sketch) Game.decode(g.encode());
        assertTrue(g.artists[2].crown && !g.artists[0].crown);
        while (g.phase != Game.END) g.advance(random);
        assertEquals("darf sich fuer das naechste Spiel etwas aussuchen", 1, g.picks(2));
        assertEquals(2, g.picks(1));
        assertEquals(0, g.picks(0));
        assertEquals(3, g.artists[1].losses);
        assertEquals(0, g.artists[0].losses);
        World after = (World) g.change(Game.BOMBER);
        after.newRound(random);
        assertTrue(after.players[2].crown && !after.players[0].crown && !after.players[1].crown);
        g.next = Game.SKETCH;
        for (int s = 0; s < 3; s++) assertEquals("hier gibt es keine Startitems", 0, g.picks(s));
    }

    @Test public void linesKeepTheirShapeWithFewPoints() {
        Pen p = new Pen();
        Sketch g = game(2);
        until(g, Sketch.WORK, 0);
        p.follow(g, 0);
        assertTrue(p.busy(g, 0));
        p.down(100, 400);
        for (int i = 1; i <= 800; i++) p.move(100 + i, 400);
        p.up();
        assertTrue("gerade: " + p.sheet().length, p.sheet().length < 10 * Ink.ITEM);
        p.down(512, 184);
        for (int i = 1; i <= 360; i++) p.move(512 + 200 * (float) Math.sin(Math.toRadians(i)), 384 - 200 * (float) Math.cos(Math.toRadians(i)));
        p.up();
        Ink.Stroke s = Ink.strokes(p.sheet(), Ink.MOST).get(1);
        assertTrue("" + s.n, s.n > 15 && s.n < 60);
        for (int i = 0; i + 1 < s.n; i++) { // auch zwischen den Punkten bleibt es ein Kreis
            double x = (s.xy[2 * i] + s.xy[2 * i + 2]) / 2.0 - 512, y = (s.xy[2 * i + 1] + s.xy[2 * i + 3]) / 2.0 - 384;
            assertEquals(200, Math.hypot(x, y), 5);
        }
        // hin und zurueck auf derselben Linie
        p.down(0, 0);
        for (int i = 1; i <= 100; i++) p.move(i, 0);
        for (int i = 99; i >= 50; i--) p.move(i, 0);
        p.up();
        s = Ink.strokes(p.sheet(), Ink.MOST).get(2);
        int far = 0;
        for (int i = 0; i < s.n; i++) far = Math.max(far, s.xy[2 * i]);
        assertTrue("" + far, far > 95);
        assertEquals(50, s.xy[2 * s.n - 2], 3);
    }

    @Test public void undoBringsBackAClearedSheetAndTheSheetCanBeFull() {
        Pen p = new Pen();
        Sketch g = game(2);
        until(g, Sketch.WORK, 0);
        p.follow(g, 0);
        assertTrue(p.busy(g, 0));
        doodle(p, 3);
        assertEquals(3, Ink.strokes(p.sheet(), Ink.MOST).size());
        p.clear();
        assertEquals(0, Ink.strokes(p.sheet(), Ink.MOST).size());
        assertTrue(!Ink.visible(p.sheet(), Ink.MOST));
        p.undo();
        assertEquals(3, Ink.strokes(p.sheet(), Ink.MOST).size());
        for (int i = 0; i < 9; i++) p.undo();
        assertEquals(0, Ink.strokes(p.sheet(), Ink.MOST).size());
        for (int i = 0; i < 400; i++) doodle(p, i);
        assertTrue(p.full() && p.sheet().length <= Ink.MOST);
        for (int i = 0; i < 20; i++) g.mail(0, p.mail(g, 0));
        assertArrayEquals(p.sheet(), g.work(g.chain(0, 0), 0).data);
    }

    @Test public void snapshotsStaySmallAndTogetherCarryTheWholeAlbum() {
        Sketch g = game(6);
        Pen[] pens = new Pen[6];
        for (int s = 0; s < 6; s++) pens[s] = new Pen();
        int most = 0;
        for (int step = 0; step < 6; step++) {
            until(g, Sketch.WORK, step);
            for (int s = 0; s < 6; s++) {
                pens[s].follow(g, s);
                assertTrue(pens[s].busy(g, s));
                for (int i = 0; i < 400; i++) if (g.job(g.chain(s, step), step) == Sketch.INK) doodle(pens[s], i);
                work(g, pens[s], s, "ÄÖÜäöüßÄÖÜäöüßÄÖÜäöüßÄÖÜäöüß");
            }
            g.advance(random);
        }
        Sketch far = null;
        for (int i = 0; i < 2400; i++) { // jedes dritte geht verloren
            g.tick++;
            byte[] state = g.encode();
            most = Math.max(most, Packet.squeeze(state).length);
            if (random.nextInt(3) == 0) continue;
            Sketch w = (Sketch) Game.decode(state);
            if (far != null) w.adopt(far);
            far = w;
        }
        assertTrue("" + most, most < 1100);
        for (int i = 0; i < 36; i++) {
            assertTrue("Beitrag " + i, far.album[i].complete());
            assertArrayEquals(g.album[i].data, far.album[i].data);
            assertEquals(g.album[i].text(), far.album[i].text());
        }
        assertEquals(24, far.album[1].text().length());
        Sketch other = game(6);
        other.adopt(far); // andere Partie, andere Runde
        other.round++;
        other.adopt(far);
        assertTrue(!other.album[0].filled());
    }

    @Test public void nonsenseDoesNoHarm() {
        Sketch g = game(3);
        until(g, Sketch.WORK, 0);
        for (int i = 0; i < 200_000; i++) {
            byte[] m = new byte[random.nextInt(40)];
            random.nextBytes(m);
            if (m.length > 5) {
                m[0] = 0;
                m[1] = (byte) (random.nextInt(9) == 0 ? 2 : 1);
                m[2] = (byte) random.nextInt(4);
                m[4] = 0;
            }
            g.mail(random.nextInt(8) - 1 < 6 ? random.nextInt(6) : -1, m);
            if (i % 500 == 0 && g.phase == Game.PLAY) g.advance(random);
        }
        byte[] fine = g.encode();
        for (int i = 0; i < 100_000; i++) {
            byte[] bad = fine.clone();
            for (int k = 0; k < 3; k++) bad[random.nextInt(bad.length)] = (byte) random.nextInt();
            Game w = Game.decode(bad);
            if (w instanceof Sketch) {
                w.adopt(g);
                for (int s = 0; s < 6; s++) if (w.seats()[s] != null) w.apply(s, 1);
                for (int k = 0; k < 20 && w.phase == Game.PLAY; k++) w.advance(random);
                w.encode();
            }
        }
    }

    @Test public void wordsAreClean() {
        Set<String> seen = new HashSet<>();
        for (String w : Words.ALL) {
            assertTrue(w, seen.add(w) && w.length() <= Sketch.LETTERS && w.equals(Sketch.clean(w).trim()) && Character.isUpperCase(w.charAt(0)));
            assertTrue(w.getBytes(StandardCharsets.UTF_8).length < 30);
        }
        assertTrue("" + seen.size(), seen.size() > 1200);
        List<String> few = Arrays.asList(Words.draw(6, random));
        assertEquals(6, new HashSet<>(few).size());
        List<String> evening = new java.util.ArrayList<>();
        for (int i = 0; i < 2000; i++) for (String w : Words.draw(6, random)) {
            int before = evening.lastIndexOf(w);
            assertTrue(w, before < 0 || evening.size() - before >= Words.REST);
            evening.add(w);
        }
        assertEquals("jeder kommt vor", Words.ALL.length, new HashSet<>(evening).size());
    }
}
