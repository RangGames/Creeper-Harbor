// node tarot.cjs <pack/assets/harbor>. InventoryText and SettingsMenu supply type and frame.
// Use the original motion paths in thirds of a GUI pixel. Render onto the native slot grid.
const { createCanvas: surface } = require("@napi-rs/canvas"),
  fs = require("node:fs"),
  path = require("node:path"),
  canvas = surface(352, 276);
const root = process.argv[2];
if (!root) throw Error("Expected path to assets/harbor");
const W = 528,
  H = 414,
  pi = Math.PI,
  TAU = 2 * pi,
  C = canvas.getContext("2d");
const nativeScale = 2 / 3;
C.scale(nativeScale, nativeScale);
// Preserve the original pearl motif while aligning the spread to the slot grid.
function back() {
  let b = surface(60, 96),
    g = b.getContext("2d");
  let r = (x, y, w, h, c) => {
    g.fillStyle = c;
    g.fillRect(x, y, w, h);
  };
  function slab(x, y, w, h, c) {
    r(x + 4, y, w - 8, h, c);
    r(x + 2, y + 2, w - 4, h - 4, c);
    r(x, y + 4, w, h - 8, c);
  }
  slab(0, 0, 60, 96, "#302039");
  slab(2, 2, 56, 92, "#efa658");
  slab(2, 2, 56, 88, "#ffe39a");
  slab(4, 4, 52, 88, "#15314c");
  slab(7, 7, 46, 82, "#58b6af");
  slab(8, 8, 44, 80, "#155466");
  const gold = "#ffda83",
    light = "#fff5bf",
    bright = "#9bf1d7";
  for (let j = 0; j < 4; j++) {
    g.save();
    g.translate(j % 2 ? 60 : 0, j > 1 ? 96 : 0);
    g.scale(j % 2 ? -1 : 1, j > 1 ? -1 : 1);
    r(6, 6, 12, 2, gold);
    r(6, 6, 2, 12, gold);
    r(10, 10, 4, 4, light);
    r(9, 18, 2, 2, gold);
    r(18, 9, 2, 2, gold);
    for (let k = 0; k < 7; k++) {
      r(8 + 3 * k, 44 - 3 * k, 3, 2, "#26808a");
      r(8 + 3 * k, 37 - 3 * k, 3, 2, "#23737d");
    }
    r(12, 28, 2, 6, bright);
    r(10, 30, 6, 2, bright);
    r(20, 22, 2, 2, gold);
    g.restore();
  }
  for (let y of [15, 81]) {
    r(29, y - 5, 2, 10, gold);
    r(27, y - 2, 6, 4, gold);
    r(25, y - 1, 10, 2, light);
  }
  let shell = [
    "......ggg......",
    "...ggglllg gg...".replace(" ", ""),
    "..glllylylllg..",
    ".glyylglylyylg.",
    "glypylgyglypylg",
    "gypgylgyglygpyg",
    "gyppgpyyypgppyg",
    ".gypgpyyypgpyg.",
    "..gypgggggpyg..",
    "...ggglllggg...",
    ".....ypppy.....",
    "....ggyy ygg....".replace(" ", ""),
  ];
  const pal = { g: "#cc8548", l: light, y: "#ffda7a", p: "#ed9879" };
  shell.forEach((line, y) =>
    [...line].forEach((v, x) => {
      if (pal[v]) r(15 + x * 2, 36 + y * 2, 2, 2, pal[v]);
    }),
  );
  r(27, 49, 6, 9, "#6bc8c3");
  r(25, 51, 10, 5, "#97e3db");
  r(27, 50, 6, 6, "#fffbe7");
  r(31, 54, 2, 2, "#b8fff6");
  for (let k = 0; k < 3; k++) {
    r(29 - 2 * k, 31 - 2 * k, 2 + 4 * k, 2, gold);
    r(29 - 2 * k, 63 + 2 * k, 2 + 4 * k, 2, gold);
  }
  return b;
}
function wells(count) {
  const g = C;
  g.save();
  g.resetTransform();
  g.scale(2, 2);
  const r = (x, y, w, h, c) => {
    g.fillStyle = c;
    g.fillRect(x, y, w, h);
  };
  for (let i = 0; i < 3; i++) {
    const x = 52 + i * 36;
    if (i >= count) {
      r(x - 8, 36, 16, 26, "#b07a4b");
      r(x - 9, 37, 18, 24, "#b07a4b");
      r(x - 8, 37, 16, 24, "#ffedbf");
      r(x - 7, 38, 14, 22, "#e8bc83");
      r(x - 1, 46, 2, 6, "#bc8352");
      r(x - 3, 48, 6, 2, "#bc8352");
      r(x - 1, 48, 2, 2, "#fff3ca");
    }
    const j = 80 + i * 8;
    r(j - 2, 121, 5, 1, "#9e6c44");
    r(j, 119, 1, 5, "#9e6c44");
    r(j - 1, 120, 3, 3, i < count ? "#166468" : "#c48e56");
    r(j, 121, 1, 1, i < count ? "#99f6dd" : "#ffe8bc");
  }
  g.restore();
}
function fanCard(art) {
  const b = surface(32, 64),
    g = b.getContext("2d");
  g.imageSmoothingEnabled = true;
  g.imageSmoothingQuality = "high";
  g.drawImage(art, 0, 7, 32, 50);
  return b;
}
const art = back(),
  fan = fanCard(art),
  clamp = (x) => Math.max(0, Math.min(1, x)),
  sm = (x) => ((x = clamp(x)), x * x * (3 - 2 * x)),
  S = (t, a, b) => sm((t - a) / (b - a)),
  mix = (a, b, x) => a + (b - a) * x;
function card({ x, y, z = 0, angle = 0, bend = 0, lift = 0, scale = 1 }) {
  C.save();
  C.translate(x, y - z * 0.74);
  C.rotate(angle);
  C.scale(scale, scale);
  C.imageSmoothingEnabled = true;
  C.shadowColor = "#653b27ab";
  C.shadowBlur = (4 + z * 0.18) * nativeScale;
  C.shadowOffsetY = (3 + z * 0.52) * nativeScale;
  C.shadowOffsetX = (1 + z * 0.14) * nativeScale;
  C.fillStyle = "#70422a60";
  C.fillRect(-28, -44, 56, 88);
  C.shadowColor = "transparent";
  if (scale <= 0.79001) {
    C.drawImage(fan, -24 / scale, -48 / scale, 48 / scale, 96 / scale);
  } else if (!bend && !lift) C.drawImage(art, -30, -48, 60, 96);
  else {
    const n = 24,
      pts = [];
    for (let k = 0; k <= n; k++) {
      let u = k / n,
        ray = (u - 0.5) * bend,
        v = (u - 0.5) * 96 * (1 - 0.12 * Math.abs(lift)),
        h = lift * 36 * u * u;
      pts.push([h + 32 * bend * 4 * u * (1 - u), v + Math.sin(ray) * 4]);
    }
    for (let k = 0; k < n; k++) {
      let [xx, yy] = pts[k],
        [ex, ey] = pts[k + 1];
      C.save();
      C.transform(1, 0, (ex - xx) / 4, (ey - yy) / 4, xx, yy);
      C.drawImage(art, 0, 4 * k, 60, 4, -30, 0, 60, 4.5);
      C.restore();
    }
  }
  C.restore();
}
function draw(t, variant = 0) {
  let mode = 2;
  const combo = mode === 2,
    clock = t,
    mirror = variant % 2 ? -1 : 1,
    flip = (variant >> 1) % 2 ? -1 : 1;
  const cut = combo && clock >= 1.22 && clock < 2.32;
  if (combo) {
    if (clock < 1.22) {
      mode = 1;
      t = 0.065 + clock * 1.592;
    } else if (cut) {
      mode = 0;
      t = 0;
    } else {
      mode = 0;
      t = 0.09 + ((clock - 2.32) * 2.73) / 1.9;
    }
    if (clock >= 4.22) t = 2.82;
  }
  const A = mode === 0;
  C.clearRect(0, 0, W, H);
  const reveal = S(t, 2.05, 2.78);
  if (reveal > 0) {
    C.save();
    C.globalAlpha = reveal;
    wells(0);
    C.restore();
  }
  const cards = [];
  for (let i = 0; i < 7; i++) {
    let side = i % 2 ? 1 : -1,
      idx = Math.floor(i / 2),
      x = 264,
      y = 223,
      z = i * 2.1,
      angle = 0,
      bend = 0,
      lift = 0,
      order = i;
    if (cut) {
      let u = (clock - 1.22) / 1.1,
        g = i < 2 ? 0 : i < 5 ? 1 : 2;
      let spread = S(u, 0, 0.3),
        cross = S(u, 0.23, 0.78),
        gather = S(u, 0.69, 1);
      let d = spread - gather,
        m = g - 1,
        arc = Math.sin(pi * cross);
      x +=
        mirror *
        (m * 125 * d * (1 - 2 * cross) +
          (g === 1 ? 24 : 0) * Math.sin(cross * TAU));
      y += flip * (m * 67 * arc + (g === 1 ? 12 : 0) * d);
      angle =
        mirror *
        (m * 0.28 * d * (1 - 2 * cross) + flip * arc * (m === 0 ? -0.4 : 0.22));
      z += d * (g === 1 ? 0 : 11) + arc * (g === 2 ? 15 : 0);
      order = i;
      if (u > 0.5) {
        order = [5, 6, 2, 3, 4, 0, 1][i];
        z += 2.1 * (order - i) * gather;
      }
    } else if (A) {
      let split = S(t, 0.12, 0.61),
        release = S(t, 0.61 + i * 0.075, 0.79 + i * 0.075),
        merge = S(t, 1.22, 1.68),
        square = S(t, 1.6, 2.01),
        arch = Math.sin(pi * S(t, 1.4, 1.82));
      let turn = split * (1 - square);
      angle = side * (pi / 2 - 0.12 * (1 - release)) * turn;
      x +=
        side * (88 * split - 30 * S(t, 0.52, 0.86) - 23 * release - 35 * merge);
      z +=
        (side == 1 ? 20 : 4) * Math.sin(split * pi) +
        9 * split * (1 - release) +
        arch * 13;
      y += side * (8 * Math.sin(pi * split) + 3 * split * (1 - merge));
      lift = -side * (S(t, 0.32, 0.66) * (1 - release) * 0.82);
      bend = -side * arch * 0.72;
      if (t < 0.51) order = side > 0 ? i + 10 : i;
    } else {
      let open = S(t, 0.1, 0.47),
        close = S(t, 1.58, 1.97),
        k = [2, 2, 2, 1, 1, 0, 0][i],
        start = 0.34 + k * 0.46,
        drop = S(t, start, start + 0.42),
        air = Math.sin(pi * drop);
      x += 74 * open - 148 * drop + 74 * close + air * (i % 2 ? 7 : -5);
      y += 8 * open - 14 * drop - 40 * air + 6 * close;
      angle = 0.14 * open - 0.27 * drop + 0.13 * close + 0.25 * air;
      z += air * 28 + (6 - i) * drop * 3 - (6 - i) * close * 3;
      order = drop > 0 ? 10 + k * 10 + i : i;
      if (close > 0) order = [4, 5, 6, 2, 3, 0, 1][i];
    }
    if (combo && !cut && t < 2.01) {
      let dir = A ? flip : mirror;
      x = 264 + (x - 264) * dir;
      angle *= dir;
      bend *= dir;
      lift *= dir;
    }
    let j = A ? i : [4, 5, 6, 2, 3, 0, 1][i];
    if (combo && mirror < 0) j = 6 - j;
    let step = combo ? 6 - i : 6 - j,
      p = S(t, 2.02 + 0.053 * step, 2.46 + 0.053 * step),
      a = Math.sin(p * pi);
    const finalX = 102 + j * 54,
      finalY = 255;
    x = mix(x, finalX, p);
    y = mix(y, finalY, p) - (combo ? 40 : 14) * a;
    z = mix(z, 0, p) + 7 * a;
    angle += a * (j - 3) * (combo ? 0.163 : 0.095);
    if (t > 2.01) order = p > 0 && p < 1 ? i + 10 : i;
    cards.push({
      x,
      y,
      z,
      angle,
      bend,
      lift,
      scale: mix(1.13, 0.79, p),
      order,
    });
  }
  cards.sort((a, b) => a.order - b.order).forEach(card);
}
function write(file, data) {
  const dest = path.join(root, file);
  fs.mkdirSync(path.dirname(dest), { recursive: true });
  fs.writeFileSync(
    dest,
    Buffer.isBuffer(data) ? data : JSON.stringify(data) + "\n",
  );
}
function crop(x, y, w, h) {
  const [left, top, width, height] = [x, y, w, h].map((v) => v * nativeScale);
  if (![left, top, width, height].every(Number.isInteger))
    throw Error("Fractional tarot crop");
  const tile = surface(width, height);
  tile
    .getContext("2d")
    .drawImage(canvas, left, top, width, height, 0, 0, width, height);
  return tile.toBuffer("image/png");
}
const entries = [];
function model(x, y, w, h, cy) {
  const n = entries.length,
    id = "item/ui/tarot_table/" + n;
  write("textures/" + id + ".png", crop(x, y, w, h));
  const bottom = 8 + (cy - y - h) / 12,
    top = 8 + (cy - y) / 12;
  write("models/" + id + ".json", {
    gui_light: "front",
    display: { gui: { scale: [4, 4, 1] } },
    textures: { card: "harbor:" + id, particle: "#card" },
    elements: [
      {
        from: [8 - w / 24, bottom, 8],
        to: [8 + w / 24, top, 8],
        shade: false,
        faces: { south: { uv: [0, 0, 16, 16], texture: "#card" } },
      },
    ],
  });
  entries.push({
    threshold: n,
    model: { type: "minecraft:model", model: "harbor:" + id },
  });
}
// Two full banks and only the two additional cuts in which both directions matter.
for (let v = 0; v < 4; v++) {
  for (let tick = v < 2 ? 0 : 25; tick < (v < 2 ? 85 : 47); tick++) {
    draw(tick / 20, v === 1 && tick >= 47 && tick < 74 ? 3 : v);
    model(48, 90, 432, 288, 201);
  }
}
C.clearRect(0, 0, W, H);
C.drawImage(fan, 240, 153, 48, 96);
model(240, 153, 48, 96, 201);
for (let count = 0; count <= 3; count++) {
  C.clearRect(0, 0, W, H);
  wells(count);
  model(120, 96, 288, 288, 309);
}
write("items/ui/tarot_table.json", {
  oversized_in_gui: true,
  hand_animation_on_swap: false,
  model: {
    type: "minecraft:range_dispatch",
    property: "minecraft:custom_model_data",
    index: 0,
    fallback: { type: "minecraft:empty" },
    entries,
  },
});
