package de.wlanbomber;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class SoundTest {
    private final Random random = new Random(1);

    @Test public void tunesAreShortLoudAndClean() {
        short[][] all = {Tunes.ouch(), Tunes.whee(), Tunes.ooh(), Tunes.boing(), Tunes.quack(), Tunes.squeak(), Tunes.slide(), Tunes.trombone(), Tunes.freeze(), Tunes.clang(), Tunes.hiss()};
        for (int n = 0; n < all.length; n++) {
            int peak = 0;
            double sum = 0;
            for (short s : all[n]) {
                peak = Math.max(peak, Math.abs(s));
                sum += s * (double) s;
            }
            assertTrue("Laenge " + n, all[n].length > Tunes.RATE / 5 && all[n].length < Tunes.RATE * 8 / 5);
            assertTrue("Spitze " + n + ": " + peak, peak > 15000 && peak < 27000);
            assertTrue("hoerbar " + n, Math.sqrt(sum / all[n].length) > 1200);
            assertTrue("kein Knacken " + n, Math.abs(all[n][0]) < 300 && Math.abs(all[n][all[n].length - 1]) < 300);
        }
    }

    private Game started(int kind) {
        Game g = Game.create(kind);
        for (int s = 0; s < 3; s++) g.join(s).id = s + 1;
        g.newRound(random);
        while (g.phase == Game.COUNTDOWN) g.advance(random);
        return g;
    }

    private void expect(int what, Game old, Game now, int slot) {
        assertEquals(what, Hits.what(old, now, slot));
        for (int s = 0; s < 3; s++) if (s != slot) assertEquals(Hits.NONE, Hits.what(old, now, s));
        assertEquals("nur einmal", Hits.NONE, Hits.what(now, now, slot));
    }

    @Test public void everyKindOfHitIsNoticed() {
        World a = (World) started(Game.BOMBER), b = (World) Game.decode(a.encode());
        b.players[1].alive = false;
        expect(Hits.OUT, a, b, 1);
        a.players[2].shield = true;
        b = (World) Game.decode(a.encode());
        b.players[2].shield = false;
        expect(Hits.BLOCKED, a, b, 2);

        Race c = (Race) started(Game.RACE), d = (Race) Game.decode(c.encode());
        d.karts[0].spin = 30;
        expect(Hits.SPUN, c, d, 0);
        d = (Race) Game.decode(c.encode());
        d.karts[1].fall = 30;
        expect(Hits.FALLEN, c, d, 1);

        Arena e = (Arena) started(Game.ARENA);
        for (int what : new int[] {Hits.HURT, Hits.STUNNED, Hits.FROZEN, Hits.SHRUNK, Hits.OUT}) {
            Arena f = (Arena) Game.decode(e.encode());
            Arena.Fighter p = f.fighters[1];
            if (what != Hits.STUNNED && what != Hits.SHRUNK) p.hearts--;
            if (what == Hits.STUNNED) p.stun = 60;
            if (what == Hits.FROZEN) p.ice = 60;
            if (what == Hits.SHRUNK) p.small = 200;
            if (what == Hits.OUT) p.alive = false;
            expect(what, e, f, 1);
        }
        assertEquals("anderes Spiel", Hits.NONE, Hits.what(a, e, 0));
        assertEquals(1, Hits.volume(e, 1, 1), 0);
        e.fighters[0].y = e.fighters[1].y = e.fighters[2].y = 10;
        e.fighters[0].x = 5;
        e.fighters[1].x = 10;
        e.fighters[2].x = 30;
        assertTrue(Hits.volume(e, 1, 0) > Hits.volume(e, 2, 0));
    }
}
