package de.wlanbomber;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;

/** Verbindet sich, solange die App offen ist, und wechselt zwischen Uebersicht und Spiel. */
public final class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private Lobby lobby;
    private GameView game;
    private Button menu;
    private Sounds sounds;
    private Net net;
    private boolean asked, permitted;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            handler.postDelayed(this, 100);
            boolean playing = net.session.view != null;
            if (playing != (game.getVisibility() == View.VISIBLE)) {
                game.reset();
                game.setPad(Net.pad(MainActivity.this));
                lobby.finishTyping();
                game.setVisibility(playing ? View.VISIBLE : View.GONE);
                menu.setVisibility(playing ? View.VISIBLE : View.GONE);
                lobby.view.setVisibility(playing ? View.GONE : View.VISIBLE);
                if (playing) game.requestFocus();
            }
            if (!playing) lobby.update(net, permitted);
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
        sounds = new Sounds();
        net = new Net(this);
        net.start();
        game = new GameView(this, net.session, sounds);
        game.setVisibility(View.GONE);
        lobby.view.setVisibility(View.VISIBLE);
        root.addView(game);
        float dp = getResources().getDisplayMetrics().density;
        menu = lobby.menuButton();
        menu.setVisibility(View.GONE);
        menu.setOnClickListener(v -> askToLeave());
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Math.round(76 * dp), Math.round(40 * dp), Gravity.TOP | Gravity.START);
        p.topMargin = Math.round(8 * dp);
        p.leftMargin = Math.round(8 * dp);
        root.addView(menu, p);
        root.setOnApplyWindowInsetsListener((v, insets) -> { // neben die Kameraaussparung
            int cutout = Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null ? insets.getDisplayCutout().getSafeInsetLeft() : 0;
            p.leftMargin = cutout + Math.round(8 * dp);
            menu.setLayoutParams(p);
            return v.onApplyWindowInsets(insets);
        });
        root.requestApplyInsets();
        permitted = Permissions.missing(this).length == 0;
        net.openLinks();
        handler.post(refresh);
        if (!permitted && !asked) {
            asked = true;
            requestPermissions(Permissions.missing(this), 1);
        }
    }

    /** Im Hintergrund wird nicht gespielt; ein anderes Geraet fuehrt das Spiel weiter. */
    @Override protected void onStop() {
        handler.removeCallbacksAndMessages(null);
        net.stop();
        root.setOnApplyWindowInsetsListener(null);
        root.removeView(game);
        root.removeView(menu);
        sounds.release();
        super.onStop();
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
        new AlertDialog.Builder(this).setMessage("Zurück zum Menü? Die anderen spielen ohne dich weiter.")
                .setPositiveButton("Zum Menü", (d, i) -> net.session.setJoined(false))
                .setNegativeButton("Weiterspielen", null).show();
    }

    void startPressed() {
        if (net.session.isJoined()) net.session.start();
        else net.session.setJoined(true);
    }

    void showDiagnosis() {
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Diagnose").setMessage(net.diagnosis()).setPositiveButton("Schließen", null).create();
        d.show();
        android.widget.TextView t = d.findViewById(android.R.id.message);
        if (t != null) t.setTextIsSelectable(true);
    }

    /** Nach endgueltiger Ablehnung fragt Android nicht mehr, dann in die Einstellungen. */
    void askPermissions() { requestPermissions(Permissions.missing(this), 2); }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (results.length == 0) return; // Abfrage abgebrochen
        String[] missing = Permissions.missing(this);
        permitted = missing.length == 0;
        if (permitted) net.openLinks();
        else if (code == 2 && !shouldShowRequestPermissionRationale(missing[0])) {
            Toast.makeText(this, "Bitte „Standort“ (genau) und „Geräte in der Nähe“ erlauben", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        }
    }
}
