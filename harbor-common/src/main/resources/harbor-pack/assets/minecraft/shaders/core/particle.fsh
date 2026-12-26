#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:oit.glsl>
uniform sampler2D Sampler0;
layout(location=0) in vec2 distances;
layout(location=1) in vec2 atlasUV;
layout(location=2) in vec4 tint;
layout(location=3) in vec3 star;
#ifndef OIT_ALPHA_ONLY
layout(location=0) out vec4 fragColor;
#endif
vec4 forgeLight() {
    // A batched quad can start at any vertex index. Map the local origin into
    // atlas space using the actual axes so every fragment reads the same frame.
    vec2 texel = atlasUV * vec2(textureSize(Sampler0,0));
    mat2 localAxes = mat2(dFdx(star.xy), dFdy(star.xy));
    mat2 atlasAxes = mat2(dFdx(texel), dFdy(texel));
    if (abs(determinant(localAxes)) < 1e-12) discard;
    vec2 center = texel - atlasAxes * (inverse(localAxes) * star.xy);
    ivec2 at = ivec2(round(center)) - ivec2(0,1);
    if (any(lessThan(at, ivec2(0))) || any(greaterThanEqual(at, textureSize(Sampler0,0)))) discard;
    vec4 frame = texelFetch(Sampler0, at, 0);
    int shade = int(round(frame.r * frame.a * 255.0));
    // Show only the first three frames, before the spell particle floats up.
    float pulse = shade == 255 ? 0.60 : (shade == 225 ? 1.0 : (shade == 230 ? 0.44 : 0.0));
    if (pulse == 0.0) discard;
    vec2 p = abs(star.xy) * (4.0 / (star.z * (0.80 + 0.48 * pulse)));
    float r2 = dot(p,p);
    float glow = 0.28 * exp(-r2 / 5.5) + 0.75 * exp(-r2 / 0.85);
    float rays = (1.0 - smoothstep(0.12,0.52,min(p.x,p.y))) * max(0.0,1.0-max(p.x,p.y)/3.4);
    float opacity = min(1.0,(glow+rays)*pulse*(star.z > 0.53 ? 0.90 : 0.64));
    // The sky pass replaces only empty depth. Keep the faint footprint on
    // the four rays so it cannot expose a round patch of the original sky.
    if (tint.a > 0.33) {
        float across = min(p.x,p.y);
        float along = max(p.x,p.y);
        float contour = across * (1.0 + 1.35 * along);
        opacity *= 1.0 - smoothstep(0.40, 1.12, contour);
        opacity *= 1.0 - smoothstep(2.55, 3.40, along);
    }
    vec3 edge = tint.r < 0.6 ? vec3(0.18,0.94,0.61) : vec3(0.46,0.74,1.0);
    return vec4(mix(edge,mix(tint.rgb,vec3(1.0),0.52),pulse), opacity);
}
void main() {
    vec4 pixel;
    if (star.z > 0.0) {
        pixel = forgeLight();
        if (pixel.a < 0.015) discard;
    } else {
        pixel = texture(Sampler0,atlasUV) * tint * ColorModulator;
        if (pixel.a < 0.1) discard;
    }
#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z,pixel.a);
#else
    pixel = apply_fog(pixel,distances.x,distances.y,FogEnvironmentalStart,FogEnvironmentalEnd,FogRenderDistanceStart,FogRenderDistanceEnd,FogColor);
#ifdef OIT_ACCUMULATE
    pixel = sampleColorForAccumulation(pixel);
#endif
    fragColor = pixel;
#endif
}
