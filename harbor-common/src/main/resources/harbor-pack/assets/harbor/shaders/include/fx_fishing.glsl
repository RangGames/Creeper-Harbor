#ifndef HARBOR_FX_FISHING_GLSL
#define HARBOR_FX_FISHING_GLSL
#include <harbor:fx_generic.glsl>

// Shared layer of Harbor-Fishing (casting, bite, fight, catch).
// Block: SH_FISH_BASE .. + SH_FISH_SIZE (flag SH_F_FISHING while it holds data).
// Kinds: SH_K_FISHING_FIRST .. SH_K_FISHING_LAST of the effect table.
// Called by post/fx_layers.fsh (world) and post/fx_overlay.fsh (screen); keep each function cheap
// when the block is empty and no effect of the domain runs.
//
// The numbers below mirror Harbor-Fishing present/FishingFx.java (checked by a test).

// ------------------------------------------------------------------ Block slots (FISH_BASE + n)
const int FI_STATE = 0;           // phase, grade, flags (below); never 0 while a cast is live
const int FI_BOBBER = 1;          // 1..3 bobber position
const int FI_FISH = 4;            // 4..6 fish (shadow) position under the surface
const int FI_SHAPE = 7;           // high byte: heading (0..255 = 0..2pi, 0 = +Z), low byte: length
const int FI_COLOR = 8;           // RGB565 grade color (preset mark_color)
const int FI_STAMP = 9;           // stamp of the current phase start

const int FI_PHASE_MASK = 7;
const int FI_PHASE_WAIT = 1;
const int FI_PHASE_BITE = 2;
const int FI_PHASE_FIGHT = 3;
const int FI_GRADE_SHIFT = 3;     // grade ordinal 0 common .. 5 mythic
const int FI_GRADE_MASK = 7;
const int FI_TINT = 64;           // shadow shows its grade color (feature_shadow_grade skill)
const int FI_PATTERN_SHIFT = 8;   // fish pattern while fighting (FI_PAT_*)
const int FI_PATTERN_MASK = 7;
const int FI_REELING = 2048;
const int FI_SKY = 4096;          // legendary bite: dark sky and the ripple wave
const int FI_TELEGRAPH = 8192;    // a pattern is about to start
// Caster's landing skin + 1 (0 = none) in the spare bits: bit 7 = low bit, bits 14-15 = the rest
const int FI_SKIN_LOW = 128;
const int FI_SKIN_HIGH_SHIFT = 14;
const int FI_LEN_UNIT = 16;       // shape low byte in 1/16 block

const int FI_PAT_NONE = 0;
const int FI_PAT_DASH = 1;
const int FI_PAT_DIVE = 2;
const int FI_PAT_JUMP = 3;
const int FI_PAT_REST = 4;

const int FI_GRADE_RARE = 2;
const int FI_GRADE_LEGENDARY = 4;

// ------------------------------------------------------------------ Kinds of the effect table
const int FK_SPLASH = 16;         // water crown: size = radius, aux = height
const int FK_HALO = 17;           // catch light curtain: size = radius, aux = height
const int FK_MEASURE = 18;        // measuring ruler: aux = length, dir = facing

const int FS_SPLASH_LAND = 0;
const int FS_SPLASH_BITE = 1;
const int FS_SPLASH_CATCH = 2;
const int FS_SPLASH_JUMP = 3;
const int FS_HALO_GOLD = 0;
const int FS_HALO_RAINBOW = 1;

// ------------------------------------------------------------------ HUD encodings (read by fx_hud)
// H_FISH_STATE: reeling bit 0, telegraph bit 1, direction bits 2-3 (0 center, 1 left, 2 right),
// pattern bits 4-7 (FI_PAT_*), grade bits 8-11, the player follows the fish bit 12.
const int FH_REELING = 1;
const int FH_TELEGRAPH = 2;
const int FH_DIR_SHIFT = 2;
const int FH_DIR_LEFT = 1;
const int FH_DIR_RIGHT = 2;
const int FH_PATTERN_SHIFT = 4;
const int FH_GRADE_SHIFT = 8;
const int FH_FOLLOWING = 4096;
// Result card: H_CARD_KIND 1 = catch, H_CARD_VALUE = size in mm, H_CARD_GRADE = grade bits 0-3,
// stars bits 4-7, first catch bit 8.
const int FC_KIND_CATCH = 1;
const int FC_STARS_SHIFT = 4;
const int FC_FIRST = 256;

// ------------------------------------------------------------------ Block reading

struct FishSt {
    int phase;
    int grade;
    int pattern;
    bool tint;
    bool reeling;
    bool sky;
    bool telegraph;
    vec3 bob;
    vec3 fish;
    vec2 dir;
    float len;
    vec3 col;
    float age;
    int skin;      // landing skin style (SH_CT_*), -1 = none
};

bool fiRead(sampler2D bus, Scene s, out FishSt f) {
    f.phase = 0;
    if ((s.flags & SH_F_FISHING) == 0) return false;
    int st = shU(bus, SH_FISH_BASE + FI_STATE);
    f.phase = st & FI_PHASE_MASK;
    if (f.phase == 0) return false;
    f.grade = (st >> FI_GRADE_SHIFT) & FI_GRADE_MASK;
    f.pattern = (st >> FI_PATTERN_SHIFT) & FI_PATTERN_MASK;
    f.tint = (st & FI_TINT) != 0;
    f.reeling = (st & FI_REELING) != 0;
    f.sky = (st & FI_SKY) != 0;
    f.telegraph = (st & FI_TELEGRAPH) != 0;
    f.skin = (((st >> FI_SKIN_HIGH_SHIFT) & 3) << 1 | ((st & FI_SKIN_LOW) != 0 ? 1 : 0)) - 1;
    f.bob = shPos3(bus, SH_FISH_BASE + FI_BOBBER);
    f.fish = shPos3(bus, SH_FISH_BASE + FI_FISH);
    int shape = shU(bus, SH_FISH_BASE + FI_SHAPE);
    float a = float(shape >> 8) / 256.0 * TAU;
    f.dir = vec2(sin(a), cos(a));
    f.len = max(float(shape & 255) / float(FI_LEN_UNIT), 0.3);
    f.col = rgb565(shU(bus, SH_FISH_BASE + FI_COLOR));
    f.age = shAge(bus, SH_FISH_BASE + FI_STAMP, s.now);
    return true;
}

/** Fishing gauge of the HUD block is live (fight or tension session): its tension, else -1. */
float fiTension(sampler2D bus, Scene s) {
    if ((s.flags & SH_F_HUD) == 0) return -1.0;
    if ((shU(bus, SH_HUD_BASE + SH_H_WIDGETS) & SH_W_FISHING) == 0) return -1.0;
    return shRatio(bus, SH_HUD_BASE + SH_H_FISH_TENSION);
}

/** Legendary sky amount: ramps in after the bite, holds through the fight. */
float fiSkyAmount(FishSt f) {
    if (!f.sky || f.phase < FI_PHASE_BITE) return 0.0;
    return f.phase == FI_PHASE_FIGHT ? 1.0 : smoothstep(0.0, 28.0, f.age);
}

/** The legendary ripple wave: radius and strength (strength 0 when it is over). */
vec2 fiWave(FishSt f) {
    if (!f.sky || f.phase != FI_PHASE_BITE || f.age > 70.0) return vec2(0.0);
    float k = f.age / 70.0;
    return vec2((1.0 - (1.0 - k) * (1.0 - k)) * 44.0, 1.0 - k);
}

vec3 fiHue(float h) {
    return clamp(abs(fract(h + vec3(0.0, 2.0, 1.0) / 3.0) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
}

/** Slowly expanding concentric rings (count 1..4, period in ticks). */
float fiRings(float d, float now, float period, float maxR, int count, float px) {
    if (d > maxR + 0.4) return 0.0;
    float acc = 0.0;
    for (int k = 0; k < 4; k++) {
        if (k >= count) break;
        float ph = fract(now / period + float(k) / float(count));
        float R = ph * maxR;
        float w = mix(0.04, 0.15, ph) + px;
        acc += exp(-pow((d - R) / w, 2.0)) * (1.0 - ph) * (1.0 - ph) * smoothstep(0.0, 0.08, ph);
    }
    return acc;
}

/** Signed ring slope for refraction (same rings as fiRings). */
float fiRingSlope(float d, float now, float period, float maxR, int count) {
    if (d > maxR + 0.4) return 0.0;
    float acc = 0.0;
    for (int k = 0; k < 4; k++) {
        if (k >= count) break;
        float ph = fract(now / period + float(k) / float(count));
        float x = (d - ph * maxR) / mix(0.06, 0.2, ph);
        acc += -x * exp(-x * x) * (1.0 - ph) * (1.0 - ph);
    }
    return acc;
}

/** Closest approach of the view ray to segment ab: (distance, ray t). */
vec2 fiSegment(Scene s, vec3 a, vec3 b) {
    vec3 u = b - a;
    vec3 w0 = s.ro - a;
    float A = dot(u, u);
    float B = dot(u, s.rd);
    float D = dot(u, w0);
    float E = dot(s.rd, w0);
    float den = max(A - B * B, 1e-6);
    float sc = clamp((B * E - D) / den, 0.0, 1.0);
    float tc = max(dot(a + u * sc - s.ro, s.rd), 0.0);
    return vec2(length(s.ro + s.rd * tc - (a + u * sc)), tc);
}

// ------------------------------------------------------------------ Refraction

void fishingRefract(sampler2D bus, Scene s, inout vec2 refr) {
    if (!sceneOpt(s, SH_O_FISHING)) return;
    float cam = s.intensity >= 2.0 ? 1.0 : 0.5;
    // Strain: the frame breathes in toward the center as the line nears its limit (camera option)
    float T = fiTension(bus, s);
    if (T > 0.6 && sceneOpt(s, SH_O_CAMERA)) {
        float strain = smoothstep(0.6, 0.97, T);
        float beat = pow(0.5 + 0.5 * sin(s.now * mix(0.2, 0.6, strain)), 6.0);
        refr -= (s.uv - 0.5) * strain * beat * 0.006 * cam;
        // Tremor right at the limit
        if (T > 0.9) {
            refr += (vec2(vnoise2(vec2(s.now * 1.9, 3.0)), vnoise2(vec2(7.0, s.now * 2.1))) - 0.5) * 0.004 * smoothstep(0.9, 1.0, T) * cam;
        }
    }
    FishSt f;
    if (!fiRead(bus, s, f)) return;
    // Legendary bite: a ripple runs across the whole view for the first ticks
    vec2 wave = fiWave(f);
    if (wave.y > 0.0 && f.age < 26.0) {
        vec3 sp = sceneProject(s, f.bob);
        vec2 c = sp.z > 0.0 ? sp.xy : vec2(0.5);
        vec2 d = s.uv - c;
        float r = length(d);
        float front = f.age / 26.0 * 1.4;
        float ring = exp(-pow((r - front) / 0.08, 2.0)) * (1.0 - f.age / 26.0);
        refr += normalize(d + 1e-5) * sin((r - front) * 70.0) * ring * 0.006 * cam;
    }
    if (s.sky || !s.surface || abs(s.wp.y - f.bob.y) > 1.0) return;
    float distK = 1.0 / max(s.tScene * 0.08, 1.0);
    vec2 qb = s.wp.xz - f.bob.xz;
    float db = length(qb);
    vec2 nb = qb / max(db, 1e-4);
    if (f.phase == FI_PHASE_WAIT) {
        refr += nb * fiRingSlope(db, s.now, 46.0, 2.4, 3) * 0.0025 * distK;
    } else if (f.phase == FI_PHASE_BITE) {
        refr += nb * fiRingSlope(db, s.now, 11.0, 1.8, 4) * 0.005 * distK;
    } else {
        vec2 qf = s.wp.xz - f.fish.xz;
        float df = length(qf);
        if (df < 4.0) {
            float chop = vnoise2(qf * 3.0 + s.now * 0.25) - 0.5;
            refr += vec2(chop, vnoise2(qf * 3.0 - s.now * 0.21) - 0.5) * 0.006 * (1.0 - smoothstep(1.0, 4.0, df)) * distK;
        }
    }
    if (wave.y > 0.0) {
        float x = (db - wave.x) / 1.2;
        refr += nb * (-x * exp(-x * x)) * wave.y * 0.012 * distK;
    }
}

// ------------------------------------------------------------------ World

/** Legendary sky: storm clouds over a near black sky, cool dim world, distant flashes. */
void fiStorm(Scene s, FishSt f, float m, inout vec3 color, inout vec3 add) {
    float slot = floor(s.now / 23.0);
    float flash = step(0.82, hash12(vec2(slot, 3.7))) * exp(-fract(s.now / 23.0) * 23.0 / 2.5);
    if (s.sky) {
        float h = max(s.rd.y, 0.0);
        vec2 cuv = s.rd.xz / (h + 0.18) * 0.16 + vec2(s.now * 0.0006, s.now * 0.00025);
        float cl = noiseTex(cuv).r * 0.65 + noiseTex(cuv * 2.3 + 0.37).b * 0.35;
        vec3 deep = mix(vec3(0.015, 0.02, 0.05), vec3(0.08, 0.065, 0.15), smoothstep(0.38, 0.78, cl));
        // Thin bright cloud edges and a grade glow low on the horizon
        deep += vec3(0.25, 0.28, 0.45) * smoothstep(0.7, 0.8, cl) * (1.0 - smoothstep(0.8, 0.9, cl)) * 0.35;
        deep += f.col * 0.12 * exp(-h * 7.0);
        deep += vec3(0.55, 0.6, 0.9) * flash * smoothstep(0.45, 0.8, cl) * 0.7;
        color = mix(color, deep, m * 0.92);
    } else {
        float l = luma(color);
        vec3 cool = mix(vec3(l), color, 0.5) * vec3(0.6, 0.64, 0.86);
        color = mix(color, cool, m * 0.7);
        color += vec3(0.35, 0.4, 0.6) * flash * 0.12 * m * (s.n.y * 0.5 + 0.5);
    }
}

/** Approximate distance (blocks, negative inside) to an ellipse at c, radii r, turned by ang. */
float fiEllipseDist(vec2 v, vec2 c, vec2 r, float ang) {
    vec2 d = v - c;
    float ca = cos(ang);
    float sa = sin(ang);
    d = vec2(d.x * ca + d.y * sa, -d.x * sa + d.y * ca);
    return (length(d / r) - 1.0) * min(r.x, r.y);
}

/**
 * Fish shadow under the surface, grade rim with the skill, V wake. One swimming wave runs from the
 * head to the tail and bends the body. The tail fin is a soft forked fan (stalk, base and two lobes
 * with a notch between) set right behind the body; its pivot rides the body's centre line and it
 * turns with the spine's slope there (a touch behind), so it swings with the body instead of
 * against it. Body and fin are blended as one shadow so the joint does not thin out into a gap.
 */
void fiShadow(Scene s, FishSt f, float appear, bool wake, inout vec3 color, inout vec3 add) {
    vec2 q = s.wp.xz - f.fish.xz;
    float L = f.len;
    if (dot(q, q) > L * L * 6.0) return;
    vec2 lc = vec2(dot(q, f.dir), dot(q, vec2(-f.dir.y, f.dir.x)));
    float W = L * 0.24;
    // Wave number and time term of the swimming wave (travels toward the tail)
    float k = 6.0 / L;
    float t = s.now * 0.4;
    float behind = smoothstep(0.1 * L, -0.5 * L, lc.x);
    float wig = sin(lc.x * k + t) * W * 0.35 * behind;
    float taper = 1.0 - 0.45 * smoothstep(0.0, -0.42 * L, lc.x);
    float e = length(vec2((lc.x - 0.05 * L) / (L * 0.46), (lc.y + wig) / (W * taper)));
    float body = 1.0 - smoothstep(0.55, 1.15, e);
    // Tail fin in its own frame: pivot on the body's centre line, turned along the spine's slope
    float tail = 0.0;
    float px = -0.36 * L;
    if (lc.x < px + 0.25 * L && lc.x > px - 0.5 * L) {
        float amp = W * 0.35 * smoothstep(0.1 * L, -0.5 * L, px);
        float phase = px * k + t;
        float ang = atan(cos(phase - 0.35) * k * amp * 1.1);
        vec2 v = vec2(lc.x - px, lc.y + sin(phase) * amp);
        float ca = cos(ang);
        float sa = sin(ang);
        v = vec2(v.x * ca - v.y * sa, v.x * sa + v.y * ca);
        float d = fiEllipseDist(v, vec2(0.04, 0.0) * L, vec2(0.13, 0.065) * L, 0.0);
        d = min(d, fiEllipseDist(v, vec2(-0.07, 0.0) * L, vec2(0.07, 0.075) * L, 0.0));
        d = min(d, fiEllipseDist(v, vec2(-0.13, 0.06) * L, vec2(0.13, 0.05) * L, -0.45));
        d = min(d, fiEllipseDist(v, vec2(-0.13, -0.06) * L, vec2(0.13, 0.05) * L, 0.45));
        // The body's edge blur (0.6 of its half width) where it narrows into the stalk
        float blur = 0.6 * W * 0.55;
        tail = 1.0 - smoothstep(-blur * 0.45, blur * 0.55, d);
    }
    // Union of the two soft shapes: where both fade at the joint they add up instead of dipping
    float dark = (1.0 - (1.0 - body) * (1.0 - tail * 0.9)) * appear;
    color = mix(color, color * vec3(0.28, 0.36, 0.46), dark * 0.6);
    if (f.tint) {
        float pulse = 0.7 + 0.3 * sin(s.now * 0.18);
        add += f.col * exp(-pow((e - 0.9) / 0.16, 2.0)) * 0.3 * pulse * appear;
    }
    if (wake) {
        float bx = -lc.x - 0.5 * L;
        if (bx > 0.0 && bx < 4.0) {
            float v = abs(abs(lc.y) - bx * 0.36);
            float crest = exp(-v * v / (0.012 + bx * 0.004)) * exp(-bx * 0.6);
            crest *= 0.55 + 0.45 * sin(bx * 9.0 - s.now * 0.5);
            add += vec3(0.75, 0.88, 1.0) * crest * 0.12 * appear;
        }
    }
}

/** Fight churn at the fish: foam, broken rings and the pattern's shape (dash wake, dive swirl). */
void fiChurn(Scene s, FishSt f, float T, inout vec3 color, inout vec3 add) {
    vec2 q = s.wp.xz - f.fish.xz;
    float R = 0.8 + f.len * 0.35 + T * 0.7;
    if (f.pattern == FI_PAT_REST) R *= 0.6;
    if (dot(q, q) > R * R * 9.0) return;
    vec2 lc = vec2(dot(q, f.dir), dot(q, vec2(-f.dir.y, f.dir.x)));
    if (f.pattern == FI_PAT_DASH) {
        // Stretched along the run, long foamy trail behind
        lc.x = lc.x > 0.0 ? lc.x * 1.4 : lc.x * 0.4;
    } else if (f.pattern == FI_PAT_DIVE) {
        float d0 = length(lc);
        lc = rot2(2.2 / (d0 + 0.6) + s.now * 0.08) * lc;
    }
    float d = length(lc);
    float fall = 1.0 - smoothstep(R * 0.35, R, d);
    float agit = (0.45 + 0.55 * T) * (f.reeling ? 1.15 : 0.85) * (f.pattern == FI_PAT_REST ? 0.5 : 1.0);
    vec2 nuv = lc * 0.3 + vec2(s.now * 0.017, -s.now * 0.011);
    float n = noiseTex(nuv).r * 0.6 + noiseTex(lc * 0.7 - s.now * 0.02).b * 0.6;
    float foam = smoothstep(0.52, 0.78, n) * fall * agit;
    if (f.pattern == FI_PAT_DIVE) {
        // Dark eye of the swirl
        color *= 1.0 - (1.0 - smoothstep(0.0, R * 0.45, d)) * 0.45;
        foam *= smoothstep(R * 0.2, R * 0.6, d);
    }
    color = mix(color, vec3(0.86, 0.94, 1.0), clamp(foam, 0.0, 1.0) * 0.75);
    float period = mix(18.0, 8.0, T);
    if (f.skin >= 0) {
        // The caster's landing skin keeps theming the rings through the fight
        add += ctIdleRings(f.skin, q, s.now, period, R * 1.6, 3, s.px) * 0.5 * agit;
    } else {
        float rings = fiRings(length(q), s.now, period, R * 1.6, 3, s.px);
        add += vec3(0.7, 0.85, 1.0) * rings * 0.22 * agit;
    }
    // Telegraph: the water bulges with the grade color just before a pattern
    if (f.telegraph) {
        add += f.col * fall * (0.5 + 0.5 * sin(s.now * 1.2)) * 0.18;
    }
}

/** The taut line from the rod tip to the fish: white when slack, red and trembling at the limit. */
vec3 fiLine(Scene s, FishSt f, float T) {
    vec3 fwd = normalize(vec3(s.vp[0][3], s.vp[1][3], s.vp[2][3]));
    vec3 right = normalize(vec3(s.vp[0][0], s.vp[1][0], s.vp[2][0]));
    vec3 up = normalize(cross(right, fwd));
    // First person: under the right hand; third person: from the player's eye
    // (the third person camera sits ~4 blocks back; the server eye lags a little when moving)
    vec3 from = length(s.ro - s.eye) > 2.5 ? s.eye : s.ro;
    vec3 tip = from + fwd * 0.9 + right * 0.42 - up * 0.32;
    vec3 end = vec3(f.fish.x, f.bob.y, f.fish.z);
    float len = length(end - tip);
    float sag = (1.0 - T) * (1.0 - T) * len * 0.06;
    float shake = pow(T, 3.0) * 0.05;
    vec3 side = normalize(cross(end - tip, vec3(0.0, 1.0, 0.0)) + 1e-4);
    float best = 1e9;
    float bestT = 0.0;
    float bestU = 0.0;
    vec3 prev = tip;
    for (int k = 1; k <= 4; k++) {
        float u = float(k) / 4.0;
        vec3 p = mix(tip, end, u);
        p.y -= sag * 4.0 * u * (1.0 - u);
        p += side * sin(u * PI) * shake * sin(s.now * 2.9 + u * 17.0);
        vec2 h = fiSegment(s, prev, p);
        if (h.x < best) {
            best = h.x;
            bestT = h.y;
            bestU = u;
        }
        prev = p;
    }
    if (bestT > s.tScene + 0.05) return vec3(0.0);
    float th = 0.0016 * bestT + 0.002;
    vec3 col = mix(vec3(0.85, 0.95, 1.0), vec3(1.0, 0.16, 0.08), smoothstep(0.6, 0.95, T));
    float flick = T > 0.9 ? 0.75 + 0.25 * sin(s.now * 3.7) : 1.0;
    float core = exp(-pow(best / th, 2.0));
    float glow = exp(-best / (th * 5.0)) * 0.22;
    // Reeling: light beads running along the line toward the player
    float beads = f.reeling ? pow(0.5 + 0.5 * sin(bestU * 40.0 + s.now * 1.4), 10.0) * 0.8 : 0.0;
    return col * (core * (0.8 + beads) + glow) * flick;
}

void fishingWorld(sampler2D bus, Scene s, inout vec3 color, inout vec3 add) {
    FishSt f;
    if (!fiRead(bus, s, f)) return;
    float sky = fiSkyAmount(f);
    if (sky > 0.0) fiStorm(s, f, sky, color, add);
    if (s.sky) return;
    float T = f.phase == FI_PHASE_FIGHT ? max(fiTension(bus, s), 0.0) : 0.0;
    if (f.phase == FI_PHASE_FIGHT && !s.underwater) add += fiLine(s, f, T);
    bool water = s.surface && abs(s.wp.y - f.bob.y) < 0.75;
    if (!water) return;
    vec2 qb = s.wp.xz - f.bob.xz;
    float db = length(qb);
    if (f.phase == FI_PHASE_WAIT) {
        if (f.grade >= FI_GRADE_LEGENDARY) {
            // Something huge below: the water around the bobber turns deep and violet
            float pool = exp(-db * db / 18.0) * smoothstep(0.0, 60.0, f.age);
            color = mix(color, color * vec3(0.22, 0.2, 0.34), pool * 0.6);
            add += f.col * pow(vnoise2(s.wp.xz * 2.5 + s.now * 0.03), 8.0) * pool * 0.6;
        }
        if (f.skin >= 0) {
            add += ctIdleRings(f.skin, qb, s.now, 46.0, 2.4, 3, s.px) * 0.35;
        } else {
            float rings = fiRings(db, s.now, 46.0, 2.4, 3, s.px);
            add += vec3(0.75, 0.88, 1.0) * rings * 0.16;
        }
        fiShadow(s, f, smoothstep(0.0, 50.0, f.age) * 0.85, true, color, add);
    } else if (f.phase == FI_PHASE_BITE) {
        if (f.skin >= 0) {
            add += ctIdleRings(f.skin, qb, s.now, 11.0, 1.8, 4, s.px) * 0.6;
        } else {
            float rings = fiRings(db, s.now, 11.0, 1.8, 4, s.px);
            add += mix(vec3(0.8, 0.9, 1.0), f.col, 0.5) * rings * 0.4;
        }
        // Grade light from below the bobber, pulsing with the tugs
        float pulse = 0.6 + 0.4 * sin(s.now * 0.9);
        add += f.col * exp(-db * db / 1.6) * 0.45 * pulse;
        fiShadow(s, f, 1.0, false, color, add);
    } else if (f.phase == FI_PHASE_FIGHT) {
        fiChurn(s, f, T, color, add);
    }
    vec2 wave = fiWave(f);
    if (wave.y > 0.0) {
        float crest = exp(-pow((db - wave.x) / (0.5 + wave.x * 0.02), 2.0));
        add += mix(f.col, vec3(1.0), 0.4) * crest * wave.y * 0.35;
        // Behind the front the water stays dark and glassy
        color *= 1.0 - smoothstep(wave.x, wave.x * 0.6, db) * wave.y * 0.15;
    }
}

// ------------------------------------------------------------------ Effect kinds

/** Water crown: foam ring on the surface, droplets thrown up and falling back, a center jet. */
vec3 fiSplash(ShFx f, Scene s, inout vec3 color) {
    vec3 water = mix(vec3(0.84, 0.93, 1.0), f.col, f.style == FS_SPLASH_BITE ? 0.5 : 0.2);
    vec3 c = vec3(0.0);
    float out1 = 1.0 - smoothstep(0.75, 1.0, f.prog);
    if (s.surface && abs(s.wp.y - f.p.y) < 0.8) {
        float d = length(s.wp.xz - f.p.xz);
        float e = 1.0 - pow(1.0 - f.prog, 3.0);
        float R = f.size * (0.35 + 1.3 * e);
        if (d < R + 1.0) {
            float ring = exp(-pow((d - R) / (0.1 + 0.12 * e + s.px), 2.0)) * (1.0 - f.prog);
            float n = noiseTex(s.wp.xz * 0.35 + f.p.xz * 0.1).r;
            float disk = smoothstep(R, R * 0.25, d) * smoothstep(0.38, 0.62, n) * (1.0 - smoothstep(0.0, 0.8, f.prog));
            float foam = max(ring * 0.9, disk * 0.85);
            color = mix(color, vec3(0.9, 0.96, 1.0), clamp(foam, 0.0, 1.0) * 0.7);
            c += water * ring * 0.3;
        }
    }
    float H = max(f.aux, 0.4);
    vec2 bound = rayToPoint(s, f.p + vec3(0.0, H * 0.5, 0.0));
    if (bound.y > f.size * 3.0 + H || bound.x > s.tScene + 2.0) return c * out1;
    // Droplets: ballistic, a short motion streak each
    int n = f.style == FS_SPLASH_LAND ? 10 : 18;
    float g = 0.03 * H;
    for (int k = 0; k < 18; k++) {
        if (k >= n) break;
        float fk = float(k);
        float h1 = hash12(vec2(fk, f.p.x * 1.3 + f.p.z));
        float h2 = hash12(vec2(fk + 11.0, f.p.z * 0.7));
        float a = (fk + h1 * 0.6) / float(n) * TAU;
        vec2 dir = vec2(sin(a), cos(a));
        if (f.style == FS_SPLASH_JUMP) dir = normalize(dir * 0.6 + f.dir);
        float vh = f.size * (0.03 + 0.05 * h2);
        float vy = H * (0.07 + 0.09 * h1);
        float t = f.age;
        float y = vy * t - 0.5 * g * t * t;
        if (y < -0.05) continue;
        vec3 p = f.p + vec3(dir.x * (f.size * 0.3 + vh * t), y, dir.y * (f.size * 0.3 + vh * t));
        vec3 v = vec3(dir.x * vh, vy - g * t, dir.y * vh);
        vec2 hit = fiSegment(s, p - v * 1.5, p);
        if (hit.y > s.tScene) continue;
        float r = 0.022 + 0.018 * f.size;
        c += water * (exp(-pow(hit.x / r, 2.0)) * 1.3 + exp(-hit.x / (r * 3.0)) * 0.12);
    }
    // Center jet (bite, catch, jump)
    if (f.style != FS_SPLASH_LAND) {
        vec2 hv = rayToVertical(s, f.p.xz);
        float jh = H * sin(PI * min(f.prog * 1.3, 1.0));
        float y = s.ro.y + s.rd.y * hv.x - f.p.y;
        if (hv.x < s.tScene && y > 0.0 && y < jh) {
            float r = f.size * 0.16 * (1.0 - y / max(jh, 0.01) * 0.6);
            c += water * exp(-pow(hv.y / max(r, 0.02), 2.0)) * 0.9 * (0.7 + 0.3 * vnoise2(vec2(y * 6.0, s.now * 0.5)));
        }
    }
    return c * out1;
}

/** Intersections of the view ray with a vertical cylinder around c: (t0, t1), t1 < t0 = none. */
vec2 fiCylinder(Scene s, vec2 c, float r) {
    vec2 o = s.ro.xz - c;
    vec2 d = s.rd.xz;
    float a = max(dot(d, d), 1e-6);
    float b = dot(o, d);
    float k = b * b - a * (dot(o, o) - r * r);
    if (k < 0.0) return vec2(1.0, -1.0);
    k = sqrt(k);
    return vec2((-b - k) / a, (-b + k) / a);
}

/** Catch halo: a curtain of light rising around the spot, rising rings, a circle on the water. */
vec3 fiHalo(ShFx f, Scene s) {
    float life = lifeFade(f, 5.0);
    float e = 1.0 - pow(1.0 - min(f.prog * 1.4, 1.0), 3.0);
    float R = f.size * (0.75 + 0.25 * e);
    float H = max(f.aux, 3.0);
    bool rainbow = f.style == FS_HALO_RAINBOW;
    vec3 c = vec3(0.0);
    vec2 cyl = fiCylinder(s, f.p.xz, R);
    for (int side = 0; side < 2; side++) {
        float t = side == 0 ? cyl.x : cyl.y;
        if (cyl.y < cyl.x || t <= 0.0 || t > s.tScene) continue;
        vec3 p = s.ro + s.rd * t - f.p;
        float y = p.y;
        float front = H * e;
        if (y < 0.0 || y > front) continue;
        float a = atan(p.x, p.z);
        float bands = pow(vnoise2(vec2(a * 7.0, s.now * 0.04 - y * 0.15)), 3.0) * 1.6 + 0.15;
        float vf = pow(1.0 - y / H, 1.6) * smoothstep(0.0, 0.25, y) * smoothstep(front, front - 0.8, y);
        vec3 hue = rainbow ? fiHue(a / TAU + s.now * 0.006 + y * 0.03) : mix(f.col, vec3(1.0, 0.95, 0.8), 0.25);
        c += hue * bands * vf * (side == 0 ? 0.5 : 0.25);
    }
    // Rings rising up the curtain
    for (int k = 0; k < 2; k++) {
        float ph = fract(f.prog * 1.6 + float(k) * 0.5);
        float ry = f.p.y + H * 0.85 * ph;
        float t = rayPlaneY(s, ry);
        if (t <= 0.0 || t > s.tScene) continue;
        float d = length((s.ro + s.rd * t).xz - f.p.xz);
        float ring = exp(-pow((d - R * (1.0 - 0.25 * ph)) / 0.06, 2.0)) * (1.0 - ph);
        vec3 hue = rainbow ? fiHue(ph + s.now * 0.01) : mix(f.col, vec3(1.0), 0.5);
        c += hue * ring * 1.1;
    }
    // Circle on the water with turning tick marks
    if (s.surface && abs(s.wp.y - f.p.y) < 1.0) {
        vec2 q = s.wp.xz - f.p.xz;
        float d = length(q);
        float a = atan(q.x, q.y) + s.now * 0.02;
        float outer = exp(-pow((d - R) / (0.05 + s.px), 2.0));
        float inner = exp(-pow((d - R * 0.72) / (0.035 + s.px), 2.0)) * 0.7;
        float ticks = step(0.75, fract(a / TAU * 36.0)) * step(R * 0.76, d) * step(d, R * 0.95);
        vec3 hue = rainbow ? fiHue(a / TAU) : f.col;
        c += hue * (outer + inner + ticks * 0.6) * 0.8;
        c += hue * exp(-d * d / (R * R)) * 0.12;
    }
    return c * life;
}

/** Measuring ruler: a bright bar with tick marks drawn out to the fish length, then a flash. */
vec3 fiMeasure(ShFx f, Scene s) {
    vec3 n = vec3(f.dir.x, 0.0, f.dir.y);
    float den = dot(s.rd, n);
    if (abs(den) < 1e-4) return vec3(0.0);
    float t = dot(f.p - s.ro, n) / den;
    if (t <= 0.0 || t > s.tScene + 0.05) return vec3(0.0);
    vec3 q = s.ro + s.rd * t - f.p;
    vec3 u = vec3(-n.z, 0.0, n.x);
    float L = max(f.aux, 0.3);
    float x = dot(q, u) / L + 0.5;
    float y = q.y;
    if (x < -0.15 || x > 1.15 || abs(y) > 0.3) return vec3(0.0);
    float grow = 1.0 - pow(1.0 - min(f.prog * 1.7, 1.0), 3.0);
    float w = 0.0012 * t + 0.003;
    float drawn = step(0.0, x) * step(x, grow);
    float bar = exp(-pow(y / w, 2.0)) * drawn;
    float majD = abs(fract(x * 10.0 + 0.5) - 0.5) / 10.0 * L;
    float minD = abs(fract(x * 50.0 + 0.5) - 0.5) / 50.0 * L;
    float major = exp(-pow(majD / w, 2.0)) * step(0.0, y) * step(y, 0.08) * drawn;
    float minor = exp(-pow(minD / w, 2.0)) * step(0.0, y) * step(y, 0.035) * drawn * 0.6;
    float headD = length(vec2((x - grow) * L, y));
    float head = exp(-headD / 0.035) * (1.0 - step(1.0, grow));
    // Done: end brackets flare and the bar pulses once
    float doneAge = f.age - f.ticks / 1.7;
    float done = doneAge > 0.0 ? exp(-doneAge / 5.0) : 0.0;
    float ends = (exp(-pow(x * L / w, 2.0)) + exp(-pow((x - 1.0) * L / w, 2.0))) * step(abs(y), 0.12) * step(1.0, grow);
    vec3 hot = mix(f.col, vec3(1.0), 0.6);
    vec3 c = hot * (bar * 1.4 + major * 0.9 + minor) + vec3(1.0) * head * 1.3;
    c += hot * ends * (0.8 + done);
    c += f.col * exp(-abs(y) / 0.05) * drawn * done * 0.5;
    return c * (1.0 - smoothstep(0.85, 1.0, f.prog));
}

bool fishingEffect(ShFx f, Scene s, inout vec3 color, inout vec3 add) {
    if (f.kind == FK_SPLASH) {
        add += fiSplash(f, s, color);
    } else if (f.kind == FK_HALO) {
        add += fiHalo(f, s);
    } else if (f.kind == FK_MEASURE) {
        add += fiMeasure(f, s);
    } else {
        return false;
    }
    return true;
}

// ------------------------------------------------------------------ Screen

void fishingScreen(sampler2D bus, Scene s, float aspect, inout vec3 color) {
    if (!sceneOpt(s, SH_O_FISHING)) return;
    float cam = (s.intensity >= 2.0 ? 1.0 : 0.6) * s.fade;
    // Camera option off: the strain stays but stops beating, no bite flashes
    bool camFx = sceneOpt(s, SH_O_CAMERA);
    vec2 c = s.uv - 0.5;
    float rad = length(c * vec2(aspect, 1.0));
    // Fight: red strain creeping in from the edges as the line nears its limit
    float T = fiTension(bus, s);
    if (T >= 0.0) {
        float strain = smoothstep(0.6, 0.97, T);
        float warnAge = shAge(bus, SH_HUD_BASE + SH_H_FISH_WARN, s.now);
        float warn = exp(-warnAge / 5.0) * step(warnAge, 30.0);
        if (strain > 0.0 || warn > 0.0) {
            float beat = camFx ? pow(0.5 + 0.5 * sin(s.now * mix(0.2, 0.6, strain)), 6.0) : 0.3;
            float ang = atan(c.y, c.x * aspect);
            float veins = noiseTex(vec2(ang * 0.7, rad * 1.3 - s.now * 0.004)).r;
            float edge = smoothstep(mix(0.9, 0.45, strain) - veins * 0.14 - beat * 0.06, 1.2, rad);
            vec3 red = vec3(0.85, 0.05, 0.03);
            color = mix(color, color * vec3(1.12, 0.6, 0.55), strain * 0.3 * cam);
            color = mix(color, red * (0.55 + 0.45 * beat), clamp(edge * (strain * 0.8 + warn * 0.5), 0.0, 1.0) * cam);
            color += red * exp(-abs(rad - (0.98 - 0.1 * strain)) * 28.0) * (strain * 0.45 + warn * 0.4) * cam;
        }
    }
    FishSt f;
    if (!fiRead(bus, s, f)) return;
    float sky = fiSkyAmount(f);
    if (sky > 0.0) {
        float l = luma(color);
        color = mix(color, mix(vec3(l), color, 0.7) * vec3(0.8, 0.78, 1.0), sky * 0.35 * s.fade);
        color *= 1.0 - smoothstep(0.35, 1.1, rad) * 0.45 * sky * s.fade;
    }
    if (f.phase == FI_PHASE_BITE && f.age < 14.0 && camFx) {
        // Bite: a quick rim flash in the grade color (bigger for legends)
        float k = exp(-f.age / 3.5) * (f.grade >= FI_GRADE_LEGENDARY ? 0.45 : 0.22);
        color += f.col * smoothstep(0.4, 1.1, rad) * k * cam;
        if (f.grade >= FI_GRADE_LEGENDARY) color += vec3(1.0) * exp(-f.age / 1.5) * 0.18 * cam;
    }
}
#endif
