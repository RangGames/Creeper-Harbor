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
        // The GUI shares one vertex buffer between formats, so a quad's first vertex index is not
        // always a multiple of 4 and harborCorner may be rotated around the quad. Work from the
        // full screen-space Jacobian so any rotation gives the same quad size and centre.
        mat2 jc = mat2(dFdx(harborCorner), dFdy(harborCorner));
        mat2 jp = mat2(dFdx(harborPos), dFdy(harborPos));
        if (abs(determinant(jc)) > 1e-12 && abs(determinant(jp)) > 1e-12) {
            // GUI units per unit of harborCorner along each of its axes
            mat2 toPos = jp * inverse(jc);
            vec2 size = vec2(length(toPos[0]), length(toPos[1]));
            vec2 centre = harborPos + toPos * (vec2(0.5) - harborCorner);
            if (abs(centre.x - harborGuiWidth * 0.5) <= 1.0 && min(size.x, size.y) >= 6.0) {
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
