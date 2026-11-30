#version 330
#extension GL_ARB_separate_shader_objects : require

#include <harbor:fx_bus.glsl>
#include <harbor:fx_shared.glsl>

// Copies this frame's bus strips (top edge of the main target, 2x2 pixels per slot) into the
// BUS_WIDTH x 2 bus target: row 0 = boss page (y = 0..1 from the top), row 1 = shared page
// (y = 2..3). A frame without a page (third person, bus not spawned yet) keeps that page's last
// good values and counts stale frames (SL_STALE in row 0, SH_STALE in row 1) so effects can fade.
// The camera export slots belong to whichever page is live: the boss and Core both send them.
uniform sampler2D InSampler;
uniform sampler2D PrevSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec3 stripAt(int slot, int row) {
    ivec2 size = textureSize(InSampler, 0);
    return texelFetch(InSampler, ivec2(slot * 2, size.y - 1 - row * 2), 0).rgb;
}

int raw(vec3 c) {
    ivec3 q = ivec3(c * 255.0 + 0.5);
    return (q.r << 16) | (q.g << 8) | q.b;
}

void main() {
    int slot = int(gl_FragCoord.x);
    int row = int(gl_FragCoord.y);
    bool boss = raw(stripAt(SL_MAGIC, 0)) == MAGIC_VALUE;
    bool sharedLive = raw(stripAt(SH_MAGIC, 1)) == SH_MAGIC_VALUE;
    vec3 prev = texelFetch(PrevSampler, ivec2(slot, row), 0).rgb;
    if (row == 0) {
        if (slot == SL_STALE) {
            fragColor = vec4(boss ? 0.0 : min(prev.r + 1.0 / 255.0, 1.0), 0.0, 0.0, 1.0);
            return;
        }
        bool isExport = slot >= EXPORT_BASE && slot < EXPORT_BASE + EXPORT_COUNT;
        bool live = isExport ? (boss || sharedLive) : boss;
        fragColor = vec4(live ? stripAt(slot, 0) : prev, 1.0);
        return;
    }
    if (slot == SH_STALE) {
        fragColor = vec4(sharedLive ? 0.0 : min(prev.r + 1.0 / 255.0, 1.0), 0.0, 0.0, 1.0);
        return;
    }
    fragColor = vec4(sharedLive ? stripAt(slot, 1) : prev, 1.0);
}
