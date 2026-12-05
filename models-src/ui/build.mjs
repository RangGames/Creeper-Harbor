// Builds the GUI skin: icons (SVG -> 32px PNG), container panels and slot highlights.
// Usage: node build.mjs <svg out dir> <harbor-pack dir>
import { Resvg } from '@resvg/resvg-js';
import fs from 'node:fs';
import path from 'node:path';

const [svgDir, packDir] = process.argv.slice(2);
if (!svgDir || !packDir) {
    console.error('usage: node build.mjs <svg out dir> <harbor-pack dir>');
    process.exit(1);
}

const O = '#2B3654'; // outline navy
const SKY = '#4AA3F5';
const SKY_D = '#2F7FD6';
const MINT = '#3CCB8E';
const CORAL = '#F26D6D';
const YEL = '#FFC940';
const YEL_D = '#E39B12';
const WOOD = '#D2955A';
const WOOD_D = '#A86B36';
const GRAY = '#C5CDD9';
const WHITE = '#FFFFFF';
const S = `stroke="${O}" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"`;

const chevron = d =>
    `<circle cx="16" cy="16" r="12.5" fill="${WHITE}" ${S}/>` +
    `<circle cx="16" cy="16" r="9.5" fill="#EAF3FE"/>` +
    `<path d="${d}" fill="none" stroke="${SKY_D}" stroke-width="3.6" stroke-linecap="round" stroke-linejoin="round"/>`;

const badge = (fill, shade, mark) =>
    `<circle cx="16" cy="16" r="12.5" fill="${fill}" ${S}/>` +
    `<path d="M6.5 19a10 10 0 0 0 19 0a10 10 0 0 1-19 0z" fill="${shade}" opacity=".55"/>` +
    `<path d="M9 11.5a8.5 8.5 0 0 1 7-4" fill="none" stroke="#fff" stroke-width="1.8" stroke-linecap="round" opacity=".7"/>` +
    mark;

const mark = d =>
    `<path d="${d}" fill="none" stroke="#fff" stroke-width="3.6" stroke-linecap="round" stroke-linejoin="round"/>`;

const chip = (fill, shade, extra = '') =>
    `<rect x="5" y="5" width="22" height="22" rx="6" fill="${fill}" ${S}/>` +
    `<path d="M6.2 19v2a5 5 0 0 0 5 5h9.6a5 5 0 0 0 5-5v-2a5 5 0 0 1-5 5h-9.6a5 5 0 0 1-5-5z" fill="${shade}"/>` +
    `<path d="M9.5 12v-1.2a2.3 2.3 0 0 1 2.3-2.3h3" fill="none" stroke="#fff" stroke-width="1.6" stroke-linecap="round" opacity=".75"/>` +
    extra;

const gem = (light, mid, dark) =>
    `<path d="M10 5h12l6 7-12 15L4 12z" fill="${mid}" ${S}/>` +
    `<path d="M10 5l-6 7h8z" fill="${light}"/><path d="M22 5l6 7h-8z" fill="${dark}"/>` +
    `<path d="M12 12h8l-4 15z" fill="${light}" opacity=".55"/>` +
    `<path d="M4 12h24M10 5l2 7 4 15 4-15 2-7" fill="none" stroke="${O}" stroke-width="1.2" stroke-linejoin="round" opacity=".55"/>` +
    `<path d="M10 5h12l6 7-12 15L4 12z" fill="none" ${S}/>`;

const coin = (cx, cy, r) =>
    `<circle cx="${cx}" cy="${cy}" r="${r}" fill="${YEL}" ${S}/>` +
    `<circle cx="${cx}" cy="${cy}" r="${r - 3.2}" fill="#FFDD73" stroke="${YEL_D}" stroke-width="1.4"/>`;

const bookBody = (cover, dark) =>
    `<path d="M7 6.5a2.5 2.5 0 0 1 2.5-2.5H25v20H9.5A2.5 2.5 0 0 0 7 26.5z" fill="${cover}" ${S}/>` +
    `<path d="M7 26.5A2.5 2.5 0 0 1 9.5 24H25v4H9.5A2.5 2.5 0 0 1 7 26.5z" fill="#fff" ${S}/>` +
    `<path d="M8 6.5v17.6a3.4 3.4 0 0 1 3-1.1V5H9.5A1.5 1.5 0 0 0 8 6.5z" fill="${dark}"/>`;

const mapBody =
    `<path d="M4 8l8-3 8 3 8-3v19l-8 3-8-3-8 3z" fill="#FFF3D0" ${S}/>` +
    `<path d="M12 5v19l8 3V8z" fill="#F6E2AC"/>` +
    `<path d="M12 5v19M20 8v19" fill="none" stroke="${O}" stroke-width="1.2" opacity=".5"/>`;

const page =
    `<path d="M8 4h11l6 6v18H8z" fill="#fff" ${S}/><path d="M19 4v6h6z" fill="#CFE3FA" ${S}/>`;

const star = (cx, cy, r, fill) => {
    const p = [];
    for (let i = 0; i < 10; i++) {
        const a = (Math.PI / 5) * i - Math.PI / 2;
        const rr = i % 2 ? r * 0.46 : r;
        p.push(`${(cx + Math.cos(a) * rr).toFixed(2)} ${(cy + Math.sin(a) * rr).toFixed(2)}`);
    }
    return `<path d="M${p.join('L')}z" fill="${fill}" ${S}/>`;
};

const spark = (cx, cy, r, fill) =>
    `<path d="M${cx} ${cy - r}Q${cx} ${cy} ${cx + r} ${cy}Q${cx} ${cy} ${cx} ${cy + r}Q${cx} ${cy} ${cx - r} ${cy}Q${cx} ${cy} ${cx} ${cy - r}z" fill="${fill}" stroke="${O}" stroke-width="1.6" stroke-linejoin="round"/>`;

const icons = {
    arrow_left: chevron('M18.5 9.5L12 16l6.5 6.5'),
    arrow_right: chevron('M13.5 9.5L20 16l-6.5 6.5'),
    close: badge(CORAL, '#D94F4F', mark('M11.5 11.5l9 9M20.5 11.5l-9 9')),
    toggle_on: badge(MINT, '#27A871', mark('M10.5 16.5l4 4 7.5-8.5')),
    toggle_off:
        `<circle cx="16" cy="16" r="12.5" fill="#E3E8EF" ${S}/>` +
        `<path d="M6.5 19a10 10 0 0 0 19 0a10 10 0 0 1-19 0z" fill="${GRAY}"/>` +
        `<path d="M11.5 16h9" fill="none" stroke="#8D99AB" stroke-width="3.4" stroke-linecap="round"/>`,
    minus: badge(CORAL, '#D94F4F', mark('M10.5 16h11')),
    paper:
        page +
        `<path d="M12 15h9M12 19h9M12 23h6" fill="none" stroke="${SKY}" stroke-width="2" stroke-linecap="round"/>`,
    door:
        `<path d="M5 28h22" fill="none" ${S}/>` +
        `<rect x="9" y="4" width="14" height="24" rx="2" fill="${WOOD}" ${S}/>` +
        `<rect x="12" y="7.5" width="8" height="7" rx="1" fill="#E5B27C"/>` +
        `<rect x="12" y="17.5" width="8" height="7" rx="1" fill="${WOOD_D}" opacity=".55"/>` +
        `<circle cx="20.3" cy="16.2" r="1.5" fill="${YEL}" stroke="${O}" stroke-width="1"/>`,
    filter:
        `<path d="M4.5 6h23l-8.5 10.5V25l-6 3V16.5z" fill="${SKY}" ${S}/>` +
        `<path d="M7.5 7.5h17l-2.4 3H9.9z" fill="#BFE0FF"/>`,
    chest:
        `<path d="M4 14a5 5 0 0 1 5-5h14a5 5 0 0 1 5 5v11a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z" fill="${WOOD}" ${S}/>` +
        `<path d="M5 15.5h22V25a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1z" fill="${WOOD_D}" opacity=".5"/>` +
        `<path d="M4 15.5h24" fill="none" ${S}/>` +
        `<path d="M9.5 10v16M22.5 10v16" fill="none" stroke="${O}" stroke-width="1.4" opacity=".45"/>` +
        `<rect x="13.5" y="13" width="5" height="6" rx="1.4" fill="${YEL}" ${S}/>`,
    book: bookBody(SKY, SKY_D) + `<rect x="13.5" y="9" width="8" height="5" rx="1.2" fill="#fff"/>`,
    enchanted_book: bookBody('#9B7BEA', '#7355C7') + star(17.5, 14, 5.2, YEL),
    writable_book:
        page +
        `<path d="M12 15h6M12 19h4" fill="none" stroke="${SKY}" stroke-width="2" stroke-linecap="round"/>` +
        `<path d="M15.5 27.5l1.2-4.6L26.5 13l3.5 3.5-9.8 9.8z" fill="${YEL}" ${S}/>` +
        `<path d="M15.5 27.5l1.2-4.6 3.5 3.4z" fill="#FFE9C2" ${S}/>`,
    map: mapBody,
    filled_map:
        mapBody +
        `<path d="M8 20q3-6 6-3t4-3" fill="none" stroke="${SKY_D}" stroke-width="1.8" stroke-linecap="round" stroke-dasharray="2.2 2.6"/>` +
        `<path d="M21.5 11.5l4 4M25.5 11.5l-4 4" fill="none" stroke="${CORAL}" stroke-width="2.4" stroke-linecap="round"/>`,
    name_tag:
        `<path d="M4 16l7.5-8H26a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H11.5z" fill="#FFE08A" ${S}/>` +
        `<path d="M11.5 22h15.4v1H11z" fill="${YEL_D}" opacity=".55"/>` +
        `<circle cx="11.5" cy="16" r="2" fill="#fff" stroke="${O}" stroke-width="1.6"/>` +
        `<path d="M16.5 13.5h7M16.5 18.5h5" fill="none" stroke="${WOOD_D}" stroke-width="2" stroke-linecap="round"/>`,
    gold:
        coin(16, 16, 12.5) +
        `<path d="M19.4 13.2a4.2 4.2 0 1 0 .9 4.6h-3.6" fill="none" stroke="${YEL_D}" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/>`,
    gold_small: coin(11.5, 19, 7.5) + coin(21, 12.5, 7.5),
    gold_stack:
        [22, 17, 12]
            .map(
                y =>
                    `<path d="M5 ${y}v4c0 2.5 4.9 4.5 11 4.5s11-2 11-4.5v-4z" fill="${YEL_D}" ${S}/>` +
                    `<ellipse cx="16" cy="${y}" rx="11" ry="4.5" fill="${YEL}" ${S}/>`)
            .join('') + `<ellipse cx="16" cy="12" rx="7" ry="2.3" fill="#FFDD73"/>`,
    rod:
        `<path d="M6 27L25 5" fill="none" stroke="${O}" stroke-width="5" stroke-linecap="round"/>` +
        `<path d="M6 27L25 5" fill="none" stroke="${WOOD}" stroke-width="2.4" stroke-linecap="round"/>` +
        `<path d="M6 27l5-5.8" fill="none" stroke="${SKY}" stroke-width="2.6" stroke-linecap="round"/>` +
        `<path d="M25 5v13" fill="none" stroke="${O}" stroke-width="1.4"/>` +
        `<circle cx="25" cy="21.5" r="3.6" fill="#fff" ${S}/>` +
        `<path d="M21.6 21.5a3.4 3.4 0 0 1 6.8 0z" fill="${CORAL}"/>` +
        `<circle cx="25" cy="21.5" r="3.6" fill="none" ${S}/>` +
        `<circle cx="13" cy="21.5" r="3" fill="${GRAY}" ${S}/>`,
    compass:
        `<circle cx="16" cy="16" r="12.5" fill="#fff" ${S}/>` +
        `<circle cx="16" cy="16" r="9.3" fill="#EAF3FE"/>` +
        `<path d="M21.5 10.5l-3.4 7.6-4.2-4.2z" fill="${CORAL}" stroke="${O}" stroke-width="1.2" stroke-linejoin="round"/>` +
        `<path d="M10.5 21.5l3.4-7.6 4.2 4.2z" fill="${GRAY}" stroke="${O}" stroke-width="1.2" stroke-linejoin="round"/>` +
        `<circle cx="16" cy="16" r="1.5" fill="${O}"/>`,
    clock:
        `<circle cx="16" cy="16" r="12.5" fill="#fff" ${S}/>` +
        `<circle cx="16" cy="16" r="9.3" fill="#FFF3D0"/>` +
        `<path d="M16 9.5V16l4.5 3" fill="none" stroke="${O}" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/>` +
        `<circle cx="16" cy="16" r="1.4" fill="${CORAL}"/>`,
    sea_heart:
        `<path d="M16 3.5C12 9 6.5 14.6 6.5 19.5a9.5 9.5 0 0 0 19 0C25.5 14.6 20 9 16 3.5z" fill="${SKY}" ${S}/>` +
        `<path d="M8 21a8 8 0 0 0 16 0a8.6 8.6 0 0 1-16 0z" fill="${SKY_D}" opacity=".7"/>` +
        `<path d="M11 18.5c0-2.5 1.6-4.8 3.4-7" fill="none" stroke="#fff" stroke-width="2" stroke-linecap="round" opacity=".85"/>`,
    search:
        `<path d="M19.5 19.5L27 27" fill="none" stroke="${O}" stroke-width="6" stroke-linecap="round"/>` +
        `<path d="M20.5 20.5L27 27" fill="none" stroke="${WOOD}" stroke-width="2.6" stroke-linecap="round"/>` +
        `<circle cx="13.5" cy="13.5" r="8.5" fill="#DDF0FF" stroke="${O}" stroke-width="2.4"/>` +
        `<path d="M9 13a4.5 4.5 0 0 1 4-4" fill="none" stroke="#fff" stroke-width="2" stroke-linecap="round"/>`,
    star: star(16, 16.8, 12.5, YEL) + `<path d="M12.2 13.2l2-1.2" fill="none" stroke="#fff" stroke-width="1.8" stroke-linecap="round" opacity=".8"/>`,
    fish:
        `<path d="M21.5 16l6.5-6v12z" fill="${SKY_D}" ${S}/>` +
        `<path d="M14 9.5l4-4 2 5z" fill="${SKY_D}" ${S}/>` +
        `<ellipse cx="13.5" cy="16" rx="10" ry="7" fill="${SKY}" ${S}/>` +
        `<path d="M4.5 18.5a10 6.5 0 0 0 18 0a12 7 0 0 1-18 0z" fill="#BFE0FF"/>` +
        `<circle cx="9" cy="14.3" r="1.7" fill="${O}"/>` +
        `<path d="M14.5 13.5q2 2.5 0 5" fill="none" stroke="${O}" stroke-width="1.4" stroke-linecap="round" opacity=".6"/>`,
    feather:
        `<path d="M6 26C7 14 13 5 26 5c0 12-8 19-17 19z" fill="#fff" ${S}/>` +
        `<path d="M9 24c9 0 16-6 17-17-2 9-8 14.5-17 17z" fill="#CFE3FA"/>` +
        `<path d="M5 28L21 10M12 18.5h5M10.5 14.5l1 5" fill="none" stroke="${O}" stroke-width="1.6" stroke-linecap="round"/>`,
    emerald: gem('#A4F0C6', MINT, '#27A871'),
    diamond: gem('#C9F3FF', '#5CD2F0', '#2FA5CC'),
    amethyst: gem('#E2D4FF', '#A98BF0', '#7C5DD1'),
    sparkle: spark(13, 17, 9.5, YEL) + spark(23.5, 8.5, 5, '#FFE08A') + spark(24, 24, 3.6, '#FFE08A'),
    bottle:
        `<path d="M12.5 4h7v6.5l5.6 9.3A5 5 0 0 1 20.8 27.5h-9.6a5 5 0 0 1-4.3-7.7l5.6-9.3z" fill="#E9F6FF" ${S}/>` +
        `<path d="M9.6 17.5h12.8l2 3.2a3.6 3.6 0 0 1-3 5.5h-10.8a3.6 3.6 0 0 1-3-5.5z" fill="${MINT}"/>` +
        `<circle cx="14" cy="22" r="1.3" fill="#fff" opacity=".8"/><circle cx="18.5" cy="20" r=".9" fill="#fff" opacity=".8"/>` +
        `<rect x="11" y="3" width="10" height="3.4" rx="1.4" fill="${WOOD}" ${S}/>`,
    eye:
        `<path d="M3 16c3.5-6 8-9 13-9s9.5 3 13 9c-3.5 6-8 9-13 9s-9.5-3-13-9z" fill="#fff" ${S}/>` +
        `<circle cx="16" cy="16" r="5.8" fill="${MINT}" ${S}/>` +
        `<circle cx="16" cy="16" r="2.5" fill="${O}"/><circle cx="14" cy="14" r="1.3" fill="#fff"/>`,
    bell:
        `<path d="M16 5c-5 0-7.5 3.6-7.5 8.5v4.5L5.5 22.5h21L23.5 18v-4.500C23.5 8.600 21 5 16 5z" fill="${YEL}" ${S}/>` +
        `<path d="M7.500 20.500h17l1.300 2H6.200z" fill="${YEL_D}"/>` +
        `<path d="M13 23a3 3 0 0 0 6 0" fill="${WOOD}" ${S}/>` +
        `<path d="M16 3v2" fill="none" ${S}/>` +
        `<path d="M11.500 13c0-2.500 1-4.200 2.800-5" fill="none" stroke="#fff" stroke-width="1.800" stroke-linecap="round" opacity=".8"/>`,
    sign:
        `<path d="M16 17v11" fill="none" stroke="${O}" stroke-width="5.500" stroke-linecap="round"/>` +
        `<path d="M16 17v11" fill="none" stroke="${WOOD_D}" stroke-width="2.600" stroke-linecap="round"/>` +
        `<rect x="4" y="5" width="24" height="14" rx="2.500" fill="${WOOD}" ${S}/>` +
        `<path d="M5.500 15.500h21V17a1 1 0 0 1-1 1h-19a1 1 0 0 1-1-1z" fill="${WOOD_D}" opacity=".5"/>` +
        `<path d="M9 10h14M9 14h9" fill="none" stroke="#fff" stroke-width="2" stroke-linecap="round" opacity=".9"/>`,
    lily:
        `<path d="M16 16L27 9.500A12.500 12.500 0 1 0 28.500 16z" fill="${MINT}" ${S}/>` +
        `<path d="M16 16L6 12M16 16l-6 9M16 16l6 9" fill="none" stroke="#27A871" stroke-width="1.600" stroke-linecap="round"/>`,
    shell:
        `<path d="M16 27C8 27 4 21 4 15S9 5 16 5s12 4 12 10c0 4-3 7-7 7s-6-2.500-6-5.500 2-4.500 4.500-4.500" fill="#FFE4D1" ${S}/>` +
        `<path d="M9 9l3 5M16 6v6M23 9l-3 4M6 16l5 1" fill="none" stroke="${CORAL}" stroke-width="1.600" stroke-linecap="round" opacity=".8"/>`,
    lock:
        `<path d="M10.500 14V11a5.500 5.500 0 0 1 11 0v3" fill="none" stroke="${O}" stroke-width="5.500" stroke-linecap="round"/>` +
        `<path d="M10.500 14V11a5.500 5.500 0 0 1 11 0v3" fill="none" stroke="${GRAY}" stroke-width="2.400" stroke-linecap="round"/>` +
        `<rect x="6" y="13.500" width="20" height="14" rx="3.500" fill="${YEL}" ${S}/>` +
        `<path d="M7.200 23h17.600v1a2.500 2.500 0 0 1-2.500 2.500H9.700a2.500 2.500 0 0 1-2.500-2.500z" fill="${YEL_D}" opacity=".7"/>` +
        `<circle cx="16" cy="19.500" r="2" fill="${O}"/><path d="M16 20v3" fill="none" stroke="${O}" stroke-width="2" stroke-linecap="round"/>`,
    bucket:
        `<path d="M7 11c0-8 18-8 18 0" fill="none" stroke="${O}" stroke-width="2" stroke-linecap="round"/>` +
        `<path d="M5.500 11h21l-2.500 14.500a2.500 2.500 0 0 1-2.500 2h-11a2.500 2.500 0 0 1-2.500-2z" fill="#DCE3EC" ${S}/>` +
        `<path d="M6.300 15.500h19.400l-.500 3H6.800z" fill="${GRAY}"/>` +
        `<ellipse cx="16" cy="11" rx="10.500" ry="3" fill="#fff" ${S}/>`,
    rocket:
        `<path d="M16 3c5 4 6.500 9 6.500 14v6h-13v-6C9.500 12 11 7 16 3z" fill="#fff" ${S}/>` +
        `<path d="M16 3c2.600 2.100 4.300 4.600 5.300 7.200H10.700C11.700 7.600 13.400 5.100 16 3z" fill="${CORAL}" ${S}/>` +
        `<path d="M9.500 17l-4 5v3.500l4-2.500zM22.500 17l4 5v3.500l-4-2.500z" fill="${SKY}" ${S}/>` +
        `<circle cx="16" cy="15.500" r="2.600" fill="${SKY}" stroke="${O}" stroke-width="1.600"/>` +
        `<path d="M13 23.500l3 5.500 3-5.500z" fill="${YEL}" ${S}/>`,
};

const water = icons.bucket.replace(
    `<ellipse cx="16" cy="11" rx="10.500" ry="3" fill="#fff" ${S}/>`,
    `<ellipse cx="16" cy="11" rx="10.500" ry="3" fill="${SKY}" ${S}/><path d="M11 10.800q2.500-1.200 5 0t5 0" fill="none" stroke="#fff" stroke-width="1.300" stroke-linecap="round"/>`);
icons.water_bucket = water;


// ---- more icons ----
const gemShard = (light, mid, dark) =>
    `<path d="M13 3l9 7-4 19-9-8z" fill="${mid}" ${S}/>` +
    `<path d="M13 3l9 7-7 3z" fill="${light}"/><path d="M15 13l7-3-4 19z" fill="${dark}"/>` +
    `<path d="M13 3l2 10-6 8M15 13l3 16" fill="none" stroke="${O}" stroke-width="1.200" opacity=".5"/>` +
    `<path d="M13 3l9 7-4 19-9-8z" fill="none" ${S}/>`;
const fishBody = (body, dark, belly) =>
    `<path d="M21.500 16l6.500-6v12z" fill="${dark}" ${S}/>` +
    `<path d="M14 9.500l4-4 2 5z" fill="${dark}" ${S}/>` +
    `<ellipse cx="13.500" cy="16" rx="10" ry="7" fill="${body}" ${S}/>` +
    `<path d="M4.500 18.500a10 6.500 0 0 0 18 0a12 7 0 0 1-18 0z" fill="${belly}"/>` +
    `<circle cx="9" cy="14.300" r="1.700" fill="${O}"/>`;
const flag = (fill, dark) =>
    `<path d="M8 4v25" fill="none" stroke="${O}" stroke-width="5" stroke-linecap="round"/>` +
    `<path d="M8 4v25" fill="none" stroke="${WOOD}" stroke-width="2.200" stroke-linecap="round"/>` +
    `<path d="M9.500 6c5-2.500 9 2.500 16 0v12c-7 2.500-11-2.500-16 0z" fill="${fill}" ${S}/>` +
    `<path d="M10.500 14.500c5-2.300 8.500 2.300 14 .600v2.200c-6 1.800-9.500-2.300-14-.400z" fill="${dark}" opacity=".6"/>`;
const torch = (flame, core) =>
    `<path d="M16 15v13" fill="none" stroke="${O}" stroke-width="7" stroke-linecap="round"/>` +
    `<path d="M16 15v13" fill="none" stroke="${WOOD}" stroke-width="3.600" stroke-linecap="round"/>` +
    `<path d="M16 3c4 4 6 6.500 6 9.500a6 6 0 0 1-12 0c0-2 1-3.500 2.500-5 .500 1.500 1 2 2 2.500C14 8 14.500 5.500 16 3z" fill="${flame}" ${S}/>` +
    `<path d="M16 9.500c1.500 1.500 2.300 2.500 2.300 3.800a2.300 2.300 0 0 1-4.600 0c0-1.300.800-2.300 2.300-3.800z" fill="${core}"/>`;
const chestBody = (fill, dark, lock) => icons.chest.replaceAll(WOOD_D, dark).replaceAll(WOOD, fill).replace(`fill="${YEL}"`, `fill="${lock}"`);
Object.assign(icons, {
    trident:
        `<path d="M16 9v19" fill="none" stroke="${O}" stroke-width="5.500" stroke-linecap="round"/>` +
        `<path d="M16 9v19" fill="none" stroke="#4CC4CE" stroke-width="2.400" stroke-linecap="round"/>` +
        `<path d="M8 4v6a8 8 0 0 0 16 0V4M16 3v10" fill="none" stroke="${O}" stroke-width="5.500" stroke-linecap="round" stroke-linejoin="round"/>` +
        `<path d="M8 4v6a8 8 0 0 0 16 0V4M16 3v10" fill="none" stroke="#7FE0E6" stroke-width="2.400" stroke-linecap="round" stroke-linejoin="round"/>`,
    tnt:
        `<path d="M19 8c0-3 2-4.500 4.500-4.500" fill="none" stroke="${O}" stroke-width="2" stroke-linecap="round"/>` +
        spark(25.500, 4.500, 3.200, YEL) +
        `<rect x="6" y="8" width="20" height="20" rx="3.500" fill="${CORAL}" ${S}/>` +
        `<rect x="6" y="14" width="20" height="8" fill="#fff" ${S}/>` +
        `<path d="M10.500 16.500h3M12 16.500v3.500M15 20v-3.500l2.500 3.500v-3.500M19 16.500h3M20.500 16.500v3.500" fill="none" stroke="${O}" stroke-width="1.300" stroke-linecap="round" stroke-linejoin="round"/>`,
    person:
        `<path d="M5.500 28c0-6.500 4.500-10 10.500-10s10.500 3.500 10.500 10z" fill="${SKY}" ${S}/>` +
        `<circle cx="16" cy="10.500" r="6.500" fill="#FFE1C4" ${S}/>` +
        `<path d="M9.700 9.500a6.500 6.500 0 0 1 12.600 0c-2 .500-4.500-.500-6.300-2.500-1.800 2-4.300 3-6.300 2.500z" fill="${WOOD_D}"/>`,
    tropical_fish: fishBody('#FFA95A', '#E5852F', '#FFD9B0') + `<path d="M12.500 9.500v13M17.500 10.500v11" fill="none" stroke="#fff" stroke-width="2.400" stroke-linecap="round"/>`,
    salmon: fishBody('#F58C8C', '#D95F6A', '#FFD3D3'),
    fish_bucket:
        `<path d="M7 13c0-9 18-9 18 0" fill="none" stroke="${O}" stroke-width="2" stroke-linecap="round"/>` +
        `<path d="M5.500 13h21l-2.300 12.500a2.500 2.500 0 0 1-2.500 2h-11.400a2.500 2.500 0 0 1-2.500-2z" fill="#DCE3EC" ${S}/>` +
        `<ellipse cx="16" cy="13" rx="10.500" ry="3" fill="${SKY}" ${S}/>` +
        `<path d="M19 11.500l3.500-3v6zM19.500 11.500a4 3 0 1 1-8 0a4 3 0 0 1 8 0z" fill="#FFA95A" stroke="${O}" stroke-width="1.400" stroke-linejoin="round"/>`,
    flower:
        `<path d="M16 17v11M16 24c-3 0-5-1.500-6-4M16 22c3 0 5-1.500 6-4" fill="none" stroke="${O}" stroke-width="4.500" stroke-linecap="round"/>` +
        `<path d="M16 17v11M16 24c-3 0-5-1.500-6-4M16 22c3 0 5-1.500 6-4" fill="none" stroke="${MINT}" stroke-width="2" stroke-linecap="round"/>` +
        [0, 72, 144, 216, 288].map(a => `<circle cx="16" cy="6" r="4.200" fill="#FF9BB3" ${S} transform="rotate(${a} 16 11.500)"/>`).join('') +
        `<circle cx="16" cy="11.500" r="3" fill="${YEL}" stroke="${O}" stroke-width="1.600"/>`,
    torch: torch('#FFA53A', '#FFE08A'),
    redstone_torch: torch(CORAL, '#FFC2C2'),
    string:
        `<circle cx="16" cy="16" r="11" fill="#F3F6FA" ${S}/>` +
        `<path d="M7.500 12c5 1 12 5.500 15 11M6.500 18c5 0 9 3 12 8M11 7c5 2 11 7 13.500 13M17 5.500c3 2 6.500 6 8.500 10" fill="none" stroke="${GRAY}" stroke-width="1.600" stroke-linecap="round"/>` +
        `<path d="M24 23c2 1 3.500 3 3.500 5.500" fill="none" stroke="${O}" stroke-width="1.800" stroke-linecap="round"/>`,
    fire:
        `<path d="M16 3c6 5 9.500 9 9.500 15a9.500 9.500 0 0 1-19 0c0-3.500 1.500-6 4-8.500.500 2.500 1.500 3.500 3 4C13 10 14 6.500 16 3z" fill="#FF8A3D" ${S}/>` +
        `<path d="M16 14c3 2.500 4.500 4.500 4.500 7a4.500 4.500 0 0 1-9 0c0-2.500 1.500-4.500 4.500-7z" fill="${YEL}"/>`,
    ingot:
        `<path d="M9 10h14l5 12H4z" fill="#DCE3EC" ${S}/>` +
        `<path d="M4 22h24v3a1.500 1.500 0 0 1-1.500 1.500h-21A1.500 1.500 0 0 1 4 25z" fill="${GRAY}" ${S}/>` +
        `<path d="M10.500 12.500h7" fill="none" stroke="#fff" stroke-width="2" stroke-linecap="round"/>`,
    pearl:
        `<circle cx="16" cy="16" r="12" fill="#2FB8A6" ${S}/>` +
        `<path d="M6 19a10.500 10.500 0 0 0 20 0a11 11 0 0 1-20 0z" fill="#1F8D80"/>` +
        `<circle cx="16" cy="16" r="4.500" fill="#165F58" opacity=".7"/>` +
        `<path d="M9.500 12a7.500 7.500 0 0 1 5-4.500" fill="none" stroke="#fff" stroke-width="2" stroke-linecap="round" opacity=".85"/>`,
    shield:
        `<path d="M16 3.500l10.500 3.500v8c0 7-4.500 11-10.500 13.500C10 26 5.500 22 5.500 15V7z" fill="${SKY}" ${S}/>` +
        `<path d="M16 3.500l10.500 3.500v8c0 7-4.500 11-10.500 13.500z" fill="${SKY_D}"/>` +
        `<path d="M16 3.500l10.500 3.500v8c0 7-4.500 11-10.500 13.500C10 26 5.500 22 5.500 15V7z" fill="none" ${S}/>` +
        `<path d="M16 9v13M11 14.500h10" fill="none" stroke="#fff" stroke-width="2.600" stroke-linecap="round"/>`,
    painting:
        `<rect x="4" y="6" width="24" height="20" rx="2" fill="${WOOD}" ${S}/>` +
        `<rect x="7.500" y="9.500" width="17" height="13" fill="#BFE0FF" stroke="${O}" stroke-width="1.400"/>` +
        `<path d="M8.200 21.800l5-6 3.500 4 2.500-2.500 4.600 4.500z" fill="${MINT}"/><circle cx="20.500" cy="13" r="1.800" fill="${YEL}"/>`,
    boat:
        `<path d="M16 4v15" fill="none" stroke="${O}" stroke-width="2.200" stroke-linecap="round"/>` +
        `<path d="M17.500 5c5 2.500 7.500 6.500 8 12h-8z" fill="#fff" ${S}/>` +
        `<path d="M14.500 8c-3 2-5 5-5.500 9h5.500z" fill="#CFE3FA" ${S}/>` +
        `<path d="M3.500 20h25l-3 6.500a2 2 0 0 1-1.800 1.200H8.300a2 2 0 0 1-1.800-1.200z" fill="${WOOD}" ${S}/>` +
        `<path d="M5 23.500h22" fill="none" stroke="${WOOD_D}" stroke-width="1.600"/>`,
    kelp:
        `<path d="M11 29c-4-5 3-7-1-12s3-7 0-13M21 29c4-4-3-6 1-10s-2-6 0-9" fill="none" stroke="${O}" stroke-width="6.500" stroke-linecap="round"/>` +
        `<path d="M11 29c-4-5 3-7-1-12s3-7 0-13" fill="none" stroke="${MINT}" stroke-width="3" stroke-linecap="round"/>` +
        `<path d="M21 29c4-4-3-6 1-10s-2-6 0-9" fill="none" stroke="#27A871" stroke-width="3" stroke-linecap="round"/>`,
    gear:
        `<path d="M13.500 3h5l.800 3.300 2.400 1 2.900-1.800 3.500 3.500-1.800 2.900 1 2.400 3.300.800v5l-3.300.800-1 2.400 1.800 2.900-3.500 3.500-2.900-1.800-2.400 1-.800 3.300h-5l-.800-3.300-2.400-1-2.900 1.800-3.500-3.500 1.800-2.900-1-2.400L1.400 18.500v-5l3.300-.800 1-2.400L3.900 7.400l3.500-3.500 2.900 1.800 2.400-1z" fill="${GRAY}" ${S} transform="translate(1.600 1.600) scale(.9)"/>` +
        `<circle cx="16" cy="16" r="4.500" fill="#fff" ${S}/>`,
    lever:
        `<rect x="5" y="20" width="22" height="8" rx="3" fill="${GRAY}" ${S}/>` +
        `<path d="M16 22L23 8" fill="none" stroke="${O}" stroke-width="6" stroke-linecap="round"/>` +
        `<path d="M16 22L23 8" fill="none" stroke="${WOOD}" stroke-width="2.600" stroke-linecap="round"/>` +
        `<circle cx="23.500" cy="7" r="3.500" fill="${CORAL}" ${S}/>`,
    note:
        `<path d="M12 22V7l13-3v15" fill="none" stroke="${O}" stroke-width="5.500" stroke-linecap="round" stroke-linejoin="round"/>` +
        `<path d="M12 22V7l13-3v15" fill="none" stroke="${SKY}" stroke-width="2.400" stroke-linecap="round" stroke-linejoin="round"/>` +
        `<ellipse cx="8.500" cy="23" rx="4.500" ry="3.800" fill="${SKY}" ${S}/><ellipse cx="21.500" cy="20" rx="4.500" ry="3.800" fill="${SKY}" ${S}/>`,
    boots:
        `<path d="M9 4h9v13l7.500 3.500a3.500 3.500 0 0 1 2 3.200V27H9z" fill="${WOOD}" ${S}/>` +
        `<path d="M9 23h18.500v4H9z" fill="${WOOD_D}" ${S}/>` +
        `<path d="M9 8.500h9" fill="none" stroke="#E5B27C" stroke-width="2.600"/>`,
    shirt:
        `<path d="M11 4l-8 5 3 6 3-1.500V28h14V13.500l3 1.500 3-6-8-5c-1 2-2.500 3-5 3s-4-1-5-3z" fill="${SKY}" ${S}/>` +
        `<path d="M9 23h14v5H9z" fill="${SKY_D}" opacity=".6"/>` +
        `<path d="M11 4l-8 5 3 6 3-1.500V28h14V13.500l3 1.500 3-6-8-5c-1 2-2.500 3-5 3s-4-1-5-3z" fill="none" ${S}/>`,
    crown:
        `<path d="M4 9l6 6 6-9 6 9 6-6-2.500 15h-19z" fill="${YEL}" ${S}/>` +
        `<path d="M6.500 24h19l-.500 3h-18z" fill="${YEL_D}" ${S}/>` +
        `<circle cx="16" cy="17.500" r="2.200" fill="${CORAL}" stroke="${O}" stroke-width="1.200"/>` +
        `<circle cx="9.500" cy="19" r="1.300" fill="${SKY}"/><circle cx="22.500" cy="19" r="1.300" fill="${SKY}"/>`,
    flag: flag('#fff', GRAY),
    flag_green: flag(MINT, '#27A871'),
    sapling:
        `<path d="M16 28V14" fill="none" stroke="${O}" stroke-width="5" stroke-linecap="round"/>` +
        `<path d="M16 28V14" fill="none" stroke="${WOOD}" stroke-width="2.200" stroke-linecap="round"/>` +
        `<path d="M16 15C8 15 5 11 5 5c7 0 11 3 11 10zM16 19c6 0 9.500-3 10-8.500-6 0-10 2.500-10 8.500z" fill="${MINT}" ${S}/>` +
        `<path d="M8 8l6 5M23 13l-5 4" fill="none" stroke="#27A871" stroke-width="1.500" stroke-linecap="round"/>`,
    target:
        `<circle cx="16" cy="16" r="12.500" fill="#fff" ${S}/>` +
        `<circle cx="16" cy="16" r="8.500" fill="${CORAL}" stroke="${O}" stroke-width="1.400"/>` +
        `<circle cx="16" cy="16" r="4.800" fill="#fff" stroke="${O}" stroke-width="1.400"/><circle cx="16" cy="16" r="2" fill="${CORAL}"/>`,
    shard: gemShard('#C9F3F0', '#5CC9C0', '#2E9FA9'),
    echo_shard: gemShard('#9FD9E6', '#2C6E86', '#1B4B60'),
    crystal:
        `<path d="M10 28L7 14l4-6 4 6-2 14zM22 28l-3-16 4-7 4 7-2 16z" fill="#8FE6DA" ${S}/>` +
        `<path d="M11 8l4 6-2 14h-1.500zM23 5l4 7-2 16h-1.500z" fill="#49BFB2"/>` +
        `<path d="M10 28L7 14l4-6 4 6-2 14zM22 28l-3-16 4-7 4 7-2 16z" fill="none" ${S}/>` +
        `<path d="M5 28h22" fill="none" ${S}/>`,
});
icons.ender_chest = chestBody('#3F5A6E', '#22343F', '#3CCB8E');

const chips = {
    lime: ['#7BDD8E', '#4FBE66'],
    green: ['#3CB371', '#278A53'],
    yellow: [YEL, YEL_D],
    red: [CORAL, '#D94F4F'],
    orange: ['#FFA95A', '#E5852F'],
    magenta: ['#EC86D6', '#C95DB3'],
    light_blue: ['#8CC6FA', '#5FA4E3'],
    cyan: ['#4CC4CE', '#2E9FA9'],
    white: ['#FFFFFF', '#DCE3EC'],
    light_gray: ['#E3E8EF', '#C5CDD9'],
    gray: ['#B4BECC', '#93A0B2'],
    black: ['#4A5672', '#343F58'],
};
for (const [name, [fill, shade]] of Object.entries(chips)) {
    icons[`chip_${name}`] = chip(
        fill,
        shade,
        name === 'lime' || name === 'green'
            ? `<path d="M11.500 16.500l3.200 3.200 6-6.800" fill="none" stroke="#fff" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>`
            : '');
}

const svg = (w, h, body, extra = '') =>
    `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}"${extra}>${body}</svg>\n`;

function png(svgText, width) {
    return new Resvg(svgText, { fitTo: { mode: 'width', value: width } }).render().asPng();
}

function write(file, data) {
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, data);
}

// ---- icons ----
const json = o => JSON.stringify(o, null, 2) + '\n';
for (const [name, body] of Object.entries(icons)) {
    const text = svg(32, 32, body);
    write(path.join(svgDir, 'icons', `${name}.svg`), text);
    write(path.join(packDir, `assets/harbor/textures/item/ui/${name}.png`), png(text, 32));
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

// ---- container panels (256x256 sheets, vanilla layouts) ----
const EDGE = '#2B3654';
const CARD = '#F8FAFD';
const HEAD = '#E6F0FB';
const LINE = '#CCD8E7';
const LOWER = '#EEF3F9';

let clipId = 0;
/** Rounded card clipped to its own box; open sides are extended past the clip so they stay square. */
function card(x, y, w, h, { top = true, bottom = true } = {}) {
    const id = `c${clipId++}`;
    const ext = 8;
    const yy = top ? y : y - ext;
    const hh = h + (top ? 0 : ext) + (bottom ? 0 : ext);
    return {
        id,
        defs: `<clipPath id="${id}"><rect x="${x}" y="${y}" width="${w}" height="${h}"/></clipPath>`,
        open: `<g clip-path="url(#${id})">` +
            `<rect x="${x}" y="${yy}" width="${w}" height="${hh}" rx="5" fill="${EDGE}"/>` +
            `<rect x="${x + 1}" y="${yy + 1}" width="${w - 2}" height="${hh - 2}" rx="4" fill="${CARD}"/>`,
        close: '</g>',
        inner: `<clipPath id="${id}i"><rect x="${x + 1}" y="${yy + 1}" width="${w - 2}" height="${hh - 2}" rx="4"/></clipPath>`,
    };
}

const slot = (x, y, kind = 'top') => {
    const [fill, stroke] =
        kind === 'top' ? ['#E9EEF5', '#CDD7E4'] : kind === 'hot' ? ['#DDEBFB', '#B3CEEE'] : ['#FFFFFF', '#CDD7E4'];
    return `<rect x="${x + 1.5}" y="${y + 1.5}" width="15" height="15" rx="2.5" fill="${fill}" stroke="${stroke}"/>`;
};
const grid = (x, y, cols, rows, kind) => {
    let s = '';
    for (let r = 0; r < rows; r++) for (let c = 0; c < cols; c++) s += slot(x + c * 18, y + r * 18, kind);
    return s;
};
/** Header band with the accent bar left of the title. */
const header = (x, y, w, c) =>
    `<g clip-path="url(#${c.id}i)"><rect x="${x}" y="${y}" width="${w}" height="16" fill="${HEAD}"/></g>` +
    `<rect x="${x + 1}" y="${y + 16}" width="${w - 2}" height="1" fill="${LINE}"/>` +
    `<rect x="${x + 4}" y="${y + 5}" width="2" height="8" rx="1" fill="${SKY}"/>`;
/** Player inventory block: tinted background from y0 down, 3 rows + hotbar. */
const playerInv = (x, y0, yEnd, w, rowsY, c) =>
    `<g clip-path="url(#${c.id}i)"><rect x="${x}" y="${y0}" width="${w}" height="${yEnd - y0}" fill="${LOWER}"/></g>` +
    `<rect x="${x + 1}" y="${y0}" width="${w - 2}" height="1" fill="${LINE}"/>` +
    grid(x + 7, rowsY, 9, 3, 'inv') +
    grid(x + 7, rowsY + 58, 9, 1, 'hot');

function sheet(parts) {
    let defs = '';
    let body = '';
    for (const p of parts) {
        defs += p.card.defs + p.card.inner;
        body += p.card.open + p.body + p.card.close;
    }
    return svg(256, 256, `<defs>${defs}</defs>${body}`);
}

const panels = {};
{
    // generic_54: top = title + 6 rows (cropped by the client per row count), bottom at v=126
    const top = card(0, 0, 176, 125, { bottom: false });
    const bot = card(0, 126, 176, 96, { top: false });
    panels.generic_54 = sheet([
        { card: top, body: header(0, 0, 176, top) + grid(7, 17, 9, 6, 'top') },
        { card: bot, body: playerInv(0, 126, 222, 176, 139, bot) },
    ]);
}
{
    const c = card(0, 0, 176, 166);
    panels.shulker_box = sheet([
        { card: c, body: header(0, 0, 176, c) + grid(7, 17, 9, 3, 'top') + playerInv(0, 71, 166, 176, 83, c) },
    ]);
    const d = card(0, 0, 176, 166);
    panels.dispenser = sheet([
        { card: d, body: header(0, 0, 176, d) + grid(61, 16, 3, 3, 'top') + playerInv(0, 71, 166, 176, 83, d) },
    ]);
    const h = card(0, 0, 176, 133);
    panels.hopper = sheet([
        { card: h, body: header(0, 0, 176, h) + grid(43, 19, 5, 1, 'top') + playerInv(0, 38, 133, 176, 50, h) },
    ]);
    const i = card(0, 0, 176, 166);
    panels.inventory = sheet([
        {
            card: i,
            body:
                grid(7, 7, 1, 4, 'top') +
                `<rect x="25.5" y="7.5" width="51" height="71" rx="3" fill="#33405E" stroke="${EDGE}"/>` +
                slot(76, 61, 'top') +
                grid(97, 17, 2, 2, 'top') +
                slot(153, 27, 'hot') +
                `<path d="M136 34.500h9M142 31l3.500 3.500L142 38" fill="none" stroke="#9FB0C8" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>` +
                playerInv(0, 81, 166, 176, 83, i),
        },
    ]);
}

// ---- remaining vanilla screens ----
const DECO = '#A3B2C8';
const big = (x, y) => `<rect x="${x + 0.500}" y="${y + 0.500}" width="25" height="25" rx="4" fill="#DDEBFB" stroke="#B3CEEE"/>`;
const arrowR = (cx, cy, len = 9) =>
    `<path d="M${cx - len} ${cy}h${len * 2 - 1}M${cx + len - 4.500} ${cy - 4}l4 4-4 4" fill="none" stroke="${DECO}" stroke-width="2.400" stroke-linecap="round" stroke-linejoin="round"/>`;
const plus = (cx, cy) =>
    `<path d="M${cx - 4} ${cy}h8M${cx} ${cy - 4}v8" fill="none" stroke="${DECO}" stroke-width="2.400" stroke-linecap="round"/>`;
const well = (x, y, w, h) =>
    `<rect x="${x + 0.500}" y="${y + 0.500}" width="${w - 1}" height="${h - 1}" rx="3" fill="#DDE5EF" stroke="#C3CFDE"/>`;
const dark = (x, y, w, h) =>
    `<rect x="${x + 0.500}" y="${y + 0.500}" width="${w - 1}" height="${h - 1}" rx="3" fill="#33405E" stroke="${EDGE}"/>`;
function screen(name, body, { h = 166, invY = 83, head = true } = {}) {
    const c = card(0, 0, 176, h);
    panels[name] = sheet([
        { card: c, body: (head ? header(0, 0, 176, c) : '') + playerInv(0, invY - 12, h, 176, invY, c) + body },
    ]);
}
screen('crafting_table', grid(29, 16, 3, 3, 'top') + big(119, 30) + arrowR(101, 43));
const furnace =
    slot(55, 16) + slot(55, 52) + big(111, 30) +
    `<path d="M63 37.500c2.500 2.500 4 4.300 4 6.800a4 4 0 0 1-8 0c0-1.600.700-2.800 1.700-3.800.400 1 .900 1.400 1.500 1.600-.300-1.700.100-3.200.800-4.600z" fill="none" stroke="${DECO}" stroke-width="1.400" stroke-linejoin="round"/>` +
    arrowR(91, 42, 11);
for (const n of ['furnace', 'blast_furnace', 'smoker']) screen(n, furnace);
screen('anvil', slot(26, 46) + slot(75, 46) + slot(133, 46) + plus(60, 55) + arrowR(113, 55, 8));
screen('grindstone', slot(48, 18) + slot(48, 39) + slot(128, 33) + arrowR(97, 42, 8));
screen('smithing', slot(7, 47) + slot(25, 47) + slot(43, 47) + slot(97, 47) + arrowR(79, 56, 8));
screen('stonecutter', slot(19, 32) + slot(142, 32, 'hot') + well(51, 13, 66, 57) + well(118, 13, 14, 57));
screen('loom', slot(12, 25) + slot(32, 25) + slot(22, 44) + slot(142, 56, 'hot') + well(59, 12, 58, 58) + well(118, 12, 14, 58));
screen('enchanting_table',
    slot(14, 46) + slot(34, 46) +
    `<path d="M40 52h6l3 3.500-6 7-6-7z" fill="none" stroke="#9CC4F2" stroke-width="1.300" stroke-linejoin="round"/>`);
screen('brewing_stand',
    `<path d="M25 34v12h34M87 34v23M64 50v-6h46v6" fill="none" stroke="${LINE}" stroke-width="2" stroke-linejoin="round"/>` +
    `<rect x="59.500" y="43.500" width="19" height="5" rx="2" fill="#DDE5EF" stroke="#C3CFDE"/>` +
    `<path d="M101.500 17v24M97.500 38l4 4.500 4-4.500" fill="none" stroke="${DECO}" stroke-width="2.200" stroke-linecap="round" stroke-linejoin="round"/>` +
    slot(16, 16) + slot(78, 16) + slot(55, 50, 'hot') + slot(78, 57, 'hot') + slot(101, 50, 'hot'));
screen('cartography_table', slot(14, 14) + slot(14, 51) + slot(144, 38, 'hot') + plus(23, 42) + arrowR(50, 42, 7) + well(66, 12, 68, 68));
screen('crafter', grid(25, 16, 3, 3, 'top') + big(129, 30));
screen('horse', slot(7, 17) + slot(7, 35) + dark(25, 17, 54, 54));
{
    // villager: 276x166 on a 512x256 sheet, player inventory at x=108
    const c = card(0, 0, 276, 166);
    const body =
        header(0, 0, 276, c) +
        well(4, 17, 90, 142) + well(94, 17, 8, 142) +
        slot(135, 36) + slot(161, 36) + slot(219, 36, 'hot') + arrowR(198, 45, 10) +
        `<rect x="104" y="71" width="171" height="1" fill="${LINE}"/>` +
        grid(107, 83, 9, 3, 'inv') + grid(107, 141, 9, 1, 'hot');
    panels.villager = svg(512, 256, `<defs>${c.defs + c.inner}</defs>${c.open}${body}${c.close}`);
}
for (const [name, text] of Object.entries(panels)) {
    write(path.join(svgDir, 'panels', `${name}.svg`), text);
    write(path.join(packDir, `assets/minecraft/textures/gui/container/${name}.png`), png(text, name === 'villager' ? 512 : 256));
}

// ---- slot highlight (24x24, drawn 4px around the 16px item) ----
const hl = {
    slot_highlight_back: `<rect x="3.500" y="3.500" width="17" height="17" rx="3.500" fill="${SKY}" fill-opacity=".28"/>`,
    slot_highlight_front: `<rect x="3.500" y="3.500" width="17" height="17" rx="3.500" fill="none" stroke="${SKY_D}" stroke-width="1"/>`,
};
for (const [name, body] of Object.entries(hl)) {
    const text = svg(24, 24, body);
    write(path.join(svgDir, 'panels', `${name}.svg`), text);
    write(path.join(packDir, `assets/minecraft/textures/gui/sprites/container/${name}.png`), png(text, 24));
}


// ---- nine-slice sprites: tooltips, buttons, text field, slider ----
const meta = (w, h, border, more = {}) => json({ gui: { scaling: { type: 'nine_slice', width: w, height: h, border, ...more } } });
function sprite(ns, name, w, h, body, border, more) {
    const text = svg(w, h, body);
    write(path.join(svgDir, 'sprites', `${name.replaceAll('/', '_')}.svg`), text);
    const file = path.join(packDir, `assets/${ns}/textures/gui/sprites/${name}.png`);
    write(file, png(text, w));
    if (border !== undefined) write(file + '.mcmeta', meta(w, h, border, more));
}
// The client draws both tooltip sprites 9px around the text; the visible box starts 5px in.
const tipBg = tint =>
    `<defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${tint}" stop-opacity=".22"/><stop offset=".35" stop-color="${tint}" stop-opacity="0"/></linearGradient></defs>` +
    `<rect x="5" y="5" width="90" height="90" rx="4" fill="#161D31" fill-opacity=".95"/>` +
    `<rect x="5" y="5" width="90" height="90" rx="4" fill="url(#g)"/>`;
const tipFrame = (line, glow) =>
    `<rect x="5.500" y="5.500" width="89" height="89" rx="4" fill="none" stroke="${line}"/>` +
    `<rect x="6.500" y="6.500" width="87" height="87" rx="3" fill="none" stroke="${glow}" stroke-opacity=".25"/>`;
sprite('minecraft', 'tooltip/background', 100, 100, tipBg('#4AA3F5'), 9, { stretch_inner: true });
sprite('minecraft', 'tooltip/frame', 100, 100, tipFrame('#5C76A8', '#9CC4F2'), 10, { stretch_inner: true });
const grades = {
    common: ['#8D99AB', '#C5CDD9'],
    uncommon: ['#3CCB8E', '#A4F0C6'],
    rare: ['#4AA3F5', '#BFE0FF'],
    epic: ['#A98BF0', '#E2D4FF'],
    legendary: ['#FFC940', '#FFE9A6'],
    mythic: ['#F26D6D', '#FFC2C2'],
};
for (const [g, [line, glow]] of Object.entries(grades)) {
    sprite('harbor', `tooltip/${g}_background`, 100, 100, tipBg(line), 9, { stretch_inner: true });
    sprite('harbor', `tooltip/${g}_frame`, 100, 100, tipFrame(line, glow), 10, { stretch_inner: true });
}
const btn = (fill, top, line, w = 200) =>
    `<rect x=".500" y=".500" width="${w - 1}" height="19" rx="4" fill="${fill}" stroke="${line}"/>` +
    `<rect x="2" y="1.500" width="${w - 4}" height="1" rx=".500" fill="${top}"/>` +
    `<rect x="2" y="16.500" width="${w - 4}" height="2" rx="1" fill="#000" fill-opacity=".18"/>`;
const wide = { left: 20, top: 4, right: 20, bottom: 4 };
sprite('minecraft', 'widget/button', 200, 20, btn('#3A4B74', '#5C70A0', '#1C2438'), wide);
sprite('minecraft', 'widget/button_highlighted', 200, 20, btn('#3D8BFD', '#8FC0FF', '#FFFFFF'), wide);
sprite('minecraft', 'widget/button_disabled', 200, 20, btn('#262E45', '#30395A', '#1C2438'), wide);
const field = line =>
    `<rect x=".500" y=".500" width="199" height="19" rx="3" fill="#141B2E" stroke="${line}"/>`;
sprite('minecraft', 'widget/text_field', 200, 20, field('#5C76A8'), 3);
sprite('minecraft', 'widget/text_field_highlighted', 200, 20, field('#8FC0FF'), 3);
sprite('minecraft', 'widget/slider', 200, 20, field('#3A4B74'), wide);
sprite('minecraft', 'widget/slider_highlighted', 200, 20, field('#8FC0FF'), wide);
sprite('minecraft', 'widget/slider_handle', 8, 20, btn('#5C76A8', '#8FA6D0', '#1C2438', 8), 3);
sprite('minecraft', 'widget/slider_handle_highlighted', 8, 20, btn('#3D8BFD', '#8FC0FF', '#FFFFFF', 8), 3);

// ---- menu row band (drawn through the title with the harbor:ui font) ----
{
    let body = `<rect width="174" height="19" fill="${HEAD}"/><rect width="174" height="1" fill="${LINE}"/>`;
    for (let c = 0; c < 9; c++) {
        body += `<rect x="${6 + c * 18 + 1.500}" y="2.500" width="15" height="15" rx="2.500" fill="#FFFFFF" stroke="#C3D5EA"/>`;
    }
    const text = svg(174, 19, body);
    write(path.join(svgDir, 'panels', 'row_band.svg'), text);
    write(path.join(packDir, 'assets/harbor/textures/font/ui_band.png'), png(text, 174));
    const providers = [{ type: 'space', advances: { '': -7, '': -168 } }];
    for (let r = 0; r < 6; r++) {
        // Title text starts at (8, 6) with ascent 7; the band of row r starts at y = 16 + 18r.
        providers.push({
            type: 'bitmap',
            file: 'harbor:font/ui_band.png',
            height: 19,
            ascent: -3 - 18 * r,
            chars: [String.fromCharCode(0xe100 + r)],
        });
    }
    write(path.join(packDir, 'assets/harbor/font/ui.json'), JSON.stringify({ providers }, null, 2).replace(/[-]/g, ch => '\\u' + ch.charCodeAt(0).toString(16)) + '\n');
}

// ---- preview sheet (not part of the pack) ----
{
    const names = Object.keys(icons);
    const cols = 10;
    const cell = 44;
    let body = `<rect width="100%" height="100%" fill="#F8FAFD"/>`;
    names.forEach((n, i) => {
        const x = (i % cols) * cell + 6;
        const y = Math.floor(i / cols) * cell + 6;
        body += `<rect x="${x - 2}" y="${y - 2}" width="36" height="36" rx="6" fill="#E9EEF5" stroke="#CDD7E4"/>`;
        body += `<g transform="translate(${x},${y})">${icons[n]}</g>`;
    });
    const w = cols * cell + 8;
    const h = Math.ceil(names.length / cols) * cell + 8;
    write(path.join(svgDir, 'preview_icons.png'), png(svg(w, h, body), w * 2));
    for (const name of Object.keys(panels)) {
        write(path.join(svgDir, `preview_${name}.png`), png(panels[name], name === 'villager' ? 1024 : 512));
    }
}
console.log(Object.keys(icons).length, 'icons');
