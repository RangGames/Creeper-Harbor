"""Turn an animated Blockbench model (ModelEngine style "free" format: bone groups + keyframe
animations) into a Harbor fish: one item model per bone, the full item model (inventory icon), the
texture(s), and a rig yml (bones + sampled animations).

    python3 meimport.py <model.bbmodel> <fish_name> <pack_assets_harbor_dir> <rig_out_dir>

The rig keeps the model's own bones: a bone's pivot is its group origin (relative to the parent
group, in blocks), its rest rotation the group rotation. Groups without any element below them
(IK controls, hitbox) are dropped. Animations are sampled every tick into the rig's sampled form:
swim <- walk (else idle), idle <- idle (else walk), flop <- walk played twice as fast.

Blockbench 5 stores animation axes in preview coordinates (ZYX order). Only older files
need X/Y rotation and X translation negated, as in Blockbench's project migration.
Position tracks are in pixels and scale multiplies. Interpolation: linear, step, catmullrom; molang values with
query.anim_time and math.* are evaluated.

A bone whose boxes reach past the -16..32 item model box is drawn shrunk and scaled back up with the
part's scale. Purchased-asset derived: the models, textures and rigs this writes stay out of the
repository (server pack and server content folder only); only this script is kept here.
"""
import base64
import json
import math
import os
import re
import sys

TICKS = 20
MAX_PARTS = 30  # balance.yml rig.max_parts
AXES = "xyz"


def load(path):
    m = json.load(open(path, encoding="utf-8"))
    groups = {g["uuid"]: dict(g) for g in m.get("groups", [])}
    els = {e["uuid"]: e for e in m["elements"]}
    nodes = {}  # group uuid -> {"g": group, "parent": uuid|None, "els": [...], "kids": [...]}

    def walk(items, parent):
        for c in items:
            if isinstance(c, str):
                if c in els and parent is not None:
                    nodes[parent]["els"].append(els[c])
                elif c in els:
                    nodes.setdefault("__root__", {"g": {"name": "root", "origin": [0, 0, 0], "rotation": [0, 0, 0],
                                                        "uuid": "__root__"}, "parent": None, "els": [], "kids": []})
                    nodes["__root__"]["els"].append(els[c])
                continue
            g = groups.get(c["uuid"]) or c  # old format: the group is inline
            nodes[c["uuid"]] = {"g": g, "parent": parent, "els": [], "kids": []}
            if parent is not None:
                nodes[parent]["kids"].append(c["uuid"])
            walk(c.get("children", []), c["uuid"])
    walk(m["outliner"], None)
    return m, nodes


def drawable(e):
    if e.get("export") is False or "from" not in e:
        return False
    return any(f.get("texture") is not None and f["uv"][0] != f["uv"][2] and f["uv"][1] != f["uv"][3]
               for f in e.get("faces", {}).values())


def keep_bones(nodes):
    def has(u):
        n = nodes[u]
        return any(drawable(e) for e in n["els"]) or any(has(k) for k in n["kids"])
    keep = [u for u in nodes if has(u) and not nodes[u]["g"]["name"].lower().startswith("hitbox")]
    order, seen = [], set()

    def visit(u):
        if u in seen or u not in keep:
            return
        p = nodes[u]["parent"]
        while p is not None and p not in keep:
            p = nodes[p]["parent"]
        if p is not None:
            visit(p)
        seen.add(u)
        order.append((u, p))
    for u in keep:
        visit(u)
    return order


def clean(name, used):
    n = re.sub(r"[^a-z0-9_]", "_", name.lower()).strip("_") or "bone"
    base, i = n, 2
    while n in used:
        n = "%s_%d" % (base, i)
        i += 1
    used.add(n)
    return n


def tex_index(m, t):
    if isinstance(t, int):
        return t
    for i, x in enumerate(m["textures"]):
        if x.get("uuid") == t:
            return i
    return 0


def tex_size(m, i):
    t = m["textures"][i]
    return (t.get("uv_width") or m["resolution"]["width"], t.get("uv_height") or m["resolution"]["height"])


def element_json(m, e, origin, k=1.0):
    infl = e.get("inflate", 0) or 0

    def p(v, a):
        return round((v - origin[a]) / k + 8, 4)
    out = {"from": [p(e["from"][a] - infl, a) for a in range(3)], "to": [p(e["to"][a] + infl, a) for a in range(3)]}
    # a plate (from == to) flickers in game between its two faces: give it 0.01 of thickness (0.001 still shimmers)
    for k in range(3):
        if abs(out["from"][k] - out["to"][k]) < 1e-9:
            out["to"][k] = round(out["from"][k] + 0.01, 4)
    rot = e.get("rotation") or [0, 0, 0]
    axes = [a for a in range(3) if abs(rot[a]) > 1e-6]
    if len(axes) > 1:
        raise SystemExit("element %s rotates on more than one axis" % e.get("name"))
    if axes:
        a = axes[0]
        o = e.get("origin", [0, 0, 0])
        out["rotation"] = {"angle": rot[a], "axis": AXES[a], "origin": [p(o[i], i) for i in range(3)]}
    faces = {}
    for d, f in e["faces"].items():
        if f.get("texture") is None:
            continue
        u0, v0, u1, v1 = f["uv"]
        if u0 == u1 or v0 == v1:
            continue
        ti = tex_index(m, f["texture"])
        w, h = tex_size(m, ti)
        faces[d] = {"uv": [round(u0 * 16 / w, 4), round(v0 * 16 / h, 4), round(u1 * 16 / w, 4), round(v1 * 16 / h, 4)],
                    "texture": "#%d" % ti}
        if f.get("rotation"):
            faces[d]["rotation"] = f["rotation"]
    out["faces"] = faces
    return out


def fits(els):
    return all(-16 <= v <= 32 for e in els for v in e["from"] + e["to"])


# ------------------------------------------------------------------ animation sampling

MOLANG = [(r"\bq(uery)?\.anim_time\b", "T"), (r"\bq(uery)?\.life_time\b", "T"), (r"\bmath\.", "M_")]


def num(v, t):
    if isinstance(v, (int, float)):
        return float(v)
    s = str(v).strip()
    if not s:
        return 0.0
    try:
        return float(s)
    except ValueError:
        pass
    for a, b in MOLANG:
        s = re.sub(a, b, s, flags=re.I)
    env = {"T": t, "M_sin": lambda x: math.sin(math.radians(x)), "M_cos": lambda x: math.cos(math.radians(x)),
           "M_abs": abs, "M_pi": math.pi, "M_sqrt": math.sqrt, "M_clamp": lambda x, a, b: max(a, min(b, x)),
           "M_lerp": lambda a, b, x: a + (b - a) * x, "M_min": min, "M_max": max, "M_floor": math.floor,
           "M_round": round, "M_mod": math.fmod, "M_pow": pow, "M_exp": math.exp}
    try:
        return float(eval(s, {"__builtins__": {}}, env))
    except Exception:
        raise SystemExit("can't read molang value %r" % v)


def channel_value(keys, t, loop=False):
    """Blockbench keyframe interpolation at time t (seconds)."""
    if not keys:
        return None
    def pt(k, i, side):
        dp = k["data_points"]
        d = dp[0] if side == 0 or len(dp) == 1 else dp[1]
        return [num(d.get(a, 0), t) for a in AXES]
    if t <= keys[0]["time"]:
        return pt(keys[0], 0, 0)
    if t >= keys[-1]["time"]:
        return pt(keys[-1], len(keys) - 1, 1)
    i = max(j for j in range(len(keys)) if keys[j]["time"] <= t)
    a, b = keys[i], keys[i + 1]
    f = (t - a["time"]) / max(1e-9, b["time"] - a["time"])
    va, vb = pt(a, i, 1), pt(b, i + 1, 0)
    if a.get("interpolation") == "step":
        return va
    if a.get("interpolation") == "catmullrom" or b.get("interpolation") == "catmullrom":
        # Loop endpoints use the penultimate and second controls in Blockbench.
        wrap = loop and len(keys) >= 3
        v0 = pt(keys[i - 1], i - 1, 1) if i > 0 else (pt(keys[-2], -2, 1) if wrap else va)
        v3 = pt(keys[i + 2], i + 2, 0) if i + 2 < len(keys) else (pt(keys[1], 1, 0) if wrap else vb)
        f2, f3 = f * f, f * f * f
        return [0.5 * (2 * va_ + (-v0_ + vb_) * f + (2 * v0_ - 5 * va_ + 4 * vb_ - v3_) * f2
                       + (-v0_ + 3 * va_ - 3 * vb_ + v3_) * f3) for v0_, va_, vb_, v3_ in zip(v0, va, vb, v3)]
    return [va_ + (vb_ - va_) * f for va_, vb_ in zip(va, vb)]


def legacy_axes(model):
    meta = model.get("meta", {})
    version = meta.get("format_version", meta.get("format", "4"))
    return int(str(version).split(".")[0]) < 5


def sample(anim, bone_names, speed=1.0, *, legacy):
    """{bone: {channel: {step, v}}} and length in ticks."""
    length = max(1, round(anim["length"] * TICKS / speed))
    out = {}
    for an in anim.get("animators", {}).values():
        if an.get("type", "bone") != "bone" or an.get("name") not in bone_names:
            continue
        name = bone_names[an["name"]]
        chans = {}
        for ch in ("rotation", "position", "scale"):
            keys = sorted([k for k in an.get("keyframes", []) if k["channel"] == ch], key=lambda k: k["time"])
            if not keys:
                continue
            vals = []
            for tick in range(length + 1):
                v = channel_value(keys, min(anim["length"], tick * speed / TICKS),
                                  loop=anim.get("loop") == "loop")
                if legacy and ch == "rotation":
                    v = [-v[0], -v[1], v[2]]
                elif ch == "position":
                    v = [(-v[0] if legacy else v[0]) / 16, v[1] / 16, v[2] / 16]
                vals.extend(v)
            if ch == "scale" and all(abs(x - 1) < 1e-3 for x in vals):
                continue
            if ch != "scale" and all(abs(x) < 1e-3 for x in vals):
                continue
            chans[ch] = {"step": 1, "v": vals}
        if chans:
            out.setdefault(name, {}).update(chans)
    return out, length


def yml_num(v):
    s = ("%.6f" % round(v, 6)).rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def vec(v):
    return "[%s]" % ", ".join(yml_num(x) for x in v)


def write_rig(path, fid, bones, anims, length):
    lines = ["# %s: converted from an animated Blockbench model by models-src/fish/meimport.py (server only)." % fid,
             "- id: rig/fish/%s" % fid, "  forward: -z", "  length: %s" % yml_num(length),
             "  default_animation: swim", "  bones:"]
    for b in bones:
        parts = ["name: %s" % b["name"]]
        if b["parent"]:
            parts.append("parent: %s" % b["parent"])
        parts.append("pivot: %s" % vec(b["pivot"]))
        if any(abs(r) > 1e-6 for r in b["rotation"]):
            parts.append("rotation: %s" % vec(b["rotation"]))
        if b["drawn"]:
            part = 'item_model: "harbor:fish/%s/%s"' % (fid, b["name"])
            if b["k"] != 1:
                part += ", scale: %s" % vec([b["k"]] * 3)
            parts.append("part: {%s}" % part)
        lines.append("    - {%s}" % ", ".join(parts))
    lines.append("  animations:")
    for an, (tracks, alen, mode) in anims.items():
        lines += ["    %s:" % an, "      length: %d" % alen, "      mode: %s" % mode, "      bones:"]
        if not tracks:
            lines[-1] = "      bones: {}"
        for bn, chans in tracks.items():
            lines.append("        %s:" % bn)
            for ch, s in chans.items():
                lines.append("          %s: {step: %d, v: [%s]}" % (ch, s["step"], ", ".join(yml_num(x) for x in s["v"])))
    open(path, "w", encoding="utf-8", newline="\n").write("\n".join(lines) + "\n")


DISPLAY = {"thirdperson_righthand": {"translation": [-1.5, 1.5, -6.5], "scale": [1, 1, 1]},
           "thirdperson_lefthand": {"translation": [1.5, 1.5, -6.5], "scale": [1, 1, 1]},
           "firstperson_righthand": {"rotation": [20, 60, 0], "translation": [0, 3, -2], "scale": [1, 1, 1]},
           "firstperson_lefthand": {"rotation": [20, -60, 0], "translation": [0, 3, -2], "scale": [1, 1, 1]},
           "ground": {"translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5]},
           "gui": {"rotation": [26.467, -68.17, 27.838], "translation": [0, 0, 0], "scale": [0.573, 0.573, 0.573]},
           "head": {"translation": [0, 9, 0], "scale": [1, 1, 1]},
           "fixed": {"rotation": [0, 90, 0], "translation": [0, 0, 0], "scale": [0.643, 0.643, 0.643]},
           "on_shelf": {"rotation": [0, 90, 0], "translation": [0, 0, 0], "scale": [0.4935, 0.4935, 0.4935]}}


def rot_vec(p, o, r):
    """Blockbench group rotation (Euler ZYX: x first, then y, then z) of point p about o."""
    x, y, z = (p[i] - o[i] for i in range(3))
    for a, ang in ((0, r[0]), (1, r[1]), (2, r[2])):
        if not ang:
            continue
        c, s = math.cos(math.radians(ang)), math.sin(math.radians(ang))
        if a == 0:
            y, z = y * c - z * s, y * s + z * c
        elif a == 1:
            x, z = x * c + z * s, -x * s + z * c
        else:
            x, y = x * c - y * s, x * s + y * c
    return [x + o[0], y + o[1], z + o[2]]


def wave(bones, length, amp, lag=0.8):
    """A body wave down the bone chain (yaw), for models whose own animation does not swim in place."""
    out = {}
    for i, b in enumerate(bones):
        a = amp[min(i, len(amp) - 1)]
        if not a:
            continue
        v = []
        for t in range(length + 1):
            v.extend([0.0, round(a * math.sin(2 * math.pi * t / length - i * lag), 3) + 0.0, 0.0])
        out[b] = {"rotation": {"step": 1, "v": v}}
    return out


def lay_on_side(tracks, length, root, drop):
    """flop on a deck: the whole fish turned onto its side (+90 roll) and lowered onto its flank."""
    t = tracks.setdefault(root, {})
    rot = t.get("rotation", {"step": 1, "v": [0.0] * (3 * (length + 1))})
    rot["v"] = [x + 90 if i % 3 == 2 else x for i, x in enumerate(rot["v"])]
    t["rotation"] = rot
    pos = t.get("position", {"step": 1, "v": [0.0] * (3 * (length + 1))})
    pos["v"] = [round(x + drop, 4) if i % 3 == 1 else x for i, x in enumerate(pos["v"])]
    t["position"] = pos


def main():
    flags = [a for a in sys.argv[1:] if a.startswith("--")]
    src, fid, pack, rig_out = [a for a in sys.argv[1:] if not a.startswith("--")][:4]
    m, nodes = load(src)
    order = keep_bones(nodes)
    # the rig loader allows MAX_PARTS drawn bones: fold bones that never move (no keyframes, no rest
    # rotation) into their parent; their boxes then sit in the parent's frame exactly as before
    moving = set()
    for a in m.get("animations", []):
        for an in a.get("animators", {}).values():
            if an.get("keyframes"):
                moving.add(an.get("name"))

    def drawn_count():
        return sum(1 for u, _ in order if any(drawable(e) for e in nodes[u]["els"]))
    while drawn_count() > MAX_PARTS and "--wave" not in flags:
        cands = [(u, p) for u, p in order if p is not None and nodes[u]["g"]["name"] not in moving
                 and not any(abs(r) > 1e-6 for r in nodes[u]["g"].get("rotation", [0, 0, 0]))
                 and any(drawable(e) for e in nodes[u]["els"])]
        if not cands:
            raise SystemExit("%s: more than %d parts and nothing left to fold" % (fid, MAX_PARTS))
        u, p = min(cands, key=lambda c: len(nodes[c[0]]["els"]))
        nodes[p]["els"] = nodes[p]["els"] + nodes[u]["els"]
        order = [(x, p if q == u else q) for x, q in order if x != u]
    used, names, bones = set(), {}, []
    for u, p in order:
        g = nodes[u]["g"]
        names[u] = clean(g["name"], used)
    name_by_group = {nodes[u]["g"]["name"]: names[u] for u, _ in order}
    tex_names = ["harbor:item/fish/%s" % fid] + ["harbor:item/fish/%s_%d" % (fid, i) for i in range(1, len(m["textures"]))]
    head = {"texture_size": list(tex_size(m, 0)), "textures": dict({str(i): t for i, t in enumerate(tex_names)},
                                                                    particle=tex_names[0])}
    mdir = os.path.join(pack, "models", "item", "fish")
    idir = os.path.join(pack, "items", "fish", fid)
    os.makedirs(os.path.join(mdir, fid), exist_ok=True)
    os.makedirs(idir, exist_ok=True)
    all_world = []  # (element, chain of (origin, rotation)) for the full model
    for u, p in order:
        g = nodes[u]["g"]
        origin = g.get("origin", [0, 0, 0])
        porigin = nodes[p]["g"].get("origin", [0, 0, 0]) if p else [0, 0, 0]
        own = [e for e in nodes[u]["els"] if drawable(e)]
        # elements of dropped groups below this bone (IK controls never hold boxes, but be safe)
        k = 1.0
        els = [element_json(m, e, origin) for e in own]
        while not fits(els):
            k += 1
            els = [element_json(m, e, origin, k) for e in own]
        bones.append({"name": names[u], "parent": names[p] if p else None,
                      "pivot": [(origin[i] - porigin[i]) / 16 for i in range(3)],
                      "rotation": list(g.get("rotation", [0, 0, 0])), "k": k, "drawn": bool(els)})
        if els:   # bones that only carry other bones get no display
            json.dump(dict(head, elements=els), open(os.path.join(mdir, fid, names[u] + ".json"), "w"), indent=1)
            json.dump({"model": {"type": "minecraft:model", "model": "harbor:item/fish/%s/%s" % (fid, names[u])}},
                      open(os.path.join(idir, names[u] + ".json"), "w"), indent=2)
        chain, q = [], u
        while q is not None:
            gq = nodes[q]["g"]
            if any(abs(r) > 1e-6 for r in gq.get("rotation", [0, 0, 0])):
                chain.append((gq.get("origin", [0, 0, 0]), gq["rotation"]))
            q = nodes[q]["parent"]
        for e in own:
            all_world.append((e, chain))
    # textures
    tdir = os.path.join(pack, "textures", "item", "fish")
    os.makedirs(tdir, exist_ok=True)
    for i, t in enumerate(m["textures"]):
        png = base64.b64decode(t["source"].split(",", 1)[1])
        open(os.path.join(tdir, tex_names[i].split("/")[-1] + ".png"), "wb").write(png)
    # full model: boxes posed by their groups' rest rotations (centre moved; one axis of turn kept)
    full_src = []
    for e, chain in all_world:
        infl = e.get("inflate", 0) or 0
        lo = [e["from"][a] - infl for a in range(3)]
        hi = [e["to"][a] + infl for a in range(3)]
        c = [(lo[a] + hi[a]) / 2 for a in range(3)]
        wc = c
        tot = [0.0, 0.0, 0.0]
        for o, r in chain:
            wc = rot_vec(wc, o, r)
            tot = [tot[i] + r[i] for i in range(3)]
        d = [wc[a] - c[a] for a in range(3)]
        e2 = dict(e, inflate=0, **{"from": [lo[a] + d[a] for a in range(3)], "to": [hi[a] + d[a] for a in range(3)]})
        own = e.get("rotation") or [0, 0, 0]
        if not any(abs(x) > 1e-6 for x in own) and any(abs(x) > 1e-6 for x in tot):
            a = max(range(3), key=lambda i: abs(tot[i]))
            ang = max(-45, min(45, round(tot[a] / 22.5) * 22.5))
            if ang:
                r = [0, 0, 0]
                r[a] = ang
                e2["rotation"] = r
                e2["origin"] = wc
        elif any(abs(x) > 1e-6 for x in own):
            e2["origin"] = [x + d[i] for i, x in enumerate(e.get("origin", [0, 0, 0]))]
        full_src.append(e2)
    lo = [min(e["from"][a] for e in full_src) for a in range(3)]
    hi = [max(e["to"][a] for e in full_src) for a in range(3)]
    centre = [(lo[a] + hi[a]) / 2 for a in range(3)]
    span = max(hi[a] - lo[a] for a in range(3))
    scale = min(1.0, 46.0 / span)
    full = [element_json(m, e, centre, 1 / scale) for e in full_src]
    disp = json.loads(json.dumps(DISPLAY))
    if scale < 1:
        for v in disp.values():
            v["scale"] = [round(s / scale, 4) for s in v["scale"]]
    json.dump(dict(head, elements=full, display=disp, gui_light="front"),
              open(os.path.join(mdir, fid + ".json"), "w"), indent=1)
    json.dump({"model": {"type": "minecraft:model", "model": "harbor:item/fish/%s" % fid}},
              open(os.path.join(pack, "items", "fish", fid + ".json"), "w"), indent=2)
    # animations
    legacy = legacy_axes(m)
    by_name = {a["name"]: a for a in m.get("animations", [])}
    walk = by_name.get("walk") or by_name.get("swim") or by_name.get("idle")
    idle = by_name.get("idle") or walk
    anims = {}
    if "--wave" in flags:   # pond fish: their animation circles a pond; swim in place instead
        chain = [b["name"] for b in bones]
        anims["swim"] = (wave(chain, 20, [3, 9, 16]), 20, "loop")
        anims["idle"] = (wave(chain, 40, [1.5, 4, 7]), 40, "loop")
        anims["flop"] = (wave(chain, 10, [0, 15, 25]), 10, "loop")
    elif walk:
        anims["swim"] = sample(walk, name_by_group, legacy=legacy) + ("loop",)
        anims["idle"] = sample(idle, name_by_group, legacy=legacy) + ("loop",)
        anims["flop"] = sample(walk, name_by_group, 2.0, legacy=legacy) + ("loop",)
    if "--crab-rpg" in flags:
        # Preserve the original walk name alongside the standard fish aliases.
        for action, mode in (("walk", "loop"), ("pinch", "once"), ("dance", "once"), ("death", "hold")):
            anims[action] = sample(by_name[action], name_by_group, legacy=legacy) + (mode,)
    if "--side-flop" in flags and "flop" in anims:
        # rolled +90 about the root pivot: its lowest point becomes pivot.y - half width
        root = bones[0]
        py = nodes[order[0][0]]["g"].get("origin", [0, 0, 0])[1]
        half_w = max(abs(lo[0] - centre[0]), abs(hi[0] - centre[0]))
        tracks, alen, mode = anims["flop"]
        lay_on_side(tracks, alen, root["name"], (lo[1] - (py - half_w)) / 16)
    length = (hi[2] - lo[2]) / 16
    os.makedirs(rig_out, exist_ok=True)
    write_rig(os.path.join(rig_out, fid + ".yml"), fid, bones, anims, length)
    print("%s: %d bones (%s), shrunk %s, anims %s, length %.2f, full scale %.3f" % (
        fid, len(bones), ", ".join(b["name"] for b in bones)[:120],
        [b["name"] for b in bones if b["k"] != 1], {k: v[1] for k, v in anims.items()}, length, scale))


if __name__ == "__main__":
    main()
