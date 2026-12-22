package de.wlanbomber;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Das Spielfeld mit allen Regeln. Es rechnet in festen Schritten (30 pro Sekunde) und nur mit ganzen Zahlen.
 * Der komplette Stand passt in ein einziges Paket; dadurch schaden Paketverluste nicht,
 * und jedes Geraet kann das Spiel jederzeit uebernehmen.
 */
final class World extends Game {
    static final int W = 15, H = 11, UNIT = 256;
    static final int EMPTY = 0, WALL = 1, CRATE = 2, BURNING = 3, BOMBS = 4, RANGE = 5, SPEED = 6, SHIELD = 7,
            REMOTE = 8, GHOST = 9, SWAP = 10, KICK = 11, CONFUSE = 12, REVIVE = 13;
    static final int NONE = 0, UP = 1, RIGHT = 2, DOWN = 3, LEFT = 4, DROP = 8, DETONATE = 16; // Eingabe
    /** Ab diesem Bit steht die Ausweichrichtung, falls es in der eigentlichen nicht weitergeht. */
    static final int SECOND = 5;
    static final int GHOST_TIME = 6 * RATE, CONFUSE_TIME = 5 * RATE, REMOTES = 3, SLIDE = 4;
    static final int FUSE = 75, FIRE = 15, ROUND = 120 * RATE, PROTECTED = 60, REVIVE_EVERY = 10 * RATE;
    static final int MAX_BOMBS = 6, MAX_RANGE = 8, MAX_SPEED = 5, DRAW = -1;
    static final int[] DX = {0, 0, 1, 0, -1}, DY = {0, -1, 0, 1, 0};
    private static final int[][] START = {{1, 1}, {W - 2, H - 2}, {W - 2, 1}, {1, H - 2}, {W / 2, H - 2}, {W / 2, 1}};
    /** Reihenfolge, in der am Ende der Zeit die Waende zuwachsen. */
    static final int[] SPIRAL = spiral();

    /** Besondere Figuren, siehe Session.talent. */
    static final int TINKERER = 1, PHASER = 2, RUNNER = 3, ARCHER = 4, SEEKER = 5;
    /** So lange darf ein PHASER am Stueck in einer Wand stecken; im Freien ist die Zeit sofort wieder voll. */
    static final int PHASE_TIME = 2 * RATE;

    static final class Player extends Seat {
        int losses; // Niederlagen in Folge
        int gift, gift2; // ausgesuchte Startitems fuer die naechste Runde, 0 = keines
        /** Ab drei Niederlagen in Folge: geknicktes Aussehen, dafuer zwei Startitems. */
        boolean gloomy() { return losses >= 3; }
        int x, y, dir = DOWN, bombs = 1, range = 2, speed, invulnerable;
        int remotes, ghost, confused; // Bomben mit Fernzuender; Schritte, die die Wirkung noch anhaelt
        boolean alive = true, shield, kick, bot;
        /** Ausgeschiedene spuken weiter: durch Waende laufen und Bomben kicken, sonst nichts. */
        boolean spirit() { return !alive && !left; }
        boolean passes() { return ghost > 0 || !alive; }
        int cell() { return (y >> 8) * W + (x >> 8); }
        int step() { return talent == RUNNER && alive ? 82 : 34 + speed * 6; } // 4 bis 7,5 Felder pro Sekunde
    }

    static final class Bomb {
        int cell, fuse, owner, range, dir, slide; // dir und slide: rollt nach einem Tritt
        boolean remote;
        Bomb(int cell, int fuse, int owner, int range) {
            this.cell = cell;
            this.fuse = fuse;
            this.owner = owner;
            this.range = range;
        }
    }

    int closed, winner = DRAW, ending;
    boolean alone;
    /** Zur Wahl stehen: */
    static final int[] GIFTS = {BOMBS, RANGE, SPEED, SHIELD, REMOTE, KICK};
    final Player[] players = new Player[SLOTS];
    byte[] cells = new byte[W * H], fire = new byte[W * H];
    List<Bomb> bombs = new ArrayList<>();

    @Override int kind() { return BOMBER; }
    @Override Seat[] seats() {
        Seat[] out = new Seat[SLOTS];
        for (int s = 0; s < SLOTS; s++) if (players[s] != null && !players[s].bot) out[s] = players[s];
        return out;
    }
    @Override void vacate(int slot) { players[slot] = null; }
    /** Wer allein angefangen hat, spielt gegen den Computer; sonst ist Schluss, wenn alle anderen gehen. */
    @Override int needed() { return round == 0 || alone ? 1 : 2; }
    @Override Seat join(int slot) { return players[slot] = new Player(); }
    @Override void drop(int slot) { die(players[slot]); }
    @Override void predict(int slot, int input) { walk(players[slot], input); }
    @Override boolean hurry() { return !picking(); }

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
    @Override void newRound(Random random) {
        round++;
        int king = winner;
        castBot();
        phase = COUNTDOWN;
        timer = 3 * RATE;
        closed = ending = 0;
        winner = DRAW;
        waiting = -1;
        hold = 0;
        bombs.clear();
        fire = new byte[W * H];
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++) {
                boolean wall = x == 0 || y == 0 || x == W - 1 || y == H - 1 || x % 2 == 0 && y % 2 == 0;
                boolean corner = false; // Platz zum Ausweichen an jedem Startpunkt
                for (int[] s : START) corner |= Math.abs(x - s[0]) + Math.abs(y - s[1]) <= 1;
                cells[at(x, y)] = (byte) (wall ? WALL : !corner && random.nextInt(100) < 78 ? CRATE : EMPTY);
            }
        for (int s = 0; s < SLOTS; s++) {
            Player old = players[s];
            if (old == null) continue;
            Player p = players[s] = new Player();
            p.id = old.id;
            p.wins = old.wins;
            p.crown = s == king;
            p.talent = old.talent;
            equip(p);
            p.bot = old.bot;
            p.losses = old.losses;
            give(p, p.gift = old.gift);
            give(p, p.gift2 = old.gift2);
            p.ack = old.ack;
            p.x = START[s][0] * UNIT + UNIT / 2;
            p.y = START[s][1] * UNIT + UNIT / 2;
        }
    }

    private static void equip(Player p) {
        if (p.talent == TINKERER) p.remotes = REMOTES;
        if (p.talent == PHASER) p.ghost = PHASE_TIME;
        if (p.talent == RUNNER) p.speed = MAX_SPEED;
    }

    /** Wie viele Startitems darf sich dieser Mitspieler nach der Runde aussuchen? */
    @Override int picks(int slot) {
        Player p = slot < 0 ? null : players[slot];
        return phase != END || p == null || p.left ? 0 : slot == winner ? 1 : p.gloomy() ? 2 : 0;
    }

    /** Uebernimmt die Auswahl: zwei Nummern aus GIFTS ab 1, je drei Bit. */
    @Override void pick(int slot, int choice) {
        int allowed = picks(slot), first = choice & 7, second = choice >> 3 & 7;
        if (allowed == 0 || first > GIFTS.length || second > GIFTS.length || first == second && first != 0) return;
        players[slot].gift = first == 0 ? 0 : GIFTS[first - 1];
        players[slot].gift2 = second == 0 || allowed < 2 ? 0 : GIFTS[second - 1];
    }

    /** Fehlt bei jemandem noch eine Auswahl? */
    boolean picking() {
        for (int s = 0; s < SLOTS; s++) {
            int n = picks(s);
            if (n > 0 && (players[s].gift == 0 || n > 1 && players[s].gift2 == 0)) return true;
        }
        return false;
    }

    /** Allein gegen den Computer; kommt jemand dazu, macht er Platz. */
    private void castBot() {
        int humans = 0, bot = -1, human = 0;
        for (int s = 0; s < SLOTS; s++) {
            if (players[s] == null) continue;
            if (players[s].bot) bot = s;
            else {
                humans++;
                human = s;
            }
        }
        alone = humans == 1;
        if (!alone && bot >= 0) players[bot] = null;
        if (alone && bot < 0) (players[human == 1 ? 0 : 1] = new Player()).bot = true;
    }

    int alive() {
        int n = 0;
        for (Player p : players) if (p != null && p.alive) n++;
        return n;
    }

    // ---- Bewegung ----

    boolean solid(int c) { return cells[c] >= WALL && cells[c] <= BURNING; }

    Bomb bombAt(int c) {
        for (Bomb b : bombs) if (b.cell == c) return b;
        return null;
    }

    private boolean free(int c) { return !solid(c) && bombAt(c) == null; }

    private static boolean border(int c) {
        int x = c % W, y = c / W;
        return x == 0 || y == 0 || x == W - 1 || y == H - 1;
    }

    /** Als Geist geht es durch alles ausser dem Rand. */
    private boolean open(Player p, int c) { return p.passes() ? !border(c) : free(c); }
    private boolean blocked(Player p, int c) { return p.passes() ? border(c) : solid(c); }

    /** Ein Schritt nach einer Eingabe, ohne Folgen fuer andere. So rechnet jedes Geraet die eigene Figur voraus. */
    void walk(Player p, int input) {
        int first = input & 7, second = input >> SECOND & 7;
        if (p.confused > 0) {
            p.confused--;
            first = opposite(first);
            second = opposite(second);
        }
        int x = p.x, y = p.y;
        move(p, first);
        // Noch keine Abzweigung oder ein Hindernis: weiter in der anderen Richtung
        if (p.x == x && p.y == y && second != NONE && second != first) move(p, second);
        if (p.talent == PHASER && p.alive && !solid(p.cell())) p.ghost = Math.max(p.ghost - 1, PHASE_TIME);
        else if (p.ghost > 0) p.ghost--;
    }

    static int opposite(int dir) { return dir < UP || dir > LEFT ? NONE : (dir + 1) % 4 + 1; }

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
            if (!open(p, cell(horizontal, ahead, lane))) {
                lane += Integer.signum(off);
                if (!open(p, cell(horizontal, ahead, lane)) || blocked(p, cell(horizontal, along >> 8, lane))) return;
            }
            int way = lane * UNIT + 128 - across, part = Math.min(budget, Math.abs(way));
            across += Integer.signum(way) * part;
            budget -= part;
        }
        if (budget > 0) {
            int c = along >> 8, toCentre = (c * UNIT + 128 - along) * d, next = cell(horizontal, c + d, across >> 8);
            // Wer schon halb auf einem Feld steht, auf das jemand eine Bombe legt, darf weitergehen
            boolean go = open(p, next) || toCentre < 0 && !blocked(p, next);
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
    @Override void apply(int slot, int input) {
        Player p = players[slot];
        if (phase != PLAY || p == null || p.left) return;
        if (!p.alive) {
            int before = p.cell();
            walk(p, input);
            Bomb b = p.cell() == before ? null : bombAt(p.cell());
            if (b != null) push(b, p.dir);
            if (cells[p.cell()] == REVIVE) revive(p);
            return;
        }
        int x = p.x, y = p.y;
        boolean ghost = p.ghost > 0;
        walk(p, input);
        if (p.kick && !ghost && (input & 7) != NONE && p.x == x && p.y == y) kick(p);
        if (ghost && p.ghost == 0 && !free(p.cell())) leaveWall(p);
        if ((input & DETONATE) != 0) for (Bomb b : bombs) if (b.remote && b.owner == slot) b.fuse = 0;
        int c = p.cell();
        switch (cells[c]) {
            case CONFUSE:
                for (Player o : players) if (o != null && o != p && o.alive) o.confused = CONFUSE_TIME;
                break;
            case SWAP:
                cells[c] = EMPTY;
                swap(p);
                return;
            default: give(p, cells[c]);
        }
        if (cells[c] >= BOMBS) cells[c] = EMPTY;
        if ((input & DROP) == 0 || cells[c] != EMPTY || bombAt(c) != null) return;
        int laid = 0;
        for (Bomb b : bombs) if (b.owner == slot) laid++;
        if (laid >= p.bombs) return;
        Bomb b = new Bomb(c, FUSE, slot, p.range);
        b.remote = p.remotes > 0;
        if (b.remote && p.talent != TINKERER) p.remotes--;
        bombs.add(b);
    }

    /** Tauscht den Platz mit einem Gegner, reihum statt zufaellig. */
    private void swap(Player p) {
        List<Player> others = new ArrayList<>();
        for (Player o : players) if (o != null && o != p && o.alive) others.add(o);
        if (others.isEmpty()) return;
        Player o = others.get(tick % others.size());
        int x = p.x, y = p.y;
        p.x = o.x;
        p.y = o.y;
        o.x = x;
        o.y = y;
        // Wer als Geist in einer Wand stand, schickt den anderen nicht hinein
        for (Player q : new Player[] {p, o}) if (q.ghost == 0 && solid(q.cell())) leaveWall(q);
    }

    /** Die Zeit als Geist ist um: auf das naechste freie Feld. */
    private void leaveWall(Player p) {
        int cx = p.x >> 8, cy = p.y >> 8, best = -1, far = Integer.MAX_VALUE;
        for (int c = 0; c < cells.length; c++) {
            int d = Math.abs(c % W - cx) + Math.abs(c / W - cy);
            if (d < far && free(c)) {
                far = d;
                best = c;
            }
        }
        if (best < 0) {
            die(p);
            return;
        }
        p.x = best % W * UNIT + UNIT / 2;
        p.y = best / W * UNIT + UNIT / 2;
    }

    private void kick(Player p) {
        Bomb b = bombAt(p.cell() + DX[p.dir] + DY[p.dir] * W);
        if (b != null) push(b, p.dir);
    }

    private void push(Bomb b, int dir) {
        if (b.dir != NONE || !rolls(b, dir)) return;
        b.dir = dir;
        b.slide = 0;
    }

    /** Der Geist lebt wieder, mit der Ausstattung vom Rundenbeginn und kurz geschuetzt. */
    private void revive(Player p) {
        int c = p.cell();
        cells[c] = EMPTY;
        p.x = c % W * UNIT + UNIT / 2;
        p.y = c / W * UNIT + UNIT / 2;
        p.alive = true;
        p.bombs = 1;
        p.range = 2;
        p.invulnerable = PROTECTED;
        equip(p);
    }

    private boolean anySpirit() {
        for (Player p : players) if (p != null && p.spirit()) return true;
        return false;
    }

    /**
     * Legt ein Herz aus, solange jemand spukt. Es liegt nur dort, wo mindestens ein Lebender ohne Sprengen hinkommt,
     * damit er es dem Geist wegschnappen kann, und moeglichst nicht direkt vor jemandes Nase.
     */
    private void placeRevival(Random random) {
        for (byte c : cells) if (c == REVIVE) return;
        List<Integer> reached = new ArrayList<>(), far = new ArrayList<>();
        boolean[] seen = new boolean[cells.length];
        for (Player p : players)
            if (p != null && p.alive && !solid(p.cell()) && !seen[p.cell()]) {
                seen[p.cell()] = true;
                reached.add(p.cell());
            }
        for (int i = 0; i < reached.size(); i++) // waechst waehrend des Durchlaufs
            for (int d = UP; d <= LEFT; d++) {
                int n = reached.get(i) + DX[d] + DY[d] * W;
                if (seen[n] || solid(n)) continue;
                seen[n] = true;
                reached.add(n);
            }
        reached.removeIf(c -> cells[c] != EMPTY || fire[c] > 0 || bombAt(c) != null || distance(c) == 0);
        for (int c : reached) if (distance(c) >= 3) far.add(c);
        List<Integer> choice = far.isEmpty() ? reached : far;
        if (!choice.isEmpty()) cells[choice.get(random.nextInt(choice.size()))] = REVIVE;
    }

    /** Abstand zum naechsten Mitspieler, Geister eingeschlossen. */
    private int distance(int c) {
        int best = W + H;
        for (Player p : players)
            if (p != null && !p.left) best = Math.min(best, Math.abs(c % W - (p.x >> 8)) + Math.abs(c / W - (p.y >> 8)));
        return best;
    }

    void die(Player p) {
        p.alive = p.shield = p.kick = false;
        p.speed = p.ghost = p.confused = p.remotes = p.invulnerable = 0;
    }

    private boolean rolls(Bomb b, int dir) {
        int next = b.cell + DX[dir] + DY[dir] * W;
        if (cells[next] != EMPTY || bombAt(next) != null) return false;
        for (Player p : players) if (p != null && p.alive && p.cell() == next) return false;
        return true;
    }

    private void roll(Bomb b) {
        if (b.dir == NONE) return;
        if (b.slide == 0 && !rolls(b, b.dir)) {
            b.dir = NONE;
            return;
        }
        if (++b.slide < SLIDE) return;
        b.slide = 0;
        if (!rolls(b, b.dir)) { // inzwischen steht dort etwas
            b.dir = NONE;
            return;
        }
        b.cell += DX[b.dir] + DY[b.dir] * W;
        if (fire[b.cell] > 0) b.fuse = 0;
    }

    private static void give(Player p, int kind) {
        switch (kind) {
            case BOMBS: p.bombs = Math.min(MAX_BOMBS, p.bombs + 1); break;
            case RANGE: p.range = Math.min(MAX_RANGE, p.range + 1); break;
            case SPEED: p.speed = Math.min(MAX_SPEED, p.speed + 1); break;
            case SHIELD: p.shield = true; break;
            case REMOTE: p.remotes = REMOTES; break;
            case GHOST: p.ghost = GHOST_TIME; break;
            case KICK: p.kick = true; break;
            default:
        }
    }

    /** Alles, was von selbst geschieht. */
    @Override void advance(Random random) {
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
        for (Bomb b : bombs) {
            roll(b);
            if (b.remote && !(players[b.owner] != null && players[b.owner].alive)) b.remote = false; // zuendet niemand mehr
            if (!b.remote && b.fuse > 0) b.fuse--;
        }
        for (int i = 0; i < bombs.size(); i++)
            if (bombs.get(i).fuse <= 0) {
                explode(bombs.get(i));
                i = -1;
            }
        if (phase != PLAY) return;
        for (int s = 0; s < SLOTS; s++) if (players[s] != null && players[s].bot && players[s].alive) apply(s, Rival.think(this, s, random));
        for (Player p : players) {
            if (p == null || !p.alive) continue;
            if (p.invulnerable > 0) p.invulnerable--;
            else if (fire[p.cell()] > 0) {
                if (p.shield) {
                    p.shield = false;
                    p.invulnerable = PROTECTED;
                } else die(p);
            }
        }
        if (!anySpirit()) {
            for (int c = 0; c < cells.length; c++) if (cells[c] == REVIVE) cells[c] = EMPTY;
        } else if (timer > 0 && alive() > 1 && tick % REVIVE_EVERY == 0) placeRevival(random); // am Ende der Zeit nicht mehr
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
            for (int s = 0; s < SLOTS; s++) {
                Player p = players[s];
                if (p == null) continue;
                p.gift = p.gift2 = 0;
                if (winner >= 0) p.losses = s == winner ? 0 : Math.min(99, p.losses + 1); // unentschieden zaehlt nicht
            }
            for (int s = 0; s < SLOTS; s++) // der Computer waehlt sofort
                if (players[s] != null && players[s].bot) {
                    int first = 1 + random.nextInt(GIFTS.length);
                    pick(s, first | first % GIFTS.length + 1 << 3);
                }
            if (picking()) timer = 18 * RATE; // Zeit zum Aussuchen
        }
    }

    private static int prize(Random random) {
        int r = random.nextInt(100);
        return r < 11 ? BOMBS : r < 22 ? RANGE : r < 29 ? SPEED : r < 33 ? SHIELD : r < 37 ? REMOTE : r < 41 ? GHOST
                : r < 45 ? SWAP : r < 49 ? KICK : r < 52 ? CONFUSE : EMPTY;
    }

    private void close(int c) {
        cells[c] = WALL;
        fire[c] = 0;
        bombs.removeIf(b -> b.cell == c);
        for (Player p : players) if (p != null && p.alive && p.cell() == c) die(p);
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

    @Override protected void write(ByteBuffer b) {
        int burning = 0;
        for (byte f : fire) if (f > 0) burning++;
        b.put((byte) (alone ? 1 : 0)).put((byte) closed).put((byte) winner).put((byte) ending);
        for (Player p : players) {
            b.put((byte) (p == null ? 0 : 1 | (p.alive ? 2 : 0) | (p.shield ? 4 : 0) | (p.kick ? 8 : 0) | (p.left ? 16 : 0) | (p.crown ? 32 : 0) | (p.bot ? 128 : 0)));
            if (p != null) b.putInt(p.id).putShort((short) p.x).putShort((short) p.y).put((byte) p.dir).put((byte) p.bombs)
                    .put((byte) p.range).put((byte) p.speed).put((byte) p.invulnerable).putShort((short) p.wins).putInt(p.ack)
                    .put((byte) p.remotes).put((byte) p.ghost).put((byte) p.confused)
                    .put((byte) p.losses).put((byte) p.gift).put((byte) p.gift2).put((byte) p.talent);
        }
        for (int i = 0; i < cells.length; i += 2) b.put((byte) (cells[i] << 4 | (i + 1 < cells.length ? cells[i + 1] : 0)));
        b.put((byte) burning);
        for (int c = 0; c < fire.length; c++) if (fire[c] > 0) b.put((byte) c).put(fire[c]);
        b.put((byte) bombs.size());
        for (Bomb m : bombs) b.put((byte) m.cell).put((byte) m.fuse).put((byte) m.owner).put((byte) m.range)
                .put((byte) (m.dir | (m.remote ? 8 : 0))).put((byte) m.slide);
    }

    @Override protected boolean read(ByteBuffer b) {
        alone = b.get() != 0;
        closed = b.get() & 0xFF;
        winner = b.get();
        ending = b.get();
        for (int s = 0; s < SLOTS; s++) {
            int flags = b.get();
            if ((flags & 1) == 0) continue;
            Player p = players[s] = new Player();
            p.alive = (flags & 2) != 0;
            p.shield = (flags & 4) != 0;
            p.kick = (flags & 8) != 0;
            p.left = (flags & 16) != 0;
            p.crown = (flags & 32) != 0;
            p.bot = (flags & 128) != 0;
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
            p.remotes = b.get();
            p.ghost = b.get() & 0xFF;
            p.confused = b.get() & 0xFF;
            p.losses = b.get();
            p.gift = b.get();
            p.gift2 = b.get();
            p.talent = b.get();
            if (p.x < UNIT || p.y < UNIT || p.x >= (W - 1) * UNIT || p.y >= (H - 1) * UNIT || p.dir < UP || p.dir > LEFT) return false;
        }
        for (int i = 0; i < cells.length; i += 2) {
            int v = b.get();
            cells[i] = (byte) (v >> 4 & 15);
            if (i + 1 < cells.length) cells[i + 1] = (byte) (v & 15);
        }
        for (int n = b.get() & 0xFF; n > 0; n--) fire[b.get() & 0xFF] = b.get();
        for (int n = b.get(); n > 0; n--) {
            Bomb m = new Bomb(b.get() & 0xFF, b.get(), b.get(), b.get());
            int rolling = b.get();
            m.dir = rolling & 7;
            m.remote = (rolling & 8) != 0;
            m.slide = b.get();
            if (m.dir > LEFT || m.cell >= cells.length || m.owner < 0 || m.owner >= SLOTS) return false;
            bombs.add(m);
        }
        return winner < SLOTS;
    }
}
