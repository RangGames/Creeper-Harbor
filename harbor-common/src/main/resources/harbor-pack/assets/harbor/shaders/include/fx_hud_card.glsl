#ifndef HARBOR_FX_HUD_CARD_GLSL
#define HARBOR_FX_HUD_CARD_GLSL
#include <harbor:fx_hud_pixel.glsl>

// Result card (SH_W_CARD, center right): slides in from the right for HUD_CARD_TICKS. A kind chip
// over the frame, the big number (catches: size in mm drawn as centimeters with one decimal), then
// stars (fishing, popping in one by one) or the rank badge (boss results). Included by fx_hud.glsl
// after its slot readers.

/**
 * Card number skin (H_CARD_GRADE bits from SH_CARD_SKIN_SHIFT, Harbor-Shop card_fx): fill color of
 * a number pixel. x = position along the number in text heights, v = 0 bottom .. 1 top.
 */
vec3 hudCardSkin(int skin, float x, float v, float now) {
    if (skin == SH_CD_GOLD) {
        vec3 fill = mix(vec3(0.72, 0.42, 0.08), vec3(1.0, 0.93, 0.6), v);
        float band = step(abs(x + v * 0.5 - (fract(now * 0.01) * 8.0 - 1.5)), 0.2);
        return mix(fill, vec3(1.0, 0.97, 0.85), band * 0.75);
    }
    if (skin == SH_CD_RAINBOW) {
        return 0.55 + 0.45 * cos(TAU * (floor(x * 4.0) / 4.0 * 0.22 - now * 0.012 + vec3(0.0, 0.33, 0.67)));
    }
    if (skin == SH_CD_NEON) {
        float flicker = 0.85 + 0.15 * step(0.3, hash12(vec2(floor(now * 0.5), 3.0)));
        return mix(vec3(0.2, 0.95, 1.0), mix(vec3(1.0, 0.3, 0.9), vec3(1.0), 0.6), step(0.5, v)) * flicker;
    }
    if (skin == SH_CD_FIRE) {
        float n = vnoise2(vec2(x * 3.0, v * 2.5 - now * 0.15));
        float heat = clamp(1.0 - v + (n - 0.5) * 0.6, 0.0, 1.0);
        vec3 fill = mix(vec3(1.0, 0.95, 0.55), vec3(1.0, 0.45, 0.08), step(0.4, 1.0 - heat));
        return mix(fill, vec3(0.7, 0.08, 0.02), step(0.75, 1.0 - heat));
    }
    if (skin == SH_CD_ICE) {
        vec3 fill = mix(vec3(0.5, 0.78, 1.0), vec3(0.95, 0.99, 1.0), step(0.5, v));
        float glint = step(0.93, hash12(floor(vec2(x, v) * 7.0) + floor(now * 0.15)));
        return mix(fill, vec3(1.0), glint * 0.8);
    }
    vec3 fill = mix(vec3(0.32, 0.18, 0.78), vec3(0.35, 0.62, 1.0), clamp(v + 0.25 * sin(x * 2.0 + now * 0.03), 0.0, 1.0));
    float star = step(0.93, hash12(floor(vec2(x, v) * 6.0 + vec2(floor(now * 0.1), 0.0))));
    return mix(fill, vec3(1.0), star);
}

void hudCard(sampler2D bus, Hud u, inout vec3 color) {
    Px x = uiSetup(u);
    int kind = hudU(bus, SH_H_CARD_KIND);
    if (kind <= 0) return;
    float age = hudAge(bus, SH_H_CARD_START, u.now);
    float T = float(HUD_CARD_TICKS);
    if (age > T) return;
    float slideIn = hudEaseBack(age / 10.0);
    float slideOut = hudEaseOut((age - (T - 14.0)) / 14.0);
    ivec2 size = ivec2(132, 42);
    int off = int((1.0 - slideIn) * 150.0 + slideOut * 160.0);
    ivec2 o = ivec2(x.gui.x - 6 - size.x + off, x.gui.y / 2 - 30);
    ivec2 q = x.g - o;
    if (q.x < -2 || q.x > size.x + 2 || q.y < -10 || q.y > size.y + 2) return;
    vec3 col = hudColor(bus, SH_H_CARD_COLOR, vec3(0.4, 0.9, 1.0));
    bool boss = kind == HUD_CARD_BOSS || kind == HUD_CARD_FAIL;
    // Grade color snapped to the nearest pack bar color (failures are red)
    UiPal cpal = kind == HUD_CARD_FAIL ? uiRed() : uiTone(col);
    col = cpal.mid;
    float a = x.a * (1.0 - slideOut * 0.6);
    uiPanel(color, q, size, UI_WHITE, mix(UI_ICE, cpal.mid, 0.35), a);
    // Shine sweep across the card on entry
    float sweep = (age - 6.0) / 14.0;
    if (sweep > 0.0 && sweep < 1.0 && uiIn(q - 2, size - 4)) {
        float band = abs(float(q.x + q.y) - mix(-20.0, float(size.x + size.y), sweep));
        hudOver(color, mix(cpal.hi, UI_WHITE, 0.7), step(band, 2.5) * 0.35 * a);
    }
    // Kind chip above the frame
    int label = kind == HUD_CARD_CATCH ? HUD_L_CATCH : kind == HUD_CARD_RECORD ? HUD_L_NEW_RECORD
            : kind == HUD_CARD_NEW ? HUD_L_NEW : kind == HUD_CARD_BOSS ? HUD_L_BOSS_CLEAR
            : kind == HUD_CARD_FAIL ? HUD_L_FAILED : HUD_L_RESULT;
    uiChip(color, q - ivec2(3, -9), label, cpal.hi, a);
    // Main number, counting up
    int value = hudU(bus, SH_H_CARD_VALUE);
    int gradeRaw = hudU(bus, SH_H_CARD_GRADE);
    float countUp = hudEaseOut((age - 4.0) / 16.0);
    int shown = int(floor(float(value) * countUp + 0.5));
    vec3 ink = mix(UI_WHITE, cpal.hi, 0.15);
    // Boss cards: rank in bits 0-3; fishing cards: stars in bits 4-7 (grade in 0-3)
    int grade = boss ? gradeRaw & 15 : (gradeRaw >> 4) & 15;
    if (boss) {
        uiNumber(color, q - ivec2(7, 10), shown, 1, 3, ink, a);
        if (grade > 0) {
            float pop = age < 14.0 ? 0.0 : hudPop(age - 14.0, 14.0);
            if (age >= 12.0) uiBadge(color, q - ivec2(size.x - 33, 7), grade, hudRankColor(grade), pop, u.now, a);
        }
        return;
    }
    int whole = shown / 10;
    int tenth = shown - whole * 10;
    ivec2 n0 = ivec2(7, 8);
    int x1 = n0.x + uiNumberWidth(whole, 1) * 3 + 2;
    int x2 = x1 + 3 + 2;
    float cov = uiNumberAt(q - n0, whole, 1, 3);
    cov = max(cov, uiGlyphAt(q - ivec2(x1, n0.y), HUD_G_DOT, 3));
    cov = max(cov, uiNumberAt(q - ivec2(x2, n0.y + 5), tenth, 1, 2));
    float sh = uiNumberAt(q - n0 - 2, whole, 1, 3);
    sh = max(sh, uiGlyphAt(q - ivec2(x1 + 2, n0.y + 2), HUD_G_DOT, 3));
    sh = max(sh, uiNumberAt(q - ivec2(x2 + 1, n0.y + 6), tenth, 1, 2));
    int skin = (gradeRaw >> SH_CARD_SKIN_SHIFT) & SH_CARD_SKIN_MASK;
    vec3 fill = ink;
    if (skin > 0) {
        float v = 1.0 - clamp(float(q.y - n0.y) / 14.0, 0.0, 1.0);
        fill = hudCardSkin(skin, float(q.x - n0.x) / 15.0, v, u.now);
    }
    uiInk(color, cov, sh, fill, a);
    // Unit
    ivec2 cm = q - ivec2(x2 + 12, n0.y + 10);
    float ucov = max(uiGlyphAt(cm, HUD_G_A + 2, 1), uiGlyphAt(cm - ivec2(6, 0), HUD_G_A + 12, 1));
    hudOver(color, cpal.hi, ucov * a);
    // First catch of the species: NEW chip at the right, over the frame
    if ((gradeRaw & HUD_CARD_FIRST) != 0) {
        float blink = 0.7 + 0.3 * step(0.5, fract(u.now * 0.2));
        uiChip(color, q - ivec2(size.x - 3 - uiChipWidth(HUD_L_NEW), -9), HUD_L_NEW, uiGold().hi, a * blink);
    }
    // Stars, popping in one by one (5 slots at least)
    int slots = clamp(max(grade, 5), 1, 7);
    for (int i = 0; i < 7; i++) {
        if (i >= slots) break;
        ivec2 sq = q - ivec2(size.x - 6 - (slots - i) * 10 + 1, 28);
        if (sq.x < 0 || sq.x > 8 || sq.y < 0 || sq.y > 8) continue;
        bool on = i < grade;
        float sAge = age - 12.0 - float(i) * 3.0;
        UiPal sp = uiDim();
        if (on && sAge >= 0.0) sp = uiFlash(uiGold(), hudPop(sAge, 6.0));
        uiStar(color, sq, sp, a);
    }
}
#endif
