#ifndef HARBOR_FX_BOSS_STYLES_GLSL
#define HARBOR_FX_BOSS_STYLES_GLSL
#include <harbor:fx_bus.glsl>
#include <harbor:fx_common.glsl>
#include <harbor:fx_volume.glsl>

// Themed looks of the boss page (proposed), used by post/fx_world.fsh:
// - telegraph styles FROST (creeping frost, glowing ice cracks, snow flurries), INK (spreading ink
//   with curling tendrils), LAVA (molten cracks, heat shimmer, rising embers) and VOID (a nebula
//   swirl with stars spiralling inward);
// - impacts SHATTER (crack flash and a crown of ice spikes), INK (a stain that slowly clears),
//   ERUPT (a lava geyser with a glowing pool and ember spray), NEBULA (implosion into a bright core,
//   then a burst that bends the view) and SURGE (counter stage entered: a pillar of light at the boss
//   and a wall of the new theme color rolling over the whole arena);
// - boss presence at low HP (heartbeat glow and motes rising from the body).
// Style and impact codes mirror Harbor-Boss logic/FxBus.java (fx_bus.glsl, checked by a test).

bool bsTelegraph(int style) {
    return style >= T_FROST && style <= T_VOID;
}

bool bsImpactStyle(int style) {
    return style >= I_SHATTER && style <= I_SURGE;
}

/** Edge distance of a Voronoi field (F2 − F1): 0 on the cracks between cells. */
float bsCrack(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    float f1 = 8.0;
    float f2 = 8.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 g = vec2(float(x), float(y));
            float d = length(g + hash22(i + g) - f);
            if (d < f1) {
                f2 = f1;
                f1 = d;
            } else if (d < f2) {
                f2 = d;
            }
        }
    }
    return f2 - f1;
}

// ------------------------------------------------------------------ Telegraph decals

/** Animated surface pattern (0..1+) of a themed telegraph. */
float bsStylePattern(int style, vec2 w, vec2 q, float now) {
    if (style == T_FROST) {
        float crack = smoothstep(0.09, 0.0, bsCrack(w * 0.8));
        float frost = fbm2(w * 2.2);
        float sparkle = pow(vnoise2(w * 7.0 + vec2(now * 0.05, 0.0)), 14.0) * 3.0;
        return 0.2 + 0.35 * frost + 0.9 * crack + sparkle;
    }
    if (style == T_INK) {
        float r = length(q);
        vec2 p = rot2(r * 0.35 - now * 0.02) * q;
        float n = fbm2(p * 0.8 + vec2(now * 0.01));
        return 0.2 + 0.8 * smoothstep(0.5, 0.72, n);
    }
    if (style == T_LAVA) {
        float crack = smoothstep(0.13, 0.0, bsCrack(w * 0.6 + vec2(0.0, now * 0.004)));
        float flow = fbm2(w * 1.2 + vec2(now * 0.02, -now * 0.015));
        return 0.25 + 1.1 * crack * (0.6 + 0.4 * flow) + 0.2 * flow;
    }
    // VOID
    float r = length(q);
    float a = atan(q.y, q.x);
    float spiral = 0.5 + 0.5 * sin(a * 3.0 + r * 1.6 + now * 0.18);
    float neb = fbm2(w * 0.5 + vec2(now * 0.006));
    vec2 cell = floor(w * 6.0);
    float star = step(0.985, hash12(cell)) * (0.5 + 0.5 * sin(now * 0.3 + hash12(cell + 2.0) * 40.0));
    return 0.25 + 0.5 * spiral * neb + 1.4 * star;
}

/** Decal color of a themed telegraph. */
vec3 bsStyleTint(int style, vec3 col) {
    if (style == T_FROST) return mix(col, vec3(0.78, 0.96, 1.0), 0.4);
    if (style == T_INK) return mix(col, vec3(0.3, 0.12, 0.42), 0.5) * 0.7;
    if (style == T_LAVA) return mix(col, vec3(1.0, 0.45, 0.08), 0.35);
    return mix(col, vec3(0.62, 0.42, 1.0), 0.3);
}

/** Extra darkening inside a themed telegraph (ink pools black, the void opens a hole of night). */
float bsStyleDarken(int style, float inside, float charged) {
    if (style == T_INK) return inside * (0.25 + 0.4 * charged);
    if (style == T_VOID) return inside * 0.2 * charged;
    return 0.0;
}

// ------------------------------------------------------------------ Impacts on the ground

/**
 * Ground light (rgb) and darkening (a) of a themed impact. d is the signed distance to the shape,
 * r the distance to its center, p the progress 0..1.
 */
vec4 bsImpact(int style, vec3 col, vec2 q, vec2 w, float size, float d, float r, float p, float now) {
    float k = 1.0 - p;
    float inside = smoothstep(0.05, -0.05, d);
    if (style == I_SHATTER) {
        float reach = size * (0.3 + 1.0 * sqrt(min(p * 3.0, 1.0)));
        float crack = smoothstep(0.08, 0.0, bsCrack(w * 0.9)) * smoothstep(reach, reach - 0.6, r);
        float ang = atan(q.y, q.x);
        float rays = pow(abs(sin(ang * 7.0 + hash12(floor(w * 0.1)) * 3.0)), 40.0) * smoothstep(reach, 0.0, r);
        vec3 ice = mix(col, vec3(0.85, 0.97, 1.0), 0.6);
        float frost = inside * smoothstep(0.0, 0.2, p) * k * 0.35;
        return vec4(ice * ((crack + rays) * k * 1.6 + frost), 0.0);
    }
    if (style == I_INK) {
        float ragged = d + (fbm2(w * 1.6 + vec2(now * 0.004)) - 0.5) * 1.3;
        float stain = smoothstep(0.12, -0.12, ragged) * (1.0 - smoothstep(0.55, 1.0, p));
        float splashR = mix(size * 0.3, size * 1.3, sqrt(min(p * 2.5, 1.0)));
        float splash = exp(-abs(r - splashR) * 4.0) * max(1.0 - p * 2.5, 0.0);
        float sheen = pow(vnoise2(w * 5.0 + vec2(now * 0.03)), 6.0) * stain;
        vec3 tint = mix(col, vec3(0.55, 0.3, 0.8), 0.5);
        return vec4(tint * (splash * 0.6 + sheen * 0.5), stain * 0.8);
    }
    if (style == I_ERUPT) {
        float pool = smoothstep(0.1, -0.1, d + (fbm2(w * 1.5) - 0.5) * 0.9) * (1.0 - smoothstep(0.75, 1.0, p));
        float cool = smoothstep(0.15, 0.85, p);
        float crust = smoothstep(0.1, 0.0, bsCrack(w * 1.3));
        vec3 hot = mix(vec3(1.0, 0.42, 0.06), vec3(1.0, 0.86, 0.45), vnoise2(w * 2.0 + vec2(now * 0.05)));
        vec3 glow = hot * pool * mix(1.6, 0.9 * crust, cool);
        float ring = exp(-abs(r - size * (0.4 + p * 1.2)) * 3.0) * k * k;
        return vec4(glow + mix(col, vec3(1.0, 0.6, 0.2), 0.5) * ring, pool * cool * (1.0 - crust) * 0.55);
    }
    if (style == I_NEBULA) {
        vec3 neb = mix(col, vec3(0.75, 0.45, 1.0), 0.4);
        if (p < 0.35) {
            // Implosion: a ring closing in, the ground under it sinking into night
            float s = p / 0.35;
            float R = size * 1.3 * (1.0 - s);
            float ring = exp(-abs(r - R) * 3.0) * s;
            return vec4(neb * ring * 1.4, inside * s * 0.35);
        }
        float s = (p - 0.35) / 0.65;
        float R = size * (0.2 + 1.4 * sqrt(s));
        float ring = exp(-abs(r - R) * 2.0) * (1.0 - s);
        vec2 cell = floor(w * 4.0 + vec2(now * 0.02));
        float star = step(0.97, hash12(cell)) * inside * (1.0 - s);
        return vec4(neb * (ring * 1.6 + star * 2.0), 0.0);
    }
    // SURGE: a wall of the new theme color rolls over the arena, the ground behind it glows a moment
    float R = size * 1.15 * easeOut(p);
    float crest = exp(-abs(r - R) * 1.1) * k;
    float wash = smoothstep(R, R - 6.0, r) * k * k * 0.18;
    float lines = 0.6 + 0.4 * sin(r * 2.2 - now * 0.6);
    return vec4(mix(col, vec3(1.0), 0.25) * (crest * 1.2 * lines + wash), 0.0);
}

/** Screen-space bend near a themed effect (the caller divides by distance). */
vec2 bsRefract(bool impact, int style, vec2 q, float d, float size, float p, vec2 w, float now) {
    if (!impact && style == T_LAVA && d < 0.0) {
        // Heat shimmer over molten ground
        return (vec2(vnoise2(w * 2.1 + vec2(0.0, now * 0.12)), vnoise2(w * 2.1 - vec2(now * 0.1, 0.0))) - 0.5) * 0.01;
    }
    if (impact && style == I_NEBULA) {
        // Gravitational lens: the view is pulled toward the core while it implodes
        float r = length(q);
        float pull = p < 0.35 ? p / 0.35 : 1.0 - (p - 0.35) / 0.65;
        return -normalize(q + 1e-4) * exp(-r / max(size * 0.6, 0.5)) * pull * 0.03;
    }
    return vec2(0.0);
}

// ------------------------------------------------------------------ 3D volumes (ray marched by fx_world)

/** SDF of a themed impact volume (1e3 = none). q, y are relative to the effect center and floor. */
float bsVolumeSd(int style, int shape, vec2 q, float y, float size, float aux, vec2 dir, float prog, float seed) {
    if (style == I_ERUPT) {
        // Lava geyser: a column that shoots up and falls back, wobbling, with a head on top
        vec2 c = q;
        float rad = max(size * 0.35, 0.45);
        float h = 7.0 * sin(PI * min(prog * 1.5, 1.0));
        if (shape == K_LINE) {
            float along = clamp(dot(q, dir), 0.0, max(aux, 0.1));
            c = q - dir * along;
            h *= 0.45;
        } else if (shape == K_RING) {
            float r = length(q);
            float R = max(aux, size * 0.5);
            c = vec2(r - R, 0.0);
            rad = max((size - aux) * 0.3, 0.4);
            h *= 0.6;
        }
        float wob = vnoise2(vec2(y * 1.3 - prog * 9.0, seed)) - 0.5;
        float taper = 1.0 - 0.45 * clamp(y / max(h, 0.1), 0.0, 1.0);
        float d = length(c + vec2(wob * 0.4, 0.0)) - rad * taper * (0.85 + 0.3 * wob);
        d = max(d, y - h);
        float head = length(vec3(c.x, y - h, c.y)) - rad * 1.2 * (1.0 - prog);
        d = min(d, head);
        return max(d, -(y + 0.3));
    }
    if (style == I_SHATTER && shape != K_LINE) {
        // A crown of ice spikes bursting out of the ground, tilted outward
        float R = shape == K_RING ? max(aux, size * 0.5) : size * 0.55;
        float sector = TAU / 9.0;
        float a = atan(q.y, q.x);
        float id = floor(a / sector + 0.5);
        float ca = id * sector;
        vec2 axisDir = vec2(cos(ca), sin(ca));
        float rnd = hash12(vec2(id, seed));
        float grow = smoothstep(0.0, 0.12, prog);
        float h = (1.4 + 1.6 * rnd) * grow;
        vec2 axis = axisDir * (R + y * 0.45);
        float rad = 0.35 + 0.25 * rnd;
        float d = (length(q - axis) - rad * (1.0 - clamp(y / max(h, 0.05), 0.0, 1.0))) * 0.7;
        d = max(d, y - h);
        return max(d, -y);
    }
    return 1.0e3;
}

/** Height a themed impact volume can reach above its floor (march bounds). */
float bsVolumeTop(int style) {
    return style == I_ERUPT ? 8.5 : 4.0;
}

/** Surface color and alpha of a themed volume at hit point p (normal n). */
vec4 bsVolumeShade(int style, vec3 p, vec3 n, vec3 rd, float fy, float prog, float now) {
    vec3 L = normalize(vec3(0.35, 0.9, 0.25));
    float diff = max(dot(n, L), 0.0);
    float fres = pow(max(1.0 - abs(dot(n, -rd)), 0.0), 3.0);
    float spec = pow(max(dot(reflect(rd, n), L), 0.0), 40.0);
    if (style == I_ERUPT) {
        float top = clamp((p.y - fy) / 7.0, 0.0, 1.0);
        vec3 hot = mix(vec3(1.0, 0.35, 0.05), vec3(1.0, 0.88, 0.45), top * 0.6 + vnoise3(p * 2.5 - vec3(0.0, now * 0.2, 0.0)) * 0.4);
        float crust = smoothstep(0.55, 0.72, vnoise3(p * 1.8 - vec3(0.0, now * 0.12, 0.0))) * smoothstep(0.2, 0.8, prog);
        vec3 c = mix(hot * 1.5, vec3(0.08, 0.04, 0.03) * (0.4 + 0.6 * diff), crust * 0.75);
        return vec4(c, 0.97);
    }
    // Ice: pale blue, bright rim, glints
    vec3 c = mix(vec3(0.5, 0.75, 0.92), vec3(0.95, 1.0, 1.0), fres) * (0.55 + 0.45 * diff) + spec * 1.2;
    return vec4(c, mix(0.6, 0.92, fres));
}

// ------------------------------------------------------------------ 3D additive glow

/** A soft round sprite at p seen along the ray (additive). */
float bsSprite(vec3 ro, vec3 rd, float tScene, vec3 p, float r) {
    vec2 rp = rayPoint(ro, rd, p);
    if (rp.y <= 0.0 || rp.y > tScene) return 0.0;
    float rr = r * max(rp.y * 0.03, 1.0);
    return smoothstep(rr, rr * 0.3, rp.x);
}

/**
 * Additive 3D light of a themed telegraph or impact: embers, snow, spiralling stars, ice shards,
 * the nebula core and the surge pillar and wall. lite draws fewer particles (presentation 1).
 */
vec3 bsGlow3D(bool impact, int style, int shape, vec2 c, float fy, float size, float aux, vec2 dir,
        float age, float ticks, vec3 col, float seed, vec3 ro, vec3 rd, float tScene, float now, bool lite) {
    vec3 acc = vec3(0.0);
    float prog = clamp(age / max(ticks, 1.0), 0.0, 1.0);
    int count = lite ? 6 : 12;
    vec2 center = shape == K_LINE ? c + dir * aux * 0.5 : c;
    float spread = shape == K_LINE ? max(aux * 0.5, size) : size;
    if (!impact) {
        if (!bsTelegraph(style) || style == T_INK) return acc;
        float appear = smoothstep(0.0, 6.0, age);
        for (int k = 0; k < 12; k++) {
            if (k >= count) break;
            vec2 h = hash22(vec2(float(k) * 5.3, seed));
            float ph = fract(now / (28.0 + h.x * 20.0) + h.y);
            float ang = h.x * TAU;
            float rr = sqrt(h.y) * spread;
            vec3 p;
            vec3 pc;
            float rad = 0.06;
            if (style == T_LAVA) {
                // Embers drifting up out of the cracks
                p = vec3(center.x + cos(ang) * rr, fy + ph * 3.2, center.y + sin(ang) * rr);
                p.x += sin(now * 0.07 + h.x * 20.0) * 0.25;
                pc = mix(vec3(1.0, 0.55, 0.1), vec3(1.0, 0.85, 0.4), h.y) * (1.0 - ph);
                rad = 0.05 + 0.03 * h.x;
            } else if (style == T_FROST) {
                // Snow whirling down around the area
                float a2 = ang + now * 0.03 * (h.x - 0.5) * 4.0;
                p = vec3(center.x + cos(a2) * rr, fy + 3.0 * (1.0 - ph), center.y + sin(a2) * rr);
                pc = vec3(0.9, 0.97, 1.0) * smoothstep(0.0, 0.2, ph) * 0.8;
                rad = 0.05;
            } else {
                // Stars spiralling in toward the center and up
                float s = 1.0 - ph;
                float a2 = ang + ph * 4.0;
                p = vec3(center.x + cos(a2) * rr * s, fy + 0.3 + ph * 1.8, center.y + sin(a2) * rr * s);
                pc = mix(col, vec3(0.9, 0.85, 1.0), 0.5) * (0.6 + 0.4 * sin(now * 0.4 + h.x * 30.0));
                rad = 0.045;
            }
            acc += pc * bsSprite(ro, rd, tScene, p, rad);
        }
        return acc * appear * (0.6 + 0.6 * prog);
    }
    if (style == I_ERUPT || style == I_SHATTER) {
        // Embers or ice shards thrown out ballistically
        float secs = age / 20.0;
        if (secs > 1.8) return acc;
        vec3 c3 = vec3(center.x, fy, center.y);
        for (int k = 0; k < 12; k++) {
            if (k >= count) break;
            vec2 h = hash22(vec2(float(k) * 3.1, seed + 9.0));
            float ang = h.x * TAU;
            vec3 v = vec3(cos(ang), 0.0, sin(ang)) * (1.0 + 3.0 * h.y) + vec3(0.0, style == I_ERUPT ? 9.0 + 5.0 * h.y : 5.0 + 3.0 * h.y, 0.0);
            vec3 p = c3 + vec3(cos(ang), 0.0, sin(ang)) * size * 0.3 * h.y + v * secs + vec3(0.0, -14.0, 0.0) * secs * secs * 0.5;
            if (p.y < fy - 0.3) continue;
            vec3 pc = style == I_ERUPT ? mix(vec3(1.0, 0.5, 0.08), vec3(1.0, 0.9, 0.5), h.y) : vec3(0.85, 0.97, 1.0);
            acc += pc * bsSprite(ro, rd, tScene, p, style == I_ERUPT ? 0.09 : 0.07) * (1.0 - secs / 1.8);
        }
        return acc;
    }
    if (style == I_NEBULA) {
        vec3 core = vec3(center.x, fy + 1.2, center.y);
        vec2 rp = rayPoint(ro, rd, core);
        if (rp.y <= 0.0 || rp.y > tScene + size) return acc;
        vec3 neb = mix(col, vec3(0.8, 0.55, 1.0), 0.4);
        if (prog < 0.35) {
            float s = prog / 0.35;
            acc += neb * exp(-rp.x * rp.x / (0.2 + 0.6 * s)) * s * 1.2;
            acc += vec3(1.0) * exp(-rp.x * rp.x / 0.05) * s * s;
        } else {
            float s = (prog - 0.35) / 0.65;
            float shell = exp(-abs(rp.x - size * 1.2 * sqrt(s)) * 2.0) * (1.0 - s);
            acc += neb * (shell * 0.7 + exp(-rp.x * rp.x / 0.4) * (1.0 - s) * 0.8);
        }
        return acc;
    }
    if (style == I_SURGE) {
        float k = 1.0 - prog;
        vec3 sc = mix(col, vec3(1.0), 0.2);
        // Pillar of light at the boss
        vec2 tc = rayCylinder(ro, rd, c, 1.6);
        if (tc.y > tc.x && tc.y > 0.0) {
            float t = max(tc.x, 0.0);
            if (t < tScene) {
                vec2 rp = rayPoint(ro, rd, vec3(c.x, ro.y + rd.y * t, c.y));
                float y = ro.y + rd.y * t - fy;
                float beam = exp(-rp.x * rp.x / 0.8) * smoothstep(-1.0, 2.0, y) * exp(-max(y, 0.0) / 30.0);
                acc += sc * beam * k * k * 0.9;
            }
        }
        // The wall rolling outward
        float R = size * 1.15 * easeOut(prog);
        float H = 4.0 * k;
        vec2 tw = rayCylinder(ro, rd, c, R);
        for (int s = 0; s < 2; s++) {
            float t = s == 0 ? tw.x : tw.y;
            if (t <= 0.0 || t > tScene || tw.y < tw.x) continue;
            float y = ro.y + rd.y * t - fy;
            if (y < 0.0 || y > H) continue;
            vec3 hp = ro + rd * t;
            float a = atan(hp.z - c.y, hp.x - c.x);
            float scan = 0.6 + 0.4 * smoothstep(0.5, 1.0, fract(y * 1.4 - now * 0.12 + hash12(vec2(floor(a * R * 1.5), seed))));
            acc += sc * pow(1.0 - y / H, 1.5) * scan * 0.35 * k;
        }
        return acc;
    }
    return acc;
}

// ------------------------------------------------------------------ Boss presence

/**
 * Low HP presence (proposed): under 35% HP the boss glow beats like a heart, faster as HP drops,
 * and motes of its color rise from the body.
 */
vec3 bsLowHp(vec3 ro, vec3 rd, float tScene, vec3 bossP, float bossR, vec3 auraCol, float hp, float now, bool lite) {
    if (hp >= 0.35) return vec3(0.0);
    float danger = 1.0 - hp / 0.35;
    float period = mix(26.0, 14.0, danger);
    float ph = fract(now / period);
    float beat = exp(-ph * 14.0) + 0.6 * exp(-max(ph - 0.22, 0.0) * 14.0) * step(0.22, ph);
    vec3 acc = vec3(0.0);
    vec2 rp = rayPoint(ro, rd, bossP);
    if (rp.y > 0.0) {
        float occl = rp.y > tScene + bossR ? exp(-(rp.y - tScene - bossR) * 0.6) : 1.0;
        acc += auraCol * exp(-hbSquare(rp.x / (bossR * 1.4))) * beat * 0.18 * danger * occl;
    }
    int count = lite ? 5 : 10;
    for (int k = 0; k < 10; k++) {
        if (k >= count) break;
        vec2 h = hash22(vec2(float(k), 77.0));
        float life = fract(now / (40.0 + h.x * 30.0) + h.y);
        vec3 p = bossP + vec3((h.x - 0.5) * bossR * 1.6, life * (2.5 + bossR), (h.y - 0.5) * bossR * 1.6);
        p.x += sin(now * 0.05 + h.y * 30.0) * 0.3;
        acc += mix(auraCol, vec3(1.0), 0.3) * bsSprite(ro, rd, tScene, p, 0.07) * (1.0 - life) * danger;
    }
    return acc;
}
#endif
