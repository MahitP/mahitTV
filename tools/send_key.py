#!/usr/bin/env python3
"""Sends a secret key to Free My TV on the TV, so it never goes into the APK (any app on the TV can read an installed
APK) or into config.properties.

    python3 tools/send_key.py 192.168.1.50 immich_api_key     # asks for the key (not shown)
    python3 tools/send_key.py immich_api_key                  # the TV adb is already connected to
    python3 tools/send_key.py --remove immich_api_key         # takes it off the TV

The key is asked for here (or read from standard input when it isn't a terminal) and goes over adb straight into the
app's private files (`content write` to its Secrets provider, which only adb may use); then the TV is asked whether it
arrived (never for the key itself). Android 9 and newer: adb's `content write` isn't there on Android 8. Keys:
  immich_api_key   Immich > Account Settings > API Keys (asset.read, asset.view, asset.download and album.read).
                   Checked against immich_server from config.properties first, when it's set.
  home_assistant_token
                   Home Assistant > your profile > Security > Long-lived access tokens (a user of its own that isn't an
                   administrator is safest). Checked against home_assistant_url first, when it's set, with what each of
                   home_assistant_entities becomes on the TV.
  ical_url         Your calendar's secret iCal address (Google Calendar > Settings > your calendar > Secret address in
                   iCal format; iCloud and Outlook share one too), for the Glance card's Calendar. https or webcal.
                   Checked first: it must answer with a calendar.
  tomtom_key       The Commute card's traffic (developer.tomtom.com > sign up free > Dashboard > your API key; the free
                   tier is far more than the card's few hundred requests a day). Checked with TomTom first.
  commute_from     Where the Commute card starts in the morning (your home's street address, one line).
  commute_to       Where it goes (work or school). After noon the card shows the way back.
  move_to          The other mahitTVs that "move this to the bedroom" carries on on: Name=<its Phone Remote address>,
                   separated by ; (Bedroom=http://192.168.1.51:7070/<secret>; Kitchen=...). Each runs that TV, so it's a
                   key too. Phone Remote must be on there.
"""
import getpass
import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request

URI = 'content://io.freemytv.secrets/'
NAMES = ('immich_api_key', 'home_assistant_token', 'ical_url', 'tomtom_key', 'commute_from', 'commute_to', 'move_to')
SERIAL = []   # -s <ip>:5555 once connected, so a phone or another TV on adb doesn't get in the way
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def adb(*args, **kw):
    # Not this process's stdin: `adb shell` would read the key piped in for `content write` (and send it to the TV).
    if 'input' not in kw:
        kw['stdin'] = subprocess.DEVNULL
    return subprocess.run(['adb', *SERIAL, *args], capture_output=True, **kw)


def prop(key):
    """A value from config.properties (the last one, as build.sh reads it), or ''."""
    value = ''
    try:
        with open(os.path.join(ROOT, 'config.properties'), encoding='utf-8') as f:
            for line in f:
                k, sep, v = line.partition('=')
                if sep and k.strip() == key:
                    value = v.strip().strip('"')
    except OSError:
        pass
    return value


def received(name):
    """When the TV got this key (Secrets' `received`, ms), 0 if it has none, None if it didn't answer."""
    r = adb('shell', 'content', 'query', '--uri', URI + name, text=True)
    m = re.search(r'present=(\d+), received=(\d+)', r.stdout)
    if not m:
        return None
    return int(m.group(2)) if m.group(1) == '1' else 0


def settled(name, done):
    """received(name) once done(it) holds, or its last answer: the app renames the key into place only when the
    write closes, a moment after adb has returned."""
    for _ in range(10):
        r = received(name)
        if done(r):
            return r
        time.sleep(0.5)
    return r


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """The key isn't sent on to wherever a redirect points, as on the TV."""
    def redirect_request(self, *args):
        return None


def check_immich(key):
    """None if the server takes the key for what the TV does with it, else why not; skipped without immich_server."""
    server = prop('immich_server').rstrip('/')
    if not server:
        return None
    opener = urllib.request.build_opener(NoRedirect)

    def call(path, body=None):
        headers = {'x-api-key': key}
        if body is not None:
            headers['Content-Type'] = 'application/json'
        req = urllib.request.Request(server + path, data=None if body is None else json.dumps(body).encode(),
                                     headers=headers)
        return opener.open(req, timeout=8)

    needs = {'search': 'asset.read', 'thumbnail': 'asset.view', 'original': 'asset.download'}
    step = 'search'
    try:
        with call('/api/search/random', {'size': 1, 'type': 'IMAGE'}) as r:
            found = json.load(r)
        if found:   # one photo, as the TV fetches them: its preview and its original (one byte of each)
            asset = found[0]['id']
            for step, path in (('thumbnail', f'/api/assets/{asset}/thumbnail?size=preview'),
                               ('original', f'/api/assets/{asset}/original')):
                with call(path) as r:
                    r.read(1)
        return None
    except urllib.error.HTTPError as e:
        if e.code == 401:
            return 'Immich refused this key.'
        if e.code == 403:
            return (f'Immich took the key but not for {needs[step]}: give it asset.read, asset.view, asset.download '
                    'and album.read.')
        if 300 <= e.code < 400:
            return f'Immich answered with a redirect ({e.code}): give immich_server the address it moves to.'
        return f'Immich answered HTTP {e.code}.'
    except Exception as e:
        return f'Could not reach {server} from this computer ({e}). Send it anyway with --no-check.'


# What the TV shows (HomeAssistant.DOMAINS, SAFE_COVERS, MAX): keep in step.
HA_DOMAINS = ('light', 'switch', 'fan', 'input_boolean', 'cover', 'scene', 'script', 'automation', 'button',
              'input_button', 'climate')
HA_SAFE_COVERS = ('awning', 'blind', 'curtain', 'shade', 'shutter')
HA_MAX = 8


def check_home_assistant(token):
    """None if the server takes the token (and lists what each entity becomes), else why not; skipped without an address."""
    server = prop('home_assistant_url').rstrip('/')
    if not server:
        return None
    opener = urllib.request.build_opener(NoRedirect)

    def get(path):
        req = urllib.request.Request(server + path, headers={'Authorization': 'Bearer ' + token, 'User-Agent': 'FreeMyTV'})
        with opener.open(req, timeout=8) as r:
            return json.load(r)

    try:
        get('/api/')
    except urllib.error.HTTPError as e:
        if e.code == 401:
            return 'Home Assistant refused this token.'
        if 300 <= e.code < 400:
            return f'Home Assistant answered with a redirect ({e.code}): give home_assistant_url the address it moves to.'
        return f'Home Assistant answered HTTP {e.code}.'
    except Exception as e:
        return f'Could not reach {server} from this computer ({e}). Send it anyway with --no-check.'
    shown = 0
    for entity in [e.strip().lower() for e in prop('home_assistant_entities').split(',') if e.strip()]:
        domain = entity.split('.', 1)[0]
        if domain not in HA_DOMAINS:
            print(f'  {entity}: left out (only {", ".join(HA_DOMAINS)})')
            continue
        if shown == HA_MAX:
            print(f'  {entity}: left out (at most {HA_MAX})')
            continue
        try:
            state = get('/api/states/' + entity)
        except urllib.error.HTTPError as e:
            print(f'  {entity}: ' + ('not found in Home Assistant' if e.code == 404 else f'HTTP {e.code}'))
            continue
        attributes = state.get('attributes') or {}
        dc = str(attributes.get('device_class') or '').lower()
        if domain == 'cover' and dc not in HA_SAFE_COVERS:
            print(f'  {entity}: left out ({"a " + dc if dc else "a cover without a class"}; only {", ".join(HA_SAFE_COVERS)})')
            continue
        shown += 1
        print(f'  {entity}: "{attributes.get("friendly_name") or entity}", {state.get("state")}')
    return None


def check_ical(link):
    """None when the link answers with a calendar, else why not. Never prints the link: it opens the calendar."""
    if link.startswith('webcal://'):
        link = 'https://' + link[len('webcal://'):]
    if not link.startswith('https://'):
        return 'The calendar link must start with https:// or webcal://.'
    if shutil.which('curl'):   # the system's certificates (Python's may not be installed); the link goes in on stdin, not argv
        r = subprocess.run(['curl', '-fsSL', '--max-time', '20', '--max-filesize', '16777216', '-K', '-'],
                           input=('url = "' + link.replace('\\', '\\\\').replace('"', '\\"') + '"\n').encode(), capture_output=True)
        if r.returncode != 0:
            return f'Could not read the calendar (curl exit {r.returncode}). Nothing was sent.'
        body = r.stdout.decode('utf-8', 'replace')
    else:
        try:
            with urllib.request.urlopen(urllib.request.Request(link, headers={'User-Agent': 'FreeMyTV'}), timeout=20) as r:
                body = r.read(16 * 1024 * 1024).decode('utf-8', 'replace')
        except (urllib.error.URLError, OSError, ValueError) as e:
            return f'Could not read the calendar: {getattr(e, "reason", e)}. Nothing was sent.'
    if 'BEGIN:VCALENDAR' not in body:
        return 'That link doesn\'t answer with a calendar (no BEGIN:VCALENDAR). Nothing was sent.'
    print(f'The calendar answered with {body.count("BEGIN:VEVENT")} events.')
    return None


def check_tomtom(key):
    """None when TomTom takes the key (one small geocode), else why not. Never prints the key."""
    if not re.fullmatch(r'[A-Za-z0-9]{16,64}', key):
        return 'That doesn\'t look like a TomTom API key (letters and digits). Nothing was sent.'
    url = 'https://api.tomtom.com/search/2/geocode/Times%20Square.json?limit=1&key=' + key
    if shutil.which('curl'):   # the URL goes in on stdin, not argv, since it carries the key
        r = subprocess.run(['curl', '-fsS', '--max-time', '20', '-K', '-'], input=('url = "' + url + '"\n').encode(),
                           capture_output=True)
        if r.returncode != 0:
            return f'TomTom didn\'t take that key (curl exit {r.returncode}). Nothing was sent.'
        body = r.stdout.decode('utf-8', 'replace')
    else:
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'FreeMyTV'}), timeout=20) as r:
                body = r.read(1 << 20).decode('utf-8', 'replace')
        except (urllib.error.URLError, OSError, ValueError) as e:
            return f'TomTom didn\'t take that key: {getattr(e, "reason", e)}. Nothing was sent.'
    if '"results"' not in body:
        return 'TomTom answered, but not with places. Nothing was sent.'
    print('TomTom took the key.')
    return None


def check_address(address):
    """None for one line the TV keeps (printable ASCII, as Secrets takes), else why not."""
    if len(address) < 8 or not all(32 <= ord(ch) < 127 for ch in address):
        return 'Give the address on one line, at least 8 characters, without accents (TomTom finds it either way).'
    return None


def check_move_to(value):
    """None when every part is Name=http://<private IPv4>:<port>/<32 hex> (as MoveTv.targets takes them), else why not."""
    parts = [p.strip() for p in value.split(';') if p.strip()]
    for p in parts:
        name, _, url = p.partition('=')
        m = re.fullmatch(r'http://(\d{1,3}(?:\.\d{1,3}){3})(?::\d{1,5})?/[0-9a-f]{32}/?', url.strip())
        ok = bool(name.strip()) and m is not None
        if ok:
            a, b = (int(x) for x in m.group(1).split('.')[:2])
            ok = a == 10 or (a == 172 and 16 <= b <= 31) or (a == 192 and b == 168)
        if not ok:
            return (f'"{name.strip() or p[:20]}" should be Name=http://<its IP>:<port>/<secret>, the Phone Remote address that '
                    'TV shows (Settings > System > Phone Remote), on your home network.')
    return None if parts else 'Give at least one TV: Bedroom=http://192.168.1.51:7070/<secret>.'


CHECKS = {'immich_api_key': check_immich, 'home_assistant_token': check_home_assistant, 'ical_url': check_ical,
          'tomtom_key': check_tomtom, 'commute_from': check_address, 'commute_to': check_address,
          'move_to': check_move_to}


def main():
    args = sys.argv[1:]
    if not args or args[0] in ('-h', '--help'):
        print(__doc__.strip())
        return 0 if args else 2
    remove = '--remove' in args
    check = '--no-check' not in args
    args = [a for a in args if a not in ('--remove', '--no-check')]
    if not shutil.which('adb'):
        print('adb not found: install the Android platform tools (see the README).')
        return 1
    if args and args[0][0].isdigit():
        ip = args.pop(0)
        target = ip if ':' in ip else ip + ':5555'
        r = adb('connect', target, text=True)
        if 'connected' not in r.stdout:
            print(f'Could not connect to {target}: {(r.stdout + r.stderr).strip()}')
            return 1
        SERIAL[:] = ['-s', target]
    if len(args) != 1 or args[0] not in NAMES:
        print('Which key? One of: ' + ', '.join(NAMES))
        return 2
    name = args[0]
    listed = adb('shell', 'pm', 'list', 'packages', 'io.freemytv', text=True)
    if listed.returncode != 0:
        print('No TV connected: give its IP address first (adb devices lists the connected ones).')
        return 1
    if 'package:io.freemytv' not in listed.stdout.split():
        print('Free My TV is not installed on this TV.')
        return 1
    sdk = adb('shell', 'getprop', 'ro.build.version.sdk', text=True).stdout.strip()
    if sdk.isdigit() and int(sdk) < 28:
        print('This TV runs Android 8, where adb has no way to write into the app: keys need Android 9 or newer.')
        return 1
    before = received(name)
    if before is None:
        print('The Free My TV on this TV is too old to take keys: install the new FreeMyTV.apk (see Install), then '
              'send it again.')
        return 1

    if remove:
        adb('shell', 'content', 'delete', '--uri', URI + name)
        if settled(name, lambda r: r == 0) != 0:
            print(f'{name} is still on the TV: try again.')
            return 1
        print(f'{name} is off the TV.')
        return 0
    key = (getpass.getpass(f'{name} (not shown): ') if sys.stdin.isatty() else sys.stdin.readline()).strip()
    if not key:
        print('No key given.')
        return 1
    if check and name in CHECKS:
        why = CHECKS[name](key)
        if why:
            print(why)
            return 1
    adb('exec-in', 'content', 'write', '--uri', URI + name, input=key.encode() + b'\n')
    # exec-in says nothing of what the TV did (it returns 0 either way): the TV's own answer tells
    after = settled(name, lambda r: bool(r) and r != before)
    if not after or after == before:
        print(f'The TV didn\'t take {name}: it keeps one line of 8 or more printable characters. Nothing changed.')
        return 1
    print(f'Sent {name}. Free My TV uses it from the next time the home screen or its settings open.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
