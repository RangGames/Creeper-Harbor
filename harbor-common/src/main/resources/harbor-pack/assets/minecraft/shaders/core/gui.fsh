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
layout(location = 1) in vec2 harborCorner;
layout(location = 2) in vec2 harborPos;
layout(location = 3) flat in float harborGuiWidth;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = vertexColor;
    if (color.a == 0.0) {
        discard;
    }
    // Harbor: the dim laid behind in-game screens (inventory, chests, menus) is one gradient fill,
    // 0xC0101010 at the top to 0xD0101010 at the bottom. Dropped so the world stays clear behind
    // menus; the job selection screen is drawn over the open world.
    if (abs(color.r - 16.0 / 255.0) < 0.003
            && abs(color.g - 16.0 / 255.0) < 0.003
            && abs(color.b - 16.0 / 255.0) < 0.003
            && color.a > 0.74
            && color.a < 0.83) {
        discard;
    }
    // Harbor: the player list (tab) draws its header, list and footer as separate 0x80000000 fills
    // (black at alpha 128/255), horizontally centred. Each one gets pixel-rounded corners: the
    // corner GUI pixel and its two neighbours are left out, like the pack's window frames.
    if (color.r == 0.0 && color.g == 0.0 && color.b == 0.0
            && abs(color.a - 128.0 / 255.0) < 0.001) {
        vec2 du = vec2(dFdx(harborCorner.x), dFdy(harborCorner.y));
        vec2 dp = vec2(dFdx(harborPos.x), dFdy(harborPos.y));
        if (abs(du.x) > 1e-6 && abs(du.y) > 1e-6) {
            vec2 size = abs(dp / du);
            float left = harborPos.x - harborCorner.x * size.x;
            float centre = left + size.x * 0.5;
            if (abs(centre - harborGuiWidth * 0.5) <= 1.0 && size.x >= 12.0 && size.y >= 6.0) {
                vec2 local = harborCorner * size;
                vec2 edge = floor(min(local, size - local) + 0.001);
                if ((edge.x < 1.0 && edge.y < 2.0) || (edge.y < 1.0 && edge.x < 2.0)) {
                    discard;
                }
            }
        }
    }
    fragColor = color * ColorModulator;
}
