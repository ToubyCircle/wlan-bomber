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

    @Test public void waitingStateIsReplacedByNewerOne() {
        Mesh a = new Mesh(1, "A", () -> now), b = new Mesh(2, "B", () -> now);
        Slow atA = new Slow(a), atB = new Slow(b);
        a.tick(Collections.singletonList(atA));
        atB.receive(atA.take());
        b.tick(Collections.singletonList(atB));
        atA.receive(atB.take());
        List<String> got = new ArrayList<>();
        b.listener = (type, origin, payload) -> got.add(type + ":" + payload[0]);
        for (int i = 0; i < 9; i++) a.broadcast(Packet.STATE, new byte[] {(byte) i});
        a.broadcast(Packet.INPUT, new byte[] {42});
        byte[] bundle = atA.take();
        atB.receive(bundle);
        atB.receive(bundle);
        assertEquals("[3:8, 4:42]", got.toString());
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
}
