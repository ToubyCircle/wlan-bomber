package de.wlanbomber;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/** Mehrere Geraete spielen ueber ein nachgestelltes Netz mit Verzoegerung und Verlusten. */
public class SessionTest {
    private final class Phone {
        final int nr;
        final Mesh mesh;
        final Session session;
        boolean on = true;
        Phone(int nr) {
            this.nr = nr;
            mesh = new Mesh(100 + nr, "N" + nr, () -> now);
            session = new Session(mesh, () -> now, new Random(nr));
        }
        World world() { return session.view == null ? null : session.view.world; }
        World.Player me() { return world().players[session.view.slot]; }
    }

    private final List<Phone> phones = new ArrayList<>();
    private final Set<String> cut = new HashSet<>(), fastCut = new HashSet<>();
    private boolean bluetooth;
    private final Map<String, Mesh.Link> links = new HashMap<>();
    private final TreeMap<Long, List<Runnable>> air = new TreeMap<>();
    private final Random random = new Random(3);
    private long now = 1_000_000, ticks;
    private double loss;
    private int delay = 10, jitter = 10, bytes;

    private Mesh.Link link(int from, int to, boolean slow) {
        return links.computeIfAbsent(from + ">" + to + slow, k -> new Mesh.Link() {
            @Override public boolean slow() { return slow; }
            @Override public void send(byte[] d) {
                String pair = Math.min(from, to) + "-" + Math.max(from, to);
                if (cut.contains(pair) || !slow && fastCut.contains(pair) || !phones.get(from).on || random.nextDouble() < loss) return;
                bytes += d.length;
                air.computeIfAbsent(now + delay + random.nextInt(jitter + 1), x -> new ArrayList<>()).add(() -> {
                    if (phones.get(to).on) phones.get(to).mesh.receive(d, 0, d.length, link(to, from, slow));
                });
            }
        });
    }

    private void announce(Phone p) {
        List<Mesh.Link> out = new ArrayList<>();
        for (Phone q : phones) if (q != p) {
            out.add(link(p.nr, q.nr, false));
            if (bluetooth) out.add(link(p.nr, q.nr, true));
        }
        p.mesh.tick(out);
    }

    private void run(double seconds) {
        for (int t = 0; t < seconds * 1000; t++, now++, ticks++) {
            while (!air.isEmpty() && air.firstKey() <= now) for (Runnable r : air.pollFirstEntry().getValue()) r.run();
            for (Phone p : phones) {
                if (!p.on) continue;
                if ((ticks + p.nr * 230) % 1000 == 0) announce(p);
                if ((ticks + p.nr * 7) % 33 == 0 && p.session.step()) announce(p);
            }
        }
    }

    private void build(int n) {
        for (int i = 0; i < n; i++) phones.add(new Phone(i));
        run(3);
    }

    private int leader() {
        int leader = -1;
        for (Phone p : phones) if (p.on && p.world() != null && (leader < 0 || p.world().tick > phones.get(leader).world().tick)) leader = p.nr;
        return leader;
    }

    @Test public void anyoneCanStartAndAllSeeTheSame() {
        build(4);
        assertEquals(4, phones.get(2).session.ready());
        phones.get(2).session.start();
        run(2);
        for (Phone p : phones) {
            assertEquals(phones.get(0).world().game, p.world().game);
            assertEquals(p.nr, p.session.view.slot);
            assertEquals("N3", p.session.view.names[3]);
        }
    }

    @Test public void nobodyStartsAlone() {
        build(1);
        phones.get(0).session.start();
        run(3);
        assertNull(phones.get(0).world());
    }

    @Test public void ownFigureMovesAtOnceAndAgreesLater() {
        delay = 80;
        jitter = 60;
        loss = 0.1;
        build(2);
        phones.get(1).session.start();
        run(6);
        Phone p = phones.get(1);
        assertEquals(World.PLAY, p.world().phase);
        int x = p.me().x, y = p.me().y;
        p.session.steer(World.LEFT, 0);
        run(0.1);
        assertTrue("sofort", p.me().x < x);
        p.session.steer(World.UP, 0);
        run(1);
        p.session.steer(World.NONE, 0);
        run(1);
        World.Player there = phones.get(0).world().players[1];
        assertEquals(there.x + "," + there.y, p.me().x + "," + p.me().y);
        assertTrue(p.me().x != x || p.me().y != y);
        p.session.dropBomb();
        run(0.7);
        assertEquals("Bombe kommt trotz Verlusten an", 1, p.world().bombs.size());
    }

    @Test public void predictionNeverJumps() {
        delay = 40;
        jitter = 40;
        loss = 0.1;
        build(3);
        phones.get(0).session.start();
        run(6);
        Phone p = phones.get(2);
        int jumps = 0, moves = 0;
        for (int i = 0; i < 600 && p.world().phase == World.PLAY; i++) {
            if (i % 9 == 0) p.session.steer(1 + random.nextInt(4), 0);
            int x = p.me().x, y = p.me().y;
            run(0.033);
            int d = Math.abs(p.me().x - x) + Math.abs(p.me().y - y);
            if (d > 2 * 34 + 2) jumps++;
            if (d > 0) moves++;
        }
        assertTrue(moves > 50);
        assertEquals(0, jumps);
    }

    @Test public void otherPlayerTakesOver() {
        build(3);
        phones.get(0).session.start();
        run(8);
        int game = phones.get(1).world().game, tick = phones.get(1).world().tick;
        phones.get(0).on = false;
        run(12);
        assertEquals(game, phones.get(2).world().game);
        assertTrue(phones.get(2).world().tick > tick + 20);
        int x = phones.get(2).me().y;
        phones.get(2).session.steer(World.DOWN, 0);
        run(0.5);
        phones.get(2).session.steer(World.NONE, 0);
        run(0.5);
        assertTrue(phones.get(2).me().y > x);
        assertEquals(phones.get(2).me().y, phones.get(1).world().players[2].y);
        phones.get(0).on = true; // war nur kurz weg: ordnet sich unter
        run(3);
        assertTrue(phones.get(0).world().epoch == 2);
        assertTrue(Math.abs(phones.get(0).world().tick - phones.get(1).world().tick) < 5);
    }

    @Test public void lastOneReturnsToLobby() {
        build(2);
        phones.get(0).session.start();
        run(5);
        phones.get(1).session.setJoined(false);
        run(8);
        assertNull(phones.get(0).world());
        assertNull(phones.get(1).world());
        assertEquals(1, phones.get(0).session.ready());
        phones.get(1).session.setJoined(true);
        run(2);
        phones.get(1).session.start();
        run(2);
        assertNotNull(phones.get(0).world());
    }

    @Test public void lateArrivalWatchesThenPlays() {
        build(2);
        phones.get(1).session.start();
        run(5);
        phones.add(new Phone(2));
        run(2);
        assertEquals(-1, phones.get(2).session.view.slot);
        int round = phones.get(2).world().round;
        for (int i = 0; phones.get(2).world().round == round; i++) {
            run(1);
            assertTrue(i < 200);
        }
        run(1);
        assertEquals(2, phones.get(2).session.view.slot);
    }

    @Test public void fifthOnlyWatches() {
        build(5);
        phones.get(0).session.start();
        run(4);
        assertEquals(-1, phones.get(4).session.view.slot);
        assertEquals(4, phones.get(4).world().alive());
    }

    @Test public void playsOverRelay() {
        cut.add("0-2");
        build(3);
        assertEquals(1, phones.get(0).mesh.relays(phones.get(0).mesh.find(102)));
        phones.get(2).session.start();
        run(6);
        Phone p = phones.get(2);
        int x = p.me().x;
        p.session.steer(World.LEFT, 0);
        run(0.3);
        p.session.steer(World.NONE, 0);
        run(0.5);
        assertTrue(p.me().x < x);
        assertEquals(p.me().x, phones.get(0).world().players[2].x);
    }

    private void shift(Phone p, double seconds, int limit, String why) {
        for (int i = 0; i < seconds * 30; i++) {
            if (i % 12 == 0) p.session.steer(1 + random.nextInt(4), random.nextInt(5));
            int x = p.me().x, y = p.me().y;
            run(0.0333);
            assertTrue(why + " " + i, Math.abs(p.me().x - x) + Math.abs(p.me().y - y) <= limit);
        }
    }

    @Test public void shortOutageDoesNotThrowBack() {
        build(2);
        phones.get(0).session.start();
        run(6);
        for (int ms : new int[] {300, 700, 1500, 2500}) {
            shift(phones.get(1), 1, 75, "vorher");
            cut.add("0-1");
            shift(phones.get(1), ms / 1000.0, 75, "getrennt " + ms);
            cut.clear();
            shift(phones.get(1), 1.5, 75, "danach " + ms);
        }
        assertEquals(1, phones.get(1).world().epoch);
        assertTrue(phones.get(1).mesh.calm);
        assertTrue(phones.get(1).session.outages(), phones.get(1).session.outages().contains("N0 "));
    }

    @Test public void deadWifiFallsBackToBluetoothWithoutSplit() {
        bluetooth = true;
        build(2);
        phones.get(1).session.start();
        run(6);
        fastCut.add("0-1");
        shift(phones.get(1), 5, 75, "Wegwechsel");
        assertEquals(1, phones.get(1).world().epoch);
        assertEquals(-1, phones.get(0).world().waiting);
        fastCut.clear();
        shift(phones.get(1), 3, 75, "zurueck");
    }

    @Test public void separatedPairNeverHasTwoWinners() {
        build(2);
        phones.get(0).session.start();
        run(6);
        cut.add("0-1");
        run(3);
        assertEquals(1, phones.get(0).world().waiting);
        assertTrue("sucht neu", !phones.get(0).mesh.calm && !phones.get(1).mesh.calm);
        assertTrue(phones.get(1).session.view.stalled);
        for (int i = 0; i < 200; i++) {
            run(0.1);
            for (Phone p : phones) if (p.world() != null) assertEquals(World.PLAY, p.world().phase);
        }
        for (Phone p : phones) {
            assertNull(p.world());
            assertTrue(p.session.notice.contains("Verbindung"));
        }
        cut.clear();
        run(3);
        phones.get(1).session.start();
        run(2);
        assertEquals(phones.get(0).world().game, phones.get(1).world().game);
    }

    @Test public void onlyOneHalfOfASplitGroupGoesOn() {
        build(4);
        phones.get(0).session.start();
        run(6);
        for (String s : new String[] {"0-2", "0-3", "1-2", "1-3"}) cut.add(s);
        run(13);
        assertTrue(phones.get(0).world().waiting < 0);
        assertEquals(2, phones.get(0).world().alive());
        run(3);
        assertNull(phones.get(2).world());
        assertNull(phones.get(3).world());
    }

    @Test public void leaderLeavingEndsQuickly() {
        build(2);
        phones.get(1).session.start();
        run(6);
        phones.get(0).session.setJoined(false);
        run(3);
        assertEquals(World.END, phones.get(1).world().phase);
        assertEquals(1, phones.get(1).world().winner);
        run(5);
        assertNull(phones.get(1).world());
    }

    @Test public void spiritMovesSmoothlyOnAllPhones() {
        delay = 40;
        jitter = 30;
        build(3);
        phones.get(0).session.start();
        run(6);
        phones.get(2).session.dropBomb(); // bleibt auf der eigenen Bombe stehen
        run(3.5);
        Phone p = phones.get(2);
        assertTrue(p.me().spirit());
        assertEquals(World.PLAY, p.world().phase);
        shift(p, 5, 75, "Geist");
        p.session.steer(0, 0);
        run(1);
        assertEquals(p.me().x + "," + p.me().y, phones.get(1).world().players[2].x + "," + phones.get(1).world().players[2].y);
    }

    @Test public void quickTapCounts() {
        build(2);
        phones.get(0).session.start();
        run(6);
        int x = phones.get(1).me().x;
        phones.get(1).session.steer(World.LEFT, 0);
        phones.get(1).session.steer(World.NONE, 0);
        run(0.2);
        assertEquals(x - 34, phones.get(1).me().x);
    }

    /** Lange Partie mit zufaelligen Eingaben, Verlusten und wechselndem fuehrendem Geraet. */
    @Test public void longChaoticGame() {
        delay = 20;
        jitter = 40;
        loss = 0.15;
        build(4);
        phones.get(3).session.start();
        run(2);
        bytes = 0;
        int rounds = 0;
        for (int i = 0; i < 3000; i++) {
            for (Phone p : phones) {
                if (random.nextInt(4) == 0) p.session.steer(random.nextInt(5), random.nextInt(5));
                if (random.nextInt(25) == 0) p.session.dropBomb();
                if (random.nextInt(25) == 0) p.session.detonate();
            }
            if (i % 700 == 699) phones.get(random.nextInt(4)).on = false;
            if (i % 700 == 40) for (Phone p : phones) p.on = true;
            run(0.1);
            rounds = Math.max(rounds, phones.get(leader()).world().round);
        }
        for (Phone p : phones) {
            p.on = true;
            p.session.steer(0, 0);
        }
        run(8);
        int game = phones.get(0).world().game;
        for (Phone p : phones) assertEquals(game, p.world().game);
        assertTrue("Runden: " + rounds, rounds > 5);
        System.out.println("Runden " + rounds + ", je Geraet " + bytes / 300 / 4 / 1000 + " kB/s");
    }
}
