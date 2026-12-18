#!/usr/bin/env python3
"""Welly as an MCP server for Claude (Claude Code, Claude Desktop): the bridge between stdio and the TV.

Paired (the way to use it): turn on Settings > System > Connect Claude > Allow Claude on the TV, then

    python3 tools/tv_mcp.py pair            # finds the TV, asks for the code Pair a Computer shows
    claude mcp add welly -- python3 /path/to/tools/tv_mcp.py
    python3 tools/tv_mcp.py --check         # what the TV offers this computer

Pairing gives this computer its own token, kept in the macOS Keychain (elsewhere a file only you can read), never in
a config file or a chat; the TV keeps only its hash, and Forget on the TV cuts it off. Each MCP message goes to the
TV's /mcp as it is (the TV speaks MCP itself, both the 2026-07-28 kind and the older initialize kind), and when the TV
moves to another address the bridge finds it again by its id. Several TVs: WELLY_TV=<name> picks one;
`python3 tools/tv_mcp.py forget <name>` removes one here.

The older way (Phone Remote's secret, Welly's own tools) still works when WELLY_URL is set:

    WELLY_URL=<the Phone Remote address from Settings > System > Phone Remote> python3 tools/tv_mcp.py --check

That address holds the secret: put it in your MCP config yourself, never in a chat. Only the Python standard library.
"""
import getpass
import ipaddress
import json
import os
import shlex
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

PORTS = range(7080, 7090)
TIMEOUT = 20
# MCP 2026-07-28 is stateless: no initialize, each request names its version in _meta, and server/discover says what
# the server is. Older clients (2025-xx) start with initialize. This answers both on one stdin ("dual-era").
MODERN = ['2026-07-28']
LEGACY = ['2025-11-25', '2025-06-18', '2025-03-26']
META_VERSION = 'io.modelcontextprotocol/protocolVersion'
SERVER_INFO = {'name': 'welly', 'title': 'WellyTV', 'version': '1.1'}
INSTRUCTIONS = ('Welly, a TV home screen. Its tools run the TV: apps, playback, volume, lights, reminders and more. '
                'Never ask the person for keys or passcodes. Picture, sound, network and account settings are the '
                "TV's own: open their pages (the settings tool), don't try to change them.")


def parse(url):
    """(host, secret) from the Phone Remote's address; only a private address (plain HTTP stays at home)."""
    u = urllib.parse.urlparse(url.strip())
    secret = u.path.strip('/')
    if u.scheme != 'http' or not u.hostname or len(secret) != 32 or any(c not in '0123456789abcdef' for c in secret):
        raise ValueError('WELLY_URL should be the Phone Remote address, http://<TV>:7070/<32 hex characters>')
    if not ipaddress.ip_address(u.hostname).is_private:
        raise ValueError('the TV must be on your home network (a private address)')
    return u.hostname, secret


class TV:
    def __init__(self, host, secret, ports=PORTS):
        self.host, self.secret, self.ports, self.port = host, secret, ports, None

    def _url(self, port, path):
        return 'http://%s:%d/%s/%s' % (self.host, port, self.secret, path)

    def tools(self):
        """Welly's tools as MCP lists them; finds the port first (7080, or the next free one the TV took)."""
        for port in ([self.port] if self.port else self.ports):
            try:
                with urllib.request.urlopen(self._url(port, 'tools'), timeout=5) as r:
                    schema = json.loads(r.read().decode('utf-8'))
                self.port = port
                break
            except (OSError, ValueError):
                continue
        else:
            raise RuntimeError("can't reach the TV: is it on, with Phone Remote on, and this the address it shows?")
        out = []
        for t in schema:
            f = t.get('function', t)
            out.append({'name': f['name'], 'description': f.get('description', ''),
                        'inputSchema': f.get('parameters') or {'type': 'object', 'properties': {}}})
        return out

    def call(self, name, args):
        if not self.port:
            self.tools()
        body = json.dumps(args or {}).encode('utf-8')
        req = urllib.request.Request(self._url(self.port, 'tool/' + urllib.parse.quote(name)), data=body,
                                     headers={'Content-Type': 'application/json'}, method='POST')
        with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
            answer = json.loads(r.read().decode('utf-8'))
        return answer.get('result'), bool(answer.get('failed'))


def reply(message, tv):
    """The JSON-RPC answer to one message, or None for a notification."""
    method, mid, params = message.get('method'), message.get('id'), message.get('params') or {}
    if mid is None:
        return None
    meta = params.get('_meta') if isinstance(params.get('_meta'), dict) else {}
    asked = meta.get(META_VERSION)
    if asked is not None and asked not in MODERN:
        return {'jsonrpc': '2.0', 'id': mid, 'error': {'code': -32022, 'message': 'Unsupported protocol version',
                                                       'data': {'supported': MODERN + LEGACY, 'requested': asked}}}
    try:
        if method == 'server/discover':
            result = {'supportedVersions': MODERN, 'capabilities': {'tools': {}},
                      '_meta': {'io.modelcontextprotocol/serverInfo': SERVER_INFO}, 'instructions': INSTRUCTIONS,
                      'ttlMs': 3600000, 'cacheScope': 'private'}
        elif method == 'initialize':
            want = params.get('protocolVersion')
            result = {'protocolVersion': want if want in LEGACY else LEGACY[0], 'capabilities': {'tools': {}},
                      'serverInfo': SERVER_INFO, 'instructions': INSTRUCTIONS}
        elif method == 'ping':
            result = {}
        elif method == 'tools/list':
            result = {'tools': tv.tools(), 'ttlMs': 60000, 'cacheScope': 'private'}
        elif method == 'tools/call':
            out, failed = tv.call(params.get('name', ''), params.get('arguments'))
            result = {'content': [{'type': 'text', 'text': json.dumps(out, ensure_ascii=False)}], 'isError': failed}
        else:
            return {'jsonrpc': '2.0', 'id': mid, 'error': {'code': -32601, 'message': 'no method ' + str(method)}}
    except (OSError, RuntimeError, ValueError, urllib.error.URLError) as e:
        if method == 'tools/call':   # a tool that couldn't run is the model's to explain, not a protocol error
            result = {'content': [{'type': 'text', 'text': str(e)}], 'isError': True}
        else:
            return {'jsonrpc': '2.0', 'id': mid, 'error': {'code': -32000, 'message': str(e)}}
    result['resultType'] = 'complete'   # 2026-07-28 wants it on every result; older clients ignore it
    return {'jsonrpc': '2.0', 'id': mid, 'result': result}


# MARK: - Paired (Connect Claude)

DISCOVERY_PORT = 7081
CONFIG = os.path.join(os.path.expanduser('~'), '.config', 'welly')
KEYCHAIN_SERVICE = 'welly-claude'


def private(host):
    try:
        return ipaddress.ip_address(host).is_private
    except ValueError:
        return False


def discover(host=None, wait=2.0):
    """The Wellys that answer "welly?" on the home network (or at one address): [{tv, name, port, host}]."""
    found = {}
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        s.settimeout(0.3)
        targets = [host] if host else ['255.255.255.255']
        for _ in range(3):
            for t in targets:
                try:
                    s.sendto(b'welly?', (t, DISCOVERY_PORT))
                except OSError:
                    pass
            end = time.time() + wait / 3
            while time.time() < end:
                try:
                    data, (addr, _port) = s.recvfrom(512)
                except (socket.timeout, OSError):
                    continue
                try:
                    o = json.loads(data.decode('utf-8'))
                except ValueError:
                    continue
                if private(addr) and isinstance(o, dict) and o.get('tv') and isinstance(o.get('port'), int):
                    o['host'] = addr
                    found[o['tv']] = o
    finally:
        s.close()
    return list(found.values())


def load_tvs():
    try:
        with open(os.path.join(CONFIG, 'tvs.json'), encoding='utf-8') as f:
            tvs = json.load(f)
        return [t for t in tvs if isinstance(t, dict) and t.get('tv')]
    except (OSError, ValueError):
        return []


def save_tvs(tvs):
    os.makedirs(CONFIG, mode=0o700, exist_ok=True)
    path = os.path.join(CONFIG, 'tvs.json')
    with open(path + '.tmp', 'w', encoding='utf-8') as f:
        json.dump(tvs, f, indent=1)
    os.replace(path + '.tmp', path)


def token_file(tv):
    return os.path.join(CONFIG, 'tokens', tv)


def keep_token(tv, token):
    """The token in the macOS Keychain (sent on stdin, never in a command line), else a file only you can read."""
    if sys.platform == 'darwin':
        cmd = 'add-generic-password -U -a "%s" -s "%s" -w "%s"\n' % (tv, KEYCHAIN_SERVICE, token)
        r = subprocess.run(['security', '-i'], input=cmd.encode(), capture_output=True)
        if r.returncode == 0:
            return
    os.makedirs(os.path.dirname(token_file(tv)), mode=0o700, exist_ok=True)
    fd = os.open(token_file(tv), os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, 'w') as f:
        f.write(token)


def read_token(tv):
    if sys.platform == 'darwin':
        r = subprocess.run(['security', 'find-generic-password', '-a', tv, '-s', KEYCHAIN_SERVICE, '-w'], capture_output=True)
        if r.returncode == 0 and r.stdout.strip():
            return r.stdout.decode().strip()
    try:
        with open(token_file(tv), encoding='utf-8') as f:
            return f.read().strip()
    except OSError:
        return None


def drop_token(tv):
    if sys.platform == 'darwin':
        subprocess.run(['security', 'delete-generic-password', '-a', tv, '-s', KEYCHAIN_SERVICE], capture_output=True)
    try:
        os.remove(token_file(tv))
    except OSError:
        pass


def pick(tvs, want):
    if not tvs:
        return None
    if want:
        for t in tvs:
            if want.lower() in (t['tv'], str(t.get('name', '')).lower()):
                return t
        return None
    return tvs[0]


def pair(host=None):
    if host and not private(host):
        sys.exit('tv_mcp: the TV must be on your home network (a private address)')
    print('Looking for Welly…')
    tvs = discover(host)
    if not tvs:
        sys.exit('tv_mcp: no TV answered. On the TV: Settings > System > Connect Claude > Allow Claude on, '
                 'then try again (or give its address: tv_mcp.py pair 192.168.1.x).')
    tv = tvs[0]
    if len(tvs) > 1:
        for i, t in enumerate(tvs):
            print('  %d. %s (%s)' % (i + 1, t.get('name'), t['host']))
        tv = tvs[int(input('Which TV? ') or '1') - 1]
    code = getpass.getpass('The 6-digit code on %s (Pair a Computer): ' % tv.get('name')).replace(' ', '')
    body = json.dumps({'code': code, 'name': socket.gethostname().split('.')[0][:40]}).encode()
    req = urllib.request.Request('http://%s:%d/pair' % (tv['host'], tv['port']), data=body,
                                 headers={'Content-Type': 'application/json'}, method='POST')
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            answer = json.loads(r.read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        sys.exit('tv_mcp: %s' % json.loads(e.read().decode('utf-8') or '{}').get('error', 'the TV said no'))
    except OSError as e:
        sys.exit("tv_mcp: couldn't reach the TV: %s" % e)
    keep_token(answer['tv'], answer['token'])
    tvs_saved = [t for t in load_tvs() if t['tv'] != answer['tv']]
    tvs_saved.insert(0, {'tv': answer['tv'], 'name': answer.get('name') or tv.get('name'), 'host': tv['host'], 'port': tv['port']})
    save_tvs(tvs_saved)
    print('Paired with %s. Add it to Claude Code:  claude mcp add welly -- python3 %s' % (
        answer.get('name') or 'the TV', shlex.quote(os.path.abspath(__file__))))   # a folder with spaces


# Tools that start on this Mac (a photo in Finder, a history file): run by the scripts that already do them, never
# re-implemented. They read only the paths named in the call; keys never go this way (send_key.py asks in a terminal).
HERE = os.path.dirname(os.path.abspath(__file__))
MAC_TOOLS = [
    ('tv_send_photos', 'Send Photos', 'photos.py', 'Send photos (or folders of them) from this Mac to the TV\'s My Photos.',
     {'paths': {'type': 'array', 'items': {'type': 'string'}, 'description': 'Files or folders on this Mac'}}, ['paths'], False),
    ('tv_make_scene', 'Make a Clock Scene', 'scene.py', 'Turn a photo on this Mac into a Clock Scene (the clock behind what\'s in '
     'front) and send it. The first one downloads a 99 MB depth model.',
     {'path': {'type': 'string', 'description': 'A photo on this Mac'}, 'name': {'type': 'string', 'description': 'The scene\'s name'}},
     ['path'], False),
    ('tv_set_cards', 'Your Cards', 'card.py', 'Put your own cards on the TV tab (Settings > Widgets > Your Cards) from a cards.json '
     'on this Mac: {"cards": [{"id", "title", "value", "subtitle", "image"}]}, up to 8.',
     {'path': {'type': 'string', 'description': 'cards.json on this Mac'}}, ['path'], False),
    ('tv_import_history', 'Import Watch History', 'import_history.py', 'Import a Netflix viewing history CSV or a Google Takeout '
     'YouTube watch-history.json for a profile (only a summary goes to the TV).',
     {'path': {'type': 'string', 'description': 'The file on this Mac'}, 'profile': {'type': 'string', 'description': 'Profile id'}},
     ['path'], False),
    ('tv_check_tv', 'Check a TV', 'check_tv.py', 'Read-only: will Welly be safe on a TV (SAFE, WORKS WITH LIMITS or UNSAFE, and why)?',
     {'address': {'type': 'string', 'description': 'The TV\'s IP address on the home network'}}, ['address'], True),
]


def mac_tools():
    return [{'name': n, 'title': t, 'description': d,
             'inputSchema': {'type': 'object', 'properties': p, 'required': r, 'additionalProperties': False},
             'annotations': {'readOnlyHint': ro, 'destructiveHint': False, 'openWorldHint': False}}
            for n, t, _, d, p, r, ro in MAC_TOOLS]


def mac_call(name, args, host):
    """Runs one Mac-side tool: (text, is_error)."""
    spec = next((m for m in MAC_TOOLS if m[0] == name), None)
    if spec is None:
        return 'No tool called %s.' % name, True
    args = args if isinstance(args, dict) else {}
    cmd = [sys.executable, os.path.join(HERE, spec[2])]
    if name == 'tv_check_tv':
        address = str(args.get('address', ''))
        if not private(address):
            return 'address must be a TV on the home network (a private IP address).', True
        cmd.append(address)
    else:
        paths = args.get('paths') if name == 'tv_send_photos' else [args.get('path')]
        if not isinstance(paths, list) or not paths or len(paths) > 100:
            return 'Give 1 to 100 paths.', True
        paths = [os.path.expanduser(str(p)) for p in paths]
        missing = [p for p in paths if not os.path.exists(p)]
        if missing:
            return 'Not on this Mac: %s' % ', '.join(missing), True
        cmd += [host] + paths
        if name == 'tv_make_scene' and args.get('name'):
            cmd += ['--name', str(args['name'])[:40]]
        if name == 'tv_import_history' and args.get('profile'):
            cmd += ['--profile', str(args['profile'])[:40]]
    try:
        r = subprocess.run(cmd, capture_output=True, text=True, timeout=600, stdin=subprocess.DEVNULL)
    except subprocess.TimeoutExpired:
        return '%s took more than 10 minutes and was stopped.' % spec[2], True
    out = (r.stdout + r.stderr).strip()[-3000:]
    return out or ('Done.' if r.returncode == 0 else 'It failed.'), r.returncode != 0


def with_mac_tools(message, answer, host):
    """tools/list gets the Mac's tools too; their calls run here (None: not one of them, the TV answers)."""
    method = message.get('method')
    params = message.get('params') if isinstance(message.get('params'), dict) else {}
    if method == 'tools/call' and any(m[0] == params.get('name') for m in MAC_TOOLS):
        text, failed = mac_call(params.get('name'), params.get('arguments'), host)
        return {'jsonrpc': '2.0', 'id': message.get('id'),
                'result': {'resultType': 'complete', 'content': [{'type': 'text', 'text': text}], 'isError': failed}}
    if method == 'tools/list' and isinstance(answer, dict) and isinstance(answer.get('result', {}).get('tools'), list):
        if not answer['result'].get('nextCursor'):
            answer['result']['tools'] += mac_tools()
    return answer


class Paired:
    """One paired TV's /mcp: MCP messages passed on as they are, with this computer's token."""

    def __init__(self, entry, token):
        self.entry, self.token, self.caps = entry, token, None

    def post(self, message, retry=True):
        headers = {'Content-Type': 'application/json', 'Accept': 'application/json, text/event-stream',
                   'Authorization': 'Bearer ' + self.token}
        params = message.get('params') if isinstance(message.get('params'), dict) else None
        meta = params.get('_meta') if params and isinstance(params.get('_meta'), dict) else None
        if message.get('method') == 'initialize' and params:
            self.caps = params.get('capabilities')   # the older kind says what it can do once: the TV is told each time
        elif self.caps is not None and params is not None and (meta is None or META_VERSION not in meta):
            params.setdefault('_meta', {}).setdefault('io.modelcontextprotocol/clientCapabilities', self.caps)
        if meta and meta.get(META_VERSION):
            headers['MCP-Protocol-Version'] = meta[META_VERSION]
        if message.get('method'):
            headers['Mcp-Method'] = message['method']
        url = 'http://%s:%d/mcp' % (self.entry['host'], self.entry['port'])
        req = urllib.request.Request(url, data=json.dumps(message).encode('utf-8'), headers=headers, method='POST')
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                text = r.read().decode('utf-8')
                return json.loads(text) if text.strip() else None
        except urllib.error.HTTPError as e:
            text = e.read().decode('utf-8', 'replace')
            if e.code == 401:
                raise RuntimeError('the TV no longer knows this computer (Forget, or Allow Claude off): pair again')
            if e.code == 404 and not text.strip():
                raise RuntimeError('Allow Claude is off on the TV (Settings > System > Connect Claude)')
            try:
                return json.loads(text)
            except ValueError:
                raise RuntimeError('the TV answered %d' % e.code)
        except OSError:
            if not retry:
                raise RuntimeError("can't reach the TV: is it on, with Allow Claude on?")
            moved = [t for t in discover() if t['tv'] == self.entry['tv']]
            if not moved:
                raise RuntimeError("can't reach the TV: is it on, with Allow Claude on?")
            self.entry.update(host=moved[0]['host'], port=moved[0]['port'])
            save_tvs([self.entry] + [t for t in load_tvs() if t['tv'] != self.entry['tv']])
            return self.post(message, retry=False)


class Unpaired:
    """Before pairing (a fresh Claude Desktop install): one tool that says how, so Claude can walk the person through it."""
    HOW = ('This computer isn\'t paired with a Welly yet. On the TV: Settings > System > Connect Claude > Allow Claude on, '
           'then Pair a Computer shows a 6-digit code. On this Mac, in Terminal: python3 %s pair, and type the code there '
           '(never in the chat). Then restart Claude.' % os.path.abspath(__file__))

    def tools(self):
        return [{'name': 'tv_how_to_pair', 'title': 'Pair with the TV', 'description': 'How to pair this computer with Welly. '
                 'Call it when the person asks about the TV: nothing else works until it\'s paired.',
                 'inputSchema': {'type': 'object', 'properties': {}}, 'annotations': {'readOnlyHint': True}}]

    def call(self, name, args):
        if name != 'tv_how_to_pair':
            raise RuntimeError(self.HOW)
        return self.HOW, False


def serve_local(tv):
    for line in sys.stdin:
        try:
            message = json.loads(line)
        except ValueError:
            continue
        answer = reply(message, tv) if isinstance(message, dict) else None
        if answer is not None:
            sys.stdout.write(json.dumps(answer, ensure_ascii=False) + '\n')
            sys.stdout.flush()


def serve_paired(link):
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            message = json.loads(line)
        except ValueError:
            continue
        try:
            answer = with_mac_tools(message, None, link.entry['host'])
            if answer is None:
                answer = with_mac_tools(message, link.post(message), link.entry['host'])
        except RuntimeError as e:
            answer = None if message.get('id') is None else {
                'jsonrpc': '2.0', 'id': message.get('id'), 'error': {'code': -32000, 'message': str(e)}}
        if answer is not None:
            sys.stdout.write(json.dumps(answer, ensure_ascii=False) + '\n')
            sys.stdout.flush()


def check_paired(link):
    meta = {META_VERSION: MODERN[0], 'io.modelcontextprotocol/clientInfo': {'name': 'tv_mcp --check', 'version': '1'},
            'io.modelcontextprotocol/clientCapabilities': {}}
    d = link.post({'jsonrpc': '2.0', 'id': 1, 'method': 'server/discover', 'params': {'_meta': meta}})
    t = link.post({'jsonrpc': '2.0', 'id': 2, 'method': 'tools/list', 'params': {'_meta': meta}})
    if 'error' in (d or {}) or 'error' in (t or {}):
        sys.exit('tv_mcp: %s' % ((d or {}).get('error') or (t or {}).get('error')))
    info = d['result']['_meta']['io.modelcontextprotocol/serverInfo']
    names = [x['name'] for x in t['result']['tools']]
    print('Connected to %s (Welly %s) at %s: %d tools (%s)' % (
        info.get('title'), info.get('version'), link.entry['host'], len(names), ', '.join(names)))


def main():
    args = sys.argv[1:]
    if args[:1] == ['pair']:
        return pair(args[1] if len(args) > 1 else None)
    if args[:1] == ['forget']:
        tvs = load_tvs()
        t = pick(tvs, args[1] if len(args) > 1 else os.environ.get('WELLY_TV'))
        if not t:
            sys.exit('tv_mcp: no such paired TV')
        drop_token(t['tv'])
        save_tvs([x for x in tvs if x['tv'] != t['tv']])
        print('Forgot %s here. On the TV, Connect Claude > this computer > Forget cuts it off there too.' % t.get('name'))
        return
    legacy = os.environ.get('WELLY_URL') or os.environ.get('MAHITTV_URL')   # MAHITTV_URL: configs from before the rename
    if not legacy:
        t = pick(load_tvs(), os.environ.get('WELLY_TV'))
        token = t and read_token(t['tv'])
        if not token:
            if '--check' in args or sys.stdin.isatty():
                sys.exit('tv_mcp: not paired yet: python3 tools/tv_mcp.py pair')
            return serve_local(Unpaired())
        link = Paired(t, token)
        return check_paired(link) if '--check' in args else serve_paired(link)
    try:
        tv = TV(*parse(legacy))
    except ValueError as e:
        sys.exit('tv_mcp: %s' % e)
    if '--check' in sys.argv:
        names = [t['name'] for t in tv.tools()]
        print('Connected to the TV on port %d: %d tools (%s)' % (tv.port, len(names), ', '.join(names)))
        return
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            message = json.loads(line)
        except ValueError:
            continue
        answer = reply(message, tv)
        if answer is not None:
            sys.stdout.write(json.dumps(answer, ensure_ascii=False) + '\n')
            sys.stdout.flush()


if __name__ == '__main__':
    main()
