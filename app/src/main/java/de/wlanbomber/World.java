package de.wlanbomber;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Das Spielfeld mit allen Regeln. Es rechnet in festen Schritten (30 pro Sekunde) und nur mit ganzen Zahlen.
 * Der komplette Stand passt in ein einziges Paket; dadurch schaden Paketverluste nicht,
 * und jedes Geraet kann das Spiel jederzeit uebernehmen.
 */
final class World {
    static final int W = 15, H = 11, UNIT = 256, RATE = 30, SLOTS = 4;
    static final int EMPTY = 0, WALL = 1, CRATE = 2, BURNING = 3, BOMBS = 4, RANGE = 5, SPEED = 6, SHIELD = 7;
    static final int COUNTDOWN = 0, PLAY = 1, END = 2;
    static final int NONE = 0, UP = 1, RIGHT = 2, DOWN = 3, LEFT = 4, DROP = 8; // Eingabe: Richtung, dazu Bombe legen
    static final int FUSE = 75, FIRE = 15, ROUND = 120 * RATE, PROTECTED = 60;
    static final int MAX_BOMBS = 6, MAX_RANGE = 8, MAX_SPEED = 5, DRAW = -1;
    static final int[] DX = {0, 0, 1, 0, -1}, DY = {0, -1, 0, 1, 0};
    private static final int[][] START = {{1, 1}, {W - 2, H - 2}, {W - 2, 1}, {1, H - 2}};
    /** Reihenfolge, in der am Ende der Zeit die Waende zuwachsen. */
    private static final int[] SPIRAL = spiral();

    static final class Player {
        int id, x, y, dir = DOWN, bombs = 1, range = 2, speed, invulnerable, wins, ack;
        boolean alive = true, shield;
        int cell() { return (y >> 8) * W + (x >> 8); }
        int step() { return 34 + speed * 6; } // 4 bis 7,5 Felder pro Sekunde
        Player copy() {
            Player p = new Player();
            p.id = id; p.x = x; p.y = y; p.dir = dir; p.bombs = bombs; p.range = range; p.speed = speed;
            p.invulnerable = invulnerable; p.wins = wins; p.ack = ack; p.alive = alive; p.shield = shield;
            return p;
        }
    }

    static final class Bomb {
        int cell, fuse, owner, range;
        Bomb(int cell, int fuse, int owner, int range) {
            this.cell = cell;
            this.fuse = fuse;
            this.owner = owner;
            this.range = range;
        }
    }

    int game, epoch, tick, round, phase, timer, closed, winner = DRAW, ending;
    final Player[] players = new Player[SLOTS];
    byte[] cells = new byte[W * H], fire = new byte[W * H];
    List<Bomb> bombs = new ArrayList<>();

    static int at(int cx, int cy) { return cy * W + cx; }

    private static int[] spiral() {
        List<Integer> out = new ArrayList<>();
        for (int r = 1; r <= H / 2; r++) {
            for (int x = r; x < W - r; x++) out.add(at(x, r));
            for (int y = r + 1; y < H - r; y++) out.add(at(W - 1 - r, y));
            if (H - 1 - r > r) for (int x = W - 2 - r; x >= r; x--) out.add(at(x, H - 1 - r));
            if (W - 1 - r > r) for (int y = H - 2 - r; y > r; y--) out.add(at(r, y));
        }
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    /** Neues Labyrinth; die Mitspieler stehen schon in players. */
    void newRound(Random random) {
        round++;
        phase = COUNTDOWN;
        timer = 3 * RATE;
        closed = ending = 0;
        winner = DRAW;
        bombs.clear();
        fire = new byte[W * H];
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++) {
                boolean wall = x == 0 || y == 0 || x == W - 1 || y == H - 1 || x % 2 == 0 && y % 2 == 0;
                boolean corner = Math.min(x, W - 1 - x) + Math.min(y, H - 1 - y) <= 3; // Platz zum Ausweichen
                cells[at(x, y)] = (byte) (wall ? WALL : !corner && random.nextInt(100) < 78 ? CRATE : EMPTY);
            }
        for (int s = 0; s < SLOTS; s++) {
            Player old = players[s];
            if (old == null) continue;
            Player p = players[s] = new Player();
            p.id = old.id;
            p.wins = old.wins;
            p.ack = old.ack;
            p.x = START[s][0] * UNIT + UNIT / 2;
            p.y = START[s][1] * UNIT + UNIT / 2;
        }
    }

    int slotOf(int id) {
        for (int s = 0; s < SLOTS; s++) if (players[s] != null && players[s].id == id) return s;
        return -1;
    }

    int alive() {
        int n = 0;
        for (Player p : players) if (p != null && p.alive) n++;
        return n;
    }

    // ---- Bewegung ----

    private boolean solid(int c) { return cells[c] >= WALL && cells[c] <= BURNING; }

    Bomb bombAt(int c) {
        for (Bomb b : bombs) if (b.cell == c) return b;
        return null;
    }

    private boolean free(int c) { return !solid(c) && bombAt(c) == null; }

    /**
     * Ein Schritt in eine Richtung. Eine Figur steht hoechstens in einer Achse neben der Feldmitte; beim Abbiegen
     * gleitet sie von selbst in den Gang. Haengt nur vom sichtbaren Stand ab, damit jedes Geraet die eigene Figur
     * sofort bewegen kann, ohne auf Antwort zu warten.
     */
    void move(Player p, int dir) {
        if (dir < UP || dir > LEFT) return;
        p.dir = dir;
        boolean horizontal = dir == RIGHT || dir == LEFT;
        int d = dir == RIGHT || dir == DOWN ? 1 : -1, budget = p.step();
        int along = horizontal ? p.x : p.y, across = horizontal ? p.y : p.x;
        int off = (across & 255) - 128;
        if (off != 0) {
            int lane = across >> 8, ahead = (along >> 8) + d;
            if (!free(cell(horizontal, ahead, lane))) {
                lane += Integer.signum(off);
                if (!free(cell(horizontal, ahead, lane)) || solid(cell(horizontal, along >> 8, lane))) return;
            }
            int way = lane * UNIT + 128 - across, part = Math.min(budget, Math.abs(way));
            across += Integer.signum(way) * part;
            budget -= part;
        }
        if (budget > 0) {
            int c = along >> 8, toCentre = (c * UNIT + 128 - along) * d, next = cell(horizontal, c + d, across >> 8);
            // Wer schon halb auf einem Feld steht, auf das jemand eine Bombe legt, darf weitergehen
            boolean go = free(next) || toCentre < 0 && !solid(next);
            along += d * (go ? budget : Math.min(budget, Math.max(0, toCentre)));
        }
        p.x = horizontal ? along : across;
        p.y = horizontal ? across : along;
    }

    private static int cell(boolean horizontal, int along, int across) {
        return horizontal ? at(along, across) : at(across, along);
    }

    // ---- Regeln, nur auf dem Geraet, das das Spiel fuehrt ----

    /** Eine Eingabe entspricht genau einem Schritt der Figur. */
    void apply(int slot, int input) {
        Player p = players[slot];
        if (phase != PLAY || p == null || !p.alive) return;
        move(p, input & 7);
        int c = p.cell();
        switch (cells[c]) {
            case BOMBS: p.bombs = Math.min(MAX_BOMBS, p.bombs + 1); break;
            case RANGE: p.range = Math.min(MAX_RANGE, p.range + 1); break;
            case SPEED: p.speed = Math.min(MAX_SPEED, p.speed + 1); break;
            case SHIELD: p.shield = true; break;
            default:
        }
        if (cells[c] >= BOMBS) cells[c] = EMPTY;
        if ((input & DROP) == 0 || cells[c] != EMPTY || bombAt(c) != null) return;
        int laid = 0;
        for (Bomb b : bombs) if (b.owner == slot) laid++;
        if (laid < p.bombs) bombs.add(new Bomb(c, FUSE, slot, p.range));
    }

    /** Alles, was von selbst geschieht. */
    void advance(Random random) {
        tick++;
        if (timer > 0) timer--;
        if (phase == COUNTDOWN) {
            if (timer == 0) {
                phase = PLAY;
                timer = ROUND;
            }
            return;
        }
        for (int c = 0; c < fire.length; c++)
            if (fire[c] > 0 && --fire[c] == 0 && cells[c] == BURNING) cells[c] = (byte) prize(random);
        for (Bomb b : bombs) b.fuse--;
        for (int i = 0; i < bombs.size(); i++)
            if (bombs.get(i).fuse <= 0) {
                explode(bombs.get(i));
                i = -1;
            }
        if (phase != PLAY) return;
        for (Player p : players) {
            if (p == null || !p.alive) continue;
            if (p.invulnerable > 0) p.invulnerable--;
            else if (fire[p.cell()] > 0) {
                if (p.shield) {
                    p.shield = false;
                    p.invulnerable = PROTECTED;
                } else p.alive = false;
            }
        }
        if (timer == 0 && tick % 6 == 0 && closed < SPIRAL.length) close(SPIRAL[closed++]);
        // Kurz warten: Sterben die Letzten fast gleichzeitig, ist es unentschieden
        if (alive() > 1) ending = 0;
        else if (++ending > RATE * 3 / 4) {
            phase = END;
            timer = 4 * RATE;
            for (int s = 0; s < SLOTS; s++)
                if (players[s] != null && players[s].alive) {
                    winner = s;
                    players[s].wins++;
                }
        }
    }

    private static int prize(Random random) {
        int r = random.nextInt(100);
        return r < 13 ? BOMBS : r < 26 ? RANGE : r < 35 ? SPEED : r < 40 ? SHIELD : EMPTY;
    }

    private void close(int c) {
        cells[c] = WALL;
        fire[c] = 0;
        bombs.removeIf(b -> b.cell == c);
        for (Player p : players) if (p != null && p.cell() == c) p.alive = false;
    }

    private void explode(Bomb b) {
        bombs.remove(b);
        fire[b.cell] = FIRE;
        for (int dir = UP; dir <= LEFT; dir++)
            for (int i = 1, c = b.cell; i <= b.range; i++) {
                c += DX[dir] + DY[dir] * W;
                if (cells[c] == WALL || cells[c] == BURNING) break;
                boolean stop = cells[c] != EMPTY;
                cells[c] = (byte) (cells[c] == CRATE ? BURNING : EMPTY);
                fire[c] = FIRE;
                Bomb other = bombAt(c);
                if (other != null) other.fuse = 0; // Kettenreaktion
                if (stop || other != null) break;
            }
    }

    // ---- Uebertragung ----

    byte[] encode() {
        int burning = 0;
        for (byte f : fire) if (f > 0) burning++;
        ByteBuffer b = ByteBuffer.allocate(24 + SLOTS * 23 + (cells.length + 1) / 2 + 1 + burning * 2 + 1 + bombs.size() * 4);
        b.putInt(game).putInt(epoch).putInt(tick).putShort((short) round).put((byte) phase).putShort((short) timer)
                .put((byte) closed).put((byte) winner).put((byte) ending);
        for (Player p : players) {
            b.put((byte) (p == null ? 0 : 1 | (p.alive ? 2 : 0) | (p.shield ? 4 : 0)));
            if (p != null) b.putInt(p.id).putShort((short) p.x).putShort((short) p.y).put((byte) p.dir).put((byte) p.bombs)
                    .put((byte) p.range).put((byte) p.speed).put((byte) p.invulnerable).putShort((short) p.wins).putInt(p.ack);
        }
        for (int i = 0; i < cells.length; i += 2) b.put((byte) (cells[i] << 4 | (i + 1 < cells.length ? cells[i + 1] : 0)));
        b.put((byte) burning);
        for (int c = 0; c < fire.length; c++) if (fire[c] > 0) b.put((byte) c).put(fire[c]);
        b.put((byte) bombs.size());
        for (Bomb m : bombs) b.put((byte) m.cell).put((byte) m.fuse).put((byte) m.owner).put((byte) m.range);
        byte[] out = new byte[b.position()];
        System.arraycopy(b.array(), 0, out, 0, out.length);
        return out;
    }

    /** Liefert null bei beschaedigten Daten. */
    static World decode(byte[] data) {
        try {
            ByteBuffer b = ByteBuffer.wrap(data);
            World w = new World();
            w.game = b.getInt();
            w.epoch = b.getInt();
            w.tick = b.getInt();
            w.round = b.getShort();
            w.phase = b.get();
            w.timer = b.getShort();
            w.closed = b.get() & 0xFF;
            w.winner = b.get();
            w.ending = b.get();
            for (int s = 0; s < SLOTS; s++) {
                int flags = b.get();
                if ((flags & 1) == 0) continue;
                Player p = w.players[s] = new Player();
                p.alive = (flags & 2) != 0;
                p.shield = (flags & 4) != 0;
                p.id = b.getInt();
                p.x = b.getShort();
                p.y = b.getShort();
                p.dir = b.get();
                p.bombs = b.get();
                p.range = b.get();
                p.speed = b.get();
                p.invulnerable = b.get();
                p.wins = b.getShort();
                p.ack = b.getInt();
                if (p.x < UNIT || p.y < UNIT || p.x >= (W - 1) * UNIT || p.y >= (H - 1) * UNIT || p.dir < UP || p.dir > LEFT) return null;
            }
            for (int i = 0; i < w.cells.length; i += 2) {
                int v = b.get();
                w.cells[i] = (byte) (v >> 4 & 7);
                if (i + 1 < w.cells.length) w.cells[i + 1] = (byte) (v & 7);
            }
            for (int n = b.get() & 0xFF; n > 0; n--) w.fire[b.get() & 0xFF] = b.get();
            for (int n = b.get(); n > 0; n--) {
                Bomb m = new Bomb(b.get() & 0xFF, b.get(), b.get(), b.get());
                if (m.cell >= w.cells.length || m.owner < 0 || m.owner >= SLOTS) return null;
                w.bombs.add(m);
            }
            return w.winner >= SLOTS || w.phase < COUNTDOWN || w.phase > END ? null : w;
        } catch (BufferUnderflowException | ArrayIndexOutOfBoundsException e) {
            return null;
        }
    }
}
