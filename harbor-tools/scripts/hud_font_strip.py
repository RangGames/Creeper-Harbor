"""Shader HUD font strip (fx_ui.png) in Pretendard.

The shader HUD (fx_hud_pixel.glsl) draws its Latin and Korean labels and numbers from a strip of glyphs in the
UI atlas. This script renders that strip from a Pretendard font file at 8 texels per GUI pixel
(caps 5 GUI pixels tall), appends it below the sprites of the atlas (which keeps its first 64
rows), and prints the GLSL constants for fx_hud_pixel.glsl.

Every glyph sits in a cell of its advance (with the chat font's -25 tracking) plus a clear margin
on all sides; the cell's origin is the pen position on the cap line, so the shader lays text out
by advances alone.

    py hud_font_strip.py <Pretendard-SemiBold.woff|otf|ttf> <fx_ui.png>

Needs Pillow and freetype-py.
"""

import sys

import freetype
from PIL import Image

# Glyph order of the HUD (fx_hud_kit.glsl HUD_G_*): 0-9, % x / : . + - !, A-Z
HANGUL = "웅크리기줄감"
ORDER = "0123456789%x/:.+-!ABCDEFGHIJKLMNOPQRSTUVWXYZ" + HANGUL
R = 8  # texels per GUI pixel
H = 5  # cap height in GUI pixels
PAD = 8  # clear texels around every cell
TOP = 64  # first atlas row of the strip (the sprites stay above)
WIDTH = 512
TRACK = -25 / 1000  # em, as in the chat font


def main(font_path, atlas_path):
    face = freetype.Face(font_path)
    face.set_char_size(64 * 100)
    face.load_char("H", freetype.FT_LOAD_NO_HINTING | freetype.FT_LOAD_NO_SCALE)
    cap = face.glyph.metrics.height
    em = H * R * face.units_per_EM / cap  # texels
    face.set_char_size(int(round(em * 64)))
    track = TRACK * em

    def advance(ch):
        face.load_char(ch, freetype.FT_LOAD_NO_HINTING | freetype.FT_LOAD_NO_SCALE)
        return max(1, int(round(face.glyph.metrics.horiAdvance * em / face.units_per_EM + track)))

    glyphs = []
    for ch in ORDER:
        if not face.get_char_index(ord(ch)):
            raise ValueError(f"Missing HUD glyph U+{ord(ch):04X}")
        adv = advance(ch)
        face.load_char(ch, freetype.FT_LOAD_NO_HINTING | freetype.FT_LOAD_RENDER)
        g = face.glyph
        b = g.bitmap
        img = Image.frombytes("L", (b.width, b.rows), bytes(b.buffer)) if b.width and b.rows else None
        left, top = g.bitmap_left, g.bitmap_top
        if ch in HANGUL:
            # A run samples only one cell per pixel. Keep both side bearings inside the advance.
            adv = int(round(em))
            left = (adv - b.width) // 2
            top = (H * R + b.rows) // 2
        glyphs.append((ch, adv, img, left, top))
    space = advance(" ")
    num = max(adv for ch, adv, *_ in glyphs if ch.isdigit())

    cells = []
    x, y, row_h = 0, TOP, H * R + 2 * PAD
    for ch, adv, *_ in glyphs:
        cw = adv + 2 * PAD
        if x + cw > WIDTH:
            x, y = 0, y + row_h
        cells.append((x + PAD, y + PAD))
        x += cw
    height = y + row_h

    old = Image.open(atlas_path).convert("RGBA")
    atlas = Image.new("RGBA", (WIDTH, height), (0, 0, 0, 0))
    atlas.paste(old.crop((0, 0, min(old.width, WIDTH), TOP)), (0, 0))
    for (ch, adv, img, left, top), (cx, cy) in zip(glyphs, cells):
        if img is None:
            continue
        layer = Image.new("RGBA", img.size, (255, 255, 255, 0))
        layer.putalpha(img)
        cell = Image.new("RGBA", (adv + 2 * PAD, H * R + 2 * PAD), (0, 0, 0, 0))
        cell.alpha_composite(layer, (PAD + left, PAD + H * R - top))
        atlas.alpha_composite(cell, (cx - PAD, cy - PAD))
    atlas.save(atlas_path)

    def arr(name, vals):
        return "const int %s[%d] = int[%d](%s);" % (name, len(vals), len(vals), ", ".join(map(str, vals)))

    print("// atlas %dx%d" % atlas.size)
    print(arr("UI_ADV", [g[1] for g in glyphs]))
    print(arr("UI_HI_X", [c[0] for c in cells]))
    print(arr("UI_HI_Y", [c[1] for c in cells]))
    print("const int UI_NUM_ADV = %d;" % num)
    print("const int UI_SPACE_ADV = %d;" % space)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
