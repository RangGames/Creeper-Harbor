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
layout(location = 2) in vec3 harborClip;
layout(location = 3) in vec3 harborFace;
layout(location = 4) in float harborReconfig;

layout(location = 0) out vec4 fragColor;

const vec3 HIDDEN_MARKER = vec3(13.0, 37.0, 251.0) / 255.0;

void main() {
    // Harbor: nothing drawn in the world pass may cover the shader bus strip (the top 4 pixel
    // rows, 256 slots of 2 px, see text.vsh). The underwater screen overlay is a full-screen
    // translucent quad drawn with this shader before the post effect: it tinted the bus pixels,
    // the page no longer read as live and every shader effect went off while the camera was
    // under water. GUI draws (orthographic) come after the post effect and are left alone. The
    // screen height comes from the derivative of the screen position (2 units over the screen).
    if (harborClip.z > 0.5) {
        float hbPerPx = abs(dFdy(harborClip.x / harborClip.y));
        if (hbPerPx > 0.0) {
            float fromTop = 2.0 / hbPerPx - gl_FragCoord.y;
            if (fromTop < 4.0 && gl_FragCoord.x < 512.0) {
                discard;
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
    vec4 texel = texture(Sampler0, texCoord0);
    if (texel.a > 0.99 && all(lessThan(abs(texel.rgb - HIDDEN_MARKER), vec3(0.5 / 255.0)))) {
        discard;
    }
    ivec4 hb = ivec4(texel * 255.0 + 0.5);
    // The reconfigure screen's disconnect button (position_tex_color.vsh): the pack's disabled
    // button sprite is drawn at alpha 254 to tell it apart; on that spot it is not drawn, so a
    // server switch shows only the curtain blue.
    if (hb.a == 254 && harborReconfig > 0.999) {
        discard;
    }
    if (hb.r == 215 && hb.a == 253) {
        discard;
    }
    vec4 color = texel * vertexColor;
    if (color.a == 0.0) {
        discard;
    }
    fragColor = color * ColorModulator;
}
