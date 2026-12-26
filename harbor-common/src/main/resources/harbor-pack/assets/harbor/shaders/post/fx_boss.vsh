#version 330
#extension GL_ARB_separate_shader_objects : require

#include <harbor:fx_bus.glsl>
#include <harbor:fx_shared.glsl>
#include <harbor:fx_common.glsl>

// Camera exports, boss position and occupied rows are uniform across the screen.
// Both boss passes use this triangle. Unused outputs of each pass can be stripped.
uniform sampler2D BusSampler;
layout(location = 0) out vec2 texCoord;
layout(location = 1) flat out mat4 invVP;
layout(location = 5) flat out vec3 camRel;
layout(location = 6) flat out vec4 bossClip;
layout(location = 7) flat out ivec3 bossState; // flags, graphics options, effect row mask
layout(location = 8) flat out float bossFade;
layout(location = 9) flat out vec3 bossPosition;

void main() {
    texCoord = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    gl_Position = vec4(texCoord * 2.0 - 1.0, 0.0, 1.0);
    invVP = mat4(1.0);
    camRel = vec3(0.0);
    bossClip = vec4(0.0);
    bossPosition = vec3(0.0);
    bossState = ivec3(0);
    bossFade = 0.0;
    if (!busLive(BusSampler)) return;
    mat4 vp = busVP(BusSampler);
    if (abs(determinant(vp)) < 1e-12) return;
    invVP = inverse(vp);
    camRel = vec3(busCamBlock(BusSampler) - busOrigin(BusSampler)) - busCamOffset(BusSampler);
    bossPosition = vec3(busPos(BusSampler, SL_BOSS_X), busPos(BusSampler, SL_BOSS_Y), busPos(BusSampler, SL_BOSS_Z));
    bossClip = vp * vec4(bossPosition - camRel, 1.0);
    bossState.x = busU(BusSampler, SL_FLAGS);
    bossState.y = shOptions(BusSampler);
    for (int i = 0; i < FX_MAX; ++i) {
        if ((busU(BusSampler, FX_BASE + i * FX_STRIDE + FX_KIND) & 255) != 0) bossState.z |= 1 << i;
    }
    float stale = texelFetch(BusSampler, ivec2(SL_STALE, 0), 0).r * 255.0;
    bossFade = 1.0 - smoothstep(20.0, 60.0, stale);
}
