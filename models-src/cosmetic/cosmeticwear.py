"""More worn cosmetic item models (same rules as cosmeticitems.py: fish style, 0.5 grid,
1 texture pixel per unit, patterns by rule, black only for eyes):

- hat/captain, hat/straw: head slot items drawn by the head layer, in the starter hat's frame
  (models-src/outfit/outfitgen.py: head x/z 1.6..14.4, head top y ~14.4, display.head identity).
  captain = navy peaked cap, white top, gold cord and anchor badge, black visor tilted 22.5;
  straw = wide brim (24 units), woven straw (diagonal checks), red band
- handheld/lantern, handheld/umbrella: built upright like a held item, shown in the off hand of
  other players; the hand displays hold the lantern by its ring and the umbrella by its hook
  handle, shaft up. lantern = iron ring, brass frame, yellow glass, bright flame core;
  umbrella = hooked handle, long shaft, octagonal yellow canopy (a square and the same square
  turned 45 degrees) with white radial stripes
- backpack/turtle_shell: like backpack/tackle (centre (8, 8, 8), the north face -Z rests on
  the back, display.fixed identity). Domed shell in three tiers, hex scutes by rule, pale rim
  with notches, two leather shoulder straps rising over the top
- balloon/jellyfish: like balloon/puffer (centre (8, 8, 8), knot under the middle). Pink-violet
  bell with a pale rim, five short ringed 1x1 tentacles, knot under the bell centre

Usage: python3 cosmeticwear.py <pack assets/harbor dir>...
"""
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import cosmeticitems as ci  # noqa: E402
from cosmeticrigs import (DYE_TINTS, blotch, box, grey, plane, ramp, tinted, world,  # noqa: E402
                          xplane, zplane)

NAVY = ramp((40, 56, 104))
CAP_WHITE = ramp((236, 236, 228))
GOLD = ramp((226, 180, 64))
VISOR = ramp((40, 40, 48))
STRAW = ramp((226, 194, 110))
BAND_RED = ramp((198, 52, 44))
IRON = ramp((84, 84, 92))
BRASS = ramp((200, 156, 64))
GLASS = ramp((248, 206, 82))
FLAME = (255, 246, 196)
UMB = ramp((250, 206, 44))
UMB_WHITE = ramp((244, 240, 226))
WOOD = ramp((118, 78, 44))
SHELL = ramp((96, 120, 56))
SHELL_DARK = ramp((62, 78, 40))
SHELL_RIM = ramp((206, 186, 120))
LEATHER = ramp((112, 64, 38))
JELLY = ramp((226, 120, 196))
JELLY_RIM = ramp((250, 196, 232))
JELLY_ARM = ramp((176, 110, 214))

HEAD_DISPLAY = {
    "head": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
    "gui": {"rotation": [30, 225, 0], "translation": [0, -6, 0], "scale": [0.6, 0.6, 0.6]},
    "ground": {"translation": [0, -4, 0], "scale": [0.4, 0.4, 0.4]},
    "fixed": {"translation": [0, -6, 0], "scale": [0.6, 0.6, 0.6]},
    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, -2, -2],
                              "scale": [0.375, 0.375, 0.375]},
    "thirdperson_lefthand": {"rotation": [75, 45, 0], "translation": [0, -2, -2],
                             "scale": [0.375, 0.375, 0.375]},
    "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, -2, 0],
                              "scale": [0.4, 0.4, 0.4]},
    "firstperson_lefthand": {"rotation": [0, 45, 0], "translation": [0, -2, 0],
                             "scale": [0.4, 0.4, 0.4]},
}


def ring(u, v, w, h):
    return min(u, v, w - 1 - u, h - 1 - v)


# ---------------------------------------------------------------- Captain hat

ANCHOR = [".#.", "###", ".#.", "#.#"]


def cap_band(e, face, u, v, w, h):
    if face in ("up", "down"):
        return NAVY[0]
    if v == 0:
        return GOLD[2] if face == "north" else NAVY[2]  # gold cord across the front
    return NAVY[1 if u % 4 == 3 else 2]


def cap_top(e, face, u, v, w, h):
    if face == "up":
        r = ring(u, v, w, h)
        return CAP_WHITE[3] if r == 0 else (CAP_WHITE[1] if r == 1 else CAP_WHITE[2])
    if face == "down":
        return NAVY[0]
    return NAVY[2] if v == h - 1 else CAP_WHITE[2]  # navy piping under the white top


def visor(e, face, u, v, w, h):
    if face == "up":
        return VISOR[3] if v == 0 else VISOR[2]
    return VISOR[1]


def badge(e, face, u, v, w, h):
    if face != "north":
        return GOLD[1]
    ch = ANCHOR[v % 4][(w - 1 - u) % 3]
    return GOLD[3] if ch == "#" else None


def captain():
    return "hat/captain", [
        box("band", [1, 13, 1], [15, 15, 15], cap_band),
        box("top", [0.5, 15, 0.5], [15.5, 16.5, 15.5], cap_top),
        box("visor", [3, 12.5, -2], [13, 13, 1], visor,
            rot={"axis": "x", "angle": -22.5, "origin": [8, 13, 1]}),
        box("badge", [6.5, 13, 0], [9.5, 16.5, 0.5], badge),
    ], HEAD_DISPLAY


# ---------------------------------------------------------------- Straw hat

def weave(face, u, v):
    # Woven straw: diagonal checks two pixels wide, every fourth diagonal a darker strand
    d = (u + v) % 4
    t = (u - v) % 4
    if d < 2:
        return STRAW[3 if t < 2 else 2]
    return STRAW[1 if t < 2 else 2]


def straw_brim(e, face, u, v, w, h):
    if face == "down":
        return STRAW[1] if ring(u, v, w, h) else STRAW[0]
    if face == "up":
        return STRAW[3] if ring(u, v, w, h) == 0 else weave(face, u, v)
    return STRAW[2]


def straw_crown(e, face, u, v, w, h):
    return weave(face, u, v)


def straw_band(e, face, u, v, w, h):
    # Dyeable ribbon: grey tones, recoloured by the item's dye tint (red when undyed)
    tint = DYE_TINTS["hat/straw"]
    if face in ("up", "down"):
        return grey(BAND_RED[2], tint)
    return grey(BAND_RED[2] if v == 0 else BAND_RED[1], tint)


def straw():
    display = dict(HEAD_DISPLAY)
    display["gui"] = {"rotation": [30, 225, 0], "translation": [0, -5, 0], "scale": [0.45] * 3}
    display["fixed"] = {"translation": [0, -5, 0], "scale": [0.45] * 3}
    return "hat/straw", [
        box("brim", [-4, 13, -4], [20, 13.5, 20], straw_brim),
        box("crown", [1, 13.5, 1], [15, 17, 15], straw_crown),
        tinted(box("band", [0.5, 13.5, 0.5], [15.5, 15.5, 15.5], straw_band)),
        box("top", [2, 17, 2], [14, 18, 14], straw_crown),
    ], display


# ---------------------------------------------------------------- Hand items

def hand_display(third, first, gui, ground, fixed):
    def slot(v):
        return {"rotation": v[0], "translation": v[1], "scale": [v[2]] * 3}

    def mirror(v):
        return {"rotation": [v[0][0], -v[0][1], -v[0][2]],
                "translation": [-v[1][0], v[1][1], v[1][2]], "scale": [v[2]] * 3}

    return {"thirdperson_righthand": slot(third), "thirdperson_lefthand": mirror(third),
            "firstperson_righthand": slot(first), "firstperson_lefthand": mirror(first),
            "gui": slot(gui), "ground": slot(ground), "fixed": slot(fixed), "head": slot(fixed)}


def iron(e, face, u, v, w, h):
    return IRON[2 if face == "up" else 1]


def brass(e, face, u, v, w, h):
    if face == "up":
        return BRASS[3]
    if face == "down":
        return BRASS[0]
    return BRASS[2] if v == 0 else BRASS[1]


def lantern_glass(e, face, u, v, w, h):
    if face in ("up", "down"):
        return BRASS[1]
    if u == 0 or u == w - 1:
        return BRASS[1]  # corner posts
    cu, cv = (w - 1) / 2, (h - 1) / 2
    if abs(u - cu) <= 0.5 and abs(v - cv - 0.5) <= 1:
        return FLAME
    return GLASS[3] if v < 2 else GLASS[2]


def lantern():
    parts = [
        box("base", [5, 2, 5], [11, 3, 11], brass),
        box("glass", [5.5, 3, 5.5], [10.5, 8, 10.5], lantern_glass),
        box("cap", [5, 8, 5], [11, 9, 11], brass),
        box("roof", [6, 9, 6], [10, 10, 10], brass),
        box("post_l", [6.5, 10, 7.75], [7, 12.5, 8.25], iron),
        box("post_r", [9, 10, 7.75], [9.5, 12.5, 8.25], iron),
        box("ring", [6.5, 12.5, 7.75], [9.5, 13, 8.25], iron),
    ]
    return "handheld/lantern", parts, HAND_LANTERN


def umb_top(e, face, u, v, w, h):
    if face == "down":
        # Underside: darker yellow with ribs on the axes
        cu, cv = (w - 1) / 2, (h - 1) / 2
        return UMB_WHITE[0] if abs(u - cu) < 0.6 or abs(v - cv) < 0.6 else UMB[0]
    if face == "up":
        cu, cv = (w - 1) / 2, (h - 1) / 2
        if abs(u - cu) < 0.6 or abs(v - cv) < 0.6:
            return UMB_WHITE[2]  # white stripe along each axis (8 stripes with the turned box)
        return UMB[3] if ring(u, v, w, h) == 0 else UMB[2]
    cu = (w - 1) / 2
    return UMB_WHITE[1] if abs(u - cu) < 0.6 else UMB[1]


def wood(e, face, u, v, w, h):
    if face in ("up", "down"):
        return WOOD[2]
    a, b = world(e, face, u, v, w, h)
    return WOOD[1 if (math.floor(b) // 4) % 2 else 2]


def umbrella():
    turn = {"axis": "y", "angle": 45, "origin": [8, 22, 8]}
    parts = [
        box("hook_bottom", [7.5, -5, 7.5], [10.5, -4, 8.5], wood),
        box("hook_tip", [9.5, -4, 7.5], [10.5, -2.5, 8.5], wood),
        box("shaft", [7.5, -4, 7.5], [8.5, 22, 8.5], iron),
        box("canopy", [1, 22, 1], [15, 23, 15], umb_top),
        box("canopy_turned", [1, 21.5, 1], [15, 22.5, 15], umb_top, rot=turn),
        box("crown", [4, 23, 4], [12, 24, 12], umb_top),
        box("finial", [7.5, 24, 7.5], [8.5, 25.5, 8.5], iron),
    ]
    return "handheld/umbrella", parts, HAND_UMBRELLA


# ---------------------------------------------------------------- Turtle shell backpack

def scute(face, a, b):
    """Hex scutes by rule: cells 4 wide, 3 tall, every other row shifted by 2."""
    row = math.floor(b) // 3
    col = (math.floor(a) + (2 if row % 2 else 0)) // 4
    seam_v = (math.floor(a) + (2 if row % 2 else 0)) % 4 == 0
    seam_h = math.floor(b) % 3 == 0
    if seam_v or seam_h:
        return SHELL_DARK[1]
    return SHELL[2 if (row + col) % 2 else 1 + (1 if face == "south" else 0)]


def shell_tier(e, face, u, v, w, h):
    a, b = world(e, face, u, v, w, h)
    if face == "north":
        return SHELL_DARK[0]
    if face in ("south", "up"):
        return scute(face, a, b)
    return SHELL[1]


def shell_rim(e, face, u, v, w, h):
    if face == "north":
        return SHELL_RIM[0]
    if face == "south":
        return SHELL_RIM[1] if ring(u, v, w, h) else SHELL_RIM[3]
    return SHELL_RIM[1] if u % 2 else SHELL_RIM[2]  # notched edge


def strap(e, face, u, v, w, h):
    return LEATHER[2 if face == "up" or v == 0 else 1]


def turtle_shell():
    return "backpack/turtle_shell", [
        box("rim", [3, 2, 6], [13, 14, 8], shell_rim),
        box("dome", [4, 3, 8], [12, 13, 9.5], shell_tier),
        box("peak", [5.5, 5, 9.5], [10.5, 11, 10.5], shell_tier),
        box("strap_l", [4.5, 12, 5], [5.5, 15, 6], strap),
        box("strap_r", [10.5, 12, 5], [11.5, 15, 6], strap),
    ], {
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
        "gui": {"rotation": [20, 150, 0], "translation": [0, 0, 0], "scale": [0.75] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.4] * 3},
    }


# ---------------------------------------------------------------- Jellyfish balloon

def bell(e, face, u, v, w, h):
    a, b = world(e, face, u, v, w, h)
    ai, bi = math.floor(a), math.floor(b)
    if face == "down":
        return JELLY[0]
    if face == "up":
        # Four pale radial canals on top
        if ai == 7 or bi == 7 or ai == bi or ai + bi == 15:
            return JELLY_RIM[2]
        return JELLY[max(0, min(3, 2 + blotch(ai, bi)))]
    if v == 0:
        return JELLY[3]
    return JELLY[max(0, min(3, 1 + blotch(ai, bi) + (1 if v < 2 else 0)))]


def rim(e, face, u, v, w, h):
    if face == "down":
        return JELLY_RIM[1]
    return JELLY_RIM[3 if face == "up" else 2]


def tentacle(e, face, u, v, w, h):
    if face in ("up", "down"):
        return JELLY_ARM[1]
    a, b = world(e, face, u, v, w, h)
    y = math.floor(b)
    if y < e["from"][1] + 1:
        return JELLY_RIM[2]  # light tip
    return JELLY_ARM[2 if y % 2 else 0]


def knot(e, face, u, v, w, h):
    return JELLY_ARM[0 if face == "down" else 1]


def jellyfish():
    parts = [
        box("bell", [3, 9, 3], [13, 13, 13], bell),
        box("bell_top", [4.5, 13, 4.5], [11.5, 14.5, 11.5], bell),
        box("rim", [2.5, 8, 2.5], [13.5, 9, 13.5], rim),
    ]
    for i, (x, z, y0) in enumerate([(4, 4, 3), (11, 4, 4), (4, 11, 4), (11, 11, 3), (8.5, 4.5, 2)]):
        parts.append(box(f"tentacle_{i}", [x, y0, z], [x + 1, 8, z + 1], tentacle))
    parts += [
        box("knot", [7.5, 7, 7.5], [8.5, 8, 8.5], knot),
        box("knot_end", [7.75, 6.5, 7.75], [8.25, 7, 8.25], knot),
    ]
    return "balloon/jellyfish", parts, {
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
        "gui": {"rotation": [20, 210, 0], "translation": [0, 0, 0], "scale": [0.8] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.4] * 3},
    }


# Hand displays: (rotation, translation, scale) for third person and first person (right hand;
# the left hand mirrors), then gui, ground, fixed. Checked in Blockbench's display mode: with no
# rotation a held model points forward (+Y along the arm), so x 90 stands it up and translation z
# moves it up or down along the hanging arm. The lantern hangs with its ring in the fist; the
# umbrella is held by the shaft above the hook, leaning 10 degrees in over the head.
HAND_LANTERN = hand_display(
    third=([90, 0, 0], [0, 0, -3], 0.6),
    first=([0, 0, 0], [0, -3, 0], 0.5),
    gui=([20, 30, 0], [0, 0, 0], 0.9),
    ground=([0, 0, 0], [0, 2, 0], 0.5),
    fixed=([0, 0, 0], [0, 0, 0], 1.0))
HAND_UMBRELLA = hand_display(
    third=([90, 0, -10], [0, 1, 9], 0.75),
    first=([0, 0, 5], [0, -2, 0], 0.4),
    gui=([20, 30, 0], [0, 0, 0], 0.5),
    ground=([0, 0, 0], [0, 2, 0], 0.4),
    fixed=([0, 0, 0], [0, 0, 0], 0.5))

ITEMS = [captain, straw, lantern, umbrella, turtle_shell, jellyfish]

if __name__ == "__main__":
    for make in ITEMS:
        item, parts, display = make()
        print(item, ci.build(item, parts, display, sys.argv[1:]))
