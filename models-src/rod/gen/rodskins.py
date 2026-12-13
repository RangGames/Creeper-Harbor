"""Rod skin cosmetics (content/cosmetics.yml rod_skin, model harbor:cosmetic/rod/<id>).

Built on the Harbor standard rod (rodgen.harbor_standard): same layout, same hand display
(rod_display, so the game's fishing line still starts at the tip) and the same cast / uncast
item definition. Each skin swaps the materials and adds a few themed parts, in the style of
rodgen (upright chunky parts, 0.5 unit sizes, 22.5 degree tilts, 1 texture pixel per unit,
the four sides of a part share one picture, patterns drawn by rule, never random).

Skins: coral (pink coral blank with branches, pearl wraps), creeper (green blank, creeper
head butt), starlight (night blue blank with a star lattice, gold star at the tip),
s1_lighthouse (white/red striped blank, lantern below the tip), s1_tide (teal blank with wave
crests, scallop shell crank), memorial_ghost_captain (pale ghost-teal blank, bone grip, old
brass fittings, torn cloth wrap), heatproof (boss loot: basalt blank with a lava crack, ember
wraps, flame tip), void (boss loot: void blank with nebula stars, end stone fittings, orb tip), s2_abyss (season 2 chest: abyss blank with glowing dots,
anglerfish lure tip).

Usage: python3 rodskins.py <pack assets/harbor dir>...
Writes items/cosmetic/rod/<id>.json, models/item/cosmetic/rod/<id>.json and <id>_cast.json,
textures/item/cosmetic/rod/<id>.png in every given pack dir.
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import rod_display as rd  # noqa: E402
import rodgen as rg  # noqa: E402

rg.RAMPS.update({
    "coral": ["#8a3a4a", "#a84a5c", "#c65f70", "#dc7c88", "#eea3a8"],
    "coral_orange": ["#9a4428", "#b85a34", "#d27444", "#e2925c", "#eeb27c"],
    "pearl": ["#a89a92", "#c2b4aa", "#d8cbc0", "#e8ddd2", "#f6eee6"],
    "creeper": ["#2e5a22", "#3c7a2c", "#4e9a36", "#62b444", "#86cf62"],
    "creeper_dark": ["#16200f", "#1f2c18", "#2a3a22", "#36482c", "#46583a"],
    "night": ["#141a36", "#1c2448", "#25305c", "#303d72", "#41508c"],
    "star": ["#8a6a1e", "#b38a28", "#d8ae38", "#f0cc52", "#fae58a"],
    "white": ["#9c9a96", "#b8b6b0", "#d2d0ca", "#e4e2dc", "#f4f2ee"],
    "glow": ["#a3742a", "#c9962f", "#e8bb45", "#f6d86a", "#fff0a8"],
    "stone": ["#4a4a4e", "#5c5c60", "#707074", "#86868a", "#9e9ea2"],
    "tide": ["#14485a", "#1a5e72", "#22768a", "#3092a2", "#4cb2bc"],
    "foam": ["#8fb8bc", "#a9cdd0", "#c2e0e0", "#d8ecea", "#eef8f4"],
    "shell": ["#b07a5a", "#c8906c", "#dca880", "#e8bf98", "#f4d8b8"],
    "ghost": ["#3a5a58", "#4a7270", "#5e8c88", "#7aa8a2", "#a2c8c0"],
    "ghost_cloth": ["#5e7a76", "#76928c", "#90aaa4", "#a8c2ba", "#c4dcd4"],
    "bone": ["#9a9070", "#b2a886", "#c8bf9c", "#dcd4b4", "#ece6cc"],
    "brass": ["#4e4a26", "#6a6230", "#86783a", "#a08e48", "#bca85e"],
    "basalt": ["#1e1c20", "#28252a", "#332f35", "#403b42", "#524c54"],
    "obsidian": ["#120c1c", "#1a1228", "#241936", "#302246", "#3e2e5a"],
    "lava": ["#8a2a0c", "#b8420e", "#e06412", "#f59024", "#ffc04a"],
    "void": ["#0e0a1a", "#160f28", "#201638", "#2c1e4c", "#3a2862"],
    "nebula": ["#4a2a7a", "#6a3aa2", "#8c52c8", "#b07ae0", "#d8b0f4"],
    "endstone": ["#8a8a62", "#a4a274", "#bcb886", "#d2cf9e", "#e6e4ba"],
    "abyss": ["#0c1420", "#121c2c", "#1a2638", "#223246", "#2e4258"],
    "biolume": ["#1e6a72", "#26888e", "#34a8a8", "#56c8c0", "#8ee8d8"],
})

HANGING = {"line", "bobber", "bobber_cap", "hook_shank", "hook_bend", "hook_point"}
CREEPER_FACE = [".....", ".K.K.", "..K..", ".KKK.", ".K.K."]


def world_row(p, face, v, h):
    """World y (floored) of row v on a side face (row 0 at the top)."""
    y0, y1 = p["from"][1], p["to"][1]
    return int((y1 - (v + 0.5) * (y1 - y0) / h) // 1)


def paint(img, p, face, rect):
    """rodgen.paint plus the skin patterns (p['side'] / p['end'])."""
    end_faces = ("east", "west") if p["x_end"] else ("up", "down")
    side = face not in end_faces
    pat = p["side"] if side else p["end"]
    if pat not in PATTERNS:
        rg.paint(img, p, face, rect)
        return
    x0, y0, w, h = rect
    for v in range(h):
        for u in range(w):
            mat, t = PATTERNS[pat](p, face, u, v, w, h)
            if mat is None:
                img[y0 + v][x0 + u] = (0, 0, 0, 0)
                continue
            c = rg.RAMPS[mat][max(0, min(4, t))]
            img[y0 + v][x0 + u] = tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) + (255,)


def pat_polyp(p, face, u, v, w, h):
    # Coral: base tone with a regular lattice of pale polyps, darker on the right column
    r = world_row(p, face, v, h)
    if r % 2 == 0 and (u + r // 2) % 2 == 0:
        return p["mat"], 4
    return p["mat"], 1 if u == w - 1 and w > 1 else 2


def pat_creeper(p, face, u, v, w, h):
    # Creeper skin: four greens in a fixed 4x4 tile
    tile = ["2312", "1243", "3421", "2134"]
    r = world_row(p, face, v, h)
    return p["mat"], int(tile[r % 4][u % 4])


def pat_creeper_face(p, face, u, v, w, h):
    ch = CREEPER_FACE[v % 5][u % 5]
    if ch == "K":
        return "creeper_dark", 0
    return pat_creeper(p, face, u, v, w, h)


def pat_starry(p, face, u, v, w, h):
    # Night sky: a diagonal lattice of gold stars every 4 rows
    r = world_row(p, face, v, h)
    if r % 4 == 0 and u == (r // 4) % max(1, w):
        return "star", 4
    return p["mat"], 3 if u == 0 and w > 1 else 2


def pat_stripes(p, face, u, v, w, h):
    # Lighthouse: two rows white, two rows red, by world height so parts line up
    r = world_row(p, face, v, h)
    mat = "white" if (r // 2) % 2 == 0 else "red"
    return mat, (3 if u == 0 and w > 1 else 2)


def pat_lantern(p, face, u, v, w, h):
    # Brass frame on the rim, warm glass inside with a bright core
    if v == 0 or (w > 2 and u in (0, w - 1)):
        return "brass", 3 if v == 0 else 2
    return "glow", 4 if u == 0 else 3


def pat_wave(p, face, u, v, w, h):
    # Tide: foam crests riding a wave line that rises and falls every 4 columns
    r = world_row(p, face, v, h)
    crest = (r + (0, 1, 1, 0)[u % 4]) % 4
    if crest == 0:
        return "foam", 3
    return p["mat"], 3 if crest == 1 else 2


def pat_shell(p, face, u, v, w, h):
    # Scallop: radiating ridges, lighter at the rim (top row)
    if v == 0:
        return "shell", 4
    return "shell", 3 if u % 2 == 0 else 1


def pat_wisp(p, face, u, v, w, h):
    # Ghost: pale diagonal wisps drifting up the blank
    r = world_row(p, face, v, h)
    if (u + r) % 4 == 0:
        return p["mat"], 4
    return p["mat"], 2 if (u + r) % 4 != 2 else 1


def pat_lava_vein(p, face, u, v, w, h):
    # Heatproof: basalt with a glowing crack that steps one column every 2 rows (by world height)
    r = world_row(p, face, v, h)
    if w == 1:
        # One-pixel-wide parts: a glowing ring every 3 rows instead of the stepping crack
        return ("lava", 3) if r % 3 == 0 else (p["mat"], 2)
    if u == (r // 2) % w:
        return "lava", 4 if r % 2 == 0 else 3
    return p["mat"], 3 if u == 0 and w > 1 else 2


def pat_ember(p, face, u, v, w, h):
    # Ember wrap: lava bands every other row with dark basalt between (no transparent gaps)
    r = world_row(p, face, v, h)
    return ("lava", 3 if u == 0 else 2) if r % 2 == 0 else ("basalt", 1)


def pat_void_star(p, face, u, v, w, h):
    # Void: deep purple with nebula stars on a diagonal lattice every 3 rows, a bright one every 6
    r = world_row(p, face, v, h)
    if r % 3 == 0 and u == (r // 3) % max(1, w):
        return "nebula", 4 if r % 6 == 0 else 3
    return p["mat"], 3 if u == 0 and w > 1 else 2


def pat_bone(p, face, u, v, w, h):
    # Bone grip: knuckle rings every 3 rows, a dark crack line on the right
    r = world_row(p, face, v, h)
    if r % 3 == 0:
        return "bone", 1
    return "bone", 2 if u == w - 1 and w > 1 else 3


def pat_biolume(p, face, u, v, w, h):
    # Abyss: deep blue-black with glowing dots on a diagonal lattice every 3 rows
    r = world_row(p, face, v, h)
    if r % 3 == 1 and u == (r // 3) % max(1, w):
        return "biolume", 4
    return p["mat"], 2 if u == 0 and w > 1 else 1


PATTERNS = {"polyp": pat_polyp, "creeper": pat_creeper, "creeper_face": pat_creeper_face,
            "starry": pat_starry, "stripes": pat_stripes, "lantern": pat_lantern,
            "wave": pat_wave, "shell": pat_shell, "wisp": pat_wisp, "bone": pat_bone,
            "lava_vein": pat_lava_vein, "ember": pat_ember, "void_star": pat_void_star,
            "biolume": pat_biolume}


# ---------------------------------------------------------------- Skins

def standard(m, drop=()):
    """The harbor_standard layout with materials from m; names in drop are left out."""
    bend_o = [8, 15.5, 8]
    ty, tz = rg.tip_point(bend_o, 5)
    box, part = rg.box, rg.part
    blank, blank_side = m["blank"], m.get("blank_side", "grain")
    parts = [
        box("butt_cap", 8, 8, -3, -1.5, 2.5, m["cap"], side=m.get("cap_side", "grain")),
        box("grip_lower", 8, 8, -1.5, 2, 2, m["grip"], side=m["grip_side"]),
        box("reel_seat", 8, 8, 2, 4.5, 2, m["seat"], side="metal"),
        box("seat_ring_lo", 8, 8, 2.25, 2.75, 2.5, m["ring"], side="ring"),
        box("seat_ring_hi", 8, 8, 3.75, 4.25, 2.5, m["ring"], side="ring"),
        box("grip_upper", 8, 8, 4.5, 6.5, 2, m["grip"], side=m["grip_side"]),
        box("winding_check", 8, 8, 6.5, 7, 2.5, m["ring"], side="ring"),
        box("blank_lower", 8, 8, 7, 12, 1.5, blank, side=blank_side),
        box("wrap_1", 8, 8, 9, 9.5, 2, m["ring"], side="ring"),
        box("wrap_2", 8, 8, 11.75, 12.25, 2, m["ring"], side="ring"),
        box("blank_mid", 8, 8, 12, 15.5, 1, blank, side=blank_side),
        box("wrap_3", 8, 8, 15.25, 15.75, 1.5, m["ring"], side="ring"),
        box("blank_top", 8, 8, 15.5, 20.5, 1, blank, side=blank_side, rot=rg.bend(bend_o)),
        part("guide_1", [7.75, 9.5, 6.75], [8.25, 10, 7.25], "metal", "solid", "solid"),
        part("guide_2", [7.75, 13.5, 7], [8.25, 14, 7.5], "metal", "solid", "solid"),
        part("reel_stem", [7.5, 3, 5.5], [8.5, 3.5, 7], m["reel"], "metal"),
        part("reel_body", [6.5, 1.5, 3.5], [9.5, 4, 5.5], m["reel"], "metal", "disk"),
        part("reel_spool", [7, 4, 3.5], [9, 5.5, 5.5], "line", "spool", "disk"),
        part("reel_arm", [9.5, 2.5, 4], [10, 3, 5], m["reel"], "metal", "solid"),
        part("reel_knob", [10, 2, 4], [11, 3, 5], m["knob"]),
    ] + rg.hanging(ty, tz)
    for p in parts:
        if p["name"] in ("bobber", "bobber_cap"):
            p["mat"] = m.get("bobber", "red")
    return [p for p in parts if p["name"] not in drop]


def coral():
    m = {"cap": "pearl", "grip": "pearl", "grip_side": "cork", "seat": "pearl", "ring": "pearl",
         "blank": "coral", "blank_side": "polyp", "reel": "pearl", "knob": "coral_orange",
         "bobber": "coral"}
    part = rg.part
    return standard(m) + [
        # Coral branches growing off the blank, tilted 22.5 degrees outward
        part("branch_1", [8.5, 8, 7.75], [9.5, 10, 8.25], "coral", "polyp", "solid",
             rot={"axis": "z", "angle": -22.5, "origin": [8.5, 8, 8]}),
        part("branch_1_tip", [9.5, 9.5, 7.75], [10, 10.5, 8.25], "coral_orange", "solid", "solid",
             rot={"axis": "z", "angle": -22.5, "origin": [8.5, 8, 8]}),
        part("branch_2", [6.5, 10.5, 7.75], [7.5, 12, 8.25], "coral", "polyp", "solid",
             rot={"axis": "z", "angle": 22.5, "origin": [7.5, 10.5, 8]}),
        part("branch_3", [8.5, 13, 7.75], [9, 14.5, 8.25], "coral_orange", "solid", "solid",
             rot={"axis": "z", "angle": -22.5, "origin": [8.5, 13, 8]}),
    ]


def creeper():
    m = {"cap": "creeper", "grip": "creeper_dark", "grip_side": "cork", "seat": "metal",
         "ring": "creeper_dark", "blank": "creeper", "blank_side": "creeper", "reel": "metal",
         "knob": "creeper", "bobber": "creeper"}
    parts = standard(m, drop={"butt_cap"})
    # A creeper head as the butt: 5x5 face on all four sides
    head = rg.box("butt_cap", 8, 8, -6.5, -1.5, 5, "creeper", side="creeper_face", end="creeper")
    return [head] + parts


def starlight():
    m = {"cap": "star", "cap_side": "ring", "grip": "night", "grip_side": "cork", "seat": "night",
         "ring": "star", "blank": "night", "blank_side": "starry", "reel": "night", "knob": "star",
         "bobber": "star"}
    part = rg.part
    bend = rg.bend([8, 15.5, 8])
    return standard(m) + [
        # Four-point star on the tip (bent with the top blank)
        part("star_v", [7.5, 20.5, 7.5], [8.5, 22.5, 8.5], "star", "solid", "solid", rot=bend),
        part("star_h", [7, 21, 7.75], [9, 22, 8.25], "star", "solid", "solid", rot=bend),
    ]


def s1_lighthouse():
    m = {"cap": "stone", "grip": "white", "grip_side": "wrap", "seat": "red", "ring": "red",
         "blank": "white", "blank_side": "stripes", "reel": "white", "knob": "red",
         "bobber": "red"}
    box = rg.box
    parts = standard(m, drop={"guide_2", "wrap_2", "wrap_3"})
    # The grip wrap is a shell: give it a red core to show through the gaps
    parts.insert(1, box("grip_core", 8, 8, -1.5, 6.5, 1.5, "red", side="solid"))
    return parts + [
        box("gallery", 8, 8, 11.5, 12, 2.5, "brass", side="ring"),
        box("lantern", 8, 8, 12, 15, 2, "glow", side="lantern", end="solid"),
        box("roof", 8, 8, 15, 15.5, 2.5, "red", side="ring"),
        box("roof_cap", 8, 8, 15.5, 16, 1.5, "red", side="ring"),
    ]


def s1_tide():
    m = {"cap": "shell", "cap_side": "shell", "grip": "foam", "grip_side": "cork", "seat": "tide",
         "ring": "foam", "blank": "tide", "blank_side": "wave", "reel": "tide", "knob": "pearl",
         "bobber": "tide"}
    parts = standard(m, drop={"reel_knob"})
    # Scallop shell as the crank knob, its face on the x ends
    shell = rg.part("reel_knob", [10, 1.5, 3.5], [10.5, 3.5, 5.5], "shell", "solid", "shell",
                    x_end=True)
    return parts + [shell]


def memorial_ghost_captain():
    m = {"cap": "brass", "cap_side": "ring", "grip": "bone", "grip_side": "bone", "seat": "brass",
         "ring": "brass", "blank": "ghost", "blank_side": "wisp", "reel": "brass", "knob": "bone",
         "bobber": "ghost"}
    box = rg.box
    return standard(m) + [
        # Torn cloth wrap below the bend (shell with transparent gaps)
        box("shroud", 8, 8, 12.5, 15, 1.5, "ghost_cloth", side="wrap", ends=False),
    ]


def heatproof():
    """Boss loot (flame king carp): basalt blank with a lava crack, obsidian grip, ember wraps,
    a two-step flame on the tip."""
    m = {"cap": "obsidian", "cap_side": "ring", "grip": "obsidian", "grip_side": "cork",
         "seat": "basalt", "ring": "lava", "blank": "basalt", "blank_side": "lava_vein",
         "reel": "basalt", "knob": "lava", "bobber": "lava"}
    box, part = rg.box, rg.part
    bend = rg.bend([8, 15.5, 8])
    return standard(m) + [
        # Ember collar above the grip, shell around the lower blank
        box("ember_collar", 8, 8, 7, 8.5, 2, "lava", side="ember", ends=False),
        # Flame on the tip: a wide base and a narrow lick (bent with the top blank)
        part("flame_base", [7.5, 20.5, 7.5], [8.5, 21.5, 8.5], "lava", "solid", "solid", rot=bend),
        part("flame_tip", [7.75, 21.5, 7.75], [8.25, 22.5, 8.25], "lava", "solid", "solid",
             rot=bend),
    ]


def void():
    """Boss loot (void nebula fish): void blank with a nebula star lattice, end stone fittings,
    a nebula orb floating above the tip."""
    m = {"cap": "endstone", "cap_side": "ring", "grip": "void", "grip_side": "cork",
         "seat": "endstone", "ring": "nebula", "blank": "void", "blank_side": "void_star",
         "reel": "endstone", "knob": "nebula", "bobber": "nebula"}
    box, part = rg.box, rg.part
    bend = rg.bend([8, 15.5, 8])
    return standard(m) + [
        box("void_collar", 8, 8, 10, 11, 2, "endstone", side="ring"),
        # Orb one unit above the tip with an end stone band across it (bent with the top blank)
        part("orb", [7.5, 21.5, 7.5], [8.5, 22.5, 8.5], "nebula", "solid", "solid", rot=bend),
        part("orb_band", [7, 21.75, 7.75], [9, 22.25, 8.25], "endstone", "solid", "solid",
             rot=bend),
    ]


def s2_abyss():
    """Season 2 chest skin: abyss blank with glowing dots, teal glow wraps, and an anglerfish
    lure: a stalk curling forward from the tip with a glowing bulb."""
    m = {"cap": "abyss", "cap_side": "ring", "grip": "abyss", "grip_side": "cork",
         "seat": "abyss", "ring": "biolume", "blank": "abyss", "blank_side": "biolume",
         "reel": "abyss", "knob": "biolume", "bobber": "biolume"}
    part = rg.part
    # The stalk starts at the bent tip and leans 45 degrees (22.5 past the tip's own bend)
    ty, tz = rg.tip_point([8, 15.5, 8], 5)
    ty, tz = round(ty * 2) / 2, round(tz * 2) / 2
    lean = {"axis": "x", "angle": -45, "origin": [8, ty, tz]}
    return standard(m) + [
        part("lure_stalk", [7.75, ty - 0.5, tz - 0.25], [8.25, ty + 1.5, tz + 0.25], "abyss",
             "solid", "solid", rot=lean),
        part("lure_bulb", [7.5, ty + 1.5, tz - 0.5], [8.5, ty + 2.5, tz + 0.5], "biolume",
             "solid", "solid", rot=lean),
    ]


SKINS = {"coral": coral, "creeper": creeper, "starlight": starlight,
         "s1_lighthouse": s1_lighthouse, "s1_tide": s1_tide,
         "memorial_ghost_captain": memorial_ghost_captain, "heatproof": heatproof, "void": void,
         "s2_abyss": s2_abyss}


# ---------------------------------------------------------------- Output

def build(skin_id):
    parts = SKINS[skin_id]()
    for p in parts:
        size = [p["to"][i] - p["from"][i] for i in range(3)]
        thin_ok = p["name"] == "line" or p["name"].startswith("hook")
        assert thin_ok or all(abs(s * 2 - round(s * 2)) < 1e-9 and s > 0 for s in size), \
            (skin_id, p["name"], size)
    rects, tw, th = rg.layout(parts)
    img = [[(0, 0, 0, 0)] * tw for _ in range(th)]
    elements = []
    for i, p in enumerate(parts):
        faces = {}
        for f in rg.FACES:
            r = rects.get((i, f))
            if r is None:
                continue
            paint(img, p, f, r)
            x, y, w, h = r
            faces[f] = {"uv": [round(x * 16 / tw, 4), round(y * 16 / th, 4),
                               round((x + w) * 16 / tw, 4), round((y + h) * 16 / th, 4)],
                        "texture": "#0"}
        e = {"name": p["name"], "from": p["from"], "to": p["to"], "faces": faces}
        if p["rot"]:
            e["rotation"] = p["rot"]
        elements.append(e)
    tex = "harbor:item/cosmetic/rod/" + skin_id
    model = {"texture_size": [tw, th], "textures": {"0": tex, "particle": tex},
             "elements": elements}
    model["display"] = rd.displays(model, rd.GUI)
    model["gui_light"] = "front"
    cast = dict(model, elements=[e for e in elements if e["name"] not in HANGING])
    return model, cast, rg.png_bytes(tw, th, img), len(elements)


def write(pack, skin_id, model, cast, png):
    def put(rel, data, binary=False):
        path = os.path.join(pack, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        if binary:
            with open(path, "wb") as fp:
                fp.write(data)
        else:
            with open(path, "w", newline="\n") as fp:
                json.dump(data, fp, indent=2)
                fp.write("\n")

    base = "harbor:item/cosmetic/rod/" + skin_id
    put(f"items/cosmetic/rod/{skin_id}.json", {"model": {
        "type": "minecraft:condition", "property": "minecraft:fishing_rod/cast",
        "on_false": {"type": "minecraft:model", "model": base},
        "on_true": {"type": "minecraft:model", "model": base + "_cast"}}})
    put(f"models/item/cosmetic/rod/{skin_id}.json", model)
    put(f"models/item/cosmetic/rod/{skin_id}_cast.json", cast)
    put(f"textures/item/cosmetic/rod/{skin_id}.png", png, binary=True)


if __name__ == "__main__":
    packs = sys.argv[1:]
    for sid in SKINS:
        model, cast, png, n = build(sid)
        for pack in packs:
            write(pack, sid, model, cast, png)
        print(sid, n, "elements", model["texture_size"])
