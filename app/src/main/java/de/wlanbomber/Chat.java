package de.wlanbomber;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Kurze Nachrichten an alle in der Naehe, im Menue und mitten im Spiel. Sie laufen neben dem Spielstand her. Weil Funk
 * Pakete verliert, geht jede Nachricht mehrmals hinaus; Doppelte sind an ihrer Nummer zu erkennen.
 */
final class Chat {
    static final int MAX = 120, KEEP = 60;
    private static final long[] AGAIN = {0, 250, 700, 1500, 3000};

    static final class Line {
        final String name, text;
        final boolean own;
        final long time;
        Line(String name, String text, boolean own, long time) {
            this.name = name;
            this.text = text;
            this.own = own;
            this.time = time;
        }
    }

    private static final class Outgoing {
        byte[] payload;
        long since;
        int sent;
    }

    private final Mesh mesh;
    private final LongSupplier clock;
    private final List<Line> lines = new ArrayList<>();
    private final List<Outgoing> outgoing = new ArrayList<>();
    private final List<Long> known = new ArrayList<>();
    private int number, unread;

    Chat(Mesh mesh, LongSupplier clock) {
        this.mesh = mesh;
        this.clock = clock;
        mesh.talk = (type, origin, payload) -> received(origin, payload);
    }

    /** Eine Zeile ohne Steuerzeichen, hoechstens max Zeichen. */
    static String clean(String s, int max) {
        s = s.replaceAll("[\\p{Cntrl}\\p{Cf}&&[^\u200D]]+", " ").trim();
        if (s.length() <= max) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max).trim();
    }

    /** Aus jedem Thread; gesendet wird in step(). */
    synchronized void send(String text) {
        text = clean(text, MAX);
        if (text.isEmpty()) return;
        byte[] n = mesh.name.getBytes(StandardCharsets.UTF_8), t = text.getBytes(StandardCharsets.UTF_8);
        Outgoing o = new Outgoing();
        o.payload = ByteBuffer.allocate(5 + n.length + t.length).putInt(++number).put((byte) n.length).put(n).put(t).array();
        o.since = clock.getAsLong();
        outgoing.add(o);
        add(new Line(mesh.name, text, true, o.since));
    }

    private void add(Line l) {
        lines.add(l);
        if (lines.size() > KEEP) lines.remove(0);
    }

    /** Oft aufrufen. */
    void step() {
        List<byte[]> now = new ArrayList<>();
        synchronized (this) {
            for (Outgoing o : outgoing)
                if (clock.getAsLong() - o.since >= AGAIN[o.sent]) {
                    o.sent++;
                    now.add(o.payload);
                }
            outgoing.removeIf(o -> o.sent >= AGAIN.length);
        }
        for (byte[] b : now) mesh.broadcast(Packet.CHAT, b);
    }

    private void received(int origin, byte[] payload) {
        try {
            ByteBuffer b = ByteBuffer.wrap(payload);
            long key = (long) origin << 32 | b.getInt() & 0xFFFFFFFFL;
            byte[] n = new byte[b.get() & 0xFF];
            b.get(n);
            byte[] t = new byte[Math.min(4 * MAX, b.remaining())];
            b.get(t);
            String name = clean(new String(n, StandardCharsets.UTF_8), Mesh.MAX_NAME), text = clean(new String(t, StandardCharsets.UTF_8), MAX);
            if (text.isEmpty()) return;
            synchronized (this) {
                if (known.contains(key)) return;
                known.add(key);
                if (known.size() > 300) known.remove(0);
                add(new Line(name.isEmpty() ? "Gerät" : name, text, false, clock.getAsLong()));
                unread++;
            }
        } catch (BufferUnderflowException ignored) {
            // beschaedigt
        }
    }

    synchronized List<Line> lines() { return new ArrayList<>(lines); }

    /** Verlauf von vorhin, wenn die App nur kurz im Hintergrund war. */
    synchronized void restore(List<Line> old) { lines.addAll(0, old); }

    synchronized int unread() { return unread; }

    synchronized void read() { unread = 0; }

    /** Fremde Nachrichten der letzten Zeit, hoechstens drei, die neueste zuletzt. */
    synchronized List<Line> fresh(long millis) {
        List<Line> out = new ArrayList<>();
        for (Line l : lines) if (!l.own && clock.getAsLong() - l.time < millis) out.add(l);
        return out.size() > 3 ? new ArrayList<>(out.subList(out.size() - 3, out.size())) : out;
    }

    /** Zum Antippen, damit man mitten im Spiel nicht tippen muss. */
    static final List<String> QUICK = Arrays.asList("Los geht’s!", "Gut gemacht!", "Haha!", "Revanche!", "Warte kurz", "Hilfe!");
}
