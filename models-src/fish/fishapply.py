"""Put finished fish sample models (Blockbench, one texture) into the server resource pack.

The fish keep their rigs (content/rigs/fish/<id>.yml: bones and animations). The samples were
drawn in their own space, so the rig's joints are moved with them: every pivot is mapped from the
old model's bounding box onto the sample's (per axis, scale + shift), the rig length follows the
sample, and the rig yml (and the boss rig that shares the models) gets the new pivots. Each sample
element goes to one rig bone, and every bone's item model is rewritten with that bone's elements
relative to the new pivot; bones that get nothing are written empty. Element -> bone:

  * names that are rig bones go to that bone (head, jaw, lure, lid, wing_*, arm_*, tail_*, ...);
  * on fish with a body_1.. chain, body/tail/fin parts go to the chain bone whose pivot is the
    last one in front of the part's centre (the chain bends at the rig's own joints);
  * a per-fish table renames the rest (bill -> head, tent_0 -> arm_4, ...);
  * a bone with a rest rotation can't hold world-space boxes, so its parts go to the nearest
    ancestor without one (pectoral fins -> body_1), unless the fish lists it in ZERO_REST, whose
    rest rotations are cleared in the rig yml.

The full item model (inventory icon) gets all elements centred on 8 (scaled down to fit the
-16..32 model box when the fish is longer than that, display scale raised to match).

Purchased-asset derived: the samples and textures stay out of the repository; only this script
is kept here. Usage:
  python3 fishapply.py <samples_dir> <pack_assets_harbor_dir> <content_dir> <old_models_dir> [NN ...]
(old_models_dir: a copy of the pack's models/item/fish taken before the first run)
"""
import base64
import glob
import json
import os
import re
import sys

SAMPLES = {
    "01": "harbor_mackerel", "02": "clown_coralfish", "03": "archipelago_marlin", "04": "ash_skate",
    "05": "arctic_skate", "06": "blue_tang", "07": "dusk_barracuda", "08": "dawn_salmon",
    "09": "bigfin_reef_squid", "10": "trench_eel", "11": "glass_seahorse", "12": "purpur_jellyfish",
    "13": "lantern_angler", "14": "white_sturgeon", "15": "shell_clamfish", "16": "purple_coral_octopus",
    "17": "gunpowder_pufferfish", "18": "northern_flounder", "19": "oarfish", "20": "goblin_shark",
    "21": "calm_bay_shad", "22": "silver_anchovy", "23": "dock_goby", "24": "green_filefish",
    "25": "harbor_black_rockfish", "26": "sand_flounder", "27": "gull_halfbeak", "28": "striped_wrasse",
    "29": "feast_red_seabream", "30": "storm_sea_bass", "31": "breakwater_rockfish", "32": "baby_squid",
    "33": "ink_cuttlefish", "34": "lighthouse_cutlassfish", "35": "moss_crucian", "36": "riffle_minnow",
    "37": "moss_catfish", "38": "upstream_chub", "39": "swamp_loach", "40": "river_carp",
    "41": "cave_blindfish", "42": "reed_killifish", "43": "mud_snakehead", "44": "spotted_sculpin",
    "45": "rock_mandarin_perch", "46": "upstream_masu", "47": "riffle_aucha_perch", "48": "mushback_trout",
    "49": "golden_crucian", "50": "swamp_eel", "51": "redeye_lenok", "52": "firefly_sweetfish",
    "53": "crystal_cavefish", "54": "yellow_butterflyfish", "55": "coral_damselfish", "56": "striped_parrotfish",
    "57": "sandbar_wrasse", "58": "tropical_trevally", "59": "island_saury", "60": "parrot_scarus",
    "61": "lion_scorpionfish", "62": "rainbow_wrasse", "63": "coral_moray", "64": "silk_mandarinfish",
    "65": "bigfin_reef_squid", "66": "napoleon_wrasse", "67": "golden_mahi", "68": "rainbow_coral_ray",
    "69": "ember_minnow", "70": "basalt_goby", "71": "crimson_crucian", "72": "warped_trout",
    "73": "quartz_stickleback", "74": "magma_puffer", "75": "ash_sky_ray", "76": "lava_loach",
    "77": "basalt_carp", "78": "gunpowder_catfish", "79": "blaze_rod_eel", "80": "magma_catfish",
    "81": "soul_eel", "82": "debris_sturgeon", "83": "skeleton_angler", "84": "golden_greed",
    "85": "crying_ray", "86": "ice_smelt", "87": "fjord_cod", "88": "northern_herring",
    "89": "frost_capelin", "90": "ice_sculpin", "91": "blizzard_trout", "92": "night_pollock",
    "93": "silver_char", "94": "fjord_angler", "95": "king_salmon", "96": "aurora_trout",
    "97": "glacier_sturgeon", "98": "arctic_charr", "99": "frost_toothfish", "100": "icicle_eel",
    "101": "fjord_sleeper_shark", "102": "ice_crystal_cod", "103": "aurora_fish", "104": "deep_lanternfish",
    "105": "silver_hatchetfish", "106": "soft_snailfish", "107": "ash_rockfish", "108": "deep_squid",
    "109": "ghost_ray", "110": "venom_scorpionfish", "111": "ruin_grey_seabream", "112": "blobfish",
    "113": "fangtooth", "114": "ash_sablefish", "115": "barreleye", "116": "deep_chimaera",
    "117": "coelacanth", "118": "obsidian_angler", "119": "helmet_fish", "120": "gulper_eel",
    "121": "vent_fish", "122": "ruin_guardian_fish", "123": "abyss_lanternfish", "124": "royal_guard_armorfish",
    "125": "sunken_crown_seabream", "126": "endstone_goby", "127": "stardust_anchovy", "128": "void_killifish",
    "129": "chorus_seahorse", "130": "pearl_eye_fish", "131": "levitating_jellyfish", "132": "end_rod_halfbeak",
    "133": "ender_eel", "134": "elytra_flyingfish", "135": "memory_carp", "136": "dragonscale_fish",
    "137": "harbor_first_fish", "138": "ghost_captain_goldfish", "139": "migration_leader", "140": "swamp_lord_catfish",
    "141": "wreck_guardian_moray", "142": "trench_lord", "143": "green_thunder_blastfish", "144": "trench_giant_squid",
    "145": "flame_king_carp", "146": "void_nebula_fish",
}
# 65 (coral isles bigfin reef squid, retouched) replaced 09 as the game model of the same species
del SAMPLES["09"]
# boss rigs that share a fish's models (content/rigs/boss/<name>.yml)
BOSS_RIG = {"swamp_lord_catfish": "gnome", "green_thunder_blastfish": "green_thunder_fish",
            "void_nebula_fish": "void_nebula", "wreck_guardian_moray": "wreck_moray"}
SQUID_TENTS = {"tent_0": "arm_4", "tent_0_tip": "arm_4_tip", "tent_1": "arm_5", "tent_1_tip": "arm_5_tip",
               "tent_2": "arm_6", "tent_2_tip": "arm_6_tip", "tent_3": "arm_7", "tent_3_tip": "arm_7_tip"}
RENAME = {
    "*": {"bill": "head", "snout": "head", "crest": "head", "neck": "head", "teeth": "head", "barbel": "head",
          "jaw_2": "jaw", "fins": "mantle", "inner": "bell", "oral_a": "bell", "oral_b": "bell", "crown": "head"},
    "bigfin_reef_squid": SQUID_TENTS,
    "baby_squid": SQUID_TENTS,
    "ink_cuttlefish": SQUID_TENTS,
    "deep_squid": SQUID_TENTS,
    "trench_giant_squid": SQUID_TENTS,
}
# bones whose rest rotation is cleared so they can carry their own parts (arms, seahorse tail, lure)
ZERO_REST = {
    "bigfin_reef_squid": r"arm_\d(_tip)?",
    "baby_squid": r"arm_\d(_tip)?",
    "ink_cuttlefish": r"arm_\d(_tip)?",
    "deep_squid": r"arm_\d(_tip)?",
    "trench_giant_squid": r"arm_\d(_tip)?",
    "purple_coral_octopus": r"arm_\d(_tip)?",
    "glass_seahorse": r"tail_\d",
    "lantern_angler": r"lure",
}
# growths on the back (mushrooms, crystals) ride the chain bone they sit on
CHAIN_PARTS = re.compile(r"^(body(_\d+)?|tail(_\d+)?|tail_fin|fin_dorsal\d?|fin_anal|body_\d+_fin|mushroom|crystal(_tip)?|fungus|spine|rod)$")
AXES = "xyz"


def load_sample(path):
    m = json.load(open(path))
    t = m["textures"][0]
    png = base64.b64decode(t["source"].split(",", 1)[1])
    return m, png


def jelly_bone(e, bones):
    """tent_<k>_<j>: the tentacle whose root pivot is nearest in x/z; segments 3+ go to its tip bone."""
    k, j = re.match(r"tent_(\d+)_(\d+)", e["name"]).groups()
    cx = (e["from"][0] + e["to"][0]) / 2
    cz = (e["from"][2] + e["to"][2]) / 2
    roots = [b for b in bones.values() if re.fullmatch(r"arm_\d", b["name"])]
    return roots, cx, cz, int(j)


def assign(fid, m, bones):
    rename = dict(RENAME["*"], **RENAME.get(fid, {}))
    zero = re.compile(ZERO_REST[fid]) if fid in ZERO_REST else None
    chain = sorted([b for b in bones.values() if re.fullmatch(r"body_\d+|tail", b["name"])
                    and "body_1" in bones], key=lambda b: b["pivot_px"][2])
    # jellyfish: fix each tentacle to the nearest rig arm once (by its top segment)
    tent_map = {}
    if any(e["name"].startswith("tent_") and e["name"].count("_") == 2 for e in m["elements"]):
        tops = {}
        for e in m["elements"]:
            mt = re.match(r"tent_(\d+)_1$", e["name"])
            if mt:
                tops[mt.group(1)] = ((e["from"][0] + e["to"][0]) / 2, (e["from"][2] + e["to"][2]) / 2)
        roots = [b for b in bones.values() if re.fullmatch(r"arm_\d", b["name"])]
        free = list(roots)
        for k, (cx, cz) in sorted(tops.items()):
            b = min(free, key=lambda b: (b["pivot_px"][0] - cx) ** 2 + (b["pivot_px"][2] - cz) ** 2)
            free.remove(b)
            tent_map[k] = b["name"]
    out = []
    for e in m["elements"]:
        n = e["name"]
        mt = re.match(r"tent_(\d+)_(\d+)$", n)
        if mt and tent_map:
            arm = tent_map[mt.group(1)]
            b = arm if int(mt.group(2)) <= 2 else arm + "_tip"
        elif n.startswith("frill_"):
            b = "bell"
        elif chain and CHAIN_PARTS.match(n):
            cz = (e["from"][2] + e["to"][2]) / 2
            b = chain[0]["name"]
            for c in chain:
                if c["pivot_px"][2] <= cz:
                    b = c["name"]
        else:
            b = rename.get(n, n)
            if b not in bones and n.startswith("fin_"):
                b = "fin_pectoral_right" if n.endswith("right") else "fin_pectoral_left" if n.endswith("left") else b
            if b not in bones and chain:
                # an extra piece the rig has no bone for (soul eel lantern): rides the chain bone it sits on
                cz = (e["from"][2] + e["to"][2]) / 2
                b = chain[0]["name"]
                for c in chain:
                    if c["pivot_px"][2] <= cz:
                        b = c["name"]
            if b not in bones:
                raise SystemExit("%s: no bone for element %s" % (fid, n))
        while any(abs(a) > 1e-6 for a in bones[b]["rest_rotation"]) and not (zero and zero.fullmatch(b)):
            b = bones[b]["parent"]
        out.append(b)
    return out


def element_json(e, off, res, scale=1.0, centre=(0, 0, 0)):
    # A box drawn with from > to is kept as is on purpose: the game culls its outer faces and shows
    # the inside, a see-through frame (the angler lamp). Blockbench draws it as a solid box.
    def p(v, k):
        return round((v - centre[k]) * scale + centre[k] + off[k], 4)
    out = {"from": [p(e["from"][k], k) for k in range(3)], "to": [p(e["to"][k], k) for k in range(3)]}
    # a plate (from == to) flickers in game between its two faces: give it 0.01 of thickness (0.001 still shimmers)
    for k in range(3):
        if abs(out["from"][k] - out["to"][k]) < 1e-9:
            out["to"][k] = round(out["from"][k] + 0.01, 4)
    rot = e.get("rotation") or [0, 0, 0]
    axes = [k for k in range(3) if abs(rot[k]) > 1e-6]
    if len(axes) > 1:
        raise SystemExit("element %s rotates on more than one axis" % e["name"])
    if axes:
        k = axes[0]
        o = e.get("origin", [0, 0, 0])
        out["rotation"] = {"angle": rot[k], "axis": AXES[k], "origin": [p(o[i], i) for i in range(3)]}
    faces = {}
    for d, f in e["faces"].items():
        if f.get("texture") is None:
            continue
        u0, v0, u1, v1 = f["uv"]
        if u0 == u1 or v0 == v1:
            continue
        faces[d] = {"uv": [round(u0 * 16 / res[0], 4), round(v0 * 16 / res[1], 4),
                           round(u1 * 16 / res[0], 4), round(v1 * 16 / res[1], 4)], "texture": "#0"}
        if f.get("rotation"):
            faces[d]["rotation"] = f["rotation"]
    out["faces"] = faces
    return out


def check_box(fid, what, els):
    for e in els:
        for v in e["from"] + e["to"]:
            if v < -16 or v > 32:
                raise SystemExit("%s %s: element outside -16..32 (%s)" % (fid, what, v))


def rig_bones(path):
    """Bones of a rig yml with world pivots in pixels (parent pivots added up) and rest rotations."""
    import yaml
    rig = yaml.safe_load(open(path, encoding="utf-8"))[0]
    raw = {b["name"]: b for b in rig["bones"]}
    out = {}

    def world(n):
        b = raw[n]
        p = [v * 16 for v in b.get("pivot", [0, 0, 0])]
        if b.get("parent"):
            q = world(b["parent"])
            p = [p[k] + q[k] for k in range(3)]
        return p
    for n, b in raw.items():
        out[n] = {"name": n, "parent": b.get("parent"), "pivot_px": world(n),
                  "rest_rotation": list(b.get("rotation", [0, 0, 0]))}
    return out


def old_box(old_models, fid, bones):
    lo, hi = [1e9] * 3, [-1e9] * 3
    for name, b in bones.items():
        f = os.path.join(old_models, fid, name + ".json")
        if not os.path.exists(f):
            continue
        for e in json.load(open(f)).get("elements", []):
            for k in range(3):
                lo[k] = min(lo[k], e["from"][k] - 8 + b["pivot_px"][k])
                hi[k] = max(hi[k], e["to"][k] - 8 + b["pivot_px"][k])
    return lo, hi


def remap(bones, olo, ohi, nlo, nhi):
    """New world pivots: the old box mapped onto the new one, axis by axis (x keeps 0 on 0)."""
    out = {}
    for name, b in bones.items():
        p = []
        for k in range(3):
            os_, ns = ohi[k] - olo[k], nhi[k] - nlo[k]
            sc = ns / os_ if os_ > 1e-6 else 1.0
            if k == 0:
                p.append(round(b["pivot_px"][0] * sc * 8) / 8)
            else:
                oc, nc = (olo[k] + ohi[k]) / 2, (nlo[k] + nhi[k]) / 2
                p.append(round((nc + (b["pivot_px"][k] - oc) * sc) * 8) / 8)
        out[name] = dict(b, pivot_px=p)
    return out


LIMB = re.compile(r"arm_\d(_tip)?|lure|head|tail_\d")


def root_limbs(m, owner, bones):
    """Arms (squid, octopus, jellyfish), the angler lure, a head or tail_N hung on a parent bone
    (skates, seahorse, squid): the joint goes to the end of the arm's own boxes that faces
    its parent's boxes, so the arm swings from its root wherever the sample put it."""
    def box(name):
        els = [e for e, o in zip(m["elements"], owner) if o == name]
        if not els:
            return None
        return ([min(e["from"][k] for e in els) for k in range(3)], [max(e["to"][k] for e in els) for k in range(3)])
    for name in sorted(bones, key=lambda n: n.endswith("_tip")):
        if not LIMB.fullmatch(name):
            continue
        b, pb = box(name), box(bones[name]["parent"])
        if not b or not pb:
            continue
        lo, hi = b
        pc = [(pb[0][k] + pb[1][k]) / 2 for k in range(3)]
        axis = max(range(3), key=lambda k: hi[k] - lo[k])
        p = [(lo[k] + hi[k]) / 2 for k in range(3)]
        p[axis] = lo[axis] if abs(lo[axis] - pc[axis]) < abs(hi[axis] - pc[axis]) else hi[axis]
        bones[name] = dict(bones[name], pivot_px=[round(v * 8) / 8 for v in p])


def yml_num(v):
    r = round(v, 6)
    s = ("%.6f" % r).rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def rewrite_rig(path, fid, bones, zero, length):
    """Set each bone's pivot (relative to its parent, blocks), clear listed rest rotations, set length."""
    if not os.path.exists(path):
        return False
    text = open(path, encoding="utf-8").read()
    out = []
    for line in text.split("\n"):
        mt = re.match(r"(\s*- \{name: )(\w+)(.*)$", line)
        if mt and mt.group(2) in bones and "item_model" in line:
            b = bones[mt.group(2)]
            par = b["parent"] if b["parent"] in bones else None
            rel = [(b["pivot_px"][k] - (bones[par]["pivot_px"][k] if par else 0)) / 16 for k in range(3)]
            pv = "pivot: [%s]" % ", ".join(yml_num(v) for v in rel)
            if "pivot:" in line:
                line = re.sub(r"pivot: \[[^\]]*\]", pv, line)
            else:
                line = line.replace(", part:", ", %s, part:" % pv, 1)
            if zero and zero.fullmatch(b["name"]):
                line = re.sub(r", rotation: \[[^\]]*\]", "", line)
        elif length is not None and re.match(r"\s*length: [0-9.]+\s*$", line) and line.startswith("  length"):
            line = "  length: " + yml_num(length)
        out.append(line)
    open(path, "w", encoding="utf-8", newline="\n").write("\n".join(out))
    return True


def apply(nn, path, pack, content, old_models):
    fid = SAMPLES[nn]
    m, png = load_sample(path)
    # the texture's own uv size wins: a sample's project resolution can be stale after a texture resize
    t = m["textures"][0]
    res = (t.get("uv_width") or m["resolution"]["width"], t.get("uv_height") or m["resolution"]["height"])
    old_bones = rig_bones(os.path.join(content, "rigs", "fish", fid + ".yml"))
    olo, ohi = old_box(old_models, fid, old_bones)
    nlo = [min(e["from"][k] for e in m["elements"]) for k in range(3)]
    nhi = [max(e["to"][k] for e in m["elements"]) for k in range(3)]
    bones = remap(old_bones, olo, ohi, nlo, nhi)
    owner = assign(fid, m, bones)
    root_limbs(m, owner, bones)
    tex = "harbor:item/fish/" + fid
    head = {"texture_size": list(res), "textures": {"0": tex, "particle": tex}}
    mdir = os.path.join(pack, "models", "item", "fish")
    idir = os.path.join(pack, "items", "fish", fid)
    os.makedirs(os.path.join(mdir, fid), exist_ok=True)
    os.makedirs(idir, exist_ok=True)
    for name, b in bones.items():
        pv = b["pivot_px"]
        off = (8 - pv[0], 8 - pv[1], 8 - pv[2])
        # an element without any textured face fails the whole model in the client (missing model)
        els = [x for x in (element_json(e, off, res) for e, o in zip(m["elements"], owner) if o == name) if x["faces"]]
        check_box(fid, name, els)
        json.dump(dict(head, elements=els), open(os.path.join(mdir, fid, name + ".json"), "w"), indent=1)
        item = os.path.join(idir, name + ".json")
        if not os.path.exists(item):
            json.dump({"model": {"type": "minecraft:model", "model": "harbor:item/fish/%s/%s" % (fid, name)}},
                      open(item, "w"), indent=2)
    # full model (inventory icon): centred on 8, scaled into the model box if needed
    lo = [min(e["from"][k] for e in m["elements"]) for k in range(3)]
    hi = [max(e["to"][k] for e in m["elements"]) for k in range(3)]
    centre = [(lo[k] + hi[k]) / 2 for k in range(3)]
    span = max(hi[k] - lo[k] for k in range(3))
    scale = min(1.0, 46.0 / span)
    old_full = json.load(open(os.path.join(mdir, fid + ".json")))
    off = [8 - centre[k] for k in range(3)]
    full = dict(head, elements=[x for x in (element_json(e, off, res, scale, centre) for e in m["elements"]) if x["faces"]])
    check_box(fid, "full", full["elements"])
    disp = json.loads(json.dumps(old_full.get("display", {})))
    if scale < 1:
        for v in disp.values():
            if "scale" in v:
                v["scale"] = [round(s / scale, 4) for s in v["scale"]]
    full["display"] = disp
    if "gui_light" in old_full:
        full["gui_light"] = old_full["gui_light"]
    json.dump(full, open(os.path.join(mdir, fid + ".json"), "w"), indent=1)
    open(os.path.join(pack, "textures", "item", "fish", fid + ".png"), "wb").write(png)
    # rig: new pivots, cleared rest rotations, length scaled like the model's long axis
    old_len = None
    for line in open(os.path.join(content, "rigs", "fish", fid + ".yml"), encoding="utf-8"):
        if line.startswith("  length:"):
            old_len = float(line.split(":")[1])
    axis = max(range(3), key=lambda k: ohi[k] - olo[k])
    length = old_len * (nhi[axis] - nlo[axis]) / (ohi[axis] - olo[axis]) if old_len else None
    zero = re.compile(ZERO_REST[fid]) if fid in ZERO_REST else None
    rewrite_rig(os.path.join(content, "rigs", "fish", fid + ".yml"), fid, bones, zero, length)
    if rewrite_rig(os.path.join(content, "rigs", "boss", BOSS_RIG.get(fid, fid) + ".yml"), fid, bones, zero, None):
        print("   boss rig %s pivots updated" % fid)
    used = sorted(set(owner))
    print("%s %s: %d elements -> %s; empty: %s; full scale %.3f; length %s -> %s" % (
        nn, fid, len(owner), used, sorted(set(bones) - set(used)), scale, old_len,
        None if length is None else round(length, 3)))


def main():
    samples, pack, content, old_models = sys.argv[1:5]
    pick = sys.argv[5:] or sorted(SAMPLES)
    for nn in pick:
        path = glob.glob(os.path.join(samples, nn + "_*.bbmodel"))[0]
        apply(nn, path, pack, content, old_models)


if __name__ == "__main__":
    main()
