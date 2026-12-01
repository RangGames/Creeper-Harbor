# models-src

Generators and sources for the hand-styled item models in the resource pack.

- `rod/` — fishing rods. `gen/rodgen.py` builds the models and textures, `gen/rod_display.py`
  fits the held position to the vanilla rod sprite, `gen/rod_preview.py` overlays it for checking.
  `*.bbmodel` are the Blockbench projects.
- `fish/` — all fish species. `fishnew.py` rebuilds every species from `original/` (the pack's
  fish assets before the rework: models, textures, rigs); `fishspecial.py` rebuilds the rays and
  jellyfish; `style/fishstyle.py` holds the palette ramps and the approved examples.
  Rigs (`rigs/fish`) are kept as they are; only the full models, part models and textures change.
- `ship/` — ship decorations (`content/rigs/ships.yml`). `boatgen.py <server Harbor plugin dir>
  <out assets/harbor>` builds every bone model (hull, mast, sail, flag) and one texture per ship on
  the vanilla boat as the server's resource pack draws it (its boat, chest boat and block textures,
  read from `<Harbor dir>/pack/`), and prints the bone pivots and part scales the rig file must use.
  Those textures are third-party art, so the ship output is not kept here: run the generator into
  the server pack. `shipgen.py` (the earlier painted hulls) still provides the atlas, part and rig
  helpers.
- `decor/` — furniture (`content/furniture/furniture.yml`, `harbor:decor/<id>`). `decorgen.py <server Harbor
  plugin dir> <out assets/harbor>` builds every piece split into its real parts and paints each face
  by rule in the style of the hand-made example furniture (outline, top highlight, darker lower
  third, wood boards and grain, metal rivets, crate frames), with five-tone color ramps measured from
  the server pack's textures; one texture pixel per model unit. Elements whose faces share a plane
  with a larger one shrink by 0.01 per level so no faces fight. The output stays in the server pack.
- `anim/` — `rig2bbmodel.py` exports every rig (`rigs/fish`, `rigs/boss`) with its part models,
  texture and animations as a Blockbench project into `anim/<fish|boss>/<name>.bbmodel`.
- `pack/assets/harbor/` — the generated output as it is in the server's resource pack
  (`items/rod`, `models/item/{rod,fish}`, `textures/item/{rod,fish}`; ships: see `ship/`).

Run the generators with `python3 <script> <original_dir> <pack assets/harbor dir>`.
