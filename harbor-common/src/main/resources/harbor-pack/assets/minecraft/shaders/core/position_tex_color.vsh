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

uniform sampler2D Sampler0;

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;

layout(location = 0) out vec2 texCoord0;
layout(location = 1) out vec4 vertexColor;
// Harbor: clip-space y and w, and 1 for a perspective projection (drawn in the world pass, not
// the GUI), so position_tex_color.fsh can keep world-pass quads off the shader bus strip.
layout(location = 2) out vec3 harborClip;

// Harbor HUD (docs/core.md "HUD"). The pack's HUD sprites are laid out by this shader instead of
// where the game puts them (vanilla 26.3 Hud, GUI pixels, cx = guiWidth / 2, H = guiHeight):
//
// - Health and food: every heart and drumstick sprite is an 80x14 bar picture (78x12 bar inside
//   a 1 px border whose corners hold markers rgba(215, role, corner, 253)). Each 9x9 icon quad
//   becomes its slice of the bar: icon i covers half-hearts 2i..2i+2 of 20 over the 74 px
//   inside, containers also cover the bar's end caps. Health sits at (cx - 89, H - 38), food at
//   (cx + 11, H - 38) mirrored (it empties toward the centre like vanilla). The icon's y (low
//   health shake, regeneration wave, food shake, extra rows) is ignored.
// - Experience bar: 182x5 sprites with a marker at texel (0, 0), stretched over the bottom two
//   rows of the screen, flat in the colour of texel (1, 2).
// - Hotbar and offhand slot sprites are drawn 2 px higher; hotbar items 3 px higher (with their
//   count text, text.vsh, and durability and cooldown fills, gui.vsh).

const int HB_MARK_R = 215;
const int HB_MARK_A = 253;
const int HB_HEART_EMPTY = 1;
const int HB_HEART_HALF = 3;
const int HB_FOOD_EMPTY = 4;
const int HB_FOOD_HALF = 6;
const int HB_XP_BACKGROUND = 7;
const int HB_XP_PROGRESS = 8;

ivec4 hbTexel(vec2 uv) {
    ivec2 size = textureSize(Sampler0, 0);
    ivec2 p = clamp(ivec2(floor(uv * vec2(size))), ivec2(0), size - 1);
    return ivec4(texelFetch(Sampler0, p, 0) * 255.0 + 0.5);
}

bool hbNear(float a, float b) {
    return abs(a - b) < 0.01;
}

// Columns 0..78 of the bar where half-heart n ends (74 px inside, starting at column 2)
float hbEdge(int n) {
    return 2.0 + floor(74.0 * float(n) / 20.0 + 0.5);
}

void main() {
    vec4 pos = ModelViewMat * vec4(Position, 1.0);
    vec2 uv = UV0;
    // The projection spans the real screen (may end in half a GUI pixel); the game lays the HUD
    // out in whole GUI pixels, rounded up (Window.getGuiScaledWidth/Height).
    float screenW = 2.0 / ProjMat[0][0];
    float screenH = 2.0 / abs(ProjMat[1][1]);
    float guiW = ceil(screenW - 0.01);
    float guiH = ceil(screenH - 0.01);
    float cx = floor(guiW * 0.5 + 0.01);
    vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));
    bool done = false;

    // Health and food bars: find which corner of a marked sprite this vertex is
    if (pos.y > guiH - 140.0 && pos.y < guiH - 20.0 && abs(pos.x - cx) < 100.0) {
        for (int c = 0; c < 4 && !done; c++) {
            vec2 corner = vec2(c & 1, c >> 1);
            ivec4 t = hbTexel(uv + (vec2(0.5) - corner) * texel);
            if (t.r != HB_MARK_R || t.a != HB_MARK_A || t.b != c
                    || t.g < HB_HEART_EMPTY || t.g > HB_FOOD_HALF) {
                continue;
            }
            bool food = t.g >= HB_FOOD_EMPTY;
            int kind = t.g - (food ? HB_FOOD_EMPTY : HB_HEART_EMPTY); // 0 empty, 1 full, 2 half
            float left = pos.x - corner.x * 9.0;
            int i = int(floor((food ? cx + 82.0 - left : left - (cx - 91.0)) / 8.0 + 0.5));
            i = clamp(i, 0, 9);
            float a = hbEdge(2 * i);
            float b = hbEdge(kind == 2 ? 2 * i + 1 : 2 * i + 2);
            if (kind == 0) {
                a = i == 0 ? 0.0 : a;
                b = i == 9 ? 78.0 : b;
            }
            if (food) {
                float m = a;
                a = 78.0 - b;
                b = 78.0 - m;
            }
            float col = corner.x > 0.5 ? b : a;
            float row = corner.y * 12.0;
            vec2 origin = vec2(food ? cx + 11.0 : cx - 89.0, guiH - 38.0);
            vec2 spriteMin = uv - corner * vec2(80.0, 14.0) * texel;
            pos.xy = origin + vec2(col, row);
            uv = spriteMin + (vec2(1.0) + vec2(col, row)) * texel;
            done = true;
        }
    }

    // Experience bar
    if (!done && (hbNear(pos.y, guiH - 29.0) || hbNear(pos.y, guiH - 24.0))
            && pos.x > cx - 91.01 && pos.x < cx + 92.01) {
        bool bottom = hbNear(pos.y, guiH - 24.0);
        float dx = pos.x - (cx - 91.0);
        vec2 spriteMin = uv - vec2(dx, bottom ? 5.0 : 0.0) * texel;
        ivec4 t = hbTexel(spriteMin + 0.5 * texel);
        if (t.r == HB_MARK_R && t.a == HB_MARK_A
                && (t.g == HB_XP_BACKGROUND || t.g == HB_XP_PROGRESS)) {
            float right = t.g == HB_XP_BACKGROUND ? screenW : screenW * min(dx / 182.0, 1.0);
            pos.x = dx > 0.5 ? right : 0.0;
            pos.y = bottom ? screenH : screenH - 2.0;
            uv = spriteMin + vec2(1.5, 2.5) * texel;
            done = true;
        }
    }

    if (!done) {
        bool hotbar = (hbNear(pos.x, cx - 91.0) || hbNear(pos.x, cx + 91.0))
                && (hbNear(pos.y, guiH - 22.0) || hbNear(pos.y, guiH));
        bool offhand = (hbNear(pos.x, cx - 120.0) || hbNear(pos.x, cx - 91.0)
                        || hbNear(pos.x, cx + 91.0) || hbNear(pos.x, cx + 120.0))
                && (hbNear(pos.y, guiH - 23.0) || hbNear(pos.y, guiH + 1.0));
        if (hotbar || offhand) {
            pos.y -= 2.0;
        } else {
            // Hotbar items (16x16 at cx - 88 + 20i, offhand cx - 117 and cx + 101, y H - 19),
            // also while the pick-up animation squashes them around (x + 8, y + 12) by
            // 1/g across and (g + 1)/2 down, g in 1..2: corners stay 4..8 px from the slot
            // centre across, tops at H - 25..H - 19, bottoms at H - 3..H - 1. Only corners in
            // those bands move, so other sprites near the bottom (dialog buttons) keep their
            // shape. The selection frame and offhand slot (24 px tall, H - 23..H) never move:
            // their right edge at cx - 68 + 20i sits 8 px from a slot centre.
            float rel = pos.x - (cx - 88.0);
            float slot = clamp(floor((rel + 2.0) / 20.0), 0.0, 8.0);
            float dx = min(abs(rel - 20.0 * slot - 8.0),
                    min(abs(pos.x - (cx - 109.0)), abs(pos.x - (cx + 109.0))));
            bool across = dx > 3.99 && dx < 8.01;
            bool top = pos.y > guiH - 25.01 && pos.y < guiH - 18.99
                    && !hbNear(pos.y, guiH - 23.0);
            bool bottom = pos.y > guiH - 3.01 && pos.y < guiH - 0.99;
            if (across && (top || bottom)) {
                pos.y -= 3.0;
            }
        }
    }

    gl_Position = ProjMat * vec4(pos.xyz, 1.0);

    texCoord0 = uv;
    vertexColor = Color;
    harborClip = vec3(gl_Position.yw, abs(ProjMat[3][3]) < 0.5 ? 1.0 : 0.0);
}
