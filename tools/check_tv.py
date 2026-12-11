#!/usr/bin/env python3
"""Will mahitTV be safe on this TV? (couch-tv #9) Read-only: it knocks on adb's port, reads the TV's properties and app
list, and says safe / works with limits / unsafe, and why. Nothing on the TV changes.

    python3 tools/check_tv.py <IP>        # a TV on the network (USB debugging on)
    python3 tools/check_tv.py             # the one adb is already connected to
    python3 tools/check_tv.py --self-test

The rules are HomeMode's and Ui's (BRICKS, AMAZON, phone, minSdk, LEGACY); the promo list is read from HomeMode.java,
so it stays in step with the app.
"""
import os
import re
import shutil
import socket
import subprocess
import sys

HOME_MODE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'io', 'freemytv', 'HomeMode.java')
SERIAL = []

# Remote buttons mahitTV knows (RemoteKeys): brand → what works there.
REMOTE_BRANDS = ('tcl', 'vestel', 'ktc', 'sony', 'xiaomi', 'hisense', 'formovie')


def adb(*args):
    return subprocess.run(['adb', *SERIAL, *args], capture_output=True, text=True, timeout=30)


def knock(ip, port=5555):
    try:
        with socket.create_connection((ip, port), timeout=3):
            return True
    except OSError:
        return False


def java_list(name, source):
    """The strings in `static final String[] <name> = { ... };` of a Java file."""
    m = re.search(r'static final String\[\] ' + name + r' = \{(.*?)\};', source, re.S)
    if not m:
        return []
    body = re.sub(r'//[^\n]*', '', m.group(1))
    return re.findall(r'"([^"]+)"', body)


def verdict(p):
    """p: brand, manufacturer, device, model, sdk (int), mem_kb (int), features (set), harmony (bool).
    Returns ('safe' | 'limited' | 'unsafe', [reasons])."""
    why, level = [], 'safe'
    brand = (p['brand'] + ' ' + p['manufacturer']).lower()

    def worse(to, reason):
        nonlocal level
        if to == 'unsafe' or level == 'safe':
            level = to
        why.append(reason)

    tv = 'android.software.leanback' in p['features'] or 'android.hardware.type.television' in p['features']
    if p['sdk'] < 26:
        worse('unsafe', f"Android API {p['sdk']}: mahitTV needs Android 8 (API 26) or newer; it won't install.")
    if not tv and 'android.hardware.telephony' in p['features']:
        worse('unsafe', 'This is a phone, not a TV: the home screen answers no touch, and the switch refuses.')
    if p['device'] == 'R3_GTV':
        worse('unsafe', 'Kalley 43G200 (R3_GTV): switching the home screen boot-looped one; the switch refuses.')
    if 'huawei' in brand or p['harmony']:
        worse('unsafe', "Huawei / HarmonyOS: a switch left one stuck at its logo until a factory reset; the switch refuses.")
    if 'amazon' in brand:
        worse('limited', "Fire OS: Amazon's launcher keeps the Home button, so mahitTV runs as an app, not the home screen.")
    if level != 'unsafe':
        if p['sdk'] < 31:
            worse('limited', 'Android 8 to 11: the lighter drawing (no GPU layers, cached shadows).')
        elif p['mem_kb'] and p['mem_kb'] < 3 * 1024 * 1024:
            worse('limited', f"{p['mem_kb'] / 1024 / 1024:.1f} GB of RAM: the lighter drawing (Ui.LEGACY), as measured on a 2.45 GB TCL.")
        if not any(b in brand for b in REMOTE_BRANDS) and p['model'] != 'Google TV Streamer':
            why.append("The remote's app buttons stay the TV's own (mahitTV maps TCL, Sony, Xiaomi, Hisense, Vestel, KTC).")
        if 'tcl' in brand and p['sdk'] == 30:
            why.append("TCL on Android 11: the remote's app buttons work only on mahitTV's home screen (#325).")
    return level, why


def read_tv():
    props = {}
    for key, prop in (('brand', 'ro.product.brand'), ('manufacturer', 'ro.product.manufacturer'),
                      ('device', 'ro.product.device'), ('model', 'ro.product.model'),
                      ('release', 'ro.build.version.release'), ('sdk', 'ro.build.version.sdk'),
                      ('harmony', 'hw_sc.build.platform.version')):
        props[key] = adb('shell', 'getprop', prop).stdout.strip()
    props['sdk'] = int(props['sdk']) if props['sdk'].isdigit() else 0
    props['harmony'] = bool(props['harmony'])
    mem = re.search(r'MemTotal:\s+(\d+)', adb('shell', 'cat', '/proc/meminfo').stdout)
    props['mem_kb'] = int(mem.group(1)) if mem else 0
    props['features'] = set(re.findall(r'feature:(\S+)', adb('shell', 'pm', 'list', 'features').stdout))
    props['packages'] = set(re.findall(r'package:(\S+)', adb('shell', 'pm', 'list', 'packages').stdout))
    return props


def main(args):
    if not shutil.which('adb'):
        print('adb not found: install the Android platform tools (see the README).')
        return 2
    if args:
        ip = args[0].split(':')[0]
        if not knock(ip):
            print(f'Nothing answers on {ip}:5555. Turn on USB debugging (Settings > System > Developer options);')
            print('a Chromecast with Google TV needs Wireless debugging, pairing, then `adb tcpip 5555` (see CLAUDE.md).')
            return 1
        target = ip + ':5555'
        r = adb('connect', target)
        if 'connected' not in r.stdout:
            print(f'Could not connect to {target}: {(r.stdout + r.stderr).strip()}')
            return 1
        SERIAL[:] = ['-s', target]
    state = adb('get-state')
    if state.returncode != 0:
        print('No TV connected' + (': accept "Allow USB debugging?" on the TV, then run this again.'
                                   if 'unauthorized' in state.stderr else ': give its IP address.'))
        return 1

    p = read_tv()
    print(f"{p['manufacturer']} {p['model']} ({p['device']}), Android {p['release']} (API {p['sdk']}), "
          f"{p['mem_kb'] / 1024 / 1024:.1f} GB RAM")
    level, why = verdict(p)
    print({'safe': 'SAFE: mahitTV can be the home screen here.',
           'limited': 'WORKS, WITH LIMITS:',
           'unsafe': "UNSAFE: don't switch the home screen on this TV."}[level])
    for reason in why:
        print('  - ' + reason)

    if level != 'unsafe':
        try:
            source = open(HOME_MODE, encoding='utf-8').read()
        except OSError:
            source = ''
        promo = sorted(set(java_list('DEBLOAT', source)) & p['packages'])
        if promo:
            print(f'The switch would turn off {len(promo)} promo app(s) (never uninstalled; Original brings them back):')
            for pkg in promo:
                print('  ' + pkg)
        if 'io.freemytv' in p['packages']:
            print('mahitTV is already installed.')
    return 0 if level != 'unsafe' else 3


def self_test():
    base = dict(brand='TCL', manufacturer='TCL', device='c825', model='C825', sdk=34, mem_kb=4 * 1024 * 1024,
                features={'android.software.leanback'}, harmony=False)
    assert verdict(base) == ('safe', []), verdict(base)
    assert verdict({**base, 'mem_kb': 2_400_000})[0] == 'limited'
    assert verdict({**base, 'sdk': 30})[0] == 'limited'
    assert verdict({**base, 'device': 'R3_GTV'})[0] == 'unsafe'
    assert verdict({**base, 'brand': 'HUAWEI', 'manufacturer': 'HUAWEI'})[0] == 'unsafe'
    assert verdict({**base, 'harmony': True})[0] == 'unsafe'
    assert verdict({**base, 'sdk': 25})[0] == 'unsafe'
    phone = {**base, 'features': {'android.hardware.telephony'}}
    assert verdict(phone)[0] == 'unsafe'
    amazon = verdict({**base, 'brand': 'Amazon', 'manufacturer': 'Amazon'})
    assert amazon[0] == 'limited' and any('Fire OS' in w for w in amazon[1])
    assert verdict({**base, 'device': 'R3_GTV', 'brand': 'Amazon', 'manufacturer': 'Amazon'})[0] == 'unsafe'
    other = verdict({**base, 'brand': 'Philips', 'manufacturer': 'TPV'})
    assert other[0] == 'safe' and any('app buttons' in w for w in other[1])
    src = 'static final String[] DEBLOAT = {\n "a.b", // "not.this"\n "c.d"\n};'
    assert java_list('DEBLOAT', src) == ['a.b', 'c.d']
    real = java_list('DEBLOAT', open(HOME_MODE, encoding='utf-8').read())
    assert len(real) > 10 and all('.' in x for x in real), 'HomeMode.DEBLOAT not found'
    print('check_tv.py: self-test passed')


if __name__ == '__main__':
    if sys.argv[1:] == ['--self-test']:
        self_test()
    else:
        sys.exit(main(sys.argv[1:]))
