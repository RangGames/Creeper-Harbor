#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:projection.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
layout(location=0) in vec3 Position;
layout(location=1) in vec2 UV0;
layout(location=2) in vec4 Color;
layout(location=3) in ivec2 UV2;
#ifndef OIT_ALPHA_ONLY
uniform sampler2D Sampler2;
#endif
layout(location=0) out vec2 distances;
layout(location=1) out vec2 atlasUV;
layout(location=2) out vec4 tint;
layout(location=3) out vec3 star;
void main() {
    gl_Position = ProjMat * (ModelViewMat * vec4(Position, 1.0));
    distances = vec2(fog_spherical_distance(Position), fog_cylindrical_distance(Position));
    atlasUV = UV0;
    tint = Color;
    star = vec3(0.0);
    // Only the two forge colours carry a size in two reserved alpha ranges.
    ivec4 key = ivec4(round(Color * 255.0));
    bool jade = key.rgb == ivec3(117,255,202);
    bool silver = key.rgb == ivec3(204,243,255);
    bool sky = key.a >= 100 && key.a <= 150;
    if ((jade || silver) && (sky || (key.a >= 20 && key.a <= 70))) {
        if (sky) key.a -= 80;
        int corner = gl_VertexIndex & 3;
        star = vec3(corner < 2 ? 1.0 : -1.0, (corner == 0 || corner == 3) ? 1.0 : -1.0, float(key.a) * 0.01);
    }
#ifndef OIT_ALPHA_ONLY
    else {
        tint *= sample_lightmap(Sampler2, UV2);
    }
#endif
}
