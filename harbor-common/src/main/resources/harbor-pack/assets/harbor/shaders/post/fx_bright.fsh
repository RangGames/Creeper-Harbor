#version 330
#extension GL_ARB_separate_shader_objects : require

#include <harbor:fx_bus.glsl>
#include <harbor:fx_common.glsl>

// Bloom source: only what is brighter than the scene normally gets (glows, flashes, curtains),
// with a soft knee so it fades in instead of switching on.
uniform sampler2D InSampler;
uniform sampler2D BusSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    if (!busLive(BusSampler)) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
    float stale = texelFetch(BusSampler, ivec2(SL_STALE, 0), 0).r * 255.0;
    float fade = 1.0 - smoothstep(20.0, 60.0, stale);
    vec3 c = texture(InSampler, texCoord).rgb;
    float l = max(max(c.r, c.g), c.b);
    float knee = smoothstep(0.78, 1.0, l);
    // Saturated light blooms more than white sky
    float sat = l - min(min(c.r, c.g), c.b);
    fragColor = vec4(c * knee * (0.3 + 0.45 * sat) * fade, 1.0);
}
