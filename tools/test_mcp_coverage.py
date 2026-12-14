#!/usr/bin/env python3
"""Every MCP tool is in tools/mcp-coverage.txt, and every tool that file names exists (docs/notes/CLAUDE-MCP-PLAN.md §4.3e)."""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SETTINGS = {'tv_find_setting', 'tv_get_setting', 'tv_set_setting', 'tv_show_setting', 'tv_undo'}


def main():
    java = open(os.path.join(HERE, '..', 'app', 'src', 'dev', 'mahit', 'tv', 'McpTools.java'), encoding='utf-8').read()
    tv = set(re.findall(r'add\("(tv_\w+)"', java))
    sys.path.insert(0, HERE)
    import tv_mcp
    mac = {m[0] for m in tv_mcp.MAC_TOOLS}
    assert not tv & mac, 'on both the TV and the Mac: %s' % (tv & mac)
    named = set()
    for line in open(os.path.join(HERE, 'mcp-coverage.txt'), encoding='utf-8'):
        if not line.strip() or line.startswith('#'):
            continue
        part, _, tools = line.partition(':')
        assert tools.strip(), 'no tools for ' + part
        for t in (x.strip() for x in tools.split(',')):
            named |= SETTINGS if t == 'settings' else {t}
    missing = named - tv - mac
    assert not missing, 'mcp-coverage.txt names tools that don\'t exist: %s' % sorted(missing)
    unnamed = (tv | mac) - named
    assert not unnamed, 'tools not in mcp-coverage.txt: %s' % sorted(unnamed)
    for t in tv:   # each one dispatched
        assert 'case "%s"' % t in java, t + ' is declared but call() has no case for it'
    print('test_mcp_coverage: %d TV tools, %d Mac tools, all covered' % (len(tv), len(mac)))


if __name__ == '__main__':
    main()
