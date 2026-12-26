#ifndef HARBOR_FX_SEA_DRAW_GLSL
#define HARBOR_FX_SEA_DRAW_GLSL
#include <harbor:fx_generic.glsl>

// Drawing helpers of the sea event layer (included by fx_sea.glsl after its constants). Every
// shape is analytic (segments, cylinders, an ellipsoid, planes); the only marches are the low
// spray slab of a storm (6 steps) and the ghost fog bank (10 steps), both bounded to a slab.

/** Decoded sea block. */
struct SeaBlk {
    int type;        // 0 = empty
    int phase;
    int variant;
    float dirAng;
    vec2 dir;        // xz unit direction (wind, migration flow, ship phase)
    float strength;  // warn: progress toward the start; active: how deep the viewer is in it
    vec3 c;          // anchor (relative to the page origin, y = sea level)
    float radius;
    vec3 col;
    float age;       // ticks since the phase started
};

SeaBlk seaRead(sampler2D bus, float now) {
    SeaBlk b;
    int raw = shU(bus, SH_SEA_BASE + SEA_S_KIND);
    b.type = raw & 15;
    b.phase = (raw >> SEA_PHASE_SHIFT) & 3;
    b.variant = (raw >> SEA_VARIANT_SHIFT) & 15;
    b.dirAng = float((raw >> SEA_DIR_SHIFT) & (SEA_DIR_STEPS - 1)) / float(SEA_DIR_STEPS) * TAU;
    b.dir = vec2(sin(b.dirAng), cos(b.dirAng));
    b.strength = shRatio(bus, SH_SEA_BASE + SEA_S_STRENGTH);
    b.c = shPos3(bus, SH_SEA_BASE + SEA_S_X);
    b.radius = shLen(bus, SH_SEA_BASE + SEA_S_RADIUS);
    b.col = rgb565(shU(bus, SH_SEA_BASE + SEA_S_COLOR));
    b.age = shAge(bus, SH_SEA_BASE + SEA_S_START, now);
    if (b.phase == 0) b.type = 0;
    return b;
}

/** Phase envelope: eases in over a few seconds, fades out over SEA_END_TICKS at the end. */
float seaEnvelope(SeaBlk b) {
    if (b.phase == SEA_P_END) return 1.0 - smoothstep(0.0, float(SEA_END_TICKS), b.age);
    if (b.phase == SEA_P_WARN) return smoothstep(0.0, 60.0, b.age);
    float e = clamp(b.age / 80.0, 0.0, 1.0);
    return e * e * (3.0 - 2.0 * e);
}

/** Lightning strobe: two bright strokes with a dim gap, then a decaying afterglow. */
float seaFlicker(float age) {
    if (age < 0.0) return 0.0;
    if (age < 2.0) return 1.0;
    if (age < 3.5) return 0.22;
    if (age < 5.0) return 0.85;
    return exp(-(age - 5.0) * 0.4);
}

/** Closest approach of a ray (ro, unit rd) to the segment ab: (ray t, distance). */
vec2 seaSegRay(vec3 ro, vec3 rd, vec3 a, vec3 b) {
    vec3 u = b - a;
    vec3 w0 = ro - a;
    float A = dot(u, u);
    float B = dot(u, rd);
    float D = dot(u, w0);
    float E = dot(rd, w0);
    float den = max(A - B * B, 1e-6);
    float sc = A < 1e-6 ? 0.0 : clamp((B * E - D) / den, 0.0, 1.0);
    vec3 q = a + u * sc;
    float t = max(dot(q - ro, rd), 0.0);
    return vec2(t, length(ro + rd * t - q));
}

vec2 seaSeg(Scene s, vec3 a, vec3 b) {
    return seaSegRay(s.ro, s.rd, a, b);
}

/** Signed horizontal angle between the view ray and direction d (0 when looking along d). */
float seaAz(Scene s, vec2 d) {
    vec2 h = normalize(s.rd.xz + vec2(1e-5));
    return atan(h.x * d.y - h.y * d.x, dot(h, d));
}

/** Absolute view azimuth as a seamless noise coordinate (turns * n, n whole). */
float seaAzU(Scene s, float n) {
    vec2 h = normalize(s.rd.xz + vec2(1e-5));
    return atan(h.x, h.y) / TAU * n;
}

/**
 * Jagged lightning bolt from top to bottom (10 hashed segments, optional fork): (core, halo).
 * The width grows with distance so far bolts on the horizon stay a few pixels wide.
 */
vec2 seaBolt(Scene s, vec3 top, vec3 bot, float seed, float width, bool fork) {
    float len = length(top - bot);
    vec2 r0 = seaSeg(s, top, bot);
    float wr = max(width, r0.x * 0.0018);
    if (r0.y > len * 0.25 + wr * 14.0 || r0.x > s.tScene + 1.0) return vec2(0.0);
    float jit = len * 0.07;
    vec3 prev = top;
    vec3 branchAt = top;
    float core = 0.0;
    float halo = 0.0;
    for (int i = 1; i <= 10; i++) {
        float f = float(i) / 10.0;
        vec3 p = mix(top, bot, f);
        if (i < 10) p.xz += (hash22(vec2(seed, float(i) * 1.37)) - 0.5) * 2.0 * jit;
        vec2 h = seaSeg(s, prev, p);
        if (h.x < s.tScene + 0.5) {
            float w = max(width, h.x * 0.0018);
            core = max(core, exp(-hbSquare(h.y / w)));
            halo = max(halo, exp(-h.y / (w * 10.0)));
        }
        if (i == 4) branchAt = p;
        prev = p;
    }
    if (fork) {
        vec2 o = (hash22(vec2(seed, 41.0)) - 0.5) * len * 0.5;
        vec3 end = branchAt + vec3(o.x, -len * 0.32, o.y);
        vec3 mid = mix(branchAt, end, 0.5) + vec3(jit * 0.6, 0.0, -jit * 0.4);
        for (int i = 0; i < 2; i++) {
            vec2 h = i == 0 ? seaSeg(s, branchAt, mid) : seaSeg(s, mid, end);
            if (h.x > s.tScene + 0.5) continue;
            float w = max(width * 0.6, h.x * 0.0012);
            core = max(core, exp(-hbSquare(h.y / w)) * 0.7);
            halo = max(halo, exp(-h.y / (w * 8.0)) * 0.6);
        }
    }
    return vec2(core, halo);
}

/** Point glow with a hot core and a soft halo, widening with distance. */
float seaOrb(Scene s, vec3 p, float r) {
    vec2 h = rayToPoint(s, p);
    if (h.x > s.tScene) return 0.0;
    float w = r + h.x * 0.002;
    return exp(-hbSquare(h.y / w)) * 1.2 + exp(-h.y / (w * 5.0)) * 0.2;
}

// ------------------------------------------------------------------ Storm

/** Twisting water spout standing on the sea at H. */
void seaSpout(Scene s, vec3 H, float m, inout vec3 color, inout vec3 add) {
    vec2 hit = rayToVertical(s, H.xz);
    if (hit.x > s.tScene) return;
    float y = s.ro.y + s.rd.y * hit.x - H.y;
    if (y < -1.0 || y > 80.0) return;
    float f = clamp(y / 80.0, 0.0, 1.0);
    vec2 sway = vec2(sin(y * 0.07 + s.now * 0.02), cos(y * 0.05 + s.now * 0.017)) * (2.0 + f * 7.0);
    hit = rayToVertical(s, H.xz + sway);
    float r = mix(2.4, 17.0, pow(f, 1.8)) + hit.x * 0.002;
    float body = smoothstep(r, r * 0.3, hit.y);
    float spiral = noiseTex(vec2(hit.y / r * 0.35 + y * 0.025 - s.now * 0.012, y * 0.015)).r;
    float dens = body * mix(0.5, 1.0, spiral) * smoothstep(-1.0, 3.0, y);
    float skirt = exp(-hbSquare(y / 4.0)) * smoothstep(r * 4.0, r, hit.y);
    color = mix(color, vec3(0.09, 0.11, 0.14), clamp(dens * 0.85, 0.0, 1.0) * m);
    add += vec3(0.55, 0.62, 0.7) * skirt * m * 0.35;
}

/**
 * A storm seen from afar in direction dirC at distance D: a dark cloud mass with rain curtains on
 * the horizon, lightning flickering inside it and now and then reaching the sea.
 */
void seaStormFar(Scene s, SeaBlk b, vec2 dirC, float D, float m, bool spout, inout vec3 color, inout vec3 add) {
    float width = clamp(atan(140.0 / D), 0.3, 1.0);
    float az = seaAz(s, dirC);
    float sec = exp(-hbSquare(az / width));
    float far = s.sky ? 1.0 : smoothstep(50.0, 150.0, s.tScene);
    float el = s.rd.y;
    float seed = b.dirAng * 3.7 + 0.5;
    float cell = floor(s.now / 13.0);
    float on = step(0.5, hash12(vec2(cell, seed))) * seaFlicker(s.now - cell * 13.0);
    float boltAz = (hash12(vec2(cell, seed + 3.1)) - 0.5) * width * 1.3;
    if (sec > 0.01 && far > 0.0) {
        vec4 n = noiseTex(vec2(az * 0.35 + s.now * 0.00012, el * 0.9 - s.now * 0.0003));
        float top = 0.05 + 0.2 * sec + (n.r - 0.5) * 0.16;
        float mass = smoothstep(top + 0.02, top - 0.07, el) * smoothstep(-0.08, 0.0, el) * sec;
        float curtain = noiseTex(vec2(az * 6.0, el * 0.25 + s.now * 0.003)).b;
        mass *= mix(0.7, 1.0, curtain);
        float lit = on * exp(-hbSquare((az - boltAz) / 0.15)) * exp(-hbSquare((el - top * 0.7) / 0.08));
        color = mix(color, vec3(0.06, 0.075, 0.1), mass * m * far * 0.9);
        add += vec3(0.55, 0.65, 0.95) * (lit * 0.9 + n.b * 0.05) * mass * m * far;
    }
    if (on > 0.2 && hash12(vec2(cell, seed + 7.7)) > 0.35) {
        vec2 bd = rot2(boltAz) * dirC;
        vec3 bot = vec3(s.ro.x + bd.x * D, s.waterY, s.ro.z + bd.y * D);
        vec2 g = seaBolt(s, bot + vec3(0.0, 75.0, 0.0), bot, cell + seed, 0.25, true);
        add += (vec3(0.85, 0.9, 1.0) * g.x * 1.8 + vec3(0.45, 0.55, 0.9) * g.y * 0.4) * on * m;
    }
    if (spout) {
        seaSpout(s, vec3(s.ro.x + dirC.x * D, s.waterY, s.ro.z + dirC.y * D), m, color, add);
    }
}

/** Inside the storm waters: grade, rolling clouds, rain curtains, whitecaps, splashes, spray. */
void seaStorm(Scene s, SeaBlk b, float k, inout vec3 color, inout vec3 add) {
    float st = b.strength * k;
    vec2 toC = b.c.xz - s.ro.xz;
    float dc = length(toC);
    if (dc > 24.0) {
        seaStormFar(s, b, toC / dc, clamp(dc, 60.0, 380.0), k * (1.0 - st * 0.7), false, color, add);
    }
    if (st <= 0.01) return;
    vec2 wind = b.dir;
    vec2 perp = vec2(wind.y, -wind.x);
    float l = luma(color);
    color = mix(color, vec3(l) * vec3(0.78, 0.86, 1.0), 0.45 * st) * mix(1.0, 0.62, st);

    // Sky: two layers of dark clouds rolling with the wind, lit from inside now and then
    if (s.sky || s.tScene > 160.0) {
        float sk = s.sky ? 1.0 : smoothstep(160.0, 260.0, s.tScene);
        float t = rayPlaneY(s, s.waterY + 110.0);
        if (t > 0.0) {
            vec2 q = (s.ro + s.rd * t).xz;
            float n1 = noiseTex(q * 0.0017 + wind * s.now * 0.00045).r;
            float n2 = noiseTex(q * 0.0041 - wind * s.now * 0.0011 + 0.37).b;
            float cl = smoothstep(0.3, 0.72, n1 * 0.65 + n2 * 0.45);
            float edge = smoothstep(0.45, 0.6, n2) * (1.0 - cl);
            float hz = exp(-t * 0.0006);
            vec3 cloud = mix(vec3(0.16, 0.18, 0.22), vec3(0.05, 0.06, 0.08), cl);
            float cell = floor(s.now / 9.0);
            float on = step(0.6, hash12(vec2(cell, 1.7))) * seaFlicker(s.now - cell * 9.0);
            vec2 spot = (hash22(vec2(cell, 2.3)) - 0.5) * 300.0 + s.ro.xz;
            float lit = on * exp(-length(q - spot) / 70.0);
            color = mix(color, cloud, (0.55 + 0.35 * cl) * mix(0.6, 1.0, hz) * st * sk);
            add += (vec3(0.6, 0.7, 1.0) * lit * (0.4 + cl) + vec3(0.35, 0.4, 0.5) * edge * 0.08) * st * sk;
        } else {
            color = mix(color, vec3(0.1, 0.12, 0.15), 0.6 * st * sk);
        }
    }

    // Rain curtains over everything far away
    float far = s.sky ? 1.0 : smoothstep(30.0, 120.0, s.tScene);
    float veil = noiseTex(vec2(seaAzU(s, 24.0) + s.now * 0.0006, s.rd.y * 0.6 + s.now * 0.006)).b;
    color = mix(color, vec3(0.2, 0.23, 0.27),
                far * smoothstep(0.35, 0.8, veil) * 0.35 * st * (1.0 - smoothstep(0.1, 0.5, s.rd.y)));

    // Water: heaving swell tint, whitecaps streaked by the wind, rain splash rings close by
    if (s.surface && abs(s.wp.y - s.waterY) < 1.5 && s.tScene < 140.0) {
        vec2 q = s.wp.xz;
        float swell = sin(dot(q, wind) * 0.11 - s.now * 0.16 + (noiseTex(q * 0.015).r - 0.5) * 3.0);
        color *= 1.0 + swell * 0.12 * st;
        vec2 wq = vec2(dot(q, wind), dot(q, perp));
        float foam = noiseTex(vec2(wq.x * 0.02 - s.now * 0.004, wq.y * 0.08)).r + swell * 0.18;
        foam = smoothstep(0.66, 0.82, foam) * (1.0 - smoothstep(60.0, 140.0, s.tScene));
        add += vec3(0.75, 0.82, 0.88) * foam * 0.35 * st;
        vec2 cp = q * 1.3;
        vec2 ci = floor(cp);
        float ph = fract(s.now * 0.06 + hash12(ci) * 7.0);
        float r = length(fract(cp) - 0.5 - (hash22(ci + 3.0) - 0.5) * 0.5);
        float ring = exp(-hbSquare((r - ph * 0.45) / 0.04)) * (1.0 - ph) * step(hash12(ci + 9.0), 0.6);
        add += vec3(0.7, 0.78, 0.85) * ring * 0.4 * st * (1.0 - smoothstep(8.0, 30.0, s.tScene));
    }

    // Wind driven spray: streaky mist in the low slab over the water, racing downwind
    float slab = 3.0;
    float tMax = min(s.tScene, 45.0);
    float t0 = 0.0;
    float t1 = tMax;
    if (abs(s.rd.y) > 1e-4) {
        float ta = (s.waterY - s.ro.y) / s.rd.y;
        float tb = (s.waterY + slab - s.ro.y) / s.rd.y;
        t0 = max(min(ta, tb), 0.0);
        t1 = min(max(ta, tb), tMax);
    } else if (s.ro.y < s.waterY || s.ro.y > s.waterY + slab) {
        t1 = -1.0;
    }
    if (t1 > t0) {
        int steps = s.intensity >= 2.0 ? 6 : 3;
        float dt = (t1 - t0) / float(steps);
        float acc = 0.0;
        for (int i = 0; i < 6; i++) {
            if (i >= steps) break;
            vec3 p = s.ro + s.rd * (t0 + (float(i) + 0.5) * dt);
            vec2 wq = vec2(dot(p.xz, wind), dot(p.xz, perp));
            float n = noiseTex(vec2(wq.x * 0.05 - s.now * 0.035, wq.y * 0.2 + p.y * 0.1)).b;
            acc += smoothstep(0.55, 0.85, n) * (1.0 - clamp((p.y - s.waterY) / slab, 0.0, 1.0));
        }
        add += vec3(0.7, 0.76, 0.82) * acc * dt * 0.05 * st;
    }
}

/** Screen rain: slanted streak layers falling at different speeds. */
vec3 seaRain(Scene s, SeaBlk b, float aspect) {
    vec3 acc = vec3(0.0);
    int layers = s.intensity >= 2.0 ? 3 : 2;
    float slant = clamp(dot(vec2(s.rd.z, -s.rd.x), b.dir), -1.0, 1.0) * 0.25;
    for (int i = 0; i < 3; i++) {
        if (i >= layers) break;
        float fi = float(i);
        float scale = 40.0 + fi * 35.0;
        vec2 uv = s.uv * vec2(aspect, 1.0);
        uv.x += uv.y * slant;
        vec2 p = vec2(uv.x * scale, uv.y * scale * 0.12 + s.now * (0.9 + fi * 0.3));
        vec2 ci = floor(p);
        vec2 cf = fract(p);
        float on = step(0.88, hash12(ci + fi * 17.0));
        float x = abs(cf.x - 0.5 - (hash12(ci + 3.0) - 0.5) * 0.6);
        float line = (1.0 - smoothstep(0.02, 0.07, x)) * smoothstep(0.0, 0.3, cf.y) * (1.0 - smoothstep(0.6, 1.0, cf.y));
        acc += vec3(0.6, 0.68, 0.78) * on * line * (0.12 - fi * 0.025);
    }
    return acc;
}

// ------------------------------------------------------------------ Ghost ship

/** Ship position on its orbit around the anchor (mirrored by Java SeaFx.shipAt). */
vec3 seaShipPos(Scene s, SeaBlk b, out vec2 fwd) {
    float sgn = (b.variant & SEA_V_REVERSE) != 0 ? -1.0 : 1.0;
    float ang = TAU * fract(s.now * float(SEA_GHOST_TURNS) / 24000.0) * sgn + b.dirAng;
    fwd = vec2(cos(ang), -sin(ang)) * sgn;
    return vec3(b.c.x + sin(ang) * b.radius, s.waterY, b.c.z + cos(ang) * b.radius);
}

/** Translucent ghost ship: hull ellipsoid, three masts, tattered sails, lanterns, green rim. */
void seaShip(Scene s, vec3 S, vec2 fwd, vec3 col, float k, inout vec3 color, inout vec3 add) {
    vec2 side = vec2(fwd.y, -fwd.x);
    vec3 o = s.ro - S;
    vec3 ro = vec3(dot(o.xz, fwd), o.y, dot(o.xz, side));
    vec3 rd = vec3(dot(s.rd.xz, fwd), s.rd.y, dot(s.rd.xz, side));
    vec3 oc = ro - vec3(0.0, 8.0, 0.0);
    float bb = dot(oc, rd);
    float cc = dot(oc, oc) - 22.0 * 22.0;
    if (bb * bb - cc < 0.0 || -bb + sqrt(max(bb * bb - cc, 0.0)) < 0.0) return;
    float alpha = 0.0;
    vec3 glow = vec3(0.0);
    vec3 er = vec3(13.0, 3.4, 4.2);
    vec3 eo = (ro - vec3(0.0, 0.6, 0.0)) / er;
    vec3 ed = rd / er;
    float a = dot(ed, ed);
    float b2 = dot(eo, ed);
    float c2 = dot(eo, eo) - 1.0;
    float disc = b2 * b2 - a * c2;
    if (disc > 0.0) {
        float t = (-b2 - sqrt(disc)) / a;
        vec3 p = ro + rd * t;
        if (t > 0.0 && t < s.tScene && p.y > -0.3 && p.y < 2.8) {
            vec3 n = normalize((p - vec3(0.0, 0.6, 0.0)) / (er * er));
            float fres = pow(max(1.0 - abs(dot(n, rd)), 0.0), 2.5);
            alpha = 0.8;
            glow += col * (fres * 1.1 + smoothstep(0.9, 1.0, sin(p.y * 6.0)) * 0.08);
            glow += col * exp(-hbSquare((p.y - 2.8) / 0.12)) * 0.6;
        }
    }
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float mx = (fi - 1.0) * 6.5;
        float mh = i == 1 ? 17.0 : 13.0;
        vec2 h = seaSegRay(ro, rd, vec3(mx, 2.0, 0.0), vec3(mx, 2.0 + mh, 0.0));
        if (h.x < s.tScene) {
            float w = 0.18 + h.x * 0.0015;
            alpha = max(alpha, exp(-hbSquare(h.y / w)) * 0.85);
            glow += col * exp(-h.y / (w * 6.0)) * 0.12;
        }
        if (abs(rd.x) < 1e-4) continue;
        float t = (mx + 0.4 - ro.x) / rd.x;
        if (t <= 0.0 || t > s.tScene) continue;
        vec3 p = ro + rd * t;
        float y0 = 4.5;
        float y1 = mh;
        float hw = mix(4.6, 3.0, clamp((p.y - y0) / (y1 - y0), 0.0, 1.0));
        if (p.y < y0 || p.y > y1 || abs(p.z) > hw) continue;
        float tatter = noiseTex(vec2(p.z * 0.09 + fi * 0.31, p.y * 0.07 - s.now * 0.0004)).r;
        float hole = smoothstep(0.6, 0.68, tatter + (1.0 - (p.y - y0) / (y1 - y0)) * 0.12);
        float edge = max(smoothstep(hw - 0.5, hw, abs(p.z)), max(smoothstep(y0 + 0.5, y0, p.y), smoothstep(y1 - 0.5, y1, p.y)));
        alpha = max(alpha, (1.0 - hole) * 0.55);
        glow += col * ((edge * 0.6 + 0.06) * (1.0 - hole) + exp(-abs(tatter - 0.64) * 40.0) * 0.4);
    }
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        vec3 L = vec3((fi - 1.0) * 9.0, 3.4, i == 1 ? 0.0 : 1.6);
        float t = dot(L - ro, rd);
        if (t <= 0.0 || t > s.tScene) continue;
        float d = length(ro + rd * t - L);
        float w = 0.2 + t * 0.002;
        float fl = 0.75 + 0.25 * sin(s.now * 0.7 + fi * 2.3) * sin(s.now * 0.23 + fi);
        glow += mix(col, vec3(1.0), 0.5) * (exp(-hbSquare(d / w)) * 1.5 + exp(-d / (w * 6.0)) * 0.3) * fl;
    }
    float ghostly = (0.65 + 0.2 * sin(s.now * 0.045)) * k;
    color = mix(color, vec3(0.015, 0.045, 0.04), alpha * ghostly);
    add += glow * ghostly;
}

/** Green fog bank hugging the water around the ship (10 step march inside a cylinder slab). */
void seaFogBank(Scene s, vec3 S, vec3 col, float k, inout vec3 color, inout vec3 add) {
    float R = 30.0;
    float top = 9.0;
    vec2 o = s.ro.xz - S.xz;
    vec2 d = s.rd.xz;
    float a = dot(d, d);
    if (a < 1e-6) return;
    float bq = dot(o, d);
    float disc = bq * bq - a * (dot(o, o) - R * R);
    if (disc <= 0.0) return;
    float sq = sqrt(disc);
    float t0 = max((-bq - sq) / a, 0.0);
    float t1 = min((-bq + sq) / a, s.tScene);
    if (abs(s.rd.y) > 1e-4) {
        float ta = (s.waterY - 1.0 - s.ro.y) / s.rd.y;
        float tb = (s.waterY + top - s.ro.y) / s.rd.y;
        t0 = max(t0, min(ta, tb));
        t1 = min(t1, max(ta, tb));
    }
    if (t1 <= t0) return;
    int n = s.intensity >= 2.0 ? 10 : 6;
    float dt = (t1 - t0) / float(n);
    float jitter = hash12(s.uv * 731.0 + fract(s.now * 0.1)) - 0.5;
    float dens = 0.0;
    for (int i = 0; i < 10; i++) {
        if (i >= n) break;
        vec3 p = s.ro + s.rd * (t0 + (float(i) + 0.5 + jitter * 0.5) * dt);
        float h = p.y - s.waterY;
        float r = length(p.xz - S.xz) / R;
        float nz = noiseTex(p.xz * 0.025 + vec2(s.now * 0.0012, h * 0.05)).r;
        dens += exp(-max(h, 0.0) / 3.0) * smoothstep(1.0, 0.45, r) * smoothstep(0.25, 0.7, nz + 0.25);
    }
    float T = exp(-dens * dt * 0.07);
    vec3 fogC = col * 0.3 + vec3(0.02, 0.05, 0.045);
    color = mix(color, fogC, (1.0 - T) * k);
    add += col * (1.0 - T) * 0.12 * k;
}

/** Ghost ship raid: eerie grade, green mist, the ship on its orbit, fog bank and wisps. */
void seaGhost(Scene s, SeaBlk b, float k, inout vec3 color, inout vec3 add) {
    float st = b.strength * k;
    vec3 col = b.col;
    float l = luma(color);
    color = mix(color, l * vec3(0.55, 1.0, 0.82) + vec3(0.0, 0.015, 0.01), 0.42 * st) * mix(1.0, 0.82, st);
    vec3 mist = col * 0.25 + vec3(0.02, 0.05, 0.045);
    float near = s.sky ? 1.0 : 1.0 - exp(-s.tScene * 0.012);
    color = mix(color, mist, near * 0.3 * st * (1.0 - smoothstep(0.0, 0.4, s.rd.y)));
    vec2 fwd;
    vec3 S = seaShipPos(s, b, fwd);
    if (s.surface && abs(s.wp.y - s.waterY) < 1.5) {
        float d = length(s.wp.xz - S.xz);
        float shimmer = 0.7 + 0.3 * noiseTex(s.wp.xz * 0.08 + s.now * 0.002).g;
        add += col * exp(-d / 14.0) * 0.2 * shimmer * k;
    }
    seaShip(s, S, fwd, col, k, color, add);
    seaFogBank(s, S, col, k, color, add);
    for (int i = 0; i < 6; i++) {
        float fi = float(i);
        vec3 h3 = vec3(hash12(vec2(fi, 1.3)), hash12(vec2(fi, 2.9)), hash12(vec2(fi, 5.1)));
        float a = h3.x * TAU + s.now * 0.004 * (h3.y + 0.5);
        float rr = 8.0 + h3.y * 22.0;
        vec3 P = S + vec3(sin(a) * rr, 1.5 + h3.z * 6.0 + sin(s.now * 0.05 + fi) * 0.8, cos(a) * rr);
        float pulse = 0.6 + 0.4 * sin(s.now * 0.11 + fi * 1.7);
        add += mix(col, vec3(0.9, 1.0, 0.95), 0.4) * seaOrb(s, P, 0.25) * pulse * k;
    }
}
#endif
