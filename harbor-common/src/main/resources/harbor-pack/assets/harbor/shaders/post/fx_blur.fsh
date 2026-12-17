#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
layout(std140) uniform BlurConfig {
    vec2 BlurDir;
    float Radius;
};
layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

// The active rectangle is ceil(viewport / 2). Pair adjacent taps with linear
// sampling and clamp at the last active texel, including on odd-sized windows.
void main() {
    vec2 size = vec2(textureSize(InSampler, 0));
    vec2 last = ceil(size * 0.5) - 0.5;
    if (any(greaterThan(gl_FragCoord.xy, last))) {
        fragColor = vec4(0.0);
        return;
    }
    float r = round(Radius * 0.5);
    vec2 center = texCoord * size;
    vec3 sum = vec3(0.0);
    for (float i = -r + 0.5; i < r; i += 2.0) {
        vec2 p = clamp(center + i * BlurDir, vec2(0.5), last);
        sum += textureLod(InSampler, p / size, 0.0).rgb;
    }
    vec2 endTap = clamp(center + r * BlurDir, vec2(0.5), last);
    sum += textureLod(InSampler, endTap / size, 0.0).rgb * 0.5;
    fragColor = vec4(sum / (r + 0.5), 1.0);
}
