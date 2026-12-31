// node tarot.cjs <pack/assets/harbor> with NanumSquare installed.
// Keep the approved 3x motion coordinates, but rasterize the whole menu at GUI scale 2.
// The client samples with nearest-neighbor, so fractional reductions lose text strokes.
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
const rect = (x, y, w, h, c) => {
  C.fillStyle = c;
  C.fillRect(x, y, w, h);
};
function box(x, y, w, h, k, c) {
  rect(x + k, y, w - 2 * k, h, c);
  rect(x, y + k, w, h - 2 * k, c);
}
function stroke(p, col, l = 1) {
  C.beginPath();
  p.forEach(([x, y], i) => (i ? C.lineTo(x, y) : C.moveTo(x, y)));
  C.strokeStyle = col;
  C.lineWidth = l;
  C.stroke();
}
function text(str, x, y, size, c) {
  C.fillStyle = c;
  C.font = "bold " + size + 'px "NanumSquare","Malgun Gothic",sans-serif';
  C.textAlign = "center";
  C.textBaseline = "middle";
  C.fillText(str, x, y);
}
function star(x, y, s, c) {
  C.fillStyle = c;
  C.beginPath();
  for (let i = 0; i < 8; i++) {
    let r = i % 2 ? s * 0.26 : s;
    C.lineTo(
      x + Math.cos((i * pi) / 4) * r,
      y + Math.sin((i * pi) / 4) * r * 1.18,
    );
  }
  C.fill();
}
function gem(x, y, s, c) {
  C.beginPath();
  C.moveTo(x, y - s);
  C.lineTo(x + s, y);
  C.lineTo(x, y + s);
  C.lineTo(x - s, y);
  C.fillStyle = c;
  C.fill();
}
function round(x, y, r, c) {
  C.beginPath();
  C.arc(x, y, r, 0, TAU);
  C.fillStyle = c;
  C.fill();
}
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
// Draw the stationary card at exactly 32 by 48 pixels. Mirror the corner marks
// about integer axes so opposite edges have the same weight.
function restingBack() {
  const b = surface(32, 48),
    g = b.getContext("2d");
  const r = (x, y, w, h, color) => {
    g.fillStyle = color;
    g.fillRect(x, y, w, h);
  };
  const gold = "#ffda83",
    light = "#fff5bf";
  ["#302039", gold, "#15314c", "#58b6af", "#155466"].forEach((color, i) => {
    const cut = i < 2 ? 2 : 1;
    r(i + cut, i, 32 - 2 * (i + cut), 48 - 2 * i, color);
    r(i, i + cut, 32 - 2 * i, 48 - 2 * (i + cut), color);
  });
  for (let j = 0; j < 4; j++) {
    g.save();
    g.translate(j % 2 ? 32 : 0, j > 1 ? 48 : 0);
    g.scale(j % 2 ? -1 : 1, j > 1 ? -1 : 1);
    for (let k = 0; k < 7; k++) {
      r(5 + 2 * k, 21 - 2 * k, 2, 1, "#26808a");
      r(5 + 2 * k, 18 - 2 * k, 2, 1, "#23737d");
    }
    r(4, 4, 6, 1, gold);
    r(4, 4, 1, 6, gold);
    r(6, 6, 2, 2, light);
    r(15, 6, 1, 5, gold);
    r(13, 8, 3, 1, light);
    r(14, 7, 2, 1, gold);
    r(14, 9, 2, 1, gold);
    r(7, 13, 1, 3, "#9bf1d7");
    r(6, 14, 3, 1, "#9bf1d7");
    g.restore();
  }
  g.drawImage(art, 14, 30, 32, 36, 8, 15, 16, 18);
  return b;
}
const art = back(),
  resting = restingBack(),
  clamp = (x) => Math.max(0, Math.min(1, x)),
  sm = (x) => ((x = clamp(x)), x * x * (3 - 2 * x)),
  S = (t, a, b) => sm((t - a) / (b - a)),
  mix = (a, b, x) => a + (b - a) * x;
function board(status) {
  C.clearRect(0, 0, W, H);
  box(0, 14, W, 400, 7, "#56281d");
  box(3, 17, 522, 393, 6, "#d68a49");
  rect(7, 400, 514, 7, "#a0522e");
  box(9, 48, 510, 354, 5, "#743c21");
  box(12, 61, 504, 336, 4, "#fff1bf");
  let g = C.createLinearGradient(0, 60, 0, 397);
  g.addColorStop(0, "#f1cf91");
  g.addColorStop(0.48, "#ffe8b5");
  g.addColorStop(1, "#efd097");
  rect(18, 68, 492, 323, g);
  C.save();
  C.globalAlpha = 0.22;
  for (let i = 0; i < 4; i++) {
    C.save();
    C.translate(i % 2 ? 510 : 18, i > 1 ? 391 : 68);
    C.scale(i % 2 ? -1 : 1, i > 1 ? -1 : 1);
    stroke(
      [
        [7, 62],
        [7, 23],
        [23, 7],
        [100, 7],
      ],
      "#a56029",
      1.6,
    );
    stroke(
      [
        [7, 8],
        [7, 28],
        [28, 28],
        [28, 8],
        [8, 8],
      ],
      "#a56029",
      1.6,
    );
    gem(17.5, 18, 5, "#a56029");
    for (let j = 0; j < 3; j++) gem(36 + 7 * j, 13, 2, "#a56029");
    C.restore();
  }
  for (let y = 0; y < 3; y++)
    for (let x = 37; x < 497; x += 28)
      stroke(
        [
          [x, 369 + y * 6],
          [x + 7, 366 + y * 6],
          [x + 14, 366 + y * 6],
          [x + 21, 369 + y * 6],
          [x + 28, 369 + y * 6],
        ],
        "#ab6332",
        1.2,
      );
  C.restore();
  box(9, 0, 510, 54, 6, "#072630");
  box(12, 3, 504, 46, 4, "#32857c");
  rect(13, 6, 502, 39, "#154b53");
  text("바다의 타로 · " + status, 264, 27, 21, "#fff4cf");
  for (let x of [44, 484]) {
    star(x, 26, 6, "#f5c976");
    gem(x - 10, 26, 1.6, "#85cdc4");
    gem(x + 10, 26, 1.6, "#85cdc4");
  }
}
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
    C.drawImage(resting, -24 / scale, -36 / scale, 48 / scale, 72 / scale);
  } else if (!bend && !lift) C.drawImage(art, -30, -48);
  else {
    const n = 32,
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
      C.transform(1, 0, (ex - xx) / 3, (ey - yy) / 3, xx, yy);
      C.drawImage(art, 0, 3 * k, 60, 3, -30, 0, 60, 3.65);
      C.restore();
    }
  }
  C.restore();
}
function draw(t, variant = 0, background = false) {
  let mode = 2,
    chosen = [],
    hover = -1;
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
  let A = mode === 0,
    deal = S(t, 2.05, 2.78),
    ready = t >= 2.82;
  board(
    ready
      ? chosen.length === 3
        ? "세 장을 골랐어요"
        : "마음이 가는 카드 세 장"
      : "카드를 섞는 중…",
  );
  C.save();
  C.globalAlpha = 1 - deal;
  for (let j = 0; j < 2; j++) {
    C.beginPath();
    C.arc(264, 221, 119 + 6 * j, 0, TAU);
    C.strokeStyle = "#b3733433";
    C.lineWidth = 1.5;
    C.stroke();
  }
  for (let j = 0; j < 32; j++) {
    let a = (TAU * j) / 32;
    gem(
      264 + 122 * Math.cos(a),
      221 + 122 * Math.sin(a),
      j % 4 ? 1.7 : 4,
      "#be804c78",
    );
  }
  for (let j = 0; j < 14; j++) {
    let a = (TAU * j) / 14 + 0.16 * clock,
      r = 145 + 8 * Math.cos(3 * t + j);
    star(
      264 + 1.18 * r * Math.cos(a),
      221 + 0.84 * r * Math.sin(a),
      2 + 3 * (0.5 + 0.5 * Math.sin(5 * clock + j)),
      "#b87536aa",
    );
  }
  C.restore();
  C.save();
  C.globalAlpha = deal;
  let names = ["총운", "오늘의 운", "행운"];
  for (let k = 0; k < 3; k++) {
    let x = 156 + 108 * k;
    box(x - 27, 108, 54, 78, 4.5, "#ae743d");
    box(x - 24, 111, 48, 72, 3, "#ffecbf");
    box(x - 22.5, 112.5, 45, 69, 1.5, "#eec78e");
    star(x, 147, 10, "#ce9551");
    star(x, 147, 4, "#fff3c0");
    text(names[k], x, 88.5, 19.5, "#54301e");
  }
  if (!background) label(0);
  C.restore();
  if (background) return;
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
      a = Math.sin(p * pi),
      target = chosen.indexOf(j);
    let finalX = target >= 0 ? 156 + target * 108 : 102 + j * 54,
      finalY =
        target >= 0 ? 147 : 255 - (j === hover && chosen.length < 3 ? 8 : 0);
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
function label(count) {
  text(
    count === 3
      ? "카드를 펼치고 있어요…"
      : "마음이 가는 카드를 골라 주세요   " + count + " / 3",
    264,
    333,
    21,
    "#54301e",
  );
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
// Return to the left edge after the first three tiles, including bitmap advances.
const providers = [
  { type: "space", advances: { "\ue000": -8, "\ue001": -1, "\ue002": -177 } },
];
for (let state = 0; state < 2; state++) {
  if (state) draw(4.22, 0, true);
  else board("카드를 섞는 중…");
  for (let i = 0; i < 6; i++) {
    const x = (i % 3) * 180,
      y = i < 3 ? 0 : 207,
      id = "font/tarot/" + state + "_" + i + ".png";
    write("textures/" + id, crop(x, y, Math.min(180, W - x), 207));
    providers.push({
      type: "bitmap",
      file: "harbor:" + id,
      height: 69,
      ascent: 18 - y / 3,
      chars: [String.fromCharCode(0xe010 + 16 * state + i)],
    });
  }
}
write("font/tarot.json", { providers });
const entries = [];
function model(x, y, w, h, cy) {
  const n = entries.length,
    id = "item/ui/tarot/" + n;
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
    model(48, 57, 432, 288, 201);
  }
}
C.clearRect(0, 0, W, H);
C.drawImage(resting, 240, 165, 48, 72);
model(240, 165, 48, 72, 201);
for (let count = 0; count <= 3; count++) {
  // Bake antialiased text against the board to avoid item alpha cutout.
  draw(4.22, 0, true);
  label(count);
  model(72, 309, 384, 48, 309);
}
write("items/ui/tarot.json", {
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
