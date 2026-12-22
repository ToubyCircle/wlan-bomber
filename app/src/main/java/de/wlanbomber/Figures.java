package de.wlanbomber;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Die sechs Tierchen mit allem, was sie tragen; in allen Spielen dieselben. */
final class Figures {
    static final int[] COLORS = {0xFFF4D35E, 0xFF4FA8F0, 0xFFEE6C9C, 0xFF7ED36B, 0xFFAE8CF2, 0xFFE9EDF2};
    static final int[] SHADES = {0xFFC9A331, 0xFF2F7DBE, 0xFFBB4471, 0xFF52A043, 0xFF7C5AC4, 0xFFA3AFBB};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    /** Sechs Tierchen, die sich auch ohne Farbe an den Ohren unterscheiden. */
    void figure(Canvas c, int slot, float x, float y, float r, int dir, float step, boolean gloomy) {
        int body = gloomy ? dull(COLORS[slot]) : COLORS[slot], shade = gloomy ? dull(SHADES[slot]) : SHADES[slot];
        paint.setColor(0x55000000);
        c.drawOval(x - r * 0.8f, y + r * 0.7f, x + r * 0.8f, y + r * 1.1f, paint);
        paint.setColor(shade);
        c.drawCircle(x - r * 0.4f, y + r * (0.82f - 0.16f * Math.max(0, step)), r * 0.28f, paint);
        c.drawCircle(x + r * 0.4f, y + r * (0.82f - 0.16f * Math.max(0, -step)), r * 0.28f, paint);
        y -= Math.abs(step) * r * 0.06f;
        for (int e = -1; e <= 1; e += 2) {
            path.rewind();
            switch (slot) {
                case 0: // runde Ohren
                    c.drawCircle(x + e * r * 0.62f, y - r * 0.68f, r * 0.34f, paint);
                    break;
                case 1: // spitze Ohren
                    path.moveTo(x + e * r * 0.15f, y - r * 0.6f);
                    path.lineTo(x + e * r * 0.75f, y - r * 1.2f);
                    path.lineTo(x + e * r * 0.85f, y - r * 0.2f);
                    path.close();
                    c.drawPath(path, paint);
                    break;
                case 2: // lange Ohren
                    c.drawOval(x + e * r * 0.36f - r * 0.2f, y - r * 1.35f, x + e * r * 0.36f + r * 0.2f, y - r * 0.3f, paint);
                    break;
                case 4: // kleine gebogene Hoerner
                    path.moveTo(x + e * r * 0.3f, y - r * 0.66f);
                    path.cubicTo(x + e * r * 0.4f, y - r * 1.05f, x + e * r * 0.75f, y - r * 1.05f, x + e * r * 0.95f, y - r * 1.3f);
                    path.cubicTo(x + e * r * 1.05f, y - r * 0.9f, x + e * r * 0.95f, y - r * 0.6f, x + e * r * 0.7f, y - r * 0.4f);
                    path.close();
                    c.drawPath(path, paint);
                    break;
                case 5: // Schlappohren
                    c.drawOval(x + e * r * 0.88f - r * 0.24f, y - r * 0.72f, x + e * r * 0.88f + r * 0.24f, y + r * 0.3f, paint);
                    break;
                default: // Stielaugen einer Schnecke
                    stroke(shade, r * 0.16f);
                    c.drawLine(x + e * r * 0.3f, y - r * 0.5f, x + e * r * 0.5f, y - r * 1.1f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(x + e * r * 0.5f, y - r * 1.12f, r * 0.18f, paint);
            }
        }
        c.drawRoundRect(x - r * 0.85f, y - r * 0.8f, x + r * 0.85f, y + r * 0.8f, r * 0.7f, r * 0.7f, paint);
        paint.setColor(body);
        c.drawRoundRect(x - r * 0.85f, y - r * 0.8f, x + r * 0.85f, y + r * 0.62f, r * 0.7f, r * 0.7f, paint);
        if (dir == World.UP) return; // von hinten
        float look = dir == World.RIGHT ? 0.28f : dir == World.LEFT ? -0.28f : 0;
        if (gloomy) look *= 0.6f;
        for (int e = -1; e <= 1; e += 2) {
            float ex = x + r * (e * 0.32f + look), ey = y - r * 0.12f;
            paint.setColor(0xFFFFFFFF);
            c.drawOval(ex - r * 0.22f, ey - r * 0.29f, ex + r * 0.22f, ey + r * 0.29f, paint);
            paint.setColor(0xFF14181C);
            c.drawCircle(ex + r * look * 0.3f, ey + r * (gloomy ? 0.14f : 0.05f), r * 0.13f, paint);
            if (!gloomy) continue;
            paint.setColor(body); // haengende Lider
            path.rewind();
            path.moveTo(ex - r * 0.26f, ey - r * 0.34f);
            path.lineTo(ex + r * 0.26f, ey - r * 0.34f);
            path.lineTo(ex + r * 0.26f, ey + r * (e > 0 ? 0.08f : -0.12f));
            path.lineTo(ex - r * 0.26f, ey + r * (e > 0 ? -0.12f : 0.08f));
            path.close();
            c.drawPath(path, paint);
        }
        if (!gloomy) return;
        path.rewind(); // Mundwinkel nach unten
        path.moveTo(x + r * (look - 0.22f), y + r * 0.5f);
        path.cubicTo(x + r * (look - 0.12f), y + r * 0.28f, x + r * (look + 0.12f), y + r * 0.28f, x + r * (look + 0.22f), y + r * 0.5f);
        stroke(0xFF14181C, r * 0.09f);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Farbe mit Grau gemischt. */
    static int dull(int color) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | ((color >> shift & 0xFF) * 5 + 0x78 * 5) / 10;
        return out;
    }

    /** Eigene kleine Regenwolke und ein Pflaster fuer alle, die gerade nur verlieren. */
    void misery(Canvas c, float x, float y, float r, int dir, long now) {
        float drift = (float) Math.sin(now / 500.0) * r * 0.12f, cy = y - r * 1.45f;
        paint.setColor(0xFF6FB7E8);
        for (int i = 0; i < 3; i++) {
            float fall = (now / 6 + i * 37) % 100 / 100f;
            float dx = x + drift + (i - 1) * r * 0.42f;
            c.drawOval(dx - r * 0.05f, cy + r * (0.2f + fall * 0.8f), dx + r * 0.05f, cy + r * (0.38f + fall * 0.8f), paint);
        }
        paint.setColor(0xFF9AA7B2);
        c.drawCircle(x + drift - r * 0.42f, cy + r * 0.06f, r * 0.28f, paint);
        c.drawCircle(x + drift + r * 0.42f, cy + r * 0.06f, r * 0.26f, paint);
        c.drawCircle(x + drift, cy - r * 0.08f, r * 0.38f, paint);
        c.drawRoundRect(x + drift - r * 0.68f, cy + r * 0.02f, x + drift + r * 0.66f, cy + r * 0.32f, r * 0.15f, r * 0.15f, paint);
        if (dir == World.UP) return;
        stroke(0xFFF0CFA0, r * 0.17f);
        c.drawLine(x - r * 0.62f, y + r * 0.2f, x - r * 0.38f, y + r * 0.36f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Eigene Ausstattung der besonderen Figuren; die Farbe des Spielers bleibt erkennbar. */
    void outfit(Canvas c, int talent, float x, float y, float r, int dir, long now) {
        float look = dir == World.RIGHT ? 0.28f : dir == World.LEFT ? -0.28f : 0;
        if (talent == World.TINKERER) { // Tueftler: Schutzbrille auf der Stirn, Antenne, Werkzeuggurt
            stroke(0xFFC08A3E, r * 0.12f);
            c.drawLine(x, y - r * 0.75f, x, y - r * 1.3f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(now / 350 % 2 == 0 ? 0xFFFF4B33 : 0xFF7A2A20);
            c.drawCircle(x, y - r * 1.35f, r * 0.15f, paint);
            paint.setColor(0xFF6B4A26);
            c.drawRect(x - r * 0.84f, y - r * 0.62f, x + r * 0.84f, y - r * 0.46f, paint);
            c.drawRect(x - r * 0.84f, y + r * 0.3f, x + r * 0.84f, y + r * 0.46f, paint);
            paint.setColor(0xFFE0B458);
            c.drawRect(x - r * 0.12f + look * r, y + r * 0.27f, x + r * 0.12f + look * r, y + r * 0.49f, paint);
            for (int e = -1; e <= 1 && dir != World.UP; e += 2) {
                float ex = x + r * (e * 0.3f + look);
                paint.setColor(0xFFC08A3E);
                c.drawCircle(ex, y - r * 0.55f, r * 0.27f, paint);
                paint.setColor(0xFF7FE0D8);
                c.drawCircle(ex, y - r * 0.55f, r * 0.18f, paint);
            }
        } else if (talent == World.PHASER) { // Schimmerwesen: leuchtender Umriss und kreisende Funken
            float pulse = 0.5f + 0.5f * (float) Math.sin(now / 220.0);
            stroke(0x669FF3FF, r * (0.1f + 0.08f * pulse));
            c.drawRoundRect(x - r * 1.02f, y - r * 0.97f, x + r * 1.02f, y + r * 1.02f, r * 0.85f, r * 0.85f, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 3; i++) {
                double a = now / 420.0 + i * Math.PI * 2 / 3;
                paint.setColor(0xFFDFFBFF);
                c.drawCircle(x + (float) Math.cos(a) * r * 1.2f, y + (float) Math.sin(a) * r * 1.05f, r * (0.08f + 0.05f * pulse), paint);
            }
        } else if (talent == World.RUNNER) { // Laeufer: Stirnband mit flatternden Enden und Turnschuhe
            paint.setColor(0xFF2FB9A5);
            c.drawRect(x - r * 0.84f, y - r * 0.6f, x + r * 0.84f, y - r * 0.38f, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawRect(x - r * 0.84f, y - r * 0.52f, x + r * 0.84f, y - r * 0.46f, paint);
            float back = dir == World.RIGHT ? -1 : 1, wave = (float) Math.sin(now / 90.0) * r * 0.12f;
            stroke(0xFF2FB9A5, r * 0.13f);
            c.drawLine(x + back * r * 0.8f, y - r * 0.5f, x + back * r * 1.3f, y - r * 0.65f + wave, paint);
            c.drawLine(x + back * r * 0.8f, y - r * 0.48f, x + back * r * 1.25f, y - r * 0.3f - wave, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int e = -1; e <= 1; e += 2) {
                paint.setColor(0xFF2FB9A5);
                c.drawOval(x + e * r * 0.42f - r * 0.34f, y + r * 0.68f, x + e * r * 0.42f + r * 0.34f, y + r * 1.08f, paint);
                paint.setColor(0xFFFFFFFF);
                c.drawRect(x + e * r * 0.42f - r * 0.3f, y + r * 0.97f, x + e * r * 0.42f + r * 0.3f, y + r * 1.08f, paint);
            }
        } else if (talent == World.ARCHER) { // Waldlaeufer: Koecher mit drei bunten Pfeilen, Lederband, Feder
            float back = dir == World.RIGHT ? -1 : 1;
            for (int i = 0; i < 3; i++) {
                float fx = x + back * r * (0.75f + i * 0.2f), fy = y - r * (0.75f - i * 0.12f);
                stroke(0xFFE8D2A6, r * 0.07f);
                c.drawLine(x + back * r * 0.7f, y + r * 0.1f, fx, fy, paint);
                stroke(i == 0 ? 0xFFFFD45A : i == 1 ? 0xFFF08A3C : 0xFFD96AC0, r * 0.15f);
                c.drawLine(fx, fy, fx - back * r * 0.03f, fy + r * 0.16f, paint);
            }
            stroke(0xFF7A4B26, r * 0.34f);
            c.drawLine(x + back * r * 0.74f, y - r * 0.05f, x + back * r * 0.62f, y + r * 0.42f, paint);
            stroke(0xFF7A4B26, r * 0.13f);
            c.drawLine(x + back * r * 0.7f, y - r * 0.05f, x - back * r * 0.6f, y + r * 0.5f, paint);
            paint.setStyle(Paint.Style.FILL);
            c.drawRect(x - r * 0.84f, y - r * 0.6f, x + r * 0.84f, y - r * 0.42f, paint);
            paint.setColor(0xFFFFD45A);
            for (int i = -2; i <= 2; i++) c.drawCircle(x + i * r * 0.32f, y - r * 0.51f, r * 0.05f, paint);
            stroke(0xFFD96AC0, r * 0.17f);
            c.drawLine(x - back * r * 0.5f, y - r * 0.6f, x - back * r * 0.3f, y - r * 1.25f, paint);
            stroke(0xFFFFFFFF, r * 0.05f);
            c.drawLine(x - back * r * 0.5f, y - r * 0.6f, x - back * r * 0.33f, y - r * 1.15f, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (talent == World.SEEKER) { // Blechroboter: Helm mit Nieten, gruenes Sichtband, drehende Peilschuessel
            paint.setColor(0xFF7F93A3);
            c.drawRoundRect(x - r * 0.9f, y - r * 0.84f, x + r * 0.9f, y - r * 0.3f, r * 0.4f, r * 0.4f, paint);
            paint.setColor(0xFFB9C8D3);
            c.drawRoundRect(x - r * 0.9f, y - r * 0.84f, x + r * 0.9f, y - r * 0.5f, r * 0.34f, r * 0.34f, paint);
            c.drawRoundRect(x - r * 0.62f, y + r * 0.3f, x + r * 0.62f, y + r * 0.58f, r * 0.08f, r * 0.08f, paint);
            paint.setColor(0xFF4C5C69);
            for (int i = -1; i <= 1; i++) c.drawCircle(x + i * r * 0.4f, y + r * 0.44f, r * 0.07f, paint);
            for (int e = -1; e <= 1; e += 2) c.drawCircle(x + e * r * 0.72f, y - r * 0.44f, r * 0.07f, paint);
            if (dir != World.UP) { // Sichtband mit wanderndem Licht
                paint.setColor(0xFF1C2B2A);
                c.drawRoundRect(x - r * 0.72f + look * r * 0.4f, y - r * 0.42f, x + r * 0.72f + look * r * 0.4f, y + r * 0.2f, r * 0.2f, r * 0.2f, paint);
                float at = (float) Math.sin(now / 300.0) * r * 0.3f + look * r * 0.7f;
                paint.setColor(0xFF58F0A0);
                for (int e = -1; e <= 1; e += 2) c.drawOval(x + at + e * r * 0.2f - r * 0.11f, y - r * 0.24f, x + at + e * r * 0.2f + r * 0.11f, y, paint);
            }
            float turn = (float) Math.cos(now / 400.0);
            stroke(0xFF4C5C69, r * 0.1f);
            c.drawLine(x, y - r * 0.8f, x, y - r * 1.2f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFDCE6EC);
            c.drawOval(x - r * (0.12f + 0.3f * Math.abs(turn)), y - r * 1.5f, x + r * (0.12f + 0.3f * Math.abs(turn)), y - r * 1.0f, paint);
            paint.setColor(0xFFFF5F5F);
            c.drawCircle(x + turn * r * 0.2f, y - r * 1.25f, r * 0.09f, paint);
        }
    }

    /** Krone fuer den Sieger der letzten Runde. */
    void crown(Canvas c, float x, float y, float r) {
        float w = r * 0.6f, low = y - r * 0.68f, high = y - r * 1.4f;
        for (int i = 0; i < 2; i++) { // dunkler Rand, damit sie sich auch von Gelb abhebt
            float out = i == 0 ? r * 0.09f : 0;
            path.rewind();
            path.moveTo(x - w - out, low + out);
            path.lineTo(x - w * 1.15f - out, high + r * 0.12f - out);
            path.lineTo(x - w * 0.48f, low - r * 0.34f - out);
            path.lineTo(x, high - out * 1.6f);
            path.lineTo(x + w * 0.48f, low - r * 0.34f - out);
            path.lineTo(x + w * 1.15f + out, high + r * 0.12f - out);
            path.lineTo(x + w + out, low + out);
            path.close();
            paint.setColor(i == 0 ? 0xFF6E4A08 : 0xFFFFC928);
            c.drawPath(path, paint);
        }
        paint.setColor(0xFFE09A12);
        c.drawRect(x - w, low - r * 0.16f, x + w, low, paint);
        for (int i = -1; i <= 1; i++) {
            paint.setColor(i == 0 ? 0xFFE2403A : 0xFF3FA7F0);
            c.drawCircle(x + i * w * 0.6f, low - r * 0.08f, r * 0.085f, paint);
        }
    }

    /** Ausgeschiedene schweben als Gespenst in ihrer Farbe weiter. */
    void spirit(Canvas c, int slot, float x, float y, float r, int dir, int alpha) {
        int layer = c.saveLayerAlpha(x - r * 1.5f, y - r * 1.5f, x + r * 1.5f, y + r * 1.5f, alpha);
        for (int i = 0; i < 2; i++) { // heller Rand, darin die Farbe des Spielers
            float s = r * (i == 0 ? 1 : 0.82f);
            path.rewind();
            path.moveTo(x - s * 0.8f, y + s);
            path.lineTo(x - s * 0.8f, y - s * 0.1f);
            path.cubicTo(x - s * 0.8f, y - s * 1.25f, x + s * 0.8f, y - s * 1.25f, x + s * 0.8f, y - s * 0.1f);
            path.lineTo(x + s * 0.8f, y + s);
            path.lineTo(x + s * 0.4f, y + s * 0.65f);
            path.lineTo(x, y + s);
            path.lineTo(x - s * 0.4f, y + s * 0.65f);
            path.close();
            paint.setColor(i == 0 ? 0xFFFFFFFF : COLORS[slot]);
            c.drawPath(path, paint);
        }
        float look = dir == World.RIGHT ? 0.18f : dir == World.LEFT ? -0.18f : 0, up = dir == World.UP ? 0.15f : 0;
        paint.setColor(0xFF14181C);
        for (int e = -1; e <= 1; e += 2)
            c.drawOval(x + r * (e * 0.27f + look - 0.12f), y - r * (0.4f + up), x + r * (e * 0.27f + look + 0.12f), y - r * (0.02f + up), paint);
        c.restoreToCount(layer);
    }
}
