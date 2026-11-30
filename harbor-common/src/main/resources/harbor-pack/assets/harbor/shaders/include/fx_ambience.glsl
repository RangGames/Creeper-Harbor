#ifndef HARBOR_FX_AMBIENCE_GLSL
#define HARBOR_FX_AMBIENCE_GLSL
#include <harbor:fx_generic.glsl>

// Shared layer of Harbor-World region ambience (sky, fog, water, time of day).
// Block: SH_AMB_BASE .. + SH_AMB_SIZE (flag SH_F_AMBIENCE while it holds data).
// Kinds: SH_K_AMBIENCE_FIRST .. SH_K_AMBIENCE_LAST of the effect table.
// Called by post/fx_layers.fsh (world) and post/fx_overlay.fsh (screen); keep each function cheap
// when the block is empty and no effect of the domain runs.

/** Bends the view (added to the screen uv before the scene is sampled). */
void ambienceRefract(sampler2D bus, Scene s, inout vec2 refr) {
}

/** Scene block effects: change color (tint, fog, sky) or add light to add. */
void ambienceWorld(sampler2D bus, Scene s, inout vec3 color, inout vec3 add) {
}

/** One effect row of a domain kind. True when it was drawn here. */
bool ambienceEffect(ShFx f, Scene s, inout vec3 color, inout vec3 add) {
    return false;
}

/** Screen space pass (after bloom): vignettes, overlays, grades. */
void ambienceScreen(sampler2D bus, Scene s, float aspect, inout vec3 color) {
}
#endif
