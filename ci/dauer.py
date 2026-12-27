"""Zwei Exemplare der App spielen gegeneinander, erst im WLAN, dann ohne."""
import os, re, subprocess, sys, time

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
for phone in (anna, ben):
    for line in phone.shell('cmd', 'wifi', 'list-networks').splitlines():
        if re.match(r'\d+ ', line): phone.shell('cmd', 'wifi', 'forget-network', line.split()[0])
for phone in (anna, ben): phone.shell('logcat', '-G', '16M')
if not meet('', 300): sys.exit('nicht gefunden')
anna.tap('Schatz, 4 Spieler'); time.sleep(3)
for _ in range(2): anna.tap('Weniger Spieler')
ben.tap('Modus: Normal'); time.sleep(4)
ben.tap('Bereit'); anna.tap('Bereit')
print('Insel', anna.shows('Insel', 30), flush=True)
start = time.time()
def lines(phone, what, n): 
    out = [l for l in phone.adb('logcat', '-d').splitlines() if re.search(what, l)]
    return '\n'.join('  ' + l[:330] for l in out[-n:])
def everything(phone, other):
    print('=====', phone.serial)
    print(lines(phone, 'wlanbomber', 60))
    for c in ('ip addr', 'ip route show table all', 'ip rule', 'ip neigh', 'cat /proc/net/udp', 'cat /proc/net/dev', 'iptables -L -v -n', 'dumpsys netd trafficcontroller', 'ping -c 3 -W 2 192.168.49.1'):
        print('---', c); print('\n'.join(phone.shell(*c.split()).splitlines()[:70]))
    print(lines(phone, r'(?i)p2p|wpa_supp|dhcp|IpClient|WifiService|wificond|lowmem|freez', 90), flush=True)
for phone in (anna, ben): phone.adb('root')
time.sleep(5)
broken = 0
while time.time() - start < 16 * 60:
    time.sleep(20)
    a, b = lines(anna, 'MESS', 1), lines(ben, 'MESS', 1)
    print(int(time.time() - start), 's\n' + a + '\n' + b, flush=True)
    if 'schnell true' not in a or 'schnell true' not in b:
        broken += 1
        if broken in (1, 4):
            everything(anna, ben); everything(ben, anna)
        if broken == 6: break
    else: broken = 0

for phone in (anna, ben): print('ERNEUERT', phone.serial, lines(phone, 'neuer Socket', 40), flush=True)
