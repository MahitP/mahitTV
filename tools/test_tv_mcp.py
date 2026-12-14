"""tools/tv_mcp.py against a stand-in TV: the address check, the port search, and MCP's list and call."""
import json
import os
import sys
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import tv_mcp  # noqa: E402

SECRET = '0123456789abcdef0123456789abcdef'
SCHEMA = [{'type': 'function', 'function': {'name': 'volume', 'description': 'Volume',
                                            'parameters': {'type': 'object', 'properties': {'action': {'type': 'string'}}}}}]
calls = []


class FakeTV(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def _send(self, code, obj=None):
        body = json.dumps(obj).encode() if obj is not None else b''
        self.send_response(code)
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        self._send(200, SCHEMA) if self.path == '/%s/tools' % SECRET else self._send(404)

    def do_POST(self):
        args = json.loads(self.rfile.read(int(self.headers['Content-Length'])) or b'{}')
        calls.append((self.path, args))
        failed = self.path.endswith('/nothing')
        self._send(200, {'failed': failed, 'result': {'error': 'no tool'} if failed else {'level': 7}})


def main():
    for bad in ['', 'http://8.8.8.8:7070/' + SECRET, 'https://192.168.1.2:7070/' + SECRET, 'http://192.168.1.2:7070/abc']:
        try:
            tv_mcp.parse(bad)
            raise AssertionError('accepted ' + bad)
        except ValueError:
            pass
    assert tv_mcp.parse('http://192.168.1.160:7070/' + SECRET) == ('192.168.1.160', SECRET)

    server = HTTPServer(('127.0.0.1', 0), FakeTV)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    port = server.server_address[1]
    tv = tv_mcp.TV('127.0.0.1', SECRET, ports=[port - 1, port])   # the first answers nothing: the next is tried

    init = tv_mcp.reply({'jsonrpc': '2.0', 'id': 1, 'method': 'initialize', 'params': {'protocolVersion': '2025-06-18'}}, tv)
    assert init['result']['capabilities'] == {'tools': {}} and init['result']['protocolVersion'] == '2025-06-18'
    newer = tv_mcp.reply({'jsonrpc': '2.0', 'id': 1, 'method': 'initialize', 'params': {'protocolVersion': '2099-01-01'}}, tv)
    assert newer['result']['protocolVersion'] == '2025-11-25'   # an unknown version: the newest legacy one
    # 2026-07-28: no initialize; server/discover, and every request names its version.
    meta = {'_meta': {'io.modelcontextprotocol/protocolVersion': '2026-07-28',
                      'io.modelcontextprotocol/clientInfo': {'name': 't', 'version': '1'},
                      'io.modelcontextprotocol/clientCapabilities': {}}}
    found = tv_mcp.reply({'jsonrpc': '2.0', 'id': 'd', 'method': 'server/discover', 'params': meta}, tv)['result']
    assert found['resultType'] == 'complete' and found['supportedVersions'] == ['2026-07-28']
    assert found['capabilities'] == {'tools': {}} and found['_meta']['io.modelcontextprotocol/serverInfo']['name'] == 'mahittv'
    assert found['cacheScope'] == 'private' and found['ttlMs'] > 0 and found['instructions']
    modern = tv_mcp.reply({'jsonrpc': '2.0', 'id': 'l', 'method': 'tools/list', 'params': meta}, tv)['result']
    assert modern['resultType'] == 'complete' and modern['tools'][0]['name'] == 'volume' and 'ttlMs' in modern
    old = dict(meta['_meta'], **{'io.modelcontextprotocol/protocolVersion': '1900-01-01'})
    refused = tv_mcp.reply({'jsonrpc': '2.0', 'id': 'x', 'method': 'tools/list', 'params': {'_meta': old}}, tv)['error']
    assert refused['code'] == -32022 and refused['data']['requested'] == '1900-01-01' and '2026-07-28' in refused['data']['supported']
    assert tv_mcp.reply({'jsonrpc': '2.0', 'method': 'notifications/initialized'}, tv) is None
    listed = tv_mcp.reply({'jsonrpc': '2.0', 'id': 2, 'method': 'tools/list'}, tv)['result']['tools']
    assert listed == [{'name': 'volume', 'description': 'Volume', 'inputSchema': SCHEMA[0]['function']['parameters']}]
    assert tv.port == port
    done = tv_mcp.reply({'jsonrpc': '2.0', 'id': 3, 'method': 'tools/call',
                         'params': {'name': 'volume', 'arguments': {'action': 'up'}}}, tv)['result']
    assert done['isError'] is False and json.loads(done['content'][0]['text']) == {'level': 7}
    assert calls[-1] == ('/%s/tool/volume' % SECRET, {'action': 'up'})
    failed = tv_mcp.reply({'jsonrpc': '2.0', 'id': 4, 'method': 'tools/call', 'params': {'name': 'nothing'}}, tv)['result']
    assert failed['isError'] is True
    assert tv_mcp.reply({'jsonrpc': '2.0', 'id': 5, 'method': 'resources/list'}, tv)['error']['code'] == -32601
    server.shutdown()
    paired()
    print('tv_mcp: passed')


TOKEN = 'ab' * 32
seen = []


class FakeMcp(BaseHTTPRequestHandler):
    """The TV's /mcp: checks the token, echoes what it got, 202 for notifications."""
    def log_message(self, *args):
        pass

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers['Content-Length'])))
        seen.append((self.headers, body))
        if self.headers.get('Authorization') != 'Bearer ' + TOKEN:
            self.send_response(401)
            self.send_header('Content-Length', '0')
            self.end_headers()
            return
        if 'id' not in body:
            self.send_response(202)
            self.send_header('Content-Length', '0')
            self.end_headers()
            return
        out = json.dumps({'jsonrpc': '2.0', 'id': body['id'], 'result': {'resultType': 'complete', 'got': body.get('method')}}).encode()
        self.send_response(200)
        self.send_header('Content-Length', str(len(out)))
        self.end_headers()
        self.wfile.write(out)


def paired():
    server = HTTPServer(('127.0.0.1', 0), FakeMcp)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    link = tv_mcp.Paired({'tv': 'x', 'host': '127.0.0.1', 'port': server.server_address[1]}, TOKEN)
    modern = {'_meta': {'io.modelcontextprotocol/protocolVersion': '2026-07-28'}}
    answer = link.post({'jsonrpc': '2.0', 'id': 1, 'method': 'tools/list', 'params': modern})
    assert answer['result']['got'] == 'tools/list'
    headers = seen[-1][0]
    assert headers['MCP-Protocol-Version'] == '2026-07-28' and headers['Mcp-Method'] == 'tools/list'
    assert link.post({'jsonrpc': '2.0', 'method': 'notifications/initialized'}) is None   # 202: nothing to write
    # The older kind: initialize's capabilities go with each later request, so the stateless TV knows them.
    link.post({'jsonrpc': '2.0', 'id': 2, 'method': 'initialize', 'params': {'protocolVersion': '2025-06-18',
                                                                             'capabilities': {'elicitation': {}}}})
    link.post({'jsonrpc': '2.0', 'id': 3, 'method': 'tools/call', 'params': {'name': 'tv_status'}})
    assert seen[-1][1]['params']['_meta']['io.modelcontextprotocol/clientCapabilities'] == {'elicitation': {}}
    link.post({'jsonrpc': '2.0', 'id': 4, 'method': 'tools/list', 'params': modern})
    assert 'io.modelcontextprotocol/clientCapabilities' not in seen[-1][1]['params']['_meta']   # a modern one says its own
    try:
        tv_mcp.Paired(link.entry, 'cd' * 32).post({'jsonrpc': '2.0', 'id': 5, 'method': 'ping'})
        raise AssertionError('a wrong token went through')
    except RuntimeError as e:
        assert 'pair again' in str(e)
    server.shutdown()
    assert tv_mcp.pick([{'tv': 'a', 'name': 'Bedroom'}, {'tv': 'b', 'name': 'Living Room'}], 'living room')['tv'] == 'b'
    # The Mac's own tools: listed with the TV's, run here, only with paths that exist and private addresses.
    listed = tv_mcp.with_mac_tools({'method': 'tools/list', 'id': 1}, {'result': {'tools': [{'name': 'tv_status'}]}}, 'h')
    assert [t['name'] for t in listed['result']['tools']][:2] == ['tv_status', 'tv_send_photos']
    assert tv_mcp.with_mac_tools({'method': 'tools/list', 'id': 1}, None, 'h') is None   # asked of the TV first
    assert tv_mcp.with_mac_tools({'method': 'tools/call', 'id': 1, 'params': {'name': 'tv_status'}}, None, 'h') is None
    bad = tv_mcp.with_mac_tools({'method': 'tools/call', 'id': 1, 'params': {'name': 'tv_check_tv', 'arguments': {'address': '8.8.8.8'}}}, None, 'h')
    assert bad['result']['isError'] is True
    nofile = tv_mcp.mac_call('tv_send_photos', {'paths': ['/no/such/photo.jpg']}, 'h')
    assert nofile[1] is True and 'Not on this Mac' in nofile[0]
    # Not paired yet (a fresh Claude Desktop install): one tool that says how.
    first = tv_mcp.reply({'jsonrpc': '2.0', 'id': 9, 'method': 'tools/list'}, tv_mcp.Unpaired())['result']['tools']
    assert [t['name'] for t in first] == ['tv_how_to_pair']
    how = tv_mcp.reply({'jsonrpc': '2.0', 'id': 9, 'method': 'tools/call', 'params': {'name': 'tv_how_to_pair'}}, tv_mcp.Unpaired())
    assert 'Pair a Computer' in how['result']['content'][0]['text'] and how['result']['isError'] is False
    assert not tv_mcp.private('8.8.8.8') and tv_mcp.private('192.168.1.5') and not tv_mcp.private('tv.local')


if __name__ == '__main__':
    main()
