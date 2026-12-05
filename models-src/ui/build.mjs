// Builds the menu skin in the pack's pixel-art style: everything is drawn on whole pixels with the
// pack's item palette, written as SVG (one rect per run) and converted to PNG.
// Usage: node build.mjs <svg out dir> <harbor-pack dir>      (npm i @resvg/resvg-js)
import { Resvg } from '@resvg/resvg-js';
import fs from 'node:fs';
import path from 'node:path';

const [svgDir, packDir] = process.argv.slice(2);
if (!svgDir || !packDir) {
    console.error('usage: node build.mjs <svg out dir> <harbor-pack dir>');
    process.exit(1);
}

// Colours taken from the pack's item textures (paper, map, sign, name tag, heart of the sea).
const INK = '#341512'; // item outline brown
const NIGHT = '#1d1720';
const PAPER = '#ffefbf';
const PAPER_HI = '#fff8dc';
const SAND = '#f3d9a6';
const SAND_D = '#e6c690';
const TAN = '#d4ac7f';
const CLAY = '#9e7e73';
const GOLD = '#ffdd99';
const LOWER = '#fbe3b4';
const SEA = '#1a67b5';
const SEA_HI = '#1f99ca';

const r = (x, y, w, h, fill, extra = '') =>
    w > 0 && h > 0 ? `<rect x="${x}" y="${y}" width="${w}" height="${h}" fill="${fill}"${extra}/>` : '';
/** Filled box with n-pixel stepped corners. */
const box = (x, y, w, h, fill, n = 1, extra = '') => {
    let s = '';
    for (let i = 0; i <= n; i++) {
        s += r(x + n - i, y + i, w - 2 * (n - i), i === n ? h - 2 * n : 1, fill, extra);
        if (i < n) s += r(x + n - i, y + h - 1 - i, w - 2 * (n - i), 1, fill, extra);
    }
    return s;
};
/** One-pixel outline of that box. */
const ring = (x, y, w, h, fill, n = 1, extra = '') => {
    let s = r(x + n, y, w - 2 * n, 1, fill, extra) + r(x + n, y + h - 1, w - 2 * n, 1, fill, extra);
    s += r(x, y + n, 1, h - 2 * n, fill, extra) + r(x + w - 1, y + n, 1, h - 2 * n, fill, extra);
    for (let i = 1; i < n; i++) {
        for (const [px, py] of [
            [x + n - i, y + i],
            [x + w - 1 - n + i, y + i],
            [x + n - i, y + h - 1 - i],
            [x + w - 1 - n + i, y + h - 1 - i],
        ]) {
            s += r(px, py, 1, 1, fill, extra);
        }
    }
    return s;
};

const svg = (w, h, body) =>
    `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}" shape-rendering="crispEdges">${body}</svg>\n`;
const png = (text, width) => new Resvg(text, { fitTo: { mode: 'width', value: width } }).render().asPng();
const json = o => JSON.stringify(o, null, 2) + '\n';
function write(file, data) {
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, data);
}

// ---- icons: 16x16 pixel art (the pack's own item art covers real objects) ----
const grid = (rows, palette) => {
    let s = '';
    rows.forEach((row, y) => {
        if (row.length !== 16) throw new Error(`row ${y} is ${row.length} wide: ${row}`);
        let x = 0;
        while (x < 16) {
            const c = row[x];
            let n = 1;
            while (x + n < 16 && row[x + n] === c) n++;
            if (c !== '.') s += r(x, y, n, 1, palette[c]);
            x += n;
        }
    });
    return s;
};
const E = '................';
const ARROW = [
    E,
    '.......oo.......',
    '.......oho......',
    '.......ohgo.....',
    '.ooooooohggo....',
    '.ohhhhhhhgggo...',
    '.oggggggggggso..',
    '.oggggggggggsso.',
    '.oggggggggggso..',
    '.osssssssgsso...',
    '.ooooooossso....',
    '.......osso.....',
    '.......oso......',
    '.......oo.......',
    E,
    E,
];
const mirror = rows => rows.map(row => [...row].reverse().join(''));
const gold = { o: '#400d15', h: '#ffff80', g: '#f7cb58', s: '#d19944' };
const CHECK = [
    E,
    E,
    '.............oo.',
    '............ohho',
    '...........ohhgo',
    '..........ohhgo.',
    '.oo......ohhgo..',
    'ohho....ohhgo...',
    'ohhgo..ohhgo....',
    '.ogggoohhgo.....',
    '..oggghhgo......',
    '...ogggdo.......',
    '....ogdo........',
    '.....oo.........',
    E,
    E,
];
const RING = [
    E,
    E,
    '.....oooooo.....',
    '....oddddddo....',
    '...oddooooggo...',
    '..oddo....oggo..',
    '..odo......ogo..',
    '..odo......ogo..',
    '..odo......ogo..',
    '..odo......oho..',
    '..oggo....ohho..',
    '...oggoooohho...',
    '....ogghhhho....',
    '.....oooooo.....',
    E,
    E,
];
const CHIP = [
    E,
    E,
    '...oooooooooo...',
    '..ollllllllllo..',
    '..olhhmmmmmmmo..',
    '..olhmmmmmmmdo..',
    '..olmmmmmmmmdo..',
    '..olmmmmmmmmdo..',
    '..olmmmmmmmmdo..',
    '..olmmmmmmmmdo..',
    '..olmmmmmmmmdo..',
    '..ommmmmmmmddo..',
    '..oddddddddddo..',
    '...oooooooooo...',
    E,
    E,
];
const ramp = (o, h, l, m, d) => ({ o, h, l, m, d });
const chips = {
    lime: ramp('#06402d', '#e4f28f', '#b6d94c', '#7db538', '#348a22'),
    green: ramp('#032620', '#37dc6e', '#2cab74', '#1e8a55', '#095c37'),
    yellow: ramp('#641a1c', '#ffff80', '#f7cb58', '#e3b04c', '#d19944'),
    red: ramp('#3b0f25', '#f86e19', '#e2452a', '#d43220', '#9d122a'),
    orange: ramp('#641a1c', '#ffcc9e', '#f89a3a', '#f86e19', '#ad5635'),
    magenta: ramp('#3b0f25', '#ffb3e6', '#e879c9', '#c94fae', '#8f2f85'),
    light_blue: ramp('#111942', '#99fff7', '#4ccfcf', '#1f99ca', '#1a67b5'),
    cyan: ramp('#032620', '#4ccfcf', '#2aa5a5', '#167070', '#0d5252'),
    white: ramp('#52342f', '#ffffff', '#ffefbf', '#f5dfb5', '#d4ac7f'),
    light_gray: ramp('#332b34', '#e6ddd0', '#ccbdad', '#b0a394', '#849599'),
    gray: ramp('#1d1720', '#849599', '#675e57', '#5a5350', '#493a3b'),
    black: ramp('#1d1720', '#5f6770', '#493a3b', '#332b34', '#241c26'),
};
const icons = {
    arrow_right: grid(ARROW, gold),
    arrow_left: grid(mirror(ARROW), gold),
    toggle_on: grid(CHECK, { o: '#032620', h: '#37dc6e', g: '#2cab74', d: '#095c37' }),
    toggle_off: grid(RING, { o: '#1d1720', d: '#493a3b', g: '#675e57', h: '#849599' }),
};
for (const [name, palette] of Object.entries(chips)) icons[`chip_${name}`] = grid(CHIP, palette);

for (const [name, body] of Object.entries(icons)) {
    const text = svg(16, 16, body);
    write(path.join(svgDir, 'icons', `${name}.svg`), text);
    write(path.join(packDir, `assets/harbor/textures/item/ui/${name}.png`), png(text, 16));
    write(
        path.join(packDir, `assets/harbor/models/item/ui/${name}.json`),
        json({ parent: 'minecraft:item/generated', textures: { layer0: `harbor:item/ui/${name}` } }));
    write(
        path.join(packDir, `assets/harbor/items/ui/${name}.json`),
        json({ model: { type: 'minecraft:model', model: `harbor:item/ui/${name}` } }));
}
write(path.join(packDir, 'assets/harbor/items/ui/blank.json'), json({ model: { type: 'minecraft:empty' } }));
// Marker: a pack with this model also has the harbor:ui font (menu row bands).
write(path.join(packDir, 'assets/harbor/items/ui/band.json'), json({ model: { type: 'minecraft:empty' } }));

// ---- container panels (vanilla layouts) ----
let clipId = 0;
/** Parchment card; open sides run past the clip so they stay square. */
function card(x, y, w, h, { top = true, bottom = true } = {}) {
    const id = `c${clipId++}`;
    const ext = 8;
    const yy = top ? y : y - ext;
    const hh = h + (top ? 0 : ext) + (bottom ? 0 : ext);
    return {
        id,
        defs:
            `<clipPath id="${id}">${r(x, y, w, h, '#000')}</clipPath>` +
            `<clipPath id="${id}i">${box(x + 1, yy + 1, w - 2, hh - 2, '#000', 1)}</clipPath>`,
        open:
            `<g clip-path="url(#${id})">` +
            box(x, yy, w, hh, INK, 2) +
            box(x + 1, yy + 1, w - 2, hh - 2, PAPER, 1) +
            r(x + 2, yy + 1, w - 4, 1, PAPER_HI) +
            r(x + 1, yy + 2, 1, hh - 4, PAPER_HI),
        // Shade along the right and bottom edges, drawn last
        close: r(x + w - 2, yy + 2, 1, hh - 4, TAN) + r(x + 2, yy + hh - 2, w - 4, 1, TAN) + '</g>',
    };
}
const KINDS = {
    top: [SAND, TAN, SAND_D],
    inv: [PAPER, TAN, SAND],
    hot: [SAND, CLAY, SAND_D],
};
/** Inset slot: the 18x18 cell at (x, y) holds a 16x16 slot. */
const slotBox = (x, y, w, h, kind) => {
    const [fill, edge, shade] = KINDS[kind];
    return (
        box(x, y, w, h, edge, 1) +
        r(x + 1, y + 1, w - 2, h - 2, fill) +
        r(x + 1, y + 1, w - 2, 1, shade) +
        r(x + 1, y + 2, 1, h - 3, shade)
    );
};
const slot = (x, y, kind = 'top') => slotBox(x + 1, y + 1, 16, 16, kind);
const slots = (x, y, cols, rows, kind) => {
    let s = '';
    for (let j = 0; j < rows; j++) for (let i = 0; i < cols; i++) s += slot(x + i * 18, y + j * 18, kind);
    return s;
};
const big = (x, y) => slotBox(x, y, 26, 26, 'hot');
const well = (x, y, w, h) => box(x, y, w, h, CLAY, 1) + r(x + 1, y + 1, w - 2, h - 2, SAND_D) + r(x + 1, y + 1, w - 2, 1, TAN);
const dark = (x, y, w, h) => box(x, y, w, h, NIGHT, 1) + r(x + 1, y + 1, w - 2, h - 2, '#332b34');
/** Header band with the accent bar left of the title. */
const header = (x, y, w, c) =>
    `<g clip-path="url(#${c.id}i)">${r(x, y, w, 16, GOLD)}${r(x + 2, y + 1, w - 4, 1, PAPER_HI)}</g>` +
    r(x + 1, y + 16, w - 2, 1, TAN) +
    r(x + 4, y + 5, 2, 8, SEA) +
    r(x + 4, y + 5, 2, 1, SEA_HI);
/** Player inventory block: tinted background from y0 down, 3 rows + hotbar. */
const playerInv = (x, y0, yEnd, w, rowsY, c) =>
    `<g clip-path="url(#${c.id}i)">${r(x, y0, w, yEnd - y0, LOWER)}</g>` +
    r(x + 1, y0, w - 2, 1, TAN) +
    slots(x + 7, rowsY, 9, 3, 'inv') +
    slots(x + 7, rowsY + 58, 9, 1, 'hot');
const arrowR = (cx, cy, len = 9) => {
    let s = r(cx - len, cy - 1, len * 2 - 4, 2, CLAY);
    for (let i = 0; i < 5; i++) s += r(cx + len - 5 + i, cy - 5 + i, 1, 10 - 2 * i, CLAY);
    return s;
};
const plus = (cx, cy) => r(cx - 4, cy - 1, 8, 2, CLAY) + r(cx - 1, cy - 4, 2, 8, CLAY);

function sheet(parts, w = 256, h = 256) {
    let defs = '';
    let body = '';
    for (const p of parts) {
        defs += p.card.defs;
        body += p.card.open + p.body + p.card.close;
    }
    return svg(w, h, `<defs>${defs}</defs>${body}`);
}

const panels = {};
{
    // generic_54: top = title + 6 rows (cropped by the client per row count), bottom at v=126
    const top = card(0, 0, 176, 125, { bottom: false });
    const bot = card(0, 126, 176, 96, { top: false });
    panels.generic_54 = sheet([
        { card: top, body: header(0, 0, 176, top) + slots(7, 17, 9, 6, 'top') },
        { card: bot, body: playerInv(0, 126, 222, 176, 139, bot) },
    ]);
}
function screen(name, body, { h = 166, invY = 83, head = true, tint = invY - 12 } = {}) {
    const c = card(0, 0, 176, h);
    panels[name] = sheet([
        { card: c, body: (head ? header(0, 0, 176, c) : '') + playerInv(0, tint, h, 176, invY, c) + body },
    ]);
}
screen('shulker_box', slots(7, 17, 9, 3, 'top'));
screen('dispenser', slots(61, 16, 3, 3, 'top'));
screen('hopper', slots(43, 19, 5, 1, 'top'), { h: 133, invY: 50 });
screen(
    'inventory',
    slots(7, 7, 1, 4, 'top') + dark(25, 7, 52, 72) + slot(76, 61) + slots(97, 17, 2, 2, 'top') + slot(153, 27, 'hot') + arrowR(140, 36, 6),
    { head: false, tint: 81 });
screen('crafting_table', slots(29, 16, 3, 3, 'top') + big(119, 30) + arrowR(101, 43));
const flame = [3, 5, 7, 9, 9, 7].map((w, i) => r(63 - (w - 1) / 2, 38 + i * 2, w, 2, TAN)).join('') + r(62, 36, 2, 2, TAN);
const furnace = slot(55, 16) + slot(55, 52) + big(111, 30) + flame + arrowR(91, 42, 11);
for (const n of ['furnace', 'blast_furnace', 'smoker']) screen(n, furnace);
screen('anvil', slot(26, 46) + slot(75, 46) + slot(133, 46) + plus(60, 55) + arrowR(113, 55, 8));
screen('grindstone', slot(48, 18) + slot(48, 39) + slot(128, 33) + arrowR(97, 42, 8));
screen('smithing', slot(7, 47) + slot(25, 47) + slot(43, 47) + slot(97, 47) + arrowR(79, 56, 8));
screen('stonecutter', slot(19, 32) + slot(142, 32, 'hot') + well(51, 13, 66, 57) + well(118, 13, 14, 57));
screen('loom', slot(12, 25) + slot(32, 25) + slot(22, 44) + slot(142, 56, 'hot') + well(59, 12, 58, 58) + well(118, 12, 14, 58));
screen('enchanting_table', slot(14, 46) + slot(34, 46) + r(41, 53, 4, 4, SEA_HI) + r(42, 52, 2, 6, SEA_HI) + r(40, 54, 6, 2, SEA_HI));
screen(
    'brewing_stand',
    r(24, 34, 2, 12, TAN) + r(24, 44, 36, 2, TAN) + r(86, 34, 2, 23, TAN) + r(63, 44, 48, 2, TAN) + r(63, 44, 2, 6, TAN) + r(109, 44, 2, 6, TAN) +
        box(59, 43, 20, 6, CLAY, 1) + r(60, 44, 18, 4, SAND_D) +
        r(101, 17, 2, 22, CLAY) + [0, 1, 2, 3].map(i => r(98 + i, 38 + i, 8 - 2 * i, 1, CLAY)).join('') +
        slot(16, 16) + slot(78, 16) + slot(55, 50, 'hot') + slot(78, 57, 'hot') + slot(101, 50, 'hot'));
screen('cartography_table', slot(14, 14) + slot(14, 51) + slot(144, 38, 'hot') + plus(23, 42) + arrowR(50, 42, 7) + well(66, 12, 68, 68));
screen('crafter', slots(25, 16, 3, 3, 'top') + big(129, 30));
screen('horse', slot(7, 17) + slot(7, 35) + dark(25, 17, 54, 54));
{
    // villager: 276x166 on a 512x256 sheet, player inventory at x=108
    const c = card(0, 0, 276, 166);
    const body =
        header(0, 0, 276, c) +
        well(4, 17, 90, 142) + well(94, 17, 8, 142) +
        slot(135, 36) + slot(161, 36) + slot(219, 36, 'hot') + arrowR(198, 45, 10) +
        r(104, 71, 171, 1, TAN) +
        slots(107, 83, 9, 3, 'inv') + slots(107, 141, 9, 1, 'hot');
    panels.villager = sheet([{ card: c, body }], 512, 256);
}
for (const [name, text] of Object.entries(panels)) {
    write(path.join(svgDir, 'panels', `${name}.svg`), text);
    write(path.join(packDir, `assets/minecraft/textures/gui/container/${name}.png`), png(text, name === 'villager' ? 512 : 256));
}

// ---- sprites: slot highlight, tooltips, buttons, text field, slider ----
const meta = (w, h, border, more = {}) => json({ gui: { scaling: { type: 'nine_slice', width: w, height: h, border, ...more } } });
function sprite(ns, name, w, h, body, border, more) {
    const text = svg(w, h, body);
    write(path.join(svgDir, 'sprites', `${name.replaceAll('/', '_')}.svg`), text);
    const file = path.join(packDir, `assets/${ns}/textures/gui/sprites/${name}.png`);
    write(file, png(text, w));
    if (border !== undefined) write(file + '.mcmeta', meta(w, h, border, more));
}
// 24x24, drawn 4px around the 16px item
sprite('minecraft', 'container/slot_highlight_back', 24, 24, box(4, 4, 16, 16, '#ffffff', 1, ' fill-opacity=".4"'));
sprite('minecraft', 'container/slot_highlight_front', 24, 24, ring(4, 4, 16, 16, '#ffffff', 1, ' fill-opacity=".85"'));
// The client draws both tooltip sprites 9px around the text; the visible box starts 5px in.
const tipBg = box(5, 5, 90, 90, NIGHT, 2, ' fill-opacity=".96"');
const tipFrame = (line, inner) => ring(5, 5, 90, 90, line, 2) + ring(6, 6, 88, 88, inner, 1);
sprite('minecraft', 'tooltip/background', 100, 100, tipBg, 9, { stretch_inner: true });
sprite('minecraft', 'tooltip/frame', 100, 100, tipFrame(CLAY, '#52342f'), 10, { stretch_inner: true });
const grades = {
    common: [CLAY, '#52342f'],
    uncommon: ['#7db538', '#095c37'],
    rare: ['#4ccfcf', SEA],
    epic: ['#c98be8', '#6a3d96'],
    legendary: ['#f7cb58', '#ad5635'],
    mythic: ['#f86e19', '#9d122a'],
};
for (const [g, [line, inner]] of Object.entries(grades)) {
    sprite('harbor', `tooltip/${g}_background`, 100, 100, tipBg, 9, { stretch_inner: true });
    sprite('harbor', `tooltip/${g}_frame`, 100, 100, tipFrame(line, inner), 10, { stretch_inner: true });
}
const btn = (fill, hi, lo, edge, w = 200) =>
    box(0, 0, w, 20, edge, 1) + r(1, 1, w - 2, 18, fill) + r(1, 1, w - 2, 1, hi) + r(1, 17, w - 2, 2, lo);
const wide = { left: 20, top: 4, right: 20, bottom: 4 };
sprite('minecraft', 'widget/button', 200, 20, btn('#7a493a', '#ac7447', '#4c2424', NIGHT), wide);
sprite('minecraft', 'widget/button_highlighted', 200, 20, btn('#be864b', GOLD, '#965c3e', PAPER), wide);
sprite('minecraft', 'widget/button_disabled', 200, 20, btn('#493a3b', '#675e57', '#332b34', NIGHT), wide);
const field = edge => box(0, 0, 200, 20, edge, 1) + r(1, 1, 198, 18, NIGHT);
sprite('minecraft', 'widget/text_field', 200, 20, field(CLAY), 3);
sprite('minecraft', 'widget/text_field_highlighted', 200, 20, field(PAPER), 3);
sprite('minecraft', 'widget/slider', 200, 20, field('#674649'), wide);
sprite('minecraft', 'widget/slider_highlighted', 200, 20, field(PAPER), wide);
sprite('minecraft', 'widget/slider_handle', 8, 20, btn('#be864b', GOLD, '#965c3e', NIGHT, 8), 3);
sprite('minecraft', 'widget/slider_handle_highlighted', 8, 20, btn('#cb9d5e', PAPER, '#ac7447', PAPER, 8), 3);

// ---- menu row band (drawn through the title with the harbor:ui font) ----
{
    let body = r(0, 0, 174, 19, GOLD) + r(0, 0, 174, 1, TAN);
    for (let c = 0; c < 9; c++) body += slotBox(7 + c * 18, 2, 16, 16, 'inv');
    const text = svg(174, 19, body);
    write(path.join(svgDir, 'panels', 'row_band.svg'), text);
    write(path.join(packDir, 'assets/harbor/textures/font/ui_band.png'), png(text, 174));
    const providers = [{ type: 'space', advances: { '': -7, '': -168 } }];
    for (let row = 0; row < 6; row++) {
        // Title text starts at (8, 6) with ascent 7; the band of a row starts at y = 16 + 18 * row.
        providers.push({
            type: 'bitmap',
            file: 'harbor:font/ui_band.png',
            height: 19,
            ascent: -3 - 18 * row,
            chars: [String.fromCharCode(0xe100 + row)],
        });
    }
    write(
        path.join(packDir, 'assets/harbor/font/ui.json'),
        JSON.stringify({ providers }, null, 2).replace(/[-]/g, ch => '\\u' + ch.charCodeAt(0).toString(16)) + '\n');
}

// ---- preview sheets (not part of the pack) ----
{
    const names = Object.keys(icons);
    const cell = 22;
    let body = r(0, 0, names.length * cell + 4, cell + 4, PAPER);
    names.forEach((n, i) => {
        body += `<g transform="translate(${i * cell + 3},3)">${slotBox(0, 0, 18, 18, 'top')}<g transform="translate(1,1)">${icons[n]}</g></g>`;
    });
    const w = names.length * cell + 4;
    write(path.join(svgDir, 'preview_icons.png'), png(svg(w, cell + 4, body), w * 4));
    for (const name of Object.keys(panels)) {
        write(path.join(svgDir, `preview_${name}.png`), png(panels[name], name === 'villager' ? 1536 : 768));
    }
}
console.log(Object.keys(icons).length, 'icons,', Object.keys(panels).length, 'panels');
