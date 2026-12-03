"""Chat font harbor:small from the fishing HUD letter sheet (Desktop/fishing/폰트_영문_숫자.png).

The sheet's glyphs are copied pixel for pixel: row 1 = A-Z without V, row 2 = 0-9, 5 px tall,
separated by one empty column. V and a few punctuation marks (not on the sheet) are drawn in the
same 5 px block style. Lowercase letters map to the same glyphs. The default font is untouched: text uses this
font only when asked, e.g. MiniMessage <font:harbor:small>SHIFT REEL IN</font>.

Usage: python3 small_font.py <sheet.png> <pack root>
  writes <pack root>/assets/harbor/font/small.json
         <pack root>/assets/harbor/textures/font/small.png
"""

import json
import os
import struct
import sys
import zlib

CELL_W, CELL_H = 5, 5  # glyph size
LIFT = 1  # empty rows under each glyph: the glyph sits this many px above the baseline
ROW_H = CELL_H + LIFT  # texture cell height (Minecraft needs ascent <= height)
LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
SHEET_LETTERS = LETTERS.replace("V", "")  # the sheet has no V
DIGITS = "0123456789"

# drawn in the sheet's style (not on the sheet)
EXTRA = {
    "V": ["#...#", "#...#", "#...#", ".#.#.", "..#.."],
    "%": ["#...#", "...#.", "..#..", ".#...", "#...#"],
    ".": [".", ".", ".", ".", "#"],
    ",": [".", ".", ".", "#", "#"],
    ":": [".", "#", ".", "#", "."],
    "!": ["#", "#", "#", ".", "#"],
    "?": ["####", "...#", ".##.", "....", ".#.."],
    "-": ["...", "...", "###", "...", "..."],
    "+": ["...", ".#.", "###", ".#.", "..."],
    "/": ["..#", "..#", ".#.", "#..", "#.."],
    "'": ["#", "#", ".", ".", "."],
    "(": [".#", "#.", "#.", "#.", ".#"],
    ")": ["#.", ".#", ".#", ".#", "#."],
}


def read_png(path):
    data = open(path, "rb").read()
    pos, idat = 8, b""
    while pos < len(data):
        n = struct.unpack(">I", data[pos : pos + 4])[0]
        tag, body = data[pos + 4 : pos + 8], data[pos + 8 : pos + 8 + n]
        if tag == b"IHDR":
            w, h, depth, ctype = struct.unpack(">IIBB", body[:10])
            assert depth == 8 and ctype == 6
        elif tag == b"IDAT":
            idat += body
        pos += 12 + n
    raw, stride, rows, prev, i = zlib.decompress(idat), w * 4, [], bytearray(w * 4), 0
    for _ in range(h):
        f, line = raw[i], bytearray(raw[i + 1 : i + 1 + stride])
        i += 1 + stride
        for x in range(stride):
            a = line[x - 4] if x >= 4 else 0
            b, c = prev[x], (prev[x - 4] if x >= 4 else 0)
            if f == 1:
                line[x] = (line[x] + a) & 255
            elif f == 2:
                line[x] = (line[x] + b) & 255
            elif f == 3:
                line[x] = (line[x] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        rows.append([tuple(line[k : k + 4]) for k in range(0, stride, 4)])
        prev = line
    return rows


def write_png(path, px):
    h, w = len(px), len(px[0])
    raw = b"".join(b"\x00" + bytes(v for p in r for v in p) for r in px)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)))
        f.write(chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def split_glyphs(sheet, y0):
    """Glyph bitmaps (list of rows of bools) in the 5-row band at y0, split on empty columns."""
    band = sheet[y0 : y0 + CELL_H]
    used = [any(r[x][3] for r in band) for x in range(len(band[0]))]
    glyphs, x = [], 0
    while x < len(used):
        if not used[x]:
            x += 1
            continue
        start = x
        while x < len(used) and used[x]:
            x += 1
        glyphs.append([[r[c][3] > 0 for c in range(start, x)] for r in band])
    return glyphs


def main(sheet_path, root):
    sheet = read_png(sheet_path)
    letters = split_glyphs(sheet, 0)
    digits = split_glyphs(sheet, 6)
    assert len(letters) == len(SHEET_LETTERS), len(letters)
    assert len(digits) == 10, len(digits)
    glyphs = dict(zip(SHEET_LETTERS, letters)) | dict(zip(DIGITS, digits))
    for ch, rows in EXTRA.items():
        glyphs[ch] = [[c == "#" for c in r] for r in rows]
    for ch, g in glyphs.items():
        assert len(g) == CELL_H and all(len(r) <= CELL_W for r in g), ch

    row1 = LETTERS
    row2 = DIGITS + "".join(ch for ch in EXTRA if ch not in LETTERS)
    cols = max(len(row1), len(row2))
    row2 = row2 + "\u0000" * (cols - len(row2))
    white, clear = (255, 255, 255, 255), (0, 0, 0, 0)
    px = [[clear] * (cols * CELL_W) for _ in range(2 * ROW_H)]
    for r, chars in enumerate((row1, row2)):
        for c, ch in enumerate(chars):
            for y, line in enumerate(glyphs.get(ch, [])):
                for x, on in enumerate(line):
                    if on:
                        px[r * ROW_H + y][c * CELL_W + x] = white

    tex = os.path.join(root, "assets", "harbor", "textures", "font", "small.png")
    font = os.path.join(root, "assets", "harbor", "font", "small.json")
    os.makedirs(os.path.dirname(tex), exist_ok=True)
    os.makedirs(os.path.dirname(font), exist_ok=True)
    write_png(tex, px)
    # 1:1 pixels (height = cell height); ascent = height puts the cell bottom on the baseline,
    # so the glyph floats LIFT px above it
    bitmap = {"type": "bitmap", "file": "harbor:font/small.png", "height": ROW_H, "ascent": ROW_H}
    providers = [
        {"type": "space", "advances": {" ": 4}},
        bitmap | {"chars": [row1, row2]},
        bitmap | {"chars": [row1.lower(), "\u0000" * cols]},
    ]
    with open(font, "w", encoding="utf-8", newline="\n") as f:
        json.dump({"providers": providers}, f, ensure_ascii=True, indent=2)
        f.write("\n")
    print(f"{len(glyphs)} glyphs -> {font}, {tex}")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
