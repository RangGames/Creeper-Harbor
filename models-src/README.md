# models-src

Generators and sources for the hand-styled item models in the resource pack.

- `rod/` — fishing rods. `gen/rodgen.py` builds the models and textures, `gen/rod_display.py`
  fits the held position to the vanilla rod sprite, `gen/rod_preview.py` overlays it for checking.
  `*.bbmodel` are the Blockbench projects.
- `fish/` — all fish species. `fishnew.py` rebuilds every species from `original/` (the pack's
  fish assets before the rework: models, textures, rigs); `fishspecial.py` rebuilds the rays and
  jellyfish; `style/fishstyle.py` holds the palette ramps and the approved examples.
  Rigs (`rigs/fish`) are kept as they are; only the full models, part models and textures change.
- `ship/` — ship decorations (`content/rigs/ships.yml`). `shipgen.py <pack assets/harbor>` builds
  every bone model (hull, mast, sail, flag) and one texture per ship, and prints the bone pivots and
  part scales the rig file must use; `shippreview.py` assembles a ship for a look in Blockbench.
- `anim/` — `rig2bbmodel.py` exports every rig (`rigs/fish`, `rigs/boss`) with its part models,
  texture and animations as a Blockbench project into `anim/<fish|boss>/<name>.bbmodel`.
- `pack/assets/harbor/` — the generated output as it is in the server's resource pack
  (`items/{rod,rig/ship}`, `models/item/{rod,fish,rig/ship}`, `textures/item/{rod,fish,rig/ship}`).

Run the generators with `python3 <script> <original_dir> <pack assets/harbor dir>`.
