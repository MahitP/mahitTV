#!/usr/bin/env python3
"""Smoke test for a paired Welly (docs/notes/CLAUDE-MCP-PLAN.md Phase 7): read-only calls through the real /mcp, nothing changes.

    python3 tools/mcp_smoke.py          # the paired TV (WELLY_TV=<name> picks one)
    python3 tools/mcp_smoke.py --self-test
"""
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import tv_mcp  # noqa: E402

META = {tv_mcp.META_VERSION: tv_mcp.MODERN[0], 'io.modelcontextprotocol/clientInfo': {'name': 'mcp_smoke', 'version': '1'},
        'io.modelcontextprotocol/clientCapabilities': {}}


def run(link):
    n = [0]

    def ask(method, params=None):
        n[0] += 1
        p = dict(params or {})
        p['_meta'] = META
        t = time.time()
        answer = link.post({'jsonrpc': '2.0', 'id': n[0], 'method': method, 'params': p})
        assert answer and 'result' in answer, '%s: %s' % (method, answer)
        return answer['result'], int((time.time() - t) * 1000)

    def tool(name, args=None):
        r, ms = ask('tools/call', {'name': name, 'arguments': args or {}})
        assert r.get('resultType') == 'complete' and not r.get('isError'), '%s: %s' % (name, r)
        return r, ms

    checks = []
    found, ms = ask('server/discover')
    checks.append('discover %d ms: %s' % (ms, found['_meta']['io.modelcontextprotocol/serverInfo'].get('title')))
    listed, ms = ask('tools/list')
    names = {t['name'] for t in listed['tools']}
    for want in ('tv_status', 'tv_find_setting', 'tv_set_setting', 'tv_show_setting', 'tv_undo'):
        assert want in names, want + ' missing from tools/list'
    checks.append('tools/list %d ms: %d tools' % (ms, len(names)))
    r, ms = tool('tv_status')
    checks.append('tv_status %d ms' % ms)
    r, ms = tool('tv_find_setting', {'query': 'clock colour'})
    keys = [m['key'] for m in r['structuredContent']['matches']]
    assert 'appearance.clock_colour' in keys, keys
    checks.append('tv_find_setting %d ms: %s first' % (ms, keys[0]))
    r, ms = tool('tv_get_setting', {'key': 'appearance.clock_colour'})
    value = r['structuredContent']['value']
    r, ms = tool('tv_set_setting', {'key': 'appearance.clock_colour', 'value': value, 'preview': True})
    assert r['structuredContent']['preview'] is True
    checks.append('preview %d ms (nothing changed)' % ms)
    res, ms = ask('resources/read', {'uri': 'welly://settings'})
    checks.append('welly://settings %d ms' % ms)
    prompts, ms = ask('prompts/list')
    assert any(p['name'] == 'diagnose' for p in prompts['prompts'])
    for c in checks:
        print('  ' + c)
    print('mcp_smoke: passed')


class Stub:
    """The TV's answers for --self-test: just enough of each."""
    entry = {'host': 'stub'}

    def post(self, m):
        method, p = m['method'], m.get('params', {})
        r = {'resultType': 'complete'}
        if method == 'server/discover':
            r['_meta'] = {'io.modelcontextprotocol/serverInfo': {'title': 'Stub TV'}}
        elif method == 'tools/list':
            r['tools'] = [{'name': n} for n in ('tv_status', 'tv_find_setting', 'tv_get_setting', 'tv_set_setting', 'tv_show_setting', 'tv_undo')]
        elif method == 'tools/call':
            name = p['name']
            r['content'] = []
            r['structuredContent'] = {'tv_find_setting': {'matches': [{'key': 'appearance.clock_colour'}]},
                                      'tv_get_setting': {'value': 'auto'}, 'tv_set_setting': {'preview': True}}.get(name, {})
        elif method == 'prompts/list':
            r['prompts'] = [{'name': 'diagnose'}]
        return {'jsonrpc': '2.0', 'id': m['id'], 'result': r}


def main():
    if '--self-test' in sys.argv:
        return run(Stub())
    t = tv_mcp.pick(tv_mcp.load_tvs(), os.environ.get('WELLY_TV'))
    token = t and tv_mcp.read_token(t['tv'])
    if not token:
        sys.exit('mcp_smoke: not paired yet: python3 tools/tv_mcp.py pair')
    run(tv_mcp.Paired(t, token))


if __name__ == '__main__':
    main()
