"""Echte alte Versionen gegen eine neue: Findet die alte die neue und holt sie sich die Aktualisierung?"""
import os, re, sys, time
import importlib.util
from emu import APP, Device
src = open('ci/zweiertest.py').read()
exec(src[:src.index('boot_second()\nfor phone')])  # Helfer und zweiter Emulator

neu = sys.argv[1]
def code(p):
    m = re.search(r'versionCode=(\d+)', p.shell('dumpsys', 'package', APP))
    return int(m[1]) if m else 0
def isolate():
    for p in (anna, ben):
        for line in p.shell('cmd', 'wifi', 'list-networks').splitlines():
            if re.match(r'\d+ ', line): p.shell('cmd', 'wifi', 'forget-network', line.split()[0])
def rejoin(): pass
def deaf(on):
    """Wie ein Router, der Rundrufe verschluckt."""
    for p in (anna, ben):
        p.adb('root'); time.sleep(3)
        print(p.shell('iptables', '-A' if on else '-D', 'INPUT', '-p', 'udp', '--dport', '47475', '-m', 'pkttype', '--pkt-type', 'broadcast', '-j', 'DROP', '2>&1'))

def try_update(what, alt, wlan):
    print('=====', what, flush=True)
    for p, apk in ((anna, alt), (ben, neu)):
        p.adb('uninstall', APP)
        p.apk = apk
        p.install()
    anna.shell('appops', 'set', APP, 'REQUEST_INSTALL_PACKAGES', 'allow')
    for p, n in ((anna, 'Anna'), (ben, 'Ben')):
        p.shell('settings', 'put', 'global', 'device_name', n)
        p.shell('settings', 'put', 'secure', 'immersive_mode_confirmations', 'confirmed')
    if not wlan: isolate()
    for p in (anna, ben): p.start()
    print('Versionen', code(anna), code(ben), flush=True)
    start, seen = time.time(), 0
    while time.time() - start < 180 and not seen:
        calm()
        if 'neuere Version' in anna.text(): seen = int(time.time() - start) + 1
    check(seen, f'{what}: alte erkennt neue (nach {seen} s)')
    for _ in range(20): # der Emulator haengt nach dem Start manchmal noch
        calm()
        if 'Dein Name' in ben.text(): break
        time.sleep(3)
    print('UI Ben:', ben.text(), flush=True)
    check('Update nötig' in ben.text() or 'Anna (' in ben.text(), what + ': steht beim neuen in der Liste')
    ben.photo('liste-neu'); anna.photo('liste-alt')
    hits = 0
    for _ in range(12):
        hits += 'neuere Version' in anna.text()
        time.sleep(1)
    print('danach sichtbar', hits, 'von 12', flush=True)
    check(ben.shows('hat noch Version', 30), what + ': neue erkennt alte')
    if not seen or hits < 12:
        anna.diagnosis(); ben.diagnosis()
    if seen:
        w, h = size(anna)
        for attempt in range(1, 4):
            if 'Update holen' not in anna.text(): # in alten Versionen liegt der Knopf unter dem Bildschirmrand
                print('Knopf erst nach dem Scrollen sichtbar')
                anna.shell('input', 'swipe', str(int(w * .75)), str(int(h * .8)), str(int(w * .75)), str(int(h * .2)), '400')
                time.sleep(1)
            anna.tap('Update holen')
            text, end = '', time.time() + 90
            while time.time() < end:
                text = anna.text()
                if 'abgebrochen' in text or 'Do you want to update' in text: break
                time.sleep(2)
            if 'abgebrochen' in text and attempt == 1:
                anna.diagnosis(); ben.diagnosis()
                for p in (anna, ben):
                    p.adb('root'); time.sleep(3)
                    print('ADR', p.serial, p.shell('ip', '-4', 'addr').replace('\n', ' ; ')[:900])
                    print('RTE', p.shell('ip', 'route', 'show', 'table', 'all').replace('\n', ' ; ')[:1200])
                anna.tap('Update holen')
                for p in (anna, ben):
                    t = p.shell('timeout', '6', 'tcpdump', '-n', '-i', 'any', '-c', '60', 'udp', 'port', '47475', '2>&1')
                    for l in t.splitlines()[:45]: print('NET', p.serial[-4:], l[:170])
                    print('SOCK', p.shell('cat', '/proc/net/udp', '/proc/net/udp6').replace('\n', ' ; ')[:1500])
            print('Versuch', attempt, 'UI Anna:', text, flush=True)
            if 'Do you want to update' in text: break
        for label, (x1, y1, x2, y2) in anna.screen():
            if label.lower() in ('update', 'install'): anna.shell('input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
        for _ in range(30):
            if code(anna) == code(ben): break
            time.sleep(2)
        check(code(anna) == code(ben), what + ': Update installiert')
    anna.log(); ben.log()
    if not wlan: rejoin()

alt = sys.argv[2]
boot_second()
try_update(alt + ' im WLAN', alt + '.apk', True)
try_update(alt + ' im WLAN', alt + '.apk', True)
ben.adb('emu', 'kill')
print('ERGEBNIS', alt, 'FEHLER', failed)
sys.exit(1 if failed else 0)
