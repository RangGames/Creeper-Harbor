#ifndef HARBOR_FX_GENERIC_GLSL
#define HARBOR_FX_GENERIC_GLSL
#include <harbor:fx_scene.glsl>

// The shared effect table (SH_FX_BASE.., Core FxService.Effect) and the generic kinds 1..15 every
// domain can use: ripples, light pillars, glows, shock rings, sparkles, underwater shadows.
// Domain kinds (16..79) are drawn by the domain includes.
struct ShFx {
    int kind;      // 0 = empty row
    int style;
    vec3 p;        // center relative to the page origin
    float size;    // radius (blocks)
    float aux;     // kind specific (blocks or ratio * 32)
    vec2 dir;      // xz unit direction
    float age;     // ticks since start
    float ticks;   // duration
    float prog;    // age / ticks (0..1)
    vec3 col;
};

ShFx readShFx(sampler2D bus, int i, float now) {
    ShFx f;
    int b = SH_FX_BASE + i * SH_FX_STRIDE;
    int k = shU(bus, b + SH_FX_KIND);
    f.kind = k & 255;
    f.style = (k >> 8) & 255;
    // Empty rows (most of the table, most of the time) skip the other nine slot reads
    if (f.kind == 0) {
        f.p = vec3(0.0);
        f.size = 0.05;
        f.aux = 0.0;
        f.dir = vec2(0.0, 1.0);
        f.ticks = 1.0;
        f.age = 1.0e6;
        f.prog = 1.0;
        f.col = vec3(0.0);
        return f;
    }
    f.p = vec3(shPos(bus, b + SH_FX_X), shPos(bus, b + SH_FX_Y), shPos(bus, b + SH_FX_Z));
    f.size = max(shLen(bus, b + SH_FX_SIZE), 0.05);
    f.aux = shLen(bus, b + SH_FX_AUX);
    float a = float(shU(bus, b + SH_FX_DIR)) / 65536.0 * TAU;
    f.dir = vec2(sin(a), cos(a));
    f.ticks = max(float(shU(bus, b + SH_FX_TICKS)), 1.0);
    f.age = shAge(bus, b + SH_FX_START, now);
    f.prog = clamp(f.age / f.ticks, 0.0, 1.0);
    f.col = rgb565(shU(bus, b + SH_FX_COLOR));
    if (f.kind != 0 && f.age > f.ticks + 2.0) f.kind = 0;
    return f;
}

/** Fade in over the first ticks and out over the last 30% of the life. */
float lifeFade(ShFx f, float inTicks) {
    return smoothstep(0.0, inTicks, f.age) * (1.0 - smoothstep(0.7, 1.0, f.prog));
}

// ------------------------------------------------------------------ Refraction

vec2 castSkinRefract(ShFx f, Scene s);

/** View bending of ripples and shocks (added to the screen uv before the scene is sampled). */
vec2 genericRefract(ShFx f, Scene s) {
    if (s.sky) return vec2(0.0);
    if (f.kind == SH_K_CAST_SKIN) return castSkinRefract(f, s);
    if (f.kind == SH_K_RIPPLE || f.kind == SH_K_SHOCK) {
        if (abs(s.wp.y - f.p.y) > 1.2) return vec2(0.0);
        vec2 q = s.wp.xz - f.p.xz;
        float d = length(q);
        float R = f.kind == SH_K_SHOCK ? mix(0.2, 1.0, 1.0 - (1.0 - f.prog) * (1.0 - f.prog)) * f.size : f.prog * f.size;
        float ring = exp(-abs(d - R) * (f.kind == SH_K_SHOCK ? 3.0 : 5.0)) * (1.0 - f.prog);
        return normalize(q + 1e-4) * ring * (f.kind == SH_K_SHOCK ? 0.012 : 0.006) / max(s.tScene * 0.08, 1.0);
    }
    return vec2(0.0);
}

// ------------------------------------------------------------------ Kinds

/** Expanding rings on the water: aux = ring count (1..4, as blocks). */
vec3 drawRipple(ShFx f, Scene s) {
    if (!s.surface || abs(s.wp.y - f.p.y) > 0.8) return vec3(0.0);
    vec2 q = s.wp.xz - f.p.xz;
    float d = length(q);
    int rings = clamp(int(f.aux + 0.5), 1, 4);
    float acc = 0.0;
    for (int k = 0; k < 4; k++) {
        if (k >= rings) break;
        float t = clamp(f.prog * 1.25 - float(k) * 0.18, 0.0, 1.0);
        if (t <= 0.0) continue;
        float R = t * f.size;
        float w = mix(0.08, 0.22, t) + s.px;
        acc += exp(-hbSquare((d - R) / w)) * (1.0 - t) * (1.0 - t);
    }
    // Sparkle on the crests
    float glint = pow(vnoise2(s.wp.xz * 9.0 + s.now * 0.2), 6.0) * 2.0;
    return f.col * acc * (0.45 + glint) * lifeFade(f, 1.0);
}

/**
 * Vertical light beam from p up aux blocks (volumetric, soft core, sparkling motes). Style
 * SH_PILLAR_RISE: the beam shoots up from the ground over the first third of its life, a bright
 * head leading it.
 */
vec3 drawPillar(ShFx f, Scene s) {
    float h = max(f.aux, 2.0);
    vec2 hit = rayToVertical(s, f.p.xz);
    if (hit.x > s.tScene + 0.5) return vec3(0.0);
    float y = s.ro.y + s.rd.y * hit.x;
    float along = (y - f.p.y) / h;
    if (along < -0.05 || along > 1.0) return vec3(0.0);
    bool rise = f.style == SH_PILLAR_RISE;
    // Top of a rising beam: fast ease out to the full height
    float top = 1.0;
    if (rise) {
        float t = clamp(f.prog / 0.33, 0.0, 1.0);
        top = 1.0 - pow(1.0 - t, 3.0);
        if (along > top + 0.02) return vec3(0.0);
    }
    float r = f.size * mix(1.0, 0.55, along);
    float core = exp(-hbSquare(hit.y / (r * 0.35)));
    float halo = exp(-hit.y / r) * 0.35;
    float taper = rise
        ? smoothstep(-0.05, 0.04, along) * (1.0 - smoothstep(min(top, 0.75) - 0.03, top + 0.02, along))
        : smoothstep(-0.05, 0.08, along) * (1.0 - smoothstep(0.55, 1.0, along));
    // Bright head while it climbs
    if (rise && top < 0.999) {
        float head = exp(-hbSquare((along - top) * h / max(r * 1.5, 0.3)));
        core += head * 1.5;
        halo += head * 0.6;
    }
    float shimmer = 0.75 + 0.25 * sin(y * 1.7 - s.now * 0.35) * vnoise2(vec2(y * 0.6, s.now * 0.02));
    float motes = pow(vnoise2(vec2(atan(s.rd.z, s.rd.x) * 40.0, y * 3.0 - s.now * 0.25)), 12.0) * step(hit.y, r * 1.2) * 3.0;
    float life = lifeFade(f, rise ? 1.0 : 6.0);
    // Ground light ring where the pillar stands
    vec3 ground = vec3(0.0);
    if (s.surface && abs(s.wp.y - f.p.y) < 1.0) {
        float d = length(s.wp.xz - f.p.xz);
        ground = f.col * exp(-hbSquare(d / (f.size * 2.2))) * 0.5;
    }
    return (f.col * (core * 1.4 + halo) * shimmer + f.col * motes) * taper * life + ground * life;
}

/** Point light: lights the scene around it and shows a soft halo. */
vec3 drawGlow(ShFx f, Scene s) {
    vec3 c = vec3(0.0);
    float life = lifeFade(f, 3.0);
    if (!s.sky) {
        vec3 L = f.p - s.wp;
        float d = length(L);
        float lambert = max(dot(s.n, L / max(d, 1e-3)), 0.0) * 0.8 + 0.2;
        c += f.col * exp(-hbSquare(d / f.size)) * lambert * 0.55;
    }
    vec2 hit = rayToPoint(s, f.p);
    if (hit.x < s.tScene) c += f.col * exp(-hbSquare(hit.y / (f.size * 0.25))) * 0.6;
    float flicker = 0.9 + 0.1 * sin(s.now * 0.9 + f.p.x);
    return c * life * flicker;
}

/** Expanding shock ring on the ground. */
vec3 drawShock(ShFx f, Scene s) {
    if (s.sky || abs(s.wp.y - f.p.y) > 2.0) return vec3(0.0);
    vec2 q = s.wp.xz - f.p.xz;
    // Job level-up: a low ring with gold glints, no volumetric beam.
    if (f.style == 3) {
        float age = f.prog;
        float fade = smoothstep(0.0, 0.14, age) * (1.0 - smoothstep(0.22, 1.0, age));
        float radius = f.size * (1.0 - 0.88 * hbSquare(1.0 - age));
        float dist = length(q) - radius;
        float line = exp(-hbSquare(dist / (0.062 + s.px)));
        float glow = exp(-hbSquare(dist / 0.26));
        vec3 wave = f.col * (0.58 * line + 0.44 * glow);
        if (abs(dist) < 0.75 && dot(q,q) > 0.001) {
            float phase = atan(q.y,q.x) * (24.0 / TAU);
            float seed = hash12(vec2(floor(phase),3.2));
            vec2 p = vec2((fract(phase)-0.5) * radius * (TAU/24.0), dist + seed * 0.48 - 0.12);
            vec2 v = abs(p) / (0.085 + s.px);
            float star = max(0.0, 1.0 - sqrt(v.x*0.6) - sqrt(v.y*0.24));
            float pulse = hbSquare(sin(PI * (age * 1.6 + seed)));
            wave += vec3(0.94,0.86,0.55) * (1.4 * star + 0.35 * exp(-dot(v,v))) * pulse;
        }
        return wave * fade;
    }
    float d = length(q);
    float e = 1.0 - (1.0 - f.prog) * (1.0 - f.prog);
    float R = mix(0.2, 1.0, e) * f.size;
    float ring = exp(-hbSquare((d - R) / (0.25 + 0.15 * e + s.px)));
    float inner = smoothstep(R, 0.0, d) * 0.25 * (1.0 - f.prog);
    return f.col * (ring * 1.2 + inner) * (1.0 - f.prog);
}

/** Burst of sparkles rising and spreading from p. */
vec3 drawSpark(ShFx f, Scene s) {
    vec3 c = vec3(0.0);
    float life = 1.0 - f.prog;
    for (int k = 0; k < 14; k++) {
        float fk = float(k);
        vec3 h = vec3(hash12(vec2(fk, f.p.x)), hash12(vec2(fk, f.p.z + 3.1)), hash12(vec2(fk + 7.0, f.p.y)));
        vec3 dirk = normalize(vec3(h.x - 0.5, 0.6 + h.y, h.z - 0.5));
        float speed = f.size * (0.6 + h.y);
        vec3 pos = f.p + dirk * speed * sqrt(f.prog) - vec3(0.0, 1.2 * f.prog * f.prog, 0.0);
        vec2 hit = rayToPoint(s, pos);
        if (hit.x > s.tScene) continue;
        float r = 0.06 + 0.04 * h.z;
        float twinkle = 0.6 + 0.4 * sin(s.now * 1.3 + fk * 2.1);
        c += f.col * exp(-hbSquare(hit.y / r)) * twinkle * 1.6;
    }
    return c * life;
}

/** Dark silhouette under the water (darkens the surface), facing dir. */
float drawShadow(ShFx f, Scene s) {
    if (!s.surface || abs(s.wp.y - f.p.y) > 1.0) return 0.0;
    vec2 q = s.wp.xz - f.p.xz;
    vec2 local = vec2(dot(q, f.dir), -q.x * f.dir.y + q.y * f.dir.x);
    float len = max(f.aux, f.size * 2.0);
    // Body ellipse with a tail wobble
    float wob = sin(local.x * 1.4 - s.now * 0.25) * 0.12 * f.size;
    float e = length(vec2(local.x / (len * 0.5), (local.y + wob) / f.size));
    float body = 1.0 - smoothstep(0.75, 1.05, e);
    return body * 0.55 * lifeFade(f, 10.0);
}


/**
 * Crescent slash arc: a thin bright blade sweeping around p in the horizontal plane, starting
 * behind dir and ending past it (aux = arc angle in degrees, default 200), with a soft trailing
 * smear and a white hot edge. Drawn where the view ray crosses the arc's plane.
 */
vec3 drawArc(ShFx f, Scene s) {
    float t = rayPlaneY(s, f.p.y + 0.9);
    if (t <= 0.0 || t > s.tScene + 0.3) return vec3(0.0);
    vec2 q = (s.ro + s.rd * t).xz - f.p.xz;
    float r = length(q);
    float span = radians(f.aux > 1.0 ? f.aux : 200.0);
    float a0 = atan(f.dir.x, f.dir.y) - span * 0.5;
    float a = mod(atan(q.x, q.y) - a0 + TAU, TAU);
    float sweep = 1.0 - pow(1.0 - min(f.prog * 2.2, 1.0), 3.0);
    float head = sweep * span;
    if (a > head + 0.05) return vec3(0.0);
    float behind = (head - a) / max(span, 0.1);
    float width = mix(0.18, 0.06, behind) * f.size;
    float blade = exp(-hbSquare((r - f.size) / max(width, 0.01)));
    float smear = exp(-hbSquare((r - f.size * 0.9) / (f.size * 0.25))) * 0.35;
    float fadeTrail = exp(-behind * 4.0);
    float outF = 1.0 - smoothstep(0.45, 1.0, f.prog);
    vec3 hot = mix(f.col, vec3(1.0), 0.65);
    return (hot * blade * 1.8 + f.col * smear) * fadeTrail * outF;
}

/**
 * Burst of long light streaks shooting out of p in random 3D directions (aux = count, default
 * 14): thin cores with a glow, racing outward then thinning out.
 */
vec3 drawStreaks(ShFx f, Scene s) {
    vec3 c = vec3(0.0);
    int count = clamp(int(f.aux > 0.5 ? f.aux : 14.0), 1, 24);
    float grow = 1.0 - pow(1.0 - f.prog, 4.0);
    for (int k = 0; k < 24; k++) {
        if (k >= count) break;
        float fk = float(k);
        vec3 h = vec3(hash12(vec2(fk, f.p.x + 1.7)), hash12(vec2(fk * 1.3, f.p.z)), hash12(vec2(fk + 9.0, f.p.y)));
        vec3 d = normalize(vec3(h.x - 0.5, (h.y - 0.35) * 0.9, h.z - 0.5));
        float len = f.size * (0.7 + h.y) * 3.0;
        vec3 a = f.p + d * len * max(grow - 0.35, 0.0);
        vec3 b = f.p + d * len * grow;
        // Closest distance between the view ray and segment ab
        vec3 u = b - a;
        vec3 w0 = s.ro - a;
        float A = dot(u, u), B = dot(u, s.rd), C = dot(s.rd, s.rd), D = dot(u, w0), E = dot(s.rd, w0);
        float den = max(A * C - B * B, 1e-6);
        float sc = clamp((B * E - C * D) / den, 0.0, 1.0);
        float tc = max((A * E - B * D) / den, 0.0);
        if (tc > s.tScene) continue;
        float dist = length(w0 + s.rd * tc - u * sc);
        float thick = 0.025 + 0.02 * (1.0 - f.prog);
        c += mix(f.col, vec3(1.0), 0.7) * (exp(-hbSquare(dist / thick)) * 1.6 + exp(-dist / (thick * 6.0)) * 0.25);
    }
    return c * (1.0 - smoothstep(0.6, 1.0, f.prog));
}

/** Translucent energy dome of radius size around p, with arcs sweeping over its surface. */
vec3 drawDome(ShFx f, Scene s) {
    vec3 oc = s.ro - f.p;
    float b = dot(oc, s.rd);
    float c = dot(oc, oc) - f.size * f.size;
    float disc = b * b - c;
    if (disc < 0.0) return vec3(0.0);
    float sq = sqrt(disc);
    float life = lifeFade(f, 4.0);
    vec3 col = vec3(0.0);
    for (int side = 0; side < 2; side++) {
        float t = side == 0 ? -b - sq : -b + sq;
        if (t <= 0.0 || t > s.tScene) continue;
        vec3 p = s.ro + s.rd * t - f.p;
        if (p.y < -0.2) continue;
        vec3 n = normalize(p);
        float fres = pow(max(1.0 - abs(dot(n, s.rd)), 0.0), 3.0);
        float lat = atan(p.x, p.z);
        float sweep = s.now * 0.12 + f.prog * 6.0;
        float arcs = 0.0;
        for (int k = 0; k < 3; k++) {
            float ph = float(k) * 2.094 + sweep;
            float band = abs(sin(lat * 1.0 + ph) * 0.5 + n.y - 0.5);
            arcs += exp(-band * 40.0) * smoothstep(0.0, 0.3, n.y + 0.2);
        }
        float hex = pow(vnoise2(vec2(lat * 6.0, n.y * 10.0)), 6.0) * 0.6;
        col += f.col * (fres * 0.8 + arcs * 0.9 + hex * fres) * (side == 0 ? 1.0 : 0.45);
    }
    float rim = s.surface ? exp(-abs(length(s.wp.xz - f.p.xz) - f.size) * 6.0) * step(abs(s.wp.y - f.p.y), 1.0) : 0.0;
    return (col + f.col * rim * 0.8) * life;
}

/** Draws one generic effect. True when it was a generic kind. */
#include <harbor:fx_catch_skin.glsl>
#include <harbor:fx_cast_skin.glsl>
#include <harbor:fx_wake.glsl>

bool genericEffect(ShFx f, Scene s, inout vec3 color, inout vec3 add) {
    if (f.kind == SH_K_RIPPLE) {
        add += drawRipple(f, s);
    } else if (f.kind == SH_K_PILLAR) {
        add += drawPillar(f, s);
    } else if (f.kind == SH_K_GLOW) {
        add += drawGlow(f, s);
    } else if (f.kind == SH_K_SHOCK) {
        add += drawShock(f, s);
    } else if (f.kind == SH_K_SPARK) {
        add += drawSpark(f, s);
    } else if (f.kind == SH_K_SHADOW) {
        color *= 1.0 - drawShadow(f, s);
    } else if (f.kind == SH_K_ARC) {
        add += drawArc(f, s);
    } else if (f.kind == SH_K_STREAKS) {
        add += drawStreaks(f, s);
    } else if (f.kind == SH_K_DOME) {
        add += drawDome(f, s);
    } else if (f.kind == SH_K_CATCH_SKIN) {
        add += drawCatchSkin(f, s);
    } else if (f.kind == SH_K_CAST_SKIN) {
        add += drawCastSkin(f, s);
    } else if (f.kind == SH_K_WAKE) {
        if (sceneOpt(s, SH_O_WATER)) wakePaint(f, s, color);
    } else if (f.kind == SH_K_IMPACT) {
        // Screen effect: drawn by the overlay pass
    } else {
        return false;
    }
    return true;
}
#endif
