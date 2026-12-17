"""Inset paper and occupied slots over the stock Harbor chest, at native GUI resolution."""
import json
from pathlib import Path
from marine import Canvas, png

PACK = Path(__file__).resolve().parents[2] / 'harbor-common/src/main/resources/harbor-pack'
ASSETS = PACK / 'assets/harbor'
FONT = ASSETS / 'textures/font'
# Same fills and one-pixel edges as talk_hud_panel.
PAPER, LIGHT, SAND, EDGE, CLAY = 'e8cfa6', 'f3e5c2', 'dcb98a', 'c49a6c', 'aa7959'


def build():
    # Chest titles start at (8, 6). Each glyph advances its visible width plus one.
    spaces = {chr(0xe000): -1, chr(0xe001): -162}
    for col in range(9):
        spaces[chr(0xe010 + col)] = 18 * col
        spaces[chr(0xe020 + col)] = -17 - 18 * col
    providers = [dict(type='space', advances=spaces)]
    for rows in range(1, 7):
        h = rows * 18
        panel = Canvas(162, h)
        panel.rect(0, 0, 162, h, PAPER)
        panel.rect(1, 1, 160, h-2, SAND)
        panel.rect(2, 1, 158, 1, EDGE)
        # The footer has the same flat paper as the hotbar.
        if rows >= 3:
            panel.rect(1, h-18, 160, 18, PAPER)
            panel.rect(2, h-19, 158, 1, LIGHT)
        file = f'paper_menu_{rows}.png'
        png(FONT / file, panel.img)
        providers.append(dict(type='bitmap', file='harbor:font/'+file, height=h,
                              ascent=-4, chars=[chr(0xe100+rows)]))
    buttons = Canvas(48, 16)
    for i, (fill, top, bottom) in enumerate(((PAPER, LIGHT, EDGE), (SAND, EDGE, LIGHT),
                                             ('f5dfb3', LIGHT, CLAY))):
        x = i*16
        buttons.box(x, 0, 16, 16, fill, 1)
        buttons.rect(x+1, 0, 14, 1, top)
        buttons.rect(x+1, 15, 14, 1, bottom)
    png(FONT / 'paper_buttons.png', buttons.img)
    for row in range(6):
        providers.append(dict(type='bitmap', file='harbor:font/paper_buttons.png', height=16,
                              ascent=-5-row*18, chars=[''.join(chr(0xe200+row*3+i) for i in range(3))]))
    font = ASSETS / 'font/paper_menu.json'
    font.write_text(json.dumps(dict(providers=providers), indent=2)+'\n', newline='\n')
    index = PACK / 'index.txt'
    header, *lines = index.read_text().splitlines()
    paths = {p.relative_to(PACK).as_posix() for p in [font, *FONT.glob('paper_*.png')]}
    index.write_text('\n'.join([header, *sorted(paths.union(lines)), '']), newline='\n')


if __name__ == '__main__':
    build()
