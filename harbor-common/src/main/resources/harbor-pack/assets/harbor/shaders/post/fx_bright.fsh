#version 330
#extension GL_ARB_separate_shader_objects : require

#include <harbor:fx_bus.glsl>
#include <harbor:fx_common.glsl>
#include <harbor:fx_shared.glsl>

// Bloom source: only what is brighter than the scene normally gets (glows, flashes, curtains),
// with a soft knee so it fades in instead of switching on. Feeds the boss page and the shared layers.
uniform sampler2D InSampler;
uniform sampler2D BusSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec3 highlight(vec3 c) {
    float l = max(max(c.r, c.g), c.b);
    float knee = smoothstep(0.78, 1.0, l);
    // Saturated light blooms more than white sky
    float sat = l - min(min(c.r, c.g), c.b);
    return c * knee * (0.3 + 0.45 * sat);
}

void main() {
    ivec2 size = textureSize(InSampler, 0);
    ivec2 p = ivec2(gl_FragCoord.xy) * 2;
    if (any(greaterThanEqual(p, size))) {
        fragColor = vec4(0.0);
        return;
    }
    bool boss = busLive(BusSampler);
    bool sharedPage = shLive(BusSampler);
    if (!boss && !sharedPage) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
    float stale = min(boss ? texelFetch(BusSampler, ivec2(SL_STALE, 0), 0).r * 255.0 : 1e3,
                      sharedPage ? shStale(BusSampler) : 1e3);
    float fade = 1.0 - smoothstep(20.0, 60.0, stale);
    // Apply the knee before averaging so a one-pixel spark still blooms.
    ivec2 q = min(p + 1, size - 1);
    vec3 c = highlight(texelFetch(InSampler, p, 0).rgb)
           + highlight(texelFetch(InSampler, ivec2(q.x, p.y), 0).rgb)
           + highlight(texelFetch(InSampler, ivec2(p.x, q.y), 0).rgb)
           + highlight(texelFetch(InSampler, q, 0).rgb);
    fragColor = vec4(c * (0.25 * fade), 1.0);
}
