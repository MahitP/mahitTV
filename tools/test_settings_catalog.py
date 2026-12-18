#!/usr/bin/env python3
"""Settings' catalog (SettingsActivity.Catalog), which Claude finds and changes settings through, against the screen.

Read from the source, so it runs without Android: every row a Settings page adds has a key (or is one of the rows made
at runtime), each key says the page that really adds its row, switches and choices are what the screen treats them as,
and no key in tools/settings-keys.txt went away (a renamed key breaks what a computer remembered). A new key goes in
that file too.
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = open(os.path.join(ROOT, 'app/src/dev/mahit/tv/SettingsActivity.java'), encoding='utf-8').read()
KEYS = os.path.join(ROOT, 'tools/settings-keys.txt')
# Rows made at runtime (each light, profile, tip, app's usage) or standing for a page: found through their page.
DYNAMIC = {'R_BRAIN', 'R_LITTLE', 'R_CLAUDE_PC', 'R_GUEST', 'R_HUB', 'R_LIGHT', 'R_OTHER', 'R_OTHER_TV', 'R_OTHER_LEAVE', 'R_PICKER', 'R_TIP', 'R_USAGE', 'R_PAGE'}


def method(signature):
    start = SRC.index(signature)
    depth, i = 0, SRC.index('{', start)
    while True:
        if SRC[i] == '{':
            depth += 1
        elif SRC[i] == '}':
            depth -= 1
            if depth == 0:
                return SRC[start:i]
        i += 1


def fail(message):
    print('test_settings_catalog: ' + message)
    sys.exit(1)


build = method('private void buildSection(int s)')
blocks, current = {}, []
for line in build.splitlines():
    labels = re.findall(r'case ([SP]_[A-Z_]+):', line)
    if labels or re.match(r'\s+default:', line):
        current = labels or ['S_RESET']
        for label in current:
            blocks.setdefault(label, set())
        continue
    for row in re.findall(r'\b(R_[A-Z_0-9]+)\b', line):
        for label in current:
            blocks[label].add(row)

catalog = method('static final Entry[] ALL')
entries = re.findall(r'e\("([^"]+)", (R_[A-Z_0-9]+)(?: \+ \d+)?, ([SP]_[A-Z_]+), (\w+), "([^"]*)"\)', catalog)
if len(entries) < 100:
    fail('only %d entries read: the pattern no longer matches the table' % len(entries))

keys = [e[0] for e in entries]
if len(set(keys)) != len(keys):
    fail('a key twice: ' + ', '.join(sorted({k for k in keys if keys.count(k) > 1})))
for key, row, page, kind, words in entries:
    if not re.match(r'^[a-z_]+\.[a-z0-9_]+$', key):
        fail('%s: keys are section.row in lower case' % key)
    if row not in blocks.get(page, set()):
        fail('%s: %s isn\'t added on %s' % (key, row, page))
    if not words:
        fail('%s: give it the words people use for it' % key)

shown = set().union(*blocks.values())
named = {e[1] for e in entries}
missing = sorted(shown - named - DYNAMIC)
if missing:
    fail('rows Settings shows without a key: ' + ', '.join(missing))

switches = set(re.findall(r'case (R_[A-Z_0-9]+)', method('static boolean isSwitch(Context c, int id)')))
choices = set(re.findall(r'case (R_[A-Z_0-9]+)', method('private static boolean isEnum(int id)')))
for key, row, page, kind, words in entries:
    if kind == 'S' and row not in switches and row not in ('R_COIN', 'R_SEASON'):
        fail('%s: a switch, but the screen doesn\'t flip %s' % (key, row))
    if kind == 'C' and row not in choices and row != 'R_LANGUAGE':
        fail('%s: a choice, but the screen has no list for %s' % (key, row))
    if row in switches and kind not in ('S', 'N'):
        fail('%s: the screen flips %s, so it\'s a switch (or NEVER)' % (key, row))

kept = [k.strip() for k in open(KEYS, encoding='utf-8') if k.strip() and not k.startswith('#')]
gone = [k for k in kept if k not in keys]
if gone:
    fail('keys went away (a computer may remember them): ' + ', '.join(gone))
new = [k for k in keys if k not in kept]
if new:
    fail('new keys: add them to tools/settings-keys.txt: ' + ', '.join(new))

print('test_settings_catalog: %d keys, %d rows checked' % (len(keys), len(shown)))
