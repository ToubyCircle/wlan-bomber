package de.wlanbomber;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.Random;

/**
 * Was alle Spiele gemeinsam haben. Session kuemmert sich um Verbindung, Pause und Uebernahme und kennt nur diese Klasse.
 * Ein Spiel rechnet in festen Schritten, und sein ganzer Stand passt in ein Paket. Dadurch schaden Paketverluste nicht,
 * und jedes Geraet kann es jederzeit uebernehmen.
 */
abstract class Game {
    static final int BOMBER = 0, RACE = 1, ARENA = 2;
    static final int RATE = 30, SLOTS = 6;
    static final int COUNTDOWN = 0, PLAY = 1, END = 2;

    /** Ein Mitspieler. */
    static class Seat {
        int id, ack, wins, talent;
        boolean left; // hat das Spiel verlassen
        boolean crown; // hat die letzte Runde gewonnen
    }

    int game, epoch, tick, round, phase, timer;
    /** Auf diesen Mitspieler wird gerade gewartet, sonst -1. */
    int waiting = -1;
    /** Schritte, bis es nach einer Pause weitergeht. */
    int hold;

    static Game create(int kind) { return kind == RACE ? new Race() : kind == ARENA ? new Arena() : new World(); }

    /** So viele muessen uebrig sein, damit es nach der Runde weitergeht. Anfangen kann man immer allein. */
    int needed() { return 1; }

    abstract int kind();
    /** Die Mitspieler, ohne Computergegner. */
    abstract Seat[] seats();
    abstract void vacate(int slot);
    /** Setzt einen neuen Mitspieler auf einen freien Platz. */
    abstract Seat join(int slot);
    abstract void newRound(Random random);
    /** Eine Eingabe entspricht genau einem Schritt des Mitspielers. */
    abstract void apply(int slot, int input);
    /** Derselbe Schritt ohne Folgen fuer andere: So rechnet jedes Geraet die eigene Figur voraus. */
    abstract void predict(int slot, int input);
    /** Alles, was von selbst geschieht. */
    abstract void advance(Random random);
    /** Ein Mitspieler faellt aus. */
    abstract void drop(int slot);
    protected abstract void write(ByteBuffer b);
    /** Liefert false bei unsinnigen Daten. */
    protected abstract boolean read(ByteBuffer b);

    /** Wie viel darf sich dieser Mitspieler nach der Runde aussuchen? */
    int picks(int slot) { return 0; }
    /** Auswahl nach der Runde, falls das Spiel eine anbietet. */
    void pick(int slot, int choice) {}
    /** Kann es nach der Runde schon weitergehen? */
    boolean hurry() { return false; }

    int slotOf(int id) {
        Seat[] seats = seats();
        for (int s = 0; s < SLOTS; s++) if (seats[s] != null && seats[s].id == id) return s;
        return -1;
    }

    final byte[] encode() {
        ByteBuffer b = ByteBuffer.allocate(2048);
        b.put((byte) kind()).putInt(game).putInt(epoch).putInt(tick).putShort((short) round).put((byte) phase).putShort((short) timer)
                .put((byte) waiting).put((byte) hold);
        write(b);
        byte[] out = new byte[b.position()];
        System.arraycopy(b.array(), 0, out, 0, out.length);
        return out;
    }

    /** Liefert null bei beschaedigten Daten. */
    static Game decode(byte[] data) {
        try {
            ByteBuffer b = ByteBuffer.wrap(data);
            int kind = b.get();
            if (kind < BOMBER || kind > ARENA) return null;
            Game g = create(kind);
            g.game = b.getInt();
            g.epoch = b.getInt();
            g.tick = b.getInt();
            g.round = b.getShort();
            g.phase = b.get();
            g.timer = b.getShort();
            g.waiting = b.get();
            g.hold = b.get();
            boolean fine = g.waiting < SLOTS && g.phase >= COUNTDOWN && g.phase <= END && g.round >= 0;
            return fine && g.read(b) ? g : null;
        } catch (BufferUnderflowException | IndexOutOfBoundsException e) {
            return null;
        }
    }
}
