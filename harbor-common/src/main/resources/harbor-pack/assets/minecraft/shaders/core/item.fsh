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
    vec4 glintColor = GlintAlpha * texture(GlintSampler, texCoordGlint);// Glint color modulator?
    // Matches BlendFuntion.GLINT
    color.rgb += glintColor.rgb * glintColor.rgb;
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

    // Forge aura sprites reserve this RGB tag and store their moving silhouette in alpha.
    // Keep the same coverage in both OIT passes. Glint must not reveal the backing plane.
    if (color.a < 1.0 && all(equal(ivec3(round(color.rgb * 255.0)), ivec3(249, 253, 247)))) {
        if (color.a < 0.025) discard;
        float opacity = color.a * vertexColor.a * ColorModulator.a;
        #ifdef OIT_ALPHA_ONLY
        executeAlphaOnlyPhase(gl_FragCoord.z, opacity);
        #else
        vec3 tint = vertexColor.rgb / max(0.001, max(vertexColor.r, max(vertexColor.g, vertexColor.b)));
        vec3 radiance = mix(tint * tint, tint, smoothstep(0.2, 0.95, color.a));
        vec4 aura = vec4(radiance * ColorModulator.rgb, opacity);
        aura = apply_fog(aura, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
        #ifdef OIT_ACCUMULATE
        aura = sampleColorForAccumulation(aura);
        #endif
        fragColor = aura;
        #endif
        return;
    }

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

    #ifdef GLINT
    color.a = max(color.a, GlintAlpha);
    #endif

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
