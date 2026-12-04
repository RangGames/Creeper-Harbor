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


def anchor_rope(face, W, H, lit_first=True):
    """Rope painted the way the user's anchor statue rope is (ref/anchor_statue.bbmodel): smooth,
    no strands, its own colours. Lying rope seen from the side: lit top row, darker body, the
    underside darker still; seen from above: lit on the side the light comes from (lit_first: the
    first row or column across), darker on the other; hanging rope: lit at the top, darker below."""
    lit, body, under = "b27849", "7e4d34", "6c422c"
    top = ["b27849", "ac6f46", "a56544", "9c5f40"]  # softer than the anchor's 6 px top: 2 px ropes lie side by side
    hang = ["c78652", "aa7246", "8d563a", "855137"]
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
    if face == "down":
        return [[rgb(deep)[:3]] * W for _ in range(H)]
    even = name in ("cap", "dome", "base")  # the same from every side: a lit rim all round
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
    if mat in ("uplank", "uleg", "pplank", "ppost", "rope", "bollard"):
        size = [part["to"][k] - part["from"][k] for k in range(3)]
        w, h = face_dims(face, size)
        W, H = px(w), px(h)
        base = (anchor_rope(face, W, H, rope_lit_first(part, face)) if mat == "rope"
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
    return paint_ramp(part, face, axis_long, others)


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


SPOKE = 2  # ship wheel spoke size (1 or 2)
PIECES = {"ship_wheel": ship_wheel, "barrel_table": barrel_table, "dock_bench": dock_bench,
          "life_ring_stand": life_ring_stand, "mooring_post": mooring_post, "rope_coil": rope_coil}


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
        e = {"name": el["name"], "from": el["from"], "to": el["to"], "faces": faces}
        rot = el.get("rotation") or [0, 0, 0]
        if any(rot):
            i = [k for k in range(3) if rot[k]][0]
            e["rotation"] = {"angle": rot[i], "axis": "xyz"[i], "origin": el["origin"]}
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
