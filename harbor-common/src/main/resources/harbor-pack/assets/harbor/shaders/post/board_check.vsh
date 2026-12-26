#version 330
#extension GL_ARB_separate_shader_objects : require

// All 340 bytes in this frame use the same checksum. Validate on the three
// vertices of the screen triangle instead of summing all bytes per fragment.
uniform sampler2D RdSampler;
layout(location = 0) flat out int boardValid;

int boardByte(int i) {
    return int(texelFetch(RdSampler, ivec2(i, 0), 0).r * 255.0 + 0.5);
}

void main() {
    vec2 uv = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
    int sum = 0;
    for (int i = 0; i < 338; i++) sum += boardByte(i);
    boardValid = int(sum > 0 && (sum & 65535) == boardByte(338) + 256 * boardByte(339));
}
