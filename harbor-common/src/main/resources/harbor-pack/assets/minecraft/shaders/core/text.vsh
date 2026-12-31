#version 330
#extension GL_ARB_separate_shader_objects : require

#ifdef AFFECTED_BY_FOG_AND_LIGHT
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
#endif
#include <minecraft:globals.glsl>

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#ifdef AFFECTED_BY_FOG_AND_LIGHT
layout(location = 3) in ivec2 UV2;
#endif

#ifdef AFFECTED_BY_FOG_AND_LIGHT
uniform sampler2D Sampler2;
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif

layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;
layout(location = 4) out float harborBus;
// Harbor: where the fragment sits in its quad (0..1 per axis) and its position before the view
// rotation, so text.fsh can round the corners of name tag backgrounds.
layout(location = 5) out vec2 harborCorner;
layout(location = 6) out vec3 harborPos;
// Harbor: clip-space y and w, so text.fsh can find each fragment's screen row and keep other text
// off the bus strip at the top edge of the screen (exact per fragment, also when clipped).
layout(location = 7) out vec2 harborClip;
// Harbor: 1 for GUI text. 26.4 dropped the IS_GUI define: GUI and see-through world text both come
// without AFFECTED_BY_FOG_AND_LIGHT, so the projection tells them apart (GUI is orthographic).
layout(location = 8) flat out float harborGui;
// Harbor: 1 for the status HUD (lower alpha cutoff in text.fsh), and the face's position inside
// its 24x24 square (z = 1 on the face) so text.fsh can round its corners.
layout(location = 9) flat out float harborHud;
layout(location = 10) out vec3 harborFace;

#ifdef AFFECTED_BY_FOG_AND_LIGHT
// Harbor shader bus (Harbor-Boss FxBus page, Core FxService shared page). A glyph drawn with text opacity 43 within
// HB_REACH blocks of the camera carries one slot: its color is slot << 16 | value. It is moved to a 2x2 pixel
// square at x = 2 * slot on the top edge of the screen, where post effect harbor:fx reads it.
// Slots 128..149 carry no value: they export what only this shader can see (camera matrices).
// Opacity 43 glyphs further away are drawn as usual (vanilla draws them almost invisible).
// Opacity 44 glyphs are the shared page (Core FxService, Common FxShared): the same squares on
// the second row (y = 2..3), read by the shared layers of post effect harbor:fx.
const int HB_OPACITY = 43;
const int HB_OPACITY_SHARED = 44;
const int HB_EXPORT = 128;
const int HB_EXPORT_END = 150;
// The bus displays follow the server's view of the eye, which trails the client camera by the
// latency times the speed (falling, fast boats, elytra): within 2 blocks the glyphs dropped out
// and every world effect froze on the last camera, then jumped. Only the viewer sees their own bus
// displays, so a wide reach is safe.
const float HB_REACH = 32.0;

vec3 hbPack24(float v, float range) {
    float u = clamp(v / range * 0.5 + 0.5, 0.0, 0.99999994);
    uint q = uint(u * 16777216.0);
    return vec3(float((q >> 16) & 255u), float((q >> 8) & 255u), float(q & 255u)) / 255.0;
}

vec3 hbInt24(int v) {
    uint q = uint(v + 8388608) & 16777215u;
    return vec3(float((q >> 16) & 255u), float((q >> 8) & 255u), float(q & 255u)) / 255.0;
}

vec3 hbExport(int e) {
    if (e < 16) {
        mat4 vp = ProjMat * ModelViewMat;
        return hbPack24(vp[e / 4][e % 4], 16.0);
    }
    if (e < 19) return hbInt24(CameraBlockPos[e - 16]);
    if (e < 22) return hbPack24(CameraOffset[e - 19], 8.0);
    return vec3(0.0);
}
#endif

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
    // Activity rows use the otherwise stationary profile lanes with a nonzero row index.
    if (e <= 2 && dy >= 1 && dy <= 5) {
        float w = ceil(2.0 / ProjMat[0][0] - 0.01);
        // Lift above the hotbar on narrow screens, leaving the journal clear.
        float scale = min(1.0, (w - 122.0) / 172.0);
        float x = w - 7.0 - 172.0 * scale;
        float bottom = guiH - (x < w * 0.5 + 98.0 ? 48.0 : 7.0);
        vec2 local = e == 1 ? q + vec2(0.0, 2.0) : vec2(q.x * (e == 2 ? 2.0 : 172.0) / 103.0, q.y);
        dest = vec2(x, bottom) + (local - vec2(0.0, 12.0 * float(dy))) * scale;
        alpha = float(a) / 15.0;
        if (e == 0) alpha *= 128.0 / 179.0;
        if (e == 2) face.z = -1.0;
        return true;
    }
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

void main() {
    harborBus = 0.0;
    harborHud = 0.0;
    harborFace = vec3(0.0);
    float hbHudAlpha = 1.0;
    // Quads are 4 consecutive vertices, though not always starting at a multiple of 4: the
    // corner may be rotated around the quad, which text.fsh allows for
    int hbK = gl_VertexIndex & 3;
    harborCorner = vec2(hbK == 2 || hbK == 3 ? 1.0 : 0.0, hbK == 1 || hbK == 2 ? 1.0 : 0.0);
    harborPos = Position;
    vec3 hbPosition = Position;
    bool hbLevelOutline = false;
    bool hbWhite = false;
    bool hbHideLabel = false;
#ifdef AFFECTED_BY_FOG_AND_LIGHT
    bool hbGui = false;
#else
    bool hbGui = ProjMat[3][3] == 1.0;
#endif
    harborGui = hbGui ? 1.0 : 0.0;
    // Keep the faint end of the NPC gradient below the default glyph alpha cutoff.
    if (hbGui && ivec3(Color.rgb * 255.0 + 0.5) == ivec3(253, 251, 250)) harborHud = 1.0;
    // Reserved upper menu illustration tint. Carry a slow phase in the GUI flag.
    if (hbGui && ivec3(Color.rgb * 255.0 + 0.5) == ivec3(255, 253, 250)) {
        harborGui = 2.0 + fract(GameTime * 120.0);
    }
    if (!hbGui) {
    // Only the private harvest timer reuses the air sprites with a lime fill.
    if (ivec4(Color * 255.0 + 0.5) == ivec4(254, 253, 248, 253)) harborHud = 2.0;
    // Name tag backgrounds (black at alpha 63/255, the 25% text background) reach 3 font pixels
    // further on each side. The background is one quad written x0y1, x1y1, x1y0, x0y0 with the UVs
    // u0v0, u0v1, u1v1, u1v0 (BakedSheetGlyph.buildEffect), so the x1 side has v1. Its corner is
    // read from the UV, not from gl_VertexIndex: the quad does not always start at a multiple of 4
    // (not see-through, the background shares its buffer), and a rotated corner index sheared the
    // tag into a parallelogram. Font atlas UVs are (slot + 0.01) / 256 and (slot + w - 0.01) / 256.
    // Name tags face the camera; the v1 side is on the camera's right (tested in game: moving it
    // along the camera's left shrank the tag, 3 pixels short of the text on each side).
    if (Color.rgb == vec3(0.0) && int(Color.a * 255.0 + 0.5) == 63) {
        vec2 hbSide = step(0.5, fract(UV0 * 256.0));
        bool hbX1 = hbSide.y > 0.5;
        harborCorner = vec2(hbX1 ? 1.0 : 0.0, hbSide.x);
        vec3 hbRight = normalize(vec3(ModelViewMat[0][0], ModelViewMat[1][0], ModelViewMat[2][0]));
        hbPosition += hbRight * (hbX1 ? 0.075 : -0.075);
        harborPos = hbPosition;
    }
    }
    if (hbGui) {
    // Harbor HUD (position_tex_color.vsh). GUI text is laid out in GUI pixels.
    {
        // The projection spans the real screen (may end in half a GUI pixel); the game lays the HUD
        // out in whole GUI pixels, rounded up (Window.getGuiScaledWidth/Height).
        float screenW = 2.0 / ProjMat[0][0];
        float screenH = 2.0 / abs(ProjMat[1][1]);
        float guiW = ceil(screenW - 0.01);
        float guiH = ceil(screenH - 0.01);
        float cx = floor(guiW * 0.5 + 0.01);
        ivec4 c = ivec4(Color * 255.0 + 0.5);
        vec2 p = (ModelViewMat * vec4(hbPosition, 1.0)).xy;
        vec2 move = vec2(0.0);
        // The reconfigure screen's disconnect button label (inactive grey 0xA0A0A0) on the spot
        // the button sits (position_tex_color.vsh hbReconfigButton) is not drawn
        {
            vec2 o = vec2(floor((guiW - 170.0) * 0.5) + 10.0, floor((guiH - 69.0) * 0.5) + 39.0);
            hbHideLabel = c.rgb == ivec3(160) && p.x > o.x - 0.01 && p.x < o.x + 150.01
                    && p.y > o.y - 0.01 && p.y < o.y + 20.01;
        }
        vec2 hbDest;
        float hbAlpha;
        vec3 hbFace;
        // The 197 x 255 auction frame extends 30 GUI pixels above the six-row inventory.
        // Identify its atlas quad without moving the click targets, tabs or tooltips.
        float stallTop = floor(guiH * 0.5) - 141.0;
        float roofClip = max(2.0 - stallTop, 0.0);
        vec2 stallXY = p - vec2(cx - 97.0, stallTop);
        vec2 stallEdge = min(abs(stallXY), abs(stallXY - vec2(197.0, 255.0)));
        if (roofClip > 0.0 && c.rgb == ivec3(255) && max(stallEdge.x, stallEdge.y) < 1.01) {
            harborHud = -1.0;
            harborFace = vec3(stallXY.y, roofClip, 0.0);
        } else
        // DialogueLayout: choice panel, focus, pointer and labels share one transform.
        // Both the normal action bar and the unrevealed speech suffix stay in their own lanes.
        if (p.x < cx - 7900.0 && p.x > cx - 8900.0) {
            float dx = p.x - cx + 8192.0 - 118.0;
            float extraRows = floor((124.0 - dx) / 128.0);
            float localX = dx + 128.0 * extraRows;
            if (extraRows >= 0.0 && extraRows <= 6.0 && localX >= -3.5 && localX <= 123.5) {
                float height = 20.0 + 14.0 * extraRows;
                float oldTop = guiH - 123.0 - height;
                // Keep a 7 px right inset, clear of the 96 px speaker plate and the first line.
                // A second boss row may push the top-right status strip down to y=40..60.
                float roomY = guiH - 96.0 - 63.0;
                float scale = clamp(min((guiW - cx - 59.0) / 120.0, roomY / height), 0.5, 1.0);
                float left = min(cx + 118.0, guiW - 7.0 - 120.0 * scale);
                float top = max(oldTop, min(63.0, guiH - 96.0 - height * scale));
                move = vec2(left, top) + vec2(localX, p.y - oldTop) * scale - p;
            }
        } else if (hbStatus(p, cx, guiH, hbDest, hbAlpha, hbFace)) {
            move = hbDest - p;
            harborHud = 1.0;
            harborFace = hbFace;
            hbHudAlpha = hbAlpha;
        } else if (hbTalk(p, UV0, cx, guiW, guiH, hbDest)) {
            move = hbDest - p;
            harborHud = 1.0;
        } else if (c.rgb == ivec3(255, 241, 202) || c.rgb == ivec3(72, 39, 30) || c.rgb == ivec3(72, 39, 31)) {
            // Fleet and dock status lines at frame y=56, 110 and 128 (title center y=40).
            vec2 center = floor((vec2(guiW, guiH) - vec2(176.0, 222.0)) * 0.5) + vec2(88.0, 10.0);
            if (abs(p.y - center.y) < 9.0 && abs(p.x - center.x) < 80.0) {
                move.y = c.r == 255 ? 16.0 : (c.b == 30 ? 70.0 : 88.0);
            }
        } else if (c.rgb == ivec3(84, 40, 17) || c.rgb == ivec3(255, 237, 195)) {
            // Auction labels use the same default font and scales as status name and title.
            vec2 center = floor((vec2(guiW, guiH) - vec2(176.0, 222.0)) * 0.5) + vec2(88.0, 10.0);
            vec2 q = p - center;
            if (abs(q.y) < 9.0) {
                if (c.r == 84 && abs(q.x) < 22.0) {
                    float titleShift = floor(roofClip * 0.40 + 0.5) * 0.5;
                    move = q * 0.3 + vec2(0.0, -5.5 + titleShift);
                } else if (c.r == 255 && abs(q.x - 27.0) < 20.0) {
                    move.y = 106.0;
                }
            }
        } else if (c.r == 254 && c.g == 252) {
            // Sora Talk heads (Harbor-Social TalkScreen): player head text objects at the end of a
            // six row chest screen's title, coloured (254, 252, y). Each goes to the left of a
            // chat line: x = 11 past the window's left (title x 8 + margin 3), y = the title's
            // y (6) + c.b. The window is 176 x 222 GUI px, centred in whole pixels. The corner of
            // a vertex comes from the skin UVs (face u 8..16, hat u 40..48, v 8..16 of 64), so
            // the head lands right whatever its advance did to the pen.
            float left = floor((guiW - 176.0) * 0.5);
            float top = floor((guiH - 222.0) * 0.5);
            vec2 corner = vec2(mod(UV0.x * 64.0, 32.0) > 12.0 ? 1.0 : 0.0,
                    UV0.y * 64.0 > 12.0 ? 1.0 : 0.0);
            move = vec2(left + 11.0, top + 6.0 + float(c.b)) + corner * 8.0 - p;
            hbWhite = true;
        } else if (c.rgb == ivec3(254, 253, 246) || c.rgb == ivec3(254, 253, 242) || c.rgb == ivec3(254, 253, 244)) {
            // Both digit sizes have zero advance. Keep only the native one at GUI scale 3.
            bool triple = abs(ScreenSize.x / screenW - 3.0) < 0.1;
            if (c.b != 244) hbHideLabel = (c.b == 242) != triple;
            float halfWidth = c.b == 244 ? 26.0 : 13.0;
            float dy = mod(p.y - 3.0 + 0.25, 19.0) - 0.25;
            // A 24 px badge and 32 px glow end 5 and 13 px into the next boss row.
            dy = c.b == 244 ? (dy > 6.5 ? 32.0 : 0.0) - 5.0 : (dy > 2.5 ? 24.0 : 0.0) - 4.0;
            move = vec2(-halfWidth, guiH - 44.0 + dy - p.y);
            hbWhite = true;
        } else if (c.rgb == ivec3(254, 253, 254) || c.rgb == ivec3(254, 253, 252)) {
            // EXP line (Harbor-Jobs JobHud): a boss bar title of zero width, so it starts at cx on
            // the line y = 3 + 19n. Moved to the bottom left: big glyphs (ascent 6, top 1 below
            // the line) to y = H - 12, small ones (top 4 below) to H - 9.5, the first glyph to x 5.
            float lineOffset = mod(p.y - 3.0, 19.0);
            float top = c.b == 254 ? screenH - 13.0 : screenH - 13.5;
            move = vec2(5.0 - cx, top + lineOffset - p.y);
        } else if (c.rgb == ivec3(254, 253, 250)) {
            // Air timer (Harbor-Jobs JobHud): one 14x14 glyph (ascent 7, top on the line) at the
            // start of the same boss bar title, so it starts at cx. Moved onto the crosshair one
            // pixel in from the top left of its 15x15 box ((W - 15) / 2, (H - 15) / 2): the hole
            // in the middle of the icon lands on the crosshair centre.
            float lineOffset = mod(p.y - 3.0, 19.0);
            float left = floor((guiW - 15.0) * 0.5 + 0.01) + 1.0;
            float top = floor((guiH - 15.0) * 0.5 + 0.01) + 1.0;
            move = vec2(left - cx, top + lineOffset - p.y);
        } else if ((c.rgb == ivec3(128, 255, 32) || c.rgb == ivec3(0))
                && p.y > guiH - 37.01 && p.y < guiH - 25.99 && abs(p.x - cx) < 40.0) {
            // Level number and its black outline: one pixel right and up, between the bars
            move = vec2(1.0, -1.0);
            hbLevelOutline = c.rgb == ivec3(0);
        } else if (c == ivec4(255) && p.y > guiH - 10.01 && p.y < guiH + 0.01) {
            // Hotbar item counts (white, glyphs y = H - 10 .. H - 2) follow the items 3 px up
            float rel = p.x - (cx - 88.0);
            float slot = clamp(floor((rel + 2.0) / 20.0), 0.0, 8.0);
            if (abs(rel - 20.0 * slot - 9.0) <= 10.01
                    || abs(p.x - (cx - 108.0)) <= 10.01
                    || abs(p.x - (cx + 110.0)) <= 10.01) {
                move = vec2(0.0, -3.0);
            }
        }
        // Tutorial chat: the 2 px glyph starts at -3 and advances back to zero.
        // The first vertex can have any index modulo four. The atlas inset identifies
        // the right edge even when chat batches start partway through a buffer.
        bool chatBand = c.rgb == ivec3(82, 206, 253) || c.rgb == ivec3(255, 48, 48);
        if (chatBand && p.x >= -4.0 && p.x <= 5.0) {
            float rightEdge = step(0.5, fract(UV0.x * 256.0));
            // Match the chat fill from -4 to 320 + 8, including the scrollbar margin.
            move.x = -1.0 + 330.0 * rightEdge;
            hbHudAlpha *= 0.90;
        }
        hbPosition.xy += move;
    }
    }
    gl_Position = ProjMat * ModelViewMat * vec4(hbPosition, 1.0);
    harborClip = gl_Position.yw;

#ifdef AFFECTED_BY_FOG_AND_LIGHT
    int alpha = int(Color.a * 255.0 + 0.5);
    if ((alpha == HB_OPACITY || alpha == HB_OPACITY_SHARED) && length(Position) < HB_REACH) {
        int slot = int(Color.r * 255.0 + 0.5);
        int row = alpha == HB_OPACITY_SHARED ? 1 : 0;
        // Quads are 4 consecutive vertices: the index alone says which corner this is
        int k = gl_VertexIndex & 3;
        vec2 corner = vec2(k == 2 || k == 3 ? 1.0 : 0.0, k == 1 || k == 2 ? 1.0 : 0.0);
        float strideX = ScreenSize.x < 512.0 ? 1.0 : 2.0;
        vec2 px = (vec2(slot, row) + corner) * vec2(strideX, 2.0);
        // Reversed-Z (1 = near plane): nothing in the world can cover the square. When another
        // set of bus glyphs is in reach (a nearby player's displays reaching this client), the
        // squares of the same slot overlap and whichever was drawn last won, flipping every frame
        // (the whole screen flickered). The depth now falls with the glyph's distance, so the
        // nearest glyphs, the viewer's own at their eyes, always win the depth test.
        float hbDepth = 0.9999 - 0.00009 * clamp(length(Position) / HB_REACH, 0.0, 1.0);
        gl_Position = vec4(px.x / ScreenSize.x * 2.0 - 1.0, 1.0 - px.y / ScreenSize.y * 2.0, hbDepth, 1.0);
        if (ScreenSize.x < 256.0 || ScreenSize.y < 5.0) gl_Position = vec4(2.0, 2.0, 0.0, 1.0);
        sphericalVertexDistance = 0.0;
        cylindricalVertexDistance = 0.0;
        vertexColor = vec4(row == 0 && slot >= HB_EXPORT && slot < HB_EXPORT_END ? hbExport(slot - HB_EXPORT) : Color.rgb, 1.0);
        texCoord0 = UV0;
        harborBus = 1.0;
        harborClip = gl_Position.yw;
        return;
    }
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
#else
    vertexColor = Color;
#endif
    texCoord0 = UV0;
    // The level number's outline is four black copies one GUI pixel off each side: with the
    // smooth font that is a heavy ring that smudged the digits. Faint, it reads as a soft halo.
    if (hbLevelOutline) vertexColor.a *= 0.4;
    if (harborHud > 1.5) vertexColor.a = 1.0;
    vertexColor.a *= hbHudAlpha;
    if (hbWhite) vertexColor.rgb = vec3(1.0);

    // No text shadows: the game draws a shadow as a second copy of each glyph, one pixel down and
    // right, in the text color times 0.25 (BakedSheetGlyph.renderChar), so every channel is at
    // most 63. In the GUI the copy has the same depth as the glyph, so its color is the only
    // tell: such quads are moved out of the clip volume. Pure black stays (black text).
    ivec3 hbShade = ivec3(Color.rgb * 255.0 + 0.5);
    if (harborBus < 0.5 && max(hbShade.r, max(hbShade.g, hbShade.b)) <= 63
            && hbShade.r + hbShade.g + hbShade.b > 0) {
        gl_Position = vec4(0.0, 0.0, -2.0, 1.0);
    }
    if (hbHideLabel) {
        gl_Position = vec4(0.0, 0.0, -2.0, 1.0);
    }
}
