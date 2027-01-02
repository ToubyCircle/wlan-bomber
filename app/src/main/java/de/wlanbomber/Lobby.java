package de.wlanbomber;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Uebersicht: wer da ist und eine Taste zum Starten. */
final class Lobby {
    private static final int TEXT = 0xFFE8EDF1, DIM = 0xFF9AA7B2, ACCENT = 0xFFF2A33A;
    private static final String[] NAMES = {"Bomben", "Kart", "Bogen", "Flug", "Schatz", "Kanonen", "See", "Malpost", "Party"};
    final LinearLayout view;
    private final MainActivity activity;
    private final float dp;
    private final TextView hint, players;
    private final Button start, allow, load, faster, without, chat, mode, offline;
    private final TextView versions, help;
    private final TextView crowd;
    private final Button[] steps = new Button[2]; // weniger, mehr
    private final Button[] games = new Button[Game.PARTY + 1];
    private final Tile[] tiles = new Tile[Game.PARTY + 1];
    private final EditText name;
    private final Button[] picks = new Button[Game.ALL]; // im offenen Dialog, sonst null
    private Net shown;
    private boolean permitted;

    /** Zwei Teile uebereinander: Der untere ist immer ganz zu sehen, der obere scrollt, wenn der Platz nicht reicht. */
    private static final class Halves extends LinearLayout {
        private final ScrollView upper;
        private final View content, lower;

        Halves(Context c, View content, View lower) {
            super(c);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_VERTICAL);
            this.content = content;
            this.lower = lower;
            upper = new ScrollView(c);
            upper.addView(content);
            addView(upper, new LayoutParams(-1, -2));
            ScrollView rest = new ScrollView(c); // nur fuer riesige Schrift
            rest.addView(lower);
            addView(rest, new LayoutParams(-1, -2));
        }

        @Override protected void onMeasure(int w, int h) {
            int wide = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w), MeasureSpec.EXACTLY), any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            lower.measure(wide, any);
            content.measure(wide, any);
            upper.getLayoutParams().height = Math.max(0, Math.min(content.getMeasuredHeight(), MeasureSpec.getSize(h) - lower.getMeasuredHeight()));
            super.onMeasure(w, h);
        }
    }

    Lobby(MainActivity a) {
        activity = a;
        dp = a.getResources().getDisplayMetrics().density;
        view = new LinearLayout(a);
        view.setBackgroundColor(0xFF14181C);
        view.setGravity(Gravity.CENTER);
        view.setFocusableInTouchMode(true); // sonst springt die Tastatur beim Start auf
        view.setPadding(px(74), px(16), px(40), px(16)); // links unten sitzt die Sprechtaste

        LinearLayout one = column(a), two = column(a), low = column(a);
        ScrollView scroll = new ScrollView(a); // bei grosser Schrift
        scroll.setFillViewport(true);
        scroll.addView(one);
        view.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1));
        view.addView(new Halves(a, two, low), new LinearLayout.LayoutParams(0, -1, 1));

        TextView title = label(a, 30, ACCENT);
        title.setText("WLAN-Games");
        one.addView(title);
        help = label(a, 15, DIM);
        help.setPadding(0, px(8), px(24), 0);
        one.addView(help);
        Button guide = button(a, 0xFF2B3640, ACCENT);
        guide.setTextSize(15);
        guide.setText("So geht’s");
        guide.setOnClickListener(v -> {
            finishTyping();
            Guide.show(a, Net.kind(a), Net.sizes(a));
        });
        Button controls = button(a, 0xFF2B3640, TEXT);
        controls.setTextSize(15);
        showControls(controls);
        controls.setOnClickListener(v -> {
            finishTyping();
            ControlsDialog.show(a, () -> showControls(controls));
        });
        LinearLayout.LayoutParams wide = margins(12);
        wide.rightMargin = px(24);
        LinearLayout settings = new LinearLayout(a);
        settings.addView(controls, new LinearLayout.LayoutParams(0, -2, 1));
        offline = button(a, 0xFF2B3640, TEXT);
        offline.setTextSize(15);
        offline.setSingleLine(true);
        offline.setOnClickListener(v -> {
            finishTyping();
            a.setOffline(!Net.offline(a));
        });
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 1);
        right.leftMargin = px(8);
        settings.addView(offline, right);
        one.addView(settings, wide);
        Button diagnosis = button(a, 0xFF2B3640, TEXT);
        diagnosis.setTextSize(15);
        diagnosis.setText("Diagnose");
        diagnosis.setOnClickListener(v -> a.showDiagnosis());
        LinearLayout.LayoutParams below = margins(8);
        below.rightMargin = px(24);
        LinearLayout pair = new LinearLayout(a);
        pair.addView(guide, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams other = new LinearLayout.LayoutParams(0, -2, 1);
        other.leftMargin = px(8);
        chat = button(a, 0xFF2B3640, TEXT);
        chat.setTextSize(15);
        chat.setText("Chat");
        chat.setOnClickListener(v -> {
            finishTyping();
            a.openChat();
        });
        LinearLayout.LayoutParams third = new LinearLayout.LayoutParams(0, -2, 1);
        third.leftMargin = px(8);
        pair.addView(chat, third);
        pair.addView(diagnosis, other);
        one.addView(pair, below);

        TextView caption = label(a, 14, DIM);
        caption.setText("Dein Name");
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(caption);
        name = new EditText(a);
        name.setId(View.generateViewId());
        caption.setLabelFor(name.getId());
        name.setTextSize(19);
        name.setTextColor(TEXT);
        name.setHintTextColor(DIM);
        name.setHint("Name eintragen");
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(Mesh.MAX_NAME)});
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (name.hasFocus() && shown != null) shown.rename(s.toString());
            }
        });
        name.setOnEditorActionListener((v, action, event) -> {
            finishTyping();
            return true;
        });
        LinearLayout.LayoutParams rest = new LinearLayout.LayoutParams(0, -2, 1);
        rest.leftMargin = px(10);
        row.addView(name, rest);
        LookDialog.Field figure = new LookDialog.Field(a, -1);
        figure.setContentDescription("Figur: Kopf und Farben wählen");
        figure.setFocusable(true);
        figure.show(LookDialog.favourite(Net.look(a)), -1, false);
        figure.setOnClickListener(v -> {
            finishTyping();
            LookDialog.show(a, wish -> {
                figure.show(LookDialog.favourite(wish), -1, false);
                if (shown != null) shown.dress(wish);
            });
        });
        LinearLayout.LayoutParams square = new LinearLayout.LayoutParams(px(52), px(a.getResources().getConfiguration().screenHeightDp < 480 ? 44 : 52));
        square.leftMargin = px(8);
        row.addView(figure, square);
        two.addView(row);
        players = label(a, 17, TEXT);
        players.setLineSpacing(0, 1.25f);
        two.addView(players, margins(8));
        versions = label(a, 14, ACCENT);
        low.addView(versions, margins(4)); // ab hier bleibt alles sichtbar, auch auf kleinen Bildschirmen
        load = button(a, 0xFF3FA34D, 0xFFFFFFFF);
        load.setOnClickListener(v -> a.loadUpdate());
        low.addView(load, margins(6));
        faster = button(a, 0xFF2B3640, ACCENT);
        faster.setTextSize(15);
        faster.setText("Wi-Fi Direct starten");
        faster.setVisibility(View.GONE);
        faster.setOnClickListener(v -> askFaster());
        low.addView(faster, margins(6));
        without = button(a, 0xFF2B3640, TEXT);
        without.setTextSize(15);
        without.setVisibility(View.GONE);
        without.setOnClickListener(v -> { if (shown != null) shown.session.startWithout(); });
        low.addView(without, margins(6));
        // Auf schmalen Bildschirmen zwei Reihen, sonst waeren die Tasten zu schmal fuer die Namen
        int perRow = (a.getResources().getConfiguration().screenWidthDp - 114) / 2 > 520 ? Game.ALL : (Game.ALL + 1) / 2;
        LinearLayout[] choice = {new LinearLayout(a), new LinearLayout(a)};
        int high = a.getResources().getConfiguration().screenHeightDp, tall = perRow == Game.ALL ? high < 350 ? 54 : high < 480 ? 64 : 92 : high < 350 ? 38 : high < 400 ? 42 : high < 480 ? 48 : 78;
        boolean tight = perRow < Game.ALL && high < 480; // dann teilen sich Party und Modus eine Zeile, sonst bliebe kein Platz fuer die Spielerliste
        LinearLayout shared = new LinearLayout(a);
        Bitmap[] pictures = Tile.load(a.getResources());
        for (int i = 0; i < games.length; i++) {
            int kind = i;
            games[i] = button(a, 0xFF2B3640, TEXT);
            games[i].setTextSize(i == Game.PARTY ? 16 : 14);
            games[i].setSingleLine(true);
            games[i].setPadding(px(4), 0, px(4), i == Game.PARTY ? 0 : px(5));
            if (i != Game.PARTY) games[i].setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            games[i].setShadowLayer(3 * dp, 0, 0, 0xFF14181C);
            tiles[i] = new Tile(i, pictures, dp);
            games[i].setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), tiles[i], null));
            games[i].setText(i == Game.PARTY ? "Party: Spiele im Wechsel" : NAMES[i]);
            games[i].setOnClickListener(v -> {
                finishTyping();
                Net.setKind(a, kind);
                select();
                if (shown != null) update(shown, permitted);
            });
            if (i == Game.PARTY) { // kein eigenes Spiel, deshalb abgesetzt ueber den anderen
                if (tight) {
                    games[i].setText(NAMES[i]);
                    shared.addView(games[i], new LinearLayout.LayoutParams(0, px(44), 1));
                    low.addView(shared, margins(6));
                } else low.addView(games[i], margins(8));
                continue;
            }
            LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, px(tall), 1);
            if (i % perRow > 0) half.leftMargin = px(6);
            choice[i / perRow].addView(games[i], half);
        }
        low.addView(choice[0], margins(6));
        if (perRow < Game.ALL) low.addView(choice[1], margins(5));
        mode = button(a, 0xFF2B3640, TEXT);
        mode.setTextSize(tight ? 12 : 14);
        if (tight) mode.setMaxLines(2);
        else mode.setSingleLine(true);
        mode.setEllipsize(TextUtils.TruncateAt.END);
        mode.setPadding(px(6), 0, px(6), 0);
        mode.setMinimumHeight(px(high < 350 ? 40 : 48));
        mode.setOnClickListener(v -> {
            finishTyping();
            if (Net.kind(a) == Game.PARTY) {
                pickGames();
                return;
            }
            int kind = Net.kind(a);
            // Nach dem letzten Modus kommt „Zufall“, danach wieder der erste
            boolean lucky = Net.luck(a, kind), last = kind == Game.TREASURE ? Net.lasting(a) : kind == Game.CANNON ? Net.dry(a) : kind == Game.SEA ? SEAS[Net.sea(a)] == 0 : Net.teams(a);
            if (last && !lucky) Net.setLuck(a, Net.luck(a) | 1 << kind);
            else {
                Net.setLuck(a, Net.luck(a) & ~(1 << kind));
                if (kind == Game.TREASURE) Net.setLasting(a, !lucky);
                else if (kind == Game.CANNON) Net.setDry(a, !lucky);
                else if (kind == Game.SEA) Net.setSea(a, lucky ? 0 : SEAS[Net.sea(a)]);
                else Net.setTeams(a, !lucky);
            }
            select();
            if (shown != null) update(shown, permitted);
        });
        if (tight) {
            mode.setMinimumHeight(0);
            LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(0, px(44), 1);
            beside.leftMargin = px(6);
            shared.addView(mode, beside);
        } else low.addView(mode, margins(6));
        LinearLayout many = new LinearLayout(a);
        many.setGravity(Gravity.CENTER_VERTICAL);
        crowd = label(a, 19, TEXT);
        crowd.setGravity(Gravity.CENTER);
        for (int step = -1; step <= 1; step += 2) {
            int by = step;
            Button b = button(a, 0xFF2B3640, TEXT);
            b.setText(step < 0 ? "−" : "+");
            steps[step < 0 ? 0 : 1] = b;
            b.setContentDescription(step < 0 ? "Weniger Spieler" : "Mehr Spieler");
            b.setMinimumHeight(px(48));
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(0, 0, 0, 0);
            b.setOnClickListener(v -> {
                finishTyping();
                int kind = Net.kind(a);
                int n = Net.players(a, kind);
                Net.setPlayers(a, kind, teams(kind) ? (n + n % 2 * by) + (n % 2 == 0 ? 2 * by : 0) : n + by); // Teams sind gleich gross
                select();
                if (shown != null) update(shown, permitted);
            });
            if (step > 0) many.addView(crowd, new LinearLayout.LayoutParams(px(32), -2));
            many.addView(b, new LinearLayout.LayoutParams(px(42), px(48)));
        }
        start = button(a, ACCENT, 0xFF14181C);
        start.setOnClickListener(v -> {
            finishTyping();
            a.startPressed();
        });
        start.setTextSize(16);
        start.setPadding(px(6), 0, px(6), 0);
        LinearLayout.LayoutParams wideStart = new LinearLayout.LayoutParams(0, -2, 1);
        wideStart.leftMargin = px(8);
        many.addView(start, wideStart); // in einer Zeile, sonst laege der Start auf kleinen Bildschirmen unter dem Rand
        low.addView(many, margins(8));
        hint = label(a, 14, DIM);
        two.addView(hint, margins(12));
        allow = button(a, 0xFF2B3640, TEXT);
        allow.setText("Berechtigungen erlauben");
        allow.setOnClickListener(v -> a.askPermissions());
        low.addView(allow, margins(6));
        showGame();
    }

    /** Was beim Tippen auf den Modus der Seeschlacht als Naechstes kommt: 2D, 3D, 3D mit Traegern, dann die Jagden. */
    private static final int[] SEAS = {1, Game.CARRIERS, 3, 4, 0, Game.HUNT};

    /** Zwei gleich grosse Teams? Bei Kanonen und Seeschlacht immer. */
    private boolean teams(int kind) { return kind == Game.CANNON || kind == Game.SEA && (Net.luck(activity, kind) || !Game.hunting(Net.sea(activity))) || kind == Game.FLIGHT && Net.teams(activity) && !Net.luck(activity, kind); }

    /** Welche Spiele in der Party drankommen; wirkt sofort und auf allen Geraeten. */
    private void pickGames() {
        LinearLayout page = column(activity);
        page.setPadding(px(18), px(14), px(18), px(4));
        TextView title = label(activity, 17, TEXT);
        title.setText("Welche Spiele sind dabei?");
        page.addView(title);
        LinearLayout row = null;
        for (int i = 0; i < picks.length; i++) {
            int kind = i;
            if (i % 3 == 0) page.addView(row = new LinearLayout(activity), margins(8));
            Button b = picks[i] = button(activity, 0xFF2B3640, TEXT);
            b.setTextSize(15);
            b.setSingleLine(true);
            b.setPadding(px(4), 0, px(4), 0);
            b.setOnClickListener(v -> {
                int out = Net.out(activity) ^ 1 << kind;
                if (Integer.bitCount(out) > Game.ALL - 2) {
                    Toast.makeText(activity, "Mindestens zwei Spiele müssen dabei sein", Toast.LENGTH_SHORT).show();
                    return;
                }
                Net.setOut(activity, out);
                select();
            });
            LinearLayout.LayoutParams part = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % 3 > 0) part.leftMargin = px(8);
            row.addView(b, part);
        }
        showPicks();
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(page);
        AlertDialog d = new AlertDialog.Builder(activity).setView(scroll).setPositiveButton("Fertig", null).create();
        d.setOnDismissListener(x -> Arrays.fill(picks, null));
        d.show();
        if (d.getWindow() != null) {
            GradientDrawable back = new GradientDrawable();
            back.setColor(0xFF1D242B);
            back.setCornerRadius(16 * dp);
            d.getWindow().setBackgroundDrawable(back);
        }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ACCENT);
    }

    private void showPicks() {
        for (int i = 0; i < picks.length; i++) {
            if (picks[i] == null) continue;
            boolean in = (Net.out(activity) >> i & 1) == 0;
            set(picks[i], (in ? "✓ " : "") + NAMES[i]);
            picks[i].setTextColor(in ? 0xFF14181C : DIM);
            picks[i].setBackground(back(in ? ACCENT : 0xFF2B3640));
            picks[i].setSelected(in);
            picks[i].setContentDescription(NAMES[i] + (in ? " ist dabei" : " ist nicht dabei"));
        }
    }

    /** Aufschrift der Taste darunter: alle oder die Namen derer, die drankommen. */
    private String party() {
        int out = Net.out(activity);
        if (out == 0) return "Dabei: alle Spiele";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Game.ALL; i++) if ((out >> i & 1) == 0) b.append(b.length() == 0 ? "Dabei: " : ", ").append(NAMES[i]);
        return b.toString();
    }

    /** Die Auswahl gilt fuer alle Geraete. */
    private void select() {
        if (shown != null) shown.session.select(Net.kind(activity), Net.sizes(activity));
        showGame();
    }

    /** Spielerzahl des gewaehlten Spiels, bei Party gilt die jedes einzelnen; wer hier ist, spielt immer mit, der Rest sind Computer (stehen ueber der Liste). */
    private void showCrowd() {
        int seen = Net.kind(activity) >= Game.SKETCH ? // Malpost: so viele, wie da sind
                View.GONE : View.VISIBLE;
        crowd.setVisibility(seen);
        for (Button b : steps) b.setVisibility(seen);
        int n = Net.players(activity, Net.kind(activity));
        set(crowd, String.valueOf(n));
        crowd.setContentDescription(n + " Spieler");
    }

    /** Hebt das gewaehlte Spiel hervor und erklaert es. */
    private void showGame() {
        int kind = Net.kind(activity);
        for (int i = 0; i < games.length; i++) {
            boolean on = i == kind;
            int n = i >= Game.SKETCH ? 0 : Net.players(activity, i);
            tiles[i].show(on, n, kind == Game.PARTY || i == Game.PARTY ? Net.out(activity) : 0);
            games[i].setTextColor(on && i != Game.PARTY ? ACCENT : 0xFFFFFFFF);
            games[i].setContentDescription(i == Game.PARTY ? "Party: Spiele im Wechsel" : n == 0 ? "Malpost, ab 2 Spielern" : NAMES[i] + ", " + n + " Spieler");
            games[i].setSelected(on);
        }
        showPicks();
        boolean party = kind == Game.PARTY;
        mode.setVisibility(kind == Game.FLIGHT || kind == Game.TREASURE || kind == Game.CANNON || kind == Game.SEA || party ? View.VISIBLE : View.GONE);
        boolean island = kind == Game.TREASURE, special = party ? Net.out(activity) != 0 : island ? Net.lasting(activity) : kind == Game.CANNON ? Net.dry(activity) : kind == Game.SEA ? Net.sea(activity) > 0 : Net.teams(activity);
        boolean lucky = Net.luck(activity, kind);
        set(mode, party ? party() : lucky ? "Modus: Zufall" : island ? special ? "Modus: Langzeit" : "Modus: Normal" : kind == Game.CANNON ? special ? "Grundwasser: Aus" : "Grundwasser: An" : kind == Game.SEA ? Net.sea(activity) == Game.CARRIERS ? "Ansicht: 3D mit Trägern" : Game.hunting(Net.sea(activity)) ? "U-Boot-Jagd bis " + Game.GOALS[Net.sea(activity) - Game.HUNT] : special ? "Ansicht: 3D" : "Ansicht: 2D" : special ? "Modus: Zwei Teams" : "Modus: Jeder gegen jeden");
        mode.setTextColor(special || lucky ? ACCENT : TEXT);
        help.setText(kind == Game.PARTY ? "Alle Spiele im Wechsel: Der Zufall sucht das erste aus, und nach jeder Runde kommt ein anderes. Mit „Dabei“ bestimmst du, welche mitmachen.\n"
                + "Siege, Krone, Pechsträhne und Startitems wandern von Spiel zu Spiel mit. Jedes Spiel nutzt seine eigene Spielerzahl."
                : kind == Game.SKETCH ? "Stille Post mit Bildern: Jeder malt 30 Sekunden lang einen Begriff. Der Nächste sieht nur das Bild und rät, der Übernächste malt das Geratene, und so weiter.\n"
                + "Hatte jeder jeden Begriff einmal, seht ihr gemeinsam, was daraus geworden ist. Ab zwei Spielern, ohne Computer und ohne Gewinner."
                : lucky ? "Vor jeder Runde entscheidet der Zufall über den Modus: " + (kind == Game.SEA ? "2D, 3D, 3D mit Flugzeugträgern oder U-Boot-Jagd bis 3, 5 oder 10." : kind == Game.FLIGHT ? "jeder gegen jeden oder zwei Teams." : island ? "normal oder Langzeit mit bis zu einer Stunde." : "mit oder ohne Grundwasser.")
                + "\nWelcher es ist, steht am Anfang jeder Runde kurz auf dem Bildschirm."
                : kind == Game.CANNON ? "Zwei Teams schießen abwechselnd mit Kanonen über den Hügel. Zieh irgendwo, um zu zielen: Richtung und Länge des Pfeils bestimmen Winkel und Kraft. Achte auf den Wind.\n"
                + "Explosionen sprengen die Landschaft weg. Schieß durch Wolken, um Spezialgeschosse oder Leben zu bekommen." + (special ? "" : " Wer im Grundwasser versinkt, ertrinkt.")
                : kind == Game.SEA && Game.hunting(Net.sea(activity)) ? "Jeder gegen jeden in 3D, und alle fahren U-Boot. Wer zuerst " + Game.GOALS[Net.sea(activity) - Game.HUNT] + " Gegner versenkt hat, gewinnt. Tippen auf den Modus ändert die Zahl.\n"
                + "Schleich dich an, horch mit dem Sonar und tauch rechtzeitig auf, um Luft zu holen. An den Bohrinseln wird repariert und verkauft."
                : kind == Game.SEA ? "Zwei Teams, zwei Basen an den Enden des Meeres. Wähle Schlachtschiff, Zerstörer oder U-Boot, nach jedem Untergang neu.\n"
                + "Schlachtschiffe beschießen die Basis, U-Boote lauern ihnen getaucht auf, Zerstörer jagen U-Boote. Wer mehr der drei Bohrinseln hält, schwächt die gegnerische Basis." + (Net.sea(activity) == Game.CARRIERS ? " Dazu hat jedes Team einen Flugzeugträger, von dem alle im Team starten können." : special ? " In 3D steuerst du mit Ruder und kannst Torpedos ausweichen." : "")
                : teams(kind) ? "Team Blau gegen Team Rot, jedes hat eine gemeinsame Basis. Die Teams werden vor jeder Runde neu ausgelost.\n"
                + "In Wolken stecken Bomben: Zerstört damit die Basis der anderen. Der Joystick bestimmt Richtung und Tempo; zu steil oder zu langsam kippt das Flugzeug ab."
                : kind == Game.FLIGHT ? "Das Flugzeug fliegt dorthin, wohin der Joystick zeigt, je weiter, desto schneller. Zu steil oder zu langsam kippt es ab. Das MG wird heiß und muss abkühlen.\n"
                + "In Wolken stecken Bomben: Wirf sie auf die Basen der anderen. Wessen Basis als letzte steht, gewinnt."
                : island && special ? "Bis zu einer Stunde: Die Truhe hat " + Treasure.KEYS + " Schlösser. Für jedes fremde Haus, das deine Soldaten einreißen, bekommst du einen Schlüssel und viel Beute.\n"
                + "Schlüssel gibt es auch an der Basis, aber sie sind extrem teuer. Verlierst du ein Haus, verlierst du auch einen Schlüssel: Türme und Soldaten schützen."
                : island ? "Fäll Bäume, brich Steine und bau Häuser, die das für dich übernehmen. An der Basis verkaufst du und kaufst bessere Werkzeuge.\n"
                + "Flüsse trennen die Spieler, nur Brücken führen hinüber. Soldaten aus der Kaserne reißen fremde Häuser ein. Wer den Schatz in der Mitte zuerst öffnet, gewinnt. Die Karte deckst du beim Erkunden auf."
                : kind == Game.ARENA ? "Rechts ziehen spannt den Bogen, loslassen schießt. In der Luft geht ein zweiter Sprung. Bunte Köcher enthalten Spezialpfeile, Pfeile in der Wand sind Stufen.\n"
                + "Fässer, Seile, Fackeln und Mauern lassen sich benutzen. Wer stirbt, kehrt als Geist mit 3 Lichtern zurück."
                : kind == Game.RACE ? "Drei Runden, bis zu sechs Karts. Freie Plätze fährt der Computer, es geht also auch allein.\n"
                + "Links lenken und bremsen, Gas gibt das Kart selbst. Schanzen tragen über Gräben, neben der Straße gibt es Abkürzungen."
                : "Spreng dir einen Weg frei und bleib als Letzter übrig. Links laufen, rechts Bombe legen.\n"
                + "In Kisten stecken Verbesserungen. Wer ausscheidet, spukt als Geist weiter. Allein spielst du gegen den Computer.");
    }

    /** Tastatur weg und Eingabe abschliessen. */
    void finishTyping() {
        if (!name.hasFocus()) return;
        activity.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(name.getWindowToken(), 0);
        view.requestFocus();
        name.clearFocus();
        if (shown != null) name.setText(shown.mesh.name); // leer: wieder der Name des Geraets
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
        b.setMinHeight(0);
        b.setMinimumHeight(px(48));
        b.setStateListAnimator(null);
        b.setBackground(back(color));
        return b;
    }

    private RippleDrawable back(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(12 * dp);
        return new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), shape, null);
    }

    Button menuButton() {
        Button b = button(activity, 0xFF2B3640, TEXT);
        b.setText("Menü");
        b.setSingleLine(true);
        b.setTextSize(15);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(0, 0, 0, 0);
        b.setFocusable(false); // Pfeiltasten gehoeren der Figur
        return b;
    }

    private void showControls(Button b) {
        b.setText("Steuerung");
        b.setContentDescription((Net.pad(activity) ? "Steuerkreuz" : "Joystick") + ", " + Net.size(activity) + " %");
    }

    private static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }

    private void showVersions(Updates u) {
        Updates.Peer newer = u.newest(), older = u.older();
        String s = "";
        if (u.loading()) s = "Update wird geladen: " + u.percent() + " %";
        else if (!u.problem().isEmpty()) s = u.problem();
        else if (newer != null && !Installer.problem.isEmpty()) s = Installer.problem;
        else if (newer != null) s = newer.name + " hat die neuere Version " + newer.version + "."
                + (newer.compatible() ? "" : " Zusammen spielen geht erst nach dem Update.");
        else if (older != null && older.stranded()) s = older.name + " hat noch die alte Version " + older.version + ". „Update holen“ geht dort nicht mehr: App deinstallieren und die neue APK von Hand installieren.";
        else if (older != null) s = older.name + " hat noch Version " + older.version + ". Tippt dort auf „Update holen“."
                + (older.compatible() ? "" : " Vorher könnt ihr nicht zusammen spielen.");
        else if (u.stranger()) s = "In der Nähe läuft eine ältere Version, die nicht mitspielen kann. Deinstalliert sie dort und installiert die neue APK von Hand.";
        set(versions, s);
        versions.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        boolean can = newer != null && !u.loading();
        if (can) set(load, "Update holen (" + newer.version + ")");
        load.setVisibility(can ? View.VISIBLE : View.GONE);
    }

    private void askFaster() {
        finishTyping();
        new AlertDialog.Builder(activity).setTitle("Wi-Fi Direct starten")
                .setMessage("Etwas anderes belegt den Funk für Wi-Fi Direct, etwa Quick Share oder ein Hotspot. Ohne Wi-Fi Direct könnt ihr nur im selben WLAN oder über einen Hotspot spielen.\n\n"
                        + "Tippe auf „Weiter“. Fragt das Handy dann, ob es etwas ausschalten soll, wähle „Ausschalten“.")
                .setNegativeButton("Abbrechen", null)
                .setPositiveButton("Weiter", (d, w) -> { if (shown != null) shown.retryDirect(); }).show();
    }

    /** Neue Zeile mit einem Punkt in der Farbe, die dieses Geraet bekommt. */
    private static void dot(SpannableStringBuilder s, Integer color) {
        s.append("\n● ");
        s.setSpan(new ForegroundColorSpan(color == null ? DIM : Figures.PALETTE[color]), s.length() - 2, s.length() - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    void update(Net net, boolean permitted) {
        this.permitted = permitted;
        if (shown != net) {
            shown = net;
            if (!name.hasFocus()) name.setText(net.mesh.name);
            offline.setText(net.offline ? "Offline: An" : "Offline: Aus");
            offline.setTextColor(net.offline ? ACCENT : TEXT);
            chat.setVisibility(net.offline ? View.GONE : View.VISIBLE);
        }
        if (Net.remember(activity, net.session.kind(), net.session.sizes())) showGame(); // jemand anders hat etwas geaendert
        int unread = net.chat.unread();
        set(chat, unread == 0 ? "Chat" : "Chat (" + unread + ")");
        chat.setTextColor(unread == 0 ? TEXT : ACCENT);
        Session session = net.session;
        List<Mesh.Node> nodes = net.mesh.all();
        nodes.sort((a, b) -> a.name.equals(b.name) ? Integer.compare(a.id, b.id) : a.name.compareTo(b.name));
        int chosen = Net.kind(activity), here = Math.max(1, net.session.ready()), all = Math.max(here, chosen >= Game.SKETCH ? 0 : Net.players(activity, chosen));
        int computers = all + (teams(chosen) ? all % 2 : 0) - here;
        Map<Integer, Integer> colors = session.colors();
        SpannableStringBuilder s = new SpannableStringBuilder(net.offline ? "Offline, es wird nicht gesucht. Gegen " + (computers > 0 ? computers + " " : "") + "Computer:" : computers == 0 ? "Hier sind:" : "Hier sind, dazu " + computers + " Computer:");
        dot(s, colors.get(net.mesh.id));
        s.append(net.mesh.name).append(session.isReady() ? " (du, bereit)" : " (du)");
        boolean running = false;
        for (Mesh.Node n : nodes) {
            dot(s, colors.get(n.id));
            s.append(n.name).append(" (").append(net.way(n)).append(n.game != 0 ? ", spielt" : session.isReady(n) ? ", bereit" : n.joined() ? "" : ", pausiert").append(')');
            running |= n.game != 0;
        }
        List<Updates.Peer> apart = net.updates.apart();
        for (Updates.Peer p : apart) if (net.mesh.find(p.id) == null) s.append("\n• ").append(p.name).append(" (Version ").append(String.valueOf(p.version)).append(p.stranded() ? ", neu installieren)" : ", Update nötig)");
        String state = s + " " + colors;
        if (!state.equals(players.getTag())) {
            players.setTag(state);
            players.setText(s);
        }
        // Wer das Spiel verlassen hat, ist wieder bereit, sobald es vorbei ist
        if (!session.isJoined() && !running) session.setJoined(true);
        int ready = session.ready();
        boolean in = session.isJoined(), can = !in || !running;
        int left = session.countdown();
        boolean set = in && !running && ready > 1 && session.isReady();
        set(start, !in ? "Wieder mitspielen" : running ? "Spiel läuft, verbinde …"
                : ready == 1 && chosen == Game.SKETCH ? "Warte auf Mitspieler"
                : ready == 1 ? "Gegen Computer starten"
                : set && session.held() != null ? "Warte auf Verbindung zu " + session.held()
                : set ? "✓ Bereit" + (left < 0 ? "" : ", Start in " + left + " s")
                : left < 0 ? "Bereit" : "Bereit? Start in " + left + " s");
        if (set != start.isSelected()) {
            start.setSelected(set);
            start.setBackground(back(set ? 0xFF3FA34D : ACCENT));
            start.setTextColor(set ? 0xFFFFFFFF : 0xFF14181C);
        }
        can &= in && ready > 1 || !in || chosen != Game.SKETCH; // malen kann man nicht allein
        start.setEnabled(can);
        start.setAlpha(can ? 1 : 0.5f);
        String h = net.hint();
        set(hint, !session.notice.isEmpty() ? session.notice : h != null ? h : net.offline ? ""
                : !permitted ? "Ohne Berechtigungen klappt es nur im selben WLAN."
                : ready > World.SLOTS ? "Sechs können spielen, die anderen schauen zu."
                : nodes.isEmpty() && apart.isEmpty() ? "Öffne die App auf den anderen Geräten. Sie finden sich von selbst, mit und ohne WLAN."
                : "Alle wählen gemeinsam. Sind alle bereit, geht es los, spätestens nach 10 Sekunden.");
        hint.setVisibility(hint.getText().length() == 0 ? View.GONE : View.VISIBLE);
        allow.setVisibility(permitted || net.offline ? View.GONE : View.VISIBLE);
        showCrowd();
        showVersions(net.updates);
        without.setVisibility(session.held() != null ? View.VISIBLE : View.GONE);
        if (session.held() != null) set(without, "Ohne " + session.held() + " starten");
        faster.setVisibility(net.blocked() ? View.VISIBLE : View.GONE);
    }
}
