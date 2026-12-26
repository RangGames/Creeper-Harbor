#ifndef HARBOR_FX_COMMON_GLSL
#define HARBOR_FX_COMMON_GLSL

// smoothstep with either edge order. The built-in is undefined when edge0 >= edge1, and the
// effects lean on the falling form (smoothstep(r, 0.0, d)) everywhere: NVIDIA follows the clamp
// formula, but an AMD Radeon returned 1 outside the falling range, so every mote cell on the
// view ray added its full light and the swamp spores washed the whole screen out to white.
// Every fx shader includes this file before its first use, so the macro covers them all.
// The lite chain supplies a single black pixel.
vec3 hbBloom(sampler2D source, vec2 uv) {
    vec2 size = vec2(textureSize(source, 0));
    vec2 p = clamp(uv * size * 0.5, vec2(0.5), ceil(size * 0.5) - 0.5);
    return textureLod(source, p / size, 0.0).rgb;
}

float hbSmoothstep(float a, float b, float x) {
    if (a == b) return step(a, x);
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

vec2 hbSmoothstep(float a, float b, vec2 x) {
    if (a == b) return step(a, x);
    vec2 t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

vec3 hbSmoothstep(float a, float b, vec3 x) {
    if (a == b) return step(a, x);
    vec3 t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

vec2 hbSmoothstep(vec2 a, vec2 b, vec2 x) {
    return vec2(hbSmoothstep(a.x, b.x, x.x), hbSmoothstep(a.y, b.y, x.y));
}

vec3 hbSmoothstep(vec3 a, vec3 b, vec3 x) {
    return vec3(hbSmoothstep(a.x, b.x, x.x), hbSmoothstep(a.y, b.y, x.y), hbSmoothstep(a.z, b.z, x.z));
}

#define smoothstep(a, b, x) hbSmoothstep(a, b, x)

// The two-argument pow is undefined for negative bases, even for exponent 2.
float hbSquare(float x) { return x * x; }

// Adjacent depth samples can coincide at strip boundaries or on a flat depth clear.
vec3 hbNormal(vec3 v) {
    return dot(v, v) > 0.0 ? normalize(v) : vec3(0.0);
}

const float PI = 3.14159265;
const float TAU = 6.28318531;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float hash13(vec3 p3) {
    p3 = fract(p3 * 0.1031);
    p3 += dot(p3, p3.zyx + 31.32);
    return fract((p3.x + p3.y) * p3.z);
}

vec2 hash22(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}

float vnoise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1.0, 0.0)), u.x),
               mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), u.x), u.y);
}

float vnoise3(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    vec3 u = f * f * (3.0 - 2.0 * f);
    float a = mix(mix(hash13(i), hash13(i + vec3(1, 0, 0)), u.x), mix(hash13(i + vec3(0, 1, 0)), hash13(i + vec3(1, 1, 0)), u.x), u.y);
    float b = mix(mix(hash13(i + vec3(0, 0, 1)), hash13(i + vec3(1, 0, 1)), u.x), mix(hash13(i + vec3(0, 1, 1)), hash13(i + vec3(1, 1, 1)), u.x), u.y);
    return mix(a, b, u.z);
}

float fbm2(vec2 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * vnoise2(p);
        p = p * 2.03 + vec2(17.1, 9.2);
        a *= 0.5;
    }
    return s;
}

/** Distance to the nearest cell point (Worley), and that cell's random id. */
vec2 worley(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    float best = 8.0;
    float id = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 g = vec2(float(x), float(y));
            vec2 o = hash22(i + g);
            float d = length(g + o - f);
            if (d < best) {
                best = d;
                id = hash12(i + g + 7.0);
            }
        }
    }
    return vec2(best, id);
}

mat2 rot2(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat2(c, s, -s, c);
}

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

/** Soft additive blend that does not blow out to white too fast. */
vec3 screenAdd(vec3 base, vec3 light) {
    return 1.0 - (1.0 - base) * (1.0 - clamp(light, 0.0, 1.0)) + max(light - 1.0, 0.0) * 0.25;
}
#endif
