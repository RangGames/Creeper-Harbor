"""Shader HUD font strip (fx_ui.png) in Pretendard.

The shader HUD (fx_hud_pixel.glsl) draws its Latin labels and numbers from a strip of glyphs in the
UI atlas. This script renders that strip from a Pretendard font file at 4 texels per GUI pixel
(caps 5 GUI pixels tall), appends it below the sprites of the atlas, clears the baked text of the
"SHIFT REEL IN" key hint (the shader now draws it with the strip), and prints the GLSL constants
for fx_hud_pixel.glsl.

    py hud_font_strip.py <Pretendard-SemiBold.woff|otf|ttf> <fx_ui.png>

Needs Pillow and freetype-py. The atlas keeps its first 64 rows (sprites); the strip starts at 64.
"""

import sys

import freetype
from PIL import Image

# Glyph order of the HUD (fx_hud_kit.glsl HUD_G_*): 0-9, % x / : . + - !, A-Z
ORDER = "0123456789%x/:.+-!ABCDEFGHIJKLMNOPQRSTUVWXYZ"
R = 4  # texels per GUI pixel
H = 5  # cap height in GUI pixels (the strip's glyph height)
PAD = 4  # transparent texels around every cell (the shader's filter reads a little past the edge)
TOP = 64  # first atlas row of the strip
WIDTH = 256
DIGIT_W = 5  # digits keep the old 5 pixel cell (numbers use a fixed 6 pixel pitch)

# The key hint sprite (fx_hud_pixel.glsl UI_HINT) and its colors
HINT = (0, 33, 72, 9)
HINT_CHIP = (38, 54, 31, 128)


def render(font_path):
    face = freetype.Face(font_path)
    face.set_char_size(64 * 100)
    face.load_char("H", freetype.FT_LOAD_NO_HINTING | freetype.FT_LOAD_NO_SCALE)
    cap = face.glyph.metrics.height  # font units
    em = H * R * face.units_per_EM / cap
    face.set_char_size(int(round(em * 64)))
    glyphs = []
    for ch in ORDER:
        face.load_char(ch, freetype.FT_LOAD_NO_HINTING | freetype.FT_LOAD_RENDER)
        g = face.glyph
        b = g.bitmap
        img = Image.new("L", (max(b.width, 1), max(b.rows, 1)), 0)
        if b.width and b.rows:
            img = Image.frombytes("L", (b.width, b.rows), bytes(b.buffer))
        w = DIGIT_W if ch.isdigit() else max(1, -(-b.width // R))
        glyphs.append((ch, img, g.bitmap_top, w))
    return glyphs


def main(font_path, atlas_path):
    glyphs = render(font_path)
    old = Image.open(atlas_path).convert("RGBA")
    cells = []
    x, y, row_h = 0, TOP, H * R + 2 * PAD
    for ch, img, top, w in glyphs:
        cw = w * R + 2 * PAD
        if x + cw > WIDTH:
            x, y = 0, y + row_h
        cells.append((x + PAD, y + PAD))
        x += cw
    height = y + row_h
    atlas = Image.new("RGBA", (WIDTH, height), (0, 0, 0, 0))
    atlas.paste(old.crop((0, 0, WIDTH, TOP)), (0, 0))
    # Key hint: keep the chip, drop its letters and the white "REEL IN" beside it
    hx, hy, hw, hh = HINT
    px = atlas.load()
    for yy in range(hy, hy + hh):
        for xx in range(hx, hx + hw):
            r, g, b, a = px[xx, yy]
            if a == 0:
                continue
            if (r, g, b, a) == (255, 255, 255, 255):
                px[xx, yy] = (0, 0, 0, 0)
            elif (r, g, b, a) != HINT_CHIP:
                px[xx, yy] = HINT_CHIP
    for (ch, img, top, w), (cx, cy) in zip(glyphs, cells):
        ox = (w * R - img.width) // 2
        oy = H * R - top  # baseline on the cell's bottom edge
        white = Image.new("RGBA", img.size, (255, 255, 255, 255))
        layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
        layer.paste(white, (0, 0), img)
        atlas.alpha_composite(layer, (cx + ox, cy + oy))
    atlas.save(atlas_path)
    print("// %dx%d" % atlas.size)
    print("const int UI_GLYPH_W[%d] = int[%d](%s);" % (len(glyphs), len(glyphs), ", ".join(str(g[3]) for g in glyphs)))
    print("const int UI_HI_X[%d] = int[%d](%s);" % (len(glyphs), len(glyphs), ", ".join(str(c[0]) for c in cells)))
    print("const int UI_HI_Y[%d] = int[%d](%s);" % (len(glyphs), len(glyphs), ", ".join(str(c[1]) for c in cells)))


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
