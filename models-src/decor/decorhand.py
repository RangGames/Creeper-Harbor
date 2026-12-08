"""Furniture in the style of the user's hand-fixed pieces (Desktop/가구_수정후, ref/).

What the user's fixes showed (2026-12-04): whole-unit sizes and positions (0.5 at most), bigger
pieces, small textures (32 or 64 px, 1 px = 1 unit) and few colours. Colours here are taken from
the user's own textures (fishing chair planks and legs, dock lamp iron, buoy red and cream).

Every face gets its own spot in the texture and is painted by rule, never at random:
- plank: boards run along the part's long side, 3 px each (light top row, mid row, dark seam),
  short grain dashes at fixed steps; end faces show rings.
- dark: legs and posts, vertical grain lines, light top row and dark bottom row.
- iron: flat dark metal, lit top row and left column, darkest bottom row.

    python3 decorhand.py <out dir> [piece ...] [--pack <assets/harbor>] [--harbor <server Harbor dir>]

writes <piece>.bbmodel for each piece (Blockbench free format, per-face UVs), and with --pack the
item model, item definition and texture (harbor:item/decor/<piece>) into the server pack. The ship
wheel's foot uses the server pack's dark oak planks (read from <Harbor dir>/pack/), so that output
stays in the server pack like the ships'. The ship wheel keeps
the user's shape (ref/ship_wheel.bbmodel) and is only painted.
"""
import base64
import json
import math
import os
import struct
import sys
import uuid
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))

RAMPS = {
    # dark -> light; the middle values are the user's own colours, one step added at each end
    "plank": ["3e2219", "552f27", "663b2a", "77482a", "965c3e", "ac7447", "be864b", "cb9d5e", "d9ae70"],
    "dark": ["24100f", "34191c", "40201d", "4d291f", "5c3321", "6a3d27", "7a4a30"],
    "iron": ["171215", "211a1f", "2a2227", "31292e", "3a3237", "4a4247", "5c5458"],
}
RAMPS["stave"] = RAMPS["plank"]
RAMPS["rope"] = ["552f27", "6b4429", "84562c", "96683a", "ac7447", "be864b", "cb9d5e"]  # pack rope colours
RAMPS["bollard"] = RAMPS["iron"]
# the user's buoy (ref/buoy.bbmodel): red bands and cream
RAMPS["red"] = ["5a1f1b", "6d2621", "772d22", "8c312a", "993a2b", "a34431", "b85240"]
RAMPS["cream"] = ["8e796f", "998a7e", "b9a090", "c7aa9b", "cfb6a5", "d7c2b0", "e3d2c2"]
BASE = {"plank": 5, "stave": 4, "dark": 3, "iron": 3, "rope": 4, "red": 4, "cream": 4, "bollard": 5}


def rgb(h):
    if h is None:
        return (0, 0, 0, 0)
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)


# ------------------------------------------------------------------------------- painting
# Painters return grids of ramp steps relative to the material's base; shading adds to them and
# the result is clamped to the ramp. Seen from outside, row 0 is the top of a side face.


def paint_plank(w, h, along_u, seed):
    """Boards along u (or along v when along_u is False), 3 px each: lit top row, two body rows
    with thin grain lines (one row at a time, staggered), dark seam row between boards."""
    if not along_u:
        g = paint_plank(h, w, True, seed)
        return [[g[x][y] for x in range(w)] for y in range(h)]
    g = []
    for y in range(h):
        k = y % 3
        board = y // 3 + seed
        tone = 0 if board % 2 == 0 else -1
        last_board = y // 3 == (h - 1) // 3
        row = []
        for x in range(w):
            if k == 2 and not last_board:
                v = -3  # seam between boards
            elif k == 0:
                v = tone + 1
            else:
                v = tone
                start = (board * 5 + (0 if k == 1 else 6)) % 11
                if w >= 8 and (x - start) % 11 in (0, 1, 2, 3):
                    v = tone - 1
            row.append(v)
        g.append(row)
    return g


def paint_rings(w, h):
    return [[-2 if min(x, y, w - 1 - x, h - 1 - y) == 0 else (1 if min(x, y, w - 1 - x, h - 1 - y) % 2 else 0)
             for x in range(w)] for y in range(h)]


def paint_dark(w, h):
    return [[-1 if (w >= 3 and x % 3 == 1 and (y // 2) % 3 != 0) else 0 for x in range(w)] for y in range(h)]


def paint_stave(w, h, seed):
    """Barrel staves: vertical boards 2 px wide, alternating tone."""
    g = []
    for y in range(h):
        row = []
        for x in range(w):
            st = (x + seed) // 2
            v = 1 if st % 2 == 0 else 0
            if (x + seed) % 2 == 1:
                v -= 1
            row.append(v)
        g.append(row)
    return g


def paint_flat(w, h):
    return [[0] * w for _ in range(h)]


FACE_AXES = {"north": (0, 1), "south": (0, 1), "east": (2, 1), "west": (2, 1), "up": (0, 2), "down": (0, 2)}
# face: corner at the face's top-left seen from outside, u direction, v direction, normal
FACE = {
    "north": (lambda lo, hi: (hi[0], hi[1], lo[2]), (-1, 0, 0), (0, -1, 0), (0, 0, -1)),
    "south": (lambda lo, hi: (lo[0], hi[1], hi[2]), (1, 0, 0), (0, -1, 0), (0, 0, 1)),
    "east": (lambda lo, hi: (hi[0], hi[1], hi[2]), (0, 0, -1), (0, -1, 0), (1, 0, 0)),
    "west": (lambda lo, hi: (lo[0], hi[1], lo[2]), (0, 0, 1), (0, -1, 0), (-1, 0, 0)),
    "up": (lambda lo, hi: (lo[0], hi[1], lo[2]), (1, 0, 0), (0, 0, 1), (0, 1, 0)),
    "down": (lambda lo, hi: (lo[0], lo[1], hi[2]), (1, 0, 0), (0, 0, -1), (0, -1, 0)),
}


def px(w):
    """Texture pixels for a face side: whole sides as they are; a side just over a whole number
    (a 45 degree piece, 7.07 long) gets that many pixels, slightly stretched, instead of one cut."""
    n = round(w)
    return max(1, n if abs(w - n) < 0.2 else math.ceil(w - 1e-6))


def face_dims(face, size):
    a, b = FACE_AXES[face]
    return size[a], size[b]


def pattern(mat, face, W, H, axis_long):
    u_axis, v_axis = FACE_AXES[face]
    if mat == "plank":
        if axis_long not in (u_axis, v_axis):
            return paint_rings(W, H)
        return paint_plank(W, H, axis_long == u_axis, seed={"north": 0, "south": 1, "east": 0, "west": 1, "up": 0, "down": 1}[face])
    if mat == "stave":
        if face in ("up", "down"):
            return paint_rings(W, H)
        return paint_stave(W, H, seed={"north": 0, "south": 1, "east": 2, "west": 3}[face])
    if mat == "dark":
        return paint_rings(W, H) if face in ("up", "down") else paint_dark(W, H)
    if mat == "rope":
        # twisted strands: a lit and a dark diagonal every 3 px, running along the rope
        # Laid rope: the rope is round (lit along one side, dark along the other) and its strands
        # wind round it, so every 4 px along it a strand ends in a dark groove with a lit crown
        # just before; the groove steps one pixel per row, so it runs at a slant like a twist.
        if axis_long not in (u_axis, v_axis):  # cut end: the strands seen end on
            return [[1 if (x + y) % 2 == 0 else -1 for x in range(W)] for y in range(H)]
        along_u = axis_long == u_axis
        n_across = H if along_u else W
        out = []
        for y in range(H):
            row = []
            for x in range(W):
                a_, c_ = (x, y) if along_u else (y, x)
                k = (a_ + c_) % 4
                v = 1 if k == 0 else -2 if k == 3 else 0
                if n_across >= 2:
                    v += 1 if c_ == 0 else -1 if c_ == n_across - 1 else 0
                row.append(v)
            out.append(row)
        return out
    return paint_flat(W, H)


def inside(p, part):
    return all(part["from"][k] + 1e-6 < p[k] < part["to"][k] - 1e-6 for k in range(3))


def shade(g, part, face, others, light=True, ends=True):
    """Light and shadow on top of the pattern, the way the example textures do it:
    - the ends along the part's long side darker, the middle of big faces lighter;
    - side faces: top row lit, bottom row darkest; narrow parts lit down the middle column;
    - ambient occlusion: pixels right next to another part -2, under an overhang -1."""
    H, W = len(g), len(g[0])
    side = face not in ("up", "down")
    lo, hi = part["from"], part["to"]
    size = [hi[k] - lo[k] for k in range(3)]
    w, h = face_dims(face, size)
    corner_fn, ua, va, n = FACE[face]
    c0 = corner_fn(lo, hi)
    rotated = any(part.get("rotation", [0, 0, 0]))
    long_axis = max(range(3), key=lambda k: size[k])
    u_axis, v_axis = FACE_AXES[face]
    along = "u" if long_axis == u_axis else "v" if long_axis == v_axis else ""
    for y in range(H):
        for x in range(W):
            v = 0
            end = (along == "u" and x in (0, W - 1) and W >= 4) or (along == "v" and y in (0, H - 1) and H >= 4)
            if end and ends:
                v -= 1
            elif light and min(W, H) >= 5 and W // 3 <= x < W - W // 3 and H // 3 <= y < H - H // 3:
                v += 1
            if light and side and H >= 3:
                if y == 0:
                    v += 2
                elif y == H - 1:
                    v -= 1
            if light and W <= 3 and W >= 2 and side:
                v += 1 if x == W // 2 - (1 if W == 2 else 0) else 0
            if not rotated and others:
                p = [c0[k] + ua[k] * (x + 0.5) * w / W + va[k] * (y + 0.5) * h / H + n[k] * 0.5 for k in range(3)]
                if any(inside(p, o) for o in others):
                    v -= 2
                elif side and any(inside([p[0], p[1] + dy, p[2]], o) for o in others for dy in (1, 2, 3)):
                    v -= 1
            g[y][x] += v
    return g


# ---- swatches cut straight from the user's fishing chair texture (ref/fishing_chair.bbmodel)
_CHAIR = None


def chair_tex():
    global _CHAIR
    if _CHAIR is None:
        sys.path.insert(0, HERE)
        import bbpreview
        m = json.load(open(os.path.join(HERE, "ref", "fishing_chair.bbmodel"), encoding="utf-8"))
        _CHAIR = bbpreview.read_png(base64.b64decode(m["textures"][0]["source"].split(",", 1)[1]))
    return _CHAIR


SWATCH = {
    # (x0, y0, x1, y1) in the chair texture; boards / grain run along x in every swatch
    "board": (0, 0, 15, 14),      # seat top: boards with grain
    "board2": (29, 2, 39, 4),     # back slat side, 2 rows
    "board1": (29, 4, 44, 5),     # seat edge, 1 row
    "leg": (25, 0, 29, 17),       # back leg sides, grain down the leg (runs along y here)
    "leg_end": (25, 17, 27, 19),  # leg top
}


def swatch(name, W, H, along_u):
    """W x H tile of a swatch, mirrored at each repeat so no seam shows; along_u turns the grain."""
    x0, y0, x1, y1 = SWATCH[name]
    sw, sh = x1 - x0, y1 - y0
    tex = chair_tex()
    if name == "leg":  # its grain runs along y: turn it so it runs along x like the others
        def get(i, j):
            return tex[y0 + i][x0 + j]
        sw, sh = sh, sw
    else:
        def get(i, j):
            return tex[y0 + j][x0 + i]

    def pick(n, size):
        k, r = divmod(n, size)
        return r if k % 2 == 0 else size - 1 - r

    if not along_u:
        g = swatch(name, H, W, True)
        return [[g[x][y] for x in range(W)] for y in range(H)]
    return [[get(pick(x, sw), pick(y, sh))[:3] for x in range(W)] for y in range(H)]


_PLANKS = None
HARBOR = None


def harbor_dir():
    """The server's Harbor plugin folder (its pack holds the block textures); --harbor or found nearby."""
    if HARBOR:
        return HARBOR
    for up in ("../..", "../../../.."):
        d = os.path.normpath(os.path.join(HERE, up, "lobby", "plugins", "Harbor"))
        if os.path.isdir(d):
            return d
    raise SystemExit("server Harbor folder not found: pass --harbor <lobby/plugins/Harbor>")


def pack_planks(face, W, H, axis_long):
    """The resource pack's dark oak planks block texture, 1 px per unit, boards along the long side."""
    global _PLANKS
    if _PLANKS is None:
        sys.path.insert(0, HERE)
        import bbpreview
        path = os.path.join(harbor_dir(), "pack", "assets", "minecraft", "textures", "block", "dark_oak_planks.png")
        _PLANKS = bbpreview.read_png(open(path, "rb").read())
    t = _PLANKS
    u_axis, v_axis = FACE_AXES[face]
    if axis_long == v_axis:
        return [[t[x % 16][y % 16][:3] for x in range(W)] for y in range(H)]
    return [[t[y % 16][x % 16][:3] for x in range(W)] for y in range(H)]


# the rope coil's colours turned to the net's (the trap net's pale cobweb colours, a step deeper)
NET_ROPE = {"lit": "d3c5b2", "body": "a69683", "under": "8f8070",
            "top": ["e2d6c4", "d9ccb9", "cfc1ad", "c4b5a1"], "hang": ["e2d6c4", "cfc1ad", "b8a896", "ab9b89"]}


def dark_wood(part, face, W, H, axis_long):
    """Timber cut from the same pack dark oak planks as the deck plank feet (boards along the
    timber), shaded alike on every side: lit from above (a long upright fades from a bright top
    to a darker foot, a beam has a lit top row and a dark underside row), both edge columns a
    step darker so it reads square, tops brighter, undersides dark."""
    base = pack_planks(face, W, H, axis_long)
    size = [part["to"][k] - part["from"][k] for k in range(3)]
    upright = size[1] >= max(size[0], size[2])
    out = []
    for y in range(H):
        row = []
        for x in range(W):
            if face == "up":
                f = 1.12
            elif face == "down":
                f = 0.72
            else:
                if upright and H >= 4:
                    f = 1.12 - 0.26 * y / (H - 1)
                else:
                    f = 1.1 if y == 0 else 0.82 if y == H - 1 and H >= 2 else 1.0
                if W >= 3 and x in (0, W - 1):
                    f *= 0.9
            row.append(tuple(max(0, min(255, int(v * f))) for v in base[y][x][:3]))
        out.append(row)
    return out


def anchor_rope(face, W, H, lit_first=True, pal=None):
    """Rope painted the way the user's anchor statue rope is (ref/anchor_statue.bbmodel): smooth,
    no strands, its own colours. Lying rope seen from the side: lit top row, darker body, the
    underside darker still; seen from above: lit on the side the light comes from (lit_first: the
    first row or column across), darker on the other; hanging rope: lit at the top, darker below."""
    lit, body, under = "b27849", "7e4d34", "6c422c"
    top = ["b27849", "ac6f46", "a56544", "9c5f40"]  # softer than the anchor's 6 px top: 2 px ropes lie side by side
    hang = ["c78652", "aa7246", "8d563a", "855137"]
    if pal:
        lit, body, under, top, hang = pal["lit"], pal["body"], pal["under"], pal["top"], pal["hang"]
    if face in ("up", "down"):
        across_u = W < H  # the rope runs along the longer side
        n = W if across_u else H
        ramp = [top[min(3, round(i * 3 / max(1, n - 1)))] for i in range(n)]
        if not lit_first:
            ramp.reverse()
        if face == "down":
            ramp = [under] * n
        return [[rgb(ramp[x if across_u else y])[:3] for x in range(W)] for y in range(H)]
    if H > W and H > 3:  # hanging: lit at the top fading down, the shaded column a step darker
        return [[rgb(hang[min(3, y // 2 + (1 if x == W - 1 else 0))])[:3] for x in range(W)] for y in range(H)]
    return [[rgb(lit if y == 0 else under if y == H - 1 and H >= 3 else body)[:3] for x in range(W)]
            for y in range(H)]


def rope_lit_first(part, face):
    """Seen from above, which side of a rope the light (from the north-west) falls on: compares
    where the first and the last row across sit in the world, rotation included."""
    if face not in ("up", "down"):
        return True
    sys.path.insert(0, HERE)
    import bbpreview
    lo, hi = part["from"], part["to"]
    size = [hi[k] - lo[k] for k in range(3)]
    across_x = size[0] < size[2]  # across the rope = the shorter of x and z
    mid = [(lo[k] + hi[k]) / 2 for k in range(3)]
    first, last = list(mid), list(mid)
    k = 0 if across_x else 2
    first[k], last[k] = lo[k] + 0.5, hi[k] - 0.5
    o = part.get("origin", lo)
    r = part.get("rotation", [0, 0, 0])
    f = bbpreview.rot_point(first, o, *r)
    l_ = bbpreview.rot_point(last, o, *r)
    return f[0] + f[2] <= l_[0] + l_[2]


TOWER = {
    # hi, sheen, lit, base, dark, deep: the buoy's red and cream (ref/buoy.bbmodel)
    "tred": ("c4483a", "b53c30", "a6342a", "982e25", "852720", "651d19"),
    "tcream": ("f3e8dc", "ebdccd", "dfcbba", "d3bca9", "c4a998", "998a7e"),
    # more colours for the harbour spawn pieces, shaded the same way
    "tbrass": ("f0cf78", "dcb456", "c79c43", "b08636", "93692a", "6e4c1f"),
    "tbell": ("ffff80", "f7cb58", "e4b24e", "d19944", "ba7839", "82432c"),  # the pack bell's gold
    "tleaf": ("7fbf4f", "68a843", "579238", "477c2f", "386426", "284a1c"),
    "tpink": ("f7a8c4", "ec8bb0", "dc6f9a", "c85985", "a8456d", "7d3150"),
    "tyellow": ("ffe582", "f7d35a", "e8bd3d", "d1a42f", "b08726", "7f601b"),
    "tsoil": ("6b4a33", "5c3f2b", "4f3524", "432c1e", "372418", "281a11"),
    "tember": ("ffe08a", "ffb347", "f7882f", "e0601f", "b8441a", "7a2a12"),
    "tbait": ("c98a7c", "b5766a", "a0635a", "8b524b", "73433d", "57322e"),
    "tblue": ("6f9cc4", "5a87b0", "4a749b", "3e6385", "33526e", "263d52"),
    "tnet": ("b9a996", "a69683", "938472", "817363", "6d6154", "524940"),
}


def paint_paper(part, face, W, H):
    """A notice pinned up: cream paper, faint writing lines, a red pin at the top middle."""
    if face not in ("north", "south"):
        return [["d9ccb6"] * W for _ in range(H)]
    out = []
    for y in range(H):
        row = []
        for x in range(W):
            if y == 0 and x == W // 2:
                c = "c4483a"
            elif min(x, W - 1 - x) == 0 or y == H - 1:
                c = "d9ccb6"
            elif y >= 2 and y % 2 == 0 and x < W - 1 - (y % 3):
                c = "a89a86"
            else:
                c = "efe5d2"
            row.append(c)
        out.append(row)
    return out


def paint_netpile(part, face, W, H):
    """A heap of net: the folds shaded like the other pieces (tnet, lit from above, the same on
    every side) with a pale strand (the trap net's cobweb colours) every 4 px on one diagonal,
    so it reads as mesh without a checker pattern."""
    g = tower_paint(dict(part, mat="tnet", flat_top=True), face, W, H)
    out = []
    for y in range(H):
        row = []
        for x in range(W):
            p = world_at(part, face, W, H, x, y)
            i = [math.floor(v) for v in p]
            a_, b_ = (i[0], i[2]) if face in ("up", "down") else ((i[0] if face in ("north", "south") else i[2]), i[1])
            c = "%02x%02x%02x" % tuple(g[y][x][:3])
            if face != "down" and (a_ + b_) % 4 == 0:
                c = "e2d6c4" if face == "up" else "d3c5b2"
            row.append(c)
        out.append(row)
    return out


_BELL = None


def paint_bell(part, face, W, H):
    """The pack's bell block texture (textures/entity/bell/bell_body.png), cut the way the bell
    entity lays it out: the body 6 x 7 x 6 (every side the same strip: the band at the top, the
    lit stripes below), the lip 8 x 2 x 8 (its underside the dark mouth)."""
    global _BELL
    if _BELL is None:
        sys.path.insert(0, HERE)
        import bbpreview
        path = os.path.join(harbor_dir(), "pack", "assets", "minecraft", "textures", "entity", "bell", "bell_body.png")
        _BELL = bbpreview.read_png(open(path, "rb").read())
    t = _BELL
    lip = part["name"].endswith("lip")
    if face == "up":
        u0, v0, w, h = (16, 13, 8, 8) if lip else (6, 0, 6, 6)
    elif face == "down":
        u0, v0, w, h = (8, 13, 8, 8) if lip else (12, 0, 6, 6)
    else:
        u0, v0, w, h = (0, 21, 8, 2) if lip else (0, 6, 6, 7)
    return [["%02x%02x%02x" % t[v0 + (y * h) // H][u0 + (x * w) // W][:3] for x in range(W)] for y in range(H)]


def paint_hfish(part, face, W, H):
    """A fish hung up by its tail (along y, head down): tail fin at the top, barred dark back on
    the first column, silver flank, pale belly column, an eye just above the head."""
    back, bar, flank, belly, fin, fin2, eye, snout = ("3f5866", "33495a", "8fa3ab", "c9d3d6",
                                                       "56707c", "7f949d", "1d1720", "7d9099")
    if face in ("up", "down"):
        return [[fin if face == "up" else snout] * W for _ in range(H)]
    out = []
    for y in range(H):
        row = []
        for x in range(W):
            if y < 2:
                c = fin if x == 0 else fin2
            elif y == H - 1:
                c = snout
            elif y == H - 2 and x == 0:
                c = eye
            elif x == 0:
                c = bar if y % 2 == 0 else back
            elif x == W - 1:
                c = belly
            else:
                c = flank
            row.append(c)
        out.append(row)
    return out


def tower_paint(part, face, W, H):
    """The lighthouse tiers and roof, the same from every side: light from above, so each side
    face fades from a bright lip row down to a dark foot row, both edge columns a step darker so
    the tier reads round; top faces a lit rim all round with an even middle."""
    hi_, sheen, lit, base, dark, deep = TOWER[part["mat"]]
    if face == "down":
        return [[rgb(deep)[:3]] * W for _ in range(H)]
    if face == "up":
        if part.get("flat_top"):  # tops made of several pieces: one even tone, no seams
            return [[rgb(sheen)[:3]] * W for _ in range(H)]
        return [[rgb(hi_ if min(x, y, W - 1 - x, H - 1 - y) == 0 else sheen)[:3] for x in range(W)]
                for y in range(H)]
    ramp = [hi_, sheen, lit, base, dark]
    # a tier face split round a doorway is shaded as one face: rows counted from the tier's top,
    # edge columns only at the tier face's own ends (kw tier=(y0, y1), span=(u0, u1) in world)
    tier, span = part.get("tier"), part.get("span")
    u_axis = FACE_AXES[face][0]
    g = []
    for y in range(H):
        p = world_at(part, face, W, H, 0, y)
        if tier:
            HH, yy = tier[1] - tier[0], tier[1] - 1 - math.floor(p[1])
        else:
            HH, yy = H, y
        if HH <= 2:
            k = 1 if yy == 0 else 3
        elif yy == 0:
            k = 0
        elif yy == HH - 1:
            k = 4
        else:  # sheen near the top, base toward the foot
            k = 1 + min(2, (3 * yy) // HH)
        row = []
        for x in range(W):
            if span and u_axis == 0 and face in ("north", "south"):
                wx = math.floor(world_at(part, face, W, H, x, y)[0])
                e = 1 if wx in (span[0], span[1] - 1) else 0
            else:
                e = 1 if W >= 3 and x in (0, W - 1) else 0
            row.append(rgb(ramp[min(4, k + e)])[:3])
        g.append(row)
    return g


def paint_doorway(part, face, W, H):
    """A dark opening, flush with the wall: near-black, a step lighter round its edge."""
    return [["2a2227" if min(x, y, W - 1 - x) == 0 else "1d1720" for x in range(W)] for y in range(H)]


WOOD = {
    "twood": ("a3714a", "8e5f3c", "7a4f32", "553522"),  # weathered, light
    "rwood": ("7a4a30", "6a3d27", "5c3321", "40201d"),  # the chair timber's colours, every side alike
}


def trap_wood(part, face, W, H):
    """The trap's 1 px timbers, weathered light: tops brightest, sides a step down, undersides
    dark; each timber a step darker where it meets the next (its ends), posts lit at the top."""
    hi_, lit, body, dark = WOOD[part["mat"]]
    size = [part["to"][k] - part["from"][k] for k in range(3)]
    upright = size[1] > max(size[0], size[2])
    if face == "down":
        return [[rgb(dark)[:3]] * W for _ in range(H)]
    g = []
    for y in range(H):
        row = []
        for x in range(W):
            if face == "up":
                c = hi_
                if max(W, H) > 2 and (x in (0, W - 1) if W > H else y in (0, H - 1)) and not upright:
                    c = lit
            elif upright:
                # oar shafts (fade) go from the lit top down to the body colour at the foot
                c = hi_ if y == 0 else body if y == H - 1 or (part.get("fade") and y >= H * 3 // 4) else lit
            else:
                c = body if W > 2 and x in (0, W - 1) else lit
            row.append(rgb(c)[:3])
        g.append(row)
    return g


def bollard_iron(part, face, W, H):
    """Cast iron, lit from the north-west like the rest: side faces a lit edge column and a sheen
    column beside it, the far column and the bottom row dark, the top row of wide rims lit; top
    faces lit along the north and west edges, dark along the south and east, the dome a bright
    spot in the middle. Colours from the user's dock lamp iron."""
    hi_, sheen, lit, base, dark, deep = "7f786c", "6e666a", "5c5458", "4a4247", "433c41", "3a3237"
    name = part["name"]
    if name.startswith("body"):  # the column a step lighter than the cap and base, its dark side soft
        sheen, lit, base, dark = "8a8386", "746d70", "655d62", "595256"
    elif name in ("cap", "dome"):  # the head lighter again: it catches the most light
        hi_, sheen, lit, base, dark, deep = "a6a096", "958e91", "807a7d", "6e676b", "5f585c", "4a4247"
    if part.get("pal") == "lantern":  # the pack's lantern block iron (textures/block/lantern.png)
        hi_, sheen, lit, base, dark, deep = "6f7882", "5f6770", "555961", "4b4d53", "3f3b42", "332b34"
    if face == "down":
        return [[rgb(deep)[:3]] * W for _ in range(H)]
    even = name in ("cap", "dome", "base") or part.get("even")  # the same from every side: a lit rim all round
    if face == "up":
        g = []
        for y in range(H):
            row = []
            for x in range(W):
                if even and min(x, y, W - 1 - x, H - 1 - y) == 0:
                    c = sheen
                elif y == 0 or x == 0:
                    c = sheen
                elif y == H - 1 or x == W - 1:
                    c = dark
                elif name == "dome" and abs(x - (W - 1) / 2) < 1 and abs(y - (H - 1) / 2) < 1:
                    c = hi_
                else:
                    c = lit
                row.append(rgb(c)[:3])
            g.append(row)
        return g
    # the lit edge is on the west or north side, whichever this face shows on its left
    lit_left = face in ("south", "east")
    g = []
    for y in range(H):
        row = []
        for x in range(W):
            xl = x if lit_left else W - 1 - x
            if even:
                # rims: lit top row, dark bottom row, the same on all four sides
                row.append(rgb(sheen if y == 0 else dark if y == H - 1 and H >= 2 else base)[:3])
                continue
            if y == H - 1 and H >= 2:
                c = dark
            elif y == 0 and H <= 2:
                c = sheen  # rims: the top edge catches the light
            elif xl == 0:
                c = lit
            elif xl == 1 and W >= 5:
                c = sheen
            elif xl == W - 1:
                c = dark
            else:
                c = base
            row.append(rgb(c)[:3])
        g.append(row)
    return g


def paint_swatch(mat, face, W, H, axis_long):
    u_axis, v_axis = FACE_AXES[face]
    end = axis_long not in (u_axis, v_axis)
    if mat in ("uleg", "ppost"):
        # plain square timber, lit from the upper left like the user's chair legs:
        # first column lit, the rest body; upright parts get a lit top row and a dark foot row,
        # lying parts a lit top row and a dark underside row. No grain marks.
        if mat == "ppost":
            hi_, lit, body, dark = "6b4429", "5c3321", "4d291f", "34191c"
        else:
            hi_, lit, body, dark = "6a3d27", "5c3321", "4d291f", "34191c"
        if end:
            return [[rgb(hi_ if x == 0 or y == 0 else lit)[:3] for x in range(W)] for y in range(H)]
        upright = axis_long == v_axis
        g = []
        for y in range(H):
            row = []
            for x in range(W):
                if upright:
                    c = hi_ if y == 0 else dark if y == H - 1 else lit if x == 0 else body
                else:
                    c = lit if y == 0 else dark if y == H - 1 and H >= 2 else body
                row.append(rgb(c)[:3])
            g.append(row)
        return g
    if mat == "pplank":
        return pack_planks(face, W, H, axis_long)
    # uplank
    along_u = axis_long == u_axis
    if end:
        return swatch("board1", W, H, H <= W)
    thick = H if along_u else W
    name = "board" if thick >= 3 else "board2" if thick == 2 else "board1"
    return swatch(name, W, H, along_u)


def paint(part, face, axis_long, others):
    mat = part["mat"]
    if part.get("side_boards") and face not in ("up", "down"):
        axis_long = FACE_AXES[face][0]  # crate sides: boards run across every side
    if mat in ("uplank", "uleg", "pplank", "ppost", "rope", "netrope", "bollard", "dwood"):
        size = [part["to"][k] - part["from"][k] for k in range(3)]
        w, h = face_dims(face, size)
        W, H = px(w), px(h)
        base = (anchor_rope(face, W, H, rope_lit_first(part, face)) if mat == "rope"
                else anchor_rope(face, W, H, rope_lit_first(part, face), NET_ROPE) if mat == "netrope"
                else dark_wood(part, face, W, H, axis_long) if mat == "dwood"
                else bollard_iron(part, face, W, H) if mat == "bollard"
                else paint_swatch(mat, face, W, H, axis_long))
        g = shade([[0] * W for _ in range(H)], part, face, others, light=False)
        out = []
        for y in range(H):
            row = []
            for x in range(W):
                # iron: shadows held to one soft step so no near-black shows
                f = 1 + 0.13 * max(-1 if mat == "bollard" else -3, min(2, g[y][x]))
                c = base[y][x]
                row.append("%02x%02x%02x" % tuple(max(0, min(255, int(v * f))) for v in c))
            out.append(row)
        return out
    if mat == "hoop":
        return paint_hoop(part, face)
    painters = {"net": paint_net, "fish": paint_fish, "lamp": paint_lamp, "twood": trap_wood, "rwood": trap_wood,
                "doorway": paint_doorway, "paper": paint_paper, "netpile": paint_netpile, "hfish": paint_hfish,
                "bell": paint_bell}
    if mat in painters or mat in TOWER:
        size = [part["to"][k] - part["from"][k] for k in range(3)]
        w, h = face_dims(face, size)
        W, H = px(w), px(h)
        g = (tower_paint if mat in TOWER else painters[mat])(part, face, W, H)
        return [[c if c is None or isinstance(c, str) else "%02x%02x%02x" % tuple(c[:3]) for c in r] for r in g]
    return paint_ramp(part, face, axis_long, others)


def world_at(part, face, W, H, x, y):
    lo, hi = part["from"], part["to"]
    size = [hi[k] - lo[k] for k in range(3)]
    w, h = face_dims(face, size)
    corner_fn, ua, va, _ = FACE[face]
    c0 = corner_fn(lo, hi)
    return [c0[k] + ua[k] * (x + 0.5) * w / W + va[k] * (y + 0.5) * h / H for k in range(3)]


def paint_net(part, face, W, H):
    """Net mesh shaded like the pack's cobweb item (its pale colours, steps kept close): the knots brightest,
    each strand fading from its knot toward the next (away from the north-west light), the
    lower half of the trap a step darker and the side of a panel facing into the trap a step
    darker again; open (clear) between strands. The grid is laid in world pixels, so the strands
    run on from one panel to the next."""
    steps = ["efe5d5", "e2d6c4", "d3c5b2", "c0b09e", "a8978a"]  # the cobweb's pale end, softened
    top_y = part.get("top", 9)
    lo, hi = part["from"], part["to"]
    mid = [(lo[k] + hi[k]) / 2 for k in range(3)]
    n = FACE[face][3]
    inner = sum(n[k] * ((8, 5, 8)[k] - mid[k]) for k in range(3)) > 0
    out = []
    for y in range(H):
        row = []
        for x in range(W):
            p = world_at(part, face, W, H, x, y)
            i = [math.floor(v) for v in p]
            flat = face in ("up", "down")
            a_ = i[0] if face in ("north", "south", "up", "down") else i[2]
            b_ = i[2] if flat else i[1]
            on_a, on_b = a_ % 4 == 0, b_ % 4 == 0
            if not (on_a or on_b):
                row.append(None)
                continue
            if on_a and on_b:
                k = 0
            elif on_b:  # along a: fades eastward / southward from the knot
                k = a_ % 4 if face not in ("west",) else (4 - a_ % 4) % 4
                k = min(k, 3) if k else 0
            else:  # along b
                k = b_ % 4 if flat else (4 - b_ % 4) % 4
            k = {0: 0, 1: 1, 2: 1, 3: 2}[k]
            if not flat and p[1] < top_y / 2:
                k += 1
            if inner or face == "down":
                k += 1
            row.append(steps[min(4, k)])
        out.append(row)
    return out


def paint_fish(part, face, W, H):
    """A silver fish lying along x, head at part['head'] (-1 = low x, +1 = high x): dark barred
    back, silver flank, pale belly, a darker tail fin at the other end and an eye by the head."""
    head = part.get("head", 1)
    back, bar, flank, belly, fin, fin2, eye, snout = ("3f5866", "33495a", "8fa3ab", "c9d3d6",
                                                       "56707c", "7f949d", "1d1720", "7d9099")
    lo, hi = part["from"], part["to"]
    n = int(round(hi[0] - lo[0]))

    def along(x):  # 0 at the head, n-1 at the tail
        wx = int(math.floor(world_at(part, face, W, H, x, 0)[0] - lo[0]))
        return wx if head < 0 else n - 1 - wx

    out = []
    for y in range(H):
        row = []
        for x in range(W):
            if face in ("east", "west"):
                end_head = (face == "east") == (head > 0)
                c = (snout if end_head else fin) if y < H - 1 else (flank if end_head else fin2)
                row.append(c)
                continue
            k = along(x)
            if face == "down":
                c = belly if k < n - 2 else fin2
            elif face == "up":
                c = fin if k >= n - 2 else snout if k == 0 else bar if k % 2 == 0 else back
            else:
                if k >= n - 2:
                    c = fin if y == 0 else fin2
                elif k == 0:
                    c = snout
                elif y == 0:
                    c = eye if k == 1 else bar if k % 2 == 0 else back
                elif y == H - 1:
                    c = belly
                else:
                    c = flank
            row.append(c)
        out.append(row)
    return out


def paint_lamp(part, face, W, H):
    """Lighthouse lantern: warm glass between dark iron corner bars, brightest in the middle.
    pal="lantern": the pack lantern block's flame colours and iron instead."""
    if part.get("pal") == "lantern":
        bar, rim, glow, core, hot = "332b34", "f86e19", "ffa719", "ffd940", "ffff80"
        if face in ("up", "down"):
            return [[bar] * W for _ in range(H)]
        out = []
        for y in range(H):
            row = []
            for x in range(W):
                if x in (0, W - 1):
                    c = bar
                elif y in (0, H - 1):
                    c = rim
                elif 1 < x < W - 2 and y >= H // 2:
                    c = hot
                elif 1 < x < W - 2:
                    c = core
                else:
                    c = glow
                row.append(c)
            out.append(row)
        return out
    if face in ("up", "down"):
        return [["fff3c2" if 0 < x < W - 1 and 0 < y < H - 1 else "f2cd6a" for x in range(W)] for y in range(H)]
    out = []
    for y in range(H):
        row = []
        for x in range(W):
            if x in (0, W - 1):
                c = "4a4247"
            elif y == 0:
                c = "f2cd6a"
            elif y == H - 1:
                c = "d9a94a"
            else:
                c = "fff3c2" if 1 < x < W - 2 else "f7dd8a"
            row.append(c)
        out.append(row)
    return out


def paint_hoop(part, face):
    size = [part["to"][k] - part["from"][k] for k in range(3)]
    w, h = face_dims(face, size)
    W, H = px(w), px(h)
    if face == "up":
        return [["4a4247" if min(x, y, W - 1 - x, H - 1 - y) == 0 else "3a3237" for x in range(W)] for y in range(H)]
    if face == "down":
        return [["211a1f"] * W for _ in range(H)]
    out = []
    for y in range(H):
        row = []
        for x in range(W):
            if y == 0:
                c = "6e666a" if x % 5 == 2 else "5c5458"
            elif y == H - 1:
                c = "2a2227"
            else:
                c = "3a3237"
            row.append(c)
        out.append(row)
    return out


def rope_grid(part, face, W, H, axis_long):
    """Rope: a round tube (side faces lit along the top, dark along the bottom; the top face lit
    down the middle) with one thin dark groove every 4 px where the strands meet, stepping one
    pixel per row so it runs at a slant round the rope. Counted from the part's start in the
    world so the rhythm runs on along a rope."""
    u_axis, v_axis = FACE_AXES[face]
    if max(W, H) <= 3:  # cut end: lit middle, dark rim
        return [[1 if 0 < x < W - 1 and 0 < y < H - 1 else -1 for x in range(W)] for y in range(H)]
    # the rope runs along the face's longer side (a wrap round a post is as long in x as in z)
    along_u = W >= H
    start = int(round(part["from"][u_axis if along_u else v_axis]))
    n = H if along_u else W
    if face == "up":
        prof = [0] * n if n < 3 else [0] + [1] * (n - 2) + [0]
    elif face == "down":
        prof = [-1] * n
    else:
        prof = [1] + [0] * (n - 2) + [-1] if n >= 3 else [1, -1][:n]
    out = []
    for y in range(H):
        row = []
        for x in range(W):
            a_, c_ = (x, y) if along_u else (y, x)
            v = prof[c_]
            if (a_ + start + c_) % 4 == 0:
                v -= 2
            row.append(v)
        out.append(row)
    return out


def paint_ramp(part, face, axis_long, others):
    size = [part["to"][k] - part["from"][k] for k in range(3)]
    w, h = face_dims(face, size)
    W, H = px(w), px(h)
    mat = part["mat"]
    # rope carries its own light in the strands: only occlusion and a lit top row on top of it
    g = rope_grid(part, face, W, H, axis_long) if mat == "rope" else pattern(mat, face, W, H, axis_long)
    g = shade(g, part, face, others, light=mat != "rope", ends=mat != "rope")
    ramp = RAMPS[mat]
    return [[ramp[max(0, min(len(ramp) - 1, BASE[mat] + v))] for v in row] for row in g]


# ------------------------------------------------------------------------------- packing


def pack(rects, start):
    """Shelf packing of (key, w, h); returns {key: (x, y)} and the square texture size."""
    side = start
    while True:
        pos, x, y, shelf = {}, 0, 0, 0
        ok = True
        for key, w, h in sorted(rects, key=lambda r: (-r[2], -r[1])):
            if w > side:
                ok = False
                break
            if x + w > side:
                x, y, shelf = 0, y + shelf, 0
            if y + h > side:
                ok = False
                break
            pos[key] = (x, y)
            x += w
            shelf = max(shelf, h)
        if ok:
            return pos, side
        side *= 2


def write_png(rows):
    h, w = len(rows), len(rows[0])
    raw = b"".join(b"\0" + bytes(v for px in r for v in px) for r in rows)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


# ------------------------------------------------------------------------------- building


def build(name, parts):
    """parts: dicts with name, from, to, mat, and optional rotation [rx, ry, rz] + origin."""
    import copy
    import zfight
    # faces sharing a plane flicker in game: pull one of each pair back 0.001 (zfight.py)
    parts = copy.deepcopy(parts)
    zfight.separate(parts)
    rects, images = [], {}
    for i, p in enumerate(parts):
        size = [p["to"][k] - p["from"][k] for k in range(3)]
        long_axis = max(range(3), key=lambda k: size[k])
        for f in ("north", "south", "east", "west", "up", "down"):
            w, h = face_dims(f, size)
            if w <= 0 or h <= 0:
                continue
            others = [o for j, o in enumerate(parts) if j != i and not any(o.get("rotation", [0, 0, 0]))]
            img = paint(p, f, long_axis, others)
            images[(i, f)] = (img, w, h)
            rects.append(((i, f), len(img[0]), len(img)))
    pos, side = pack(rects, 32)
    tex = [[(0, 0, 0, 0)] * side for _ in range(side)]
    for key, (x, y) in pos.items():
        img = images[key][0]
        for j, row in enumerate(img):
            for k, c in enumerate(row):
                tex[y + j][x + k] = rgb(c)
    elements, outliner = [], []
    for i, p in enumerate(parts):
        faces = {}
        for f in ("north", "south", "east", "west", "up", "down"):
            if (i, f) not in images:
                faces[f] = {"uv": [0, 0, 0, 0], "texture": None}
                continue
            x, y = pos[(i, f)]
            _, w, h = images[(i, f)]
            faces[f] = {"uv": [x, y, x + w, y + h], "texture": 0}
        uid = str(uuid.uuid4())
        elements.append({
            "name": p["name"], "box_uv": False, "rescale": False, "locked": False, "render_order": "default",
            "allow_mirror_modeling": True, "from": p["from"], "to": p["to"], "autouv": 0, "color": i % 8,
            "origin": p.get("origin", p["from"]), "rotation": p.get("rotation", [0, 0, 0]),
            "faces": faces, "type": "cube", "uuid": uid})
        outliner.append(uid)
    png = write_png(tex)
    return {
        "meta": {"format_version": "4.10", "model_format": "free", "box_uv": False},
        "name": name, "model_identifier": "", "visible_box": [1, 1, 0], "variable_placeholders": "",
        "variable_placeholder_buttons": [], "timeline_setups": [], "unhandled_root_fields": {},
        "resolution": {"width": side, "height": side},
        "elements": elements, "outliner": outliner,
        "textures": [{
            "path": "", "name": name + ".png", "folder": "", "namespace": "", "id": "0", "group": "",
            "width": side, "height": side, "uv_width": side, "uv_height": side, "particle": False,
            "use_as_default": False, "layers_enabled": False, "sync_to_project": "", "render_mode": "default",
            "render_sides": "auto", "frame_time": 1, "frame_order_type": "loop", "frame_order": "",
            "frame_interpolate": False, "visible": True, "internal": True, "saved": False,
            "uuid": str(uuid.uuid4()), "source": "data:image/png;base64," + base64.b64encode(png).decode()}],
    }


def box(name, lo, hi, mat, **kw):
    d = {"name": name, "from": list(lo), "to": list(hi), "mat": mat}
    d.update(kw)
    return d


# ------------------------------------------------------------------------------- pieces


def ship_wheel():
    """The user's ship wheel (ref/ship_wheel.bbmodel: foot, post, size) with the wheel rebuilt in
    whole pixels: an octagon rim 2 thick and 2 deep (the hand-made one was 1.5, which cut pixels),
    1 px spokes with handles 2 past the rim, a 2 x 2 hub."""
    m = json.load(open(os.path.join(HERE, "ref", "ship_wheel.bbmodel"), encoding="utf-8"))
    parts = []
    for e in m["elements"]:
        if e["name"] == "foot":
            parts.append(box("foot", e["from"], e["to"], "pplank"))
        elif e["name"] == "post":
            parts.append(box("post", e["from"], e["to"], "ppost"))
    cx, cy, z0, z1 = 8, 19, 9, 11
    R, half, t = 8, 3, 2  # outer edge 8 from the hub, straight sides 6 long, rim 2 thick
    # Straight sides on the axes, whole pixels: outer corners at (+-3, +-8) and (+-8, +-3)
    parts.append(box("rim_top", (cx - half, cy + R - t, z0), (cx + half, cy + R, z1), "plank"))
    parts.append(box("rim_bottom", (cx - half, cy - R, z0), (cx + half, cy - R + t, z1), "plank"))
    parts.append(box("rim_left", (cx - R, cy - half, z0), (cx - R + t, cy + half, z1), "plank"))
    parts.append(box("rim_right", (cx + R - t, cy - half, z0), (cx + R, cy + half, z1), "plank"))
    # Diagonal sides: the outer edge runs exactly from one straight side's outer corner to the
    # next, e.g. (3, 8) to (8, 3), so every outer corner is shared and nothing sticks out; the
    # inner ends run inside the straight sides. Each is turned 45 degrees about its own centre.
    L = math.sqrt(2) * (R - half)  # 7.071
    for name, sx, sy in (("rim_tr", 1, 1), ("rim_br", 1, -1), ("rim_bl", -1, -1), ("rim_tl", -1, 1)):
        mx, my = (R + half) / 2, (R + half) / 2  # middle of the outer edge (5.5, 5.5)
        k = t / 2 / math.sqrt(2)
        px_, py_ = cx + sx * (mx - k), cy + sy * (my - k)
        ang = -45 if sx * sy > 0 else 45
        parts.append(box(name, (round(px_ - L / 2, 5), round(py_ - t / 2, 5), z0),
                         (round(px_ + L / 2, 5), round(py_ + t / 2, 5), z1),
                         "plank", origin=[round(px_, 5), round(py_, 5), (z0 + z1) / 2], rotation=[0, 0, ang]))
    if SPOKE == 1:
        # spokes 1 px through the middle of the rim, handles 2 past its outer edge
        parts.append(box("spoke_v", (7.5, cy - 10, 9.5), (8.5, cy + 10, 10.5), "plank"))
        parts.append(box("spoke_h", (-2, cy - 0.5, 9.5), (18, cy + 0.5, 10.5), "plank"))
        for name, ang in (("spoke_d1", 45), ("spoke_d2", -45)):
            parts.append(box(name, (7.5, cy - 10, 9.5), (8.5, cy + 10, 10.5), "plank",
                             origin=[cx, cy, 10], rotation=[0, 0, ang]))
        parts.append(box("hub", (7, cy - 1, 8), (9, cy + 1, 12), "iron"))
    else:
        # 2 x 2 spokes as deep as the rim, so they stop at the rim instead of running through it
        # (same depth through would fight with the rim's faces): an inner piece from inside the hub
        # to the rim's inner edge and a handle from the rim's outer edge 2 out. The spoke's end
        # face lies flat on the rim side it meets, so both its corners touch that side.
        w = 2
        r_in_diag = (R + half) / math.sqrt(2) - t  # 5.778: inner edge of a diagonal side
        r_out_diag = (R + half) / math.sqrt(2)     # 7.778
        for k, (dx, dy) in enumerate(((1, 0), (0, 1), (-1, 0), (0, -1), (1, 1), (-1, 1), (-1, -1), (1, -1))):
            diag = dx and dy
            ri, ro = (r_in_diag, r_out_diag) if diag else (R - t, R)
            for seg, (a0, a1) in (("spoke", (1, ri)), ("handle", (ro, ro + 2))):
                name = f"{seg}{k}"
                if not diag:
                    lo_ = [cx + min(dx * a0, dx * a1) if dx else cx - w / 2,
                           cy + min(dy * a0, dy * a1) if dy else cy - w / 2, z0]
                    hi_ = [cx + max(dx * a0, dx * a1) if dx else cx + w / 2,
                           cy + max(dy * a0, dy * a1) if dy else cy + w / 2, z1]
                    parts.append(box(name, tuple(lo_), tuple(hi_), "plank"))
                else:
                    mid = (a0 + a1) / 2
                    ox, oy = cx + dx * mid / math.sqrt(2), cy + dy * mid / math.sqrt(2)
                    ln = a1 - a0
                    ang = 45 if dx * dy > 0 else -45
                    parts.append(box(name, (round(ox - ln / 2, 5), round(oy - w / 2, 5), z0),
                                     (round(ox + ln / 2, 5), round(oy + w / 2, 5), z1), "plank",
                                     origin=[round(ox, 5), round(oy, 5), (z0 + z1) / 2], rotation=[0, 0, ang]))
        parts.append(box("hub", (cx - 2, cy - 2, 8), (cx + 2, cy + 2, 12), "iron"))
    return parts


def octagon(prefix, plane, c, R, half, t, d0, d1, mat_axis, mat_diag=None):
    """An octagon ring of boxes, every outer corner shared ([[furniture-joints-meet]]): straight
    sides 2*half long on the axes with the outer edge R from the centre; diagonal sides whose outer
    edge runs exactly from one straight side's outer corner, (half, R), to the next, (R, half),
    turned 45 degrees about their own centre, inner ends buried in the straight sides.
    plane "xy" stands up facing +z (depth d0..d1 along z); plane "xz" lies flat (height d0..d1)."""
    mat_diag = mat_diag or mat_axis
    a0, b0 = c
    parts = []

    def put(name, u0, v0, u1, v1, mat, origin=None, ang=0):
        if plane == "xy":
            lo, hi = (u0, v0, d0), (u1, v1, d1)
            o = None if origin is None else [origin[0], origin[1], (d0 + d1) / 2]
            rot = [0, 0, ang]
        else:
            lo, hi = (u0, d0, v0), (u1, d1, v1)
            o = None if origin is None else [origin[0], (d0 + d1) / 2, origin[1]]
            rot = [0, -ang, 0]  # about y the same turn has the other sign
        kw = {} if o is None else {"origin": o, "rotation": rot}
        parts.append(box(prefix + name, tuple(round(v, 5) for v in lo), tuple(round(v, 5) for v in hi), mat, **kw))

    put("_n", a0 - half, b0 + R - t, a0 + half, b0 + R, mat_axis)
    put("_s", a0 - half, b0 - R, a0 + half, b0 - R + t, mat_axis)
    put("_w", a0 - R, b0 - half, a0 - R + t, b0 + half, mat_axis)
    put("_e", a0 + R - t, b0 - half, a0 + R, b0 + half, mat_axis)
    L = math.sqrt(2) * (R - half)
    k = t / 2 / math.sqrt(2)
    m = (R + half) / 2
    for name, su, sv in (("_ne", 1, 1), ("_se", 1, -1), ("_sw", -1, -1), ("_nw", -1, 1)):
        pu, pv = a0 + su * (m - k), b0 + sv * (m - k)
        put(name, pu - L / 2, pv - t / 2, pu + L / 2, pv + t / 2, mat_diag, origin=(pu, pv),
            ang=-45 if su * sv > 0 else 45)
    return parts


def life_ring_stand():
    # the ship wheel's foot and post, 2 blocks tall, a life ring (octagon, 3 thick and deep) hung
    # on a peg near the top
    cx, cy = 8, 21
    parts = [box("foot", (4, 0, 5), (12, 2, 11), "pplank"),
             box("post", (7, 2, 7), (9, 31, 9), "ppost"),
             box("cap", (6, 31, 6), (10, 32, 10), "ppost"),
             box("peg", (7, cy + 7 - 3 - 2, 9), (9, cy + 7 - 3, 13), "ppost")]
    parts += octagon("ring", "xy", (cx, cy), 7, 3, 3, 9, 12, "cream", "red")
    return parts


def mooring_post():
    # an iron bollard 1.5 blocks tall: base plate, a stepped octagon column, a wide cap with a dome;
    # rope wound round it twice, turns a pixel apart like the anchor statue's
    return [
        box("base", (2, 0, 2), (14, 2, 14), "bollard"),
        box("body_x", (4, 2, 5), (12, 20, 11), "bollard"),
        box("body_z", (5, 2, 4), (11, 20, 12), "bollard"),
        box("cap", (3, 20, 3), (13, 22, 13), "bollard"),
        box("dome", (5, 22, 5), (11, 24, 11), "bollard"),
    ] + octagon("rope_1", "xz", (8, 8), 5, 2, 2, 10, 12, "rope") + octagon(
        "rope_2", "xz", (8, 8), 5, 2, 2, 13, 15, "rope") + [
        # the wraps are octagons round the column like the rope coil's rings (2 px rope, the
        # column's corners touch their diagonal sides)
    ]


def rope_coil():
    # a flat coil of 2 px rope: two rings side by side on the floor, two more on top, the end
    # running out along the deck
    c = (8, 8)
    parts = []
    parts += octagon("coil_a", "xz", c, 7, 3, 2, 0, 2, "rope")
    parts += octagon("coil_b", "xz", c, 5, 2, 2, 0, 2, "rope")
    parts += octagon("coil_d", "xz", c, 7, 3, 2, 2, 4, "rope")
    parts += octagon("coil_e", "xz", c, 5, 2, 2, 2, 4, "rope")
    parts.append(box("end", (15, 0, 9), (20, 2, 11), "rope"))
    return parts


def barrel_table():
    # a barrel (12 x 14 x 12, 13 wide in the middle) with two iron hoops and a plank top (16 x 2 x 16); table height 16
    return [
        box("barrel", (2, 0, 2), (14, 14, 14), "stave"),
        box("belly", (1.5, 4, 1.5), (14.5, 10, 14.5), "stave"),
        box("hoop_low", (1, 2, 1), (15, 4, 15), "hoop"),
        box("hoop_high", (1, 10, 1), (15, 12, 15), "hoop"),
        box("top", (0, 14, 0), (16, 16, 16), "uplank"),
    ]


def dock_bench():
    # two-seat bench, 30 long on x (-7..23), front +z; seat at 9, back to 18
    parts = []
    for x0 in (-6, 20):
        parts.append(box(f"leg_front_{x0}", (x0, 0, 11), (x0 + 2, 8, 13), "uleg"))
        parts.append(box(f"leg_back_{x0}", (x0, 0, 3), (x0 + 2, 19, 5), "uleg"))
        parts.append(box(f"foot_rail_{x0}", (x0, 2, 5), (x0 + 2, 3, 11), "uleg"))
        parts.append(box(f"rail_{x0}", (x0, 7, 5), (x0 + 2, 8, 11), "uleg"))
    for i, z0 in enumerate((3, 6.5, 10)):
        parts.append(box(f"seat_{i}", (-7, 8, z0), (23, 9, z0 + 3), "uplank"))
    for i, y0 in enumerate((11, 15)):
        parts.append(box(f"back_{i}", (-4, y0, 3.5), (20, y0 + 3, 4.5), "uplank"))
    return parts


def crate(prefix, x0, z0, x1, z1, y0, y1, open_top=False, post="uleg"):
    """A crate of fishing chair boards with 2 x 2 corner posts wrapping its corners, the posts
    standing a pixel proud of the sides; open crates have 1 px walls and a floor."""
    parts = []
    for i, (x, z) in enumerate(((x0, z0), (x1 - 2, z0), (x0, z1 - 2), (x1 - 2, z1 - 2))):
        parts.append(box(f"{prefix}_post{i}", (x, y0, z), (x + 2, y1, z + 2), post))
    if not open_top:
        parts.append(box(f"{prefix}_body", (x0 + 1, y0, z0 + 1), (x1 - 1, y1 - 1, z1 - 1), "uplank", side_boards=True))
        parts.append(box(f"{prefix}_lid", (x0 + 1, y1 - 1, z0 + 1), (x1 - 1, y1, z1 - 1), "uplank"))
        return parts
    parts.append(box(f"{prefix}_floor", (x0 + 2, y0, z0 + 2), (x1 - 2, y0 + 1, z1 - 2), "uplank"))
    parts.append(box(f"{prefix}_wall_n", (x0 + 2, y0, z0 + 1), (x1 - 2, y1, z0 + 2), "uplank", side_boards=True))
    parts.append(box(f"{prefix}_wall_s", (x0 + 2, y0, z1 - 2), (x1 - 2, y1, z1 - 1), "uplank", side_boards=True))
    parts.append(box(f"{prefix}_wall_w", (x0 + 1, y0, z0 + 2), (x0 + 2, y1, z1 - 2), "uplank", side_boards=True))
    parts.append(box(f"{prefix}_wall_e", (x1 - 2, y0, z0 + 2), (x1 - 1, y1, z1 - 2), "uplank", side_boards=True))
    return parts


def crate_stack():
    # a closed crate on the deck and a low open one heaped with fish on top, set back a pixel
    parts = crate("low", 1, 1, 15, 15, 0, 8)
    parts += crate("top", 2, 2, 14, 13, 8, 13, open_top=True)
    parts += [box("fish_a", (4, 9, 4), (12, 11, 6), "fish", head=1),
              box("fish_b", (4, 9, 7), (12, 11, 9), "fish", head=-1),
              box("fish_c", (4, 9, 9), (12, 11, 11), "fish", head=1),
              box("fish_d", (4, 11, 5), (12, 13, 7), "fish", head=-1),
              box("fish_e", (4, 11, 8), (12, 13, 10), "fish", head=1)]
    return parts


def lighthouse_model():
    # a red and cream lighthouse 1.8 blocks tall on a deck plank base: three octagon (stepped)
    # tiers narrowing upward, an iron gallery with a rail, a glowing lantern and a red roof;
    # every part shaded the same from all sides
    def tier(name, y0, y1, r, mat):  # r = half width; the cross's short side is a pixel in
        return [box(f"{name}_x", (8 - r, y0, 9 - r), (8 + r, y1, 7 + r), mat),
                box(f"{name}_z", (9 - r, y0, 8 - r), (7 + r, y1, 8 + r), mat)]

    parts = [box("base", (1, 0, 1), (15, 2, 15), "pplank")]
    # the front of each tier is cut round its opening so the door and window sit flush and dark
    t1 = tier("tier1", 2, 9, 5, "tred")
    t1[1]["to"][2] = 12
    sp = dict(tier=(2, 9), span=(4, 12))
    t1 += [box("tier1_fl", (4, 2, 12), (6, 9, 13), "tred", **sp),
           box("tier1_fr", (10, 2, 12), (12, 9, 13), "tred", **sp),
           box("tier1_ft", (6, 7, 12), (10, 9, 13), "tred", **sp),
           box("door", (6, 2, 12), (10, 7, 13), "doorway")]
    t2 = tier("tier2", 9, 15, 4, "tcream")
    t2[1]["to"][2] = 11
    sp = dict(tier=(9, 15), span=(5, 11))
    t2 += [box("tier2_fl", (5, 9, 11), (7, 15, 12), "tcream", **sp),
           box("tier2_fr", (9, 9, 11), (11, 15, 12), "tcream", **sp),
           box("tier2_fb", (7, 9, 11), (9, 11, 12), "tcream", **sp),
           box("tier2_ft", (7, 13, 11), (9, 15, 12), "tcream", **sp),
           box("window", (7, 11, 11), (9, 13, 12), "doorway")]
    parts += t1 + t2
    parts += tier("tier3", 15, 20, 3, "tred")
    parts += [
              box("gallery", (3, 20, 3), (13, 21, 13), "bollard", even=True),
              box("rail_n", (3, 21, 3), (13, 23, 4), "bollard", even=True),
              box("rail_s", (3, 21, 12), (13, 23, 13), "bollard", even=True),
              box("rail_w", (3, 21, 4), (4, 23, 12), "bollard", even=True),
              box("rail_e", (12, 21, 4), (13, 23, 12), "bollard", even=True),
              box("lamp", (6, 21, 6), (10, 25, 10), "lamp"),
              box("roof", (5, 25, 5), (11, 26, 11), "tred"),
              box("roof_top", (6, 26, 6), (10, 27, 10), "tred"),
              box("finial", (7, 27, 7), (9, 29, 9), "bollard", even=True)]
    return parts


def lobster_trap():
    # a wooden frame trap (1 px timbers) on a plank floor, cobweb-shaded net on every side, a
    # rope-ringed mouth in front and a rope handle on top
    parts = [box("floor", (2, 0, 4), (14, 1, 12), "uplank")]
    for i, (x, z) in enumerate(((1, 3), (14, 3), (1, 12), (14, 12))):
        parts.append(box(f"post{i}", (x, 0, z), (x + 1, 10, z + 1), "twood"))
    for y in (0, 9):
        parts += [box(f"rail_n{y}", (2, y, 3), (14, y + 1, 4), "twood"),
                  box(f"rail_s{y}", (2, y, 12), (14, y + 1, 13), "twood"),
                  box(f"rail_w{y}", (1, y, 4), (2, y + 1, 12), "twood"),
                  box(f"rail_e{y}", (14, y, 4), (15, y + 1, 12), "twood")]
    parts.append(box("hoop", (7, 9, 4), (9, 10, 12), "twood"))
    parts += [box("net_n", (2, 1, 3.5), (14, 9, 3.5), "net"),
              box("net_w", (1.5, 1, 4), (1.5, 9, 12), "net"),
              box("net_e", (14.5, 1, 4), (14.5, 9, 12), "net"),
              box("net_top", (2, 9.5, 4), (14, 9.5, 12), "net"),
              box("net_s_l", (2, 1, 12.5), (5, 9, 12.5), "net"),
              box("net_s_r", (11, 1, 12.5), (14, 9, 12.5), "net"),
              box("net_s_b", (5, 1, 12.5), (11, 2, 12.5), "net"),
              box("net_s_t", (5, 8, 12.5), (11, 9, 12.5), "net")]
    parts += [box("mouth_b", (6, 2, 12), (10, 3, 13), "rope"),
              box("mouth_t", (6, 7, 12), (10, 8, 13), "rope"),
              box("mouth_l", (5, 2, 12), (6, 8, 13), "rope"),
              box("mouth_r", (10, 2, 12), (11, 8, 13), "rope")]
    parts += [box("handle_l", (5, 10, 7), (7, 12, 9), "rope"),
              box("handle_r", (9, 10, 7), (11, 12, 9), "rope"),
              box("handle_t", (5, 12, 7), (11, 14, 9), "rope")]
    return parts


def net_wall():
    # a fishing net hung to dry between two posts (the ship wheel's post timber on deck plank
    # feet) under a top bar; red floats along its head, iron sinkers along its foot
    parts = [box("foot_l", (0, 0, 5), (4, 2, 11), "pplank"),
             box("foot_r", (12, 0, 5), (16, 2, 11), "pplank"),
             box("post_l", (1, 2, 7), (3, 20, 9), "ppost"),
             box("post_r", (13, 2, 7), (15, 20, 9), "ppost"),
             box("bar", (0, 20, 7), (16, 22, 9), "ppost"),
             box("net", (3, 3, 8), (13, 20, 8), "net", top=20)]
    for i, x in enumerate((4, 7, 10)):
        parts.append(box(f"float{i}", (x, 16, 7), (x + 2, 18, 9), "tred", even=True))
        parts.append(box(f"sinker{i}", (x, 3, 7), (x + 2, 5, 9), "bollard", even=True))
    return parts


def oar_rack():
    # two oars standing in a rack: posts and rails of the chair timber shaded alike on every
    # side, oars with 1 px weathered shafts, 5 wide blades of chair boards with a red painted
    # tip and dark grips
    parts = [box("post_l", (1, 0, 5), (3, 20, 7), "rwood", fade=True),
             box("post_r", (13, 0, 5), (15, 20, 7), "rwood", fade=True),
             box("rail_low", (3, 5, 5), (13, 7, 7), "rwood"),
             box("rail_high", (3, 16, 5), (13, 18, 7), "rwood")]
    for i, x in enumerate((2, 9)):
        parts += [box(f"tip{i}", (x, 0, 7), (x + 5, 2, 8), "tred", even=True),
                  box(f"blade{i}", (x, 2, 7), (x + 5, 10, 8), "uplank"),
                  box(f"neck{i}", (x + 1, 10, 7), (x + 4, 11, 8), "uplank"),
                  box(f"shaft{i}", (x + 2, 11, 7), (x + 3, 26, 8), "twood", fade=True),
                  box(f"grip{i}", (x + 2, 26, 7), (x + 3, 28, 8), "rwood")]
    return parts


def cross(name, y0, y1, r, mat, **kw):
    """A stepped octagon column 2r wide: two boxes crossed, each a pixel in on its short side."""
    return [box(f"{name}_x", (8 - r, y0, 9 - r), (8 + r, y1, 7 + r), mat, **kw),
            box(f"{name}_z", (9 - r, y0, 8 - r), (7 + r, y1, 8 + r), mat, **kw)]


def solid_octagon(name, y0, y1, R, half, t, mat):
    """A solid octagon prism standing on the floor: an octagon ring (corners shared, see
    octagon) filled with a square core that stays inside the diagonal sides."""
    assert 2 * (R - t) <= R + half, "core would show through the diagonals"
    parts = octagon(name, "xz", (8, 8), R, half, t, y0, y1, mat)
    parts.append(box(f"{name}_core", (8 - R + t, y0, 8 - R + t), (8 + R - t, y1, 8 + R - t), mat))
    for p in parts:
        p["flat_top"] = True
    return parts


def buoy():
    # the user's buoy (ref/buoy.bbmodel) remade one block tall: true octagon float, band and cone
    # (corners shared) in deep buoy red and cream, lit from above alike on every side, an iron
    # plate on top in the pack lantern's iron; the lantern in the block above is the real block
    # (furniture top_block: minecraft:lantern), like the dock lamp's
    parts = solid_octagon("float", 0, 5, 6, 3, 3, "tred")
    parts += solid_octagon("band", 5, 7, 5, 2, 2, "tcream")
    parts += solid_octagon("cone", 7, 11, 4, 2, 2, "tred")
    parts += solid_octagon("cone_top", 11, 15, 3, 1, 2, "tcream")
    parts.append(box("plate", (5, 15, 5), (11, 16, 11), "bollard", even=True, pal="lantern"))
    return parts


def dock_lamp():
    # a lamp post 2 blocks tall after the example street lamp's proportions (furniture_streetlamp:
    # a stepped foot, a slender post with collars, a plate on top) in the user's dock lamp iron;
    # the lantern on the plate is the real block (furniture top_block: minecraft:lantern); the
    # post takes the pack lantern's own iron colours, every part even all round
    i = dict(even=True, pal="lantern")
    return [box("body_foot", (5, 0, 5), (11, 2, 11), "bollard", **i),
            box("body_foot_step", (6, 2, 6), (10, 4, 10), "bollard", **i),
            box("body_shaft_low", (7, 4, 7), (9, 10, 9), "bollard", **i),
            box("body_collar_low", (6, 10, 6), (10, 12, 10), "bollard", **i),
            box("body_shaft", (7, 12, 7), (9, 26, 9), "bollard", **i),
            box("body_collar_high", (6, 26, 6), (10, 27, 10), "bollard", **i),
            box("body_neck", (7, 27, 7), (9, 30, 9), "bollard", **i),
            box("cap", (5, 30, 5), (11, 32, 11), "bollard", **i)]


# ------------------------------------------------------------- harbour spawn pieces (batch 6)


def fish_barrel():
    # a stave barrel with two iron hoops, silver fish heaped on its open top
    return [box("barrel", (2, 0, 2), (14, 12, 14), "stave"),
            box("hoop_low", (1, 2, 1), (15, 4, 15), "hoop"),
            box("hoop_high", (1, 8, 1), (15, 10, 15), "hoop"),
            box("fish_a", (3, 12, 3), (11, 14, 5), "fish", head=1),
            box("fish_b", (5, 12, 6), (13, 14, 8), "fish", head=-1),
            box("fish_c", (3, 12, 9), (11, 14, 11), "fish", head=1),
            box("fish_d", (4, 14, 5), (12, 16, 7), "fish", head=-1),
            box("fish_e", (5, 12, 11), (13, 14, 13), "fish", head=-1)]


def signpost():
    # a harbour signpost 2 blocks tall: a post on a deck plank foot, two arrow boards pointing
    # opposite ways
    parts = [box("foot", (4, 0, 4), (12, 2, 12), "pplank"),
             box("post", (7, 2, 7), (9, 30, 9), "dwood", fade=True),
             box("cap", (6, 30, 6), (10, 31, 10), "dwood"),
             box("board_r", (1, 22, 9), (13, 26, 10), "uplank", side_boards=True),
             box("tip_r", (13, 23, 9), (14, 25, 10), "uplank", side_boards=True),
             box("board_l", (3, 16, 9), (15, 20, 10), "uplank", side_boards=True),
             box("tip_l", (2, 17, 9), (3, 19, 10), "uplank", side_boards=True)]
    return parts


def notice_board():
    # a notice board five blocks wide and three tall: posts wrapping a board of chair boards,
    # rails top and bottom, a brace low between the posts, a roof beam, notices pinned on.
    # Drawn at full size (1 px = 1 unit) and put in the pack at half size, scale 2 (MODEL_SCALE)
    parts = [box("post_l", (-31, 0, 6), (-28, 42, 10), "dwood", fade=True),
             box("post_r", (44, 0, 6), (47, 42, 10), "dwood", fade=True),
             box("roof", (-32, 42, 5), (48, 45, 11), "dwood"),
             box("rail_top", (-28, 39, 7), (44, 42, 10), "dwood"),
             box("board", (-28, 10, 7), (44, 39, 9), "uplank", side_boards=True),
             box("rail", (-28, 8, 7), (44, 10, 10), "dwood"),
             box("brace", (-28, 3, 7), (44, 5, 9), "dwood")]
    notes = [(-25, 23, 9, 12), (-13, 14, 8, 10), (-2, 25, 10, 11), (1, 12, 7, 9),
             (12, 14, 8, 9), (22, 21, 10, 13), (35, 13, 7, 9)]
    for n, (x, y, w, h) in enumerate(notes):
        parts.append(box(f"note_{n}", (x, y, 9), (x + w, y + h, 10), "paper"))
    return parts


def bait_bucket():
    # a small stave bucket with two hoops, bait heaped in it and an iron bail handle
    i = dict(even=True, pal="lantern")
    return [box("bucket", (4, 0, 4), (12, 8, 12), "stave"),
            box("hoop_low", (3, 1, 3), (13, 2, 13), "hoop"),
            box("hoop_high", (3, 6, 3), (13, 7, 13), "hoop"),
            box("bait", (5, 8, 5), (11, 9, 11), "tbait", flat_top=True),
            box("bail_l", (3, 7, 7), (4, 12, 9), "bollard", **i),
            box("bail_r", (12, 7, 7), (13, 12, 9), "bollard", **i),
            box("bail_t", (4, 11, 7), (12, 12, 9), "bollard", **i)]


def rod_rack():
    # three fishing rods standing in a rack: posts and rails, 1 px rods with red tips and small
    # iron reels
    i = dict(even=True, pal="lantern")
    parts = [box("foot", (0, 0, 4), (16, 2, 12), "pplank"),
             box("post_l", (0, 2, 6), (2, 26, 8), "dwood", fade=True),
             box("post_r", (14, 2, 6), (16, 26, 8), "dwood", fade=True),
             box("rail_low", (2, 4, 6), (14, 6, 8), "dwood"),
             box("rail_high", (2, 22, 6), (14, 24, 8), "dwood")]
    for n, x in enumerate((4, 8, 12)):
        parts += [box(f"rod{n}", (x, 2, 8), (x + 1, 28, 9), "twood", fade=True),
                  box(f"tip{n}", (x, 28, 8), (x + 1, 30, 9), "tred", even=True),
                  box(f"reel{n}", (x - 1, 8, 9), (x + 1, 10, 11), "bollard", **i)]
    return parts


def dock_cleat():
    # an iron mooring cleat on a base plate, a turn of rope round its horns
    return [box("base", (4, 0, 6), (12, 1, 10), "bollard", even=True),
            box("body_stem", (6, 1, 7), (10, 3, 9), "bollard"),
            box("cap", (2, 3, 7), (14, 4, 9), "bollard", even=True),
            box("rope", (5, 1, 5), (11, 3, 7), "rope"),
            box("rope_b", (5, 1, 9), (11, 3, 11), "rope")]


def ship_bell():
    # a harbour bell under a timber frame: two posts on a plank foot, a beam, the bell block's
    # bell with an iron clapper
    i = dict(even=True, pal="lantern")
    parts = [box("foot", (0, 0, 5), (16, 2, 11), "pplank"),
             box("post_l", (1, 2, 7), (3, 28, 9), "dwood", fade=True),
             box("post_r", (13, 2, 7), (15, 28, 9), "dwood", fade=True),
             box("beam", (0, 28, 6), (16, 30, 10), "dwood"),
             box("hanger", (7, 26, 7), (9, 28, 9), "bollard", **i)]
    # the bell is the bell block's own shape and texture (body 6 x 7 x 6, lip 8 x 2 x 8)
    parts += [box("bell_body", (5, 19, 5), (11, 26, 11), "bell"),
              box("bell_lip", (4, 17, 4), (12, 19, 12), "bell"),
              box("clapper", (7, 15, 7), (9, 17, 9), "bollard", **i)]
    return parts


def flower_box():
    # an open crate of soil with leafy plants and pink and yellow flowers
    parts = crate("box", 1, 3, 15, 13, 0, 7, open_top=True, post="dwood")
    parts += [box("soil", (3, 1, 5), (13, 6, 11), "tsoil", flat_top=True),
              box("leaf_a", (3, 6, 5), (7, 10, 9), "tleaf"),
              box("leaf_b", (8, 6, 6), (12, 11, 10), "tleaf"),
              box("leaf_c", (5, 6, 9), (9, 9, 11), "tleaf"),
              box("leaf_d", (10, 6, 5), (13, 8, 7), "tleaf"),
              box("bloom_a", (4, 10, 6), (6, 12, 8), "tpink"),
              box("bloom_b", (9, 11, 7), (11, 13, 9), "tyellow"),
              box("bloom_c", (6, 9, 9), (8, 11, 11), "tpink"),
              box("bloom_d", (11, 8, 5), (13, 10, 7), "tyellow")]
    return parts


def fish_drying_rack():
    # fish hung up to dry from a beam two blocks wide, each on a short string
    parts = [box("post_l", (-6, 0, 7), (-4, 26, 9), "dwood", fade=True),
             box("post_r", (20, 0, 7), (22, 26, 9), "dwood", fade=True),
             box("beam", (-7, 24, 7), (23, 26, 9), "dwood")]
    for n, x in enumerate((-2, 3, 8, 13, 17)):
        drop = (0, 2, 1, 3, 1)[n]
        parts += [box(f"string{n}", (x, 19 - drop, 7), (x + 1, 24, 8), "rope"),
                  box(f"fish{n}", (x, 10 - drop, 7), (x + 2, 19 - drop, 9), "hfish")]
    return parts


def fish_scale():
    # a hanging fish scale: a post with an arm, a dial in the bell block's gold with a cream face
    # on a hook, an iron pan with a fish
    i = dict(even=True, pal="lantern")
    return [box("foot", (2, 0, 4), (10, 2, 12), "pplank"),
            box("post", (4, 2, 7), (6, 28, 9), "dwood"),
            box("arm", (6, 26, 7), (14, 28, 9), "dwood"),
            box("hook", (11, 23, 7), (12, 26, 8), "bollard", **i),
            box("dial", (9, 16, 7), (14, 23, 9), "tbell"),
            box("face", (10, 18, 9), (13, 21, 10), "tcream"),
            box("chain", (11, 12, 7), (12, 16, 8), "bollard", **i),
            box("pan", (8, 11, 4), (15, 12, 11), "bollard", **i),
            box("fish", (8, 12, 6), (15, 14, 8), "fish", head=1)]


def tackle_box():
    # a red tackle box with an iron handle and latch, a tray of lures open on top
    i = dict(even=True, pal="lantern")
    return [box("body", (2, 0, 4), (14, 6, 12), "tred"),
            box("lid", (2, 6, 4), (14, 8, 12), "tred", flat_top=True),
            box("latch", (7, 4, 12), (9, 6, 13), "bollard", **i),
            box("handle_l", (5, 8, 7), (6, 10, 9), "bollard", **i),
            box("handle_r", (10, 8, 7), (11, 10, 9), "bollard", **i),
            box("handle_t", (5, 10, 7), (11, 11, 9), "bollard", **i),
            box("lure_a", (3, 8, 5), (4, 9, 6), "tyellow"),
            box("lure_b", (12, 8, 10), (13, 9, 11), "tblue")]


def fish_grill():
    # an iron brazier on four legs, glowing coals, a grate and two fish grilling
    i = dict(even=True, pal="lantern")
    parts = [box(f"leg{n}", (x, 0, z), (x + 2, 6, z + 2), "bollard", **i)
             for n, (x, z) in enumerate(((3, 3), (11, 3), (3, 11), (11, 11)))]
    parts += [box("bowl", (2, 6, 2), (14, 10, 14), "bollard", **i),
              box("coals", (3, 10, 3), (13, 11, 13), "tember", flat_top=True)]
    for n, z in enumerate((3, 6, 9, 12)):
        parts.append(box(f"bar{n}", (2, 11, z), (14, 12, z + 1), "bollard", **i))
    parts += [box("fish_a", (4, 12, 4), (12, 14, 6), "fish", head=1),
              box("fish_b", (4, 12, 9), (12, 14, 11), "fish", head=-1)]
    return parts


def net_pile():
    # a coil of net laid down like the rope coil (the same octagon rings, three turns high) in the
    # net's pale colours, two red floats caught on top
    c = (8, 8)
    parts = []
    parts += octagon("coil_a", "xz", c, 7, 3, 2, 0, 2, "netrope")
    parts += octagon("coil_b", "xz", c, 5, 2, 2, 0, 2, "netrope")
    parts += octagon("coil_c", "xz", c, 7, 3, 2, 2, 4, "netrope")
    parts += octagon("coil_d", "xz", c, 5, 2, 2, 2, 4, "netrope")
    parts += octagon("coil_e", "xz", c, 6, 2, 2, 4, 6, "netrope")
    parts += [box("float_a", (1, 4, 7), (3, 6, 9), "tred", even=True),
              box("float_b", (9, 6, 1), (11, 8, 3), "tred", even=True)]
    return parts


def dock_stool():
    # a plank stool: a seat of chair boards on four timber legs with rungs
    parts = [box("seat", (3, 8, 3), (13, 10, 13), "uplank")]
    for n, (x, z) in enumerate(((3, 3), (11, 3), (3, 11), (11, 11))):
        parts.append(box(f"leg{n}", (x, 0, z), (x + 2, 8, z + 2), "dwood"))
    parts += [box("rung_x", (5, 3, 4), (11, 4, 5), "dwood"),
              box("rung_x2", (5, 3, 11), (11, 4, 12), "dwood")]
    return parts


def rope_fence():
    # a rope barrier two blocks wide and two tall: iron-capped timber posts and two ropes
    # sagging between them in a soft U (the middle level with its neighbours, not a V)
    parts = []
    for side, x in (("l", -6), ("r", 20)):
        parts += [box(f"post_{side}", (x, 0, 7), (x + 2, 30, 9), "dwood", fade=True),
                  box(f"cap_{side}", (x - 1, 30, 6), (x + 3, 32, 10), "bollard", even=True, pal="lantern")]
    for row, top in (("hi", 26), ("lo", 14)):
        for n, (x0, x1, dy) in enumerate(((-4, 1, 0), (1, 6, 1), (6, 10, 1), (10, 15, 1), (15, 20, 0))):
            parts.append(box(f"rope_{row}{n}", (x0, top - dy, 7), (x1, top - dy + 2, 9), "rope"))
    return parts


SPOKE = 2  # ship wheel spoke size (1 or 2)
PIECES = {"ship_wheel": ship_wheel, "barrel_table": barrel_table, "dock_bench": dock_bench,
          "life_ring_stand": life_ring_stand, "mooring_post": mooring_post, "rope_coil": rope_coil,
          "crate_stack": crate_stack, "lighthouse_model": lighthouse_model, "lobster_trap": lobster_trap,
          "net_wall": net_wall, "oar_rack": oar_rack, "buoy": buoy, "dock_lamp": dock_lamp,
          "fish_barrel": fish_barrel, "signpost": signpost, "notice_board": notice_board,
          "bait_bucket": bait_bucket, "rod_rack": rod_rack, "dock_cleat": dock_cleat, "ship_bell": ship_bell,
          "flower_box": flower_box, "fish_drying_rack": fish_drying_rack, "fish_scale": fish_scale,
          "tackle_box": tackle_box, "fish_grill": fish_grill, "net_pile": net_pile, "dock_stool": dock_stool,
          "rope_fence": rope_fence}


# pieces drawn bigger than a Java model may be (-16..32): put in the pack at 1/n size and shown
# n times bigger (furniture.yml scale: n, offset_y: n / 2) so 1 texture px stays 1 block px
MODEL_SCALE = {"notice_board": 2}


def item_model(name, bb):
    """The bbmodel as a Java item model (harbor:item/decor/<name>) and its texture bytes."""
    sys.path.insert(0, HERE)
    import decorgen
    W, H = bb["resolution"]["width"], bb["resolution"]["height"]
    tex = f"harbor:item/decor/{name}"
    elements = []
    for el in bb["elements"]:
        faces = {}
        for f, d in el["faces"].items():
            u0, v0, u1, v1 = d["uv"]
            faces[f] = {"uv": [round(u0 * 16 / W, 4), round(v0 * 16 / H, 4), round(u1 * 16 / W, 4),
                               round(v1 * 16 / H, 4)], "texture": "#0"}
        n = MODEL_SCALE.get(name, 1)

        def fit(v):
            return [round(8 + (v[0] - 8) / n, 4), round(v[1] / n, 4), round(8 + (v[2] - 8) / n, 4)]

        e = {"name": el["name"], "from": fit(el["from"]), "to": fit(el["to"]), "faces": faces}
        rot = el.get("rotation") or [0, 0, 0]
        if any(rot):
            i = [k for k in range(3) if rot[k]][0]
            e["rotation"] = {"angle": rot[i], "axis": "xyz"[i], "origin": fit(el["origin"])}
        for v in e["from"] + e["to"]:
            if v < -16 or v > 32:
                raise ValueError(f"{name}/{el['name']} out of range")
        elements.append(e)

    class M:
        boxes = [{"to": e["to"]} for e in elements]

    model = {"texture_size": [W, H], "textures": {"0": tex, "particle": tex}, "elements": elements,
             "display": decorgen.display(M)}
    return model, base64.b64decode(bb["textures"][0]["source"].split(",", 1)[1])


def write_pack(out, name, bb):
    model, png = item_model(name, bb)
    for d in ("textures/item/decor", "models/item/decor", "items/decor"):
        os.makedirs(os.path.join(out, d), exist_ok=True)
    with open(os.path.join(out, f"textures/item/decor/{name}.png"), "wb") as fh:
        fh.write(png)
    with open(os.path.join(out, f"models/item/decor/{name}.json"), "w", newline="\n") as fh:
        json.dump(model, fh, separators=(",", ":"))
    with open(os.path.join(out, f"items/decor/{name}.json"), "w", newline="\n") as fh:
        json.dump({"model": {"type": "minecraft:model", "model": f"harbor:item/decor/{name}"}}, fh, indent=2)
        fh.write("\n")


if __name__ == "__main__":
    args = sys.argv[1:]
    pack_out = None
    if "--harbor" in args:
        i = args.index("--harbor")
        HARBOR = args[i + 1]
        del args[i:i + 2]
    if "--pack" in args:
        i = args.index("--pack")
        pack_out = args[i + 1]
        del args[i:i + 2]
    out = args[0]
    os.makedirs(out, exist_ok=True)
    for name in args[1:] or PIECES:
        model = build(name, PIECES[name]())
        with open(os.path.join(out, name + ".bbmodel"), "w", encoding="utf-8") as f:
            json.dump(model, f)
        if pack_out:
            write_pack(pack_out, name, model)
        print(name, model["resolution"]["width"])
