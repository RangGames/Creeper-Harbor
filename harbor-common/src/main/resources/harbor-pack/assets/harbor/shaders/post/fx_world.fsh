#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <harbor:fx_bus.glsl>
#include <harbor:fx_shared.glsl>
#include <harbor:fx_common.glsl>
#include <harbor:fx_volume.glsl>
#include <harbor:fx_boss_hit.glsl>
#include <harbor:fx_boss_styles.glsl>

// World-space boss effects. The scene position of every pixel is rebuilt from the depth buffer and
// the camera matrices the bus carries, so effects sit in the real world: telegraph decals and
// rising energy curtains on the deck and water, mud shots flying in an arc from the boss's mouth,
// water geysers and wave walls (ray marched, refracting what is behind them), spray, the boss's
// glow, light and underwater silhouette, bubbles, mist, an aurora and storm lightning in the sky.
// Positions are relative to the arena origin the server sends (float precision stays good).
uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D BusSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

mat4 invVP;
vec3 camRel;
float now;
int flags;

vec3 unproject(vec2 ndc, float z) {
    vec4 p = invVP * vec4(ndc, z, 1.0);
    return p.xyz / p.w;
}

bool has(int f) {
    return (flags & f) != 0;
}

float sdBox2(vec2 p, vec2 b) {
    vec2 d = abs(p) - b;
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
}

/**
 * Signed distance (blocks, < 0 inside) from q (offset from the effect center) to a shape, and
 * the growth coordinate t: 0 where the telegraph starts filling, 1 at the far edge.
 */
float shapeSd(int shape, vec2 q, float size, float aux, vec2 dir, out float t) {
    float r = length(q);
    if (shape == K_RING) {
        float inner = min(aux, size - 0.05);
        t = clamp((r - inner) / max(size - inner, 0.05), 0.0, 1.0);
        return max(r - size, inner - r);
    }
    if (shape == K_LINE) {
        float along = dot(q, dir);
        float side = -q.x * dir.y + q.y * dir.x;
        float len = max(aux, 0.1);
        t = clamp(along / len, 0.0, 1.0);
        return sdBox2(vec2(along - len * 0.5, side), vec2(len * 0.5, size));
    }
    if (shape == K_CONE) {
        float halfA = radians(aux / 100.0);
        float ang = acos(clamp(dot(q, dir) / max(r, 1e-4), -1.0, 1.0));
        t = clamp(r / max(size, 0.05), 0.0, 1.0);
        return max(r - size, (ang - halfA) * max(r, 0.5));
    }
    t = clamp(r / max(size, 0.05), 0.0, 1.0);
    return r - size;
}

/** Surface pattern of a telegraph style (0..1), animated. */
float stylePattern(int style, vec2 w, vec2 q, vec2 dir, float t) {
    if (bsTelegraph(style)) return bsStylePattern(style, w, q, now);
    if (style == T_MUD) {
        vec2 c = worley(w * 1.4 + vec2(0.0, now * 0.012));
        float pop = 0.5 + 0.5 * sin(now * 0.35 + c.y * 60.0);
        float bubble = smoothstep(0.42, 0.12, c.x) * (0.45 + 0.55 * pop);
        return 0.35 + 0.65 * bubble;
    }
    if (style == T_WATER) {
        vec2 p = w * 1.1;
        float a = vnoise2(p + vec2(now * 0.045, now * 0.02));
        float b = vnoise2(p * 1.7 - vec2(now * 0.03, now * 0.05));
        float caustic = pow(1.0 - abs(a - b), 6.0);
        float rings = 0.5 + 0.5 * sin(length(q) * 3.5 - now * 0.35);
        return 0.3 + 0.5 * caustic + 0.2 * rings;
    }
    if (style == T_SLASH) {
        float along = dot(q, dir);
        float side = -q.x * dir.y + q.y * dir.x;
        float streak = smoothstep(0.82, 1.0, fract(along * 0.6 - now * 0.22 + hash12(vec2(floor(side * 3.0), 3.0))));
        return 0.3 + 0.7 * streak;
    }
    if (style == T_STORM) {
        float n = fbm2(w * 0.9 + vec2(now * 0.11, -now * 0.07));
        float arc = smoothstep(0.045, 0.0, abs(n - 0.5));
        float flicker = step(0.35, hash12(vec2(floor(now * 0.5), 1.0)));
        return 0.3 + 0.9 * arc * flicker;
    }
    float stripes = step(0.5, fract((w.x + w.y) * 0.7 - now * 0.06));
    return 0.45 + 0.55 * stripes;
}

/** Telegraph decal: returns additive light (rgb) and interior darkening (a). */
vec4 telegraphDecal(int style, int shape, vec3 col, vec2 q, vec2 w, float size, float aux, vec2 dir,
        float age, float ticks, float px) {
    float t;
    float d = shapeSd(shape, q, size, aux, dir, t);
    float aa = max(px, 0.02);
    if (d > 1.2) return vec4(0.0);
    float prog = clamp(age / max(ticks, 1.0), 0.0, 1.0);
    float inside = smoothstep(aa, -aa, d);
    float edge = exp(-abs(d) / max(0.07, aa * 1.5));
    float halo = exp(-max(d, 0.0) * 2.2) * (1.0 - inside);
    float charged = inside * smoothstep(prog + 0.03, prog - 0.03, t);
    float front = inside * exp(-abs(t - prog) * 28.0);
    float left = ticks - age;
    float urgency = 1.0 - clamp(left / 12.0, 0.0, 1.0);
    float blink = urgency * (0.5 + 0.5 * sin(age * 2.2));
    float pat = stylePattern(style, w, q, dir, t);
    vec3 c = col;
    if (style == T_MUD) c = mix(col, vec3(0.42, 0.27, 0.1), 0.45);
    if (style == T_WATER) c = mix(col, vec3(0.55, 0.95, 1.0), 0.35);
    if (bsTelegraph(style)) c = bsStyleTint(style, col);
    float fill = inside * (0.12 + 0.38 * charged * pat + 0.75 * front);
    float glow = edge * (1.0 + 0.9 * blink) + halo * 0.25;
    // Fade in over the first ticks so a decal never pops
    float appear = smoothstep(0.0, 4.0, age);
    vec3 light = c * (glow * 0.85 + fill * 0.8) * appear * (1.0 + 0.4 * blink);
    return vec4(light, min(inside * 0.35 + bsStyleDarken(style, inside, charged), 0.85) * appear);
}

/** Impact effect: additive light (rgb) and darkening (a). */
vec4 impact(int style, int shape, vec3 col, vec2 q, vec2 w, float size, float aux, vec2 dir,
        float age, float ticks, float px) {
    float p = clamp(age / max(ticks, 1.0), 0.0, 1.0);
    if (p >= 1.0) return vec4(0.0);
    float t;
    float d = shapeSd(shape, q, size, aux, dir, t);
    float r = length(q);
    float inside = smoothstep(0.05, -0.05, d);
    float k = 1.0 - p;
    if (bsImpactStyle(style)) return bsImpact(style, col, q, w, size, d, r, p, now);
    if (style == I_MUD) {
        float ragged = d + (fbm2(w * 1.8) - 0.5) * 1.1;
        float stain = smoothstep(0.1, -0.1, ragged) * (1.0 - smoothstep(0.55, 1.0, p));
        float splashR = mix(size * 0.3, size * 1.25, sqrt(min(p * 2.5, 1.0)));
        float splash = exp(-abs(r - splashR) * 4.0) * max(1.0 - p * 2.5, 0.0);
        vec3 mud = vec3(0.3, 0.19, 0.08);
        float wet = pow(vnoise2(w * 6.0), 8.0) * stain * 0.6;
        return vec4(mud * splash * 1.4 + vec3(wet), stain * 0.6);
    }
    if (style == I_WAVE) {
        float R = size * (0.25 + 1.25 * (1.0 - k * k));
        float crest = exp(-abs(r - R) * 2.6) * k;
        float foam = crest * (0.55 + 0.45 * vnoise2(w * 4.0 + now * 0.2));
        float flash = inside * k * k * k * 0.5;
        return vec4(mix(col, vec3(0.9, 1.0, 1.0), 0.55) * (foam * 1.4 + flash), 0.0);
    }
    if (style == I_SLASH) {
        float side = -q.x * dir.y + q.y * dir.x;
        float core = exp(-abs(side) / max(size * 0.25, 0.15));
        float trail = inside * k * k * (0.55 + 0.45 * sin(dot(q, dir) * 5.0 - now * 0.9));
        return vec4(mix(col, vec3(1.0), 0.5) * (core * k * k * 2.0 + trail), inside * 0.2 * k);
    }
    if (style == I_BOLT) {
        float flash = inside * pow(k, 4.0) * 2.5;
        float scorch = smoothstep(0.2, -0.2, d) * smoothstep(0.0, 0.15, p) * k;
        float ringR = size * (0.4 + p * 1.1);
        float ring = exp(-abs(r - ringR) * 5.0) * k;
        return vec4(mix(col, vec3(1.0), 0.6) * (flash + ring), scorch * 0.5);
    }
    // SHOCK
    float R = mix(size * 0.2, size * 1.4, 1.0 - k * k);
    float ring = exp(-abs(r - R) / (0.12 + 0.3 * p)) * pow(k, 1.5);
    float flash = inside * k * k * k * 0.7;
    return vec4(mix(col, vec3(1.0), 0.35) * (ring * 1.6 + flash), 0.0);
}


/** One effect read from the bus. */
struct Fx {
    int kind;
    int style;
    int shape;
    vec2 c;
    float fy;
    float size;
    float aux;
    vec2 dir;
    float age;
    float ticks;
    vec3 col;
    float seed;
};

Fx readFx(int i) {
    int base = FX_BASE + i * FX_STRIDE;
    int raw = busU(BusSampler, base + FX_KIND);
    Fx f;
    f.kind = raw & 255;
    f.style = (raw >> 8) & 15;
    f.shape = (raw >> 12) & 15;
    f.c = vec2(busPos(BusSampler, base + FX_X), busPos(BusSampler, base + FX_Z));
    f.fy = busPos(BusSampler, base + FX_Y);
    f.size = busLen(BusSampler, base + FX_SIZE);
    f.aux = float(busU(BusSampler, base + FX_AUX));
    if (f.shape != K_CONE) f.aux /= UNIT;
    float a = float(busU(BusSampler, base + FX_DIR)) / 65536.0 * TAU;
    f.dir = vec2(sin(a), cos(a));
    f.age = busAge(BusSampler, base + FX_START, now);
    f.ticks = max(float(busU(BusSampler, base + FX_TICKS)), 1.0);
    f.col = rgb565(busU(BusSampler, base + FX_COLOR));
    f.seed = float(busU(BusSampler, base + FX_START) % 251) + float(i) * 17.0;
    return f;
}

// ------------------------------------------------ Water / mud volumes (ray marched)

/** SDF of an impact volume at p; 1e3 when the impact has no volume. */
float volumeSd(Fx f, vec3 p, float prog) {
    vec2 q = p.xz - f.c;
    float y = p.y - f.fy;
    float themed = bsVolumeSd(f.style, f.shape, q, y, f.size, f.aux, f.dir, prog, f.seed);
    if (themed < 1.0e2) return themed;
    if (f.style == I_WAVE && f.shape == K_LINE) {
        // A wall of water rolling along the line
        float along = dot(q, f.dir);
        float side = -q.x * f.dir.y + q.y * f.dir.x;
        float len = max(f.aux, 1.0);
        float front = mix(-0.5, len, easeOut(prog));
        float h = 3.4 * pow(1.0 - prog, 0.6) * (0.8 + 0.2 * vnoise2(vec2(side * 0.7, now * 0.08)));
        float lean = clamp(y / max(h, 0.1), 0.0, 1.0);
        float thick = 0.55 + 0.5 * lean;
        float d = abs(along - front + lean * lean * 0.9) - thick * (1.0 - lean * 0.6);
        d = max(d, abs(side) - f.size - 0.4);
        d = max(d, y - h);
        return max(d, -(y + 0.4));
    }
    if (f.style == I_WAVE) {
        // A ring of geysers bursting up and falling back
        float r = length(q);
        float inner = f.shape == K_RING ? f.aux : f.size * 0.35;
        float R = mix(inner, f.size, sqrt(prog));
        float ang = atan(q.y, q.x);
        float h = 3.0 * sin(PI * min(prog * 1.3, 1.0)) * (0.6 + 0.4 * vnoise2(vec2(ang * 4.0, f.seed)));
        float lean = clamp(y / max(h, 0.1), 0.0, 1.0);
        float d = abs(r - R) - 0.5 * (1.0 - lean * 0.7);
        d = max(d, y - h);
        return max(d, -(y + 0.4));
    }
    if (f.style == I_MUD && f.shape != K_LINE) {
        // A crown of mud thrown up where the shot landed
        float r = length(q);
        float R = f.size * (0.25 + 0.85 * sqrt(prog));
        float ang = atan(q.y, q.x);
        float spikes = 0.45 + 0.55 * vnoise2(vec2(ang * 7.0, f.seed));
        float h = 1.6 * (1.0 - prog) * spikes;
        float lean = clamp(y / max(h, 0.05), 0.0, 1.0);
        float d = abs(r - R - lean * 0.35) - 0.16 * (1.0 - lean);
        d = max(d, y - h);
        return max(d, -(y + 0.2));
    }
    return 1.0e3;
}

/**
 * Ray marches one impact volume. Returns rgb + alpha; t is the hit distance (unchanged if none).
 */
vec4 marchVolume(Fx f, vec3 ro, vec3 rd, float tScene, vec3 primary, inout float tHit, inout vec3 nHit) {
    float prog = clamp(f.age / f.ticks, 0.0, 1.0);
    if (prog >= 1.0) return vec4(0.0);
    bool wave = f.style == I_WAVE;
    bool mud = f.style == I_MUD && f.shape != K_LINE;
    bool themed = f.style == I_ERUPT || (f.style == I_SHATTER && f.shape != K_LINE);
    if (!wave && !mud && !themed) return vec4(0.0);
    float reach = f.shape == K_LINE ? max(f.aux, f.size) + 2.0 : f.size * 1.3 + 1.5;
    vec2 cc = f.shape == K_LINE ? f.c + f.dir * f.aux * 0.5 : f.c;
    vec2 tc = rayCylinder(ro, rd, cc, f.shape == K_LINE ? f.aux * 0.5 + f.size + 2.0 : reach);
    vec2 ts = raySlab(ro, rd, f.fy - 0.5, f.fy + (themed ? bsVolumeTop(f.style) : 4.0));
    float t0 = max(max(tc.x, ts.x), 0.0);
    float t1 = min(min(tc.y, ts.y), tScene);
    if (t1 <= t0) return vec4(0.0);
    float t = t0;
    for (int i = 0; i < 40; i++) {
        vec3 p = ro + rd * t;
        float d = volumeSd(f, p, prog);
        if (d < 0.02) {
            vec2 e = vec2(0.04, 0.0);
            vec3 n = normalize(vec3(
                volumeSd(f, p + e.xyy, prog) - volumeSd(f, p - e.xyy, prog),
                volumeSd(f, p + e.yxy, prog) - volumeSd(f, p - e.yxy, prog),
                volumeSd(f, p + e.yyx, prog) - volumeSd(f, p - e.yyx, prog)));
            float fres = pow(1.0 - abs(dot(n, -rd)), 3.0);
            vec3 L = normalize(vec3(0.35, 0.9, 0.25));
            float diff = max(dot(n, L), 0.0);
            float spec = pow(max(dot(reflect(rd, n), L), 0.0), 40.0);
            float top = smoothstep(0.55, 1.0, (p.y - f.fy) / 3.0) + vnoise3(p * 3.0 + now * 0.1) * 0.35;
            vec3 c;
            float alpha;
            if (themed) {
                vec4 sh = bsVolumeShade(f.style, p, n, rd, f.fy, prog, now);
                c = sh.rgb;
                alpha = sh.a;
            } else if (mud) {
                c = vec3(0.24, 0.15, 0.06) * (0.45 + 0.55 * diff) + spec * 0.25 + primary * fres * 0.15;
                alpha = 0.95;
            } else {
                vec3 deep = mix(vec3(0.03, 0.18, 0.16), f.col * 0.45, 0.4);
                vec3 foam = vec3(0.92, 1.0, 0.98) * smoothstep(0.35, 0.8, top);
                c = deep * (0.5 + 0.5 * diff) + mix(vec3(0.6, 0.85, 0.9), f.col, 0.3) * fres * 0.8 + spec * 0.8 + foam;
                alpha = mix(0.55, 0.95, max(fres, smoothstep(0.35, 0.8, top)));
            }
            alpha *= 1.0 - smoothstep(0.85, 1.0, prog);
            if (t < tHit) {
                tHit = t;
                nHit = n;
            }
            return vec4(c, alpha);
        }
        t += max(d * 0.7, 0.04);
        if (t > t1) break;
    }
    return vec4(0.0);
}

// ------------------------------------------------ Energy curtains on telegraph edges

/** Light of the curtain rising from a telegraph's outer edge. */
vec3 curtain(Fx f, vec3 ro, vec3 rd, float tScene) {
    float prog = clamp(f.age / f.ticks, 0.0, 1.0);
    float H = 0.35 + 2.1 * pow(prog, 1.4);
    float appear = smoothstep(0.0, 5.0, f.age);
    float urgency = 1.0 - clamp((f.ticks - f.age) / 12.0, 0.0, 1.0);
    float blink = 1.0 + urgency * (0.6 + 0.6 * sin(f.age * 2.2));
    vec3 c = mix(f.col, vec3(1.0), 0.15);
    vec3 acc = vec3(0.0);
    if (f.shape == K_LINE) {
        float len = max(f.aux, 0.1);
        vec2 side = vec2(-f.dir.y, f.dir.x);
        for (int s = 0; s < 2; s++) {
            float off = s == 0 ? f.size : -f.size;
            // Plane: dot(p.xz - c, side) = off
            float den = dot(rd.xz, side);
            if (abs(den) < 1e-5) continue;
            float t = (off - dot(ro.xz - f.c, side)) / den;
            if (t <= 0.0 || t > tScene) continue;
            vec3 h = ro + rd * t;
            float along = dot(h.xz - f.c, f.dir);
            float y = h.y - f.fy;
            if (along < 0.0 || along > len || y < 0.0 || y > H) continue;
            float fadeUp = pow(1.0 - y / H, 1.6);
            float scan = 0.55 + 0.45 * smoothstep(0.6, 1.0, fract(y * 1.6 - now * 0.09 + hash12(vec2(floor(along * 2.0), f.seed))));
            acc += c * fadeUp * scan;
        }
        return acc * 0.32 * appear * blink;
    }
    float r = f.size;
    vec2 tc = rayCylinder(ro, rd, f.c, r);
    for (int s = 0; s < 2; s++) {
        float t = s == 0 ? tc.x : tc.y;
        if (t <= 0.0 || t > tScene || tc.y < tc.x) continue;
        vec3 h = ro + rd * t;
        float y = h.y - f.fy;
        if (y < 0.0 || y > H) continue;
        vec2 q = h.xz - f.c;
        float ang = atan(q.y, q.x);
        if (f.shape == K_CONE) {
            float halfA = radians(f.aux / 100.0);
            float a = acos(clamp(dot(normalize(q), f.dir), -1.0, 1.0));
            if (a > halfA) continue;
        }
        float fadeUp = pow(1.0 - y / H, 1.6);
        float col = floor(ang * r * 2.0);
        float scan = 0.55 + 0.45 * smoothstep(0.6, 1.0, fract(y * 1.6 - now * 0.09 + hash12(vec2(col, f.seed))));
        acc += c * fadeUp * scan;
    }
    return acc * 0.32 * appear * blink;
}

// ------------------------------------------------ Mud shots

/** Where a mud shot is on its arc (mouth → target) at flight progress s (0..1). */
vec3 shotPos(vec3 mouth, vec3 target, float s) {
    float dist = length(target.xz - mouth.xz);
    float arc = 2.5 + dist * 0.22;
    vec3 p = mix(mouth, target, s);
    p.y += arc * 4.0 * s * (1.0 - s);
    return p;
}

/** A mud ball flying from the boss to a mud telegraph, with a droplet trail. */
vec4 mudShot(Fx f, vec3 ro, vec3 rd, float tScene, vec3 mouth, vec3 primary, inout float tHit) {
    float prog = clamp(f.age / f.ticks, 0.0, 1.0);
    float launch = 0.45;
    if (prog < launch) return vec4(0.0);
    float s = (prog - launch) / (1.0 - launch);
    vec3 target = vec3(f.c.x, f.fy, f.c.y);
    float rad = 0.32 + 0.05 * f.size;
    vec4 outc = vec4(0.0);
    for (int k = 0; k < 7; k++) {
        float sk = s - float(k) * 0.045;
        if (sk < 0.0) break;
        vec3 p = shotPos(mouth, target, sk);
        float rk = k == 0 ? rad : rad * (0.45 - float(k) * 0.05) * (0.7 + 0.6 * hash12(vec2(float(k), f.seed)));
        if (rk <= 0.01) continue;
        p += (hash22(vec2(float(k), f.seed + 1.0)).xyx - 0.5) * 0.25 * float(k > 0);
        float t = raySphere(ro, rd, p, rk);
        if (t > 0.0 && t < tScene && t < tHit) {
            vec3 hp = ro + rd * t;
            vec3 n = normalize(hp - p + (vnoise3(hp * 6.0 + now * 0.2) - 0.5) * 0.35);
            vec3 L = normalize(vec3(0.35, 0.9, 0.25));
            float diff = max(dot(n, L), 0.0);
            float rim = pow(1.0 - abs(dot(n, -rd)), 2.5);
            vec3 c = vec3(0.26, 0.16, 0.06) * (0.4 + 0.6 * diff) + primary * rim * 0.35 + vec3(0.9) * pow(max(dot(reflect(rd, n), L), 0.0), 30.0) * 0.3;
            outc = vec4(c, 1.0);
            tHit = t;
        }
    }
    return outc;
}

// ------------------------------------------------ Spray

/** Ballistic droplets thrown out by an impact. */
vec4 spray(Fx f, vec3 ro, vec3 rd, float tScene) {
    if (f.style != I_WAVE && f.style != I_MUD && f.style != I_SHOCK) return vec4(0.0);
    float secs = f.age / 20.0;
    if (secs > 1.6) return vec4(0.0);
    vec3 c3 = vec3(f.c.x, f.fy, f.c.y);
    vec3 col = f.style == I_MUD ? vec3(0.3, 0.19, 0.08) : mix(vec3(0.85, 1.0, 1.0), f.col, 0.25);
    float n = f.style == I_SHOCK ? 8.0 : 18.0;
    vec4 acc = vec4(0.0);
    for (int k = 0; k < 18; k++) {
        if (float(k) >= n) break;
        vec2 h = hash22(vec2(float(k) * 3.7, f.seed));
        float ang = h.x * TAU;
        float spread = f.shape == K_LINE ? 0.6 : 1.0;
        vec3 start = c3;
        if (f.shape == K_LINE) start.xz += f.dir * h.y * max(f.aux, 1.0);
        else start.xz += vec2(cos(ang), sin(ang)) * f.size * (0.3 + 0.7 * h.y);
        vec3 v = vec3(cos(ang) * spread, 0.0, sin(ang) * spread) * (1.5 + 2.5 * h.y) + vec3(0.0, 4.0 + 4.0 * hash12(h * 9.0), 0.0);
        vec3 p = start + v * secs + vec3(0.0, -14.0, 0.0) * secs * secs * 0.5;
        if (p.y < f.fy - 0.3) continue;
        vec2 rp = rayPoint(ro, rd, p);
        if (rp.y <= 0.0 || rp.y > tScene) continue;
        float r = (0.05 + 0.06 * h.y) * max(rp.y * 0.03, 1.0);
        float a = smoothstep(r, r * 0.4, rp.x);
        acc.rgb += col * a;
        acc.a = max(acc.a, a);
    }
    return acc;
}

void main() {
    ivec2 size = textureSize(InSampler, 0);
    vec3 color = texture(InSampler, texCoord).rgb;
    // The bus strip is ours: paint it over with the row below
    bool strip = gl_FragCoord.y > float(size.y) - 2.0 && gl_FragCoord.x < float(BUS_WIDTH * busStride(size));
    if (strip) {
        color = texelFetch(InSampler, ivec2(int(gl_FragCoord.x), size.y - 3), 0).rgb;
    }
    if (!busLive(BusSampler)) {
        fragColor = vec4(color, 1.0);
        return;
    }
    float stale = texelFetch(BusSampler, ivec2(SL_STALE, 0), 0).r * 255.0;
    float fade = 1.0 - smoothstep(20.0, 60.0, stale);
    mat4 vp = busVP(BusSampler);
    if (fade <= 0.0 || abs(determinant(vp)) < 1e-12) {
        fragColor = vec4(color, 1.0);
        return;
    }
    invVP = inverse(vp);
    ivec3 origin = busOrigin(BusSampler);
    camRel = vec3(busCamBlock(BusSampler) - origin) - busCamOffset(BusSampler);
    now = GameTime * 24000.0;
    flags = busU(BusSampler, SL_FLAGS);

    vec2 ndc = texCoord * 2.0 - 1.0;
    float depth = texture(DepthSampler, texCoord).r;
    bool sky = depth <= 0.0;
    vec3 near = unproject(ndc, 1.0);
    vec3 rd = normalize(unproject(ndc, 0.5) - near);
    vec3 ro = camRel + near;
    vec3 wp = sky ? ro + rd * 4096.0 : unproject(ndc, depth) + camRel;
    float tScene = sky ? 1.0e9 : length(wp - ro);
    vec3 n = normalize(cross(dFdx(wp), dFdy(wp)));
    if (dot(n, rd) > 0.0) n = -n;
    float px = clamp(length(fwidth(wp.xz)), 0.0, 1.0);

    vec3 primary = rgb565(busU(BusSampler, SL_COLOR_A));
    vec3 secondary = rgb565(busU(BusSampler, SL_COLOR_B));
    vec3 bossP = vec3(busPos(BusSampler, SL_BOSS_X), busPos(BusSampler, SL_BOSS_Y), busPos(BusSampler, SL_BOSS_Z));
    float bossR = max(busLen(BusSampler, SL_BOSS_SIZE), 0.5);
    float yawA = float(busU(BusSampler, SL_BOSS_YAW)) / 65536.0 * TAU;
    vec2 fwd = vec2(sin(yawA), cos(yawA));
    vec3 mouth = bossP + vec3(fwd.x * bossR * 0.9, 0.6, fwd.y * bossR * 0.9);
    float waterY = busPos(BusSampler, SL_WATER_Y);
    float arenaR = max(busLen(BusSampler, SL_ARENA_R), 4.0);
    bool fight = has(F_FIGHT);
    bool weak = has(F_WEAK);
    bool enraged = has(F_ENRAGED);
    vec3 auraCol = weak ? mix(vec3(1.0, 0.78, 0.25), primary, 0.2) : (enraged ? mix(primary, vec3(1.0, 0.35, 0.2), 0.35) : primary);
    bool surface = !sky && n.y > 0.45;
    // Presentation 1 draws fewer themed particles
    bool lite = ((flags >> F_INTENSITY_SHIFT) & 3) < 2;

    Fx fx[FX_MAX];
    for (int i = 0; i < FX_MAX; i++) fx[i] = readFx(i);

    // Graphics options of the viewer (/설정, on the shared page)
    int opts = shOptions(BusSampler);
    bool distortion = (opts & SH_O_DISTORTION) != 0;

    // ------------------------------------------------ Refraction: water decals and shock rings bend the view
    vec2 refr = vec2(0.0);
    if (!sky && !strip && distortion) {
        for (int i = 0; i < FX_MAX; i++) {
            Fx f = fx[i];
            if (f.kind == 0 || abs(wp.y - f.fy) > 2.5) continue;
            vec2 q = wp.xz - f.c;
            float t;
            float d = shapeSd(f.shape, q, f.size, f.aux, f.dir, t);
            float prog = clamp(f.age / f.ticks, 0.0, 1.0);
            if (f.kind == K_IMPACT) {
                float R = mix(f.size * 0.2, f.size * 1.4, 1.0 - (1.0 - prog) * (1.0 - prog));
                float ring = exp(-abs(length(q) - R) * 3.0) * (1.0 - prog);
                refr += normalize(q + 1e-4) * ring * 0.012;
            } else if (f.style == T_WATER && d < 0.0) {
                refr += (vec2(vnoise2(wp.xz * 1.3 + now * 0.05), vnoise2(wp.xz * 1.3 - now * 0.04)) - 0.5) * 0.008;
            }
            refr += bsRefract(f.kind == K_IMPACT, f.style, q, d, f.size, prog, wp.xz, now);
        }
        refr /= max(tScene * 0.08, 1.0);
        if (dot(refr, refr) > 0.0) color = texture(InSampler, texCoord + refr).rgb;
    }

    vec3 add = vec3(0.0);
    float darken = 0.0;

    // ------------------------------------------------ Sky: aurora while fighting, storm when enraged
    float flash = 0.0;
    if (fight && enraged) {
        float cell = floor(now / 70.0);
        float h = hash12(vec2(cell, 5.0));
        float local = mod(now, 70.0);
        if (h > 0.4) flash = exp(-local / 2.0) + 0.7 * exp(-max(local - 6.0, 0.0) / 2.0) * step(6.0, local);
        if (sky) {
            float az = atan(rd.z, rd.x);
            float baz = h * TAU - PI;
            float jag = (fbm2(vec2(rd.y * 14.0, cell)) - 0.5) * 0.16;
            float dAz = abs(mod(az - baz + PI, TAU) - PI);
            float bolt = exp(-abs(dAz - jag) * 520.0) * step(0.02, rd.y) * smoothstep(0.75, 0.25, rd.y);
            add += vec3(0.85, 1.0, 0.9) * bolt * flash * 1.5;
        }
    }
    if (sky && fight) {
        float curtainS = smoothstep(0.08, 0.45, rd.y) * smoothstep(0.98, 0.55, rd.y);
        float az = atan(rd.z, rd.x);
        float band = 0.5 + 0.5 * sin(az * 5.0 + fbm2(rd.xz * 2.5 + now * 0.0015) * 7.0 + now * 0.004);
        float rays = 0.6 + 0.4 * sin(az * 60.0 + now * 0.01);
        vec3 aur = mix(primary, secondary, 0.5 + 0.5 * sin(rd.y * 6.0 + now * 0.003));
        add += aur * curtainS * band * band * rays * (enraged ? 0.06 : 0.11);
        if (enraged) {
            float cloud = fbm2(rd.xz / max(rd.y, 0.05) * 0.6 + now * 0.0008);
            vec3 cloudCol = mix(vec3(0.12, 0.15, 0.13), primary * 0.22, 0.45);
            color = mix(color, cloudCol * (0.7 + cloud * 0.6), smoothstep(0.0, 0.3, rd.y) * 0.55 * fade);
        }
    }

    // ------------------------------------------------ Telegraphs and impacts on the ground
    if (!sky) {
        for (int i = 0; i < FX_MAX; i++) {
            Fx f = fx[i];
            if (f.kind == 0) continue;
            if (abs(wp.y - f.fy) > 2.5) continue;
            vec2 q = wp.xz - f.c;
            if (f.kind == K_IMPACT) {
                vec4 r = impact(f.style, f.shape, f.col, q, wp.xz, f.size, f.aux, f.dir, f.age, f.ticks, px);
                float reach = exp(-dot(q, q) / max(f.size * f.size * 2.0, 1.0));
                float k = 1.0 - clamp(f.age / f.ticks, 0.0, 1.0);
                // The arena-wide stage surge only tints the scene lightly
                float tint = f.style == I_SURGE ? 0.3 : 0.9;
                add += (surface ? r.rgb : vec3(0.0)) + color * f.col * reach * k * k * tint;
                darken = max(darken, surface ? r.a : 0.0);
            } else if (surface) {
                vec4 r = telegraphDecal(f.style, f.shape, f.col, q, wp.xz, f.size, f.aux, f.dir, f.age, f.ticks, px);
                add += r.rgb;
                darken = max(darken, r.a);
                // Mud shot shadow growing where it will land
                if (f.style == T_MUD) {
                    float prog = clamp(f.age / f.ticks, 0.0, 1.0);
                    float sh = smoothstep(f.size * 0.55, 0.0, length(q)) * smoothstep(0.45, 1.0, prog);
                    darken = max(darken, sh * 0.55);
                }
            }
        }
    }

    // ------------------------------------------------ Boss presence
    if (has(F_AURA) && fight) {
        float pulse = 0.85 + 0.15 * sin(now * 0.12) + (weak ? 0.2 * (0.5 + 0.5 * sin(now * 0.9)) : 0.0);
        float hitPulse = exp(-busAge(BusSampler, SL_ST_BOSS_HIT, now) / 3.0);
        if (!sky) {
            vec3 L = bossP - wp;
            float dist = length(L);
            float ndl = clamp(dot(n, L / max(dist, 1e-3)) * 0.6 + 0.4, 0.0, 1.0);
            float att = exp(-dist * dist / (bossR * bossR * 6.0));
            add += color * auraCol * att * ndl * (0.35 * pulse + hitPulse * 0.6);
            add += auraCol * att * 0.012 * pulse;
        }
        // Under the surface: a looming dark shape with a glowing rim and caustics over it
        if (surface && bossP.y < waterY && abs(wp.y - waterY) < 1.0) {
            vec2 q = wp.xz - bossP.xz;
            float along = dot(q, fwd);
            float side = -q.x * fwd.y + q.y * fwd.x;
            float body = length(vec2(along / (bossR * 1.15), side / (bossR * 0.42)));
            float depthK = clamp((waterY - bossP.y) / 3.0, 0.2, 1.0);
            darken = max(darken, smoothstep(1.0, 0.35, body) * 0.5 * depthK);
            float rim = exp(-abs(body - 1.0) * 6.0);
            float caustic = pow(1.0 - abs(vnoise2(wp.xz * 1.6 + now * 0.05) - vnoise2(wp.xz * 2.3 - now * 0.04)), 8.0);
            add += auraCol * (rim * 0.18 + caustic * smoothstep(1.6, 0.6, body) * 0.14) * pulse;
        }
        // Volumetric glow around the body
        float tb = dot(bossP - ro, rd);
        if (tb > 0.0) {
            float dmin = length(ro + rd * tb - bossP);
            float occl = tb > tScene + bossR ? exp(-(tb - tScene - bossR) * 0.6) : 1.0;
            float core = exp(-pow(dmin / (bossR * 1.15), 2.0));
            float wide = exp(-dmin / (bossR * 2.5));
            add += auraCol * (core * 0.07 + wide * 0.02) * pulse * occl;
            add += vec3(1.0) * core * hitPulse * 0.12 * occl;
            float weakHit = busAge(BusSampler, SL_ST_WEAK_HIT, now);
            if (weakHit < 14.0) {
                float shell = exp(-abs(dmin - bossR * (0.6 + weakHit * 0.35)) * 2.5) * exp(-weakHit / 5.0);
                add += mix(vec3(1.0, 0.85, 0.4), vec3(1.0), 0.4) * shell * 0.6 * occl;
            }
        }
        // Charging mouth glow while a mud shot is being prepared
        for (int i = 0; i < FX_MAX; i++) {
            Fx f = fx[i];
            if (f.kind == 0 || f.kind == K_IMPACT || f.style != T_MUD) continue;
            float prog = clamp(f.age / f.ticks, 0.0, 1.0);
            if (prog > 0.5) continue;
            vec2 rp = rayPoint(ro, rd, mouth);
            if (rp.y > 0.0 && rp.y < tScene + 1.0) {
                float g = exp(-rp.x * rp.x / 0.25) * smoothstep(0.0, 0.45, prog);
                add += mix(vec3(0.6, 0.4, 0.15), auraCol, 0.5) * g * 0.45;
            }
        }
        // Roar: a shock ring rolls out over the water from the boss
        float roarAge = busAge(BusSampler, SL_ST_ROAR, now);
        if (!sky && roarAge < 30.0 && surface) {
            float R = roarAge * 1.1;
            float ring = exp(-abs(length(wp.xz - bossP.xz) - R) * 1.8) * (1.0 - roarAge / 30.0);
            add += auraCol * ring * 0.3;
        }
    }

    // ------------------------------------------------ Glowing spores on the water
    if (has(F_MIST) && surface && abs(wp.y - waterY) < 1.2) {
        vec2 cell = floor(wp.xz / 0.7);
        float h = hash12(cell);
        if (h > 0.72) {
            vec2 pt = (cell + hash22(cell + 3.1)) * 0.7;
            float dd = length(wp.xz - pt);
            float tw = pow(0.5 + 0.5 * sin(now * 0.15 + h * 60.0), 6.0);
            float nearBoss = exp(-length(wp.xz - bossP.xz) / 16.0);
            add += mix(primary, secondary, h) * smoothstep(0.09, 0.0, dd) * tw * (0.2 + nearBoss * 0.5);
        }
    }

    color = color * (1.0 - darken * fade) + add * fade;
    color *= 1.0 + flash * 0.22 * fade;

    // ------------------------------------------------ 3D: curtains, mud shots, water volumes, spray, bubbles
    float tHit = tScene;
    vec3 nHit = vec3(0.0, 1.0, 0.0);
    vec3 vol = vec3(0.0);
    float volA = 0.0;
    vec3 glow = vec3(0.0);
    for (int i = 0; i < FX_MAX; i++) {
        Fx f = fx[i];
        if (f.kind == 0) continue;
        if (f.kind == K_IMPACT) {
            vec4 v = marchVolume(f, ro, rd, tScene, primary, tHit, nHit);
            if (v.a > 0.0) {
                vol = mix(vol, v.rgb, v.a);
                volA = max(volA, v.a);
            }
            vec4 s = spray(f, ro, rd, tScene);
            glow += s.rgb * 0.8;
            volA = max(volA, s.a * 0.6);
            glow += bsGlow3D(true, f.style, f.shape, f.c, f.fy, f.size, f.aux, f.dir, f.age, f.ticks, f.col, f.seed, ro, rd, tScene, now, lite);
        } else {
            glow += bsGlow3D(false, f.style, f.shape, f.c, f.fy, f.size, f.aux, f.dir, f.age, f.ticks, f.col, f.seed, ro, rd, tScene, now, lite);
            glow += curtain(f, ro, rd, tScene);
            if (f.style == T_MUD) {
                vec4 m = mudShot(f, ro, rd, tScene, mouth, auraCol, tHit);
                if (m.a > 0.0) {
                    vol = m.rgb;
                    volA = 1.0;
                }
            }
        }
    }
    if (fight && bossP.y < waterY) {
        for (int k = 0; k < 10; k++) {
            float h = hash12(vec2(float(k), 41.0));
            float ph = fract(now / (30.0 + h * 25.0) + h);
            vec2 off = (hash22(vec2(float(k), 7.0)) - 0.5) * bossR * 1.6;
            vec3 bp = vec3(bossP.x + off.x, mix(bossP.y, waterY + 0.05, ph), bossP.z + off.y);
            vec2 rp = rayPoint(ro, rd, bp);
            if (rp.y <= 0.0 || rp.y > tScene + 0.5) continue;
            float r = 0.06 + 0.08 * h;
            float ring = smoothstep(r * 0.35, 0.0, abs(rp.x - r * 0.7)) + smoothstep(r * 0.4, 0.0, rp.x) * 0.3;
            glow += mix(vec3(0.8, 1.0, 0.95), auraCol, 0.4) * ring * 0.25;
        }
    }
    if (fight && !has(F_TUG) && !has(F_HOOK)) {
        glow += bsLowHp(ro, rd, tHit, bossP, bossR, auraCol, busRatio(BusSampler, SL_HP), now, lite);
    }
    if (volA > 0.0) {
        // Water refracts what is behind it
        vec3 behind = distortion ? texture(InSampler, texCoord + nHit.xz * 0.02 / max(tHit * 0.1, 1.0)).rgb : color;
        vec3 base = mix(color, behind, 0.7);
        color = mix(base, vol, volA * fade);
    }
    color += glow * fade;
    // Harpoon hit points: flash, streaks and sparks where the harpoon landed
    color += bossHitWorld(BusSampler, ro, rd, tScene, now, primary, float((flags >> F_INTENSITY_SHIFT) & 3)) * fade;

    // ------------------------------------------------ Low mist over the water
    if (has(F_MIST)) {
        float y0 = waterY - 0.4;
        float y1 = waterY + (enraged ? 3.2 : 2.2);
        vec2 ts = raySlab(ro, rd, y0, y1);
        float t0 = max(ts.x, 0.0);
        float t1 = min(min(ts.y, tHit), 56.0);
        if (t1 > t0) {
            float acc = 0.0;
            float glowAcc = 0.0;
            float dt = (t1 - t0) / 6.0;
            for (int i = 0; i < 6; i++) {
                vec3 p = ro + rd * (t0 + dt * (float(i) + hash12(gl_FragCoord.xy + float(i))));
                float hgt = 1.0 - clamp((p.y - y0) / (y1 - y0), 0.0, 1.0);
                float inArena = 1.0 - smoothstep(arenaR * 0.9, arenaR * 1.5, length(p.xz));
                float dens = vnoise3(p * 0.22 + vec3(now * 0.012, now * 0.004, now * 0.008));
                dens = max(dens - 0.35, 0.0) * hgt * hgt * inArena;
                acc += dens * dt;
                glowAcc += dens * dt * exp(-length(p - bossP) / (bossR * 2.5));
            }
            float k = 1.0 - exp(-acc * (enraged ? 0.9 : 0.55));
            vec3 mistCol = mix(vec3(0.38, 0.46, 0.4), primary * 0.5, 0.3) * (1.0 + flash * 0.8);
            color = mix(color, mistCol, k * 0.8 * fade) + auraCol * glowAcc * 0.08 * fade;
        }
    }

    fragColor = vec4(color, 1.0);
}
