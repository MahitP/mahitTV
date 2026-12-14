#!/usr/bin/env python3
"""Makes the MCP tool icons once (docs/notes/CLAUDE-MCP-PLAN.md §6.5): 64 px PNGs, a white symbol from app/assets/symbols on the
TV's ink, rounded, into app/assets/mcp/icons. Claude takes PNG data: URIs under 10 KB (it refuses SVG)."""
import os
from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'assets')
ICONS = {'tv': 'tv', 'settings': 'settings', 'play': 'play', 'home': 'lightbulb', 'developer': 'tv_settings', 'claude': 'sparkles'}
INK = (28, 28, 30, 255)   # Ui's one ink, #1C1C1E


def main():
    out = os.path.join(ROOT, 'mcp', 'icons')
    os.makedirs(out, exist_ok=True)
    for name, symbol in ICONS.items():
        big = 256
        card = Image.new('RGBA', (big, big), (0, 0, 0, 0))
        ImageDraw.Draw(card).rounded_rectangle((0, 0, big - 1, big - 1), radius=58, fill=INK)
        glyph = Image.open(os.path.join(ROOT, 'symbols', symbol + '.png')).convert('RGBA')
        alpha = glyph.getchannel('A').resize((150, 150), Image.LANCZOS)
        white = Image.new('RGBA', alpha.size, (255, 255, 255, 255))
        white.putalpha(alpha)
        card.alpha_composite(white, ((big - 150) // 2, (big - 150) // 2))
        path = os.path.join(out, name + '.png')
        card.resize((64, 64), Image.LANCZOS).save(path, optimize=True)
        assert os.path.getsize(path) < 10_000, path
        print(path, os.path.getsize(path))


if __name__ == '__main__':
    main()
