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
    vec4 pos = ModelViewMat * vec4(Position, 1.0);

    // Harbor HUD: hotbar items are drawn 3 px higher (position_tex_color.vsh), so their
    // durability bar (item x + 2..15, y + 13..15) and cooldown overlay (item x..x + 16) follow.
    // Items are 16x16 at cx - 88 + 20i (offhand cx - 117, cx + 101), y = H - 19.
    // The projection spans the real screen (may end in half a GUI pixel); the game lays the HUD
    // out in whole GUI pixels, rounded up (Window.getGuiScaledWidth/Height).
    float screenW = 2.0 / ProjMat[0][0];
    float screenH = 2.0 / abs(ProjMat[1][1]);
    float guiW = ceil(screenW - 0.01);
    float guiH = ceil(screenH - 0.01);
    float cx = floor(guiW * 0.5 + 0.01);
    if (pos.y > guiH - 19.01 && pos.y < guiH - 2.99) {
        float rel = pos.x - (cx - 88.0);
        float slot = clamp(floor((rel + 2.0) / 20.0), 0.0, 8.0);
        if (abs(rel - 20.0 * slot - 8.0) <= 8.01
                || abs(pos.x - (cx - 109.0)) <= 8.01
                || abs(pos.x - (cx + 109.0)) <= 8.01) {
            pos.y -= 3.0;
        }
    }
    gl_Position = ProjMat * pos;

    vertexColor = Color;

    // Quads are 4 consecutive vertices: the index alone says which corner this is
    int k = gl_VertexIndex & 3;
    harborCorner = vec2(k == 2 || k == 3 ? 1.0 : 0.0, k == 1 || k == 2 ? 1.0 : 0.0);
    harborPos = pos.xy;
    harborGuiWidth = screenW;
}
