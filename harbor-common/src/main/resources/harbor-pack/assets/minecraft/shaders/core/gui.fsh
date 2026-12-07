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
    // Harbor: the player list (tab) background is a 0x80000000 fill (black at alpha 128/255).
    // Tinted to a soft dark brown; the alpha stays so the world still shows through.
    if (color.r == 0.0 && color.g == 0.0 && color.b == 0.0
            && abs(color.a - 128.0 / 255.0) < 0.001) {
        color.rgb = vec3(58.0, 38.0, 24.0) / 255.0;
    }
    fragColor = color * ColorModulator;
}
