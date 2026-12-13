"""Rebuild a bell-and-strands jellyfish rig so it moves like the bought fat jellyfish (purple_fat_jellyfish).

    python3 jellyrig.py <server Harbor dir> <fish id> [<fish id> ...]
    e.g. python3 jellyrig.py ../../../../lobby/plugins/Harbor purpur_jellyfish levitating_jellyfish

The old rigs (rig-import of the first pack) had each strand split over arm_N / arm_N_tip in a way that
no longer matched the geometry after the model rework: the long plates and the end pieces sat on the
wrong bones, so the strands swung about points outside themselves and crossed. This regroups every
strand element by its direction round the bell into one bone arm_N hinged at the bell rim, re-offsets
the bone models (pure translation, the picture does not move at rest), and writes the fat jellyfish's
motion onto it: a slow turn about the axis, a bob, the bell squashing and stretching, all strands
opening and closing together, and in swim the whole body tipped forward as the fat one does.
Tip models are left in place unused. Writes content/rigs/fish/<id>.yml in that server dir.
"""
import json
import math
import os
import sys

import yaml

HERE = os.path.dirname(os.path.abspath(__file__))


def load(path): return yaml.safe_load(open(path, encoding="utf-8"))[0]


def bone_world_px(rig):
    """rest world position (px) of every bone: these rigs have no rest rotations, so it is a sum of pivots"""
    out = {}
    for b in rig["bones"]:
        assert not b.get("rotation"), b["name"]
        p = out.get(b.get("parent"), [0, 0, 0])
        out[b["name"]] = [p[i] + b["pivot"][i] * 16 for i in range(3)]
    return out


def shift(e, d):
    e = json.loads(json.dumps(e))
    e["from"] = [round(e["from"][i] + d[i], 4) for i in range(3)]
    e["to"] = [round(e["to"][i] + d[i], 4) for i in range(3)]
    if e.get("rotation"):
        e["rotation"]["origin"] = [round(e["rotation"]["origin"][i] + d[i], 4) for i in range(3)]
    return e


def world_box(e, bw):
    """world box (px) of an element, its centre moved by the element's own rotation"""
    lo = [min(e["from"][i], e["to"][i]) for i in range(3)]
    hi = [max(e["from"][i], e["to"][i]) for i in range(3)]
    r = e.get("rotation")
    if r:
        c = [(lo[i] + hi[i]) / 2 for i in range(3)]; o = r["origin"]; a = math.radians(r["angle"])
        i, j = {"x": (1, 2), "y": (2, 0), "z": (0, 1)}[r["axis"]]
        di, dj = c[i] - o[i], c[j] - o[j]
        n = list(c); n[i] = o[i] + di * math.cos(a) - dj * math.sin(a); n[j] = o[j] + di * math.sin(a) + dj * math.cos(a)
        lo = [lo[k] + n[k] - c[k] for k in range(3)]; hi = [hi[k] + n[k] - c[k] for k in range(3)]
    return [lo[k] - 8 + bw[k] for k in range(3)], [hi[k] - 8 + bw[k] for k in range(3)]


def track(fat, anim, bone, ch):
    v = fat["animations"][anim]["bones"][bone][ch]
    assert v.get("step", 1) == 1
    return v["v"]


def fmt(v): return "[" + ", ".join(("%g" % round(x, 3)) for x in v) + "]"


def build(server, fid):
    fat = load(os.path.join(server, "content/rigs/fish/purple_fat_jellyfish.yml"))
    rp = os.path.join(server, "content/rigs/fish/%s.yml" % fid)
    rig = load(rp)
    mdir = os.path.join(server, "pack/assets/harbor/models/item/fish", fid)
    bw = bone_world_px(rig)
    models = {b["name"]: json.load(open(os.path.join(mdir, b["name"] + ".json"))) for b in rig["bones"]}
    head = {k: v for k, v in models["bell"].items() if k != "elements"}

    # bell: hinge at its rim (bottom) so it squashes up and down from the strand roots
    blo = [min(world_box(e, bw["bell"])[0][i] for e in models["bell"]["elements"]) for i in range(3)]
    bhi = [max(world_box(e, bw["bell"])[1][i] for e in models["bell"]["elements"]) for i in range(3)]
    rim = blo[1]
    centre = [0, (blo[1] + bhi[1]) / 2, 0]
    bell_px = [0, rim, 0]

    # strands: every arm / tip element grouped by its direction round the bell
    strands = {}
    for name, m in models.items():
        if name == "bell":
            continue
        for e in m["elements"]:
            lo, hi = world_box(e, bw[name])
            cx, cz = (lo[0] + hi[0]) / 2, (lo[2] + hi[2]) / 2
            k = round(math.degrees(math.atan2(cz, cx)) / 45) % 8
            strands.setdefault(k, []).append((e, bw[name], lo, hi))
    assert sorted(strands) == list(range(8)), sorted(strands)

    bones = [("root", None, centre, None), ("body", "root", centre, None), ("bell", "body", bell_px, "bell")]
    out_models = {"bell": dict(head, elements=[shift(e, [bw["bell"][i] - bell_px[i] for i in range(3)]) for e in models["bell"]["elements"]])}
    dirs = {}
    for k in range(8):
        els = strands[k]
        cx = sum((lo[0] + hi[0]) / 2 for _, _, lo, hi in els) / len(els)
        cz = sum((lo[2] + hi[2]) / 2 for _, _, lo, hi in els) / len(els)
        piv = [round(cx * 2) / 2, rim + 1, round(cz * 2) / 2]   # hinge just inside the rim
        name = "arm_%d" % k
        bones.append((name, "body", piv, name))
        out_models[name] = dict(head, elements=[shift(e, [w[i] - piv[i] for i in range(3)]) for e, w, _, _ in els])
        a = math.radians(k * 45); dirs[name] = (math.cos(a), math.sin(a))

    for name, m in out_models.items():
        with open(os.path.join(mdir, name + ".json"), "w", newline="\n") as f:
            json.dump(m, f, indent=1)

    # ---- animations, from the fat jellyfish's curves
    world = {n: p for n, _, p, _ in bones}

    def rel(n, par):
        return [(world[n][i] - (world[par][i] if par else 0)) / 16 for i in range(3)]

    def arms(spread, lag=0):
        """spread(t) in degrees outward; strand at direction (dx, dz): rot x = -a dz, rot z = a dx"""
        ch = {}
        for n, (dx, dz) in dirs.items():
            v = []
            for t in range(len(spread)):
                s = spread[(t - lag) % len(spread)]
                v += [-s * dz, 0, s * dx]
            ch[n] = {"rotation": v}
        return ch

    def anim(length, mode, tilt, spread, cap, bob, spin_turns=1.0, rise=None):
        n = length + 1
        bones_a = {"root": {"rotation": [90 if tilt else 0, 0, 0] * n}}
        body = {"rotation": sum(([0, 360 * spin_turns * t / length, 0] for t in range(n)), []),
                "position": sum(([0, bob[t] + (rise[t] if rise else 0), 0] for t in range(n)), [])}
        bones_a["body"] = body
        bones_a["bell"] = {"scale": sum((list(cap[t]) for t in range(n)), [])}
        bones_a.update(arms(spread))
        return {"length": length, "mode": mode, "bones": bones_a}

    def tri(v): return [v[i:i + 3] for i in range(0, len(v), 3)]

    def fat_set(name):
        t1 = track(fat, name, "tlf_tentacle1", "rotation")[0::3]
        cap = tri(track(fat, name, "cap", "scale"))
        bob = track(fat, name, "body", "position")[1::3]
        return [-v - 5 for v in t1], cap, bob

    anims = {}
    sp, cap, bob = fat_set("swim"); anims["swim"] = anim(80, "loop", True, sp, cap, bob)
    sp, cap, bob = fat_set("idle"); anims["idle"] = anim(80, "loop", False, sp, cap, bob)
    sp, cap, bob = fat_set("flop"); anims["flop"] = anim(40, "loop", True, sp, cap, bob)
    old = rig.get("animations", {})
    sp, cap, bob = fat_set("swim")
    if "pulse" in old:    # one strong push: two swim beats played big, the body lifting and settling
        L = 36; idx = [round(t * 32 / L) for t in range(L + 1)]
        rise = [0.25 * math.sin(math.pi * t / L) for t in range(L + 1)]
        big = [(cap[i][0], 1 + (cap[i][1] - 1) * 1.6, cap[i][2]) for i in idx]
        anims["pulse"] = anim(L, "once", False, [sp[i] * 1.4 for i in idx], big, [bob[i] for i in idx], 0.45, rise)
    if "levitate" in old:   # slow rise with steady beats
        L = 60; idx = [round(t * 80 / L) % 81 for t in range(L + 1)]
        rise = [0.6 * (1 - math.cos(math.pi * t / L)) / 2 for t in range(L + 1)]
        anims["levitate"] = anim(L, "once", False, [sp[i] for i in idx], [cap[i] for i in idx], [bob[i] for i in idx], 0.75, rise)

    # ---- write the rig
    lines = ["# %s: strands regrouped and the purple_fat_jellyfish motion applied by models-src/fish/jellyrig.py (server only models)." % fid,
             "- id: %s" % rig["id"], "  forward: %s" % rig.get("forward", "-z"), "  length: %s" % rig["length"],
             "  default_animation: swim", "  bones:"]
    for n, par, p, part in bones:
        s = "    - {name: %s, " % n + ("parent: %s, " % par if par else "") + "pivot: %s" % fmt(rel(n, par))
        if part:
            s += ', part: {item_model: "harbor:fish/%s/%s"}' % (fid, part)
        lines.append(s + "}")
    lines.append("  animations:")
    for an, a in anims.items():
        lines += ["    %s:" % an, "      length: %d" % a["length"], "      mode: %s" % a["mode"], "      bones:"]
        for bn, chs in a["bones"].items():
            lines.append("        %s:" % bn)
            for cn, v in chs.items():
                lines.append("          %s: {step: 1, v: %s}" % (cn, fmt(v)))
    with open(rp, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    print("rebuilt", fid, "strand sizes", {k: len(v) for k, v in sorted(strands.items())})


if __name__ == "__main__":
    for fid in sys.argv[2:]:
        build(sys.argv[1], fid)
