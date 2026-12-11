#!/usr/bin/env python3
"""Sends your own cards to mahitTV's home screen (Settings > Widgets > Your Cards).

    python3 tools/card.py 192.168.1.50 cards.json
    python3 tools/card.py cards.json              # the TV adb is already connected to
    python3 tools/card.py --clear                 # takes them all off

cards.json:

    {"cards": [
      {"id": "steps", "title": "Steps", "value": "8,412", "subtitle": "Goal 10,000"},
      {"id": "trip", "title": "Tokyo", "value": "12 days", "subtitle": "Until we fly", "image": "tokyo.jpg"}
    ]}

At most 8 cards and 64 KB. Plain text only: `id` (a-z, 0-9 and -), `title` (40 characters), `value` (24),
`subtitle` (80), and `image`, a JPEG, PNG or WebP next to cards.json (4 MB at most), shown behind the text. The
pictures go first and cards.json last (the TV drops pictures it no longer names), through the same inbox as tools/photos.py; the TV shows them the next time
the home screen opens. Sending again replaces them all.
"""
import json
import os
import re
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import photos  # noqa: E402  (adb and the TV's inbox)

MAX_CARDS, MAX_BYTES, MAX_IMAGE = 8, 64 * 1024, 4 << 20
LIMITS = {'title': 40, 'value': 24, 'subtitle': 80}
IMAGES = ('.jpg', '.jpeg', '.png', '.webp')


def plain(text, limit):
    """As the TV's Glance.plain: one line, no control characters, cut with an ellipsis."""
    t = re.sub(r'\s+', ' ', re.sub(r'[\x00-\x1f\x7f-\x9f​-‏ -‮⁠-⁤﻿]+', ' ', str(text))).strip()
    return t if len(t) <= limit else t[:limit - 1].strip() + '…'


def cards(data, base):
    """The cards to send and the problems found: ([card], [(id, picture path)], [problem])."""
    out, pictures, problems = [], [], []
    listed = data.get('cards') if isinstance(data, dict) else None
    if not isinstance(listed, list):
        return out, pictures, ['cards.json needs {"cards": [...]}']
    ids = set()
    for i, c in enumerate(listed):
        if not isinstance(c, dict):
            problems.append(f'card {i + 1}: not an object')
            continue
        cid = str(c.get('id', ''))
        if not re.fullmatch(r'[a-z0-9-]{1,40}', cid) or cid in ids:
            problems.append(f'card {i + 1}: id must be a-z, 0-9 and -, and different from the others')
            continue
        card = {'id': cid, **{k: plain(c.get(k, ''), n) for k, n in LIMITS.items()}}
        if not card['title']:
            problems.append(f'{cid}: needs a title')
            continue
        image = c.get('image')
        if image:
            path = os.path.join(base, str(image))
            if not os.path.isfile(path) or not path.lower().endswith(IMAGES) or os.path.getsize(path) > MAX_IMAGE:
                problems.append(f'{cid}: {image} must be a JPEG, PNG or WebP of 4 MB at most, next to cards.json')
                continue
            pictures.append((cid, path))
            card['image'] = '1'
        ids.add(cid)
        out.append(card)
        if len(out) == MAX_CARDS:
            if i + 1 < len(listed):
                problems.append(f'only the first {MAX_CARDS} cards go')
            break
    if len(json.dumps({'cards': out}, ensure_ascii=False).encode()) > MAX_BYTES:
        problems.append('cards.json is over 64 KB')
    return out, pictures, problems


def self_test():
    with tempfile.TemporaryDirectory() as d:
        open(os.path.join(d, 'a.jpg'), 'wb').write(b'\xff\xd8\xff')
        got, pics, problems = cards({'cards': [
            {'id': 'steps', 'title': 'Steps\n<b>', 'value': 8412},
            {'id': 'steps', 'title': 'Again'},
            {'id': 'Bad Id', 'title': 'x'},
            {'id': 'trip', 'title': 'Tokyo', 'image': 'a.jpg'},
            {'id': 'none', 'value': '1'},
            {'id': 'gone', 'title': 'x', 'image': 'missing.png'},
        ]}, d)
        assert [c['id'] for c in got] == ['steps', 'trip'], got
        assert got[0]['title'] == 'Steps <b>' and got[0]['value'] == '8412', got[0]
        assert pics == [('trip', os.path.join(d, 'a.jpg'))] and got[1]['image'] == '1'
        assert len(problems) == 4, problems
        assert plain('x' * 50, 40) == 'x' * 39 + '…'
        many, _, problems = cards({'cards': [{'id': f'c{i}', 'title': 't'} for i in range(10)]}, d)
        assert len(many) == 8 and problems == ['only the first 8 cards go'], problems
        assert cards([], d)[2], 'a list alone is refused'
    print('card.py: self-test passed')


def main():
    args = sys.argv[1:]
    if args[:1] == ['--self-test']:
        self_test()
        return 0
    if not args or args[0] in ('-h', '--help'):
        print(__doc__)
        return 0
    if not photos.connect(args):
        return 1
    clear = '--clear' in args
    files = [a for a in args if a != '--clear']
    if not clear and len(files) != 1:
        print('Give one cards.json (or --clear).')
        return 1
    if not clear:
        try:
            with open(files[0], encoding='utf-8') as f:
                data = json.load(f)
        except (OSError, ValueError) as e:
            print(f'Could not read {files[0]}: {e}')
            return 1
        got, pictures, problems = cards(data, os.path.dirname(os.path.abspath(files[0])))
        for p in problems:
            print('  ' + p)
        if not got:
            print('No cards to send.')
            return 1
    direct = photos.way_in()
    if direct is None:
        return 1
    with tempfile.TemporaryDirectory() as d:
        sends = [] if not clear else [(os.path.join(d, 'clear'), 'card~clear')]
        if clear:
            open(sends[0][0], 'w').close()
        else:
            # The pictures, then the list (the TV drops pictures the new list doesn't name).
            sends += [(path, f'card~{cid}.img') for cid, path in pictures]
            listed = os.path.join(d, 'cards.json')
            with open(listed, 'w', encoding='utf-8') as f:
                json.dump({'cards': got}, f, ensure_ascii=False)
            sends.append((listed, 'card~cards.json'))
        for path, name in sends:
            error = photos.send(path, name, direct)
            if error is not None:
                print(f'Could not send {name}: {error}')
                return 1
    print('Cleared: they go the next time the home screen opens.' if clear
          else f'Sent {len(got)} card(s): they show the next time the home screen opens (Settings > Widgets > Your Cards).')
    return 0


if __name__ == '__main__':
    sys.exit(main())
