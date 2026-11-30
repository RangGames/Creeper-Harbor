#ifndef HARBOR_FX_HUD_GLSL
#define HARBOR_FX_HUD_GLSL
#include <harbor:fx_generic.glsl>

// Screen HUD drawn by the overlay pass in place of vanilla looking UI (boss bar, player bars,
// gauges, combo/rank, result cards). Block: SH_HUD_BASE .. + SH_HUD_SIZE (flag SH_F_HUD).
// Art and glyphs come from the HUD atlas (textures/effect/fx_hud.png, sampler Hud). Overlay pass
// only: drawn last, above impact frames, so it stays readable.
uniform sampler2D HudSampler;

/** Draws the HUD over the finished frame. */
void hudScreen(sampler2D bus, Scene s, float aspect, inout vec3 color) {
}
#endif
