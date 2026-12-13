"""Give flat plates a hair of thickness so the game stops flickering between their two faces.

    python3 platefix.py <dir or model.json> [...]

A plate drawn with from == to on one axis makes its front and back faces share one plane, and the
game draws them fighting each other (a shimmer on fins and whiskers). Every such axis gets
to = from + 0.01 (0.001 still shimmers in game; 0.01 does not show). Files are rewritten in the generators' own layout (indent 1) only when changed.
"""
import json
import os
import sys

T = 0.01
THIN = 0.005   # thinner than this counts as flat (catches plates fixed earlier at 0.001 / 0.002)


def thicken(e):
    """flat axis (from == to, or the old 0.001 / 0.002) -> to = from + 0.01; returns True when changed"""
    changed = False
    for k in range(3):
        if abs(e["from"][k] - e["to"][k]) < THIN and e["to"][k] != round(e["from"][k] + T, 4):
            e["to"][k] = round(e["from"][k] + T, 4)
            changed = True
    return changed


def fix_file(path):
    d = json.load(open(path, encoding="utf-8"))
    n = sum(thicken(e) for e in d.get("elements", []))
    if n:
        raw = open(path, encoding="utf-8").read()
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            json.dump(d, f, indent=1)
            if raw.endswith("\n"):
                f.write("\n")
    return n


def main(args):
    files = n = 0
    for a in args:
        paths = [a] if a.endswith(".json") else [os.path.join(r, f) for r, _, fs in os.walk(a) for f in fs if f.endswith(".json")]
        for p in paths:
            k = fix_file(p)
            if k:
                files += 1; n += k
    print("thickened %d plates in %d files" % (n, files))


if __name__ == "__main__":
    main(sys.argv[1:])
