#!/usr/bin/env python3
"""Render the Flatpak's hicolor icons (128, 256, 512 px) from the app's one master design.

The artwork comes from tools/icons/render_icons.py (the same squircle style as the desktop window icon,
desktop/src/main/resources/icon.png), so edit that script for design changes and run this one again:

    python3 packaging/flatpak/render_icons.py      # needs numpy + pillow, like tools/icons/render_icons.py
"""
import os
import sys

here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(here, '..', '..', 'tools', 'icons'))
from render_icons import render  # noqa: E402

out = os.path.join(here, 'icons')
os.makedirs(out, exist_ok=True)
for size in (128, 256, 512):
    render(size, shape='squircle', pad=0.06).save(os.path.join(out, f'{size}.png'))
print('flatpak icons written to', out)
