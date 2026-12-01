#ifndef HARBOR_FX_HUD_GLSL
#define HARBOR_FX_HUD_GLSL
#include <harbor:fx_generic.glsl>
#include <harbor:fx_hud_kit.glsl>

// Screen HUD drawn by the overlay pass in place of vanilla looking UI (boss bar, player bars,
// fishing gauge, combo/rank, result cards). Block: SH_HUD_BASE .. + SH_HUD_SIZE (flag SH_F_HUD),
// widget bits in SH_H_WIDGETS. Overlay pass only: drawn last, above impact frames, so it stays
// readable. Text comes from the glyph atlas (fx_hud_kit.glsl); Korean names stay vanilla (the boss
// bar title is kept with an invisible bar style, see docs/boss.md).
//
// Slots past SH_H_FREE and the timing constants mirror Core api/FxHud.java (checked by a test).

const int HUD_H_BOSS_TIME = 33;    // remaining seconds
const int HUD_H_BOSS_MARK = 34;    // threshold mark on the HP bar (ratio, 0 none)
const int HUD_H_BOSS_TUG = 35;     // tug rounds: won 0-3, lost 4-7, wins needed 8-11, losses 12-15
const int HUD_H_COMBO_WINDOW = 36; // ticks a combo stays alive after a hit
const int HUD_H_COMBO_DAMAGE = 37; // damage of the last hit
const int HUD_H_COMBO_RANK_AT = 38; // stamp of the last rank change

// Boss state bits (segments 0-7, phase 8-11) and phases
const int HUD_STATE_ENRAGED = 4096;
const int HUD_STATE_WEAK = 8192;
const int HUD_PHASE_HOOK = 1;
const int HUD_PHASE_FIGHT = 2;
const int HUD_PHASE_TUG = 3;

// The damage trail holds for DELAY ticks after the last hit, then drains over TICKS
const int HUD_TRAIL_DELAY = 8;
const int HUD_TRAIL_TICKS = 14;

// Result card kinds (H_CARD_KIND), shown CARD_TICKS from H_CARD_START
const int HUD_CARD_TICKS = 100;
const int HUD_CARD_CATCH = 1;
const int HUD_CARD_RECORD = 2;
const int HUD_CARD_NEW = 3;
const int HUD_CARD_BOSS = 4;
const int HUD_CARD_FAIL = 5;
const int HUD_CARD_FIRST = 256;  // fishing cards: first catch of the species (H_CARD_GRADE bit 8)

// Player secondary gauge kinds (H_PLAYER_GAUGE_KIND)
const int HUD_GAUGE_OXYGEN = 1;
const int HUD_GAUGE_COLD = 2;
const int HUD_GAUGE_HEAT = 3;
const int HUD_GAUGE_STAMINA = 4;

int hudU(sampler2D b, int h) {
    return shU(b, SH_HUD_BASE + h);
}

float hudR(sampler2D b, int h) {
    return shRatio(b, SH_HUD_BASE + h);
}

float hudAge(sampler2D b, int h, float now) {
    return shAge(b, SH_HUD_BASE + h, now);
}

vec3 hudColor(sampler2D b, int h, vec3 fallback) {
    int v = hudU(b, h);
    return v == 0 ? fallback : rgb565(v);
}

// ------------------------------------------------------------------ Boss bar (top center)

void hudBoss(sampler2D bus, Hud u, inout vec3 color) {
    float k = u.k;
    float cx = u.aspect * 0.5;
    if (u.p.y > 0.16 || abs(u.p.x - cx) > 0.6 * k) return;
    float hp = hudR(bus, SH_H_BOSS_HP);
    float shield = hudR(bus, SH_H_BOSS_SHIELD);
    int state = hudU(bus, SH_H_BOSS_STATE);
    int segs = state & 255;
    if (segs == 0) segs = 10;
    int phase = (state >> 8) & 15;
    bool enraged = (state & HUD_STATE_ENRAGED) != 0;
    bool weak = (state & HUD_STATE_WEAK) != 0;
    vec3 theme = hudColor(bus, SH_H_BOSS_COLOR, vec3(0.36, 0.88, 0.9));
    float hitAge = hudAge(bus, SH_H_BOSS_HIT, u.now);
    // Damage trail: holds, then drains (the server re-bases it on each hit)
    float drain = smoothstep(0.0, 1.0, clamp((hitAge - float(HUD_TRAIL_DELAY)) / float(HUD_TRAIL_TICKS), 0.0, 1.0));
    float trail = max(hp, mix(hudR(bus, SH_H_BOSS_TRAIL), hp, drain));
    float flash = hudPop(hitAge, 6.0);
    float shake = sin(hitAge * 2.7) * 0.003 * hudPop(hitAge, 9.0) * k * u.glow;
    vec3 red = vec3(1.0, 0.2, 0.16);
    float pulse = 0.5 + 0.5 * sin(u.now * 0.55);
    vec3 accent = enraged ? mix(theme, red, 0.65 + 0.2 * pulse) : theme;
    float low = 1.0 - smoothstep(0.18, 0.3, hp);
    vec3 barCol = mix(accent, red, low * (0.5 + 0.3 * pulse));
    float a = u.fade;
    float slant = 0.35;

    vec2 pc = vec2(cx + shake, 0.088);
    vec2 ph = vec2(0.46 * k, 0.032);
    float pd = hudPanel(color, u, pc, ph, slant, accent, a);
    if (enraged) {
        color += red * hudHalo(abs(pd), 0.004) * (0.35 + 0.4 * pulse) * u.glow * a;
    }
    // Long accent rule trailing off to the left of the panel
    float corner = pc.x - ph.x + ph.y * slant;
    float rule = hudBox(u.p, vec2(corner - 0.09 * k, pc.y - ph.y), vec2(0.09 * k, u.px * 0.5));
    float ruleFade = smoothstep(corner - 0.18 * k, corner, u.p.x);
    color += accent * hudCover(rule, u.px) * ruleFade * 0.7 * a;

    // HP bar and its marks
    vec2 bc = vec2(cx - 0.05 * k + shake, 0.086);
    vec2 bh = vec2(0.33 * k, 0.0105);
    hudBar(color, u, bc, bh, slant, segs, hp, trail, barCol, flash, a);
    float mark = hudR(bus, HUD_H_BOSS_MARK);
    if (mark > 0.001 && mark < 0.999) {
        hudBarMark(color, u, bc, bh, slant, mark, vec3(1.0, 0.95, 0.85), a * 0.9);
    }
    // Shield (boss not hooked yet): glass strip above the bar with moving hatching
    if (shield > 0.001) {
        vec2 sc = bc + vec2(0.0, -0.0175);
        vec2 sh = vec2(bh.x, 0.0034);
        vec3 glass = vec3(0.7, 0.92, 1.0);
        float t = hudBar(color, u, sc, sh, slant, 20, shield, shield, glass, 0.0, a);
        float sd = hudPara(u.p, sc, sh, slant);
        float hatch = step(0.5, fract((u.p.x + u.p.y * 1.4) * 260.0 - u.now * 0.08));
        color += glass * hudCover(sd, u.px) * step(t, shield) * hatch * 0.25 * a;
    }
    // Big italic HP percent
    int pct = int(ceil(hp * 100.0 - 0.001));
    if (hp > 0.0 && pct == 0) pct = 1;
    float nh = 0.034 * k;
    float nx = bc.x + bh.x + 0.024 * k;
    float ny = 0.104;
    vec3 ink = mix(vec3(1.0), barCol, 0.15);
    ink = mix(ink, vec3(1.0), flash);
    float nd = hudNumber(u.p, vec2(nx, ny), nh, 0.25, pct, 1, 0);
    hudInk(color, u, nd, nh, 0.095, ink, 1.0, a);
    float pw = hudTextWidth(hudDigits(pct), nh);
    float pd2 = hudChar(u.p, vec2(nx + pw - 0.002 * k, ny), nh * 0.45, 0.25, HUD_G_PERCENT);
    hudInk(color, u, pd2, nh * 0.45, 0.08, accent, 0.6, a);

    // Phase diamonds, chips and the timer under the bar
    float row = 0.109;
    float x0 = bc.x - bh.x + 0.004;
    for (int i = 0; i < 3; i++) {
        vec2 dc = vec2(x0 + float(i) * 0.013 * k, row);
        float dd = hudDiamond(u.p, dc, 0.0042 * k);
        bool on = i < phase;
        bool cur = i == phase - 1;
        vec3 dcol = on ? accent : vec3(0.25, 0.3, 0.38);
        hudOver(color, dcol, hudCover(dd, u.px) * a);
        if (cur) color += accent * hudHalo(dd, 0.003) * (0.4 + 0.4 * pulse) * u.glow * a;
    }
    float chipX = x0 + 0.045 * k;
    float ch = 0.0095 * k;
    if (enraged) {
        hudChip(color, u, vec2(chipX, row), ch, HUD_L_ENRAGED, red, a * (0.75 + 0.25 * pulse));
        chipX += hudTextWidth(hudLabelLen(HUD_L_ENRAGED), ch) + ch * 3.0;
    }
    if (weak) {
        float blink = 0.6 + 0.4 * step(0.5, fract(u.now * 0.15));
        hudChip(color, u, vec2(chipX, row), ch, HUD_L_WEAK_POINT, vec3(1.0, 0.85, 0.2), a * blink);
    }
    int secs = hudU(bus, HUD_H_BOSS_TIME);
    if (secs > 0) {
        float th = 0.0105 * k;
        float tx = bc.x + bh.x - 0.004;
        float ty = row + th * 0.5;
        int mins = secs / 60;
        int rem = secs - mins * 60;
        float adv = hudAdvance(th);
        vec3 tcol = secs <= 30 ? mix(vec3(1.0), red, pulse) : vec3(0.8, 0.86, 0.95);
        float td = hudNumber(u.p, vec2(tx, ty), th, 0.2, rem, 2, 2);
        td = min(td, hudChar(u.p, vec2(tx - adv * 3.0, ty), th, 0.2, HUD_G_COLON));
        td = min(td, hudNumber(u.p, vec2(tx - adv * 2.6, ty), th, 0.2, mins, 1, 2));
        hudInk(color, u, td, th, 0.07, tcol, 0.3, a);
    }

    // Second row: ship hull (left) and the tug heat (right)
    float hull = hudR(bus, SH_H_BOSS_HULL);
    float row2 = 0.136;
    float lh = 0.0105 * k;
    if (hull > 0.0) {
        float lx = pc.x - ph.x + 0.03 * k;
        float danger = 1.0 - smoothstep(0.25, 0.35, hull);
        vec3 hcol = mix(vec3(0.35, 0.8, 0.95), red, danger);
        float ld = hudLabel(u.p, vec2(lx, row2 + lh * 0.5), lh, 0.2, HUD_L_HULL, 0);
        hudInk(color, u, ld, lh, 0.075, vec3(0.75, 0.82, 0.92), 0.0, a);
        vec2 hc = vec2(lx + 0.045 * k + 0.1 * k, row2);
        float blink = danger > 0.5 ? 0.6 + 0.4 * pulse : 1.0;
        hudBar(color, u, hc, vec2(0.1 * k, 0.0038), slant, 8, hull, hull, hcol, 0.0, a * blink);
    }
    if (phase == HUD_PHASE_TUG) {
        float heat = hudR(bus, SH_H_BOSS_HEAT);
        vec3 hot = mix(vec3(1.0, 0.65, 0.2), red, smoothstep(0.6, 0.95, heat));
        float flick = heat > 0.85 ? 0.75 + 0.25 * step(0.5, fract(u.now * 0.4)) : 1.0;
        float rx = pc.x + ph.x - 0.03 * k;
        vec2 hc = vec2(rx - 0.1 * k, row2);
        hudBar(color, u, hc, vec2(0.1 * k, 0.0038), slant, 12, heat, heat, hot, 0.0, a * flick);
        float ld = hudLabel(u.p, vec2(hc.x - 0.105 * k, row2 + lh * 0.5), lh, 0.2, HUD_L_HEAT, 2);
        hudInk(color, u, ld, lh, 0.075, hot, 0.3, a);
        // Round pips: wins (gold) then losses (red)
        int tug = hudU(bus, HUD_H_BOSS_TUG);
        int won = tug & 15;
        int lost = (tug >> 4) & 15;
        int need = max((tug >> 8) & 15, 1);
        int lose = max((tug >> 12) & 15, 1);
        float px0 = hc.x - 0.17 * k;
        for (int i = 0; i < 8; i++) {
            if (i >= need + lose) break;
            bool isWin = i < need;
            vec2 c2 = vec2(px0 - float(i) * 0.012 * k, row2);
            float dd = hudDiamond(u.p, c2, 0.004 * k);
            bool on = isWin ? i < won : (i - need) < lost;
            vec3 pcol = isWin ? vec3(1.0, 0.82, 0.3) : red;
            hudOver(color, on ? pcol : pcol * 0.25, hudCover(dd, u.px) * a);
        }
    }
}

// ------------------------------------------------------------------ Combo and rank (right)

void hudCombo(sampler2D bus, Hud u, inout vec3 color) {
    float k = u.k;
    float R = u.aspect - 0.035 * k;
    if (u.p.x < R - 0.36 * k || u.p.y < 0.2 || u.p.y > 0.4) return;
    int count = hudU(bus, SH_H_COMBO_COUNT);
    if (count <= 0) return;
    float window = max(float(hudU(bus, HUD_H_COMBO_WINDOW)), 20.0);
    float age = hudAge(bus, SH_H_COMBO_HIT, u.now);
    if (age > window + 12.0) return;
    float a = u.fade * (1.0 - smoothstep(window, window + 12.0, age));
    int rank = hudU(bus, SH_H_COMBO_RANK);
    vec3 col = hudColor(bus, SH_H_COMBO_COLOR, hudRankColor(rank));
    float pop = hudPop(age, 8.0);
    float rankPop = hudPop(hudAge(bus, HUD_H_COMBO_RANK_AT, u.now), 14.0);
    // Slide in from the right on the first hits
    float enter = count <= 1 ? hudEaseBack(age / 8.0) : 1.0;
    vec2 off = vec2((1.0 - enter) * 0.25 * k, 0.0);
    Hud v = u;
    v.p = u.p - off;

    float y = 0.31;
    // Badge
    if (rank > 0) {
        hudRankBadge(color, v, vec2(R - 0.04 * k, y - 0.012), 0.033 * k, rank, col, rankPop, a);
    }
    // Count: big italic number, pops on each hit
    float nx = R - 0.1 * k - 0.012;
    float nh = 0.058 * k * (1.0 + 0.28 * pop);
    float nd = hudNumber(v.p, vec2(nx, y + 0.012), nh, 0.24, count, 1, 2);
    vec3 ink = mix(vec3(1.0), col, 0.3);
    ink = mix(ink, vec3(1.0), pop * 0.8);
    hudInk(color, v, nd, nh, 0.1, ink, 1.0 + pop, a);
    // Label under the number, the combo timer as its rule (drains until the combo drops)
    float lh = 0.0125 * k;
    float ly = y + 0.012 + 0.024 * k;
    float ld = hudLabel(v.p, vec2(nx + 0.004 * k, ly), lh, 0.24, HUD_L_COMBO, 2);
    hudInk(color, v, ld, lh, 0.085, col, 0.5, a);
    float left = clamp(1.0 - age / window, 0.0, 1.0);
    vec2 tc = vec2(nx - 0.07 * k, ly + 0.007);
    hudBar(color, v, tc, vec2(0.075 * k, 0.0018), 0.5, 1, left, left, col, 0.0, a);
    // Last hit damage: slides up and fades
    int dmg = hudU(bus, HUD_H_COMBO_DAMAGE);
    if (dmg > 0 && age < 30.0) {
        float dh = 0.016 * k;
        float rise = hudEaseOut(age / 10.0) * 0.008;
        vec2 dp = vec2(nx - 0.004 * k, y + 0.07 * k + 0.012 - rise);
        float da = a * (1.0 - smoothstep(18.0, 30.0, age));
        float dd = hudNumber(v.p, dp, dh, 0.24, dmg, 1, 2);
        dd = min(dd, hudChar(v.p, dp - vec2(hudTextWidth(hudDigits(dmg) + 1, dh), 0.0), dh, 0.24, HUD_G_PLUS));
        hudInk(color, v, dd, dh, 0.085, mix(vec3(1.0, 0.9, 0.6), vec3(1.0), pop), 0.6, da);
    }
}

// ------------------------------------------------------------------ Player bars (left)

void hudPlayer(sampler2D bus, Hud u, inout vec3 color) {
    float k = u.k;
    float L = 0.03 * k;
    if (u.p.x > L + 0.36 * k || u.p.y < 0.38 || u.p.y > 0.5) return;
    float hp = hudR(bus, SH_H_PLAYER_HP);
    int maxHp = max(hudU(bus, SH_H_PLAYER_HP_MAX), 2);
    float hitAge = hudAge(bus, SH_H_PLAYER_HIT, u.now);
    float flash = hudPop(hitAge, 8.0);
    float shake = sin(hitAge * 3.1) * 0.003 * hudPop(hitAge, 8.0) * k * u.glow;
    vec3 red = vec3(1.0, 0.25, 0.2);
    float pulse = 0.5 + 0.5 * sin(u.now * 0.6);
    float low = 1.0 - smoothstep(0.25, 0.35, hp);
    vec3 col = mix(vec3(0.35, 1.0, 0.6), red, max(low * (0.6 + 0.4 * pulse), flash));
    float a = u.fade;
    vec2 pc = vec2(L + 0.16 * k + shake, 0.425);
    vec2 ph = vec2(0.16 * k, 0.024);
    hudPanel(color, u, pc, ph, 0.35, col, a);
    float lh = 0.012 * k;
    float ld = hudLabel(u.p, vec2(pc.x - ph.x + 0.018 * k, 0.429), lh, 0.22, HUD_L_HP, 0);
    hudInk(color, u, ld, lh, 0.085, col, 0.5, a);
    int segs = clamp(maxHp / 2, 4, 20);
    vec2 bc = vec2(pc.x - 0.005 * k, 0.423);
    vec2 bh = vec2(0.085 * k, 0.0065);
    hudBar(color, u, bc, bh, 0.35, segs, hp, hp, col, flash, a);
    int cur = int(floor(hp * float(maxHp) + 0.5));
    float nh = 0.016 * k;
    float nx = bc.x + bh.x + 0.012 * k;
    float nd = hudNumber(u.p, vec2(nx, 0.431), nh, 0.22, cur, 1, 0);
    hudInk(color, u, nd, nh, 0.09, vec3(1.0), 0.4, a);
    int kind = hudU(bus, SH_H_PLAYER_GAUGE_KIND);
    if (kind > 0) {
        float g = hudR(bus, SH_H_PLAYER_GAUGE);
        int label = kind == HUD_GAUGE_OXYGEN ? HUD_L_O2 : kind == HUD_GAUGE_COLD ? HUD_L_COLD
                : kind == HUD_GAUGE_HEAT ? HUD_L_HEAT : HUD_L_STAMINA;
        vec3 gc = kind == HUD_GAUGE_OXYGEN ? vec3(0.45, 0.8, 1.0) : kind == HUD_GAUGE_COLD
                ? vec3(0.7, 0.9, 1.0) : kind == HUD_GAUGE_HEAT ? vec3(1.0, 0.6, 0.25) : vec3(1.0, 0.9, 0.4);
        float gy = 0.462;
        float gh = 0.0105 * k;
        float gl = hudLabel(u.p, vec2(L + 0.02 * k, gy + gh * 0.5), gh, 0.22, label, 0);
        hudInk(color, u, gl, gh, 0.08, gc, 0.3, a);
        float warn = g < 0.25 ? 0.6 + 0.4 * pulse : 1.0;
        hudBar(color, u, vec2(L + 0.14 * k, gy), vec2(0.08 * k, 0.0035), 0.35, 10, g, g, gc, 0.0, a * warn);
    }
}

// ------------------------------------------------------------------ Fishing gauge (bottom center)

// Pixel art sprites of the fishing gauge (textures/effect/fx_fishing_ui.png, nearest sampling),
// drawn at the vanilla automatic GUI scale. Each sprite: atlas x, y, width, height.
uniform sampler2D FishUiSampler;

const ivec4 HUD_FU_FRAME = ivec4(0, 0, 184, 9);          // tension track inside its frame
const ivec4 HUD_FU_SAFE = ivec4(0, 9, 182, 7);           // safe zone fill
const ivec4 HUD_FU_DANGER = ivec4(0, 16, 182, 7);        // danger zone fill (line about to snap)
const ivec4 HUD_FU_PROGRESS = ivec4(0, 23, 182, 5);      // progress track
const ivec4 HUD_FU_PROGRESS_FILL = ivec4(0, 28, 182, 5);
const ivec4 HUD_FU_HINT = ivec4(0, 33, 72, 9);           // "SHIFT REEL IN" key hint
const ivec4 HUD_FU_NEEDLE = ivec4(72, 33, 14, 22);       // fish riding the needle
const ivec2 HUD_FU_DIGITS = ivec2(86, 33);               // 0-9 then %, 5x5 cells, advance 6
const int HUD_FU_TRACK = 180;                            // inner pixels of the tension track
const float HUD_FU_DANGER_DEFAULT = 0.85;                // when the server sent no danger level

/** Pixel q of a sprite (transparent outside it). */
vec4 hudFishSprite(ivec4 s, ivec2 q) {
    if (q.x < 0 || q.y < 0 || q.x >= s.z || q.y >= s.w) return vec4(0.0);
    return texelFetch(FishUiSampler, s.xy + q, 0);
}

void hudFishOver(inout vec3 color, vec4 c, float a) {
    hudOver(color, c.rgb, c.a * a);
}

/** Vanilla automatic GUI scale: the largest that leaves at least 320x240 GUI pixels. */
int hudGuiScale(vec2 screen) {
    int s = 1;
    for (int i = 2; i <= 8; i++) {
        if (screen.x < 320.0 * float(i) || screen.y < 240.0 * float(i)) break;
        s = i;
    }
    return s;
}

void hudFishing(sampler2D bus, Hud u, inout vec3 color) {
    float k = u.k;
    vec2 screen = floor(vec2(u.aspect, 1.0) / u.px + 0.5);
    float fs = float(hudGuiScale(screen));
    ivec2 gui = ivec2(ceil(screen / fs));
    // Layout origin = the frame's top left (GUI pixels): centered like the hotbar, the key hint
    // ending just above the action bar line
    ivec2 o = ivec2(gui.x / 2 - 92, gui.y - 111);
    ivec2 q = ivec2(floor(u.p / u.px / fs)) - o;
    if (q.x < -48 || q.x > 240 || q.y < -14 || q.y > 40) return;
    float tension = hudR(bus, SH_H_FISH_TENSION);
    float lo = hudR(bus, SH_H_FISH_SAFE_LO);
    float hi = hudR(bus, SH_H_FISH_SAFE_HI);
    float progress = hudR(bus, SH_H_FISH_PROGRESS);
    float danger = hudR(bus, SH_H_FISH_DANGER);
    if (danger <= 0.0) danger = HUD_FU_DANGER_DEFAULT;
    int state = hudU(bus, SH_H_FISH_STATE);
    float warnAge = hudAge(bus, SH_H_FISH_WARN, u.now);
    float warn = hudPop(warnAge, 14.0);
    float a = u.fade;

    // Key hint
    hudFishOver(color, hudFishSprite(HUD_FU_HINT, q - ivec2(56, 30)), a);
    // Progress: track, fill over the inner rows, percent on the right
    ivec2 pq = q - ivec2(1, 11);
    vec4 pc = hudFishSprite(HUD_FU_PROGRESS, pq);
    int filled = int(floor(progress * float(HUD_FU_TRACK) + 0.5));
    if (pq.x >= 1 && pq.x <= HUD_FU_TRACK && pq.y >= 1 && pq.y <= 3 && pq.x <= filled) {
        pc = hudFishSprite(HUD_FU_PROGRESS_FILL, pq);
    }
    hudFishOver(color, pc, a);
    {
        int pct = clamp(int(floor(progress * 100.0 + 0.5)), 0, 100);
        int digits = pct >= 100 ? 3 : pct >= 10 ? 2 : 1;
        ivec2 tq = q - ivec2(185, 11);
        if (tq.x >= 0 && tq.y >= 0 && tq.y < 5) {
            int i = tq.x / 6;
            int cx = tq.x - i * 6;
            int glyph = -1;
            if (i < digits) {
                int div = i == digits - 1 ? 1 : i == digits - 2 ? 10 : 100;
                glyph = (pct / div) % 10;
            } else if (i == digits) {
                glyph = 10;
            }
            if (glyph >= 0 && cx < 5) {
                vec4 gc = texelFetch(FishUiSampler, HUD_FU_DIGITS + ivec2(glyph * 6 + cx, tq.y), 0);
                hudFishOver(color, gc, a);
            }
        }
    }
    // Tension track: frame, then the danger and safe zones over its inner pixels
    hudFishOver(color, hudFishSprite(HUD_FU_FRAME, q), a);
    ivec2 zq = q - ivec2(1, 1);
    if (zq.x >= 1 && zq.x <= HUD_FU_TRACK && zq.y >= 1 && zq.y <= 5) {
        float r = (float(zq.x) - 0.5) / float(HUD_FU_TRACK);
        if (r >= danger) {
            // Blinks while the needle is in it
            vec4 dc = hudFishSprite(HUD_FU_DANGER, zq);
            float blink = tension >= danger ? step(0.5, fract(u.now * 0.2)) : 0.0;
            dc.rgb = mix(dc.rgb, vec3(1.0, 0.85, 0.7), blink * 0.35 + warn * 0.4);
            hudFishOver(color, dc, a);
        } else if (r >= lo && r <= hi) {
            hudFishOver(color, hudFishSprite(HUD_FU_SAFE, zq), a);
        }
    }
    // Needle (stem in sprite column 7), jolting a pixel on the snap warning
    {
        int jolt = warn > 0.05 ? (fract(warnAge * 0.5) < 0.5 ? -1 : 1) : 0;
        int x = 2 + int(floor(clamp(tension, 0.0, 1.0) * float(HUD_FU_TRACK - 1) + 0.5)) - 7 + jolt;
        hudFishOver(color, hudFishSprite(HUD_FU_NEEDLE, q - ivec2(x, -12)), a);
    }
    // Pattern telegraph: arrows on the side the fish pulls (A/D), green once matched
    if ((state & 2) != 0) {
        vec2 tc = (vec2(o) + vec2(92.0, 4.5)) * fs * u.px;
        vec2 th = vec2(92.0, 4.5) * fs * u.px;
        int dir = (state >> 2) & 3;
        bool matched = (state & 4096) != 0;
        if (dir == 1 || dir == 2) {
            float side = dir == 1 ? -1.0 : 1.0;
            vec3 acol = matched ? vec3(0.4, 1.0, 0.55) : vec3(1.0, 0.85, 0.3);
            float blink = matched ? 1.0 : 0.55 + 0.45 * step(0.5, fract(u.now * 0.25));
            float ad = 1.0;
            for (int i = 0; i < 2; i++) {
                float ox = (th.x + 0.03 * k + float(i) * 0.016 * k) * side;
                vec2 aq = u.p - vec2(tc.x + ox, tc.y);
                aq.x *= side;
                // Chevron pointing outward
                float arm = 0.009 * k;
                ad = min(ad, hudSegment(aq, vec2(-arm * 0.6, -arm), vec2(arm * 0.4, 0.0)));
                ad = min(ad, hudSegment(aq, vec2(-arm * 0.6, arm), vec2(arm * 0.4, 0.0)));
            }
            float w = 0.0022 * k;
            color += acol * hudHalo(ad - w, 0.004) * 0.5 * u.glow * a * blink;
            hudOver(color, acol, hudCover(ad - w, u.px) * a * blink);
        }
    }
}

// ------------------------------------------------------------------ Result card (center right)

/**
 * Card number skin (H_CARD_GRADE bits from SH_CARD_SKIN_SHIFT, Harbor-Shop card_fx): the digits'
 * fill and glow. o = the number's baseline origin, h = its cap height.
 */
void hudCardSkinInk(inout vec3 color, Hud u, float d, float h, float weight, int skin, vec2 o, float a) {
    if (d > h) return;
    float w = h * weight;
    float edge = hudCover(d - w, u.px);
    float reach = 1.0 - smoothstep(0.45, 0.9, d / (hudCell(h) * HUD_RANGE));
    float v = clamp((o.y - u.p.y) / h, 0.0, 1.0);
    float x = (u.p.x - o.x) / h;
    vec3 fill;
    vec3 glowCol;
    float glow = 0.35;
    float spread = h * 0.1;
    if (skin == SH_CD_GOLD) {
        fill = mix(vec3(0.72, 0.42, 0.08), vec3(1.0, 0.93, 0.6), v);
        float band = exp(-pow((x + v * 0.5 - (fract(u.now * 0.01) * 8.0 - 1.5)) / 0.22, 2.0));
        fill += vec3(1.0, 0.95, 0.8) * band * 0.7;
        glowCol = vec3(1.0, 0.75, 0.3);
    } else if (skin == SH_CD_RAINBOW) {
        fill = 0.55 + 0.45 * cos(TAU * (x * 0.22 - u.now * 0.012 + vec3(0.0, 0.33, 0.67)));
        glowCol = fill;
    } else if (skin == SH_CD_NEON) {
        float core = hudCover(d - w * 0.45, u.px);
        float flicker = 0.85 + 0.15 * step(0.3, hash12(vec2(floor(u.now * 0.5), 3.0)));
        fill = mix(vec3(0.2, 0.95, 1.0), vec3(1.0), core) * flicker;
        glowCol = mix(vec3(0.2, 0.9, 1.0), vec3(1.0, 0.3, 0.9), 0.5 + 0.5 * sin(u.now * 0.05));
        glow = 0.9 * flicker;
        spread = h * 0.25;
    } else if (skin == SH_CD_FIRE) {
        float n = vnoise2(vec2(x * 3.0, v * 2.5 - u.now * 0.15));
        float heat = clamp(1.0 - v + (n - 0.5) * 0.6, 0.0, 1.0);
        fill = mix(vec3(1.0, 0.95, 0.55), vec3(1.0, 0.45, 0.08), smoothstep(0.2, 0.6, 1.0 - heat));
        fill = mix(fill, vec3(0.7, 0.08, 0.02), smoothstep(0.6, 1.0, 1.0 - heat));
        glowCol = vec3(1.0, 0.45, 0.1);
        glow = 0.6;
        spread = h * 0.18;
    } else if (skin == SH_CD_ICE) {
        fill = mix(vec3(0.5, 0.78, 1.0), vec3(0.95, 0.99, 1.0), v);
        vec2 cell = floor(vec2(x, v) * 7.0);
        float glint = step(0.93, hash12(cell + floor(u.now * 0.15)));
        fill = mix(fill, vec3(1.0), glint * 0.8);
        glowCol = vec3(0.6, 0.85, 1.0);
    } else {
        fill = mix(vec3(0.32, 0.18, 0.78), vec3(0.35, 0.62, 1.0), clamp(v + 0.25 * sin(x * 2.0 + u.now * 0.03), 0.0, 1.0));
        vec2 sc = vec2(x, v) * 12.0 + vec2(u.now * 0.02, 0.0);
        float star = step(0.9, hash12(floor(sc))) * smoothstep(0.35, 0.0, length(fract(sc) - 0.5));
        fill += vec3(1.0) * star;
        glowCol = vec3(0.6, 0.4, 1.0);
    }
    color += glowCol * glow * u.glow * hudHalo(d - w, spread) * reach * a;
    hudOver(color, fill, edge * a);
}

void hudCard(sampler2D bus, Hud u, inout vec3 color) {
    float k = u.k;
    if (u.p.y < 0.4 || u.p.y > 0.6 || u.p.x < u.aspect - 0.6 * k) return;
    int kind = hudU(bus, SH_H_CARD_KIND);
    if (kind <= 0) return;
    float age = hudAge(bus, SH_H_CARD_START, u.now);
    float T = float(HUD_CARD_TICKS);
    if (age > T) return;
    float slideIn = hudEaseBack(age / 10.0);
    float slideOut = hudEaseOut((age - (T - 14.0)) / 14.0);
    float off = (1.0 - slideIn) * 0.5 * k + slideOut * 0.6 * k;
    vec3 col = hudColor(bus, SH_H_CARD_COLOR, vec3(0.4, 0.9, 1.0));
    bool boss = kind == HUD_CARD_BOSS || kind == HUD_CARD_FAIL;
    if (kind == HUD_CARD_FAIL) col = vec3(0.75, 0.3, 0.3);
    float a = u.fade * (1.0 - slideOut * 0.6);
    vec2 c = vec2(u.aspect - 0.25 * k + off, 0.5);
    vec2 h = vec2(0.2 * k, 0.056);
    float slant = 0.3;
    float d = hudPanel(color, u, c, h, slant, col, a);
    // Shine sweep across the card on entry
    vec2 q = u.p - c;
    float sweep = (age - 6.0) / 14.0;
    if (sweep > 0.0 && sweep < 1.0) {
        float band = abs(q.x + q.y * 0.8 - mix(-h.x * 1.4, h.x * 1.4, sweep));
        color += mix(col, vec3(1.0), 0.6) * hudCover(d, u.px) * hudHalo(band, 0.012) * 0.45 * u.glow * a;
    }
    // Kind label chip above the card
    int label = kind == HUD_CARD_CATCH ? HUD_L_CATCH : kind == HUD_CARD_RECORD ? HUD_L_NEW_RECORD
            : kind == HUD_CARD_NEW ? HUD_L_NEW : kind == HUD_CARD_BOSS ? HUD_L_BOSS_CLEAR
            : kind == HUD_CARD_FAIL ? HUD_L_FAILED : HUD_L_RESULT;
    float lh = 0.012 * k;
    hudChip(color, u, vec2(c.x - h.x + 0.01 * k + h.y * slant, c.y - h.y - 0.002), lh, label, col, a);
    // Main number: catches send the size in mm, drawn as centimeters with one decimal
    int value = hudU(bus, SH_H_CARD_VALUE);
    int gradeRaw = hudU(bus, SH_H_CARD_GRADE);
    float nh = 0.05 * k;
    float countUp = hudEaseOut((age - 4.0) / 16.0);
    int shown = int(floor(float(value) * countUp + 0.5));
    vec2 no = vec2(c.x - h.x + 0.035 * k, c.y + 0.025);
    vec3 nink = mix(vec3(1.0), col, 0.2);
    // Big digits: lighter stroke and wider spacing than the default so neighbors and the
    // counters of 0/6/8/9 stay open (at weight 0.1 the ink is as wide as the advance)
    float nw = 0.075;
    float track = 1.15;
    if (boss) {
        hudInkClean(color, u, hudNumberTracked(u.p, no, nh, 0.24, shown, 1, 0, track), nh, nw, nink, 1.0, a);
    } else {
        int whole = shown / 10;
        float nd = hudNumberTracked(u.p, no, nh, 0.24, whole, 1, 0, track);
        float x1 = no.x + hudNumberWidth(hudDigits(whole), nh, track);
        float sh2 = nh * 0.6;
        nd = min(nd, hudChar(u.p, vec2(x1 - hudAdvance(sh2) * 0.1, no.y), sh2, 0.24, HUD_G_DOT));
        x1 += hudAdvance(sh2) * 0.75;
        nd = min(nd, hudNumber(u.p, vec2(x1, no.y), sh2, 0.24, shown - whole * 10, 1, 0));
        int skin = (gradeRaw >> SH_CARD_SKIN_SHIFT) & SH_CARD_SKIN_MASK;
        if (skin > 0) {
            hudCardSkinInk(color, u, nd, nh, nw, skin, no, a);
        } else {
            hudInkClean(color, u, nd, nh, nw, nink, 1.0, a);
        }
        float uh = nh * 0.36;
        x1 += hudAdvance(sh2) + 0.004 * k;
        float ud = min(hudChar(u.p, vec2(x1, no.y), uh, 0.24, HUD_G_A + 2),
                hudChar(u.p, vec2(x1 + hudAdvance(uh), no.y), uh, 0.24, HUD_G_A + 12));
        hudInkClean(color, u, ud, uh, 0.09, col, 0.4, a);
        // First catch of the species: extra NEW chip next to the kind label
        if ((gradeRaw & HUD_CARD_FIRST) != 0) {
            float blink = 0.75 + 0.25 * step(0.5, fract(u.now * 0.2));
            hudChip(color, u, vec2(c.x + h.x - 0.09 * k, c.y - h.y - 0.002), 0.012 * k, HUD_L_NEW, vec3(1.0, 0.85, 0.3), a * blink);
        }
    }
    // Grade: rank badge for boss results, else stars that pop in one by one
    // Boss cards: rank in bits 0-3; fishing cards: stars in bits 4-7 (grade in 0-3)
    int grade = boss ? gradeRaw & 15 : (gradeRaw >> 4) & 15;
    if (boss) {
        if (grade > 0) {
            float pop = age < 14.0 ? 0.0 : hudPop(age - 14.0, 14.0);
            float s = hudEaseBack((age - 12.0) / 8.0);
            if (s > 0.01) {
                hudRankBadge(color, u, vec2(c.x + h.x - 0.06 * k, c.y), 0.036 * k * s, grade, hudRankColor(grade), pop, a);
            }
        }
    } else {
        int slots = clamp(max(grade, 5), 1, 7);
        for (int i = 0; i < 7; i++) {
            if (i >= slots) break;
            float sAge = age - 12.0 - float(i) * 3.0;
            float s = i < grade ? hudEaseBack(sAge / 6.0) : 1.0;
            // Not popped in yet: at scale 0 the star's distance is 0 everywhere and the whole
            // card area was painted in the star color (a white box for common catches)
            if (s < 0.02) continue;
            vec2 sc = vec2(c.x + h.x - 0.03 * k - float(slots - 1 - i) * 0.024 * k, c.y + 0.012);
            float sd = hudStar((u.p - sc) / max(s, 0.01), 0.0095 * k) * s;
            bool on = i < grade;
            vec3 scol = on ? mix(col, vec3(1.0, 0.95, 0.7), 0.4) : vec3(0.18, 0.22, 0.3);
            if (on) color += scol * hudHalo(sd, 0.004) * 0.4 * u.glow * a;
            hudOver(color, scol, hudCover(sd, u.px) * a);
        }
    }
}

// Sailing gauge (needs the slot readers above)
#include <harbor:fx_hud_ship.glsl>

/** Draws the HUD over the finished frame. */
void hudScreen(sampler2D bus, Scene s, float aspect, inout vec3 color) {
    float px = max(fwidth(s.uv.y), 1e-5);
    if ((s.flags & SH_F_HUD) == 0) return;
    int widgets = hudU(bus, SH_H_WIDGETS);
    if (widgets == 0) return;
    Hud u;
    u.p = vec2(s.uv.x * aspect, 1.0 - s.uv.y);
    u.px = px;
    u.aspect = aspect;
    u.now = s.now;
    u.glow = s.intensity >= 2.0 ? 1.0 : 0.5;
    u.fade = s.fade;
    u.k = clamp(aspect / 1.6, 0.65, 1.0);
    if ((widgets & SH_W_BOSS) != 0) hudBoss(bus, u, color);
    if ((widgets & SH_W_PLAYER) != 0) hudPlayer(bus, u, color);
    if ((widgets & SH_W_FISHING) != 0) hudFishing(bus, u, color);
    if ((widgets & SH_W_COMBO) != 0) hudCombo(bus, u, color);
    if ((widgets & SH_W_CARD) != 0) hudCard(bus, u, color);
    if ((widgets & SH_W_SHIP) != 0) hudShip(bus, u, color);
}
#endif
