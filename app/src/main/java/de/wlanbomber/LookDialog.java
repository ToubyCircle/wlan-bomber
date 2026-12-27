package de.wlanbomber;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Auswahl von Kopf und Farben; die Farben werden in der Reihenfolge ihrer Prioritaet angetippt. Jede Aenderung gilt sofort. */
final class LookDialog {
    private static final int ACCENT = 0xFFF2A33A;

    /** Ein Feld mit einem Kopf oder einer Farbe. */
    @SuppressLint("ViewConstructor")
    static final class Field extends View {
        private final Figures figures = new Figures();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float dp;
        private final int color; // -1: zeigt eine Figur
        private int look, rank = -1;
        private boolean on;

        Field(Activity a, int color) {
            super(a);
            this.color = color;
            dp = a.getResources().getDisplayMetrics().density;
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
        }

        void show(int look, int rank, boolean on) {
            this.look = look;
            this.rank = rank;
            this.on = on;
            setSelected(on);
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(x, y);
            if (color < 0) {
                paint.setColor(on ? 0xFF4A3A20 : 0xFF2B3640);
                c.drawRoundRect(dp, dp, getWidth() - dp, getHeight() - dp, 10 * dp, 10 * dp, paint);
                if (on) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2 * dp);
                    paint.setColor(ACCENT);
                    c.drawRoundRect(2 * dp, 2 * dp, getWidth() - 2 * dp, getHeight() - 2 * dp, 9 * dp, 9 * dp, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                figures.portrait(c, look, x, y + r * 0.2f, r * 0.5f);
                return;
            }
            paint.setColor(rank >= 0 ? 0xFFFFFFFF : 0xFF39434D);
            c.drawCircle(x, y, r * 0.92f, paint);
            paint.setColor(Figures.PALETTE[color]);
            c.drawCircle(x, y, r * 0.8f, paint);
            if (rank < 0) return;
            paint.setColor(0xFF14181C);
            paint.setTextSize(r * 0.95f);
            c.drawText(String.valueOf(rank + 1), x, y + r * 0.34f, paint);
        }
    }

    private LookDialog() {}

    /** Figur nach eigenem Wunsch, solange ihn niemand anders hat. */
    static int favourite(int wish) {
        int color = Math.max(0, Looks.ranked(wish, 0)), head = Looks.wishedHead(wish);
        return Looks.look(color, head < 0 ? color % Game.SLOTS : head);
    }

    static void show(Activity a, IntConsumer changed) {
        float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Math.round(18 * dp), Math.round(12 * dp), Math.round(18 * dp), 0);
        int[] wish = {Net.look(a)};
        Field[] heads = new Field[Looks.HEADS], colors = new Field[Looks.COLORS];
        TextView order = text(a, 14, 0xFF9AA7B2);
        Runnable fill = () -> {
            int look = favourite(wish[0]);
            for (int h = 0; h < heads.length; h++) {
                boolean on = Looks.wishedHead(wish[0]) == h;
                heads[h].show(Looks.look(Looks.color(look), h), -1, on);
                heads[h].setContentDescription("Kopf " + Looks.HEAD_NAMES[h] + (on ? ", gewählt" : ""));
            }
            List<String> names = new ArrayList<>();
            for (int r = 0; Looks.ranked(wish[0], r) >= 0; r++) names.add(Looks.COLOR_NAMES[Looks.ranked(wish[0], r)]);
            for (int i = 0; i < colors.length; i++) {
                int rank = Looks.rank(wish[0], i);
                colors[i].show(0, rank, rank >= 0);
                colors[i].setContentDescription("Farbe " + Looks.COLOR_NAMES[i] + (rank < 0 ? "" : ", Priorität " + (rank + 1)));
            }
            order.setText(names.isEmpty() ? "Tippe deine Lieblingsfarbe zuerst an, dann die zweitliebste und so weiter. Noch einmal tippen nimmt eine Farbe heraus."
                    : "Deine Priorität: " + String.join(", ", names) + ". Hat jemand, der vor dir online war, deine Farbe schon, bekommst du die nächste.");
        };
        page.addView(title(a, "Kopf"));
        grid(a, page, heads, 6, 50, -1, h -> {
            wish[0] = Looks.withHead(wish[0], h);
            fill.run();
            changed.accept(wish[0]);
        });
        TextView second = title(a, "Farben nach Priorität");
        second.setPadding(0, Math.round(10 * dp), 0, 0);
        page.addView(second);
        grid(a, page, colors, colors.length, 44, 0, i -> {
            wish[0] = Looks.toggle(wish[0], i);
            fill.run();
            changed.accept(wish[0]);
        });
        order.setPadding(0, Math.round(6 * dp), 0, 0);
        page.addView(order);
        fill.run();
        ScrollView scroll = new ScrollView(a);
        scroll.addView(page);
        AlertDialog d = new AlertDialog.Builder(a).setView(scroll).setPositiveButton("Fertig", null).create();
        d.show();
        if (d.getWindow() != null) {
            GradientDrawable back = new GradientDrawable();
            back.setColor(0xFF1D242B);
            back.setCornerRadius(16 * dp);
            d.getWindow().setBackgroundDrawable(back);
        }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ACCENT);
    }

    /** Felder in Zeilen; first unter 0 steht fuer Koepfe. */
    private static void grid(Activity a, LinearLayout page, Field[] fields, int perRow, int height, int first, IntConsumer tapped) {
        float dp = a.getResources().getDisplayMetrics().density;
        LinearLayout row = null;
        for (int i = 0; i < fields.length; i++) {
            int number = i;
            if (i % perRow == 0) {
                row = new LinearLayout(a);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
                p.topMargin = Math.round(6 * dp);
                page.addView(row, p);
            }
            Field f = fields[i] = new Field(a, first < 0 ? -1 : i);
            f.setFocusable(true);
            f.setOnClickListener(v -> tapped.accept(number));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Math.round(height * dp), 1);
            if (i % perRow > 0) p.leftMargin = Math.round(4 * dp);
            row.addView(f, p);
        }
    }

    private static TextView title(Activity a, String s) {
        TextView t = text(a, 17, 0xFFE8EDF1);
        t.setText(s);
        t.setGravity(Gravity.START);
        return t;
    }

    private static TextView text(Activity a, int size, int color) {
        TextView t = new TextView(a);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }
}
