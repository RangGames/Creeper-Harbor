"""Calm the seahorse motions: a seahorse glides upright, it does not heave.

    python3 seahorsemotion.py <rig.yml> [...]

Bought-model rigs (torso / hi_head / tlf_tail): the swim loop moved the whole body 1 px up and down and
back and forth every 16 ticks while rocking 5 degrees, so the belly bounced. It becomes a 48 tick glide:
the body keeps its 25 degree lean with a slight sway and a 0.3 px drift, the head nods gently.
Rigs with a dorsal fin bone (glass, chorus): the idle fin tracks jumped between uneven values, so the
back plate flapped; they become smooth flutters. Other animations are left alone.
"""
import math
import re
import sys


def fmt(v): return "[" + ", ".join(("%g" % round(x, 3)) for x in v) + "]"


def track(n, f): return "{step: 1, v: %s}" % fmt(sum((f(t) for t in range(n + 1)), []))


def glide():
    L = 48
    s = lambda t, k=1: math.sin(2 * math.pi * k * t / L)
    return "\n".join([
        "    swim:", "      length: %d" % L, "      mode: loop", "      bones:",
        "        body:",
        "          rotation: " + track(L, lambda t: [25 + 1.5 * s(t), 0, 0]),
        "          position: " + track(L, lambda t: [0, 0.02 * s(t, 1), 0]),
        "        hi_head:",
        "          rotation: " + track(L, lambda t: [-16.25 - 2 * s(t - 4), 0, 0]),
        "          position: " + track(L, lambda t: [0, -0.016, 0]),
    ]) + "\n"


def flutter(text):
    """replace the idle fin tracks (step 2) with smooth sines of the same reach"""
    m = re.search(r"\n    idle:\n(.*?)(?=\n    \w+:\n|\Z)", text, re.S)
    block = m.group(0)
    n = int(re.search(r"length: (\d+)", block).group(1))
    for bone, amp in (("fin_dorsal", 6), ("fin_pectoral_right", 5), ("fin_pectoral_left", -5)):
        new = "{step: 1, v: %s}" % fmt(sum(([0, amp * math.sin(2 * math.pi * t / 12), 0] for t in range(n + 1)), []))
        block = re.sub(r"(\n        %s:\n          rotation: )\{[^}]*\}" % bone, lambda mm: mm.group(1) + new, block)
    return text.replace(m.group(0), block)


for path in sys.argv[1:]:
    text = open(path, encoding="utf-8").read()
    if "name: hi_head" in text:
        text = re.sub(r"    swim:\n.*?(?=    idle:\n)", glide(), text, count=1, flags=re.S)
    elif "name: fin_dorsal" in text:
        text = flutter(text)
    else:
        print("skip", path)
        continue
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print("calmed", path)
