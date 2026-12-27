package de.wlanbomber;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Sprache von einem Geraet zum anderen, mit Verzoegerung und Verlusten. */
public class SpeechTest {
    private long now = 50_000;
    private double loss;
    private final Random random = new Random(7);
    private final Mesh a = new Mesh(1, "Anna", () -> now), b = new Mesh(2, "Ben", () -> now), c = new Mesh(3, "Cem", () -> now);
    private final Speech sa = new Speech(a, () -> now), sb = new Speech(b, () -> now), sc = new Speech(c, () -> now);
    private final List<Runnable> beacons = new ArrayList<>();
    private long phase;

    /** Verbindet zwei Geraete in beide Richtungen. */
    private void connect(Mesh x, Mesh y, boolean slow) {
        Mesh.Link[] l = new Mesh.Link[2];
        for (int i = 0; i < 2; i++) {
            int side = i;
            l[i] = new Mesh.Link() {
                @Override public boolean slow() { return slow; }
                @Override public void send(byte[] d) { if (random.nextDouble() >= loss) (side == 0 ? y : x).receive(d, 0, d.length, l[1 - side]); }
            };
        }
        beacons.add(() -> x.tick(Collections.singletonList(l[0])));
        beacons.add(() -> y.tick(Collections.singletonList(l[1])));
        for (int i = 0; i < 3; i++) for (Runnable r : beacons) r.run();
    }

    private short[] tone() {
        short[] f = new short[Adpcm.FRAME];
        for (int i = 0; i < f.length; i++) f[i] = (short) (8000 * Math.sin(2 * Math.PI * 440 * phase++ / 16000));
        return f;
    }

    private static double level(short[] f) {
        double sum = 0;
        for (short s : f) sum += (double) s * s;
        return Math.sqrt(sum / f.length);
    }

    /** Spricht so viele Abschnitte und zaehlt, wie viele davon zu hoeren sind. */
    private int speak(Speech from, Speech to, int frames) {
        short[] out = new short[Adpcm.FRAME];
        int loud = 0;
        for (int i = 0; i < frames + 20; i++, now += 20) {
            if (i % 50 == 0) for (Runnable r : beacons) r.run();
            if (i < frames) from.say(tone());
            to.mix(out);
            if (level(out) > 3000) loud++;
        }
        return loud;
    }

    @Test public void voiceArrivesAndEnds() {
        connect(a, b, false);
        assertTrue(sb.talking().isEmpty());
        for (int i = 0; i < 10; i++, now += 20) sa.say(tone());
        assertEquals(Collections.singletonList("Anna"), sb.talking());
        assertTrue(sa.talking().isEmpty());
        now += 1000;
        assertTrue(sb.talking().isEmpty());
        assertTrue(sb.busy(2000));
        assertFalse(sb.busy(500));
        assertTrue(speak(sa, sb, 100) >= 98);
        now += 3000;
        assertTrue("auch die zweite Durchsage", speak(sa, sb, 101) >= 96);
        for (int i = 0; i < 60; i++, now += 1000) for (Runnable r : beacons) r.run();
        assertTrue(speak(sa, sb, 50) >= 47);
    }

    @Test public void survivesLoss() {
        connect(a, b, false);
        loss = 0.1;
        assertTrue(speak(sa, sb, 500) >= 440);
    }

    @Test public void bluetoothCarriesNoVoice() {
        connect(a, b, true);
        assertEquals(0, speak(sa, sb, 100));
    }

    @Test public void relayPassesItOn() {
        connect(a, b, false);
        connect(b, c, false);
        assertTrue(speak(sa, sc, 100) >= 95);
        assertEquals(1, sc.busy(2000) ? 1 : 0);
    }

    @Test public void twoVoicesAreMixed() {
        connect(a, c, false);
        connect(b, c, false);
        short[] out = new short[Adpcm.FRAME];
        for (int i = 0; i < 20; i++, now += 20) {
            sa.say(tone());
            sb.say(tone());
            sc.mix(out);
        }
        assertEquals(2, sc.talking().size());
        assertTrue(level(out) > 3000);
    }

    @Test public void damagedPacketsAreIgnored() {
        connect(a, b, false);
        for (int n : new int[] {0, 3, 4, 100, 4 + Adpcm.SIZE + 1, 4 + 11 * Adpcm.SIZE}) a.broadcast(Packet.VOICE, new byte[n]);
        assertTrue(sb.talking().isEmpty());
        byte[] wild = new byte[4 + Adpcm.SIZE];
        random.nextBytes(wild);
        a.broadcast(Packet.VOICE, wild);
        sb.mix(new short[Adpcm.FRAME]);
    }
}
