#ifndef HARBOR_FX_STORY_GLSL
#define HARBOR_FX_STORY_GLSL
#include <harbor:fx_generic.glsl>

// Shared layer of story moments: the harbor lighthouse (dark before the climax, a sweeping green
// beam after it), cutscene look (letterbox, transitions, color grade, grain, vignette), story
// beats (chapter clear / chronicle piece celebration) and treasure / hidden spot marks.
// Block: SH_STORY_BASE .. + SH_STORY_SIZE (flag SH_F_STORY while it holds data).
// Kinds: SH_K_STORY_FIRST .. SH_K_STORY_LAST of the effect table.
// Slot offsets and kinds mirror Harbor-Npc api/StoryFx.java (checked by a test).

const int ST_LIGHT = 40;
const int ST_LAMP = 41;
const int ST_LIGHT_COLOR = 44;
const int ST_BEAM = 45;
const int ST_CUT = 46;
const int ST_GRADE = 47;
const int ST_LIGHT_NONE = 0;
const int ST_LIGHT_DARK = 1;
const int ST_LIGHT_LIT = 2;
const int ST_K_FADE = 64;
const int ST_K_BARS = 65;
const int ST_K_BEAT = 66;
const int ST_K_IGNITE = 67;
const int ST_K_MARK = 68;
const int ST_FADE_IN = 0;
const int ST_FADE_OUT = 1;
const int ST_WIPE_IN = 2;
const int ST_WIPE_OUT = 3;
const int ST_FLASH = 4;

// ------------------------------------------------------------------ Lighthouse

struct Lighthouse {
    int state;
    float strength;
    vec3 lamp;
    vec3 col;
    float period;   // ticks per turn
    float reach;    // beam length (blocks)
};

Lighthouse readLighthouse(sampler2D bus) {
    Lighthouse L;
    int v = shU(bus, ST_LIGHT);
    L.state = v & 3;
    L.strength = float((v >> 8) & 255) / 255.0;
    L.lamp = shPos3(bus, ST_LAMP);
    L.col = rgb565(shU(bus, ST_LIGHT_COLOR));
    int b = shU(bus, ST_BEAM);
    L.period = max(float(b & 4095), 1.0);
    L.reach = float(((b >> 12) & 15) + 1) * 64.0;
    return L;
}

/** Heading of beam k (two opposite beams) now: horizontal unit vector through the lamp. */
vec3 beamDir(Lighthouse L, float now, int k) {
    float a = fract(now / L.period) * TAU + float(k) * PI;
    return vec3(sin(a), 0.0, cos(a));
}

// Half-angle spread of each beam (tan): the light fans out from the lamp instead of a tube
const float BEAM_SPREAD = 0.195;

float beamRadius(float u) {
    return 0.5 + u * BEAM_SPREAD;
}

/** Volumetric beam: light scattered along the view ray where it passes the cone. */
vec3 beamVolume(Lighthouse L, Scene s, vec3 b, float k) {
    // Closest approach between the view ray and the beam axis
    vec3 w0 = s.ro - L.lamp;
    float B = dot(s.rd, b);
    float D = dot(s.rd, w0);
    float E = dot(b, w0);
    float den = max(1.0 - B * B, 1e-4);
    // A nearly parallel sightline has no stable closest point on the axis.
    // Bias it toward the interior of the finite beam instead of its round end cap.
    float weight = BEAM_SPREAD * BEAM_SPREAD * smoothstep(0.90, 1.0, B);
    float interior = L.reach * 0.50 - E;
    float t = clamp((B * E - D + weight * B * interior) / (den + weight * B * B), 0.0, s.tScene);
    vec3 q = s.ro + s.rd * t;
    float u = clamp(dot(q - L.lamp, b), 0.0, L.reach);
    float dist = length(q - (L.lamp + b * u));
    float r = beamRadius(u);
    if (dist > r * 2.5) return vec3(0.0);
    float dens = exp(-hbSquare(dist / r));
    float core = exp(-hbSquare(dist / (r * 0.48)));
    // Looking along the beam crosses more of it
    float path = inversesqrt(0.32 + den);
    // The fan spreads the same light over a wider cone: dimmer the further it reaches
    float along = smoothstep(0.0, 3.0, u) * exp(-u / L.reach * 1.4) / (1.0 + u * 0.004);
    along *= 1.0 - smoothstep(0.45, 1.0, u / L.reach);
    // Rays fanning out from the lamp: shafts read by the direction seen from the lamp, so each
    // streak runs straight out along a radius of the cone, drifting slowly
    vec3 off = q - (L.lamp + b * u);
    vec3 n1 = normalize(cross(b, vec3(0.0, 1.0, 0.0)) + vec3(1e-4, 0.0, 0.0));
    vec3 n2 = cross(b, n1);
    // The direction around the axis as a unit vector (no seam where an angle would wrap)
    vec2 dir = normalize(vec2(dot(off, n1), dot(off, n2)) + vec2(1e-4, 0.0));
    float ray = noiseTex(dir * 0.45 + vec2(k * 0.37 + s.now * 0.0007, 0.21)).r;
    float rays = 0.35 + 1.3 * smoothstep(0.35, 0.8, ray);
    float dust = noiseTex(vec2(u * 0.012 - s.now * 0.0015, dist / r * 0.35 + k * 0.5)).r;
    float shafts = mix(0.8 + 0.2 * rays * dust, 0.90, smoothstep(0.87, 0.995, B));
    vec3 hot = mix(L.col, vec3(1.0), 0.6);
    return (L.col * dens * shafts * 0.84 + hot * core * 0.30) * path * along;
}

/** Light the beam throws on the scene: a glinting path on the sea, lit faces in the cone. */
vec3 beamSurface(Lighthouse L, Scene s, vec3 b) {
    if (s.sky) return vec3(0.0);
    vec3 v = s.wp - L.lamp;
    bool water = s.surface && abs(s.wp.y - s.waterY) < 1.5;
    // Keep the existing reflection track 177 blocks offshore without tilting the aerial cones.
    vec3 axis = water ? normalize(vec3(b.x, -0.32, b.z)) : b;
    float u = dot(v, axis);
    if (u <= 0.0 || u > L.reach) return vec3(0.0);
    float r = water ? 0.5 + u * 0.072 : beamRadius(u);
    float fall = exp(-u / L.reach * 2.5) * smoothstep(8.0, 30.0, u);
    if (water) {
        vec2 h = normalize(b.xz);
        float side = dot(v.xz, vec2(-h.y,h.x));
        float height = v.y - axis.y * u;
        float wedge = exp(-hbSquare(side / (r * 1.12)) - hbSquare(height / (r * 1.25)));
        if (wedge < 0.001) return vec3(0.0);
        vec2 g = s.wp.xz;
        float n1 = noiseTex(g * vec2(0.05,0.16) + s.now * vec2(0.0011,0.0007)).r;
        float n2 = noiseTex(g * vec2(0.11,0.34) - s.now * vec2(0.0017,-0.0009)).b;
        float glint = smoothstep(0.16, 0.64, n1 * n2) * 5.0;
        return (L.col * (0.48 + glint) + vec3(glint * 0.3)) * wedge * fall * 0.35;
    }
    // Solid faces caught by the cone
    float perp = length(v - b * u);
    float lit = exp(-hbSquare(perp / (r * 1.1)));
    float lambert = max(dot(s.n, -normalize(v)), 0.0);
    return L.col * lit * lambert * fall * 0.5;
}

/** The lamp itself: hot core and halo, occluded by what is in front of it. */
vec3 lampGlow(Lighthouse L, Scene s, float level, float facing) {
    vec2 hit = rayToPoint(s, L.lamp);
    if (hit.x > s.tScene + 0.5) return vec3(0.0);
    float dl = length(L.lamp - s.ro);
    float core = exp(-hbSquare(hit.y / (0.40 + dl * 0.0015)));
    float halo = exp(-hit.y / (1.4 + dl * 0.005)) * 0.18;
    vec3 hot = mix(L.col, vec3(1.0), 0.4);
    return (hot * core * 0.9 + L.col * halo) * level * (1.0 + facing * 1.2);
}

/** Dark lighthouse: a dying lamp that sputters now and then. */
float lampSputter(float now) {
    float sp = vnoise2(vec2(now * 0.35, 3.1));
    float flick = 0.6 + 0.4 * hash12(vec2(floor(now * 1.5), 7.0));
    return 0.12 + 0.55 * smoothstep(0.55, 0.7, sp) * flick;
}

// ------------------------------------------------------------------ Hooks

/** Bends the view (added to the screen uv before the scene is sampled). */
void storyRefract(sampler2D bus, Scene s, inout vec2 refr) {
}

/** Scene block effects: change color (tint, fog, sky) or add light to add. */
void storyWorld(sampler2D bus, Scene s, inout vec3 color, inout vec3 add) {
    if ((s.flags & SH_F_STORY) == 0 || s.underwater) return;
    int state = shU(bus, ST_LIGHT) & 3;
    if (state == ST_LIGHT_NONE) return;
    Lighthouse L = readLighthouse(bus);
    if (length(L.lamp - s.ro) > L.reach * 2.0 + 64.0) return;
    if (state == ST_LIGHT_DARK) {
        add += lampGlow(L, s, lampSputter(s.now), 0.0) * L.strength;
        return;
    }
    float rain = (s.flags & SH_F_RAIN) != 0 ? 1.25 : 1.0;
    vec3 toCam = normalize(s.ro - L.lamp);
    vec3 c = vec3(0.0);
    float facing = 0.0;
    for (int k = 0; k < 2; k++) {
        vec3 b = beamDir(L, s.now, k);
        c += beamVolume(L, s, b, float(k)) * rain;
        c += beamSurface(L, s, b);
        facing = max(facing, dot(b, toCam));
    }
    c += lampGlow(L, s, 1.0, pow(clamp(facing, 0.0, 1.0), 24.0));
    add += c * L.strength;
}

/** Lighthouse ignition: the lamp gathers light, bursts, a light shell and column race out. */
vec3 drawIgnite(ShFx f, Scene s) {
    float p = f.prog;
    vec3 hot = mix(f.col, vec3(1.0), 0.6);
    vec3 c = vec3(0.0);
    // Anticipation for the first 15%, then the burst
    float gather = smoothstep(0.0, 0.15, p) * (1.0 - smoothstep(0.15, 0.2, p));
    float burst = smoothstep(0.14, 0.2, p) * (1.0 - smoothstep(0.2, 1.0, p));
    float q = clamp((p - 0.15) / 0.85, 0.0, 1.0);
    float eq = 1.0 - pow(1.0 - q, 3.0);
    float on = step(0.001, q);
    vec2 hit = rayToPoint(s, f.p);
    if (hit.x < s.tScene + 0.5) {
        c += hot * exp(-hbSquare(hit.y / (0.3 + gather * 0.9))) * gather * 2.5;
        c += hot * exp(-hit.y / (1.0 + 6.0 * burst)) * burst * 3.0;
        // Expanding light shell (seen as a soft ring around the lamp)
        float R = f.size * eq;
        c += f.col * exp(-hbSquare((hit.y - R) / (0.6 + R * 0.08))) * hbSquare(1.0 - q) * 1.2 * on;
    }
    // Vertical column shooting up and down from the lamp
    vec2 hv = rayToVertical(s, f.p.xz);
    if (hv.x < s.tScene) {
        float y = s.ro.y + s.rd.y * hv.x;
        float along = abs(y - f.p.y) / (f.size * 2.0 * eq + 1.0);
        float col = exp(-hbSquare(hv.y / (0.25 + 0.6 * (1.0 - q)))) * (1.0 - smoothstep(0.0, 1.0, along));
        c += hot * col * pow(1.0 - q, 1.5) * 2.0 * on;
    }
    // The burst lights the surroundings
    if (!s.sky) {
        vec3 L = f.p - s.wp;
        float d = length(L);
        float lambert = max(dot(s.n, L / max(d, 1e-3)), 0.0) * 0.7 + 0.3;
        c += f.col * exp(-hbSquare(d / (f.size * (0.5 + eq)))) * burst * 0.9 * lambert;
    }
    return c;
}

/** Faint light pillar with drifting sparkles over a treasure site / hidden spot. */
vec3 drawMark(ShFx f, Scene s) {
    // Rows are refreshed back to back: crossfade over 3 ticks at both ends
    float fade = smoothstep(0.0, 3.0, f.age) * (1.0 - smoothstep(f.ticks - 3.0, f.ticks, f.age));
    float h = max(f.aux, 1.0);
    bool hidden = f.style == 1;
    vec3 c = vec3(0.0);
    vec2 hit = rayToVertical(s, f.p.xz);
    if (hit.x < s.tScene + 0.3 && hit.y < f.size * 4.0) {
        float y = s.ro.y + s.rd.y * hit.x;
        float along = (y - f.p.y) / h;
        if (along > -0.05 && along < 1.0) {
            float r = f.size * mix(1.0, 0.4, along);
            float core = exp(-hbSquare(hit.y / (r * 0.3)));
            float halo = exp(-hit.y / r) * 0.25;
            float taper = smoothstep(-0.05, 0.1, along) * pow(1.0 - along, 1.5);
            float breathe = 0.75 + 0.25 * sin(s.now * 0.12 + f.p.x);
            float wave = 0.8 + 0.2 * sin(y * 2.0 - s.now * 0.3);
            c += f.col * (core * 0.55 + halo) * taper * breathe * wave * (hidden ? 0.6 : 1.0);
        }
    }
    // Sparkles drifting up around it (looped from time, no state)
    for (int k = 0; k < 8; k++) {
        float fk = float(k);
        float h1 = hash12(vec2(fk, f.p.x * 0.37 + 1.3));
        float h2 = hash12(vec2(fk + 4.1, f.p.z * 0.53));
        float h3 = hash12(vec2(fk * 1.7, 9.0));
        float ph = fract(s.now * (0.008 + 0.006 * h1) + h2);
        float ang = h3 * TAU + ph * 1.5;
        float rad = f.size * (0.6 + 1.4 * h1);
        vec3 pos = f.p + vec3(sin(ang) * rad, ph * h * 0.8, cos(ang) * rad);
        vec2 hp = rayToPoint(s, pos);
        if (hp.x > s.tScene) continue;
        float tw = sin(ph * PI);
        float blink = 0.6 + 0.4 * sin(s.now * 0.9 + fk * 2.3);
        float pr = 0.04 + hp.x * 0.002;
        c += mix(f.col, vec3(1.0), 0.5) * exp(-hbSquare(hp.y / pr)) * tw * blink * 1.4;
        c += f.col * exp(-hp.y / (pr * 5.0)) * tw * 0.08;
    }
    // Soft glow on the ground (a slow ripple ring for hidden spots on the water)
    if (s.surface && abs(s.wp.y - f.p.y) < 1.0) {
        float d = length(s.wp.xz - f.p.xz);
        c += f.col * exp(-hbSquare(d / (f.size * 2.5))) * 0.25;
        if (hidden) {
            float rp = fract(s.now * 0.01 + f.p.x * 0.1);
            c += f.col * exp(-hbSquare((d - rp * f.size * 4.0) / (0.15 + s.px))) * 0.3 * (1.0 - rp);
        }
    }
    return c * fade;
}

/** One effect row of a domain kind. True when it was drawn here. */
bool storyEffect(ShFx f, Scene s, inout vec3 color, inout vec3 add) {
    if (f.kind == ST_K_IGNITE) {
        add += drawIgnite(f, s);
        return true;
    }
    if (f.kind == ST_K_MARK) {
        add += drawMark(f, s);
        return true;
    }
    // Screen kinds: drawn by storyScreen
    return f.kind == ST_K_FADE || f.kind == ST_K_BARS || f.kind == ST_K_BEAT;
}

// ------------------------------------------------------------------ Screen

float storyEase(float x) {
    x = clamp(x, 0.0, 1.0);
    return x * x * (3.0 - 2.0 * x);
}

/** Cutscene color grade: slight desaturation toward the tint, filmic contrast, tinted shadows. */
vec3 storyGrade(vec3 c, vec3 tint, float k) {
    float l = luma(c);
    vec3 t = tint / max(luma(tint), 0.05);
    vec3 toned = mix(vec3(l), c, 0.75) * mix(vec3(1.0), t, 0.65);
    toned = (toned - 0.5) * 1.12 + 0.5;
    toned += tint * 0.06 * (1.0 - smoothstep(0.0, 0.35, l));
    return mix(c, max(toned, 0.0), k);
}

/**
 * Lens flare of the lit lighthouse (kept subtle): a soft core, a short anamorphic streak and a faint
 * star that brighten only while a beam faces the viewer (not occlusion tested).
 */
vec3 storyFlare(sampler2D bus, Scene s, float aspect) {
    Lighthouse L = readLighthouse(bus);
    vec3 sp = sceneProject(s, L.lamp);
    if (sp.z <= 0.0 || sp.x < -0.2 || sp.x > 1.2 || sp.y < -0.2 || sp.y > 1.2) return vec3(0.0);
    vec3 toCam = normalize(s.ro - L.lamp);
    float facing = 0.0;
    for (int k = 0; k < 2; k++) facing = max(facing, dot(beamDir(L, s.now, k), toCam));
    float dist = length(L.lamp - s.ro);
    float near = 1.0 / (1.0 + dist * 0.006);
    float f = pow(clamp(facing, 0.0, 1.0), 60.0) * near;
    float base = 0.03 * near;
    vec2 d = (s.uv - sp.xy) * vec2(aspect, 1.0);
    float r = length(d);
    vec3 hot = mix(L.col, vec3(1.0), 0.6);
    vec3 c = hot * exp(-r * 24.0) * 0.8 * (f + base);
    c += hot * exp(-abs(d.y) * 320.0) * exp(-abs(d.x) * 6.0) * 0.3 * f;
    float ang = atan(d.y, d.x);
    c += L.col * pow(abs(cos(ang * 3.0)), 80.0) * exp(-r * 10.0) * 0.15 * f;
    return c * L.strength;
}

/** Celebration: rays behind the title, an opening ring, sparkles, title-safe vignette. */
vec3 storyBeat(ShFx f, Scene s, float aspect, vec3 color) {
    float age = f.age;
    float T = f.ticks;
    float env = smoothstep(0.0, 6.0, age) * (1.0 - smoothstep(T * 0.6, T, age));
    vec2 ctr = vec2(0.5, 0.6);
    vec2 d = (s.uv - ctr) * vec2(aspect, 1.0);
    float r = length(d);
    float ang = atan(d.y, d.x);
    // Title-safe vignette: darker edges and a soft band behind the title text
    vec2 q = (s.uv - 0.5) * vec2(aspect, 1.0);
    float vig = smoothstep(0.3, 1.0, length(q));
    float band = exp(-hbSquare((s.uv.y - ctr.y) / 0.07)) * exp(-hbSquare(d.x / 0.55));
    color *= 1.0 - env * (vig * 0.45 + band * 0.18);
    // Rays fanning out behind the title, slowly turning (fewer, finer ones for a piece)
    float n1 = f.style == 1 ? 6.0 : 9.0;
    float rot = s.now * 0.004;
    float r1 = pow(max(sin(ang * n1 + rot * 6.0), 0.0), 5.0);
    float r2 = pow(max(sin(ang * (n1 + 5.0) - rot * 9.0 + 1.7), 0.0), 9.0);
    float nz = noiseTex(vec2(ang * 0.8, s.now * 0.003)).r;
    float rays = (r1 * 0.7 + r2 * 0.5) * (0.6 + 0.8 * nz);
    float radial = smoothstep(0.06, 0.2, r) * exp(-r * 2.2);
    vec3 hot = mix(f.col, vec3(1.0), 0.45);
    vec3 add = hot * rays * radial * 0.55;
    // Opening ring
    float q0 = clamp(age / 14.0, 0.0, 1.0);
    float R = (1.0 - pow(1.0 - q0, 3.0)) * 0.9;
    add += hot * exp(-hbSquare((r - R) / (0.012 + 0.03 * q0))) * (1.0 - q0) * 1.2;
    add += f.col * exp(-hbSquare(r / 0.35)) * 0.18;
    // Sparkles drifting up (four point stars)
    for (int k = 0; k < 18; k++) {
        float fk = float(k);
        vec2 h = hash22(vec2(fk, float(f.style) * 7.0 + 3.0));
        float rise = 0.25 + 0.5 * hash12(vec2(fk, 11.0));
        vec2 pos = vec2(mix(0.08, 0.92, h.x), mix(0.3, 0.85, h.y) + (age / T) * 0.18 * rise);
        vec2 pd = (s.uv - pos) * vec2(aspect, 1.0);
        float size = 0.004 + 0.006 * hash12(vec2(fk, 5.0));
        float star = exp(-length(pd) / size)
                + (exp(-abs(pd.x) / (size * 0.4)) * exp(-abs(pd.y) / (size * 5.0))
                + exp(-abs(pd.y) / (size * 0.4)) * exp(-abs(pd.x) / (size * 5.0))) * 0.6;
        float tw = 0.5 + 0.5 * sin(s.now * 0.8 + fk * 2.7);
        float appear = smoothstep(fk * 0.8, fk * 0.8 + 4.0, age);
        add += hot * star * tw * appear * 0.6;
    }
    float strength = s.intensity >= 2.0 ? 1.0 : 0.6;
    return color + add * env * strength;
}

/** Fades, slanted wipes and flashes (on top of everything but the HUD). */
vec3 storyFade(ShFx f, Scene s, float aspect, vec3 color) {
    if (f.style == ST_FLASH) {
        float a = pow(1.0 - f.prog, 2.5) * (s.intensity >= 2.0 ? 1.0 : 0.5);
        return mix(color, f.col, a * 0.85) + f.col * a * 0.3;
    }
    bool out_ = f.style == ST_FADE_OUT || f.style == ST_WIPE_OUT;
    // Out rows hold the last 4 ticks fully covered (the server swaps scenes under it);
    // aux asks for a longer hold in ticks (place moves wait for a server switch under it)
    float e = storyEase(f.age / max(f.ticks - (out_ ? max(4.0, f.aux) : 0.0), 1.0));
    if (f.style == ST_FADE_IN || f.style == ST_FADE_OUT) {
        return mix(color, f.col, out_ ? e : 1.0 - e);
    }
    // Slanted wipe sweeping left to right, with a hot edge line
    float x = s.uv.x * aspect + (s.uv.y - 0.5) * 0.45;
    float edge = mix(-0.35, aspect + 0.35, e);
    float fw = fwidth(x) * 1.5;
    float side = smoothstep(edge - fw, edge + fw, x);
    float cover = out_ ? 1.0 - side : side;
    float live = step(0.001, e) * step(e, 0.999);
    float line = exp(-hbSquare((x - edge) / 0.006)) + exp(-hbSquare((x - edge + 0.05) / 0.003)) * 0.5;
    float glow = exp(-abs(x - edge) / 0.05);
    return mix(color, f.col, cover) + (vec3(line * 0.8) + vec3(0.6, 0.9, 1.0) * glow * 0.2) * live;
}

/** Screen space pass (after bloom): vignettes, overlays, grades. */
void storyScreen(sampler2D bus, Scene s, float aspect, inout vec3 color) {
    bool block = (s.flags & SH_F_STORY) != 0;
    // Find the screen kinds by their kind slot first (cheap), read full rows only for those.
    // Bars and fades: the youngest row wins (a fade in replaces the held fade out)
    int beatI = -1;
    int barsI = -1;
    int fadeI = -1;
    int flashI = -1;
    float barsAge = 1.0e9;
    float fadeAge = 1.0e9;
    for (int i = 0; (fxMasks.w >> i) != 0; i++) {
        if ((fxMasks.w & (1 << i)) == 0) continue;
        int b = SH_FX_BASE + i * SH_FX_STRIDE;
        int raw = shU(bus, b + SH_FX_KIND);
        int k = raw & 255;
        if (k < ST_K_FADE || k > ST_K_BEAT) continue;
        if (k == ST_K_BEAT) {
            beatI = i;
        } else if (((raw >> 8) & 255) == ST_FLASH && k == ST_K_FADE) {
            flashI = i;
        } else {
            float age = shAge(bus, b + SH_FX_START, s.now);
            if (age > float(shU(bus, b + SH_FX_TICKS)) + 2.0) continue;
            if (k == ST_K_BARS && age < barsAge) {
                barsAge = age;
                barsI = i;
            } else if (k == ST_K_FADE && age < fadeAge) {
                fadeAge = age;
                fadeI = i;
            }
        }
    }
    if (!block && beatI < 0 && barsI < 0 && fadeI < 0 && flashI < 0) return;

    int cut = block ? shU(bus, ST_CUT) : 0;
    vec3 tint = block ? rgb565(shU(bus, ST_GRADE)) : vec3(1.0);
    float grain = float((cut >> 1) & 15) / 15.0;
    float vig = float((cut >> 5) & 15) / 15.0;
    float grade = float((cut >> 9) & 15) / 15.0;
    if (grade > 0.0) color = storyGrade(color, tint, grade * s.fade);

    if (beatI >= 0) {
        ShFx f = readShFx(bus, beatI, s.now);
        if (f.kind != 0) color = storyBeat(f, s, aspect, color);
    }
    if (block && (shU(bus, ST_LIGHT) & 3) == ST_LIGHT_LIT && !s.underwater && sceneOpt(s, SH_O_LIGHT_SHAFTS)) {
        color += storyFlare(bus, s, aspect) * (s.intensity >= 2.0 ? 1.0 : 0.6) * s.fade;
    }
    if (vig > 0.0) {
        vec2 q = (s.uv - 0.5) * vec2(aspect, 1.0);
        color *= 1.0 - smoothstep(0.35, 1.05, length(q)) * vig * 0.7;
    }
    if (grain > 0.0) {
        float n = hash12(floor(s.uv * vec2(960.0, 540.0)) + fract(s.now * 0.37) * vec2(113.1, 71.7)) - 0.5;
        color += n * grain * 0.09 * (0.4 + 0.6 * (1.0 - luma(color)));
    }

    // Letterbox: on while the cutscene bit is set, animated by a bars row
    float bars = (cut & 1) != 0 ? 1.0 : 0.0;
    if (barsI >= 0) {
        ShFx b = readShFx(bus, barsI, s.now);
        if (b.kind != 0) {
            float e = storyEase(b.prog);
            bars = b.style == 0 ? e : 1.0 - e;
        }
    }
    if (bars > 0.0) {
        float h = 0.115 * bars;
        float y = min(s.uv.y, 1.0 - s.uv.y);
        float fw = fwidth(s.uv.y);
        float m = 1.0 - smoothstep(h - fw, h + fw, y);
        float accent = exp(-hbSquare((y - h) / 0.0025)) * 0.22 * bars;
        color = mix(color, vec3(0.008), m) + tint * accent * (1.0 - m);
    }

    if (fadeI >= 0) {
        ShFx f = readShFx(bus, fadeI, s.now);
        if (f.kind != 0) color = storyFade(f, s, aspect, color);
    }
    // Flashes are a camera effect (photosensitive players turn them off)
    if (flashI >= 0 && sceneOpt(s, SH_O_CAMERA)) {
        ShFx f = readShFx(bus, flashI, s.now);
        if (f.kind != 0) color = storyFade(f, s, aspect, color);
    }
}
#endif
