#version 330

#moj_import <zenuxmod:pass.glsl>

uniform sampler2D InSampler;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec4 s = vec4(0.0);
    for (int y = -1; y <= 2; y++) for (int x = -1; x <= 2; x++) s += texture(InSampler, texCoord + (vec2(x, y) - 0.5) * Texel.xy);
    fragColor = s / 16.0;
}
