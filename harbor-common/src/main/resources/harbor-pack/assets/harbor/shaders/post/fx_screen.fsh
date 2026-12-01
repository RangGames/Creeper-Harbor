#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <harbor:fx_bus.glsl>
#include <harbor:fx_common.glsl>
#include <harbor:fx_shared.glsl>
#include <harbor:fx_boss_hit.glsl>

// Screen-space boss effects: bloom and light shafts from the boss, shake, hit flashes, mud on the
// screen, weak point bursts, phase shock waves, the final tug-of-war tunnel and the color grade. Presentation intensity 1
// (/낚시 설정) halves the camera-moving parts; the camera option of /설정 (SH_O_CAMERA) turns them off.
uniform sampler2D InSampler;
uniform sampler2D BloomSampler;
uniform sampler2D BusSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

float now;

vec3 sampleCA(vec2 uv, vec2 dir, float amount) {
    vec2 off = dir * amount;
    return vec3(texture(InSampler, uv + off).r, texture(InSampler, uv).g, texture(InSampler, uv - off).b);
}

/** Mud blobs splashed on the screen at a stamp, dripping down and drying out. */
float mudMask(vec2 uv, float aspect, float age, float seed, out vec2 refr) {
    refr = vec2(0.0);
    if (age > 80.0) return 0.0;
    float m = 0.0;
    for (int i = 0; i < 7; i++) {
        float fi = float(i);
        vec2 c = hash22(vec2(seed, fi * 7.3)) * vec2(0.9, 0.8) + vec2(0.05, 0.15);
        float r = 0.06 + 0.11 * hash12(vec2(fi, seed + 2.0));
        c.y -= age * 0.0009 * (0.5 + hash12(vec2(fi, seed)));
        vec2 d = (uv - c) * vec2(aspect, 1.0);
        float edge = vnoise2(d * 18.0 + fi) * 0.35 + vnoise2(d * 45.0) * 0.12;
        float blob = smoothstep(r * (1.0 + edge), r * (0.8 + edge), length(d));
        // A drip trail below each blob
        float drip = smoothstep(0.012, 0.0, abs(d.x + 0.01 * sin(d.y * 40.0))) * step(d.y, 0.0) * step(-r * 2.5 - age * 0.002, d.y) * hash12(vec2(fi, 9.0));
        float b = max(blob, drip * 0.8);
        if (b > m) {
            m = b;
            refr = normalize(d + 1e-4) * 0.01 * b;
        }
    }
    float dry = 1.0 - smoothstep(35.0, 80.0, age);
    float appear = smoothstep(0.0, 2.0, age);
    return m * dry * appear;
}

void main() {
    if (!busLive(BusSampler)) {
        fragColor = vec4(texture(InSampler, texCoord).rgb, 1.0);
        return;
    }
    float stale = texelFetch(BusSampler, ivec2(SL_STALE, 0), 0).r * 255.0;
    float fade = 1.0 - smoothstep(20.0, 60.0, stale);
    now = GameTime * 24000.0;
    int flags = busU(BusSampler, SL_FLAGS);
    float intensity = float((flags >> F_INTENSITY_SHIFT) & 3);
    // Graphics options (/설정, on the shared page): camera effects, light shafts, bloom
    int opts = shOptions(BusSampler);
    bool camFx = (opts & SH_O_CAMERA) != 0;
    float camScale = camFx ? (intensity >= 2.0 ? 1.0 : 0.5) * fade : 0.0;
    ivec2 size = textureSize(InSampler, 0);
    float aspect = float(size.x) / float(size.y);
    vec2 uv = texCoord;
    vec2 center = uv - 0.5;
    float rad = length(center * vec2(aspect, 1.0));

    vec3 primary = rgb565(busU(BusSampler, SL_COLOR_A));
    vec3 warn = rgb565(busU(BusSampler, SL_COLOR_WARN));
    bool tug = (flags & F_TUG) != 0;
    bool weak = (flags & F_WEAK) != 0;
    bool enraged = (flags & F_ENRAGED) != 0;
    float heat = busRatio(BusSampler, SL_HEAT);

    // ------------------------------------------------ Shake
    float shakeAge = busAge(BusSampler, SL_ST_SHAKE, now);
    float shake = busRatio(BusSampler, SL_SHAKE) * exp(-shakeAge / 5.0);
    float roarAge = busAge(BusSampler, SL_ST_ROAR, now);
    shake += 0.35 * exp(-roarAge / 8.0) * step(roarAge, 40.0);
    shake *= camScale;
    if (shake > 0.001) {
        vec2 jitter = vec2(vnoise2(vec2(now * 1.7, 1.0)), vnoise2(vec2(3.0, now * 1.9))) - 0.5;
        uv += jitter * shake * 0.03;
    }

    // ------------------------------------------------ Phase shock wave (distortion ring)
    float phaseAge = busAge(BusSampler, SL_ST_PHASE, now);
    float wave = 0.0;
    if (phaseAge < 24.0) {
        float R = phaseAge / 24.0 * 1.2;
        float ring = exp(-abs(rad - R) * 22.0) * (1.0 - phaseAge / 24.0);
        wave = ring;
        uv += normalize(center + 1e-5) * ring * 0.025 * camScale;
    }

    // ------------------------------------------------ Weak point hit: zoom punch
    float weakHitAge = busAge(BusSampler, SL_ST_WEAK_HIT, now);
    float punch = exp(-weakHitAge / 3.0) * step(weakHitAge, 20.0) * camScale;
    uv = 0.5 + (uv - 0.5) * (1.0 - punch * 0.03);
    // Heavy stagger (groggy start): a harder zoom punch
    uv = 0.5 + (uv - 0.5) * (1.0 - bossStaggerPunch(BusSampler, now) * 0.06 * camScale);

    // ------------------------------------------------ Final tug: radial blur toward the center
    float tugAmt = tug ? (0.25 + 0.75 * heat) : 0.0;
    vec3 color;
    float hitAge = busAge(BusSampler, SL_ST_HIT, now);
    float hit = exp(-hitAge / 4.0) * step(hitAge, 30.0);
    float ca = (0.0015 + hit * 0.008 + wave * 0.01 + tugAmt * 0.004 + punch * 0.006) * camScale;
    if (tugAmt > 0.0 && camScale > 0.0) {
        vec3 acc = vec3(0.0);
        float blur = tugAmt * 0.035 * camScale * smoothstep(0.15, 0.6, rad);
        for (int i = 0; i < 8; i++) {
            float s = 1.0 - blur * float(i) / 7.0;
            acc += sampleCA(0.5 + (uv - 0.5) * s, center, ca);
        }
        color = acc / 8.0;
    } else {
        color = sampleCA(uv, center, ca);
    }

    // ------------------------------------------------ Bloom and light shafts from the boss
    if ((opts & SH_O_BLOOM) != 0) {
        vec3 bloom = texture(BloomSampler, uv).rgb;
        color += bloom * (intensity >= 2.0 ? 0.4 : 0.25);
    }
    if ((flags & F_FIGHT) != 0 && (flags & F_AURA) != 0 && (opts & SH_O_LIGHT_SHAFTS) != 0 && (opts & SH_O_BLOOM) != 0) {
        mat4 vp = busVP(BusSampler);
        vec3 camRel = vec3(busCamBlock(BusSampler) - busOrigin(BusSampler)) - busCamOffset(BusSampler);
        vec3 bossP = vec3(busPos(BusSampler, SL_BOSS_X), busPos(BusSampler, SL_BOSS_Y), busPos(BusSampler, SL_BOSS_Z));
        vec4 clip = vp * vec4(bossP - camRel, 1.0);
        if (clip.w > 0.1) {
            vec2 sp = clip.xy / clip.w * 0.5 + 0.5;
            float onScreen = 1.0 - smoothstep(0.55, 1.4, length((sp - 0.5) * vec2(aspect, 1.0)));
            if (onScreen > 0.0) {
                vec3 auraCol = weak ? vec3(1.0, 0.8, 0.35) : primary;
                vec2 stepUv = (sp - uv) / 24.0 * 0.92;
                vec2 s = uv + stepUv * hash12(gl_FragCoord.xy);
                vec3 acc = vec3(0.0);
                float w = 1.0;
                for (int i = 0; i < 24; i++) {
                    s += stepUv;
                    acc += texture(BloomSampler, s).rgb * w;
                    w *= 0.94;
                }
                float strength = (weak ? 0.9 : 0.5) * (enraged ? 1.2 : 1.0);
                color += acc / 24.0 * mix(auraCol, vec3(1.0), 0.25) * strength * onScreen * fade;
            }
        }
    }

    // ------------------------------------------------ Mud in the face (this viewer only)
    float mudAge = busAge(BusSampler, SL_ST_MUD, now);
    if (mudAge < 80.0) {
        vec2 refr;
        float seed = float(busU(BusSampler, SL_ST_MUD) % 97);
        float m = mudMask(texCoord, aspect, mudAge, seed, refr) * fade;
        if (m > 0.0) {
            vec3 behind = texture(InSampler, uv + refr).rgb;
            vec3 mud = mix(vec3(0.24, 0.15, 0.06), vec3(0.4, 0.27, 0.12), vnoise2(texCoord * 30.0));
            float gloss = pow(clamp(1.0 - length(refr) * 80.0, 0.0, 1.0), 12.0) * 0.25;
            color = mix(color, mix(behind * 0.35, mud, 0.8) + gloss, m);
        }
    }

    // ------------------------------------------------ Color grade and boss mood
    float grade = busRatio(BusSampler, SL_GRADE) * fade;
    if ((flags & F_FIGHT) != 0 && grade > 0.0) {
        float l = luma(color);
        vec3 tinted = mix(color, color * mix(vec3(1.0), primary * 1.4 + 0.3, 0.35), grade);
        // Lift the shadows toward the theme, a touch more contrast
        tinted += primary * (1.0 - smoothstep(0.0, 0.35, l)) * 0.05 * grade;
        tinted = mix(vec3(l), tinted, 1.0 + 0.15 * grade);
        color = mix(color, tinted, grade);
    }
    if (enraged) {
        float beat = camFx ? 0.5 + 0.5 * sin(now * 0.25) : 0.5;
        color = mix(color, color * vec3(1.08, 0.92, 0.88), 0.35 * fade);
        color *= 1.0 - smoothstep(0.45, 1.0, rad) * (0.25 + 0.1 * beat) * fade;
    }

    // ------------------------------------------------ Vignettes and flashes
    float vig = smoothstep(0.35, 1.05, rad);
    // Hit: red rim
    color = mix(color, vec3(0.75, 0.05, 0.03), vig * hit * 0.7 * fade);
    // Weak point open: golden rim breathing, and a burst when it opens
    float weakAge = busAge(BusSampler, SL_ST_WEAK, now);
    if (weak) {
        float breathe = 0.5 + 0.5 * sin(now * 0.5);
        color += vec3(1.0, 0.75, 0.25) * vig * (0.05 + 0.05 * breathe) * fade;
    }
    if (weakAge < 16.0) {
        float burst = exp(-abs(rad - weakAge / 16.0 * 1.3) * 10.0) * (1.0 - weakAge / 16.0);
        color += vec3(1.0, 0.8, 0.35) * burst * 0.3 * fade;
    }
    // Weak point hit: white flash
    color += vec3(1.0, 0.95, 0.8) * punch * 0.12;
    // Phase change: flash in the theme color
    color += primary * wave * 0.25 * fade + primary * exp(-phaseAge / 3.0) * step(phaseAge, 20.0) * 0.08 * fade;
    // Heavy stagger flash and this viewer's combo rank flash
    color = bossHitScreen(BusSampler, color, now, rad, fade, camScale, intensity >= 2.0 && (opts & SH_O_IMPACT) != 0, primary);
    // Ship badly damaged: slow red pulse at the edges
    float hull = busRatio(BusSampler, SL_HULL);
    if ((flags & F_FIGHT) != 0 && hull < 0.3) {
        float danger = (0.3 - hull) / 0.3 * (camFx ? 0.5 + 0.5 * sin(now * 0.3) : 0.5);
        color = mix(color, warn * 0.6, vig * danger * 0.35 * fade);
    }
    // Final tug: tunnel vision with a heartbeat that quickens with the tension
    if (tug) {
        float rate = mix(0.25, 0.7, heat);
        float beat = camFx ? pow(0.5 + 0.5 * sin(now * rate), 8.0) : 0.0;
        float tunnel = smoothstep(mix(0.75, 0.4, heat) - beat * 0.05, 1.1, rad);
        color = mix(color, vec3(0.02, 0.0, 0.0), tunnel * 0.85 * fade);
        color = mix(color, color * vec3(1.15, 0.85, 0.8), heat * 0.4 * fade);
    }
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
