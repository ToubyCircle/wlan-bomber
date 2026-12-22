package de.wlanbomber;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Uebersicht: wer da ist und eine Taste zum Starten. */
final class Lobby {
    private static final int TEXT = 0xFFE8EDF1, DIM = 0xFF9AA7B2, ACCENT = 0xFFF2A33A;
    final LinearLayout view;
    private final MainActivity activity;
    private final float dp;
    private final TextView hint, players;
    private final Button start, allow;

    Lobby(MainActivity a) {
        activity = a;
        dp = a.getResources().getDisplayMetrics().density;
        view = new LinearLayout(a);
        view.setBackgroundColor(0xFF14181C);
        view.setGravity(Gravity.CENTER);
        view.setPadding(px(48), px(16), px(48), px(16));

        LinearLayout one = column(a), two = column(a);
        ScrollView scroll = new ScrollView(a); // bei grosser Schrift
        scroll.setFillViewport(true);
        scroll.addView(one);
        view.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1));
        view.addView(two, new LinearLayout.LayoutParams(0, -1, 1));

        TextView title = label(a, 30, ACCENT);
        title.setText("WLAN-Bomber");
        one.addView(title);
        TextView help = label(a, 15, DIM);
        help.setText("Spreng dir einen Weg frei und bleib als Letzter übrig.\n\nLinks ziehen: laufen\nRechts tippen: Bombe legen\n\n"
                + "In Kisten stecken Verbesserungen: mehr Bomben, Reichweite und Tempo, Schild, Fernzünder, Geist, Platztausch, Kick und Verwirrung.");
        help.setPadding(0, px(8), px(24), 0);
        one.addView(help);
        TextView diagnosis = label(a, 14, DIM);
        diagnosis.setText("Diagnose");
        diagnosis.setPadding(0, px(14), px(24), px(14));
        diagnosis.setOnClickListener(v -> a.showDiagnosis());
        one.addView(diagnosis);

        players = label(a, 17, TEXT);
        players.setLineSpacing(0, 1.25f);
        two.addView(players);
        start = button(a, ACCENT, 0xFF14181C);
        start.setOnClickListener(v -> a.startPressed());
        two.addView(start, margins(18));
        hint = label(a, 14, DIM);
        two.addView(hint, margins(12));
        allow = button(a, 0xFF2B3640, TEXT);
        allow.setText("Berechtigungen erlauben");
        allow.setOnClickListener(v -> a.askPermissions());
        two.addView(allow, margins(8));
    }

    private int px(float d) { return Math.round(d * dp); }

    private static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams margins(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = px(top);
        return p;
    }

    private static TextView label(Context c, int size, int color) {
        TextView t = new TextView(c);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private Button button(Context c, int color, int textColor) {
        Button b = new Button(c);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(textColor);
        b.setMinHeight(px(54));
        b.setStateListAnimator(null);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(12 * dp);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), shape, null));
        return b;
    }

    Button menuButton() {
        Button b = button(activity, 0xFF2B3640, TEXT);
        b.setText("Menü");
        b.setTextSize(15);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(0, 0, 0, 0);
        b.setFocusable(false); // Pfeiltasten gehoeren der Figur
        return b;
    }

    private static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }

    void update(Net net, boolean permitted) {
        Session session = net.session;
        List<Mesh.Node> nodes = net.mesh.all();
        nodes.sort((a, b) -> a.name.equals(b.name) ? Integer.compare(a.id, b.id) : a.name.compareTo(b.name));
        StringBuilder s = new StringBuilder("Hier sind:\n• ").append(net.mesh.name).append(" (du)");
        boolean running = false;
        for (Mesh.Node n : nodes) {
            s.append("\n• ").append(n.name).append(" (").append(net.way(n)).append(n.game != 0 ? ", spielt" : n.joined() ? "" : ", pausiert").append(')');
            running |= n.game != 0;
        }
        set(players, s.toString());
        // Wer das Spiel verlassen hat, ist wieder bereit, sobald es vorbei ist
        if (!session.isJoined() && !running && !nodes.isEmpty()) session.setJoined(true);
        int ready = session.ready();
        boolean in = session.isJoined(), can = !in || ready >= 2;
        set(start, !in ? "Wieder mitspielen" : ready >= 2 ? "Spiel starten" : running ? "Spiel läuft, verbinde …" : "Suche Mitspieler …");
        start.setEnabled(can);
        start.setAlpha(can ? 1 : 0.5f);
        String h = net.hint();
        set(hint, !session.notice.isEmpty() ? session.notice : h != null ? h : !permitted ? "Ohne Berechtigungen klappt es nur im selben WLAN."
                : ready > World.SLOTS ? "Vier können spielen, die anderen schauen zu."
                : nodes.isEmpty() ? "Öffne die App auf den anderen Geräten. Sie finden sich von selbst, mit und ohne WLAN." : "");
        hint.setVisibility(hint.getText().length() == 0 ? View.GONE : View.VISIBLE);
        allow.setVisibility(permitted ? View.GONE : View.VISIBLE);
    }
}
