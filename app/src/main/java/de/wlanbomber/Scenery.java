package de.wlanbomber;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.Random;

/** Malt eine Strecke von oben und zeichnet daraus den Boden in Perspektive, Zeile fuer Zeile. */
final class Scenery {
    /** Farben je Strecke: Gelaende hell und dunkel, Strasse, Randstein, Himmel oben und unten, Huegel. */
    private static final int[][] THEMES = {
            {0xFF5FA845, 0xFF549A3C, 0xFF6A6F78, 0xFFE2503F, 0xFF4E9FE0, 0xFFCDEBFA, 0xFF7DB86A},
            {0xFFE0B96C, 0xFFD6AC5C, 0xFF7C6A5C, 0xFFF2F0E6, 0xFFE98A4B, 0xFFFBE3B0, 0xFFC98F4E},
            {0xFFD9E6F0, 0xFFC9DAE8, 0xFF56627A, 0xFF3FA7D6, 0xFF10163A, 0xFF4B4F8C, 0xFF8FA6C4}};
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
        line(c, p, path(t), 0xCC14181C, 2 * Track.HALF + 34);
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
