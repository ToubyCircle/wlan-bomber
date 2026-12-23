package de.wlanbomber;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.Random;

/** Malt eine Strecke von oben und zeichnet daraus den Boden in Perspektive, Zeile fuer Zeile. */
final class Scenery {
    /** Farben je Strecke: Gelaende hell und dunkel, Strasse, Randstein, Himmel oben und unten, Huegel, Graben, Abkuerzung. */
    private static final int[][] THEMES = {
            {0xFF5FA845, 0xFF549A3C, 0xFF6A6F78, 0xFFE2503F, 0xFF4E9FE0, 0xFFCDEBFA, 0xFF7DB86A, 0xFF3C8FD6, 0xFFB68E5C},
            {0xFFE0B96C, 0xFFD6AC5C, 0xFF7C6A5C, 0xFFF2F0E6, 0xFFE98A4B, 0xFFFBE3B0, 0xFFC98F4E, 0xFF5A3220, 0xFFB07B3E},
            {0xFFD9E6F0, 0xFFC9DAE8, 0xFF56627A, 0xFF3FA7D6, 0xFF10163A, 0xFF4B4F8C, 0xFF8FA6C4, 0xFF1C5486, 0xFFA9C3D6},
            {0xFF4E3F3D, 0xFF443634, 0xFF33303A, 0xFFFF9A2B, 0xFF2C1020, 0xFFD9592B, 0xFF4A2226, 0xFFFF6A14, 0xFF7A564A},
            {0xFF8CC6F4, 0xFF82BEF0, 0xFF7C86C2, 0xFFFFD45A, 0xFF4FA3EA, 0xFFFDE4F0, 0xFFFFFFFF, 0xFF6FB2EA, 0xFFFFC2DA}};
    private static final int FULL = 2048, LEVELS = 4;

    final int number;
    final int[] theme;
    /** Dieselbe Karte in abnehmender Groesse, damit die Ferne nicht flimmert. */
    private final int[][] maps = new int[LEVELS][];
    final Bitmap mini;
    private Bitmap floor;
    private int[] pixels = new int[0];
    private static int columns = 560; // merkt sich das Geraet von Strecke zu Strecke
    private float millis = 5;
    private int frames;

    Scenery(Track t) {
        number = t.number;
        theme = THEMES[t.number];
        Bitmap b = Bitmap.createBitmap(FULL, FULL, Bitmap.Config.ARGB_8888);
        paint(new Canvas(b), t);
        maps[0] = new int[FULL * FULL];
        b.getPixels(maps[0], 0, FULL, 0, 0, FULL, FULL);
        b.recycle();
        for (int l = 1; l < LEVELS; l++) maps[l] = halve(maps[l - 1], FULL >> l);
        mini = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(mini);
        c.scale(160f / Track.SIZE, 160f / Track.SIZE);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        line(c, p, cut(t), 0xCC14181C, 60);
        line(c, p, path(t), 0xCC14181C, 2 * Track.HALF + 34);
        line(c, p, cut(t), 0xFFB9A98C, 26);
        line(c, p, path(t), 0xFFE8EDF1, 2 * Track.HALF - 10);
    }

    private static int[] halve(int[] from, int size) {
        int[] out = new int[size * size];
        int wide = size * 2;
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                int i = 2 * y * wide + 2 * x, a = from[i], b = from[i + 1], c = from[i + wide], d = from[i + wide + 1];
                int rb = ((a & 0xFF00FF) + (b & 0xFF00FF) + (c & 0xFF00FF) + (d & 0xFF00FF)) >> 2 & 0xFF00FF;
                int g = ((a & 0xFF00) + (b & 0xFF00) + (c & 0xFF00) + (d & 0xFF00)) >> 2 & 0xFF00;
                out[y * size + x] = 0xFF000000 | rb | g;
            }
        return out;
    }

    private static Path path(Track t) {
        Path p = new Path();
        p.moveTo(t.x[0], t.y[0]);
        for (int i = 1; i < t.count; i++) p.lineTo(t.x[i], t.y[i]);
        p.close();
        return p;
    }

    private static Path cut(Track t) {
        Path p = new Path();
        p.moveTo(t.x[t.count], t.y[t.count]);
        for (int i = t.count + 1; i < t.total; i++) p.lineTo(t.x[i], t.y[i]);
        p.lineTo(t.x[t.join], t.y[t.join]);
        return p;
    }

    /** Streifen quer ueber die Strecke von Punkt from bis to. */
    private static Path strip(Track t, int from, int to, float half) {
        Path p = new Path();
        for (int i = from; i <= to; i++) {
            float ex = edge(t, i, -half, true), ey = edge(t, i, -half, false);
            if (i == from) p.moveTo(ex, ey);
            else p.lineTo(ex, ey);
        }
        for (int i = to; i >= from; i--) p.lineTo(edge(t, i, half, true), edge(t, i, half, false));
        p.close();
        return p;
    }

    /** Die Grenze vor Punkt i liegt einen halben Schritt davor, genau wie im Untergrund. */
    private static float edge(Track t, int i, float side, boolean wantX) {
        int before = i > t.count ? i - 1 : i == t.count ? i : Math.floorMod(i - 1, t.count);
        return (t.beside(i, side, wantX) + t.beside(before, side, wantX)) / 2;
    }

    private static void line(Canvas c, Paint p, Path path, int color, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeWidth(width);
        p.setColor(color);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void paint(Canvas c, Track t) {
        c.scale(FULL / (float) Track.SIZE, FULL / (float) Track.SIZE);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int y = 0; y < 32; y++) // Karomuster, damit man das Tempo sieht
            for (int x = 0; x < 32; x++) {
                p.setColor(theme[(x + y) % 2]);
                c.drawRect(x * 32, y * 32, x * 32 + 32, y * 32 + 32, p);
            }
        Random random = new Random(3);
        for (int i = 0; i < 2600; i++) {
            float x = random.nextFloat() * Track.SIZE, y = random.nextFloat() * Track.SIZE;
            p.setColor(random.nextBoolean() ? 0x18000000 : 0x20FFFFFF);
            c.drawCircle(x, y, 1.5f + random.nextFloat() * 3, p);
        }
        if (number == 4) line(c, p, path(t), 0xFFF7FBFF, 2 * (Track.HALF + Track.EDGE)); // Wolkenrand
        // Randsteine abwechselnd in zwei Farben, darauf die Strasse
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.BUTT);
        for (int i = 0; i < t.count; i++) {
            p.setStrokeWidth(2 * Track.HALF + 7);
            p.setColor(i / 2 % 2 == 0 ? theme[3] : 0xFFF6F4EE);
            int n = (i + 1) % t.count;
            float ox = (t.x[n] - t.x[i]) * 0.12f, oy = (t.y[n] - t.y[i]) * 0.12f;
            c.drawLine(t.x[i] - ox, t.y[i] - oy, t.x[n] + ox, t.y[n] + oy, p);
        }
        p.setStyle(Paint.Style.FILL);
        line(c, p, cut(t), mixed(theme[8]), 2 * Track.PATH_HALF + 6);
        line(c, p, cut(t), theme[8], 2 * Track.PATH_HALF);
        Path road = path(t);
        line(c, p, road, theme[2], 2 * Track.HALF - 2);
        line(c, p, road, 0x12FFFFFF, Track.HALF);
        p.setColor(0xB0F2F2EA);
        for (int i = 0; i < t.count; i += 4) dash(c, p, t, i, 0, 1.3f, 9);
        for (int i = 0; i < 60; i++) { // Flicken im Belag
            int k = random.nextInt(t.count);
            float side = (random.nextFloat() - 0.5f) * 80;
            p.setColor(0x14000000);
            c.drawCircle(t.beside(k, side, true), t.beside(k, side, false), 3 + random.nextFloat() * 7, p);
        }
        for (int i = 0; i < t.count; i++) { // Glatteis
            if (t.ground(t.x[i], t.y[i]) != Track.ICE || t.ground(t.x[Math.floorMod(i - 1, t.count)], t.y[Math.floorMod(i - 1, t.count)]) == Track.ICE) continue;
            int to = i;
            while (t.ground(t.x[(to + 1) % t.count], t.y[(to + 1) % t.count]) == Track.ICE) to++;
            p.setColor(0xE8B4ECFF);
            c.drawPath(strip(t, i, to + 1, Track.HALF - 6), p);
            for (int k = i + 1; k < to; k++) {
                p.setColor(0xC0FFFFFF);
                dash(c, p, t, k, (random.nextFloat() - 0.5f) * 70, 0.9f, 12);
            }
        }
        for (int i = 0; i < t.ground.length; i++) { // Graben: Wasser, Schlucht, Lava oder Himmel
            if (t.ground[i] != Track.HOLE || number == 4) continue;
            float x = i % Track.GRID * Track.CELL, y = i / Track.GRID * Track.CELL;
            p.setColor(theme[7]);
            c.drawRect(x - 0.3f, y - 0.3f, x + Track.CELL + 0.3f, y + Track.CELL + 0.3f, p);
        }
        for (int[] hole : t.holes) {
            boolean small = hole[0] >= t.count;
            float half = small ? Track.PATH_HALF + 6 : number == 4 ? Track.HALF + Track.EDGE + 2 : Track.HALF + 8;
            p.setColor(theme[7]);
            c.drawPath(strip(t, hole[0], hole[1], half), p);
            for (int k = hole[0]; k < hole[1]; k++) // Wellen
                for (int i = 0; i < (small ? 2 : 5); i++) {
                    p.setColor(number == 1 ? 0x30000000 : 0x50FFFFFF);
                    float side = (random.nextFloat() - 0.5f) * 2 * (half - 8);
                    c.drawCircle(t.beside(k, side, true), t.beside(k, side, false), 1.2f + random.nextFloat() * 1.6f, p);
                }
            for (int end = 0; end < 2; end++) // Absperrung davor, helle Kante dahinter
                for (int i = 0; i < 12; i++) {
                    float a = -half + half * i / 6, b = -half + half * (i + 1) / 6;
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(end == 0 ? 4 : 3);
                    p.setColor(end == 1 ? 0x90FFFFFF : i % 2 == 0 ? 0xFFFFD21F : 0xFF1A1C20);
                    c.drawLine(edge(t, hole[end], a, true), edge(t, hole[end], a, false), edge(t, hole[end], b, true), edge(t, hole[end], b, false), p);
                    p.setStyle(Paint.Style.FILL);
                }
        }
        for (int i = 0; i < t.ramps.length; i += 2) {
            p.setColor(0xFF3A2420);
            c.drawPath(strip(t, t.ramps[i], t.ramps[i] + 2, t.ramps[i + 1]), p);
        }
        // Ziellinie im Schachmuster
        c.save();
        c.translate(t.x[0], t.y[0]);
        c.rotate((float) Math.toDegrees(t.dir[0]));
        int squares = 14;
        float size = (2 * Track.HALF - 4) / (float) squares;
        for (int y = 0; y < squares; y++)
            for (int x = 0; x < 3; x++) {
                p.setColor((x + y) % 2 == 0 ? 0xFFF8F8F8 : 0xFF181C20);
                c.drawRect((x - 1.5f) * size, -Track.HALF + 2 + y * size, (x - 0.5f) * size, -Track.HALF + 2 + (y + 1) * size, p);
            }
        c.restore();
        for (int i : t.fence) { // rot-weisse Bande zwischen Nachbarstrassen
            float x = i % Track.GRID * Track.CELL, y = i / Track.GRID * Track.CELL;
            p.setColor(i % Track.GRID / 3 % 2 == 0 ? 0xFFE5533D : 0xFFF8F8F8);
            c.drawRect(x, y, x + Track.CELL, y + Track.CELL, p);
        }
        // Schubfelder: genau dort, wo der Untergrund sie hat
        for (int i = 0; i < t.ground.length; i++) {
            if (t.ground[i] != Track.PAD) continue;
            float x = i % Track.GRID * Track.CELL, y = i / Track.GRID * Track.CELL;
            p.setColor(0xFFFFB02E);
            c.drawRect(x - 0.5f, y - 0.5f, x + Track.CELL + 0.5f, y + Track.CELL + 0.5f, p);
        }
        for (int i = 0; i < 2; i++) {
            int at = t.count * (3 + 4 * i) / 9 + 6;
            float side = i == 0 ? -18 : 18;
            for (int k = 0; k < 3; k++) {
                c.save();
                c.translate(t.beside(at + k, side, true), t.beside(at + k, side, false));
                c.rotate((float) Math.toDegrees(t.dir[Math.floorMod(at + k, t.count)]));
                Path arrow = new Path();
                arrow.moveTo(0, -9);
                arrow.lineTo(6, 0);
                arrow.lineTo(0, 9);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3);
                p.setColor(0xFFE2403A);
                c.drawPath(arrow, p);
                p.setStyle(Paint.Style.FILL);
                c.restore();
            }
        }
    }

    private static int mixed(int c) { return 0xFF000000 | (c >> 1 & 0x7F7F7F) + (c >> 2 & 0x3F3F3F); }

    private static void dash(Canvas c, Paint p, Track t, int i, float side, float half, float length) {
        c.save();
        c.translate(t.beside(i, side, true), t.beside(i, side, false));
        c.rotate((float) Math.toDegrees(t.dir[i]));
        c.drawRect(0, -half, length, half, p);
        c.restore();
    }

    String speed() { return columns + " Spalten, " + Math.round(millis * 10) / 10f + " ms"; }

    /**
     * Boden fuer eine Kamera bei x, y mit Blick entlang angle. focal und height in Bildpunkten und Karteneinheiten,
     * tall ist die Hoehe des Bodens im Bild. Das Ergebnis wird auf die volle Breite vergroessert.
     */
    Bitmap floor(float x, float y, float angle, float height, float focal, int wide, int tall) {
        // Auf langsamen Geraeten mit weniger Bildpunkten rechnen, bis es fluessig ist
        long begin = System.nanoTime();
        int w = columns, h = Math.max(1, tall * w / wide);
        if (floor == null || floor.getWidth() != w || floor.getHeight() != h) {
            floor = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            pixels = new int[w * h];
        }
        float fx = (float) Math.cos(angle), fy = (float) Math.sin(angle), per = wide / (float) w;
        int hr = theme[5] >> 16 & 0xFF, hg = theme[5] >> 8 & 0xFF, hb = theme[5] & 0xFF;
        for (int row = 0; row < h; row++) {
            float dist = height * focal / ((row + 0.5f) * per);
            float step = dist * per / focal; // Karteneinheiten je Bildpunkt
            // Dunst in der Ferne
            int haze = (int) Math.max(0, Math.min(235, (dist - 260) * 0.32f)), clear = 256 - haze;
            int level = 0;
            float texel = step * FULL / Track.SIZE;
            while (level < LEVELS - 1 && texel > 1.4f) {
                level++;
                texel /= 2;
            }
            int[] map = maps[level];
            int size = FULL >> level;
            float scale = size / (float) Track.SIZE;
            float px = (x + fx * dist + fy * step * w / 2) * scale, py = (y + fy * dist - fx * step * w / 2) * scale;
            float sx = -fy * step * scale, sy = fx * step * scale;
            int out = row * w;
            for (int col = 0; col < w; col++, px += sx, py += sy) {
                int mx = (int) px, my = (int) py, c;
                if (px < 0 || py < 0 || mx >= size || my >= size) c = theme[((int) Math.floor(px / scale / 32) + (int) Math.floor(py / scale / 32) & 1)];
                else c = map[my * size + mx];
                if (haze > 0) c = 0xFF000000 | ((c >> 16 & 0xFF) * clear + hr * haze >> 8) << 16
                        | ((c >> 8 & 0xFF) * clear + hg * haze >> 8) << 8 | (c & 0xFF) * clear + hb * haze >> 8;
                pixels[out++] = c;
            }
        }
        floor.setPixels(pixels, 0, w, 0, 0, w, h);
        millis += ((System.nanoTime() - begin) / 1e6f - millis) * 0.05f;
        if (++frames % 40 == 0) {
            if (millis > 7 && columns > 320) columns -= 80;
            else if (millis < 3 && columns < 720) columns += 40;
        }
        return floor;
    }
}
