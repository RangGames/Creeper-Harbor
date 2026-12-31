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
// Harbor: the status HUD face's position inside its 24x24 square (z = 1 on the face), so
// position_tex_color.fsh can round its corners. Player head text objects are GUI textured quads.
layout(location = 3) out vec3 harborFace;
// Harbor: 1 when the vertex lies on the reconfigure screen's disconnect button (hbReconfigButton);
// 1 across a whole quad only when all four corners do.
layout(location = 4) out float harborReconfig;

// Harbor HUD (docs/core.md "HUD"). The pack's HUD sprites are laid out by this shader instead of
// where the game puts them (vanilla 26.3 Hud, GUI pixels, cx = guiWidth / 2, H = guiHeight):
//
// - Health and food: every heart and drumstick sprite is an 80x14 bar picture (78x12 bar inside
//   a 1 px border whose corners hold markers rgba(215, role, corner, 253)). Each 9x9 icon quad
//   becomes its slice of an 88x12 bar: icon i covers half-hearts 2i..2i+2 of 20 over the 84 px
//   inside, containers also cover the bar's end caps. Health sits at (cx - 89, H - 38), food at
//   (cx + 1, H - 38) mirrored (it empties toward the centre like vanilla). The icon's y (low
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
const float HB_BAR_WIDTH = 88.0;
const float HB_BAR_TEXTURE_WIDTH = 78.0;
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

// Round each half-heart boundary once, leaving a 2 px cap on each side.
float hbEdge(int n) {
    return 2.0 + floor((HB_BAR_WIDTH - 4.0) * float(n) / 20.0 + 0.5);
}

// Harbor status HUD (Harbor-Social StatusHud): the top left panel (face, title, name) and up to
// three join notices. They are one boss bar title of zero width, so it starts at cx; every part
// sits in a lane of 256 GUI pixels starting at cx + 4096 + 256 * lane, where
// lane = element + 16 * (alpha + 16 * dy): element 0/1 panel strips, 2 face, 3 title, 4 name,
// 5..7 notice background top strip (slot 0..2), 8..10 bottom strip, 11..13 notice text; alpha
// 0..15 fades the part; dy (GUI px) lowers a notice while it slides up. Glyph y is taken from its
// boss bar line (y = 3 + 19n, every part is under 17 px tall). Lane positions stay below 2^21, so
// the half pixel glyph positions are exact in float. Returns false for anything else.
bool hbStatus(vec2 p, float cx, float guiH, out vec2 dest, out float alpha, out vec3 face) {
    dest = p;
    alpha = 1.0;
    face = vec3(0.0);
    float rx = p.x - cx - 4096.0;
    if (rx < -4.0 || p.y > guiH * 0.34 + 20.0) return false;
    float laneF = floor((rx + 4.0) / 256.0);
    int lane = int(laneF);
    int e = lane % 16;
    int a = (lane / 16) % 16;
    int dy = lane / 256;
    if (dy > 25) return false;
    vec2 q = vec2(rx - laneF * 256.0, mod(p.y - 1.0, 19.0) - 2.0);
    // Reserve room for the centered 182 px boss strip when the two areas intersect.
    // The status bar follows the game bars. All glyph vertices of a row decode to one index.
    float statusWidth = ceil(2.0 / ProjMat[0][0] - 0.01);
    float row = max(0.0, floor((p.y - 1.0) / 19.0));
    float drop = statusWidth < 600.0 ? max(0.0, 19.0 * row - 5.0) : 0.0;
    // Wallet starts just beyond the profile. Quest rows share the same half-scale artwork.
    // The spare two lanes encode a vertical offset instead of notice opacity and slide.
    // Codes 32..88 are the independent right-hand clock rows. Keep the
    // existing wallet, notice and quest lanes untouched.
    if (e == 14 && lane / 16 >= 32) {
        int clockCode = lane / 16 - 32;
        int chart = clockCode / 16;
        int part = clockCode % 16;
        float w = ceil(2.0 / ProjMat[0][0] - 0.01);
        float fraction = chart == 1 ? 0.16 : (chart == 3 ? 0.27 : 0.21);
        float gap = chart == 0 ? 0.0 : ceil(min(w * fraction, guiH * 0.46) * 1.16 + guiH * 0.018);
        float base = 7.0 + max(drop, gap) + float(part / 3) * 25.0;
        float y = part % 3 == 0 ? 0.0 : (part % 3 == 1 ? 10.0 : 5.5);
        dest = vec2(w - 110.0, base + y) + q;
        return true;
    }
    if (e == 14) {
        dest = vec2(112.0, 7.0 + drop + float(lane / 16)) + q;
        return true;
    }
    if (e == 15 || (e == 3 && dy > 0)) {
        int code = lane / 16;
        // Title codes >= 16 encode one (42 px) or two (82 px) cards. Three keep the legacy lane.
        int compact = max(0, code - 16);
        int inner = compact % 124;
        int group = e == 15 ? code / 132 : compact / 124;
        float y = e == 15 ? float(code % 132) : float(inner >= 42 ? inner - 42 : inner);
        float height = e == 15 || statusWidth >= 600.0 ? 132.0 : (inner >= 42 ? 82.0 : 42.0);
        // Journal places only background strips in the second half of the lane.
        // Match the profile and notice fill (128/255) from the atlas fill (179/255).
        if (q.x >= 124.0) {
            q.x -= 128.0;
            alpha = 128.0 / 179.0;
        }
        // Leave room for the pass plus three notices, including a departing row.
        float minTop = drop + 98.0 + 25.0 * float(group);
        float scale = clamp((guiH - 30.0 - minTop) / height, 0.0, 1.0);
        float top = max(minTop, floor(guiH * 0.5) - 66.0);
        dest = vec2(7.5, top) + vec2(q.x, y + q.y) * scale;
        return true;
    }
    if (e == 0 || e == 1) {
        // A 103 px-wide bitmap has a pen advance of 104. Do not change the advance.
        float extra = float(max(0, dy - 5));
        q.x *= (103.0 + extra) / 103.0;
        dest = vec2(7.0, e == 0 ? 7.0 : 23.0) + q;
    } else if (e == 2) {
        // The player head glyph (face and hat quads, about 8 px) becomes 24x24 at (10, 10)
        vec2 c = vec2(q.x > 4.0 ? 1.0 : 0.0, q.y > 3.5 ? 1.0 : 0.0);
        dest = vec2(10.0) + c * 24.0;
        face = vec3(c * 24.0, 1.0);
    } else if (e == 3) {
        dest = vec2(39.0, 12.0) + q;
    } else if (e == 4) {
        // The same factor is applied to all vertices of all letters. Center on the old baseline.
        float s = 1.3 - float(dy) / 40.0;
        dest = vec2(39.0, 22.0 + floor(9.0 * (1.3 - s) + 0.5) * 0.5) + q * s;
    } else {
        int k = e - 5;
        float top = 47.5 + 25.0 * float(k % 3) + float(dy);
        int part = k / 3;
        dest = part == 0 ? vec2(7.0, top) + q
                : part == 1 ? vec2(7.0, top + 10.0) + q
                : vec2(13.5, top + 5.5) + q;
    }
    dest.y += drop;
    alpha = float(a) / 15.0;
    return true;
}

// Harbor Sora Talk HUD (Harbor-Social TalkHud): the room a player has switched on, shown at the
// bottom right of the screen while playing. Like the status HUD it is one boss bar title of zero width
// that starts at cx, with its parts in lanes of 256 GUI pixels, here from cx - 1048576 (far to
// the left, so hbStatus never takes them): lane 0 the panel (one 16 px tall glyph, stretched over
// the whole panel by its corners), 1 the header, 2..10 the message lines, 11..19 the heads of
// lines 2..10 (player head text objects; the corner comes from the skin UVs, face u 8..16, hat
// u 40..48, v 8..16 of 64, so a head lands right whatever its advance did to the pen). The
// text area (left at 11, width 133) matches TalkHudLine in Java. The panel keeps 6 px from the
// right edge and stays above the sailing gauge (fx_hud_ship.glsl: at most 70 px up when the screen
// is narrow); when the screen is so narrow that it would reach over the fishing gauge (fx_hud.glsl
// hudFishing: up to cx + 148, 71..125 px up) it goes above that instead. Returns false for anything
// else.
const vec2 HB_TALK_SIZE = vec2(156.0, 121.0);

bool hbTalk(vec2 p, vec2 uv, float cx, float guiW, float guiH, out vec2 dest) {
    dest = p;
    float rx = p.x - cx + 1048576.0;
    if (rx < -4.0 || rx > 20.0 * 256.0 || p.y > guiH * 0.34 + 20.0) return false;
    float laneF = floor((rx + 4.0) / 256.0);
    int e = int(laneF);
    vec2 q = vec2(rx - laneF * 256.0, mod(p.y - 1.0, 19.0) - 2.0);
    float left = guiW - 6.0 - HB_TALK_SIZE.x;
    float bottom = left < cx + 152.0 ? guiH - 129.0 : guiH - 76.0;
    vec2 pos = vec2(left, bottom - HB_TALK_SIZE.y);
    if (e == 0) {
        vec2 c = vec2(q.x > 10.0 ? 1.0 : 0.0, q.y > 8.0 ? 1.0 : 0.0);
        dest = pos + c * HB_TALK_SIZE;
    } else if (e == 1) {
        dest = pos + vec2(11.0, 6.0) + q;
    } else if (e < 11) {
        dest = pos + vec2(11.0, 22.0 + 10.0 * float(e - 2)) + q;
    } else {
        vec2 c = vec2(mod(uv.x * 64.0, 32.0) > 12.0 ? 1.0 : 0.0, uv.y * 64.0 > 12.0 ? 1.0 : 0.0);
        dest = pos + vec2(11.0, 22.0 + 10.0 * float(e - 11)) + c * 8.0;
    }
    return true;
}

// Harbor: the client's "Reconfiguring..." screen (ServerReconfigScreen, every server switch) is
// a vertical layout of the title (blanked by the server pack's lang) and a 150x20 disconnect button
// that stays disabled for 30 s, each cell padded 10 px, centred on the screen. The layout is
// 170x69, so the button sits at x = int((W - 170) / 2) + 10, y = int((H - 69) / 2) + 39.
bool hbReconfigButton(vec2 p, float guiW, float guiH) {
    vec2 o = vec2(floor((guiW - 170.0) * 0.5) + 10.0, floor((guiH - 69.0) * 0.5) + 39.0);
    return p.x > o.x - 0.01 && p.x < o.x + 150.01 && p.y > o.y - 0.01 && p.y < o.y + 20.01;
}

void main() {
    vec4 pos = ModelViewMat * vec4(Position, 1.0);
    harborFace = vec3(0.0);
    float hbHudAlpha = 1.0;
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
    harborReconfig = abs(ProjMat[3][3]) > 0.5 && hbReconfigButton(pos.xy, guiW, guiH) ? 1.0 : 0.0;

    // Status HUD face (player head text object), see hbStatus
    {
        vec2 hbDest;
        float hbAlpha;
        vec3 hbFace;
        if (abs(ProjMat[3][3]) > 0.5 && hbStatus(pos.xy, cx, guiH, hbDest, hbAlpha, hbFace)) {
            pos.xy = hbDest;
            harborFace = hbFace;
            hbHudAlpha = hbAlpha;
            done = true;
            // A text shadow copy (colour times 0.25) would darken the face while it fades
            if (max(Color.r, max(Color.g, Color.b)) < 0.26) {
                pos = vec4(0.0, 0.0, -1000.0, 1.0);
            }
        }
    }

    // Sora Talk HUD heads (player head text objects), see hbTalk
    if (!done) {
        vec2 hbDest;
        if (abs(ProjMat[3][3]) > 0.5 && hbTalk(pos.xy, uv, cx, guiW, guiH, hbDest)) {
            pos.xy = hbDest;
            done = true;
            if (max(Color.r, max(Color.g, Color.b)) < 0.26) {
                pos = vec4(0.0, 0.0, -1000.0, 1.0);
            }
        }
    }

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
                b = i == 9 ? HB_BAR_WIDTH : b;
            }
            if (food) {
                float m = a;
                a = HB_BAR_WIDTH - b;
                b = HB_BAR_WIDTH - m;
            }
            float col = corner.x > 0.5 ? b : a;
            float row = corner.y * 12.0;
            vec2 origin = vec2(food ? cx + 1.0 : cx - 89.0, guiH - 38.0);
            vec2 spriteMin = uv - corner * vec2(80.0, 14.0) * texel;
            pos.xy = origin + vec2(col, row);
            // Only stretch the uniform middle of the sprite. Both caps stay pixel-aligned.
            float extra = HB_BAR_WIDTH - HB_BAR_TEXTURE_WIDTH;
            float texCol = col - clamp(col - HB_BAR_TEXTURE_WIDTH * 0.5, 0.0, extra);
            uv = spriteMin + (vec2(1.0) + vec2(texCol, row)) * texel;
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
    vertexColor.a *= hbHudAlpha;
    harborClip = vec3(gl_Position.yw, abs(ProjMat[3][3]) < 0.5 ? 1.0 : 0.0);
}
