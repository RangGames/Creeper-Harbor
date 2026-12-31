#ifndef HARBOR_FX_AMBIENCE_GLSL
#define HARBOR_FX_AMBIENCE_GLSL
#include <harbor:fx_generic.glsl>

// Shared layer of Harbor-World region ambience (world/ambience.yml shader, Core api AmbienceFx):
// a painted anime sky (gradient, soft toon clouds, sun and moon glow, stars, aurora) over or
// instead of the vanilla sky, height fog, light shafts, stylized water (tint, sky reflection,
// glints, foam lines, night plankton), dawn mist, region motes (spores, embers, snow, abyss
// plankton), underwater fog and caustics, heat haze and void shimmer, and a color grade.
// Block: SH_AMB_BASE .. + SH_AMB_SIZE (flag SH_F_AMBIENCE while it holds data). Slot offsets
// mirror Common fx/AmbienceSlots.java and style ids AmbienceShader.Style (checked by a test).
// The server eases colors and densities every tick; the style crossfade progress is eased here.
// Kinds SH_K_AMBIENCE_FIRST .. LAST are reserved (none used yet).

const int AMB_STYLE = 0;
const int AMB_DAY = 1;
const int AMB_SKY = 2;
const int AMB_FOG = 3;
const int AMB_GRADE = 4;
const int AMB_WATER = 5;
const int AMB_GLOW = 6;
const int AMB_FOG_PARAMS = 7;
const int AMB_LOOK = 8;
const int AMB_PHASE = 9;
const int AMB_SIZE = 10;

const int AMB_S_HARBOR = 1;
const int AMB_S_SWAMP = 2;
const int AMB_S_CORAL = 3;
const int AMB_S_LAVA = 4;
const int AMB_S_FJORD = 5;
const int AMB_S_TRENCH = 6;
const int AMB_S_VOID = 7;
const int AMB_S_PLAIN = 8;

struct Amb {
    int style;
    int prev;
    float prog;       // eased crossfade prev -> style
    vec3 sun;         // direction to the sun (vanilla path: rises at +X)
    vec3 moon;
    vec3 light;       // sun by day, moon by night
    vec3 lightCol;    // its color and strength
    float dayL;       // daylight 0..1
    float dusk;       // sunrise / sunset strength 0..1
    float night;      // 0..1
    float skyless;    // styles with their own sky (no sun disc, no sun light)
    float rain;
    float thunder;
    vec3 skyTint;
    vec3 fogCol;
    vec3 gradeCol;
    vec3 waterCol;
    vec3 glowCol;
    float fogDensity;
    float fogHeight;
    float shafts;
    float skyBlend;
    float grade;
    float mist;
    float glow;
};

int ambU(sampler2D b, int i) {
    return shU(b, SH_AMB_BASE + i);
}

/** Weight of a style in the current crossfade. */
float ambW(Amb a, int id) {
    return (a.style == id ? a.prog : 0.0) + (a.prev == id ? 1.0 - a.prog : 0.0);
}

void ambStyle(sampler2D b, out int style, out int prev, out float prog) {
    int st = ambU(b, AMB_STYLE);
    style = st & 15;
    prev = (st >> 4) & 15;
    float p = float((st >> 8) & 255) / 255.0;
    prog = p * p * (3.0 - 2.0 * p);
}

Amb ambRead(sampler2D b, Scene s) {
    Amb a;
    ambStyle(b, a.style, a.prev, a.prog);
    // Sun path of the vanilla sky from the overworld day time
    float day = mod(s.now + float(ambU(b, AMB_DAY)), 24000.0);
    float f = fract(day / 24000.0 - 0.25);
    float c = f + ((0.5 - cos(f * PI) * 0.5) - f) / 3.0;
    float ang = c * TAU;
    a.sun = vec3(-sin(ang), cos(ang), 0.0);
    a.moon = -a.sun;
    float h = a.sun.y;
    a.dayL = smoothstep(-0.10, 0.25, h);
    a.dusk = exp(-hbSquare((h - 0.03) / 0.17));
    a.night = 1.0 - smoothstep(-0.22, 0.04, h);
    a.skyless = clamp(ambW(a, AMB_S_LAVA) + ambW(a, AMB_S_VOID) + ambW(a, AMB_S_TRENCH) * 0.7, 0.0, 1.0);
    vec3 sunC = mix(vec3(1.0, 0.95, 0.86), vec3(1.0, 0.52, 0.24), a.dusk) * smoothstep(-0.06, 0.06, h);
    vec3 moonC = vec3(0.50, 0.64, 1.0) * 0.45 * smoothstep(-0.06, 0.06, -h);
    a.light = h > -0.02 ? a.sun : a.moon;
    a.lightCol = (h > -0.02 ? sunC : moonC) * (1.0 - a.skyless);
    a.skyTint = rgb565(ambU(b, AMB_SKY));
    a.fogCol = rgb565(ambU(b, AMB_FOG));
    a.gradeCol = rgb565(ambU(b, AMB_GRADE));
    a.waterCol = rgb565(ambU(b, AMB_WATER));
    a.glowCol = rgb565(ambU(b, AMB_GLOW));
    int fp = ambU(b, AMB_FOG_PARAMS);
    a.fogDensity = float((fp >> 8) & 255) / 255.0;
    a.fogHeight = float((fp >> 4) & 15) / 15.0;
    a.shafts = float(fp & 15) / 15.0;
    int lk = ambU(b, AMB_LOOK);
    a.skyBlend = float((lk >> 8) & 255) / 255.0;
    a.grade = float(lk & 255) / 255.0;
    int ph = ambU(b, AMB_PHASE);
    a.mist = float((ph >> 8) & 255) / 255.0;
    a.glow = float(ph & 255) / 255.0;
    // Rain follows the viewer's weather, independent of scripted sea events.
    // Leave underwater lighting and the three special skies alone.
    float outdoor = clamp(1.0 - ambW(a, AMB_S_LAVA) - ambW(a, AMB_S_VOID) - ambW(a, AMB_S_TRENCH), 0.0, 1.0);
    vec2 weather = texelFetch(b, ivec2(META_AMB_WEATHER, ROW_META), 0).rg;
    weather = smoothstep(vec2(0.0), vec2(1.0), weather) * (s.underwater ? 0.0 : outdoor);
    a.rain = weather.x;
    a.thunder = weather.y;
    if (a.rain > 0.0) {
        // Replace direct light with diffuse light. Keep a hint of the hour at the horizon.
        a.lightCol *= 1.0 - 0.94 * a.rain - 0.06 * a.thunder;
        a.shafts *= 1.0 - a.rain;
        a.skyTint = mix(a.skyTint, vec3(1.0), a.rain);
        a.fogCol = mix(a.fogCol, vec3(0.57, 0.62, 0.68), a.rain) * (1.0 - 0.33 * a.thunder);
        a.waterCol = mix(a.waterCol, vec3(luma(a.waterCol)) * vec3(0.62, 0.85, 1.0), 0.56 * a.rain);
        a.dusk *= 1.0 - 0.72 * a.rain - 0.20 * a.thunder;
    }
    return a;
}

// ------------------------------------------------------------------ Sky

/** Gradient of the painted sky only (cheap: water reflections). */
vec3 ambSkyGrad(Amb a, vec3 rd) {
    float e = rd.y;
    float hz = pow(1.0 - clamp(e, 0.0, 1.0), 3.0);
    // Night: a dark, only faintly blue sky (the grade below lifts and saturates what it is given)
    vec3 top = mix(vec3(0.010, 0.016, 0.042), vec3(0.16, 0.42, 0.90), a.dayL);
    vec3 hor = mix(vec3(0.040, 0.062, 0.120), vec3(0.62, 0.84, 1.00), a.dayL);
    top = mix(top, vec3(0.26, 0.22, 0.52), a.dusk * 0.8);
    hor = mix(hor, vec3(1.00, 0.52, 0.28), a.dusk);
    vec3 col = mix(top, hor, hz);
    vec2 hd = normalize(rd.xz + 1e-5);
    vec2 sd = normalize(a.sun.xz + 1e-5);
    float side = 0.5 + 0.5 * dot(hd, sd);
    // Sunset: orange glow on the sun's side, a pink-violet band above it
    col += vec3(1.0, 0.38, 0.12) * a.dusk * pow(side, 3.0) * hz * 0.55;
    float band = smoothstep(0.40, 0.08, e) * smoothstep(-0.02, 0.10, e);
    col = mix(col, vec3(0.80, 0.40, 0.62), a.dusk * band * 0.35 * (0.3 + 0.7 * side));
    if (e < 0.0) col = mix(hor, hor * 0.55, smoothstep(0.0, -0.35, e));
    if (a.rain > 0.0) {
        vec3 gray = mix(vec3(0.29, 0.35, 0.43), vec3(0.58, 0.63, 0.69), hz);
        gray += vec3(0.22, 0.10, 0.025) * a.dusk * side * hz;
        gray *= mix(0.155 - 0.035 * a.thunder, 1.0 - 0.38 * a.thunder, a.dayL);
        col = mix(col, gray, a.rain);
    }
    return col;
}

float ambStars(vec3 rd, float now, float density) {
    vec3 q = rd * 220.0;
    vec3 cell = floor(q);
    float h = hash13(cell);
    if (h < 1.0 - density) return 0.0;
    vec3 c = cell + 0.5 + (vec3(hash13(cell + 1.3), hash13(cell + 2.7), hash13(cell + 4.1)) - 0.5) * 0.6;
    float d = length(q - c);
    float tw = 0.55 + 0.45 * sin(now * 0.15 + h * 400.0);
    return smoothstep(0.38, 0.0, d) * tw * (0.6 + 0.8 * fract(h * 97.0));
}

/** Aurora ribbons (fjord nights, void sea). */
vec3 ambAurora(vec3 rd, float now, vec3 lowCol, vec3 highCol) {
    if (rd.y < 0.03) return vec3(0.0);
    vec2 p = rd.xz / (rd.y + 0.25);
    float acc = 0.0;
    for (int k = 0; k < 3; k++) {
        float fk = float(k);
        float u = p.y + 0.6 * sin(p.x * 0.7 + now * 0.003 + fk * 2.1) + 0.3 * sin(p.x * 1.9 - now * 0.005 + fk);
        float ribbon = exp(-hbSquare(u - (fk - 1.0) * 1.3) / 0.06);
        float streak = noiseTex(vec2(p.x * 0.45 + now * 0.0004 + fk * 0.31, fk * 0.17)).r;
        acc += ribbon * smoothstep(0.30, 0.75, streak);
    }
    float elev = smoothstep(0.05, 0.30, rd.y) * (1.0 - smoothstep(0.65, 0.95, rd.y));
    return mix(lowCol, highCol, smoothstep(0.15, 0.6, rd.y)) * acc * elev;
}

/** Smooth triangular gradient noise. Each corner vanishes before leaving the triangle. */
float ambPuff(vec2 p) {
    vec2 cell = floor(p + dot(p, vec2(0.366025404)));
    vec2 x = p - cell + dot(cell, vec2(0.211324865));
    vec2 side = x.x > x.y ? vec2(1, 0) : vec2(0, 1);
    vec2 y = x - side + 0.211324865;
    vec2 z = x - 0.577350269;
    vec3 w = max(vec3(0.5) - vec3(dot(x,x), dot(y,y), dot(z,z)), 0.0);
    w *= w;
    vec3 g = vec3(dot(hash22(cell) - 0.5, x), dot(hash22(cell + side) - 0.5, y),
                  dot(hash22(cell + 1.0) - 0.5, z));
    return 112.0 * dot(w * w, g);
}

// Advect all scales together. Rotate the detail layers to break up the lattice.
float ambCloudField(vec2 p, float detail) {
    mat2 turn = mat2(0.8, 0.6, -0.6, 0.8);
    float mass = ambPuff(p);
    vec2 q = turn * p * 2.13 + vec2(17.1, 8.2);
    float rim = ambPuff(q);
    float curl = ambPuff(turn * q * 2.06 + 31.4);
    return mass * 0.62 + rim * 0.27 + curl * (0.11 * detail);
}

/** Soft toon clouds, with a continuous deck instead of wrapped texture coordinates. */
vec4 ambClouds(Amb a, vec3 rd, float now) {
    if (rd.y <= 0.0) return vec4(0.0);
    float elevation = rd.y + 0.22;
    vec2 uv = rd.xz / elevation * 2.65;
    float phase = now * (TAU / 24000.0);
    vec2 wind = vec2(5.4, 2.2) * sin(phase) + vec2(-2.2, 5.4) * (1.0 - cos(phase));
    vec2 p = uv + wind + vec2(6.8, 10.4);
    float detail = smoothstep(0.04, 0.32, rd.y);
    float n = ambCloudField(p, detail);
    // Group the remaining clouds into banks with larger gaps of clear sky.
    float clearing = 0.12 + 0.14 * ambPuff(p * 0.36);
    float dens = smoothstep(-0.11, 0.17, n - clearing);
    float wisp = smoothstep(0.09, 0.52, ambPuff(p * vec2(0.74, 2.4) + 42.1)) * 0.23;
    float n2 = ambCloudField(p + a.light.xz * 0.23, detail);
    float lit = smoothstep(-0.46, 0.20, n - n2 - n * 0.22);
    vec3 litCol = mix(vec3(0.20, 0.25, 0.42), vec3(1.0, 0.98, 0.95), a.dayL);
    litCol = mix(litCol, vec3(1.0, 0.62, 0.38), a.dusk);
    vec3 shCol = mix(vec3(0.06, 0.08, 0.16), vec3(0.62, 0.70, 0.86), a.dayL);
    shCol = mix(shCol, vec3(0.50, 0.32, 0.55), a.dusk);
    vec3 col = mix(shCol, litCol, lit);
    float toSun = max(dot(rd, a.sun), 0.0);
    // Silver lining on the edges near the sun
    col += vec3(0.04, 0.055, 0.085) * a.dayL * (1.0 - a.dusk);
    col += a.lightCol * pow(toSun, 8.0) * dens * (1.0 - dens) * 2.5;
    col = mix(col, litCol, wisp * (1.0 - dens));
    // Thin out toward the horizon, where the deck is far and detail is gone anyway
    float horizon = smoothstep(0.02, 0.24, rd.y);
    float opacity = (dens + wisp * (1.0 - dens)) * horizon;
    if (a.rain > 0.0) {
        // Reuse the moving cloud field so existing clouds fill in without popping.
        float mass = smoothstep(-0.40, 0.40, n + n2 * 0.28);
        float shade = clamp(mass * 0.78 + 0.22 * (1.0 - lit), 0.0, 1.0);
        vec3 deck = mix(vec3(0.55, 0.60, 0.67), vec3(0.24, 0.29, 0.36), shade);
        deck += vec3(0.30, 0.10, 0.0) * a.dusk * toSun * (1.0 - shade);
        deck *= mix(0.17 - 0.045 * a.thunder, 1.0 - 0.46 * a.thunder, a.dayL);
        col = mix(col, deck, a.rain);
        opacity = mix(opacity, (0.78 + 0.22 * mass) * horizon, a.rain);
    }
    return vec4(col, opacity);
}

/** The full painted sky of the current styles. */
vec3 ambSky(Amb a, vec3 rd, float now, float intensity) {
    vec3 col = ambSkyGrad(a, rd);
    float lit = (1.0 - a.skyless) * (1.0 - a.rain);
    // Sun: hot disc, tight halo, wide warm glow at dusk
    float sd = dot(rd, a.sun);
    float disc = smoothstep(0.9990, 0.9994, sd);
    float halo = pow(max(sd, 0.0), 300.0) * 0.8 + pow(max(sd, 0.0), 24.0) * 0.30 + pow(max(sd, 0.0), 4.0) * 0.10 * a.dusk;
    vec3 sunTint = mix(vec3(1.0, 0.95, 0.85), vec3(1.0, 0.55, 0.25), a.dusk);
    col += sunTint * (disc * 2.5 + halo) * smoothstep(-0.06, 0.02, a.sun.y) * lit;
    // Moon: pale crescent with a soft halo
    float md = dot(rd, a.moon);
    float mdisc = smoothstep(0.99955, 0.99975, md);
    float cut = smoothstep(0.99955, 0.99975, dot(rd, normalize(a.moon + vec3(0.008, 0.0, 0.010))));
    mdisc *= 1.0 - cut * 0.85;
    float mvis = a.night * smoothstep(-0.05, 0.03, a.moon.y) * lit;
    col += vec3(0.80, 0.88, 1.0) * (mdisc * 1.6 + pow(max(md, 0.0), 400.0) * 0.4 + pow(max(md, 0.0), 16.0) * 0.08) * mvis;
    col += vec3(0.85, 0.90, 1.0) * ambStars(rd, now, 0.006) * (1.0 - a.rain) * a.night * smoothstep(-0.02, 0.25, rd.y);
    vec4 cl = ambClouds(a, rd, now);
    col = mix(col, cl.rgb, cl.a * 0.92 * (1.0 - a.skyless * 0.6));
    vec3 tn = a.skyTint / max(max(a.skyTint.r, a.skyTint.g), max(a.skyTint.b, 0.05));
    col *= mix(vec3(1.0), tn, 0.8);

    float wf = ambW(a, AMB_S_FJORD);
    if (wf > 0.0) col += ambAurora(rd, now, vec3(0.20, 1.0, 0.65), vec3(0.45, 0.30, 1.0)) * wf * a.night * 0.8 * (1.0 - a.rain);
    float wl = ambW(a, AMB_S_LAVA);
    if (wl > 0.0) {
        // Smoky crimson dome, lit orange from the lava below
        float e = rd.y;
        vec3 g = mix(vec3(0.62, 0.16, 0.05), vec3(0.08, 0.015, 0.01), smoothstep(-0.05, 0.6, e));
        float smoke = smoothstep(0.38, 0.72, noiseTex(rd.xz / (abs(e) + 0.2) * 0.25 + vec2(now * 0.0002, now * 0.0001)).r);
        g = mix(g, mix(vec3(0.12, 0.04, 0.03), vec3(0.90, 0.30, 0.08), smoothstep(0.3, -0.1, e)), smoke * 0.7);
        col = mix(col, g, wl);
    }
    float wv = ambW(a, AMB_S_VOID);
    if (wv > 0.0) {
        float e = rd.y;
        vec3 g = mix(vec3(0.22, 0.07, 0.32), vec3(0.02, 0.0, 0.06), smoothstep(-0.1, 0.7, e));
        g += vec3(0.90, 0.85, 1.0) * ambStars(rd, now, 0.02) * smoothstep(-0.3, 0.1, e);
        g += ambAurora(rd, now * 1.6, vec3(0.30, 0.95, 1.0), vec3(0.85, 0.35, 1.0)) * 0.7;
        // Shimmering band along the horizon
        g += vec3(0.6, 0.3, 1.0) * exp(-abs(e) * 18.0) * (0.25 + 0.2 * sin(now * 0.05 + rd.x * 9.0));
        col = mix(col, g, wv);
    }
    float wt = ambW(a, AMB_S_TRENCH);
    if (wt > 0.0) col = mix(col, vec3(0.0, 0.015, 0.03) + vec3(0.0, 0.05, 0.08) * pow(1.0 - abs(rd.y), 6.0), wt * 0.85);
    return col;
}

// ------------------------------------------------------------------ Fog, mist, shafts

vec3 ambFogLit(Amb a, vec3 rd) {
    vec3 c = a.fogCol * (mix(0.16, 1.0, a.dayL) + a.dusk * 0.10);
    float toL = max(dot(rd, a.sun), 0.0);
    c += a.lightCol * pow(toL, 6.0) * 0.45 * smoothstep(-0.05, 0.05, a.sun.y);
    float wl = ambW(a, AMB_S_LAVA);
    // Lava smoke glows by itself, red from below
    c = mix(c, a.fogCol + vec3(0.9, 0.25, 0.05) * 0.35 * smoothstep(0.2, -0.3, rd.y), wl * 0.85);
    // The abyss and the void keep their own darkness at any hour
    float wd = ambW(a, AMB_S_TRENCH) + ambW(a, AMB_S_VOID);
    c = mix(c, a.fogCol, clamp(wd, 0.0, 1.0) * 0.8);
    return c;
}

/** Height fog along the view ray up to t (exponential falloff above the water). */
float ambFog(Amb a, Scene s, float t) {
    float k = a.fogDensity * a.fogDensity * 0.075;
    if (k <= 0.0) return 0.0;
    float h = mix(0.01, 0.30, a.fogHeight);
    float y0 = clamp(s.ro.y - s.waterY, -4.0, 400.0);
    float dy = s.rd.y;
    float hd = clamp(h * dy * t, -30.0, 30.0);
    float od = k * exp(-h * y0) * (abs(hd) > 1e-3 ? (1.0 - exp(-hd)) / (h * dy) : t);
    float f = 1.0 - exp(-max(od, 0.0));
    return clamp(f * smoothstep(1.5, 9.0, t), 0.0, 0.97);
}

/** Low mist layer just over the water (dawn mist, fjord snow mist): 6 samples in the slab. */
float ambMist(Amb a, Scene s, float amount) {
    float y0 = s.waterY - 0.2;
    float y1 = s.waterY + 3.0;
    float tEnd = min(s.tScene, 160.0);
    float t0 = 0.0;
    float t1 = tEnd;
    if (abs(s.rd.y) > 1e-4) {
        float ta = (y0 - s.ro.y) / s.rd.y;
        float tb = (y1 - s.ro.y) / s.rd.y;
        t0 = max(min(ta, tb), 0.0);
        t1 = min(max(ta, tb), tEnd);
    } else if (s.ro.y < y0 || s.ro.y > y1) {
        return 0.0;
    }
    if (t1 <= t0) return 0.0;
    float acc = 0.0;
    vec2 wind = vec2(s.now * 0.004, s.now * 0.0015);
    for (int i = 0; i < 6; i++) {
        vec3 p = s.ro + s.rd * mix(t0, t1, (float(i) + 0.5) / 6.0);
        float hy = clamp((p.y - y0) / (y1 - y0), 0.0, 1.0);
        float n = noiseTex(p.xz * 0.035 + wind * 0.01).r * 0.7 + noiseTex(p.xz * 0.11 - wind * 0.02).b * 0.3;
        acc += (1.0 - hy) * (1.0 - hy) * smoothstep(0.25, 0.75, n);
    }
    float m = 1.0 - exp(-acc / 6.0 * (t1 - t0) * 0.12 * amount);
    return m * smoothstep(0.5, 4.0, t1);
}

/**
 * How open the way from this pixel to the light is on screen (1 = all sky, 0 = blocked): the
 * depth buffer is sampled along the screen line toward the light's screen position, so rays only
 * come through gaps when a building or a tree stands in front of the sun. Samples off the screen
 * are left out; with none on screen the pixel's own sky flag decides.
 */
float ambShaftOpen(Scene s, sampler2D depthTex, vec3 light, float originY) {
    vec4 c = s.vp * vec4(s.ro + light * 512.0, 1.0);
    if (c.w <= 1e-4) return s.sky ? 1.0 : 0.0;
    vec2 target = c.xy / c.w * 0.5 + 0.5;
    vec2 dir = (target - s.uv) / 20.0;
    // Interleaved gradient noise: a per-pixel start offset hides the banding of 20 samples
    float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    float open = 0.0;
    float count = 0.0;
    for (int i = 0; i < 20; i++) {
        vec2 uv = s.uv + dir * (float(i) + jitter);
        if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) continue;
        float depth = textureLod(depthTex, uv, 0.0).r;
        if (depth <= 0.0) {
            open += 1.0;
        } else {
            // A vanilla cloud hidden under the painted sky must not cast a rectangular shadow.
            vec4 hit = s.invVP * vec4(uv * 2.0 - 1.0, depth, 1.0);
            float y = hit.y / hit.w + fxCam.y + originY;
            if (y > 186.0 && y < 202.0 && hit.w > 0.0 && hit.w < 1.0 / 64.0) open += 1.0;
        }
        count += 1.0;
    }
    return count > 0.0 ? open / count : (s.sky ? 1.0 : 0.0);
}

/**
 * Crepuscular rays toward the sun (or moon): angular noise streaks in the air, kept only where
 * the screen way to the light is open sky (no light through buildings).
 */
vec3 ambShafts(Amb a, Scene s, sampler2D depthTex, float originY) {
    float cosA = dot(s.rd, a.light);
    if (cosA <= 0.0) return vec3(0.0);
    float cone = pow(cosA, 6.0);
    if (cone * a.shafts < 0.002) return vec3(0.0);
    vec3 up = abs(a.light.y) < 0.99 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 bx = normalize(cross(a.light, up));
    vec3 by = cross(bx, a.light);
    vec2 radial = vec2(dot(s.rd, bx), dot(s.rd, by));
    radial /= max(length(radial), 1e-5);
    float rays = 0.5 + 0.42 * ambPuff(radial * 5.0 + s.now * 0.0005);
    rays = (0.24 + 0.61 * smoothstep(0.19, 0.86, rays)) * (1.0 - smoothstep(0.994, 1.0, cosA));
    float air = 1.0 - exp(-min(s.tScene, 120.0) * 0.025);
    float open = ambShaftOpen(s, depthTex, a.light, originY);
    return a.lightCol * rays * cone * air * open * a.shafts * 0.35;
}

// ------------------------------------------------------------------ Motes (world anchored)

/**
 * Motes in a world grid, one per hit cell, found by walking the grid cells along the view ray
 * (stable while the camera moves). drift moves the whole field (rising spores, falling snow).
 */
float ambMotes(Scene s, float cell, int steps, float radius, float density, vec3 drift) {
    vec3 p = (s.ro - drift) / cell;
    vec3 rd = s.rd;
    vec3 ip = floor(p);
    vec3 st = sign(rd);
    vec3 delta = 1.0 / max(abs(rd), vec3(1e-5));
    vec3 tm = (st * (ip - p) + st * 0.5 + 0.5) * delta;
    float limit = min(s.tScene, float(steps) * cell * 1.2);
    float acc = 0.0;
    for (int i = 0; i < 24; i++) {
        if (i >= steps) break;
        float h = hash13(ip);
        if (h < density) {
            vec3 j = vec3(hash13(ip + 3.1), hash13(ip + 5.7), hash13(ip + 9.3)) - 0.5;
            vec3 c = ip + 0.5 + j * 0.5 + 0.12 * sin(s.now * 0.05 + h * 30.0 + vec3(0.0, 2.0, 4.0));
            vec3 oc = c - p;
            float tt = dot(oc, rd);
            float tw = tt * cell;
            if (tt > 0.0 && tw < limit) {
                float d = length(oc - rd * tt) * cell;
                float r = radius + max(tw, 0.0) * 0.0015;
                // A mote only lights the pixels around it (6 radii), with a falloff of plain
                // clamped arithmetic. On an AMD Radeon the old exp(-d / (r * 3.0)) halo showed
                // up brighter toward its edge instead of fading (bubbles with bright rims), and
                // without a cutoff it washed the whole view white. Why is not known: this form
                // cannot grow with the distance whatever the driver does.
                float x = abs(d) / max(r, 1e-4);
                if (x < 6.0) {
                    float twinkle = 0.6 + 0.4 * sin(s.now * 0.12 + h * 50.0);
                    float core = 1.0 - clamp(x, 0.0, 1.0);
                    core = core * core * (3.0 - 2.0 * core);
                    float k = 1.0 - x / 6.0;
                    float halo = k * k * k * 0.3;
                    float w = clamp(1.0 - tw / limit, 0.0, 1.0) * smoothstep(0.3, 1.2, tw);
                    acc += clamp((core + halo) * twinkle * w, 0.0, 1.3);
                }
            }
        }
        if (tm.x < tm.y) {
            if (tm.x < tm.z) { ip.x += st.x; tm.x += delta.x; } else { ip.z += st.z; tm.z += delta.z; }
        } else {
            if (tm.y < tm.z) { ip.y += st.y; tm.y += delta.y; } else { ip.z += st.z; tm.z += delta.z; }
        }
    }
    return min(acc, 2.0);
}

/** The motes of one style, faded by its crossfade weight. */
void ambStyleMotes(Amb a, Scene s, int id, float w, inout vec3 color, inout vec3 add) {
    if (w <= 0.01 || s.underwater) return;
    int steps = s.intensity >= 2.0 ? 24 : 12;
    float t = s.now;
    if (id == AMB_S_SWAMP) {
        // Glowing spores drifting up (sparse: a quarter of the first density read as too busy)
        float m = ambMotes(s, 3.0, steps, 0.05, 0.09, vec3(sin(t * 0.004) * 2.0, t * 0.004, t * 0.002));
        add += a.glowCol * m * w * (0.6 + a.glow);
    } else if (id == AMB_S_TRENCH) {
        // Bioluminescent motes in the dark
        float m = ambMotes(s, 2.5, steps, 0.04, 0.45, vec3(t * 0.001, sin(t * 0.003) * 1.5, -t * 0.0015));
        add += a.glowCol * m * w * (0.8 + a.glow);
    } else if (id == AMB_S_LAVA) {
        // Embers rising fast, orange to the glow color
        float m = ambMotes(s, 3.0, steps, 0.035, 0.30, vec3(sin(t * 0.01) * 1.5, t * 0.03, cos(t * 0.008)));
        add += mix(vec3(1.0, 0.45, 0.12), a.glowCol, 0.3) * m * w * 1.2;
    } else if (id == AMB_S_FJORD) {
        // Snowflakes falling with the wind: soft white, not glowing
        float m = ambMotes(s, 2.0, steps, 0.035, 0.6, vec3(t * 0.012, -t * 0.02, t * 0.004));
        vec3 snow = vec3(0.92, 0.96, 1.0) * (mix(0.25, 1.0, a.dayL) + a.dusk * 0.15);
        color = mix(color, snow, clamp(m, 0.0, 1.0) * 0.8 * w);
    } else if (id == AMB_S_VOID) {
        float m = ambMotes(s, 3.5, steps, 0.045, 0.25, vec3(0.0, t * 0.006, 0.0));
        add += a.glowCol * m * w * (0.7 + a.glow);
    }
}

// ------------------------------------------------------------------ Water

/** Style weights of water details: glints, foam lines. */
vec2 ambWaterLook(Amb a) {
    float glint = ambW(a, AMB_S_HARBOR) * 1.4 + ambW(a, AMB_S_CORAL) * 1.1 + ambW(a, AMB_S_FJORD) * 0.8
        + ambW(a, AMB_S_PLAIN) * 1.0 + ambW(a, AMB_S_SWAMP) * 0.3 + ambW(a, AMB_S_VOID) * 0.6 + ambW(a, AMB_S_TRENCH) * 0.2;
    float foam = ambW(a, AMB_S_HARBOR) * 1.0 + ambW(a, AMB_S_CORAL) * 0.8 + ambW(a, AMB_S_FJORD) * 0.6
        + ambW(a, AMB_S_PLAIN) * 0.6;
    return vec2(glint, foam);
}

void ambWater(Amb a, Scene s, vec2 origin, inout vec3 color, inout vec3 add) {
    vec2 wq = s.wp.xz + origin;
    float t = s.now;
    float distF = exp(-s.tScene * 0.006);
    vec2 n1 = noiseTex(wq * 0.045 + vec2(t * 0.0009, t * 0.0006)).rb - 0.5;
    vec2 n2 = noiseTex(wq * 0.11 - vec2(t * 0.0013, -t * 0.0007)).rb - 0.5;
    vec3 nw = normalize(vec3((n1.x + 0.6 * n2.x) * 0.5 * distF, 1.0, (n1.y + 0.6 * n2.y) * 0.5 * distF));
    vec2 look = ambWaterLook(a);
    // Tint toward the region's water color, lit by the time of day
    vec3 wcol = a.waterCol * (mix(0.18, 1.0, a.dayL) + a.dusk * 0.2);
    color = mix(color, color * 0.4 + wcol * 0.9, 0.45);
    // Painted sky in the water at grazing angles
    vec3 r = reflect(s.rd, nw);
    float fres = pow(1.0 - max(-s.rd.y, 0.0), 4.0);
    color = mix(color, ambSkyGrad(a, r) * (1.0 - a.skyless * 0.7), fres * 0.45 * (0.4 + 0.6 * a.skyBlend));
    if (a.rain > 0.0) {
        // A clouded sky also softens the shallow blue between reflections.
        vec3 muted = mix(color, vec3(luma(color)), 0.36);
        color = mix(color, muted * (0.82 - 0.24 * a.thunder), a.rain * a.dayL);
    }
    // Sun / moon glints and sparkles
    float sp = max(dot(r, a.light), 0.0);
    float spec = pow(sp, 350.0) * 4.0 + pow(sp, 60.0) * 0.35;
    float tw = noiseTex(wq * 0.9 + vec2(t * 0.011, -t * 0.007)).a;
    float sparkle = step(0.985, tw) * pow(sp, 12.0) * 3.0;
    float harbor = ambW(a, AMB_S_HARBOR);
    float sheen = spec + sparkle;
    if (harbor > 0.0) {
        // Across the sun path, pick short wave crests instead of lighting entire facets.
        // The sun always travels on the X axis. Blend out directional detail at distance.
        vec2 bands = wq.yx;
        float bend = noiseTex(bands * vec2(0.09, 0.17) + t * vec2(0.0004, -0.001)).r;
        float grain = noiseTex(bands * vec2(0.16, 0.41) - t * vec2(0.0005, 0.0008)).b;
        float phase = bands.y * 9.2 + 8.0 * bend + 4.0 * grain - t * 0.064;
        float ridge = 1.0 - smoothstep(0.02, 0.48, abs(sin(phase)));
        float broken = smoothstep(0.38, 0.72, grain) * smoothstep(0.18, 0.64, bend);
        float fine = mix(ridge * broken, 0.18 * broken, smoothstep(0.10, 0.65, s.px));
        float broad = pow(sp, 18.0);
        float path = spec / (1.0 + 0.76 * spec);
        float flecks = (0.015 + 0.75 * fine) * path + 0.22 * broad * fine;
        sheen = mix(sheen, flecks + 0.13 * sparkle, harbor);
    }
    add += a.lightCol * sheen * look.x;
    // Anime foam lines drifting in patches
    if (look.y > 0.0) {
        float cellN = noiseTex(wq * 0.06 + vec2(t * 0.0004, t * 0.0002)).g;
        float foamLine = 1.0 - smoothstep(0.0, 0.025 + s.px * 0.3, abs(cellN - 0.32 - 0.03 * sin(t * 0.02 + wq.x * 0.1)));
        foamLine *= smoothstep(0.35, 0.65, noiseTex(wq * 0.02 + t * 0.0001).r);
        if (harbor > 0.0) {
            // Break long wave crests into short, drifting traces instead of closed cells.
            vec2 drift = wq + t * vec2(0.006, 0.003);
            float bend = noiseTex(drift * 0.07).r;
            float crest = sin(drift.y * 2.7 + drift.x * 0.43 + bend * 4.0);
            float foamPatch = noiseTex(drift * vec2(0.16, 0.24)).b;
            float line = 1.0 - smoothstep(0.0, 0.10 + s.px * 0.3, abs(crest));
            foamLine = mix(foamLine, line * smoothstep(0.565, 0.755, foamPatch) * 0.68, harbor);
        }
        float foam = foamLine * exp(-s.tScene * 0.02) * look.y;
        color = mix(color, vec3(0.92, 0.97, 1.0) * (mix(0.25, 1.0, a.dayL) + a.dusk * 0.2), clamp(foam, 0.0, 1.0) * 0.6);
    }
    // Night plankton: twinkling dots and soft glowing sheets
    if (a.glow > 0.0) {
        // Tiny, uneven drifting threads of light, grouped by a slow current.
        vec2 flow = wq + t * vec2(0.0025, 0.00125);
        float shoal = smoothstep(0.48, 0.74, vnoise2(flow * 0.105 + vec2(17.1, 9.2)));
        vec2 grain = flow * vec2(1.45, 2.25);
        vec2 cell = floor(grain);
        vec2 seed = hash22(cell);
        vec2 q = fract(grain) - mix(vec2(0.19), vec2(0.81), seed);
        q.y += (seed.x - 0.5) * q.x;
        float size = mix(0.042, 0.105, seed.y);
        float d = dot(q,q) / (size * size);
        float pulse = 0.55 + 0.45 * sin(t * 0.039 + hash12(cell + 7.0) * TAU);
        float sparks = exp(-d * 1.5) * pulse * smoothstep(0.42, 0.75, seed.x);
        float veil = smoothstep(0.46, 0.78, noiseTex(flow * vec2(0.045, 0.14)).b);
        float glow = shoal * (0.64 * sparks + 0.065 * veil);
        add += a.glowCol * glow * a.glow * exp(-s.tScene * 0.025);

    }
}

// ------------------------------------------------------------------ Underwater

// The translucent water surface can contribute a very short depth even where its
// color is the same blue water haze as the distant background. At grazing angles
// both sides of that depth edge need the same in-scattering. Fade the correction
// toward the brighter underside of the surface, retaining more blue than green.
vec3 ambSubmergedFog(vec3 color, vec3 deep, float density, float distanceToScene, float elevation) {
    float f = 0.8 * (1.0 - exp(-min(distanceToScene, 200.0) * (0.05 + density * 0.05)));
    float blue = color.b - max(color.r, color.g);
    float haze = smoothstep(0.08, 0.24, blue) * smoothstep(0.52, 0.78, blue / max(color.b, 0.001));
    // Keep the sea floor, bright blue highlights and violet objects on the original depth curve.
    haze *= smoothstep(-0.08, 0.0, elevation) * (1.0 - smoothstep(0.75, 0.95, color.b));
    haze *= 1.0 - smoothstep(0.05, 0.15, color.r - color.g);
    float up = smoothstep(0.06, 0.36, elevation);
    vec3 scatter = mix(vec3(0.8), vec3(0.16, 0.54, 0.38), up);
    vec3 weight = mix(vec3(f), max(vec3(f), scatter), haze);
    return mix(color, deep, weight);
}

void ambUnderwater(Amb a, Scene s, inout vec3 color, inout vec3 add) {
    float daylight = mix(0.12, 0.9, a.dayL) * (1.0 - ambW(a, AMB_S_TRENCH) * 0.8);
    vec3 deep = a.waterCol * daylight;
    if (!s.sky && s.wp.y < s.waterY && sceneOpt(s, SH_O_WATER)) {
        // Caustics: a web of thin light lines (the mid contour of two drifting fbm layers),
        // brighter where the two webs cross. They light the surface (scaled by its own color)
        // and stay well under 1: the old cell layers covered most of the floor at up to 2.4
        // and washed shallow water out to white by day.
        vec2 q = s.wp.xz * 0.05;
        float c1 = noiseTex(q + s.now * vec2(0.0011, 0.0007)).r;
        float c2 = noiseTex(q * 1.3 - s.now * vec2(0.0009, -0.0012) + 0.5).b;
        float lineW = 0.03 + s.px * 0.05;
        float l1 = 1.0 - smoothstep(0.0, lineW, abs(c1 - 0.5));
        float l2 = 1.0 - smoothstep(0.0, lineW, abs(c2 - 0.5));
        float caus = max(l1, l2) * 0.45 + l1 * l2 * 0.55;
        float causW = 1.0 + ambW(a, AMB_S_CORAL) * 1.2 - ambW(a, AMB_S_TRENCH) * 0.9;
        float depthK = exp(-max(s.waterY - s.wp.y, 0.0) * 0.08) * exp(-s.tScene * 0.03);
        add += color * (a.lightCol + vec3(0.05)) * caus * causW * depthK * (s.n.y * 0.5 + 0.5) * 0.6;
    }
    if (sceneOpt(s, SH_O_FOG)) {
        color = ambSubmergedFog(color, deep, a.fogDensity, s.tScene, s.rd.y);
    }
    // Glowing motes: always on underwater (by day too), brighter with the night glow
    if (sceneOpt(s, SH_O_PARTICLES)) {
        // The swamp's murky water carries a quarter of them
        float density = 0.4 * (1.0 - 0.75 * ambW(a, AMB_S_SWAMP));
        float m = ambMotes(s, 2.0, s.intensity >= 2.0 ? 16 : 8, 0.03, density, vec3(0.0, s.now * 0.003, 0.0));
        add += a.glowCol * m * (max(a.glow, 0.7) + ambW(a, AMB_S_TRENCH)) * 0.8;
    }
}

// ------------------------------------------------------------------ Hooks

/** Bends the view (added to the screen uv before the scene is sampled). */
void ambienceRefract(sampler2D bus, Scene s, inout vec2 refr) {
    if ((s.flags & SH_F_AMBIENCE) == 0) return;
    Amb a;
    ambStyle(bus, a.style, a.prev, a.prog);
    float cam = s.intensity >= 2.0 ? 1.0 : 0.5;
    if (s.underwater) {
        refr += vec2(sin(s.uv.y * 40.0 + s.now * 0.25), cos(s.uv.x * 36.0 + s.now * 0.21)) * 0.0012 * cam;
        return;
    }
    float wl = ambW(a, AMB_S_LAVA);
    if (wl > 0.0) {
        // Heat haze: stronger far away and low over the ground
        float haze = wl * smoothstep(3.0, 30.0, min(s.tScene, 200.0)) * smoothstep(0.35, 0.10, s.rd.y);
        vec2 n = noiseTex(vec2(s.uv.x * 6.0, s.uv.y * 3.0 - s.now * 0.03)).rb - 0.5;
        refr += n * 0.006 * haze * cam;
    }
    float wv = ambW(a, AMB_S_VOID);
    if (wv > 0.0) {
        vec2 n = noiseTex(s.uv * vec2(3.0, 2.0) + s.now * 0.002).rb - 0.5;
        refr += n * 0.0025 * wv * smoothstep(8.0, 60.0, min(s.tScene, 200.0)) * cam;
    }
}

/** Scene block effects: change color (tint, fog, sky) or add light to add. */
void ambienceWorld(sampler2D bus, sampler2D depthTex, Scene s, inout vec3 color, inout vec3 add) {
    if ((s.flags & SH_F_AMBIENCE) == 0) return;
    Amb a = ambRead(bus, s);
    if (s.underwater) {
        ambUnderwater(a, s, color, add);
        return;
    }
    vec3 fogLit = ambFogLit(a, s.rd);
    // Vanilla clouds are real geometry high above (they move with the player and would show
    // through the painted sky): far pixels at cloud height (vanilla 192.33, absolute world Y)
    // count as sky too. Not relative to the water: flat worlds report sea level -63, which turned
    // every far building of the lobby and the harbor into sky.
    float absY = s.wp.y + float(shInt(bus, SH_ORIGIN_Y));
    // In the elevated lobby, overhead cloud faces can be closer than 96 blocks.
    bool cloudDeck = s.tScene > 64.0 && absY > 186.0 && absY < 202.0;
    bool skyLike = s.sky || cloudDeck || (s.tScene > 96.0 && absY > 186.0);
    // Graphics options (/설정): each part can be off on its own
    bool fog = sceneOpt(s, SH_O_FOG);
    if (skyLike) {
        if (a.skyBlend > 0.0 && sceneOpt(s, SH_O_SKY)) {
            // Use a smooth backdrop instead of letting vanilla cuboid clouds leak through.
            vec3 sky = ambSky(a, s.rd, s.now, s.intensity);
            float cover = smoothstep(0.0, 0.20, s.rd.y) * smoothstep(0.0, 0.80, a.skyBlend) * (1.0 - a.skyless);
            color = mix(color, sky, mix(a.skyBlend, 1.0, cover));
        }
        if (fog) {
            float hf = ambFog(a, s, 400.0) * pow(1.0 - abs(s.rd.y), 6.0);
            color = mix(color, fogLit, hf);
        }
    } else {
        bool nearWater = s.surface && abs(s.wp.y - s.waterY) < 0.05 + min(s.tScene * 0.0012, 0.12);
        if (nearWater && color.b >= color.r * 0.8 && sceneOpt(s, SH_O_WATER)) ambWater(a, s, vec2(shOrigin(bus).xz), color, add);
        float wl = ambW(a, AMB_S_LAVA);
        if (wl > 0.0 && s.surface && color.r > color.b * 1.6 && color.r > 0.4) {
            // Lava surface: pulsing heat glow
            float pulse = 0.6 + 0.4 * noiseTex(s.wp.xz * 0.08 + s.now * 0.0015).r;
            add += vec3(1.0, 0.35, 0.08) * 0.3 * wl * pulse;
        }
        if (fog) color = mix(color, fogLit, ambFog(a, s, s.tScene));
    }
    if (a.mist > 0.0 && fog) {
        float m = ambMist(a, s, a.mist);
        vec3 mistCol = mix(fogLit, vec3(0.95, 0.97, 1.0) * (mix(0.25, 1.0, a.dayL) + a.dusk * 0.2), 0.4);
        mistCol += a.lightCol * pow(max(dot(s.rd, a.sun), 0.0), 4.0) * 0.4;
        color = mix(color, mistCol, m * 0.85);
    }
    if (a.shafts > 0.0 && a.skyless < 1.0 && sceneOpt(s, SH_O_LIGHT_SHAFTS)) add += ambShafts(a, s, depthTex, float(shInt(bus, SH_ORIGIN_Y)));
    if (!sceneOpt(s, SH_O_PARTICLES)) return;
    ambStyleMotes(a, s, a.style, a.prog, color, add);
    if (a.prev != a.style) ambStyleMotes(a, s, a.prev, 1.0 - a.prog, color, add);
}

/** One effect row of a domain kind. True when it was drawn here. */
bool ambienceEffect(ShFx f, Scene s, inout vec3 color, inout vec3 add) {
    return false;
}

vec3 ambAces(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

/** Screen space pass (after bloom): color grade, tonemap, vignette, abyss darkness. */
void ambienceScreen(sampler2D bus, Scene s, float aspect, inout vec3 color) {
    if ((s.flags & SH_F_AMBIENCE) == 0) return;
    Amb a = ambRead(bus, s);
    float wt = ambW(a, AMB_S_TRENCH);
    // The color grade (and its vignette) belongs to the fog option
    float g = sceneOpt(s, SH_O_FOG) ? a.grade * s.fade : 0.0;
    float cam = s.intensity >= 2.0 ? 1.0 : 0.5;
    if (g > 0.0) {
        float l = luma(color);
        // Split toning: shadows toward the region color, highlights toward the light of the hour
        vec3 hiTint = mix(vec3(0.78, 0.88, 1.15), mix(vec3(1.05, 1.0, 0.95), vec3(1.20, 0.95, 0.80), a.dusk), a.dayL);
        hiTint = mix(hiTint, vec3(1.0), a.skyless * 0.6);
        vec3 shTint = a.gradeCol / max(luma(a.gradeCol), 0.05);
        shTint = mix(vec3(1.0), shTint, 0.6);
        vec3 toned = color * mix(shTint, hiTint, smoothstep(0.1, 0.7, l));
        float lt = luma(toned);
        toned = max(mix(vec3(lt), toned, 1.25), 0.0);
        toned = ambAces(toned * 1.35);
        // Vibrance: the tonemap washes colors out; bring them back, pale colors the most
        float tl = luma(toned);
        float ts = max(max(toned.r, toned.g), toned.b) - min(min(toned.r, toned.g), toned.b);
        // (not at night: it turned the dark sky a vivid blue)
        toned = clamp(mix(vec3(tl), toned, 1.0 + 0.5 * (1.0 - ts) * (1.0 - 0.85 * a.night)), 0.0, 1.0);
        toned *= mix(vec3(1.0), vec3(0.80, 0.88, 1.08), a.night * 0.6 * (1.0 - a.skyless));
        color = mix(color, toned, g);
    }
    if (s.underwater) {
        color = mix(color, color * vec3(0.75, 0.95, 1.10), 0.5 * s.fade);
    }
    vec2 d = (s.uv - 0.5) * vec2(aspect, 1.0);
    float vig = smoothstep(0.45, 1.1, length(d));
    color *= 1.0 - vig * (0.18 * g + 0.45 * wt + (s.underwater ? 0.25 : 0.0)) * cam * s.fade;
    // The abyss swallows light: darker midtones, deeper blacks
    if (wt > 0.0) color = mix(color, color * color * 1.4, wt * 0.35 * s.fade);
}
#endif
