#ifndef HARBOR_FX_SEA_GLSL
#define HARBOR_FX_SEA_GLSL
#include <harbor:fx_generic.glsl>

// Shared layer of Harbor-World sea events (storm, ghost ship, migration, tournament, special).
// Block: SH_SEA_BASE .. + SH_SEA_SIZE (flag SH_F_SEA while it holds data), written by Harbor-World
// sea/SeaFx (slot layout mirrored in sea/SeaFxLayout, checked by a test).
// Kinds: SEA_K_BOLT .. SEA_K_BURST of the effect table (SH_K_SEA_FIRST .. SH_K_SEA_LAST).
// Called by post/fx_layers.fsh (world) and post/fx_overlay.fsh (screen). The drawing helpers per
// event type live in fx_sea_draw.glsl and fx_sea_more.glsl.

// Block slots (offsets from SH_SEA_BASE)
const int SEA_S_KIND = 0;
const int SEA_S_STRENGTH = 1;
const int SEA_S_X = 2;
const int SEA_S_Y = 3;
const int SEA_S_Z = 4;
const int SEA_S_RADIUS = 5;
const int SEA_S_COLOR = 6;
const int SEA_S_START = 7;
// Kind slot bits: type (0-3), phase (4-5), direction (6-11, 64 steps), variant (12-15)
const int SEA_PHASE_SHIFT = 4;
const int SEA_DIR_SHIFT = 6;
const int SEA_DIR_STEPS = 64;
const int SEA_VARIANT_SHIFT = 12;
const int SEA_T_STORM = 1;
const int SEA_T_GHOST = 2;
const int SEA_T_MIGRATION = 3;
const int SEA_T_TOURNAMENT = 4;
const int SEA_T_SPECIAL = 5;
const int SEA_P_WARN = 1;
const int SEA_P_ACTIVE = 2;
const int SEA_P_END = 3;
// Variant bit 0 of a ghost ship: it sails clockwise
const int SEA_V_REVERSE = 1;
// The END phase fades out over this many ticks (the block is cleared after it)
const int SEA_END_TICKS = 60;
// Ghost ship orbit: whole turns per 24000 ticks (an integer keeps the path continuous)
const int SEA_GHOST_TURNS = 12;
// Effect kinds (SH_K_SEA_FIRST ..)
const int SEA_K_BOLT = 48;
const int SEA_K_FLASH = 49;
const int SEA_K_BURST = 50;

#include <harbor:fx_sea_draw.glsl>
#include <harbor:fx_sea_more.glsl>

/** Bends the view (added to the screen uv before the scene is sampled). */
void seaRefract(sampler2D bus, Scene s, inout vec2 refr) {
    if ((s.flags & SH_F_SEA) == 0 || s.sky) return;
    SeaBlk b = seaRead(bus, s.now);
    if (b.type == 0) return;
    float k = seaEnvelope(b) * s.fade;
    if (b.phase != SEA_P_ACTIVE && b.phase != SEA_P_END) return;
    if (b.type == SEA_T_STORM) {
        // Heaving swell on the water around the viewer
        float st = b.strength * k;
        if (st <= 0.01 || !s.surface || abs(s.wp.y - s.waterY) > 1.5 || s.tScene > 90.0) return;
        vec2 q = s.wp.xz;
        float a = dot(q, b.dir) * 0.11 - s.now * 0.16;
        float n = noiseTex(q * 0.015 + b.dir * s.now * 0.0015).r - 0.5;
        vec2 w = vec2(sin(a + n * 3.0), cos(a * 0.7 + n * 2.0));
        refr += w * 0.0045 * st / (1.0 + s.tScene * 0.04);
    } else if (b.type == SEA_T_GHOST) {
        // Faint ghostly waver near the fog bank
        float st = b.strength * k;
        if (st <= 0.01 || s.tScene > 80.0) return;
        float n = noiseTex(s.uv * vec2(3.0, 1.5) + vec2(0.0, s.now * 0.004)).b - 0.5;
        refr += vec2(n, 0.0) * 0.0018 * st;
    }
}

/** Scene block effects: change color (tint, fog, sky) or add light to add. */
void seaWorld(sampler2D bus, Scene s, inout vec3 color, inout vec3 add) {
    if ((s.flags & SH_F_SEA) == 0) return;
    SeaBlk b = seaRead(bus, s.now);
    if (b.type == 0) return;
    float k = seaEnvelope(b) * s.fade;
    if (k <= 0.002) return;
    if (b.phase == SEA_P_WARN) {
        seaWarn(s, b, k, color, add);
        return;
    }
    if (b.type == SEA_T_STORM) {
        seaStorm(s, b, k, color, add);
    } else if (b.type == SEA_T_GHOST) {
        seaGhost(s, b, k, color, add);
    } else if (b.type == SEA_T_MIGRATION) {
        seaMigration(s, b, k, color, add);
    } else if (b.type == SEA_T_TOURNAMENT) {
        seaTournament(s, b, k, color, add);
    } else if (b.type == SEA_T_SPECIAL) {
        seaSpecial(s, b, k, color, add);
    }
}

/** One effect row of a domain kind. True when it was drawn here. */
bool seaEffect(ShFx f, Scene s, inout vec3 color, inout vec3 add) {
    if (f.kind == SEA_K_BOLT) {
        // Jagged bolt from aux blocks above p down to p, strobing, lighting what is around it
        float fl = seaFlicker(f.age) * (1.0 - smoothstep(0.75, 1.0, f.prog));
        if (fl <= 0.01) return true;
        float seed = f.dir.x * 31.7 + f.dir.y * 17.3 + f.p.x * 0.13;
        vec3 top = f.p + vec3(0.0, max(f.aux, 8.0), 0.0);
        vec2 g = seaBolt(s, top, f.p, seed, 0.12, f.style == 1);
        vec3 hot = mix(f.col, vec3(1.0), 0.75);
        add += (hot * g.x * 2.2 + f.col * g.y * 0.6) * fl;
        if (!s.sky) {
            float d = length(s.wp - f.p);
            float lambert = max(dot(s.n, normalize(top - s.wp)), 0.0) * 0.7 + 0.3;
            add += f.col * exp(-d / max(f.size * 18.0, 4.0)) * lambert * 0.5 * fl;
        }
        return true;
    }
    if (f.kind == SEA_K_FLASH) {
        // Strobing flashes are a camera effect (/설정)
        if (!sceneOpt(s, SH_O_CAMERA)) return true;
        // Whole scene flash: double strobe, attenuated by distance when size is set
        float fl = seaFlicker(f.age * 1.4) * (1.0 - smoothstep(0.6, 1.0, f.prog));
        float att = f.size > 0.2 ? exp(-length(s.ro - f.p) / f.size) : 1.0;
        float a = fl * att * (f.style == 1 ? 0.35 : 0.6);
        color = mix(color, color * 1.7 + f.col * 0.22, a);
        if (s.sky) add += f.col * a * 0.25;
        return true;
    }
    if (f.kind == SEA_K_BURST) {
        add += seaBurst(f, s);
        return true;
    }
    return false;
}

/** Screen space pass (after bloom): vignettes, overlays, grades. */
void seaScreen(sampler2D bus, Scene s, float aspect, inout vec3 color) {
    if ((s.flags & SH_F_SEA) == 0) return;
    SeaBlk b = seaRead(bus, s.now);
    if (b.type == 0 || b.phase == SEA_P_WARN) return;
    float k = seaEnvelope(b) * s.fade;
    float st = b.strength * k;
    if (st <= 0.005) return;
    vec2 c = s.uv - 0.5;
    float vig = smoothstep(0.35, 0.85, length(c * vec2(aspect / 1.6, 1.0)));
    if (b.type == SEA_T_STORM) {
        if (!s.underwater) color += seaRain(s, b, aspect) * st;
        color *= 1.0 - vig * 0.45 * st;
    } else if (b.type == SEA_T_GHOST) {
        float grain = hash12(floor(s.uv * vec2(aspect, 1.0) * 320.0) + floor(s.now * 0.7)) - 0.5;
        color = mix(color, color * vec3(0.55, 0.95, 0.78), vig * 0.6 * st);
        color += grain * 0.035 * st;
    } else if (b.type == SEA_T_SPECIAL) {
        color += seaBokeh(s, b, aspect) * st;
        color = mix(color, color * vec3(1.06, 0.98, 0.86) + vec3(0.03, 0.02, 0.0), vig * 0.5 * st);
    } else if (b.type == SEA_T_MIGRATION) {
        color = mix(color, color * vec3(0.92, 1.02, 1.06), vig * 0.35 * st);
    }
}
#endif
