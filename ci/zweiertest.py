"""Zwei Exemplare der App spielen gegeneinander, erst im WLAN, dann ohne."""
import os, re, subprocess, sys, threading, time

from emu import APP, Device

SDK = os.environ.get('ANDROID_HOME') or os.environ['ANDROID_SDK_ROOT']
IMAGE = 'system-images;android-34;google_apis;x86_64'
anna, ben = Device('emulator-5554'), Device('emulator-5556')

def boot_second():
    subprocess.run(f'echo no | $(ls -d {SDK}/cmdline-tools/*/bin/avdmanager | head -1) create avd --force -n zwei --package "{IMAGE}"', shell=True)
    log = open('emu2.log', 'w')
    subprocess.Popen([SDK + '/emulator/emulator', '-port', '5556', '-avd', 'zwei', '-no-window', '-gpu', 'swiftshader_indirect',
                      '-no-snapshot', '-noaudio', '-no-boot-anim', '-partition-size', '2048', '-memory', '2048'], stdout=log, stderr=log)
    for _ in range(150):
        if ben.shell('getprop', 'sys.boot_completed').strip() == '1': break
        time.sleep(2)
    else:
        sys.exit('zweiter Emulator startet nicht:\n' + open('emu2.log').read()[-3000:])
    time.sleep(60)  # nach dem Start noch stark ausgelastet

def calm():
    """Der ausgelastete Emulator meldet manchmal, dass das System nicht reagiert."""
    for d in (anna, ben):
        if 'responding' in d.text(): d.tap('Wait')

failed = []
ben_name = 'Ben'

def check(ok, what):
    print(('OK   ' if ok else 'FEHLT ') + what, flush=True)
    if not ok: failed.append(what)

def meet(way, seconds):
    """Wartet, bis beide einander sehen und starten koennen."""
    start = time.time()
    while time.time() - start < seconds:
        calm()
        a, b = anna.text(), ben.text()
        if f'{ben_name} ({way}' in a and f'Anna ({way}' in b and all('Bereit' in t and 'verbindet' not in t for t in (a, b)):
            print('ZWEI verbunden ueber', way, 'nach', int(time.time() - start), 's', flush=True)
            return True
        time.sleep(3)
    print('UI Anna:', anna.text(), '\nUI Ben:', ben.text(), flush=True)
    return False

def size(phone):
    a, b = sorted(int(v) for v in re.findall(r'\d+', phone.shell('wm', 'size').splitlines()[-1]))
    return b, a

def walk(phone, dx, dy, ms):
    w, h = size(phone)
    x, y, r = int(w * .15), int(h * .6), int(h * .2)
    phone.shell('input', 'swipe', str(x), str(y), str(x + dx * r), str(y + dy * r), str(ms))

def bomb(phone):
    w, h = size(phone)
    phone.shell('input', 'tap', str(int(w * .92)), str(int(h * .8)))

def play(name):
    """Ben startet, Anna bleibt auf ihrer eigenen Bombe stehen und verliert."""
    ben.tap('Bereit')
    ben.photo(name + '-bereit')
    anna.tap('Bereit')
    ok = anna.shows('Runde 1', 20) and ben.shows('Runde 1', 20)
    check(ok, name + ': beide sind im selben Spiel')
    if not ok: return
    check(ben.shows('2 übrig', 20), name + ': Runde laeuft')
    anna.photo(name + '-start')
    walk(ben, 0, -1, 900)
    ben.photo(name + '-gelaufen')
    bomb(anna)
    time.sleep(1)
    anna.photo(name + '-bombe'); ben.photo(name + '-bombe-ben')
    check(ben.shows('du lebst', 5) and (ben.shows('Du gewinnst!', 8) or ben.shows('Runde 2', 8)), name + ': Bombe wirkt auf beiden Geraeten')
    if name == 'ohne':
        for label, (x1, y1, x2, y2) in ben.screen():
            if 'Such dir ein Startitem' in label: ben.shell('input', 'tap', str((x1 + x2) // 2 + (y2 - y1) // 4), str(y1 + (y2 - y1) * 61 // 100))
        check(ben.shows('Du startest mit', 6), name + ': Startitem')
        ben.photo('startitem')
    check(anna.shows('Runde 2', 40), name + ': naechste Runde')

boot_second()
for phone, name in ((anna, 'Anna'), (ben, 'Ben')):
    phone.install()
    phone.shell('settings', 'put', 'global', 'device_name', name)
    phone.shell('settings', 'put', 'secure', 'immersive_mode_confirmations', 'confirmed')
    phone.start()
time.sleep(10); calm()
anna.photo('uebersicht')
check(anna.shows('4 Spieler', 5) and ' Computer:' in anna.text(), 'Spielerzahl voreingestellt')
for _ in range(2): anna.tap('Mehr Spieler')
check(anna.shows('Bomben, 6 Spieler', 5) and anna.shows('Kart, 4 Spieler', 5), 'Spielerzahl je Spiel getrennt')
anna.photo('kacheln')
for _ in range(2): anna.tap('Weniger Spieler')
for kind in ('Bomben', 'Kart', 'Bogen', 'Flug', 'Schatz', 'Kanonen', 'See'): # die Pruefungen unten rechnen mit zweien; Ben uebernimmt es von Anna
    anna.tap(kind + ', 4 Spieler')
    for _ in range(2): anna.tap('Weniger Spieler')
anna.tap('Bomben, 2 Spieler')
check(anna.shows('2 Spieler', 5), 'Spielerzahl eingestellt')
check(all('Bereit' in t or ' starten' in t for t in (anna.text(), ben.text())), 'Startknopf ohne Scrollen sichtbar')
for phone in (anna, ben): # beide wollen Rot; wer spaeter online war, bekommt seine zweite Wahl
    phone.tap('Figur')
    phone.tap('Kopf Frosch' if phone is anna else 'Kopf Einhorn')
    phone.tap('Farbe Rot')
    phone.tap('Farbe Türkis')
    check(phone.shows('Farbe Türkis, Priorität 2', 5), 'Farben mit Prioritaet: ' + phone.serial)
    phone.photo('figur-' + phone.serial)
    phone.tap('FERTIG')
anna.photo('menue-farben')
anna.tap('Steuerung')
check(anna.shows('Größe: 100', 8), 'Steuerung einstellbar')
for label, (x1, y1, x2, y2) in anna.screen():
    if label.startswith('Größe'): bar = (x1, y2 + (y2 - y1) // 2, x2)
anna.shell('input', 'tap', str(int(bar[0] + (bar[2] - bar[0]) * .8)), str(bar[1]))
time.sleep(1)
anna.photo('steuerung')
check('Größe: 100' not in anna.text() and 'Größe:' in anna.text(), 'Groesse geaendert')
check(anna.shows('Kart lenkt', 5), 'Lenkung einstellbar')
anna.tap('FERTIG')
anna.tap('So geht’s')
check(anna.shows('So geht das Spiel', 10), 'Erklaerseite Bomben')
time.sleep(3)
anna.photo('erklaerung-bomben')
anna.tap('Kart-Rennen')
check(anna.shows('So geht das Kart-Rennen', 10), 'Erklaerseite Kart')
time.sleep(8)
anna.photo('erklaerung-kart')
anna.tap('Bogenkampf')
check(anna.shows('So geht der Bogenkampf', 10), 'Erklaerseite Bogen')
time.sleep(3)
anna.photo('erklaerung-bogen')
anna.shell('input', 'swipe', '600', '600', '600', '100', '300')
time.sleep(2)
anna.photo('erklaerung-bogen2')
anna.tap('Luftkampf')
check(anna.shows('So geht der Luftkampf', 10), 'Erklaerseite Flug')
time.sleep(3)
anna.photo('erklaerung-flug')
anna.tap('Modus Zwei Teams')
check(anna.shows('Blau gegen Rot', 10), 'Erklaerseite Flug Teams')
anna.tap('Seeschlacht')
check(anna.shows('So geht die Seeschlacht', 10), 'Erklaerseite See')
for modus, satz in (('3D', 'hinter deinem Schiff'), ('U-Boot-Jagd', 'Alle fahren U-Boot'), ('3D mit Trägern', 'Flugzeugträger haben')):
    anna.tap('Modus ' + modus)
    check(anna.shows(satz, 10), 'Erklaerseite See ' + modus)
    time.sleep(4)
    anna.photo('erklaerung-see-' + modus.lower().replace(' ', '-').replace('ä', 'ae'))
anna.tap('Party')
check(anna.shows('So geht die Party', 10), 'Erklaerseite Party')
anna.photo('erklaerung-party')
anna.tap('Schließen')
check(anna.shows('Diagnose', 10), 'Erklaerseite geschlossen')
ok = meet('WLAN', 150)
check(ok, 'Im WLAN gefunden')
check(all(ben.shows(kind + ', 2 Spieler', 8) for kind in ('Bomben', 'Kart', 'Bogen', 'Flug', 'Schatz')), 'Einstellungen auf beiden Geraeten gleich')
if ok: play('wlan')

ben.tap('Menü'); ben.tap('Chat öffnen')
check(ben.shows('Nachricht an alle', 8), 'Chat aus dem Spiel geoeffnet')
ben.photo('chat')
ben.tap('Haha!')
check(anna.shows('Ben: Haha!', 5), 'Chat: Nachricht erscheint im Spiel')
anna.photo('chat-spiel')
check('warte auf' not in anna.text() and 'Runde' in anna.text(), 'Chat: Spiel laeuft weiter')
def talk(phone, other, name, where):
    """Haelt die Sprechtaste; beim anderen muss stehen, wer spricht."""
    for label, (x1, y1, x2, y2) in phone.screen():
        if label.startswith('Sprechen'): x, y = str((x1 + x2) // 2), str((y1 + y2) // 2)
    hold = subprocess.Popen(['adb', '-s', phone.serial, 'shell', 'input', 'swipe', x, y, x, y, '9000'])
    time.sleep(1)
    phone.photo('sprechen-' + where.replace(' ', '-'))
    check(other.shows(name + ' spricht', 7), 'Sprechen: kommt an, ' + where)
    other.photo('gehoert-' + where.replace(' ', '-'))
    hold.wait()
    time.sleep(1)
    check('spricht' not in other.text(), 'Sprechen: endet beim Loslassen, ' + where)
talk(ben, anna, 'Ben', 'im Spiel')
check('warte auf' not in anna.text() and 'Runde' in anna.text(), 'Sprechen: Spiel laeuft weiter')
ben.tap('Menü'); ben.tap('ZUM MENÜ')
check(ben.shows('WLAN-Games', 10), 'Zurueck ins Menue')
anna.tap('Menü'); anna.tap('ZUM MENÜ') # sie spielte gegen den Computer weiter
ben.photo('menue')
talk(anna, ben, 'Anna', 'im Menue')
ben.tap('Chat')
ben.tap('Nachricht an alle')
time.sleep(2)
ben.shell('input', 'text', 'Hallo%sAnna')
ben.photo('chat-tastatur')
ben.tap('Senden')
check(anna.shows('Ben: Hallo Anna', 6), 'Chat: getippte Nachricht kommt an')
check(ben.shows('Du: Hallo Anna', 5), 'Chat: Verlauf')
ben.tap('Schließen')
check(meet('WLAN', 60), 'Danach kann man wieder starten')
for label, (x1, y1, x2, y2) in ben.screen():
    if label == 'Ben':
        ben.shell('input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
time.sleep(2)
ben.shell('input', 'keyevent', 'KEYCODE_MOVE_END')
ben.shell('input', 'text', 'jamin')
ben.shell('input', 'keyevent', 'KEYCODE_ENTER')
time.sleep(2)
ben.photo('name')
ben_name = 'Benjamin'
check(anna.shows('Benjamin (WLAN', 15), 'Neuer Name kommt beim anderen an')
ben.tap('Bereit') # Anna tippt nicht, nach zehn Sekunden geht es trotzdem los
check(anna.shows('Runde 1', 35), 'Zweite Partie, ohne auf Anna zu warten')
time.sleep(5)
anna.shell('input', 'keyevent', 'KEYCODE_HOME')
check(ben.shows('Pause, warte auf Anna', 20), 'Spiel pausiert, wenn jemand fehlt')
ben.photo('pause')
time.sleep(5)
anna.start()
back = anna.shows('Runde 1', 30) and ben.shows('Runde 1', 10)
check(back and 'warte auf' not in ben.text() and 'du schaust zu' not in anna.text(), 'Danach spielen beide weiter')
anna.shell('am', 'force-stop', APP)
check(ben.shows('warte auf Anna', 20), 'Pause auch nach Absturz')
ben.tap('Menü'); ben.tap('ZUM MENÜ')
check(ben.shows('Gegen Computer starten', 60), 'Allein geht es zurueck zur Uebersicht')
ben.tap('Gegen Computer starten')
check(ben.shows('2 übrig', 20), 'Allein gegen den Computer')
time.sleep(3)
ben.photo('computer')
ben.tap('Menü')
check(ben.shows('Beim nächsten Öffnen', 8), 'Pause gegen den Computer')
ben.photo('pause-computer')
ben.tap('WEITERSPIELEN')
time.sleep(3)
check('Pause,' not in ben.text() and 'Runde 1' in ben.text(), 'Nach der Pause geht es weiter')
ben.shell('input', 'keyevent', 'KEYCODE_HOME')
time.sleep(4)
ben.shell('am', 'force-stop', APP) # so raeumt auch Android auf
ben.start()
check(ben.shows('Weiterspielen', 20) and 'Runde 1' in ben.text(), 'Spiel wartet nach dem Schliessen der App')
ben.photo('pause-zurueck')
ben.tap('Weiterspielen')
time.sleep(3)
check('Pause,' not in ben.text() and 'Runde 1' in ben.text(), 'Aufgehobenes Spiel laeuft weiter')
ben.tap('Menü'); ben.tap('ZUM MENÜ')
check(ben.shows('Gegen Computer starten', 20), 'Zurueck fuer die Spielerzahl')
ben.tap('Offline: Aus')
check(ben.shows('Offline: An', 10) and ben.shows('Offline, es wird nicht gesucht', 5), 'Offline-Modus an')
ben.photo('offline')
ben.tap('Gegen Computer starten')
check(ben.shows('2 übrig', 20), 'Offline gegen den Computer')
ben.tap('Menü'); ben.tap('ZUM MENÜ')
ben.tap('Offline: An')
check(ben.shows('Offline: Aus', 10), 'Offline-Modus aus')
for _ in range(3): ben.tap('Mehr Spieler')
ben.photo('spielerzahl')
ben.tap('Gegen Computer starten')
check(ben.shows('5 übrig', 20), 'Computer fuellen auf fuenf auf')
ben.photo('fuenf')
ben.tap('Menü'); ben.tap('ZUM MENÜ')
for _ in range(3): ben.tap('Weniger Spieler')
ben.tap('Gegen Computer starten')
time.sleep(3)
ben.tap('Menü'); ben.tap('ZUM MENÜ')
for phone in (anna, ben):
    for line in phone.shell('cmd', 'wifi', 'list-networks').splitlines():
        if re.match(r'\d+ ', line): phone.shell('cmd', 'wifi', 'forget-network', line.split()[0])
anna.start()
time.sleep(12)
ok = meet('', 240)
check(ok, 'Ohne WLAN gefunden')
for phone in (anna, ben): phone.diagnosis()
if ok: play('ohne')
# Kart-Rennen: Ben waehlt und startet, Anna faehrt mit und nach seinem Ausstieg allein weiter
ben.tap('Menü'); ben.tap('ZUM MENÜ')
anna.tap('Menü'); anna.tap('ZUM MENÜ')
if meet('', 90):
    ben.tap('Kart, 2 Spieler')
    ben.photo('auswahl')
    ben.tap('Bereit'); anna.tap('Bereit')
    check(anna.shows('Rennen 1', 20) and ben.shows('Rennen 1', 20), 'Kart: beide im Rennen')
    anna.shell('dumpsys', 'gfxinfo', APP, 'reset')
    check(anna.shows('Runde 1, Platz', 20), 'Kart: Rennen laeuft')
    anna.photo('kart-start')
    walk(anna, 1, 0, 1500)
    time.sleep(4)
    anna.photo('kart-anna'); ben.photo('kart-ben')
    for line in anna.shell('dumpsys', 'gfxinfo', APP).splitlines():
        if re.search('Total frames|Janky frames:|50th|90th', line): print('BILDER', line.strip())
    for l in anna.adb('logcat', '-d').splitlines():
        if 'Boden' in l: print('BILDER', l[-40:])
    ben.tap('Menü'); ben.tap('ZUM MENÜ')
    check(ben.shows('WLAN-Games', 10), 'Kart: zurueck ins Menue')
    time.sleep(3)
    check('Rennen 1' in anna.text() and 'warte auf' not in anna.text(), 'Kart: Anna faehrt weiter')
else: check(False, 'Kart: wieder gefunden')

# Bogenkampf: Anna verlaesst das Rennen, Ben startet den Kampf und schiesst
anna.tap('Menü'); anna.tap('ZUM MENÜ')
if meet('', 90):
    ben.tap('Bogen, 2 Spieler')
    ben.photo('auswahl3')
    ben.tap('Bereit'); anna.tap('Bereit')
    check(anna.shows('Kampf 1', 20) and ben.shows('Kampf 1', 20), 'Bogen: beide im Kampf')
    check(ben.shows('2 übrig', 20), 'Bogen: Kampf laeuft')
    w, h = size(ben)
    walk(ben, 1, 0, 700)
    time.sleep(1)
    def arrows():
        m = re.search(r'(\d+) Pfeile', ben.text())
        return int(m[1]) if m else None
    shot = False
    for attempt in range(3): # ein Koecher im falschen Moment oder ein Treffer der anderen verfaelscht die Zahl
        had = arrows()
        aim = subprocess.Popen(['adb', '-s', ben.serial, 'shell', 'input', 'swipe', str(int(w * .72)), str(int(h * .4)), str(int(w * .58)), str(int(h * .6)), '3500'])
        time.sleep(3)
        if attempt == 0: ben.photo('bogen-zielen')
        aim.wait()
        left = arrows()
        print('Pfeile vorher', had, 'nachher', left, flush=True)
        shot = had is not None and left == had - 1
        if shot: break
    check(shot, 'Bogen: Ziehen und Loslassen schiesst')
    ben.photo('bogen-schuss'); anna.photo('bogen-anna')
    ben.tap('Menü'); ben.tap('ZUM MENÜ')
    check(ben.shows('WLAN-Games', 10), 'Bogen: zurueck ins Menue')
else: check(False, 'Bogen: wieder gefunden')

# Luftkampf: Ben startet, lenkt und schiesst
anna.tap('Menü'); anna.tap('ZUM MENÜ')
if meet('', 90):
    ben.tap('Flug, 2 Spieler')
    ben.photo('auswahl4')
    ben.tap('Bereit'); anna.tap('Bereit')
    check(anna.shows('Flug 1', 20) and ben.shows('Flug 1', 20), 'Flug: beide in der Luft')
    w, h = size(ben)
    for d in (anna, ben): d.shell('input', 'tap', str(w // 2), str(int(h * .66))) # Karte in der Mitte: Bomber
    check(ben.shows('Bomber gewählt', 6) or ben.shows('Bomben 2', 6), 'Flug: Flugzeug gewaehlt')
    ben.photo('flug-wahl')
    check(ben.shows('2 Basen stehen', 20), 'Flug: Runde laeuft')
    ben.shell('dumpsys', 'gfxinfo', APP, 'reset')
    w, h = size(ben)
    hold = subprocess.Popen(['adb', '-s', ben.serial, 'shell', 'input', 'swipe', str(int(w * .15)), str(int(h * .7)), str(int(w * .2)), str(int(h * .6)), '4000'])
    time.sleep(3)
    ben.photo('flug-ben'); anna.photo('flug-anna')
    hold.wait()
    hot = False
    for _ in range(3): # Dauerfeuer, bis das MG zu heiss ist
        hold = subprocess.Popen(['adb', '-s', ben.serial, 'shell', 'input', 'swipe', str(int(w * .9)), str(int(h * .6)), str(int(w * .9)), str(int(h * .59)), '6000'])
        time.sleep(1)
        hot = hot or ben.shows('MG zu heiss', 5)
        hold.wait()
        if hot: break
    check(hot, 'Flug: Dauerfeuer ueberhitzt das MG')
    ben.photo('flug-mg')
    for line in ben.shell('dumpsys', 'gfxinfo', APP).splitlines():
        if re.search('Total frames|Janky frames:|50th|90th', line): print('BILDER Flug', line.strip())
    ben.tap('Menü'); ben.tap('ZUM MENÜ')
    check(ben.shows('WLAN-Games', 10), 'Flug: zurueck ins Menue')
    anna.tap('Menü'); anna.tap('ZUM MENÜ')
    check(anna.shows('WLAN-Games', 10), 'Teams: Anna auch im Menue')
    if meet('', 90):
        ben.tap('Modus: Jeder gegen jeden')
        check(anna.shows('Modus: Zwei Teams', 8), 'Teams: Modus auf beiden Geraeten gleich')
        ben.photo('teams-menue')
        ben.tap('Bereit'); anna.tap('Bereit')
        check(all(p.shows('Team ', 10) for p in (anna, ben)), 'Teams: beide eingeteilt')
        ben.photo('teams-wahl')
        check(ben.shows('eure Basis 6', 25) and anna.shows('eure Basis 6', 10), 'Teams: Runde laeuft mit gemeinsamer Basis')
        ben.photo('teams')
        ben.tap('Menü'); ben.tap('ZUM MENÜ')
        check(ben.shows('Modus: Zwei Teams', 10), 'Teams: zurueck ins Menue')
        ben.tap('Modus: Zwei Teams')
        check(ben.shows('Modus: Zufall', 8), 'Teams: danach kommt Zufall')
        ben.tap('Modus: Zufall')
        check(ben.shows('Modus: Jeder gegen jeden', 8), 'Teams: wieder der erste Modus')
    else: check(False, 'Teams: wieder gefunden')
else: check(False, 'Flug: wieder gefunden')

# Schatzinsel: Ben baut eine Huette, die von selbst Holz holt
anna.tap('Menü'); anna.tap('ZUM MENÜ')
if meet('', 90):
    ben.tap('Schatz, 2 Spieler')
    ben.tap('Modus: Normal')
    check(anna.shows('Modus: Langzeit', 8), 'Schatz: Langzeitmodus auf beiden Geraeten gleich')
    ben.photo('auswahl5')
    ben.tap('Bereit'); anna.tap('Bereit')
    check(anna.shows('Insel 1', 20) and ben.shows('Insel 1', 20), 'Schatz: beide auf der Insel')
    check(ben.shows('Holz 10, Stein 0', 20) and 'an der Basis' in ben.text(), 'Schatz: Runde laeuft')
    check(ben.shows('Schlüssel 0', 5) and anna.shows('Schlüssel 0', 5), 'Schatz: Runde im Langzeitmodus')
    ben.shell('dumpsys', 'gfxinfo', APP, 'reset')
    w, h = size(ben)
    unit = int(re.findall(r'\d+', ben.shell('wm', 'density'))[-1]) / 160
    ben.shell('input', 'tap', str(int(w - 142 * unit)), str(int(h - 42 * unit))) # Bauen
    time.sleep(1)
    ben.photo('schatz-bauen')
    def card(i): # sechs Haeuser und der Weg
        ben.shell('input', 'tap', str(int(w / 2 + min(98, (w / unit - 40) / 7) * (i - 3) * unit)), str(int(92 * unit)))
    card(0) # Holzfaeller
    check(ben.shows('Häuser 1', 6), 'Schatz: Haus gebaut')
    ben.shell('input', 'tap', str(int(w - 142 * unit)), str(int(h - 42 * unit)))
    check(any(re.search('Holz [1-9]', ben.text()) for _ in range(15)), 'Schatz: Holzfaeller arbeitet von selbst')
    ben.shell('input', 'tap', str(int(w - 142 * unit)), str(int(h - 42 * unit)))
    time.sleep(1)
    card(6) # Weg, entsteht beim Laufen
    walk(ben, 1, 0, 1500)
    time.sleep(1)
    ben.photo('schatz-ben'); anna.photo('schatz-anna')
    for line in ben.shell('dumpsys', 'gfxinfo', APP).splitlines():
        if re.search('Total frames|Janky frames:|50th|90th', line): print('BILDER Schatz', line.strip())
    ben.tap('Menü'); ben.tap('ZUM MENÜ')
    check(ben.shows('WLAN-Games', 10), 'Schatz: zurueck ins Menue')
else: check(False, 'Schatz: wieder gefunden')

# Kanonen: zwei gegeneinander, abwechselnd ein Schuss
anna.tap('Menü'); anna.tap('ZUM MENÜ')
if meet('', 90):
    ben.tap('Kanonen, ')
    ben.photo('auswahl6')
    ben.tap('Grundwasser: An')
    check(anna.shows('Grundwasser: Aus', 8), 'Kanonen: Grundwasser auf beiden Geraeten aus')
    ben.tap('Grundwasser: Aus')
    check(anna.shows('Modus: Zufall', 8), 'Kanonen: Zufall auf beiden Geraeten')
    ben.photo('zufall-menue')
    ben.tap('Bereit'); anna.tap('Bereit')
    time.sleep(2)
    ben.photo('zufall-runde')
    check(anna.shows('Kanonen 1', 20) and ben.shows('Kanonen 1', 20), 'Kanonen: beide im Duell')
    shots = 0
    ben.shell('dumpsys', 'gfxinfo', APP, 'reset')
    w, h = size(ben)
    unit = int(re.findall(r'\d+', ben.shell('wm', 'density'))[-1]) / 160
    for _ in range(24):
        for phone, other in ((anna, ben), (ben, anna)):
            if 'du kannst schießen' not in phone.text(): continue
            phone.shell('input', 'swipe', str(w // 2), str(h // 2), str(w // 2), str(int(h // 2 - 60 * unit)), '300') # steiler und kraeftiger
            phone.photo('kanonen-zielt')
            phone.shell('input', 'tap', str(int(w - 46 * unit)), str(int(h - 42 * unit)))
            time.sleep(0.8)
            other.photo('kanonen-schuss')
            if 'du kannst schießen' not in phone.text(): shots += 1
        if shots >= 3: break
    check(shots >= 3, f'Kanonen: abwechselnd geschossen ({shots})')
    for line in ben.shell('dumpsys', 'gfxinfo', APP).splitlines():
        if re.search('Total frames|Janky frames:|50th|90th', line): print('BILDER Kanonen', line.strip())
    ben.tap('Menü'); ben.tap('ZUM MENÜ')
    check(ben.shows('WLAN-Games', 10), 'Kanonen: zurueck ins Menue')
else: check(False, 'Kanonen: wieder gefunden')

# Malpost: jeder malt seinen Begriff, raet das Bild des anderen, dann kommt die Geschichte
anna.tap('Menü'); anna.tap('ZUM MENÜ')
if meet('', 90):
    ben.tap('Malpost, ')
    check(anna.shows('Stille Post mit Bildern', 8) and 'Weniger Spieler' not in anna.text(), 'Malpost: gewaehlt')
    ben.photo('malpost-menue')
    ben.tap('Bereit'); anna.tap('Bereit')
    both = (anna, ben)
    check(all(p.shows('Malpost. Male: ', 25) for p in both), 'Malpost: beide malen')
    w, h = size(ben)
    for p in both:
        for x1, y1, x2, y2 in ((.35, .7, .45, .3), (.45, .3, .55, .7), (.4, .55, .5, .55)):
            p.shell('input', 'swipe', str(int(w * x1)), str(int(h * y1)), str(int(w * x2)), str(int(h * y2)), '250')
    for p in both: p.photo('malpost-malen')
    for p in both: p.shell('input', 'keyevent', '66')
    check(all(p.shows('Was soll das sein', 45) for p in both), 'Malpost: beide raten')
    for p, word in ((anna, 'haus'), (ben, 'zelt')): p.shell('input', 'text', word)
    for p, word in ((anna, 'Haus'), (ben, 'Zelt')): check(p.shows('sein? ' + word, 6), 'Malpost: getippt ' + word)
    for p in both: p.photo('malpost-raten')
    for p in both: p.shell('input', 'keyevent', '66')
    check(all(p.shows('Malpost. Die Geschichte von', 45) for p in both), 'Malpost: Geschichte beginnt')
    told, seen, end = [set(), set()], set(), time.time() + 60
    while time.time() < end and not (told[0] and told[1]):
        for i, p in enumerate(both):
            t = p.text()
            if 'rät ' in t: told[i].add(re.search(r'rät (\w+)', t)[1])
            for part in ('Bild von', 'alles zusammen'):
                if part in t and part not in seen:
                    seen.add(part)
                    p.photo('malpost-' + part.split()[0].lower())
    check(all(told), f'Malpost: Geratenes zu sehen ({told})')
    ben.tap('Menü'); ben.tap('ZUM MENÜ')
    check(ben.shows('WLAN-Games', 10), 'Malpost: zurueck ins Menue')
else: check(False, 'Malpost: wieder gefunden')

# Seeschlacht: beide waehlen ein Schiff, fahren aufeinander zu und schiessen
anna.tap('Menü'); anna.tap('ZUM MENÜ')
if meet('', 90):
    ben.tap('See, ')
    ben.photo('auswahl7')
    ben.tap('Bereit'); anna.tap('Bereit')
    check(anna.shows('Seeschlacht 1', 20) and ben.shows('Seeschlacht 1', 20), 'See: beide auf dem Meer')
    w, h = size(ben)
    unit = int(re.findall(r'\d+', ben.shell('wm', 'density'))[-1]) / 160
    card = min(176, (w / unit - 24) / 3 - 8) + 8
    ben.shell('input', 'tap', str(int(w / 2 + card * unit)), str(int(h * .68))) # U-Boot
    anna.shell('input', 'tap', str(int(w / 2)), str(int(h * .68))) # Zerstoerer
    check(ben.shows('U-Boot gewählt', 5) or 'Basis Blau' in ben.text(), 'See: Schiff gewaehlt')
    ben.photo('see-wahl')
    ben.shell('input', 'tap', str(int(w / 2)), str(int(h * .68 - 100 * unit))) # Item in der Mitte
    check(ben.shows('Basis Blau', 25), 'See: es geht los')
    ben.shell('dumpsys', 'gfxinfo', APP, 'reset')
    for _ in range(5):
        for phone in (anna, ben):
            way = 1 if 'Team Blau' in phone.text() else -1
            phone.shell('input', 'swipe', str(int(126 * unit)), str(int(h - 40 * unit)), str(int((126 + 92 * way) * unit)), str(int(h - 40 * unit)), '600')
            time.sleep(2)
            phone.shell('input', 'swipe', str(int(w - 64 * unit)), str(int(h - 66 * unit)), str(int(w - 64 * unit)), str(int(h - 66 * unit)), '400')
        ben.photo('see-uboot'); anna.photo('see-zerstoerer')
    check('Seeschlacht 1' in anna.text() and 'Seeschlacht 1' in ben.text(), 'See: laeuft weiter')
    for line in ben.shell('dumpsys', 'gfxinfo', APP).splitlines():
        if re.search('Total frames|Janky frames:|50th|90th', line): print('BILDER See', line.strip())
    ben.tap('Menü'); ben.tap('ZUM MENÜ'); anna.tap('Menü'); anna.tap('ZUM MENÜ')
    check(meet('', 90), 'See: fuer 3D wieder gefunden')
    ben.tap('Ansicht: 2D')
    check(anna.shows('Ansicht: 3D', 8), 'See: 3D auf beiden Geraeten')
    ben.tap('Bereit'); anna.tap('Bereit')
    check(ben.shows('Seeschlacht 1', 20), 'See 3D: beide auf dem Meer')
    ben.shell('input', 'tap', str(int(w / 2 + card * unit)), str(int(h * .68)))
    anna.shell('input', 'tap', str(int(w / 2)), str(int(h * .68)))
    ben.shell('input', 'tap', str(int(w / 2)), str(int(h * .68 - 100 * unit)))
    check(ben.shows('Basis Blau', 25), 'See 3D: es geht los')
    ben.shell('dumpsys', 'gfxinfo', APP, 'reset')
    for phone in (anna, ben): phone.shell('input', 'tap', str(int(48 * unit)), str(int(h - 186 * unit))) # volle Fahrt
    ben.shell('input', 'tap', str(int(140 * unit)), str(int(h - 126 * unit))) # tief tauchen
    for _ in range(4):
        anna.shell('input', 'swipe', str(int(126 * unit)), str(int(h - 40 * unit)), str(int(190 * unit)), str(int(h - 40 * unit)), '1500')
        ben.shell('input', 'tap', str(int(w - 64 * unit)), str(int(h - 66 * unit)))
        anna.shell('input', 'tap', str(int(w - 64 * unit)), str(int(h - 66 * unit)))
        ben.photo('see3d-uboot'); anna.photo('see3d-zerstoerer')
    anna.shell('input', 'tap', str(int(w - 90 * unit)), str(int(90 * unit)))
    time.sleep(1)
    anna.photo('see3d-karte')
    anna.shell('input', 'tap', str(int(w / 2 - 60 * unit)), str(int(h / 2 - 40 * unit))) # Wegpunkt
    check(anna.shows('Autopilot', 6) or 'versenkt' in anna.text(), 'See 3D: Autopilot')
    chart = min(h - 104 * unit, (w - 60 * unit) / 1.6)
    anna.shell('input', 'tap', str(int(w / 2 - min(118 * unit, (w - 24 * unit) / 5))), str(int(68 * unit + (h - 104 * unit + chart) / 2))) # Angreifen
    anna.shell('input', 'tap', str(int(w / 2)), str(int(h / 2))) # Befehl auf die Mitte der grossen Karte
    check(anna.shows('Befehl Angreifen', 6) or 'versenkt' in anna.text(), 'See 3D: Befehl auf der Karte')
    time.sleep(1)
    anna.photo('see3d-befehl')
    check('Seeschlacht 1' in anna.text() and 'Seeschlacht 1' in ben.text(), 'See 3D: laeuft weiter')
    for line in ben.shell('dumpsys', 'gfxinfo', APP).splitlines():
        if re.search('Total frames|Janky frames:|50th|90th', line): print('BILDER See3D', line.strip())
    ben.tap('Menü'); ben.tap('ZUM MENÜ'); anna.tap('Menü'); anna.tap('ZUM MENÜ')
    check(meet('', 90), 'Jagd: wieder gefunden')
    ben.tap('Ansicht: 3D')
    check(anna.shows('Ansicht: 3D mit Trägern', 8), 'Traeger: auf beiden Geraeten')
    ben.tap('Bereit'); anna.tap('Bereit')
    check(ben.shows('Schiff wählen', 20), 'Traeger: Auswahl')
    step = min(176 * unit, (w - 24 * unit) / 4 - 8 * unit) + 8 * unit
    ben.shell('input', 'tap', str(int(w / 2 + 1.5 * step)), str(int(h * .68)))
    check(ben.shows('Flugzeugträger gewählt', 8), 'Traeger: gewaehlt')
    for phone in (anna, ben): phone.shell('input', 'tap', str(int(w / 2 + 10 * unit)), str(int(h * .68 - 100 * unit)))
    anna.shell('input', 'tap', str(int(w / 2 - 1.5 * step)), str(int(h * .68)))
    check(ben.shows('Basis Blau', 30) and 'Schiff 170' in ben.text(), 'Traeger: faehrt')
    ben.photo('traeger-ben')
    check(anna.shows('Tauschen möglich', 8), 'Tauschen: bei der Basis angeboten')
    anna.shell('input', 'keyevent', 'KEYCODE_C')
    time.sleep(1); anna.photo('tauschen')
    anna.shell('input', 'tap', str(int(w / 2 + 0.5 * step)), str(int(h * .68)))
    check(anna.shows('Schiff 32', 8), 'Tauschen: vom Schlachtschiff ins U-Boot')
    anna.photo('getauscht')
    ben.shell('input', 'keyevent', 'KEYCODE_2')
    check(ben.shows('fliegt Bomber', 8), 'Traeger: Bomber gestartet')
    # Ruder rechts halten: Er kreist beim Traeger, sonst ist er nach sechs Sekunden zu weit weg
    circle = threading.Thread(target=lambda: ben.shell('input', 'swipe', str(int(188 * unit)), str(int(h - 40 * unit)), str(int(194 * unit)), str(int(h - 40 * unit)), '20000'))
    circle.start()
    ben.photo('traeger-bomber'); anna.photo('traeger-anna')
    check(ben.shows('Landen möglich', 12), 'Traeger: Landen angeboten')
    ben.shell('input', 'keyevent', 'KEYCODE_L')
    circle.join()
    check(ben.shows('Schiff 1', 45) and 'fliegt' not in ben.text(), 'Traeger: gelandet')
    ben.shell('input', 'keyevent', 'KEYCODE_1')
    check(ben.shows('fliegt Jäger', 8), 'Traeger: neuer Start als Jaeger')
    ben.shell('input', 'keyevent', 'KEYCODE_T')
    check(ben.shows('Schiff 1', 8) and 'fliegt' not in ben.text(), 'Traeger: zurueck auf der Bruecke')
    ben.photo('traeger-bruecke')
    ben.tap('Menü'); ben.tap('ZUM MENÜ'); anna.tap('Menü'); anna.tap('ZUM MENÜ')
    check(ben.shows('WLAN-Games', 10), 'Traeger: zurueck ins Menue')
    check(meet('', 90), 'Traeger: wieder gefunden')
    ben.tap('Ansicht: 3D mit')
    check(anna.shows('U-Boot-Jagd bis 3', 8), 'Jagd: auf beiden Geraeten')
    ben.tap('Bereit'); anna.tap('Bereit')
    check(ben.shows('Jeder gegen jeden', 20), 'Jagd: beide auf dem Meer')
    for phone in (anna, ben): phone.shell('input', 'tap', str(int(w / 2 + 10 * unit)), str(int(h * .45)))
    check(ben.shows('U-Boot-Jagd bis 3, versenkt', 25), 'Jagd: es geht los')
    for phone in (anna, ben): phone.shell('input', 'tap', str(int(48 * unit)), str(int(h - 156 * unit))) # halbe Fahrt
    time.sleep(8)
    anna.photo('jagd-anna'); ben.photo('jagd-ben')
    check('U-Boot-Jagd bis 3' in anna.text() and 'U-Boot-Jagd bis 3' in ben.text(), 'Jagd: laeuft weiter')
    ben.tap('Menü'); ben.tap('ZUM MENÜ')
    check(ben.shows('WLAN-Games', 10), 'See: zurueck ins Menue')
else: check(False, 'See: wieder gefunden')

# Party: ein zufaelliges Spiel, danach ein anderes. Beim Rennen und im Kampf wird gewartet, bis die Zeit um ist
KINDS = ('Runde', 'Rennen', 'Kampf', 'Flug', 'Insel', 'Kanonen', 'Seeschlacht')
def party(phone, number):
    m = re.search(r'Party, (?:Pause.*, )?(' + '|'.join(KINDS) + f') {number}\\b', phone.text())
    return m and m[1]
anna.tap('Menü'); anna.tap('ZUM MENÜ')
if meet('', 90):
    ben.tap('Party: Spiele')
    check('Weniger Spieler' not in ben.text() and 'Kart, 2 Spieler' in ben.text(), 'Party: Zahlen der einzelnen Spiele gelten')
    # Ohne Insel und Seeschlacht, dort dauert es zehn und fuenfzehn Minuten, bis ohne Zutun Schluss ist
    ben.tap('Dabei: alle')
    ben.photo('dabei')
    ben.tap('Schatz ist dabei'); ben.tap('See ist dabei'); ben.tap('Malpost ist dabei')
    check(ben.shows('Schatz ist nicht dabei', 5) and ben.shows('See ist nicht dabei', 5), 'Party: Spiele abgewaehlt')
    ben.tap('FERTIG') if 'FERTIG' in ben.text() else ben.tap('Fertig')
    check(anna.shows('Dabei: Bomben, Kart, Bogen, Flug', 8) and 'Schatz' not in re.search('Dabei: [^|]*', anna.text())[0], 'Party: Auswahl auf beiden Geraeten gleich')
    ben.photo('auswahl-party')
    ben.tap('Bereit'); anna.tap('Bereit')
    first = None
    for _ in range(10): first = first or party(ben, 1)
    check(first and first != 'Insel' and party(anna, 1) == first, f'Party: beide im selben Spiel ({first})')
    end, second, told = time.time() + 420, None, time.time()
    while time.time() < end and not second:
        if time.time() - told > 45: # sonst weiss man nachher nicht, worauf gewartet wurde
            told = time.time()
            print('PARTY Anna:', anna.text()[:200], '\nPARTY Ben:', ben.text()[:200], flush=True)
        if first == 'Runde': bomb(anna)
        if 'Als Nächstes' in ben.text(): ben.photo('party-ende')
        time.sleep(3)
        second = party(ben, 2)
    same = False
    for _ in range(8): same = same or party(anna, 2) == second # die Ansicht wechselt gerade
    check(second and second not in (first, 'Insel') and same, f'Party: danach ein anderes Spiel ({second})')
    time.sleep(5)
    ben.photo('party-zweites'); anna.photo('party-anna')
    ben.tap('Menü'); ben.tap('ZUM MENÜ')
    check(ben.shows('WLAN-Games', 10), 'Party: zurueck ins Menue')
else: check(False, 'Party: wieder gefunden')

# Ben bekommt eine neuere Version, Anna holt sie sich ohne WLAN von ihm
def code(phone): return int(re.search(r'versionCode=(\d+)', phone.shell('dumpsys', 'package', APP))[1])
before = code(anna)
for phone in (anna, ben): phone.shell('am', 'force-stop', APP)
print(ben.adb('install', '-r', '-g', 'wlan-games-neuer.apk', timeout=180).strip())
anna.shell('appops', 'set', APP, 'REQUEST_INSTALL_PACKAGES', 'allow')
for phone in (anna, ben): phone.start()
check(anna.shows('neuere Version', 180), 'Neuere Version erkannt')
check(ben.shows('hat noch Version', 20), 'Aeltere Version erkannt')
anna.photo('update')
anna.tap('Update holen')
time.sleep(2)
for _ in range(20):
    text = anna.text()
    if 'Update holen' not in text and 'geladen' not in text and re.search(r'\bupdate\b', text, re.I): break
    time.sleep(2)
print('UI Anna:', text)
anna.photo('installieren')
for label, (x1, y1, x2, y2) in anna.screen():
    if label.lower() in ('update', 'install'): anna.shell('input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
for _ in range(20):
    if code(anna) > before: break
    time.sleep(2)
check(code(anna) == before + 1 == code(ben), 'Update vom anderen Geraet installiert')
check(all([phone.log() for phone in (anna, ben)]), 'Kein Absturz')
ben.adb('emu', 'kill')
sys.exit(1 if failed else 0)
