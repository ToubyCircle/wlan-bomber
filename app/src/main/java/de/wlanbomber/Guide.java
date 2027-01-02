package de.wlanbomber;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Erklaerseiten: je Spiel ein Bild mit den Bedienelementen und darunter alles, was es gibt. */
final class Guide {
    private static final int TEXT = 0xFFE8EDF1, DIM = 0xFF9AA7B2, ACCENT = 0xFFF2A33A, PANEL = 0xFF222B33;

    /** Wie GuideArt.TITLES, mit Artikel. */
    private static final String[] NAMES = {"das Spiel „Bomben“", "das Kart-Rennen", "der Bogenkampf", "der Luftkampf", "die Schatzinsel", "das Kanonen-Duell", "die Seeschlacht", "die Malpost", "die Party"};

    /** Kurz, damit alle nebeneinander passen. */
    private static final String[] TABS = {"Bomben", "Kart", "Bogen", "Flug", "Schatz", "Kanonen", "See", "Malpost", "Party"};

    private final Activity activity;
    private final float dp;
    private final Dialog dialog;
    private GuideArt art;
    private final LinearLayout page;
    private final ScrollView scroll;
    private final Button[] tabs = new Button[GuideArt.TITLES.length];
    private int shown = -1, variant;
    /** Je Spiel der Modus, mit dem die Seite aufgeht: der eingestellte oder gerade gespielte. */
    private final long sizes;

    static void show(Activity a, int kind, long sizes) { new Guide(a, sizes).open(kind, GuideArt.mode(kind, sizes)); }

    private Guide(Activity a, long sizes) {
        activity = a;
        this.sizes = sizes;
        dp = a.getResources().getDisplayMetrics().density;
        dialog = new Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        LinearLayout all = new LinearLayout(a);
        all.setOrientation(LinearLayout.VERTICAL);
        all.setBackgroundColor(0xFF14181C);
        LinearLayout bar = new LinearLayout(a);
        bar.setPadding(px(40), px(8), px(40), px(6));
        for (int i = 0; i < tabs.length; i++) {
            int kind = i;
            tabs[i] = button(TABS[i]);
            tabs[i].setContentDescription(GuideArt.TITLES[i]);
            tabs[i].setOnClickListener(v -> open(kind, kind == shown ? variant : GuideArt.mode(kind, sizes)));
            bar.addView(tabs[i], share(i > 0 ? 8 : 0));
        }
        Button close = button("Schließen");
        close.setOnClickListener(v -> dialog.dismiss());
        bar.addView(close, share(24));
        all.addView(bar);
        page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(px(40), px(6), px(40), px(20));
        scroll = new ScrollView(a);
        scroll.addView(page);
        all.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(all);
        Window w = dialog.getWindow();
        if (w != null) w.setLayout(-1, -1);
    }

    private void open(int kind, int mode) {
        if (!dialog.isShowing()) dialog.show();
        if (kind == shown && mode == variant) return;
        shown = kind;
        variant = mode;
        GuideArt fresh = art = new GuideArt(activity, Net.pad(activity), 100);
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setTextColor(i == kind ? ACCENT : TEXT);
            tabs[i].setSelected(i == kind);
        }
        page.removeAllViews();
        scroll.scrollTo(0, 0);
        page.addView(label("So geht " + NAMES[kind], 22, ACCENT));
        String[] modes = GuideArt.MODES[kind];
        if (modes.length > 0) {
            LinearLayout row = new LinearLayout(activity);
            for (int i = 0; i < modes.length; i++) {
                int other = i;
                Button b = button(modes[i]);
                b.setTextColor(i == mode ? 0xFF14181C : TEXT);
                if (i == mode) ((GradientDrawable) b.getBackground()).setColor(ACCENT);
                b.setSelected(i == mode);
                b.setContentDescription("Modus " + modes[i]);
                b.setOnClickListener(v -> open(kind, other));
                row.addView(b, share(i > 0 ? 8 : 0));
            }
            page.addView(row, below(8));
        }
        page.addView(label(GuideArt.aim(kind, mode), 15, TEXT), below(modes.length > 0 ? 8 : 4));
        if (kind != Game.PARTY) picture(kind, mode, fresh);
        page.addView(label(kind == Game.PARTY ? "Was mitwandert" : "Was es alles gibt", 18, ACCENT), below(18));
        LinearLayout[] sides = columns(4);
        int n = 0;
        for (GuideArt.Entry e : GuideArt.ENTRIES[kind]) if ((e.modes >> mode & 1) != 0) sides[n++ % 2].addView(row(kind, e), below(8));
    }

    /** Szene mit Nummern und was sie bedeuten. */
    private void picture(int kind, int mode, GuideArt fresh) {
        ImageView picture = new ImageView(activity);
        picture.setAdjustViewBounds(true);
        picture.setContentDescription("Spielszene mit nummerierten Bedienelementen");
        // Szene so gross wie der Bildschirm malen, damit alles liegt wie im Spiel
        int w = activity.getResources().getDisplayMetrics().widthPixels, h = activity.getResources().getDisplayMetrics().heightPixels;
        int wide = Math.max(w, h), tall = Math.min(w, h);
        picture.setMinimumHeight(px(120));
        page.addView(picture, below(10));
        new Thread(() -> {
            fresh.prepare(kind); // die Rennstrecke braucht einen Moment
            activity.runOnUiThread(() -> {
                if (shown != kind || variant != mode || !dialog.isShowing()) return;
                float scale = Math.min(1, 1400f / wide);
                Bitmap b = Bitmap.createBitmap(Math.round(wide * scale), Math.round(tall * scale), Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                c.scale(scale, scale);
                fresh.scene(c, kind, mode, wide, tall);
                picture.setImageBitmap(b);
            });
        }, "erklaerbild").start();
        String[] legend = GuideArt.legend(kind, mode);
        LinearLayout[] sides = columns(12);
        for (int i = 0; i < legend.length; i++) {
            TextView t = label(i + 1 + "  " + legend[i], 15, TEXT);
            sides[i < (legend.length + 1) / 2 ? 0 : 1].addView(t, below(5));
        }
    }

    /** Zwei Spalten nebeneinander, im Querformat gut lesbar. */
    private LinearLayout[] columns(int top) {
        LinearLayout both = new LinearLayout(activity);
        LinearLayout[] out = new LinearLayout[2];
        for (int i = 0; i < 2; i++) {
            out[i] = new LinearLayout(activity);
            out[i].setOrientation(LinearLayout.VERTICAL);
            both.addView(out[i], share(i > 0 ? 12 : 0));
        }
        page.addView(both, below(top));
        return out;
    }

    private View row(int kind, GuideArt.Entry e) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(10), px(8), px(12), px(8));
        GradientDrawable back = new GradientDrawable();
        back.setColor(PANEL);
        back.setCornerRadius(12 * dp);
        row.setBackground(back);
        row.addView(new Icon(activity, art, kind, e.kind), new LinearLayout.LayoutParams(px(52), px(52)));
        LinearLayout words = new LinearLayout(activity);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(label(e.title, 16, TEXT));
        words.addView(label(e.text, 14, DIM));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin = px(12);
        row.addView(words, p);
        return row;
    }

    @SuppressLint("ViewConstructor")
    private static final class Icon extends View {
        private final GuideArt art;
        private final int page, kind;
        Icon(Activity a, GuideArt art, int page, int kind) {
            super(a);
            this.art = art;
            this.page = page;
            this.kind = kind;
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            art.icon(c, page, kind, getWidth() / 2f, getHeight() / 2f, getWidth() * 0.44f);
        }
    }

    private int px(float d) { return Math.round(d * dp); }

    private LinearLayout.LayoutParams below(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = px(top);
        return p;
    }

    private LinearLayout.LayoutParams share(int left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin = px(left);
        return p;
    }

    private TextView label(String s, int size, int color) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private Button button(String s) {
        Button b = new Button(activity);
        b.setText(s);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setTextSize(14);
        b.setTextColor(TEXT);
        b.setStateListAnimator(null);
        b.setPadding(px(4), 0, px(4), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xFF2B3640);
        shape.setCornerRadius(12 * dp);
        b.setBackground(shape);
        return b;
    }
}
