"""Regenerate inventory advances from the two pack fonts using FreeType (8x oversampling)."""
import ctypes as ct
from ctypes.util import find_library
from pathlib import Path
import sys

ft = ct.CDLL(find_library('freetype') or 'libfreetype.so.6')
lib = ct.c_void_p()
root = Path(__file__).resolve().parents[2]
fonts = Path(sys.argv[1])  # Pack assets/minecraft/font directory


def check(code):
    if code:
        raise ValueError(f'FreeType error {code}')


def measure(size, path):
    face = ct.c_void_p()
    check(ft.FT_New_Face(lib, bytes(path), 0, ct.byref(face)))
    check(ft.FT_Set_Pixel_Sizes(face, round(size * 8), round(size * 8)))
    widths = {}
    for cp in range(0x10000):
        if 0xAC00 < cp <= 0xD7A3:
            continue  # All Hangul syllables use the same advance.
        glyph = ft.FT_Get_Char_Index(face, cp)
        if glyph:
            advance = ct.c_long()
            # FT_LOAD_NO_AUTOHINT | FT_LOAD_RENDER, the flags used for TTF providers.
            check(ft.FT_Get_Advance(face, glyph, 4194312, ct.byref(advance)))
            widths[cp] = round(advance.value / 65536)
    check(ft.FT_Done_Face(face))
    return widths


check(ft.FT_Init_FreeType(ct.byref(lib)))
regular = measure(7, fonts / 'pretendard.ttf')
compact = [measure(n, fonts / 'pretendard_small.ttf') for n in (6, 5, 4, 3.5)]
check(ft.FT_Done_FreeType(lib))
dest = root / 'harbor-core/src/main/resources/font/inventory-advances.txt'
with dest.open('w', encoding='ascii', newline='\n') as output:
    print('# Codepoint and advances in eighths for 7, 6, 5, 4 and 3.5 px inventory fonts.', file=output)
    for cp in sorted(set(regular).union(*compact)):
        print(f'{cp:04x}', *[table.get(cp, -1) for table in (regular, *compact)], file=output)
