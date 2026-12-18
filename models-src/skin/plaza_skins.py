"""Generate the four bridge merchants from the approved head templates and live wardrobe.

Usage: python3 plaza_skins.py <reference NPC texture directory> <output directory>
Use the 2026-12-18 wardrobe for the reference directory. Only the four plaza files are written.
"""
from pathlib import Path
import sys
from tempfile import TemporaryDirectory

from npc_skins import CHARACTERS, build, parts
from skin_preview import read_png, write_png


# Name, face template, outfit template, appearance options, source ramp, target ramp.
CAST = [
    ("naru", "bawi", "shipwright", dict(hair="messy"),
     "f25d56 d13e3e b22e32 961a25", "77be8d 4a996f 33775f 255548"),
    ("lua", "iseul", "iseul", {},
     "6bc7d4 5aa8c0 4d92b2 3e739d 305c89", "ba9ce4 9878d0 7958b1 5b4095 432e76"),
    ("mone", "tackle_keeper", "cook", {},
     "ff9871 e66b51 c34839 993036", "ff99a3 e9617a c84360 9d344e"),
    ("ian", "reo", "hansol", {},
     "608ac0 436aa4 315387 233767 ffcc9c ffbc84 eea16e de8b5e",
     "527fac 365987 253e68 192d51 ffd6ae ffc79f efab82 de906c"),
]

PALETTES = {
    "naru": {"HhgDdL": "8c4828 a85d33 c97844 67301d 492319 492319",
             "Bbq": "894024 ac5d33 632d1b", "JI": "355945 72a45f"},
    "lua": {"HhgDdL": "cdccf0 e0defc f5f3ff aba6d6 8981b5 604981", "JI": "23748b 47c7c0"},
    "mone": {"HhgDdL": "643442 864759 a15c6a 502738 3a1e2a 552939", "JI": "27634f 50b385"},
    "ian": {"HhgDdL": "343552 484c70 606893 292940 1f1f33 392937", "JI": "794427 c08342"},
}


def rgba(code):
    return tuple(bytes.fromhex(code)) + (255,)


def generate(source, out):
    out.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory() as tmp:
        for name, face, outfit, options, old, new in CAST:
            base = CHARACTERS[face]
            pal = base["pal"].copy()
            for keys, values in PALETTES[name].items():
                pal.update(zip(keys, values.split(), strict=True))
            spec = dict(base, **options, pal=pal, details=[], flower=False, hairpin=False)
            file = Path(tmp) / (name + ".png")
            build(spec, file)
            head = read_png(file)
            clothing = read_png(source / (outfit + ".png"))
            colors = dict(zip(map(rgba, old.split()), map(rgba, new.split()), strict=True))
            if not set(colors).intersection(pixel for row in clothing[16:] for pixel in row):
                raise ValueError(f"Missing wardrobe color ramp for {outfit}")
            pixels = head[:16] + [[colors.get(p, p) for p in row] for row in clothing[16:]]
            # Preserve the projected locks on the chest and the hair down the back.
            if spec.get("locks"):
                for y in range(36, 40):
                    for x in (21, 26):
                        pixels[y][x] = head[y][x]
            if spec["hair"] == "long":
                for y in range(36, 41):
                    pixels[y][33:39] = head[y][33:39]
            slim = spec.get("slim", bool(spec.get("female")))
            assert slim == (name in ("lua", "mone"))
            for part, (u, v, w, h, depth) in parts(3 if slim else 4).items():
                if part not in ("head", "body", "larm", "rarm", "lleg", "rleg"):
                    continue
                for dy in range(depth + h):
                    cols = range(depth, depth + 2*w) if dy < depth else range(2*depth + 2*w)
                    assert all(pixels[v+dy][u+x][3] == 255 for x in cols), (name, part, dy)
            write_png(out / f"plaza_{name}.png", pixels)


if __name__ == "__main__":
    generate(Path(sys.argv[1]), Path(sys.argv[2]))
