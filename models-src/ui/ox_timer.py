"""Generate the OX clock in the lobby pack. Pass the path to assets/harbor."""
from itertools import groupby
import json
from pathlib import Path
import sys

from marine import png

WIDTH = 114


def layer(x, y, width):
    edge = x in (0, WIDTH - 1)
    if x >= width or (edge and y in (0, 4)):
        return 3  # Match empty.png and keep the oversized bounds stable at every width.
    if y == 1 and not edge:
        return 0
    return 2 if y >= 3 else 1


def strips(width):
    # Slot 39 is centered at (70, 103) in frame6. Its bar begins at (13, 100).
    # The 4x horizontal GUI scale keeps all element coordinates inside model limits.
    for y in range(5):
        for index, run in groupby(range(WIDTH), key=lambda x: layer(x, y, width)):
            xs = list(run)
            yield {
                "from": [8 + (xs[0] - 57) / 4, 10 - y, 8],
                "to": [8 + (xs[-1] + 1 - 57) / 4, 11 - y, 8],
                "shade": False,
                "faces": {"south": {"uv": [0, 0, 16, 16], "texture": "#bar", "tintindex": index}},
            }


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, separators=(",", ":")) + "\n", encoding="utf-8")


def generate(root):
    texture = root / "textures/item/ui/ox_timer.png"
    texture.parent.mkdir(parents=True, exist_ok=True)
    png(texture, [["ffffff"] * 16 for _ in range(16)])
    tints = [
        {"type": "minecraft:custom_model_data", "index": i, "default": color}
        for i, color in enumerate((0xc7e162, 0xa8cf56, 0x8ebc51))
    ]
    tints.append({"type": "minecraft:constant", "value": 0xf3f4e7})
    entries = []
    for width in range(1, WIDTH + 1):
        write(root / f"models/item/ui/ox_timer/{width}.json", {
            "gui_light": "front",
            "display": {"gui": {"scale": [4, 1, 1]}},
            "textures": {"bar": "harbor:item/ui/ox_timer", "particle": "#bar"},
            "elements": list(strips(width)),
        })
        entries.append({"threshold": width, "model": {
            "type": "minecraft:model", "model": f"harbor:item/ui/ox_timer/{width}", "tints": tints,
        }})
    write(root / "items/ui/ox_timer.json", {
        "oversized_in_gui": True,
        "hand_animation_on_swap": False,
        "model": {
            "type": "minecraft:range_dispatch", "property": "minecraft:custom_model_data",
            "index": 0, "fallback": {"type": "minecraft:empty"}, "entries": entries,
        },
    })


if __name__ == "__main__":
    generate(Path(sys.argv[1]))
