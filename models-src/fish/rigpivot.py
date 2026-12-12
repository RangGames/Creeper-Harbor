"""Move a rig bone's joint onto its own boxes (the point of its boxes nearest the old joint), so a part
that turns (a jaw opening, a lid, a spine rising) stays attached instead of swinging around a point in
the air. The bone's item model boxes move the other way and its child joints are moved back, so the
rest pose looks exactly the same. Every rig yml given is updated (a fish rig and the boss rig that
shares its models).

    python3 rigpivot.py <pack_assets_harbor_dir> <fish_name> <bone>[:jaw|:lid|:base] <rig.yml> [...]

:jaw puts the hinge at the back top edge of the boxes (fish face -z), :lid at the back bottom edge,
:base at the middle of the bottom; without a mode the nearest point of the boxes is used.
"""
import json
import os
import re
import sys


def yml_num(v):
    s = ("%.6f" % round(v, 6)).rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def nearest_on_boxes(p, els):
    best, bp = None, None
    for e in els:
        lo = [min(e["from"][i], e["to"][i]) for i in range(3)]
        hi = [max(e["from"][i], e["to"][i]) for i in range(3)]
        q = [min(max(p[i], lo[i]), hi[i]) for i in range(3)]
        d = sum((q[i] - p[i]) ** 2 for i in range(3))
        if best is None or d < best:
            best, bp = d, q
    return bp


def main():
    pack, fid, bone = sys.argv[1:4]
    bone, _, mode = bone.partition(":")
    rigs = sys.argv[4:]
    path = os.path.join(pack, "models", "item", "fish", fid, bone + ".json")
    m = json.load(open(path))
    els = m["elements"]
    lo = [min(min(e["from"][i], e["to"][i]) for e in els) for i in range(3)]
    hi = [max(max(e["from"][i], e["to"][i]) for e in els) for i in range(3)]
    cx = (lo[0] + hi[0]) / 2
    q = {"jaw": [cx, hi[1], hi[2]], "lid": [cx, lo[1], hi[2]],
         "base": [cx, lo[1], (lo[2] + hi[2]) / 2]}.get(mode) or nearest_on_boxes([8, 8, 8], els)
    d = [round((q[i] - 8) * 8) / 8 for i in range(3)]  # px, on the 1/8 grid
    if not any(d):
        print("%s %s: joint already on its boxes" % (fid, bone))
        return
    for e in els:
        for k in ("from", "to"):
            e[k] = [round(e[k][i] - d[i], 4) for i in range(3)]
        if "rotation" in e:
            e["rotation"]["origin"] = [round(e["rotation"]["origin"][i] - d[i], 4) for i in range(3)]
    json.dump(m, open(path, "w"), indent=1)
    for rig in rigs:
        text = open(rig, encoding="utf-8").read()
        out = []
        for line in text.split("\n"):
            mt = re.match(r"\s*- \{name: (\w+)(, parent: (\w+))?", line)
            if mt and (mt.group(1) == bone or mt.group(3) == bone) and "pivot:" in line:
                if mt.group(1) == bone and re.search(r"rotation: \[", line):
                    raise SystemExit("%s has a rest rotation; not handled" % bone)
                sign = 1 if mt.group(1) == bone else -1
                pv = [float(x) for x in re.search(r"pivot: \[([^\]]*)\]", line).group(1).split(",")]
                pv = [pv[i] + sign * d[i] / 16 for i in range(3)]
                line = re.sub(r"pivot: \[[^\]]*\]", "pivot: [%s]" % ", ".join(yml_num(v) for v in pv), line)
            out.append(line)
        open(rig, "w", encoding="utf-8", newline="\n").write("\n".join(out))
    print("%s %s: joint moved %s px" % (fid, bone, d))


if __name__ == "__main__":
    main()
