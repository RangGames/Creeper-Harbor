"""Models of the higher Harbor rods (content items/crafting.yml and world.yml, model
harbor:rod/<id>): coral_carbon, deep_pressure, heatproof, void.

Same build as rodskins: the harbor_standard layout from rodgen, the shared hand display
(rod_display, so the game's fishing line starts at the tip), the cast / uncast item definition,
and rodgen's style rules (upright chunky parts, 0.5 unit sizes, 22.5 degree tilts, 1 texture
pixel per unit, the four sides of a part share one picture, patterns by rule, never random).

- coral_carbon: dark carbon blank with layered coral plates (bands of coral that
  alternate pink / orange by world height), pearl fittings
- deep_pressure: thick steel blank with brass pressure rings, a round pressure gauge on the
  grip and a heavy weighted butt
- heatproof: obsidian blank with glowing lava seams, a copper heat shield cone above the
  grip and a stone butt
- void: black-purple blank with a lattice of pale end-stone specks, a small purple
  crystal capping the tip

Usage: python3 rodtiers.py <pack assets/harbor dir>...
Writes items/rod/<id>.json, models/item/rod/<id>.json and <id>_cast.json,
textures/item/rod/<id>.png in every given pack dir.
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import rod_display as rd  # noqa: E402
import rodgen as rg  # noqa: E402
import rodskins as rs  # noqa: E402

rg.RAMPS.update({
    "carbon": ["#1c1c20", "#24242a", "#2e2e35", "#393942", "#4a4a55"],
    "steel": ["#2a3440", "#36424f", "#445262", "#566577", "#6e7f92"],
    "deep": ["#0f1e2c", "#16293a", "#1e364a", "#28465c", "#365a72"],
    "gauge_face": ["#9c9a8e", "#b8b6aa", "#d2d0c4", "#e4e2d6", "#f2f0e6"],
    "t_obsidian": ["#1c1622", "#251d2d", "#30263a", "#3c3048", "#4c3e5a"],
    "t_lava": ["#8a2a0c", "#b8420e", "#e06414", "#f5901e", "#ffc24a"],
    "copper": ["#6a3a22", "#88492a", "#a85c34", "#c47444", "#dc925c"],
    "t_void": ["#1a1228", "#241a38", "#302248", "#3e2c5c", "#523a76"],
    "end_stone": ["#9c9a6e", "#b4b282", "#cac896", "#dcdaa8", "#eceabc"],
    "t_crystal": ["#4a1f6e", "#642a90", "#8040b0", "#a060cc", "#c890e8"],
})


def pat_coral_layers(p, face, u, v, w, h):
    # Coral plates glued in layers: two rows of coral, one row of carbon showing between,
    # the coral colour alternating pink / orange per layer
    r = rs.world_row(p, face, v, h)
    layer, row = divmod(r, 3)
    if row == 2:
        return "carbon", 1
    mat = "coral" if layer % 2 == 0 else "coral_orange"
    return mat, (3 if row == 1 else 2) - (1 if u == w - 1 and w > 1 else 0)


def pat_carbon(p, face, u, v, w, h):
    # Carbon weave: a 2x2 checker of two dark tones
    r = rs.world_row(p, face, v, h)
    return p["mat"], 3 if (u + r) % 2 == 0 else 1


def pat_gauge(p, face, u, v, w, h):
    # Pressure gauge dial: brass rim, pale face, a dark needle pointing up-right
    if u in (0, w - 1) or v in (0, h - 1):
        return "brass", 3 if v == 0 else 2
    if (u, v) in ((w // 2, h // 2), (w // 2 + 1, h // 2 - 1)):
        return "rubber", 0
    return "gauge_face", 3


def pat_lava_seam(p, face, u, v, w, h):
    # Obsidian with glowing seams: a zig-zag crack every 3 rows, brighter in its middle
    r = rs.world_row(p, face, v, h)
    if (r + (0, 1, 0, 2)[u % 4]) % 3 == 0:
        return "t_lava", 4 if u % 2 == 0 else 3
    return p["mat"], 3 if u == 0 and w > 1 else 2


def pat_void_specks(p, face, u, v, w, h):
    # Void: pale end-stone specks on a diagonal lattice every 3 rows, else deep purple
    r = rs.world_row(p, face, v, h)
    if r % 3 == 0 and u == (r // 3) % max(1, w):
        return "end_stone", 3
    return p["mat"], 2 if u == 0 and w > 1 else 1


def pat_crystal(p, face, u, v, w, h):
    # Crystal: bright edge on the left, dark core on the right, light top row
    if v == 0:
        return "t_crystal", 4
    return "t_crystal", 3 if u == 0 else (1 if u == w - 1 else 2)


rs.PATTERNS.update({"coral_layers": pat_coral_layers, "carbon": pat_carbon,
                    "gauge": pat_gauge, "lava_seam": pat_lava_seam,
                    "void_specks": pat_void_specks, "crystal": pat_crystal})


# ---------------------------------------------------------------- Rods

def coral_carbon():
    m = {"cap": "pearl", "cap_side": "ring", "grip": "carbon", "grip_side": "carbon",
         "seat": "pearl", "ring": "pearl", "blank": "carbon", "blank_side": "coral_layers",
         "reel": "pearl", "knob": "coral_orange", "bobber": "coral"}
    box = rg.box
    return rs.standard(m) + [
        # A thicker coral collar where the plates start
        box("coral_collar", 8, 8, 7, 8, 2, "coral", side="ring"),
    ]


def deep_pressure():
    m = {"cap": "brass", "cap_side": "ring", "grip": "deep", "grip_side": "cork",
         "seat": "steel", "ring": "brass", "blank": "steel", "blank_side": "grain",
         "reel": "steel", "knob": "brass", "bobber": "red"}
    box, part = rg.box, rg.part
    parts = rs.standard(m, drop={"butt_cap", "blank_lower", "wrap_1", "wrap_2"})
    return parts + [
        # Heavy weighted butt: steel block with a brass band
        box("butt_cap", 8, 8, -4, -1.5, 3, "steel", side="metal"),
        box("butt_band", 8, 8, -3, -2.5, 3.5, "brass", side="ring"),
        # Thicker lower blank with three pressure rings
        box("blank_lower", 8, 8, 7, 12, 2, "steel"),
        box("ring_1", 8, 8, 8, 8.5, 2.5, "brass", side="ring"),
        box("ring_2", 8, 8, 9.75, 10.25, 2.5, "brass", side="ring"),
        box("ring_3", 8, 8, 11.5, 12, 2.5, "brass", side="ring"),
        # Round pressure gauge on the back of the grip, its dial facing +z
        part("gauge_stem", [7.5, 5, 9], [8.5, 5.5, 9.5], "brass", "solid", "solid"),
        part("gauge", [7, 4.5, 9.5], [9, 6.5, 10], "brass", "solid", "gauge"),
    ]


def heatproof():
    m = {"cap": "stone", "grip": "t_obsidian", "grip_side": "cork", "seat": "copper",
         "ring": "copper", "blank": "t_obsidian", "blank_side": "lava_seam", "reel": "copper",
         "knob": "t_obsidian", "bobber": "t_lava"}
    box = rg.box
    return rs.standard(m) + [
        # Copper heat shield stepping out above the grip
        box("shield_lo", 8, 8, 7, 7.5, 3, "copper", side="ring"),
        box("shield_hi", 8, 8, 7.5, 8, 2.5, "copper", side="ring"),
        # Glowing ember at the bend
        box("ember", 8, 8, 15, 15.5, 1.5, "t_lava", side="ring"),
    ]


def void():
    m = {"cap": "t_crystal", "cap_side": "crystal", "grip": "t_void", "grip_side": "cork",
         "seat": "t_obsidian", "ring": "t_crystal", "blank": "t_void", "blank_side": "void_specks",
         "reel": "t_obsidian", "knob": "t_crystal", "bobber": "t_crystal"}
    part = rg.part
    bend = rg.bend([8, 15.5, 8])
    return rs.standard(m) + [
        # Small crystal capping the bent tip
        part("tip_crystal", [7.5, 20.5, 7.5], [8.5, 21.5, 8.5], "t_crystal", "crystal", "solid",
             rot=bend),
    ]


RODS = {"coral_carbon": coral_carbon, "deep_pressure": deep_pressure,
        "heatproof": heatproof, "void": void}


# ---------------------------------------------------------------- Output

def build(rod_id):
    rs.SKINS[rod_id] = RODS[rod_id]
    model, cast, png, n = rs.build(rod_id)
    tex = "harbor:item/rod/" + rod_id
    for m in (model, cast):
        m["textures"] = {"0": tex, "particle": tex}
    return model, cast, png, n


def write(pack, rod_id, model, cast, png):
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

    base = "harbor:item/rod/" + rod_id
    put(f"items/rod/{rod_id}.json", {"model": {
        "type": "minecraft:condition", "property": "minecraft:fishing_rod/cast",
        "on_false": {"type": "minecraft:model", "model": base},
        "on_true": {"type": "minecraft:model", "model": base + "_cast"}}})
    put(f"models/item/rod/{rod_id}.json", model)
    put(f"models/item/rod/{rod_id}_cast.json", cast)
    put(f"textures/item/rod/{rod_id}.png", png, binary=True)


if __name__ == "__main__":
    packs = sys.argv[1:]
    for rid in RODS:
        model, cast, png, n = build(rid)
        for pack in packs:
            write(pack, rid, model, cast, png)
        print(rid, n, "elements", model["texture_size"])
