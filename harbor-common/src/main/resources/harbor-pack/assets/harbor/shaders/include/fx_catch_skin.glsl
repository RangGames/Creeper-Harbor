#ifndef HARBOR_FX_CATCH_SKIN_GLSL
#define HARBOR_FX_CATCH_SKIN_GLSL

// Catch effect cosmetics (Harbor-Shop catch_fx with a shader skin): kind SH_K_CATCH_SKIN, style =
// skin (SH_CS_*), size = radius, aux = height. Included by fx_generic.glsl. Every skin returns
// light to add and bails out early when the view ray passes far from the effect.

/** Intersections of the view ray with a vertical cylinder around c: (t0, t1), t1 < t0 = none. */
vec2 skCylinder(Scene s, vec2 c, float r) {
    vec2 o = s.ro.xz - c;
    vec2 d = s.rd.xz;
    float a = max(dot(d, d), 1e-6);
    float b = dot(o, d);
    float k = b * b - a * (dot(o, o) - r * r);
    if (k < 0.0) return vec2(1.0, -1.0);
    k = sqrt(k);
    return vec2((-b - k) / a, (-b + k) / a);
}

/** Closest approach of the view ray to segment ab: (distance, ray t). */
vec2 skSegment(Scene s, vec3 a, vec3 b) {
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

/** Camera facing basis at the view ray: (right, up). */
void skBasis(Scene s, out vec3 r, out vec3 u) {
    vec3 side = cross(s.rd, vec3(0.0, 1.0, 0.0));
    r = dot(side, side) < 1e-4 ? vec3(1.0, 0.0, 0.0) : normalize(side);
    u = cross(r, s.rd);
}

/** View plane offset of the closest point of the ray to p: (right, up) and ray t in z. */
vec3 skLocal(Scene s, vec3 p, vec3 r, vec3 u) {
    float t = max(dot(p - s.ro, s.rd), 0.0);
    vec3 q = s.ro + s.rd * t - p;
    return vec3(dot(q, r), dot(q, u), t);
}

/** Soft glow disk on the water or ground around the spot. */
vec3 skFloor(ShFx f, Scene s, float R, vec3 hue, float k) {
    if (!s.surface || abs(s.wp.y - f.p.y) > 1.2) return vec3(0.0);
    float d = length(s.wp.xz - f.p.xz);
    float ring = exp(-pow((d - R) / (0.06 + s.px), 2.0));
    return hue * (ring * 0.7 + exp(-d * d / (R * R)) * 0.25) * k;
}

/** Bounding test: the ray passes within reach of the effect column. */
bool skFar(ShFx f, Scene s, float R, float H) {
    vec2 b = rayToPoint(s, f.p + vec3(0.0, H * 0.5, 0.0));
    return b.y > R * 2.2 + H * 0.6 || b.x > s.tScene + R * 2.0 + H;
}

// ------------------------------------------------------------------ 0 Aurora

/** A swaying curtain of green, cyan and violet light with vertical rays. */
vec3 skAurora(ShFx f, Scene s, float R, float H, float e) {
    vec3 c = vec3(0.0);
    vec2 cyl = skCylinder(s, f.p.xz, R);
    for (int side = 0; side < 2; side++) {
        float t = side == 0 ? cyl.x : cyl.y;
        if (cyl.y < cyl.x || t <= 0.0 || t > s.tScene) continue;
        vec3 p = s.ro + s.rd * t - f.p;
        float a = atan(p.x, p.z);
        float y = p.y + 0.6 * sin(a * 3.0 + s.now * 0.06);
        float top = H * e;
        if (y < 0.0 || y > top + 1.0) continue;
        float h = clamp(y / H, 0.0, 1.0);
        float rays = pow(vnoise2(vec2(a * 9.0, s.now * 0.02)), 2.0) * 1.4 + 0.2;
        float fold = 0.6 + 0.4 * sin(a * 5.0 - s.now * 0.08 + y * 0.4);
        float v = smoothstep(0.0, 0.6, y) * smoothstep(top + 1.0, top - 0.5, y) * pow(1.0 - h, 0.7);
        vec3 hue = mix(vec3(0.15, 1.0, 0.55), vec3(0.2, 0.75, 1.0), smoothstep(0.1, 0.5, h));
        hue = mix(hue, vec3(0.8, 0.35, 1.0), smoothstep(0.45, 0.95, h));
        c += hue * rays * fold * v * (side == 0 ? 0.7 : 0.35);
    }
    return c + skFloor(f, s, R, vec3(0.2, 1.0, 0.7), 0.8);
}

// ------------------------------------------------------------------ 1 Cherry blossom

/** Pink petals swirling up around the spot and drifting down, a pink ring on the water. */
vec3 skSakura(ShFx f, Scene s, float R, float H, float e) {
    vec3 r, u;
    skBasis(s, r, u);
    vec3 c = vec3(0.0);
    for (int k = 0; k < 36; k++) {
        float fk = float(k);
        float h1 = hash12(vec2(fk, 3.7));
        float h2 = hash12(vec2(fk, 9.1));
        float h3 = hash12(vec2(fk, 1.3));
        float rise = min(f.prog * (1.2 + h1), 1.0);
        float th = h2 * TAU + f.age * (0.05 + 0.04 * h3) + rise * 3.0;
        float rad = R * (0.35 + 0.75 * h3) * (0.6 + 0.6 * rise);
        float y = H * (0.75 * rise * (0.5 + 0.5 * h1)) - max(f.prog - 0.6, 0.0) * H * 0.6 * h2;
        vec3 pos = f.p + vec3(sin(th) * rad, max(y, 0.05), cos(th) * rad);
        vec3 q = skLocal(s, pos, r, u);
        if (q.z > s.tScene) continue;
        float spin = f.age * (0.2 + 0.2 * h1) + fk;
        vec2 l = rot2(spin) * q.xy;
        float flip = 0.35 + 0.65 * abs(sin(spin * 0.7));
        float d = length(vec2(l.x / (0.09 * flip), l.y / 0.055));
        vec3 hue = mix(vec3(1.0, 0.55, 0.72), vec3(1.0, 0.88, 0.92), h2);
        c += hue * (smoothstep(1.0, 0.6, d) * 0.9 + exp(-d * 1.5) * 0.15);
    }
    return c + skFloor(f, s, R * 1.1, vec3(1.0, 0.5, 0.7), 0.6);
}

// ------------------------------------------------------------------ 2 Starfall

/** Shooting stars dive into the spot, then four-pointed stars twinkle in a dome above it. */
vec3 skStarfall(ShFx f, Scene s, float R, float H, float e) {
    vec3 r, u;
    skBasis(s, r, u);
    vec3 c = vec3(0.0);
    for (int k = 0; k < 8; k++) {
        float fk = float(k);
        float h1 = hash12(vec2(fk, 5.3));
        float h2 = hash12(vec2(fk, 2.9));
        float t0 = h1 * 14.0;
        float a = (f.age - t0) / 10.0;
        if (a < 0.0 || a > 1.4) continue;
        float ang = h2 * TAU;
        vec3 from = f.p + vec3(sin(ang) * R * 3.0, H * 1.6, cos(ang) * R * 3.0);
        vec3 head = mix(from, f.p + vec3(0.0, 0.3, 0.0), min(a, 1.0));
        vec3 tail = mix(from, head, 0.7);
        vec2 hit = skSegment(s, tail, head);
        if (hit.y < s.tScene && a < 1.0) {
            vec3 hue = mix(vec3(1.0, 0.9, 0.6), vec3(0.6, 0.8, 1.0), h2);
            c += hue * (exp(-pow(hit.x / 0.05, 2.0)) * 1.4 + exp(-hit.x / 0.25) * 0.15);
        }
        if (a > 1.0) {
            float burst = exp(-(a - 1.0) * 8.0);
            vec2 b = rayToPoint(s, f.p + vec3(0.0, 0.3, 0.0));
            if (b.x < s.tScene) c += vec3(1.0, 0.95, 0.8) * exp(-b.y / (0.3 + R * 0.4)) * burst * 0.8;
        }
    }
    for (int k = 0; k < 18; k++) {
        float fk = float(k);
        float h1 = hash12(vec2(fk, 7.7));
        float h2 = hash12(vec2(fk, 4.4));
        float h3 = hash12(vec2(fk, 8.8));
        float appear = smoothstep(0.15 + h1 * 0.3, 0.3 + h1 * 0.3, f.prog);
        if (appear <= 0.0) continue;
        float th = h2 * TAU + s.now * 0.01;
        float el = 0.2 + 1.2 * h3;
        vec3 pos = f.p + vec3(sin(th) * cos(el) * R * 1.4, sin(el) * H * 0.7 + 0.5, cos(th) * cos(el) * R * 1.4);
        vec3 q = skLocal(s, pos, r, u);
        if (q.z > s.tScene) continue;
        float tw = 0.5 + 0.5 * sin(s.now * (0.6 + h1) + fk * 1.7);
        float w = 0.012 + 0.0015 * q.z;
        float star = exp(-abs(q.x) / w) * exp(-abs(q.y) / (w * 9.0)) + exp(-abs(q.y) / w) * exp(-abs(q.x) / (w * 9.0));
        star += exp(-length(q.xy) / (w * 2.0)) * 0.8;
        vec3 hue = mix(vec3(1.0, 0.92, 0.6), vec3(0.7, 0.85, 1.0), h3);
        c += hue * star * appear * (0.5 + tw);
    }
    return c + skFloor(f, s, R, vec3(1.0, 0.9, 0.6), 0.5);
}

// ------------------------------------------------------------------ 3 Flame

vec3 skFireRamp(float x) {
    vec3 c = mix(vec3(0.55, 0.04, 0.0), vec3(1.0, 0.38, 0.05), smoothstep(0.0, 0.45, x));
    return mix(c, vec3(1.0, 0.9, 0.55), smoothstep(0.45, 1.0, x));
}

/** A ring of fire tongues licking up around the spot with embers rising. */
vec3 skFlame(ShFx f, Scene s, float R, float H, float e) {
    vec3 c = vec3(0.0);
    float Rf = R * 0.8;
    float Hf = H * 0.55 * e;
    vec2 cyl = skCylinder(s, f.p.xz, Rf);
    for (int side = 0; side < 2; side++) {
        float t = side == 0 ? cyl.x : cyl.y;
        if (cyl.y < cyl.x || t <= 0.0 || t > s.tScene) continue;
        vec3 p = s.ro + s.rd * t - f.p;
        float a = atan(p.x, p.z);
        if (p.y < 0.0 || p.y > Hf + 1.0) continue;
        float h = p.y / max(Hf, 0.1);
        float n = fbm2(vec2(a * 3.0 + 0.3 * sin(p.y * 2.0), p.y * 1.4 - s.now * 0.22));
        float m = smoothstep(h - 0.05, h + 0.25, n * 1.25);
        c += skFireRamp(m * (1.0 - h * 0.5)) * m * (side == 0 ? 1.1 : 0.5);
    }
    vec3 r, u;
    skBasis(s, r, u);
    for (int k = 0; k < 16; k++) {
        float fk = float(k);
        float h1 = hash12(vec2(fk, 6.1));
        float h2 = hash12(vec2(fk, 2.2));
        float ph = fract(f.age / (20.0 + 15.0 * h1) + h2);
        float th = h2 * TAU + ph * 2.0;
        vec3 pos = f.p + vec3(sin(th) * Rf * (0.4 + 0.6 * h1), ph * H * 0.9, cos(th) * Rf * (0.4 + 0.6 * h1));
        vec3 q = skLocal(s, pos, r, u);
        if (q.z > s.tScene) continue;
        c += skFireRamp(1.0 - ph) * exp(-pow(length(q.xy) / 0.045, 2.0)) * (1.0 - ph) * 1.5;
    }
    return c + skFloor(f, s, Rf, vec3(1.0, 0.45, 0.1), 0.9);
}

// ------------------------------------------------------------------ 4 Thunder

/** Lightning bolts strike the spot three times, an electric ring crackles on the water. */
vec3 skThunder(ShFx f, Scene s, float R, float H, float e) {
    vec3 c = vec3(0.0);
    vec3 hue = vec3(0.65, 0.8, 1.0);
    for (int k = 0; k < 3; k++) {
        float fk = float(k);
        float t0 = fk * 9.0 + 2.0;
        float a = f.age - t0;
        if (a < 0.0 || a > 10.0) continue;
        float flash = exp(-a / 2.5) * (0.6 + 0.4 * step(fract(a * 0.9), 0.5));
        vec3 prev = f.p + vec3((hash12(vec2(fk, 0.5)) - 0.5) * R, H * 1.8, (hash12(vec2(fk, 1.5)) - 0.5) * R);
        for (int j = 1; j <= 7; j++) {
            float fj = float(j);
            float y = H * 1.8 * (1.0 - fj / 7.0);
            float jit = j == 7 ? 0.0 : R * 0.45;
            vec3 next = f.p + vec3((hash12(vec2(fk * 7.0 + fj, 2.0)) - 0.5) * jit, y, (hash12(vec2(fk * 7.0 + fj, 3.0)) - 0.5) * jit);
            vec2 hit = skSegment(s, prev, next);
            if (hit.y < s.tScene) {
                c += (vec3(1.0) * exp(-pow(hit.x / 0.035, 2.0)) * 1.8 + hue * exp(-hit.x / 0.3) * 0.35) * flash;
            }
            prev = next;
        }
        vec2 b = rayToPoint(s, f.p + vec3(0.0, 0.4, 0.0));
        if (b.x < s.tScene) c += hue * exp(-b.y / (R * 0.6)) * flash * 0.6;
    }
    if (s.surface && abs(s.wp.y - f.p.y) < 1.2) {
        vec2 q = s.wp.xz - f.p.xz;
        float d = length(q);
        float a = atan(q.x, q.y);
        float jag = (vnoise2(vec2(a * 8.0, s.now * 0.5)) - 0.5) * 0.35;
        float ring = exp(-pow((d - R * (1.0 + jag)) / (0.05 + s.px), 2.0));
        float crackle = step(0.55, vnoise2(vec2(a * 20.0, s.now * 0.9)));
        c += hue * ring * (0.5 + crackle) * e;
    }
    return c;
}

// ------------------------------------------------------------------ 5 Tide

/** Two water ribbons spiral up into a column, bubbles rise, a foam ring spreads on the water. */
vec3 skTide(ShFx f, Scene s, float R, float H, float e) {
    vec3 c = vec3(0.0);
    vec3 water = vec3(0.35, 0.85, 1.0);
    float top = H * 0.8 * e;
    for (int side = 0; side < 2; side++) {
        float off = float(side) * PI;
        vec3 prev = f.p;
        for (int j = 0; j <= 16; j++) {
            float y = top * float(j) / 16.0;
            float rad = R * (0.95 - 0.45 * y / max(H, 0.1));
            float th = y * 1.1 + s.now * 0.18 + off;
            vec3 next = f.p + vec3(sin(th) * rad, y, cos(th) * rad);
            if (j > 0) {
                vec2 hit = skSegment(s, prev, next);
                if (hit.y < s.tScene) {
                    float w = 0.07 * (1.0 - 0.5 * y / max(H, 0.1));
                    c += mix(water, vec3(0.9, 0.98, 1.0), 0.4) * exp(-pow(hit.x / w, 2.0)) * 0.9;
                    c += water * exp(-hit.x / 0.25) * 0.06;
                }
            }
            prev = next;
        }
    }
    vec3 r, u;
    skBasis(s, r, u);
    for (int k = 0; k < 14; k++) {
        float fk = float(k);
        float h1 = hash12(vec2(fk, 3.3));
        float h2 = hash12(vec2(fk, 5.5));
        float ph = fract(f.age / (25.0 + 15.0 * h1) + h2);
        float th = h2 * TAU;
        vec3 pos = f.p + vec3(sin(th) * R * 0.5 * h1, ph * top, cos(th) * R * 0.5 * h1);
        vec3 q = skLocal(s, pos, r, u);
        if (q.z > s.tScene) continue;
        float d = length(q.xy);
        float rb = 0.05 + 0.04 * h1;
        c += vec3(0.85, 0.97, 1.0) * exp(-pow((d - rb) / 0.012, 2.0)) * 0.9 * (1.0 - ph);
    }
    if (s.surface && abs(s.wp.y - f.p.y) < 1.2) {
        float d = length(s.wp.xz - f.p.xz);
        float Rr = R * (0.8 + 1.4 * f.prog);
        c += vec3(0.9, 0.97, 1.0) * exp(-pow((d - Rr) / (0.08 + s.px), 2.0)) * (1.0 - f.prog);
    }
    return c;
}

// ------------------------------------------------------------------ 6 Hearts

float skHeart(vec2 p) {
    p.x = abs(p.x);
    if (p.y + p.x > 1.0) return sqrt(dot(p - vec2(0.25, 0.75), p - vec2(0.25, 0.75))) - sqrt(2.0) / 4.0;
    vec2 a = p - vec2(0.0, 1.0);
    vec2 b = p - 0.5 * max(p.x + p.y, 0.0);
    return sqrt(min(dot(a, a), dot(b, b))) * sign(p.x - p.y);
}

/** Hearts float up and sway, a pink glow on the water. */
vec3 skHearts(ShFx f, Scene s, float R, float H, float e) {
    vec3 r, u;
    skBasis(s, r, u);
    vec3 c = vec3(0.0);
    for (int k = 0; k < 12; k++) {
        float fk = float(k);
        float h1 = hash12(vec2(fk, 1.9));
        float h2 = hash12(vec2(fk, 6.6));
        float t0 = h1 * 25.0;
        float a = (f.age - t0) / 35.0;
        if (a < 0.0 || a > 1.0) continue;
        float th = h2 * TAU;
        vec3 pos = f.p + vec3(sin(th) * R * 0.8 * h2 + sin(a * 6.0 + fk) * 0.25, 0.3 + a * H * 0.8, cos(th) * R * 0.8 * h1);
        vec3 q = skLocal(s, pos, r, u);
        if (q.z > s.tScene) continue;
        float size = (0.14 + 0.1 * h1) * smoothstep(0.0, 0.15, a);
        vec2 l = q.xy / max(size, 0.01);
        float d = skHeart(vec2(l.x, -l.y + 0.55) * 0.9);
        vec3 hue = mix(vec3(1.0, 0.25, 0.45), vec3(1.0, 0.6, 0.8), h2);
        float fade = 1.0 - smoothstep(0.7, 1.0, a);
        c += hue * (smoothstep(0.03, -0.03, d) * 0.9 + exp(-max(d, 0.0) * 6.0) * 0.25) * fade;
    }
    return c + skFloor(f, s, R, vec3(1.0, 0.35, 0.55), 0.7);
}

// ------------------------------------------------------------------ 7 Galaxy

/** A spiral galaxy opens above the spot and turns, joined to the water by a thin beam. */
vec3 skGalaxy(ShFx f, Scene s, float R, float H, float e) {
    vec3 c = vec3(0.0);
    float gy = f.p.y + H * 0.55;
    float GR = R * 2.0 * e;
    float t = rayPlaneY(s, gy);
    if (t > 0.0 && t < s.tScene) {
        vec2 q = (s.ro + s.rd * t).xz - f.p.xz;
        float d = length(q) / max(GR, 0.1);
        if (d < 1.3) {
            float a = atan(q.x, q.y) - s.now * 0.03;
            float arms = pow(0.5 + 0.5 * cos(2.0 * (a + log(d + 0.05) * 2.6)), 3.0);
            float body = exp(-d * 2.2) * (0.35 + arms * 0.9) * smoothstep(1.3, 0.8, d);
            vec2 cell = floor(q * 6.0);
            float star = step(0.93, hash12(cell)) * exp(-length(fract(q * 6.0) - 0.5) * 9.0) * smoothstep(1.2, 0.4, d);
            vec3 hue = mix(vec3(0.55, 0.35, 1.0), vec3(0.3, 0.6, 1.0), arms);
            hue = mix(vec3(1.0, 0.9, 0.95), hue, smoothstep(0.0, 0.35, d));
            c += hue * body * 1.1 + vec3(1.0) * star * 1.2;
        }
    }
    vec2 hv = rayToVertical(s, f.p.xz);
    float y = s.ro.y + s.rd.y * hv.x;
    if (hv.x < s.tScene && y > f.p.y && y < gy) {
        c += vec3(0.6, 0.5, 1.0) * exp(-pow(hv.y / 0.06, 2.0)) * 0.7 * e;
    }
    return c + skFloor(f, s, R * 0.8, vec3(0.6, 0.4, 1.0), 0.5);
}

// ------------------------------------------------------------------ Dispatch

vec3 drawCatchSkin(ShFx f, Scene s) {
    float R = max(f.size, 0.5);
    float H = max(f.aux, 2.0);
    if (skFar(f, s, R * (f.style == SH_CS_GALAXY ? 2.2 : 1.0) + 1.0, H * (f.style == SH_CS_THUNDER ? 2.0 : 1.2))) return vec3(0.0);
    float e = 1.0 - pow(1.0 - min(f.prog * 2.0, 1.0), 3.0);
    vec3 c;
    if (f.style == SH_CS_AURORA) c = skAurora(f, s, R, H, e);
    else if (f.style == SH_CS_SAKURA) c = skSakura(f, s, R, H, e);
    else if (f.style == SH_CS_STARFALL) c = skStarfall(f, s, R, H, e);
    else if (f.style == SH_CS_FLAME) c = skFlame(f, s, R, H, e);
    else if (f.style == SH_CS_THUNDER) c = skThunder(f, s, R, H, e);
    else if (f.style == SH_CS_TIDE) c = skTide(f, s, R, H, e);
    else if (f.style == SH_CS_HEARTS) c = skHearts(f, s, R, H, e);
    else c = skGalaxy(f, s, R, H, e);
    return c * lifeFade(f, 4.0);
}

#endif
