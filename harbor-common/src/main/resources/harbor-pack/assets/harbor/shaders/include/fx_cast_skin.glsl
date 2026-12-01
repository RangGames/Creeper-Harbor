#ifndef HARBOR_FX_CAST_SKIN_GLSL
#define HARBOR_FX_CAST_SKIN_GLSL

// Bobber landing cosmetics (Harbor-Shop line_fx with a shader skin): kind SH_K_CAST_SKIN, style =
// skin (SH_CT_*), size = final radius. A flat figure drawn on the water plane at the bobber that
// opens up, turns slowly and fades. Included by fx_generic.glsl after fx_catch_skin.glsl (uses
// its skHeart).

float ctLine(float dist, float w) {
    return exp(-dist * dist / (w * w));
}

vec3 ctHue(float h) {
    return 0.5 + 0.5 * cos(TAU * (h + vec3(0.0, 0.33, 0.67)));
}

float ctSegment(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a;
    vec2 ba = b - a;
    return length(pa - ba * clamp(dot(pa, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0));
}

float ctStar5(vec2 p, float r, float rf) {
    vec2 k1 = vec2(0.809016994, -0.587785252);
    vec2 k2 = vec2(-k1.x, k1.y);
    p.x = abs(p.x);
    p -= 2.0 * max(dot(k1, p), 0.0) * k1;
    p -= 2.0 * max(dot(k2, p), 0.0) * k2;
    p.x = abs(p.x);
    p.y -= r;
    vec2 ba = rf * vec2(-k1.y, k1.x) - vec2(0.0, 1.0);
    float h = clamp(dot(p, ba) / dot(ba, ba), 0.0, r);
    return length(p - ba * h) * sign(p.y * ba.x - p.x * ba.y);
}

float ctTriangle(vec2 p, float r) {
    float k = 1.7320508;
    p.x = abs(p.x) - r;
    p.y = p.y + r / k;
    if (p.x + k * p.y > 0.0) p = vec2(p.x - k * p.y, -k * p.x - p.y) / 2.0;
    p.x -= clamp(p.x, -2.0 * r, 0.0);
    return -length(p) * sign(p.y);
}

float ctHexagon(vec2 p, float r) {
    vec3 k = vec3(-0.866025404, 0.5, 0.577350269);
    p = abs(p);
    p -= 2.0 * min(dot(k.xy, p), 0.0) * k.xy;
    p -= vec2(clamp(p.x, -k.z * r, k.z * r), r);
    return length(p) * sign(p.y);
}

// ------------------------------------------------------------------ Skins (q = local xz, R = radius)

/** Lotus: two rings of petals open up, a gold heart in the middle. */
vec3 ctLotus(vec2 q, float R, float w, float now) {
    float d = length(q);
    float a = atan(q.x, q.y) + now * 0.01;
    vec3 c = vec3(0.0);
    for (int layer = 0; layer < 2; layer++) {
        float off = float(layer) * PI / 8.0;
        float rr = R * (layer == 0 ? 1.0 : 0.68);
        float petal = rr * (0.45 + 0.55 * pow(abs(cos((a + off) * 4.0)), 0.7));
        float edge = ctLine(d - petal, w);
        float fill = smoothstep(petal, petal * 0.6, d) * 0.12;
        vec3 hue = layer == 0 ? vec3(1.0, 0.55, 0.75) : vec3(1.0, 0.78, 0.88);
        c += hue * (edge + fill);
    }
    c += vec3(1.0, 0.85, 0.45) * (ctLine(d - R * 0.22, w) + smoothstep(R * 0.2, 0.0, d) * 0.3);
    return c;
}

/** Magic circle: two rings with rune blocks between them and a turning hexagram. */
vec3 ctRune(vec2 q, float R, float w, float now, float e) {
    float d = length(q);
    float a = atan(q.x, q.y);
    float reveal = step(fract((a + PI) / TAU), e * 1.15);
    vec3 c = vec3(0.0);
    c += ctLine(d - R, w) + ctLine(d - R * 0.84, w * 0.8);
    float seg = fract((a + now * 0.015) / TAU * 28.0);
    float id = floor((a + now * 0.015) / TAU * 28.0);
    float rune = step(0.25, seg) * step(seg, 0.75) * step(0.35, hash12(vec2(id, 4.0)));
    rune *= step(R * 0.87, d) * step(d, R * 0.97);
    c += vec3(rune * 0.8);
    vec2 r = rot2(-now * 0.02) * q;
    float tri = min(abs(ctTriangle(r, R * 0.36)), abs(ctTriangle(-r, R * 0.36)));
    c += ctLine(tri, w * 0.8);
    c += ctLine(d - R * 0.42, w * 0.7) * 0.7;
    return vec3(0.4, 0.9, 1.0) * c * reveal;
}

/** Star: a turning five pointed star outline with sparkles on its tips. */
vec3 ctStar(vec2 q, float R, float w, float now) {
    vec2 r = rot2(now * 0.03) * q;
    float s = ctStar5(r, R, 0.45);
    float s2 = ctStar5(r, R * 0.6, 0.45);
    vec3 c = vec3(1.0, 0.85, 0.35) * (ctLine(s, w) + ctLine(s2, w * 0.8) * 0.6 + smoothstep(0.0, -R * 0.3, s) * 0.1);
    for (int k = 0; k < 5; k++) {
        float ang = float(k) * TAU / 5.0;
        vec2 tip = vec2(sin(ang), cos(ang)) * R;
        float tw = 0.6 + 0.4 * sin(now * 0.8 + float(k) * 1.3);
        c += vec3(1.0, 0.95, 0.8) * exp(-length(r - tip) / (w * 2.5)) * tw;
    }
    return c;
}

/** Heart: two heart outlines spread out one after the other. */
vec3 ctHeart(vec2 q, float R, float w, float prog) {
    vec3 c = vec3(0.0);
    for (int k = 0; k < 2; k++) {
        float ph = clamp(prog * 1.4 - float(k) * 0.3, 0.0, 1.0);
        if (ph <= 0.0) continue;
        float rr = R * (0.4 + 0.6 * (1.0 - pow(1.0 - ph, 2.0)));
        vec2 p = vec2(q.x, -q.y) / rr * 1.1 + vec2(0.0, 0.55);
        float h = skHeart(p) * rr / 1.1;
        vec3 hue = k == 0 ? vec3(1.0, 0.3, 0.5) : vec3(1.0, 0.65, 0.8);
        c += hue * (ctLine(h, w) + smoothstep(0.0, -rr * 0.25, h) * 0.12) * (1.0 - ph * 0.5);
    }
    return c;
}

/** Neon: three rings in shifting colors spreading out one after another. */
vec3 ctNeon(vec2 q, float R, float w, float prog, float now) {
    float d = length(q);
    float a = atan(q.x, q.y);
    vec3 c = vec3(0.0);
    for (int k = 0; k < 3; k++) {
        float ph = clamp(prog * 1.5 - float(k) * 0.22, 0.0, 1.0);
        if (ph <= 0.0) continue;
        float rr = R * (1.0 - pow(1.0 - ph, 3.0));
        vec3 hue = ctHue(float(k) * 0.33 + a / TAU + now * 0.01);
        c += hue * (ctLine(d - rr, w) * 1.3 + ctLine(d - rr, w * 4.0) * 0.25) * (1.0 - ph * 0.6);
    }
    return c;
}

/** Frost: a six armed snowflake with side branches inside a hexagon. */
vec3 ctFrost(vec2 q, float R, float w, float e) {
    vec2 r = q;
    float a = atan(r.x, r.y);
    float sector = floor((a + PI / 6.0) / (PI / 3.0));
    float ang = sector * PI / 3.0;
    vec2 l = rot2(ang) * r;
    l.x = abs(l.x);
    float arm = ctSegment(l, vec2(0.0), vec2(0.0, R * 0.9 * e));
    float b1 = ctSegment(l, vec2(0.0, R * 0.45), vec2(R * 0.22, R * 0.62) * e);
    float b2 = ctSegment(l, vec2(0.0, R * 0.68), vec2(R * 0.14, R * 0.8) * e);
    float flake = min(arm, min(b1, b2));
    float hex = abs(ctHexagon(rot2(PI / 6.0) * q, R * 0.95 * e));
    vec3 c = vec3(0.75, 0.92, 1.0) * (ctLine(flake, w) + ctLine(hex, w) * 0.8);
    c += vec3(0.5, 0.8, 1.0) * smoothstep(R, 0.0, length(q)) * 0.1;
    return c;
}

// ------------------------------------------------------------------ Dispatch

vec3 drawCastSkin(ShFx f, Scene s) {
    float R = max(f.size, 0.5);
    vec2 b = rayToPoint(s, f.p);
    if (b.y > R + 0.5 || b.x > s.tScene + R + 1.0) return vec3(0.0);
    float t = rayPlaneY(s, f.p.y + 0.06);
    if (t <= 0.0 || t > s.tScene + 0.5) return vec3(0.0);
    vec2 q = (s.ro + s.rd * t).xz - f.p.xz;
    float e = 1.0 - pow(1.0 - min(f.prog * 2.2, 1.0), 3.0);
    float Rn = R * (0.35 + 0.65 * e);
    if (length(q) > R * 1.3) return vec3(0.0);
    float w = 0.035 + 0.0012 * t;
    vec3 c;
    if (f.style == SH_CT_LOTUS) c = ctLotus(q, Rn, w, s.now);
    else if (f.style == SH_CT_RUNE) c = ctRune(q, R, w, s.now, e);
    else if (f.style == SH_CT_STAR) c = ctStar(q, Rn, w, s.now);
    else if (f.style == SH_CT_HEART) c = ctHeart(q, R, w, f.prog);
    else if (f.style == SH_CT_NEON) c = ctNeon(q, R, w, f.prog, s.now);
    else c = ctFrost(q, R, w, e);
    return c * lifeFade(f, 2.0) * 1.2;
}

#endif
