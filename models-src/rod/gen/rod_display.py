"""Display transforms for the upright rod models, derived from the vanilla fishing rod.

The game draws the fishing line from a fixed point next to the hand, tuned for the vanilla
sprite (tip at pixel 14,1 = model 14.5,14.5; butt at pixel 2,14 = model 2.5,1.5). So a
pre-transform A lays our upright rod (butt at the bottom, tip bent toward -z) onto that sprite
diagonal: reel side (-z) -> the sprite's lower right, uniform scale, tip exactly on the vanilla
tip. Each display slot is then vanilla's transform composed with A, so hands (third and first
person, both sides), ground, item frame and head behave like the vanilla rod.

Minecraft applies a slot as translate(t) * rotationXYZ(r) * scale(s) around the model center
(8, 8, 8); the left hand negates t.x and r.y, r.z (ItemTransform.apply).

Usage: python3 rod_display.py <model.json>...  (rewrites the "display" block in place)
"""
import json
import math
import sys

C = (8.0, 8.0, 8.0)
VANILLA_TIP = (14.5, 14.5)
VANILLA_BUTT = (2.5, 1.5)

# Vanilla 1.21 item/handheld_rod + item/generated slots (right side; left mirrors them)
VANILLA = {
    "thirdperson_righthand": ((0, 90, 55), (0, 4.0, 2.5), 0.85),
    "firstperson_righthand": ((0, 90, 25), (0, 1.6, 0.8), 0.68),
    "ground": ((0, 0, 0), (0, 2, 0), 0.5),
    "head": ((0, 180, 0), (0, 13, 7), 1.0),
    "fixed": ((0, 180, 0), (0, 0, 0), 1.0),
}


def mat_mul(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]


def mat_vec(m, v):
    return [sum(m[i][k] * v[k] for k in range(3)) for i in range(3)]


def rx(d):
    c, s = math.cos(math.radians(d)), math.sin(math.radians(d))
    return [[1, 0, 0], [0, c, -s], [0, s, c]]


def ry(d):
    c, s = math.cos(math.radians(d)), math.sin(math.radians(d))
    return [[c, 0, s], [0, 1, 0], [-s, 0, c]]


def rz(d):
    c, s = math.cos(math.radians(d)), math.sin(math.radians(d))
    return [[c, -s, 0], [s, c, 0], [0, 0, 1]]


def xyz(r):
    """JOML rotationXYZ: R = Rx * Ry * Rz."""
    return mat_mul(mat_mul(rx(r[0]), ry(r[1])), rz(r[2]))


def euler_xyz(m):
    """Inverse of xyz() (R = Rx*Ry*Rz): m[0][2] = sin(y)."""
    y = math.asin(max(-1.0, min(1.0, m[0][2])))
    if abs(math.cos(y)) > 1e-6:
        x = math.atan2(-m[1][2], m[2][2])
        z = math.atan2(-m[0][1], m[0][0])
    else:
        x = math.atan2(m[2][1], m[1][1])
        z = 0.0
    return [round(math.degrees(a), 2) for a in (x, y, z)]


def element_points(model):
    """World-space corners of the model's elements (element rotations applied)."""
    pts = []
    for e in model["elements"]:
        f, t = e["from"], e["to"]
        corners = [[x, y, z] for x in (f[0], t[0]) for y in (f[1], t[1]) for z in (f[2], t[2])]
        r = e.get("rotation")
        if r and r.get("angle"):
            m = {"x": rx, "y": ry, "z": rz}[r["axis"]](r["angle"])
            o = r["origin"]
            corners = [[a + b for a, b in zip(mat_vec(m, [p[i] - o[i] for i in range(3)]), o)]
                       for p in corners]
        pts.append((e["name"], corners))
    return pts


def rod_axis(model):
    """Butt bottom center and the tip end (top center of blank_top, its rotation applied)."""
    els = {e["name"]: e for e in model["elements"]}
    butt = els["butt_cap"]
    b = [(butt["from"][0] + butt["to"][0]) / 2, butt["from"][1], (butt["from"][2] + butt["to"][2]) / 2]
    top = els["blank_top"]
    p = [(top["from"][0] + top["to"][0]) / 2, top["to"][1], (top["from"][2] + top["to"][2]) / 2]
    r = top["rotation"]
    m = {"x": rx, "y": ry, "z": rz}[r["axis"]](r["angle"])
    o = r["origin"]
    tip = [a + b2 for a, b2 in zip(mat_vec(m, [p[i] - o[i] for i in range(3)]), o)]
    return b, tip


def pre_transform(model):
    """A(v) = C + s * R * (v - C) + t, laying the rod onto the vanilla sprite diagonal."""
    butt, tip = rod_axis(model)
    r_side = ry(-90)  # the reel side (-z) turns to +x
    b = mat_vec(r_side, [butt[i] - C[i] for i in range(3)])
    t_ = mat_vec(r_side, [tip[i] - C[i] for i in range(3)])
    src = (t_[0] - b[0], t_[1] - b[1])
    dst = (VANILLA_TIP[0] - VANILLA_BUTT[0], VANILLA_TIP[1] - VANILLA_BUTT[1])
    angle = math.degrees(math.atan2(dst[1], dst[0]) - math.atan2(src[1], src[0]))
    rot = mat_mul(rz(angle), r_side)
    s = math.hypot(*dst) / math.hypot(*src)
    tip_r = mat_vec(rot, [tip[i] - C[i] for i in range(3)])
    trans = [VANILLA_TIP[0] - C[0] - s * tip_r[0], VANILLA_TIP[1] - C[1] - s * tip_r[1],
             -s * tip_r[2]]
    return rot, s, trans


def compose(vanilla, rot, s, trans, out_scale=None, tip=None):
    """vanilla slot after the pre-transform A.

    out_scale: force the final scale (1.0 = one model unit is one player-skin pixel, 1/16
    block); the rod then keeps its tip where the vanilla sprite tip lands (tip = model-space
    tip), so the fishing line the game draws still starts at the tip.
    """
    r_v, t_v, s_v = vanilla
    m_v = xyz(r_v)
    m = mat_mul(m_v, rot)
    if out_scale is None:
        t = [t_v[i] + s_v * mat_vec(m_v, trans)[i] for i in range(3)]
        return euler_xyz(m), [round(x, 3) for x in t], round(s_v * s, 4)
    tip_rel = [tip[i] - C[i] for i in range(3)]
    sprite_tip = [s * x + trans[i] for i, x in enumerate(mat_vec(rot, tip_rel))]
    world_tip = [t_v[i] + s_v * mat_vec(m_v, sprite_tip)[i] for i in range(3)]
    ours = mat_vec(m, tip_rel)
    t = [world_tip[i] - out_scale * ours[i] for i in range(3)]
    return euler_xyz(m), [round(x, 3) for x in t], out_scale


def slot(r, t, s):
    return {"rotation": r, "translation": t, "scale": [s, s, s]}


def left(r, t, s):
    # The game negates t.x, r.y, r.z for the left hand: store the mirrored values
    return slot([r[0], -r[1], -r[2]], [-t[0], t[1], t[2]], s)


# Final scale per slot: held and worn at 1:1 with the player's pixels; dropped items at the
# vanilla ground size (every item is drawn at half size on the ground); the item frame keeps
# the vanilla 16 px footprint (None).
UNIT = {"thirdperson_righthand": 1.0, "firstperson_righthand": 1.0, "head": 1.0, "ground": 0.5}


def displays(model, gui):
    rot, s, trans = pre_transform(model)
    _, tip = rod_axis(model)
    out = {}
    for name, v in VANILLA.items():
        r, t, sc = compose(v, rot, s, trans, UNIT.get(name), tip)
        out[name] = slot(r, t, sc)
        if name.endswith("righthand"):
            out[name.replace("right", "left")] = left(r, t, sc)
    r, t, sc = compose(gui, rot, s, trans)
    out["gui"] = slot(r, t, sc)
    # Hand position set by eye in game (third person: Y = 4)
    for name, values in OVERRIDES.items():
        for key, axes in values.items():
            for axis, value in axes.items():
                out[name][key][axis] = value
    return out


# Adjustments made in game on top of the computed values: slot -> {key: {axis index: value}}
OVERRIDES = {
    "thirdperson_righthand": {"translation": {1: 4.0}},
    "thirdperson_lefthand": {"translation": {1: 4.0}},
}


# GUI: the vanilla icon diagonal, turned a little so the reel and the bend read in 3D
GUI = ((-20, -30, 0), (0, 0, 0), 1.0)

if __name__ == "__main__":
    for path in sys.argv[1:]:
        with open(path) as fp:
            m = json.load(fp)
        m["display"] = displays(m, GUI)
        m["gui_light"] = "front"
        with open(path, "w") as fp:
            json.dump(m, fp, indent=2)
        print(path, json.dumps(m["display"]))
