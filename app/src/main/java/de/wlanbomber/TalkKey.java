package de.wlanbomber;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Toast;

/** Sprechtaste mit Mikrofon: gedrueckt halten zum Sprechen. Im Menue und in jedem Spiel zu sehen. */
final class TalkKey extends View {
    private final MainActivity activity;
    private final Voice voice;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean holding, felt, heard;
    private int look = -1;
    /** Laeuft, bis das Mikrofon offen ist. */
    private final Runnable waiting = new Runnable() {
        @Override public void run() {
            update();
            if (holding && !felt && voice.wanted()) postDelayed(this, 20);
        }
    };

    TalkKey(MainActivity a, Voice voice) {
        super(a);
        activity = a;
        this.voice = voice;
        setFocusable(false); // Pfeiltasten gehoeren der Figur
        setClickable(true);
        setContentDescription("Sprechen");
        // Fuer Vorleseprogramme, die nicht halten koennen: antippen zum Sprechen, noch einmal zum Aufhoeren
        setOnClickListener(v -> {
            if (voice.wanted()) voice.talk(false);
            else if (activity.mayTalk()) voice.talk(true);
        });
    }

    @SuppressLint("ClickableViewAccessibility") // siehe OnClickListener
    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && activity.mayTalk()) {
            holding = true;
            felt = false;
            removeCallbacks(waiting);
            voice.talk(true);
            postDelayed(waiting, 20);
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (holding && e.getEventTime() - e.getDownTime() < 250) Toast.makeText(activity, "Zum Sprechen gedrückt halten", Toast.LENGTH_SHORT).show();
            else if (holding && voice.failed()) Toast.makeText(activity, "Das Mikrofon ist gerade belegt", Toast.LENGTH_SHORT).show();
            release();
        }
        update();
        return true;
    }

    void release() {
        if (holding || voice.wanted()) voice.talk(false);
        holding = false;
    }

    /** Oft aufrufen; heard: Spricht gerade jemand anders? */
    void update(boolean heard) {
        this.heard = heard;
        update();
    }

    private void update() {
        if (voice.open() && holding && !felt) { // ab jetzt geht kein Wort mehr verloren
            felt = true;
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
        int now = voice.open() && voice.wanted() ? 3 : voice.wanted() ? 2 : heard ? 1 : 0;
        if (now == look) return;
        look = now;
        setContentDescription(now == 3 ? "Sprechen, Mikrofon offen" : "Sprechen");
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(x, y);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(look == 3 ? 0xFFE2403A : look == 2 ? 0xFFF2A33A : 0xD02B3640);
        c.drawCircle(x, y, r * 0.94f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(r * 0.09f);
        paint.setColor(look == 1 ? 0xFF7ED36B : look >= 2 ? 0xFFFFFFFF : 0x809AA7B2);
        c.drawCircle(x, y, r * 0.89f, paint);
        int ink = look == 1 ? 0xFF7ED36B : 0xFFFFFFFF;
        paint.setColor(ink);
        c.drawArc(x - r * 0.36f, y - r * 0.44f, x + r * 0.36f, y + r * 0.28f, 0, 180, false, paint);
        c.drawLine(x, y + r * 0.28f, x, y + r * 0.5f, paint);
        c.drawLine(x - r * 0.2f, y + r * 0.5f, x + r * 0.2f, y + r * 0.5f, paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawRoundRect(x - r * 0.19f, y - r * 0.56f, x + r * 0.19f, y + r * 0.12f, r * 0.19f, r * 0.19f, paint);
    }
}
