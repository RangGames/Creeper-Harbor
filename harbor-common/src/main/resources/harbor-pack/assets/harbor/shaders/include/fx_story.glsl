#ifndef HARBOR_FX_STORY_GLSL
#define HARBOR_FX_STORY_GLSL
#include <harbor:fx_generic.glsl>

// Shared layer of story moments (lighthouse, cutscenes, treasure).
// Block: SH_STORY_BASE .. + SH_STORY_SIZE (flag SH_F_STORY while it holds data).
// Kinds: SH_K_STORY_FIRST .. SH_K_STORY_LAST of the effect table.
// Called by post/fx_layers.fsh (world) and post/fx_overlay.fsh (screen); keep each function cheap
// when the block is empty and no effect of the domain runs.

/** Bends the view (added to the screen uv before the scene is sampled). */
void storyRefract(sampler2D bus, Scene s, inout vec2 refr) {
}

/** Scene block effects: change color (tint, fog, sky) or add light to add. */
void storyWorld(sampler2D bus, Scene s, inout vec3 color, inout vec3 add) {
}

/** One effect row of a domain kind. True when it was drawn here. */
bool storyEffect(ShFx f, Scene s, inout vec3 color, inout vec3 add) {
    return false;
}

/** Screen space pass (after bloom): vignettes, overlays, grades. */
void storyScreen(sampler2D bus, Scene s, float aspect, inout vec3 color) {
}
#endif
