#ifndef HARBOR_FX_CAST_SKIN_GLSL
#define HARBOR_FX_CAST_SKIN_GLSL

// Bobber landing cosmetics (Harbor-Shop line_fx with a shader skin): kind SH_K_CAST_SKIN, style =
// skin (SH_CT_*), size = figure radius. A flat figure drawn on the water plane at the bobber that
// opens up, turns slowly and fades, and a set of three waves in the same theme that run out to
// CT_WAVE_REACH times the radius (they replace the plain ripple rings, refraction included).
// Included by fx_generic.glsl after fx_catch_skin.glsl (uses its skHeart).

const float CT_WAVE_REACH = 2.3;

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

// ------------------------------------------------------------------ Waves

/** Progress (0..1) of wave k; 0 before it starts. */
float ctWaveT(float prog, int k) {
    return clamp(prog * 1.25 - float(k) * 0.2, 0.0, 1.0);
}

/** Radius of a wave at progress t: from the figure's edge out to the reach. */
float ctWaveR(float R, float t) {
    return R * (0.7 + (CT_WAVE_REACH - 0.7) * (1.0 - pow(1.0 - t, 2.0)));
}

/** Distance from q to wave k of the skin's shape (the ring line is where it is 0). */
float ctWaveDist(int style, vec2 q, float Rw, float now) {
    float d = length(q);
    float a = atan(q.x, q.y);
    if (style == SH_CT_LOTUS) return d - Rw * (1.0 + 0.07 * cos(a * 8.0));
    if (style == SH_CT_FROST) return abs(ctHexagon(rot2(PI / 6.0 + now * 0.004) * q, Rw));
    if (style == SH_CT_HEART) return d - Rw * (1.0 + 0.05 * sin(a * 6.0 + now * 0.1));
    return d - Rw;
}

/** The three themed waves running out from the figure. */
/** One themed wave ring of radius Rw (k = its index, t = its progress 0..1, fade = brightness). */
vec3 ctRing(int style, vec2 q, float Rw, float w, float t, float fade, float now, int k) {
    float d = length(q);
    float a = atan(q.x, q.y);
    float ww = w * (1.0 + 2.0 * t);
    float dist = ctWaveDist(style, q, Rw, now);
    float line = ctLine(dist, ww);
    float soft = ctLine(dist, ww * 4.0) * 0.18;
    vec3 c = vec3(0.0);
    vec3 hue;
    if (style == SH_CT_LOTUS) {
        hue = mix(vec3(1.0, 0.55, 0.75), vec3(1.0, 0.9, 0.95), float(k) * 0.4);
    } else if (style == SH_CT_RUNE) {
        float dash = step(fract(a / TAU * 24.0 + float(k) * 0.5 + now * 0.01 * (k == 1 ? -1.0 : 1.0)), 0.6);
        line *= dash;
        line += ctLine(d - Rw * 0.94, ww * 0.6) * 0.5;
        hue = vec3(0.4, 0.9, 1.0);
    } else if (style == SH_CT_STAR) {
        hue = vec3(1.0, 0.85, 0.4);
        for (int j = 0; j < 8; j++) {
            float ang = float(j) * TAU / 8.0 + float(k) * 0.4 + t * 1.5;
            vec2 sp = vec2(sin(ang), cos(ang)) * Rw;
            c += vec3(1.0, 0.95, 0.8) * exp(-length(q - sp) / (w * 2.2)) * fade * 1.2;
        }
    } else if (style == SH_CT_HEART) {
        hue = vec3(1.0, 0.4, 0.6);
        for (int j = 0; j < 6; j++) {
            float ang = float(j) * TAU / 6.0 + float(k) * 0.5;
            vec2 hp = q - vec2(sin(ang), cos(ang)) * Rw;
            float hs = 0.16 + 0.06 * t;
            float h = skHeart(vec2(hp.x, -hp.y) / hs + vec2(0.0, 0.55)) * hs;
            c += vec3(1.0, 0.45, 0.65) * smoothstep(w, -w, h) * fade * 0.9;
        }
    } else if (style == SH_CT_NEON) {
        hue = ctHue(a / TAU + float(k) * 0.33 + now * 0.012) * 1.2;
        line += ctLine(d - Rw * 0.96, ww * 0.5) * 0.6;
    } else {
        hue = vec3(0.75, 0.92, 1.0);
        float tick = step(0.85, fract(a / TAU * 36.0)) * ctLine(d - Rw, ww * 3.0);
        line += tick * 0.8;
    }
    return c + hue * (line + soft) * fade;
}

/** The three themed waves running out from the figure. */
vec3 ctWaves(int style, vec2 q, float R, float w, float prog, float now) {
    vec3 c = vec3(0.0);
    for (int k = 0; k < 3; k++) {
        float t = ctWaveT(prog, k);
        if (t <= 0.0 || t >= 1.0) continue;
        c += ctRing(style, q, ctWaveR(R, t), w, t, (1.0 - t) * (1.0 - t), now, k);
    }
    return c;
}

/**
 * Themed version of the rings that keep running around a waiting or biting bobber and the fought
 * fish (fx_fishing fiRings: same period, reach and count), for casters with a landing skin.
 */
vec3 ctIdleRings(int style, vec2 q, float now, float period, float maxR, int count, float px) {
    float d = length(q);
    if (d > maxR + 0.6) return vec3(0.0);
    vec3 c = vec3(0.0);
    for (int k = 0; k < 4; k++) {
        if (k >= count) break;
        float ph = fract(now / period + float(k) / float(count));
        float fade = (1.0 - ph) * (1.0 - ph) * smoothstep(0.0, 0.08, ph);
        c += ctRing(style, q, max(ph * maxR, 0.05), 0.03 + px, ph, fade, now, k);
    }
    return c;
}

/** Water bending of the waves (fx_generic genericRefract). */
vec2 castSkinRefract(ShFx f, Scene s) {
    if (abs(s.wp.y - f.p.y) > 1.2) return vec2(0.0);
    vec2 q = s.wp.xz - f.p.xz;
    float R = max(f.size, 0.5);
    float acc = 0.0;
    for (int k = 0; k < 3; k++) {
        float t = ctWaveT(f.prog, k);
        if (t <= 0.0 || t >= 1.0) continue;
        acc += exp(-abs(ctWaveDist(f.style, q, ctWaveR(R, t), s.now)) * 5.0) * (1.0 - t);
    }
    return normalize(q + 1e-4) * acc * 0.006 / max(s.tScene * 0.08, 1.0);
}

// ------------------------------------------------------------------ Dispatch

vec3 drawCastSkin(ShFx f, Scene s) {
    float R = max(f.size, 0.5);
    float reach = R * (CT_WAVE_REACH + 0.3);
    vec2 b = rayToPoint(s, f.p);
    if (b.y > reach + 0.5 || b.x > s.tScene + reach + 1.0) return vec3(0.0);
    float t = rayPlaneY(s, f.p.y + 0.06);
    if (t <= 0.0 || t > s.tScene + 0.5) return vec3(0.0);
    vec2 q = (s.ro + s.rd * t).xz - f.p.xz;
    float d = length(q);
    if (d > reach) return vec3(0.0);
    float w = 0.035 + 0.0012 * t;
    // The figure lives in the first 80% of the life, the waves over all of it
    float fp = min(f.prog / 0.8, 1.0);
    float e = 1.0 - pow(1.0 - min(fp * 2.2, 1.0), 3.0);
    float Rn = R * (0.35 + 0.65 * e);
    vec3 c = vec3(0.0);
    if (d < R * 1.3 && fp < 1.0) {
        if (f.style == SH_CT_LOTUS) c = ctLotus(q, Rn, w, s.now);
        else if (f.style == SH_CT_RUNE) c = ctRune(q, R, w, s.now, e);
        else if (f.style == SH_CT_STAR) c = ctStar(q, Rn, w, s.now);
        else if (f.style == SH_CT_HEART) c = ctHeart(q, R, w, fp);
        else if (f.style == SH_CT_NEON) c = ctNeon(q, R, w, fp, s.now);
        else c = ctFrost(q, R, w, e);
        c *= smoothstep(0.0, 2.0, f.age) * (1.0 - smoothstep(0.7, 1.0, fp));
    }
    c += ctWaves(f.style, q, R, w, f.prog, s.now) * smoothstep(0.0, 2.0, f.age);
    return c * 1.2;
}

#endif
