# models-src

Generators and sources for the hand-styled item models in the resource pack.

- `rod/` — fishing rods. `gen/rodgen.py` builds the models and textures, `gen/rod_display.py`
  fits the held position to the vanilla rod sprite, `gen/rod_preview.py` overlays it for checking.
  `gen/rod_cast_frames.py <assets/harbor>` adds the casting pose frames (wind-up, throw) to every rod
  and skin item definition (Fishing presets.yml cast_pose); re-run it after adding a rod.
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
  plugin dir> <out assets/harbor>` builds the sixteen harbor pieces like the ship models: the server
  pack's own textures (planks, logs with end rings, wool, stone, iron, barrel, chest, boat paddle)
  sampled in model coordinates like blocks, grain along each part's long side, with the example
  furniture's build and light from above laid over them (no outlines); rope and net drawn by rule. `eximport.py <example folder> <out assets/harbor>` brings the
  example furniture in as it is (moved to stand on the floor; prints scale, height and yaw for
  furniture.yml). Both separate coplanar faces (0.02 smaller, moved 0.01 in, per level).
  `decorhand.py <out dir> [piece ...] --pack <out assets/harbor>` makes the pieces the user's hand-fixed
  furniture set the rules for (whole units, 64 px textures, the fishing chair's own planks and legs):
  ship wheel, barrel table, dock bench. `bbpreview.py <out.png> <model ...> [--texture]` draws
  models four ways next to a player, with the texture blown up.
  `bbimport.py <model.bbmodel> <out assets/harbor> <id> <width> <depth>` turns a Blockbench free
  model (embedded textures, group rotations, inside-out outline boxes) into furniture of a given
  width in blocks, keeping its proportions; it prints scale, offset_y and height. The output stays
  in the server pack.
- `anim/` — `rig2bbmodel.py` exports every rig (`rigs/fish`, `rigs/boss`) with its part models,
  texture and animations as a Blockbench project into `anim/<fish|boss>/<name>.bbmodel`.
- `chart/` — sea chart pictures (128×128, one per region) from `./gradlew chartImages`
  (harbor-tools `ChartGen`, drawn by World `ChartArt` exactly as the server draws the map). Land and
  depths come from a server survey (`/harbor world chart survey`, pass its `charts/` folder with
  `-PchartSurveys=`); without one the picture is sea only. The same task writes the 16×16 item
  icons `items|models/item|textures/item/tool/{sea_chart,treasure_map}` into `pack/`.
- `pack/assets/harbor/` — the generated output as it is in the server's resource pack
  (`items/rod`, `models/item/{rod,fish}`, `textures/item/{rod,fish}`; ships: see `ship/`).

Run the generators with `python3 <script> <original_dir> <pack assets/harbor dir>`.
- `ui/` — menu skin, in the pack's pixel-art style (whole pixels, colours taken from the pack's
  item textures). `build.mjs <svg out dir> <harbor-pack dir>` (Node, `npm i @resvg/resvg-js`)
  writes everything as SVG here and as PNG into `harbor-common/src/main/resources/harbor-pack`:
  the control icons the pack has no item art for (`icons/*.svg`, 16 px, `harbor:ui/<name>`:
  arrows, on/off marks, colour chips), the container screens (`panels/*.svg`: chest, inventory and
  the vanilla workstation layouts), the slot highlight, the tooltip background and frame (default
  and one per grade, `harbor:<grade>` tooltip styles), the widget buttons, and the row band of the
  `harbor:ui` font. New files go into `index.txt`; Core `gui/UiIcons` maps button materials to the
  icons and draws the bands through the menu title.
  The PNGs in the pack are no longer this script's output: the icons, panels, tooltips, widgets and
  the row band were redrawn by hand in the server pack's UI style (cream panels, tan slot tiles,
  plum tooltips). Running `build.mjs` would put the old skin back; change the PNGs directly instead.
