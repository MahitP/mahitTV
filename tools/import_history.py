#!/usr/bin/env python3
"""Your Netflix or YouTube history as a taste profile on the TV (couch-tv #16). Welly reads it for its picks, and titles
you've already watched leave the home screen's picks.

    python3 tools/import_history.py [IP] NetflixViewingHistory.csv [--profile me]
    python3 tools/import_history.py [IP] watch-history.json [--profile me]     # Google Takeout, YouTube, JSON format
    python3 tools/import_history.py [IP] --clear [--profile me]
    python3 tools/import_history.py --self-test

Netflix: Account > Profile > Viewing activity > Download all. YouTube: takeout.google.com, YouTube, history, JSON.
Only a summary goes to the TV (the shows and films, how often, and the channels), never the dates or links; it stays in
the app's private files, per profile (the ids in config.properties' `profiles=`), one file per service (sending
Netflix's again replaces Netflix's, YouTube's stays), and nothing is sent anywhere else.
"""
import csv
import json
import os
import re
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import photos  # noqa: E402  (adb and the TV's inbox)

MAX_BYTES = 64 * 1024   # History.MAX_BYTES
KEEP = 60
EPISODIC = re.compile(r'\b(season|series|episode|chapter|part|volume|book|limited series|collection)\b', re.I)


def clean(text, cut=80):
    text = re.sub(r'[\x00-\x1f\x7f]', '', text or '').strip()
    return text[:cut]


def netflix(rows):
    """Netflix's CSV rows (Title, Date; newest first) → shows (by episodes watched) and films (newest first)."""
    shows, films = {}, []
    for row in rows:
        title = clean(row.get('Title', ''), 200)
        if not title:
            continue
        parts = title.split(': ')
        if len(parts) >= 3 or (len(parts) == 2 and EPISODIC.search(parts[1])):
            show = clean(parts[0])
            shows[show] = shows.get(show, 0) + 1
        elif clean(title) not in films:
            films.append(clean(title))
    ranked = sorted(shows.items(), key=lambda kv: -kv[1])   # stable: ties keep the newest first
    return {'source': 'netflix',
            'shows': [{'title': t, 'count': n} for t, n in ranked[:KEEP]],
            'movies': [{'title': t, 'count': 1} for t in films[:KEEP]],
            'channels': []}


def youtube(items):
    """Takeout's watch-history.json → the channels watched most (ads and removed videos left out)."""
    channels = {}
    for it in items if isinstance(items, list) else []:
        if not isinstance(it, dict) or any(d.get('name') == 'From Google Ads' for d in it.get('details', []) or []):
            continue
        subs = it.get('subtitles') or []
        name = clean(subs[0].get('name', '')) if subs and isinstance(subs[0], dict) else ''
        if name:
            channels[name] = channels.get(name, 0) + 1
    ranked = sorted(channels.items(), key=lambda kv: -kv[1])
    return {'source': 'youtube', 'shows': [], 'movies': [],
            'channels': [{'title': t, 'count': n} for t, n in ranked[:KEEP]]}


def read(path):
    if path.lower().endswith('.json'):
        with open(path, encoding='utf-8') as f:
            return youtube(json.load(f))
    with open(path, encoding='utf-8-sig', newline='') as f:
        return netflix(csv.DictReader(f))


def main(args):
    profile = 'me'
    if '--profile' in args:
        i = args.index('--profile')
        profile = args[i + 1] if i + 1 < len(args) else ''
        del args[i:i + 2]
    if not re.fullmatch(r'[A-Za-z0-9_-]{1,40}', profile):
        print('--profile takes a profile id from config.properties (letters, digits, _ and -).')
        return 2
    clear = '--clear' in args
    if clear:
        args.remove('--clear')
    if not photos.connect(args):
        return 1
    if clear:
        taste, name = {}, f'history~{profile}~clear'
    else:
        if len(args) != 1 or not os.path.isfile(args[0]):
            print(__doc__)
            return 2
        taste = read(args[0])
        print(f"Read {len(taste['shows'])} shows, {len(taste['movies'])} films and {len(taste['channels'])} channels.")
        if not any(taste[k] for k in ('shows', 'movies', 'channels')):
            print('Nothing to send: is this Netflix\'s viewing history CSV or YouTube\'s watch-history.json?')
            return 1
        name = f"history~{profile}~{taste.pop('source')}.json"
    body = json.dumps(taste, ensure_ascii=False).encode('utf-8')
    while len(body) > MAX_BYTES:   # trim the long tails until it fits
        for k in ('movies', 'shows', 'channels'):
            if taste.get(k):
                taste[k].pop()
        body = json.dumps(taste, ensure_ascii=False).encode('utf-8')
    direct = photos.way_in()
    if direct is None:
        return 1
    with tempfile.NamedTemporaryFile(suffix='.json', delete=False) as f:
        f.write(body)
    try:
        error = photos.send(f.name, name, direct)
    finally:
        os.unlink(f.name)
    if error:
        print('Could not send it: ' + error)
        return 1
    print('Cleared.' if clear else f"Sent to profile '{profile}': Welly knows it next time you ask.")
    return 0


def self_test():
    rows = [{'Title': 'Stranger Things: Stranger Things 4: Chapter One', 'Date': '1/2/26'},
            {'Title': 'Stranger Things: Stranger Things 3: Chapter Eight', 'Date': '1/1/26'},
            {'Title': 'Dark: Season 1: Secrets', 'Date': '12/30/25'},
            {'Title': 'Glass Onion: A Knives Out Mystery', 'Date': '12/29/25'},
            {'Title': 'The Irishman', 'Date': '12/28/25'},
            {'Title': 'Wednesday: Season 1', 'Date': '12/27/25'},
            {'Title': 'The Irishman', 'Date': '12/20/25'},
            {'Title': '\x07', 'Date': ''}]
    n = netflix(rows)
    assert n['shows'][0] == {'title': 'Stranger Things', 'count': 2}, n
    assert [s['title'] for s in n['shows']] == ['Stranger Things', 'Dark', 'Wednesday'], n
    assert [m['title'] for m in n['movies']] == ['Glass Onion: A Knives Out Mystery', 'The Irishman'], n
    y = youtube([{'title': 'Watched a', 'subtitles': [{'name': 'Veritasium'}]},
                 {'title': 'Watched b', 'subtitles': [{'name': 'Veritasium'}]},
                 {'title': 'Watched c', 'subtitles': [{'name': 'Ad Co'}], 'details': [{'name': 'From Google Ads'}]},
                 {'title': 'Watched a video that has been removed'},
                 {'title': 'Watched d', 'subtitles': [{'name': 'Kurzgesagt'}]}])
    assert y['channels'] == [{'title': 'Veritasium', 'count': 2}, {'title': 'Kurzgesagt', 'count': 1}], y
    assert youtube({'not': 'a list'})['channels'] == []
    print('import_history.py: self-test passed')


if __name__ == '__main__':
    if sys.argv[1:] == ['--self-test']:
        self_test()
    else:
        sys.exit(main(sys.argv[1:]))
