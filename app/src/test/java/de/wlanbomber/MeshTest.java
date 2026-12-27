package de.wlanbomber;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MeshTest {
    private long now;

    private final class Slow extends BundledLink {
        Slow(Mesh m) { super(m); }
    }

    @Test public void bluetoothCarriesMessagesButNoGame() {
        Mesh a = new Mesh(1, "A", () -> now), b = new Mesh(2, "B", () -> now);
        Slow atA = new Slow(a), atB = new Slow(b);
        a.tick(Collections.singletonList(atA));
        atB.receive(atA.take());
        b.tick(Collections.singletonList(atB));
        atA.receive(atB.take());
        List<String> got = new ArrayList<>();
        b.listener = b.talk = (type, origin, payload) -> got.add(type + ":" + payload[0]);
        for (int i = 0; i < 9; i++) a.broadcast(Packet.STATE, new byte[] {(byte) i});
        a.broadcast(Packet.INPUT, new byte[] {42});
        a.broadcast(Packet.VOICE, new byte[] {43});
        assertNull(atA.take());
        a.broadcast(Packet.CHAT, new byte[] {44});
        byte[] bundle = atA.take();
        atB.receive(bundle);
        atB.receive(bundle);
        assertEquals("[5:44]", got.toString());
        assertNull(atA.take());
    }

    @Test public void goodbyeRemovesAtOnceAndForGood() {
        Mesh a = new Mesh(1, "A", () -> now), b = new Mesh(2, "B", () -> now);
        Slow atA = new Slow(a), atB = new Slow(b);
        a.setStatus(Mesh.JOINED, 7);
        a.tick(Collections.singletonList(atA));
        byte[] late = atA.take();
        atB.receive(late);
        assertTrue(b.find(1).joined());
        assertEquals("A 7", b.find(1).name + " " + b.find(1).game);
        a.bye(Collections.singletonList(atA));
        atB.receive(atA.take());
        assertNull(b.find(1));
        a.tick(Collections.singletonList(atA));
        atB.receive(atA.take());
        assertNull(b.find(1));
    }

    @Test public void squeezedStatesSurviveAndDamagedOnesAreDropped() {
        byte[] data = new byte[3600];
        java.util.Random r = new java.util.Random(4);
        for (int i = 0; i < data.length; i++) data[i] = (byte) (r.nextInt(4) == 0 ? r.nextInt() : i / 50);
        byte[] small = Packet.squeeze(data);
        assertTrue(small.length < data.length);
        org.junit.Assert.assertArrayEquals(data, Packet.expand(small));
        r.nextBytes(data); // nicht zu verkleinern
        org.junit.Assert.assertArrayEquals(data, Packet.expand(Packet.squeeze(data)));
        org.junit.Assert.assertNull(Packet.expand(java.util.Arrays.copyOf(small, small.length / 2)));
        org.junit.Assert.assertNull(Packet.expand(new byte[0]));
    }
}
