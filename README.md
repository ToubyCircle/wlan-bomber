# WLAN-Bomber

Labyrinth-Spiel mit Bomben für 2 bis 4 Spieler auf Android. Kein Server im Internet, kein Konto.

## Spielen

1. `wlan-bomber.apk` aus **Releases** auf allen Geräten installieren und öffnen.
2. Berechtigungen erlauben. Bluetooth, WLAN und Standort einschalten.
3. Die Geräte finden sich von selbst. Sobald zwei da sind, kann jeder „Spiel starten“ antippen.

**Steuerung:** links ziehen zum Laufen, rechts tippen für eine Bombe. Tastatur und Gamepad gehen auch (Pfeile oder WASD, Leertaste oder A).

**In Kisten stecken:**

- mehr Bomben gleichzeitig (bis 6)
- mehr Reichweite (bis 8 Felder)
- mehr Tempo (5 Stufen)
- Schild, hält einen Treffer ab

Wer als Letzter übrig ist, gewinnt die Runde. Nach 2 Minuten wachsen die Wände von außen zu. Danach startet von selbst die nächste Runde, die Siege werden gezählt. Wer später dazukommt, schaut zu und spielt ab der nächsten Runde mit.

## Verbindung

Übernommen aus WLAN-Funk: gemeinsames WLAN oder Hotspot, Wi-Fi Direct und Bluetooth (Google Nearby) gleichzeitig, jedes Gerät ist Relais. Während einer Partie ruht die Suche, damit nichts stockt.

- Am flüssigsten läuft es im selben WLAN oder über einen Hotspot, über Bluetooth reagieren die Mitspieler etwas später.
- WLAN-Funk vorher ausschalten: Beide Apps benutzen sonst gleichzeitig Wi-Fi Direct und stören sich.
- WLANs mit Client-Isolation (oft Gäste-WLANs) blockieren den Weg über WLAN.

## Technik

- `World.java`: Spielregeln, 30 Schritte pro Sekunde, nur ganze Zahlen
- `Session.java`: Ein Gerät führt das Spiel und schickt jedes Mal den ganzen Stand, die anderen ihre Eingaben. Die eigene Figur läuft ohne Wartezeit und wird abgeglichen. Fällt das führende Gerät aus, übernimmt nach etwa 1,5 Sekunden ein anderes.
- `Mesh.java`, `Net.java`, `Direct.java`, `NearbyLinks.java`: Verbindung, UDP-Port 47475
- `GameView.java`: Zeichnen, Steuerung, Klänge
- Jeder Push auf `main` prüft den Code, baut die APK und lässt zwei Emulatoren gegeneinander spielen (`ci/`). Nur wenn alles besteht, erscheint sie unter **Releases**.
- `app/debug.keystore` ist ein reiner Test-Schlüssel.
