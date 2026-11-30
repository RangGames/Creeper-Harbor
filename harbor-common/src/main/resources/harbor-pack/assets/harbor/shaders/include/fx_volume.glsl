#ifndef HARBOR_FX_VOLUME_GLSL
#define HARBOR_FX_VOLUME_GLSL
#include <harbor:fx_common.glsl>

// 3D helpers for the boss shader: ray / primitive intersections and the water/mud volume SDFs.

/** Entry and exit t of a ray in an infinite vertical cylinder (x = no hit). */
vec2 rayCylinder(vec3 ro, vec3 rd, vec2 c, float r) {
    vec2 o = ro.xz - c;
    vec2 d = rd.xz;
    float a = dot(d, d);
    if (a < 1e-8) {
        return dot(o, o) <= r * r ? vec2(-1.0e9, 1.0e9) : vec2(1.0, -1.0);
    }
    float b = dot(o, d);
    float k = b * b - a * (dot(o, o) - r * r);
    if (k < 0.0) return vec2(1.0, -1.0);
    k = sqrt(k);
    return vec2((-b - k) / a, (-b + k) / a);
}

/** Entry and exit t of a ray in the horizontal slab y0..y1. */
vec2 raySlab(vec3 ro, vec3 rd, float y0, float y1) {
    if (abs(rd.y) < 1e-6) {
        return ro.y >= y0 && ro.y <= y1 ? vec2(-1.0e9, 1.0e9) : vec2(1.0, -1.0);
    }
    float a = (y0 - ro.y) / rd.y;
    float b = (y1 - ro.y) / rd.y;
    return vec2(min(a, b), max(a, b));
}

/** Nearest hit t of a ray with a sphere (−1 = none). */
float raySphere(vec3 ro, vec3 rd, vec3 c, float r) {
    vec3 o = ro - c;
    float b = dot(o, rd);
    float k = b * b - (dot(o, o) - r * r);
    if (k < 0.0) return -1.0;
    float t = -b - sqrt(k);
    return t;
}

/** Distance from a ray to a point, and the t of the closest approach. */
vec2 rayPoint(vec3 ro, vec3 rd, vec3 p) {
    float t = dot(p - ro, rd);
    return vec2(length(ro + rd * max(t, 0.0) - p), t);
}

float easeOut(float x) {
    float k = 1.0 - clamp(x, 0.0, 1.0);
    return 1.0 - k * k * k;
}
#endif
