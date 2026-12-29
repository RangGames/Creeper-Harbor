#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <harbor:fx_bus.glsl>
#include <harbor:fx_shared.glsl>
#include <harbor:fx_scene.glsl>
#include <harbor:fx_generic.glsl>
#include <harbor:fx_ambience.glsl>
#include <harbor:fx_sea.glsl>
#include <harbor:fx_fishing.glsl>
#include <harbor:fx_story.glsl>

// Shared world layers (Core FxService page, row 1 of the bus): region ambience, sea events,
// fishing, story moments and the timed effect table, drawn in the real world from the depth
// buffer. Runs after the boss world pass; also paints over both bus strips on the top edge.
uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D BusSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 size = textureSize(InSampler, 0);
    // Both bus rows (y = 0..3 from the top) are ours: paint them over with the row below. The
    // whole pass runs for that row (not just a copy of it), so the strip gets the same layers
    // (light shafts, grading) as its neighbours instead of showing the bare sky as a bright band.
    vec2 uv = texCoord;
    bool strip = gl_FragCoord.y > float(size.y) - 4.0 && gl_FragCoord.x < float(BUS_WIDTH * busStride(size));
    if (strip) {
        uv.y = (float(size.y) - 4.5) / float(size.y);
    }
    vec3 color = texture(InSampler, uv).rgb;
    // A HUD by itself has no world layer. A fishing HUD can still distort the view.
    int flags = int(fxMisc.z + 0.5);
    if (fxMasks.x == 0 && (flags & (SH_F_AMBIENCE | SH_F_SEA | SH_F_FISHING | SH_F_STORY)) == 0
            && ((flags & SH_F_HUD) == 0 || (shU(BusSampler, SH_HUD_BASE + SH_H_WIDGETS) & SH_W_FISHING) == 0)) {
        fragColor = vec4(color, 1.0);
        return;
    }
    Scene s;
    if (!sceneSetup(DepthSampler, uv, GameTime, s)) {
        fragColor = vec4(color, 1.0);
        return;
    }

    // ------------------------------------------------ Refraction first: it moves what we sample
    // (all of it is the distortion option: heat haze, underwater wobble, shock rings, strain)
    if (sceneOpt(s, SH_O_DISTORTION)) {
        vec2 refr = vec2(0.0);
        for (int i = 0; (fxMasks.y >> i) != 0; i++) {
            if ((fxMasks.y & (1 << i)) == 0) continue;
            ShFx f = readShFx(BusSampler, i, s.now);
            if (f.kind != 0) refr += genericRefract(f, s);
        }
        ambienceRefract(BusSampler, s, refr);
        seaRefract(BusSampler, s, refr);
        fishingRefract(BusSampler, s, refr);
        storyRefract(BusSampler, s, refr);
        if (dot(refr, refr) > 0.0) color = texture(InSampler, uv + refr * s.fade).rgb;
    }

    // ------------------------------------------------ Scene blocks
    vec3 base = color;
    vec3 add = vec3(0.0);
    ambienceWorld(BusSampler, DepthSampler, s, color, add);
    seaWorld(BusSampler, s, color, add);
    fishingWorld(BusSampler, s, color, add);
    storyWorld(BusSampler, s, color, add);

    // ------------------------------------------------ Timed effects
    // Ship wake pieces overlap at their joints: keep the strongest per pixel, paint once below
    float wakeCover = 0.0;
    vec3 wakeCol = vec3(1.0);
    float latest = 1e5, prior = 1e5;
    ShFx hazard;
    vec3 previousCenter = vec3(0.0);
    bool wakeOn = sceneOpt(s, SH_O_WATER);
    // Decode only occupied rows. Avoid a per-fragment array of sixteen effect structs.
    for (int i = 0; (fxMasks.x >> i) != 0; i++) {
        if ((fxMasks.x & (1 << i)) == 0) continue;
        ShFx f = readShFx(BusSampler, i, s.now);
        if (f.kind == 0) continue;
        if (f.kind == HB_BREAKER || f.kind == HB_MAELSTROM) {
            if (!wakeOn) continue;
            if (f.age < latest) {
                if (latest < 100.0) {
                    prior = latest;
                    previousCenter = hazard.p;
                }
                hazard = f;
                latest = f.age;
            } else if (f.age < prior) {
                prior = f.age;
                previousCenter = f.p;
            }
        } else if (f.kind == SH_K_WAKE) {
            float c = wakeOn ? drawWake(f, s) : 0.0;
            if (c > wakeCover) {
                wakeCover = c;
                wakeCol = f.col;
            }
        } else if (f.kind < SH_K_FISHING_FIRST) {
            genericEffect(f, s, color, add);
        } else if (f.kind <= SH_K_FISHING_LAST) {
            fishingEffect(f, s, color, add);
        } else if (f.kind <= SH_K_AMBIENCE_LAST) {
            ambienceEffect(f, s, color, add);
        } else if (f.kind <= SH_K_SEA_LAST) {
            seaEffect(f, s, color, add);
        } else if (f.kind <= SH_K_STORY_LAST) {
            storyEffect(f, s, color, add);
        }
    }
    wakePaintCover(wakeCover, wakeCol, color);
    if (latest < 100.0) {
        if (prior < latest + 5.0 && distance(previousCenter,hazard.p) < 4.0)
            hazard.p = mix(previousCenter,hazard.p,clamp(latest/max(1.0,prior-latest),0.0,1.0));
        harborHazard(hazard,s,color);
    }

    // Reduced intensity keeps the world readable: half the added light
    float strength = (s.intensity >= 2.0 ? 1.0 : 0.6) * s.fade;
    color = mix(base, color, s.fade);
    fragColor = vec4(max(color + add * strength, 0.0), 1.0);
}
