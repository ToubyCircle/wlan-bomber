package de.wlanbomber;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

/** Einstellung der Steuerung mit Vorschau in echter Groesse; jede Aenderung gilt sofort. */
final class ControlsDialog {
    private ControlsDialog() {}

    @SuppressLint("ViewConstructor")
    private static final class Preview extends View {
        private final Controls controls;
        boolean pad;
        int percent;
        Preview(Activity a, float dp) {
            super(a);
            controls = new Controls(dp);
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float x = getWidth() / 2f, y = getHeight() / 2f, size = percent / 100f;
            if (pad) controls.drawPad(c, x, y, controls.radius(true, size), World.RIGHT);
            else controls.drawStick(c, x, y, size, 0, 0);
        }
    }

    static void show(Activity a, Runnable changed) {
        float dp = a.getResources().getDisplayMetrics().density;
        Preview preview = new Preview(a, dp);
        preview.pad = Net.pad(a);
        preview.percent = Net.size(a);

        RadioGroup kind = new RadioGroup(a);
        RadioButton pad = option(a, "Steuerkreuz"), stick = option(a, "Joystick");
        kind.addView(pad);
        kind.addView(stick);
        kind.check(preview.pad ? pad.getId() : stick.getId());

        TextView label = new TextView(a);
        label.setTextSize(16);
        label.setPadding(0, Math.round(10 * dp), 0, 0);
        label.setText("Größe: " + preview.percent + " %");
        SeekBar bar = new SeekBar(a);
        bar.setId(View.generateViewId());
        label.setLabelFor(bar.getId());
        bar.setMax((Controls.MAX - Controls.MIN) / 5);
        bar.setProgress((preview.percent - Controls.MIN) / 5);

        TextView softLabel = new TextView(a);
        softLabel.setTextSize(16);
        SeekBar soft = new SeekBar(a);
        soft.setId(View.generateViewId());
        softLabel.setLabelFor(soft.getId());
        soft.setMax(3);
        soft.setProgress(Net.steering(a) - 4);
        softLabel.setText(steeringText(soft.getProgress()));
        soft.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int value, boolean byUser) {
                softLabel.setText(steeringText(value));
                Net.setControls(a, preview.pad, preview.percent, 4 + value);
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });

        kind.setOnCheckedChangeListener((g, id) -> {
            preview.pad = id == pad.getId();
            preview.invalidate();
            Net.setControls(a, preview.pad, preview.percent, 4 + soft.getProgress());
            changed.run();
        });
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int value, boolean byUser) {
                preview.percent = Controls.MIN + value * 5;
                label.setText("Größe: " + preview.percent + " %");
                preview.invalidate();
                Net.setControls(a, preview.pad, preview.percent, 4 + soft.getProgress());
                changed.run();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });

        LinearLayout left = new LinearLayout(a);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        left.addView(kind);
        left.addView(label);
        left.addView(bar);
        left.addView(softLabel);
        left.addView(soft);
        LinearLayout all = new LinearLayout(a);
        int space = Math.round(16 * dp), side = Math.round(2 * 64 * Controls.MAX / 100f * dp) + space / 2;
        all.setPadding(space, space / 2, space, 0);
        all.addView(left, new LinearLayout.LayoutParams(0, -1, 1));
        all.addView(preview, new LinearLayout.LayoutParams(side, side));
        new AlertDialog.Builder(a).setView(all).setPositiveButton("Fertig", null).show();
    }

    private static String steeringText(int value) { return "Kart lenkt: " + new String[] {"sehr sanft", "sanft", "normal", "direkt"}[value]; }

    private static RadioButton option(Activity a, String text) {
        RadioButton b = new RadioButton(a);
        b.setId(View.generateViewId());
        b.setText(text);
        b.setTextSize(16);
        return b;
    }
}
