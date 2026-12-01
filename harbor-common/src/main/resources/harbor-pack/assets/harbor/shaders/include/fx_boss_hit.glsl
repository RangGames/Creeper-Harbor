#ifndef HARBOR_FX_BOSS_HIT_GLSL
#define HARBOR_FX_BOSS_HIT_GLSL

// Hit feedback of the boss page (Harbor-Boss HitFeedback, proposed). Needs fx_bus and fx_common.
//
// World pass: a flash, star streaks, an expanding shell and sparks at the two latest harpoon hit
// points (IMPACT_BASE..), sized and colored by the hit kind (normal, weak point, armor clang, big
// impact). Screen pass: the heavy stagger (groggy start, SL_ST_STAGGER: zoom punch, white flash,
// a few frames of high contrast monochrome when the impact option is on) and this viewer's combo
// rank flash (SL_ST_COMBO, SL_COMBO_TIER: an edge glow in the rank color).

vec3 bhKindColor(int kind, vec3 primary) {
    if (kind == HIT_WEAK) return vec3(1.0, 0.8, 0.32);
    if (kind == HIT_ARMOR) return vec3(0.72, 0.84, 1.0);
    if (kind == HIT_BIG) return mix(primary, vec3(1.0), 0.4);
    return mix(vec3(1.0, 0.96, 0.88), primary, 0.25);
}

float bhLife(int kind) {
    if (kind == HIT_BIG) return 16.0;
    if (kind == HIT_WEAK) return 11.0;
    if (kind == HIT_ARMOR) return 6.0;
    return 8.0;
}

float bhSize(int kind) {
    if (kind == HIT_BIG) return 2.4;
    if (kind == HIT_WEAK) return 1.35;
    if (kind == HIT_ARMOR) return 0.6;
    return 0.9;
}

/** Additive light of the harpoon hit points (world pass). intensity 1 draws fewer sparks. */
vec3 bossHitWorld(sampler2D b, vec3 ro, vec3 rd, float tScene, float now, vec3 primary, float intensity) {
    vec3 add = vec3(0.0);
    vec3 up0 = abs(rd.y) < 0.95 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 ux = normalize(cross(rd, up0));
    vec3 uy = cross(ux, rd);
    for (int i = 0; i < IMPACT_MAX; i++) {
        int base = IMPACT_BASE + i * IMPACT_STRIDE;
        int raw = busU(b, base + IM_KIND);
        int kind = raw & 15;
        if (kind == 0) continue;
        float age = busAge(b, base + IM_START, now);
        float life = bhLife(kind);
        if (age >= life) continue;
        vec3 p = vec3(busPos(b, base + IM_X), busPos(b, base + IM_Y), busPos(b, base + IM_Z));
        float t = dot(p - ro, rd);
        if (t <= 0.1) continue;
        // The point sits on the hitbox surface: let it show through the body a little
        float occl = t > tScene + 0.8 ? exp(-(t - tScene - 0.8) * 1.5) : 1.0;
        if (occl < 0.01) continue;
        float power = float((raw >> 8) & 255) / 255.0;
        float k = age / life;
        float size = bhSize(kind) * (0.65 + 0.7 * power);
        vec3 col = bhKindColor(kind, primary);
        vec3 q3 = ro + rd * t - p;
        vec2 q = vec2(dot(q3, ux), dot(q3, uy));
        float d = length(q);
        // Thin features stay at least a couple of pixels wide far away
        float thin = max(0.03 * size, t * 0.0025);
        float seed = float(busU(b, base + IM_START) % 61) * 1.7;

        // Core flash: white hot for the first ticks
        float core = exp(-d * d / (size * size * 0.035)) * exp(-age / 1.6);
        // Star streaks, longer and finer on an armor clang
        float rays = kind == HIT_ARMOR ? 5.0 : 3.0;
        float sharp = kind == HIT_ARMOR ? 70.0 : 28.0;
        float ang = atan(q.y, q.x);
        float star = pow(abs(cos(ang * rays + seed)), sharp);
        float reach = size * (0.35 + 1.1 * (1.0 - (1.0 - k) * (1.0 - k)));
        float streak = star * smoothstep(reach, reach * 0.1, d) * (1.0 - k) * (1.0 - k);
        // Expanding shell
        float shellR = size * (0.12 + 0.95 * (1.0 - (1.0 - k) * (1.0 - k)));
        float shell = exp(-abs(d - shellR) / thin * 0.5) * (1.0 - k) * (kind == HIT_ARMOR ? 0.25 : 1.0);
        // Sparks thrown outward in the view plane, falling a little
        float sparks = 0.0;
        int n = intensity >= 2.0 ? (kind == HIT_BIG ? 14 : 9) : 4;
        for (int j = 0; j < 14; j++) {
            if (j >= n) break;
            vec2 h = hash22(vec2(seed + float(j) * 3.1, float(i) + 7.0));
            float a = h.x * TAU;
            float speed = size * (0.9 + 1.4 * h.y);
            vec2 sp = vec2(cos(a), sin(a)) * speed * k - vec2(0.0, 0.9 * size * k * k);
            vec2 vel = vec2(cos(a), sin(a)) * speed - vec2(0.0, 1.8 * size * k);
            // A short streak along the spark's motion
            vec2 tail = sp - vel * 0.08;
            vec2 pa = q - tail;
            vec2 ba = sp - tail;
            float hseg = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-5), 0.0, 1.0);
            float sd = length(pa - ba * hseg);
            sparks += smoothstep(thin * 1.6, thin * 0.3, sd) * (1.0 - k) * (0.6 + 0.4 * hseg);
        }
        float glow = core * 2.6 + streak * 1.3 + shell * 0.7 + sparks * 0.9;
        add += mix(col, vec3(1.0), core * 0.6) * glow * occl * (0.55 + 0.6 * power);
    }
    return add;
}

/** Zoom punch of a heavy stagger (0..1, screen pass; scale with the camera option). */
float bossStaggerPunch(sampler2D b, float now) {
    float age = busAge(b, SL_ST_STAGGER, now);
    return exp(-age / 5.0) * step(age, 30.0);
}

vec3 bhRankColor(int rank) {
    if (rank <= 1) return vec3(0.55, 0.62, 0.75);
    if (rank == 2) return vec3(0.35, 0.95, 0.55);
    if (rank == 3) return vec3(0.3, 0.75, 1.0);
    if (rank == 4) return vec3(0.75, 0.45, 1.0);
    if (rank == 5) return vec3(1.0, 0.78, 0.25);
    return vec3(1.0, 0.45, 0.7);
}

/**
 * Stagger flash and monochrome frames, and this viewer's combo rank flash (screen pass). flashes =
 * the camera option scale (0 = off), impactFrames = impact option on at full intensity.
 */
vec3 bossHitScreen(sampler2D b, vec3 color, float now, float rad, float fade, float flashes, bool impactFrames, vec3 primary) {
    float stag = busAge(b, SL_ST_STAGGER, now);
    if (stag < 40.0) {
        if (impactFrames && stag < 4.0) {
            float l = luma(color);
            vec3 mono = vec3(smoothstep(0.18, 0.55, l));
            color = mix(color, mix(mono, mono * (primary * 0.5 + 0.6), 0.3), 0.85 * fade);
        }
        float vig = smoothstep(0.3, 1.1, rad);
        color = mix(color, color * 0.35, vig * exp(-stag / 10.0) * 0.6 * fade);
        color += mix(primary, vec3(1.0), 0.6) * exp(-stag / 2.5) * 0.35 * flashes * fade;
    }
    float combo = busAge(b, SL_ST_COMBO, now);
    if (combo < 24.0 && flashes > 0.0) {
        int tier = busU(b, SL_COMBO_TIER);
        vec3 col = bhRankColor(tier);
        float edge = smoothstep(0.5, 1.15, rad);
        float pulse = exp(-combo / 5.0);
        float sweep = exp(-abs(rad - (0.25 + combo / 24.0 * 1.0)) * 9.0) * (1.0 - combo / 24.0);
        color += col * (edge * pulse * (0.22 + 0.05 * float(tier)) + sweep * 0.12) * flashes * fade;
    }
    return color;
}
#endif
