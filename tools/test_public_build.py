#!/usr/bin/env python3
"""Nothing that belongs to one household may be in the repository or in a release.

    python3 tools/test_public_build.py                   # the tracked files
    python3 tools/test_public_build.py Welly.apk …       # and these packages, built with --generic

What's private is read from the git-ignored config.properties (keys, addresses, the other people's names, the city's
position), so this file names nothing; without one (CI) only the fixed checks run.
WELLY_CONFIG=<path> reads another one (a worktree has none of its own). Standard library only."""
import io
import os
import re
import subprocess
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
NEVER_TRACKED = re.compile(r'^(personal/|config\.properties$|app/assets/(house\.json|profiles/)|web/rooms\.js$)|\.keystore$|(^|/)\.env')
NEVER_PACKED = re.compile(r'(^|/)(house\.json|rooms\.js|memoji\.png)$|(^|/)profiles/')
SECRETS = ('tmdb_key', 'watchmode_key', 'gemini_key', 'plex_url', 'plex_token', 'trakt_client_id', 'immich_server',
           'ollama_url', 'home_assistant_url', 'latitude', 'longitude')


def private():
    """What to look for, as {what it is: text}. The manager is left out: their name is in the licence."""
    path = os.environ.get('WELLY_CONFIG') or os.path.join(ROOT, 'config.properties')
    found = {}
    if not os.path.exists(path):
        return found
    conf = dict(line.strip().split('=', 1) for line in open(path, encoding='utf-8')
                if '=' in line and not line.lstrip().startswith('#'))
    example = open(os.path.join(ROOT, 'config.example.properties'), encoding='utf-8').read()
    for key in SECRETS:
        value = conf.get(key, '').strip()
        if len(value) >= 6 and value not in example:
            found[key] = value
    for i, fixture in enumerate(conf.get('kasa', '').split(',')):
        m = re.search(r'\d+\.\d+\.\d+\.\d+', fixture)
        if m and m.group() not in example:
            found['kasa light %d' % (i + 1)] = m.group()
    for i, person in enumerate(conf.get('profiles', '').split(',')):
        parts = person.split(':')
        if len(parts) > 2 and parts[2] not in ('manager', 'guest') and len(parts[1]) > 3:
            found['person %d' % (i + 1)] = parts[1]
    return found


def holds(data, value):
    return re.search(rb'(?<![\w.])' + re.escape(value.lower().encode()) + rb'(?![\w]|\.\d)', data.lower())


def check(tracked, read, secrets):
    """The problems in these files: never the private text itself, only which kind it is."""
    bad = ['%s must not be tracked' % f for f in tracked if NEVER_TRACKED.search(f)]
    for f in tracked:
        data = read(f)
        bad += ['%s holds %s' % (f, what) for what, value in secrets.items() if holds(data, value)]
    return bad


def package(path, secrets):
    bad = []
    with open(path, 'rb') as f:
        data = f.read()
    if data[:2] != b'PK':   # LG's .ipk is an ar of tars: the Samsung package has the same files
        return ['%s is not a zip' % path]
    z = zipfile.ZipFile(io.BytesIO(data))
    for n in z.namelist():
        if NEVER_PACKED.search(n):
            bad.append('%s packs %s' % (path, n))
        content = z.read(n)
        bad += ['%s: %s holds %s' % (path, n, what) for what, value in secrets.items() if holds(content, value)]
    return bad


def self_test():
    files = {'a.java': b'"192.168.1.77"', 'b.md': b'Ask Samira.', 'c.md': b'Samiral 192.168.1.770', 'personal/x': b''}
    bad = check(files, files.get, {'light': '192.168.1.77', 'person': 'Samira'})
    assert bad == ['personal/x must not be tracked', 'a.java holds light', 'b.md holds person'], bad


def main():
    self_test()
    secrets = private()
    tracked = subprocess.run(['git', 'ls-files', '-z'], cwd=ROOT, stdout=subprocess.PIPE, check=True).stdout.decode().split('\0')
    tracked = [f for f in tracked if f and os.path.isfile(os.path.join(ROOT, f))]

    def read(f):
        with open(os.path.join(ROOT, f), 'rb') as h:
            return h.read()
    bad = check(tracked, read, secrets)
    for path in sys.argv[1:]:
        bad += package(path, secrets)
    if bad:
        sys.exit('Something personal is in what everyone gets:\n  ' + '\n  '.join(bad))
    print('test_public_build: %d files and %d packages hold nothing personal (%d private values looked for)'
          % (len(tracked), len(sys.argv) - 1, len(secrets)))


if __name__ == '__main__':
    main()
