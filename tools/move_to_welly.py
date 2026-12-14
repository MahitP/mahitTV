#!/usr/bin/env python3
"""Moves the TV from the old app (io.freemytv) to Welly (dev.mahit.tv): docs/notes/WELLY-PLAN.md phase 7.

    python3 tools/move_to_welly.py 192.168.1.50 save   # 1. the old app's export → ~/.welly/move/export.zip
    python3 tools/move_to_welly.py 192.168.1.50 send   # 4. that file → Welly, once it's installed and not yet opened

`save` needs the last io.freemytv build on the TV (branch freemytv-last, signed with freemytv.keystore, so it installs
over the old app with `adb install -r` and keeps its data). The export never holds a key: send those again with
tools/send_key.py. The zip holds photos and settings, so it stays on this Mac, readable only by you.
"""
import os
import re
import shutil
import subprocess
import sys
import time
import zipfile

OLD, NEW = 'io.freemytv', 'dev.mahit.tv'
SAVED = os.path.expanduser('~/.welly/move/export.zip')
STAGED = '/data/local/tmp/welly-move.zip'   # adb's shell can always write here
SERIAL = []


def adb(*args, **kw):
    return subprocess.run(['adb', *SERIAL, *args], capture_output=True, stdin=subprocess.DEVNULL, **kw)


def installed(pkg):
    return f'package:{pkg}' in adb('shell', 'pm', 'list', 'packages', pkg, text=True).stdout.split()


def save():
    if not installed(OLD):
        print(f'{OLD} is not on this TV: nothing to save.')
        return 1
    os.makedirs(os.path.dirname(SAVED), mode=0o700, exist_ok=True)
    r = adb('exec-out', 'content', 'read', '--uri', f'content://{OLD}.secrets/export')
    part = SAVED + '.part'
    with open(os.open(part, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), 'wb') as f:
        f.write(r.stdout)
    try:
        with zipfile.ZipFile(part) as z:
            bad = z.testzip()
            names = z.namelist()
    except zipfile.BadZipFile:
        tail = r.stdout[:200].decode('utf-8', 'replace').strip()
        print(f'The TV sent no export ({tail or "nothing"}): is the freemytv-last build installed?')
        os.remove(part)
        return 1
    if bad or not names:
        print(f'The export is broken ({bad or "empty"}): nothing saved.')
        os.remove(part)
        return 1
    os.replace(part, SAVED)
    print(f'Saved {len(names)} files to {SAVED}.')
    return 0


def moved_in():
    """How many files Welly unpacked ('import' holds the number once done), or None."""
    r = adb('shell', 'content', 'query', '--uri', f'content://{NEW}.secrets/import', text=True)
    m = re.search(r'present=(\d+)', r.stdout)
    return m and m.group(1) == '1'


def send():
    if not os.path.isfile(SAVED):
        print(f'No {SAVED}: run `save` first.')
        return 1
    if not installed(NEW):
        print(f'Welly ({NEW}) is not on this TV yet: install Welly.apk first.')
        return 1
    count = len(zipfile.ZipFile(SAVED).namelist())
    adb('shell', 'am', 'force-stop', NEW)   # nothing of Welly's may hold the old settings in memory
    adb('shell', 'content', 'delete', '--uri', f'content://{NEW}.secrets/import')
    r = adb('push', SAVED, STAGED, text=True)
    if r.returncode != 0:
        print(f'Could not copy it to the TV: {(r.stdout + r.stderr).strip()}')
        return 1
    adb('shell', f"content write --uri 'content://{NEW}.secrets/import' < {STAGED}")
    for _ in range(120):   # photos and scenes take a while to unpack
        if moved_in():
            break
        time.sleep(0.5)
    adb('shell', 'rm', '-f', STAGED)
    adb('shell', 'am', 'force-stop', NEW)   # Welly starts again from the moved settings
    if not moved_in():
        print('Welly did not say it unpacked it: `adb logcat -s Welly | grep secrets` tells why.')
        return 1
    print(f'Sent {count} files to Welly. The keys go again with tools/send_key.py.')
    return 0


def main():
    args = sys.argv[1:]
    if not shutil.which('adb'):
        print('adb not found: install the Android platform tools (see the README).')
        return 1
    if args and args[0][:1].isdigit():
        ip = args.pop(0)
        target = ip if ':' in ip else ip + ':5555'
        r = adb('connect', target, text=True)
        if 'connected' not in r.stdout:
            print(f'Could not connect to {target}: {(r.stdout + r.stderr).strip()}')
            return 1
        SERIAL[:] = ['-s', target]
    if args == ['save']:
        return save()
    if args == ['send']:
        return send()
    print(__doc__.strip())
    return 1


if __name__ == '__main__':
    sys.exit(main())
