#ifndef HARBOR_FX_WAKE_GLSL
#define HARBOR_FX_WAKE_GLSL
#include <harbor:fx_scene.glsl>

// Ship wake (SH_K_WAKE, Harbor-World ShipFx, proposed). One row is one piece of a ship's track:
// p = the stern when the piece started, dir = course, aux = full piece length, style = the emit
// period in ticks (the piece grows to aux over it, following the ship), size = half beam, ticks =
// the row's life: how long the water keeps the foam plus WAKE_OVERRUN periods. Water the stern
// passed at some moment has its own age: the foam lines at the Kelvin angle move outward with that
// age, so pieces chained end to end draw one continuous V that bends with the track.
// Seamless chaining: pieces reach a little past both ends and the layers pass keeps the strongest
// piece per pixel (no double painting at the joints), a piece keeps growing up to WAKE_OVERRUN
// periods so a late next piece leaves no gap behind the stern, and a row lives until its newest
// water has faded (no piece vanishing as a block). The bow is spray particles (ShipFx), not foam
// on the water; the newest piece only keeps the water under the hull clear.
// Foam is painted, not added: it takes the water's light (no glow at night).

const float WAKE_OVERRUN = 1.5;   // a piece grows this many emit periods at most (mirrors ShipFx)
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
    float L = full * clamp(f.age / period, 0.0, WAKE_OVERRUN);
    float water = max(f.ticks - period * WAKE_OVERRUN, 1.0);
    float beam = max(f.size, 0.3);
    float hullLen = beam * WAKE_HULL;
    bool head = f.age < period * WAKE_OVERRUN + 1.0;
    vec2 q = s.wp.xz - f.p.xz;
    float u = dot(q, f.dir);
    float v = q.x * f.dir.y - q.y * f.dir.x;
    float av = abs(v);
    float reach = beam + WAKE_KELVIN * speed * water + 1.0;
    float far = head ? L + hullLen : L + 0.7;
    if (u < -0.7 || u > far || av > reach) return 0.0;
    // Keep the water under the hull clear (the track reaches a little past the stern)
    if (head) {
        float hu = u - L;
        if (hu > -0.05 && hu < hullLen && av < wakeHullHalf(hu, beam, hullLen) * 0.96) return 0.0;
    }
    // Slow ships leave a faint wake, fast ones a bright one
    float sp = clamp(speed / 0.45, 0.2, 1.0);
    float n = noiseTex(s.wp.xz * 0.19 + vec2(s.now * 0.003, 0.0)).r;
    float c = 0.0;
    // Track behind the stern, reaching past both ends so neighbouring pieces overlap
    float ends = smoothstep(-0.7, -0.3, u) * (1.0 - smoothstep(L + 0.3, L + 0.7, u));
    if (ends > 0.0) {
        float a = max(f.age - u / max(speed, 1e-3), 0.0);
        float life = 1.0 - smoothstep(0.3, 1.0, a / water);
        float r = beam * 0.85 + WAKE_KELVIN * speed * a;
        float w = 0.09 + 0.014 * a + s.px;
        // Kelvin arms: a crisp outer line with a softer inner skirt, broken up as they age
        float arm = exp(-pow((av - r) / w, 2.0));
        float skirt = exp(-pow((av - r + w * 1.8) / (w * 2.6), 2.0)) * 0.35;
        float broken = smoothstep(0.2, 0.7, n + 0.45 - 0.5 * a / water);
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
    return clamp(c * sp, 0.0, 1.0);
}

/** Paints the wake (strongest piece per pixel, gathered by the caller) over the water. */
void wakePaintCover(float cover, vec3 col, inout vec3 color) {
    if (cover <= 0.0) return;
    vec3 foam = mix(col, vec3(1.0), 0.2);
    float light = clamp(luma(color) * 2.4 + 0.06, 0.08, 1.0);
    color = mix(color, foam * light, cover * 0.85);
}

/** Paints one wake row over the water (callers that do not gather pieces). */
void wakePaint(ShFx f, Scene s, inout vec3 color) {
    wakePaintCover(drawWake(f, s), f.col, color);
}
#endif
