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
        float arm = exp(-hbSquare((av - r) / w));
        float skirt = exp(-hbSquare((av - r + w * 1.8) / (w * 2.6))) * 0.35;
        float broken = smoothstep(0.2, 0.7, n + 0.45 - 0.5 * a / water);
        c += (arm + skirt) * broken * life;
        // Prop wash: churned foam cells along the centre line, settling within a second
        float wash = exp(-hbSquare(av / (beam * 0.7 + 0.045 * a))) * exp(-a / 20.0);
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
// Short-lived, vessel-relative snapshots. Both seats use the same world-space front.
const int HB_BREAKER = 14;
const int HB_MAELSTROM = 15;

void harborHazard(ShFx f, Scene s, inout vec3 color) {
    if (s.underwater || f.age >= f.ticks) return;
    vec3 o = s.ro - f.p;
    vec3 ray = s.rd;
    float opacity = (1.0 - smoothstep(0.54, 1.0, f.prog)) * (s.intensity < 2.0 ? 0.70 : 0.97);
    float phase = s.now * (TAU / 240.0);
    float power = clamp(f.aux, 0.0, 1.0);
    vec3 deep = vec3(0.012,0.071,0.118);
    vec3 reef = vec3(0.018,0.409,0.432);
    vec3 foam = vec3(0.78,0.95,0.96);
    if (f.kind == HB_BREAKER) {
        // A curved sheet traced from the base to its overhanging lip.
        vec2 across = vec2(-f.dir.y, f.dir.x);
        vec2 normal = across + .21*f.dir;
        float origin = dot(o.xz,normal), slope = dot(ray.xz,normal);
        float peak = 2.8*power;
        float t = 1e5;
        // Intersect each section exactly, including the curl seen edge-on from the deck.
        const vec2 profile[5] = vec2[5](vec2(-1.2,0.),vec2(-.37,.38),
            vec2(0.,.72),vec2(-.16,.93),vec2(-.85,1.22));
        for (int i=0;i<4;i++) {
            vec2 a=profile[i], b=profile[i+1];
            float rate=(b.x-a.x)/((b.y-a.y)*peak);
            float denom=slope-ray.y*rate;
            if(abs(denom)<.0001) continue;
            float hit=(a.x-origin+(o.y-a.y*peak)*rate)/denom;
            float height=o.y+ray.y*hit;
            if(hit>.2 && height>=a.y*peak && height<=b.y*peak) t=min(t,hit);
        }
        float along = dot(o.xz + ray.xz*t, f.dir);
        if (t>28.0) return;
        float y=o.y + t*ray.y;
        if (t<0.2 || t>s.tScene+0.04 || abs(along)>f.size || y<0.0 || y>peak+0.7) return;
        vec2 q = floor(vec2(along,y)*12.0)/12.0;
        vec3 n=noiseTex(q*vec2(.14,.21)+vec2(phase*.031,-phase*.15)).rgb;
        float crest = peak * (1.0 - pow(abs(along)/f.size,2.0)) *
            (.95+.065*sin(2.6*along+phase*3.0)+.19*(n.r-.5));
        float lip=crest-y;
        float mask=smoothstep(-.045,.035,lip)*smoothstep(0.0,.34,crest);
        float h=clamp(y/max(.05,crest),0.0,1.0);
        float streak=noiseTex(vec2(q.x*.32+sin(h*4.0)*.04,q.y*.056-phase*.05)).b;
        vec3 body=mix(deep,reef,clamp(.14+h*.62+streak*.54-n.g*.34,0.0,1.0));
        body+=vec3(.01,.21,.22)*smoothstep(.54,.84,streak)*sin(h*3.14);
        float froth=noiseTex(q*vec2(.72,.63)-vec2(0.,phase*.23)).g;
        float white=1.0-smoothstep(.04,.22,lip-.41*n.g*n.r-.28*froth+.10);
        white=max(white,.58*(1.0-smoothstep(.0,.20,y+n.b*.17)));
        color=mix(color,mix(body,foam,white),opacity*mask*smoothstep(0.0,.26,y+.08));
    } else {
        float t=rayPlaneY(s,f.p.y);
        if (t<=0.0 || t>s.tScene+.14 || t>35.0) return;
        vec2 delta=o.xz+ray.xz*t;
        float r=length(delta)/f.size;
        if(r>=1.0) return;
        // Trace the inner wall below the waterline to give the funnel a far and a near rim.
        vec2 q=delta/f.size;
        vec2 drift=ray.xz*min(1.35,.48/max(.18,-ray.y));
        float lo=0.0,hi=1.0;
        for(int i=0;i<6;i++){
            float k=(lo+hi)*.5;
            float wall=1.0-smoothstep(.08,.85,length(q+drift*k));
            if(k<wall) lo=k; else hi=k;
        }
        q+=drift*lo;
        float d=length(q);
        float angle=atan(q.y,q.x+.00001);
        float swirl=angle*3.0+10.0*d-phase*9.0;
        vec2 tex=floor(q*58.0)/58.0;
        vec3 n=noiseTex(tex*.8+vec2(sin(angle+phase),cos(angle+phase))*.08).rgb;
        float ridge=.5+.5*cos(swirl+(n.r-.5)*3.0);
        float white=smoothstep(.76,.99,ridge)*smoothstep(.24,.63,n.b+.23*n.g);
        float rim=1.0-smoothstep(.01,.085,abs(d-.82+.06*(n.g-.5)));
        vec3 body=mix(deep,reef,clamp(.09+ridge*.48+n.r*.38,0.0,1.0));
        body=mix(body,foam,max(white,rim*n.r*.78));
        body*=.14+.86*smoothstep(.05,.71,d);
        color=mix(color,body,(1.0-smoothstep(.76,1.0,r))*opacity*(.65+.35*power));
    }
}

#endif
