package de.wlanbomber;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.Random;

/** Inhalt der Erklaerseiten: gestellte Spielszenen mit Nummern an den Bedienelementen, Zeichen und Texte. */
final class GuideArt {
    /** Ein Eintrag mit Bild; Bilder ab 100 zeichnet diese Klasse selbst. */
    static final class Entry {
        final int kind, modes; // modes: ein Bit je Modus aus MODES, fuer den der Eintrag gilt
        final String title, text;
        Entry(int kind, String title, String text) { this(kind, -1, title, text); }
        Entry(int kind, int modes, String title, String text) {
            this.modes = modes;
            this.kind = kind;
            this.title = title;
            this.text = text;
        }
    }

    static final String[] TITLES = {"Bomben", "Kart-Rennen", "Bogenkampf", "Luftkampf", "Schatzinsel", "Kanonen", "Seeschlacht", "Malpost", "Party"};
    /** Spiele mit mehreren Modi, der erste gilt auch, wenn im Menue nichts umgestellt ist. */
    static final String[][] MODES = {{}, {}, {}, {"Jeder gegen jeden", "Zwei Teams"}, {"Normal", "Langzeit"}, {"Mit Grundwasser", "Ohne Grundwasser"}, {"2D", "3D", "U-Boot-Jagd", "3D mit Trägern"}, {"Malen", "Raten", "Anschauen"}, {}};
    /** Fuer Entry.modes. */
    private static final int FIRST = 1, SECOND = 2, THIRD = 4, FOURTH = 8;

    /** Welcher Modus aus MODES in diesen Einstellungen steckt. */
    static int mode(int kind, long sizes) {
        return kind == Game.SEA ? Game.sea(sizes) == Game.CARRIERS ? 3 : Math.min(Game.HUNT, Game.sea(sizes)) : (sizes & flag(kind)) != 0 ? 1 : 0;
    }

    private static long flag(int kind) { return kind == Game.FLIGHT ? Game.TEAMS : kind == Game.TREASURE ? Game.LASTING : kind == Game.CANNON ? Game.DRY : 0; }

    /** Einstellungen, mit denen dieses Spiel in diesem Modus laeuft. */
    private static long sizes(int kind, int mode, int players) { return Game.sized(kind, players) | (kind == Game.SEA ? Game.sea(mode == 3 ? Game.CARRIERS : mode) : mode > 0 ? flag(kind) : 0); }

    static String aim(int kind, int mode) {
        if (kind == Game.FLIGHT && mode == 1) return "Blau gegen Rot: Jedes Team verteidigt eine gemeinsame Basis und bombardiert die andere. Welche Basis zuerst fällt, deren Team hat verloren.";
        if (kind == Game.TREASURE && mode == 1) return "Die lange Fassung, bis zu einer Stunde: Die Schatztruhe hat 10 Schlösser. Sammle Schlüssel, indem du mit Soldaten fremde Häuser einreißt, und öffne sie als Erster.";
        if (kind == Game.CANNON && mode == 1) return AIMS[kind] + " Hier kann niemand ertrinken.";
        if (kind == Game.SEA && mode == 1) return AIMS[kind] + " Du fährst hinter deinem Schiff her, kannst seitlich ausweichen und in alle Richtungen zielen.";
        if (kind == Game.SEA && mode == 2) return "Alle fahren U-Boot, jeder gegen jeden in 3D, ohne Teams und ohne Basen. Wer zuerst 3, 5 oder 10 Gegner versenkt hat, gewinnt. Die Zahl stellst du im Menü ein.";
        if (kind == Game.SEA && mode == 3) return AIMS[kind] + " In 3D, und jedes Team kann einen Flugzeugträger haben, von dem alle im Team starten und auf dem alle landen dürfen.";
        return AIMS[kind];
    }

    static String[] legend(int kind, int mode) { return kind == Game.SKETCH && mode > 0 ? LATER[mode - 1] : kind == Game.SEA && mode > 0 ? WIDE[mode - 1] : LEGENDS[kind]; }

    /** Malpost: raten und anschauen. */
    private static final String[][] LATER = {
            {"Das Bild von jemand anderem. Mehr erfährst du nicht", "Was du bisher getippt hast. Auch ohne „Fertig“ zählt am Ende, was hier steht", "Die Tasten sind im Bild, damit sie nichts verdecken", "Fertig. Solange noch jemand beschäftigt ist, kannst du es zurücknehmen"},
            {"Um welchen Begriff es geht", "Wort, Bild, Wort, Bild: einer nach dem anderen, und die Bilder entstehen noch einmal vor deinen Augen. Zum Schluss ist alles nebeneinander zu sehen", "Weiter: blättert, sobald die Hälfte von euch tippt. Sonst geht es nach ein paar Sekunden von selbst weiter"}};

    private static final String[][] WIDE = {
            {"Fahrhebel: volle oder halbe Kraft, Stopp oder zurück. Das Schiff hält den Befehl. Beim U-Boot sitzt daneben der Hebel für vier Tiefen", "Ruder: halten zum Lenken, beim Loslassen fährst du geradeaus weiter. Ganz bis auf den Pfeil geschoben rastet es ein, Antippen löst es",
                    "Ziehen dreht den Blick und stellt die Schussweite ein. Die Geschütze drehen langsamer nach. Einen Gegner antippen macht ihn zum Ziel, das Meer antippen schießt dorthin", "Feuer. Schlachtschiff: kurz tippen feuert eine Kanone, lang halten alle zusammen. Beim U-Boot sitzt hier der Torpedo",
                    "Torpedofächer des Zerstörers, je einer nach links und rechts: kurz tippen für einen engen, halten und loslassen für einen breiten Teppich", "Wasserbomben: treffen U-Boote unter dir. Hat nur der Zerstörer", "Item einsetzen, bei der eigenen Basis kaufen", "Sonar: zeigt kurz, wo Gegner sind, und verrät dich",
                    "Deine Münzen und beschädigte Teile, beim U-Boot auch die Luft. Der Balken über deinem Schiff zeigt dessen Zustand", "Karte von oben. Hell ist, was dein Team sieht. Antippen öffnet sie groß, dort setzt du Wegpunkte und gibst Befehle"},
            {"Fahrhebel: volle oder halbe Kraft, Stopp oder zurück. Mit halber Kraft hört man dich nicht", "Tiefe: oben, flach, tief oder am Grund", "Ruder: halten zum Lenken, beim Loslassen fährst du geradeaus weiter. Ganz bis auf den Pfeil geschoben rastet es ein, Antippen löst es", "Ziehen dreht den Blick. Davon hängt ab, ob Bug oder Heck schießt",
                    "Torpedo: je zwei liegen vorn und hinten bereit. Sie laufen geradeaus, der Kreis zeigt, wohin du vorhalten musst", "Deckgeschütz: nur ganz aufgetaucht, wenig Schaden", "Item einsetzen, an einer Bohrinsel kaufen", "Sonar: zeigt kurz, wo alle in der Nähe sind, und verrät dich",
                    "Luft, Münzen und ob man dich sieht oder hört", "Karte von oben. Hell ist, was du siehst. Antippen öffnet sie groß, dort setzt du Wegpunkte für den Autopiloten"},
            {"Tempo: schnell, mittel oder langsam. Langsam fliegt man engere Kurven", "Ruder: halten für eine Kurve. Ganz bis auf den Pfeil geschoben rastet es ein, Antippen löst es. Die Höhe hält das Flugzeug selbst", "Ziehen dreht den Blick", "Waffe: beim Jäger halten, sonst einmal tippen. Die Punkte zeigen, was noch an Bord ist",
                    "Landen: erscheint in der Nähe eures Trägers. Danach ist das Flugzeug wieder voll", "Zurück auf die Brücke eures Trägers, wenn du ihn steuerst. Das Flugzeug landet allein", "Welches Flugzeug du fliegst und ob auf dich geschossen wird", "Karte von oben, Flugzeuge sind Kreuze. Antippen öffnet sie groß, dort gibst du deinem Träger eine Route"}};

    static final String[] AIMS = {
            "Bis zu 6 Spieler sprengen sich durch ein Labyrinth. Wer als Letzter übrig ist, gewinnt die Runde.",
            "Drei Runden auf fünf verschiedenen Strecken. Wie viele Karts mitfahren, stellst du im Menü ein, freie Plätze fährt der Computer.",
            "Duell mit Pfeil und Bogen. Die Karte geht links und rechts endlos weiter. Wer als Letzter steht, gewinnt.",
            "Jeder hat ein Flugzeug und eine Basis. Wirf Bomben auf die anderen Basen. Wessen Basis als letzte steht, gewinnt.",
            "Bau dir auf einer unbekannten Insel etwas auf und bahne dir den Weg zur Mitte. Wer dort die Schatztruhe zuerst öffnet, gewinnt.",
            "Zwei Teams stehen links und rechts eines Hügels und schießen abwechselnd darüber. Wer alle Kanonen des anderen Teams zerstört, gewinnt.",
            "Zwei Teams mit Schlachtschiffen, Zerstörern und U-Booten, jedes hat eine Basis am anderen Ende des Meeres. Wer die gegnerische Basis zerstört, gewinnt.",
            "Stille Post mit Bildern: Jeder malt einen Begriff, der Nächste rät ihn, der Übernächste malt das Geratene, bis jeder jeden Begriff einmal hatte. Danach seht ihr, was daraus geworden ist. Niemand gewinnt oder verliert.",
            "Mehrere Spiele in einer Partie, im Menü wählst du, welche. Das erste sucht der Zufall aus, und nach jeder Runde kommt ein anderes."};
    /** Zu den Nummern im Bild. */
    static final String[][] LEGENDS = {
            {"Laufen: Steuerkreuz oder Joystick", "Bombe legen, danach schnell um die Ecke", "Zünden: erscheint, wenn eine Bombe mit Fernzünder liegt", "Deine Verbesserungen: Bomben, Reichweite, Tempo, Schild"},
            {"Lenken, nach unten bremsen. Gas gibt das Kart selbst", "Drift: in der Kurve halten, loslassen gibt Schub", "Item einsetzen", "Streckenkarte. Hellbraun ist die Abkürzung", "Dein Vorrat: Antippen ändert die Reihenfolge"},
            {"Laufen, hoch springt, runter duckt", "Sprung. In der Luft noch einmal tippen: Doppelsprung", "Schlag mit dem Bogen: betäubt, bricht Mauern, wehrt Pfeile ab", "Zwischen normalen und Spezialpfeilen wechseln",
                    "Bogen: irgendwo rechts ziehen, loslassen schießt. Die Punkte zeigen die Flugbahn", "Deine Pfeile. Die Herzen stehen über deiner Figur"},
            {"Joystick: Das Flugzeug fliegt dorthin, wohin du zeigst, je weiter gezogen, desto schneller. Losgelassen fliegt es geradeaus", "Maschinengewehr: halten zum Schießen. Der Ring zeigt die Hitze", "Bombe abwerfen, die Punktlinie zeigt, wo sie aufschlägt", "Zustand der Basis, darunter das Tempo mit der Grenze zum Strömungsabriss. Der Balken über deinem Flugzeug zeigt dessen Zustand",
                    "Karte: Häuschen sind Basen, Punkte Flugzeuge. Du bist in der Mitte"},
            {"Laufen", "Arbeiten: halten. Fällt, baut ab, schlägt Brücken und öffnet die Truhe, je nachdem, was vor dir ist", "Bauen: öffnet die Karten der Häuser. Gebaut wird auf dem gelb umrandeten Feld", "Basis: verkaufen und Verbesserungen kaufen. Erscheint nur in der Nähe",
                    "Dein Holz, deine Steine und Münzen", "Übersichtskarte mit allem, was du erkundet hast"},
            {"Fahren: in jedem Zug ein kleines Stück, der Balken zeigt den Rest", "Zielen: Zieh irgendwo auf dem Bild, die Spitze des Pfeils folgt. Länger heißt stärker. Die Punkte zeigen den Anfang der Flugbahn", "Geschoss wählen. Die Zahl sagt, wie viele du noch hast", "Feuer: ein Schuss je Zug",
                    "Welches Team dran ist und wie lange noch", "Wind: Je länger der Pfeil, desto stärker treibt er Geschosse ab. Er dreht mit jedem Zug"},
            {"Maschinentelegraf: volle oder halbe Kraft nach links und rechts oder Stopp. Das Schiff hält den Befehl von selbst. Beim U-Boot sitzt darüber ein Hebel für vier Tiefen", "Feuer. Schlachtschiff: kurz tippen feuert eine Kanone, lang halten alle zusammen. Zerstörer: weist das nächste Ziel zu, das Geschütz schießt dann von selbst weiter. Du kannst auch einen Gegner antippen oder eine Stelle im Meer. Beim U-Boot sitzt hier der Torpedo",
                    "Torpedo: läuft in Fahrtrichtung. Haben Zerstörer und U-Boot", "Wasserbomben: treffen U-Boote unter dir. Hat nur der Zerstörer", "Item einsetzen. Es passt nur eines an Bord", "Deine Münzen, beschädigte Teile, beim U-Boot auch die Luft und ob man dich sieht. Der Balken über deinem Schiff zeigt dessen Zustand",
                    "Karte mit beiden Basen, Rauten sind Bohrinseln. Hell ist, was dein Team sieht, Gegner im dunklen Teil siehst du nur mit Radar. Weiße Punkte mit Spur sind Torpedos. Antippen öffnet sie groß, dort setzt du Wegpunkte und gibst Befehle", "Sonar: zeigt kurz, wo Gegner sind, und verrät dich"},
            {"Was du malen sollst", "Das Blatt: einfach mit dem Finger malen", "Farben. Der Radierer malt weiß", "Dünner, mittlerer oder dicker Strich", "Zurück nimmt den letzten Strich weg, Leeren alle. Auch das Leeren lässt sich zurücknehmen", "Fertig. Solange noch jemand beschäftigt ist, kannst du weitermalen"}};

    static final int CRATE = 100, SPIRIT = 101, BOX = 102, RAMP = 103, HOLE = 104, CUT = 105, PAD = 106, ROLLER = 107, ICE = 108, DRIFT = 109,
            QUIVER = 110, STEPS = 111, BARREL = 112, WEIGHT = 113, TORCH = 114, TARGET = 115, SPRING = 116, LIGHT = 117, FLOOD = 118, POINTER = 119, LOSER = 120, HEART = 121, CROWN = 122, DICE = 123, CLOUD = 124, MIST = 125, GUN = 126, HOME = 127, CRASH = 128, CHUTE = 129, TYPE = 130, STALLED = 134, HILL = 135, POOL = 136, FLEET = 137, HARBOR = 140, FLOTSAM = 141, RIG = 142, DEPTHS3 = 143, MURK = 144, WRECK = 145, FLAG = 146, COURSE = 147, WING = 150, DECK = 154;

    static final Entry[][] ENTRIES = {{
            new Entry(CRATE, "Kisten", "Sprengen macht den Weg frei. In manchen steckt etwas zum Aufsammeln."),
            new Entry(World.BOMBS, "Mehr Bomben", "Du kannst eine Bombe mehr gleichzeitig legen."),
            new Entry(World.RANGE, "Reichweite", "Die Explosion reicht ein Feld weiter."),
            new Entry(World.SPEED, "Tempo", "Du läufst schneller."),
            new Entry(World.SHIELD, "Schild", "Fängt eine Explosion ab."),
            new Entry(World.REMOTE, "Fernzünder", "Die nächsten 3 Bomben gehen erst hoch, wenn du „Zünden“ drückst."),
            new Entry(World.KICK, "Bomben-Kick", "Lauf gegen eine Bombe, dann rutscht sie davon."),
            new Entry(World.GHOST, "Durch Wände", "Für 6 Sekunden gehst du durch Kisten und Wände."),
            new Entry(World.SWAP, "Platztausch", "Du tauschst den Platz mit einem Mitspieler."),
            new Entry(World.CONFUSE, "Verwirrung", "Bei den anderen ist kurz links und rechts vertauscht."),
            new Entry(SPIRIT, "Geist", "Wer ausscheidet, spukt weiter: durch Wände laufen und Bomben kicken."),
            new Entry(World.REVIVE, "Herz", "Holt es ein Geist, lebt er wieder. Lebende können es wegschnappen."),
            new Entry(CROWN, "Krone", "Trägt, wer zuletzt gewonnen hat, auch in einem anderen Spiel."),
            new Entry(LOSER, "Startitem", "Der Sieger sucht sich eins für die nächste Runde aus. Nach drei Niederlagen in Folge gibt es zwei, aber auch eine Regenwolke.")
    }, {
            new Entry(BOX, "Fragezeichen", "Durchfahren gibt ein zufälliges Item. Bis zu drei kannst du sammeln. Wer hinten liegt, bekommt stärkere."),
            new Entry(RAMP, "Schanze", "Trägt dich über den Graben. In der Luft „Drift“ drücken: Trick mit Schub nach der Landung."),
            new Entry(HOLE, "Graben", "Wasser, Schlucht oder Lava. Wer hineinfällt, verliert Zeit."),
            new Entry(CUT, "Abkürzung", "Ein schmaler Weg neben der Straße, je Strecke einer. Manchmal mit Sprung."),
            new Entry(PAD, "Schubfeld", "Darüberfahren macht kurz schneller."),
            new Entry(DRIFT, "Drift", "Blaue Funken: kleiner Schub. Orange Funken: großer Schub."),
            new Entry(ROLLER, "Hindernis", "Rollt quer über die Straße. Berühren dreht dich."),
            new Entry(ICE, "Glatteis", "Hier rutscht das Kart. Früh und sanft lenken."),
            new Entry(CROWN, "Krone", "Trägt, wer zuletzt gewonnen hat, auch in einem anderen Spiel. Fährt der Computer vorneweg, zählt der beste Mitspieler."),
            new Entry(LOSER, "Startitem", "Der Sieger sucht sich eins für das nächste Rennen aus. Nach drei Niederlagen in Folge gibt es zwei, aber auch eine Regenwolke."),
            new Entry(Race.TURBO, "Turbo", "Kräftiger Schub nach vorn."),
            new Entry(Race.OIL, "Ölfleck", "Fällt hinter dich. Wer hineinfährt, dreht sich."),
            new Entry(Race.BALL, "Suchkugel", "Jagt den Nächsten vor dir."),
            new Entry(Race.SHIELD, "Schild", "Wehrt einen Treffer ab."),
            new Entry(Race.STORM, "Regenwolke", "Bremst alle anderen."),
            new Entry(Race.BAND, "Gummiband", "Zieht dich zum Nächsten vor dir und bremst ihn."),
            new Entry(Race.BUBBLE, "Zeitblase", "Darin fahren alle anderen in Zeitlupe."),
            new Entry(Race.TWIST, "Verdreher", "Vertauscht die Lenkung der anderen."),
            new Entry(Race.MOLE, "Maulwurf", "Du gräbst dich durch, auch übers Gras, und wirfst beim Auftauchen andere um."),
            new Entry(Race.SWAP, "Platztausch", "Tauscht dich mit dem Nächsten vor dir.")
    }, {
            new Entry(HEART, "Drei Herzen", "Ein Treffer kostet eins, ein Kopftreffer zwei. Triffst du jemanden, bekommst du eins zurück, schaltest du ihn aus, alle."),
            new Entry(QUIVER, "Köcher", "Bringt neue Pfeile. Bunte Köcher enthalten Spezialpfeile, du kannst mehrere Sorten sammeln."),
            new Entry(Arena.BLAST, "Sprengpfeil", "Explodiert beim Einschlag und reißt ein Loch."),
            new Entry(Arena.ICE, "Eispfeil", "Friert Gegner ein. Ein Schlag zerbricht das Eis und tut weh."),
            new Entry(Arena.SHRINK, "Schrumpfpfeil", "Macht Gegner für 8 Sekunden winzig."),
            new Entry(Arena.TRIPLE, "Dreifachpfeil", "Drei Pfeile auf einen Schuss."),
            new Entry(Arena.WARP, "Tauschpfeil", "Bringt dich an den Einschlag oder tauscht dich mit dem Getroffenen."),
            new Entry(Arena.SEEK, "Suchpfeil", "Fliegt dem nächsten Gegner nach."),
            new Entry(Arena.BOUNCE, "Prallpfeil", "Prallt von Wänden ab."),
            new Entry(STEPS, "Pfeile als Treppe", "Steckt ein Pfeil in der Wand, kannst du darauf stehen. Ducken zieht ihn heraus."),
            new Entry(BARREL, "Fass", "Ein Treffer lässt es explodieren."),
            new Entry(WEIGHT, "Gewicht", "Schieß das Seil durch, dann fällt es herunter."),
            new Entry(TORCH, "Fackel", "Ein Pfeil hindurch fängt Feuer und verbrennt Holzstege."),
            new Entry(TARGET, "Zielscheibe", "Ein Treffer bringt einen Köcher mit Spezialpfeilen."),
            new Entry(SPRING, "Sprungpilz", "Schleudert dich hoch hinauf."),
            new Entry(POINTER, "Pfeile am Rand", "Zeigen in der Farbe der Gegner, wo sie gerade sind."),
            new Entry(LIGHT, "Geist und Lichter", "Ausgeschiedene fliegen weiter und kehren mit 3 Lichtern zurück. Lebende können Lichter auslöschen."),
            new Entry(FLOOD, "Flut", "Nach 2 Minuten steigt das Wasser. Nach oben!"),
            new Entry(CROWN, "Krone", "Trägt, wer zuletzt gewonnen hat, auch in einem anderen Spiel."),
            new Entry(LOSER, "Startpfeil", "Der Sieger sucht sich einen Spezialpfeil für den nächsten Kampf aus. Nach drei Niederlagen in Folge darfst du das auch und hast vier Herzen, nach der vierten sogar fünf.")
    }, {
            new Entry(TYPE, "Jäger", "Sehr wendig. Trägt höchstens 1 Bombe und startet ohne."),
            new Entry(TYPE + 1, "Bomber", "Träge, trägt aber bis zu 4 Bomben und startet mit 2."),
            new Entry(TYPE + 2, "Jagdbomber", "Das Mittelding: bis zu 2 Bomben, startet mit 1."),
            new Entry(TYPE + 3, "Luftüberlegenheitsjäger", "Nur nach drei Niederlagen in Folge. Viel schneller, mit bis zu 6 Lenkraketen statt Bomben, die er rasch nacheinander abfeuert. Sie zerstören jedes Flugzeug sofort, schaden einer Basis aber nur halb. Wolken und Fallschirme bringen ihm immer zwei."),
            new Entry(STALLED, "Strömungsabriss", "Wer zu steil steigt oder zu langsam fliegt, kippt ab und stürzt, bis das Flugzeug wieder schnell genug ist. Der Bomber kippt am schnellsten ab. In Bodennähe ist das gefährlich."),
            new Entry(CLOUD, "Wolken", "In vielen steckt eine Bombe, manchmal Werkzeug, das dein Flugzeug flickt. Durchfliegen genügt. Spätestens die dritte Wolke hat eine Bombe."),
            new Entry(MIST, "Leere Wolken", "Durchsuchte Wolken sind fast durchsichtig. Nach 12 Sekunden sind sie wieder voll."),
            new Entry(HOME, FIRST, "Basis", "Hält 6 Bomben aus. Das MG kann ihr nichts anhaben, und deine eigenen Bomben schaden deiner Basis nicht."),
            new Entry(HOME, SECOND, "Gemeinsame Basis", "Je größer das Team, desto mehr hält sie aus: 6, 9 oder 12 Bomben. Das MG kann ihr nichts anhaben. Fällt sie, ist die Runde für das ganze Team verloren, Geister gibt es hier nicht."),
            new Entry(POINTER, SECOND, "Teams", "Beide Teams sind gleich groß, der Computer füllt auf. Vor jeder Runde wird neu ausgelost, wer mit wem fliegt. Eigene Kugeln und Bomben schaden dem Team nicht."),
            new Entry(GUN, "Maschinengewehr", "Wird beim Schießen heiß. Ist es überhitzt, musst du warten, bis es abgekühlt ist. Kurze Salven sind besser."),
            new Entry(CRASH, "Abgeschossen", "Du wählst ein neues Flugzeug und startest nach 4 Sekunden an deiner Basis. Wer trifft, bekommt ein heiles Flugzeug, und seine Basis wird um einen Punkt repariert. Auch steil in den Boden fliegen zählt."),
            new Entry(CHUTE, "Fallschirme", "Zerstörte Flugzeuge verlieren ihre Bomben und ein Item. Durchfliegen sammelt sie ein, am Boden liegen sie noch eine Weile."),
            new Entry(Flight.TOOL, "Werkzeug", "Flickt dein Flugzeug."),
            new Entry(Flight.LOADED, "Bombe", "Startitem: Jedes deiner Flugzeuge startet mit einer Bombe oder Rakete mehr, solange Platz ist."),
            new Entry(Flight.ARMOR, "Panzerung", "Dein Flugzeug hält 12 statt 8 Treffer aus."),
            new Entry(Flight.COOLER, "Kühlung", "Das MG wird langsamer heiß und kühlt schneller ab."),
            new Entry(Flight.ENGINE, "Starker Motor", "Du fliegst schneller."),
            new Entry(Flight.TWIN, "Doppel-MG", "Zwei Kugeln auf einen Schuss. Alle vier Verstärkungen wirken vom Fallschirm 12 Sekunden, als Startitem die ganze Runde."),
            new Entry(LIGHT, FIRST, "Geist und Lichter", "Ohne Basis spukst du unbewaffnet weiter. Mit 3 Lichtern kehrst du zurück, deine Basis hält dann aber nur 2 Bomben aus. Lebende können Lichter auslöschen."),
            new Entry(CROWN, FIRST, "Krone", "Trägt, wer zuletzt gewonnen hat, auch in einem anderen Spiel."),
            new Entry(CROWN, SECOND, "Krone", "Tragen alle im Siegerteam, auch in einem anderen Spiel."),
            new Entry(POINTER, "Pfeile am Rand", "Zeigen in der Farbe der Spieler, wo Flugzeuge außerhalb des Bildes sind. Häuschen am Rand zeigen zu den Basen."),
            new Entry(LOSER, "Startitem", "Wer gewinnt, sucht sich eins für den nächsten Flug aus. Nach drei Niederlagen in Folge gibt es zwei, aber auch eine Regenwolke."),
            new Entry(FLOOD, FIRST, "Schluss", "Ab 2:30 Minuten steckt in jeder Wolke eine Bombe, und es kommen keine Lichter mehr. Nach 4 Minuten gewinnt die Basis mit den wenigsten Schäden."),
            new Entry(FLOOD, SECOND, "Schluss", "Ab 2:30 Minuten steckt in jeder Wolke eine Bombe. Nach 4 Minuten gewinnt das Team, dessen Basis weniger Schäden hat.")
    }, {
            new Entry(TreasureView.TREE, "Bäume", "Fällen gibt 3 Holz. Nach einer Weile wachsen sie nach."),
            new Entry(TreasureView.ROCK, "Felsen", "Abbauen gibt 3 Steine. Sie kommen nur langsam wieder."),
            new Entry(TreasureView.BRIDGE, "Brücke", "Stell dich ans Wasser und halte „Arbeiten“. Jedes Feld kostet 12 Holz und 8 Steine. Benutzen dürfen sie alle!"),
            new Entry(TreasureView.BASE, "Basis", "Holz bringt 1 Münze, Stein 2. Mit Münzen kaufst du Verbesserungen."),
            new Entry(TreasureView.HOUSE, "Holzfäller", "Holt von selbst Holz, solange Bäume in der Nähe stehen. Kostet 10 Holz. Jedes weitere Haus derselben Art kostet mehr."),
            new Entry(TreasureView.HOUSE + 1, "Steinbruch", "Der Arbeiter läuft zum nächsten Felsen und bringt Steine, ohne ihn aufzubrauchen. Bau ihn also in die Nähe von Felsen."),
            new Entry(TreasureView.HOUSE + 2, "Markt", "Ist dein Lager voll, verkauft er sofort alles, was nicht mehr hineinpasst. Einer genügt, mehr gehen nicht. Du kannst dort auch selbst verkaufen."),
            new Entry(TreasureView.HOUSE + 3, "Lager", "Ohne Lager passen 25 Holz und 25 Steine hinein, jedes Lager bringt Platz für 40 mehr."),
            new Entry(TreasureView.HOUSE + 4, "Turm", "Deckt die Karte weit um sich herum auf und schießt auf fremde Soldaten."),
            new Entry(TreasureView.PATH, "Weg", "Kostet nichts. Tippe bei „Bauen“ auf „Weg“ und lauf los: Unter dir entsteht ein Weg, auf dem keine Bäume und Felsen nachwachsen. „Weg fertig“ beendet das. „Abreißen“ entfernt ihn auf dieselbe Art wieder."),
            new Entry(TreasureView.HOUSE + 5, "Kaserne", "Kostet mehr, als ohne Lager Platz hat: Bau zuerst ein Lager. Stehst du daneben, öffnet „Truppen“ die Ausbildung: 25 Münzen je Kämpfer, höchstens 5 je Art und Kaserne. Du kannst gleich mehrere einreihen. Fünf laufen mit dir, mit jeder weiteren Kaserne zwei mehr. Höchstens 4 Kasernen gehen. Die übrigen verteilen sich auf die Kasernen, verteidigen sie und rücken nach, sobald einer fehlt und der Weg frei ist. In der Kaserne erholen sich Verletzte."),
            new Entry(TreasureView.BOW, "Bogenschützen", "Schießen bis 5 Felder weit, auch über Wasser, und sind sehr stark gegen Schwertkämpfer. Häusern machen sie kaum etwas."),
            new Entry(TreasureView.HEAL, "Truppe wählen", "„Schwert +1“ und „Bogen +1“ tauschen, wer mitkommt, zum Beispiel 4 Schwertkämpfer und 1 Bogenschütze. Der Schwächste der anderen Art geht zurück. „Heilen“ schickt alle Verletzten in die Kaserne, danach kommen sie wieder."),
            new Entry(TreasureView.SWORD, "Schwertkämpfer", "Reißen Häuser schnell ein, sind aber sehr schwach gegen Bogenschützen. Sie greifen zuerst fremde Soldaten im Umkreis von 8 Feldern an, danach fremde Häuser. Ein zerstörtes Haus bringt Beute. Basen und Spielern tun sie nichts."),
            new Entry(TreasureView.FOG, "Nebel", "Die Karte wird erst sichtbar, wenn du sie erkundest. Der Pfeil am Rand zeigt immer zur Mitte."),
            new Entry(TreasureView.GRANITE, FIRST, "Granit", "Umschließt den Schatz. Nur eine Hacke ab Stufe 2 schafft ihn, die gibt es an deiner Basis."),
            new Entry(TreasureView.GRANITE, SECOND, "Granit", "Umschließt den Schatz. Hier schafft ihn nur eine Hacke der Stufe 3, die gibt es an deiner Basis."),
            new Entry(TreasureView.CHEST, FIRST, "Schatz", "Liegt in der Mitte hinter Fluss, Wildnis, See und Granit. Öffnen dauert 5 Sekunden, und alle anderen sehen so lange einen roten Alarm mit der Restzeit. Stehen fremde Soldaten im Umkreis von 5 Feldern, geht es nicht: Wer gerade öffnet, wird unterbrochen und fängt von vorn an."),
            new Entry(TreasureView.CHEST, SECOND, "Schatz", "Liegt in der Mitte hinter Fluss, Wildnis, See und Granit und hat 10 Schlösser. Mit 10 Schlüsseln dauert das Öffnen 15 Sekunden, und alle anderen sehen so lange einen roten Alarm mit der Restzeit. Stehen fremde Soldaten im Umkreis von 5 Feldern, geht es nicht: Wer gerade öffnet, wird unterbrochen und fängt von vorn an."),
            new Entry(TreasureView.KEY, SECOND, "Schlüssel", "Jedes fremde Haus, das deine Soldaten einreißen, bringt einen Schlüssel, 40 Münzen, 30 Holz und 20 Steine. Sein Besitzer verliert einen Schlüssel, falls er einen hat. Türme und Soldaten schützen dich davor. An der Basis kostet ein Schlüssel 500 Münzen."),
            new Entry(Treasure.GOOD_AXE, "Axt", "Fällt schneller. Als Startitem beginnst du mit Stufe 1."),
            new Entry(Treasure.GOOD_PICK, "Hacke", "Baut schneller ab. Als Startitem beginnst du mit Stufe 1."),
            new Entry(Treasure.GOOD_BOOTS, "Schuhe", "Damit läufst du schneller. Auch als Startitem."),
            new Entry(TreasureView.CREW, "Arbeiter", "Alle deine Häuser arbeiten schneller."),
            new Entry(TreasureView.SCOPE, "Fernrohr", "Du siehst weiter in den Nebel."),
            new Entry(Treasure.WOOD, "Holzvorrat", "Startitem: 25 Holz mehr."),
            new Entry(Treasure.STONE, "Steinvorrat", "Startitem: 20 Steine."),
            new Entry(Treasure.COINS, "Münzen", "Startitem: 40 Münzen."),
            new Entry(Treasure.HUT, "Holzfällerhütte", "Startitem: Sie steht schon neben deiner Basis."),
            new Entry(CROWN, "Krone", "Trägt, wer zuletzt gewonnen hat, auch in einem anderen Spiel."),
            new Entry(LOSER, "Startitem", "Der Sieger sucht sich eins für die nächste Insel aus. Nach drei Niederlagen in Folge gibt es zwei, aber auch eine Regenwolke."),
            new Entry(FLOOD, FIRST, "Schluss", "Nach 10 Minuten endet die Runde ohne Sieger."),
            new Entry(FLOOD, SECOND, "Schluss", "Ist die Stunde um, gewinnt, wer die meisten Schlüssel hat.")
    }, {
            new Entry(Cannon.SHELL, "Kugel", "Das normale Geschoss, davon hast du unbegrenzt viele. Es reißt einen Krater."),
            new Entry(Cannon.PORT, "Teleporter", "Hast du immer dabei. Er schadet niemandem: Wo er landet, steht danach deine Kanone. Kostet dich den Schuss."),
            new Entry(Cannon.BIG, "Dicke Bombe", "Riesiger Krater und viel Schaden. Eine hat jeder von Anfang an, dazu kommt ein zufälliges anderes Spezialgeschoss."),
            new Entry(Cannon.CLUSTER, "Streubombe", "Zerfällt am höchsten Punkt in fünf kleine."),
            new Entry(Cannon.DRILL, "Bohrer", "Gräbt sich durch die Erde, auch quer durch den Hügel, und explodiert dann."),
            new Entry(Cannon.BOUNCE, "Hüpfer", "Prallt zweimal vom Boden ab, ehe er explodiert."),
            new Entry(Cannon.EARTH, "Erdhaufen", "Schüttet Erde auf. Gut als Schutzwall."),
            new Entry(Cannon.SEEK, "Suchrakete", "Lenkt beim Sinken zum nächsten Gegner."),
            new Entry(Cannon.HAIL, "Bombenregen", "Wo sie einschlägt, fallen sechs Bomben vom Himmel."),
            new Entry(Cannon.STRIKE, "Luftschlag", "Einen hat jeder von Anfang an. Tipp auf das Ziel und dann auf „Feuer“: Ein Kampfflugzeug, eine A-10 Thunderbolt, fliegt darüber und beschießt den markierten Streifen mit seiner Kanone."),
            new Entry(Cannon.ROLL, "Rollbombe", "Eine hat jeder von Anfang an. Sie bleibt am Boden haften, rollt den Hang hinab und explodiert, wenn sie jemanden trifft oder unten liegen bleibt."),
            new Entry(Cannon.GUARD, "Abwehrgeschütz", "Einmal pro Runde kannst du es statt eines Schusses einschalten. Drei gegnerische Züge lang schießt es ab, was auf dich zukommt. Die Dicke Bombe schadet dir trotzdem, wenn sie dabei nah über dir hochgeht. Gegen den Luftschlag und gegen Bohrer unter der Erde hilft es nicht."),
            new Entry(Cannon.GUNSHIP, "AC-130", "Sinkt dein Leben auf 25 oder weniger, bekommst du sie einmal pro Runde. Sie fliegt über das ganze Spielfeld, wirft auf jeden Gegner eine Granate und schießt mit dem MG. Das MG schadet nur wenig, dafür kann kein Abwehrgeschütz es aufhalten."),
            new Entry(CLOUD, "Wolken", "Manchmal ziehen Wolken mit einem Spezialgeschoss vorbei. Schieß hindurch, dann gehört es dir. Dein Geschoss fliegt weiter."),
            new Entry(HEART, "Herz", "Steckt manchmal in einer Wolke. Schieß hindurch, dann bekommst du die Hälfte des vollen Lebens zurück. Fehlt dir nichts, bleibt es in der Wolke."),
            new Entry(CHUTE, FIRST, "Fallschirm", "Einen hat jeder von Anfang an, weitere stecken manchmal in Wolken. Wird der Boden unter dir weggesprengt, öffnet er sich von selbst, und du landest ohne Schaden. Gegen das Grundwasser hilft er nicht."),
            new Entry(CHUTE, SECOND, "Fallschirm", "Einen hat jeder von Anfang an, weitere stecken manchmal in Wolken. Wird der Boden unter dir weggesprengt, öffnet er sich von selbst, und du landest ohne Schaden."),
            new Entry(HILL, "Landschaft", "Jede Explosion sprengt Boden weg, was darüber lag, rutscht nach. So lässt sich auch der Hügel abtragen. Fällt eine Kanone tief, schadet ihr das."),
            new Entry(POOL, FIRST, "Grundwasser", "Unten im Boden steht Wasser. Wird die Erde unter einer Kanone so weit weggesprengt, dass sie darin versinkt, ertrinkt sie, egal wie viel Leben sie noch hat."),
            new Entry(SPIRIT, "Geist", "Ist deine Kanone zerstört, fliegst du als Geist weiter: Zieh irgendwo, um zu fliegen. „Wind“ bläst alle Geschosse und andere Geister in deiner Nähe von dir weg, danach brauchst du drei Sekunden Luft."),
            new Entry(HOME, "Zwei Teams", "Beide sind gleich groß, der Computer füllt auf. Vor jeder Runde wird neu ausgelost. Ist dein Team dran, zielen alle darin gleichzeitig, jeder hat einen Schuss. Eigene Treffer schaden dem Team nur halb."),
            new Entry(CROWN, "Krone", "Tragen alle im Siegerteam, auch in einem anderen Spiel."),
            new Entry(LOSER, "Startitem", "Wer gewinnt, sucht sich eine Sorte aus und bekommt zwei davon. Nach drei Niederlagen in Folge gibt es zwei Sorten, aber auch eine Regenwolke."),
            new Entry(FLOOD, "Schluss", "Nach sieben Zügen je Team richten Treffer doppelten Schaden an. Nach fünfzehn gewinnt das Team mit mehr Leben.")
    }, {
            new Entry(DEPTHS3, FIRST, "Zielen", "Tipp einen Gegner oder die Basis an, dann ist sie das Ziel. Tippen aufs Meer schießt dorthin, ziehen verschiebt die Stelle vorher. Die Punkte zeigen die Flugbahn."),
            new Entry(DEPTHS3, SECOND | FOURTH, "Zielen und ausweichen", "Die Geschütze drehen langsamer als der Blick und reichen nur so weit wie die Bögen auf dem Wasser. Schlachtschiff: vorn und hinten je zwei Kanonen, quer zum Ziel schießen alle. Zerstörer: Torpedos nach beiden Seiten. U-Boot: nur genau nach vorn und hinten. Torpedos laufen geradeaus, an der Blasenspur siehst du sie und kannst abdrehen."),
            new Entry(DECK, FOURTH, "Flugzeugträger", "Jedes Team hat höchstens einen, und nur einmal pro Runde. Nimmt ihn kein Mensch, fährt ihn ein Computer im Team. Er ist langsam und träge und hat nur leichte Geschütze gegen Flugzeuge. Rechts unten startest du ein Flugzeug. Solange du fliegst, fährt er von allein: Auf der großen Karte gibst du ihm eine Route. Mit „Träger“ bist du sofort wieder auf der Brücke, und dein Flugzeug kommt allein zurück."),
            new Entry(WING, FOURTH, "Jäger", "Schnell und wendig, stark gegen Flugzeuge. Schiffen schadet er kaum. Seine Munition geht nicht aus."),
            new Entry(WING + 1, FOURTH, "Bomber", "Vier leichte Bomben gegen Schiffe und Basis. Der Ring auf dem Wasser zeigt, wo die nächste einschlägt."),
            new Entry(WING + 2, FOURTH, "Torpedobomber", "Ein schwerer Torpedo, der großen Schiffen sehr schadet. Er läuft geradeaus: Flieg auf den Vorhaltepunkt zu und wirf ihn nah am Ziel ab."),
            new Entry(WING + 3, FOURTH, "Aufklärer", "Schnell, aber unbewaffnet gegen Flugzeuge: Vor Jägern hilft nur der Weg zum Träger. Sieht am weitesten und findet getauchte U-Boote, wenn er nah dran ist, nur nicht am Grund. Dreimal Wasserbomben an Bord."),
            new Entry(FLAG, FOURTH, "Starten und landen", "Wer auf ein neues Schiff wartet, kann statt dessen ein Flugzeug vom Träger des Teams nehmen. Nah am Träger erscheint in der Mitte „Landen“, der Rest geht von selbst. Nur dort gibt es neue Bomben und Torpedos. Danach startest du wieder oder wählst etwas anderes. Wer etwas getroffen hat und landet, bekommt 2 Münzen. Ein Abschuss kostet dich 2."),
            new Entry(CRASH, FOURTH, "Träger versenkt", "Dann gibt es keinen neuen. Wer in der Luft ist, darf seine Bomben noch abwerfen und fliegt danach aus dem Seegebiet, Jäger schon nach wenigen Sekunden. Dann wählst du wieder ein Schiff."),
            new Entry(GUN, FOURTH, "Flugabwehr", "Alle Schiffe und beide Basen schießen mit leichten Geschützen von selbst auf Flugzeuge in der Nähe, U-Boote nur aufgetaucht. Das hält sie nicht lange auf: Wirklich gefährlich sind ihnen nur Jäger."),
            new Entry(FLEET, FIRST | SECOND | FOURTH, "Schiffe", "Schlachtschiff schlägt Zerstörer, Zerstörer schlägt U-Boot, U-Boot schlägt Schlachtschiff. Nach jedem Untergang wählst du neu."),
            new Entry(FLEET, FIRST, "Schlachtschiff", "Langsam und stark gepanzert. Kurz auf „Feuer“ tippen schießt eine der drei Kanonen ab, lang halten alle zusammen, und jede lädt für sich nach. Es schießt am weitesten, seine Granaten schaden Basen und Zerstörern sehr. Gegen getauchte U-Boote ist es wehrlos."),
            new Entry(FLEET, SECOND | FOURTH, "Schlachtschiff", "Langsam und stark gepanzert. Kurz auf „Feuer“ tippen schießt eine der sechs Kanonen ab, lang halten alle, die das Ziel erreichen: vier vorn, zwei hinten. Jede lädt für sich nach. Es schießt weiter, als es sieht: Späher, Radar und Sonar helfen ihm. Gegen getauchte U-Boote ist es wehrlos."),
            new Entry(FLEET + 1, FIRST, "Zerstörer", "Schnell und vielseitig: Torpedos gegen Schiffe und U-Boote, Wasserbomben gegen U-Boote. Getauchte U-Boote ortet er, wenn er fast darüber ist; leuchtet „Wasserb.“ grün, triffst du. Sein Geschütz schießt auf das Ziel von selbst weiter, schadet der Basis aber nur wenig."),
            new Entry(FLEET + 1, SECOND | FOURTH, "Zerstörer", "Schnell und vielseitig. Nach jeder Seite schießt er einen Fächer aus drei leichten Torpedos: kurz tippen für einen engen, halten und loslassen für einen breiten Teppich. Dazu Wasserbomben: Getauchte U-Boote ortet er, wenn er fast darüber ist. Ein gelber Ring zeigt die Stelle, wird er grün, triffst du. Sein Geschütz schadet der Basis nur wenig."),
            new Entry(FLEET + 2, FIRST, "U-Boot", "Zwei Torpedos, für Schlachtschiffe besonders gefährlich. Tief getaucht sehen es nur U-Boote auf ähnlicher Tiefe und Zerstörer, die fast darüber sind. Wer schießt, verrät sich kurz, und wer mit voller Kraft taucht, ist zu hören. Die Luft reicht 150 Sekunden, dann taucht es von selbst auf. Das kleine Deckgeschütz geht nur ganz aufgetaucht und richtet wenig Schaden an."),
            new Entry(FLEET + 2, SECOND | FOURTH, "U-Boot", "Vorn und hinten je zwei Torpedos, drei Treffer versenken ein Schlachtschiff. Gegen Zerstörer steigen sie auch aus mittlerer Tiefe auf, brauchen dafür aber etwas Abstand. Tief getaucht sehen es nur U-Boote auf ähnlicher Tiefe und Zerstörer, die fast darüber sind. Wer schießt, verrät sich kurz, und wer mit voller Kraft taucht, ist zu hören. Die Luft reicht 150 Sekunden, dann taucht es von selbst auf. Das kleine Deckgeschütz geht nur ganz aufgetaucht und richtet wenig Schaden an."),
            new Entry(FLEET + 2, THIRD, "Dein U-Boot", "Vorn und hinten je zwei Torpedos, zwei Treffer versenken ein anderes U-Boot. Die Luft reicht 150 Sekunden, dann taucht es von selbst auf. Das kleine Deckgeschütz geht nur ganz aufgetaucht und richtet wenig Schaden an."),
            new Entry(MURK, THIRD, "Suchen und verstecken", "Andere siehst du nur aus der Nähe und auf ähnlicher Tiefe. Wer schießt, verrät sich kurz, und wer mit voller Kraft taucht, ist zu hören. Schleich dich mit halber Kraft an und wechsle die Tiefe. Torpedos anderer fallen erst auf, wenn sie nah sind."),
            new Entry(FLAG, THIRD, "Wieder auftauchen", "Wer versenkt wird, bekommt nach 4 Sekunden ein neues Boot, weit weg von den anderen und kurz geschützt."),
            new Entry(Sea.SONAR, FIRST | SECOND | FOURTH, "Sonar", "Hat jedes Schiff, ein Ping lädt 45 Sekunden. Er zeigt deinem Team alle Gegner im weiten Umkreis, auch getauchte, aber nur dort, wo sie in diesem Moment waren. Vorsicht: Er verrät auch, wo du bist."),
            new Entry(Sea.SONAR, THIRD, "Sonar", "Ein Ping lädt 45 Sekunden. Er zeigt dir alle im weiten Umkreis, aber nur dort, wo sie in diesem Moment waren. Vorsicht: Er verrät allen, wo du bist."),
            new Entry(MURK, FIRST | SECOND | FOURTH, "Nebel des Krieges", "Gegner siehst du nur in der Nähe eines Schiffs, der Basis oder einer Bohrinsel deines Teams. Auf der Karte ist dieser Bereich hell. Wer schießt, ist weiter zu sehen, und fremde Torpedos fallen erst auf, wenn sie nah sind. Spähe, bevor du losfährst."),
            new Entry(WRECK, FIRST | SECOND | FOURTH, "Trefferzonen", "Treffer können Teile beschädigen: am Heck Ruder und Maschine, in der Mitte die Maschine, am Bug die Waffen. Dann lenkt das Schiff träge, fährt langsam oder kann nicht schießen. Die Mannschaft repariert eines nach dem anderen in 22 Sekunden, bei Basis und eigenen Bohrinseln dreimal so schnell. Antippen bestimmt, was zuerst drankommt."),
            new Entry(WRECK, THIRD, "Trefferzonen", "Treffer können Ruder, Maschine, Bug- oder Heckrohre beschädigen. Die Mannschaft repariert eines nach dem anderen in 22 Sekunden, an einer Bohrinsel dreimal so schnell. Antippen bestimmt, was zuerst drankommt."),
            new Entry(COURSE, "Autopilot", "Öffne die große Karte, wähle „Route“ und tipp bis zu acht Wegpunkte nacheinander an. Dein Schiff fährt sie ab und hält am letzten. Tempo, Tiefe und Waffen bedienst du weiter selbst. Sobald du selbst lenkst oder stoppst, schaltet er sich ab."),
            new Entry(FLAG, FIRST | SECOND | FOURTH, "Befehle", "Öffne die große Karte, wähle „Angreifen“, „Verteidigen“ oder „Sammeln“ und tipp eine Stelle an. Dein Team sieht dort eine Minute lang eine Fahne, und Computer im Team fahren hin."),
            new Entry(HARBOR, FIRST | SECOND | FOURTH, "Basis", "Ein Küstengeschütz beschützt sie. Jedes versenkte Schiff kostet sie etwas Kraft. Liegt ein gegnerisches Schlachtschiff davor, dauert es länger, bis neue Schiffe auslaufen."),
            new Entry(FLEET + 1, FIRST | SECOND, "Schiff tauschen", "Nah an der eigenen Basis erscheint oben „Schiff tauschen“. Der Schaden kommt anteilig mit, und die Waffen müssen erst laden."),
            new Entry(FLEET + 1, FOURTH, "Schiff tauschen", "Nah an der eigenen Basis erscheint oben „Schiff tauschen“. Der Schaden kommt anteilig mit, und die Waffen müssen erst laden. In ein Flugzeug kannst du nur umsteigen, wenn euer Träger schwimmt und dein Schiff keinen Schaden hat."),
            new Entry(RIG, FIRST | SECOND | FOURTH, "Bohrinsel", "Lege dich zehn Sekunden lang davor, um sie einzunehmen, solange kein Gegner dabei ist. Eure Bohrinseln reparieren eure Schiffe. Wer mehr davon hält, schwächt nach und nach die gegnerische Basis."),
            new Entry(RIG, THIRD, "Bohrinsel", "Gehört niemandem. In ihrer Nähe kannst du einkaufen, und beschädigte Teile sind schneller repariert. Liegst du aufgetaucht direkt daneben, wird auch der Rumpf geflickt."),
            new Entry(FLOTSAM, FIRST | SECOND | FOURTH, "Items kaufen", "Zu Beginn suchst du dir eines gratis aus. Danach gibt es sie bei der eigenen Basis und an jeder Bohrinsel: Tipp dort auf „Kaufen“ oder nutze die Wartezeit nach dem Untergang. Jedes versenkte Schiff bringt 3 Münzen, ein Item kostet 1 bis 3. Drei passen an Bord und kommen nacheinander dran. Von Radar, Panzerung und Volle Kraft läuft immer nur eines."),
            new Entry(FLOTSAM, THIRD, "Items kaufen", "Zu Beginn suchst du dir eines gratis aus. Danach gibt es sie an jeder Bohrinsel: Tipp dort auf „Kaufen“ oder nutze die Wartezeit nach dem Untergang. Jedes versenkte Boot bringt 3 Münzen, ein Item kostet 1 bis 3. Drei passen an Bord und kommen nacheinander dran. Von Radar, Panzerung und Volle Kraft läuft immer nur eines."),
            new Entry(Sea.RADAR, FIRST | SECOND | FOURTH, "Radarkarte", "50 Sekunden lang zeigt die Karte deinem Team alle Schiffe über Wasser."),
            new Entry(Sea.RADAR, THIRD, "Radarkarte", "50 Sekunden lang zeigt dir die Karte jeden, der gerade aufgetaucht ist."),
            new Entry(Sea.PLANE, "Wasserbombenflugzeug", "Fliegt über das ganze Meer und wirft Wasserbomben auf gegnerische U-Boote."),
            new Entry(Sea.SMOKE, "Nebelwand", "Wer darin steckt, ist nur aus der Nähe zu sehen."),
            new Entry(Sea.REPAIR, "Reparatur", "Flickt mehr als die Hälfte des Schiffs und alle beschädigten Teile und füllt beim U-Boot die Luft auf."),
            new Entry(Sea.MINES, FIRST | SECOND | FOURTH, "Seeminen", "Drei Minen knapp unter der Oberfläche. Eigene Schiffe fahren gefahrlos darüber."),
            new Entry(Sea.MINES, THIRD, "Seeminen", "Drei Minen knapp unter der Oberfläche. Dir selbst tun sie nichts."),
            new Entry(Sea.ARMOR, "Panzerung", "25 Sekunden lang nur halber Schaden."),
            new Entry(Sea.TURBO, "Volle Kraft", "20 Sekunden lang viel schneller."),
            new Entry(Sea.FAN, FIRST, "Torpedofächer", "Drei Torpedos auf verschiedenen Tiefen, auch vom Schlachtschiff aus."),
            new Entry(Sea.FAN, SECOND | FOURTH, "Torpedofächer", "Drei Torpedos auf einmal, auch vom Schlachtschiff aus. Der Zerstörer schießt damit fünf."),
            new Entry(Sea.FAN, THIRD, "Torpedofächer", "Drei Torpedos auf einmal, ohne die Rohre zu leeren."),
            new Entry(CROWN, FIRST | SECOND | FOURTH, "Krone", "Tragen alle im Siegerteam, auch in einem anderen Spiel."),
            new Entry(CROWN, THIRD, "Krone", "Trägt, wer zuletzt gewonnen hat, auch in einem anderen Spiel."),
            new Entry(LOSER, "Startitem", "Wer gewinnt, sucht sich eins aus und hat es in der nächsten Runde zusätzlich an Bord. Nach drei Niederlagen in Folge gibt es zwei, aber auch eine Regenwolke."),
            new Entry(FLOOD, FIRST | SECOND | FOURTH, "Schluss", "Nach sechseinhalb Minuten zählen Treffer auf Basen doppelt, nach zehneinhalb vierfach. Nach 15 Minuten gewinnt das Team, dessen Basis mehr Kraft hat."),
            new Entry(FLOOD, THIRD, "Schluss", "Hat nach 15 Minuten niemand genug versenkt, gewinnt, wer die meisten hat. Bei Gleichstand gewinnt niemand.")}, {
            new Entry(1, "Malen", "30 Sekunden. Was du malst, soll der Nächste erkennen: also keine Buchstaben und keine Zahlen. Wer früher fertig ist, tippt auf „Fertig“. Sind es alle, geht es sofort weiter."),
            new Entry(4, "Raten", "30 Sekunden. Du siehst nur das Bild, nicht den Begriff. Was du schreibst, malt der Nächste, auch wenn es ganz falsch ist. Genau das macht es lustig."),
            new Entry(5, "Weitergeben", "Zu zweit wird einmal gemalt und einmal geraten, zu sechst wandert jeder Begriff durch alle Hände. Jeder bekommt jeden Begriff genau einmal."),
            new Entry(3, "Nichts eingefallen?", "Macht nichts. Der Nächste bekommt dann, was davor kam, und die Kette geht weiter. Auch wenn jemand mittendrin geht."),
            new Entry(6, "Nur mit Menschen", "Ab zwei Spielern. Computer können nicht malen, deshalb kommt das Spiel in der Party nur dran, wenn mindestens zwei da sind."),
            new Entry(CROWN, "Keine Wertung", "Krone und Pechsträhne aus anderen Spielen bleiben, wie sie sind. In der Party sucht sich danach aus, wer vorher etwas zugut hatte.")}, {
            new Entry(DICE, "Zufall", "Nie zweimal hintereinander dasselbe Spiel. Am Ende jeder Runde steht unten, was als Nächstes kommt. Mit „Dabei“ im Menü lässt du Spiele weg, mindestens zwei bleiben."),
            new Entry(CROWN, "Krone und Siege", "Der Sieger trägt die Krone im nächsten Spiel, und alle Siege zählen zusammen. Beim Kart gewinnt der beste Mitspieler, auch wenn der Computer vorneweg fährt."),
            new Entry(LOSER, "Pechsträhne", "Drei Niederlagen in Folge zählen über alle Spiele. Die Regenwolke bleibt bis zum nächsten Sieg."),
            new Entry(FLAG, "Modi", "Jedes Spiel läuft so, wie du es in seinem eigenen Menü eingestellt hast: Luftkampf mit oder ohne Teams, Schatzinsel normal oder lang, Seeschlacht in 2D, 3D oder als U-Boot-Jagd. Wie sich die Modi spielen, steht in der Erklärung zu jedem Spiel."),
            new Entry(BOX, "Startitems", "Der Sieger sucht sich eins aus, passend zum nächsten Spiel. Pechvögel bekommen zwei, im Bogenkampf einen Spezialpfeil und dafür mehr Herzen.")
    }};

    private static final String[] NAMES = {"Du", "Ben", "Mia", "Leo", "Oma", "Tim"};

    private final Session session = new Session(new Mesh(1, "Du", () -> 0), () -> 0, new Random(1));
    private final GameView game;
    private final RaceView race;
    private final ArenaView arena;
    private final FlightView flight;
    private final TreasureView treasure;
    private final CannonView cannon;
    private final SeaView sea;
    private final SketchView sketch;
    private final Figures figures = new Figures();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF area = new RectF();
    private final float dp;

    GuideArt(Context c, boolean pad, int size) {
        dp = c.getResources().getDisplayMetrics().density;
        game = new GameView(c, session, null);
        race = new RaceView(c, session, null);
        arena = new ArenaView(c, session, null);
        flight = new FlightView(c, session, null);
        flight.setControls(pad, size);
        treasure = new TreasureView(c, session, null);
        cannon = new CannonView(c, session, null);
        sea = new SeaView(c, session, null);
        sketch = new SketchView(c, session, null);
        sea.setControls(size);
        treasure.setControls(pad, size);
        game.setControls(pad, size);
        race.setControls(pad, size, Race.FULL);
        arena.setControls(pad, size);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** Dauert beim Rennen einen Moment, deshalb nebenher aufrufen. */
    void prepare(int kind) { if (kind == Game.RACE) race.prepare(Track.get(0)); }

    // ---- Gestellte Szenen ----

    /** Zeichnet die Szene in der Groesse w mal h mit Nummern. */
    void scene(Canvas c, int kind, int mode, int w, int h) {
        session.view = new Session.View(kind == Game.BOMBER ? bombs() : kind == Game.RACE ? karts() : kind == Game.FLIGHT ? planes(mode) : kind == Game.TREASURE ? settlers(mode) : kind == Game.CANNON ? cannons(mode) : kind == Game.SEA ? mode == 0 ? fleet() : ocean(mode) : kind == Game.SKETCH ? pictures(mode) : archers(), 0, NAMES, false);
        android.view.View v = kind == Game.BOMBER ? game : kind == Game.RACE ? race : kind == Game.FLIGHT ? flight : kind == Game.TREASURE ? treasure : kind == Game.CANNON ? cannon : kind == Game.SEA ? sea : kind == Game.SKETCH ? sketch : arena;
        v.layout(0, 0, w, h);
        if (kind == Game.ARENA) arena.reset();
        if (kind == Game.TREASURE) treasure.reveal(9);
        if (kind == Game.ARENA) arena.pose();
        v.draw(c);
        float[] at = kind == Game.BOMBER ? game.spots() : kind == Game.RACE ? race.spots() : kind == Game.FLIGHT ? flight.spots() : kind == Game.TREASURE ? treasure.spots() : kind == Game.CANNON ? cannon.spots() : kind == Game.SEA ? sea.spots() : kind == Game.SKETCH ? sketch.spots() : arena.spots();
        for (int i = 0; i < at.length / 2; i++) number(c, i + 1, at[2 * i], at[2 * i + 1]);
    }

    private void number(Canvas c, int n, float x, float y) {
        paint.setColor(0xFF14181C);
        c.drawCircle(x, y, 17 * dp, paint);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(x, y, 15 * dp, paint);
        text.setTextSize(20 * dp);
        text.setColor(0xFF14181C);
        c.drawText(String.valueOf(n), x, y + 7 * dp, text);
    }

    private static void line(Pen p, int color, int width, int... xy) {
        p.color = color;
        p.width = width;
        p.down(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) for (int k = 1; k <= 12; k++) p.move(xy[i - 2] + (xy[i] - xy[i - 2]) * k / 12f, xy[i - 1] + (xy[i + 1] - xy[i - 1]) * k / 12f);
        p.up();
    }

    private static void ring(Pen p, int color, int width, int x, int y, int rx, int ry) {
        p.color = color;
        p.width = width;
        p.down(x + rx, y);
        for (int i = 1; i <= 48; i++) p.move(x + rx * (float) Math.cos(i * Math.PI / 24), y + ry * (float) Math.sin(i * Math.PI / 24));
        p.up();
    }

    /** Ein Leuchtturm, wie ihn jemand in einer halben Minute malt. */
    private static void lighthouse(Pen p) {
        for (int i = 0; i < 5; i++) line(p, 10, 2, 0, 640 + i * 30, 300, 655 + i * 26, 620, 640 + i * 30, 1020, 655 + i * 26);
        line(p, 0, 1, 420, 620, 470, 260, 580, 260, 630, 620, 420, 620);
        for (int i = 0; i < 3; i++) line(p, 5, 2, 462 - i * 13, 350 + i * 95, 588 + i * 13, 350 + i * 95);
        line(p, 7, 2, 495, 215, 555, 215);
        line(p, 0, 1, 470, 260, 470, 180, 525, 120, 580, 180, 580, 260);
        line(p, 7, 1, 620, 200, 900, 120);
        line(p, 7, 1, 625, 225, 910, 250);
        line(p, 7, 1, 430, 200, 160, 120);
        ring(p, 2, 1, 830, 420, 45, 20);
    }

    /** Was man darin sehen kann. */
    private static void rocket(Pen p) {
        line(p, 2, 1, 430, 520, 430, 260, 512, 110, 594, 260, 594, 520, 430, 520);
        ring(p, 11, 1, 512, 300, 42, 42);
        line(p, 5, 2, 420, 440, 340, 560, 430, 530);
        line(p, 5, 2, 604, 440, 684, 560, 594, 530);
        line(p, 6, 2, 470, 570, 450, 690);
        line(p, 7, 2, 512, 570, 512, 720);
        line(p, 6, 2, 554, 570, 574, 690);
        for (int i = 0; i < 6; i++) line(p, 7, 0, 130 + i % 3 * 50, 120 + i * 90, 160 + i % 3 * 50, 120 + i * 90);
    }

    /** Malpost: selbst beim Malen, beim Raten oder in der Vorfuehrung. */
    private Game pictures(int mode) {
        Sketch g = new Sketch();
        g.game = 77 + mode;
        for (int s = 0; s < 4; s++) g.join(s).id = s + 1;
        g.newRound(new Random(3));
        for (int i = 0; i < 4; i++) g.order[i] = i;
        g.words = new String[] {"Leuchtturm", "Giraffe", "Regenschirm", "Pirat"};
        while (g.stage != Sketch.WORK) g.advance(new Random(1));
        Pen first = mode == 0 ? sketch.pen : new Pen();
        first.follow(g, 0);
        if (first.busy(g, 0)) lighthouse(first);
        for (int i = 0; i < 9; i++) g.mail(0, first.mail(g, 0));
        if (mode == 0) {
            g.timer = 11 * Game.RATE;
            g.artists[2].done = true;
            return g;
        }
        g.album[1] = new Sketch.Work(Sketch.TEXT, "Rakete".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Pen second = new Pen();
        Sketch blank = new Sketch();
        for (int i = 0; i < 2; i++) blank.join(i).id = i + 1;
        blank.newRound(new Random(1));
        while (blank.stage != Sketch.WORK) blank.advance(new Random(1));
        second.follow(blank, 0);
        if (second.busy(blank, 0)) rocket(second);
        Sketch.Work drawn = new Sketch.Work(Sketch.INK, second.sheet());
        if (mode == 1) { // Platz 0 hat im zweiten Schritt den Begriff von Platz 3
            g.step = 1;
            g.album[3 * Game.SLOTS] = drawn;
            g.timer = 17 * Game.RATE;
            sketch.pen.follow(g, 0);
            sketch.pen.busy(g, 0);
            if (sketch.pen.text().isEmpty()) for (char c : "Raket".toCharArray()) sketch.pen.type(c);
            return g;
        }
        g.album[2] = drawn;
        g.step = 4;
        g.stage = Sketch.SHOW;
        g.at = 2;
        g.timer = 5;
        return g;
    }

    private static Game bombs() {
        World w = new World();
        Random random = new Random(2);
        for (int s = 0; s < 4; s++) w.join(s).id = s + 1;
        w.newRound(random);
        for (int i = 0; i < 1200 && (w.phase == Game.COUNTDOWN || i < 420 && w.alive() == 4); i++) {
            for (int s = 0; s < 4 && w.phase == Game.PLAY; s++) w.apply(s, Rival.think(w, s, random));
            w.advance(random);
        }
        World.Player me = w.players[0];
        me.remotes = 2;
        World.Bomb b = new World.Bomb(me.y / World.UNIT * World.W + me.x / World.UNIT, World.FUSE, 0, 2);
        b.remote = true;
        w.bombs.add(b);
        return w;
    }

    private static Game karts() {
        Race r = new Race();
        Random random = new Random(6);
        for (int s = 0; s < Game.SLOTS; s++) r.join(s).id = s + 1;
        r.newRound(random);
        while (r.phase == Game.COUNTDOWN) r.advance(random);
        r.clock = 900;
        Track t = r.track();
        for (int s = 0; s < Game.SLOTS; s++) {
            Race.Kart k = r.karts[s];
            int at = t.ramps[0] - 9 + (s == 0 ? 0 : 4 * s - 1);
            float side = s == 0 ? 0 : (s % 2 * 2 - 1) * 14;
            k.x = t.beside(at, side, true);
            k.y = t.beside(at, side, false);
            k.angle = k.course = t.dir[at];
            k.speed = Race.TOP;
            k.lap = 2;
            k.place = s == 0 ? 6 : 6 - s;
            k.z = s == 2 ? 9 : s == 3 ? 11 : s == 4 ? 3 : 0;
        }
        r.karts[0].item = Race.BALL;
        r.karts[0].item2 = Race.TURBO;
        r.karts[0].item3 = Race.SHIELD;
        return r;
    }

    private static Game archers() {
        Arena a = new Arena();
        Random random = new Random(3);
        for (int s = 0; s < 4; s++) a.join(s).id = s + 1;
        a.newRound(random);
        while (a.phase == Game.COUNTDOWN) a.advance(random);
        Ground g = a.ground();
        float x = g.barrels[0], y = g.barrels[1] + 0.5f;
        a.quivers.clear();
        float[] places = {-4, 2, 4, 6.5f};
        for (int s = 0; s < 4; s++) {
            Arena.Fighter f = a.fighters[s];
            f.x = Ground.wrap(x + places[s]);
            f.y = y;
            f.air = 0;
            if (s > 0) f.face = -1;
        }
        Arena.Fighter me = a.fighters[0];
        me.special = Arena.TRIPLE;
        me.extra = 3;
        me.aim = true;
        me.angle = 236;
        me.power = 46;
        a.fighters[1].ice = 60;
        a.fighters[2].small = 200;
        a.quivers.add(new float[] {Ground.wrap(x - 1.5f), y - 0.6f, Arena.PLAIN});
        a.quivers.add(new float[] {Ground.wrap(x + 0.6f), y - 5, Arena.ICE});
        return a;
    }

    static Flight planes(int mode) {
        Flight f = new Flight();
        f.count(sizes(Game.FLIGHT, mode, 4));
        Random random = new Random(7);
        for (int s = 0; s < 4; s++) f.join(s).id = s + 1;
        f.newRound(random);
        while (f.phase == Game.COUNTDOWN) f.advance(random);
        f.number = 4;
        f.clock = 900;
        Flight.Plane me = f.planes[0];
        float[] places = {-16, 2, -3, 14}, heights = {13, 11, 20, 7}, turns = {-0.1f, 2.9f, -0.5f, 2.6f};
        if (mode == 0) {
            me.home = f.planes[1].home;
            f.planes[1].home = f.wrap(me.home + 30);
        }
        for (int s = 0; s < 4; s++) {
            Flight.Plane p = f.planes[s];
            p.x = f.wrap(me.home + places[s] + 4);
            p.y = heights[s];
            p.angle = turns[s];
            p.safe = 0;
        }
        me.bombs = 2;
        f.planes[1].type = Flight.FIGHTER;
        f.planes[2].type = Flight.BOMBER_PLANE;
        me.heat = 55;
        f.planes[1].hp = 4;
        for (int i = 0; i < 4; i++) {
            Flight.Bullet b = new Flight.Bullet();
            b.angle = me.angle;
            b.x = f.wrap(me.x + 4 + i * 3.2f);
            b.y = me.y - 0.3f - i * 0.33f;
            f.bullets.add(b);
        }
        return f;
    }

    /** Eine kleine Siedlung am Fluss, nach ein paar Minuten. */
    static Treasure settlers(int mode) {
        Treasure t = new Treasure();
        t.count(sizes(Game.TREASURE, mode, 4));
        Random random = new Random(5);
        for (int s = 0; s < 4; s++) t.join(s).id = s + 1;
        t.newRound(random);
        while (t.phase == Game.COUNTDOWN) t.advance(random);
        Treasure.Settler me = t.settlers[0];
        me.wood = me.stone = 40;
        for (int i = 0; i < 3000 && (i < 1500 || !t.atHome(me)); i++) {
            t.apply(0, Digger.think(t, 0, random));
            t.advance(random);
        }
        me.wood = 34;
        me.stone = 21;
        me.coins = 47;
        for (int dir = 0; dir < 32 && t.reach(me) < 0; dir++) me.face = dir;
        return t;
    }

    /** Mitten im Duell: ein Krater im Huegel, eine Wolke mit Bohrer, ein Geschoss in der Luft. */
    static Cannon cannons(int mode) {
        Cannon w = new Cannon();
        w.count(sizes(Game.CANNON, mode, 4));
        Random random = new Random(4);
        for (int s = 0; s < 4; s++) w.join(s).id = s + 1;
        w.newRound(random);
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        int mine = w.guns[0].side;
        for (int i = 0; i < 2500 && (i < 900 || w.side != mine || !w.shells.isEmpty() || w.rest > 0); i++) {
            for (int s = 0; s < 4; s++) {
                w.guns[s].hp = Math.max(60 - s * 9, w.guns[s].hp);
                if (w.turn(s)) w.apply(s, Gunner.think(w, s, random));
            }
            w.advance(random);
        }
        Cannon.Gun me = w.guns[0];
        me.angle = me.side == 0 ? 330 : Cannon.HALF_TURN - 330;
        me.power = 190;
        me.fired = false;
        me.stock[Cannon.CLUSTER] = 2;
        me.stock[Cannon.DRILL] = 1;
        me.stock[Cannon.BIG] = 1;
        w.wind = 6;
        w.timer = 14 * Game.RATE;
        w.clouds.clear();
        w.clouds.add(new float[] {me.side == 0 ? 84 : 36, 36, 0, Cannon.DRILL});
        w.booms.clear();
        return w;
    }

    /** Ein Zerstoerer mitten im Gefecht, vor ihm ein Schlachtschiff, darunter ein U-Boot. */
    static Sea fleet() {
        Sea w = new Sea();
        w.size = 4;
        Random random = new Random(4);
        for (int s = 0; s < 4; s++) w.join(s).id = s + 1;
        w.newRound(random);
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        w.number = 0;
        w.clock = 70 * Game.RATE;
        w.base[0] = w.full * 3 / 4;
        w.base[1] = w.full / 2;
        int mate = -1, foe = -1, deep = -1;
        for (int s = 1; s < 4; s++) if (w.mates(0, s)) mate = s; else if (foe < 0) foe = s; else deep = s;
        for (Sea.Ship p : w.ships) if (p != null) p.safe = 0;
        Sea.Ship me = w.ships[0];
        int way = Sea.ahead(me.side);
        float x = w.rig(1) - 26 * way;
        put(me, Sea.DESTROYER, x, 0, way);
        put(w.ships[mate], Sea.SUB, x + 24 * way, 12, way);
        put(w.ships[foe], Sea.BATTLESHIP, x + 46 * way, 0, -way);
        put(w.ships[deep], Sea.SUB, x + 9 * way, 6.4f, -way);
        me.item = Sea.SMOKE;
        w.apply(foe, Sea.FIRE);
        w.apply(0, Sea.CHARGE);
        w.apply(mate, Sea.TORPEDO);
        for (int i = 0; i < 16; i++) w.advance(random);
        me.rack = 0;
        return w;
    }

    /** Dasselbe in 3D: der Zerstoerer im Team oder das U-Boot auf der Jagd. */
    static Sea ocean(int mode) {
        Sea w = new Sea();
        w.count(sizes(Game.SEA, mode, 4));
        Random random = new Random(4);
        for (int s = 0; s < 4; s++) w.join(s).id = s + 1;
        w.newRound(random);
        for (Sea.Ship p : w.ships) if (p != null) p.picked = true;
        while (w.phase == Game.COUNTDOWN) w.advance(random);
        w.number = 0;
        w.clock = 70 * Game.RATE;
        w.base[0] = w.full * 3 / 4;
        w.base[1] = w.full / 2;
        Sea.Ship me = w.ships[0];
        int way = Sea.ahead(me.side);
        float x = w.rig(1) - 40 * way;
        float[][] places = {{0, 0}, {34, -24}, {52, 16}, {24, 26}};
        for (int s = 0; s < 4; s++) {
            Sea.Ship p = w.ships[s];
            boolean mate = s == 0 || w.mates(0, s);
            put(p, mode == 2 ? Sea.SUB : s == 0 ? Sea.DESTROYER : mate ? Sea.SUB : Sea.BATTLESHIP, x + places[s][0] * way, mode == 2 ? s == 0 ? 0 : 1.2f * s : mate && s > 0 ? 1 : 0, 1);
            p.z = places[s][1];
            p.angle = (way > 0 ? 0 : (float) Math.PI) + (s == 0 ? 0 : 0.8f * s);
            p.safe = 0;
            p.v = 0.1f;
            p.downs = s % 3;
        }
        if (mode == 3) { // im Bomber ueber dem Schlachtschiff, der eigene Traeger ist nah
            me.type = Sea.CARRIER;
            me.hp = Sea.HULL[Sea.CARRIER];
            me.x = x - 30 * way;
            me.z = 24;
            Flyer f = w.flyers[0] = new Flyer();
            f.kind = Flyer.BOMBER;
            f.side = me.side;
            f.x = x + 5 * way;
            f.y = -17;
            f.angle = me.angle;
            f.v = Flyer.SPEED[f.kind];
            f.thrust = 1;
            f.hp = Flyer.HULL[f.kind];
            f.load = 3;
            f.safe = 60;
            for (int s = 1; s < 4; s++) if (!w.mates(0, s)) {
                w.ships[s].x = x + 44 * way;
                w.ships[s].z = 2;
                break;
            }
        }
        me.item = mode == 2 ? Sea.MINES : Sea.SMOKE;
        me.coins = 3;
        me.broken[Sea.ENGINE] = 300;
        me.fixing = Sea.ENGINE;
        for (int i = 0; i < 12; i++) w.advance(random);
        if (w.flyers[0] != null) w.flyers[0].safe = 0; // sonst blinkt es
        return w;
    }

    private static void put(Sea.Ship p, int type, float x, float y, int dir) {
        p.type = type;
        p.hp = Sea.HULL[type] * 3 / 4;
        p.x = x;
        p.y = y;
        p.dir = dir;
    }

    /** Name eines Eintrags. */
    static String name(int game, int kind) {
        for (Entry e : ENTRIES[game]) if (e.kind == kind) return e.title;
        return "";
    }

    // ---- Zeichen ----

    void icon(Canvas c, int page, int kind, float x, float y, float r) {
        paint.setStyle(Paint.Style.FILL);
        if (kind < 100) {
            if (page == Game.BOMBER) game.drawPrize(c, kind, x, y, r);
            else if (page == Game.RACE) race.drawItem(c, kind, x, y, r);
            else if (page == Game.FLIGHT) flight.icon(c, kind, x, y, r);
            else if (page == Game.TREASURE) treasure.icon(c, kind, x, y, r);
            else if (page == Game.CANNON) cannon.icon(c, kind, x, y, r);
            else if (page == Game.SEA) sea.icon(c, kind, x, y, r);
            else if (page == Game.SKETCH) sketch.icon(c, kind, x, y, r);
            else arena.icon(c, kind, x, y, r);
            return;
        }
        switch (kind) {
            case CRATE:
                box(c, x, y, r * 0.85f, r * 0.85f, 0xFFB9854F);
                stroke(0xFF7A5230, r * 0.14f);
                c.drawRect(x - r * 0.75f, y - r * 0.75f, x + r * 0.75f, y + r * 0.75f, paint);
                c.drawLine(x - r * 0.7f, y - r * 0.7f, x + r * 0.7f, y + r * 0.7f, paint);
                c.drawLine(x + r * 0.7f, y - r * 0.7f, x - r * 0.7f, y + r * 0.7f, paint);
                break;
            case SPIRIT:
                figures.spirit(c, 2, x, y, r * 0.75f, World.RIGHT, 215);
                break;
            case LOSER:
                figures.figure(c, 0, x, y + r * 0.25f, r * 0.62f, World.RIGHT, 0, true);
                figures.misery(c, x, y + r * 0.25f, r * 0.62f, World.RIGHT, 0);
                break;
            case TYPE:
            case TYPE + 1:
            case TYPE + 2:
            case TYPE + 3:
                flight.sample(c, 10 + kind - TYPE, x, y, r);
                break;
            case DECK: sea.sample(c, Sea.CARRIER, x, y, r); break;
            case WING: case WING + 1: case WING + 2: case WING + 3: sea.sampleWing(c, kind - WING, x, y, r); break;
            case FLEET:
            case FLEET + 1:
            case FLEET + 2:
                sea.sample(c, kind - FLEET, x, y, r);
                break;
            case HARBOR:
                icon(c, page, HOME, x, y, r);
                break;
            case MURK: // Sichtkreis im dunklen Meer
                box(c, x, y, r * 0.95f, r * 0.75f, 0xFF0F2A3A);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF2A6B8C);
                c.drawCircle(x - r * 0.3f, y, r * 0.6f, paint);
                shape(c, 0xFF4A90E8, x + r * 0.05f, y, x - r * 0.5f, y + r * 0.22f, x - r * 0.5f, y - r * 0.22f);
                word(c, "?", x + r * 0.62f, y + r * 0.22f, r * 0.65f, 0xFFE8574A);
                break;
            case WRECK: // Schraubenschluessel auf Rot
                box(c, x, y, r * 0.9f, r * 0.6f, 0xFFFFD45A);
                box(c, x, y, r * 0.82f, r * 0.52f, 0xFF7A2A20);
                box(c, x - r * 0.15f, y + r * 0.26f, r * 0.45f, r * 0.1f, 0xFFFFD45A);
                word(c, "Ruder", x, y + r * 0.05f, r * 0.45f, 0xFFFFFFFF);
                break;
            case COURSE: // drei Wegpunkte
                box(c, x, y, r * 0.95f, r * 0.75f, 0xFF2A6B8C);
                shape(c, 0xFF7ED36B, x - r * 0.65f, y + r * 0.42f, x - r * 0.1f, y - r * 0.38f, x + r * 0.65f, y + r * 0.12f, x + r * 0.65f, y + r * 0.24f, x - r * 0.08f, y - r * 0.24f, x - r * 0.57f, y + r * 0.48f);
                paint.setColor(0xFFFFFFFF);
                c.drawCircle(x - r * 0.6f, y + r * 0.44f, r * 0.14f, paint);
                c.drawCircle(x - r * 0.08f, y - r * 0.32f, r * 0.14f, paint);
                c.drawCircle(x + r * 0.62f, y + r * 0.18f, r * 0.14f, paint);
                break;
            case FLAG:
                box(c, x - r * 0.35f, y, r * 0.06f, r * 0.85f, 0xFFFFFFFF);
                shape(c, 0xFFFF7A50, x - r * 0.3f, y - r * 0.85f, x + r * 0.7f, y - r * 0.45f, x - r * 0.3f, y - r * 0.05f);
                break;
            case DEPTHS3: // Seekarte mit zwei Schiffen
                box(c, x, y, r * 0.95f, r * 0.75f, 0xFF1F5673);
                box(c, x - r * 0.85f, y, r * 0.12f, r * 0.75f, 0xFFC9B27A);
                box(c, x + r * 0.85f, y, r * 0.12f, r * 0.75f, 0xFFC9B27A);
                shape(c, 0xFF4A90E8, x + r * 0.05f, y - r * 0.35f, x - r * 0.55f, y - r * 0.1f, x - r * 0.4f, y - r * 0.55f);
                shape(c, 0xFFE8574A, x - r * 0.1f, y + r * 0.35f, x + r * 0.5f, y + r * 0.55f, x + r * 0.5f, y + r * 0.12f);
                break;
            case RIG:
                sea.sampleRig(c, x, y, r);
                break;
            case FLOTSAM:
                sea.icon(c, Sea.REPAIR, x, y - r * 0.15f, r * 0.7f);
                box(c, x, y + r * 0.7f, r * 0.95f, r * 0.22f, 0xFF2E8FB5);
                break;
            case STALLED:
                c.save();
                c.rotate(65, x, y);
                flight.sample(c, 12, x, y, r);
                c.restore();
                break;
            case CLOUD:
            case MIST:
            case GUN:
                flight.sample(c, kind - CLOUD, x, y, r);
                break;
            case HOME:
                box(c, x - r * 0.2f, y + r * 0.35f, r * 0.7f, r * 0.45f, 0xFF4FA8F0);
                box(c, x - r * 0.2f, y + r * 0.5f, r * 0.42f, r * 0.3f, 0xFF27485F);
                box(c, x + r * 0.7f, y + r * 0.1f, r * 0.2f, r * 0.7f, 0xFF7C8A97);
                stroke(0xFFDCE4EA, r * 0.08f);
                c.drawLine(x + r * 0.7f, y - r * 0.6f, x + r * 0.7f, y - r * 0.95f, paint);
                shape(c, 0xFF4FA8F0, x + r * 0.7f, y - r * 0.95f, x + r * 1.1f, y - r * 0.8f, x + r * 0.7f, y - r * 0.6f);
                break;
            case CHUTE:
                stroke(0xFFE8EDF1, r * 0.07f);
                for (int i = -1; i <= 1; i++) c.drawLine(x + i * r * 0.8f, y - r * 0.2f, x + i * r * 0.25f, y + r * 0.45f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFE2503F);
                area.set(x - r * 0.85f, y - r, x + r * 0.85f, y + r * 0.6f);
                c.drawArc(area, 180, 180, true, paint);
                flight.icon(c, Flight.TWIN, x, y + r * 0.65f, r * 0.35f);
                break;
            case POOL:
                paint.setColor(0xFF8A6242);
                c.drawRoundRect(x - r * 0.9f, y - r * 0.5f, x + r * 0.9f, y + r * 0.9f, r * 0.2f, r * 0.2f, paint);
                paint.setColor(0xFF3F8FD0);
                area.set(x - r * 0.65f, y - r * 0.8f, x + r * 0.65f, y + r * 0.7f);
                c.drawArc(area, 0, 180, true, paint);
                paint.setColor(0xFFCFEAFB);
                c.drawRect(x - r * 0.65f, y - r * 0.1f, x + r * 0.65f, y + r * 0.03f, paint);
                break;
            case HILL:
                box(c, x, y, r, r, 0xFFA9D3EE);
                shape(c, 0xFF8A6242, x - r, y + r, x - r, y + r * 0.4f, x - r * 0.45f, y - r * 0.55f, x - r * 0.2f, y - r * 0.5f, x, y + r * 0.1f, x + r * 0.35f, y - r * 0.1f, x + r * 0.55f, y - r * 0.4f, x + r, y + r * 0.45f, x + r, y + r);
                stroke(0xFF69AE48, r * 0.16f);
                c.drawLine(x - r * 0.9f, y + r * 0.28f, x - r * 0.48f, y - r * 0.5f, paint);
                c.drawLine(x + r * 0.6f, y - r * 0.33f, x + r * 0.9f, y + r * 0.25f, paint);
                break;
            case CRASH:
                for (int i = 0; i < 3; i++) {
                    paint.setColor(i == 0 ? 0xFFE2503F : i == 1 ? 0xFFFFA23A : 0xFFFFF1B0);
                    c.drawCircle(x, y, r * (0.9f - i * 0.28f), paint);
                }
                break;
            case DICE:
                box(c, x, y, r * 0.8f, r * 0.8f, 0xFFF4F1E6);
                paint.setColor(0xFFE2503F);
                for (int i = -1; i <= 1; i++) c.drawCircle(x + i * r * 0.45f, y + i * r * 0.45f, r * 0.15f, paint);
                for (int i = -1; i <= 1; i += 2) c.drawCircle(x + i * r * 0.45f, y - i * r * 0.45f, r * 0.15f, paint);
                break;
            case CROWN:
                figures.crown(c, x, y + r * 1.25f, r * 1.2f);
                break;
            case BOX:
                box(c, x, y, r * 0.8f, r * 0.8f, 0xFFF2A33A);
                box(c, x, y, r * 0.65f, r * 0.65f, 0xFFFFD98A);
                text.setTextSize(r * 1.3f);
                text.setColor(0xFFB3541E);
                c.drawText("?", x, y + r * 0.46f, text);
                break;
            case RAMP:
                for (int i = 0; i < 6; i++) {
                    float a = -1 + i / 3f, b = -1 + (i + 1) / 3f;
                    shape(c, i % 2 == 0 ? 0xFFF2F0E6 : 0xFFE2503F, x + a * r, y + r * 0.6f, x + b * r, y + r * 0.6f, x + b * r * 0.7f, y - r * 0.4f, x + a * r * 0.7f, y - r * 0.4f);
                }
                break;
            case HOLE:
                road(c, x, y, r);
                c.save();
                box(c, x, y, r, r * 0.3f, 0xFF3C8FD6);
                c.restore();
                stroke(0xFFFFD21F, r * 0.1f);
                c.drawLine(x - r, y + r * 0.36f, x + r, y + r * 0.36f, paint);
                break;
            case CUT:
                box(c, x, y, r, r, 0xFF5FA845);
                stroke(0xFFB68E5C, r * 0.25f);
                c.drawLine(x - r * 0.5f, y + r * 0.7f, x - r * 0.5f, y - r * 0.7f, paint);
                stroke(0xFF6A6F78, r * 0.42f);
                area.set(x - r * 1.05f, y - r * 0.68f, x + r * 0.7f, y + r * 0.68f);
                c.drawArc(area, -78, 156, false, paint);
                break;
            case PAD:
                road(c, x, y, r);
                box(c, x, y, r * 0.55f, r * 0.7f, 0xFFFFB02E);
                stroke(0xFFE2403A, r * 0.16f);
                for (int i = 0; i < 2; i++) {
                    float low = y + (i - 0.1f) * r * 0.45f;
                    c.drawLine(x - r * 0.35f, low, x, low - r * 0.35f, paint);
                    c.drawLine(x + r * 0.35f, low, x, low - r * 0.35f, paint);
                }
                break;
            case ROLLER:
                road(c, x, y, r);
                race.boulder(c, 0, x, y + r * 0.6f, r * 0.62f, 0);
                break;
            case ICE:
                road(c, x, y, r);
                box(c, x, y, r * 0.8f, r * 0.62f, 0xFFB4ECFF);
                stroke(0xFFFFFFFF, r * 0.09f);
                c.drawLine(x - r * 0.4f, y + r * 0.2f, x - r * 0.05f, y - r * 0.3f, paint);
                c.drawLine(x + r * 0.05f, y + r * 0.3f, x + r * 0.4f, y - r * 0.2f, paint);
                break;
            case DRIFT:
                road(c, x, y, r);
                for (int e = -1; e <= 1; e += 2) {
                    stroke(0xFF14181C, r * 0.16f);
                    area.set(x + e * r * 0.3f - r * 0.9f, y - r * 0.7f, x + e * r * 0.3f + r * 0.5f, y + r * 1.1f);
                    c.drawArc(area, -60, 95, false, paint);
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF5CC8FF);
                c.drawCircle(x - r * 0.2f, y + r * 0.6f, r * 0.17f, paint);
                paint.setColor(0xFFFF7A2B);
                c.drawCircle(x + r * 0.45f, y + r * 0.6f, r * 0.2f, paint);
                break;
            case HEART:
                for (int i = 0; i < 3; i++) arena.heart(c, x + (i - 1) * r * 0.66f, y, r * 0.3f, 0xFFE23B4E);
                break;
            case QUIVER:
                stroke(0xFFE8D9B5, r * 0.13f);
                for (int i = -1; i <= 1; i++) c.drawLine(x + i * r * 0.18f, y, x + i * r * 0.36f, y - r * 0.75f, paint);
                stroke(0xFFE2503F, r * 0.2f);
                for (int i = -1; i <= 1; i++) c.drawLine(x + i * r * 0.32f, y - r * 0.62f, x + i * r * 0.37f, y - r * 0.8f, paint);
                box(c, x, y + r * 0.3f, r * 0.36f, r * 0.55f, 0xFF8A5A30);
                break;
            case STEPS:
                box(c, x + r * 0.62f, y, r * 0.38f, r, 0xFF66727E);
                stroke(0xFFE8D2A6, r * 0.15f);
                for (int i = 0; i < 3; i++) c.drawLine(x - r * (0.6f - i * 0.12f), y + r * (0.65f - i * 0.6f), x + r * 0.3f, y + r * (0.6f - i * 0.6f), paint);
                break;
            case BARREL:
                box(c, x, y, r * 0.62f, r * 0.85f, 0xFFB23A2E);
                paint.setColor(0xFF6E2219);
                c.drawRect(x - r * 0.66f, y - r * 0.5f, x + r * 0.66f, y - r * 0.33f, paint);
                c.drawRect(x - r * 0.66f, y + r * 0.33f, x + r * 0.66f, y + r * 0.5f, paint);
                shape(c, 0xFFFFD45A, x, y - r * 0.27f, x + r * 0.27f, y + r * 0.2f, x - r * 0.27f, y + r * 0.2f);
                break;
            case WEIGHT:
                stroke(0xFFD9B77E, r * 0.12f);
                c.drawLine(x, y - r, x, y - r * 0.2f, paint);
                shape(c, 0xFF56636F, x - r * 0.4f, y - r * 0.2f, x + r * 0.4f, y - r * 0.2f, x + r * 0.75f, y + r * 0.8f, x - r * 0.75f, y + r * 0.8f);
                break;
            case TORCH:
                stroke(0xFF8A6236, r * 0.2f);
                c.drawLine(x, y + r * 0.1f, x, y + r * 0.9f, paint);
                paint.setStyle(Paint.Style.FILL);
                arena.flame(c, x, y, r * 0.55f, 0);
                break;
            case TARGET:
                for (int i = 0; i < 3; i++) {
                    paint.setColor(i == 1 ? 0xFFFFFFFF : 0xFFE2403A);
                    c.drawCircle(x, y, r * (0.85f - i * 0.28f), paint);
                }
                break;
            case SPRING:
                box(c, x, y + r * 0.4f, r * 0.28f, r * 0.45f, 0xFFF1E3C8);
                area.set(x - r * 0.85f, y - r * 0.7f, x + r * 0.85f, y + r * 0.9f);
                paint.setColor(0xFFE2503F);
                c.drawArc(area, 180, 180, true, paint);
                paint.setColor(0xFFFFFFFF);
                c.drawCircle(x - r * 0.35f, y - r * 0.18f, r * 0.13f, paint);
                c.drawCircle(x + r * 0.2f, y - r * 0.34f, r * 0.16f, paint);
                break;
            case LIGHT:
                figures.spirit(c, 1, x - r * 0.3f, y, r * 0.5f, World.RIGHT, 215);
                for (int i = 3; i > 0; i--) {
                    paint.setColor(i == 1 ? 0xFFFFFFFF : i == 2 ? 0x809FF3FF : 0x309FF3FF);
                    c.drawCircle(x + r * 0.55f, y - r * 0.2f, r * 0.14f * i, paint);
                }
                break;
            case FLOOD:
                box(c, x, y, r, r, 0xFFA9CBE0);
                box(c, x, y + r * 0.35f, r, r * 0.65f, 0xFF2F7FD0);
                stroke(0xFFFFFFFF, r * 0.13f);
                c.drawLine(x, y + r * 0.6f, x, y - r * 0.6f, paint);
                c.drawLine(x - r * 0.3f, y - r * 0.3f, x, y - r * 0.6f, paint);
                c.drawLine(x + r * 0.3f, y - r * 0.3f, x, y - r * 0.6f, paint);
                break;
            default: // POINTER
                for (int i = 0; i < 2; i++) {
                    float py = y + (i - 0.5f) * r * 0.95f;
                    shape(c, Figures.COLORS[i + 1], x + r * 0.7f, py, x - r * 0.5f, py - r * 0.42f, x - r * 0.2f, py, x - r * 0.5f, py + r * 0.42f);
                }
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void road(Canvas c, float x, float y, float r) { box(c, x, y, r, r, 0xFF6A6F78); }

    private void word(Canvas c, String s, float x, float y, float size, int color) {
        text.setColor(color);
        text.setTextSize(size);
        text.setTextAlign(Paint.Align.CENTER);
        c.drawText(s, x, y, text);
    }

    private void box(Canvas c, float x, float y, float halfW, float halfH, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        float round = Math.min(halfW, halfH) * 0.2f;
        c.drawRoundRect(x - halfW, y - halfH, x + halfW, y + halfH, round, round, paint);
    }

    private void shape(Canvas c, int color, float... p) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        path.rewind();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        path.close();
        c.drawPath(path, paint);
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }
}
