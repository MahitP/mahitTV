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
OWN = ('profiles.', 'welly.', 'photos.', 'appearance.theme', 'appearance.clock_colour', 'startup.sounds')   # each person's; the rest is the whole TV's
ENDS = {'tv_screen_off', 'tv_lock'}   # these sign the person out: asked last, with the settings already back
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
    assert theirs({'appearance.theme': 'auto', 'appearance.clock': 'auto'}, True) == {'appearance.theme': 'auto', 'appearance.clock': 'auto'}
    assert theirs({'appearance.theme': 'auto', 'appearance.clock': 'auto'}, False) == {'appearance.clock': 'auto'}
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


def tool(tv, name, args):
    return tv.post({'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {'name': name, 'arguments': args}})['result']


def put(tv, changes):
    tool(tv, 'tv_set_setting', {'changes': changes})


def who(tv):
    """Who's signed in, or None while "Who's Watching?" shows (the TV refuses even a preview then)."""
    if tool(tv, 'tv_set_setting', {'key': 'startup.reduce_motion', 'value': 'off', 'preview': True}).get('isError'):
        return None
    return next((p['name'] for p in tool(tv, 'tv_profiles', {})['structuredContent']['profiles'] if p['watching']), None)


def theirs(changes, same):
    """What may be put back now: with someone else signed in, only the whole TV's settings, never that person's."""
    return {k: v for k, v in changes.items() if same or not k.startswith(OWN)}


def restore(tv):
    """Puts back what SAVED has, 12 at a time (the TV's limit); SAVED stays until the TV has it all."""
    saved = json.load(open(SAVED, encoding='utf-8'))
    now = who(tv)
    if not now:
        sys.exit('mcp_evals: NOT put back: "Who\'s Watching?" shows. %s signs in on the TV, then --restore' % saved['who'])
    back = list(theirs(changed(saved['settings'], settings(tv)), now == saved['who']).items())
    for i in range(0, len(back), 12):
        put(tv, dict(back[i:i + 12]))
    if now != saved['who']:
        sys.exit('mcp_evals: %s is signed in now, so only the whole TV\'s settings were put back. %s signs in, then --restore' % (now, saved['who']))
    left = changed(saved['settings'], settings(tv)) if back else {}
    if left:
        sys.exit('mcp_evals: NOT put back: %s. Try --restore, or set them on the TV' % ', '.join('%s=%s' % x for x in left.items()))
    os.remove(SAVED)
    print('mcp_evals: settings put back (%d had changed)' % len(back))


def run(skip):
    tv = link()
    if os.path.exists(SAVED):
        restore(tv)
    me = who(tv)
    if not me:
        sys.exit('mcp_evals: pick a profile on the TV first')
    os.makedirs(os.path.dirname(SAVED), exist_ok=True)
    with open(SAVED, 'w', encoding='utf-8') as f:
        json.dump({'who': me, 'settings': settings(tv)}, f)
    todo = [t for i, t in enumerate(tasks()) if i not in skip]
    last = [t for t in todo if ENDS & set(t['expect'])]
    try:
        passed = ask_all(tv, [t for t in todo if t not in last], me)
    finally:
        time.sleep(60)   # the asks may have used up the TV's 30 calls a minute
        restore(tv)
    passed += ask_all(tv, last, None)
    rate = 100.0 * passed / len(todo)
    print('mcp_evals: %d/%d (%.0f %%), goal 95 %%%s' % (passed, len(todo), rate, ', %d held back' % len(skip) if skip else ''))
    sys.exit(0 if rate >= 95 else 1)


def ask_all(tv, todo, me):
    passed = 0
    for t in todo:
        if me and who(tv) != me:   # someone took the TV: stop before anything lands on their profile
            sys.exit('mcp_evals: stopped, %s isn\'t signed in any more' % me)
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
    return passed


if __name__ == '__main__':
    if '--check' in sys.argv:
        check()
    elif '--restore' in sys.argv:
        restore(link())
    else:
        held = sys.argv[sys.argv.index('--skip') + 1] if '--skip' in sys.argv else ''
        run({int(n) for n in held.split(',') if n.strip()})
