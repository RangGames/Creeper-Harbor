"""Build fleet badge variants without changing unmarked ship flag models."""

import json
import struct
import sys
import zlib
from pathlib import Path


def white():
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))

    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress((b"\0" + b"\xff" * 64) * 16))
        + chunk(b"IEND", b"")
    )


def generate(out):
    def write(path, data):
        target = out / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(
            data
            if isinstance(data, bytes)
            else (json.dumps(data, separators=(",", ":")) + "\n").encode()
        )

    key = "item/rig/ship/fleet_badge"
    write("textures/" + key + ".png", white())
    write("items/boat/starlight.json", {"model": {"type": "minecraft:model", "model": "minecraft:item/birch_chest_boat"}})

    from rowboat import badge as rowboat_badge
    write("models/item/rig/ship/rowboat/badge.json", rowboat_badge())

    write("models/item/rig/ship/harbor_trawler/badge.json", rowboat_badge(flat=True))

    for ship in ("starlight", "icebreaker", "ocean_explorer"):
        write(f"models/item/rig/ship/{ship}/badge.json", rowboat_badge())
    write("models/item/rig/ship/ocean_explorer/sail_badge.json", sail_badge())
    badge = {
        "type": "minecraft:model",
        "model": "harbor:" + key,
        "tints": [
            {"type": "minecraft:custom_model_data", "index": i, "default": 16777215} for i in range(65)
        ],
    }
    for ship in ("rowboat", "harbor_trawler", "starlight", "icebreaker", "ocean_explorer"):
        for part in (("flag", "sail") if ship == "ocean_explorer" else ("flag",)):
            path = "rig/ship/" + ship + "/" + part
            variant = "sail_badge" if part == "sail" else "badge"
            selected = {**badge, "model": f"harbor:item/rig/ship/{ship}/{variant}"}
            write("items/" + path + ".json", {
                "model": {
                    "type": "minecraft:select",
                    "property": "minecraft:custom_model_data",
                    "index": 0,
                    "cases": [{"when": "fleet_badge", "model": selected}],
                    "fallback": {"type": "minecraft:model", "model": "harbor:item/" + path},
                }
            })


def sail_badge():
    """Triple the badge, then continue the edge colours across both five-pixel margins."""
    parts = []
    for row in range(8):
        for col in range(8):
            left = 0 if col == 0 else 5 + 3 * col
            right = 34 if col == 7 else 8 + 3 * col
            faces = {}
            for side in ("north", "south"):
                index = row * 8 + (7 - col if side == "north" else col)
                faces[side] = dict(texture="#ink", uv=[0, 0, 16, 16], tintindex=index)
            parts.append({
                "from": [round(8+(left-17)/2.5, 4), round(8+(9-3*row)/2.5, 4), 8],
                "to": [round(8+(right-17)/2.5, 4), round(8+(12-3*row)/2.5, 4), 8],
                "faces": faces,
            })
    tex = "harbor:item/rig/ship/fleet_badge"
    return {"textures": {"ink": tex, "particle": tex}, "elements": parts}


if __name__ == "__main__":
    generate(Path(sys.argv[1]))
