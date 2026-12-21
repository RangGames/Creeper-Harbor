#version 330
#extension GL_ARB_separate_shader_objects : require

#ifdef GLINT
#include <minecraft:globals.glsl>
#endif
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#ifdef GLINT
uniform sampler2D GlintSampler;
#endif

#ifndef OIT_ALPHA_ONLY
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif
layout(location = 2) in vec4 vertexColor;
#ifndef OIT_ALPHA_ONLY
layout(location = 3) in vec4 lightMapColor;
layout(location = 4) in vec4 overlayColor;
#endif
layout(location = 5) in vec2 texCoord0;
#ifdef GLINT
layout(location = 6) in vec2 texCoordGlint;
#endif

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

#ifndef OIT_ALPHA_ONLY
vec4 calculateFinalColor(vec4 color) {
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    color *= lightMapColor;

    #ifdef GLINT
    // A glint is reflected light. It must not turn a cutout or a translucent layer solid.
    vec3 glint = texture(GlintSampler, texCoordGlint).rgb * clamp(GlintAlpha, 0.0, 1.0);
    vec3 shine = min(glint * glint, vec3(0.28));
    color.rgb += shine * max(vec3(0.0), vec3(1.0) - color.rgb);
    #endif

    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);

    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif

    return color;
}
#endif

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    #ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
    #endif

    // Harbor: recognize paired underwater alpha texels in both translucency passes.
    if (color.a > 0.0 && color.a < 0.27 && gl_FragCoord.w > 1.0) {
        ivec2 size = textureSize(Sampler0, 0);
        ivec2 pixel = clamp(ivec2(texCoord0 * vec2(size)), ivec2(0), size - 1);
        int a = int(round(texelFetch(Sampler0, pixel, 0).a * 255.0));
        if (a == 62 || a == 66) {
            pixel.x = clamp(pixel.x + (a == 62 ? 1 : -1), 0, size.x - 1);
            int b = int(round(texelFetch(Sampler0, pixel, 0).a * 255.0));
            if (a + b == 128) {
                color.a *= mix(0.2, 1.0, smoothstep(0.35, 1.0, 1.0 / gl_FragCoord.w));
            }
        }
    }

    color *= vertexColor * ColorModulator;

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
