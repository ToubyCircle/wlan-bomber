package de.wlanbomber;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Der Chat: Eingabe ganz oben, damit die Tastatur im Querformat nichts verdeckt, darunter die neuesten Nachrichten zuerst. */
final class ChatDialog {
    private static final int TEXT = 0xFFE8EDF1, DIM = 0xFF9AA7B2, ACCENT = 0xFFF2A33A;
    private final Activity activity;
    private final Chat chat;
    private final Dialog dialog;
    private final float dp;
    private final TextView messages;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int shown = -1;
    private Chat.Line last;

    static Dialog show(Activity a, Chat chat) { return new ChatDialog(a, chat).dialog; }

    /** Name farbig, danach der Text. */
    static void append(SpannableStringBuilder b, Chat.Line l) {
        int from = b.length();
        b.append(l.own ? "Du" : l.name).append(": ");
        b.setSpan(new ForegroundColorSpan(l.own ? DIM : ACCENT), from, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.append(l.text);
    }

    private ChatDialog(Activity a, Chat chat) {
        activity = a;
        this.chat = chat;
        dp = a.getResources().getDisplayMetrics().density;
        dialog = new Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        LinearLayout all = new LinearLayout(a);
        all.setOrientation(LinearLayout.VERTICAL);
        all.setBackgroundColor(0xF014181C);
        all.setPadding(px(40), px(10), px(40), px(6));
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        EditText input = new EditText(a);
        input.setTextSize(17);
        input.setTextColor(TEXT);
        input.setHintTextColor(DIM);
        input.setHint("Nachricht an alle");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(Chat.MAX)});
        top.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        Button send = button("Senden", ACCENT, 0xFF14181C);
        send.setOnClickListener(v -> send(input));
        input.setOnEditorActionListener((v, action, event) -> {
            if (event != null && event.getAction() != android.view.KeyEvent.ACTION_DOWN) return true;
            send(input);
            return true;
        });
        top.addView(send, beside(8));
        Button close = button("Schließen", 0xFF2B3640, TEXT);
        close.setOnClickListener(v -> dialog.dismiss());
        top.addView(close, beside(8));
        all.addView(top);
        LinearLayout quick = new LinearLayout(a);
        for (int i = 0; i < Chat.QUICK.size(); i++) {
            String s = Chat.QUICK.get(i);
            Button b = button(s, 0xFF2B3640, TEXT);
            b.setOnClickListener(v -> { // ein Tipp genuegt, dann geht das Spiel weiter
                chat.send(s);
                dialog.dismiss();
            });
            quick.addView(b, beside(i > 0 ? 8 : 0));
        }
        HorizontalScrollView row = new HorizontalScrollView(a);
        row.setHorizontalScrollBarEnabled(false);
        row.addView(quick);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = px(6);
        all.addView(row, p);
        messages = new TextView(a);
        messages.setTextSize(16);
        messages.setTextColor(TEXT);
        messages.setLineSpacing(0, 1.25f);
        ScrollView scroll = new ScrollView(a);
        scroll.addView(messages);
        LinearLayout.LayoutParams rest = new LinearLayout.LayoutParams(-1, 0, 1);
        rest.topMargin = px(10);
        all.addView(scroll, rest);
        dialog.setContentView(all);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(-1, -1);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        }
        dialog.setOnDismissListener(d -> handler.removeCallbacksAndMessages(null));
        dialog.show();
        all.setFocusableInTouchMode(true);
        all.requestFocus(); // Tastatur erst beim Antippen
        refresh();
    }

    private void send(EditText input) {
        chat.send(input.getText().toString());
        input.setText("");
        update();
    }

    private void refresh() {
        update();
        handler.postDelayed(this::refresh, 200);
    }

    private void update() {
        chat.read();
        List<Chat.Line> lines = chat.lines();
        Chat.Line newest = lines.isEmpty() ? null : lines.get(lines.size() - 1);
        if (lines.size() == shown && newest == last) return;
        shown = lines.size();
        last = newest;
        SpannableStringBuilder b = new SpannableStringBuilder();
        for (int i = lines.size() - 1; i >= 0; i--) {
            append(b, lines.get(i));
            if (i > 0) b.append("\n");
        }
        if (lines.isEmpty()) b.append("Noch keine Nachrichten. Alle in der Nähe mit derselben Version lesen mit.");
        messages.setText(b);
    }

    private int px(float d) { return Math.round(d * dp); }

    private LinearLayout.LayoutParams beside(int left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, px(44));
        p.leftMargin = px(left);
        return p;
    }

    private Button button(String s, int color, int textColor) {
        Button b = new Button(activity);
        b.setText(s);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setTextSize(15);
        b.setTextColor(textColor);
        b.setStateListAnimator(null);
        b.setPadding(px(14), 0, px(14), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(12 * dp);
        b.setBackground(shape);
        return b;
    }
}
