#version 330
#extension GL_ARB_separate_shader_objects : require

// Can't moj_import in things used during startup, when resource packs don't exist.
// This is a copy of dynamicimports.glsl
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

layout(location = 0) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = vertexColor;
    if (color.a == 0.0) {
        discard;
    }
    // Harbor: no see-through black boxes behind text (the chat lines and the chat input). Those
    // are plain fills in pure black at partial alpha; opaque black and colored fills stay.
    if (color.a < 1.0 && color.r == 0.0 && color.g == 0.0 && color.b == 0.0) {
        discard;
    }
    fragColor = color * ColorModulator;
}
