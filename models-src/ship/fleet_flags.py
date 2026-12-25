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
    parts = []

    from rowboat import badge as rowboat_badge
    write("models/item/rig/ship/rowboat/badge.json", rowboat_badge())

    write("models/item/rig/ship/harbor_trawler/badge.json", rowboat_badge(flat=True))

    # 12 x 7 cloth on the 2.5-scale flag bone. Keep the square 8 x 8 grid intact.
    def patch(side, x, y, width, height, index):
        z = 8.5 + (x if side == "west" else 6 - x - width)
        parts.append(
            {
                "from": [8.25, 8 - y - height, z],
                "to": [8.25, 8 - y, z + width],
                "faces": {side: {"texture": "#cloth", "uv": [0, 0, 16, 16], "tintindex": index}},
            }
        )

    for side in ("west", "east"):
        for edge in (0, 4.75):
            patch(side, edge, 0, 1.25, 3.5, 64)
        for i in range(64):
            patch(side, 1.25 + (i % 8) * 0.4375, (i // 8) * 0.4375, 0.4375, 0.4375, i)
    write(
        "models/" + key + ".json",
        {"textures": {"cloth": "harbor:" + key, "particle": "#cloth"}, "elements": parts},
    )
    badge = {
        "type": "minecraft:model",
        "model": "harbor:" + key,
        "tints": [
            {"type": "minecraft:custom_model_data", "index": i, "default": 16777215} for i in range(65)
        ],
    }
    for ship in ("rowboat", "harbor_trawler", "icebreaker", "ocean_explorer"):
        path = "rig/ship/" + ship + "/flag"
        selected = badge
        if ship in ("rowboat", "harbor_trawler"):
            selected = {**badge, "model": f"harbor:item/rig/ship/{ship}/badge"}
        write(
            "items/" + path + ".json",
            {
                "model": {
                    "type": "minecraft:select",
                    "property": "minecraft:custom_model_data",
                    "index": 0,
                    "cases": [{"when": "fleet_badge", "model": selected}],
                    "fallback": {"type": "minecraft:model", "model": "harbor:item/" + path},
                }
            },
        )


if __name__ == "__main__":
    generate(Path(sys.argv[1]))
