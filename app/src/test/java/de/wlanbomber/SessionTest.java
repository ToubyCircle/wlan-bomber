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
    private class Phone {
        final int nr;
        final Mesh mesh;
        final Session session;
        boolean on = true;
        Phone(int nr) {
            this.nr = nr;
            mesh = new Mesh(id(), "N" + nr, () -> now);
            session = new Session(mesh, () -> now, new Random(nr));
            session.patience = 0; // ausser wo es um das Warten geht, beginnt das Spiel sofort
        }
        int id() { return 100 + nr; }
        World world() { return session.view == null ? null : (World) session.view.world; }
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
                if (cut.contains(pair) || !slow && (fastCut.contains(pair) || fastCut.contains(from + ">" + to)) || !phones.get(from).on || random.nextDouble() < loss) return;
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
        phones.get(2).session.start(Game.BOMBER);
        run(2);
        for (Phone p : phones) {
            assertEquals(phones.get(0).world().game, p.world().game);
            assertEquals(p.nr, p.session.view.slot);
            assertEquals("N3", p.session.view.names[3]);
        }
    }

    @Test public void aloneAgainstComputerUntilAGuestArrives() {
        build(1);
        phones.get(0).session.start(Game.BOMBER);
        run(5);
        World w = phones.get(0).world();
        assertTrue(w.alone && w.players[1].bot && w.alive() == 2);
        assertNull("niemand fehlt", phones.get(0).session.view.absent);
        phones.add(new Phone(1));
        for (int i = 0; phones.get(0).world().round == 1; i++) {
            run(1);
            assertTrue(i < 200);
        }
        run(1);
        w = phones.get(0).world();
        assertTrue(!w.alone && !w.players[1].bot);
        assertEquals(1, phones.get(1).session.view.slot);
        phones.get(1).session.setJoined(false);
        run(12);
        assertNull("nach echten Gegnern zurueck ins Menue", phones.get(0).session.view);
    }

    @Test public void ownFigureMovesAtOnceAndAgreesLater() {
        delay = 80;
        jitter = 60;
        loss = 0.1;
        build(2);
        phones.get(1).session.start(Game.BOMBER);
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
        phones.get(0).session.start(Game.BOMBER);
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

    @Test public void lastOneReturnsToLobby() {
        build(2);
        phones.get(0).session.start(Game.BOMBER);
        run(5);
        phones.get(1).session.setJoined(false);
        run(8);
        assertNull(phones.get(0).world());
        assertNull(phones.get(1).world());
        assertEquals(1, phones.get(0).session.ready());
        phones.get(1).session.setJoined(true);
        run(2);
        phones.get(1).session.start(Game.BOMBER);
        run(2);
        assertNotNull(phones.get(0).world());
    }

    @Test public void lateArrivalWatchesThenPlays() {
        build(2);
        phones.get(1).session.start(Game.BOMBER);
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

    @Test public void seventhOnlyWatches() {
        build(7);
        phones.get(0).session.start(Game.BOMBER);
        run(4);
        assertEquals(-1, phones.get(6).session.view.slot);
        assertEquals(6, phones.get(6).world().alive());
    }

    @Test public void playsOverRelay() {
        cut.add("0-2");
        build(3);
        assertEquals(1, phones.get(0).mesh.relays(phones.get(0).mesh.find(102)));
        phones.get(2).session.start(Game.BOMBER);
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
        phones.get(0).session.start(Game.BOMBER);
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

    /** Setzt das WLAN aus, pausiert das Spiel, obwohl Bluetooth noch steht: Darueber wuerde es nur stocken. */
    @Test public void deadWifiPausesInsteadOfPlayingOverBluetooth() {
        bluetooth = true;
        build(2);
        phones.get(1).session.start(Game.BOMBER);
        run(6);
        fastCut.add("0-1");
        shift(phones.get(1), 8, 75, "getrennt");
        assertEquals(1, phones.get(1).world().epoch);
        assertEquals("wartet", 1, phones.get(0).world().waiting);
        assertNotNull(phones.get(1).session.view.absent);
        assertTrue("sucht wieder", !phones.get(1).mesh.calm);
        fastCut.clear();
        run(4);
        assertEquals(-1, phones.get(0).world().waiting);
        assertNull(phones.get(1).session.view.absent);
        shift(phones.get(1), 3, 75, "zurueck");
        assertEquals(1, phones.get(1).world().epoch);
    }

    /** Kurz aus der App und zurueck: dasselbe Geraet mit neuer Kennung. */
    private Phone reopen(int nr) {
        phones.get(nr).on = false; // ohne Abmeldung
        Phone p = new Phone(phones.size());
        p.mesh.device = phones.get(nr).mesh.device;
        p.mesh.setName("Anders"); // am Namen darf es nicht haengen
        phones.add(p);
        return p;
    }

    @Test public void whoReopensTheAppNeverSitsTwice() {
        for (int when = 0; when < 3; when++) { // mitten in der Runde, in der Pause zwischen zweien und nach laengerer Abwesenheit
            phones.clear();
            links.clear();
            air.clear();
            build(3);
            phones.get(0).session.start(Game.PARTY, everywhere(4));
            run(1);
            untilNext();
            int slot = game(1).slotOf(101);
            if (when > 0) win(slot);
            if (when == 2) {
                phones.get(1).on = false;
                run(12);
            }
            Phone back = reopen(1);
            run(4);
            assertNull(phones.get(0).mesh.find(101));
            assertEquals(slot, game(0).slotOf(back.id()));
            if (when == 0) win(slot);
            untilNext();
            assertEquals("alter Platz", slot, game(0).slotOf(back.id()));
            assertEquals("Siege bleiben", 1, game(0).seats()[slot].wins);
            assertEquals("3 4", crowd(game(0))[0] + " " + Math.min(4, crowd(game(0))[1]));
            assertNull(phones.get(0).session.view.absent);
        }
    }

    @Test public void overBluetoothTheyMeetButDoNotStart() {
        bluetooth = true;
        fastCut.add("0-1");
        build(2);
        assertEquals("gefunden", 2, phones.get(0).session.ready());
        assertTrue(!phones.get(0).mesh.reaches(101));
        phones.get(1).session.select(Game.BOMBER, everywhere(2));
        run(2);
        assertEquals("die Auswahl kommt trotzdem an", everywhere(2), phones.get(0).session.sizes());
        for (Phone p : phones) p.session.setReady(true);
        run(5);
        for (Phone p : phones) {
            assertNull(p.session.view);
            assertEquals("N" + (1 - p.nr), p.session.held());
        }
        int before = bytes;
        run(5);
        assertTrue("nur Kennungen", bytes - before < 3000);
        fastCut.clear();
        run(3);
        for (Phone p : phones) {
            assertEquals(2, crowd(p.session.view.world)[0]);
            assertNull(p.session.held());
        }
    }

    @Test public void threeCanStartWithoutTheOneOnBluetooth() {
        bluetooth = true;
        fastCut.add("0-2");
        fastCut.add("1-2");
        build(3);
        for (Phone p : phones) p.session.setReady(true);
        run(5);
        assertNull(phones.get(0).session.view);
        phones.get(1).session.startWithout(); // nicht das fuehrende Geraet
        run(3);
        assertEquals(2, crowd(game(0))[0]);
        assertEquals(2, crowd(game(1))[0]);
        assertNull(phones.get(2).session.view);
        fastCut.clear();
        run(3);
        assertNotNull("schaut zu, sobald das WLAN steht", phones.get(2).session.view);
    }

    @Test public void oneWifiHopInBetweenIsEnough() {
        bluetooth = true;
        fastCut.add("0-2");
        build(3);
        assertTrue(phones.get(0).mesh.reaches(102) && phones.get(2).mesh.reaches(100));
        phones.get(2).session.start(Game.BOMBER);
        run(6);
        for (Phone p : phones) {
            assertEquals(3, crowd(p.session.view.world)[0]);
            assertNull(p.session.view.absent);
        }
        shift(phones.get(2), 4, 75, "ueber das mittlere");
    }

    @Test public void twoGroupsBecomeOne() {
        bluetooth = true;
        for (String c : new String[] {"0-2", "0-3", "1-2", "1-3"}) fastCut.add(c);
        for (int i = 0; i < 4; i++) {
            phones.add(new Phone(i));
            phones.get(i).mesh.host = i < 2 ? 100 : 102;
        }
        run(3);
        for (Phone p : phones) {
            assertEquals("Gruppe mit der kleinsten Kennung bleibt", p.nr > 1, p.mesh.shouldMove());
        }
        for (int i = 2; i < 4; i++) phones.get(i).mesh.host = 0;
        fastCut.add("2-3"); // die zweite hat sich aufgeloest
        run(8);
        for (Phone p : phones) if (p.nr > 1) {
            assertEquals("tritt bei, statt selbst zu oeffnen", Boolean.FALSE, p.mesh.isFirstOfSlowGroup());
        }
    }

    @Test public void aLinkThatWorksOnlyOneWayDoesNotCount() {
        bluetooth = true;
        fastCut.add("0>1"); // 1 hoert ueber WLAN nichts von 0, umgekehrt schon
        build(2);
        Mesh a = phones.get(0).mesh, b = phones.get(1).mesh;
        assertTrue(!a.hasFastLink(101) && !b.hasFastLink(100));
        assertTrue(!a.reaches(101) && !b.reaches(100));
        assertEquals("Bluetooth bleibt, die Absprache auch", Boolean.TRUE, a.isFirstOfSlowGroup());
        assertEquals(Boolean.FALSE, b.isFirstOfSlowGroup());
        a.host = 100;
        run(2);
        assertEquals(100, b.groupTag());
        b.avoid(100); // Beigetreten, aber nichts gehoert: jetzt oeffnet der andere
        run(2);
        assertEquals(101, a.groupTag());
        assertEquals(101, b.groupTag());
        assertEquals(Boolean.FALSE, a.isFirstOfSlowGroup());
        a.host = 0;
        b.host = 101;
        run(95);
        assertEquals("die neue Gruppe gilt weiter", 101, a.groupTag());
        assertEquals(101, b.groupTag());
        fastCut.clear();
        a.host = 101;
        run(4);
        assertTrue(a.hasFastLink(101) && b.hasFastLink(100));
    }

    @Test public void phonesThatCannotOpenAreSkipped() {
        bluetooth = true;
        for (String c : new String[] {"0-1", "0-2", "1-2"}) fastCut.add(c);
        build(3);
        for (Phone p : phones) assertEquals(100, p.mesh.groupTag());
        phones.get(0).mesh.ready = false; // etwa weil eine andere App Wi-Fi Direct belegt
        run(3);
        for (Phone p : phones) assertEquals(101, p.mesh.groupTag());
        fastCut.remove("0-1"); // gemeinsames WLAN: Auch dort oeffnet, wer kann
        run(4);
        for (Phone p : phones) assertEquals(101, p.mesh.groupTag());
        assertTrue(phones.get(0).mesh.served() && !phones.get(1).mesh.served() && !phones.get(2).mesh.served());
    }

    @Test public void newcomersJoinTheGroupThatIsAlive() {
        bluetooth = true;
        for (String c : new String[] {"0-1", "0-2", "0-3"}) fastCut.add(c);
        for (int i = 0; i < 4; i++) phones.add(new Phone(i));
        for (int i = 1; i < 4; i++) phones.get(i).mesh.host = 102;
        phones.get(0).mesh.host = 100; // hat selbst schon eine geoeffnet, aber niemand ist darin
        run(4);
        for (Phone p : phones) assertEquals(102, p.mesh.groupTag());
        assertEquals(Boolean.FALSE, phones.get(0).mesh.isFirstOfSlowGroup());
        phones.get(0).mesh.host = 0;
        for (int i = 1; i < 4; i++) phones.get(i).mesh.host = 0; // gemeinsames WLAN: dann oeffnet daraus der Kleinste
        run(3);
        for (Phone p : phones) assertEquals(101, p.mesh.groupTag());
    }

    @Test public void leaderLeavingEndsQuickly() {
        build(2);
        phones.get(1).session.start(Game.BOMBER);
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
        phones.get(0).session.start(Game.BOMBER);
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

    /** Startet eine Partie und laeuft bis mitten in die erste Runde. */
    private void play(int n) {
        build(n);
        phones.get(0).session.start(Game.BOMBER);
        run(6);
    }

    private int timer(int phone) { return phones.get(phone).world().timer; }

    /** Gegangen, wieder dazugekommen, um bis zur naechsten Runde zuzuschauen, und dann geht auch der letzte andere: zurueck ins Menue statt auf ihn zu warten. */
    @Test public void whoOnlyWatchesIsNotLeftWaiting() {
        for (int leader = 0; leader < 2; leader++) for (int pause = 0; pause < 2; pause++) {
            phones.clear();
            links.clear();
            air.clear();
            build(2);
            phones.get(0).session.start(Game.RACE);
            run(8);
            Phone back = phones.get(1 - leader), last = phones.get(leader);
            back.session.setJoined(false);
            run(2);
            back.session.setJoined(true);
            run(3);
            assertNotNull("schaut zu", back.session.view);
            if (pause == 1) last.session.halt(true);
            else last.session.setJoined(false);
            run(4);
            Session.View w = back.session.view;
            assertNull(leader + " " + pause + (w == null ? "" : " Runde " + w.world.round + " " + w.world.phase + " Platz " + w.slot + " weg " + (w.slot >= 0 && w.world.seats()[w.slot].left) + " " + w.absent), w);
            if (pause == 0) continue;
            last.session.halt(false);
            run(3);
            assertNotNull("geht es weiter, schaut man wieder zu", back.session.view);
        }
    }

    @Test public void pausesUntilEveryoneIsBack() {
        play(2);
        cut.add("0-1");
        run(3);
        int left = timer(0);
        assertEquals("N1", phones.get(0).session.view.absent);
        assertEquals("N0", phones.get(1).session.view.absent);
        assertTrue("sucht neu", !phones.get(0).mesh.calm && !phones.get(1).mesh.calm);
        int x = phones.get(1).me().x, y = phones.get(1).me().y;
        phones.get(1).session.steer(World.LEFT, World.UP);
        run(60);
        phones.get(1).session.steer(0, 0);
        assertEquals(left, timer(0));
        assertEquals(x + "," + y, phones.get(1).me().x + "," + phones.get(1).me().y);
        for (Phone p : phones) assertEquals(2, p.world().alive());
        cut.clear();
        run(2);
        assertTrue("Vorlauf", phones.get(1).world().hold > 0);
        run(4);
        assertTrue(timer(1) < left - 30);
        assertNull(phones.get(0).session.view.absent);
        assertEquals(1, phones.get(1).world().epoch);
    }

    @Test public void waitsForSpiritsAndBetweenRoundsToo() {
        play(2);
        phones.get(1).session.dropBomb();
        run(3.6);
        assertEquals(World.END, phones.get(0).world().phase);
        phones.get(1).on = false;
        run(20);
        assertEquals(World.COUNTDOWN, phones.get(0).world().phase);
        assertEquals("N1", phones.get(0).session.view.absent);
        phones.get(1).on = true;
        run(8);
        assertEquals(World.PLAY, phones.get(1).world().phase);
        assertEquals(1, phones.get(1).session.view.slot);
    }

    /** Das Geraet nr wird beendet und die App dort neu geoeffnet: neue Kennung, gleicher Name. */
    private void reopen(int nr, double after) {
        phones.get(nr).on = false;
        run(after);
        phones.set(nr, new Phone(nr) {
            @Override int id() { return 500 + nr; }
        });
    }

    @Test public void reopenedAppGetsItsFigureBack() {
        play(2);
        phones.get(1).session.steer(World.LEFT, 0);
        run(0.2);
        phones.get(1).session.steer(0, 0);
        run(0.3);
        int x = phones.get(0).world().players[1].x;
        reopen(1, 5);
        run(6);
        assertEquals(1, phones.get(1).session.view.slot);
        assertEquals(x, phones.get(1).me().x);
        phones.get(1).session.steer(World.LEFT, World.UP);
        run(0.3);
        assertTrue(phones.get(0).world().players[1].x != x || phones.get(0).world().players[1].y != 9 * 256 + 128);
        assertEquals(1, phones.get(0).world().round);
    }

    @Test public void reopenedLeaderGetsItsFigureBack() {
        play(2);
        reopen(0, 4);
        run(9);
        assertEquals(0, phones.get(0).session.view.slot);
        assertEquals(1, phones.get(0).world().round);
        assertEquals(2, phones.get(0).world().epoch);
        assertNull(phones.get(1).session.view.absent);
        assertEquals(phones.get(0).world().game, phones.get(1).world().game);
    }

    @Test public void restMayGoOnWithoutTheMissingLeader() {
        play(3);
        int left = timer(1);
        phones.get(0).on = false;
        run(20);
        assertTrue("wartet", timer(1) > left - 60 && phones.get(1).world().alive() == 3);
        assertTrue(phones.get(2).session.view.canGoOn);
        phones.get(2).session.goOn();
        run(5);
        assertEquals(2, phones.get(1).world().alive());
        assertTrue(timer(2) < left - 60);
        phones.get(0).on = true; // zu spaet: ordnet sich unter und wartet auf die naechste Runde
        run(3);
        assertEquals(phones.get(1).world().epoch, phones.get(0).world().epoch);
        assertTrue(phones.get(0).me().left);
    }

    @Test public void splitGroupsNeverPlayApart() {
        play(4);
        for (String c : new String[] {"0-2", "0-3", "1-2", "1-3"}) cut.add(c);
        run(5);
        for (Phone p : phones) p.session.goOn();
        run(20);
        assertEquals("die Haelfte mit dem fuehrenden Geraet darf", 2, phones.get(0).world().alive());
        assertTrue(phones.get(2).session.view.absent != null && phones.get(3).session.view.absent != null);
        assertEquals(World.PLAY, phones.get(2).world().phase);
        cut.clear();
        run(3);
        for (Phone p : phones) assertEquals(1, p.world().epoch);
    }

    @Test public void talentComesWithTheNameAndRunsSmoothly() {
        delay = 40;
        jitter = 30;
        build(3);
        phones.get(1).mesh.setName("Superman");
        phones.get(2).mesh.setName("Flash");
        run(2);
        phones.get(0).session.start(Game.BOMBER);
        run(6);
        for (Phone p : phones) {
            assertEquals(World.PHASER, p.world().players[1].talent);
            assertEquals(World.RUNNER, p.world().players[2].talent);
        }
        shift(phones.get(2), 3, 170, "schnell");
        shift(phones.get(1), 1.5, 75, "durch Waende");
    }

    /** Dieses Geraet sprengt sich selbst; danach laeuft die Auswahl. */
    private void lose(int nr) {
        int round = phones.get(nr).world().round;
        phones.get(nr).session.dropBomb();
        for (int i = 0; phones.get(nr).world().phase != World.END; i++) {
            run(0.1);
            assertTrue(i < 60);
        }
        run(0.3);
        assertEquals(round, phones.get(nr).world().round);
    }

    private void untilPlay() {
        for (int i = 0; phones.get(0).world().phase != World.PLAY || phones.get(1).world().phase != World.PLAY; i++) {
            run(0.1);
            assertTrue(i < 400);
        }
    }

    @Test public void winnerPicksStartItem() {
        loss = 0.1;
        play(2);
        lose(0);
        phones.get(0).session.choose(6); // nach einer Niederlage noch keine Wahl
        phones.get(1).session.choose(3);
        phones.get(1).session.choose(2);
        run(1.5);
        assertEquals(World.RANGE, phones.get(0).world().players[1].gift);
        untilPlay();
        for (Phone p : phones) {
            assertEquals(2, p.world().round);
            assertEquals("3 0", p.world().players[1].range + " " + p.world().players[1].speed);
            assertEquals("2 false", p.world().players[0].range + " " + p.world().players[0].kick);
        }
        lose(1);
        untilPlay(); // N0 waehlt nichts
        assertEquals(2, phones.get(1).world().players[1].range);
        assertEquals(0, phones.get(1).world().players[0].gift);
    }

    @Test public void threeLossesInARowGiveTwoItems() {
        play(2);
        for (int i = 1; i <= 3; i++) {
            lose(1);
            assertEquals(i, phones.get(0).world().players[1].losses);
            assertEquals(i < 3 ? 0 : 2, phones.get(1).world().picks(1));
            if (i < 3) untilPlay();
        }
        Session s = phones.get(1).session;
        for (int n : new int[] {1, 2, 2, 4, 6}) { // Bombe, Reichweite, doch nicht, Schild, Kick statt Bombe
            s.choose(n);
            run(0.2);
        }
        untilPlay();
        World.Player p = phones.get(0).world().players[1];
        assertTrue(p.gloomy() && p.shield && p.kick);
        assertEquals("1 2", p.bombs + " " + p.range);
        lose(0);
        assertEquals("nach einem Sieg vorbei", 0, phones.get(0).world().players[1].losses);
        assertEquals(1, phones.get(0).world().players[0].losses);
        assertEquals(1, phones.get(1).world().picks(1));
    }

    private Flight flight(int nr) { return (Flight) phones.get(nr).session.view.world; }

    @Test public void flyingIsSmoothAndBombsCountEverywhere() {
        delay = 40;
        jitter = 30;
        loss = 0.08;
        build(3);
        phones.get(2).session.start(Game.FLIGHT);
        run(2);
        for (Phone p : phones) p.session.press(p.nr + 1 << Flight.CHOOSE); // jeder ein anderes Flugzeug
        run(1);
        for (int q = 0; q < 3; q++) for (int k = 0; k < 3; k++) assertEquals(k, flight(q).planes[k].type);
        run(4);
        assertEquals("alle haben gewaehlt", Game.PLAY, flight(1).phase);
        Session own = phones.get(2).session;
        int jumps = 0;
        for (int i = 0; i < 500; i++) {
            own.hold(Flight.steer(i * 0.02) | (i % 60 < 30 ? Flight.FIRE : 0)); // Kreise
            Flight.Plane p = flight(2).planes[2];
            float x = p.x, y = p.y;
            boolean up = p.flying();
            run(0.0333);
            p = flight(2).planes[2];
            if (up && p.flying() && Math.hypot(flight(2).delta(x, p.x), p.y - y) > 1.4) jumps++;
        }
        assertTrue("Spruenge " + jumps, jumps < 5);
        Flight.Plane here = flight(2).planes[2], there = flight(0).planes[2];
        assertTrue(Math.hypot(flight(0).delta(here.x, there.x), here.y - there.y) < 6);
        Flight host = (Flight) phones.get(0).session.world;
        host.planes[2].bombs = 2;
        host.planes[2].y = 12;
        host.planes[2].down = 0;
        host.planes[2].safe = 90;
        run(0.5);
        assertEquals(2, flight(2).planes[2].bombs);
        own.press(Flight.BOMB);
        run(0.5);
        assertEquals("ein Druck, eine Bombe", 1, host.planes[2].bombs);
        host.planes[1].base = 0;
        host.planes[0].base = 0;
        run(3);
        for (int q = 0; q < 3; q++) assertEquals(2, flight(q).champion());
    }

    // ---- Gemeinsame Auswahl und Bereitschaft ----

    private void patient() { for (Phone p : phones) p.session.patience = 10_000; }

    @Test public void selectionIsTheSameEverywhere() {
        loss = 0.2;
        build(3);
        phones.get(0).session.setup(Game.RACE, 04444);
        run(3);
        for (int i = 0; i < 12; i++) {
            Phone p = phones.get(i % 3);
            int kind = i % 5, sizes = 02222 + (i % 4) * 0110;
            p.session.select(kind, sizes);
            if (i % 4 == 3) phones.get((i + 1) % 3).session.select((kind + 1) % 5, 03333); // zwei gleichzeitig
            run(4);
            for (Phone q : phones) {
                assertEquals(phones.get(0).session.kind(), q.session.kind());
                assertEquals(phones.get(0).session.sizes(), q.session.sizes());
            }
            if (i % 4 != 3) assertEquals(kind + " " + sizes, phones.get(1).session.kind() + " " + phones.get(1).session.sizes());
        }
        int kind = phones.get(0).session.kind();
        long sizes = phones.get(0).session.sizes();
        phones.add(new Phone(3)); // wer dazukommt, uebernimmt die Auswahl der anderen
        phones.get(3).session.setup((kind + 2) % 5, 06666);
        run(4);
        for (Phone q : phones) assertEquals(kind + " " + sizes, q.session.kind() + " " + q.session.sizes());
    }

    @Test public void startsWhenAllAreReadyOrAfterTenSeconds() {
        build(3);
        patient();
        run(1);
        phones.get(1).session.select(Game.ARENA, 04444);
        run(1);
        phones.get(2).session.setReady(true);
        run(1);
        for (Phone p : phones) assertTrue("" + p.session.countdown(), p.session.countdown() >= 8 && p.session.countdown() <= 10);
        phones.get(0).session.setReady(true);
        run(1);
        assertNull(phones.get(0).session.view);
        phones.get(1).session.setReady(true);
        run(1);
        for (int q = 0; q < 3; q++) assertEquals(Game.ARENA, game(q).kind());
        for (Phone p : phones) p.session.setJoined(false);
        run(2);
        for (Phone p : phones) p.session.setJoined(true);
        run(2);
        // Einer genuegt, dann aber erst nach zehn Sekunden und trotzdem mit allen
        phones.get(2).session.setReady(true);
        run(9);
        for (Phone p : phones) assertNull(p.session.view);
        run(2);
        for (int q = 0; q < 3; q++) assertEquals("3 4", crowd(game(q))[0] + " " + crowd(game(q))[1]);
        for (Phone p : phones) assertTrue(!p.session.isReady() && p.session.countdown() < 0);
    }

    @Test public void takingItBackOrChangingTheGameStopsTheCountdown() {
        build(2);
        patient();
        run(1);
        phones.get(0).session.setReady(true);
        run(5);
        phones.get(0).session.setReady(false);
        run(12);
        assertNull(phones.get(0).session.view);
        phones.get(0).session.setReady(true);
        run(5);
        phones.get(1).session.select(Game.FLIGHT, 05555);
        run(1);
        assertTrue("neue Auswahl, neu bereit", !phones.get(0).session.isReady() && phones.get(0).session.countdown() < 0);
        run(12);
        assertNull(phones.get(1).session.view);
        phones.get(0).session.setReady(true);
        phones.get(1).session.setReady(true);
        run(1);
        assertEquals("5", "" + crowd(game(1))[1]);
        assertEquals(Game.FLIGHT, game(1).kind());
    }

    // ---- Spielerzahl ----

    /** Zwei, die gar nichts tun: Jedes Spiel der Party muss trotzdem von selbst enden und wechseln. */
    private void idleParty(long sizes) {
        loss = 0.1;
        build(2);
        run(1);
        phones.get(0).session.start(Game.PARTY, sizes);
        run(2);
        for (int n = 1; n < 12; n++) {
            int kind = game(0).kind(), seconds = 0;
            boolean lasting = game(0).lasting();
            assertEquals(n, game(0).round);
            while (game(0).round == n && seconds++ < (lasting ? 3700 : 1000)) run(1);
            assertTrue("Spiel " + kind + " dauerte " + seconds + " s", seconds < (lasting ? 3700 : kind == Game.TREASURE ? 640 : kind == Game.SEA ? 960 : 330));
            assertTrue(game(0).kind() != kind);
        }
    }

    /** Dieselbe Spielerzahl fuer alle Spiele. */
    private static int everywhere(int size) { return size * 011111111; }

    @Test public void partyGoesOnWithoutAnyInput() { idleParty(everywhere(2)); }
    @Test public void allSettingsFitTogether() {
        long all = everywhere(6) | Game.TEAMS | Game.LASTING | Game.DRY | 255L << Game.OUT;
        for (int mode = 0; mode < Game.HUNT + Game.GOALS.length; mode++) {
            long sizes = all | Game.sea(mode);
            assertEquals(mode, Game.sea(sizes));
            for (int k = 0; k < Game.ALL; k++) {
                assertEquals(6, Game.players(sizes, k));
                assertTrue(!Game.takesPart(sizes, k));
            }
            Game g = new Sea();
            g.count(sizes);
            assertEquals(sizes, Game.decode(g.encode()).sizes);
            assertEquals(mode > 0, g.wide());
        }
        assertEquals("ohne Modus bleibt alles aus", 0, Game.sea(all));
    }

    private static long lucky() {
        long all = 0;
        for (int k = 0; k < Game.ALL; k++) all |= Game.luck(k);
        return all;
    }

    @Test public void partyWithRandomModesGoesOnWithoutAnyInput() { idleParty(everywhere(4) | lucky()); }

    @Test public void chanceDrawsEveryMode() {
        Random r = new Random(3);
        long rest = everywhere(5) | lucky() | 5L << Game.OUT;
        for (int kind = 0; kind < Game.ALL; kind++) {
            java.util.Set<String> seen = new java.util.HashSet<>();
            long sizes = rest;
            for (int i = 0; i < 400; i++) {
                sizes = Game.shuffle(sizes, kind, r);
                seen.add(Game.mode(kind, sizes));
                assertEquals("alles andere bleibt", rest, sizes & ~(Game.TEAMS | Game.LASTING | Game.DRY | 7L << Game.VIEW));
            }
            assertEquals(kind == Game.SEA ? 6 : Game.varied(kind) ? 2 : 1, seen.size());
        }
    }

    /** Jede Runde neu ausgelost, auf allen Geraeten gleich; Siege und Kennung bleiben, und ohne Zufall bleibt der Modus. */
    @Test public void chancePicksANewModeEachRound() {
        for (int kind : new int[] {Game.FLIGHT, Game.CANNON, Game.SEA}) for (int on = 0; on < 2; on++) {
            phones.clear();
            build(2);
            run(1);
            phones.get(0).session.start(kind, everywhere(4) | (on == 1 ? Game.luck(kind) : 0));
            run(2);
            java.util.Set<String> seen = new java.util.HashSet<>();
            int number = game(0).game;
            for (int n = 1; n < 9; n++) {
                assertEquals(n, game(0).round);
                assertEquals(kind, game(0).kind());
                assertEquals(number, game(0).game);
                assertEquals(game(0).sizes, game(1).sizes);
                assertEquals("die Auswahl im Menue bleibt", 0, phones.get(1).session.sizes() & (Game.TEAMS | Game.DRY | 7L << Game.VIEW));
                seen.add(Game.mode(kind, game(0).sizes));
                int seconds = 0;
                while (game(0).round == n && seconds++ < 1000) run(1);
                run(1);
            }
            assertTrue(kind + " " + seen, on == 1 ? seen.size() > 1 : seen.size() == 1);
        }
    }

    @Test public void partyWithTheWideSeaGoesOnWithoutAnyInput() { idleParty(everywhere(4) | Game.sea(1)); }
    @Test public void partyWithTheHuntGoesOnWithoutAnyInput() { idleParty(everywhere(4) | Game.sea(Game.HUNT)); }
    @Test public void partyWithTeamsGoesOnWithoutAnyInput() { idleParty(everywhere(4) | Game.TEAMS); }

    @Test public void computersHaveTheSameDifferentNamesEverywhere() {
        build(2);
        run(1);
        phones.get(0).session.start(Game.ARENA, 06666);
        run(2);
        Set<String> seen = new HashSet<>();
        for (int s = 0; s < Game.SLOTS; s++) {
            String name = phones.get(0).session.view.name(s);
            assertEquals(name, phones.get(1).session.view.name(s));
            assertTrue(name, seen.add(name));
            assertEquals(name, game(0).seats()[s] != null, name.matches("N[01]"));
        }
        for (int i = 0; i < 2000; i++) {
            Game g = Game.create(i % Game.ALL);
            g.game = random.nextInt();
            Set<String> names = new HashSet<>();
            for (int s = 0; s < Game.SLOTS; s++) assertTrue(names.add(g.nickname(s)));
        }
    }

    private int[] crowd(Game g) {
        int humans = 0, all = 0;
        for (int s = 0; s < Game.SLOTS; s++) {
            Game.Seat p = g instanceof Race ? ((Race) g).racer(s) : g.figure(s);
            if (p == null) continue;
            all++;
            if (g.seats()[s] != null) humans++;
        }
        return new int[] {humans, all};
    }

    @Test public void computersFillUpToTheNumberOfTheStarter() {
        for (int kind = 0; kind < Game.ALL; kind++)
            for (int size = 2; size <= 6; size++) {
                phones.clear();
                links.clear();
                air.clear();
                build(3);
                phones.get(1).session.start(kind, everywhere(size)); // nicht das fuehrende Geraet
                run(1.5);
                for (int q = 0; q < 3; q++) {
                    int[] c = crowd(game(q));
                    assertEquals("Spiel " + kind + " mit " + size, "3 " + (kind == Game.SKETCH ? 3 : kind == Game.CANNON || kind == Game.SEA ? Math.max(4, size + size % 2) : Math.max(3, size)), c[0] + " " + c[1]);
                }
            }
    }

    @Test public void guestsReplaceComputersAndLeaversAreReplaced() {
        build(1);
        phones.get(0).session.start(Game.PARTY, everywhere(4));
        run(1);
        untilNext();
        assertEquals("1 4", crowd(game(0))[0] + " " + crowd(game(0))[1]);
        phones.add(new Phone(1));
        run(3);
        win(0);
        untilNext();
        assertEquals("2 4", crowd(game(1))[0] + " " + crowd(game(1))[1]);
        phones.get(1).session.setJoined(false);
        run(2);
        win(0);
        untilNext();
        assertEquals("1 4", crowd(game(0))[0] + " " + crowd(game(0))[1]);
        assertEquals(3, game(0).round);
    }

    @Test public void partyLeavesOutWhatIsNotWanted() {
        build(2);
        long out = 1 << Game.SKETCH | 1 << Game.BOMBER | 1 << Game.TREASURE | 1 << Game.ARENA | 1 << Game.CANNON | 1 << Game.SEA;
        phones.get(1).session.select(Game.PARTY, everywhere(2) | out << Game.OUT);
        run(3);
        assertEquals("beide wissen es", phones.get(1).session.sizes(), phones.get(0).session.sizes());
        phones.get(0).session.setReady(true);
        phones.get(1).session.setReady(true);
        run(2);
        for (int round = 0; round < 8; round++) {
            untilNext();
            int kind = game(0).kind();
            assertTrue("" + kind, kind == Game.RACE || kind == Game.FLIGHT);
            assertEquals(kind == Game.RACE ? Game.FLIGHT : Game.RACE, game(1).next);
            win(0);
        }
        Random r = new Random(1);
        for (int mask = 0; mask < 1 << Game.ALL; mask++) for (int last = -1; last < Game.ALL; last++) {
            int kind = Game.draw((long) mask << Game.OUT, last, r);
            assertTrue(kind >= 0 && kind < Game.ALL);
            if (Integer.bitCount(mask) <= Game.ALL - 2) assertTrue(kind != last && Game.takesPart((long) mask << Game.OUT, kind));
        }
    }

    @Test public void partyUsesTheNumberOfEachGame() {
        build(2);
        phones.get(1).session.start(Game.PARTY, 034645263); // Bomben 3, Kart 6, Bogen 2, Flug 5, Schatz 4, Kanonen 6, See 4, Malpost ohne Computer
        run(1.5);
        int[] want = {3, 6, 2, 5, 4, 6, 4, 2};
        Set<Integer> seen = new HashSet<>();
        for (int round = 0; round < 32; round++) {
            untilNext();
            for (int q = 0; q < 2; q++) assertEquals("Spiel " + game(q).kind(), want[game(q).kind()], crowd(game(q))[1]);
            seen.add(game(0).kind());
            win(0);
        }
        assertEquals(Game.ALL, seen.size());
    }

    // ---- Malpost ----

    private final Map<Integer, Pen> pens = new HashMap<>();

    /** Jeder malt und tippt auf seinem Geraet, bis die Bedingung gilt; Strich fuer Strich wie ein Finger. */
    private void paint(java.util.function.BooleanSupplier until, int most) {
        for (int i = 0; !until.getAsBoolean(); i++) {
            assertTrue("dauert zu lange", i < most * 30);
            for (Phone p : phones) {
                Session.View v = p.session.view;
                if (!p.on || v == null || !(v.world instanceof Sketch)) continue;
                Sketch g = (Sketch) v.world;
                Pen pen = pens.computeIfAbsent(p.nr, k -> new Pen());
                pen.follow(g, v.slot);
                if (pen.busy(g, v.slot) && !pen.done && v.absent == null) {
                    if (g.job(g.chain(v.slot, g.step), g.step) == Sketch.TEXT) {
                        if (i % 5 == 0) pen.type((char) ('a' + random.nextInt(26)));
                        pen.done = pen.text().length() > 8 + p.nr;
                    } else {
                        if (i % 20 == 0) pen.down(random.nextInt(1000), random.nextInt(700));
                        for (int k = 0; k < 2; k++) pen.move(random.nextInt(1000), random.nextInt(700));
                        pen.done = pen.sheet().length > 900 + 100 * p.nr;
                        if (pen.done) pen.up();
                    }
                }
                p.session.mail(pen.mail(g, v.slot));
                if (g.stage == Sketch.SHOW && i % 30 == 0) p.session.press(Sketch.NEXT | g.place() << Sketch.PLACE);
            }
            run(0.033);
        }
    }

    private Sketch sketch(int q) { return (Sketch) game(q); }

    private void sameAlbum(int... who) {
        Sketch a = sketch(who[0]);
        for (int q : who) for (int c = 0; c < a.chains(); c++) for (int e = 0; e < a.chains(); e++) {
            Sketch.Work w = sketch(q).work(c, e);
            assertTrue(q + ": " + c + "/" + e + " " + w.have() + " von " + w.total, w.filled() && w.complete());
            assertEquals(e % 2 == 0 ? Sketch.INK : Sketch.TEXT, w.type);
            assertTrue(java.util.Arrays.equals(a.work(c, e).data, w.data));
        }
    }

    @Test public void picturesReachEveryoneInTimeDespiteLosses() {
        loss = 0.25;
        for (int n = 2; n <= 6; n += 2) {
            phones.clear();
            links.clear();
            air.clear();
            pens.clear();
            build(n);
            phones.get(1).session.start(Game.SKETCH, everywhere(4));
            run(2);
            for (int step = 1; step < n; step++) {
                int want = step;
                paint(() -> game(0).phase == Game.PLAY && sketch(0).step == want && sketch(0).stage == Sketch.WORK, 60);
                for (int q = 0; q < n; q++) { // wer jetzt raten soll, hat das Bild schon ganz
                    Sketch g = sketch(q);
                    if (g.step != want) continue;
                    int c = g.chain(game(q).slotOf(100 + q), want);
                    assertTrue(n + " " + q + " " + step, g.work(c, want - 1).complete());
                }
            }
            paint(() -> sketch(0).stage == Sketch.SHOW, 60);
            run(3);
            int[] all = new int[n];
            for (int q = 0; q < n; q++) all[q] = q;
            sameAlbum(all);
            paint(() -> game(0).round == 2, 200);
            assertEquals(Game.SKETCH, game(0).kind());
        }
    }

    @Test public void aLostLeaderLosesNoPicture() {
        for (int when = 0; when < 3; when++) {
            loss = 0.1;
            phones.clear();
            links.clear();
            air.clear();
            pens.clear();
            build(4);
            phones.get(0).session.start(Game.SKETCH);
            run(1);
            int step = when + 1;
            paint(() -> game(0).phase == Game.PLAY && sketch(0).step == step && sketch(0).stage == Sketch.WORK, 120);
            long more = now + 700;
            paint(() -> now > more, 9);
            phones.get(0).on = false; // mitten im Strich
            paint(() -> phones.get(1).session.view.canGoOn, 20);
            phones.get(1).session.goOn();
            paint(() -> sketch(1).stage == Sketch.SHOW, 200);
            run(4);
            Sketch a = sketch(1);
            for (int c = 0; c < 4; c++) for (int e = 0; e < 4; e++) for (int q = 1; q < 4; q++) {
                Sketch.Work w = sketch(q).work(c, e);
                assertTrue("vollstaendig", w.complete() && java.util.Arrays.equals(w.data, a.work(c, e).data));
                if (a.author(c, e) != 0) assertTrue(when + " fehlt " + c + "/" + e, w.filled() && w.total > 0);
            }
        }
    }

    @Test public void whoReopensTheAppDrawsOnTheSameSheet() {
        build(3);
        phones.get(0).session.start(Game.SKETCH);
        run(1);
        paint(() -> game(0).phase == Game.PLAY && sketch(0).stage == Sketch.WORK, 20);
        long more = now + 1300;
        paint(() -> now > more, 9);
        int slot = game(1).slotOf(101), before = sketch(0).work(sketch(0).chain(slot, 0), 0).total;
        assertTrue(before > 0);
        Phone back = reopen(1);
        run(3);
        assertEquals(slot, game(0).slotOf(back.id()));
        paint(() -> sketch(0).step == 1, 60);
        run(1);
        assertTrue(sketch(0).work(sketch(0).chain(slot, 0), 0).total > before + 200);
    }

    /** Funkloecher, Abstuerze und neu geoeffnete Apps, waehrend alle malen: Es geht immer weiter, und am Schluss haben alle dasselbe Album. */
    @Test public void drawingSurvivesChaos() {
        for (int seed = 0; seed < 14; seed++) {
            Random dice = new Random(seed);
            phones.clear();
            links.clear();
            air.clear();
            pens.clear();
            cut.clear();
            loss = 0.15;
            build(4);
            phones.get(0).session.start(Game.SKETCH);
            run(1);
            for (int i = 0; i < 25; i++) {
                Phone p = phones.get(dice.nextInt(4));
                int what = dice.nextInt(5);
                if (what < 2) p.on = !p.on;
                else if (what == 2) p.session.goOn();
                else if (what == 3) {
                    String pair = Math.min(p.nr, (p.nr + 1) % 4) + "-" + Math.max(p.nr, (p.nr + 1) % 4);
                    if (!cut.remove(pair)) cut.add(pair);
                }
                long end = now + 400 + dice.nextInt(4000);
                paint(() -> now > end, 9);
            }
            cut.clear();
            for (Phone p : phones) p.on = true;
            paint(() -> {
                for (Phone p : phones) if (p.session.view == null || !(p.session.view.world instanceof Sketch)) return true;
                int g = game(0).game;
                for (Phone p : phones) if (game(p.nr).game != g || game(p.nr).phase != Game.PLAY || sketch(p.nr).stage != Sketch.SHOW) return false;
                return true;
            }, 900);
            long end = now + 3000;
            paint(() -> now > end, 9);
            for (Phone p : phones) for (Phone q : phones) {
                if (p.session.view == null || q.session.view == null || game(p.nr).game != game(q.nr).game || game(p.nr).round != game(q.nr).round || sketch(p.nr).stage != Sketch.SHOW || sketch(q.nr).stage != Sketch.SHOW) continue;
                for (int k = 0; k < sketch(p.nr).album.length; k++) assertTrue(seed + " " + k, java.util.Arrays.equals(sketch(p.nr).album[k].data, sketch(q.nr).album[k].data) && sketch(p.nr).album[k].complete());
            }
        }
    }

    @Test public void aloneThereIsNoDrawing() {
        build(1);
        phones.get(0).session.start(Game.SKETCH);
        run(3);
        assertNull(phones.get(0).session.view);
        for (int i = 0; i < 40; i++) {
            phones.clear();
            build(1);
            phones.get(0).session.start(Game.PARTY, everywhere(2) | 127L - (1 << Game.BOMBER) << Game.OUT);
            run(1);
            assertEquals(Game.BOMBER, game(0).kind());
            assertEquals(Game.BOMBER, game(0).next);
            if (i > 0) continue;
            untilNext();
            win(0);
            untilNext();
            assertEquals(2, game(0).round);
            assertEquals(Game.BOMBER, game(0).kind());
        }
    }

    @Test public void thePartyContinuesWhenOnlyOneIsLeftAfterDrawing() {
        build(2);
        phones.get(0).session.start(Game.PARTY, everywhere(2) | 127L - (1 << Game.BOMBER) << Game.OUT);
        run(1);
        untilNext();
        if (game(0).kind() == Game.BOMBER) {
            win(0);
            untilNext();
        }
        assertEquals(Game.SKETCH, game(0).kind());
        phones.get(1).session.setJoined(false);
        run(1);
        assertEquals(Sketch.SHOW, sketch(0).stage);
        for (int round = 0; round < 3; round++) {
            win(0);
            untilNext();
            assertEquals(Game.BOMBER, game(0).kind());
        }
    }

    // ---- Chat ----

    @Test public void chatArrivesOnceEvenOverRelaysAndDuringTheGame() {
        loss = 0.35;
        build(3);
        cut.add("0-2"); // nur ueber das mittlere Geraet
        run(8);
        List<Chat> chats = new ArrayList<>();
        for (Phone p : phones) chats.add(new Chat(p.mesh, () -> now));
        phones.get(0).session.start(Game.BOMBER);
        run(4);
        int game = phones.get(2).world().game;
        for (int i = 0; i < 20; i++) {
            chats.get(0).send("  Hallo\n" + i + " ");
            for (int k = 0; k < 40; k++) {
                for (Chat c : chats) c.step();
                run(0.1);
            }
        }
        for (int q = 1; q < 3; q++) {
            List<Chat.Line> lines = chats.get(q).lines();
            assertTrue("Geraet " + q + " hat " + lines.size(), lines.size() >= 18 && lines.size() <= 20);
            Set<String> different = new HashSet<>();
            for (Chat.Line l : lines) {
                different.add(l.text);
                assertEquals("N0", l.name);
                assertTrue(!l.own && l.text.matches("Hallo \\d+"));
            }
            assertEquals("keine doppelt", lines.size(), different.size());
            assertEquals(lines.size(), chats.get(q).unread());
        }
        assertEquals("Spiel laeuft weiter", game, phones.get(2).world().game);
        assertNull(phones.get(1).session.view.absent);
        assertEquals(20, chats.get(0).lines().size());
        assertEquals("eigene werden nicht eingeblendet", 0, chats.get(0).fresh(100_000).size());
        assertEquals(3, chats.get(1).fresh(1_000_000).size());
        chats.get(1).read();
        assertEquals(0, chats.get(1).unread());
        chats.get(0).send("   ");
        assertEquals(20, chats.get(0).lines().size());
        assertEquals(Chat.MAX, Chat.clean(new String(new char[500]).replace('\0', 'x'), Chat.MAX).length());
    }

    // ---- Partymodus ----

    private Game game(int nr) { return phones.get(nr).session.view.world; }

    /** Beendet die Runde so, dass dieser Platz gewinnt. */
    private void win(int slot) {
        Game g = phones.get(0).session.world;
        for (int s = 0; s < Game.SLOTS; s++) {
            if (g instanceof World && ((World) g).players[s] != null) ((World) g).players[s].alive = s == slot;
            if (g instanceof Arena && ((Arena) g).fighters[s] != null) ((Arena) g).fighters[s].alive = s == slot;
            if (g instanceof Flight && ((Flight) g).planes[s] != null) ((Flight) g).planes[s].base = s == slot ? 3 : 0;
            if (g instanceof Treasure) ((Treasure) g).winner = slot;
            if (g instanceof Sea && ((Sea) g).ships[s] != null) { // allein gegen alle
                ((Sea) g).ships[s].side = s == slot ? 0 : 1;
                ((Sea) g).base[1] = 0;
            }
            if (g instanceof Cannon && ((Cannon) g).guns[s] != null) { // allein gegen alle
                ((Cannon) g).guns[s].side = s == slot ? 0 : 1;
                ((Cannon) g).guns[s].hp = s == slot ? 50 : 0;
            }
        }
        if (g instanceof Sketch) { // die letzte Seite
            Sketch k = (Sketch) g;
            k.step = k.at = k.chains();
            k.stage = Sketch.SHOW;
            k.page = Math.max(0, k.chains() - 1);
            k.timer = 1;
        }
        if (g instanceof Race) {
            Race r = (Race) g;
            for (int s = 0; s < Game.SLOTS; s++) if (r.racer(s) != null && r.karts[s] == null) r.racer(s).lap = Race.LAPS + 1; // die Computer sind mit im Ziel
            r.karts[slot].lap = Race.LAPS + 1;
            r.clock = 2000;
            r.timer = 0;
        }
        for (int i = 0; game(0).phase != Game.END; i++) {
            run(0.1);
            assertTrue(i < 100);
        }
        run(0.3);
    }

    private void untilNext() {
        for (int i = 0; game(0).phase != Game.PLAY; i++) {
            run(0.1);
            assertTrue(i < 400);
        }
        run(0.3);
    }

    @Test public void partyChangesTheGameAndCarriesEverythingAlong() {
        loss = 0.05;
        build(3);
        phones.get(1).session.start(Game.PARTY, Game.alone(0));
        run(1);
        untilNext();
        Set<Integer> seen = new HashSet<>();
        Set<String> gifts = new HashSet<>();
        int[] wins = new int[3], losses = new int[3];
        for (int round = 1; round <= 30; round++) {
            Game g = game(0);
            int kind = g.kind(), winner = round % 9 < 5 ? 1 : 2;
            seen.add(kind);
            assertTrue(g.party && g.round == round && g.next != kind);
            for (Phone p : phones) assertEquals(kind, game(p.nr).kind());
            win(winner);
            int king = game(1).champion();
            assertEquals(winner, king);
            for (int s = 0; s < 3; s++) {
                losses[s] = s == king ? 0 : losses[s] + 1;
                if (s == king) wins[s]++;
                Game.Seat p = game(2).seats()[s];
                assertEquals("Niederlagen", losses[s], p.losses);
                assertEquals("Siege", wins[s], p.wins);
                assertEquals(s == king ? 1 : losses[s] < 3 ? 0 : game(2).next == Game.ARENA ? 1 : 2, game(s).picks(s));
            }
            int next = game(1).next;
            int[] offer = Game.offer(next);
            for (int s = 0; s < 3; s++) {
                phones.get(s).session.choose(2);
                run(0.2);
                if (game(s).picks(s) == 2) phones.get(s).session.choose(3);
            }
            untilNext();
            for (int q = 0; q < 3; q++) {
                assertEquals(next, game(q).kind());
                for (int s = 0; s < 3; s++) {
                    Game.Seat p = game(q).seats()[s];
                    assertEquals("Krone", s == king, p.crown);
                    assertEquals(losses[s] >= 3, p.gloomy());
                    boolean one = s == king || losses[s] >= 3, two = losses[s] >= 3 && next != Game.ARENA;
                    assertEquals(one ? offer[1] : 0, p.gift);
                    assertEquals(two ? offer[2] : 0, p.gift2);
                    if (one) gifts.add(next + (two ? "zwei" : "eins"));
                    if (next == Game.RACE && one) assertEquals(offer[1], ((Race) game(q)).karts[s].item);
                    if (next == Game.RACE && two) assertEquals(offer[2], ((Race) game(q)).karts[s].item2);
                    if (next == Game.ARENA) assertEquals(one ? offer[1] : 0, ((Arena) game(q)).fighters[s].special);
                    if (next == Game.ARENA) assertEquals(losses[s] < 3 ? 3 : losses[s] == 3 ? 4 : 5, ((Arena) game(q)).fighters[s].hearts);
                }
            }
        }
        assertEquals("alle Spiele mit Wertung", Game.ALL - 1, seen.size());
        assertEquals("" + gifts, 2 * Game.ALL - 3, gifts.size()); // im Bogenkampf nie zwei
    }

    @Test public void partyGoesOnAloneAndWithGuestsAndWithoutTheLeader() {
        build(1);
        phones.get(0).session.start(Game.PARTY);
        run(1);
        for (int round = 1; round < 6; round++) {
            untilNext();
            assertEquals(round, game(0).round);
            win(0);
        }
        phones.add(new Phone(1));
        phones.add(new Phone(2));
        run(3);
        untilNext();
        for (int i = 0; phones.get(2).session.view.slot < 0; i++) {
            win(0);
            untilNext();
            assertTrue(i < 3);
        }
        int round = game(1).round, kind = game(1).kind(), next = game(1).next;
        phones.get(0).on = false; // das fuehrende Geraet stuerzt ab
        run(6);
        phones.get(1).session.goOn();
        run(6);
        assertEquals(round, game(1).round);
        assertEquals(kind + " " + next, game(1).kind() + " " + game(1).next);
        assertTrue(game(2).party && game(2).tick > 0);
    }

    @Test public void crownAndLossesSurviveTheMenu() {
        play(2);
        for (int i = 0; i < 3; i++) {
            lose(1);
            if (i < 2) untilPlay();
        }
        for (Phone p : phones) p.session.setJoined(false);
        run(3);
        for (Phone p : phones) {
            assertNull(p.session.view);
            p.session.setJoined(true);
        }
        run(2);
        phones.get(1).session.start(Game.ARENA);
        run(5);
        for (int q = 0; q < 2; q++) {
            assertTrue(arena(q).fighters[0].crown && !arena(q).fighters[1].crown);
            assertTrue(arena(q).fighters[1].gloomy() && arena(q).fighters[1].hearts == 4);
            assertEquals(0, arena(q).fighters[0].wins);
        }
    }

    private Race race(int nr) { return (Race) phones.get(nr).session.view.world; }

    @Test public void raceAloneAgainstComputerAndLateGuest() {
        build(1);
        phones.get(0).session.start(Game.BOMBER);
        run(2);
        phones.get(0).session.setJoined(false);
        run(1);
        phones.get(0).session.setJoined(true);
        phones.get(0).session.start(Game.RACE);
        run(6);
        assertEquals(Game.PLAY, race(0).phase);
        assertTrue(race(0).karts[0].speed > 1);
        assertTrue(race(0).bots[1] != null && race(0).bots[3] != null);
        phones.add(new Phone(1));
        run(3);
        assertEquals(-1, phones.get(1).session.view.slot);
        for (int i = 0; race(0).round == 1; i++) {
            run(1);
            assertTrue(i < 280);
        }
        run(1);
        assertEquals(1, phones.get(1).session.view.slot);
        assertNull(race(0).bots[1]);
    }

    @Test public void raceIsSmoothAndTheSameEverywhere() {
        delay = 40;
        jitter = 30;
        loss = 0.05;
        build(3);
        phones.get(2).session.start(Game.RACE);
        run(6);
        Phone p = phones.get(2);
        for (Phone q : phones) assertEquals(race(0).game, race(q.nr).game);
        int jumps = 0;
        for (int i = 0; i < 600; i++) {
            Race.Kart k = race(2).karts[2];
            Track t = race(2).track();
            int n = t.nearest(k.x, k.y), at = t.next(n, 12);
            float off = Race.wrap((float) Math.atan2(t.y[at] - k.y, t.x[at] - k.x) - k.angle);
            p.session.hold(Race.steering(Math.round(off * 14)));
            float x = k.x, y = k.y;
            run(0.0333);
            k = race(2).karts[2];
            if (Math.hypot(k.x - x, k.y - y) > 16) jumps++; // bei Schub zwei Schritte auf einmal
        }
        assertTrue("Spruenge " + jumps, jumps < 4);
        Race.Kart here = race(2).karts[2], there = race(0).karts[2];
        assertTrue(Math.hypot(here.x - there.x, here.y - there.y) < 40);
        assertTrue(here.lap >= 1);
    }

    @Test public void raceGoesOnWhenTheLeaderLeaves() {
        build(2);
        phones.get(0).session.start(Game.RACE);
        run(8);
        phones.get(0).session.setJoined(false);
        run(3);
        assertNull(phones.get(0).session.view);
        int tick = race(1).tick;
        run(1);
        assertTrue(race(1).tick > tick + 25);
        assertTrue(race(1).karts[0].left);
    }

    private Arena arena(int nr) { return (Arena) phones.get(nr).session.view.world; }

    /** Antippen, senden, naechste Runde: Es muss genau die gewaehlte Pfeilart sein und auch nach dem Loslaufen bleiben. */
    @Test public void chosenArrowArrivesInTheNextFight() {
        build(2);
        phones.get(0).session.start(Game.ARENA);
        run(5);
        for (int kind = 1; kind < Arena.KINDS; kind++) {
            int lead = 0; // wer startet, fuehrt
            for (int slot = 0; slot < 2; slot++) {
                Arena a = (Arena) phones.get(lead).session.world;
                int me = a.slotOf(phones.get(slot).mesh.id);
                a.fighters[me].losses = 2;
                a.fighters[1 - me].losses = 0;
                a.fighters[me].alive = false;
                for (int n = 0; arena(slot).phase != Game.END; n++) {
                    run(0.1);
                    assertTrue("Art " + kind + " Platz " + slot + "/" + me + " Phase " + arena(slot).phase + " Runde " + arena(slot).round + " lebt " + arena(0).alive() + " haengt " + phones.get(0).session.view.stalled, n < 100);
                }
                phones.get(slot).session.choose(kind % 7 + 1); // erst eine andere, dann die richtige
                run(0.3);
                phones.get(slot).session.choose(kind);
                for (int n = 0; arena(slot).phase != Game.PLAY; n++) {
                    run(0.1);
                    assertTrue(n < 300);
                }
                run(4);
                for (int q = 0; q < 2; q++) {
                    Arena.Fighter f = arena(q).fighters[me];
                    if (!f.alive) continue;
                    assertEquals(kind, f.special);
                    assertTrue(f.loaded && f.extra >= Arena.GIFT);
                    assertTrue(arena(q).fighters[1 - me].crown && !f.crown);
                }
            }
        }
    }

    @Test public void duelIsSmoothAndShotsArrive() {
        delay = 40;
        jitter = 30;
        loss = 0.1;
        build(3);
        phones.get(2).session.start(Game.ARENA);
        run(5);
        for (Phone q : phones) {
            assertEquals(arena(0).game, arena(q.nr).game);
            assertEquals(3, arena(q.nr).alive());
        }
        Phone p = phones.get(2);
        for (int i = 0; i < 300; i++) {
            if (i % 20 == 0) p.session.hold((random.nextBoolean() ? Arena.LEFT : Arena.RIGHT) | (random.nextInt(3) == 0 ? Arena.JUMP : 0));
            Arena.Fighter f = arena(2).fighters[2];
            float x = f.x, y = f.y;
            run(0.0333);
            f = arena(2).fighters[2];
            assertTrue("Schritt " + i, Math.abs(Ground.delta(x, f.x)) + Math.abs(y - f.y) < 2.4f);
        }
        p.session.hold(0);
        run(1);
        Arena.Fighter here = arena(2).fighters[2], there = arena(0).fighters[2];
        assertEquals(there.x, here.x, 0.01f);
        assertEquals(there.y, here.y, 0.01f);
        int had = Arena.ammo(here);
        p.session.press(Arena.SHOOT | 200 << 8 | 60 << 16);
        run(0.6);
        assertEquals("Schuss kommt trotz Verlusten an", had - 1, Arena.ammo(arena(0).fighters[2]));
    }

    @Test public void duelAloneAndPauseWork() {
        build(1);
        phones.get(0).session.start(Game.ARENA);
        run(5);
        assertEquals(3, arena(0).alive());
        assertTrue(arena(0).fighters[1].bot && arena(0).fighters[2].bot);
        assertNull(phones.get(0).session.view.absent);
        phones.get(0).session.setJoined(false);
        run(1);
        phones.add(new Phone(1));
        phones.get(0).session.setJoined(true);
        run(3);
        phones.get(1).session.start(Game.ARENA);
        run(5);
        assertEquals(2, arena(0).alive());
        phones.get(1).on = false;
        run(4);
        assertEquals("N1", phones.get(0).session.view.absent);
        phones.get(1).on = true;
        run(6);
        assertNull(phones.get(0).session.view.absent);
    }

    @Test public void quickTapCounts() {
        build(2);
        phones.get(0).session.start(Game.BOMBER);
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
        phones.get(3).session.start(Game.BOMBER);
        run(5);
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

    /** Gegen den Computer darf man anhalten; so lange steht alles, und die anderen koennen ohne einen spielen. */
    @Test public void aloneOneCanPauseAndTheOthersPlayWithoutHim() {
        build(3);
        phones.get(0).session.patience = phones.get(1).session.patience = phones.get(2).session.patience = 0;
        phones.get(1).session.setJoined(false);
        phones.get(2).session.setJoined(false);
        run(2);
        phones.get(0).session.start(Game.BOMBER);
        run(8);
        assertTrue(phones.get(0).session.view.solo);
        phones.get(1).session.setJoined(true);
        phones.get(2).session.setJoined(true);
        run(3);
        assertEquals("schaut zu", -1, phones.get(1).session.view.slot);
        phones.get(0).session.halt(true);
        run(1);
        Session.View v = phones.get(0).session.view;
        assertTrue(v.halted && v.absent != null && !v.canGoOn);
        byte[] before = v.world.encode();
        run(2);
        assertNull("Zuschauer kehren ins Menue zurueck", phones.get(1).session.view);
        assertEquals(2, phones.get(1).session.ready());
        phones.get(1).session.start(Game.BOMBER);
        run(400);
        assertTrue(phones.get(1).world().game != phones.get(0).world().game);
        org.junit.Assert.assertArrayEquals("nichts hat sich bewegt", before, phones.get(0).session.view.world.encode());
        phones.get(0).session.halt(false);
        run(1);
        assertTrue(phones.get(0).world().hold > 0 && phones.get(0).session.view.absent == null);
        run(3);
        assertTrue(phones.get(0).world().hold == 0 && !phones.get(0).session.view.halted);
    }

    @Test public void withOthersNobodyCanPause() {
        build(2);
        phones.get(0).session.start(Game.BOMBER);
        run(6);
        for (Phone p : phones) {
            assertTrue(!p.session.view.solo);
            assertNull(p.session.save());
            p.session.halt(true);
        }
        int tick = phones.get(0).world().tick;
        run(1);
        for (Phone p : phones) assertTrue(!p.session.view.halted && p.session.view.absent == null && p.world().tick > tick);
    }

    /** Jedes Spiel laesst sich mitten in der Runde aufheben und mit neuer Kennung zu Ende spielen. */
    @Test public void everyGameSurvivesClosingTheApp() {
        long[] modes = {0, Game.TEAMS | Game.LASTING | Game.DRY | Game.sea(1), Game.sea(2), Game.sea(Game.CARRIERS)};
        for (int kind = 0; kind < Game.SKETCH; kind++) for (long mode : modes) {
            long[] clock = {5000};
            long sizes = mode;
            for (int k = 0; k < Game.ALL; k++) sizes |= Game.sized(k, 4);
            Session a = new Session(new Mesh(77, "A", () -> clock[0]), () -> clock[0], new Random(kind));
            a.start(kind, sizes);
            for (int i = 0; i < 1500; i++, clock[0] += 33) a.step();
            byte[] kept = a.save();
            assertNotNull("Spiel " + kind, kept);
            Game before = a.view.world;
            Session b = new Session(new Mesh(-5, "A", () -> clock[0]), () -> clock[0], new Random(9));
            assertTrue(b.resume(kept));
            assertTrue("sofort zu sehen", b.view != null && b.view.halted && b.view.solo);
            for (int i = 0; i < 200; i++, clock[0] += 33) b.step();
            assertEquals(before.game, b.view.world.game);
            assertEquals(before.phase, b.view.world.phase);
            assertEquals(before.timer, b.view.world.timer);
            assertEquals(a.view.slot, b.view.slot);
            assertNotNull("noch einmal weg", b.save());
            b.halt(false);
            for (int i = 0; i < 900; i++, clock[0] += 33) b.step();
            assertTrue(b.view.solo && b.view.absent == null && !java.util.Arrays.equals(before.encode(), b.view.world.encode()));
        }
        Session c = new Session(new Mesh(1, "A", () -> 0), () -> 0, new Random(1));
        assertTrue(!c.resume(null) && !c.resume(new byte[] {0}) && !c.resume(new byte[300]));
        assertNull(c.view);
    }

    /** Alles durcheinander: Funkloecher, neu geoeffnete Apps, Pausen, Ausstiege. Danach finden sich immer alle wieder. */
    @Test public void nobodyGetsStuckWhateverHappens() {
        for (int seed = 0; seed < 12; seed++) {
            Random dice = new Random(seed);
            phones.clear();
            links.clear();
            air.clear();
            cut.clear();
            loss = 0.05;
            build(4);
            int fresh = 1000 * (seed + 1);
            for (int i = 0; i < 120; i++) {
                int nr = dice.nextInt(4);
                Phone p = phones.get(nr);
                int what = dice.nextInt(9);
                if (what == 0) p.on = !p.on;
                else if (what == 1) p.session.setJoined(false);
                else if (what == 2) p.session.setJoined(true);
                else if (what == 3 && p.session.view == null) p.session.start(dice.nextInt(Game.ALL), Game.sized(0, 4) | Game.sized(3, 5));
                else if (what == 4) p.session.halt(dice.nextInt(3) > 0);
                else if (what == 5) {
                    String pair = Math.min(nr, (nr + 1) % 4) + "-" + Math.max(nr, (nr + 1) % 4);
                    if (!cut.remove(pair)) cut.add(pair);
                } else if (what == 6) { // App zu und wieder auf
                    byte[] saved = p.session.save();
                    int id = fresh++, device = p.mesh.device;
                    Phone again = new Phone(nr) {
                        @Override int id() { return id; }
                    };
                    again.mesh.device = device;
                    if (saved != null) assertTrue(again.session.resume(saved));
                    phones.set(nr, again);
                } else if (what == 7) p.session.goOn();
                run(0.5 + dice.nextInt(3));
                for (Phone q : phones) {
                    Session.View v = q.session.view;
                    if (v != null && v.halted) assertTrue("nur allein " + seed, v.solo && v.absent != null);
                }
            }
            cut.clear();
            for (Phone p : phones) {
                p.on = true;
                p.session.halt(false);
                p.session.setJoined(false);
            }
            run(3);
            for (Phone p : phones) assertNull(p.session.view);
            for (Phone p : phones) p.session.setJoined(true);
            run(4);
            for (Phone p : phones) assertEquals("alle da " + seed, 4, p.session.ready());
            phones.get(dice.nextInt(4)).session.start(Game.BOMBER);
            run(3);
            for (Phone p : phones) {
                assertNotNull(p.session.view);
                assertEquals("ein Spiel fuer alle " + seed, phones.get(0).session.view.world.game, p.session.view.world.game);
                assertTrue(p.session.view.slot >= 0 && p.session.view.absent == null);
            }
        }
    }
}
