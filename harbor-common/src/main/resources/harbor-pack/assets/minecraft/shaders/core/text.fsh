#version 330
#extension GL_ARB_separate_shader_objects : require

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif

layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
layout(location = 4) in float harborBus;
layout(location = 5) in vec2 harborCorner;
layout(location = 6) in vec3 harborPos;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif

    #if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)

    #ifdef OIT_ACCUMULATE
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif

    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
    #endif

    return color;
}

void main() {
    // Harbor boss shader bus square: the exact color, untouched by texture, tint, fog or OIT
    if (harborBus > 0.5) {
#ifndef OIT_ALPHA_ONLY
        fragColor = vec4(vertexColor.rgb, 1.0);
#endif
        return;
    }
    // Harbor: name tag backgrounds are black at alpha 63/255 (25% text background opacity),
    // 10 font pixels tall at 0.025 blocks per pixel. Their corner pixels are left out so the tag
    // looks rounded (one pixel: the tag is under 12 pixels tall). Text display backgrounds
    // default to alpha 64 and are left alone.
    if (vertexColor.rgb == vec3(0.0) && int(vertexColor.a * 255.0 + 0.5) == 63) {
        mat2 jc = mat2(dFdx(harborCorner), dFdy(harborCorner));
        if (abs(determinant(jc)) > 1e-12) {
            // Blocks per unit of harborCorner along each of its axes
            mat2x3 toPos = mat2x3(dFdx(harborPos), dFdy(harborPos)) * inverse(jc);
            vec2 size = vec2(length(toPos[0]), length(toPos[1])) / 0.025;
            if (abs(min(size.x, size.y) - 10.0) < 0.5 || abs(max(size.x, size.y) - 10.0) < 0.5) {
                vec2 local = harborCorner * size;
                vec2 edge = floor(min(local, size - local) + 0.001);
                if (edge.x < 1.0 && edge.y < 1.0) {
                    discard;
                }
            }
        }
    }
    #ifdef IS_GRAYSCALE
    vec4 texColor = texture(Sampler0, texCoord0).rrrr;
    #else
    vec4 texColor = texture(Sampler0, texCoord0);
    #endif

    vec4 color = texColor * vertexColor * ColorModulator;

    if (color.a < 0.1) {
        discard;
    }

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
