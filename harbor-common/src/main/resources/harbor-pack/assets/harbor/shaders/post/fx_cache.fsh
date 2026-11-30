#version 330
#extension GL_ARB_separate_shader_objects : require

#include <harbor:fx_bus.glsl>

// Copies this frame's bus strip (top edge of the main target, 2x2 pixels per slot) into the
// BUS_WIDTH x 1 bus target. A frame without the strip (third person, bus not spawned yet) keeps
// the last good values and counts stale frames in SL_STALE so the effects can fade out.
uniform sampler2D InSampler;
uniform sampler2D PrevSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec3 stripAt(int slot) {
    ivec2 size = textureSize(InSampler, 0);
    return texelFetch(InSampler, ivec2(slot * 2, size.y - 1), 0).rgb;
}

void main() {
    int slot = int(gl_FragCoord.x);
    vec3 m = stripAt(SL_MAGIC);
    ivec3 q = ivec3(m * 255.0 + 0.5);
    bool live = ((q.r << 16) | (q.g << 8) | q.b) == MAGIC_VALUE;
    if (slot == SL_STALE) {
        float prev = texelFetch(PrevSampler, ivec2(SL_STALE, 0), 0).r;
        fragColor = vec4(live ? 0.0 : min(prev + 1.0 / 255.0, 1.0), 0.0, 0.0, 1.0);
        return;
    }
    fragColor = vec4(live ? stripAt(slot) : texelFetch(PrevSampler, ivec2(slot, 0), 0).rgb, 1.0);
}
