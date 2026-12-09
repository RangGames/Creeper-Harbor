"""Casting pose frames for every Harbor rod (Fishing presets.yml cast_pose).

For each rod item definition (items/rod/*.json, items/cosmetic/rod/*.json) this writes two
frame models next to the rod's models and wraps the item definition:

- <model>_pose_back  (parent: the uncast model)  rod wound back over the shoulder
- <model>_pose_throw (parent: the cast model)     rod thrown forward, tip low

Only the hand slots change: each is the rod's own slot turned around the hand anchor (the
point the slot's translation is measured from), so the grip stays in the fist.

Item definition:
  select custom_model_data string 0     cast_back / cast_throw  (what other players are sent)
  fallback range_dispatch cooldown      >= 0.6 back, > 0 throw   (the caster's own view)
  fallback the rod's own cast / uncast condition

Running it again rebuilds from the inner condition, so it can be re-run after changing ANGLES.

Usage: python3 rod_cast_frames.py <pack assets/harbor dir>...
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import rod_display as rd  # noqa: E402

# Extra X rotation per hand slot (degrees). In first person +X turns the tip toward the
# camera (back), in third person -X turns it back over the shoulder.
ANGLES = {
    "back": {"firstperson": 40.0, "thirdperson": -45.0},
    "throw": {"firstperson": -35.0, "thirdperson": 40.0},
}
HAND_SLOTS = ("firstperson_righthand", "firstperson_lefthand",
              "thirdperson_righthand", "thirdperson_lefthand")
BACK_THRESHOLD = 0.6
THROW_THRESHOLD = 0.01


def model_path(assets, model_id):
    ns, path = model_id.split(":", 1)
    assert ns == "harbor", model_id
    return os.path.join(assets, "models", path + ".json")


def turned(slot, delta):
    """The slot turned by delta degrees about X around the hand anchor."""
    m = rd.rx(delta)
    rot = rd.euler_xyz(rd.mat_mul(m, rd.xyz(slot["rotation"])))
    t = [round(v, 3) for v in rd.mat_vec(m, slot["translation"])]
    return {"rotation": rot, "translation": t, "scale": slot["scale"]}


def frame_model(assets, parent_id, frame):
    with open(model_path(assets, parent_id)) as fp:
        parent = json.load(fp)
    display = {}
    for name in HAND_SLOTS:
        delta = ANGLES[frame][name.split("_")[0]]
        display[name] = turned(parent["display"][name], delta)
    frame_id = parent_id + "_pose_" + frame
    with open(model_path(assets, frame_id), "w") as fp:
        json.dump({"parent": parent_id, "display": display}, fp, indent=2)
    return {"type": "minecraft:model", "model": frame_id}


def inner(model):
    """The rod's own cast / uncast condition, also when already wrapped."""
    while model.get("type") != "minecraft:condition":
        model = model["fallback"]
    return model


def wrap(assets, path):
    with open(path) as fp:
        item = json.load(fp)
    cond = inner(item["model"])
    uncast = cond["on_false"]["model"]
    cast = cond["on_true"]["model"]
    back = frame_model(assets, uncast, "back")
    throw = frame_model(assets, cast, "throw")
    item["model"] = {
        "type": "minecraft:select",
        "property": "minecraft:custom_model_data",
        "index": 0,
        "cases": [
            {"when": "cast_back", "model": back},
            {"when": "cast_throw", "model": throw},
        ],
        "fallback": {
            "type": "minecraft:range_dispatch",
            "property": "minecraft:cooldown",
            "entries": [
                {"threshold": THROW_THRESHOLD, "model": throw},
                {"threshold": BACK_THRESHOLD, "model": back},
            ],
            "fallback": cond,
        },
    }
    with open(path, "w") as fp:
        json.dump(item, fp, indent=2)
    print(path)


if __name__ == "__main__":
    for assets in sys.argv[1:]:
        for sub in ("items/rod", "items/cosmetic/rod"):
            d = os.path.join(assets, sub)
            for name in sorted(os.listdir(d)):
                if name.endswith(".json"):
                    wrap(assets, os.path.join(d, name))
