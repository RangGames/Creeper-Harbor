#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <harbor:fx_bus.glsl>
#include <harbor:fx_shared.glsl>

// Copies this frame's bus strips (top edge of the main target, 2x2 pixels per slot) into the
// BUS_WIDTH x BUS_ROWS bus target:
//   row 0 = boss page (strip y = 0..1 from the top), row 1 = shared page (y = 2..3),
//   rows 2/3 = the page's previous update, row 4 = meta (arrival times, interpolation factors).
// A page that is not on screen (third person, not spawned yet) keeps its last values and counts
// stale frames (SL_STALE in row 0, SH_STALE in row 1) so effects can fade. Each page carries an
// update sequence (SL_SEQ / SH_SEQ): when it changes, the old values move to the previous row and
// the arrival time is noted; position reads then glide from the previous to the current values
// over the measured update interval (server ticks are 20 Hz, frames much faster). After a gap or a
// skipped update the previous row is snapped to the current one, so nothing slides from afar.
// The camera export slots belong to whichever page is live: the boss and Core both send them.
uniform sampler2D InSampler;
uniform sampler2D PrevSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const float DAY = 24000.0;

vec3 stripAt(int slot, int row) {
    ivec2 size = textureSize(InSampler, 0);
    return texelFetch(InSampler, ivec2(slot * busStride(size), size.y - 1 - row * 2), 0).rgb;
}

vec3 prevAt(int x, int y) {
    return texelFetch(PrevSampler, ivec2(x, y), 0).rgb;
}

int raw(vec3 c) {
    ivec3 q = ivec3(c * 255.0 + 0.5);
    return (q.r << 16) | (q.g << 8) | q.b;
}

/** Client time in ticks (mod a day) as 24 bits: ticks * 256. */
vec3 packTime(float t) {
    uint q = uint(mod(t, DAY) * 256.0) & 16777215u;
    return vec3(float((q >> 16) & 255u), float((q >> 8) & 255u), float(q & 255u)) / 255.0;
}

float unpackTime(vec3 c) {
    return float(raw(c)) / 256.0;
}

/** Ticks from a to b, across the day wrap. */
float ticksBetween(float a, float b) {
    return mod(b - a + DAY, DAY);
}

/** Update state of one page this frame. */
struct Page {
    bool live;
    bool changed;   // a new update arrived
    bool snap;      // previous row takes the current values (gap, skipped update, first sight)
    float curArr;   // arrival time of the current update after this frame
    float prevArr;  // arrival time of the update before it
    float alpha;    // interpolation factor (previous → current)
};

Page page(int row, int magicSlot, int magicValue, int seqSlot, int staleSlot, int metaCur, int metaPrev, float now) {
    Page p;
    p.live = raw(stripAt(magicSlot, row)) == magicValue;
    int seqNew = raw(stripAt(seqSlot, row)) & 65535;
    int seqOld = raw(prevAt(seqSlot, row)) & 65535;
    bool wasStale = prevAt(staleSlot, row).r > 0.0 || raw(prevAt(magicSlot, row)) != magicValue;
    p.changed = p.live && seqNew != seqOld;
    p.snap = p.changed && (wasStale || ((seqOld + 1) & 65535) != seqNew);
    float curOld = unpackTime(prevAt(metaCur, ROW_META));
    float prevOld = unpackTime(prevAt(metaPrev, ROW_META));
    p.curArr = p.changed ? now : curOld;
    p.prevArr = p.changed ? (p.snap ? now - 1.0 : curOld) : prevOld;
    // Glide over the measured interval (1..4 ticks), ending on the current values
    float interval = clamp(ticksBetween(p.prevArr, p.curArr), 1.0, 4.0);
    p.alpha = p.snap ? 1.0 : clamp(ticksBetween(p.curArr, now) / interval, 0.0, 1.0);
    return p;
}

void main() {
    if (busStride(textureSize(InSampler, 0)) == 0) {
        fragColor = vec4(0.0);
        return;
    }
    int slot = int(gl_FragCoord.x);
    int row = int(gl_FragCoord.y);
    float now = GameTime * DAY;
    Page boss = page(0, SL_MAGIC, MAGIC_VALUE, SL_SEQ, SL_STALE, META_BOSS_CUR, META_BOSS_PREV, now);
    Page shp = page(1, SH_MAGIC, SH_MAGIC_VALUE, SH_SEQ, SH_STALE, META_SHARED_CUR, META_SHARED_PREV, now);
    vec3 prev = prevAt(slot, row);

    if (row == 0) {
        if (slot == SL_STALE) {
            fragColor = vec4(boss.live ? 0.0 : min(prev.r + 1.0 / 255.0, 1.0), 0.0, 0.0, 1.0);
            return;
        }
        bool isExport = slot >= EXPORT_BASE && slot < EXPORT_BASE + EXPORT_COUNT;
        bool live = isExport ? (boss.live || shp.live) : boss.live;
        fragColor = vec4(live ? stripAt(slot, 0) : prev, 1.0);
        return;
    }
    if (row == 1) {
        if (slot == SH_STALE) {
            fragColor = vec4(shp.live ? 0.0 : min(prev.r + 1.0 / 255.0, 1.0), 0.0, 0.0, 1.0);
            return;
        }
        fragColor = vec4(shp.live ? stripAt(slot, 1) : prev, 1.0);
        return;
    }
    if (row == ROW_BOSS_PREV || row == ROW_SHARED_PREV) {
        bool isBoss = row == ROW_BOSS_PREV;
        Page p = isBoss ? boss : shp;
        int liveRow = isBoss ? 0 : 1;
        // On a new update the old current values become the previous ones (or the new ones on a snap)
        if (p.changed) {
            fragColor = vec4(p.snap ? stripAt(slot, liveRow) : prevAt(slot, liveRow), 1.0);
        } else {
            fragColor = vec4(prev, 1.0);
        }
        return;
    }
    // Fade cloud cover and thunder independently over about three seconds.
    // Follow the shared page clock, not FPS. Preserve progress across dropped packets.
    if (slot == META_AMB_WEATHER) {
        vec2 weather = prev.rg;
        if (shp.live) {
            int flags = raw(stripAt(SH_FLAGS, 1));
            bool rain = (flags & SH_F_RAIN) != 0;
            vec2 goal = vec2(rain ? 1.0 : 0.0, rain && (flags & SH_F_THUNDER) != 0 ? 1.0 : 0.0);
            if (raw(prevAt(SH_MAGIC, 1)) != SH_MAGIC_VALUE || prevAt(SH_STALE, 1).r * 255.0 >= 60.0) {
                weather = goal;
            } else if (shp.changed) {
                float stepSize = clamp(ticksBetween(shp.prevArr, now), 0.5, 4.0) / 60.0;
                weather += clamp(goal - weather, -stepSize, stepSize);
            }
        }
        fragColor = vec4(weather, 0.0, 1.0);
        return;
    }
    // Meta row
    if (slot == META_BOSS_CUR) fragColor = vec4(packTime(boss.curArr), 1.0);
    else if (slot == META_BOSS_PREV) fragColor = vec4(packTime(boss.prevArr), 1.0);
    else if (slot == META_SHARED_CUR) fragColor = vec4(packTime(shp.curArr), 1.0);
    else if (slot == META_SHARED_PREV) fragColor = vec4(packTime(shp.prevArr), 1.0);
    else if (slot == META_BOSS_ALPHA) fragColor = vec4(boss.alpha, 0.0, 0.0, 1.0);
    else if (slot == META_SHARED_ALPHA) fragColor = vec4(shp.alpha, 0.0, 0.0, 1.0);
    else fragColor = vec4(0.0, 0.0, 0.0, 1.0);
}
