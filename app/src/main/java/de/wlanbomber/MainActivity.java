package de.wlanbomber;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Verbindet sich, solange die App offen ist, und wechselt zwischen Uebersicht und Spiel. */
public final class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private Lobby lobby;
    private GameView game;
    private RaceView race;
    private ArenaView arena;
    private FlightView flight;
    private TreasureView treasure;
    private CannonView cannon;
    private SeaView sea;
    private SketchView sketch;
    private Picker picker;
    private Button menu, goOn;
    private TextView news;
    private Dialog chatting;
    private List<Chat.Line> talked = new ArrayList<>(); // Verlauf ueber kurze Pausen hinweg
    private Sounds sounds;
    private Net net;
    private Voice voice;
    private TalkKey talk;
    private byte[] explored; // Karte der Schatzinsel ueber kurze Pausen hinweg
    private boolean asked, permitted;
    private long drawn; // fuer diese Runde steht der ausgeloste Modus schon da
    private int cutout; // Kameraaussparung links

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            handler.postDelayed(this, 100);
            Session.View v = net.session.view;
            boolean playing = v != null;
            Figures.wear(v == null ? Looks.plain() : v.world.looks);
            View wanted = v == null ? lobby.view : v.world.kind() == Game.RACE ? race : v.world.kind() == Game.ARENA ? arena : v.world.kind() == Game.FLIGHT ? flight : v.world.kind() == Game.TREASURE ? treasure : v.world.kind() == Game.CANNON ? cannon : v.world.kind() == Game.SEA ? sea : v.world.kind() == Game.SKETCH ? sketch : game;
            if (wanted.getVisibility() != View.VISIBLE) {
                // Ein noch aufliegender Finger wuerde sonst weiter die alte Ansicht bedienen, deren Eingaben im neuen Spiel etwas anderes heissen
                MotionEvent cancel = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0, 0, 0);
                root.dispatchTouchEvent(cancel);
                cancel.recycle();
                game.reset();
                race.reset();
                arena.reset();
                flight.reset();
                treasure.reset();
                cannon.reset();
                sea.reset();
                sketch.reset();
                sea.setControls(Net.size(MainActivity.this));
                treasure.setControls(Net.pad(MainActivity.this), Net.size(MainActivity.this));
                flight.setControls(Net.pad(MainActivity.this), Net.size(MainActivity.this));
                arena.setControls(Net.pad(MainActivity.this), Net.size(MainActivity.this));
                game.setControls(Net.pad(MainActivity.this), Net.size(MainActivity.this));
                race.setControls(Net.pad(MainActivity.this), Net.size(MainActivity.this), Net.steering(MainActivity.this));
                lobby.finishTyping();
                game.setVisibility(wanted == game ? View.VISIBLE : View.GONE);
                race.setVisibility(wanted == race ? View.VISIBLE : View.GONE);
                arena.setVisibility(wanted == arena ? View.VISIBLE : View.GONE);
                flight.setVisibility(wanted == flight ? View.VISIBLE : View.GONE);
                treasure.setVisibility(wanted == treasure ? View.VISIBLE : View.GONE);
                cannon.setVisibility(wanted == cannon ? View.VISIBLE : View.GONE);
                sea.setVisibility(wanted == sea ? View.VISIBLE : View.GONE);
                sketch.setVisibility(wanted == sketch ? View.VISIBLE : View.GONE);
                menu.setVisibility(playing ? View.VISIBLE : View.GONE);
                placeTalk(playing);
                lobby.view.setVisibility(playing ? View.GONE : View.VISIBLE);
                if (playing) wanted.requestFocus();
            }
            picker.update(v);
            if (v != null && v.world.luck() && v.world.round > 0 && drawn != 31L * v.world.game + v.world.round) { // welcher Modus es geworden ist
                drawn = 31L * v.world.game + v.world.round;
                Toast.makeText(MainActivity.this, "Zufall: " + Game.mode(v.world.kind(), v.world.sizes), Toast.LENGTH_LONG).show();
            }
            boolean halted = v != null && v.halted, solo = v != null && v.solo, offer = halted || v != null && v.canGoOn;
            if (offer) goOn.setText(halted ? "Weiterspielen" : "Ohne " + v.absent + " weiter");
            String label = solo ? "Pause" : "Menü";
            if (!label.contentEquals(menu.getText())) {
                menu.setText(label);
                menu.setTextSize(solo ? 13 : 15);
                menu.setContentDescription(solo ? "Pause und Menü" : null);
            }
            if (playing && wanted.getKeepScreenOn() == halted) wanted.setKeepScreenOn(!halted); // in der Pause darf der Bildschirm ausgehen
            goOn.setVisibility(offer ? View.VISIBLE : View.GONE);
            if (!playing) lobby.update(net, permitted);
            List<String> speaking = voice.speech.talking();
            talk.update(!speaking.isEmpty());
            sounds.loudness = halted ? 0 : voice.wanted() ? 0.1f : speaking.isEmpty() ? 1 : 0.4f;
            showNews(speaking);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        asked = state != null && state.getBoolean("asked");
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(p);
        }
        root = new FrameLayout(this);
        lobby = new Lobby(this);
        lobby.view.setKeepScreenOn(true);
        root.addView(lobby.view);
        setContentView(root);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("asked", asked);
    }

    @Override protected void onStart() {
        super.onStart();
        open();
    }

    private void open() {
        sounds = new Sounds();
        net = new Net(this);
        byte[][] kept = Net.kept(this);
        boolean paused = kept != null && net.session.resume(kept[0]); // wartet angehalten
        net.start();
        voice = new Voice(net.mesh);
        game = new GameView(this, net.session, sounds);
        game.setVisibility(View.GONE);
        lobby.view.setVisibility(View.VISIBLE);
        root.addView(game);
        race = new RaceView(this, net.session, sounds);
        race.setVisibility(View.GONE);
        root.addView(race);
        arena = new ArenaView(this, net.session, sounds);
        arena.setVisibility(View.GONE);
        root.addView(arena);
        flight = new FlightView(this, net.session, sounds);
        flight.setVisibility(View.GONE);
        root.addView(flight);
        treasure = new TreasureView(this, net.session, sounds);
        treasure.recall(paused ? kept[1] : explored);
        treasure.setVisibility(View.GONE);
        root.addView(treasure);
        cannon = new CannonView(this, net.session, sounds);
        cannon.setVisibility(View.GONE);
        root.addView(cannon);
        sea = new SeaView(this, net.session, sounds);
        sea.setVisibility(View.GONE);
        root.addView(sea);
        sketch = new SketchView(this, net.session, sounds);
        sketch.setVisibility(View.GONE);
        root.addView(sketch);
        float dp = getResources().getDisplayMetrics().density;
        picker = new Picker(this, net.session);
        picker.setVisibility(View.GONE);
        root.addView(picker, new FrameLayout.LayoutParams(-1, Math.round(Picker.HEIGHT * dp), Gravity.BOTTOM));
        menu = lobby.menuButton();
        menu.setVisibility(View.GONE);
        menu.setOnClickListener(v -> askToLeave());
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Math.round(44 * dp), Math.round(40 * dp), Gravity.TOP | Gravity.START);
        p.topMargin = Math.round(8 * dp);
        p.leftMargin = Math.round(8 * dp);
        root.addView(menu, p);
        talk = new TalkKey(this, voice);
        talk.setVisibility(net.offline ? View.GONE : View.VISIBLE);
        root.addView(talk);
        placeTalk(false);
        goOn = lobby.menuButton();
        goOn.setVisibility(View.GONE);
        goOn.setOnClickListener(v -> {
            Session.View now = net.session.view;
            if (now != null && now.halted) net.session.halt(false);
            else net.session.goOn();
        });
        goOn.setPadding(Math.round(20 * dp), 0, Math.round(20 * dp), 0);
        FrameLayout.LayoutParams q = new FrameLayout.LayoutParams(-2, Math.round(48 * dp), Gravity.CENTER);
        q.topMargin = Math.round(80 * dp);
        root.addView(goOn, q);
        news = new TextView(this);
        news.setTextSize(14);
        news.setTextColor(0xFFE8EDF1);
        news.setMaxWidth(Math.round(270 * dp));
        news.setMaxLines(5);
        news.setPadding(Math.round(10 * dp), Math.round(5 * dp), Math.round(10 * dp), Math.round(6 * dp));
        GradientDrawable back = new GradientDrawable();
        back.setColor(0xB014181C);
        back.setCornerRadius(10 * dp);
        news.setBackground(back);
        news.setVisibility(View.GONE);
        news.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams n = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        n.topMargin = Math.round(60 * dp);
        n.leftMargin = Math.round(8 * dp);
        root.addView(news, n);
        net.chat.restore(talked);
        root.setOnApplyWindowInsetsListener((v, insets) -> { // neben die Kameraaussparung
            cutout = Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null ? insets.getDisplayCutout().getSafeInsetLeft() : 0;
            p.leftMargin = cutout + Math.round(8 * dp);
            menu.setLayoutParams(p);
            placeTalk(menu.getVisibility() == View.VISIBLE);
            n.leftMargin = p.leftMargin;
            news.setLayoutParams(n);
            return v.onApplyWindowInsets(insets);
        });
        root.requestApplyInsets();
        permitted = Permissions.missing(this).length == 0;
        net.openLinks();
        handler.post(refresh);
        if (!permitted && !asked && !net.offline) {
            asked = true;
            requestPermissions(Permissions.missing(this), 1);
        }
    }

    /** Neue Nachrichten stehen kurz links oben; die Einblendung nimmt keine Beruehrung an, darunter geht das Spiel weiter. */
    private void showNews(List<String> speaking) {
        List<Chat.Line> fresh = chatting != null && chatting.isShowing() ? new ArrayList<>() : net.chat.fresh(5000);
        if (fresh.isEmpty() && speaking.isEmpty()) {
            news.setVisibility(View.GONE);
            news.setTag(null);
            return;
        }
        Chat.Line newest = fresh.isEmpty() ? null : fresh.get(fresh.size() - 1);
        String key = speaking + "/" + (newest == null ? "" : fresh.size() + "/" + newest.time + newest.text);
        if (key.equals(news.getTag())) return;
        news.setTag(key);
        SpannableStringBuilder b = new SpannableStringBuilder();
        if (!speaking.isEmpty()) b.append(String.join(", ", speaking)).append(speaking.size() == 1 ? " spricht …" : " sprechen …");
        for (Chat.Line l : fresh) {
            if (b.length() > 0) b.append("\n");
            ChatDialog.append(b, l);
        }
        news.setText(b);
        news.setVisibility(View.VISIBLE);
    }

    void openChat() {
        if (chatting != null && chatting.isShowing()) return;
        chatting = ChatDialog.show(this, net.chat);
    }

    /** Im Spiel neben der Menuetaste, im Menue unten in der Ecke, wo sie nichts verdeckt. */
    private void placeTalk(boolean playing) {
        float dp = getResources().getDisplayMetrics().density;
        int side = Math.round((playing ? 52 : 56) * dp);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(side, side, (playing ? Gravity.TOP : Gravity.BOTTOM) | Gravity.START);
        p.topMargin = Math.round(4 * dp);
        p.bottomMargin = Math.round(12 * dp);
        p.leftMargin = playing ? cutout + Math.round(56 * dp) : Math.round(10 * dp);
        talk.setLayoutParams(p);
    }

    /** Darf das Mikrofon benutzt werden? Fragt sonst danach. */
    boolean mayTalk() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true;
        requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 3);
        return false;
    }

    @Override protected void onPause() {
        talk.release();
        Session.View v = net.session.view;
        if (v != null && v.solo) net.session.halt(true); // es wartet, bis man weiterspielen will
        super.onPause();
    }

    /** Mit oder ohne die anderen; alles, was mit dem Netz zu tun hat, faengt dazu neu an. */
    void setOffline(boolean on) {
        Net.setOffline(this, on);
        close();
        open();
    }

    /** Im Hintergrund wird nicht gespielt. */
    @Override protected void onStop() {
        close();
        super.onStop();
    }

    private void close() {
        handler.removeCallbacksAndMessages(null);
        // Mitten im Spiel nur kurz weg: Die anderen warten, bis die App wieder offen ist
        // Gegen den Computer geht es spaeter genau hier weiter, auch wenn Android die App inzwischen beendet
        byte[] saved = net.session.save();
        explored = treasure.remember();
        Net.keep(this, saved, explored);
        net.stop(isFinishing() || net.session.view == null || saved != null);
        root.setOnApplyWindowInsetsListener(null);
        root.removeView(game);
        root.removeView(race);
        root.removeView(arena);
        root.removeView(flight);
        root.removeView(treasure);
        root.removeView(cannon);
        root.removeView(sea);
        root.removeView(sketch);
        root.removeView(picker);
        root.removeView(menu);
        root.removeView(talk);
        voice.close();
        root.removeView(goOn);
        root.removeView(news);
        talked = net.chat.lines();
        if (chatting != null) chatting.dismiss();
        sounds.release();
    }

    @SuppressWarnings("deprecation") // der Ersatz verlangt Android 11
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (net.session.view == null) super.onBackPressed();
        else askToLeave();
    }

    private void askToLeave() {
        Session.View now = net.session.view;
        boolean solo = now != null && now.solo;
        if (solo) net.session.halt(true);
        float dp = getResources().getDisplayMetrics().density;
        Button chat = lobby.menuButton();
        int unread = net.chat.unread();
        chat.setText(unread == 0 ? "Chat öffnen" : "Chat öffnen (" + unread + ")");
        FrameLayout holder = new FrameLayout(this);
        FrameLayout.LayoutParams wide = new FrameLayout.LayoutParams(-1, Math.round(46 * dp));
        wide.leftMargin = wide.rightMargin = Math.round(22 * dp);
        wide.topMargin = Math.round(12 * dp);
        if (!net.offline) holder.addView(chat, wide);
        AlertDialog ask = new AlertDialog.Builder(this).setMessage(solo ? "Pause. Du kannst die App auch verlassen: Beim nächsten Öffnen geht es genau hier weiter. Im Menü ist diese Partie beendet."
                : "Zurück zum Menü? Die anderen spielen ohne dich weiter.").setView(holder)
                .setPositiveButton("Zum Menü", (d, i) -> net.session.setJoined(false))
                .setNeutralButton("Erklärung", (d, i) -> {
                    Session.View v = net.session.view;
                    if (v != null) Guide.show(this, v.world.kind(), v.world.sizes);
                })
                .setNegativeButton("Weiterspielen", (d, i) -> net.session.halt(false))
                .setOnCancelListener(d -> net.session.halt(false)).create();
        chat.setOnClickListener(v -> {
            ask.dismiss();
            openChat();
        });
        ask.show();
    }

    void startPressed() {
        if (net.session.isJoined()) net.session.setReady(!net.session.isReady());
        else net.session.setJoined(true);
    }

    /** Holt die neuere App vom anderen Geraet und startet die Installation. */
    void loadUpdate() {
        Updates.Peer from = net.updates.newest();
        if (from == null) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "Erlaube WLAN-Games einmal, Apps zu installieren. Komm dann zurück und tippe noch einmal.", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", getPackageName(), null)));
            return;
        }
        Installer.problem = "";
        net.updates.fetch(from, apk -> new Thread(() -> install(apk), "installieren").start());
    }

    private void install(byte[] apk) {
        String problem = Installer.install(getApplicationContext(), apk);
        if (problem != null) Installer.problem = problem;
    }

    void showDiagnosis() {
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Diagnose").setMessage(net.diagnosis()).setPositiveButton("Schließen", null).create();
        d.show();
        TextView t = d.findViewById(android.R.id.message);
        if (t != null) t.setTextIsSelectable(true);
    }

    /** Nach endgueltiger Ablehnung fragt Android nicht mehr, dann in die Einstellungen. */
    void askPermissions() { requestPermissions(Permissions.missing(this), 2); }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (results.length == 0) return; // Abfrage abgebrochen
        if (code == 3) {
            boolean granted = results[0] == PackageManager.PERMISSION_GRANTED;
            Toast.makeText(this, granted ? "Halte die Taste gedrückt und sprich" : "Zum Sprechen braucht die App das Mikrofon", Toast.LENGTH_LONG).show();
            // Nach endgueltiger Ablehnung fragt Android nicht mehr
            if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            return;
        }
        String[] missing = Permissions.missing(this);
        permitted = missing.length == 0;
        if (permitted) net.openLinks();
        else if (code == 2 && !shouldShowRequestPermissionRationale(missing[0])) {
            Toast.makeText(this, "Bitte „Standort“ (genau) und „Geräte in der Nähe“ erlauben", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        }
    }
}
