package de.wlanbomber;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

/** Hintergrund einer Spieltaste: Bild aus dem Spiel, Streifen fuer den Namen und oben rechts die Spielerzahl. Party zeigt alle Spiele nebeneinander. */
final class Tile extends Drawable {
    private static final int[] PICTURES = {R.drawable.vorschau_bomben, R.drawable.vorschau_kart, R.drawable.vorschau_bogen, R.drawable.vorschau_flug, R.drawable.vorschau_schatz, R.drawable.vorschau_kanone, R.drawable.vorschau_see, R.drawable.vorschau_malen};
    private static final int ACCENT = 0xFFF2A33A, PINK = 0xFFD9489B, VIOLET = 0xFF7B4FE0;
    private final int kind;
    private final float dp;
    private final Bitmap[] pictures;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private final Path path = new Path();
    private final Matrix matrix = new Matrix();
    private boolean on;
    private int players, out;

    /** Alle Bilder, einmal geladen fuer alle Tasten. */
    static Bitmap[] load(Resources r) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        Bitmap[] out = new Bitmap[PICTURES.length];
        for (int i = 0; i < out.length; i++) out[i] = BitmapFactory.decodeResource(r, PICTURES[i], o);
        return out;
    }

    Tile(int kind, Bitmap[] pictures, float dp) {
        this.kind = kind;
        this.pictures = pictures;
        this.dp = dp;
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    /** out: Spiele, die in der Party fehlen, je ein Bit; so eine Taste wird dunkel, und im Bild der Party fehlt ihr Streifen. */
    void show(boolean on, int players, int out) {
        if (this.on == on && this.players == players && this.out == out) return;
        this.out = out;
        this.on = on;
        this.players = players;
        invalidateSelf();
    }

    /** Bild fuellt das Feld; was nicht passt, faellt eher unten weg, wo ohnehin der Name steht. */
    private void picture(Canvas c, Bitmap b, float left, float right) {
        float w = right - left, h = box.height(), scale = Math.max(w / b.getWidth(), h / b.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate(left + (w - b.getWidth() * scale) / 2, box.top + (h - b.getHeight() * scale) * 0.35f);
        BitmapShader shader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(matrix);
        paint.setShader(shader);
        paint.setColor(0xFFFFFFFF);
        c.drawRoundRect(box, 12 * dp, 12 * dp, paint);
        paint.setShader(null);
    }

    @Override public void draw(Canvas c) {
        box.set(getBounds());
        box.inset(1.5f * dp, 1.5f * dp);
        paint.setStyle(Paint.Style.FILL);
        float w = box.width(), h = box.height();
        if (kind < pictures.length) {
            picture(c, pictures[kind], box.left, box.right);
            boolean off = (out >> kind & 1) != 0;
            if (!on) {
                paint.setColor(off ? 0xB814181C : 0x2414181C);
                c.drawRoundRect(box, 12 * dp, 12 * dp, paint);
            }
            paint.setShader(new LinearGradient(0, box.bottom - 27 * dp, 0, box.bottom - 14 * dp, 0x0014181C, 0xE614181C, Shader.TileMode.CLAMP));
            paint.setColor(0xFFFFFFFF);
            c.drawRoundRect(box, 12 * dp, 12 * dp, paint);
            paint.setShader(null);
        } else {
            int n = 0;
            int[] in = new int[pictures.length];
            for (int i = 0; i < in.length; i++) if ((out >> i & 1) == 0) in[n++] = i;
            float part = w / n, lean = h * 0.2f;
            for (int i = 0; i < n; i++) { // schraege Streifen
                float l = box.left + i * part, r = l + part;
                path.rewind();
                path.moveTo(i == 0 ? l - lean : l + lean, box.top - dp);
                path.lineTo(i == n - 1 ? r + lean : r + lean, box.top - dp);
                path.lineTo(i == n - 1 ? r + lean : r - lean, box.bottom + dp);
                path.lineTo(l - lean, box.bottom + dp);
                path.close();
                c.save();
                c.clipPath(path);
                picture(c, pictures[in[i]], l - lean, r + lean);
                c.restore();
            }
            int alpha = on ? 0x7C000000 : 0xAA000000;
            paint.setShader(new LinearGradient(box.left, 0, box.right, 0, alpha | PINK & 0xFFFFFF, alpha | VIOLET & 0xFFFFFF, Shader.TileMode.CLAMP));
            paint.setColor(0xFFFFFFFF);
            c.drawRoundRect(box, 12 * dp, 12 * dp, paint);
            paint.setShader(null);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth((on ? 3 : 1.5f) * dp);
        paint.setColor(kind == Game.PARTY ? on ? 0xFFFFFFFF : PINK : on ? ACCENT : 0xFF4A5661);
        c.drawRoundRect(box, 12 * dp, 12 * dp, paint);
        paint.setStyle(Paint.Style.FILL);
        if (players == 0) return; // Party: Es gelten die Zahlen der einzelnen Spiele; Malpost: so viele, wie da sind
        // Schildchen: Maennchen und Zahl
        float right = box.right - 5 * dp, top = box.top + 5 * dp, x = right - 24 * dp;
        paint.setColor(0xD014181C);
        c.drawRoundRect(right - 31 * dp, top, right, top + 17 * dp, 8.5f * dp, 8.5f * dp, paint);
        paint.setColor(on ? ACCENT : 0xFFE8EDF1);
        c.drawCircle(x, top + 5.6f * dp, 2.8f * dp, paint);
        c.drawArc(x - 5 * dp, top + 9 * dp, x + 5 * dp, top + 19 * dp, 180, 180, true, paint);
        paint.setTextSize(12.5f * dp);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(String.valueOf(players), right - 10.5f * dp, top + 13 * dp, paint);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
