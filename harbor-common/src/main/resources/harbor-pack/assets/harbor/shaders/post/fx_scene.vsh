#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <harbor:fx_bus.glsl>
#include <harbor:fx_shared.glsl>

// Vertex shader of the shared layers (fx_layers, fx_overlay): everything that is the same for the
// whole screen is decoded once here instead of per pixel (camera matrices from the bus export,
// their inverse, the page origin, fade and header). The view ray is interpolated as homogeneous
// points (linear in screen space), so the fragment shader needs no matrix work for it. Same
// screen triangle as minecraft:core/screentriangle.
uniform sampler2D BusSampler;

layout(location = 0) out vec2 texCoord;
layout(location = 1) flat out mat4 fxInvVP;
// xyz = camera position relative to the page origin, w = 1 when the page and camera are valid
layout(location = 5) flat out vec4 fxCam;
// x = fade, y = intensity, z = flags, w = water surface height
layout(location = 6) flat out vec4 fxMisc;
// xyz = viewer eye, w = graphics options (SH_O_* bits, /설정; exact as a float)
layout(location = 7) flat out vec4 fxEye;
layout(location = 8) out vec4 fxNearH;
layout(location = 9) out vec4 fxMidH;
// View-projection taking positions relative to the page origin (for projecting effect centers)
layout(location = 10) flat out mat4 fxVP;

// Bit i identifies row i. The same masks apply to every pixel of this triangle.
// x = world, y = refraction, z = impact, w = story candidates.
layout(location = 14) flat out ivec4 fxMasks;

void main() {
    fxMasks = ivec4(0);
    vec2 uv = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
    texCoord = uv;
    vec2 ndc = uv * 2.0 - 1.0;

    fxInvVP = mat4(1.0);
    fxVP = mat4(1.0);
    fxCam = vec4(0.0);
    fxMisc = vec4(0.0);
    fxEye = vec4(0.0, 0.0, 0.0, float(SH_O_ALL));
    fxNearH = vec4(ndc, 1.0, 1.0);
    fxMidH = vec4(ndc, 0.5, 1.0);
    if (!shLive(BusSampler)) return;
    fxEye.w = float(shU(BusSampler, SH_OPTIONS));
    float fade = 1.0 - smoothstep(20.0, 60.0, shStale(BusSampler));
    mat4 vp = busVP(BusSampler);
    if (fade <= 0.0 || abs(determinant(vp)) < 1e-12) return;
    mat4 inv = inverse(vp);
    ivec3 origin = shOrigin(BusSampler);
    vec3 camRel = vec3(busCamBlock(BusSampler) - origin) - busCamOffset(BusSampler);
    // The camera and shared page arrive in separate strips. Ignore a torn frame or
    // a stale origin after a teleport instead of painting the scene from a distant camera.
    vec3 eye = shPos3(BusSampler, SH_EYE_X);
    if (distance(camRel, eye) > 32.0) return;
    // Check the entire viewport uniformly so all triangle vertices agree.
    float span = abs(inv[0].w) + abs(inv[1].w);
    if (!(inv[2].w + inv[3].w > span && 0.5 * inv[2].w + inv[3].w > span)) return;
    int flags = shU(BusSampler, SH_FLAGS);
    fxInvVP = inv;
    fxCam = vec4(camRel, 1.0);
    fxMisc = vec4(fade, float(flags & SH_F_INTENSITY_MASK), float(flags), shPos(BusSampler, SH_WATER_Y));
    fxEye.xyz = eye;
    fxNearH = inv * vec4(ndc, 1.0, 1.0);
    fxMidH = inv * vec4(ndc, 0.5, 1.0);
    fxVP = vp * mat4(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -camRel.x, -camRel.y, -camRel.z, 1.0);
    for (int i = 0; i < SH_FX_MAX; ++i) {
        int b = SH_FX_BASE + i * SH_FX_STRIDE;
        int k = shU(BusSampler, b + SH_FX_KIND) & 255;
        if (k == 0) continue;
        int bit = 1 << i;
        if (k >= SH_K_STORY_FIRST && k <= SH_K_STORY_LAST) fxMasks.w |= bit;
        if (k == SH_K_IMPACT) {
            fxMasks.z |= bit;
        } else {
            fxMasks.x |= bit;
            if (k == SH_K_RIPPLE || k == SH_K_SHOCK || k == SH_K_CAST_SKIN) fxMasks.y |= bit;
        }
    }
}
