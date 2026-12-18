#!/usr/bin/env python3
"""Packs the bridge as a Claude Desktop extension (docs/notes/CLAUDE-MCP-PLAN.md Phase 5): out/welly.mcpb, a zip with the MCPB
manifest, tv_mcp.py and the scripts its Mac-side tools run. Double-click it to install in Claude Desktop. Pairing still
happens in Terminal (python3 tools/tv_mcp.py pair): until then the extension offers one tool that says how.

    python3 tools/make_mcpb.py
"""
import json
import os
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, '..')
REPO_FILES = ['app/src/dev/mahit/tv/HomeMode.java', 'app/assets/fonts/Antonio-Light.ttf', 'app/assets/fonts/Antonio-OFL.txt']
SCRIPTS = ['tv_mcp.py', 'photos.py', 'scene.py', 'card.py', 'import_history.py', 'check_tv.py']


def manifest():
    import tv_mcp
    return {
        'manifest_version': '0.3',
        'name': 'welly',
        'display_name': 'WellyTV',
        'version': tv_mcp.SERVER_INFO['version'] + '.0',
        'description': 'Run your Welly from Claude: find and change settings, play, apps, lights, and the TV Remote card.',
        'long_description': 'Pair once with the TV (Settings > System > Connect Claude), then ask Claude to change the clock '
                            'colour, start movie night or show you the TV. Everything stays on your home network.',
        'author': {'name': 'Welly'},
        'icon': 'icon.png',
        'server': {'type': 'python', 'entry_point': 'server/tv_mcp.py',
                   'mcp_config': {'command': 'python3', 'args': ['${__dirname}/server/tv_mcp.py'], 'env': {}}},
        'tools_generated': True,
        'compatibility': {'platforms': ['darwin', 'linux'], 'runtimes': {'python': '>=3.8'}},
        'privacy_policies': [],
    }


def main():
    import sys
    sys.path.insert(0, HERE)
    out = os.path.join(ROOT, 'out', 'welly.mcpb')
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as z:
        z.writestr('manifest.json', json.dumps(manifest(), indent=2))
        z.write(os.path.join(ROOT, 'app', 'assets', 'mcp', 'icons', 'tv.png'), 'icon.png')
        for s in SCRIPTS:
            z.write(os.path.join(HERE, s), 'server/' + s)
        for f in REPO_FILES:   # read by check_tv.py (the promo list) and scene.py (the clock's font), from server/..
            z.write(os.path.join(ROOT, f), f)
    with zipfile.ZipFile(out) as z:   # self-check: the entry point and every Mac tool's script are in it
        names = set(z.namelist())
        import tv_mcp
        assert 'server/tv_mcp.py' in names and all('server/' + m[2] in names for m in tv_mcp.MAC_TOOLS), names
    print('Built %s (%d KB)' % (os.path.relpath(out, ROOT), os.path.getsize(out) // 1024))


if __name__ == '__main__':
    main()
