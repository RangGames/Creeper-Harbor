#ifndef HARBOR_FX_SEA_MORE_GLSL
#define HARBOR_FX_SEA_MORE_GLSL
#include <harbor:fx_sea_draw.glsl>

// Drawing helpers of the sea event layer, part two (included by fx_sea.glsl): migration,
// tournament zone, celebration, the horizon warnings and the effect rows.

// ------------------------------------------------------------------ Migration

/** Great fish migration: school shadows drifting under the surface, glints where they pass. */
void seaMigration(Scene s, SeaBlk b, float k, inout vec3 color, inout vec3 add) {
    float st = b.strength * k;
    if (st <= 0.01) return;
    color = mix(color, color * vec3(0.95, 1.04, 1.08), 0.5 * st);
    if (!s.surface || abs(s.wp.y - s.waterY) > 1.3 || s.tScene > 110.0) return;
    vec2 F = b.dir;
    vec2 P = vec2(F.y, -F.x);
    vec2 q = s.wp.xz - b.c.xz;
    vec2 uv = vec2(dot(q, F) - s.now * 0.11, dot(q, P));
    vec2 cs = vec2(26.0, 17.0);
    vec2 gi = floor(uv / cs);
    float body = 0.0;
    float front = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 cell = gi + vec2(float(x), float(y));
            float hh = hash12(cell + 0.5);
            if (hh > 0.6) continue;
            vec2 ctr = (cell + 0.5 + (hash22(cell) - 0.5) * 0.5) * cs;
            float len = 9.0 + hash12(cell + 2.0) * 9.0;
            float wid = 2.5 + hash12(cell + 4.0) * 3.0;
            vec2 l = uv - ctr;
            float wob = sin(l.x * 0.35 + s.now * 0.2 + hh * 20.0) * 0.8;
            float e = length(vec2(l.x / len, (l.y + wob) / wid));
            float bdy = 1.0 - smoothstep(0.55, 1.0, e);
            body = max(body, bdy);
            front = max(front, bdy * smoothstep(-0.2, 0.9, l.x / len));
        }
    }
    if (body <= 0.0) return;
    float dots = 1.0 - smoothstep(0.15, 0.45, noiseTex(uv * 0.11).g);
    float shade = body * mix(0.45, 1.0, dots);
    float fadeD = 1.0 - smoothstep(60.0, 110.0, s.tScene);
    color = color * (1.0 - shade * 0.5 * st * fadeD) + vec3(0.0, 0.015, 0.04) * shade * st;
    float tw = hash12(floor(s.wp.xz * 2.5) + floor(s.now * 0.35));
    float glint = step(0.965, tw) * front * fadeD;
    add += (mix(vec3(0.8, 0.95, 1.0), b.col, 0.3) * glint * 1.2 + b.col * front * 0.05) * st;
}

// ------------------------------------------------------------------ Tournament

/** Glowing wall of a vertical ring (radius R around c, h high): light to add. */
vec3 seaRingWall(Scene s, vec3 c, float R, float h, vec3 col, float sweepPhase) {
    vec2 o = s.ro.xz - c.xz;
    vec2 d = s.rd.xz;
    float a = dot(d, d);
    if (a < 1e-6) return vec3(0.0);
    float bq = dot(o, d);
    float disc = bq * bq - a * (dot(o, o) - R * R);
    if (disc <= 0.0) return vec3(0.0);
    float sq = sqrt(disc);
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 2; i++) {
        float t = (-bq + (i == 0 ? -sq : sq)) / a;
        if (t <= 0.0 || t > s.tScene) continue;
        vec3 p = s.ro + s.rd * t;
        float y = p.y - c.y;
        if (y < 0.0 || y > h + 0.3) continue;
        float f = clamp(y / h, 0.0, 1.0);
        float grad = pow(1.0 - f, 2.0) * 0.35;
        float topLine = exp(-pow((y - h) / (0.08 + t * 0.001), 2.0)) * 0.9;
        float scan = smoothstep(0.85, 1.0, sin(y * 9.0 - s.now * 0.25)) * 0.25 * (1.0 - f);
        vec2 q = p.xz - c.xz;
        float sweep = pow(max(cos(atan(q.x, q.y) - sweepPhase), 0.0), 24.0) * 0.8 * (1.0 - f);
        float distF = mix(0.5, 1.0, 1.0 / (1.0 + t * 0.01));
        acc += (col * (grad + scan + sweep) + mix(col, vec3(1.0), 0.6) * topLine) * (i == 0 ? 1.0 : 0.55) * distF;
    }
    return acc;
}

/** Competition zone: dashed glowing rail on the water and a low translucent curtain. */
void seaTournament(Scene s, SeaBlk b, float k, inout vec3 color, inout vec3 add) {
    float st = b.strength * k;
    float R = b.radius;
    if (R < 2.0 || st <= 0.01) return;
    vec3 col = b.col;
    if (!s.sky && abs(s.wp.y - s.waterY) < 1.6) {
        vec2 q = s.wp.xz - b.c.xz;
        float d = length(q);
        float band = exp(-pow((d - R) / (0.35 + s.px * 1.5), 2.0));
        float dashes = max(floor(TAU * R / 4.0), 4.0);
        float fr = fract(atan(q.x, q.y) / TAU * dashes - s.now * 0.02);
        float dash = smoothstep(0.1, 0.2, fr) * smoothstep(0.65, 0.55, fr);
        float inner = smoothstep(R, R - 6.0, d) * step(d, R);
        add += (mix(col, vec3(1.0), 0.5) * band * (0.6 + 0.8 * dash)
                + col * exp(-abs(d - R) / 2.5) * 0.25 + vec3(0.45, 0.95, 1.0) * inner * 0.04) * st;
    }
    add += seaRingWall(s, vec3(b.c.x, s.waterY, b.c.z), R, 3.5, col, s.now * 0.035) * st;
}

// ------------------------------------------------------------------ Special

/** A gentle celebration: warm grade, golden glitter, a soft light column, rising motes. */
void seaSpecial(Scene s, SeaBlk b, float k, inout vec3 color, inout vec3 add) {
    float st = b.strength * k;
    vec3 col = b.col;
    color = mix(color, color * vec3(1.08, 1.0, 0.86) + col * 0.02, 0.6 * st);
    if (s.surface && abs(s.wp.y - s.waterY) < 1.3 && s.tScene < 120.0) {
        float sp = 1.0 - smoothstep(0.0, 0.08, noiseTex(s.wp.xz * 0.05 + s.now * 0.0012).g);
        float tw = 0.5 + 0.5 * sin(s.now * 0.3 + hash12(floor(s.wp.xz * 2.0)) * 30.0);
        add += mix(col, vec3(1.0), 0.5) * sp * tw * 0.7 * st;
        float d = length(s.wp.xz - b.c.xz);
        add += col * exp(-pow(d / max(b.radius, 4.0), 2.0)) * 0.2 * k;
    }
    vec2 h = rayToVertical(s, b.c.xz);
    if (h.x < s.tScene) {
        float y = s.ro.y + s.rd.y * h.x - s.waterY;
        if (y > 0.0 && y < 60.0) {
            float w = 1.5 + h.x * 0.002;
            float beam = exp(-pow(h.y / w, 2.0)) * 0.5 + exp(-h.y / (w * 5.0)) * 0.15;
            add += col * beam * (1.0 - y / 60.0) * smoothstep(0.0, 4.0, y) * k * (0.8 + 0.2 * sin(s.now * 0.05));
        }
    }
    for (int i = 0; i < 10; i++) {
        float fi = float(i);
        vec3 h3 = vec3(hash12(vec2(fi, 7.1)), hash12(vec2(fi, 8.3)), hash12(vec2(fi, 9.7)));
        float life = fract(s.now * (0.004 + h3.z * 0.003) + h3.x);
        // World-anchored motes wrapped into a 24-block box around the camera: they stay put while
        // the viewer moves (following the server's eye position made them drag behind)
        vec2 world = h3.xy * 24.0 + vec2(sin(s.now * 0.02 + fi), cos(s.now * 0.017 + fi)) * 0.8;
        vec2 rel = mod(world - s.ro.xz + 12.0, 24.0) - 12.0;
        vec3 P = vec3(s.ro.x + rel.x, s.waterY - 1.5 + life * 7.0, s.ro.z + rel.y);
        add += mix(col, vec3(1.0), 0.4) * seaOrb(s, P, 0.05) * sin(life * PI) * 0.6 * st;
    }
}

/** Screen bokeh for the special event: a few soft drifting light disks. */
vec3 seaBokeh(Scene s, SeaBlk b, float aspect) {
    vec3 acc = vec3(0.0);
    vec2 uv = s.uv * vec2(aspect, 1.0);
    for (int i = 0; i < 6; i++) {
        float fi = float(i);
        vec3 h3 = vec3(hash12(vec2(fi, 3.3)), hash12(vec2(fi, 4.4)), hash12(vec2(fi, 5.5)));
        vec2 c = vec2(h3.x * aspect, fract(h3.y + s.now * 0.0006 * (0.5 + h3.z)));
        float r = 0.03 + h3.z * 0.05;
        float d = length(uv - c);
        float disk = smoothstep(r, r * 0.85, d) * 0.05 + exp(-pow((d - r) / 0.004, 2.0)) * 0.03;
        acc += b.col * disk * (0.5 + 0.5 * sin(s.now * 0.03 + fi * 2.0));
    }
    return acc;
}

// ------------------------------------------------------------------ Warning on the horizon

/** Before the start: a phenomenon on the horizon in the event's direction, growing to the start. */
void seaWarn(Scene s, SeaBlk b, float k, inout vec3 color, inout vec3 add) {
    vec2 toC = b.c.xz - s.ro.xz;
    float dc = length(toC);
    vec2 dirC = dc > 1.0 ? toC / dc : b.dir;
    float D = clamp(dc, 200.0, 380.0);
    vec3 H = vec3(s.ro.x + dirC.x * D, s.waterY, s.ro.z + dirC.y * D);
    vec2 perp = vec2(dirC.y, -dirC.x);
    float m = k * mix(0.35, 1.0, b.strength);
    float far = s.sky ? 1.0 : smoothstep(50.0, 150.0, s.tScene);
    float az = seaAz(s, dirC);
    vec3 col = b.col;
    if (b.type == SEA_T_STORM) {
        seaStormFar(s, b, dirC, D, m, true, color, add);
    } else if (b.type == SEA_T_GHOST) {
        float cell = floor(s.now / 8.0);
        float on = step(0.5, hash12(vec2(cell, 5.3))) * seaFlicker((s.now - cell * 8.0) * 1.2);
        float bAz = (hash12(vec2(cell, 9.1)) - 0.5) * 0.6;
        add += col * on * exp(-pow((az - bAz) / 0.2, 2.0)) * exp(-pow(s.rd.y / 0.1, 2.0)) * far * m * 0.6;
        if (on > 0.2) {
            vec2 bd = rot2(bAz) * dirC;
            vec3 bot = vec3(s.ro.x + bd.x * D, s.waterY, s.ro.z + bd.y * D);
            vec2 g = seaBolt(s, bot + vec3(0.0, 60.0, 0.0), bot, cell * 1.7, 0.25, true);
            add += (mix(col, vec3(1.0), 0.6) * g.x * 1.6 + col * g.y * 0.45) * on * m;
        }
        for (int i = 0; i < 5; i++) {
            float fi = float(i);
            vec3 P = H + vec3(perp.x * (fi - 2.0) * 16.0, 2.0 + hash12(vec2(fi, 2.0)) * 5.0
                              + sin(s.now * 0.04 + fi * 1.3) * 1.5, perp.y * (fi - 2.0) * 16.0);
            float pulse = 0.55 + 0.45 * sin(s.now * 0.09 + fi * 2.1);
            add += col * seaOrb(s, P, 0.8) * pulse * m;
        }
    } else if (b.type == SEA_T_MIGRATION) {
        float band = exp(-pow(az / 0.5, 2.0)) * exp(-pow(s.rd.y / 0.025, 2.0)) * far;
        float glitter = step(0.9, hash12(floor(vec2(az * 900.0, s.rd.y * 900.0)) + floor(s.now * 0.4)));
        add += (vec3(0.85, 0.95, 1.0) * glitter * 0.9 + col * 0.08) * band * m;
        for (int i = 0; i < 3; i++) {
            float fi = float(i);
            float ph = fract(s.now / 50.0 + fi * 0.37);
            vec3 P0 = H + vec3(perp.x, 0.0, perp.y) * (fi - 1.0) * 22.0;
            vec2 h = rayToVertical(s, P0.xz);
            if (h.x > s.tScene) continue;
            float y = s.ro.y + s.rd.y * h.x - s.waterY;
            float height = 9.0 * sin(ph * PI);
            float rad = 1.2 + max(y, 0.0) * 0.25 + h.x * 0.002;
            float puff = smoothstep(rad, 0.0, h.y) * step(0.0, y) * (1.0 - smoothstep(height * 0.6, height + 0.01, y));
            add += vec3(0.8, 0.88, 0.95) * puff * 0.6 * m;
        }
    } else if (b.type == SEA_T_TOURNAMENT) {
        for (int i = 0; i < 2; i++) {
            float fi = float(i);
            vec3 base = H + vec3(perp.x, 0.0, perp.y) * (fi * 2.0 - 1.0) * 25.0;
            float sweep = sin(s.now * 0.03 + fi * 2.0) * 0.45;
            vec3 d = normalize(vec3(perp.x * sweep - dirC.x * 0.25, 1.0, perp.y * sweep - dirC.y * 0.25));
            vec2 h = seaSeg(s, base, base + d * 160.0);
            if (h.x > s.tScene) continue;
            float w = 1.5 + h.x * 0.004;
            add += col * (exp(-pow(h.y / w, 2.0)) * 0.7 + exp(-h.y / (w * 4.0)) * 0.15) * m;
        }
    } else {
        vec2 h = rayToVertical(s, H.xz);
        if (h.x < s.tScene) {
            float y = s.ro.y + s.rd.y * h.x - s.waterY;
            float w = 4.0 + h.x * 0.003;
            if (y > 0.0 && y < 120.0) add += col * exp(-h.y / w) * (1.0 - y / 120.0) * 0.5 * m;
        }
        add += col * exp(-pow(az / 0.6, 2.0)) * exp(-pow(s.rd.y / 0.06, 2.0)) * far * 0.15 * m;
    }
}

// ------------------------------------------------------------------ Effect rows

/** Tournament start/end burst: a ring wall shooting up from the zone border and a ring wave. */
vec3 seaBurst(ShFx f, Scene s) {
    float e = 1.0 - pow(1.0 - f.prog, 3.0);
    float h = max(f.aux, 4.0) * e;
    vec3 c = vec3(0.0);
    vec3 hot = mix(f.col, vec3(1.0), 0.6);
    if (!s.sky && abs(s.wp.y - f.p.y) < 1.6) {
        float d = length(s.wp.xz - f.p.xz);
        float Rr = f.size * (1.0 + 0.12 * e);
        c += hot * exp(-pow((d - Rr) / (0.5 + s.px), 2.0)) * (1.0 - f.prog) * 1.4;
    }
    if (h > 0.2) c += seaRingWall(s, f.p, f.size, h, f.col, f.prog * TAU) * 1.6;
    return c * (1.0 - smoothstep(0.55, 1.0, f.prog));
}
#endif
