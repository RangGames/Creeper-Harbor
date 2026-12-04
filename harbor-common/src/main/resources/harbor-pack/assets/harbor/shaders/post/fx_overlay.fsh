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
#include <harbor:fx_hud.glsl>
#include <harbor:fx_boss_prompt.glsl>

// Shared screen layers (last pass): bloom when no boss page draws it, the domains' screen effects
// and impact frames (SH_K_IMPACT: a few ticks of high contrast monochrome with radial speed lines
// around the projected point, the anime "impact frame") and the HUD on top of everything.
uniform sampler2D InSampler;
uniform sampler2D BloomSampler;
uniform sampler2D DepthSampler;
uniform sampler2D BusSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec3 impactFrame(ShFx f, Scene s, float aspect, vec3 color) {
    vec3 sp = sceneProject(s, f.p);
    vec2 c = sp.z > 0.0 ? sp.xy : vec2(0.5);
    vec2 d = (s.uv - c) * vec2(aspect, 1.0);
    float r = length(d);
    float ang = atan(d.y, d.x);
    // Two flash frames, then hold, then release
    float k = f.age;
    float strength = k < 2.0 ? 1.0 : 1.0 - smoothstep(f.ticks * 0.5, f.ticks, k);
    float l = dot(color, vec3(0.299, 0.587, 0.114));
    float inv = k < 1.0 ? 1.0 : 0.0;
    vec3 mono = vec3(smoothstep(0.25, 0.75, l));
    mono = mix(mono, 1.0 - mono, inv);
    // Radial speed lines: thin wedges, denser toward the edge, flickering per tick
    float seed = floor(k);
    float lines = step(0.82, hash12(vec2(floor(ang * 90.0), seed))) * smoothstep(0.08, 0.45, r);
    vec3 tinted = mix(mono, mono * mix(vec3(1.0), f.col, 0.35), 0.6);
    vec3 outc = mix(tinted, vec3(1.0), lines * 0.9);
    return mix(color, outc, strength);
}

void main() {
    vec3 color = texture(InSampler, texCoord).rgb;
    Scene s;
    if (!sceneSetup(BusSampler, DepthSampler, texCoord, GameTime, s)) {
        fragColor = vec4(color, 1.0);
        return;
    }
    ivec2 size = textureSize(InSampler, 0);
    float aspect = float(size.x) / float(size.y);
    // The boss screen pass adds bloom while its page is live; otherwise it is ours
    // (the lite post effect, bloom off in /설정, feeds a black Bloom target)
    if (!busLive(BusSampler) && sceneOpt(s, SH_O_BLOOM)) {
        color += texture(BloomSampler, texCoord).rgb * vec3(1.0, 0.94, 0.86) * 0.75 * s.fade;
    }
    ambienceScreen(BusSampler, s, aspect, color);
    seaScreen(BusSampler, s, aspect, color);
    fishingScreen(BusSampler, s, aspect, color);
    storyScreen(BusSampler, s, aspect, color);
    if (s.intensity >= 2.0 && sceneOpt(s, SH_O_IMPACT)) {
        for (int i = 0; i < SH_FX_MAX; i++) {
            ShFx f = readShFx(BusSampler, i, s.now);
            if (f.kind == SH_K_IMPACT) color = impactFrame(f, s, aspect, color);
        }
    }
    hudScreen(BusSampler, s, aspect, color);
    bossPrompt(BusSampler, s, aspect, color);
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
