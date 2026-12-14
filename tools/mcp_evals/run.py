#!/usr/bin/env python3
"""The MCP evals (docs/notes/CLAUDE-MCP-PLAN.md Phase 7): 60 things people ask, and the tools Claude should reach for.

    python3 tools/mcp_evals/run.py --check            # every task names tools that exist and keys the catalog has
    python3 tools/mcp_evals/run.py                     # runs each ask through Claude Code against the paired TV

The full run changes things on the TV (it's meant to): do it with the TV in front of you, then undo what you don't
want. It needs `claude` (Claude Code) with welly added (`claude mcp add welly -- python3 tools/tv_mcp.py`).
"""
import json
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
TOOLS = os.path.join(HERE, '..')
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
            assert e in names, '%s: no tool %s' % (t['ask'], e)
        if 'key' in t:
            assert t['key'] in keys, '%s: no setting %s' % (t['ask'], t['key'])
    print('mcp_evals: %d tasks, every tool and key exists' % len(tasks()))


def called(ask):
    """The welly tool calls Claude Code makes for one ask: [(name, input)]."""
    out = subprocess.run(['claude', '-p', ask, '--output-format', 'stream-json', '--verbose',
                          '--allowedTools', 'mcp__welly'], capture_output=True, text=True, timeout=300).stdout
    calls = []
    for line in out.splitlines():
        try:
            event = json.loads(line)
        except ValueError:
            continue
        for block in (event.get('message') or {}).get('content') or []:
            if isinstance(block, dict) and block.get('type') == 'tool_use' and block.get('name', '').startswith('mcp__welly__'):
                calls.append((block['name'][len('mcp__welly__'):], block.get('input') or {}))
    return calls


def run():
    passed = 0
    for t in tasks():
        calls = called(t['ask'])
        names = {n for n, _ in calls}
        ok = all(e in names for e in t['expect'])
        if ok and 'key' in t:
            used = [i.get('key') for n, i in calls if n in KEYED] + [k for n, i in calls if n == 'tv_set_setting' for k in (i.get('changes') or {})]
            ok = t['key'] in used
        passed += ok
        print('%s %s  →  %s' % ('PASS' if ok else 'FAIL', t['ask'], ', '.join(n for n, _ in calls) or 'no tools'))
    rate = 100.0 * passed / len(tasks())
    print('mcp_evals: %d/%d (%.0f %%), goal 95 %%' % (passed, len(tasks()), rate))
    sys.exit(0 if rate >= 95 else 1)


if __name__ == '__main__':
    check() if '--check' in sys.argv else run()
