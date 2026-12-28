#version 330
#extension GL_ARB_separate_shader_objects : require

#ifdef AFFECTED_BY_FOG_AND_LIGHT
#include <minecraft:fog.glsl>
#endif

#include <minecraft:globals.glsl>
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
layout(location = 9) flat in float harborHud;
layout(location = 10) in vec3 harborFace;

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

#ifdef IS_GRAYSCALE
/**
 * Harbor: coverage of a TTF glyph (Pretendard) at this fragment. The font is rasterized at a high
 * oversample so titles (4x) and subtitles (2x) stay sharp; when one screen pixel spans two or more
 * texels (chat text), the texels under it are averaged (area coverage, like the font rasterizer at
 * screen size), weighted by how much of each texel the pixel's footprint covers; up close the
 * texels are blended bilinearly. The box is kept inside the glyph's own quad so atlas neighbours never bleed in;
 * the quad's texel bounds come from the derivatives of texCoord0 against harborCorner.
 */
float hbGlyphCoverage() {
    vec2 ts = vec2(textureSize(Sampler0, 0));
    vec2 t = texCoord0 * ts;
    vec2 dx = dFdx(t);
    vec2 dy = dFdy(t);
    float dens = max(length(dx), length(dy));
    ivec2 lo = ivec2(0);
    ivec2 hi = ivec2(ts) - 1;
    mat2 jc = mat2(dFdx(harborCorner), dFdy(harborCorner));
    if (abs(determinant(jc)) > 1e-12) {
        mat2 a = mat2(dx, dy) * inverse(jc);
        vec2 o = t - a * harborCorner;
        vec2 mn = min(min(o, o + a[0]), min(o + a[1], o + a[0] + a[1]));
        vec2 mx = max(max(o, o + a[0]), max(o + a[1], o + a[0] + a[1]));
        lo = max(lo, ivec2(floor(mn + 0.5)));
        hi = min(hi, ivec2(floor(mx - 0.5)));
    }
    if (dens < 1.5) {
        // Magnified (a name tag up close): the atlas is sampled nearest, which drew the edges as
        // stairs of whole texels. Bilinear coverage from the 4 texels around (inside the quad),
        // its edge then steepened to about one screen pixel when a texel spans several.
        vec2 f = t - 0.5;
        ivec2 b0 = ivec2(floor(f));
        vec2 w = f - vec2(b0);
        float c[4];
        for (int k = 0; k < 4; k++) {
            ivec2 p = b0 + ivec2(k & 1, k >> 1);
            bool inQuad = all(greaterThanEqual(p, lo)) && all(lessThanEqual(p, hi));
            c[k] = inQuad ? texelFetch(Sampler0, p, 0).r : 0.0;
        }
        float cov = mix(mix(c[0], c[1], w.x), mix(c[2], c[3], w.x), w.y);
        return clamp(0.5 + (cov - 0.5) / clamp(dens, 0.25, 1.0), 0.0, 1.0);
    }
    // Minified: a box of the pixel's footprint (dens texels) centred on the pixel, each texel
    // weighted by how much of it the box covers. A box of whole texels snapped to the grid jumped
    // a texel at a time across the screen, ragged edges on scaled down text (name tag titles).
    float r = min(dens, 4.0) * 0.5;
    vec2 a0 = t - r;
    vec2 a1 = t + r;
    ivec2 b = ivec2(floor(a0));
    float sum = 0.0;
    float wsum = 0.0;
    // A smaller footprint cannot reach all 25 texels. Preserve the original weights.
    ivec2 taps = min(ivec2(ceil(a1)) - b, ivec2(5));
    for (int j = 0; j < taps.y; j++) {
        for (int i = 0; i < taps.x; i++) {
            ivec2 p = b + ivec2(i, j);
            vec2 ov = max(min(a1, vec2(p) + 1.0) - max(a0, vec2(p)), 0.0);
            float wt = ov.x * ov.y;
            if (wt > 0.0) {
                wsum += wt;
                if (all(greaterThanEqual(p, lo)) && all(lessThanEqual(p, hi))) {
                    sum += texelFetch(Sampler0, p, 0).r * wt;
                }
            }
        }
    }
    return wsum > 0.0 ? sum / wsum : 0.0;
}
#endif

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
        float stripWidth = ScreenSize.x < 512.0 ? 256.0 : 512.0;
        if (ScreenSize.x >= 256.0 && ScreenSize.y >= 5.0 && fromTop < 4.0 && gl_FragCoord.x < stripWidth) {
            discard;
        }
    }
    // Harbor: name tag backgrounds are black at alpha 63/255 (25% text background opacity),
    // 10 font pixels tall at 0.025 blocks per pixel (6 for a name tag title, its display at 0.6).
    // Their corner pixels (0.025 blocks) are left out so the tag looks rounded. Text displays
    // with their own background color are left alone.
    if (vertexColor.rgb == vec3(0.0) && int(vertexColor.a * 255.0 + 0.5) == 63) {
        mat2 jc = mat2(dFdx(harborCorner), dFdy(harborCorner));
        if (abs(determinant(jc)) > 1e-12) {
            // Blocks per unit of harborCorner along each of its axes
            mat2x3 toPos = mat2x3(dFdx(harborPos), dFdy(harborPos)) * inverse(jc);
            vec2 size = vec2(length(toPos[0]), length(toPos[1])) / 0.025;
            float hbShort = min(size.x, size.y);
            if (hbShort > 5.5 && hbShort < 10.5) {
                vec2 local = harborCorner * size;
                vec2 edge = floor(min(local, size - local) + 0.001);
                if (edge.x < 1.0 && edge.y < 1.0) {
                    discard;
                }
            }
        }
    }
    // Harbor status HUD face: the corner pixel of each corner is left out (rounded square)
    if (harborFace.z > 0.5) {
        vec2 edge = floor(min(harborFace.xy, 24.0 - harborFace.xy));
        if (edge.x < 1.0 && edge.y < 1.0) {
            discard;
        }
    }
    #ifdef IS_GRAYSCALE
    // Harbor: grayscale glyphs come from the TTF font (Pretendard). Coverage gamma 0.5 darkens
    // the anti-aliased edge pixels; fitted pixel by pixel to the Photoshop reference ("Sharp").
    float hbCov = sqrt(hbGlyphCoverage());
    // Coverage is alpha only: also scaling the color by it (vanilla .rrrr) darkened the edge
    // pixels, a dark fringe that showed on light backgrounds
    vec4 texColor = vec4(1.0, 1.0, 1.0, hbCov);
    #else
    vec2 sampleUV = texCoord0;
    if (harborHud < -0.5) {
        // Fit only the canopy and title plate. Preserve the slot artwork pixel for pixel.
        float y = harborFace.x;
        float cut = clamp(harborFace.y, 0.0, 23.0);
        float split = 22.0 + floor(cut * 0.40 + 0.5);
        float stepY = dFdy(texCoord0.y) / dFdy(y);
        if (y < cut) discard;
        if (y < 46.0) {
            float source = y < split ? (y - cut) * 22.0 / (split - cut)
                               : 22.0 + (y - split) * 24.0 / (46.0 - split);
            sampleUV.y += (source - y) * stepY;
        }
    }
    vec4 texColor = texture(Sampler0, sampleUV);
    // Sweep across bright brass and sea-glass accents, keeping dark slot wells steady.
    if (harborGui >= 2.0) {
        float phase = harborGui - 2.0;
        float sweep = fract(dot(harborPos.xy, vec2(0.0032, 0.0013)) - phase + 0.5);
        float beam = 1.0 - smoothstep(0.0, 0.065, abs(sweep - 0.5));
        float light = smoothstep(0.28, 0.82, max(texColor.r, texColor.g));
        vec3 accent = mix(vec3(0.34, 0.86, 1.0), vec3(1.0, 0.81, 0.42), step(texColor.b, texColor.r));
        texColor.rgb += (1.0 - texColor.rgb) * accent * (0.38 * beam * light);
    }
    // The shared 14x14 air glyph is solid at its centre. Punch out only the
    // harvest icon's middle 2x2 texels, independent of atlas placement and scale.
    if (harborHud > 1.5) {
        if (all(lessThan(abs(harborCorner - vec2(0.5)), vec2(1.0 / 14.0)))) discard;
        if (texColor.b - texColor.r > 0.25) texColor.rgb = vec3(0.66, 0.91, 0.32);
    }
    #endif

    vec4 color = texColor * vertexColor * ColorModulator;
    if (harborFace.z < -0.5) color.rgb = vec3(1.0, 0.80, 0.42);
    // Harbor: name tag backgrounds at about 45% black. They write depth (not see-through, see
    // NameTagManager), so the post effect keeps the vanilla sky behind them instead of its painted
    // one; the vanilla sky is paler, and at 25% the tag came out lighter than the sky around it.
    if (harborGui < 0.5 && vertexColor.rgb == vec3(0.0) && int(vertexColor.a * 255.0 + 0.5) == 63) {
        color.a = 0.45 * ColorModulator.a;
    }

    // The status HUD's backgrounds fade out to the right and the whole HUD fades in and out:
    // keep its faint pixels (vanilla drops everything under 0.1)
    if (color.a < (harborHud > 0.5 ? 0.002 : 0.1)) {
        discard;
    }

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
