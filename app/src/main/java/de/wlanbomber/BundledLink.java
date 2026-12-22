package de.wlanbomber;

import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Weg ueber Bluetooth: sammelt mehrere Pakete und verschickt sie gemeinsam. Kommt die Verbindung nicht nach,
 * ersetzt ein neuer Spielstand den wartenden alten, statt sich dahinter anzustellen.
 */
abstract class BundledLink implements Mesh.Link {
    static final long BUNDLE_MS = 20;
    private final Mesh mesh;
    private final Map<Long, byte[]> waiting = new LinkedHashMap<>();
    private long unique;

    BundledLink(Mesh mesh) { this.mesh = mesh; }

    @Override public boolean slow() { return true; }

    @Override public synchronized void send(byte[] data) {
        long key = Packet.replaceKey(data);
        if (key == 0) {
            if (waiting.size() > 60) return;
            key = --unique;
        }
        waiting.remove(key);
        waiting.put(key, data);
    }

    /** Alles Gesammelte, oder null. */
    synchronized byte[] take() {
        if (waiting.isEmpty()) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] data : waiting.values()) {
            out.write(data.length >> 8);
            out.write(data.length);
            out.write(data, 0, data.length);
        }
        waiting.clear();
        return out.toByteArray();
    }

    void receive(byte[] b) {
        for (int i = 0; i + 2 <= b.length; ) {
            int n = (b[i] & 0xFF) << 8 | b[i + 1] & 0xFF;
            if (i + 2 + n > b.length) return;
            mesh.receive(b, i + 2, n, this);
            i += 2 + n;
        }
    }
}
