package de.wlanbomber;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Zeichnet Steuerkreuz und Joystick, im Spiel und in der Vorschau der Einstellungen gleich gross. */
final class Controls {
    static final int MIN = 60, MAX = 150;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;

    Controls(float dp) { this.dp = dp; }

    float radius(boolean pad, float size) { return (pad ? 64 : 42) * dp * size; }

    void drawPad(Canvas c, float x, float y, float r, int direction) { drawPad(c, x, y, r, direction, true); }

    void drawPad(Canvas c, float x, float y, float r, int direction, boolean up) {
        paint.setColor(0x1CFFFFFF);
        c.drawCircle(x, y, r, paint);
        float arm = r * 0.27f;
        for (int d = World.UP; d <= World.LEFT; d++) {
            if (d == World.UP && !up) continue;
            float dx = World.DX[d], dy = World.DY[d];
            boolean on = d == direction;
            paint.setColor(on ? 0xFFF2A33A : 0x33FFFFFF);
            float x1 = x + dx * r * 0.27f, y1 = y + dy * r * 0.27f, x2 = x + dx * r * 0.94f, y2 = y + dy * r * 0.94f;
            float wx = dy != 0 ? arm : 0, wy = dx != 0 ? arm : 0;
            c.drawRoundRect(Math.min(x1, x2) - wx, Math.min(y1, y2) - wy, Math.max(x1, x2) + wx, Math.max(y1, y2) + wy, 8 * dp, 8 * dp, paint);
            path.rewind();
            path.moveTo(x + dx * r * 0.8f, y + dy * r * 0.8f);
            path.lineTo(x + dx * r * 0.55f + dy * r * 0.15f, y + dy * r * 0.55f + dx * r * 0.15f);
            path.lineTo(x + dx * r * 0.55f - dy * r * 0.15f, y + dy * r * 0.55f - dx * r * 0.15f);
            path.close();
            paint.setColor(on ? 0xFF14181C : 0xCCFFFFFF);
            c.drawPath(path, paint);
        }
    }

    /** dx und dy: wohin der Daumen den Knueppel gezogen hat. */
    void drawStick(Canvas c, float x, float y, float size, float dx, float dy) {
        paint.setColor(0x22FFFFFF);
        c.drawCircle(x, y, radius(false, size), paint);
        paint.setColor(0x66FFFFFF);
        c.drawCircle(x + dx, y + dy, 19 * dp * size, paint);
    }
}
