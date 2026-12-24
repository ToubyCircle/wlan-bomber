package de.wlanbomber;

import java.nio.ByteBuffer;

/** Ein Paket im Mesh. origin hat es erzeugt, via hat es zuletzt weitergereicht. */
final class Packet {
    static final int BEACON = 1, BYE = 2, STATE = 3, INPUT = 4, CHAT = 5;
    static final int MAX_TTL = 6, HEADER = 18;
    /** "WBM" und die Nummer des Spielformats. Bei jeder unvertraeglichen Aenderung erhoehen; "WBMU" gehoert den Updates. */
    static final int MAGIC = 0x57424D52; // "WBMR"

    int type, ttl, origin, via, seq;
    byte[] payload = new byte[0];

    byte[] encode() {
        return ByteBuffer.allocate(HEADER + payload.length).putInt(MAGIC).put((byte) type).put((byte) ttl)
                .putInt(origin).putInt(via).putInt(seq).put(payload).array();
    }

    /** Liefert null, wenn das Paket nicht von dieser App stammt oder beschaedigt ist. */
    static Packet decode(byte[] data, int offset, int length) {
        if (length < HEADER) return null;
        ByteBuffer b = ByteBuffer.wrap(data, offset, length);
        if (b.getInt() != MAGIC) return null;
        Packet p = new Packet();
        p.type = b.get();
        p.ttl = b.get();
        p.origin = b.getInt();
        p.via = b.getInt();
        p.seq = b.getInt();
        p.payload = new byte[b.remaining()];
        b.get(p.payload);
        return p.ttl < 1 || p.ttl > MAX_TTL || p.type < BEACON || p.type > CHAT ? null : p;
    }

    /** Pakete mit gleichem Schluessel ersetzen einander: Vom Spielstand zaehlt nur der neueste. 0 = nicht ersetzbar. */
    static long replaceKey(byte[] encoded) {
        int type = encoded[4];
        return type != STATE && type != INPUT ? 0 : (long) type << 32 | ByteBuffer.wrap(encoded, 6, 4).getInt() & 0xFFFFFFFFL;
    }
}
