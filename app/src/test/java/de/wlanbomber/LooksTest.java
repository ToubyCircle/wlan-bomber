package de.wlanbomber;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

/** Wer welche Farbe und welchen Kopf bekommt. */
public class LooksTest {
    private static int wish(int head, int... colors) {
        int w = head < 0 ? 0 : Looks.withHead(0, head);
        for (int c : colors) w = Looks.toggle(w, c);
        return w;
    }

    private static final int[] IDS = {1, 2, 3, 4, 5, 6};

    @Test public void withoutWishesAllLookAsUsual() {
        assertArrayEquals(Looks.plain(), Looks.assign(new int[6], new long[6], IDS));
    }

    @Test public void firstOnlineGetsTheColourTheOtherHisSecond() {
        int[] wishes = {wish(-1, 6, 7), wish(-1, 6, 8), 0, 0, 0, 0};
        int[] looks = Looks.assign(wishes, new long[] {500, 100, 0, 0, 0, 0}, IDS);
        assertEquals(6, Looks.color(looks[1]));
        assertEquals(7, Looks.color(looks[0]));
        looks = Looks.assign(wishes, new long[] {50, 100, 0, 0, 0, 0}, IDS);
        assertEquals(6, Looks.color(looks[0]));
        assertEquals(8, Looks.color(looks[1]));
    }

    @Test public void wishesBeatThoseWithoutAnyAndNoColourIsUsedTwice() {
        int[] looks = Looks.assign(new int[] {0, 0, wish(3, 0), 0, 0, 0}, new long[] {1, 2, 900, 0, 0, 0}, IDS);
        assertEquals(0, Looks.color(looks[2]));
        assertEquals(3, Looks.head(looks[2]));
        Random r = new Random(1);
        for (int i = 0; i < 20000; i++) {
            int[] wishes = new int[6];
            long[] since = new long[6];
            for (int s = 0; s < 6; s++) {
                wishes[s] = r.nextInt(3) == 0 ? 0 : i % 2 == 0 ? r.nextInt() : wish(r.nextInt(12), r.nextInt(9), r.nextInt(9), r.nextInt(9));
                since[s] = r.nextInt(3);
            }
            looks = Looks.assign(wishes, since, IDS);
            int used = 0;
            for (int l : looks) {
                assertTrue(Looks.valid(l));
                used |= 1 << Looks.color(l);
            }
            assertEquals(6, Integer.bitCount(used));
        }
    }

    @Test public void tappingBuildsTheRanking() {
        int w = wish(5, 3, 1, 7);
        assertEquals(0, Looks.rank(w, 3));
        assertEquals(2, Looks.rank(w, 7));
        w = Looks.toggle(w, 3);
        assertEquals(-1, Looks.rank(w, 3));
        assertEquals(0, Looks.rank(w, 1));
        assertEquals(1, Looks.rank(w, 7));
        assertEquals(5, Looks.wishedHead(w));
        assertEquals(-1, Looks.wishedHead(Looks.withHead(w, 5)));
        int full = wish(0, 0, 1, 2, 3, 4, 5);
        assertEquals("sechs Raenge genuegen", full, Looks.toggle(full, 6));
        for (int look : Looks.plain()) assertEquals(look, Looks.assign(new int[] {Looks.keep(look)}, new long[1], IDS)[0]);
    }
}
