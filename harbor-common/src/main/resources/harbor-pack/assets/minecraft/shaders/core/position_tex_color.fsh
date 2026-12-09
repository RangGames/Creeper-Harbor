#version 330
#extension GL_ARB_separate_shader_objects : require

// Vanilla 26.3 core/position_tex_color.fsh (GUI textured blits) plus:
// - the tab list: the blank filler slots use a skin whose face is exactly RGB(13, 37, 251), and
//   texels of that colour are not drawn, so those heads are invisible
// - the HUD sprite markers rgba(215, role, corner, 253) read by position_tex_color.vsh are never
//   drawn

// Can't moj_import in things used during startup, when resource packs don't exist.
// This is a copy of dynamicimports.glsl
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

const vec3 HIDDEN_MARKER = vec3(13.0, 37.0, 251.0) / 255.0;

void main() {
    vec4 texel = texture(Sampler0, texCoord0);
    if (texel.a > 0.99 && all(lessThan(abs(texel.rgb - HIDDEN_MARKER), vec3(0.5 / 255.0)))) {
        discard;
    }
    ivec4 hb = ivec4(texel * 255.0 + 0.5);
    if (hb.r == 215 && hb.a == 253) {
        discard;
    }
    vec4 color = texel * vertexColor;
    if (color.a == 0.0) {
        discard;
    }
    fragColor = color * ColorModulator;
}
