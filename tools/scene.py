#!/usr/bin/env python3
"""Turns your photos into Clock Scenes: the clock goes behind what's in front (hills, trees, people), as BetterTab's
3D Wallpaper Engine does, and the scene joins the others on the TV tab and the Nature Clock screensaver.

    python3 tools/scene.py 192.168.1.50 lake.jpg                 # make it and send it
    python3 tools/scene.py lake.jpg --name "Lake Tahoe"          # the TV adb is already connected to
    python3 tools/scene.py lake.jpg --preview                    # only make it: out/scenes/<id>/preview.jpg
    python3 tools/scene.py lake.jpg --clock-top 110              # the clock lower (1/540s of the height; 60 to 220)
    python3 tools/scene.py 192.168.1.50 --clear                  # removes every scene sent

On this Mac, a depth model (Depth Anything V2 Small, Apache-2.0, 99 MB, downloaded once from Hugging Face into
~/.welly/models and checked against its SHA-256) tells near from far; the photo never leaves the computer except
to the TV. The near part becomes a cut-out with soft edges, holes filled and only what rises from the bottom kept.
The clock sits so the cut-out covers about the bottom third of its digits, dark where the picture is bright.

It needs onnxruntime, numpy and Pillow. Once:
    python3 -m venv ~/.welly/scene-venv && ~/.welly/scene-venv/bin/pip install onnxruntime numpy pillow certifi
then run it with ~/.welly/scene-venv/bin/python instead of python3.
The TV picks up a scene the next time the home screen, the screensaver or Welly's settings open.
"""
import hashlib
import os
import re
import ssl
import sys
import tempfile
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import photos  # noqa: E402  (adb and the TV's inbox)

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODEL_URL = ('https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/'
             '4472b7362082ad9968fee890ca0f1e5aca36b93d/onnx/model.onnx')
MODEL_SHA256 = 'afb6a5c28f3b6bf1618c6e43f02073ef9dfdc70e937502d51603e57b0a1df10c'
MODEL = os.path.expanduser('~/.welly/models/depth-anything-v2-small.onnx')
if not os.path.exists(MODEL) and os.path.exists(os.path.expanduser('~/.freemytv/models/depth-anything-v2-small.onnx')):
    MODEL = os.path.expanduser('~/.freemytv/models/depth-anything-v2-small.onnx')   # downloaded before the rename
W, H = 1920, 1080
SIZE = 212            # the clock's size in 1/540s of the height, as DreamView.Nature's scenes
CAP = 0.72            # Antonio Light's digit height, a share of its size
HIDDEN = 0.28         # how much of the digits the skyline should cover
MOST = 0.45           # and at most, where the picture leaves no room

try:
    import numpy as np
    from PIL import Image, ImageDraw, ImageFilter, ImageFont, ImageOps
    import onnxruntime as ort
except ImportError:
    np = None


# MARK: - The model

def model():
    """The model's path, downloaded (and checked) the first time."""
    if os.path.exists(MODEL):
        return MODEL
    os.makedirs(os.path.dirname(MODEL), exist_ok=True)
    print('Downloading the depth model (99 MB, once)...')
    digest, part = hashlib.sha256(), MODEL + '.part'
    try:   # python.org's Python on macOS has no root certificates of its own
        import certifi
        context = ssl.create_default_context(cafile=certifi.where())
    except ImportError:
        context = None
    with urllib.request.urlopen(MODEL_URL, timeout=60, context=context) as r, open(part, 'wb') as f:
        total, got = int(r.headers.get('Content-Length') or 0), 0
        while True:
            chunk = r.read(1 << 20)
            if not chunk:
                break
            f.write(chunk)
            digest.update(chunk)
            got += len(chunk)
            if total:
                print(f'\r  {got * 100 // total}%', end='', flush=True)
    print()
    if digest.hexdigest() != MODEL_SHA256:
        os.remove(part)
        raise SystemExit('The model downloaded doesn\'t match its checksum: try again later.')
    os.replace(part, MODEL)
    return MODEL


def depth(session, img):
    """Relative nearness 0 (far) to 1 (near), at the model's size (short side 518, both sides multiples of 14)."""
    s = 518 / min(img.size)
    tw, th = (max(14, round(v * s / 14) * 14) for v in img.size)
    x = np.asarray(img.resize((tw, th), Image.BICUBIC), dtype=np.float32) / 255
    x = (x - np.array([0.485, 0.456, 0.406], np.float32)) / np.array([0.229, 0.224, 0.225], np.float32)
    d = session.run(None, {session.get_inputs()[0].name: x.transpose(2, 0, 1)[None]})[0].squeeze()
    lo, hi = np.percentile(d, 1), np.percentile(d, 99.5)
    return np.clip((d - lo) / max(hi - lo, 1e-6), 0, 1).astype(np.float32)


# MARK: - Depth to cut-out

def box(a, r):
    """Mean over a (2r+1)² window, by summed-area table (edges use what's inside)."""
    c = np.pad(a, ((1, 0), (1, 0))).cumsum(0).cumsum(1)
    h, w = a.shape
    y0, y1 = np.clip(np.arange(h) - r, 0, h), np.clip(np.arange(h) + r + 1, 0, h)
    x0, x1 = np.clip(np.arange(w) - r, 0, w), np.clip(np.arange(w) + r + 1, 0, w)
    s = c[y1][:, x1] - c[y0][:, x1] - c[y1][:, x0] + c[y0][:, x0]
    return s / ((y1 - y0)[:, None] * (x1 - x0)[None, :])


def guided(guide, src, r=8, eps=1e-3):
    """He et al.'s guided filter: the depth's edges follow the photo's."""
    mi, mp = box(guide, r), box(src, r)
    a = (box(guide * src, r) - mi * mp) / (box(guide * guide, r) - mi * mi + eps)
    b = mp - a * mi
    return box(a, r) * guide + box(b, r)


def grow(seed, inside):
    """Everything in `inside` connected (4-way) to `seed`."""
    seed = seed & inside
    while True:
        g = seed.copy()
        g[1:] |= seed[:-1]
        g[:-1] |= seed[1:]
        g[:, 1:] |= seed[:, :-1]
        g[:, :-1] |= seed[:, 1:]
        g &= inside
        if (g == seed).all():
            return g
        seed = g


def up(mask):
    """A 480×270 mask at W×H, softened."""
    big = Image.fromarray((mask * 255).astype(np.uint8)).resize((W, H), Image.BILINEAR)
    return np.asarray(big.filter(ImageFilter.GaussianBlur(6)), dtype=np.float32) / 255


def shrink(mask, n):
    """`mask` eroded by n pixels (4-way)."""
    for _ in range(n):
        m = mask.copy()
        m[1:] &= mask[:-1]
        m[:-1] &= mask[1:]
        m[:, 1:] &= mask[:, :-1]
        m[:, :-1] &= mask[:, 1:]
        mask = m
    return mask


def solid(near, t):
    """At 480×270: what's nearer than `t` and rises from the bottom (floating blobs dropped), with its holes closed."""
    small = np.asarray(Image.fromarray(near).resize((480, 270), Image.BILINEAR)) > t
    bottom = np.zeros_like(small)
    bottom[-1] = True
    core = grow(bottom, small)
    border = np.zeros_like(small)
    border[0], border[:, 0], border[:, -1] = True, True, True
    return core, core | ~grow(border, ~core)        # sky seen through branches reaches the border: it stays open


def skyline(mask):
    """The cut-out's top behind the clock (the middle 40 % of the width), in 1/540s of the height: its higher parts
    (a valley's sides, not the bottom of its V), as BetterTab's own scenes have it."""
    cols = mask[:, int(mask.shape[1] * 0.3):int(mask.shape[1] * 0.7)]
    tops = np.where(cols.any(0), cols.argmax(0), mask.shape[0])
    return float(np.percentile(tops, 30)) * 540 / mask.shape[0]


def split(near, override):
    """The nearness that splits front from back, and its skyline: everything but the sky (the lowest split) whose
    skyline still leaves the clock under the tab bar, or with `override`, the one closest to that clock."""
    cap = SIZE * CAP
    lines = [(float(t), skyline(solid(near, t)[1])) for t in [0.015, 0.025, 0.04] + list(np.arange(0.06, 0.9, 0.04))]
    if override is not None:
        want = override + 19 + (1 - HIDDEN) * cap
        return min(lines, key=lambda tl: abs(tl[1] - want))
    lowest = 62 + 19 + (1 - MOST) * cap
    return next((tl for tl in lines if tl[1] >= lowest), max(lines, key=lambda tl: tl[1]))


def cutout(photo, near, t):
    """The foreground's alpha (0 to 1) at W×H, split at `t`: soft edges that follow the photo's, as BetterTab's."""
    core, filled = solid(near, t)
    gray = np.asarray(photo.convert('L'), dtype=np.float32) / 255
    fine = guided(gray, np.asarray(Image.fromarray(near).resize((W, H), Image.BICUBIC), dtype=np.float32))
    band = 0.02
    soft = np.clip((fine - (t - band)) / (2 * band), 0, 1)
    soft = soft * soft * (3 - 2 * soft)             # smoothstep around the split
    # Solid inside (a far ridge just past the split mustn't let the clock show through), soft only at the edge.
    inner = up(filled & ~core) + up(shrink(filled, 4))
    return np.clip(np.maximum(soft, inner) * np.clip(up(filled) * 1.5, 0, 1), 0, 1)


# MARK: - The clock

def clock_top(line, override):
    """Where the digits' top goes (1/540s of the height, as DreamView.Nature.Spec's clockTop, which adds 19): the
    skyline over the bottom third of the digits."""
    if override is not None:
        return max(60, min(220, override))
    cap = SIZE * CAP
    return int(max(62, min(200, round(line - (1 - HIDDEN) * cap - 19))))


def luminance(img, x0, y0, x1, y1):
    a = np.asarray(img.convert('RGB').crop((int(W * x0), int(H * y0), int(W * x1), int(H * y1))), dtype=np.float32)
    return float((a @ np.array([0.2126, 0.7152, 0.0722], np.float32)).mean() / 255)


def preview(photo, fg, spec, path):
    """The photo, a stand-in clock (12:34 in Antonio) and the cut-out over it, to see where the clock landed."""
    img = photo.convert('RGBA')
    font = ImageFont.truetype(os.path.join(ROOT, 'app', 'assets', 'fonts', 'Antonio-Light.ttf'), SIZE * 2)
    layer = Image.new('RGBA', img.size)
    d = ImageDraw.Draw(layer)
    text = '12:34'
    x = (W - d.textlength(text, font=font)) / 2
    ink = (30, 34, 38, 200) if spec['darkClock'] == 'true' else (240, 248, 250, 190)
    d.text((x, (spec['clockTop'] + 19) * 2), text, font=font, fill=ink, anchor='lt')
    img = Image.alpha_composite(Image.alpha_composite(img, layer), fg)
    img.convert('RGB').save(path, quality=85)


# MARK: - Making and sending

def slug(path):
    base = re.sub(r'[^a-z0-9]+', '-', os.path.splitext(os.path.basename(path))[0].lower()).strip('-')[:28] or 'scene'
    return base + '-' + hashlib.sha1(open(path, 'rb').read()).hexdigest()[:6]


def make(session, path, name, override):
    photo = ImageOps.exif_transpose(Image.open(path)).convert('RGB')
    iw, ih = photo.size
    k = max(W / iw, H / ih)
    dw, dh = round(iw * k), round(ih * k)
    x0, y0 = round((dw - W) * 0.5), round((dh - H) * 0.45)
    photo = photo.resize((dw, dh), Image.LANCZOS).crop((x0, y0, x0 + W, y0 + H))
    near = depth(session, photo)
    t, line = split(near, override)
    alpha = cutout(photo, near, t)
    fg = photo.convert('RGBA')
    fg.putalpha(Image.fromarray((alpha * 255).astype(np.uint8)))
    comp = Image.alpha_composite(photo.convert('RGBA'), fg)
    top = clock_top(line, override)
    dark = luminance(comp, 0.2, 0.05, 0.8, 0.55) > 0.68
    spec = {'name': name, 'clockTop': top, 'size': SIZE, 'dateTop': top - 26,
            'darkClock': 'true' if dark else 'false',
            'darkDate': 'true' if dark or luminance(comp, 0.25, 0.03, 0.75, 0.15) > 0.55 else 'false'}
    out = os.path.join(ROOT, 'out', 'scenes', slug(path))
    os.makedirs(out, exist_ok=True)
    photo.save(os.path.join(out, 'bg.jpg'), quality=88, optimize=True, progressive=True)
    fg.save(os.path.join(out, 'fg.webp'), quality=88, method=6)
    with open(os.path.join(out, 'spec.txt'), 'w', encoding='utf-8') as f:
        for key, value in spec.items():
            f.write(f'{key}={value}\n')
    preview(photo, fg, spec, os.path.join(out, 'preview.jpg'))
    return out, spec


def self_test():
    """The mask steps on a tiny picture: a hill with a hole and a floating blob."""
    m = np.zeros((6, 8), bool)
    m[3:, :] = True       # the hill, rising from the bottom
    m[4, 3] = False       # a hole in it
    m[0, 6] = True        # a cloud nearer than the split
    bottom = np.zeros_like(m)
    bottom[-1] = True
    core = grow(bottom, m)
    assert not core[0, 6] and core[3:, 0].all(), 'only what rises from the bottom'
    border = np.zeros_like(m)
    border[0], border[:, 0], border[:, -1] = True, True, True
    assert (core | ~grow(border, ~core))[4, 3], 'holes closed'
    assert shrink(m, 1)[4:, 1:-1].sum() < m[4:, 1:-1].sum(), 'eroded'
    assert abs(skyline(np.pad(np.ones((3, 10), bool), ((7, 0), (0, 0)))) - 378) < 1e-6, 'skyline at 70 % of 540'
    assert clock_top(300, None) == int(round(300 - (1 - HIDDEN) * SIZE * CAP - 19)) and clock_top(0, None) == 62
    print('scene.py: self-test passed')


def main():
    args = sys.argv[1:]
    if args == ['--self-test']:
        self_test()
        return 0
    if not args or args[0] in ('-h', '--help'):
        print(__doc__.strip())
        return 0 if args else 2
    flags = {'--preview': False, '--clear': False}
    name, override, files = None, None, []
    while args:
        a = args.pop(0)
        if a in flags:
            flags[a] = True
        elif a == '--name' and args:
            name = args.pop(0)
        elif a == '--clock-top' and args:
            override = int(args.pop(0))
        else:
            files.append(a)
    sending = not flags['--preview']
    if sending and not photos.connect(files):
        return 1
    if flags['--clear']:
        direct = photos.way_in()
        if direct is None:
            return 1
        with tempfile.NamedTemporaryFile(suffix='.txt') as marker:
            error = photos.send(marker.name, 'scene~clear', direct)
        print(f'Could not clear: {error}' if error else 'Every scene you sent goes once the home screen opens.')
        return 1 if error else 0
    found = photos.photos(files)
    if not found:
        print('No photos to make scenes from.')
        return 1
    if np is None:
        print('This needs onnxruntime, numpy and Pillow: see `--help` for the one-time setup.')
        return 1
    direct = photos.way_in() if sending else False
    if direct is None:
        return 1
    session = ort.InferenceSession(model(), providers=['CPUExecutionProvider'])
    for path in found:
        title = name or re.sub(r'[_-]+', ' ', os.path.splitext(os.path.basename(path))[0]).strip().title()[:40]
        out, spec = make(session, path, title, override)
        print(f'{path}: "{title}", clock at {spec["clockTop"]}{", dark" if spec["darkClock"] == "true" else ""}. '
              f'Preview: {os.path.join(out, "preview.jpg")}')
        if not sending:
            continue
        sid = os.path.basename(out)
        # The spec goes last: the TV shows a scene only once it has all three.
        for part in ('bg.jpg', 'fg.webp', 'spec.txt'):
            error = photos.send(os.path.join(out, part), f'scene~{sid}~{part}', direct)
            if error is not None:
                print(f'Could not send {path}: {error}')
                return 1
        print('  Sent.')
    if sending:
        print('Open the home screen (Clock Scenes wallpaper) or the Nature Clock screensaver to see them.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
