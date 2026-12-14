#!/usr/bin/env python3
"""mahitTV as an MCP server: Claude (Claude Code, Claude Desktop) runs the TV with Welly's own tools.

The TV serves them while Phone Remote is on (ToolServer, port 7080), behind the Phone Remote's secret. This script
speaks MCP over stdio (2026-07-28 and the older initialize kind) and passes each call on. Only the Python standard
library.

    MAHITTV_URL=<the Phone Remote address from Settings > System > Phone Remote> python3 tools/tv_mcp.py --check

The address holds the secret: put it in your MCP config yourself, never in a chat. Forget Phones on the TV makes a new
one (and cuts this off too). Claude Code:

    claude mcp add mahittv --env MAHITTV_URL=http://192.168.1.x:7070/<secret> -- python3 /path/to/tools/tv_mcp.py
"""
import ipaddress
import json
import os
import sys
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
SERVER_INFO = {'name': 'mahittv', 'title': 'mahitTV', 'version': '1.1'}
INSTRUCTIONS = ('mahitTV, a TV home screen. Its tools run the TV: apps, playback, volume, lights, reminders and more. '
                'Never ask the person for keys or passcodes. Picture, sound, network and account settings are the '
                "TV's own: open their pages (the settings tool), don't try to change them.")


def parse(url):
    """(host, secret) from the Phone Remote's address; only a private address (plain HTTP stays at home)."""
    u = urllib.parse.urlparse(url.strip())
    secret = u.path.strip('/')
    if u.scheme != 'http' or not u.hostname or len(secret) != 32 or any(c not in '0123456789abcdef' for c in secret):
        raise ValueError('MAHITTV_URL should be the Phone Remote address, http://<TV>:7070/<32 hex characters>')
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


def main():
    try:
        tv = TV(*parse(os.environ.get('MAHITTV_URL', '')))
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
