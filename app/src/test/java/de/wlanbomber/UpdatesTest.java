package de.wlanbomber;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Random;

public class UpdatesTest {
    private long now = 100_000;
    private final Random random = new Random(7);
    private final Deque<Runnable> air = new ArrayDeque<>();
    private final Mesh oldMesh = new Mesh(1, "Alt", () -> now), newMesh = new Mesh(2, "Neu", () -> now);
    private final Updates old = new Updates(oldMesh, 10, "5.10", () -> now), fresh = new Updates(newMesh, 11, "6.11", () -> now);
    private double loss;
    private boolean spoil, cut;
    private byte[] result;

    private final class Way implements Mesh.Link {
        final Mesh to;
        Mesh.Link back;
        boolean dead;
        Way(Mesh to) { this.to = to; }
        @Override public boolean slow() { return false; }
        @Override public void send(byte[] d) {
            if (cut || dead || random.nextDouble() < loss) return;
            byte[] copy = d.clone();
            if (spoil && copy.length > 500) copy[100] ^= 1;
            air.add(() -> to.receive(copy, 0, copy.length, back));
        }
    }

    private final Way there = new Way(newMesh), here = new Way(oldMesh);

    private byte[] prepare(int size) {
        there.back = here;
        here.back = there;
        byte[] apk = new byte[size];
        random.nextBytes(apk);
        fresh.offer(apk);
        old.offer(new byte[] {1});
        for (int i = 0; i < 4; i++) hello();
        return apk;
    }

    private void hello() {
        old.announce(Collections.singletonList(there));
        fresh.announce(Collections.singletonList(here));
        deliver();
        now += 1000;
    }

    private void deliver() { while (!air.isEmpty()) air.poll().run(); }

    private void run(int seconds) {
        for (int i = 0; i < seconds * 30 && old.loading(); i++, now += 33) {
            old.step();
            deliver();
        }
    }

    @Test public void oldKeyNeedsAFreshInstall() {
        Updates.Peer p = new Updates.Peer(1);
        p.code = 39; // letzter Bau mit dem alten Schluessel
        assertTrue(p.stranded());
        p.code = 40;
        assertFalse(p.stranded());
    }

    @Test public void bothSeeWhoIsNewer() {
        prepare(5000);
        assertEquals("Neu 6.11", old.newest().name + " " + old.newest().version);
        assertNull(old.older());
        assertNull(fresh.newest());
        assertEquals("5.10", fresh.older().version);
        assertFalse(old.stranger());
        now += 10_000;
        assertEquals("kurze Aussetzer lassen die Liste nicht flackern", 1, fresh.older() == null ? 0 : 1);
        now += 10_000;
        assertNull("nicht mehr da", old.newest());
        assertNull(fresh.older());
    }

    /** Verschluckt der Router Rundrufe, kommt nur alle 10 s etwas durch. Die Antwort muss trotzdem laufend ankommen. */
    @Test public void answersDirectlyWhenBroadcastsAreSwallowed() {
        there.back = here;
        here.back = there;
        fresh.offer(new byte[5000]);
        for (int i = 0; i < 40; i++) {
            old.announce(i % 10 == 0 ? Collections.singletonList(there) : Collections.<Mesh.Link>emptyList());
            fresh.announce(Collections.<Mesh.Link>emptyList());
            deliver();
            now += 1000;
            if (i > 0) assertNotNull("Sekunde " + i, old.newest()); // die erste Antwort braucht einen Takt
        }
    }

    /** Beide kennen sich schon als Mitspieler, Rundrufe kommen aber nie an. */
    @Test public void playersLearnTheVersionWithoutBroadcasts() {
        there.back = here;
        here.back = there;
        fresh.offer(new byte[5000]);
        for (int i = 0; i < 10; i++) {
            oldMesh.tick(i == 0 ? Collections.singletonList(there) : Collections.<Mesh.Link>emptyList());
            newMesh.tick(Collections.<Mesh.Link>emptyList());
            old.announce(Collections.<Mesh.Link>emptyList());
            fresh.announce(Collections.<Mesh.Link>emptyList());
            deliver();
            now += 1000;
        }
        assertNotNull(old.newest());
        assertNotNull(fresh.older());
    }

    @Test public void appArrivesCompleteDespiteLoss() {
        byte[] apk = prepare(321_174);
        loss = 0.2;
        old.fetch(old.newest(), b -> result = b);
        run(60);
        assertArrayEquals(apk, result);
        assertFalse(old.loading());
    }

    /** Der zuletzt gehoerte Weg fuehrt in einer Richtung ins Leere, der andere geht. */
    @Test public void otherWayWhenTheBestIsDead() {
        byte[] apk = prepare(200_000);
        Mesh.Link dead = new Mesh.Link() {
            @Override public void send(byte[] d) {}
            @Override public boolean slow() { return false; }
        };
        Way lying = new Way(oldMesh);
        lying.back = dead;
        old.fetch(old.newest(), b -> result = b);
        for (int i = 0; i < 20 && old.loading(); i++) {
            fresh.announce(java.util.Arrays.asList(here, lying)); // der tote Weg meldet sich immer als letzter
            deliver();
            run(1);
        }
        assertArrayEquals(apk, result);
    }

    @Test public void damagedFileIsRejected() {
        prepare(50_000);
        spoil = true;
        old.fetch(old.newest(), b -> result = b);
        run(60);
        assertNull(result);
        assertTrue(old.problem().contains("beschädigt"));
    }

    @Test public void givesUpWhenTheOtherIsGone() {
        prepare(50_000);
        cut = true;
        old.fetch(old.newest(), b -> result = b);
        run(70);
        assertFalse(old.loading());
        assertTrue(old.problem().contains("abgebrochen"));
        cut = false;
        hello();
        old.fetch(old.newest(), b -> result = b);
        run(60);
        assertNotNull(result);
    }

    /** Oeffnet das andere Geraet die App mittendrin neu, geht es unter der neuen Kennung nahtlos weiter. */
    @Test public void goesOnWhenTheOtherReopensTheApp() {
        byte[] apk = prepare(300_000);
        loss = 0.3;
        old.fetch(old.newest(), b -> result = b);
        run(1);
        assertTrue(old.loading() && old.percent() > 0);
        Mesh again = new Mesh(77, "Neu", () -> now);
        Updates reopened = new Updates(again, 11, "6.11", () -> now);
        reopened.offer(apk);
        Way way = new Way(again), home = new Way(oldMesh);
        way.back = home;
        home.back = way;
        there.dead = here.dead = true; // die alte Adresse gibt es nicht mehr
        run(2);
        long began = now;
        for (int i = 0; i < 40 && old.loading(); i++) {
            reopened.announce(Collections.singletonList(home));
            deliver();
            run(1);
        }
        assertArrayEquals(apk, result);
        assertTrue("nicht erst nach einem Abbruch", now - began < 40_000);
    }

    @Test public void worksOverBluetoothBundles() {
        byte[] apk = prepare(200_000);
        BundledLink a = new BundledLink(oldMesh) {}, b = new BundledLink(newMesh) {};
        now += 6000; // nur noch der langsame Weg
        fresh.announce(Collections.singletonList(b));
        a.receive(b.take());
        old.fetch(old.newest(), r -> result = r);
        for (int i = 0; i < 2000 && old.loading(); i++, now += 60) {
            old.step();
            byte[] x = a.take(), y = b.take();
            if (x != null) b.receive(x);
            if (y != null) a.receive(y);
            assertTrue("passt in ein Nearby-Paket", y == null || y.length < 32_000);
        }
        assertArrayEquals(apk, result);
    }

    /** Ohne gemeinsames Spielformat gibt es keine Absprache: Genau einer muss Wi-Fi Direct oeffnen, und zwar der aeltere. */
    @Test public void exactlyOneOpensForAnotherFormat() {
        assertNull(old.opens());
        prepare(5000);
        assertNull("gleiches Format: Das regelt das Mesh", old.opens());
        old.newest().format = fresh.older().format = 1;
        assertEquals(Boolean.TRUE, old.opens());
        assertEquals(Boolean.FALSE, fresh.opens());
        now += 20_000;
        assertNull("niemand mehr da", fresh.opens());
    }

    @Test public void stopsWhenTheAppCameAnotherWay() {
        prepare(50_000);
        old.fetch(old.newest(), a -> fail());
        old.step();
        old.cancel();
        deliver();
        old.step();
        assertFalse(old.loading());
        assertEquals("", old.problem());
    }

    @Test public void noticesOldVersionsThatCannotUpdate() {
        prepare(5000);
        Way other = new Way(oldMesh);
        byte[] beacon = new byte[40];
        beacon[0] = 'W';
        beacon[1] = 'B';
        beacon[2] = 'M';
        beacon[3] = '4';
        oldMesh.receive(beacon, 0, 40, other);
        assertTrue(old.stranger());
        now += 10_000;
        assertFalse(old.stranger());
        beacon[2] = 'N'; // Formate ab Ausgabe 82
        oldMesh.receive(beacon, 0, 40, other);
        assertTrue(old.stranger());
        random.nextBytes(beacon);
        for (int i = 0; i < 20_000; i++) { // Unsinn im Netz darf nichts zum Absturz bringen
            byte[] junk = new byte[random.nextInt(90)];
            random.nextBytes(junk);
            if (junk.length > 5) {
                junk[0] = 'W';
                junk[1] = 'B';
                junk[2] = 'M';
                junk[3] = 'U';
                junk[4] = (byte) (21 + random.nextInt(3));
            }
            oldMesh.receive(junk, 0, junk.length, other);
        }
    }
}
