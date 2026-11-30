#ifndef HARBOR_FX_FISHING_GLSL
#define HARBOR_FX_FISHING_GLSL
#include <harbor:fx_generic.glsl>

// Shared layer of Harbor-Fishing (casting, bite, fight, catch).
// Block: SH_FISH_BASE .. + SH_FISH_SIZE (flag SH_F_FISHING while it holds data).
// Kinds: SH_K_FISHING_FIRST .. SH_K_FISHING_LAST of the effect table.
// Called by post/fx_layers.fsh (world) and post/fx_overlay.fsh (screen); keep each function cheap
// when the block is empty and no effect of the domain runs.

/** Bends the view (added to the screen uv before the scene is sampled). */
void fishingRefract(sampler2D bus, Scene s, inout vec2 refr) {
}

/** Scene block effects: change color (tint, fog, sky) or add light to add. */
void fishingWorld(sampler2D bus, Scene s, inout vec3 color, inout vec3 add) {
}

/** One effect row of a domain kind. True when it was drawn here. */
bool fishingEffect(ShFx f, Scene s, inout vec3 color, inout vec3 add) {
    return false;
}

/** Screen space pass (after bloom): vignettes, overlays, grades. */
void fishingScreen(sampler2D bus, Scene s, float aspect, inout vec3 color) {
}
#endif
