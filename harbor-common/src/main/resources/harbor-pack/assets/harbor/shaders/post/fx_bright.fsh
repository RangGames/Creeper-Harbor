#version 330
#extension GL_ARB_separate_shader_objects : require

#include <harbor:fx_bus.glsl>
#include <harbor:fx_common.glsl>
#include <harbor:fx_shared.glsl>

// Bloom source: only what is brighter than the scene normally gets (glows, flashes, curtains),
// with a soft knee so it fades in instead of switching on. Feeds the boss page and the shared layers.
// Renders into a small fixed target (the blur passes run there too): four bilinear taps average
// the full-size scene down, so small bright points do not flicker.
uniform sampler2D InSampler;
uniform sampler2D BusSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    bool boss = busLive(BusSampler);
    bool sharedPage = shLive(BusSampler);
    if (!boss && !sharedPage) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
    float stale = min(boss ? texelFetch(BusSampler, ivec2(SL_STALE, 0), 0).r * 255.0 : 1e3,
                      sharedPage ? shStale(BusSampler) : 1e3);
    float fade = 1.0 - smoothstep(20.0, 60.0, stale);
    vec2 px = 1.0 / vec2(textureSize(InSampler, 0));
    vec3 c = (texture(InSampler, texCoord + px * vec2(-1.0, -1.0)).rgb
            + texture(InSampler, texCoord + px * vec2(1.0, -1.0)).rgb
            + texture(InSampler, texCoord + px * vec2(-1.0, 1.0)).rgb
            + texture(InSampler, texCoord + px * vec2(1.0, 1.0)).rgb) * 0.25;
    float l = max(max(c.r, c.g), c.b);
    float knee = smoothstep(0.86, 1.0, l);
    // Saturated light blooms more than white sky
    float sat = l - min(min(c.r, c.g), c.b);
    fragColor = vec4(c * knee * (0.3 + 0.45 * sat) * fade, 1.0);
}
