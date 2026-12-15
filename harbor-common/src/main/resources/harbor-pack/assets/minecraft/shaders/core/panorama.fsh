#version 330
#extension GL_ARB_separate_shader_objects : require

// Harbor: the panorama is only seen behind the client's loading screens while on the server
// ("Reconfiguring..." on a server switch, "Loading terrain..." on a world change; the server pack
// blanks their text and position_tex_color / text.vsh hide the reconfigure screen's disconnect
// button). It is one flat deep sea blue so those screens read as part of the move curtain (Core
// MoveCurtain, the story wipe in 0x0B1C2A): under the menu dim (black at alpha 64/255) and the blur
// RGB(15, 37, 56) comes out as RGB(11, 28, 42).

uniform samplerCube Sampler0;

layout(location = 0) in vec3 texCoord0;

layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = vec4(15.0 / 255.0, 37.0 / 255.0, 56.0 / 255.0, 1.0);
}
