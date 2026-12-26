package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Sprache im Mesh: packt die eigene Stimme ein, sortiert die der anderen und mischt sie. Mikrofon und Lautsprecher bedient Voice. */
final class Speech {
    /** So viele Abschnitte von 20 ms stecken in einem Paket. */
    static final int BUNDLE = 2;
    private static final int MOST = 8;
    private static final long TALKING = 400, FORGET = 30_000;

    private static final class Speaker {
        final JitterBuffer buffer = new JitterBuffer();
        volatile long heard;
    }

    private final Mesh mesh;
    private final LongSupplier clock;
    private final Map<Integer, Speaker> speakers = new ConcurrentHashMap<>();
    private final Adpcm coder = new Adpcm();
    private final ByteBuffer outgoing = ByteBuffer.allocate(4 + BUNDLE * Adpcm.SIZE);
    private final int[] sum = new int[Adpcm.FRAME];
    private int number;
    /** Wird bei jeder ankommenden Stimme aufgerufen, damit die Wiedergabe aufwacht. */
    volatile Runnable woken = () -> {};

    Speech(Mesh mesh, LongSupplier clock) {
        this.mesh = mesh;
        this.clock = clock;
        mesh.voice = (type, origin, payload) -> hear(origin, payload);
    }

    /** Ein Abschnitt vom Mikrofon; nur aus einem Thread. */
    void say(short[] frame) {
        if (outgoing.position() == 0) outgoing.putInt(number);
        number++;
        outgoing.put(coder.encode(frame));
        if (outgoing.hasRemaining()) return;
        outgoing.clear();
        mesh.broadcast(Packet.VOICE, outgoing.array().clone());
    }

    private void hear(int origin, byte[] payload) {
        int frames = (payload.length - 4) / Adpcm.SIZE;
        if (frames < 1 || frames > 10 || payload.length != 4 + frames * Adpcm.SIZE) return;
        long now = clock.getAsLong();
        speakers.values().removeIf(s -> now - s.heard > FORGET);
        Speaker s = speakers.get(origin);
        if (s == null) {
            if (speakers.size() >= MOST) return;
            speakers.put(origin, s = new Speaker());
        }
        s.heard = now;
        s.buffer.setSlow(!mesh.hasFastLink(origin));
        int first = ByteBuffer.wrap(payload).getInt();
        for (int i = 0; i < frames; i++) {
            int at = 4 + i * Adpcm.SIZE;
            s.buffer.offer(first + i, Adpcm.decode(Arrays.copyOfRange(payload, at, at + Adpcm.SIZE)));
        }
        woken.run();
    }

    /** Die naechsten 20 ms aller Stimmen, sonst Stille. */
    void mix(short[] out) {
        Arrays.fill(sum, 0);
        for (Speaker s : speakers.values()) {
            short[] f = s.buffer.poll();
            if (f != null) for (int i = 0; i < sum.length; i++) sum[i] += f[i];
        }
        for (int i = 0; i < sum.length; i++) out[i] = (short) Math.max(-32768, Math.min(32767, sum[i]));
    }

    /** Kam in dieser Zeit eine Stimme an? */
    boolean busy(long millis) {
        for (Speaker s : speakers.values()) if (clock.getAsLong() - s.heard < millis) return true;
        return false;
    }

    /** Wer gerade spricht. */
    List<String> talking() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<Integer, Speaker> s : speakers.entrySet()) {
            if (clock.getAsLong() - s.getValue().heard >= TALKING) continue;
            Mesh.Node n = mesh.find(s.getKey());
            out.add(n == null ? "Gerät" : n.name);
        }
        out.sort(null);
        return out;
    }
}
