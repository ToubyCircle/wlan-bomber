package de.wlanbomber;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** Leiste am unteren Rand nach jeder Runde: was als Naechstes kommt und die Auswahl der Startitems, in allen Spielen gleich. */
@SuppressLint("ViewConstructor")
final class Picker extends View {
    /** Hoehe der Leiste mit Abstand zum Rand. */
    static final int HEIGHT = 108;
    private static final int GAP = 52, BOX = 25;
    private final Session session;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private GuideArt art;
    private Session.View shown;
    private String described = "";

    Picker(Context c, Session session) {
        super(c);
        this.session = session;
        dp = getResources().getDisplayMetrics().density;
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** Gibt es gerade etwas zu waehlen oder anzukuendigen? */
    static boolean needed(Session.View v) { return v != null && v.world.phase == Game.END && v.absent == null && (v.world.party || v.world.picking() || v.world.picks(v.slot) > 0); }

    /** Name eines Startitems, wie auf der Erklaerseite. */
    static String title(int game, int kind) {
        for (GuideArt.Entry e : GuideArt.ENTRIES[game]) if (e.kind == kind) return e.title;
        return "";
    }

    /** Womit dieser Mitspieler ins Spiel startet, leer ohne Startitem. */
    static String titles(int game, Game.Seat p) {
        String a = p.gift == 0 ? "" : title(game, p.gift), b = p.gift2 == 0 ? "" : title(game, p.gift2);
        return a.isEmpty() || b.isEmpty() ? a + b : a + " und " + b;
    }

    /** Ueberschrift vor dem Start: im Partymodus zaehlen alle Spiele gemeinsam. */
    static String heading(Game g, String alone) { return g.party ? "Party, Spiel " + g.round + ": " + GuideArt.TITLES[g.kind()] : alone + " " + g.round; }

    void update(Session.View v) {
        boolean on = needed(v);
        setVisibility(on ? VISIBLE : GONE);
        if (!on || v == shown) return;
        shown = v;
        String s = head(v.world) + message(v);
        if (!s.equals(described)) setContentDescription(described = s);
        invalidate();
    }

    private static String head(Game g) { return g.party ? "Als Nächstes: " + GuideArt.TITLES[g.next] + ". " : ""; }

    private static String message(Session.View v) {
        Game g = v.world;
        int picks = g.picks(v.slot);
        String left = " (" + (g.timer + Game.RATE - 1) / Game.RATE + ")";
        if (picks == 0) return g.picking() ? "Jemand sucht sich noch ein Startitem aus" + left : "Gleich geht es weiter";
        Game.Seat me = g.figure(v.slot);
        if (me.gift != 0 && (picks == 1 || me.gift2 != 0)) return "Du startest mit: " + titles(g.next, me);
        String what = g.next == Game.ARENA ? "einen Spezialpfeil" : picks > 1 ? "zwei Startitems" : "ein Startitem";
        return me.gift != 0 ? "Noch ein Startitem" + left : (!g.counts() ? "Du hast noch etwas zugut: Such dir " : me.gloomy() ? me.losses + "-mal in Folge verloren: Such dir " : "Gewonnen! Such dir ") + what + " aus" + left;
    }

    private float x(int i, int many) { return getWidth() / 2f + (i - (many - 1) / 2f) * Math.min(GAP * dp, (getWidth() - 40 * dp) / many); }

    private float y() { return getHeight() - 42 * dp; }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        Session.View v = session.view;
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN || !needed(v) || v.world.picks(v.slot) == 0) return false;
        int many = Game.offer(v.world.next).length;
        for (int i = 0; i < many; i++)
            if (Math.abs(e.getX() - x(i, many)) < GAP * dp / 2 && Math.abs(e.getY() - y()) < 32 * dp) {
                session.choose(i + 1);
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                return true;
            }
        return false;
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        Session.View v = session.view;
        if (!needed(v)) return;
        Game g = v.world;
        boolean choosing = g.picks(v.slot) > 0;
        int[] offer = Game.offer(g.next);
        String s = head(g) + message(v);
        text.setTextSize(15 * dp);
        float wide = text.measureText(s), most = getWidth() - 40 * dp;
        if (wide > most) text.setTextSize(15 * dp * most / wide);
        float half = Math.max(Math.min(wide, most), choosing ? offer.length * GAP * dp : 0) / 2 + 14 * dp, low = getHeight() - 8 * dp, top = low - (choosing ? HEIGHT - 12 : 36) * dp;
        paint.setColor(0xF014181C);
        c.drawRoundRect(getWidth() / 2f - half, top, getWidth() / 2f + half, low, 12 * dp, 12 * dp, paint);
        text.setColor(0xFFE8EDF1);
        c.drawText(s, getWidth() / 2f, top + 23 * dp, text);
        if (!choosing) return;
        if (art == null) art = new GuideArt(getContext(), true, 100);
        Game.Seat me = g.figure(v.slot);
        for (int i = 0; i < offer.length; i++) {
            boolean on = offer[i] == me.gift || offer[i] == me.gift2;
            paint.setColor(on ? 0xFFF2A33A : 0xFF2B3640);
            c.drawRoundRect(x(i, offer.length) - BOX * dp, y() - BOX * dp, x(i, offer.length) + BOX * dp, y() + BOX * dp, 11 * dp, 11 * dp, paint);
            art.icon(c, g.next, offer[i], x(i, offer.length), y(), (g.next == Game.RACE ? 17 : 21) * dp);
        }
    }
}
