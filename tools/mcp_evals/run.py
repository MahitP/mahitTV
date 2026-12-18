#!/usr/bin/env python3
"""The MCP evals (docs/notes/CLAUDE-MCP-PLAN.md Phase 7): 60 things people ask, and the tools Claude should reach for.

    python3 tools/mcp_evals/run.py --check            # every task names tools that exist and keys the catalog has
    python3 tools/mcp_evals/run.py                     # runs each ask through Claude Code against the paired TV
    python3 tools/mcp_evals/run.py --skip 43,54,55     # holds those tasks back (by number, from 0): lights at night, another TV

The full run changes things on the TV (it's meant to): do it with the TV in front of you. Every setting is saved first
and put back at the end, also when the run is stopped; a run that was killed is put back when the next one starts, or with
--restore. The Dock, My List, reminders, volume and brightness aren't settings: put those back yourself. It needs `claude` (Claude Code), signed in, and this computer paired with the TV.
"""
import json
import os
import re
import subprocess
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
TOOLS = os.path.join(HERE, '..')
SAVED = os.path.expanduser('~/.welly/mcp-evals-settings.json')   # the TV's settings before the run (not in out/: check.sh wipes it)
KEYED = {'tv_set_setting', 'tv_show_setting', 'tv_get_setting'}


def tasks():
    return json.load(open(os.path.join(HERE, 'tasks.json'), encoding='utf-8'))['tasks']


def check():
    java = open(os.path.join(TOOLS, '..', 'app', 'src', 'dev', 'mahit', 'tv', 'McpTools.java'), encoding='utf-8').read()
    sys.path.insert(0, TOOLS)
    import tv_mcp
    names = set(re.findall(r'add\("(tv_\w+)"', java)) | {m[0] for m in tv_mcp.MAC_TOOLS}
    keys = {k.strip() for k in open(os.path.join(TOOLS, 'settings-keys.txt'), encoding='utf-8') if k.strip() and not k.startswith('#')}
    for t in tasks():
        for e in t['expect']:
            assert set(e.split('|')) <= names, '%s: no tool %s' % (t['ask'], e)
        if 'key' in t:
            assert t['key'] in keys, '%s: no setting %s' % (t['ask'], t['key'])
    assert changed({'a': 'on', 'b': 'x'}, {'a': 'off', 'b': 'x', 'c': 'new'}) == {'a': 'on'}
    print('mcp_evals: %d tasks, every tool and key exists' % len(tasks()))


def called(ask):
    """The welly tool calls Claude Code makes for one ask: [(name, input)]."""
    # Only Welly's tools, from an empty folder: the computer's own settings may allow the shell, mail or a calendar.
    config = json.dumps({'mcpServers': {'welly': {'command': sys.executable, 'args': [os.path.abspath(os.path.join(TOOLS, 'tv_mcp.py'))]}}})
    with tempfile.TemporaryDirectory() as empty:
        out = subprocess.run(['claude', '-p', ask, '--output-format', 'stream-json', '--verbose', '--permission-mode', 'default',
                              '--strict-mcp-config', '--mcp-config', config, '--allowedTools', 'mcp__welly',
                              '--append-system-prompt', 'The person is on the couch, talking about their TV.'],
                             capture_output=True, text=True, timeout=300, stdin=subprocess.DEVNULL, cwd=empty).stdout
    calls = []
    for line in out.splitlines():
        try:
            event = json.loads(line)
        except ValueError:
            continue
        if event.get('type') == 'result' and event.get('is_error') and not calls:   # signed out, no credit…: not Welly's fail
            sys.exit('mcp_evals: Claude Code itself failed (%s); nothing was asked' % str(event.get('result'))[:200])
        message = event.get('message')   # plain text in a system event (a refused command)
        for block in (message.get('content') if isinstance(message, dict) else None) or []:
            if isinstance(block, dict) and block.get('type') == 'tool_use' and block.get('name', '').startswith('mcp__welly__'):
                calls.append((block['name'][len('mcp__welly__'):], block.get('input') or {}))
    return calls


def link():
    sys.path.insert(0, TOOLS)
    import tv_mcp
    tv = tv_mcp.pick(tv_mcp.load_tvs(), os.environ.get('WELLY_TV'))
    if not tv:
        sys.exit('mcp_evals: not paired yet: python3 tools/tv_mcp.py pair')
    return tv_mcp.Paired(tv, tv_mcp.read_token(tv['tv']))


def settings(tv):
    """Every setting with a value: {key: value}."""
    r = tv.post({'jsonrpc': '2.0', 'id': 1, 'method': 'resources/read', 'params': {'uri': 'welly://settings'}})
    return {x['key']: x['value'] for x in json.loads(r['result']['contents'][0]['text']) if 'value' in x}


def changed(before, now):
    return {k: v for k, v in before.items() if now.get(k) != v}


def put(tv, changes):
    tv.post({'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {
        'name': 'tv_set_setting', 'arguments': {'changes': changes}}})


def restore(tv):
    """Puts back what SAVED has, 12 at a time (the TV's limit); SAVED stays until the TV has it all."""
    before = json.load(open(SAVED, encoding='utf-8'))
    back = list(changed(before, settings(tv)).items())
    for i in range(0, len(back), 12):
        put(tv, dict(back[i:i + 12]))
    left = changed(before, settings(tv)) if back else {}
    if left:
        sys.exit('mcp_evals: NOT put back: %s. If "Who\'s Watching?" shows, pick a profile on the TV, then --restore' % ', '.join('%s=%s' % x for x in left.items()))
    os.remove(SAVED)
    print('mcp_evals: settings put back (%d had changed)' % len(back))


def run(skip):
    tv = link()
    if os.path.exists(SAVED):
        restore(tv)
    os.makedirs(os.path.dirname(SAVED), exist_ok=True)
    with open(SAVED, 'w', encoding='utf-8') as f:
        json.dump(settings(tv), f)
    try:
        rate = ask_all(tv, skip)
    finally:
        time.sleep(60)   # the asks may have used up the TV's 30 calls a minute
        restore(tv)
    sys.exit(0 if rate >= 95 else 1)


def ask_all(tv, skip):
    passed = 0
    todo = [t for i, t in enumerate(tasks()) if i not in skip]
    for t in todo:
        if 'first' in t:
            put(tv, {t['key']: t['first']})
        calls = called(t['ask'])
        names = {n for n, _ in calls}
        ok = all(names & set(e.split('|')) for e in t['expect'])
        if ok and 'key' in t:
            used = [i.get('key') for n, i in calls if n in KEYED] + [k for n, i in calls if n == 'tv_set_setting' and isinstance(i.get('changes'), dict) for k in i['changes']]
            ok = t['key'] in used
        passed += ok
        print('%s %s  →  %s' % ('PASS' if ok else 'FAIL', t['ask'], ', '.join(n for n, _ in calls) or 'no tools'), flush=True)
        time.sleep(5)   # the TV takes 30 calls a minute
    rate = 100.0 * passed / len(todo)
    print('mcp_evals: %d/%d (%.0f %%), goal 95 %%%s' % (passed, len(todo), rate, ', %d held back' % len(skip) if skip else ''))
    return rate


if __name__ == '__main__':
    if '--check' in sys.argv:
        check()
    elif '--restore' in sys.argv:
        restore(link())
    else:
        held = sys.argv[sys.argv.index('--skip') + 1] if '--skip' in sys.argv else ''
        run({int(n) for n in held.split(',') if n.strip()})
