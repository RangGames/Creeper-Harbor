#ifndef HARBOR_FX_SCENE_GLSL
#define HARBOR_FX_SCENE_GLSL
#include <harbor:fx_bus.glsl>
#include <harbor:fx_shared.glsl>
#include <harbor:fx_common.glsl>

// Tileable 256x256 noise (textures/effect/fx_noise.png): r = fbm value noise, g = cell distance
// (caustics, foam), b = second fbm, a = white noise. Sample with wrapping uvs (fract).
uniform sampler2D NoiseSampler;

vec4 noiseTex(vec2 uv) {
    return texture(NoiseSampler, fract(uv));
}

// Per pixel scene for the shared layers: the world position of what the pixel shows (rebuilt from
// the depth buffer and the camera matrices the bus exports), relative to the shared page origin,
// so effects sit in the real world. Every domain include receives this struct.
struct Scene {
    vec2 uv;
    vec2 ndc;
    vec3 ro;          // camera position (relative to the page origin)
    vec3 rd;          // view ray direction
    vec3 wp;          // scene position (far along rd for the sky)
    float tScene;     // distance to the scene (1e9 for the sky)
    vec3 n;           // scene normal (faces the camera)
    bool sky;
    bool surface;     // upward facing (ground, deck, water)
    float px;         // world size of one pixel at the scene (for anti-aliasing)
    float now;        // client game time mod 24000 with partial tick (same clock as stamps)
    int flags;        // SH_FLAGS
    float intensity;  // 1 = reduced, 2 = full
    int options;      // graphics options (SH_O_* bits, /설정): see sceneOpt
    float fade;       // 1 while the page is fresh, fades out when it goes stale
    float waterY;     // water surface height near the viewer
    vec3 eye;         // viewer eye as the server last saw it
    bool underwater;
    mat4 vp;          // takes positions relative to the page origin
    mat4 invVP;       // camera-relative (add the camera offset to its results)
};

vec3 sceneUnproject(mat4 invVP, vec2 ndc, float z) {
    vec4 p = invVP * vec4(ndc, z, 1.0);
    return p.xyz / p.w;
}

/** Screen position (0..1, z = clip w > 0 when in front) of a point relative to the origin. */
vec3 sceneProject(Scene s, vec3 p) {
    vec4 c = s.vp * vec4(p, 1.0);
    return vec3(c.xy / max(c.w, 1e-4) * 0.5 + 0.5, c.w);
}

// Decoded once per screen by post/fx_scene.vsh (fragment shaders of the shared layers only)
layout(location = 1) flat in mat4 fxInvVP;
layout(location = 5) flat in vec4 fxCam;
layout(location = 6) flat in vec4 fxMisc;
layout(location = 7) flat in vec4 fxEye;
layout(location = 8) in vec4 fxNearH;
layout(location = 9) in vec4 fxMidH;
layout(location = 10) flat in mat4 fxVP;
layout(location = 14) flat in ivec4 fxMasks;

/**
 * Builds the scene for this pixel. False when the shared page is not live or too stale, or the
 * camera export is missing (then the layers draw nothing).
 */
bool sceneCamera(vec2 texCoord, float gameTime, out Scene s) {
    s.uv = texCoord;
    s.ndc = texCoord * 2.0 - 1.0;
    if (fxCam.w < 0.5) return false;
    s.fade = fxMisc.x;
    s.intensity = fxMisc.y;
    s.options = int(fxEye.w + 0.5);
    s.flags = int(fxMisc.z + 0.5);
    s.waterY = fxMisc.w;
    s.underwater = (s.flags & SH_F_UNDERWATER) != 0;
    s.eye = fxEye.xyz;
    s.now = gameTime * 24000.0;
    s.invVP = fxInvVP;
    s.vp = fxVP;
    vec3 camRel = fxCam.xyz;
    vec3 near = fxNearH.xyz / fxNearH.w;
    vec3 mid = fxMidH.xyz / fxMidH.w;
    s.rd = normalize(mid - near);
    s.ro = camRel + near;
    return true;
}

bool sceneSetup(sampler2D depthTex, vec2 texCoord, float gameTime, out Scene s) {
    if (!sceneCamera(texCoord, gameTime, s)) return false;
    vec3 camRel = fxCam.xyz;
    float depth = texture(depthTex, texCoord).r;
    s.sky = depth <= 0.0;
    s.wp = s.sky ? s.ro + s.rd * 4096.0 : sceneUnproject(s.invVP, s.ndc, depth) + camRel;
    s.tScene = s.sky ? 1.0e9 : length(s.wp - s.ro);
    vec3 n = hbNormal(cross(dFdx(s.wp), dFdy(s.wp)));
    if (dot(n, s.rd) > 0.0) n = -n;
    s.n = n;
    s.surface = !s.sky && n.y > 0.45;
    s.px = clamp(length(fwidth(s.wp.xz)), 0.0, 1.0);
    return true;
}

/** Whether the viewer has a graphics option on (SH_O_* bit; /설정 turns parts off on weak PCs). */
bool sceneOpt(Scene s, int bit) {
    return (s.options & bit) != 0;
}

/** Ray from the camera to the closest point of a vertical line through p.xz: (ray t, distance). */
vec2 rayToVertical(Scene s, vec2 pxz) {
    vec2 o = s.ro.xz - pxz;
    vec2 d = s.rd.xz;
    float dd = max(dot(d, d), 1e-6);
    float t = max(-dot(o, d) / dd, 0.0);
    return vec2(t, length(o + d * t));
}

/** Ray from the camera to the closest point to p: (ray t, distance). */
vec2 rayToPoint(Scene s, vec3 p) {
    float t = max(dot(p - s.ro, s.rd), 0.0);
    return vec2(t, length(s.ro + s.rd * t - p));
}

/** Where the view ray crosses the horizontal plane y (t < 0 when it does not). */
float rayPlaneY(Scene s, float y) {
    if (abs(s.rd.y) < 1e-5) return -1.0;
    return (y - s.ro.y) / s.rd.y;
}
#endif
