#ifndef HARBOR_FX_HUD_GLSL
#define HARBOR_FX_HUD_GLSL
#include <harbor:fx_generic.glsl>
#include <harbor:fx_hud_pixel.glsl>

// Screen HUD drawn by the overlay pass in place of vanilla looking UI (boss bar, player bars,
// fishing gauge, combo/rank, result cards). Block: SH_HUD_BASE .. + SH_HUD_SIZE (flag SH_F_HUD),
// widget bits in SH_H_WIDGETS. Overlay pass only: drawn last, above impact frames, so it stays
// readable. Pixel art in GUI pixels at the vanilla GUI scale, in the style of the fishing gauge
// sprites (fx_hud_pixel.glsl); Korean names stay vanilla (the boss bar title is kept with an
// invisible bar style, see docs/boss.md).
//
// Slots past SH_H_FREE and the timing constants mirror Core api/FxHud.java (checked by a test).

const int HUD_H_BOSS_TIME = 33;    // remaining seconds
const int HUD_H_BOSS_MARK = 34;    // threshold mark on the HP bar (ratio, 0 none)
const int HUD_H_BOSS_TUG = 35;     // tug rounds: won 0-3, lost 4-7, wins needed 8-11, losses 12-15
const int HUD_H_COMBO_WINDOW = 36; // ticks a combo stays alive after a hit
const int HUD_H_COMBO_DAMAGE = 37; // damage of the last hit
const int HUD_H_GUI_SCALE = 39;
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

// Frame where the vanilla boss bar sits (its title stays vanilla, 9 px above). Rows under it:
// phase pips, ENRAGED / WEAK POINT chips and the timer; HULL (left) and HEAT (right); tug rounds.
void hudBoss(sampler2D bus, Hud u, inout vec3 color) {
    Px x = uiSetup(u);
    int state = hudU(bus, SH_H_BOSS_STATE);
    int segs = state & 255;
    if (segs == 0) segs = 10;
    // Whole, equal cells: the inner width is segs cells of about 180 px in total
    int cell = clamp(181 / segs, 3, 60);
    int iw = segs * cell - 1;
    int fw = iw + 4;
    ivec2 o = ivec2(x.gui.x / 2 - fw / 2, 11);
    ivec2 q = x.g - o;
    if (q.x < -6 || q.x > fw + 32 || q.y < -2 || q.y > 36) return;
    float hp = hudR(bus, SH_H_BOSS_HP);
    float shield = hudR(bus, SH_H_BOSS_SHIELD);
    int phase = (state >> 8) & 15;
    bool enraged = (state & HUD_STATE_ENRAGED) != 0;
    bool weak = (state & HUD_STATE_WEAK) != 0;
    vec3 theme = hudColor(bus, SH_H_BOSS_COLOR, vec3(0.36, 0.88, 0.9));
    float hitAge = hudAge(bus, SH_H_BOSS_HIT, u.now);
    // Damage trail: holds, then drains (the server re-bases it on each hit)
    float drain = smoothstep(0.0, 1.0, clamp((hitAge - float(HUD_TRAIL_DELAY)) / float(HUD_TRAIL_TICKS), 0.0, 1.0));
    float trail = max(hp, mix(hudR(bus, SH_H_BOSS_TRAIL), hp, drain));
    float flash = hudPop(hitAge, 6.0);
    float pulse = 0.5 + 0.5 * sin(u.now * 0.55);
    float blink = step(0.5, fract(u.now * 0.15));
    float a = x.a;
    bool low = hp < 0.25;
    // Enraged or low: the red fill, throbbing brighter (mixing the theme into red went grey)
    UiPal pal = low || enraged ? uiMix(uiRed(), uiFlash(uiRed(), 1.0), 0.25 * pulse) : uiTone(theme);

    // HP frame, jolting on hits
    ivec2 f = q - ivec2(uiJolt(flash, hitAge), 0);
    float rage = enraged ? 0.55 + 0.35 * pulse : 0.0;
    uiPanel(color, f, ivec2(fw, 9), mix(UI_RIM, uiRed().hi, rage), mix(UI_RIM, uiRed().mid, rage), a);
    ivec2 iq = f - ivec2(2, 2);
    if (uiIn(iq, ivec2(iw, 5))) {
        int n = int(floor(hp * float(iw) + 0.5));
        int tn = int(floor(trail * float(iw) + 0.5));
        if (iq.x < n) {
            uiFillPx(color, iq, 5, uiFlash(pal, flash), a);
        } else if (iq.x < tn) {
            uiFillPx(color, iq, 5, uiWarm(), a);
        }
        if (segs > 1 && (iq.x + 1) % cell == 0) {
            hudOver(color, UI_TRACK, 0.45 * a);
        }
        // Shield (boss not hooked yet): hatched glass over the bar
        int sn = int(floor(shield * float(iw) + 0.5));
        int walk = int(floor(u.now * 0.5));
        if (iq.x < sn && ((iq.x + iq.y + walk) & 3) < 2) {
            hudOver(color, UI_ICE, 0.6 * a);
        }
    }
    // Threshold mark: a white column through the bar and a notch under the frame
    float mark = hudR(bus, HUD_H_BOSS_MARK);
    if (mark > 0.001 && mark < 0.999) {
        int mx = 2 + int(floor(mark * float(iw)));
        if ((f.x == mx && f.y >= 1 && f.y <= 7) || (f.y == 9 && abs(f.x - mx) <= 1) || (f.y == 10 && f.x == mx)) {
            hudOver(color, UI_WHITE, 0.95 * a);
        }
    }
    // HP percent on the right
    int pct = int(ceil(hp * 100.0 - 0.001));
    if (hp > 0.0 && pct == 0) pct = 1;
    vec3 ink = mix(UI_WHITE, pal.hi, flash);
    uiNumber(color, f - ivec2(fw + 3, 2), pct, 1, 1, ink, a);
    uiChar(color, f - ivec2(fw + 3 + uiNumberWidth(pct, 1), 2), HUD_G_PERCENT, 1, ink, a);

    // Row 2: phase pips, chips, timer
    for (int i = 0; i < 3; i++) {
        UiPal dp = i < phase ? (i == phase - 1 ? uiFlash(pal, 0.25 * pulse) : pal) : uiDim();
        uiDiamond(color, q - ivec2(3 + i * 8, 14), 3, dp, a);
    }
    int chipX = 26;
    if (enraged) {
        uiChip(color, q - ivec2(chipX, 11), HUD_L_ENRAGED, mix(uiRed().hi, UI_WHITE, 0.3 * pulse), a);
        chipX += uiChipWidth(HUD_L_ENRAGED) + 2;
    }
    if (weak) {
        uiChip(color, q - ivec2(chipX, 11), HUD_L_WEAK_POINT, uiGold().hi, a * (0.6 + 0.4 * blink));
    }
    int secs = hudU(bus, HUD_H_BOSS_TIME);
    if (secs > 0) {
        int mins = secs / 60;
        int rem = secs - mins * 60;
        vec3 tcol = secs <= 30 ? mix(UI_WHITE, uiRed().hi, pulse) : UI_ICE;
        int mw = uiNumberWidth(mins, 1);
        int cw = uiGlyphW(HUD_G_COLON);
        int w = mw + cw + uiNumberWidth(rem, 2);
        ivec2 t = q - ivec2(fw - w, 12);
        uiNumber(color, t, mins, 1, 1, tcol, a);
        uiChar(color, t - ivec2(mw, 0), HUD_G_COLON, 1, tcol, a);
        uiNumber(color, t - ivec2(mw + cw, 0), rem, 2, 1, tcol, a);
    }

    // Row 3: ship hull (left) and the tug heat (right)
    float hull = hudR(bus, SH_H_BOSS_HULL);
    if (hull > 0.0) {
        bool danger = hull < 0.3;
        float hb = danger ? 0.6 + 0.4 * blink : 1.0;
        uiLabel(color, q - ivec2(0, 22), HUD_L_HULL, 1, danger ? uiRed().hi : UI_ICE, a);
        uiBar(color, q - ivec2(26, 22), ivec2(uiSegWidth(8), 5), hull, hull, danger ? uiRed() : uiBlue(), 8, a * hb);
    }
    // Counter phase: the boss's posture gauge (full opens the weak point; proposed)
    if (phase == HUD_PHASE_FIGHT) {
        float pst = hudR(bus, SH_H_BOSS_HEAT);
        if (pst > 0.0) {
            UiPal pc = uiMix(uiBlue(), uiGold(), smoothstep(0.5, 0.8, pst));
            float pf = pst >= 0.8 ? 0.75 + 0.25 * step(0.5, fract(u.now * 0.4)) : 1.0;
            int pw = uiSegWidth(12);
            uiBar(color, q - ivec2(fw - pw, 22), ivec2(pw, 5), pst, pst, pc, 12, a * pf);
            uiLabel(color, q - ivec2(fw - pw - 3 - uiLabelWidth(HUD_L_WEAK_POINT), 22), HUD_L_WEAK_POINT, 1, pc.hi, a);
        }
    }
    if (phase == HUD_PHASE_TUG) {
        float heat = hudR(bus, SH_H_BOSS_HEAT);
        UiPal hot = uiMix(uiGold(), uiRed(), smoothstep(0.6, 0.95, heat));
        float flick = heat > 0.85 ? 0.75 + 0.25 * step(0.5, fract(u.now * 0.4)) : 1.0;
        int hw = uiSegWidth(12);
        uiBar(color, q - ivec2(fw - hw, 22), ivec2(hw, 5), heat, heat, hot, 12, a * flick);
        uiLabel(color, q - ivec2(fw - hw - 3 - uiLabelWidth(HUD_L_TUG), 22), HUD_L_TUG, 1, hot.hi, a);
        // Round pips under the heat bar, right aligned: wins (gold) then losses (red)
        int tug = hudU(bus, HUD_H_BOSS_TUG);
        int won = tug & 15;
        int lost = (tug >> 4) & 15;
        int need = max((tug >> 8) & 15, 1);
        int lose = max((tug >> 12) & 15, 1);
        int total = min(need + lose, 8);
        for (int i = 0; i < 8; i++) {
            if (i >= total) break;
            bool isWin = i < need;
            bool on = isWin ? i < won : (i - need) < lost;
            UiPal pp = isWin ? uiGold() : uiRed();
            if (!on) pp = uiDim();
            uiDiamond(color, q - ivec2(fw - 3 - (total - 1 - i) * 7, 32), 2, pp, a);
        }
    }
}

// ------------------------------------------------------------------ Combo and rank (right)

void hudCombo(sampler2D bus, Hud u, inout vec3 color) {
    Px x = uiSetup(u);
    int count = hudU(bus, SH_H_COMBO_COUNT);
    if (count <= 0) return;
    float window = max(float(hudU(bus, HUD_H_COMBO_WINDOW)), 20.0);
    float age = hudAge(bus, SH_H_COMBO_HIT, u.now);
    if (age > window + 12.0) return;
    // Slide in from the right on the first hits
    float enter = count <= 1 ? hudEaseBack(age / 8.0) : 1.0;
    ivec2 o = ivec2(x.gui.x - 8 + int((1.0 - enter) * 110.0), x.gui.y / 2 - 72);
    ivec2 q = x.g - o;
    if (q.x < -140 || q.x > 12 || q.y < -14 || q.y > 46) return;
    float a = x.a * (1.0 - smoothstep(window, window + 12.0, age));
    int rank = hudU(bus, SH_H_COMBO_RANK);
    // Snapped to the nearest pack bar color: badge rim, label and timer share one family
    UiPal cp = uiTone(hudColor(bus, SH_H_COMBO_COLOR, hudRankColor(rank)));
    vec3 col = cp.mid;
    float pop = hudPop(age, 8.0);
    float rankPop = hudPop(hudAge(bus, HUD_H_COMBO_RANK_AT, u.now), 14.0);
    // Badge on the right
    if (rank > 0) {
        uiBadge(color, q - ivec2(-27, 0), rank, col, rankPop, u.now, a);
    }
    // Count at 3x (4x right after a hit), bottom right aligned left of the badge
    int m = pop > 0.45 ? 4 : 3;
    int right = -32;
    ivec2 c = q - ivec2(right - uiNumberWidth(count, 1) * m, 20 - 5 * m);
    vec3 ink = mix(mix(UI_WHITE, cp.hi, 0.25), UI_WHITE, pop * 0.8);
    uiNumber(color, c, count, 1, m, ink, a);
    // Label and the combo timer under it (drains until the combo drops)
    uiLabel(color, q - ivec2(right - uiLabelWidth(HUD_L_COMBO), 23), HUD_L_COMBO, 1, cp.hi, a);
    float left = clamp(1.0 - age / window, 0.0, 1.0);
    uiBar(color, q - ivec2(right - 52, 30), ivec2(52, 3), left, left, cp, 1, a);
    // Last hit damage: rises and fades
    int dmg = hudU(bus, HUD_H_COMBO_DAMAGE);
    if (dmg > 0 && age < 30.0) {
        int rise = int(hudEaseOut(age / 10.0) * 4.0);
        float da = a * (1.0 - smoothstep(18.0, 30.0, age));
        int w = uiNumberWidth(dmg, 1);
        ivec2 d = q - ivec2(right - w, 37 - rise);
        vec3 dc = mix(uiGold().hi, UI_WHITE, pop);
        uiNumber(color, d, dmg, 1, 1, dc, da);
        uiChar(color, d + ivec2(uiGlyphW(HUD_G_PLUS), 0), HUD_G_PLUS, 1, dc, da);
    }
}

// ------------------------------------------------------------------ Player bars (left)

void hudPlayer(sampler2D bus, Hud u, inout vec3 color) {
    Px x = uiSetup(u);
    int kind = hudU(bus, SH_H_PLAYER_GAUGE_KIND);
    int maxHp = max(hudU(bus, SH_H_PLAYER_HP_MAX), 2);
    int segs = clamp(maxHp / 2, 4, 20);
    // Bars of equal cells: the panel widens with the longer bar, numbers right of it
    int hpW = uiSegWidth(segs);
    int gW = kind > 0 ? uiSegWidth(10) : 0;
    int numX = 47 + max(hpW, gW) + 3;
    ivec2 size = ivec2(numX + 17 + 5, kind > 0 ? 22 : 13);
    ivec2 o = ivec2(6, x.gui.y / 2 - 14);
    ivec2 q = x.g - o;
    if (q.x < -2 || q.x > size.x + 2 || q.y < 0 || q.y > size.y) return;
    float hp = hudR(bus, SH_H_PLAYER_HP);
    float hitAge = hudAge(bus, SH_H_PLAYER_HIT, u.now);
    float flash = hudPop(hitAge, 8.0);
    float pulse = 0.5 + 0.5 * sin(u.now * 0.6);
    float a = x.a;
    q.x -= uiJolt(flash, hitAge);
    bool low = hp < 0.3;
    UiPal pal = low ? uiMix(uiRed(), uiFlash(uiRed(), 1.0), 0.3 * pulse) : uiGreen();
    pal = uiFlash(pal, flash);
    uiPanelPlain(color, q, size, a);
    // HP row
    uiLabel(color, q - ivec2(5, 4), HUD_L_HP, 1, low ? uiRed().hi : uiGreen().hi, a);
    uiBar(color, q - ivec2(47, 4), ivec2(hpW, 5), hp, hp, pal, segs, a);
    int cur = int(floor(hp * float(maxHp) + 0.5));
    uiNumber(color, q - ivec2(numX, 4), cur, 1, 1, UI_WHITE, a);
    // Secondary gauge row: oxygen, cold, heat or stamina
    if (kind > 0) {
        float g = hudR(bus, SH_H_PLAYER_GAUGE);
        int label = kind == HUD_GAUGE_OXYGEN ? HUD_L_O2 : kind == HUD_GAUGE_COLD ? HUD_L_COLD
                : kind == HUD_GAUGE_HEAT ? HUD_L_HEAT : HUD_L_STAMINA;
        UiPal kp = kind == HUD_GAUGE_OXYGEN ? uiBlue() : kind == HUD_GAUGE_COLD ? uiGray() : uiGold();
        vec3 gc = kp.hi;
        UiPal gp = g < 0.25 ? uiRed() : kp;
        float warn = g < 0.25 ? 0.6 + 0.4 * pulse : 1.0;
        uiLabel(color, q - ivec2(5, 13), label, 1, gc, a);
        uiBar(color, q - ivec2(47, 13), ivec2(gW, 5), g, g, gp, 10, a * warn);
        uiNumber(color, q - ivec2(numX, 13), int(floor(g * 100.0 + 0.5)), 1, 1, UI_ICE, a);
    }
}

// ------------------------------------------------------------------ Fishing gauge (bottom center)

// Sprites from the UI atlas, centered like the hotbar with the key hint ending just above the
// action bar line. The pattern telegraph arrows stay vector chevrons beside the track.
const int HUD_FU_TRACK = 180;                // inner pixels of the tension track
const float HUD_FU_DANGER_DEFAULT = 0.85;    // when the server sent no danger level

void hudFishing(sampler2D bus, Hud u, inout vec3 color) {
    Px x = uiSetup(u);
    // Layout origin = the frame's top left
    ivec2 o = ivec2(x.gui.x / 2 - 92, x.gui.y - 111);
    ivec2 q = x.g - o;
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
    float a = x.a;

    // Key hint: center the crouch chip and reel action together
    int hintX = (184 - 38 - uiLabelWidth(HUD_L_REEL_IN)) / 2;
    uiOver(color, uiSprite(UI_HINT, q - ivec2(hintX, 30)), a);
    hudOver(color, uiGreen().hi, uiLabelAt(q - ivec2(hintX + (35 - uiLabelWidth(HUD_L_CROUCH)) / 2, 32), HUD_L_CROUCH, 1) * a);
    hudOver(color, UI_WHITE, uiLabelAt(q - ivec2(hintX + 38, 32), HUD_L_REEL_IN, 1) * a);
    // Progress: track, fill over the inner rows, percent on the right
    ivec2 pq = q - ivec2(1, 11);
    vec4 pc = uiSprite(UI_PROGRESS, pq);
    int filled = int(floor(progress * float(HUD_FU_TRACK) + 0.5));
    if (pq.x >= 1 && pq.x <= HUD_FU_TRACK && pq.y >= 1 && pq.y <= 3 && pq.x <= filled) {
        pc = uiSprite(UI_PROGRESS_FILL, pq);
    }
    uiOver(color, pc, a);
    int pct = clamp(int(floor(progress * 100.0 + 0.5)), 0, 100);
    hudOver(color, UI_WHITE, uiNumberAt(q - ivec2(185, 11), pct, 1, 1) * a);
    hudOver(color, UI_WHITE, uiGlyphAt(q - ivec2(185 + uiNumberWidth(pct, 1), 11), HUD_G_PERCENT, 1) * a);
    // Tension track: frame, then the danger and safe zones over its inner pixels
    uiOver(color, uiSprite(UI_FRAME, q), a);
    ivec2 zq = q - ivec2(1, 1);
    if (zq.x >= 1 && zq.x <= HUD_FU_TRACK && zq.y >= 1 && zq.y <= 5) {
        float r = (float(zq.x) - 0.5) / float(HUD_FU_TRACK);
        if (r >= danger) {
            // Blinks while the needle is in it
            vec4 dc = uiSprite(UI_DANGER, zq);
            float blink = tension >= danger ? step(0.5, fract(u.now * 0.2)) : 0.0;
            dc.rgb = mix(dc.rgb, uiGold().hi, blink * 0.35 + warn * 0.4);
            uiOver(color, dc, a);
        } else if (r >= lo && r <= hi) {
            uiOver(color, uiSprite(UI_SAFE, zq), a);
        }
    }
    // Needle (stem in sprite column 7), jolting a pixel on the snap warning
    int nx = 2 + int(floor(clamp(tension, 0.0, 1.0) * float(HUD_FU_TRACK - 1) + 0.5)) - 7 + uiJolt(warn, warnAge);
    uiOver(color, uiSprite(UI_NEEDLE, q - ivec2(nx, -12)), a);
    // Pattern telegraph: arrows on the side the fish pulls (A/D), green once matched
    if ((state & 2) != 0) {
        // Sized in GUI pixels so the chevrons scale with the gauge
        vec2 tc = uiToHud(u, vec2(o) + vec2(92.0, 4.5));
        vec2 th = uiToHud(u, vec2(92.0, 4.5));
        float gu = uiToHud(u, vec2(1.0)).x;
        int dir = (state >> 2) & 3;
        bool matched = (state & 4096) != 0;
        if (dir == 1 || dir == 2) {
            float side = dir == 1 ? -1.0 : 1.0;
            vec3 acol = matched ? uiGreen().hi : uiGold().hi;
            float blink = matched ? 1.0 : 0.55 + 0.45 * step(0.5, fract(u.now * 0.25));
            float ad = 1.0;
            for (int i = 0; i < 2; i++) {
                float ox = (th.x + (8.0 + float(i) * 4.3) * gu) * side;
                vec2 aq = u.p - vec2(tc.x + ox, tc.y);
                aq.x *= side;
                // Chevron pointing outward
                float arm = 2.4 * gu;
                ad = min(ad, hudSegment(aq, vec2(-arm * 0.6, -arm), vec2(arm * 0.4, 0.0)));
                ad = min(ad, hudSegment(aq, vec2(-arm * 0.6, arm), vec2(arm * 0.4, 0.0)));
            }
            float w = 0.6 * gu;
            color += acol * hudHalo(ad - w, 1.1 * gu) * 0.5 * u.glow * a * blink;
            hudOver(color, acol, hudCover(ad - w, u.px) * a * blink);
        }
    }
}

// Result card and sailing gauge (need the slot readers above)
#include <harbor:fx_hud_card.glsl>
#include <harbor:fx_hud_ship.glsl>
#include <harbor:fx_minimap.glsl>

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
    u.guiScale = hudU(bus, HUD_H_GUI_SCALE);
    u.k = clamp(aspect / 1.6, 0.65, 1.0);
    if ((widgets & SH_W_MAP) != 0) hudMinimap(bus, s, u, widgets, color);
    if ((widgets & SH_W_BOSS) != 0) hudBoss(bus, u, color);
    if ((widgets & SH_W_PLAYER) != 0) hudPlayer(bus, u, color);
    if ((widgets & SH_W_FISHING) != 0) hudFishing(bus, u, color);
    if ((widgets & SH_W_COMBO) != 0) hudCombo(bus, u, color);
    if ((widgets & SH_W_CARD) != 0) hudCard(bus, u, color);
    if ((widgets & SH_W_SHIP) != 0) hudShip(bus, u, color);
}
#endif
