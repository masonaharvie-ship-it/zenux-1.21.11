#version 330

uniform sampler2D TileSampler;

in vec2 texCoord;
in float depth;

out vec4 fragColor;

void main() {
    if (depth > 1.5 || texture(TileSampler, texCoord).a < 0.5) discard;
    fragColor = vec4(depth, 0.0, 0.0, 1.0);
}
