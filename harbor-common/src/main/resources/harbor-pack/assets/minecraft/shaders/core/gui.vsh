#version 330
#extension GL_ARB_separate_shader_objects : require

// Can't moj_import in things used during startup, when resource packs don't exist.
// This is a copy of dynamicimports.glsl and projection.glsl
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};
layout(std140) uniform Projection {
    mat4 ProjMat;
};

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vertexColor;
// Harbor: where the fragment sits in its quad (0..1 per axis), its GUI position and the GUI width,
// so gui.fsh can round the corners of the player list (tab) background.
layout(location = 1) out vec2 harborCorner;
layout(location = 2) out vec2 harborPos;
layout(location = 3) flat out float harborGuiWidth;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vertexColor = Color;

    // Quads are 4 consecutive vertices: the index alone says which corner this is
    int k = gl_VertexIndex & 3;
    harborCorner = vec2(k == 2 || k == 3 ? 1.0 : 0.0, k == 1 || k == 2 ? 1.0 : 0.0);
    harborPos = (ModelViewMat * vec4(Position, 1.0)).xy;
    harborGuiWidth = 2.0 / ProjMat[0][0];
}
