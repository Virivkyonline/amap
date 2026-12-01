#!/usr/bin/env python3
"""Pripraví snímky obrazovky pre Obchod Play.

Play neprijme snímku, ktorej dlhšia strana je viac ako 2× kratšia strana.
Snímky z dlhých displejov (napr. 1080×2400) preto oreže na pomer najviac 2:1
(napr. 1080×2160). Odreže rovnako zhora aj zdola, takže zmizne stavový riadok
a navigačná lišta. Výsledok uloží ako PNG bez priehľadnosti (24-bit), ako to Play chce.

Použitie:
    python3 store/crop_screenshots.py snimka1.png snimka2.jpg ... [-o store/screenshots]
"""
import argparse
import os

from PIL import Image

MAX_RATIO = 2.0  # dlhšia strana / kratšia strana
MIN_SIDE, MAX_SIDE = 320, 3840  # limity Play pre jednu stranu


def crop(path: str, out_dir: str) -> str:
    im = Image.open(path)
    im = im.convert("RGB")  # bez alfa kanála
    w, h = im.size
    if h >= w:  # na výšku
        limit = int(w * MAX_RATIO)
        if h > limit:
            top = (h - limit) // 2
            im = im.crop((0, top, w, top + limit))
    else:  # na šírku
        limit = int(h * MAX_RATIO)
        if w > limit:
            left = (w - limit) // 2
            im = im.crop((left, 0, left + limit, h))
    w2, h2 = im.size
    if min(w2, h2) < MIN_SIDE or max(w2, h2) > MAX_SIDE:
        raise SystemExit(f"{path}: {w2}×{h2} je mimo limitov Play ({MIN_SIDE}–{MAX_SIDE} px)")
    os.makedirs(out_dir, exist_ok=True)
    name = os.path.splitext(os.path.basename(path))[0] + ".png"
    out = os.path.join(out_dir, name)
    im.save(out, optimize=True)
    print(f"{path}: {w}×{h} -> {out}: {w2}×{h2}")
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("images", nargs="+")
    parser.add_argument("-o", "--out", default="store/screenshots")
    args = parser.parse_args()
    for path in args.images:
        crop(path, args.out)


if __name__ == "__main__":
    main()
