#ifndef HARBOR_FX_WAKE_GLSL
#define HARBOR_FX_WAKE_GLSL
#include <harbor:fx_scene.glsl>

// Ship wake (SH_K_WAKE, Harbor-World ShipFx, proposed). One row is one piece of a ship's track:
// p = the stern when the piece started, dir = course, aux = full piece length, style = the emit
// period in ticks (the piece grows to aux over it, following the ship), size = half beam, ticks =
// how long the water keeps the foam. Water the stern passed at some moment has its own age: the
// foam lines at the Kelvin angle move outward with that age, so pieces chained end to end draw one
// continuous V that bends with the track. The newest piece (still growing) also draws the hull side
// wash and the bow wave. Foam is painted, not added: it takes the water's light (no glow at night).

const float WAKE_KELVIN = 0.36;   // tan(19.5 deg): arm spread per block sailed
const float WAKE_HULL = 3.4;      // hull length in half beams (bow wave placement)

/** Half width of the hull footprint at hu blocks ahead of the stern (blunt stern, pointed bow). */
float wakeHullHalf(float hu, float beam, float hullLen) {
    float t = clamp(hu / hullLen, 0.0, 1.0);
    return beam * sqrt(clamp((1.0 - t) / 0.45, 0.0, 1.0)) * mix(0.9, 1.0, smoothstep(0.0, 0.2, t));
}

/** Foam coverage 0..1 of one wake row at this pixel. */
float drawWake(ShFx f, Scene s) {
    if (!s.surface || abs(s.wp.y - f.p.y) > 0.4) return 0.0;
    float period = max(float(f.style), 1.0);
    float full = max(f.aux, 0.05);
    float speed = full / period;
    float L = full * clamp(f.age / period, 0.0, 1.0);
    float beam = max(f.size, 0.3);
    float hullLen = beam * WAKE_HULL;
    bool head = f.age < period + 1.0;
    vec2 q = s.wp.xz - f.p.xz;
    float u = dot(q, f.dir);
    float v = q.x * f.dir.y - q.y * f.dir.x;
    float av = abs(v);
    float reach = beam + WAKE_KELVIN * speed * f.ticks + 1.0;
    float far = head ? L + hullLen + beam * 1.5 : L + 0.4;
    if (u < -0.4 || u > far || av > reach) return 0.0;
    // Slow ships leave a faint wake, fast ones a bright one
    float sp = clamp(speed / 0.45, 0.2, 1.0);
    float n = noiseTex(s.wp.xz * 0.19 + vec2(s.now * 0.003, 0.0)).r;
    float c = 0.0;
    // ------------------------------------------------ The track behind the stern
    float ends = smoothstep(-0.2, 0.2, u) * (1.0 - smoothstep(L - 0.2, L + 0.2, u));
    if (ends > 0.0) {
        float a = max(f.age - u / max(speed, 1e-3), 0.0);
        float life = 1.0 - smoothstep(0.3, 1.0, a / f.ticks);
        float r = beam * 0.85 + WAKE_KELVIN * speed * a;
        float w = 0.09 + 0.014 * a + s.px;
        // Kelvin arms: a crisp outer line with a softer inner skirt, broken up as they age
        float arm = exp(-pow((av - r) / w, 2.0));
        float skirt = exp(-pow((av - r + w * 1.8) / (w * 2.6), 2.0)) * 0.35;
        float broken = smoothstep(0.2, 0.7, n + 0.45 - 0.5 * a / f.ticks);
        c += (arm + skirt) * broken * life;
        // Prop wash: churned foam cells along the centre line, settling within a second
        float wash = exp(-pow(av / (beam * 0.7 + 0.045 * a), 2.0)) * exp(-a / 20.0);
        vec2 cell = worley(s.wp.xz * 2.4 + vec2(s.now * 0.012, -s.now * 0.007));
        float churn = 1.0 - smoothstep(0.08, 0.42, cell.x);
        c += wash * (0.3 + 0.7 * churn) * 0.85;
        // Transverse crests inside the V
        float inside = 1.0 - smoothstep(r - w, r + w, av);
        float crest = pow(0.5 + 0.5 * sin((u - speed * f.age) * 2.4), 8.0);
        c += inside * crest * 0.16 * life * (1.0 - wash);
        c *= ends;
    }
    // ------------------------------------------------ Hull side wash and bow wave
    if (head) {
        float hu = u - L;
        float hullW = wakeHullHalf(hu, beam, hullLen);
        if (hu > -0.05 && hu < hullLen && av < hullW * 0.96) return 0.0;  // under the hull
        float along = clamp(hu / hullLen, 0.0, 1.0);
        // The bow wave and side wash need way on: a slow or stopping boat makes none
        float way = smoothstep(0.12, 0.3, speed);
        if (way > 0.0 && hu > -0.3 && hu < hullLen + beam) {
            // Water pushed aside: a band hugging the hull, thicker toward the bow
            float off = av - hullW - 0.1 - 0.18 * along;
            float band = exp(-pow(off / (0.09 + 0.1 * along + s.px), 2.0));
            c += band * smoothstep(0.25, 0.65, n + 0.3) * mix(0.55, 1.0, along) * step(hu, hullLen) * way;
            // Bow crest: a crescent of white water just ahead of the stem
            vec2 b = vec2(hu - hullLen + 0.1, v);
            float d = length(b);
            float front = smoothstep(-0.35, 0.25, b.x / max(d, 1e-3));
            float crest = exp(-pow((d - beam * 0.45 - 0.12) / (0.11 + s.px), 2.0));
            float spray = smoothstep(0.35, 0.8, vnoise2(vec2(atan(b.y, b.x) * 6.0, s.now * 0.25)));
            c += crest * front * (0.75 + 0.5 * spray) * way;
        }
    }
    return clamp(c * sp, 0.0, 1.0) * (1.0 - smoothstep(0.8, 1.0, f.prog));
}

/** Paints a wake row over the water (foam takes the light of the water under it). */
void wakePaint(ShFx f, Scene s, inout vec3 color) {
    float cover = drawWake(f, s);
    if (cover <= 0.0) return;
    vec3 foam = mix(f.col, vec3(1.0), 0.2);
    float light = clamp(luma(color) * 2.4 + 0.06, 0.08, 1.0);
    color = mix(color, foam * light, cover * 0.85);
}
#endif
