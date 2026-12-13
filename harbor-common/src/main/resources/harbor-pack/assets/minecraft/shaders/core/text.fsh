#version 330
#extension GL_ARB_separate_shader_objects : require

#ifdef AFFECTED_BY_FOG_AND_LIGHT
#include <minecraft:fog.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#ifdef AFFECTED_BY_FOG_AND_LIGHT
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif

layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
layout(location = 4) in float harborBus;
layout(location = 5) in vec2 harborCorner;
layout(location = 6) in vec3 harborPos;
layout(location = 7) in vec2 harborClip;
layout(location = 8) flat in float harborGui;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifdef AFFECTED_BY_FOG_AND_LIGHT
    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
    #endif

    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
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
    // Harbor: no other world text may cover the bus strip (the top 4 pixel rows, 256 slots of
    // 2 px). See-through text such as a player's name tag is drawn last without a depth test: a
    // nearby player's tag reaching the top edge overwrote the bus pixels and the post effect
    // switched off and on as the camera moved. The screen height comes from the derivative of
    // the screen position (2 units over the screen).
    float hbPerPx = abs(dFdy(harborClip.x / harborClip.y));
    if (harborGui < 0.5 && hbPerPx > 0.0) {
        float fromTop = 2.0 / hbPerPx - gl_FragCoord.y;
        if (fromTop < 4.0 && gl_FragCoord.x < 512.0) {
            discard;
        }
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
    // Harbor: grayscale glyphs come from the TTF font (Pretendard). Coverage gamma 0.5 darkens
    // the anti-aliased edge pixels; fitted pixel by pixel to the Photoshop reference ("Sharp").
    float hbCov = sqrt(texture(Sampler0, texCoord0).r);
    // Coverage is alpha only: also scaling the color by it (vanilla .rrrr) darkened the edge
    // pixels, a dark fringe that showed on light backgrounds
    vec4 texColor = vec4(1.0, 1.0, 1.0, hbCov);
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
