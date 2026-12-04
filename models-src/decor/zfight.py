"""Z-fighting: faces of two parts lying in the same plane, facing the same way and overlapping
flicker in game. find() lists them (rotations applied); separate() pulls one face of each pair
0.001 back along its normal, the user's fix: the straight part of an octagon ring (unrotated)
gives way to the turned diagonal, otherwise the later part gives way.

    python3 zfight.py <bbmodel or Java item model>...   # report flickering faces
"""
import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import bbpreview  # noqa: E402

STEP = 0.001
AXIS = {"west": (0, 0), "east": (0, 1), "down": (1, 0), "up": (1, 1), "north": (2, 0), "south": (2, 1)}


def _corners(lo, hi, face):
    a, side = AXIS[face]
    v = (lo, hi)[side][a]
    u, w = [k for k in range(3) if k != a]
    out = []
    for cu, cw in ((lo[u], lo[w]), (hi[u], lo[w]), (hi[u], hi[w]), (lo[u], hi[w])):
        p = [0.0, 0.0, 0.0]
        p[a], p[u], p[w] = v, cu, cw
        out.append(p)
    return out


def _rotation(part):
    r = part.get("rotation") or [0, 0, 0]
    if isinstance(r, dict):  # Java model form
        vec = [0, 0, 0]
        vec["xyz".index(r["axis"])] = r["angle"]
        return vec, r["origin"]
    return list(r), part.get("origin", part["from"])


def faces(part):
    """(face, unit normal, plane offset, polygon) of a part's faces that have area."""
    lo, hi = part["from"], part["to"]
    rot, origin = _rotation(part)
    out = []
    for face in AXIS:
        a, side = AXIS[face]
        u, w = [k for k in range(3) if k != a]
        if hi[u] - lo[u] <= 1e-9 or hi[w] - lo[w] <= 1e-9:
            continue
        pts = [bbpreview.rot_point(p, origin, *rot) for p in _corners(lo, hi, face)]
        n0 = [0.0, 0.0, 0.0]
        n0[a] = 1.0 if side else -1.0
        n = bbpreview.rot_point(n0, (0, 0, 0), *rot)
        d = sum(n[k] * pts[0][k] for k in range(3))
        out.append((face, n, d, pts))
    return out


def _project(pts, n):
    drop = max(range(3), key=lambda k: abs(n[k]))
    keep = [k for k in range(3) if k != drop]
    poly = [(p[keep[0]], p[keep[1]]) for p in pts]
    # counter-clockwise
    area = sum(poly[i][0] * poly[i - 1][1] - poly[i - 1][0] * poly[i][1] for i in range(len(poly)))
    return poly if area < 0 else poly[::-1]


def _clip(subject, clip):
    def inside(p, a, b):
        return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) >= -1e-9

    def cross(p, q, a, b):
        x1, y1, x2, y2 = p[0], p[1], q[0], q[1]
        x3, y3, x4, y4 = a[0], a[1], b[0], b[1]
        den = (x1 - x2) * (y3 - y4) - (y1 - y2) * (x3 - x4)
        t = ((x1 - x3) * (y3 - y4) - (y1 - y3) * (x3 - x4)) / den
        return (x1 + t * (x2 - x1), y1 + t * (y2 - y1))

    out = subject
    for i in range(len(clip)):
        a, b = clip[i - 1], clip[i]
        inp, out = out, []
        for j in range(len(inp)):
            p, q = inp[j - 1], inp[j]
            if inside(q, a, b):
                if not inside(p, a, b):
                    out.append(cross(p, q, a, b))
                out.append(q)
            elif inside(p, a, b):
                out.append(cross(p, q, a, b))
        if not out:
            return []
    return out


def _area(poly):
    return abs(sum(poly[i][0] * poly[i - 1][1] - poly[i - 1][0] * poly[i][1] for i in range(len(poly)))) / 2


def find(parts):
    """[(i, face_i, j, face_j, overlap area)] for i < j."""
    fs = [faces(p) for p in parts]
    out = []
    for i in range(len(parts)):
        for j in range(i + 1, len(parts)):
            for fi, ni, di, pi in fs[i]:
                for fj, nj, dj, pj in fs[j]:
                    if sum(ni[k] * nj[k] for k in range(3)) < 0.9999 or abs(di - dj) > 1e-4:
                        continue
                    ov = _clip(_project(pi, ni), _project(pj, ni))
                    a = _area(ov) if len(ov) >= 3 else 0
                    if a > 1e-4:
                        out.append((i, fi, j, fj, a))
    return out


def _rotated(p):
    return any(_rotation(p)[0])


def separate(parts, rounds=6):
    """Pulls one face of each flickering pair back by STEP; returns the moves made."""
    moves = []
    for _ in range(rounds):
        hits = find(parts)
        if not hits:
            return moves
        done = set()
        for i, fi, j, fj, _a in hits:
            # the straight (unrotated) part gives way to a turned one, else the later part
            if _rotated(parts[i]) and not _rotated(parts[j]):
                k, f = j, fj
            elif _rotated(parts[j]) and not _rotated(parts[i]):
                k, f = i, fi
            else:
                k, f = j, fj
            if (k, f) in done:
                continue
            done.add((k, f))
            a, side = AXIS[f]
            p = parts[k]
            lo, hi = list(p["from"]), list(p["to"])
            if hi[a] - lo[a] < 3 * STEP:  # a flat sheet: move it whole
                lo[a] -= STEP if side else -STEP
                hi[a] -= STEP if side else -STEP
            elif side:
                hi[a] = round(hi[a] - STEP, 4)
            else:
                lo[a] = round(lo[a] + STEP, 4)
            p["from"], p["to"] = lo, hi
            moves.append((p["name"], f))
    if find(parts):
        raise ValueError("faces still flicker: %s" % find(parts)[:3])
    return moves


if __name__ == "__main__":
    for path in sys.argv[1:]:
        m = json.load(open(path, encoding="utf-8"))
        hits = find(m["elements"])
        print(os.path.basename(path), len(hits))
        for i, fi, j, fj, a in hits:
            print("  %s.%s ~ %s.%s (%.2f)" % (m["elements"][i].get("name"), fi, m["elements"][j].get("name"), fj, a))
