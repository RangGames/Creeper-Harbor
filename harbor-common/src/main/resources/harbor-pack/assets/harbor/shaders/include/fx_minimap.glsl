#ifndef HARBOR_FX_MINIMAP_GLSL
#define HARBOR_FX_MINIMAP_GLSL
// North-up, world X to the right and Z down. One terrain texel per block, with
// 144 blocks of overscan outside the harbor. Compass and label sprites follow it.
uniform sampler2D MinimapSampler;
const vec3 MAP_PLACES[4] = vec3[4](
    vec3(-43.71, 40.0, -86.99), vec3(-112.14, 44.94, 45.78),
    vec3(5.55, 52.0, -37.64), vec3(0.5, 52.0, 0.5));
const vec3 MAP_INK = vec3(0.063, 0.145, 0.204);

vec4 mapTex(vec2 at) {
    return textureLod(MinimapSampler, at / vec2(1312.0, 1600.0), 0.0);
}

void mapSprite(inout vec3 c, vec2 q, ivec2 center) {
    ivec2 at = ivec2(floor(q + 0.5));
    if (max(abs(at.x), abs(at.y)) > 11) return;
    vec4 sprite = center.x == 322 ? mapTex(vec2(center) + q + 0.5) : texelFetch(MinimapSampler, center + at, 0);
    c = mix(c, sprite.rgb, sprite.a);
}

// A label row in logical compass pixels. Number glyphs have a common advance.
void mapLabel(inout vec3 c, vec2 q, int label, int meters) {
    int digits = meters >= 100 ? 3 : (meters >= 10 ? 2 : 1);
    float numWidth = label == 0 || label > 2 ? 0.0 : 6.0 * float(digits + 1);
    float w = label > 2 ? 16.0 : 29.0 + numWidth * 0.5;
    vec2 edge = vec2(w, 8.5) - abs(q);
    if (min(edge.x, edge.y) < 0.0 || (edge.x < 2.5 && edge.y < 2.0)) return;
    c = mix(c, MAP_INK, 0.94);
    if (q.y < -7.7) c = mix(c, vec3(1.0,0.85,0.5),0.48);
    if (abs(q.y) > 6.3) return;
    float dx = q.x + numWidth * 0.5;
    vec4 ink;
    if (numWidth > 0.0 && dx >= 23.0) {
        int i = int((dx - 23.0) / 6.0);
        if (i > digits) return;
        int divisor = digits-i == 3 ? 100 : (digits-i == 2 ? 10 : 1);
        int glyph = i == digits ? 10 : (meters / divisor) % 10;
        float offset = dx - 26.0 - 6.0*float(i);
        ink = mapTex(vec2(20.0 + 40.0*float(glyph) + offset*5.4, 1560.0 + q.y*4.5));
    } else {
        if (label == 0) {
            if (abs(dx + 23.0) + abs(q.y) < 3.0) c = vec3(0.41,0.94,0.86);
            dx -= 3.5;
        }
        if (abs(dx) > 22.0) return;
        ink = mapTex(vec2(128.0 + 256.0*float(label) + dx*4.5,1490.0 + q.y*4.5));
    }
    c = mix(c, ink.rgb, ink.a);
}

// Project the selected NPC above their world position. Keep the reticle clear up close.
void mapBeacon(inout vec3 c, Hud u, Scene s, vec3 target, int guide, float dist) {
    if (dist < 5.0 || dist > 180.0) return;
    vec3 point = sceneProject(s, target + vec3(0.0, 2.7, 0.0));
    if (point.z <= 0.0) return;
    vec2 q = (u.p - vec2(point.x*u.aspect, 1.0-point.y)) * 507.0;
    if (abs(q.x) > 17.0 || q.y > 0.0 || q.y < -46.0) return;
    if (q.y <= -28.0) mapLabel(c, q + vec2(0.0,37.0), 3 + guide, 0);
    if (abs(q.x) < 0.9 && q.y > -22.0) c = mix(c, vec3(1.0,0.87,0.47),-q.y*0.04);
    float d = abs(q.x) + abs(q.y + 20.0);
    if (d < 7.0) c = d < 3.7 ? vec3(1.0,0.98,0.8) : (d < 5.9 ? vec3(1.0,0.72,0.21) : MAP_INK);
}

void hudMinimap(sampler2D bus, Scene s, Hud u, int widgets, inout vec3 color) {
    if ((widgets & (SH_W_COMBO | SH_W_CARD | SH_W_BOSS)) != 0) return;
    if ((s.flags & SH_F_STORY) != 0 && shU(bus, ST_CUT) != 0) return;
    int guide = (widgets & SH_W_MAP_TACKLE) != 0 ? 0 : ((widgets & SH_W_MAP_SHIPYARD) != 0 ? 1 : -1);
    float scale = (widgets & SH_W_MAP_SMALL) != 0 ? 0.16 : ((widgets & SH_W_MAP_LARGE) != 0 ? 0.27 : 0.21);
    float size = min(u.aspect*scale, 0.46);
    vec2 q = (u.p - vec2(u.aspect-0.022,0.018)) * (137.0/size) + vec2(68.5,-68.5);
    bool inMap = abs(q.x) <= 68.5 && q.y >= -68.5 && q.y <= 88.0;
    if (!inMap && guide < 0) return;
    vec3 origin = vec3(shOrigin(bus));
    vec2 pos = origin.xz + s.eye.xz;
    if (max(abs(pos.x),abs(pos.y)) > 513.0) return;
    vec3 c = color;
    vec3 target = MAP_PLACES[max(guide,0)];
    float dist = length(target.xz - pos);
    if (!inMap) {
        mapBeacon(c, u, s, target-origin, guide, dist);
    } else if (q.y >= 69.0) {
        mapLabel(c, q - vec2(0.0,78.5), guide+1, int(dist+0.5));
    } else if (length(q) > 56.0) {
        vec4 rim = texelFetch(MinimapSampler, ivec2(68,1384) + ivec2(floor(q+0.5)), 0);
        c = mix(c,rim.rgb,rim.a);
    } else {
        const float ratio = 113.0/264.0;
        c = mapTex(pos + vec2(656.0) + q / ratio).rgb;
        c *= 1.0 - 0.38*smoothstep(37.0,59.0,length(q));
        vec2 destination = (target.xz - pos)*ratio;
        destination *= min(1.0,44.0/max(length(destination),0.01));
        if (guide >= 0 && length(destination) > 20.0) {
            vec2 axis = normalize(destination);
            float t = dot(q,axis);
            float d = length(q - axis * (4.0 * floor(t / 4.0 + 0.5)));
            if (t > 7.0 && t < length(destination)-8.0 && d < 1.45)
                c = d < 0.95 ? vec3(1.0,0.97,0.54) : MAP_INK;
        }
        for (int i=0;i<4;i++) {
            vec2 marker = (MAP_PLACES[i].xz - pos)*ratio;
            if (i == guide || length(marker) > 49.0 || length(marker) < 11.0) continue;
            if (guide >= 0 && length(marker-destination) < 17.0) continue;
            mapSprite(c, q-marker, ivec2(160+24*i,1330));
        }
        if (guide >= 0 && length(destination) > 9.0)
            mapSprite(c, q-destination, ivec2(256+24*guide,1330));
        // The view matrix right vector stays horizontal even when looking straight down.
        vec2 east = vec2(s.vp[0][0], s.vp[2][0]);
        east /= max(length(east), 0.0001);
        mapSprite(c, vec2(dot(q,east), dot(q,vec2(-east.y,east.x))), ivec2(322,1330));
    }
    color = mix(color,c,u.fade);
}
#endif
